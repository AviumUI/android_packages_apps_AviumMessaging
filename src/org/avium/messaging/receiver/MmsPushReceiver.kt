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
import org.avium.messaging.notification.MessageNotificationManager

/**
 * Mandatory default SMS app receiver for Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION
 * (application/vnd.wap.mms-message). Parses MMS WAP Push notification headers safely
 * and alerts the user of incoming multimedia messages.
 */
class MmsPushReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "AviumMmsPush"
        private const val HEADER_FROM = 0x89
        private const val HEADER_CONTENT_LOCATION = 0x83
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        if (!"application/vnd.wap.mms-message".equals(intent.type, ignoreCase = true)) return

        val pduData = intent.getByteArrayExtra("data")
        val rawSubId = intent.getIntExtra(
            SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
            SubscriptionManager.INVALID_SUBSCRIPTION_ID,
        )
        val subId = when {
            rawSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID -> rawSubId
            else -> {
                val legacySub = intent.getIntExtra(
                    "subscription",
                    SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                )
                if (legacySub != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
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
                val sender = parseMmsSenderHint(pduData).orEmpty()
                val repository = MessagingRepository(appContext)
                val threadId = if (sender.isNotBlank()) repository.getOrCreateThreadId(sender) else 0L
                val displayName = if (sender.isNotBlank()) {
                    repository.resolveContactDisplayName(sender)
                } else {
                    ""
                }
                MessageNotificationManager.notifyIncomingMms(
                    context = appContext,
                    threadId = threadId,
                    address = sender,
                    displayName = displayName,
                    timestampMillis = System.currentTimeMillis(),
                    subId = subId,
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Error handling incoming MMS WAP_PUSH_DELIVER", t)
            } finally {
                pendingResult.finish()
            }
        }
    }

    /**
     * Lightweight, crash-safe WAP MMS header scanner for extracting the From address string
     * (e.g. "+8613800138000/TYPE=PLMN") from an M-Notification.ind PDU.
     */
    private fun parseMmsSenderHint(data: ByteArray?): String? {
        if (data == null || data.size < 6) return null
        return try {
            var i = 0
            while (i < data.size - 2) {
                val b = data[i].toInt() and 0xFF
                if (b == HEADER_FROM) {
                    val valueLen = data[i + 1].toInt() and 0xFF
                    if (valueLen in 2..64 && i + 2 + valueLen <= data.size) {
                        val token = data[i + 2].toInt() and 0xFF
                        // 0x80 = Address-present-token
                        if (token == 0x80) {
                            val raw = String(data, i + 3, valueLen - 1, Charsets.US_ASCII)
                                .trimEnd('\u0000')
                                .dropWhile { it < ' ' || it > '~' }
                            val clean = raw.substringBefore("/TYPE=").trim()
                            if (clean.isNotEmpty()) return clean
                        }
                    }
                } else if (b == HEADER_CONTENT_LOCATION) {
                    // Skip past null-terminated URL
                    i++
                    while (i < data.size && data[i].toInt() != 0) i++
                }
                i++
            }
            null
        } catch (_: Throwable) {
            null
        }
    }
}
