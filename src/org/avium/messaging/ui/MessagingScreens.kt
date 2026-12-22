package org.avium.messaging.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.avium.messaging.model.MessagingDestination

@Composable
fun MessagingScreens(
    viewModel: MessagingViewModel,
    onCallNumber: (String) -> Unit,
    onRequestDefaultSms: () -> Unit,
    onRequestPermissions: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeSnackbar()
    }

    val handleBack = state.destination !is MessagingDestination.ConversationList ||
        state.selectedThreadIds.isNotEmpty() ||
        state.isChatSearchVisible

    BackHandler(enabled = handleBack) {
        viewModel.navigateBack()
    }

    AnimatedContent(
        targetState = state.destination,
        transitionSpec = {
            if (targetState is MessagingDestination.ConversationList) {
                (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith
                    (slideOutHorizontally { it / 3 } + fadeOut())
            } else {
                (slideInHorizontally { it / 3 } + fadeIn()) togetherWith
                    (slideOutHorizontally { -it / 4 } + fadeOut())
            }
        },
        label = "messagingNavigation",
    ) { destination ->
        when (destination) {
            is MessagingDestination.ConversationList -> {
                ConversationListScreen(
                    state = state,
                    onSearchQueryChange = viewModel::updateSearchQuery,
                    onSelectFilter = viewModel::selectFilter,
                    onOpenConversation = viewModel::openConversation,
                    onToggleSelectConversation = viewModel::toggleThreadSelection,
                    onClearSelection = viewModel::clearSelection,
                    onMarkSelectedRead = viewModel::markSelectedAsRead,
                    onDeleteSelected = viewModel::deleteSelectedThreads,
                    onMarkAllRead = viewModel::markAllAsRead,
                    onCopyOtp = viewModel::copyOtp,
                    onStartNewChat = { viewModel.openNewMessage() },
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
                    onSend = viewModel::sendCurrentMessage,
                    onSelectSim = viewModel::selectSim,
                    onCopyOtp = viewModel::copyOtp,
                    onCopyMessageText = viewModel::copyText,
                    onDeleteMessage = viewModel::deleteMessage,
                    onRetryMessage = viewModel::retryFailedMessage,
                    onDeleteThread = viewModel::deleteCurrentThread,
                    onToggleChatSearch = viewModel::toggleChatSearch,
                    onChatSearchQueryChange = viewModel::updateChatSearchQuery,
                    loadMmsBitmap = viewModel::loadMmsBitmap,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                )
            }

            is MessagingDestination.NewMessage -> {
                NewMessageScreen(
                    state = state,
                    onBack = viewModel::navigateBack,
                    onQueryChange = viewModel::updateRecipientQuery,
                    onSelectRecipient = { addr, name, photo ->
                        viewModel.startChatWithRecipient(addr, name, photo)
                    },
                )
            }
        }
    }
}
