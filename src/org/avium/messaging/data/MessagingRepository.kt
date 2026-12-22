package org.avium.messaging.data

import android.Manifest
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.Log
import android.util.LruCache
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import org.avium.messaging.R
import org.avium.messaging.model.ChatMessage
import org.avium.messaging.model.ContactCandidate
import org.avium.messaging.model.ConversationItem
import org.avium.messaging.model.MessageStatus
import org.avium.messaging.model.MmsPart
import org.avium.messaging.model.SimInfo
import org.avium.messaging.notification.MessageNotificationManager
import org.avium.messaging.otp.OtpDetector
import org.avium.messaging.receiver.SmsStatusReceiver
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class MessagingRepository(private val context: Context) {

    private val resolver: ContentResolver = context.contentResolver

    private data class ContactInfo(
        val name: String?,
        val photoUri: String?,
    )

    private val contactCache = ConcurrentHashMap<String, ContactInfo>()

    companion object {
        private const val TAG = "AviumMsgRepo"
        private const val CHARSET_UTF8 = 106
        private val CONVERSATIONS_SIMPLE_URI: Uri =
            Uri.parse("content://mms-sms/conversations?simple=true")
        private val CANONICAL_ADDRESSES_URI: Uri =
            Uri.parse("content://mms-sms/canonical-addresses")
        private val MMS_PART_URI: Uri =
            Uri.parse("content://mms/part")
        private val requestCodeSeed = AtomicInteger(1000)
        private val sendAttemptSeed = AtomicLong(1L)
        private val mmsBitmapCache = object : LruCache<String, Bitmap>(12 * 1024) {
            override fun sizeOf(key: String, value: Bitmap): Int {
                return (value.allocationByteCount / 1024).coerceAtLeast(1)
            }
        }
    }

    fun hasSmsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_SMS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasContactsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isDefaultSmsApp(): Boolean {
        val roleManager = context.getSystemService(RoleManager::class.java)
        if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_SMS)) {
            return roleManager.isRoleHeld(RoleManager.ROLE_SMS)
        }
        return Telephony.Sms.getDefaultSmsPackage(context) == context.packageName
    }

    fun clearContactCache() {
        contactCache.clear()
    }

    fun observeDatabaseChanges(): Flow<Unit> = callbackFlow {
        val handler = Handler(Looper.getMainLooper())
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                trySend(Unit)
            }
        }
        try {
            resolver.registerContentObserver(Telephony.MmsSms.CONTENT_URI, true, observer)
            resolver.registerContentObserver(Telephony.Sms.CONTENT_URI, true, observer)
            resolver.registerContentObserver(Telephony.Mms.CONTENT_URI, true, observer)
        } catch (se: SecurityException) {
            Log.w(TAG, "Cannot register Telephony observer without SMS permission", se)
        }
        awaitClose {
            try {
                resolver.unregisterContentObserver(observer)
            } catch (_: Throwable) {
            }
        }
    }

    suspend fun loadConversations(): List<ConversationItem> = withContext(Dispatchers.IO) {
        if (!hasSmsPermission()) return@withContext emptyList()

        val unreadMap = queryUnreadCountsByThread()
        val latestSubIdMap = queryLatestSubIdByThread()

        val simpleResult = loadConversationsFromThreadsTable(unreadMap, latestSubIdMap)
        if (simpleResult != null) {
            return@withContext simpleResult
        }

        // Clean fallback if simple=true is restricted on a device/provider build
        return@withContext loadConversationsFallbackFromSms(unreadMap)
    }

    private fun loadConversationsFromThreadsTable(
        unreadMap: Map<Long, Int>,
        latestSubIdMap: Map<Long, Int>,
    ): List<ConversationItem>? {
        val canonicalMap = loadCanonicalAddressMap()
        val items = ArrayList<ConversationItem>()

        val projection = arrayOf(
            Telephony.Threads._ID,
            Telephony.Threads.DATE,
            Telephony.Threads.MESSAGE_COUNT,
            Telephony.Threads.RECIPIENT_IDS,
            Telephony.Threads.SNIPPET,
            Telephony.Threads.SNIPPET_CHARSET,
            Telephony.Threads.READ,
            Telephony.Threads.HAS_ATTACHMENT,
        )

        return try {
            resolver.query(
                CONVERSATIONS_SIMPLE_URI,
                projection,
                "${Telephony.Threads.MESSAGE_COUNT} > 0",
                null,
                "${Telephony.Threads.DATE} DESC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(Telephony.Threads._ID)
                val dateIdx = cursor.getColumnIndex(Telephony.Threads.DATE)
                val countIdx = cursor.getColumnIndex(Telephony.Threads.MESSAGE_COUNT)
                val recipIdx = cursor.getColumnIndex(Telephony.Threads.RECIPIENT_IDS)
                val snippetIdx = cursor.getColumnIndex(Telephony.Threads.SNIPPET)
                val snippetCsIdx = cursor.getColumnIndex(Telephony.Threads.SNIPPET_CHARSET)
                val readIdx = cursor.getColumnIndex(Telephony.Threads.READ)
                val attachIdx = cursor.getColumnIndex(Telephony.Threads.HAS_ATTACHMENT)

                while (cursor.moveToNext()) {
                    val threadId = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val rawDate = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                    val dateMillis = normalizeTimestampMillis(rawDate)
                    val msgCount = if (countIdx >= 0) cursor.getInt(countIdx) else 0
                    val recipientIds = if (recipIdx >= 0) cursor.getString(recipIdx).orEmpty().trim() else ""
                    val snippetRawStr = if (snippetIdx >= 0) cursor.getString(snippetIdx).orEmpty() else ""
                    val snippetCs = if (snippetCsIdx >= 0) cursor.getInt(snippetCsIdx) else 0
                    val snippetRaw = decodeMmsEncodedString(snippetRawStr, snippetCs)
                    val threadRead = if (readIdx >= 0) cursor.getInt(readIdx) else 1
                    val hasAttachment = if (attachIdx >= 0) cursor.getInt(attachIdx) > 0 else false

                    val addresses = recipientIds
                        .split(" ")
                        .filter { it.isNotBlank() }
                        .mapNotNull { idStr -> canonicalMap[idStr.toLongOrNull()] }
                    val address = addresses.joinToString(", ").ifBlank {
                        resolveThreadAddressFallback(threadId)
                    }
                    val primaryAddress = addresses.firstOrNull() ?: address
                    val contact = resolveContactInfo(primaryAddress)

                    val displayName = when {
                        addresses.size > 1 -> addresses.joinToString(", ") { addr ->
                            resolveContactInfo(addr).name ?: addr
                        }
                        else -> contact.name
                    }

                    val snippet = snippetRaw.ifBlank {
                        if (hasAttachment) context.getString(R.string.mms_attachment_label) else ""
                    }
                    val unreadCount = unreadMap[threadId] ?: if (threadRead == 0) 1 else 0
                    val detectedOtp = OtpDetector.extractCode(snippet)

                    items.add(
                        ConversationItem(
                            threadId = threadId,
                            address = address,
                            recipientIds = recipientIds,
                            contactName = displayName,
                            contactPhotoUri = contact.photoUri,
                            snippet = snippet,
                            dateMillis = dateMillis,
                            unreadCount = unreadCount,
                            messageCount = msgCount,
                            detectedOtp = detectedOtp,
                            isMms = hasAttachment,
                            subId = latestSubIdMap[threadId] ?: -1,
                        )
                    )
                }
            }
            items
        } catch (t: Throwable) {
            Log.w(TAG, "simple=true conversations query unavailable, falling back to SMS grouping", t)
            null
        }
    }

    private fun loadConversationsFallbackFromSms(unreadMap: Map<Long, Int>): List<ConversationItem> {
        val grouped = LinkedHashMap<Long, ConversationItem>()
        val counts = HashMap<Long, Int>()
        val projection = arrayOf(
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.READ,
            Telephony.Sms.TYPE,
            Telephony.Sms.SUBSCRIPTION_ID,
        )
        try {
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Sms.DATE} DESC",
            )?.use { cursor ->
                val threadIdx = cursor.getColumnIndex(Telephony.Sms.THREAD_ID)
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                val readIdx = cursor.getColumnIndex(Telephony.Sms.READ)
                val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)
                val subIdx = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)

                while (cursor.moveToNext()) {
                    val threadId = if (threadIdx >= 0) cursor.getLong(threadIdx) else continue
                    counts[threadId] = (counts[threadId] ?: 0) + 1
                    if (grouped.containsKey(threadId)) continue

                    val address = if (addrIdx >= 0) cursor.getString(addrIdx).orEmpty() else ""
                    val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else ""
                    val dateMillis = if (dateIdx >= 0) normalizeTimestampMillis(cursor.getLong(dateIdx)) else 0L
                    val isRead = if (readIdx >= 0) cursor.getInt(readIdx) == 1 else true
                    val type = if (typeIdx >= 0) cursor.getInt(typeIdx) else Telephony.Sms.MESSAGE_TYPE_INBOX
                    val subId = if (subIdx >= 0) cursor.getInt(subIdx) else -1
                    val contact = resolveContactInfo(address)

                    grouped[threadId] = ConversationItem(
                        threadId = threadId,
                        address = address,
                        recipientIds = "",
                        contactName = contact.name,
                        contactPhotoUri = contact.photoUri,
                        snippet = body,
                        dateMillis = dateMillis,
                        unreadCount = unreadMap[threadId] ?: if (!isRead) 1 else 0,
                        messageCount = 1,
                        detectedOtp = if (type == Telephony.Sms.MESSAGE_TYPE_INBOX) OtpDetector.extractCode(body) else null,
                        isMms = false,
                        subId = subId,
                    )
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Fallback SMS conversations query failed", t)
        }
        return grouped.values.map { item ->
            item.copy(messageCount = counts[item.threadId] ?: item.messageCount)
        }
    }

    private fun loadCanonicalAddressMap(): Map<Long, String> {
        val map = HashMap<Long, String>()
        try {
            resolver.query(
                CANONICAL_ADDRESSES_URI,
                arrayOf("_id", "address"),
                null,
                null,
                null,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex("_id")
                val addrIdx = cursor.getColumnIndex("address")
                while (cursor.moveToNext()) {
                    if (idIdx >= 0 && addrIdx >= 0) {
                        val id = cursor.getLong(idIdx)
                        val address = cursor.getString(addrIdx)
                        if (!address.isNullOrBlank()) {
                            map[id] = address
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed querying canonical addresses", t)
        }
        return map
    }

    fun resolveThreadAddress(threadId: Long): String = resolveThreadAddressFallback(threadId)

    private fun resolveThreadAddressFallback(threadId: Long): String {
        try {
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS),
                "${Telephony.Sms.THREAD_ID} = ?",
                arrayOf(threadId.toString()),
                "${Telephony.Sms.DATE} DESC LIMIT 1",
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    return cursor.getString(0).orEmpty()
                }
            }
        } catch (_: Throwable) {
        }
        return ""
    }

    private fun queryUnreadCountsByThread(): Map<Long, Int> {
        val counts = HashMap<Long, Int>()
        try {
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.THREAD_ID),
                "${Telephony.Sms.READ} = 0 AND ${Telephony.Sms.TYPE} = ${Telephony.Sms.MESSAGE_TYPE_INBOX}",
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val tid = cursor.getLong(0)
                    counts[tid] = (counts[tid] ?: 0) + 1
                }
            }
        } catch (_: Throwable) {
        }
        try {
            resolver.query(
                Telephony.Mms.CONTENT_URI,
                arrayOf(Telephony.Mms.THREAD_ID),
                "${Telephony.Mms.READ} = 0 AND ${Telephony.Mms.MESSAGE_BOX} = ${Telephony.Mms.MESSAGE_BOX_INBOX}",
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val tid = cursor.getLong(0)
                    counts[tid] = (counts[tid] ?: 0) + 1
                }
            }
        } catch (_: Throwable) {
        }
        return counts
    }

    private fun queryLatestSubIdByThread(): Map<Long, Int> {
        val map = HashMap<Long, Int>()
        try {
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.THREAD_ID, Telephony.Sms.SUBSCRIPTION_ID),
                null,
                null,
                "${Telephony.Sms.DATE} DESC",
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val tid = cursor.getLong(0)
                    if (!map.containsKey(tid)) {
                        map[tid] = cursor.getInt(1)
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return map
    }

    suspend fun loadMessagesForThread(threadId: Long): List<ChatMessage> = withContext(Dispatchers.IO) {
        if (!hasSmsPermission() || threadId < 0L) return@withContext emptyList()

        val messages = ArrayList<ChatMessage>()
        loadSmsMessagesForThread(threadId, messages)
        loadMmsMessagesForThread(threadId, messages)
        messages.sortWith(compareBy<ChatMessage> { it.dateMillis }.thenBy { it.id })
        messages
    }

    private fun loadSmsMessagesForThread(threadId: Long, out: MutableList<ChatMessage>) {
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE,
            Telephony.Sms.STATUS,
            Telephony.Sms.READ,
            Telephony.Sms.SUBSCRIPTION_ID,
        )
        try {
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                "${Telephony.Sms.THREAD_ID} = ?",
                arrayOf(threadId.toString()),
                "${Telephony.Sms.DATE} ASC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(Telephony.Sms._ID)
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)
                val statusIdx = cursor.getColumnIndex(Telephony.Sms.STATUS)
                val readIdx = cursor.getColumnIndex(Telephony.Sms.READ)
                val subIdx = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)

                while (cursor.moveToNext()) {
                    val id = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val address = if (addrIdx >= 0) cursor.getString(addrIdx).orEmpty() else ""
                    val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else ""
                    val dateMillis = if (dateIdx >= 0) normalizeTimestampMillis(cursor.getLong(dateIdx)) else 0L
                    val type = if (typeIdx >= 0) cursor.getInt(typeIdx) else Telephony.Sms.MESSAGE_TYPE_INBOX
                    val smsStatus = if (statusIdx >= 0) cursor.getInt(statusIdx) else Telephony.Sms.STATUS_NONE
                    val isRead = if (readIdx >= 0) cursor.getInt(readIdx) == 1 else true
                    val subId = if (subIdx >= 0) cursor.getInt(subIdx) else -1

                    if (type == Telephony.Sms.MESSAGE_TYPE_DRAFT) continue

                    val isOutgoing = type != Telephony.Sms.MESSAGE_TYPE_INBOX
                    val status = when {
                        !isOutgoing -> MessageStatus.RECEIVED
                        type == Telephony.Sms.MESSAGE_TYPE_FAILED -> MessageStatus.FAILED
                        type == Telephony.Sms.MESSAGE_TYPE_OUTBOX || type == Telephony.Sms.MESSAGE_TYPE_QUEUED ->
                            MessageStatus.SENDING
                        smsStatus == Telephony.Sms.STATUS_COMPLETE -> MessageStatus.DELIVERED
                        else -> MessageStatus.SENT
                    }

                    out.add(
                        ChatMessage(
                            id = id,
                            threadId = threadId,
                            address = address,
                            body = body,
                            dateMillis = dateMillis,
                            isOutgoing = isOutgoing,
                            status = status,
                            isMms = false,
                            detectedOtp = if (!isOutgoing) OtpDetector.extractCode(body) else null,
                            subId = subId,
                            isRead = isRead,
                        )
                    )
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed loading SMS messages for thread $threadId", t)
        }
    }

    private fun loadMmsMessagesForThread(threadId: Long, out: MutableList<ChatMessage>) {
        val projection = arrayOf(
            Telephony.Mms._ID,
            Telephony.Mms.DATE,
            Telephony.Mms.MESSAGE_BOX,
            Telephony.Mms.READ,
            Telephony.Mms.SUBSCRIPTION_ID,
            Telephony.Mms.SUBJECT,
            Telephony.Mms.SUBJECT_CHARSET,
        )
        try {
            resolver.query(
                Telephony.Mms.CONTENT_URI,
                projection,
                "${Telephony.Mms.THREAD_ID} = ?",
                arrayOf(threadId.toString()),
                "${Telephony.Mms.DATE} ASC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(Telephony.Mms._ID)
                val dateIdx = cursor.getColumnIndex(Telephony.Mms.DATE)
                val boxIdx = cursor.getColumnIndex(Telephony.Mms.MESSAGE_BOX)
                val readIdx = cursor.getColumnIndex(Telephony.Mms.READ)
                val subIdx = cursor.getColumnIndex(Telephony.Mms.SUBSCRIPTION_ID)
                val subjIdx = cursor.getColumnIndex(Telephony.Mms.SUBJECT)
                val subjCsIdx = cursor.getColumnIndex(Telephony.Mms.SUBJECT_CHARSET)

                while (cursor.moveToNext()) {
                    val mmsId = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val rawDate = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                    // MMS dates are stored in epoch seconds
                    val dateMillis = normalizeTimestampMillis(rawDate)
                    val msgBox = if (boxIdx >= 0) cursor.getInt(boxIdx) else Telephony.Mms.MESSAGE_BOX_INBOX
                    if (msgBox == Telephony.Mms.MESSAGE_BOX_DRAFTS) continue

                    val isRead = if (readIdx >= 0) cursor.getInt(readIdx) == 1 else true
                    val subId = if (subIdx >= 0) cursor.getInt(subIdx) else -1
                    val rawSubject = if (subjIdx >= 0) cursor.getString(subjIdx).orEmpty() else ""
                    val subjCs = if (subjCsIdx >= 0) cursor.getInt(subjCsIdx) else 0
                    val subject = decodeMmsEncodedString(rawSubject, subjCs)

                    val parts = loadMmsParts(mmsId)
                    val textBody = buildString {
                        if (subject.isNotBlank()) {
                            append(subject)
                        }
                        for (part in parts) {
                            if (part.isText && !part.text.isNullOrBlank()) {
                                if (isNotEmpty()) append('\n')
                                append(part.text)
                            }
                        }
                    }

                    val isOutgoing = msgBox != Telephony.Mms.MESSAGE_BOX_INBOX
                    val status = when {
                        !isOutgoing -> MessageStatus.RECEIVED
                        msgBox == Telephony.Mms.MESSAGE_BOX_FAILED -> MessageStatus.FAILED
                        msgBox == Telephony.Mms.MESSAGE_BOX_OUTBOX -> MessageStatus.SENDING
                        else -> MessageStatus.SENT
                    }

                    out.add(
                        ChatMessage(
                            id = mmsId,
                            threadId = threadId,
                            address = "",
                            body = textBody,
                            dateMillis = dateMillis,
                            isOutgoing = isOutgoing,
                            status = status,
                            isMms = true,
                            mmsParts = parts,
                            detectedOtp = if (!isOutgoing) OtpDetector.extractCode(textBody) else null,
                            subId = subId,
                            isRead = isRead,
                        )
                    )
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed loading MMS messages for thread $threadId", t)
        }
    }

    private fun loadMmsParts(mmsId: Long): List<MmsPart> {
        val parts = ArrayList<MmsPart>()
        try {
            resolver.query(
                MMS_PART_URI,
                arrayOf("_id", "ct", "text", "_data"),
                "mid = ?",
                arrayOf(mmsId.toString()),
                null,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex("_id")
                val ctIdx = cursor.getColumnIndex("ct")
                val textIdx = cursor.getColumnIndex("text")
                val dataIdx = cursor.getColumnIndex("_data")

                while (cursor.moveToNext()) {
                    val partId = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val ct = if (ctIdx >= 0) cursor.getString(ctIdx).orEmpty() else continue
                    if (ct.equals("application/smil", ignoreCase = true)) continue

                    val partUri = ContentUris.withAppendedId(MMS_PART_URI, partId)
                    val inlineText = if (textIdx >= 0) cursor.getString(textIdx) else null
                    val dataPath = if (dataIdx >= 0) cursor.getString(dataIdx) else null

                    val resolvedText = when {
                        ct.equals("text/plain", ignoreCase = true) && !inlineText.isNullOrEmpty() -> inlineText
                        ct.equals("text/plain", ignoreCase = true) && !dataPath.isNullOrEmpty() -> readMmsTextStream(partUri)
                        else -> inlineText
                    }

                    parts.add(
                        MmsPart(
                            partId = partId,
                            contentType = ct,
                            text = resolvedText,
                            uri = partUri,
                        )
                    )
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed loading MMS parts for mid=$mmsId", t)
        }
        return parts
    }

    private fun readMmsTextStream(uri: Uri): String? {
        return try {
            resolver.openInputStream(uri)?.use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).readText()
            }
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun decodeMmsImage(uri: Uri, maxDimensionPx: Int = 1080): Bitmap? = withContext(Dispatchers.IO) {
        val cacheKey = "${uri}_$maxDimensionPx"
        mmsBitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return@withContext it }

        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

            var sampleSize = 1
            var width = bounds.outWidth
            var height = bounds.outHeight
            while (width / 2 >= maxDimensionPx || height / 2 >= maxDimensionPx) {
                width /= 2
                height /= 2
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
            if (decoded != null) {
                mmsBitmapCache.put(cacheKey, decoded)
            }
            decoded
        } catch (t: Throwable) {
            Log.w(TAG, "Failed decoding MMS image $uri", t)
            null
        }
    }

    fun getOrCreateThreadId(address: String): Long {
        return try {
            val recipients = address
                .split(',', ';')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
            when {
                recipients.isEmpty() -> -1L
                recipients.size == 1 -> Telephony.Threads.getOrCreateThreadId(context, recipients.first())
                else -> Telephony.Threads.getOrCreateThreadId(context, recipients)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "getOrCreateThreadId failed for $address", t)
            -1L
        }
    }

    suspend fun sendSms(
        destinationAddress: String,
        body: String,
        subId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
        retryMessageId: Long? = null,
    ): Result<Long> = withContext(Dispatchers.IO) {
        val cleanAddress = destinationAddress.trim()
        val cleanBody = body.trim()
        if (cleanAddress.isEmpty() || cleanBody.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Empty address or body"))
        }

        val resolvedSubId = if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && subId >= 0) {
            subId
        } else {
            SubscriptionManager.getDefaultSmsSubscriptionId()
        }

        val recipients = cleanAddress.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        if (recipients.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Empty address"))
        }

        var lastThreadId = -1L
        var lastError: Throwable? = null
        val baseManager = context.getSystemService(SmsManager::class.java)
            ?: return@withContext Result.failure(IllegalStateException("SmsManager unavailable"))
        val smsManager = if (resolvedSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && resolvedSubId >= 0) {
            baseManager.createForSubscriptionId(resolvedSubId)
        } else {
            baseManager
        }

        for (recipient in recipients) {
            val threadId = getOrCreateThreadId(recipient)
            if (threadId >= 0L) lastThreadId = threadId
            val messageUri = upsertOutgoingSmsRow(
                address = recipient,
                body = cleanBody,
                threadId = threadId,
                subId = resolvedSubId,
                retryMessageId = if (recipients.size == 1) retryMessageId else null,
            )

            try {
                val parts: ArrayList<String> = smsManager.divideMessage(cleanBody)
                val totalParts = parts.size
                val sendToken = sendAttemptSeed.incrementAndGet()
                val sentIntents = ArrayList<PendingIntent>(totalParts)
                val deliveryIntents = ArrayList<PendingIntent>(totalParts)

                for (index in 0 until totalParts) {
                    val sentIntent = Intent(context, SmsStatusReceiver::class.java).apply {
                        action = SmsStatusReceiver.ACTION_SMS_SENT
                        putExtra(SmsStatusReceiver.EXTRA_MESSAGE_URI, messageUri?.toString())
                        putExtra(SmsStatusReceiver.EXTRA_PART_INDEX, index)
                        putExtra(SmsStatusReceiver.EXTRA_TOTAL_PARTS, totalParts)
                        putExtra(SmsStatusReceiver.EXTRA_SEND_TOKEN, sendToken)
                    }
                    sentIntents.add(
                        PendingIntent.getBroadcast(
                            context,
                            requestCodeSeed.incrementAndGet(),
                            sentIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                    )

                    val deliveredIntent = Intent(context, SmsStatusReceiver::class.java).apply {
                        action = SmsStatusReceiver.ACTION_SMS_DELIVERED
                        putExtra(SmsStatusReceiver.EXTRA_MESSAGE_URI, messageUri?.toString())
                        putExtra(SmsStatusReceiver.EXTRA_PART_INDEX, index)
                        putExtra(SmsStatusReceiver.EXTRA_TOTAL_PARTS, totalParts)
                        putExtra(SmsStatusReceiver.EXTRA_SEND_TOKEN, sendToken)
                    }
                    deliveryIntents.add(
                        PendingIntent.getBroadcast(
                            context,
                            requestCodeSeed.incrementAndGet(),
                            deliveredIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                    )
                }

                smsManager.sendMultipartTextMessage(
                    recipient,
                    null,
                    parts,
                    sentIntents,
                    deliveryIntents,
                )
            } catch (t: Throwable) {
                Log.e(TAG, "Failed sending SMS to $recipient", t)
                lastError = t
                if (messageUri != null) {
                    updateSmsType(
                        messageUri = messageUri,
                        newType = Telephony.Sms.MESSAGE_TYPE_FAILED,
                        status = Telephony.Sms.STATUS_FAILED,
                    )
                }
            }
        }

        if (lastError != null) Result.failure(lastError) else Result.success(lastThreadId)
    }

    private fun upsertOutgoingSmsRow(
        address: String,
        body: String,
        threadId: Long,
        subId: Int,
        retryMessageId: Long?,
    ): Uri? {
        val now = System.currentTimeMillis()
        val hasValidSub = subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && subId >= 0
        return try {
            if (retryMessageId != null && retryMessageId > 0L) {
                val existingUri = ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, retryMessageId)
                val values = ContentValues().apply {
                    put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_OUTBOX)
                    put(Telephony.Sms.DATE, now)
                    put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_PENDING)
                    if (hasValidSub) put(Telephony.Sms.SUBSCRIPTION_ID, subId)
                }
                resolver.update(existingUri, values, null, null)
                existingUri
            } else {
                val values = ContentValues().apply {
                    put(Telephony.Sms.ADDRESS, address)
                    put(Telephony.Sms.BODY, body)
                    put(Telephony.Sms.DATE, now)
                    put(Telephony.Sms.READ, 1)
                    put(Telephony.Sms.SEEN, 1)
                    put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_OUTBOX)
                    put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_PENDING)
                    if (threadId >= 0L) put(Telephony.Sms.THREAD_ID, threadId)
                    if (hasValidSub) put(Telephony.Sms.SUBSCRIPTION_ID, subId)
                }
                resolver.insert(Telephony.Sms.Outbox.CONTENT_URI, values)
            }
        } catch (t: Throwable) {
            // If app is not yet ROLE_SMS, Android blocks writing to Telephony provider; SmsManager still sends!
            Log.w(TAG, "Unable to persist outgoing SMS row (not default SMS app?): ${t.message}")
            null
        }
    }

    fun isSmsFailed(messageUri: Uri): Boolean {
        return try {
            resolver.query(
                messageUri,
                arrayOf(Telephony.Sms.TYPE),
                null,
                null,
                null,
            )?.use { cursor ->
                cursor.moveToFirst() && cursor.getInt(0) == Telephony.Sms.MESSAGE_TYPE_FAILED
            } ?: false
        } catch (_: Throwable) {
            false
        }
    }

    fun updateSmsType(messageUri: Uri, newType: Int, status: Int? = null) {
        try {
            val values = ContentValues().apply {
                put(Telephony.Sms.TYPE, newType)
                if (status != null) {
                    put(Telephony.Sms.STATUS, status)
                }
            }
            resolver.update(messageUri, values, null, null)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed updating SMS status for $messageUri", t)
        }
    }

    fun updateSmsDeliveryStatus(messageUri: Uri, deliveryStatus: Int) {
        try {
            val values = ContentValues().apply {
                put(Telephony.Sms.STATUS, deliveryStatus)
            }
            resolver.update(messageUri, values, null, null)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed updating SMS delivery status for $messageUri", t)
        }
    }

    fun insertIncomingSms(
        address: String,
        body: String,
        timestampMillis: Long,
        dateSentMillis: Long,
        subId: Int,
        serviceCenter: String?,
    ): Pair<Long, Long> {
        val threadId = getOrCreateThreadId(address)
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, address)
            put(Telephony.Sms.BODY, body)
            put(Telephony.Sms.DATE, timestampMillis)
            if (dateSentMillis > 0L) put(Telephony.Sms.DATE_SENT, dateSentMillis)
            put(Telephony.Sms.READ, 0)
            put(Telephony.Sms.SEEN, 0)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
            if (threadId >= 0L) put(Telephony.Sms.THREAD_ID, threadId)
            if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && subId >= 0) {
                put(Telephony.Sms.SUBSCRIPTION_ID, subId)
            }
            if (!serviceCenter.isNullOrBlank()) put(Telephony.Sms.SERVICE_CENTER, serviceCenter)
        }
        val insertedUri = try {
            resolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed inserting incoming SMS into Inbox", t)
            null
        }

        val messageId = insertedUri?.let { ContentUris.parseId(it) } ?: -1L
        var resolvedThreadId = threadId
        if (resolvedThreadId < 0L && insertedUri != null) {
            try {
                resolver.query(insertedUri, arrayOf(Telephony.Sms.THREAD_ID), null, null, null)?.use { c ->
                    if (c.moveToFirst()) resolvedThreadId = c.getLong(0)
                }
            } catch (_: Throwable) {
            }
        }
        return Pair(messageId, resolvedThreadId)
    }

    suspend fun markThreadAsRead(threadId: Long) = withContext(Dispatchers.IO) {
        markThreadAsReadSync(threadId)
    }

    fun markThreadAsReadSync(threadId: Long) {
        if (threadId < 0L) return
        val values = ContentValues().apply {
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
        }
        try {
            resolver.update(
                Telephony.Sms.CONTENT_URI,
                values,
                "${Telephony.Sms.THREAD_ID} = ? AND (${Telephony.Sms.READ} = 0 OR ${Telephony.Sms.SEEN} = 0)",
                arrayOf(threadId.toString()),
            )
        } catch (t: Throwable) {
            Log.w(TAG, "markThreadAsRead SMS failed for $threadId", t)
        }
        try {
            val mmsValues = ContentValues().apply {
                put(Telephony.Mms.READ, 1)
                put(Telephony.Mms.SEEN, 1)
            }
            resolver.update(
                Telephony.Mms.CONTENT_URI,
                mmsValues,
                "${Telephony.Mms.THREAD_ID} = ? AND (${Telephony.Mms.READ} = 0 OR ${Telephony.Mms.SEEN} = 0)",
                arrayOf(threadId.toString()),
            )
        } catch (_: Throwable) {
        }
        MessageNotificationManager.cancelThreadNotifications(context, threadId)
    }

    suspend fun markAllAsRead(): Boolean = withContext(Dispatchers.IO) {
        if (!isDefaultSmsApp()) return@withContext false
        val smsValues = ContentValues().apply {
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
        }
        var ok = true
        try {
            resolver.update(
                Telephony.Sms.CONTENT_URI,
                smsValues,
                "${Telephony.Sms.READ} = 0 OR ${Telephony.Sms.SEEN} = 0",
                null,
            )
        } catch (t: Throwable) {
            Log.w(TAG, "markAllAsRead SMS failed", t)
            ok = false
        }
        try {
            val mmsValues = ContentValues().apply {
                put(Telephony.Mms.READ, 1)
                put(Telephony.Mms.SEEN, 1)
            }
            resolver.update(
                Telephony.Mms.CONTENT_URI,
                mmsValues,
                "${Telephony.Mms.READ} = 0 OR ${Telephony.Mms.SEEN} = 0",
                null,
            )
        } catch (_: Throwable) {
        }
        if (ok) {
            MessageNotificationManager.cancelAllNotifications(context)
        }
        ok
    }

    suspend fun deleteMessage(messageId: Long, isMms: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!isDefaultSmsApp()) return@withContext false
        try {
            val baseUri = if (isMms) Telephony.Mms.CONTENT_URI else Telephony.Sms.CONTENT_URI
            resolver.delete(ContentUris.withAppendedId(baseUri, messageId), null, null)
            true
        } catch (t: Throwable) {
            Log.w(TAG, "deleteMessage failed for id=$messageId isMms=$isMms", t)
            false
        }
    }

    suspend fun deleteThread(threadId: Long): Boolean = withContext(Dispatchers.IO) {
        if (threadId < 0L || !isDefaultSmsApp()) return@withContext false
        val deletedOk = try {
            val threadUri = ContentUris.withAppendedId(Telephony.Threads.CONTENT_URI, threadId)
            val deleted = resolver.delete(threadUri, null, null)
            if (deleted == 0) {
                resolver.delete(
                    Telephony.Sms.CONTENT_URI,
                    "${Telephony.Sms.THREAD_ID} = ?",
                    arrayOf(threadId.toString()),
                )
                resolver.delete(
                    Telephony.Mms.CONTENT_URI,
                    "${Telephony.Mms.THREAD_ID} = ?",
                    arrayOf(threadId.toString()),
                )
            }
            true
        } catch (t: Throwable) {
            Log.w(TAG, "deleteThread failed for $threadId", t)
            false
        }
        if (deletedOk) {
            MessageNotificationManager.cancelThreadNotifications(context, threadId)
        }
        deletedOk
    }

    suspend fun deleteThreads(threadIds: Collection<Long>): Boolean = withContext(Dispatchers.IO) {
        if (!isDefaultSmsApp()) return@withContext false
        var allOk = true
        for (threadId in threadIds) {
            if (!deleteThread(threadId)) {
                allOk = false
            }
        }
        allOk
    }

    fun resolveContactDisplayName(address: String): String {
        return resolveContactInfo(address).name ?: address
    }

    private fun resolveContactInfo(address: String): ContactInfo {
        val clean = address.trim()
        if (clean.isEmpty() || !hasContactsPermission()) return ContactInfo(null, null)

        contactCache[clean]?.let { return it }

        val info = try {
            val lookupUri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(clean),
            )
            resolver.query(
                lookupUri,
                arrayOf(
                    ContactsContract.PhoneLookup.DISPLAY_NAME,
                    ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    ContactInfo(
                        name = cursor.getString(0),
                        photoUri = cursor.getString(1),
                    )
                } else {
                    ContactInfo(null, null)
                }
            } ?: ContactInfo(null, null)
        } catch (_: Throwable) {
            ContactInfo(null, null)
        }

        contactCache[clean] = info
        return info
    }

    suspend fun queryContacts(filterQuery: String): List<ContactCandidate> = withContext(Dispatchers.IO) {
        if (!hasContactsPermission()) return@withContext emptyList()

        val result = ArrayList<ContactCandidate>()
        val seenKeys = HashSet<String>()
        val trimmed = filterQuery.trim()
        val uri = if (trimmed.isNotEmpty()) {
            Uri.withAppendedPath(
                ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI,
                Uri.encode(trimmed),
            )
        } else {
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        }

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL,
        )

        try {
            resolver.query(
                uri,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val photoIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI)
                val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
                val labelIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL)

                while (cursor.moveToNext() && result.size < 100) {
                    val number = if (numIdx >= 0) cursor.getString(numIdx)?.trim().orEmpty() else ""
                    if (number.isEmpty()) continue
                    val normalizedKey = number.filter { it.isDigit() || it == '+' }
                    if (!seenKeys.add(normalizedKey)) continue

                    val contactId = if (idIdx >= 0) cursor.getLong(idIdx) else 0L
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                    val photoUri = if (photoIdx >= 0) cursor.getString(photoIdx) else null
                    val phoneType = if (typeIdx >= 0) cursor.getInt(typeIdx) else ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                    val customLabel = if (labelIdx >= 0) cursor.getString(labelIdx) else null
                    val label = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                        context.resources,
                        phoneType,
                        customLabel,
                    )?.toString()

                    result.add(
                        ContactCandidate(
                            contactId = contactId,
                            displayName = name.ifBlank { number },
                            phoneNumber = number,
                            photoUri = photoUri,
                            label = label,
                        )
                    )
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed querying contacts", t)
        }
        result
    }

    fun getActiveSims(): List<SimInfo> {
        val hasPhoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhoneState) return emptyList()

        return try {
            val subManager = context.getSystemService(SubscriptionManager::class.java)
                ?: return emptyList()
            @Suppress("MissingPermission")
            val subs = subManager.activeSubscriptionInfoList.orEmpty()
            subs.sortedBy { it.simSlotIndex }.map { info ->
                val phoneNumber = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    runCatching { subManager.getPhoneNumber(info.subscriptionId) }.getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?: @Suppress("DEPRECATION") info.number
                } else {
                    @Suppress("DEPRECATION") info.number
                }
                SimInfo(
                    subscriptionId = info.subscriptionId,
                    slotIndex = info.simSlotIndex,
                    displayName = info.displayName?.toString().orEmpty(),
                    carrierName = info.carrierName?.toString().orEmpty(),
                    number = phoneNumber,
                    iconTint = info.iconTint,
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed reading active SIMs", t)
            emptyList()
        }
    }

    private fun decodeMmsEncodedString(raw: String, charset: Int): String {
        if (raw.isEmpty() || charset != CHARSET_UTF8) return raw
        // TelephonyProvider stores UTF-8 MMS snippets/subjects as ISO-8859-1 bytes
        val isSingleByteEncoded = raw.all { it.code <= 0xFF } && raw.any { it.code >= 0x80 }
        return if (isSingleByteEncoded) {
            runCatching { String(raw.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8) }
                .getOrDefault(raw)
        } else {
            raw
        }
    }

    private fun normalizeTimestampMillis(raw: Long): Long {
        if (raw <= 0L) return 0L
        // Telephony.Mms stores epoch seconds (~10 digits), while Telephony.Sms stores millis (~13 digits)
        return if (raw < 10_000_000_000L) raw * 1000L else raw
    }
}
