package org.avium.messaging.service

import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.avium.messaging.data.MessagingRepository
import java.util.concurrent.atomic.AtomicInteger

/**
 * Mandatory default SMS app service for TelephonyManager.ACTION_RESPOND_VIA_MESSAGE
 * (e.g., declining an incoming call with a quick SMS from AviumDialer).
 */
class HeadlessSmsSendService : Service() {

    companion object {
        private const val TAG = "AviumHeadlessSms"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = AtomicInteger(0)

    @Volatile
    private var lastStartId: Int = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent == null || intent.action != TelephonyManager.ACTION_RESPOND_VIA_MESSAGE) {
            stopIfIdle()
            return START_NOT_STICKY
        }

        val uri = intent.data
        val recipients = extractRecipients(uri)
        val message = extractMessageBody(intent, uri)
        val subId = extractSubscriptionId(intent)

        if (message.isEmpty() || recipients.isEmpty()) {
            stopIfIdle()
            return START_NOT_STICKY
        }

        activeJobs.incrementAndGet()
        serviceScope.launch {
            try {
                val repository = MessagingRepository(applicationContext)
                for (recipient in recipients) {
                    repository.sendSms(
                        destinationAddress = recipient,
                        body = message,
                        subId = subId,
                    )
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Failed sending respond-via-message SMS", t)
            } finally {
                if (activeJobs.decrementAndGet() <= 0) {
                    stopSelf(lastStartId)
                }
            }
        }

        return START_NOT_STICKY
    }

    private fun stopIfIdle() {
        if (activeJobs.get() <= 0) {
            stopSelf(lastStartId)
        }
    }

    private fun extractRecipients(uri: Uri?): List<String> {
        val encoded = uri?.encodedSchemeSpecificPart ?: return emptyList()
        val rawRecipients = encoded.substringBefore('?').removePrefix("//")
        val decoded = Uri.decode(rawRecipients)
        return decoded
            .split(',', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    private fun extractMessageBody(intent: Intent, uri: Uri?): String {
        val extraText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        val extraSmsBody = intent.getStringExtra("sms_body")?.trim().orEmpty()
        val extraSubject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()

        val queryBody = extractQueryBody(uri)
        val mainBody = when {
            extraText.isNotEmpty() -> extraText
            extraSmsBody.isNotEmpty() -> extraSmsBody
            else -> queryBody
        }

        return when {
            extraSubject.isNotEmpty() && mainBody.isNotEmpty() && !mainBody.startsWith(extraSubject) ->
                "$extraSubject: $mainBody"
            mainBody.isNotEmpty() -> mainBody
            else -> extraSubject
        }
    }

    private fun extractQueryBody(uri: Uri?): String {
        val encoded = uri?.encodedSchemeSpecificPart ?: return ""
        val qIdx = encoded.indexOf('?')
        if (qIdx < 0 || qIdx >= encoded.lastIndex) return ""
        val queryPart = encoded.substring(qIdx + 1)
        for (pair in queryPart.split('&')) {
            val eqIdx = pair.indexOf('=')
            if (eqIdx > 0 && pair.substring(0, eqIdx).equals("body", ignoreCase = true)) {
                return Uri.decode(pair.substring(eqIdx + 1)).trim()
            }
        }
        return ""
    }

    private fun extractSubscriptionId(intent: Intent): Int {
        val primary = intent.getIntExtra(
            SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
            SubscriptionManager.INVALID_SUBSCRIPTION_ID,
        )
        if (primary != SubscriptionManager.INVALID_SUBSCRIPTION_ID) return primary
        return intent.getIntExtra("subscription", SubscriptionManager.INVALID_SUBSCRIPTION_ID)
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
