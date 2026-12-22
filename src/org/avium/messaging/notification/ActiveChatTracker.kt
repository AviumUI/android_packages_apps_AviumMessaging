package org.avium.messaging.notification

/**
 * Tracks whether the user is currently viewing a specific chat thread in the foreground
 * so incoming message receivers avoid firing redundant sound/heads-up notifications
 * for the active conversation.
 */
object ActiveChatTracker {
    @Volatile
    var isAppForeground: Boolean = false

    @Volatile
    var activeThreadId: Long = -1L

    fun isViewingThread(threadId: Long): Boolean {
        return isAppForeground && threadId >= 0L && activeThreadId == threadId
    }
}
