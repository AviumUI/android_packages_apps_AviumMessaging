package org.avium.messaging.receiver

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/**
 * Handles SmsManager.sendMultimediaMessage completion callbacks.
 * Cleans up the temporary M-Send.req PDU file and promotes the persisted
 * Telephony.Mms row from OUTBOX to SENT (or FAILED on transport error).
 */
class MmsSentReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "AviumMmsSent"
        const val ACTION_MMS_SENT = "org.avium.messaging.action.MMS_SENT"
        const val EXTRA_MMS_URI = "extra_mms_uri"
        const val EXTRA_TEMP_FILE_PATH = "extra_temp_file_path"
        const val EXTRA_CONTENT_URI = "extra_content_uri"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_MMS_SENT) return

        val rc = resultCode
        val mmsUriString = intent.getStringExtra(EXTRA_MMS_URI)
        val tempFilePath = intent.getStringExtra(EXTRA_TEMP_FILE_PATH)
        val contentUriString = intent.getStringExtra(EXTRA_CONTENT_URI)
        val appContext = context.applicationContext
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (!contentUriString.isNullOrBlank()) {
                    runCatching {
                        appContext.revokeUriPermission(
                            Uri.parse(contentUriString),
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                }
                if (!tempFilePath.isNullOrBlank()) {
                    runCatching { File(tempFilePath).delete() }
                }

                if (!mmsUriString.isNullOrBlank()) {
                    val mmsUri = Uri.parse(mmsUriString)
                    val targetBox = if (rc == Activity.RESULT_OK) {
                        Telephony.Mms.MESSAGE_BOX_SENT
                    } else {
                        Telephony.Mms.MESSAGE_BOX_FAILED
                    }
                    val values = ContentValues().apply {
                        put(Telephony.Mms.MESSAGE_BOX, targetBox)
                        put(Telephony.Mms.DATE, System.currentTimeMillis() / 1000L)
                    }
                    runCatching {
                        appContext.contentResolver.update(mmsUri, values, null, null)
                    }.onFailure { t ->
                        Log.w(TAG, "Failed updating sent MMS box for $mmsUri", t)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
