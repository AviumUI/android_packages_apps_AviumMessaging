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
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ServiceManager
import android.provider.BlockedNumberContract
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.PhoneNumberUtils
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.Log
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.android.internal.telephony.IMms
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
import org.avium.messaging.receiver.MmsDownloadReceiver
import org.avium.messaging.receiver.MmsSentReceiver
import org.avium.messaging.receiver.SmsStatusReceiver
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class MessagingRepository(private val context: Context) {

    private val resolver: ContentResolver = context.contentResolver

    data class SendSmsOutcome(
        val threadId: Long,
        val messageUri: Uri?,
        val persistedRow: Boolean,
        val error: Throwable? = null,
        val isMultiRecipient: Boolean = false,
    ) {
        val isSuccess: Boolean get() = error == null
        val isFailure: Boolean get() = error != null
    }

    data class NotificationMessageEntry(
        val body: String,
        val timestampMillis: Long,
        val address: String,
    )

    private data class ContactInfo(
        val name: String?,
        val photoUri: String?,
    )

    private data class ThreadSummaryIndex(
        val unreadCounts: Map<Long, Int>,
        val latestSubIds: Map<Long, Int>,
        val latestIsOutgoing: Map<Long, Boolean>,
        val latestAddresses: Map<Long, String>,
        val hasAnyMessages: Boolean,
        val unreadQuerySucceeded: Boolean,
    )

    private val contactCache = ConcurrentHashMap<String, ContactInfo>()

    companion object {
        private const val TAG = "AviumMsgRepo"
        private const val CHARSET_UTF8 = 106
        private const val MMS_TYPE_NOTIFICATION_IND = 130
        private const val MMS_TYPE_ACKNOWLEDGE_IND = 133
        private const val MMS_TYPE_DELIVERY_IND = 134
        private const val MMS_TYPE_READ_ORIG_IND = 136
        private const val MMS_ADDR_TYPE_FROM = 137
        private const val MMS_INSERT_ADDRESS_TOKEN = "insert-address-token"
        const val MMS_FILE_PROVIDER_AUTHORITY = "org.avium.messaging.mmsfileprovider"
        const val PREFS_NAME = "avium_messaging_prefs"
        const val KEY_PINNED_THREADS = "pinned_threads"
        const val KEY_MUTED_THREADS = "muted_threads"
        const val KEY_ARCHIVED_THREADS = "archived_threads"
        const val KEY_BLOCKED_NUMBERS = "blocked_numbers"
        const val KEY_DELIVERY_REPORTS = "pref_delivery_reports"
        const val KEY_AUTO_DOWNLOAD_MMS = "pref_auto_download_mms"
        const val KEY_OTP_LIVE_NOTIF = "pref_otp_live_notification"
        const val KEY_AUTO_MARK_OTP_READ = "pref_auto_mark_otp_read"

        private val CONVERSATIONS_SIMPLE_URI: Uri =
            Uri.parse("content://mms-sms/conversations?simple=true")
        private val CANONICAL_ADDRESSES_URI: Uri =
            Uri.parse("content://mms-sms/canonical-addresses")
        private val MMS_PART_URI: Uri =
            Uri.parse("content://mms/part")
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val BIDI_AND_FORMAT_CHARS = setOf(
            '\u200E', '\u200F', '\u202A', '\u202B', '\u202C', '\u202D', '\u202E',
            '\u2066', '\u2067', '\u2068', '\u2069', '\u00A0', '\u200B', '\uFEFF',
        )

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

    fun hasSendSmsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS,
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
        if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_SMS) &&
            roleManager.isRoleHeld(RoleManager.ROLE_SMS)
        ) {
            return true
        }
        return Telephony.Sms.getDefaultSmsPackage(context) == context.packageName
    }

    /**
     * Enables MmsService auto-persisting when AviumMessaging holds ROLE_SMS so carrier MMS
     * downloads via SmsManager.downloadMultimediaMessage are parsed and stored directly in
     * Telephony.Mms.Inbox with full text, images, subject, and thread linking.
     */
    fun ensureMmsAutoPersisting() {
        if (!isDefaultSmsApp()) return
        runCatching {
            val binder = ServiceManager.getService("imms") ?: return
            val imms = IMms.Stub.asInterface(binder) ?: return
            if (!imms.getAutoPersisting()) {
                imms.setAutoPersisting(context.packageName, true)
            }
        }.onFailure { t ->
            Log.w(TAG, "Unable to enable MmsService autoPersisting: ${t.message}")
        }
    }

    fun clearContactCache() {
        contactCache.clear()
    }

    private fun appPrefs() = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isThreadMuted(threadId: Long): Boolean {
        if (threadId < 0L) return false
        val muted = appPrefs().getStringSet(KEY_MUTED_THREADS, emptySet()).orEmpty()
        return threadId.toString() in muted
    }

    fun isDeliveryReportsEnabled(): Boolean {
        return appPrefs().getBoolean(KEY_DELIVERY_REPORTS, false)
    }

    fun isAutoDownloadMmsEnabled(): Boolean {
        return appPrefs().getBoolean(KEY_AUTO_DOWNLOAD_MMS, true)
    }

    fun isOtpLiveNotificationEnabled(): Boolean {
        return appPrefs().getBoolean(KEY_OTP_LIVE_NOTIF, true)
    }

    fun isAutoMarkOtpReadEnabled(): Boolean {
        return appPrefs().getBoolean(KEY_AUTO_MARK_OTP_READ, true)
    }

    fun isNumberBlocked(address: String): Boolean {
        val clean = address.trim()
        if (clean.isEmpty()) return false
        val localBlocked = appPrefs().getStringSet(KEY_BLOCKED_NUMBERS, emptySet()).orEmpty()
        if (localBlocked.any { addressesMatch(it, clean) }) return true
        return runCatching {
            BlockedNumberContract.canCurrentUserBlockNumbers(context) &&
                BlockedNumberContract.isBlocked(context, clean)
        }.getOrDefault(false)
    }

    suspend fun blockNumber(address: String): Boolean = withContext(Dispatchers.IO) {
        val clean = sanitizeRecipientForSend(address)
        if (clean.isEmpty()) return@withContext false
        val current = appPrefs().getStringSet(KEY_BLOCKED_NUMBERS, emptySet()).orEmpty().toMutableSet()
        current.add(clean)
        appPrefs().edit().putStringSet(KEY_BLOCKED_NUMBERS, current).apply()
        runCatching {
            if (BlockedNumberContract.canCurrentUserBlockNumbers(context)) {
                val values = ContentValues().apply {
                    put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, clean)
                }
                resolver.insert(BlockedNumberContract.BlockedNumbers.CONTENT_URI, values)
            }
        }.onFailure { t ->
            Log.w(TAG, "BlockedNumberContract insert fallback to local prefs: ${t.message}")
        }
        true
    }

    suspend fun unblockNumber(address: String): Boolean = withContext(Dispatchers.IO) {
        val clean = address.trim()
        if (clean.isEmpty()) return@withContext false
        val current = appPrefs().getStringSet(KEY_BLOCKED_NUMBERS, emptySet()).orEmpty()
            .filterNot { addressesMatch(it, clean) }
            .toSet()
        appPrefs().edit().putStringSet(KEY_BLOCKED_NUMBERS, current).apply()
        runCatching {
            if (BlockedNumberContract.canCurrentUserBlockNumbers(context)) {
                BlockedNumberContract.unblock(context, clean)
                val sanitized = sanitizeRecipientForSend(clean)
                if (sanitized != clean && sanitized.isNotEmpty()) {
                    BlockedNumberContract.unblock(context, sanitized)
                }
            }
        }.onFailure { t ->
            Log.w(TAG, "BlockedNumberContract unblock warning: ${t.message}")
        }
        true
    }

    suspend fun loadBlockedNumbers(): Set<String> = withContext(Dispatchers.IO) {
        val merged = LinkedHashSet<String>()
        merged.addAll(appPrefs().getStringSet(KEY_BLOCKED_NUMBERS, emptySet()).orEmpty())
        runCatching {
            if (BlockedNumberContract.canCurrentUserBlockNumbers(context)) {
                resolver.query(
                    BlockedNumberContract.BlockedNumbers.CONTENT_URI,
                    arrayOf(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER),
                    null,
                    null,
                    "${BlockedNumberContract.BlockedNumbers.COLUMN_ID} DESC",
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val num = cursor.getString(0)?.trim().orEmpty()
                        if (num.isNotEmpty()) merged.add(num)
                    }
                }
            }
        }
        merged
    }

    suspend fun searchThreadIdsByBody(query: String): Set<Long> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || !hasSmsPermission()) return@withContext emptySet()
        val matched = HashSet<Long>()
        val pattern = "%$trimmed%"
        try {
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.THREAD_ID),
                "${Telephony.Sms.BODY} LIKE ?",
                arrayOf(pattern),
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val tid = cursor.getLong(0)
                    if (tid >= 0L) matched.add(tid)
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "SMS body search query failed", t)
        }
        // Also search MMS text/plain parts
        try {
            val matchedMmsIds = HashSet<Long>()
            resolver.query(
                MMS_PART_URI,
                arrayOf("mid"),
                "ct = ? AND text LIKE ?",
                arrayOf("text/plain", pattern),
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val mid = cursor.getLong(0)
                    if (mid > 0L) matchedMmsIds.add(mid)
                }
            }
            if (matchedMmsIds.isNotEmpty()) {
                val idList = matchedMmsIds.take(200).joinToString(",")
                resolver.query(
                    Telephony.Mms.CONTENT_URI,
                    arrayOf(Telephony.Mms.THREAD_ID),
                    "${Telephony.Mms._ID} IN ($idList)",
                    null,
                    null,
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val tid = cursor.getLong(0)
                        if (tid >= 0L) matched.add(tid)
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "MMS text search query failed: ${t.message}")
        }
        matched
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

        val summaries = buildThreadSummaryIndex()
        val simpleResult = loadConversationsFromThreadsTable(summaries)
        if (simpleResult != null && (simpleResult.isNotEmpty() || !summaries.hasAnyMessages)) {
            return@withContext simpleResult
        }

        // Clean fallback if simple=true returned null/restricted or missed existing SMS/MMS threads
        return@withContext loadConversationsFallbackFromSmsAndMms(summaries)
    }

    private fun buildThreadSummaryIndex(): ThreadSummaryIndex {
        val unreadCounts = HashMap<Long, Int>()
        val latestSubIds = HashMap<Long, Int>()
        val latestIsOutgoing = HashMap<Long, Boolean>()
        val latestAddresses = HashMap<Long, String>()
        val latestTimestamps = HashMap<Long, Long>()
        var hasAnyMessages = false
        var smsQueryOk = false
        var mmsQueryOk = false

        try {
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(
                    Telephony.Sms.THREAD_ID,
                    Telephony.Sms.ADDRESS,
                    Telephony.Sms.DATE,
                    Telephony.Sms.TYPE,
                    Telephony.Sms.READ,
                    Telephony.Sms.SUBSCRIPTION_ID,
                ),
                null,
                null,
                "${Telephony.Sms.DATE} DESC",
            )?.use { cursor ->
                smsQueryOk = true
                val threadIdx = cursor.getColumnIndex(Telephony.Sms.THREAD_ID)
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)
                val readIdx = cursor.getColumnIndex(Telephony.Sms.READ)
                val subIdx = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)

                while (cursor.moveToNext()) {
                    val tid = if (threadIdx >= 0) cursor.getLong(threadIdx) else continue
                    val type = if (typeIdx >= 0) cursor.getInt(typeIdx) else Telephony.Sms.MESSAGE_TYPE_INBOX
                    if (type == Telephony.Sms.MESSAGE_TYPE_DRAFT) continue
                    hasAnyMessages = true

                    val isRead = if (readIdx >= 0) cursor.getInt(readIdx) == 1 else true
                    if (!isRead && type == Telephony.Sms.MESSAGE_TYPE_INBOX) {
                        unreadCounts[tid] = (unreadCounts[tid] ?: 0) + 1
                    }

                    if (!latestTimestamps.containsKey(tid)) {
                        val dateMillis = if (dateIdx >= 0) normalizeTimestampMillis(cursor.getLong(dateIdx)) else 0L
                        latestTimestamps[tid] = dateMillis
                        latestIsOutgoing[tid] = type != Telephony.Sms.MESSAGE_TYPE_INBOX
                        val subId = if (subIdx >= 0) cursor.getInt(subIdx) else SubscriptionManager.INVALID_SUBSCRIPTION_ID
                        if (SubscriptionManager.isValidSubscriptionId(subId)) {
                            latestSubIds[tid] = subId
                        }
                        val addr = if (addrIdx >= 0) cursor.getString(addrIdx).orEmpty().trim() else ""
                        if (addr.isNotEmpty()) {
                            latestAddresses[tid] = addr
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed scanning SMS summary index", t)
        }

        try {
            resolver.query(
                Telephony.Mms.CONTENT_URI,
                arrayOf(
                    Telephony.Mms.THREAD_ID,
                    Telephony.Mms.DATE,
                    Telephony.Mms.MESSAGE_BOX,
                    Telephony.Mms.READ,
                    Telephony.Mms.SUBSCRIPTION_ID,
                    Telephony.Mms.MESSAGE_TYPE,
                ),
                null,
                null,
                "${Telephony.Mms.DATE} DESC",
            )?.use { cursor ->
                mmsQueryOk = true
                val threadIdx = cursor.getColumnIndex(Telephony.Mms.THREAD_ID)
                val dateIdx = cursor.getColumnIndex(Telephony.Mms.DATE)
                val boxIdx = cursor.getColumnIndex(Telephony.Mms.MESSAGE_BOX)
                val readIdx = cursor.getColumnIndex(Telephony.Mms.READ)
                val subIdx = cursor.getColumnIndex(Telephony.Mms.SUBSCRIPTION_ID)
                val msgTypeIdx = cursor.getColumnIndex(Telephony.Mms.MESSAGE_TYPE)

                while (cursor.moveToNext()) {
                    val tid = if (threadIdx >= 0) cursor.getLong(threadIdx) else continue
                    val msgBox = if (boxIdx >= 0) cursor.getInt(boxIdx) else Telephony.Mms.MESSAGE_BOX_INBOX
                    if (msgBox == Telephony.Mms.MESSAGE_BOX_DRAFTS) continue
                    val msgType = if (msgTypeIdx >= 0) cursor.getInt(msgTypeIdx) else 0
                    if (isIgnoredMmsControlType(msgType)) continue
                    hasAnyMessages = true

                    val isRead = if (readIdx >= 0) cursor.getInt(readIdx) == 1 else true
                    if (!isRead && msgBox == Telephony.Mms.MESSAGE_BOX_INBOX) {
                        unreadCounts[tid] = (unreadCounts[tid] ?: 0) + 1
                    }

                    val dateMillis = if (dateIdx >= 0) normalizeTimestampMillis(cursor.getLong(dateIdx)) else 0L
                    val existingDate = latestTimestamps[tid] ?: Long.MIN_VALUE
                    if (dateMillis > existingDate) {
                        latestTimestamps[tid] = dateMillis
                        latestIsOutgoing[tid] = msgBox != Telephony.Mms.MESSAGE_BOX_INBOX
                        val subId = if (subIdx >= 0) cursor.getInt(subIdx) else SubscriptionManager.INVALID_SUBSCRIPTION_ID
                        if (SubscriptionManager.isValidSubscriptionId(subId)) {
                            latestSubIds[tid] = subId
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed scanning MMS summary index", t)
        }

        return ThreadSummaryIndex(
            unreadCounts = unreadCounts,
            latestSubIds = latestSubIds,
            latestIsOutgoing = latestIsOutgoing,
            latestAddresses = latestAddresses,
            hasAnyMessages = hasAnyMessages,
            unreadQuerySucceeded = smsQueryOk || mmsQueryOk,
        )
    }

    private fun loadConversationsFromThreadsTable(
        summaries: ThreadSummaryIndex,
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
            val cursor = resolver.query(
                CONVERSATIONS_SIMPLE_URI,
                projection,
                "${Telephony.Threads.MESSAGE_COUNT} > 0",
                null,
                "${Telephony.Threads.DATE} DESC",
            ) ?: return null

            cursor.use { c ->
                val idIdx = c.getColumnIndex(Telephony.Threads._ID)
                val dateIdx = c.getColumnIndex(Telephony.Threads.DATE)
                val countIdx = c.getColumnIndex(Telephony.Threads.MESSAGE_COUNT)
                val recipIdx = c.getColumnIndex(Telephony.Threads.RECIPIENT_IDS)
                val snippetIdx = c.getColumnIndex(Telephony.Threads.SNIPPET)
                val snippetCsIdx = c.getColumnIndex(Telephony.Threads.SNIPPET_CHARSET)
                val readIdx = c.getColumnIndex(Telephony.Threads.READ)
                val attachIdx = c.getColumnIndex(Telephony.Threads.HAS_ATTACHMENT)

                while (c.moveToNext()) {
                    val threadId = if (idIdx >= 0) c.getLong(idIdx) else continue
                    val rawDate = if (dateIdx >= 0) c.getLong(dateIdx) else 0L
                    val dateMillis = normalizeTimestampMillis(rawDate)
                    val msgCount = if (countIdx >= 0) c.getInt(countIdx) else 0
                    val recipientIds = if (recipIdx >= 0) c.getString(recipIdx).orEmpty().trim() else ""
                    val snippetRawStr = if (snippetIdx >= 0) c.getString(snippetIdx).orEmpty() else ""
                    val snippetCs = if (snippetCsIdx >= 0) c.getInt(snippetCsIdx) else 0
                    val snippetRaw = decodeMmsEncodedString(snippetRawStr, snippetCs)
                    val threadRead = if (readIdx >= 0) c.getInt(readIdx) else 1
                    val hasAttachment = if (attachIdx >= 0) c.getInt(attachIdx) > 0 else false

                    val addresses = recipientIds
                        .split(WHITESPACE_REGEX)
                        .filter { it.isNotBlank() }
                        .mapNotNull { idStr -> canonicalMap[idStr.toLongOrNull()] }
                    val address = addresses.joinToString(", ").ifBlank {
                        summaries.latestAddresses[threadId]
                            ?.takeIf { it.isNotBlank() }
                            ?: resolveThreadAddressFallback(threadId)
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
                    val unreadCount = if (summaries.unreadQuerySucceeded) {
                        summaries.unreadCounts[threadId] ?: 0
                    } else {
                        if (threadRead == 0) 1 else 0
                    }
                    val latestOutgoing = summaries.latestIsOutgoing[threadId] ?: false
                    val detectedOtp = if (!latestOutgoing) OtpDetector.extractCode(snippet) else null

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
                            subId = summaries.latestSubIds[threadId] ?: SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                        )
                    )
                }
            }
            items
        } catch (t: Throwable) {
            Log.w(TAG, "simple=true conversations query unavailable, falling back to SMS/MMS grouping", t)
            null
        }
    }

    private fun loadConversationsFallbackFromSmsAndMms(
        summaries: ThreadSummaryIndex,
    ): List<ConversationItem> {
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
                    val type = if (typeIdx >= 0) cursor.getInt(typeIdx) else Telephony.Sms.MESSAGE_TYPE_INBOX
                    if (type == Telephony.Sms.MESSAGE_TYPE_DRAFT) continue
                    counts[threadId] = (counts[threadId] ?: 0) + 1
                    if (grouped.containsKey(threadId)) continue

                    val address = if (addrIdx >= 0) cursor.getString(addrIdx).orEmpty() else ""
                    val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else ""
                    val dateMillis = if (dateIdx >= 0) normalizeTimestampMillis(cursor.getLong(dateIdx)) else 0L
                    val isRead = if (readIdx >= 0) cursor.getInt(readIdx) == 1 else true
                    val subId = if (subIdx >= 0) cursor.getInt(subIdx) else SubscriptionManager.INVALID_SUBSCRIPTION_ID
                    val contact = resolveContactInfo(address)

                    grouped[threadId] = ConversationItem(
                        threadId = threadId,
                        address = address,
                        recipientIds = "",
                        contactName = contact.name,
                        contactPhotoUri = contact.photoUri,
                        snippet = body,
                        dateMillis = dateMillis,
                        unreadCount = summaries.unreadCounts[threadId] ?: if (!isRead && type == Telephony.Sms.MESSAGE_TYPE_INBOX) 1 else 0,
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

        // Also merge MMS threads in fallback mode so MMS-only threads are never lost
        try {
            resolver.query(
                Telephony.Mms.CONTENT_URI,
                arrayOf(
                    Telephony.Mms._ID,
                    Telephony.Mms.THREAD_ID,
                    Telephony.Mms.DATE,
                    Telephony.Mms.MESSAGE_BOX,
                    Telephony.Mms.MESSAGE_TYPE,
                    Telephony.Mms.SUBSCRIPTION_ID,
                    Telephony.Mms.SUBJECT,
                    Telephony.Mms.SUBJECT_CHARSET,
                ),
                null,
                null,
                "${Telephony.Mms.DATE} DESC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(Telephony.Mms._ID)
                val threadIdx = cursor.getColumnIndex(Telephony.Mms.THREAD_ID)
                val dateIdx = cursor.getColumnIndex(Telephony.Mms.DATE)
                val boxIdx = cursor.getColumnIndex(Telephony.Mms.MESSAGE_BOX)
                val typeIdx = cursor.getColumnIndex(Telephony.Mms.MESSAGE_TYPE)
                val subIdx = cursor.getColumnIndex(Telephony.Mms.SUBSCRIPTION_ID)
                val subjIdx = cursor.getColumnIndex(Telephony.Mms.SUBJECT)
                val subjCsIdx = cursor.getColumnIndex(Telephony.Mms.SUBJECT_CHARSET)

                while (cursor.moveToNext()) {
                    val mmsId = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val threadId = if (threadIdx >= 0) cursor.getLong(threadIdx) else continue
                    val msgBox = if (boxIdx >= 0) cursor.getInt(boxIdx) else Telephony.Mms.MESSAGE_BOX_INBOX
                    if (msgBox == Telephony.Mms.MESSAGE_BOX_DRAFTS) continue
                    val msgType = if (typeIdx >= 0) cursor.getInt(typeIdx) else 0
                    if (isIgnoredMmsControlType(msgType)) continue

                    counts[threadId] = (counts[threadId] ?: 0) + 1
                    val dateMillis = if (dateIdx >= 0) normalizeTimestampMillis(cursor.getLong(dateIdx)) else 0L
                    val existing = grouped[threadId]
                    if (existing != null && existing.dateMillis >= dateMillis) continue

                    val rawSubj = if (subjIdx >= 0) cursor.getString(subjIdx).orEmpty() else ""
                    val subjCs = if (subjCsIdx >= 0) cursor.getInt(subjCsIdx) else 0
                    val subject = decodeMmsEncodedString(rawSubj, subjCs)
                    val address = existing?.address?.takeIf { it.isNotBlank() }
                        ?: resolveMmsSenderAddress(mmsId).ifBlank { resolveThreadAddressFallback(threadId) }
                    val contact = resolveContactInfo(address)
                    val subId = if (subIdx >= 0) cursor.getInt(subIdx) else SubscriptionManager.INVALID_SUBSCRIPTION_ID
                    val snippet = subject.ifBlank { context.getString(R.string.mms_attachment_label) }

                    grouped[threadId] = ConversationItem(
                        threadId = threadId,
                        address = address,
                        recipientIds = "",
                        contactName = contact.name,
                        contactPhotoUri = contact.photoUri,
                        snippet = snippet,
                        dateMillis = dateMillis,
                        unreadCount = summaries.unreadCounts[threadId] ?: 0,
                        messageCount = counts[threadId] ?: 1,
                        detectedOtp = if (msgBox == Telephony.Mms.MESSAGE_BOX_INBOX) OtpDetector.extractCode(snippet) else null,
                        isMms = true,
                        subId = subId,
                    )
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Fallback MMS merge failed", t)
        }

        return grouped.values
            .map { item -> item.copy(messageCount = counts[item.threadId] ?: item.messageCount) }
            .sortedByDescending { it.dateMillis }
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
        if (threadId < 0L) return ""

        // 1. Check SMS table (never use LIMIT in sortOrder — strict SQLiteQueryBuilder rejects it)
        try {
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS),
                "${Telephony.Sms.THREAD_ID} = ?",
                arrayOf(threadId.toString()),
                "${Telephony.Sms.DATE} DESC",
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val addr = cursor.getString(0).orEmpty().trim()
                    if (addr.isNotEmpty()) return addr
                }
            }
        } catch (_: Throwable) {
        }

        // 2. Check threads.recipient_ids -> canonical-addresses
        try {
            val canonicalMap = loadCanonicalAddressMap()
            resolver.query(
                CONVERSATIONS_SIMPLE_URI,
                arrayOf(Telephony.Threads.RECIPIENT_IDS),
                "${Telephony.Threads._ID} = ?",
                arrayOf(threadId.toString()),
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val recipientIds = cursor.getString(0).orEmpty().trim()
                    val resolved = recipientIds
                        .split(WHITESPACE_REGEX)
                        .filter { it.isNotBlank() }
                        .mapNotNull { canonicalMap[it.toLongOrNull()] }
                        .joinToString(", ")
                    if (resolved.isNotBlank()) return resolved
                }
            }
        } catch (_: Throwable) {
        }

        // 3. Check MMS table + addr table for MMS-only threads
        try {
            resolver.query(
                Telephony.Mms.CONTENT_URI,
                arrayOf(Telephony.Mms._ID),
                "${Telephony.Mms.THREAD_ID} = ?",
                arrayOf(threadId.toString()),
                "${Telephony.Mms.DATE} DESC",
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val mmsId = cursor.getLong(0)
                    val addr = resolveMmsSenderAddress(mmsId)
                    if (addr.isNotBlank()) return addr
                }
            }
        } catch (_: Throwable) {
        }

        return ""
    }

    /**
     * Looks up an existing thread ID for [address] without creating an empty ghost thread
     * in TelephonyProvider. Returns -1L if no thread currently exists.
     */
    fun findExistingThreadIdByAddress(address: String): Long {
        if (!hasSmsPermission()) return -1L
        val recipients = address
            .split(',', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (recipients.isEmpty()) return -1L

        val canonicalMap = loadCanonicalAddressMap()
        if (canonicalMap.isNotEmpty() && recipients.size == 1) {
            val target = recipients.first()
            val matchingCanonicalIds = HashSet<String>()
            for ((id, addr) in canonicalMap) {
                if (addressesMatch(target, addr)) {
                    matchingCanonicalIds.add(id.toString())
                }
            }
            if (matchingCanonicalIds.isNotEmpty()) {
                try {
                    resolver.query(
                        CONVERSATIONS_SIMPLE_URI,
                        arrayOf(Telephony.Threads._ID, Telephony.Threads.RECIPIENT_IDS),
                        null,
                        null,
                        "${Telephony.Threads.DATE} DESC",
                    )?.use { cursor ->
                        while (cursor.moveToNext()) {
                            val tid = cursor.getLong(0)
                            val recipIds = cursor.getString(1).orEmpty().trim()
                            if (recipIds in matchingCanonicalIds) {
                                return tid
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }
        }

        // Fallback: scan SMS table for matching address
        if (recipients.size == 1) {
            val target = recipients.first()
            try {
                resolver.query(
                    Telephony.Sms.CONTENT_URI,
                    arrayOf(Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS),
                    null,
                    null,
                    "${Telephony.Sms.DATE} DESC",
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val addr = cursor.getString(1).orEmpty()
                        if (addressesMatch(target, addr)) {
                            return cursor.getLong(0)
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }

        return -1L
    }

    private fun addressesMatch(a: String, b: String): Boolean {
        val cleanA = a.trim()
        val cleanB = b.trim()
        if (cleanA.isEmpty() || cleanB.isEmpty()) return false
        if (cleanA.equals(cleanB, ignoreCase = true)) return true
        val normA = sanitizeRecipientForSend(cleanA)
        val normB = sanitizeRecipientForSend(cleanB)
        if (normA.equals(normB, ignoreCase = true)) return true
        return runCatching { PhoneNumberUtils.compare(context, normA, normB) }.getOrDefault(false)
    }

    suspend fun loadMessagesForThread(threadId: Long): List<ChatMessage> = withContext(Dispatchers.IO) {
        if (!hasSmsPermission() || threadId < 0L) return@withContext emptyList()

        val messages = ArrayList<ChatMessage>()
        loadSmsMessagesForThread(threadId, messages)
        loadMmsMessagesForThread(threadId, messages)
        messages.sortWith(compareBy<ChatMessage> { it.dateMillis }.thenBy { it.id })
        messages
    }

    /**
     * Loads up to [limit] recent unread incoming SMS messages for a thread so MessagingStyle
     * notifications display full multi-message conversation context.
     */
    fun loadRecentUnreadMessagesForNotification(
        threadId: Long,
        limit: Int = 6,
    ): List<NotificationMessageEntry> {
        if (!hasSmsPermission() || threadId < 0L) return emptyList()
        val list = ArrayList<NotificationMessageEntry>()
        try {
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.ADDRESS),
                "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0 AND ${Telephony.Sms.TYPE} = ${Telephony.Sms.MESSAGE_TYPE_INBOX}",
                arrayOf(threadId.toString()),
                "${Telephony.Sms.DATE} DESC",
            )?.use { cursor ->
                while (cursor.moveToNext() && list.size < limit) {
                    val body = cursor.getString(0).orEmpty()
                    val dateMillis = normalizeTimestampMillis(cursor.getLong(1))
                    val address = cursor.getString(2).orEmpty()
                    if (body.isNotBlank()) {
                        list.add(NotificationMessageEntry(body, dateMillis, address))
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed loading unread notification history for thread $threadId", t)
        }
        return list.asReversed()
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
                    val subId = if (subIdx >= 0) cursor.getInt(subIdx) else SubscriptionManager.INVALID_SUBSCRIPTION_ID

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
            Telephony.Mms.MESSAGE_TYPE,
            Telephony.Mms.CONTENT_LOCATION,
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
                val msgTypeIdx = cursor.getColumnIndex(Telephony.Mms.MESSAGE_TYPE)
                val ctLocIdx = cursor.getColumnIndex(Telephony.Mms.CONTENT_LOCATION)

                while (cursor.moveToNext()) {
                    val mmsId = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val rawDate = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                    // Telephony.Mms stores epoch seconds -> multiply by 1000L
                    val dateMillis = normalizeTimestampMillis(rawDate)
                    val msgBox = if (boxIdx >= 0) cursor.getInt(boxIdx) else Telephony.Mms.MESSAGE_BOX_INBOX
                    if (msgBox == Telephony.Mms.MESSAGE_BOX_DRAFTS) continue

                    val msgType = if (msgTypeIdx >= 0) cursor.getInt(msgTypeIdx) else 0
                    if (isIgnoredMmsControlType(msgType)) continue

                    val isNotificationPlaceholder = msgType == MMS_TYPE_NOTIFICATION_IND
                    val contentLocation = if (ctLocIdx >= 0) cursor.getString(ctLocIdx) else null
                    val isRead = if (readIdx >= 0) cursor.getInt(readIdx) == 1 else true
                    val subId = if (subIdx >= 0) cursor.getInt(subIdx) else SubscriptionManager.INVALID_SUBSCRIPTION_ID
                    val rawSubject = if (subjIdx >= 0) cursor.getString(subjIdx).orEmpty() else ""
                    val subjCs = if (subjCsIdx >= 0) cursor.getInt(subjCsIdx) else 0
                    val subject = decodeMmsEncodedString(rawSubject, subjCs)

                    val parts = if (isNotificationPlaceholder) emptyList() else loadMmsParts(mmsId)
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

                    val senderAddr = resolveMmsSenderAddress(mmsId)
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
                            address = senderAddr,
                            body = textBody,
                            dateMillis = dateMillis,
                            isOutgoing = isOutgoing,
                            status = status,
                            isMms = true,
                            mmsParts = parts,
                            isMmsNotificationPlaceholder = isNotificationPlaceholder,
                            mmsContentLocation = contentLocation,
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

    fun loadMmsMessageByUri(mmsUri: Uri): ChatMessage? {
        if (!hasSmsPermission()) return null
        return try {
            val mmsId = ContentUris.parseId(mmsUri)
            resolver.query(
                mmsUri,
                arrayOf(
                    Telephony.Mms.THREAD_ID,
                    Telephony.Mms.DATE,
                    Telephony.Mms.MESSAGE_BOX,
                    Telephony.Mms.READ,
                    Telephony.Mms.SUBSCRIPTION_ID,
                    Telephony.Mms.SUBJECT,
                    Telephony.Mms.SUBJECT_CHARSET,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return null
                val threadId = cursor.getLong(0)
                val dateMillis = normalizeTimestampMillis(cursor.getLong(1))
                val msgBox = cursor.getInt(2)
                val isRead = cursor.getInt(3) == 1
                val subId = cursor.getInt(4)
                val subject = decodeMmsEncodedString(cursor.getString(5).orEmpty(), cursor.getInt(6))
                val parts = loadMmsParts(mmsId)
                val textBody = buildString {
                    if (subject.isNotBlank()) append(subject)
                    for (part in parts) {
                        if (part.isText && !part.text.isNullOrBlank()) {
                            if (isNotEmpty()) append('\n')
                            append(part.text)
                        }
                    }
                }
                val sender = resolveMmsSenderAddress(mmsId).ifBlank { resolveThreadAddressFallback(threadId) }
                val isOutgoing = msgBox != Telephony.Mms.MESSAGE_BOX_INBOX
                ChatMessage(
                    id = mmsId,
                    threadId = threadId,
                    address = sender,
                    body = textBody,
                    dateMillis = dateMillis,
                    isOutgoing = isOutgoing,
                    status = if (isOutgoing) MessageStatus.SENT else MessageStatus.RECEIVED,
                    isMms = true,
                    mmsParts = parts,
                    detectedOtp = if (!isOutgoing) OtpDetector.extractCode(textBody) else null,
                    subId = subId,
                    isRead = isRead,
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed loading MMS by URI $mmsUri", t)
            null
        }
    }

    private fun resolveMmsSenderAddress(mmsId: Long): String {
        val addrUri = Uri.parse("content://mms/$mmsId/addr")
        return try {
            resolver.query(
                addrUri,
                arrayOf(Telephony.Mms.Addr.ADDRESS, Telephony.Mms.Addr.TYPE),
                null,
                null,
                null,
            )?.use { cursor ->
                var fallback = ""
                while (cursor.moveToNext()) {
                    val addr = cursor.getString(0)?.trim().orEmpty()
                    val type = cursor.getInt(1)
                    if (addr.isEmpty() || addr.equals(MMS_INSERT_ADDRESS_TOKEN, ignoreCase = true)) {
                        continue
                    }
                    if (type == MMS_ADDR_TYPE_FROM) {
                        return addr
                    }
                    if (fallback.isEmpty()) fallback = addr
                }
                fallback
            }.orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    private fun loadMmsParts(mmsId: Long): List<MmsPart> {
        val parts = ArrayList<MmsPart>()
        val msgPartUri = Uri.parse("content://mms/$mmsId/part")
        try {
            resolver.query(
                msgPartUri,
                arrayOf("_id", "ct", "text", "_data", "name", "fn", "cl"),
                null,
                null,
                null,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex("_id")
                val ctIdx = cursor.getColumnIndex("ct")
                val textIdx = cursor.getColumnIndex("text")
                val dataIdx = cursor.getColumnIndex("_data")
                val nameIdx = cursor.getColumnIndex("name")
                val fnIdx = cursor.getColumnIndex("fn")
                val clIdx = cursor.getColumnIndex("cl")

                while (cursor.moveToNext()) {
                    val partId = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val ct = if (ctIdx >= 0) cursor.getString(ctIdx).orEmpty() else continue
                    if (ct.equals("application/smil", ignoreCase = true)) continue

                    val partUri = ContentUris.withAppendedId(MMS_PART_URI, partId)
                    val inlineText = if (textIdx >= 0) cursor.getString(textIdx) else null
                    val dataPath = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                    val fileName = sequenceOf(
                        if (fnIdx >= 0) cursor.getString(fnIdx) else null,
                        if (nameIdx >= 0) cursor.getString(nameIdx) else null,
                        if (clIdx >= 0) cursor.getString(clIdx) else null,
                    ).firstOrNull { !it.isNullOrBlank() }?.trim()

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
                            fileName = fileName,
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

    /**
     * Persists an M-Notification.ind (MESSAGE_TYPE = 130) placeholder row into Telephony.Mms.Inbox
     * BEFORE attempting download so that if carrier download fails, the "Tap to download MMS"
     * bubble reliably appears in the conversation thread and supports manual retry.
     */
    fun insertMmsNotificationPlaceholder(
        sender: String,
        contentLocation: String,
        subject: String,
        subId: Int,
        transactionId: String = "",
    ): Pair<Uri?, Long> {
        val cleanSender = sender.trim()
        val threadId = if (cleanSender.isNotEmpty()) getOrCreateThreadId(cleanSender) else -1L
        if (!isDefaultSmsApp()) return Pair(null, threadId)
        return runCatching {
            val txId = transactionId.ifBlank {
                "N${UUID.randomUUID().toString().replace("-", "").take(12)}"
            }
            val values = ContentValues().apply {
                if (threadId >= 0L) put(Telephony.Mms.THREAD_ID, threadId)
                put(Telephony.Mms.DATE, System.currentTimeMillis() / 1000L)
                put(Telephony.Mms.MESSAGE_BOX, Telephony.Mms.MESSAGE_BOX_INBOX)
                put(Telephony.Mms.MESSAGE_TYPE, MMS_TYPE_NOTIFICATION_IND)
                put(Telephony.Mms.MMS_VERSION, 18)
                put(Telephony.Mms.CONTENT_LOCATION, contentLocation.trim())
                put(Telephony.Mms.TRANSACTION_ID, txId)
                put(Telephony.Mms.READ, 0)
                put(Telephony.Mms.SEEN, 0)
                if (subject.isNotBlank()) {
                    put(Telephony.Mms.SUBJECT, subject.trim())
                    put(Telephony.Mms.SUBJECT_CHARSET, CHARSET_UTF8)
                }
                if (SubscriptionManager.isValidSubscriptionId(subId)) {
                    put(Telephony.Mms.SUBSCRIPTION_ID, subId)
                }
            }
            val insertedUri = resolver.insert(Telephony.Mms.Inbox.CONTENT_URI, values)
            if (insertedUri != null) {
                val mmsId = runCatching { ContentUris.parseId(insertedUri) }.getOrDefault(-1L)
                if (mmsId > 0L && cleanSender.isNotEmpty()) {
                    val addrUri = Uri.parse("content://mms/$mmsId/addr")
                    runCatching {
                        resolver.insert(
                            addrUri,
                            ContentValues().apply {
                                put(Telephony.Mms.Addr.ADDRESS, cleanSender)
                                put(Telephony.Mms.Addr.TYPE, MMS_ADDR_TYPE_FROM)
                                put(Telephony.Mms.Addr.CHARSET, CHARSET_UTF8)
                            },
                        )
                    }
                }
                var resolvedTid = threadId
                if (resolvedTid < 0L) {
                    resolvedTid = runCatching {
                        resolver.query(insertedUri, arrayOf(Telephony.Mms.THREAD_ID), null, null, null)?.use { c ->
                            if (c.moveToFirst()) c.getLong(0) else -1L
                        } ?: -1L
                    }.getOrDefault(-1L)
                }
                Pair(insertedUri, resolvedTid)
            } else {
                Pair(null, threadId)
            }
        }.onFailure { t ->
            Log.w(TAG, "Failed inserting MMS notification placeholder", t)
        }.getOrDefault(Pair(null, threadId))
    }

    fun deleteMmsByUri(mmsUri: Uri): Boolean {
        return runCatching {
            resolver.delete(mmsUri, null, null) > 0
        }.getOrDefault(false)
    }

    /**
     * Triggers real carrier MMS download via SmsManager.downloadMultimediaMessage using a
     * FileProvider-backed temp file and explicit FLAG_MUTABLE PendingIntent to MmsDownloadReceiver.
     */
    fun downloadMms(
        contentLocation: String,
        subId: Int,
        senderHint: String = "",
        subjectHint: String = "",
        placeholderUri: Uri? = null,
    ): Boolean {
        val cleanUrl = contentLocation.trim()
        if (cleanUrl.isEmpty()) return false

        ensureMmsAutoPersisting()

        val resolvedSubId = resolveValidSubscriptionId(subId)
        val smsManager = acquireSmsManager(resolvedSubId) ?: return false

        val downloadDir = File(context.cacheDir, "mms_downloads").apply { mkdirs() }
        val tempFile = File(downloadDir, "mms_${UUID.randomUUID()}.pdu")
        if (!runCatching { tempFile.createNewFile() }.getOrDefault(false)) {
            Log.w(TAG, "Could not create temp MMS download file")
            return false
        }

        val contentUri = try {
            FileProvider.getUriForFile(context, MMS_FILE_PROVIDER_AUTHORITY, tempFile)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed building FileProvider URI for MMS download", t)
            tempFile.delete()
            return false
        }

        runCatching {
            context.grantUriPermission(
                "com.android.mms.service",
                contentUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }

        val downloadedIntent = Intent(context, MmsDownloadReceiver::class.java).apply {
            action = MmsDownloadReceiver.ACTION_MMS_DOWNLOADED
            putExtra(MmsDownloadReceiver.EXTRA_TEMP_FILE_PATH, tempFile.absolutePath)
            putExtra(MmsDownloadReceiver.EXTRA_CONTENT_URI, contentUri.toString())
            putExtra(MmsDownloadReceiver.EXTRA_SENDER_HINT, senderHint)
            putExtra(MmsDownloadReceiver.EXTRA_SUBJECT_HINT, subjectHint)
            putExtra(MmsDownloadReceiver.EXTRA_SUB_ID, resolvedSubId)
            if (placeholderUri != null) {
                putExtra(MmsDownloadReceiver.EXTRA_PLACEHOLDER_URI, placeholderUri.toString())
            }
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCodeSeed.incrementAndGet(),
            downloadedIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )

        return try {
            smsManager.downloadMultimediaMessage(
                context,
                cleanUrl,
                contentUri,
                null,
                pendingIntent,
            )
            true
        } catch (t: Throwable) {
            Log.e(TAG, "SmsManager.downloadMultimediaMessage failed for $cleanUrl", t)
            tempFile.delete()
            false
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

            val orientation = runCatching {
                resolver.openInputStream(uri)?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                }
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val rawDecoded = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
            val decoded = rawDecoded?.let { MmsPduBuilder.applyExifOrientation(it, orientation ?: ExifInterface.ORIENTATION_NORMAL) }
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
                .map { sanitizeRecipientForSend(it) }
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

    fun isAskEveryTimeSmsSim(): Boolean {
        val defaultSmsSubId = SubscriptionManager.getDefaultSmsSubscriptionId()
        return !SubscriptionManager.isValidSubscriptionId(defaultSmsSubId)
    }

    fun resolveValidSubscriptionId(requestedSubId: Int): Int {
        if (SubscriptionManager.isValidSubscriptionId(requestedSubId)) {
            return requestedSubId
        }
        val defaultSmsSub = SubscriptionManager.getDefaultSmsSubscriptionId()
        if (SubscriptionManager.isValidSubscriptionId(defaultSmsSub)) {
            return defaultSmsSub
        }
        val defaultSub = SubscriptionManager.getDefaultSubscriptionId()
        if (SubscriptionManager.isValidSubscriptionId(defaultSub)) {
            return defaultSub
        }
        val firstActive = getActiveSims().firstOrNull()?.subscriptionId
        if (firstActive != null && SubscriptionManager.isValidSubscriptionId(firstActive)) {
            return firstActive
        }
        return SubscriptionManager.INVALID_SUBSCRIPTION_ID
    }

    private fun acquireSmsManager(resolvedSubId: Int): SmsManager? {
        val baseManager = context.getSystemService(SmsManager::class.java) ?: return null
        return if (SubscriptionManager.isValidSubscriptionId(resolvedSubId)) {
            baseManager.createForSubscriptionId(resolvedSubId)
        } else {
            baseManager
        }
    }

    /**
     * Strips formatting characters (spaces, hyphens, parentheses, BiDi control marks) from
     * phone-like numbers while leaving alphanumeric sender IDs untouched.
     */
    fun sanitizeRecipientForSend(rawAddress: String): String {
        val trimmed = rawAddress.filterNot { it in BIDI_AND_FORMAT_CHARS }.trim()
        if (trimmed.isEmpty()) return ""
        val hasLetters = trimmed.any { it.isLetter() }
        if (hasLetters) return trimmed

        val sb = StringBuilder(trimmed.length)
        for ((idx, ch) in trimmed.withIndex()) {
            when {
                ch.isDigit() -> sb.append(ch)
                ch == '+' && sb.isEmpty() -> sb.append(ch)
                ch == '*' || ch == '#' -> sb.append(ch)
                idx == 0 && ch == '+' -> sb.append(ch)
            }
        }
        return sb.toString().ifBlank { trimmed }
    }

    suspend fun sendMms(
        destinationAddress: String,
        body: String,
        imageUri: Uri?,
        subId: Int,
        retryMmsId: Long? = null,
    ): SendSmsOutcome = sendMmsInternal(
        destinationAddress = destinationAddress,
        body = body,
        imageUris = listOfNotNull(imageUri),
        subId = subId,
        retryMmsId = retryMmsId,
    )

    suspend fun sendMms(
        destinationAddress: String,
        body: String,
        imageUris: List<Uri>,
        subId: Int,
        retryMmsId: Long? = null,
    ): SendSmsOutcome = sendMmsInternal(
        destinationAddress = destinationAddress,
        body = body,
        imageUris = imageUris,
        subId = subId,
        retryMmsId = retryMmsId,
    )

    private suspend fun sendMmsInternal(
        destinationAddress: String,
        body: String,
        imageUris: List<Uri>,
        subId: Int,
        retryMmsId: Long? = null,
    ): SendSmsOutcome = withContext(Dispatchers.IO) {
        if (!hasSendSmsPermission()) {
            return@withContext SendSmsOutcome(
                threadId = -1L,
                messageUri = null,
                persistedRow = false,
                error = SecurityException("SEND_SMS permission not granted"),
            )
        }

        val recipients = destinationAddress
            .split(',', ';')
            .map { sanitizeRecipientForSend(it) }
            .filter { it.isNotEmpty() }
            .distinct()
        if (recipients.isEmpty()) {
            return@withContext SendSmsOutcome(
                threadId = -1L,
                messageUri = null,
                persistedRow = false,
                error = IllegalArgumentException("Invalid recipient"),
            )
        }

        val limitedUris = imageUris.take(MmsPduBuilder.MAX_MMS_ATTACHMENTS)
        val jpegParts = if (limitedUris.isNotEmpty()) {
            MmsPduBuilder.compressImagesForMms(context, limitedUris)
        } else {
            emptyList()
        }
        if (limitedUris.isNotEmpty() && jpegParts.isEmpty()) {
            return@withContext SendSmsOutcome(
                threadId = -1L,
                messageUri = null,
                persistedRow = false,
                error = IllegalStateException("Failed compressing image for MMS"),
            )
        }
        if (jpegParts.isEmpty() && body.trim().isEmpty()) {
            return@withContext SendSmsOutcome(
                threadId = -1L,
                messageUri = null,
                persistedRow = false,
                error = IllegalArgumentException("Empty MMS payload"),
            )
        }

        val resolvedSubId = resolveValidSubscriptionId(subId)
        val smsManager = acquireSmsManager(resolvedSubId)
            ?: return@withContext SendSmsOutcome(
                threadId = -1L,
                messageUri = null,
                persistedRow = false,
                error = IllegalStateException("SmsManager unavailable"),
            )

        val txId = "T${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val pduBytes = MmsPduBuilder.buildSendReqPdu(
            recipients = recipients,
            textBody = body.trim().takeIf { it.isNotEmpty() },
            jpegParts = jpegParts,
            transactionId = txId,
        )

        val pduDir = File(context.cacheDir, "mms_downloads").apply { mkdirs() }
        val tempFile = File(pduDir, "mms_send_${UUID.randomUUID()}.pdu")
        val contentUri = try {
            tempFile.writeBytes(pduBytes)
            FileProvider.getUriForFile(context, MMS_FILE_PROVIDER_AUTHORITY, tempFile)
        } catch (t: Throwable) {
            tempFile.delete()
            return@withContext SendSmsOutcome(-1L, null, false, t)
        }

        val threadId = runCatching {
            Telephony.Threads.getOrCreateThreadId(context, recipients.toSet())
        }.getOrDefault(-1L)

        var persistedMmsUri: Uri? = null
        if (isDefaultSmsApp()) {
            if (retryMmsId != null && retryMmsId > 0L) {
                val existingUri = ContentUris.withAppendedId(Telephony.Mms.CONTENT_URI, retryMmsId)
                val updated = runCatching {
                    val values = ContentValues().apply {
                        put(Telephony.Mms.MESSAGE_BOX, Telephony.Mms.MESSAGE_BOX_OUTBOX)
                        put(Telephony.Mms.DATE, System.currentTimeMillis() / 1000L)
                        put(Telephony.Mms.TRANSACTION_ID, txId)
                        if (SubscriptionManager.isValidSubscriptionId(resolvedSubId)) {
                            put(Telephony.Mms.SUBSCRIPTION_ID, resolvedSubId)
                        }
                    }
                    resolver.update(existingUri, values, null, null) > 0
                }.getOrDefault(false)
                if (updated) {
                    persistedMmsUri = existingUri
                }
            }
            if (persistedMmsUri == null && threadId >= 0L) {
                persistedMmsUri = persistOutgoingMmsRow(
                    threadId = threadId,
                    recipients = recipients,
                    textBody = body.trim().takeIf { it.isNotEmpty() },
                    jpegParts = jpegParts,
                    subId = resolvedSubId,
                    transactionId = txId,
                )
            }
        }

        runCatching {
            context.grantUriPermission(
                "com.android.mms.service",
                contentUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }

        val sentIntent = Intent(context, MmsSentReceiver::class.java).apply {
            action = MmsSentReceiver.ACTION_MMS_SENT
            putExtra(MmsSentReceiver.EXTRA_TEMP_FILE_PATH, tempFile.absolutePath)
            putExtra(MmsSentReceiver.EXTRA_CONTENT_URI, contentUri.toString())
            if (persistedMmsUri != null) {
                putExtra(MmsSentReceiver.EXTRA_MMS_URI, persistedMmsUri.toString())
            }
        }
        val sentPendingIntent = PendingIntent.getBroadcast(
            context,
            requestCodeSeed.incrementAndGet(),
            sentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )

        try {
            smsManager.sendMultimediaMessage(
                context,
                contentUri,
                null,
                null,
                sentPendingIntent,
            )
            SendSmsOutcome(
                threadId = threadId,
                messageUri = persistedMmsUri,
                persistedRow = persistedMmsUri != null,
            )
        } catch (t: Throwable) {
            Log.e(TAG, "SmsManager.sendMultimediaMessage failed", t)
            tempFile.delete()
            if (persistedMmsUri != null) {
                runCatching {
                    val failedValues = ContentValues().apply {
                        put(Telephony.Mms.MESSAGE_BOX, Telephony.Mms.MESSAGE_BOX_FAILED)
                    }
                    resolver.update(persistedMmsUri, failedValues, null, null)
                }
            }
            SendSmsOutcome(
                threadId = threadId,
                messageUri = persistedMmsUri,
                persistedRow = persistedMmsUri != null,
                error = t,
            )
        }
    }

    private fun persistOutgoingMmsRow(
        threadId: Long,
        recipients: List<String>,
        textBody: String?,
        jpegParts: List<ByteArray>,
        subId: Int,
        transactionId: String,
    ): Uri? {
        return runCatching {
            val totalImageBytes = jpegParts.sumOf { it.size }
            val mmsValues = ContentValues().apply {
                put(Telephony.Mms.THREAD_ID, threadId)
                put(Telephony.Mms.DATE, System.currentTimeMillis() / 1000L)
                put(Telephony.Mms.MESSAGE_BOX, Telephony.Mms.MESSAGE_BOX_OUTBOX)
                put(Telephony.Mms.MESSAGE_TYPE, 128) // M-Send.req
                put(Telephony.Mms.MMS_VERSION, 18) // v1.2
                put(Telephony.Mms.CONTENT_TYPE, "application/vnd.wap.multipart.mixed")
                put(Telephony.Mms.TRANSACTION_ID, transactionId)
                put(Telephony.Mms.READ, 1)
                put(Telephony.Mms.SEEN, 1)
                put(Telephony.Mms.MESSAGE_SIZE, totalImageBytes + (textBody?.length ?: 0))
                if (SubscriptionManager.isValidSubscriptionId(subId)) {
                    put(Telephony.Mms.SUBSCRIPTION_ID, subId)
                }
            }
            val mmsUri = resolver.insert(Telephony.Mms.Outbox.CONTENT_URI, mmsValues)
                ?: return@runCatching null
            val mmsId = ContentUris.parseId(mmsUri)

            val addrUri = Uri.parse("content://mms/$mmsId/addr")
            resolver.insert(
                addrUri,
                ContentValues().apply {
                    put(Telephony.Mms.Addr.ADDRESS, MMS_INSERT_ADDRESS_TOKEN)
                    put(Telephony.Mms.Addr.TYPE, MMS_ADDR_TYPE_FROM)
                    put(Telephony.Mms.Addr.CHARSET, CHARSET_UTF8)
                },
            )
            for (recipient in recipients) {
                resolver.insert(
                    addrUri,
                    ContentValues().apply {
                        put(Telephony.Mms.Addr.ADDRESS, recipient)
                        put(Telephony.Mms.Addr.TYPE, 151) // PduHeaders.TO
                        put(Telephony.Mms.Addr.CHARSET, CHARSET_UTF8)
                    },
                )
            }

            val partBaseUri = Uri.parse("content://mms/$mmsId/part")
            if (!textBody.isNullOrBlank()) {
                resolver.insert(
                    partBaseUri,
                    ContentValues().apply {
                        put(Telephony.Mms.Part.SEQ, 0)
                        put(Telephony.Mms.Part.CONTENT_TYPE, "text/plain")
                        put(Telephony.Mms.Part.CHARSET, CHARSET_UTF8)
                        put(Telephony.Mms.Part.NAME, "text.txt")
                        put(Telephony.Mms.Part.CONTENT_ID, "<text0>")
                        put(Telephony.Mms.Part.TEXT, textBody)
                    },
                )
            }
            jpegParts.forEachIndexed { idx, jpegBytes ->
                if (jpegBytes.isNotEmpty()) {
                    val seq = idx + 1
                    val fileName = "image_$seq.jpg"
                    val imgPartUri = resolver.insert(
                        partBaseUri,
                        ContentValues().apply {
                            put(Telephony.Mms.Part.SEQ, seq)
                            put(Telephony.Mms.Part.CONTENT_TYPE, "image/jpeg")
                            put(Telephony.Mms.Part.NAME, fileName)
                            put(Telephony.Mms.Part.CONTENT_LOCATION, fileName)
                            put(Telephony.Mms.Part.CONTENT_ID, "<image$seq>")
                        },
                    )
                    if (imgPartUri != null) {
                        resolver.openOutputStream(imgPartUri)?.use { out ->
                            out.write(jpegBytes)
                        }
                    }
                }
            }
            mmsUri
        }.onFailure { t ->
            Log.w(TAG, "Failed persisting outgoing MMS row", t)
        }.getOrNull()
    }

    suspend fun sendSms(
        destinationAddress: String,
        body: String,
        subId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
        retryMessageId: Long? = null,
        isDirectReply: Boolean = false,
        replyThreadId: Long = -1L,
        replyDisplayName: String = "",
    ): SendSmsOutcome = withContext(Dispatchers.IO) {
        val cleanAddress = destinationAddress.trim()
        val cleanBody = body.trim()
        if (cleanAddress.isEmpty() || cleanBody.isEmpty()) {
            return@withContext SendSmsOutcome(
                threadId = -1L,
                messageUri = null,
                persistedRow = false,
                error = IllegalArgumentException("Empty address or body"),
            )
        }

        if (!hasSendSmsPermission()) {
            return@withContext SendSmsOutcome(
                threadId = -1L,
                messageUri = null,
                persistedRow = false,
                error = SecurityException("Missing SEND_SMS permission"),
            )
        }

        val resolvedSubId = resolveValidSubscriptionId(subId)
        val smsManager = acquireSmsManager(resolvedSubId)
            ?: return@withContext SendSmsOutcome(
                threadId = -1L,
                messageUri = null,
                persistedRow = false,
                error = IllegalStateException("SmsManager unavailable"),
            )

        val recipients = cleanAddress
            .split(',', ';')
            .map { sanitizeRecipientForSend(it) }
            .filter { it.isNotEmpty() }
        if (recipients.isEmpty()) {
            return@withContext SendSmsOutcome(
                threadId = -1L,
                messageUri = null,
                persistedRow = false,
                error = IllegalArgumentException("Empty address"),
            )
        }

        val canPersistAsDefault = isDefaultSmsApp()
        var lastThreadId = -1L
        var lastMessageUri: Uri? = null
        var anyPersisted = false
        var lastError: Throwable? = null

        for (recipient in recipients) {
            var threadId = getOrCreateThreadId(recipient)
            val messageUri = if (canPersistAsDefault) {
                upsertOutgoingSmsRow(
                    address = recipient,
                    body = cleanBody,
                    threadId = threadId,
                    subId = resolvedSubId,
                    retryMessageId = if (recipients.size == 1) retryMessageId else null,
                )
            } else {
                null
            }

            if (messageUri != null) {
                anyPersisted = true
                lastMessageUri = messageUri
                if (threadId < 0L) {
                    threadId = queryThreadIdForSmsUri(messageUri)
                }
            }
            if (threadId >= 0L) {
                lastThreadId = threadId
            }

            try {
                val parts: ArrayList<String> = smsManager.divideMessage(cleanBody)
                if (parts.isEmpty()) {
                    parts.add(cleanBody)
                }
                val totalParts = parts.size
                val requestDelivery = isDeliveryReportsEnabled()
                val sendToken = sendAttemptSeed.incrementAndGet()
                val sentIntents = ArrayList<PendingIntent>(totalParts)
                val deliveryIntents = if (requestDelivery) ArrayList<PendingIntent>(totalParts) else null

                for (index in 0 until totalParts) {
                    // Explicit Intent + FLAG_MUTABLE is REQUIRED so Telephony can fill in
                    // "errorCode", "pdu", and "format" extras on sent/delivery callbacks!
                    val sentIntent = Intent(context, SmsStatusReceiver::class.java).apply {
                        action = SmsStatusReceiver.ACTION_SMS_SENT
                        putExtra(SmsStatusReceiver.EXTRA_MESSAGE_URI, messageUri?.toString())
                        putExtra(SmsStatusReceiver.EXTRA_PART_INDEX, index)
                        putExtra(SmsStatusReceiver.EXTRA_TOTAL_PARTS, totalParts)
                        putExtra(SmsStatusReceiver.EXTRA_SEND_TOKEN, sendToken)
                        if (isDirectReply) {
                            putExtra(SmsStatusReceiver.EXTRA_IS_DIRECT_REPLY, true)
                            putExtra(SmsStatusReceiver.EXTRA_REPLY_THREAD_ID, if (threadId >= 0L) threadId else replyThreadId)
                            putExtra(SmsStatusReceiver.EXTRA_REPLY_ADDRESS, recipient)
                            putExtra(SmsStatusReceiver.EXTRA_REPLY_DISPLAY_NAME, replyDisplayName)
                        }
                    }
                    sentIntents.add(
                        PendingIntent.getBroadcast(
                            context,
                            requestCodeSeed.incrementAndGet(),
                            sentIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                        )
                    )

                    if (deliveryIntents != null) {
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
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                            )
                        )
                    }
                }

                if (totalParts == 1) {
                    smsManager.sendTextMessage(
                        recipient,
                        null,
                        parts[0],
                        sentIntents[0],
                        deliveryIntents?.get(0),
                    )
                } else {
                    smsManager.sendMultipartTextMessage(
                        recipient,
                        null,
                        parts,
                        sentIntents,
                        deliveryIntents,
                    )
                }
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

        val isMulti = recipients.size > 1
        SendSmsOutcome(
            threadId = if (isMulti) -1L else lastThreadId,
            messageUri = lastMessageUri,
            persistedRow = anyPersisted,
            error = lastError,
            isMultiRecipient = isMulti,
        )
    }

    private fun queryThreadIdForSmsUri(smsUri: Uri): Long {
        return try {
            resolver.query(smsUri, arrayOf(Telephony.Sms.THREAD_ID), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getLong(0) else -1L
            } ?: -1L
        } catch (_: Throwable) {
            -1L
        }
    }

    private fun upsertOutgoingSmsRow(
        address: String,
        body: String,
        threadId: Long,
        subId: Int,
        retryMessageId: Long?,
    ): Uri? {
        val now = System.currentTimeMillis()
        val hasValidSub = SubscriptionManager.isValidSubscriptionId(subId)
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
                val inserted = resolver.insert(Telephony.Sms.Outbox.CONTENT_URI, values)
                // Guard against TelephonyProvider dummy row id=0 when write_sms is denied
                if (inserted != null && runCatching { ContentUris.parseId(inserted) }.getOrDefault(0L) > 0L) {
                    inserted
                } else {
                    null
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to persist outgoing SMS row: ${t.message}")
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

    fun isSmsDelivered(messageUri: Uri): Boolean {
        return try {
            resolver.query(
                messageUri,
                arrayOf(Telephony.Sms.STATUS),
                null,
                null,
                null,
            )?.use { cursor ->
                cursor.moveToFirst() && cursor.getInt(0) == Telephony.Sms.STATUS_COMPLETE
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
                    // Never downgrade an already-DELIVERED row back to STATUS_NONE
                    if (status == Telephony.Sms.STATUS_NONE && isSmsDelivered(messageUri)) {
                        // Preserve STATUS_COMPLETE
                    } else {
                        put(Telephony.Sms.STATUS, status)
                    }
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
        markAsRead: Boolean = false,
    ): Pair<Long, Long> {
        val resolvedAddress = address.trim()
        val threadId = if (resolvedAddress.isNotEmpty()) getOrCreateThreadId(resolvedAddress) else -1L
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, resolvedAddress)
            put(Telephony.Sms.BODY, body)
            put(Telephony.Sms.DATE, timestampMillis)
            if (dateSentMillis > 0L) put(Telephony.Sms.DATE_SENT, dateSentMillis)
            put(Telephony.Sms.READ, if (markAsRead) 1 else 0)
            put(Telephony.Sms.SEEN, if (markAsRead) 1 else 0)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
            if (threadId >= 0L) put(Telephony.Sms.THREAD_ID, threadId)
            if (SubscriptionManager.isValidSubscriptionId(subId)) {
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

        val messageId = insertedUri?.let { runCatching { ContentUris.parseId(it) }.getOrDefault(-1L) } ?: -1L
        var resolvedThreadId = threadId
        if (resolvedThreadId < 0L && insertedUri != null) {
            resolvedThreadId = queryThreadIdForSmsUri(insertedUri)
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
        try {
            val threadUri = ContentUris.withAppendedId(Telephony.Threads.CONTENT_URI, threadId)
            resolver.update(threadUri, values, null, null)
        } catch (_: Throwable) {
        }
        MessageNotificationManager.cancelThreadNotifications(context, threadId)
    }

    suspend fun markThreadsAsRead(threadIds: Collection<Long>): Boolean = withContext(Dispatchers.IO) {
        if (!isDefaultSmsApp()) return@withContext false
        for (threadId in threadIds) {
            markThreadAsReadSync(threadId)
        }
        true
    }

    suspend fun markThreadAsUnread(threadId: Long): Boolean = withContext(Dispatchers.IO) {
        if (threadId < 0L || !isDefaultSmsApp()) return@withContext false
        var latestSmsId = -1L
        var latestSmsDate = Long.MIN_VALUE
        try {
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.DATE),
                "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.TYPE} = ${Telephony.Sms.MESSAGE_TYPE_INBOX}",
                arrayOf(threadId.toString()),
                "${Telephony.Sms.DATE} DESC",
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    latestSmsId = cursor.getLong(0)
                    latestSmsDate = normalizeTimestampMillis(cursor.getLong(1))
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "markThreadAsUnread SMS query failed for $threadId", t)
        }

        var latestMmsId = -1L
        var latestMmsDate = Long.MIN_VALUE
        try {
            resolver.query(
                Telephony.Mms.CONTENT_URI,
                arrayOf(Telephony.Mms._ID, Telephony.Mms.DATE),
                "${Telephony.Mms.THREAD_ID} = ? AND ${Telephony.Mms.MESSAGE_BOX} = ${Telephony.Mms.MESSAGE_BOX_INBOX}",
                arrayOf(threadId.toString()),
                "${Telephony.Mms.DATE} DESC",
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    latestMmsId = cursor.getLong(0)
                    latestMmsDate = normalizeTimestampMillis(cursor.getLong(1))
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "markThreadAsUnread MMS query failed for $threadId", t)
        }

        val updated = when {
            latestSmsId >= 0L && latestSmsDate >= latestMmsDate -> {
                runCatching {
                    val values = ContentValues().apply {
                        put(Telephony.Sms.READ, 0)
                        put(Telephony.Sms.SEEN, 0)
                    }
                    resolver.update(
                        ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, latestSmsId),
                        values,
                        null,
                        null,
                    ) > 0
                }.getOrDefault(false)
            }
            latestMmsId >= 0L -> {
                runCatching {
                    val values = ContentValues().apply {
                        put(Telephony.Mms.READ, 0)
                        put(Telephony.Mms.SEEN, 0)
                    }
                    resolver.update(
                        ContentUris.withAppendedId(Telephony.Mms.CONTENT_URI, latestMmsId),
                        values,
                        null,
                        null,
                    ) > 0
                }.getOrDefault(false)
            }
            else -> false
        }

        if (updated) {
            runCatching {
                val threadValues = ContentValues().apply { put(Telephony.Threads.READ, 0) }
                resolver.update(
                    ContentUris.withAppendedId(Telephony.Threads.CONTENT_URI, threadId),
                    threadValues,
                    null,
                    null,
                )
            }
        }
        updated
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
            val deleted = resolver.delete(ContentUris.withAppendedId(baseUri, messageId), null, null)
            deleted > 0
        } catch (t: Throwable) {
            Log.w(TAG, "deleteMessage failed for id=$messageId isMms=$isMms", t)
            false
        }
    }

    suspend fun deleteMessages(messages: Collection<Pair<Long, Boolean>>): Boolean = withContext(Dispatchers.IO) {
        if (!isDefaultSmsApp() || messages.isEmpty()) return@withContext false
        var anyDeleted = false
        for ((id, isMms) in messages) {
            if (deleteMessage(id, isMms)) {
                anyDeleted = true
            }
        }
        anyDeleted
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

    private fun isIgnoredMmsControlType(msgType: Int): Boolean {
        return msgType == MMS_TYPE_ACKNOWLEDGE_IND ||
            msgType == MMS_TYPE_DELIVERY_IND ||
            msgType == MMS_TYPE_READ_ORIG_IND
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
