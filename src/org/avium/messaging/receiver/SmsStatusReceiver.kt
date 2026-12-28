package org.avium.messaging.receiver

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SmsMessage
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.avium.messaging.R
import org.avium.messaging.data.MessagingRepository
import org.avium.messaging.notification.MessageNotificationManager
import java.util.concurrent.ConcurrentHashMap

/**
 * Updates SMS provider message status when SmsManager reports SENT or DELIVERED callbacks.
 * Tracks every part of multi-part SMS sends so out-of-order or partial failures never corrupt
 * the row status or spam duplicate failure toasts.
 */
class SmsStatusReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "AviumSmsStatus"
        const val ACTION_SMS_SENT = "org.avium.messaging.ACTION_SMS_SENT"
        const val ACTION_SMS_DELIVERED = "org.avium.messaging.ACTION_SMS_DELIVERED"
        const val EXTRA_MESSAGE_URI = "extra_message_uri"
        const val EXTRA_PART_INDEX = "extra_part_index"
        const val EXTRA_TOTAL_PARTS = "extra_total_parts"
        const val EXTRA_SEND_TOKEN = "extra_send_token"
        const val EXTRA_IS_DIRECT_REPLY = "extra_is_direct_reply"
        const val EXTRA_REPLY_THREAD_ID = "extra_reply_thread_id"
        const val EXTRA_REPLY_ADDRESS = "extra_reply_address"
        const val EXTRA_REPLY_DISPLAY_NAME = "extra_reply_display_name"

        private const val TRACKER_TTL_MS = 15L * 60L * 1000L
        private const val MAX_TRACKER_ENTRIES = 128

        private class MultipartState(
            val totalParts: Int,
            val createdAtElapsedMs: Long = SystemClock.elapsedRealtime(),
        ) {
            val reportedParts = HashSet<Int>()
            var anyFailed = false
            var toastShown = false
        }

        private val sentTrackers = ConcurrentHashMap<String, MultipartState>()
        private val deliveryTrackers = ConcurrentHashMap<String, MultipartState>()

        private fun getOrCreateTracker(
            trackers: ConcurrentHashMap<String, MultipartState>,
            key: String,
            totalParts: Int,
        ): MultipartState {
            val now = SystemClock.elapsedRealtime()
            pruneTrackers(trackers, now, key)
            return trackers.computeIfAbsent(key) {
                MultipartState(totalParts = totalParts, createdAtElapsedMs = now)
            }
        }

        private fun pruneTrackers(
            trackers: ConcurrentHashMap<String, MultipartState>,
            nowElapsedMs: Long,
            preserveKey: String,
        ) {
            if (trackers.isEmpty()) return
            trackers.entries.removeIf { entry ->
                entry.key != preserveKey && nowElapsedMs - entry.value.createdAtElapsedMs > TRACKER_TTL_MS
            }
            if (trackers.size >= MAX_TRACKER_ENTRIES && !trackers.containsKey(preserveKey)) {
                val excess = trackers.size - MAX_TRACKER_ENTRIES + 1
                trackers.entries
                    .asSequence()
                    .filter { it.key != preserveKey }
                    .sortedBy { it.value.createdAtElapsedMs }
                    .take(excess)
                    .forEach { entry -> trackers.remove(entry.key, entry.value) }
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val uriString = intent.getStringExtra(EXTRA_MESSAGE_URI)
        val partIndex = intent.getIntExtra(EXTRA_PART_INDEX, 0).coerceAtLeast(0)
        val totalParts = intent.getIntExtra(EXTRA_TOTAL_PARTS, 1).coerceAtLeast(1)
        val sendToken = intent.getLongExtra(EXTRA_SEND_TOKEN, 0L)
        val isDirectReply = intent.getBooleanExtra(EXTRA_IS_DIRECT_REPLY, false)
        val replyThreadId = intent.getLongExtra(EXTRA_REPLY_THREAD_ID, -1L)
        val replyAddress = intent.getStringExtra(EXTRA_REPLY_ADDRESS).orEmpty()
        val replyDisplayName = intent.getStringExtra(EXTRA_REPLY_DISPLAY_NAME).orEmpty()
        val result = resultCode
        val errorCode = intent.getIntExtra("errorCode", -1)
        val pdu = intent.getByteArrayExtra("pdu")
        val format = intent.getStringExtra("format")
        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val messageUri = uriString?.let { Uri.parse(it) }
                val trackerKey = "${uriString.orEmpty()}#$sendToken"
                val repository = MessagingRepository(appContext)

                when (action) {
                    ACTION_SMS_SENT -> {
                        val isPartOk = result == Activity.RESULT_OK
                        if (!isPartOk) {
                            Log.w(TAG, "SMS send part $partIndex/$totalParts failed: result=$result errorCode=$errorCode")
                        }
                        if (totalParts <= 1) {
                            if (isPartOk) {
                                if (messageUri != null) {
                                    repository.updateSmsType(
                                        messageUri = messageUri,
                                        newType = Telephony.Sms.MESSAGE_TYPE_SENT,
                                        status = Telephony.Sms.STATUS_NONE,
                                    )
                                }
                            } else {
                                if (messageUri != null) {
                                    repository.updateSmsType(
                                        messageUri = messageUri,
                                        newType = Telephony.Sms.MESSAGE_TYPE_FAILED,
                                        status = Telephony.Sms.STATUS_FAILED,
                                    )
                                }
                                val reason = resolveFailureReason(appContext, result)
                                showSendFailedToast(appContext, reason)
                                if (isDirectReply) {
                                    MessageNotificationManager.notifySendFailed(
                                        context = appContext,
                                        threadId = replyThreadId,
                                        address = replyAddress,
                                        displayName = replyDisplayName,
                                        reasonText = reason,
                                    )
                                }
                            }
                        } else {
                            val state = getOrCreateTracker(sentTrackers, trackerKey, totalParts)
                            var shouldMarkSent = false
                            var shouldMarkFailed = false
                            var shouldShowToast = false
                            var isComplete = false

                            synchronized(state) {
                                state.reportedParts.add(partIndex)
                                if (!isPartOk) {
                                    state.anyFailed = true
                                    shouldMarkFailed = true
                                    if (!state.toastShown) {
                                        state.toastShown = true
                                        shouldShowToast = true
                                    }
                                }
                                if (state.reportedParts.size >= state.totalParts) {
                                    isComplete = true
                                    if (!state.anyFailed) {
                                        shouldMarkSent = true
                                    }
                                }
                            }

                            if (isComplete) {
                                sentTrackers.remove(trackerKey, state)
                            }

                            if (shouldMarkFailed) {
                                if (messageUri != null) {
                                    repository.updateSmsType(
                                        messageUri = messageUri,
                                        newType = Telephony.Sms.MESSAGE_TYPE_FAILED,
                                        status = Telephony.Sms.STATUS_FAILED,
                                    )
                                }
                                if (shouldShowToast) {
                                    val reason = resolveFailureReason(appContext, result)
                                    showSendFailedToast(appContext, reason)
                                    if (isDirectReply) {
                                        MessageNotificationManager.notifySendFailed(
                                            context = appContext,
                                            threadId = replyThreadId,
                                            address = replyAddress,
                                            displayName = replyDisplayName,
                                            reasonText = reason,
                                        )
                                    }
                                }
                            } else if (shouldMarkSent && messageUri != null) {
                                // Never overwrite a row already marked FAILED (e.g., across process restart)
                                if (!repository.isSmsFailed(messageUri)) {
                                    repository.updateSmsType(
                                        messageUri = messageUri,
                                        newType = Telephony.Sms.MESSAGE_TYPE_SENT,
                                        status = Telephony.Sms.STATUS_NONE,
                                    )
                                }
                            }
                        }
                    }

                    ACTION_SMS_DELIVERED -> {
                        if (messageUri == null) return@launch
                        val tpStatus = if (pdu != null) {
                            runCatching { SmsMessage.createFromPdu(pdu, format)?.status }.getOrNull()
                        } else {
                            null
                        }
                        // 3GPP TS 23.040 TP-Status: 32..63 means temporary/still pending at SMSC
                        if (tpStatus != null && tpStatus in 32..63) {
                            return@launch
                        }
                        val isDeliveredOk = result == Activity.RESULT_OK &&
                            (tpStatus == null || tpStatus < 32)

                        if (totalParts <= 1) {
                            val deliveryStatus = if (isDeliveredOk) {
                                Telephony.Sms.STATUS_COMPLETE
                            } else {
                                Telephony.Sms.STATUS_FAILED
                            }
                            if (!repository.isSmsFailed(messageUri)) {
                                repository.updateSmsDeliveryStatus(messageUri, deliveryStatus)
                            }
                        } else {
                            val state = getOrCreateTracker(deliveryTrackers, trackerKey, totalParts)
                            var finalStatus: Int? = null
                            var isComplete = false

                            synchronized(state) {
                                state.reportedParts.add(partIndex)
                                if (!isDeliveredOk) {
                                    state.anyFailed = true
                                    finalStatus = Telephony.Sms.STATUS_FAILED
                                }
                                if (state.reportedParts.size >= state.totalParts) {
                                    isComplete = true
                                    if (!state.anyFailed) {
                                        finalStatus = Telephony.Sms.STATUS_COMPLETE
                                    }
                                }
                            }

                            if (isComplete) {
                                deliveryTrackers.remove(trackerKey, state)
                            }

                            if (finalStatus != null && !repository.isSmsFailed(messageUri)) {
                                repository.updateSmsDeliveryStatus(messageUri, finalStatus!!)
                            }
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun resolveFailureReason(appContext: Context, resultCode: Int): String {
        val resId = when (resultCode) {
            SmsManager.RESULT_ERROR_RADIO_OFF -> R.string.sms_failed_radio_off
            SmsManager.RESULT_ERROR_NO_SERVICE -> R.string.sms_failed_no_service
            SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED,
            SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED -> R.string.sms_failed_short_code
            SmsManager.RESULT_ERROR_FDN_CHECK_FAILURE -> R.string.sms_failed_fdn
            SmsManager.RESULT_ERROR_LIMIT_EXCEEDED -> R.string.sms_failed_limit
            else -> R.string.sms_sent_failed
        }
        return appContext.getString(resId)
    }

    private fun showSendFailedToast(appContext: Context, message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(
                appContext,
                message,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
}
