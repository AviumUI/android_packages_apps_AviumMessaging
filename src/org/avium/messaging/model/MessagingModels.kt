package org.avium.messaging.model

import android.net.Uri

enum class MessageStatus {
    RECEIVED,
    SENDING,
    SENT,
    DELIVERED,
    FAILED,
}

enum class ConversationFilter {
    ALL,
    UNREAD,
    OTP,
    ARCHIVED,
}

data class MmsPart(
    val partId: Long,
    val contentType: String,
    val text: String? = null,
    val uri: Uri,
    val fileName: String? = null,
) {
    val isImage: Boolean
        get() = contentType.startsWith("image/", ignoreCase = true)

    val isText: Boolean
        get() = contentType.equals("text/plain", ignoreCase = true)

    val isOtherAttachment: Boolean
        get() = !isImage && !isText
}

data class ConversationItem(
    val threadId: Long,
    val address: String,
    val recipientIds: String,
    val contactName: String?,
    val contactPhotoUri: String?,
    val snippet: String,
    val dateMillis: Long,
    val unreadCount: Int,
    val messageCount: Int,
    val detectedOtp: String?,
    val isMms: Boolean,
    val subId: Int,
    val isPinned: Boolean = false,
    val isMuted: Boolean = false,
    val isArchived: Boolean = false,
    val draftText: String? = null,
) {
    val displayName: String
        get() = contactName?.takeIf { it.isNotBlank() } ?: address.ifBlank { "Unknown" }

    val avatarLabel: String
        get() {
            val source = contactName?.trim().takeUnless { it.isNullOrEmpty() } ?: address.trim()
            val firstLetter = source.firstOrNull { it.isLetter() }
            if (firstLetter != null) return firstLetter.uppercase()
            val firstDigit = source.firstOrNull { it.isDigit() }
            return firstDigit?.toString() ?: "#"
        }
}

data class ChatMessage(
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val dateMillis: Long,
    val isOutgoing: Boolean,
    val status: MessageStatus,
    val isMms: Boolean,
    val mmsParts: List<MmsPart> = emptyList(),
    val isMmsNotificationPlaceholder: Boolean = false,
    val mmsContentLocation: String? = null,
    val detectedOtp: String? = null,
    val subId: Int = -1,
    val isRead: Boolean = true,
) {
    val uniqueKey: String
        get() = if (isMms) "mms_$id" else "sms_$id"

    val imageParts: List<MmsPart>
        get() = mmsParts.filter { it.isImage }

    val otherAttachmentParts: List<MmsPart>
        get() = mmsParts.filter { it.isOtherAttachment }
}

data class SimInfo(
    val subscriptionId: Int,
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String,
    val number: String?,
    val iconTint: Int,
) {
    val shortLabel: String
        get() = displayName.ifBlank { carrierName.ifBlank { "SIM ${slotIndex + 1}" } }
}

data class ContactCandidate(
    val contactId: Long,
    val displayName: String,
    val phoneNumber: String,
    val photoUri: String?,
    val label: String?,
)

data class SelectedRecipient(
    val address: String,
    val displayName: String = "",
    val photoUri: String? = null,
) {
    val label: String
        get() = displayName.ifBlank { address }
}

data class ArchiveUndoState(
    val threadId: Long,
    val previousArchived: Boolean,
    val token: Long,
)

sealed interface MessagingDestination {
    data object ConversationList : MessagingDestination

    data class Chat(
        val threadId: Long,
        val address: String,
        val displayName: String,
        val photoUri: String? = null,
    ) : MessagingDestination

    data class NewMessage(
        val initialText: String = "",
        val initialAttachmentUri: Uri? = null,
    ) : MessagingDestination
}

data class MessagingUiState(
    val destination: MessagingDestination = MessagingDestination.ConversationList,
    val conversations: List<ConversationItem> = emptyList(),
    val filteredConversations: List<ConversationItem> = emptyList(),
    val searchQuery: String = "",
    val activeFilter: ConversationFilter = ConversationFilter.ALL,
    val unreadConversationCount: Int = 0,
    val otpConversationCount: Int = 0,
    val archivedConversationCount: Int = 0,
    val bodyMatchedThreadIds: Set<Long> = emptySet(),
    val selectedThreadIds: Set<Long> = emptySet(),
    val selectedMessageKeys: Set<String> = emptySet(),
    val currentMessages: List<ChatMessage> = emptyList(),
    val chatSearchQuery: String = "",
    val isChatSearchVisible: Boolean = false,
    val composerText: String = "",
    val pendingAttachmentUris: List<Uri> = emptyList(),
    val pinnedThreadIds: Set<Long> = emptySet(),
    val mutedThreadIds: Set<Long> = emptySet(),
    val archivedThreadIds: Set<Long> = emptySet(),
    val blockedNumbers: Set<String> = emptySet(),
    val deliveryReportsEnabled: Boolean = false,
    val autoDownloadMmsEnabled: Boolean = true,
    val otpLiveNotificationEnabled: Boolean = true,
    val autoMarkOtpReadEnabled: Boolean = true,
    val activeSims: List<SimInfo> = emptyList(),
    val selectedSubId: Int = -1,
    val isAskEveryTimeSim: Boolean = false,
    val showSendSimChooser: Boolean = false,
    val isDefaultSmsApp: Boolean = true,
    val hasSmsPermission: Boolean = true,
    val hasSendSmsPermission: Boolean = true,
    val hasContactsPermission: Boolean = true,
    val isLoadingConversations: Boolean = true,
    val isRefreshingConversations: Boolean = false,
    val isLoadingMessages: Boolean = false,
    val isSendingMms: Boolean = false,
    val contacts: List<ContactCandidate> = emptyList(),
    val recipientQuery: String = "",
    val selectedRecipients: List<SelectedRecipient> = emptyList(),
    val recentlyCopiedOtp: String? = null,
    val snackbarMessage: String? = null,
    val archiveUndo: ArchiveUndoState? = null,
)
