package org.avium.messaging.notification

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import org.avium.messaging.R
import org.avium.messaging.data.MessagingRepository
import org.avium.messaging.otp.OtpDetector
import org.avium.messaging.receiver.MessageNotificationActionReceiver
import org.avium.messaging.ui.MessagingActivity

/**
 * Manages standard MessagingStyle conversation notifications (with stacked unread history
 * and inline Direct Reply) and Android 17 Live Updates (FLAG_PROMOTED_ONGOING) OTP
 * verification code notifications.
 */
object MessageNotificationManager {

    private const val TAG = "AviumMsgNotif"

    const val CHANNEL_MESSAGES = "avium_messages_channel"
    const val CHANNEL_MESSAGES_SILENT = "avium_messages_silent_channel"
    const val CHANNEL_OTP_LIVE = "avium_otp_live_channel"

    const val EXTRA_OTP_THREAD_ID = "org.avium.messaging.extra.OTP_THREAD_ID"
    const val EXTRA_OTP_CODE = "org.avium.messaging.extra.OTP_CODE"
    const val EXTRA_NOTIFICATION_ID = "org.avium.messaging.extra.NOTIFICATION_ID"
    const val EXTRA_THREAD_ID = "org.avium.messaging.extra.THREAD_ID"
    const val EXTRA_ADDRESS = "org.avium.messaging.extra.ADDRESS"
    const val EXTRA_DISPLAY_NAME = "org.avium.messaging.extra.DISPLAY_NAME"
    const val EXTRA_SUB_ID = "org.avium.messaging.extra.SUB_ID"

    const val KEY_DIRECT_REPLY = "org.avium.messaging.key.DIRECT_REPLY"

