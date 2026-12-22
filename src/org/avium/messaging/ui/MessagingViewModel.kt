package org.avium.messaging.ui

import android.app.Application
import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.telephony.SubscriptionManager
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.avium.messaging.R
import org.avium.messaging.data.MessagingRepository
import org.avium.messaging.data.MmsPduBuilder
import org.avium.messaging.model.ArchiveUndoState
import org.avium.messaging.model.ChatMessage
import org.avium.messaging.model.ConversationFilter
import org.avium.messaging.model.ConversationItem
import org.avium.messaging.model.MessagingDestination
import org.avium.messaging.model.MessagingUiState
import org.avium.messaging.model.SelectedRecipient
import org.avium.messaging.notification.ActiveChatTracker
import org.avium.messaging.notification.MessageNotificationManager

class MessagingViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = MessagingRepository(appContext)
    private val prefs = appContext.getSharedPreferences(MessagingRepository.PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(
        MessagingUiState(
            pinnedThreadIds = loadLongIdSet(MessagingRepository.KEY_PINNED_THREADS),
            mutedThreadIds = loadLongIdSet(MessagingRepository.KEY_MUTED_THREADS),
            archivedThreadIds = loadLongIdSet(MessagingRepository.KEY_ARCHIVED_THREADS),
            deliveryReportsEnabled = prefs.getBoolean(MessagingRepository.KEY_DELIVERY_REPORTS, false),
            autoDownloadMmsEnabled = prefs.getBoolean(MessagingRepository.KEY_AUTO_DOWNLOAD_MMS, true),
            otpLiveNotificationEnabled = prefs.getBoolean(MessagingRepository.KEY_OTP_LIVE_NOTIF, true),
            autoMarkOtpReadEnabled = prefs.getBoolean(MessagingRepository.KEY_AUTO_MARK_OTP_READ, true),
        )
    )
    val uiState: StateFlow<MessagingUiState> = _uiState.asStateFlow()

    private fun loadLongIdSet(key: String): Set<Long> {
        return prefs.getStringSet(key, emptySet())
            .orEmpty()
            .mapNotNull { it.toLongOrNull() }
            .toSet()
    }

    private fun saveLongIdSet(key: String, ids: Set<Long>) {
        prefs.edit().putStringSet(key, ids.map { it.toString() }.toSet()).apply()
    }

    private fun draftKey(threadId: Long): String = "draft_$threadId"

    private fun addressDraftKey(address: String): String? {
        val normalized = address
            .split(',', ';')
            .map { repository.sanitizeRecipientForSend(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
        if (normalized.isEmpty()) return null
        return "draft_addr_${normalized.joinToString("_")}"
    }

    private fun loadDraft(threadId: Long, address: String = ""): String {
        if (threadId >= 0L) {
            val byThread = prefs.getString(draftKey(threadId), "").orEmpty()
            if (byThread.isNotBlank()) return byThread
        }
        val addrKey = addressDraftKey(address)
        if (addrKey != null) {
            val byAddr = prefs.getString(addrKey, "").orEmpty()
            if (byAddr.isNotBlank()) return byAddr
        }
        return ""
    }

    private fun saveDraft(threadId: Long, address: String, text: String) {
        val trimmed = text.trim()
        val editor = prefs.edit()
        val addrKey = addressDraftKey(address)
        if (threadId >= 0L) {
            if (trimmed.isEmpty()) {
                editor.remove(draftKey(threadId))
            } else {
                editor.putString(draftKey(threadId), text)
            }
            if (addrKey != null) {
                editor.remove(addrKey)
            }
        } else if (addrKey != null) {
            if (trimmed.isEmpty()) {
                editor.remove(addrKey)
            } else {
                editor.putString(addrKey, text)
            }
        }
        editor.apply()
    }

    private fun cleanupDeletedThreadMetadata(
        threadIds: Collection<Long>,
        addresses: Collection<String> = emptyList(),
    ) {
        val validIds = threadIds.filter { it >= 0L }.toSet()
        val editor = prefs.edit()
        for (tid in validIds) {
            editor.remove(draftKey(tid))
        }
        for (addr in addresses) {
            addressDraftKey(addr)?.let { editor.remove(it) }
        }
        if (validIds.isNotEmpty()) {
            val nextPinned = _uiState.value.pinnedThreadIds - validIds
            val nextMuted = _uiState.value.mutedThreadIds - validIds
            val nextArchived = _uiState.value.archivedThreadIds - validIds
            editor.putStringSet(MessagingRepository.KEY_PINNED_THREADS, nextPinned.map { it.toString() }.toSet())
            editor.putStringSet(MessagingRepository.KEY_MUTED_THREADS, nextMuted.map { it.toString() }.toSet())
            editor.putStringSet(MessagingRepository.KEY_ARCHIVED_THREADS, nextArchived.map { it.toString() }.toSet())
            _uiState.update {
                it.copy(
                    pinnedThreadIds = nextPinned,
                    mutedThreadIds = nextMuted,
                    archivedThreadIds = nextArchived,
                )
            }
        }
        editor.apply()
    }

    private var observerJob: Job? = null
    private var refreshDebounceJob: Job? = null
    private var loadConversationsJob: Job? = null
    private var loadThreadJob: Job? = null
    private var openChatJob: Job? = null
    private var contactSearchJob: Job? = null
    private var bodySearchJob: Job? = null
    private var copiedResetJob: Job? = null
    private var explicitSimPickedInSession: Boolean = false

    init {
        refreshPermissionsAndStatus()
    }

    fun refreshPermissionsAndStatus() {
        repository.clearContactCache()
        val hasReadSms = repository.hasSmsPermission()
        val hasSendSms = repository.hasSendSmsPermission()
        val hasContacts = repository.hasContactsPermission()
        val isDefault = repository.isDefaultSmsApp()
        val sims = repository.getActiveSims()
        val defaultSubId = SubscriptionManager.getDefaultSmsSubscriptionId()
        val askEveryTime = sims.size > 1 && repository.isAskEveryTimeSmsSim()
        val currentSelected = _uiState.value.selectedSubId
        val resolvedSelectedSubId = when {
            sims.any { it.subscriptionId == currentSelected } -> currentSelected
            sims.any { it.subscriptionId == defaultSubId } -> defaultSubId
            sims.isNotEmpty() -> sims.first().subscriptionId
            SubscriptionManager.isValidSubscriptionId(defaultSubId) -> defaultSubId
            else -> SubscriptionManager.INVALID_SUBSCRIPTION_ID
        }

        _uiState.update { state ->
            state.copy(
                hasSmsPermission = hasReadSms,
                hasSendSmsPermission = hasSendSms,
                hasContactsPermission = hasContacts,
                isDefaultSmsApp = isDefault,
                activeSims = sims,
                selectedSubId = resolvedSelectedSubId,
                isAskEveryTimeSim = askEveryTime,
            )
        }

        if (isDefault) {
            scope.launch(Dispatchers.IO) {
                repository.ensureMmsAutoPersisting()
            }
        }
        scope.launch {
            val blocked = repository.loadBlockedNumbers()
            _uiState.update { it.copy(blockedNumbers = blocked) }
        }

        if (hasReadSms) {
            if (observerJob == null) startObservingDatabase()
            reloadConversations()
            val dest = _uiState.value.destination
            if (dest is MessagingDestination.Chat && dest.threadId >= 0L) {
                ActiveChatTracker.activeThreadId = dest.threadId
                reloadCurrentThread(dest.threadId)
            } else if (dest is MessagingDestination.NewMessage && hasContacts) {
                searchContacts(_uiState.value.recipientQuery)
            }
        } else {
            _uiState.update { it.copy(isLoadingConversations = false) }
        }
    }

    private fun startObservingDatabase() {
        if (!repository.hasSmsPermission()) return
        observerJob?.cancel()
        observerJob = scope.launch {
            repository.observeDatabaseChanges().collect {
                refreshDebounceJob?.cancel()
                refreshDebounceJob = scope.launch {
                    delay(180L)
                    reloadConversations()
                    val dest = _uiState.value.destination
                    if (dest is MessagingDestination.Chat && dest.threadId >= 0L) {
                        reloadCurrentThread(dest.threadId)
                    }
                }
            }
        }
    }

    fun refreshConversations() {
        if (!repository.hasSmsPermission()) {
            _uiState.update { it.copy(isRefreshingConversations = false) }
            return
        }
        _uiState.update { it.copy(isRefreshingConversations = true) }
        repository.clearContactCache()
        reloadConversations()
    }

    fun reloadConversations() {
        loadConversationsJob?.cancel()
        loadConversationsJob = scope.launch {
            val rawAll = repository.loadConversations()
            _uiState.update { state ->
                val pinned = state.pinnedThreadIds
                val muted = state.mutedThreadIds
                val archived = state.archivedThreadIds
                val all = rawAll.map { item ->
                    val draft = loadDraft(item.threadId, item.address).trim().takeIf { it.isNotEmpty() }
                    item.copy(
                        isPinned = item.threadId in pinned,
                        isMuted = item.threadId in muted,
                        isArchived = item.threadId in archived,
                        draftText = draft,
                    )
                }.sortedWith(
                    compareByDescending<ConversationItem> { it.isPinned }
                        .thenByDescending { it.dateMillis }
                )
                val activeInbox = all.filter { !it.isArchived }
                val unreadCount = activeInbox.count { it.unreadCount > 0 }
                val otpCount = activeInbox.count { !it.detectedOtp.isNullOrBlank() }
                val archivedCount = all.count { it.isArchived }
                val nextFilter = if (state.activeFilter == ConversationFilter.ARCHIVED && archivedCount == 0) {
                    ConversationFilter.ALL
                } else {
                    state.activeFilter
                }
                val filtered = applyConversationFilters(all, state.searchQuery, nextFilter, state.bodyMatchedThreadIds)
                val validIds = all.mapTo(HashSet()) { it.threadId }
                val prunedSelection = state.selectedThreadIds.filterTo(HashSet()) { it in validIds }
                state.copy(
                    conversations = all,
                    filteredConversations = filtered,
                    activeFilter = nextFilter,
                    unreadConversationCount = unreadCount,
                    otpConversationCount = otpCount,
                    archivedConversationCount = archivedCount,
                    selectedThreadIds = prunedSelection,
                    isLoadingConversations = false,
                    isRefreshingConversations = false,
                )
            }
        }
    }

    private fun reloadCurrentThread(threadId: Long) {
        if (threadId < 0L) return
        loadThreadJob?.cancel()
        loadThreadJob = scope.launch {
            val messages = repository.loadMessagesForThread(threadId)
            _uiState.update { state ->
                if ((state.destination as? MessagingDestination.Chat)?.threadId == threadId) {
                    state.copy(
                        currentMessages = messages,
                        isLoadingMessages = false,
                    )
                } else {
                    state
                }
            }
            if (messages.any { !it.isRead && !it.isOutgoing }) {
                repository.markThreadAsRead(threadId)
            }
        }
    }

    fun updateSearchQuery(query: String) {
        bodySearchJob?.cancel()
        val trimmed = query.trim()
        _uiState.update { state ->
            val nextBodyMatches = if (trimmed.isEmpty()) emptySet() else state.bodyMatchedThreadIds
            state.copy(
                searchQuery = query,
                bodyMatchedThreadIds = nextBodyMatches,
                filteredConversations = applyConversationFilters(
                    state.conversations,
                    query,
                    state.activeFilter,
                    nextBodyMatches,
                ),
            )
        }
        if (trimmed.isNotEmpty()) {
            bodySearchJob = scope.launch {
                delay(180L)
                val bodyMatched = repository.searchThreadIdsByBody(trimmed)
                _uiState.update { state ->
                    if (state.searchQuery.trim() != trimmed) {
                        state
                    } else {
                        state.copy(
                            bodyMatchedThreadIds = bodyMatched,
                            filteredConversations = applyConversationFilters(
                                state.conversations,
                                state.searchQuery,
                                state.activeFilter,
                                bodyMatched,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun selectFilter(filter: ConversationFilter) {
        _uiState.update { state ->
            state.copy(
                activeFilter = filter,
                filteredConversations = applyConversationFilters(
                    state.conversations,
                    state.searchQuery,
                    filter,
                    state.bodyMatchedThreadIds,
                ),
            )
        }
    }

    private fun applyConversationFilters(
        all: List<ConversationItem>,
        query: String,
        filter: ConversationFilter,
        bodyMatchedThreadIds: Set<Long> = emptySet(),
    ): List<ConversationItem> {
        val byFilter = when (filter) {
            ConversationFilter.ALL -> all.filter { !it.isArchived }
            ConversationFilter.UNREAD -> all.filter { !it.isArchived && it.unreadCount > 0 }
            ConversationFilter.OTP -> all.filter { !it.isArchived && !it.detectedOtp.isNullOrBlank() }
            ConversationFilter.ARCHIVED -> all.filter { it.isArchived }
        }
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return byFilter
        return byFilter.filter { item ->
            item.displayName.contains(trimmed, ignoreCase = true) ||
                item.address.contains(trimmed, ignoreCase = true) ||
                item.snippet.contains(trimmed, ignoreCase = true) ||
                (item.detectedOtp?.contains(trimmed, ignoreCase = true) == true) ||
                (item.threadId in bodyMatchedThreadIds)
        }
    }

    fun openConversation(item: ConversationItem) {
        openChat(
            threadId = item.threadId,
            address = item.address,
            displayName = item.displayName,
            photoUri = item.contactPhotoUri,
            preferredSubId = item.subId,
        )
    }

    fun openChat(
        threadId: Long,
        address: String,
        displayName: String = "",
        photoUri: String? = null,
        initialDraft: String = "",
        initialAttachmentUri: Uri? = null,
        initialAttachmentUris: List<Uri> = emptyList(),
        preferredSubId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
    ) {
        openChatJob?.cancel()
        loadThreadJob?.cancel()
        ActiveChatTracker.activeThreadId = threadId
        explicitSimPickedInSession = false

        val effectiveDraft = initialDraft.ifBlank { loadDraft(threadId, address) }
        val mergedAttachments = (listOfNotNull(initialAttachmentUri) + initialAttachmentUris)
            .distinct()
            .take(MmsPduBuilder.MAX_MMS_ATTACHMENTS)

        _uiState.update { state ->
            val nextSubId = if (
                SubscriptionManager.isValidSubscriptionId(preferredSubId) &&
                state.activeSims.any { it.subscriptionId == preferredSubId }
            ) {
                preferredSubId
            } else {
                state.selectedSubId
            }
            state.copy(
                destination = MessagingDestination.Chat(
                    threadId = threadId,
                    address = address,
                    displayName = displayName.ifBlank { address },
                    photoUri = photoUri,
                ),
                selectedThreadIds = emptySet(),
                selectedMessageKeys = emptySet(),
                selectedRecipients = emptyList(),
                currentMessages = emptyList(),
                isLoadingMessages = threadId >= 0L || address.isNotBlank(),
                composerText = effectiveDraft,
                pendingAttachmentUris = mergedAttachments,
                chatSearchQuery = "",
                isChatSearchVisible = false,
                selectedSubId = nextSubId,
                showSendSimChooser = false,
            )
        }

        openChatJob = scope.launch {
            val resolvedAddress = if (address.isBlank() && threadId >= 0L) {
                withContext(Dispatchers.IO) { repository.resolveThreadAddress(threadId) }
            } else {
                address
            }
            val resolvedName = displayName.ifBlank {
                if (resolvedAddress.isNotBlank()) {
                    withContext(Dispatchers.IO) {
                        val recipients = resolvedAddress
                            .split(',', ';')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                        if (recipients.size > 1) {
                            recipients.joinToString(", ") { repository.resolveContactDisplayName(it) }
                        } else {
                            repository.resolveContactDisplayName(resolvedAddress)
                        }
                    }
                } else {
                    ""
                }
            }
            // Look up existing thread WITHOUT creating an empty orphan thread in mmssms.db
            val resolvedThreadId = if (threadId >= 0L) {
                threadId
            } else if (resolvedAddress.isNotBlank()) {
                withContext(Dispatchers.IO) { repository.findExistingThreadIdByAddress(resolvedAddress) }
            } else {
                -1L
            }

            var shouldLoad = false
            _uiState.update { state ->
                val cur = state.destination as? MessagingDestination.Chat
                if (cur != null && cur.address == address) {
                    val effectiveThreadId = if (cur.threadId >= 0L) cur.threadId else resolvedThreadId
                    shouldLoad = effectiveThreadId >= 0L
                    ActiveChatTracker.activeThreadId = effectiveThreadId
                    val restoredDraft = if (state.composerText.isEmpty() && initialDraft.isBlank()) {
                        loadDraft(effectiveThreadId, resolvedAddress)
                    } else {
                        state.composerText
                    }
                    if (effectiveThreadId >= 0L && restoredDraft.isNotBlank() && threadId < 0L) {
                        saveDraft(effectiveThreadId, resolvedAddress, restoredDraft)
                    }
                    state.copy(
                        destination = cur.copy(
                            threadId = effectiveThreadId,
                            address = resolvedAddress,
                            displayName = resolvedName.ifBlank { resolvedAddress },
                        ),
                        composerText = restoredDraft,
                        isLoadingMessages = shouldLoad && state.currentMessages.isEmpty(),
                    )
                } else {
                    state
                }
            }

            val finalThreadId = (_uiState.value.destination as? MessagingDestination.Chat)?.threadId ?: -1L
            if (shouldLoad && finalThreadId >= 0L) {
                repository.markThreadAsRead(finalThreadId)
                reloadCurrentThread(finalThreadId)
                reloadConversations()
            }
        }
    }

    fun openNewMessage(initialText: String = "", initialAttachmentUri: Uri? = null) {
        openChatJob?.cancel()
        loadThreadJob?.cancel()
        ActiveChatTracker.activeThreadId = -1L

        _uiState.update {
            it.copy(
                destination = MessagingDestination.NewMessage(
                    initialText = initialText,
                    initialAttachmentUri = initialAttachmentUri,
                ),
                recipientQuery = "",
                selectedRecipients = emptyList(),
                selectedThreadIds = emptySet(),
                showSendSimChooser = false,
            )
        }
        searchContacts("")
    }

    fun forwardMessage(body: String, attachmentUri: Uri? = null) {
        val clean = body.trim()
        if (clean.isEmpty() && attachmentUri == null) return
        openNewMessage(initialText = clean, initialAttachmentUri = attachmentUri)
    }

    fun navigateBack() {
        val state = _uiState.value
        when {
            state.selectedThreadIds.isNotEmpty() -> clearSelection()
            state.selectedMessageKeys.isNotEmpty() -> clearMessageSelection()
            state.isChatSearchVisible -> _uiState.update {
                it.copy(isChatSearchVisible = false, chatSearchQuery = "")
            }
            state.destination !is MessagingDestination.ConversationList -> {
                val exitingChat = state.destination as? MessagingDestination.Chat
                if (exitingChat != null) {
                    saveDraft(exitingChat.threadId, exitingChat.address, state.composerText)
                }
                openChatJob?.cancel()
                loadThreadJob?.cancel()
                ActiveChatTracker.activeThreadId = -1L
                explicitSimPickedInSession = false
                _uiState.update {
                    it.copy(
                        destination = MessagingDestination.ConversationList,
                        currentMessages = emptyList(),
                        selectedMessageKeys = emptySet(),
                        selectedRecipients = emptyList(),
                        composerText = "",
                        pendingAttachmentUris = emptyList(),
                        chatSearchQuery = "",
                        isChatSearchVisible = false,
                        isLoadingMessages = false,
                        showSendSimChooser = false,
                    )
                }
                reloadConversations()
            }
        }
    }

    fun updateRecipientQuery(query: String) {
        _uiState.update { it.copy(recipientQuery = query) }
        searchContacts(query)
    }

    private fun searchContacts(query: String) {
        contactSearchJob?.cancel()
        contactSearchJob = scope.launch {
            delay(100L)
            val matches = repository.queryContacts(query)
            _uiState.update { it.copy(contacts = matches) }
        }
    }

    private fun normalizedRecipientKey(address: String): String {
        return repository.sanitizeRecipientForSend(address).ifBlank { address.trim() }.lowercase()
    }

    fun addSelectedRecipient(address: String, displayName: String = "", photoUri: String? = null) {
        val clean = address.trim()
        if (clean.isEmpty()) return
        val key = normalizedRecipientKey(clean)
        _uiState.update { state ->
            val exists = state.selectedRecipients.any { normalizedRecipientKey(it.address) == key }
            val next = if (exists) {
                state.selectedRecipients
            } else {
                state.selectedRecipients + SelectedRecipient(
                    address = clean,
                    displayName = displayName.trim(),
                    photoUri = photoUri,
                )
            }
            state.copy(
                selectedRecipients = next,
                recipientQuery = "",
            )
        }
        searchContacts("")
    }

    fun toggleSelectedRecipient(address: String, displayName: String = "", photoUri: String? = null) {
        val clean = address.trim()
        if (clean.isEmpty()) return
        val key = normalizedRecipientKey(clean)
        val currentlySelected = _uiState.value.selectedRecipients.any {
            normalizedRecipientKey(it.address) == key
        }
        if (currentlySelected) {
            removeSelectedRecipient(clean)
        } else {
            addSelectedRecipient(clean, displayName, photoUri)
        }
    }

    fun removeSelectedRecipient(address: String) {
        val key = normalizedRecipientKey(address)
        _uiState.update { state ->
            state.copy(
                selectedRecipients = state.selectedRecipients.filterNot {
                    normalizedRecipientKey(it.address) == key
                }
            )
        }
    }

    fun confirmSelectedRecipients() {
        val state = _uiState.value
        val newMsg = state.destination as? MessagingDestination.NewMessage
        val initialText = newMsg?.initialText.orEmpty()
        val initialAttachment = newMsg?.initialAttachmentUri
        val trimmedQuery = state.recipientQuery.trim()
        val recipients = buildList {
            addAll(state.selectedRecipients)
            if (trimmedQuery.isNotEmpty() && trimmedQuery.any { it.isDigit() }) {
                val queryKey = normalizedRecipientKey(trimmedQuery)
                if (none { normalizedRecipientKey(it.address) == queryKey }) {
                    add(SelectedRecipient(address = trimmedQuery))
                }
            }
        }
        if (recipients.isEmpty()) return
        if (recipients.size == 1) {
            val only = recipients.first()
            openChat(
                threadId = -1L,
                address = only.address,
                displayName = only.displayName,
                photoUri = only.photoUri,
                initialDraft = initialText,
                initialAttachmentUri = initialAttachment,
            )
        } else {
            val joinedAddresses = recipients.joinToString(", ") { it.address }
            val joinedNames = recipients.joinToString(", ") { it.label }
            openChat(
                threadId = -1L,
                address = joinedAddresses,
                displayName = joinedNames,
                photoUri = null,
                initialDraft = initialText,
                initialAttachmentUri = initialAttachment,
            )
        }
    }

    fun startChatWithRecipient(address: String, displayName: String = "", photoUri: String? = null) {
        val newMsg = _uiState.value.destination as? MessagingDestination.NewMessage
        val initialText = newMsg?.initialText.orEmpty()
        val initialAttachment = newMsg?.initialAttachmentUri
        val clean = address.trim()
        if (clean.isEmpty()) return
        openChat(
            threadId = -1L,
            address = clean,
            displayName = displayName,
            photoUri = photoUri,
            initialDraft = initialText,
            initialAttachmentUri = initialAttachment,
        )
    }

    fun updateComposerText(text: String) {
        val chat = _uiState.value.destination as? MessagingDestination.Chat
        if (chat != null) {
            saveDraft(chat.threadId, chat.address, text)
        }
        _uiState.update { it.copy(composerText = text) }
    }

    fun attachMedia(uri: Uri) {
        attachMediaList(listOf(uri))
    }

    fun attachMediaList(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _uiState.update { state ->
            val combined = (state.pendingAttachmentUris + uris).distinct()
            val capped = combined.take(MmsPduBuilder.MAX_MMS_ATTACHMENTS)
            val truncated = combined.size > MmsPduBuilder.MAX_MMS_ATTACHMENTS
            state.copy(
                pendingAttachmentUris = capped,
                snackbarMessage = if (truncated) {
                    appContext.getString(R.string.mms_max_attachments_toast)
                } else {
                    state.snackbarMessage
                },
            )
        }
    }

    fun removeAttachment(uri: Uri) {
        _uiState.update { state ->
            state.copy(pendingAttachmentUris = state.pendingAttachmentUris.filterNot { it == uri })
        }
    }

    fun clearAttachments() {
        _uiState.update { it.copy(pendingAttachmentUris = emptyList()) }
    }

    fun togglePinThread(threadId: Long) {
        if (threadId < 0L) return
        val next = _uiState.value.pinnedThreadIds.toMutableSet()
        val pinnedNow = if (!next.add(threadId)) {
            next.remove(threadId)
            false
        } else {
            true
        }
        saveLongIdSet(MessagingRepository.KEY_PINNED_THREADS, next)
        _uiState.update { state ->
            val updated = state.conversations.map { item ->
                if (item.threadId == threadId) item.copy(isPinned = pinnedNow) else item
            }.sortedWith(
                compareByDescending<ConversationItem> { it.isPinned }
                    .thenByDescending { it.dateMillis }
            )
            state.copy(
                pinnedThreadIds = next,
                conversations = updated,
                filteredConversations = applyConversationFilters(
                    updated,
                    state.searchQuery,
                    state.activeFilter,
                    state.bodyMatchedThreadIds,
                ),
                snackbarMessage = appContext.getString(
                    if (pinnedNow) R.string.conversation_pinned else R.string.conversation_unpinned
                ),
            )
        }
    }

    fun togglePinSelected() {
        val ids = _uiState.value.selectedThreadIds
        if (ids.isEmpty()) return
        val currentPinned = _uiState.value.pinnedThreadIds
        val allPinned = ids.all { it in currentPinned }
        val next = currentPinned.toMutableSet()
        if (allPinned) {
            next.removeAll(ids)
        } else {
            next.addAll(ids)
        }
        saveLongIdSet(MessagingRepository.KEY_PINNED_THREADS, next)
        _uiState.update { state ->
            val updated = state.conversations.map { item ->
                item.copy(isPinned = item.threadId in next)
            }.sortedWith(
                compareByDescending<ConversationItem> { it.isPinned }
                    .thenByDescending { it.dateMillis }
            )
            state.copy(
                pinnedThreadIds = next,
                selectedThreadIds = emptySet(),
                conversations = updated,
                filteredConversations = applyConversationFilters(
                    updated,
                    state.searchQuery,
                    state.activeFilter,
                    state.bodyMatchedThreadIds,
                ),
                snackbarMessage = appContext.getString(
                    if (allPinned) R.string.conversation_unpinned else R.string.conversation_pinned
                ),
            )
        }
    }

    fun toggleMuteThread(threadId: Long) {
        if (threadId < 0L) return
        val next = _uiState.value.mutedThreadIds.toMutableSet()
        val mutedNow = if (!next.add(threadId)) {
            next.remove(threadId)
            false
        } else {
            true
        }
        saveLongIdSet(MessagingRepository.KEY_MUTED_THREADS, next)
        _uiState.update { state ->
            val updated = state.conversations.map { item ->
                if (item.threadId == threadId) item.copy(isMuted = mutedNow) else item
            }
            state.copy(
                mutedThreadIds = next,
                conversations = updated,
                filteredConversations = applyConversationFilters(
                    updated,
                    state.searchQuery,
                    state.activeFilter,
                    state.bodyMatchedThreadIds,
                ),
                snackbarMessage = appContext.getString(
                    if (mutedNow) R.string.conversation_muted else R.string.conversation_unmuted
                ),
            )
        }
    }

    fun toggleMuteSelected() {
        val ids = _uiState.value.selectedThreadIds
        if (ids.isEmpty()) return
        val currentMuted = _uiState.value.mutedThreadIds
        val allMuted = ids.all { it in currentMuted }
        val next = currentMuted.toMutableSet()
        if (allMuted) {
            next.removeAll(ids)
        } else {
            next.addAll(ids)
        }
        saveLongIdSet(MessagingRepository.KEY_MUTED_THREADS, next)
        _uiState.update { state ->
            val updated = state.conversations.map { item ->
                item.copy(isMuted = item.threadId in next)
            }
            state.copy(
                mutedThreadIds = next,
                selectedThreadIds = emptySet(),
                conversations = updated,
                filteredConversations = applyConversationFilters(
                    updated,
                    state.searchQuery,
                    state.activeFilter,
                    state.bodyMatchedThreadIds,
                ),
                snackbarMessage = appContext.getString(
                    if (allMuted) R.string.conversation_unmuted else R.string.conversation_muted
                ),
            )
        }
    }

    fun toggleArchiveThread(threadId: Long) {
        if (threadId < 0L) return
        val next = _uiState.value.archivedThreadIds.toMutableSet()
        val archivedNow = if (!next.add(threadId)) {
            next.remove(threadId)
            false
        } else {
            true
        }
        saveLongIdSet(MessagingRepository.KEY_ARCHIVED_THREADS, next)
        _uiState.update { state ->
            val updated = state.conversations.map { item ->
                if (item.threadId == threadId) item.copy(isArchived = archivedNow) else item
            }
            val activeInbox = updated.filter { !it.isArchived }
            val archivedCount = updated.count { it.isArchived }
            val nextFilter = if (state.activeFilter == ConversationFilter.ARCHIVED && archivedCount == 0) {
                ConversationFilter.ALL
            } else {
                state.activeFilter
            }
            state.copy(
                archivedThreadIds = next,
                conversations = updated,
                activeFilter = nextFilter,
                unreadConversationCount = activeInbox.count { it.unreadCount > 0 },
                otpConversationCount = activeInbox.count { !it.detectedOtp.isNullOrBlank() },
                archivedConversationCount = archivedCount,
                filteredConversations = applyConversationFilters(
                    updated,
                    state.searchQuery,
                    nextFilter,
                    state.bodyMatchedThreadIds,
                ),
                snackbarMessage = appContext.getString(
                    if (archivedNow) R.string.conversation_archived else R.string.conversation_unarchived
                ),
            )
        }
    }

    fun toggleArchiveSelected() {
        val ids = _uiState.value.selectedThreadIds
        if (ids.isEmpty()) return
        val currentArchived = _uiState.value.archivedThreadIds
        val allArchived = ids.all { it in currentArchived }
        val next = currentArchived.toMutableSet()
        if (allArchived) {
            next.removeAll(ids)
        } else {
            next.addAll(ids)
        }
        saveLongIdSet(MessagingRepository.KEY_ARCHIVED_THREADS, next)
        _uiState.update { state ->
            val updated = state.conversations.map { item ->
                item.copy(isArchived = item.threadId in next)
            }
            val activeInbox = updated.filter { !it.isArchived }
            val archivedCount = updated.count { it.isArchived }
            val nextFilter = if (state.activeFilter == ConversationFilter.ARCHIVED && archivedCount == 0) {
                ConversationFilter.ALL
            } else {
                state.activeFilter
            }
            state.copy(
                archivedThreadIds = next,
                selectedThreadIds = emptySet(),
                conversations = updated,
                activeFilter = nextFilter,
                unreadConversationCount = activeInbox.count { it.unreadCount > 0 },
                otpConversationCount = activeInbox.count { !it.detectedOtp.isNullOrBlank() },
                archivedConversationCount = archivedCount,
                filteredConversations = applyConversationFilters(
                    updated,
                    state.searchQuery,
                    nextFilter,
                    state.bodyMatchedThreadIds,
                ),
                snackbarMessage = appContext.getString(
                    if (allArchived) R.string.conversation_unarchived else R.string.conversation_archived
                ),
            )
        }
    }

    fun blockAddress(address: String) {
        val clean = address.trim()
        if (clean.isEmpty()) return
        scope.launch {
            repository.blockNumber(clean)
            val blocked = repository.loadBlockedNumbers()
            _uiState.update {
                it.copy(
                    blockedNumbers = blocked,
                    snackbarMessage = appContext.getString(R.string.number_blocked_toast),
                )
            }
        }
    }

    fun unblockAddress(address: String) {
        val clean = address.trim()
        if (clean.isEmpty()) return
        scope.launch {
            repository.unblockNumber(clean)
            val blocked = repository.loadBlockedNumbers()
            _uiState.update {
                it.copy(
                    blockedNumbers = blocked,
                    snackbarMessage = appContext.getString(R.string.number_unblocked_toast),
                )
            }
        }
    }

    fun blockSelectedConversations() {
        val state = _uiState.value
        val targets = state.conversations
            .filter { it.threadId in state.selectedThreadIds }
            .map { it.address }
            .filter { it.isNotBlank() && !it.contains(',') && !it.contains(';') }
            .distinct()
        clearSelection()
        if (targets.isEmpty()) return
        scope.launch {
            for (addr in targets) {
                repository.blockNumber(addr)
            }
            val blocked = repository.loadBlockedNumbers()
            _uiState.update {
                it.copy(
                    blockedNumbers = blocked,
                    snackbarMessage = appContext.getString(R.string.number_blocked_toast),
                )
            }
        }
    }

    fun setDeliveryReportsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(MessagingRepository.KEY_DELIVERY_REPORTS, enabled).apply()
        _uiState.update { it.copy(deliveryReportsEnabled = enabled) }
    }

    fun setAutoDownloadMmsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(MessagingRepository.KEY_AUTO_DOWNLOAD_MMS, enabled).apply()
        _uiState.update { it.copy(autoDownloadMmsEnabled = enabled) }
    }

    fun setOtpLiveNotificationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(MessagingRepository.KEY_OTP_LIVE_NOTIF, enabled).apply()
        _uiState.update { it.copy(otpLiveNotificationEnabled = enabled) }
    }

    fun setAutoMarkOtpReadEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(MessagingRepository.KEY_AUTO_MARK_OTP_READ, enabled).apply()
        _uiState.update { it.copy(autoMarkOtpReadEnabled = enabled) }
    }

    fun swipeToggleReadUnread(item: ConversationItem) {
        if (!repository.isDefaultSmsApp()) {
            _uiState.update {
                it.copy(snackbarMessage = appContext.getString(R.string.default_sms_required_for_action))
            }
            return
        }
        scope.launch {
            if (item.unreadCount > 0) {
                repository.markThreadAsRead(item.threadId)
                _uiState.update {
                    it.copy(
                        snackbarMessage = appContext.getString(R.string.marked_as_read_toast),
                        archiveUndo = null,
                    )
                }
                reloadConversations()
            } else {
                val markedUnread = repository.markThreadAsUnread(item.threadId)
                if (markedUnread) {
                    _uiState.update {
                        it.copy(
                            snackbarMessage = appContext.getString(R.string.marked_as_unread_toast),
                            archiveUndo = null,
                        )
                    }
                    reloadConversations()
                } else {
                    togglePinThread(item.threadId)
                }
            }
        }
    }

    fun swipeToggleArchive(item: ConversationItem) {
        val threadId = item.threadId
        if (threadId < 0L) return
        val wasArchived = item.isArchived
        val nextArchived = !wasArchived
        val nextSet = _uiState.value.archivedThreadIds.toMutableSet()
        if (nextArchived) {
            nextSet.add(threadId)
        } else {
            nextSet.remove(threadId)
        }
        saveLongIdSet(MessagingRepository.KEY_ARCHIVED_THREADS, nextSet)
        val undoToken = System.nanoTime()
        _uiState.update { state ->
            val updated = state.conversations.map { conv ->
                if (conv.threadId == threadId) conv.copy(isArchived = nextArchived) else conv
            }
            val activeInbox = updated.filter { !it.isArchived }
            val archivedCount = updated.count { it.isArchived }
            val nextFilter = if (state.activeFilter == ConversationFilter.ARCHIVED && archivedCount == 0) {
                ConversationFilter.ALL
            } else {
                state.activeFilter
            }
            state.copy(
                archivedThreadIds = nextSet,
                conversations = updated,
                activeFilter = nextFilter,
                unreadConversationCount = activeInbox.count { it.unreadCount > 0 },
                otpConversationCount = activeInbox.count { !it.detectedOtp.isNullOrBlank() },
                archivedConversationCount = archivedCount,
                filteredConversations = applyConversationFilters(
                    updated,
                    state.searchQuery,
                    nextFilter,
                    state.bodyMatchedThreadIds,
                ),
                snackbarMessage = appContext.getString(
                    if (nextArchived) R.string.swipe_archived_snackbar else R.string.swipe_unarchived_snackbar
                ),
                archiveUndo = ArchiveUndoState(
                    threadId = threadId,
                    previousArchived = wasArchived,
                    token = undoToken,
                ),
            )
        }
    }

    fun undoArchive(threadId: Long, restoreArchived: Boolean) {
        if (threadId < 0L) return
        val nextSet = _uiState.value.archivedThreadIds.toMutableSet()
        if (restoreArchived) {
            nextSet.add(threadId)
        } else {
            nextSet.remove(threadId)
        }
        saveLongIdSet(MessagingRepository.KEY_ARCHIVED_THREADS, nextSet)
        _uiState.update { state ->
            val updated = state.conversations.map { conv ->
                if (conv.threadId == threadId) conv.copy(isArchived = restoreArchived) else conv
            }
            val activeInbox = updated.filter { !it.isArchived }
            val archivedCount = updated.count { it.isArchived }
            val nextFilter = if (state.activeFilter == ConversationFilter.ARCHIVED && archivedCount == 0) {
                ConversationFilter.ALL
            } else {
                state.activeFilter
            }
            state.copy(
                archivedThreadIds = nextSet,
                conversations = updated,
                activeFilter = nextFilter,
                unreadConversationCount = activeInbox.count { it.unreadCount > 0 },
                otpConversationCount = activeInbox.count { !it.detectedOtp.isNullOrBlank() },
                archivedConversationCount = archivedCount,
                filteredConversations = applyConversationFilters(
                    updated,
                    state.searchQuery,
                    nextFilter,
                    state.bodyMatchedThreadIds,
                ),
                archiveUndo = null,
            )
        }
    }

    fun selectSim(subId: Int) {
        explicitSimPickedInSession = true
        _uiState.update { it.copy(selectedSubId = subId, showSendSimChooser = false) }
    }

    fun dismissSendSimChooser() {
        _uiState.update { it.copy(showSendSimChooser = false) }
    }

    fun confirmSendWithSim(subId: Int) {
        explicitSimPickedInSession = true
        _uiState.update { it.copy(selectedSubId = subId, showSendSimChooser = false) }
        dispatchCurrentMessage(subId)
    }

    fun sendCurrentMessage() {
        val state = _uiState.value
        val chat = state.destination as? MessagingDestination.Chat ?: return
        val body = state.composerText.trim()
        val attachmentUris = state.pendingAttachmentUris
        if ((body.isEmpty() && attachmentUris.isEmpty()) || chat.address.isBlank()) return

        if (!repository.hasSendSmsPermission()) {
            _uiState.update {
                it.copy(
                    hasSendSmsPermission = false,
                    snackbarMessage = appContext.getString(R.string.sms_permission_required_to_send),
                )
            }
            return
        }

        if (state.activeSims.size > 1 && repository.isAskEveryTimeSmsSim() && !explicitSimPickedInSession) {
            _uiState.update { it.copy(showSendSimChooser = true, isAskEveryTimeSim = true) }
            return
        }

        dispatchCurrentMessage(state.selectedSubId)
    }

    private fun dispatchCurrentMessage(targetSubId: Int) {
        val state = _uiState.value
        val chat = state.destination as? MessagingDestination.Chat ?: return
        val body = state.composerText.trim()
        val attachmentUris = state.pendingAttachmentUris
        if ((body.isEmpty() && attachmentUris.isEmpty()) || chat.address.isBlank()) return

        if (!repository.hasSendSmsPermission()) {
            _uiState.update {
                it.copy(
                    hasSendSmsPermission = false,
                    snackbarMessage = appContext.getString(R.string.sms_permission_required_to_send),
                )
            }
            return
        }

        saveDraft(chat.threadId, chat.address, "")
        _uiState.update { it.copy(composerText = "", pendingAttachmentUris = emptyList()) }

        scope.launch {
            val outcome = if (attachmentUris.isNotEmpty()) {
                _uiState.update { it.copy(isSendingMms = true) }
                try {
                    repository.sendMms(
                        destinationAddress = chat.address,
                        body = body,
                        imageUris = attachmentUris,
                        subId = targetSubId,
                    )
                } finally {
                    _uiState.update { it.copy(isSendingMms = false) }
                }
            } else {
                repository.sendSms(
                    destinationAddress = chat.address,
                    body = body,
                    subId = targetSubId,
                )
            }

            // Always bind destination.threadId when TelephonyProvider created/resolved a thread
            val effectiveThreadId = when {
                outcome.threadId >= 0L -> outcome.threadId
                chat.threadId >= 0L -> chat.threadId
                else -> -1L
            }

            if (effectiveThreadId >= 0L) {
                ActiveChatTracker.activeThreadId = effectiveThreadId
                _uiState.update { s ->
                    val cur = s.destination as? MessagingDestination.Chat
                    if (cur != null && cur.address == chat.address) {
                        s.copy(
                            destination = cur.copy(threadId = effectiveThreadId),
                            isLoadingMessages = false,
                        )
                    } else {
                        s
                    }
                }
            }

            if (outcome.isSuccess) {
                if (outcome.isMultiRecipient) {
                    val recipientCount = chat.address
                        .split(',', ';')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .size
                        .coerceAtLeast(2)
                    ActiveChatTracker.activeThreadId = -1L
                    explicitSimPickedInSession = false
                    _uiState.update {
                        it.copy(
                            destination = MessagingDestination.ConversationList,
                            currentMessages = emptyList(),
                            selectedMessageKeys = emptySet(),
                            composerText = "",
                            pendingAttachmentUris = emptyList(),
                            chatSearchQuery = "",
                            isChatSearchVisible = false,
                            isLoadingMessages = false,
                            showSendSimChooser = false,
                            snackbarMessage = appContext.getString(R.string.multi_recipient_sent_toast, recipientCount),
                        )
                    }
                    reloadConversations()
                    return@launch
                }
                if (effectiveThreadId >= 0L) {
                    reloadCurrentThread(effectiveThreadId)
                }
                reloadConversations()

                // When not holding ROLE_SMS, Android SmsManager auto-persists the sent row
                // asynchronously after radio handoff - do one follow-up refresh so it appears!
                if (!outcome.persistedRow) {
                    delay(650L)
                    val refreshedThreadId = if (effectiveThreadId >= 0L) {
                        effectiveThreadId
                    } else {
                        withContext(Dispatchers.IO) { repository.findExistingThreadIdByAddress(chat.address) }
                    }
                    if (refreshedThreadId >= 0L) {
                        _uiState.update { s ->
                            val cur = s.destination as? MessagingDestination.Chat
                            if (cur != null && cur.address == chat.address && cur.threadId < 0L) {
                                ActiveChatTracker.activeThreadId = refreshedThreadId
                                s.copy(destination = cur.copy(threadId = refreshedThreadId))
                            } else {
                                s
                            }
                        }
                        reloadCurrentThread(refreshedThreadId)
                    }
                    reloadConversations()
                }
            } else {
                if (effectiveThreadId >= 0L && outcome.persistedRow) {
                    reloadCurrentThread(effectiveThreadId)
                }
                _uiState.update { s ->
                    // Restore text & attachments if nothing was persisted so the user's message is never lost
                    val restoredComposer = if (!outcome.persistedRow && s.composerText.isEmpty()) {
                        body
                    } else {
                        s.composerText
                    }
                    val restoredAttachments = if (!outcome.persistedRow && s.pendingAttachmentUris.isEmpty()) {
                        attachmentUris
                    } else {
                        s.pendingAttachmentUris
                    }
                    s.copy(
                        composerText = restoredComposer,
                        pendingAttachmentUris = restoredAttachments,
                        snackbarMessage = appContext.getString(R.string.sms_sent_failed),
                    )
                }
            }
        }
    }

    fun retryFailedMessage(message: ChatMessage) {
        val chat = _uiState.value.destination as? MessagingDestination.Chat ?: return
        val targetAddress = message.address.ifBlank { chat.address }
        val imageUris = if (message.isMms) message.imageParts.map { it.uri } else emptyList()
        if (targetAddress.isBlank()) return
        if (!message.isMms && message.body.isBlank()) return
        if (message.isMms && message.body.isBlank() && imageUris.isEmpty()) return

        if (!repository.hasSendSmsPermission()) {
            _uiState.update {
                it.copy(
                    hasSendSmsPermission = false,
                    snackbarMessage = appContext.getString(R.string.sms_permission_required_to_send),
                )
            }
            return
        }

        val resolvedSubId = if (SubscriptionManager.isValidSubscriptionId(message.subId)) {
            message.subId
        } else {
            _uiState.value.selectedSubId
        }

        scope.launch {
            val outcome = if (message.isMms) {
                repository.sendMms(
                    destinationAddress = targetAddress,
                    body = message.body,
                    imageUris = imageUris,
                    subId = resolvedSubId,
                    retryMmsId = message.id,
                )
            } else {
                repository.sendSms(
                    destinationAddress = targetAddress,
                    body = message.body,
                    subId = resolvedSubId,
                    retryMessageId = message.id,
                )
            }
            if (outcome.isFailure) {
                _uiState.update {
                    it.copy(snackbarMessage = appContext.getString(R.string.sms_sent_failed))
                }
            }
            if (chat.threadId >= 0L) {
                reloadCurrentThread(chat.threadId)
            }
            reloadConversations()
        }
    }

    fun downloadMmsPlaceholder(message: ChatMessage) {
        val location = message.mmsContentLocation?.trim().orEmpty()
        if (location.isEmpty()) {
            _uiState.update {
                it.copy(snackbarMessage = appContext.getString(R.string.mms_download_failed_toast))
            }
            return
        }
        val placeholderUri = if (message.id > 0L) {
            ContentUris.withAppendedId(Telephony.Mms.CONTENT_URI, message.id)
        } else {
            null
        }
        scope.launch {
            val started = withContext(Dispatchers.IO) {
                repository.downloadMms(
                    contentLocation = location,
                    subId = message.subId,
                    senderHint = message.address,
                    subjectHint = message.body,
                    placeholderUri = placeholderUri,
                )
            }
            _uiState.update {
                it.copy(
                    snackbarMessage = appContext.getString(
                        if (started) R.string.mms_downloading_toast else R.string.mms_download_failed_toast
                    )
                )
            }
        }
    }

    fun copyOtp(code: String, threadId: Long = -1L) {
        if (code.isBlank()) return
        runCatching {
            val clipboard = appContext.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("OTP", code))
        }

        if (threadId >= 0L) {
            MessageNotificationManager.cancelOtpNotification(appContext, -1, threadId)
            if (_uiState.value.autoMarkOtpReadEnabled) {
                scope.launch {
                    repository.markThreadAsRead(threadId)
                    reloadConversations()
                }
            }
        }

        _uiState.update {
            it.copy(
                recentlyCopiedOtp = code,
                snackbarMessage = appContext.getString(R.string.otp_copied_toast, code),
            )
        }
        copiedResetJob?.cancel()
        copiedResetJob = scope.launch {
            delay(2500L)
            _uiState.update { if (it.recentlyCopiedOtp == code) it.copy(recentlyCopiedOtp = null) else it }
        }
    }

    fun copyText(text: String) {
        if (text.isBlank()) return
        runCatching {
            val clipboard = appContext.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("Message", text))
        }
        _uiState.update {
            it.copy(snackbarMessage = appContext.getString(R.string.message_copied_toast))
        }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null, archiveUndo = null) }
    }

    fun toggleThreadSelection(threadId: Long) {
        _uiState.update { state ->
            val next = state.selectedThreadIds.toMutableSet()
            if (!next.add(threadId)) {
                next.remove(threadId)
            }
            state.copy(selectedThreadIds = next)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedThreadIds = emptySet()) }
    }

    fun markSelectedAsRead() {
        val ids = _uiState.value.selectedThreadIds.toList()
        if (ids.isEmpty()) return
        if (!repository.isDefaultSmsApp()) {
            _uiState.update {
                it.copy(snackbarMessage = appContext.getString(R.string.default_sms_required_for_action))
            }
            return
        }
        clearSelection()
        scope.launch {
            for (id in ids) {
                repository.markThreadAsRead(id)
            }
            reloadConversations()
        }
    }

    fun deleteSelectedThreads() {
        val state = _uiState.value
        val ids = state.selectedThreadIds.toList()
        if (ids.isEmpty()) return
        val addresses = state.conversations
            .filter { it.threadId in state.selectedThreadIds }
            .map { it.address }
        if (!repository.isDefaultSmsApp()) {
            _uiState.update {
                it.copy(snackbarMessage = appContext.getString(R.string.default_sms_required_for_action))
            }
            return
        }
        clearSelection()
        scope.launch {
            val deleted = repository.deleteThreads(ids)
            if (deleted) {
                cleanupDeletedThreadMetadata(ids, addresses)
            } else {
                _uiState.update {
                    it.copy(snackbarMessage = appContext.getString(R.string.default_sms_required_for_action))
                }
            }
            reloadConversations()
        }
    }

    fun markAllAsRead() {
        if (!repository.isDefaultSmsApp()) {
            _uiState.update {
                it.copy(snackbarMessage = appContext.getString(R.string.default_sms_required_for_action))
            }
            return
        }
        scope.launch {
            val ok = repository.markAllAsRead()
            _uiState.update {
                it.copy(
                    snackbarMessage = appContext.getString(
                        if (ok) R.string.marked_all_read_toast else R.string.default_sms_required_for_action
                    ),
                    archiveUndo = null,
                )
            }
            reloadConversations()
        }
    }

    fun markVisibleAsRead() {
        if (!repository.isDefaultSmsApp()) {
            _uiState.update {
                it.copy(snackbarMessage = appContext.getString(R.string.default_sms_required_for_action))
            }
            return
        }
        val state = _uiState.value
        val visibleUnreadIds = state.filteredConversations
            .filter { it.unreadCount > 0 }
            .map { it.threadId }
        if (visibleUnreadIds.isEmpty()) return
        scope.launch {
            val ok = if (state.activeFilter == ConversationFilter.ALL && state.searchQuery.isBlank()) {
                repository.markAllAsRead()
            } else {
                repository.markThreadsAsRead(visibleUnreadIds)
            }
            _uiState.update {
                it.copy(
                    snackbarMessage = appContext.getString(
                        if (ok) R.string.marked_all_read_toast else R.string.default_sms_required_for_action
                    ),
                    archiveUndo = null,
                )
            }
            reloadConversations()
        }
    }

    /**
     * Pre-selects read OTP conversations older than 1 day (or all active OTP conversations if none
     * are older than 1 day) for one-tap batch cleanup. Returns (selectedCount, isOldReadSubset).
     */
    fun selectOtpThreadsForCleanup(): Pair<Int, Boolean> {
        val state = _uiState.value
        val activeOtps = state.conversations.filter { !it.isArchived && !it.detectedOtp.isNullOrBlank() }
        if (activeOtps.isEmpty()) return 0 to false
        val oneDayCutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        val oldReadOtps = activeOtps.filter { it.unreadCount == 0 && it.dateMillis in 1L..oneDayCutoff }
        val targets = if (oldReadOtps.isNotEmpty()) oldReadOtps else activeOtps
        val targetIds = targets.mapTo(HashSet()) { it.threadId }
        _uiState.update {
            it.copy(
                activeFilter = ConversationFilter.OTP,
                selectedThreadIds = targetIds,
                filteredConversations = applyConversationFilters(
                    it.conversations,
                    it.searchQuery,
                    ConversationFilter.OTP,
                    it.bodyMatchedThreadIds,
                ),
            )
        }
        return targets.size to oldReadOtps.isNotEmpty()
    }

    fun deleteCurrentThread() {
        val chat = _uiState.value.destination as? MessagingDestination.Chat ?: return
        if (!repository.isDefaultSmsApp()) {
            _uiState.update {
                it.copy(snackbarMessage = appContext.getString(R.string.default_sms_required_for_action))
            }
            return
        }
        scope.launch {
            val deleted = if (chat.threadId >= 0L) {
                repository.deleteThread(chat.threadId)
            } else {
                true
            }
            if (deleted) {
                cleanupDeletedThreadMetadata(listOf(chat.threadId), listOf(chat.address))
                ActiveChatTracker.activeThreadId = -1L
                _uiState.update {
                    it.copy(
                        destination = MessagingDestination.ConversationList,
                        currentMessages = emptyList(),
                        selectedMessageKeys = emptySet(),
                        composerText = "",
                        pendingAttachmentUris = emptyList(),
                        showSendSimChooser = false,
                    )
                }
            } else {
                _uiState.update {
                    it.copy(snackbarMessage = appContext.getString(R.string.default_sms_required_for_action))
                }
            }
            reloadConversations()
        }
    }

    fun toggleMessageSelection(messageKey: String) {
        _uiState.update { state ->
            val next = state.selectedMessageKeys.toMutableSet()
            if (!next.add(messageKey)) {
                next.remove(messageKey)
            }
            state.copy(selectedMessageKeys = next)
        }
    }

    fun clearMessageSelection() {
        _uiState.update { it.copy(selectedMessageKeys = emptySet()) }
    }

    fun deleteSelectedMessages() {
        val state = _uiState.value
        val chat = state.destination as? MessagingDestination.Chat ?: return
        val targets = state.currentMessages.filter { it.uniqueKey in state.selectedMessageKeys }
        if (targets.isEmpty()) return
        if (!repository.isDefaultSmsApp()) {
            _uiState.update {
                it.copy(snackbarMessage = appContext.getString(R.string.default_sms_required_for_action))
            }
            return
        }
        clearMessageSelection()
        scope.launch {
            val deleted = repository.deleteMessages(targets.map { it.id to it.isMms })
            if (!deleted) {
                _uiState.update {
                    it.copy(snackbarMessage = appContext.getString(R.string.default_sms_required_for_action))
                }
            }
            if (chat.threadId >= 0L) {
                val remaining = repository.loadMessagesForThread(chat.threadId)
                if (remaining.isEmpty()) {
                    cleanupDeletedThreadMetadata(listOf(chat.threadId), listOf(chat.address))
                    ActiveChatTracker.activeThreadId = -1L
                    _uiState.update {
                        it.copy(
                            destination = MessagingDestination.ConversationList,
                            currentMessages = emptyList(),
                            selectedMessageKeys = emptySet(),
                            composerText = "",
                            pendingAttachmentUris = emptyList(),
                            showSendSimChooser = false,
                        )
                    }
                } else {
                    _uiState.update {
                        if ((it.destination as? MessagingDestination.Chat)?.threadId == chat.threadId) {
                            it.copy(currentMessages = remaining, isLoadingMessages = false)
                        } else {
                            it
                        }
                    }
                }
            }
            reloadConversations()
        }
    }

    fun deleteMessage(message: ChatMessage) {
        val chat = _uiState.value.destination as? MessagingDestination.Chat
        if (!repository.isDefaultSmsApp()) {
            _uiState.update {
                it.copy(snackbarMessage = appContext.getString(R.string.default_sms_required_for_action))
            }
            return
        }
        scope.launch {
            val deleted = repository.deleteMessage(message.id, message.isMms)
            if (!deleted) {
                _uiState.update {
                    it.copy(snackbarMessage = appContext.getString(R.string.default_sms_required_for_action))
                }
            }
            if (chat != null && chat.threadId >= 0L) {
                val remaining = repository.loadMessagesForThread(chat.threadId)
                if (remaining.isEmpty()) {
                    cleanupDeletedThreadMetadata(listOf(chat.threadId), listOf(chat.address))
                    ActiveChatTracker.activeThreadId = -1L
                    _uiState.update {
                        it.copy(
                            destination = MessagingDestination.ConversationList,
                            currentMessages = emptyList(),
                            selectedMessageKeys = emptySet(),
                            composerText = "",
                            pendingAttachmentUris = emptyList(),
                            showSendSimChooser = false,
                        )
                    }
                } else {
                    _uiState.update {
                        if ((it.destination as? MessagingDestination.Chat)?.threadId == chat.threadId) {
                            it.copy(currentMessages = remaining, isLoadingMessages = false)
                        } else {
                            it
                        }
                    }
                }
            }
            reloadConversations()
        }
    }

    fun toggleChatSearch() {
        _uiState.update {
            val next = !it.isChatSearchVisible
            it.copy(
                isChatSearchVisible = next,
                chatSearchQuery = if (next) it.chatSearchQuery else "",
            )
        }
    }

    fun updateChatSearchQuery(query: String) {
        _uiState.update { it.copy(chatSearchQuery = query) }
    }

    suspend fun loadMmsBitmap(uri: Uri, maxDimensionPx: Int = 1080): Bitmap? {
        return repository.decodeMmsImage(uri, maxDimensionPx)
    }

    fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return

        // 1. Tap from notification
        val extraThreadId = intent.getLongExtra(MessageNotificationManager.EXTRA_THREAD_ID, -1L)
        val extraAddress = intent.getStringExtra(MessageNotificationManager.EXTRA_ADDRESS).orEmpty()
        if (extraThreadId >= 0L || extraAddress.isNotBlank()) {
            val extraName = intent.getStringExtra(MessageNotificationManager.EXTRA_DISPLAY_NAME).orEmpty()
            openChat(
                threadId = extraThreadId,
                address = extraAddress,
                displayName = extraName,
            )
            return
        }

        // 2. sms:, smsto:, mms:, mmsto: URIs
        val data = intent.data
        val scheme = data?.scheme?.lowercase()
        val extraBody = intent.getStringExtra("sms_body")
            ?: intent.getStringExtra(Intent.EXTRA_TEXT)
            ?: ""

        if (scheme == "sms" || scheme == "smsto" || scheme == "mms" || scheme == "mmsto") {
            val encodedSpecific = data.encodedSchemeSpecificPart.orEmpty()
            val rawAddressPart = encodedSpecific.substringBefore('?').removePrefix("//")
            val addressPart = Uri.decode(rawAddressPart).trim()
            val bodyFromQuery = if (extraBody.isBlank() && encodedSpecific.contains('?')) {
                runCatching {
                    val queryPart = encodedSpecific.substringAfter('?', "")
                    queryPart.split('&')
                        .firstOrNull { param ->
                            val eqIdx = param.indexOf('=')
                            eqIdx > 0 && param.substring(0, eqIdx).equals("body", ignoreCase = true)
                        }
                        ?.substringAfter('=')
                        ?.let { Uri.decode(it) }
                        .orEmpty()
                }.getOrDefault("")
            } else {
                extraBody
            }

            if (addressPart.isNotBlank()) {
                val recipients = addressPart
                    .split(',', ';')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                val targetAddress = recipients.joinToString(", ")
                openChat(
                    threadId = -1L,
                    address = targetAddress,
                    initialDraft = bodyFromQuery,
                )
            } else {
                openNewMessage(initialText = bodyFromQuery)
            }
            return
        }

        // 3. Share text/plain or image/* via ACTION_SEND
        if (intent.action == Intent.ACTION_SEND) {
            val mime = intent.type.orEmpty()
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val sharedStream: Uri? = if (mime.startsWith("image/", ignoreCase = true)) {
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }
                }.getOrNull()
            } else {
                null
            }
            if (sharedText.isNotBlank() || sharedStream != null) {
                openNewMessage(initialText = sharedText, initialAttachmentUri = sharedStream)
            }
            return
        }

        // 4. ACTION_SEARCH (Pixel ZeroStateSearch equivalent)
        if (intent.action == Intent.ACTION_SEARCH) {
            val query = intent.getStringExtra(SearchManager.QUERY).orEmpty().trim()
            if (query.isNotEmpty()) {
                updateSearchQuery(query)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        ActiveChatTracker.activeThreadId = -1L
        observerJob?.cancel()
        scope.cancel()
    }
}
