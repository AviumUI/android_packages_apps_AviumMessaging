package org.avium.messaging

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.avium.messaging.data.MessagingRepository
import org.avium.messaging.notification.MessageNotificationManager

class MessagingApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        MessageNotificationManager.ensureChannels(this)
        appScope.launch {
            MessagingRepository(applicationContext).ensureMmsAutoPersisting()
        }
    }
}