    private const val CONV_NOTIFICATION_BASE_ID = 10_000
    private const val OTP_NOTIFICATION_BASE_ID = 50_000
    private const val ALERT_NOTIFICATION_BASE_ID = 70_000
    private const val OTP_TIMEOUT_MS = 3L * 60L * 1000L // 3 minutes

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        val messagesChannel = NotificationChannel(
            CHANNEL_MESSAGES,
            context.getString(R.string.channel_messages_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_messages_desc)
            enableVibration(true)
            setShowBadge(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

        val silentChannel = NotificationChannel(
            CHANNEL_MESSAGES_SILENT,
            "${context.getString(R.string.channel_messages_name)} (${context.getString(R.string.muted_label)})",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.channel_messages_desc)
            enableVibration(false)
            setSound(null, null)
            setShowBadge(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

        val otpLiveChannel = NotificationChannel(
            CHANNEL_OTP_LIVE,
            context.getString(R.string.channel_otp_live_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_otp_live_desc)
            enableVibration(true)
            setShowBadge(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

        nm.createNotificationChannel(messagesChannel)
        nm.createNotificationChannel(silentChannel)
        nm.createNotificationChannel(otpLiveChannel)
    }

    fun notifyIncomingMessage(
        context: Context,
        threadId: Long,
        address: String,
        displayName: String,
        body: String,
        timestampMillis: Long,
        subId: Int = -1,
        recentMessages: List<MessagingRepository.NotificationMessageEntry> = emptyList(),
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val repository = MessagingRepository(context)
        val isMuted = repository.isThreadMuted(threadId)
        val otpResult = OtpDetector.detect(body)
        if (otpResult != null && !isMuted && repository.isOtpLiveNotificationEnabled()) {
            postOtpLiveNotification(
                context = context,
                threadId = threadId,
                address = address,
                displayName = displayName,
                body = body,
                otp = otpResult,
                timestampMillis = timestampMillis,
            )
        } else {
            postConversationNotification(
                context = context,
                threadId = threadId,
                address = address,
                displayName = displayName,
                body = body,
                timestampMillis = timestampMillis,
                subId = subId,
                recentMessages = recentMessages,
                isMuted = isMuted,
            )
        }
    }

    fun notifyIncomingMms(
        context: Context,
        threadId: Long,
        address: String,
        displayName: String,
        timestampMillis: Long,
        subId: Int = -1,
        previewText: String? = null,
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val repository = MessagingRepository(context)
        val isMuted = repository.isThreadMuted(threadId)
        val body = previewText?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.notification_mms_received)
        val otpResult = OtpDetector.detect(body)
        if (otpResult != null && !isMuted && repository.isOtpLiveNotificationEnabled()) {
            postOtpLiveNotification(
                context = context,
                threadId = threadId,
                address = address,
                displayName = displayName,
                body = body,
                otp = otpResult,
                timestampMillis = timestampMillis,
            )
        } else {
            postConversationNotification(
                context = context,
                threadId = threadId,
                address = address,
                displayName = displayName,
                body = body,
                timestampMillis = timestampMillis,
                subId = subId,
                isMuted = isMuted,
            )
        }
    }

    fun notifyMmsDownloadFailed(
        context: Context,
        threadId: Long,
        address: String,
        displayName: String,
        timestampMillis: Long = System.currentTimeMillis(),
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)
        val repository = MessagingRepository(context)
        val isMuted = repository.isThreadMuted(threadId)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val notificationId = alertNotificationId(threadId)
        val title = displayName.ifBlank { address.ifBlank { context.getString(R.string.app_name) } }
        val text = context.getString(R.string.mms_download_failed_notification)
        val openPendingIntent = buildOpenChatPendingIntent(
            context = context,
            threadId = threadId,
            address = address,
            displayName = title,
            requestCode = notificationId,
        )
        val channelId = if (isMuted) CHANNEL_MESSAGES_SILENT else CHANNEL_MESSAGES
        val builder = Notification.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(Notification.CATEGORY_ERROR)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setShowWhen(true)
            .setWhen(timestampMillis)
            .setContentIntent(openPendingIntent)
        if (isMuted) {
            builder.setSilent(true)
        }
        nm.notify(notificationId, builder.build())
    }

    fun notifyMmsPendingDownload(
        context: Context,
        threadId: Long,
        address: String,
        displayName: String,
        timestampMillis: Long = System.currentTimeMillis(),
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)
        val repository = MessagingRepository(context)
        val isMuted = repository.isThreadMuted(threadId)
        postConversationNotification(
            context = context,
            threadId = threadId,
            address = address,
            displayName = displayName,
            body = context.getString(R.string.mms_pending_download_notification),
            timestampMillis = timestampMillis,
            isMuted = isMuted,
        )
    }

    fun notifySendFailed(
        context: Context,
        threadId: Long,
        address: String,
        displayName: String,
        reasonText: String? = null,
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val notificationId = alertNotificationId(if (threadId >= 0L) threadId else address.hashCode().toLong())
        val peer = displayName.ifBlank { address.ifBlank { context.getString(R.string.unknown_sender) } }
        val title = "${context.getString(R.string.direct_reply_failed_title)} · $peer"
        val body = reasonText?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.direct_reply_failed_body)
        val openPendingIntent = buildOpenChatPendingIntent(
            context = context,
            threadId = threadId,
            address = address,
            displayName = peer,
            requestCode = notificationId,
        )
        val builder = Notification.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle(title)
            .setContentText(body)
            .setCategory(Notification.CATEGORY_ERROR)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .setContentIntent(openPendingIntent)
        nm.notify(notificationId, builder.build())
    }

    /**
     * Posts an Android 17 Live Updates promoted ongoing notification for OTP verification codes.
     * Strictly satisfies Notification.hasPromotableCharacteristics():
     * - POST_PROMOTED_NOTIFICATIONS declared in manifest
     * - Notification.BigTextStyle with non-blank title + bigContentTitle
     * - setOngoing(true), setColorized(false), not group summary, no custom views
     * - android.requestPromotedOngoing = true + setShortCriticalText(...)
     * - Channel importance > IMPORTANCE_MIN (IMPORTANCE_HIGH)
     * - 3-minute auto-timeout
     */
    private fun postOtpLiveNotification(
        context: Context,
        threadId: Long,
        address: String,
        displayName: String,
        body: String,
        otp: OtpDetector.OtpResult,
        timestampMillis: Long,
    ) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val notificationId = otpNotificationId(threadId)

