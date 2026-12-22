package org.avium.messaging.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.avium.messaging.R
import org.avium.messaging.model.MessagingDestination
import kotlin.math.roundToInt

private fun destinationDepth(destination: MessagingDestination): Int = when (destination) {
    is MessagingDestination.ConversationList -> 0
    is MessagingDestination.NewMessage -> 1
    is MessagingDestination.Chat -> 2
}

@Composable
fun MessagingScreens(
    viewModel: MessagingViewModel,
    onCallNumber: (String) -> Unit,
    onRequestDefaultSms: () -> Unit,
    onRequestPermissions: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val undoLabel = stringResource(R.string.undo)

    LaunchedEffect(state.snackbarMessage, state.archiveUndo?.token) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        val undo = state.archiveUndo
        snackbarHostState.currentSnackbarData?.dismiss()
        if (undo != null) {
            val autoDismissJob = launch {
                delay(5000L)
                snackbarHostState.currentSnackbarData?.dismiss()
            }
            val result = snackbarHostState.showSnackbar(
                message = msg,
                actionLabel = undoLabel,
                duration = SnackbarDuration.Indefinite,
            )
            autoDismissJob.cancel()
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.undoArchive(undo.threadId, undo.previousArchived)
            }
            viewModel.consumeSnackbar()
        } else {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    val handleBack = state.destination !is MessagingDestination.ConversationList ||
        state.selectedThreadIds.isNotEmpty() ||
        state.selectedMessageKeys.isNotEmpty() ||
        state.isChatSearchVisible

    BackHandler(enabled = handleBack) {
        viewModel.navigateBack()
    }

    AnimatedContent(
        targetState = state.destination,
        contentKey = { destination ->
            when (destination) {
                is MessagingDestination.ConversationList -> "list"
                is MessagingDestination.NewMessage -> "new_message"
                is MessagingDestination.Chat -> "chat_${destination.threadId}_${destination.address}"
            }
        },
        transitionSpec = {
            val forward = destinationDepth(targetState) >= destinationDepth(initialState)
            val direction = if (forward) 1 else -1
            (slideInHorizontally(
                animationSpec = spring(dampingRatio = 0.84f, stiffness = 440f),
                initialOffsetX = { fullWidth ->
                    (fullWidth * (if (forward) 0.22f else 0.14f) * direction).roundToInt()
                },
            ) + fadeIn(tween(210)) + scaleIn(
                initialScale = if (forward) 0.965f else 0.975f,
                animationSpec = spring(dampingRatio = 0.84f, stiffness = 440f),
            )) togetherWith (slideOutHorizontally(
                animationSpec = tween(175),
                targetOffsetX = { fullWidth ->
                    (-fullWidth * (if (forward) 0.12f else 0.22f) * direction).roundToInt()
                },
            ) + fadeOut(tween(135)) + scaleOut(
                targetScale = if (forward) 0.975f else 0.965f,
                animationSpec = tween(175),
            ))
        },
        label = "messagingNavigation",
    ) { destination ->
        when (destination) {
            is MessagingDestination.ConversationList -> {
                ConversationListScreen(
                    state = state,
                    onRefresh = viewModel::refreshConversations,
                    onSearchQueryChange = viewModel::updateSearchQuery,
                    onSelectFilter = viewModel::selectFilter,
                    onOpenConversation = viewModel::openConversation,
                    onToggleSelectConversation = viewModel::toggleThreadSelection,
                    onClearSelection = viewModel::clearSelection,
                    onPinSelected = viewModel::togglePinSelected,
                    onMuteSelected = viewModel::toggleMuteSelected,
                    onArchiveSelected = viewModel::toggleArchiveSelected,
                    onBlockSelected = viewModel::blockSelectedConversations,
                    onMarkSelectedRead = viewModel::markSelectedAsRead,
                    onDeleteSelected = viewModel::deleteSelectedThreads,
                    onMarkAllRead = viewModel::markAllAsRead,
                    onMarkVisibleRead = viewModel::markVisibleAsRead,
                    onSwipeToggleRead = viewModel::swipeToggleReadUnread,
                    onSwipeArchive = viewModel::swipeToggleArchive,
                    onStartOtpCleanup = viewModel::selectOtpThreadsForCleanup,
                    onCopyOtp = viewModel::copyOtp,
                    onStartNewChat = { viewModel.openNewMessage() },
                    onUnblockNumber = viewModel::unblockAddress,
                    onDeliveryReportsChange = viewModel::setDeliveryReportsEnabled,
                    onAutoDownloadMmsChange = viewModel::setAutoDownloadMmsEnabled,
                    onOtpLiveNotifChange = viewModel::setOtpLiveNotificationEnabled,
                    onAutoMarkOtpReadChange = viewModel::setAutoMarkOtpReadEnabled,
                    onRequestDefaultSms = onRequestDefaultSms,
                    onRequestPermissions = onRequestPermissions,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                )
            }

            is MessagingDestination.Chat -> {
                ChatScreen(
                    chat = destination,
                    state = state,
                    onBack = viewModel::navigateBack,
                    onCall = onCallNumber,
                    onComposerTextChange = viewModel::updateComposerText,
                    onAttachMedia = viewModel::attachMediaList,
                    onRemoveAttachment = viewModel::removeAttachment,
                    onClearAttachments = viewModel::clearAttachments,
                    onTogglePinThread = { viewModel.togglePinThread(destination.threadId) },
                    onToggleMuteThread = { viewModel.toggleMuteThread(destination.threadId) },
                    onToggleArchiveThread = { viewModel.toggleArchiveThread(destination.threadId) },
                    onBlockNumber = viewModel::blockAddress,
                    onUnblockNumber = viewModel::unblockAddress,
                    onSend = viewModel::sendCurrentMessage,
                    onSelectSim = viewModel::selectSim,
                    onConfirmSendWithSim = viewModel::confirmSendWithSim,
                    onDismissSendSimChooser = viewModel::dismissSendSimChooser,
                    onCopyOtp = viewModel::copyOtp,
                    onCopyMessageText = viewModel::copyText,
                    onForwardMessage = viewModel::forwardMessage,
                    onDeleteMessage = viewModel::deleteMessage,
                    onToggleMessageSelection = viewModel::toggleMessageSelection,
                    onClearMessageSelection = viewModel::clearMessageSelection,
                    onDeleteSelectedMessages = viewModel::deleteSelectedMessages,
                    onRetryMessage = viewModel::retryFailedMessage,
                    onDownloadMms = viewModel::downloadMmsPlaceholder,
                    onDeleteThread = viewModel::deleteCurrentThread,
                    onToggleChatSearch = viewModel::toggleChatSearch,
                    onChatSearchQueryChange = viewModel::updateChatSearchQuery,
                    onRequestDefaultSms = onRequestDefaultSms,
                    loadMmsBitmap = viewModel::loadMmsBitmap,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                )
            }

            is MessagingDestination.NewMessage -> {
                NewMessageScreen(
                    initialText = destination.initialText,
                    initialAttachmentUri = destination.initialAttachmentUri,
                    state = state,
                    onBack = viewModel::navigateBack,
                    onQueryChange = viewModel::updateRecipientQuery,
                    onAddRecipient = viewModel::addSelectedRecipient,
                    onToggleRecipient = viewModel::toggleSelectedRecipient,
                    onRemoveRecipient = viewModel::removeSelectedRecipient,
                    onConfirmRecipients = viewModel::confirmSelectedRecipients,
                    onQuickOpenRecipient = viewModel::startChatWithRecipient,
                    onRequestPermissions = onRequestPermissions,
                    loadMmsBitmap = viewModel::loadMmsBitmap,
                )
            }
        }
    }
}
