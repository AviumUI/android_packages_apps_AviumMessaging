package org.avium.messaging.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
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
import org.avium.messaging.model.ChatMessage
import org.avium.messaging.model.ConversationFilter
import org.avium.messaging.model.ConversationItem
import org.avium.messaging.model.MessagingDestination
import org.avium.messaging.model.MessagingUiState
import org.avium.messaging.notification.MessageNotificationManager

class MessagingViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = MessagingRepository(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(MessagingUiState())
    val uiState: StateFlow<MessagingUiState> = _uiState.asStateFlow()

    private var observerJob: Job? = null
    private var refreshDebounceJob: Job? = null
    private var contactSearchJob: Job? = null
    private var copiedResetJob: Job? = null

    init {
        refreshPermissionsAndStatus()
    }

    fun refreshPermissionsAndStatus() {
        val hasPerm = repository.hasSmsPermission()
        val isDefault = repository.isDefaultSmsApp()
        val sims = repository.getActiveSims()
        val defaultSubId = SubscriptionManager.getDefaultSmsSubscriptionId()
        val currentSelected = _uiState.value.selectedSubId
        val resolvedSelectedSubId = when {
            sims.any { it.subscriptionId == currentSelected } -> currentSelected
            sims.any { it.subscriptionId == defaultSubId } -> defaultSubId
            sims.isNotEmpty() -> sims.first().subscriptionId
            else -> defaultSubId
        }

        _uiState.update { state ->
            state.copy(
                hasSmsPermission = hasPerm,
                isDefaultSmsApp = isDefault,
                activeSims = sims,
                selectedSubId = resolvedSelectedSubId,
            )
        }

        if (hasPerm) {
            if (observerJob == null) startObservingDatabase()
            reloadConversations()
            val dest = _uiState.value.destination
            if (dest is MessagingDestination.Chat && dest.threadId >= 0L) {
                reloadCurrentThread(dest.threadId)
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
                    delay(200L)
                    reloadConversations()
                    val dest = _uiState.value.destination
                    if (dest is MessagingDestination.Chat && dest.threadId >= 0L) {
                        reloadCurrentThread(dest.threadId)
                    }
                }
            }
        }
    }

    fun reloadConversations() {
        scope.launch {
            val all = repository.loadConversations()
            _uiState.update { state ->
                val unreadCount = all.count { it.unreadCount > 0 }
                val otpCount = all.count { !it.detectedOtp.isNullOrBlank() }
                val filtered = applyConversationFilters(all, state.searchQuery, state.activeFilter)
                // Prune any selected thread IDs that no longer exist
                val validIds = all.mapTo(HashSet()) { it.threadId }
                val prunedSelection = state.selectedThreadIds.filterTo(HashSet()) { it in validIds }
                state.copy(
                    conversations = all,
                    filteredConversations = filtered,
                    unreadConversationCount = unreadCount,
                    otpConversationCount = otpCount,
                    selectedThreadIds = prunedSelection,
                    isLoadingConversations = false,
                )
            }
        }
    }

    private fun reloadCurrentThread(threadId: Long) {
        if (threadId < 0L) return
        scope.launch {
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
        _uiState.update { state ->
            state.copy(
                searchQuery = query,
                filteredConversations = applyConversationFilters(
                    state.conversations,
                    query,
                    state.activeFilter,
                ),
            )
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
                ),
            )
        }
    }

    private fun applyConversationFilters(
        all: List<ConversationItem>,
        query: String,
        filter: ConversationFilter,
    ): List<ConversationItem> {
        val byFilter = when (filter) {
            ConversationFilter.ALL -> all
            ConversationFilter.UNREAD -> all.filter { it.unreadCount > 0 }
            ConversationFilter.OTP -> all.filter { !it.detectedOtp.isNullOrBlank() }
        }
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return byFilter
        return byFilter.filter { item ->
            item.displayName.contains(trimmed, ignoreCase = true) ||
                item.address.contains(trimmed, ignoreCase = true) ||
                item.snippet.contains(trimmed, ignoreCase = true) ||
                (item.detectedOtp?.contains(trimmed, ignoreCase = true) == true)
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
        preferredSubId: Int = -1,
    ) {
        _uiState.update { state ->
            val nextSubId = if (preferredSubId >= 0 && state.activeSims.any { it.subscriptionId == preferredSubId }) {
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
                currentMessages = emptyList(),
                isLoadingMessages = threadId >= 0L || address.isNotBlank(),
                composerText = initialDraft,
                chatSearchQuery = "",
                isChatSearchVisible = false,
                selectedSubId = nextSubId,
            )
        }

        scope.launch {
            val resolvedAddress = if (address.isBlank() && threadId >= 0L) {
                withContext(Dispatchers.IO) { repository.resolveThreadAddress(threadId) }
            } else {
                address
            }
            val resolvedName = displayName.ifBlank {
                if (resolvedAddress.isNotBlank()) {
                    withContext(Dispatchers.IO) { repository.resolveContactDisplayName(resolvedAddress) }
                } else {
                    ""
                }
            }
            val resolvedThreadId = if (threadId >= 0L) {
                threadId
            } else if (resolvedAddress.isNotBlank()) {
                withContext(Dispatchers.IO) { repository.getOrCreateThreadId(resolvedAddress) }
            } else {
                -1L
            }

            _uiState.update { state ->
                val cur = state.destination as? MessagingDestination.Chat
                if (cur != null && cur.threadId == threadId && cur.address == address) {
                    state.copy(
                        destination = cur.copy(
                            threadId = resolvedThreadId,
                            address = resolvedAddress,
                            displayName = resolvedName.ifBlank { resolvedAddress },
                        ),
                        isLoadingMessages = resolvedThreadId >= 0L,
                    )
                } else {
                    state
                }
            }

            if (resolvedThreadId >= 0L) {
                repository.markThreadAsRead(resolvedThreadId)
                reloadCurrentThread(resolvedThreadId)
                reloadConversations()
            }
        }
    }

    fun openNewMessage(initialText: String = "") {
        _uiState.update {
            it.copy(
                destination = MessagingDestination.NewMessage(initialText = initialText),
                recipientQuery = "",
                selectedThreadIds = emptySet(),
            )
        }
        searchContacts("")
    }

    fun navigateBack() {
        val state = _uiState.value
        when {
            state.selectedThreadIds.isNotEmpty() -> clearSelection()
            state.isChatSearchVisible -> _uiState.update {
                it.copy(isChatSearchVisible = false, chatSearchQuery = "")
            }
            state.destination !is MessagingDestination.ConversationList -> {
                _uiState.update {
                    it.copy(
                        destination = MessagingDestination.ConversationList,
                        currentMessages = emptyList(),
                        composerText = "",
                        chatSearchQuery = "",
                        isChatSearchVisible = false,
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

    fun startChatWithRecipient(address: String, displayName: String = "", photoUri: String? = null) {
        val initialText = (_uiState.value.destination as? MessagingDestination.NewMessage)?.initialText.orEmpty()
        val clean = address.trim()
        if (clean.isEmpty()) return
        openChat(
            threadId = -1L,
            address = clean,
            displayName = displayName,
            photoUri = photoUri,
            initialDraft = initialText,
        )
    }

    fun updateComposerText(text: String) {
        _uiState.update { it.copy(composerText = text) }
    }

    fun selectSim(subId: Int) {
        _uiState.update { it.copy(selectedSubId = subId) }
    }

    fun sendCurrentMessage() {
        val state = _uiState.value
        val chat = state.destination as? MessagingDestination.Chat ?: return
        val body = state.composerText.trim()
        if (body.isEmpty() || chat.address.isBlank()) return

        _uiState.update { it.copy(composerText = "") }

        scope.launch {
            val result = repository.sendSms(
                destinationAddress = chat.address,
                body = body,
                subId = state.selectedSubId,
            )
            result.onSuccess { resolvedThreadId ->
                if (chat.threadId < 0L && resolvedThreadId >= 0L) {
                    _uiState.update { s ->
                        val cur = s.destination as? MessagingDestination.Chat
                        if (cur != null) {
                            s.copy(destination = cur.copy(threadId = resolvedThreadId))
                        } else {
                            s
                        }
                    }
                }
                val tid = if (chat.threadId >= 0L) chat.threadId else resolvedThreadId
                if (tid >= 0L) {
                    reloadCurrentThread(tid)
                }
                reloadConversations()
            }.onFailure {
                if (chat.threadId >= 0L) {
                    reloadCurrentThread(chat.threadId)
                }
                _uiState.update {
                    it.copy(snackbarMessage = appContext.getString(R.string.sms_sent_failed))
                }
            }
        }
    }

    fun retryFailedMessage(message: ChatMessage) {
        val chat = _uiState.value.destination as? MessagingDestination.Chat ?: return
        val targetAddress = message.address.ifBlank { chat.address }
        if (targetAddress.isBlank() || message.body.isBlank()) return

        scope.launch {
            repository.sendSms(
                destinationAddress = targetAddress,
                body = message.body,
                subId = if (message.subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && message.subId >= 0) {
                    message.subId
                } else {
                    _uiState.value.selectedSubId
                },
                retryMessageId = message.id,
            )
            reloadCurrentThread(chat.threadId)
            reloadConversations()
        }
    }

    fun copyOtp(code: String, threadId: Long = -1L) {
        if (code.isBlank()) return
        val clipboard = appContext.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("OTP", code))

        if (threadId >= 0L) {
            MessageNotificationManager.cancelOtpNotification(appContext, -1, threadId)
            scope.launch {
                repository.markThreadAsRead(threadId)
                reloadConversations()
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
        val clipboard = appContext.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("Message", text))
        _uiState.update {
            it.copy(snackbarMessage = appContext.getString(R.string.message_copied_toast))
        }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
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
            val deleted = repository.deleteThreads(ids)
            if (!deleted) {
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
            if (!ok) {
                _uiState.update {
                    it.copy(snackbarMessage = appContext.getString(R.string.default_sms_required_for_action))
                }
            }
            reloadConversations()
        }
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
                _uiState.update {
                    it.copy(
                        destination = MessagingDestination.ConversationList,
                        currentMessages = emptyList(),
                        composerText = "",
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
                reloadCurrentThread(chat.threadId)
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
        if (extraThreadId >= 0L) {
            val extraAddress = intent.getStringExtra(MessageNotificationManager.EXTRA_ADDRESS).orEmpty()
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

        // 3. Share text/plain via ACTION_SEND
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/", ignoreCase = true) == true) {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            if (sharedText.isNotBlank()) {
                openNewMessage(initialText = sharedText)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        observerJob?.cancel()
        scope.cancel()
    }
}