        val title = otp.senderHint?.takeIf { it.isNotBlank() }
            ?: displayName.takeIf { it.isNotBlank() }
            ?: address.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.notification_otp_title_fallback)

        val shortCriticalText = context.getString(R.string.notification_otp_short_text, otp.code)

        val openPendingIntent = buildOpenChatPendingIntent(
            context = context,
            threadId = threadId,
            address = address,
            displayName = displayName,
            requestCode = notificationId,
        )

        val copyIntent = Intent(context, MessageNotificationActionReceiver::class.java).apply {
            action = MessageNotificationActionReceiver.ACTION_COPY_OTP
            putExtra(EXTRA_OTP_CODE, otp.code)
            putExtra(EXTRA_THREAD_ID, threadId)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        }
        val copyPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 300_000,
            copyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val markReadIntent = Intent(context, MessageNotificationActionReceiver::class.java).apply {
            action = MessageNotificationActionReceiver.ACTION_MARK_AS_READ
            putExtra(EXTRA_THREAD_ID, threadId)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        }
        val markReadPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 400_000,
            markReadIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val copyAction = Notification.Action.Builder(
            Icon.createWithResource(context, R.drawable.ic_stat_copy),
            context.getString(R.string.copy_otp_button, otp.code),
            copyPendingIntent,
        ).build()

        val markReadAction = Notification.Action.Builder(
            Icon.createWithResource(context, R.drawable.ic_stat_done),
            context.getString(R.string.mark_as_read),
            markReadPendingIntent,
        ).build()

        val extras = Bundle().apply {
            putBoolean("android.requestPromotedOngoing", true)
            putString("android.shortCriticalText", shortCriticalText)
            putLong(EXTRA_OTP_THREAD_ID, threadId)
            putString(EXTRA_OTP_CODE, otp.code)
        }

        val publicRedacted = Notification.Builder(context, CHANNEL_OTP_LIVE)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.notification_otp_redacted))
            .setCategory(Notification.CATEGORY_MESSAGE)
            .build()

        val builder = Notification.Builder(context, CHANNEL_OTP_LIVE)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(
                Notification.BigTextStyle()
                    .setBigContentTitle(title)
                    .bigText(body)
            )
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicRedacted)
            .setOngoing(true)
            .setColorized(false)
            .setAutoCancel(false)
            .setOnlyAlertOnce(false)
            .setShowWhen(true)
            .setWhen(timestampMillis)
            .setTimeoutAfter(OTP_TIMEOUT_MS)
            .setContentIntent(openPendingIntent)
            .addAction(copyAction)
            .addAction(markReadAction)
            .addExtras(extras)

        // Apply Android 16/17 Live Updates builder APIs cleanly
        applyPromotedLiveUpdateApis(builder, shortCriticalText)

        nm.notify(notificationId, builder.build())
    }

    private fun applyPromotedLiveUpdateApis(
        builder: Notification.Builder,
        shortCriticalText: String,
    ) {
        runCatching { builder.setShortCriticalText(shortCriticalText) }
            .onFailure { Log.d(TAG, "setShortCriticalText fallback via extras: ${it.message}") }
        runCatching { builder.setRequestPromotedOngoing(true) }
            .onFailure { Log.d(TAG, "setRequestPromotedOngoing fallback via extras: ${it.message}") }
    }

    private fun postConversationNotification(
        context: Context,
        threadId: Long,
        address: String,
        displayName: String,
        body: String,
        timestampMillis: Long,
        subId: Int = -1,
        recentMessages: List<MessagingRepository.NotificationMessageEntry> = emptyList(),
        isMuted: Boolean = false,
    ) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val notificationId = conversationNotificationId(threadId)

        val resolvedName = displayName.ifBlank { address.ifBlank { context.getString(R.string.unknown_sender) } }
        val mePerson = Person.Builder()
            .setName(context.getString(R.string.notification_me))
            .build()
        val senderPerson = Person.Builder()
            .setName(resolvedName)
            .setKey(address.ifBlank { resolvedName })
            .build()

        val style = Notification.MessagingStyle(mePerson)
        if (recentMessages.isNotEmpty()) {
            for (entry in recentMessages) {
                style.addMessage(entry.body, entry.timestampMillis, senderPerson)
            }
            val last = recentMessages.last()
            if (last.body != body) {
                style.addMessage(body, timestampMillis, senderPerson)
            }
        } else {
            style.addMessage(body, timestampMillis, senderPerson)
        }

        val openPendingIntent = buildOpenChatPendingIntent(
            context = context,
            threadId = threadId,
            address = address,
            displayName = resolvedName,
            requestCode = notificationId,
        )

        // Inline Direct Reply via RemoteInput (requires explicit Intent + FLAG_MUTABLE on Android 14+)
        val remoteInput = RemoteInput.Builder(KEY_DIRECT_REPLY)
            .setLabel(context.getString(R.string.notification_reply_hint))
            .build()

        val replyIntent = Intent(context, MessageNotificationActionReceiver::class.java).apply {
            action = MessageNotificationActionReceiver.ACTION_DIRECT_REPLY
            putExtra(EXTRA_THREAD_ID, threadId)
            putExtra(EXTRA_ADDRESS, address)
            putExtra(EXTRA_DISPLAY_NAME, resolvedName)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(EXTRA_SUB_ID, subId)
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 100_000,
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val replyAction = Notification.Action.Builder(
            Icon.createWithResource(context, R.drawable.ic_stat_reply),
            context.getString(R.string.notification_reply),
            replyPendingIntent,
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .build()

        val markReadIntent = Intent(context, MessageNotificationActionReceiver::class.java).apply {
            action = MessageNotificationActionReceiver.ACTION_MARK_AS_READ
            putExtra(EXTRA_THREAD_ID, threadId)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        }
        val markReadPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 200_000,
            markReadIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val markReadAction = Notification.Action.Builder(
            Icon.createWithResource(context, R.drawable.ic_stat_done),
            context.getString(R.string.mark_as_read),
            markReadPendingIntent,
        ).build()

        val channelId = if (isMuted) CHANNEL_MESSAGES_SILENT else CHANNEL_MESSAGES
        val builder = Notification.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle(resolvedName)
            .setContentText(body)
            .setStyle(style)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setShowWhen(true)
            .setWhen(timestampMillis)
            .setContentIntent(openPendingIntent)
            .addAction(markReadAction)
        if (isMuted) {
            builder.setSilent(true)
        }

        if (address.isNotBlank()) {
            builder.addAction(replyAction)
        }

        nm.notify(notificationId, builder.build())
    }

    /**
     * Cancels BOTH the standard conversation notification AND any active OTP Live Updates
     * notification associated with [threadId] (scanning activeNotifications to survive restarts).
     */
    fun cancelThreadNotifications(context: Context, threadId: Long) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.cancel(conversationNotificationId(threadId))
        nm.cancel(otpNotificationId(threadId))
        nm.cancel(alertNotificationId(threadId))
        cancelOtpNotificationsByThreadScan(nm, threadId)
    }

    fun cancelOtpNotification(context: Context, notificationId: Int, threadId: Long) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (notificationId > 0) {
            nm.cancel(notificationId)
        }
        if (threadId >= 0L) {
            nm.cancel(otpNotificationId(threadId))
            cancelOtpNotificationsByThreadScan(nm, threadId)
        }
    }

    fun cancelNotificationById(context: Context, notificationId: Int) {
        if (notificationId <= 0) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.cancel(notificationId)
    }

    fun cancelAllNotifications(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.cancelAll()
    }

    private fun cancelOtpNotificationsByThreadScan(nm: NotificationManager, threadId: Long) {
        try {
            val active = nm.activeNotifications ?: return
            for (sbn in active) {
                val taggedThread = sbn.notification.extras?.getLong(EXTRA_OTP_THREAD_ID, -1L) ?: -1L
                if (taggedThread == threadId) {
                    nm.cancel(sbn.tag, sbn.id)
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed scanning activeNotifications for thread $threadId", t)
        }
    }

    private fun buildOpenChatPendingIntent(
        context: Context,
        threadId: Long,
        address: String,
        displayName: String,
        requestCode: Int,
    ): PendingIntent {
        val intent = Intent(context, MessagingActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_THREAD_ID, threadId)
            putExtra(EXTRA_ADDRESS, address)
            putExtra(EXTRA_DISPLAY_NAME, displayName)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun canPostNotifications(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun conversationNotificationId(threadId: Long): Int {
        return CONV_NOTIFICATION_BASE_ID + ((threadId and 0x7FFFL).toInt())
    }

    private fun otpNotificationId(threadId: Long): Int {
        return OTP_NOTIFICATION_BASE_ID + ((threadId and 0x7FFFL).toInt())
    }

    private fun alertNotificationId(threadId: Long): Int {
        return ALERT_NOTIFICATION_BASE_ID + ((threadId and 0x7FFFL).toInt())
    }
}
