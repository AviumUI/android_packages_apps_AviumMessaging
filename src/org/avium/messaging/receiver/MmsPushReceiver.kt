package org.avium.messaging.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SubscriptionManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.avium.messaging.data.MessagingRepository
import org.avium.messaging.notification.ActiveChatTracker
import org.avium.messaging.notification.MessageNotificationManager

/**
 * Mandatory default SMS app receiver for Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION
 * (application/vnd.wap.mms-message). Parses WAP-209 M-Notification.ind headers and triggers
 * real carrier MMS auto-download via SmsManager.downloadMultimediaMessage + MmsService.
 */
class MmsPushReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "AviumMmsPush"
        private const val HEADER_CONTENT_LOCATION = 0x83
        private const val HEADER_FROM = 0x89
        private const val HEADER_MESSAGE_TYPE = 0x8C
        private const val HEADER_SUBJECT = 0x96
        private const val HEADER_TRANSACTION_ID = 0x98

        private const val PDU_TYPE_NOTIFICATION_IND = 0x82
        private const val PDU_TYPE_DELIVERY_IND = 0x86
        private const val PDU_TYPE_READ_ORIG_IND = 0x88
    }

    private data class MmsNotificationInd(
        val messageType: Int,
        val sender: String,
        val contentLocation: String,
        val subject: String,
        val transactionId: String,
    )

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        if (!"application/vnd.wap.mms-message".equals(intent.type, ignoreCase = true)) return

        val pduData = intent.getByteArrayExtra("data")
        val rawSubId = intent.getIntExtra(
            SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
            SubscriptionManager.INVALID_SUBSCRIPTION_ID,
        )
        val subId = when {
            SubscriptionManager.isValidSubscriptionId(rawSubId) -> rawSubId
            else -> {
                val legacySub = intent.getIntExtra(
                    "subscription",
                    SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                )
                if (SubscriptionManager.isValidSubscriptionId(legacySub)) {
                    legacySub
                } else {
                    SubscriptionManager.getDefaultSmsSubscriptionId()
                }
            }
        }
        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val parsed = parseNotificationInd(pduData)
                // Ignore delivery/read-origin control PDUs so they never trigger fake MMS notifications
                if (parsed.messageType == PDU_TYPE_DELIVERY_IND ||
                    parsed.messageType == PDU_TYPE_READ_ORIG_IND
                ) {
                    return@launch
                }

                val repository = MessagingRepository(appContext)
                if (parsed.sender.isNotBlank() && repository.isNumberBlocked(parsed.sender)) {
                    return@launch
                }

                // Always persist M-Notification.ind (MESSAGE_TYPE=130) placeholder BEFORE download
                // so failed/offline downloads remain visible as a clickable "Tap to download MMS" bubble.
                val (placeholderUri, placeholderThreadId) = if (parsed.contentLocation.isNotBlank()) {
                    repository.insertMmsNotificationPlaceholder(
                        sender = parsed.sender,
                        contentLocation = parsed.contentLocation,
                        subject = parsed.subject,
                        subId = subId,
                        transactionId = parsed.transactionId,
                    )
                } else {
                    Pair(null, if (parsed.sender.isNotBlank()) repository.findExistingThreadIdByAddress(parsed.sender) else -1L)
                }

                val autoDownload = repository.isAutoDownloadMmsEnabled()
                if (autoDownload && parsed.contentLocation.isNotBlank()) {
                    val downloadStarted = repository.downloadMms(
                        contentLocation = parsed.contentLocation,
                        subId = subId,
                        senderHint = parsed.sender,
                        subjectHint = parsed.subject,
                        placeholderUri = placeholderUri,
                    )
                    if (!downloadStarted && !ActiveChatTracker.isViewingThread(placeholderThreadId)) {
                        val displayName = if (parsed.sender.isNotBlank()) {
                            repository.resolveContactDisplayName(parsed.sender)
                        } else {
                            ""
                        }
                        MessageNotificationManager.notifyMmsDownloadFailed(
                            context = appContext,
                            threadId = placeholderThreadId,
                            address = parsed.sender,
                            displayName = displayName,
                            timestampMillis = System.currentTimeMillis(),
                        )
                    }
                } else if (parsed.contentLocation.isNotBlank() && !ActiveChatTracker.isViewingThread(placeholderThreadId)) {
                    val displayName = if (parsed.sender.isNotBlank()) {
                        repository.resolveContactDisplayName(parsed.sender)
                    } else {
                        ""
                    }
                    MessageNotificationManager.notifyMmsPendingDownload(
                        context = appContext,
                        threadId = placeholderThreadId,
                        address = parsed.sender,
                        displayName = displayName,
                        timestampMillis = System.currentTimeMillis(),
                    )
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Error handling incoming MMS WAP_PUSH_DELIVER", t)
            } finally {
                pendingResult.finish()
            }
        }
    }

    /**
     * Crash-safe WAP-209 binary MMS header parser for extracting Message-Type,
     * X-Mms-Content-Location URL, From address, and Subject from M-Notification.ind PDUs.
     */
    private fun parseNotificationInd(data: ByteArray?): MmsNotificationInd {
        if (data == null || data.size < 4) {
            return MmsNotificationInd(PDU_TYPE_NOTIFICATION_IND, "", "", "", "")
        }

        var messageType = PDU_TYPE_NOTIFICATION_IND
        var sender = ""
        var contentLocation = ""
        var subject = ""
        var transactionId = ""

        try {
            var i = 0
            while (i < data.size - 1) {
                val header = data[i].toInt() and 0xFF
                when (header) {
                    HEADER_MESSAGE_TYPE -> {
                        messageType = data[i + 1].toInt() and 0xFF
                        i += 2
                    }

                    HEADER_CONTENT_LOCATION -> {
                        val (url, nextIdx) = readNullTerminatedAscii(data, i + 1)
                        if (url.startsWith("http://", ignoreCase = true) ||
                            url.startsWith("https://", ignoreCase = true)
                        ) {
                            contentLocation = url
                        }
                        i = nextIdx
                    }

                    HEADER_TRANSACTION_ID -> {
                        val (txId, nextIdx) = readNullTerminatedAscii(data, i + 1)
                        if (txId.isNotBlank()) transactionId = txId
                        i = nextIdx
                    }

                    HEADER_FROM -> {
                        val (valueStart, valueLen, nextIdx) = readValueLength(data, i + 1)
                        if (valueLen >= 2 && valueStart + valueLen <= data.size) {
                            val token = data[valueStart].toInt() and 0xFF
                            // 0x80 = Address-present-token
                            if (token == 0x80) {
                                val raw = decodeEncodedStringBytes(data, valueStart + 1, valueLen - 1)
                                val clean = raw.substringBefore("/TYPE=").trim()
                                if (clean.isNotEmpty()) sender = clean
                            }
                        }
                        i = nextIdx.coerceAtLeast(i + 1)
                    }

                    HEADER_SUBJECT -> {
                        val nextByte = data[i + 1].toInt() and 0xFF
                        if (nextByte <= 31) {
                            val (valueStart, valueLen, nextIdx) = readValueLength(data, i + 1)
                            if (valueLen > 0 && valueStart + valueLen <= data.size) {
                                subject = decodeEncodedStringBytes(data, valueStart, valueLen).trim()
                            }
                            i = nextIdx.coerceAtLeast(i + 1)
                        } else {
                            val (text, nextIdx) = readNullTerminatedUtf8(data, i + 1)
                            if (text.isNotBlank()) subject = text.trim()
                            i = nextIdx
                        }
                    }

                    else -> i++
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Partial WAP MMS header parse error: ${t.message}")
        }

        return MmsNotificationInd(
            messageType = messageType,
            sender = sender,
            contentLocation = contentLocation,
            subject = subject,
            transactionId = transactionId,
        )
    }

    private fun readNullTerminatedAscii(data: ByteArray, start: Int): Pair<String, Int> {
        var idx = start
        if (idx < data.size && (data[idx].toInt() and 0xFF) == 0x7F) idx++ // Quote byte
        val begin = idx
        while (idx < data.size && data[idx].toInt() != 0) idx++
        val value = if (idx > begin) {
            String(data, begin, idx - begin, Charsets.US_ASCII).trim()
        } else {
            ""
        }
        val nextIdx = if (idx < data.size) idx + 1 else data.size
        return value to nextIdx
    }

    private fun readNullTerminatedUtf8(data: ByteArray, start: Int): Pair<String, Int> {
        var idx = start
        if (idx < data.size && (data[idx].toInt() and 0xFF) == 0x7F) idx++
        val begin = idx
        while (idx < data.size && data[idx].toInt() != 0) idx++
        val value = if (idx > begin) {
            String(data, begin, idx - begin, Charsets.UTF_8).trim()
        } else {
            ""
        }
        val nextIdx = if (idx < data.size) idx + 1 else data.size
        return value to nextIdx
    }

    private fun readValueLength(data: ByteArray, start: Int): Triple<Int, Int, Int> {
        if (start >= data.size) return Triple(start, 0, data.size)
        val first = data[start].toInt() and 0xFF
        return if (first < 31) {
            val valueStart = start + 1
            val nextIdx = (valueStart + first).coerceAtMost(data.size)
            Triple(valueStart, (nextIdx - valueStart).coerceAtLeast(0), nextIdx)
        } else if (first == 31) {
            var idx = start + 1
            var len = 0
            while (idx < data.size) {
                val b = data[idx++].toInt() and 0xFF
                len = (len shl 7) or (b and 0x7F)
                if ((b and 0x80) == 0) break
            }
            val valueStart = idx
            val nextIdx = (valueStart + len).coerceAtMost(data.size)
            Triple(valueStart, (nextIdx - valueStart).coerceAtLeast(0), nextIdx)
        } else {
            Triple(start, 0, start + 1)
        }
    }

    private fun decodeEncodedStringBytes(data: ByteArray, start: Int, len: Int): String {
        if (len <= 0 || start >= data.size) return ""
        val safeEnd = (start + len).coerceAtMost(data.size)
        var s = start
        // Handle nested Encoded-string-value [Value-length][Well-known-charset][Text-string]
        val b0 = data[s].toInt() and 0xFF
        if (b0 in 1..30 && s + 1 < safeEnd) {
            s++
            if (s < safeEnd && (data[s].toInt() and 0x80) != 0) {
                s++ // skip MIBEnum well-known charset byte (e.g. 0xEA = UTF-8)
            }
        } else if ((b0 and 0x80) != 0 && s + 1 < safeEnd) {
            s++ // skip charset byte directly
        }
        if (s < safeEnd && (data[s].toInt() and 0xFF) == 0x7F) s++
        var e = safeEnd
        while (e > s && data[e - 1].toInt() == 0) e--
        if (e <= s) return ""
        return String(data, s, e - s, Charsets.UTF_8)
            .dropWhile { it < ' ' }
            .trim()
    }
}
