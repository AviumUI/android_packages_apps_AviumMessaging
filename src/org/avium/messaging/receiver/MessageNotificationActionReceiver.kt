package org.avium.messaging.receiver

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.telephony.SubscriptionManager
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.avium.messaging.R
import org.avium.messaging.data.MessagingRepository
import org.avium.messaging.notification.MessageNotificationManager

/**
 * Handles interactive notification actions:
 * - Copy OTP (immediately copies to clipboard, cancels Live Updates OTP chip, marks read)
 * - Mark as Read (updates SMS/MMS provider and cancels conversation + OTP notifications)
 * - Inline Direct Reply via RemoteInput
 */
class MessageNotificationActionReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "AviumNotifAction"
        const val ACTION_COPY_OTP = "org.avium.messaging.ACTION_COPY_OTP"
        const val ACTION_MARK_AS_READ = "org.avium.messaging.ACTION_MARK_AS_READ"
        const val ACTION_DIRECT_REPLY = "org.avium.messaging.ACTION_DIRECT_REPLY"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val threadId = intent.getLongExtra(MessageNotificationManager.EXTRA_THREAD_ID, -1L)
        val notificationId = intent.getIntExtra(MessageNotificationManager.EXTRA_NOTIFICATION_ID, -1)
        val appContext = context.applicationContext

        when (action) {
            ACTION_COPY_OTP -> {
                val code = intent.getStringExtra(MessageNotificationManager.EXTRA_OTP_CODE).orEmpty()
                if (code.isNotBlank()) {
                    val copied = runCatching {
                        val clipboard = appContext.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(ClipData.newPlainText("OTP", code))
                        clipboard != null
                    }.onFailure { t ->
                        Log.w(TAG, "Failed writing OTP to clipboard from notification action", t)
                    }.getOrDefault(false)

                    if (copied) {
                        Handler(Looper.getMainLooper()).post {
                            Toast.makeText(
                                appContext,
                                appContext.getString(R.string.otp_copied_toast, code),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
                // Immediately dismiss the Live Updates OTP notification
                MessageNotificationManager.cancelOtpNotification(appContext, notificationId, threadId)

                if (threadId >= 0L) {
                    val pending = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            val repo = MessagingRepository(appContext)
                            if (repo.isAutoMarkOtpReadEnabled()) {
                                repo.markThreadAsReadSync(threadId)
                            }
                        } finally {
                            pending.finish()
                        }
                    }
                }
            }

            ACTION_MARK_AS_READ -> {
                if (threadId >= 0L) {
                    MessageNotificationManager.cancelThreadNotifications(appContext, threadId)
                    val pending = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            MessagingRepository(appContext).markThreadAsReadSync(threadId)
                        } finally {
                            pending.finish()
                        }
                    }
                } else if (notificationId > 0) {
                    MessageNotificationManager.cancelNotificationById(appContext, notificationId)
                }
            }

            ACTION_DIRECT_REPLY -> {
                val remoteResults = RemoteInput.getResultsFromIntent(intent)
                val replyText = remoteResults
                    ?.getCharSequence(MessageNotificationManager.KEY_DIRECT_REPLY)
                    ?.toString()
                    ?.trim()
                    .orEmpty()
                val address = intent.getStringExtra(MessageNotificationManager.EXTRA_ADDRESS).orEmpty()
                val displayName = intent.getStringExtra(MessageNotificationManager.EXTRA_DISPLAY_NAME).orEmpty()
                val subId = intent.getIntExtra(
                    MessageNotificationManager.EXTRA_SUB_ID,
                    SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                )

                if (replyText.isNotEmpty() && address.isNotBlank()) {
                    val pending = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        var directReplyFailed = false
                        try {
                            val repository = MessagingRepository(appContext)
                            val sendOutcome = repository.sendSms(
                                destinationAddress = address,
                                body = replyText,
                                subId = subId,
                                isDirectReply = true,
                                replyThreadId = threadId,
                                replyDisplayName = displayName,
                            )
                            if (sendOutcome.isFailure) {
                                directReplyFailed = true
                                Handler(Looper.getMainLooper()).post {
                                    Toast.makeText(
                                        appContext,
                                        appContext.getString(R.string.sms_sent_failed),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                            if (threadId >= 0L) {
                                repository.markThreadAsReadSync(threadId)
                            }
                        } finally {
                            // Always dismiss original notification so SystemUI inline-reply spinner never hangs
                            if (threadId >= 0L) {
                                MessageNotificationManager.cancelThreadNotifications(appContext, threadId)
                            } else if (notificationId > 0) {
                                MessageNotificationManager.cancelNotificationById(appContext, notificationId)
                            }
                            // Re-post a failure alert notification so the user never thinks a failed reply succeeded
                            if (directReplyFailed) {
                                MessageNotificationManager.notifySendFailed(
                                    context = appContext,
                                    threadId = threadId,
                                    address = address,
                                    displayName = displayName,
                                )
                            }
                            pending.finish()
                        }
                    }
                } else if (threadId >= 0L) {
                    MessageNotificationManager.cancelThreadNotifications(appContext, threadId)
                } else if (notificationId > 0) {
                    MessageNotificationManager.cancelNotificationById(appContext, notificationId)
                }
            }
        }
    }
}
