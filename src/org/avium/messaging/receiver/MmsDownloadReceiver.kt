package org.avium.messaging.receiver

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telephony.SubscriptionManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.avium.messaging.data.MessagingRepository
import org.avium.messaging.notification.ActiveChatTracker
import org.avium.messaging.notification.MessageNotificationManager
import java.io.File

/**
 * Receives completion callbacks from SmsManager.downloadMultimediaMessage (MmsService).
 * Cleans up temp PDU files, reads the persisted Telephony.Mms entry, respects active chat
 * foreground state, and notifies the user with the real MMS sender/text/OTP.
 */
class MmsDownloadReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "AviumMmsDownload"
        const val ACTION_MMS_DOWNLOADED = "org.avium.messaging.ACTION_MMS_DOWNLOADED"
        const val EXTRA_TEMP_FILE_PATH = "extra_temp_file_path"
        const val EXTRA_CONTENT_URI = "extra_content_uri"
        const val EXTRA_SENDER_HINT = "extra_sender_hint"
        const val EXTRA_SUBJECT_HINT = "extra_subject_hint"
        const val EXTRA_SUB_ID = "extra_sub_id"
        const val EXTRA_PLACEHOLDER_URI = "extra_placeholder_uri"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_MMS_DOWNLOADED) return

        val result = resultCode
        val persistedUriStr = intent.getStringExtra("uri")
        val tempFilePath = intent.getStringExtra(EXTRA_TEMP_FILE_PATH)
        val contentUriStr = intent.getStringExtra(EXTRA_CONTENT_URI)
        val senderHint = intent.getStringExtra(EXTRA_SENDER_HINT).orEmpty()
        val subjectHint = intent.getStringExtra(EXTRA_SUBJECT_HINT).orEmpty()
        val subId = intent.getIntExtra(EXTRA_SUB_ID, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        val placeholderUriStr = intent.getStringExtra(EXTRA_PLACEHOLDER_URI)

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repository = MessagingRepository(appContext)
                val persistedMms = if (result == Activity.RESULT_OK && !persistedUriStr.isNullOrBlank()) {
                    repository.loadMmsMessageByUri(Uri.parse(persistedUriStr))
                } else {
                    Log.w(TAG, "MMS download finished without persisted URI: result=$result uri=$persistedUriStr")
                    null
                }

                if (persistedMms != null) {
                    // Download succeeded: remove the M-Notification.ind placeholder so there is no duplicate bubble
                    if (!placeholderUriStr.isNullOrBlank()) {
                        repository.deleteMmsByUri(Uri.parse(placeholderUriStr))
                    }
                    val address = persistedMms.address.ifBlank { senderHint }
                    if (address.isNotBlank() && repository.isNumberBlocked(address)) {
                        repository.markThreadAsReadSync(persistedMms.threadId)
                        return@launch
                    }
                    if (ActiveChatTracker.isViewingThread(persistedMms.threadId)) {
                        repository.markThreadAsReadSync(persistedMms.threadId)
                        return@launch
                    }
                    val displayName = if (address.isNotBlank()) {
                        repository.resolveContactDisplayName(address)
                    } else {
                        ""
                    }
                    MessageNotificationManager.notifyIncomingMms(
                        context = appContext,
                        threadId = persistedMms.threadId,
                        address = address,
                        displayName = displayName,
                        timestampMillis = persistedMms.dateMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                        subId = if (SubscriptionManager.isValidSubscriptionId(persistedMms.subId)) persistedMms.subId else subId,
                        previewText = persistedMms.body.ifBlank { subjectHint }.takeIf { it.isNotBlank() },
                    )
                } else {
                    // Download failed: KEEP placeholder row in Telephony.Mms so user can tap to retry,
                    // and show a clean download-failed alert instead of a fake "New MMS" notification!
                    val threadId = if (senderHint.isNotBlank()) {
                        repository.findExistingThreadIdByAddress(senderHint)
                    } else {
                        -1L
                    }
                    val isBlocked = senderHint.isNotBlank() && repository.isNumberBlocked(senderHint)
                    if (!isBlocked && !ActiveChatTracker.isViewingThread(threadId)) {
                        val displayName = if (senderHint.isNotBlank()) {
                            repository.resolveContactDisplayName(senderHint)
                        } else {
                            ""
                        }
                        MessageNotificationManager.notifyMmsDownloadFailed(
                            context = appContext,
                            threadId = threadId,
                            address = senderHint,
                            displayName = displayName,
                            timestampMillis = System.currentTimeMillis(),
                        )
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error processing downloaded MMS callback", t)
            } finally {
                if (!contentUriStr.isNullOrBlank()) {
                    runCatching {
                        appContext.revokeUriPermission(
                            Uri.parse(contentUriStr),
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                        )
                    }
                }
                if (!tempFilePath.isNullOrBlank()) {
                    runCatching { File(tempFilePath).delete() }
                }
                pendingResult.finish()
            }
        }
    }
}
