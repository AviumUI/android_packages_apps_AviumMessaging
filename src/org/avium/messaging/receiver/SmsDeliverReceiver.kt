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
 * Mandatory default SMS app receiver for Telephony.Sms.Intents.SMS_DELIVER_ACTION.
 * Reassembles multi-part SMS PDUs by originating address before persisting a single message
 * into Telephony.Sms.Inbox and posting standard or Android 17 Live Updates OTP notifications.
 */
class SmsDeliverReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "AviumSmsDeliver"
    }

    private data class ReassembledSms(
        val address: String,
        val bodyBuilder: StringBuilder,
        val dateSentMillis: Long,
        val serviceCenter: String?,
    )

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return

        val pdus = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (pdus.isNullOrEmpty()) return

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
                // Reassemble multi-part SMS PDUs by originating address in arrival order
                val grouped = LinkedHashMap<String, ReassembledSms>()
                for (sms in pdus) {
                    if (sms == null) continue
                    val address = sms.displayOriginatingAddress?.takeIf { it.isNotBlank() }
                        ?: sms.originatingAddress.orEmpty()
                    val partBody = sms.displayMessageBody ?: sms.messageBody.orEmpty()

                    val existing = grouped[address]
                    if (existing != null) {
                        existing.bodyBuilder.append(partBody)
                    } else {
                        grouped[address] = ReassembledSms(
                            address = address,
                            bodyBuilder = StringBuilder(partBody),
                            dateSentMillis = sms.timestampMillis,
                            serviceCenter = sms.serviceCenterAddress,
                        )
                    }
                }

                val repository = MessagingRepository(appContext)
                val now = System.currentTimeMillis()

                for (entry in grouped.values) {
                    val body = entry.bodyBuilder.toString()
                    val (_, threadId) = repository.insertIncomingSms(
                        address = entry.address,
                        body = body,
                        timestampMillis = now,
                        dateSentMillis = entry.dateSentMillis,
                        subId = subId,
                        serviceCenter = entry.serviceCenter,
                    )
                    val displayName = repository.resolveContactDisplayName(entry.address)
                    MessageNotificationManager.notifyIncomingMessage(
                        context = appContext,
                        threadId = threadId,
                        address = entry.address,
                        displayName = displayName,
                        body = body,
                        timestampMillis = now,
                        subId = subId,
                    )
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error handling incoming SMS_DELIVER", t)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
