package org.avium.messaging

import android.app.Application
import org.avium.messaging.notification.MessageNotificationManager

class MessagingApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        MessageNotificationManager.ensureChannels(this)
    }
}
