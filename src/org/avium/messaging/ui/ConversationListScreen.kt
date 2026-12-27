@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalFoundationApi::class,
)

package org.avium.messaging.ui

import org.avium.messaging.ui.components.AviumPullToRefreshBox
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MarkChatRead
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TonalToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.avium.messaging.R
import org.avium.messaging.model.ConversationFilter
import org.avium.messaging.model.ConversationItem
import org.avium.messaging.model.MessagingUiState
import org.avium.messaging.model.SimInfo
import org.avium.messaging.ui.components.ExpressiveIconButton
import org.avium.messaging.ui.components.ExpressivePressSurface
import org.avium.messaging.ui.components.ExpressiveSegmentedItemSurface
import org.avium.messaging.ui.components.MessagingLayoutMetrics
import org.avium.messaging.ui.components.MonetAvatar
import org.avium.messaging.ui.components.SimSlotBadge
import kotlinx.coroutines.launch
import org.avium.messaging.ui.components.computeMessagingLayoutMetrics
import org.avium.messaging.ui.components.formatConversationTimestamp
import org.avium.messaging.ui.components.md3eSegmentedShape
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalFocusManager

private fun filterConversationsForTab(
    conversations: List<ConversationItem>,
    query: String,
    filter: ConversationFilter,
    bodyMatchedThreadIds: Set<Long>,
): List<ConversationItem> {
    val byFilter = when (filter) {
        ConversationFilter.ALL -> conversations.filter { !it.isArchived }
        ConversationFilter.UNREAD -> conversations.filter { !it.isArchived && it.unreadCount > 0 }
        ConversationFilter.OTP -> conversations.filter { !it.isArchived && !it.detectedOtp.isNullOrBlank() }
        ConversationFilter.ARCHIVED -> conversations.filter { it.isArchived }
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

private data class FilterTabItem(
    val filter: ConversationFilter,
    val label: String,
    val icon: ImageVector?,
)

@Composable
fun ConversationListScreen(
    state: MessagingUiState,
    onRefresh: () -> Unit = {},
    onSearchQueryChange: (String) -> Unit,
    onSelectFilter: (ConversationFilter) -> Unit,
    onOpenConversation: (ConversationItem) -> Unit,
    onToggleSelectConversation: (Long) -> Unit,
    onClearSelection: () -> Unit,
    onPinSelected: () -> Unit,
    onMuteSelected: () -> Unit,
    onArchiveSelected: () -> Unit,
    onBlockSelected: () -> Unit,
    onMarkSelectedRead: () -> Unit,
    onDeleteSelected: () -> Unit,
    onMarkAllRead: () -> Unit,
    onMarkVisibleRead: () -> Unit,
    onSwipeToggleRead: (ConversationItem) -> Unit,
    onSwipeArchive: (ConversationItem) -> Unit,
    onStartOtpCleanup: () -> Pair<Int, Boolean>,
    onCopyOtp: (String, Long) -> Unit,
    onStartNewChat: () -> Unit,
    onUnblockNumber: (String) -> Unit,
    onDeliveryReportsChange: (Boolean) -> Unit,
    onAutoDownloadMmsChange: (Boolean) -> Unit,
    onOtpLiveNotifChange: (Boolean) -> Unit,
    onAutoMarkOtpReadChange: (Boolean) -> Unit,
    onRequestDefaultSms: () -> Unit,
    onRequestPermissions: () -> Unit,
    snackbarHost: @Composable () -> Unit,
) {
    val isMultiSelect = state.selectedThreadIds.isNotEmpty()
    val haptic = LocalHapticFeedback.current
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSelectionMenu by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showDeleteSelectedDialog by remember { mutableStateOf(false) }
    var showOtpCleanupDialog by remember { mutableStateOf(false) }
    var otpCleanupCount by remember { mutableIntStateOf(0) }
    var otpCleanupIsOldSubset by remember { mutableStateOf(false) }

    val triggerOtpCleanup: () -> Unit = {
        val (count, isOldSubset) = onStartOtpCleanup()
        if (count > 0) {
            otpCleanupCount = count
            otpCleanupIsOldSubset = isOldSubset
            showOtpCleanupDialog = true
        }
    }

    val fabVisible = !isMultiSelect && state.hasSmsPermission
    val fabInteraction = remember { MutableInteractionSource() }
    val fabPressed by fabInteraction.collectIsPressedAsState()
    val fabVisibilityScale by animateFloatAsState(
        targetValue = if (fabVisible) 1f else 0.72f,
        animationSpec = spring(dampingRatio = 0.74f, stiffness = 460f),
        label = "compose_fab_vis_scale",
    )
    val fabPressScale by animateFloatAsState(
        targetValue = if (fabPressed && fabVisible) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 560f),
        label = "compose_fab_press_scale",
    )
    val fabAlpha by animateFloatAsState(
        targetValue = if (fabVisible) 1f else 0f,
        animationSpec = tween(170),
        label = "compose_fab_alpha",
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val metrics = remember(maxWidth, maxHeight) {
            computeMessagingLayoutMetrics(maxWidth, maxHeight)
        }
        val topSafeInsets = WindowInsets.statusBars
            .union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        val horizontalSafeInsets = WindowInsets.navigationBars
            .union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Horizontal)
        val bottomSafeInsets = WindowInsets.navigationBars
            .union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
        val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

        Scaffold(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                Box(modifier = Modifier.windowInsetsPadding(bottomSafeInsets)) {
                    snackbarHost()
                }
            },
            topBar = {
                AnimatedContent(
                    targetState = isMultiSelect,
                    transitionSpec = {
                        (fadeIn(tween(180)) + slideInVertically(
                            animationSpec = spring(dampingRatio = 0.86f, stiffness = 480f),
                            initialOffsetY = { -it / 6 },
                        )) togetherWith (fadeOut(tween(130)) + slideOutVertically(
                            animationSpec = tween(130),
                            targetOffsetY = { -it / 8 },
                        ))
                    },
                    label = "conversationTopBar",
                ) { multiSelectActive ->
                    if (multiSelectActive) {
                        TopAppBar(
                            windowInsets = topSafeInsets,
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            ),
                            navigationIcon = {
                                IconButton(
                                    onClick = onClearSelection,
                                    shapes = IconButtonDefaults.shapes(),
                                    modifier = Modifier.padding(start = 4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.close),
                                    )
                                }
                            },
                            title = {
                                Text(
                                    text = stringResource(R.string.selected_count, state.selectedThreadIds.size),
                                    style = MaterialTheme.typography.titleLargeEmphasized,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    } else {
                        val inboxTotal = state.conversations.count { !it.isArchived }
                        ExpressiveListHeader(
                            metrics = metrics,
                            topSafeInsets = topSafeInsets,
                            searchQuery = state.searchQuery,
                            onSearchQueryChange = onSearchQueryChange,
                            activeFilter = state.activeFilter,
                            onSelectFilter = onSelectFilter,
                            totalCount = inboxTotal,
                            unreadCount = state.unreadConversationCount,
                            otpCount = state.otpConversationCount,
                            archivedCount = state.archivedConversationCount,
                            showOverflowMenu = showOverflowMenu,
                            onOverflowMenuToggle = { showOverflowMenu = it },
                            onMarkAllRead = {
                                showOverflowMenu = false
                                onMarkAllRead()
                            },
                            onCleanupOtps = {
                                showOverflowMenu = false
                                triggerOtpCleanup()
                            },
                            onOpenArchived = {
                                showOverflowMenu = false
                                onSelectFilter(ConversationFilter.ARCHIVED)
                            },
                            onOpenSettings = {
                                showOverflowMenu = false
                                showSettingsSheet = true
                            },
                        )
                    }
                }
            },
            floatingActionButton = {
                if (fabVisible || fabAlpha > 0.01f) {
                    val combinedFabScale = fabVisibilityScale * fabPressScale
                    ExtendedFloatingActionButton(
                        onClick = {
                            if (fabVisible) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onStartNewChat()
                            }
                        },
                        interactionSource = fabInteraction,
                        shape = RoundedCornerShape(20.dp),
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        elevation = FloatingActionButtonDefaults.elevation(
                            defaultElevation = 4.dp,
                            pressedElevation = 8.dp,
                        ),
                        modifier = Modifier
                            .windowInsetsPadding(bottomSafeInsets)
                            .graphicsLayer {
                                scaleX = combinedFabScale
                                scaleY = combinedFabScale
                                alpha = fabAlpha
                                clip = false
                            },
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                            )
                        },
                        text = {
                            Text(
                                text = stringResource(R.string.start_chat),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .windowInsetsPadding(horizontalSafeInsets),
                contentAlignment = Alignment.TopCenter,
            ) {
                if (state.isLoadingConversations) {
                    ContainedLoadingIndicator(
                        modifier = Modifier.align(Alignment.Center),
                    )
                } else {
                    AviumPullToRefreshBox(
                        isRefreshing = state.isRefreshingConversations,
                        onRefresh = onRefresh,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = metrics.listMaxWidth),
                    ) {
                        AnimatedContent(
                            targetState = state.activeFilter,
                            transitionSpec = {
                                val direction = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                                (slideInHorizontally(
                                    animationSpec = spring(dampingRatio = 0.84f, stiffness = 460f),
                                    initialOffsetX = { fullWidth -> (fullWidth * 0.14f * direction).roundToInt() },
                                ) + fadeIn(tween(210)) + scaleIn(
                                    initialScale = 0.975f,
                                    animationSpec = spring(dampingRatio = 0.84f, stiffness = 460f),
                                )) togetherWith (slideOutHorizontally(
                                    animationSpec = tween(160),
                                    targetOffsetX = { fullWidth -> (-fullWidth * 0.10f * direction).roundToInt() },
                                ) + fadeOut(tween(130)))
                            },
                            modifier = Modifier.fillMaxSize(),
                            label = "conversationFilterContent",
                        ) { filterTab ->
                        val tabItems = remember(
                            state.conversations,
                            state.searchQuery,
                            filterTab,
                            state.bodyMatchedThreadIds,
                        ) {
                            filterConversationsForTab(
                                state.conversations,
                                state.searchQuery,
                                filterTab,
                                state.bodyMatchedThreadIds,
                            )
                        }
                        val pinnedItems = remember(tabItems) { tabItems.filter { it.isPinned } }
                        val regularItems = remember(tabItems) { tabItems.filter { !it.isPinned } }

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = metrics.horizontalPadding,
                                end = metrics.horizontalPadding,
                                top = if (metrics.isCompactHeight) 4.dp else 6.dp,
                                bottom = 96.dp + navBottomPadding,
                            ),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (!state.hasSmsPermission) {
                                item(key = "perm_banner") {
                                    ActionBannerCard(
                                        title = stringResource(R.string.permission_banner_title),
                                        subtitle = stringResource(R.string.permission_banner_subtitle),
                                        actionLabel = stringResource(R.string.permission_banner_action),
                                        isNarrowWidth = metrics.isNarrowWidth,
                                        onAction = onRequestPermissions,
                                        modifier = Modifier.padding(bottom = 10.dp),
                                    )
                                }
                            } else if (!state.isDefaultSmsApp) {
                                item(key = "default_sms_banner") {
                                    ActionBannerCard(
                                        title = stringResource(R.string.default_sms_banner_title),
                                        subtitle = stringResource(R.string.default_sms_banner_subtitle),
                                        actionLabel = stringResource(R.string.default_sms_banner_action),
                                        isNarrowWidth = metrics.isNarrowWidth,
                                        onAction = onRequestDefaultSms,
                                        modifier = Modifier.padding(bottom = 10.dp),
                                    )
                                }
                            }

                            val tabUnreadCount = tabItems.count { it.unreadCount > 0 }
                            val showQuickActionsRow = !isMultiSelect && tabItems.isNotEmpty() && (
                                filterTab == ConversationFilter.OTP ||
                                    (filterTab == ConversationFilter.UNREAD && tabUnreadCount > 0)
                                )
                            if (showQuickActionsRow) {
                                item(key = "tab_quick_actions_${filterTab.name}") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .padding(bottom = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (tabUnreadCount > 0) {
                                            ExpressivePressSurface(
                                                onClick = onMarkVisibleRead,
                                                shape = RoundedCornerShape(50),
                                                color = MaterialTheme.colorScheme.secondaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                                pressedScale = 0.94f,
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.DoneAll,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                    Text(
                                                        text = stringResource(R.string.mark_all_read),
                                                        style = MaterialTheme.typography.labelLarge,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                }
                                            }
                                        }
                                        if (filterTab == ConversationFilter.OTP) {
                                            ExpressivePressSurface(
                                                onClick = triggerOtpCleanup,
                                                shape = RoundedCornerShape(50),
                                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.82f),
                                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                                pressedScale = 0.94f,
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.DeleteSweep,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                    Text(
                                                        text = stringResource(R.string.cleanup_otp_action),
                                                        style = MaterialTheme.typography.labelLarge,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (tabItems.isEmpty()) {
                                item(key = "empty_state") {
                                    EmptyConversationsState(
                                        filter = filterTab,
                                        hasQuery = state.searchQuery.isNotBlank(),
                                        modifier = Modifier
                                            .fillParentMaxWidth()
                                            .padding(top = if (metrics.isCompactHeight) 24.dp else 72.dp),
                                    )
                                }
                            } else {
                                if (pinnedItems.isNotEmpty()) {
                                    item(key = "pinned_section_header") {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 8.dp, top = 4.dp, bottom = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.PushPin,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                text = stringResource(R.string.pinned_label),
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }

                                    itemsIndexed(
                                        items = pinnedItems,
                                        key = { _, it -> "pinned_${it.threadId}" },
                                    ) { index, conversation ->
                                        val isSelected = conversation.threadId in state.selectedThreadIds
                                        SwipeableConversationCard(
                                            item = conversation,
                                            index = index,
                                            count = pinnedItems.size,
                                            metrics = metrics,
                                            activeSims = state.activeSims,
                                            isMultiSelect = isMultiSelect,
                                            isSelected = isSelected,
                                            isCopiedOtp = conversation.detectedOtp != null &&
                                                conversation.detectedOtp == state.recentlyCopiedOtp,
                                            onClick = {
                                                if (isMultiSelect) {
                                                    onToggleSelectConversation(conversation.threadId)
                                                } else {
                                                    onOpenConversation(conversation)
                                                }
                                            },
                                            onLongClick = {
                                                onToggleSelectConversation(conversation.threadId)
                                            },
                                            onCopyOtp = { code ->
                                                onCopyOtp(code, conversation.threadId)
                                            },
                                            onSwipeToggleRead = { onSwipeToggleRead(conversation) },
                                            onSwipeArchive = { onSwipeArchive(conversation) },
                                        )
                                    }
                                }

                                if (regularItems.isNotEmpty()) {
                                    if (pinnedItems.isNotEmpty()) {
                                        item(key = "recent_section_header") {
                                            Text(
                                                text = stringResource(R.string.app_name),
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(start = 8.dp, top = 14.dp, bottom = 6.dp),
                                            )
                                        }
                                    }

                                    itemsIndexed(
                                        items = regularItems,
                                        key = { _, it -> "conv_${it.threadId}" },
                                    ) { index, conversation ->
                                        val isSelected = conversation.threadId in state.selectedThreadIds
                                        SwipeableConversationCard(
                                            item = conversation,
                                            index = index,
                                            count = regularItems.size,
                                            metrics = metrics,
                                            activeSims = state.activeSims,
                                            isMultiSelect = isMultiSelect,
                                            isSelected = isSelected,
                                            isCopiedOtp = conversation.detectedOtp != null &&
                                                conversation.detectedOtp == state.recentlyCopiedOtp,
                                            onClick = {
                                                if (isMultiSelect) {
                                                    onToggleSelectConversation(conversation.threadId)
                                                } else {
                                                    onOpenConversation(conversation)
                                                }
                                            },
                                            onLongClick = {
                                                onToggleSelectConversation(conversation.threadId)
                                            },
                                            onCopyOtp = { code ->
                                                onCopyOtp(code, conversation.threadId)
                                            },
                                            onSwipeToggleRead = { onSwipeToggleRead(conversation) },
                                            onSwipeArchive = { onSwipeArchive(conversation) },
                                        )
                                    }
                                }
                            }
                        }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = isMultiSelect,
                    enter = fadeIn(tween(180)) + slideInVertically(
                        animationSpec = spring(dampingRatio = 0.82f, stiffness = 460f),
                        initialOffsetY = { it },
                    ),
                    exit = fadeOut(tween(140)) + slideOutVertically(
                        animationSpec = tween(140),
                        targetOffsetY = { it },
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(bottomSafeInsets)
                        .padding(bottom = FloatingToolbarDefaults.ScreenOffset),
                ) {
                    HorizontalFloatingToolbar(
                        expanded = true,
                        colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
                    ) {
                        IconButton(
                            onClick = onPinSelected,
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PushPin,
                                contentDescription = stringResource(R.string.pin_conversation),
                            )
                        }
                        IconButton(
                            onClick = onArchiveSelected,
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                imageVector = if (state.activeFilter == ConversationFilter.ARCHIVED) {
                                    Icons.Rounded.Unarchive
                                } else {
                                    Icons.Rounded.Archive
                                },
                                contentDescription = stringResource(
                                    if (state.activeFilter == ConversationFilter.ARCHIVED) {
                                        R.string.unarchive_conversation
                                    } else {
                                        R.string.archive_conversation
                                    }
                                ),
                            )
                        }
                        IconButton(
                            onClick = onMarkSelectedRead,
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MarkChatRead,
                                contentDescription = stringResource(R.string.mark_as_read),
                            )
                        }
                        IconButton(
                            onClick = onMuteSelected,
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsOff,
                                contentDescription = stringResource(R.string.mute_conversation),
                            )
                        }
                        IconButton(
                            onClick = { showDeleteSelectedDialog = true },
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(R.string.delete),
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { showSelectionMenu = true },
                                shapes = IconButtonDefaults.shapes(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = stringResource(R.string.more_options),
                                )
                            }
                            DropdownMenu(
                                expanded = showSelectionMenu,
                                onDismissRequest = { showSelectionMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.block_number)) },
                                    leadingIcon = { Icon(Icons.Rounded.Block, contentDescription = null) },
                                    onClick = {
                                        showSelectionMenu = false
                                        onBlockSelected()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDeleteSelectedDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteSelectedDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = {
                Text(stringResource(R.string.delete_selected_title, state.selectedThreadIds.size))
            },
            text = {
                Text(stringResource(R.string.delete_selected_message))
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showDeleteSelectedDialog = false
                        onDeleteSelected()
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showDeleteSelectedDialog = false },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showOtpCleanupDialog) {
        val currentCount = state.selectedThreadIds.size.takeIf { it > 0 } ?: otpCleanupCount
        AlertDialog(
            onDismissRequest = { showOtpCleanupDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = {
                Text(stringResource(R.string.cleanup_otp_dialog_title, currentCount))
            },
            text = {
                Text(
                    stringResource(
                        if (otpCleanupIsOldSubset) {
                            R.string.cleanup_otp_dialog_message_old
                        } else {
                            R.string.cleanup_otp_dialog_message_all
                        }
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showOtpCleanupDialog = false
                        onDeleteSelected()
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showOtpCleanupDialog = false },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.adjust_selection))
                }
            },
        )
    }

    if (showSettingsSheet) {
        MessagingSettingsSheet(
            state = state,
            onDismiss = { showSettingsSheet = false },
            onDeliveryReportsChange = onDeliveryReportsChange,
            onAutoDownloadMmsChange = onAutoDownloadMmsChange,
            onOtpLiveNotifChange = onOtpLiveNotifChange,
            onAutoMarkOtpReadChange = onAutoMarkOtpReadChange,
            onUnblockNumber = onUnblockNumber,
        )
    }
}

@Composable
private fun MessagingSettingsSheet(
    state: MessagingUiState,
    onDismiss: () -> Unit,
    onDeliveryReportsChange: (Boolean) -> Unit,
    onAutoDownloadMmsChange: (Boolean) -> Unit,
    onOtpLiveNotifChange: (Boolean) -> Unit,
    onAutoMarkOtpReadChange: (Boolean) -> Unit,
    onUnblockNumber: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 8.dp),
            )

            Text(
                text = stringResource(R.string.settings_section_messaging),
                style = MaterialTheme.typography.labelLargeEmphasized,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp, top = 20.dp, bottom = 8.dp),
            )

            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                SettingsToggleRow(
                    index = 0,
                    count = 4,
                    title = stringResource(R.string.setting_delivery_reports),
                    subtitle = stringResource(R.string.setting_delivery_reports_desc),
                    checked = state.deliveryReportsEnabled,
                    onCheckedChange = onDeliveryReportsChange,
                )
                SettingsToggleRow(
                    index = 1,
                    count = 4,
                    title = stringResource(R.string.setting_auto_download_mms),
                    subtitle = stringResource(R.string.setting_auto_download_mms_desc),
                    checked = state.autoDownloadMmsEnabled,
                    onCheckedChange = onAutoDownloadMmsChange,
                )
                SettingsToggleRow(
                    index = 2,
                    count = 4,
                    title = stringResource(R.string.setting_otp_live_notif),
                    subtitle = stringResource(R.string.setting_otp_live_notif_desc),
                    checked = state.otpLiveNotificationEnabled,
                    onCheckedChange = onOtpLiveNotifChange,
                )
                SettingsToggleRow(
                    index = 3,
                    count = 4,
                    title = stringResource(R.string.setting_auto_mark_otp_read),
                    subtitle = stringResource(R.string.setting_auto_mark_otp_read_desc),
                    checked = state.autoMarkOtpReadEnabled,
                    onCheckedChange = onAutoMarkOtpReadChange,
                )
            }

            Text(
                text = stringResource(R.string.blocked_numbers_title),
                style = MaterialTheme.typography.labelLargeEmphasized,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp, top = 20.dp, bottom = 8.dp),
            )
            val blockedList = remember(state.blockedNumbers) { state.blockedNumbers.toList() }
            if (blockedList.isEmpty()) {
                Text(
                    text = stringResource(R.string.no_blocked_numbers),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    blockedList.forEachIndexed { idx, number ->
                        SegmentedListItem(
                            modifier = Modifier.heightIn(min = 72.dp),
                            shapes = ListItemDefaults.segmentedShapes(
                                index = idx,
                                count = blockedList.size,
                            ),
                            colors = ListItemDefaults.segmentedColors(
                                containerColor = MaterialTheme.colorScheme.surfaceBright,
                            ),
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.Block,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            trailingContent = {
                                TextButton(
                                    onClick = { onUnblockNumber(number) },
                                    shapes = ButtonDefaults.shapes(),
                                ) {
                                    Text(stringResource(R.string.unblock_action))
                                }
                            },
                        ) {
                            Text(
                                text = number,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    index: Int,
    count: Int,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    SegmentedListItem(
        onClick = { onCheckedChange(!checked) },
        modifier = Modifier.heightIn(min = 72.dp),
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright,
        ),
        supportingContent = {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                thumbContent = {
                    Icon(
                        imageVector = if (checked) Icons.Rounded.Check else Icons.Rounded.Close,
                        contentDescription = null,
                        tint = if (checked) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        modifier = Modifier.size(SwitchDefaults.IconSize),
                    )
                },
            )
        },
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun ExpressiveListHeader(
    metrics: MessagingLayoutMetrics,
    topSafeInsets: WindowInsets,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    activeFilter: ConversationFilter,
    onSelectFilter: (ConversationFilter) -> Unit,
    totalCount: Int,
    unreadCount: Int,
    otpCount: Int,
    archivedCount: Int,
    showOverflowMenu: Boolean,
    onOverflowMenuToggle: (Boolean) -> Unit,
    onMarkAllRead: () -> Unit,
    onCleanupOtps: () -> Unit,
    onOpenArchived: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val focusManager = LocalFocusManager.current
    var wasImeVisible by remember { mutableStateOf(false) }
    LaunchedEffect(imeVisible) {
        if (wasImeVisible && !imeVisible) {
            focusManager.clearFocus(force = true)
        }
        wasImeVisible = imeVisible
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(topSafeInsets),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = metrics.listMaxWidth)
                .padding(
                    horizontal = metrics.horizontalPadding,
                    vertical = if (metrics.isCompactHeight) 4.dp else 8.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(if (metrics.isCompactHeight) 6.dp else 10.dp),
        ) {
            // Large Expressive Title Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = if (metrics.isCompactHeight) {
                        MaterialTheme.typography.titleLargeEmphasized
                    } else {
                        MaterialTheme.typography.headlineSmallEmphasized
                    },
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp, end = 8.dp),
                )
                Box {
                    IconButton(
                        onClick = { onOverflowMenuToggle(true) },
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.more_options),
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { onOverflowMenuToggle(false) },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.mark_all_read)) },
                            leadingIcon = {
                                Icon(Icons.Rounded.DoneAll, contentDescription = null)
                            },
                            onClick = onMarkAllRead,
                        )
                        if (otpCount > 0) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.cleanup_otp_action)) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null)
                                },
                                onClick = onCleanupOtps,
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.filter_archived)) },
                            leadingIcon = {
                                Icon(Icons.Rounded.Archive, contentDescription = null)
                            },
                            onClick = onOpenArchived,
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.settings_title)) },
                            leadingIcon = {
                                Icon(Icons.Rounded.Settings, contentDescription = null)
                            },
                            onClick = onOpenSettings,
                        )
                    }
                }
            }

            // Floating 28dp Pill Search Bar (uses heightIn so large font scale never clips)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (metrics.isCompactHeight) 44.dp else 50.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceBright,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = stringResource(R.string.search_conversations_hint),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        ExpressiveIconButton(
                            onClick = { onSearchQueryChange("") },
                            size = 30.dp,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.clear),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // Official MD3E Connected ToggleButton Group (All / Unread / OTP / Archived)
            val allLabel = if (totalCount > 0) {
                "${stringResource(R.string.filter_all)} \u00B7 $totalCount"
            } else {
                stringResource(R.string.filter_all)
            }
            val unreadLabel = if (unreadCount > 0) {
                "${stringResource(R.string.filter_unread)} \u00B7 $unreadCount"
            } else {
                stringResource(R.string.filter_unread)
            }
            val otpLabel = if (otpCount > 0) {
                "${stringResource(R.string.filter_otp)} \u00B7 $otpCount"
            } else {
                stringResource(R.string.filter_otp)
            }
            val showArchivedTab = archivedCount > 0 || activeFilter == ConversationFilter.ARCHIVED
            val archivedLabel = if (archivedCount > 0) {
                "${stringResource(R.string.filter_archived)} \u00B7 $archivedCount"
            } else {
                stringResource(R.string.filter_archived)
            }
            val filterTabs = buildList {
                add(FilterTabItem(ConversationFilter.ALL, allLabel, null))
                add(FilterTabItem(ConversationFilter.UNREAD, unreadLabel, Icons.Rounded.MarkChatUnread))
                add(FilterTabItem(ConversationFilter.OTP, otpLabel, Icons.Rounded.Password))
                if (showArchivedTab) {
                    add(FilterTabItem(ConversationFilter.ARCHIVED, archivedLabel, Icons.Rounded.Archive))
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                filterTabs.forEachIndexed { idx, tab ->
                    val isChecked = activeFilter == tab.filter
                    val tabShapes = when (idx) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        filterTabs.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    }
                    TonalToggleButton(
                        checked = isChecked,
                        onCheckedChange = { onSelectFilter(tab.filter) },
                        shapes = tabShapes,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        if (tab.icon != null) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(
                            text = tab.label,
                            style = if (isChecked) {
                                MaterialTheme.typography.labelLargeEmphasized
                            } else {
                                MaterialTheme.typography.labelLarge
                            },
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionBannerCard(
    title: String,
    subtitle: String,
    actionLabel: String,
    isNarrowWidth: Boolean,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stackVertically = isNarrowWidth || LocalDensity.current.fontScale >= 1.2f
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        if (stackVertically) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                    )
                }
                Button(
                    onClick = onAction,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.tertiary,
                        contentColor = MaterialTheme.colorScheme.onTertiary,
                    ),
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                    )
                }
                Button(
                    onClick = onAction,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.tertiary,
                        contentColor = MaterialTheme.colorScheme.onTertiary,
                    ),
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SwipeableConversationCard(
    item: ConversationItem,
    index: Int,
    count: Int,
    metrics: MessagingLayoutMetrics,
    activeSims: List<SimInfo>,
    isMultiSelect: Boolean,
    isSelected: Boolean,
    isCopiedOtp: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCopyOtp: (String) -> Unit,
    onSwipeToggleRead: () -> Unit,
    onSwipeArchive: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val dismissState = rememberSwipeToDismissBoxState()
    val cardShape = remember(index, count) { md3eSegmentedShape(index = index, count = count) }
    val latestToggleRead by rememberUpdatedState(onSwipeToggleRead)
    val latestArchive by rememberUpdatedState(onSwipeArchive)
    val latestHaptic by rememberUpdatedState(haptic)
    val onSwipeDismiss: (SwipeToDismissBoxValue) -> Unit = remember(dismissState, scope) {
        { direction: SwipeToDismissBoxValue ->
            latestHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
            when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> latestToggleRead()
                SwipeToDismissBoxValue.EndToStart -> latestArchive()
                SwipeToDismissBoxValue.Settled -> Unit
            }
            scope.launch {
                dismissState.reset()
            }
            Unit
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = !isMultiSelect,
        enableDismissFromEndToStart = !isMultiSelect,
        gesturesEnabled = !isMultiSelect,
        onDismiss = onSwipeDismiss,
        backgroundContent = {
            val direction = dismissState.dismissDirection
            val bgColor by animateColorAsState(
                targetValue = when (direction) {
                    SwipeToDismissBoxValue.StartToEnd -> if (item.unreadCount > 0) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    }
                    SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.tertiaryContainer
                    SwipeToDismissBoxValue.Settled -> Color.Transparent
                },
                animationSpec = spring(stiffness = 500f),
                label = "swipe_bg_color",
            )
            val fgColor = when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> if (item.unreadCount > 0) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                }
                SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.onTertiaryContainer
                SwipeToDismissBoxValue.Settled -> Color.Transparent
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(cardShape)
                    .background(bgColor)
                    .padding(horizontal = 20.dp),
            ) {
                if (direction == SwipeToDismissBoxValue.StartToEnd) {
                    Row(
                        modifier = Modifier.align(Alignment.CenterStart),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (item.unreadCount > 0) {
                                Icons.Rounded.MarkChatRead
                            } else {
                                Icons.Rounded.MarkChatUnread
                            },
                            contentDescription = null,
                            tint = fgColor,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = stringResource(
                                if (item.unreadCount > 0) R.string.mark_as_read else R.string.mark_as_unread
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = fgColor,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                } else if (direction == SwipeToDismissBoxValue.EndToStart) {
                    Row(
                        modifier = Modifier.align(Alignment.CenterEnd),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (item.isArchived) R.string.unarchive_conversation else R.string.archive_conversation
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = fgColor,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Icon(
                            imageVector = if (item.isArchived) {
                                Icons.Rounded.Unarchive
                            } else {
                                Icons.Rounded.Archive
                            },
                            contentDescription = null,
                            tint = fgColor,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        },
    ) {
        ConversationCard(
            item = item,
            index = index,
            count = count,
            metrics = metrics,
            activeSims = activeSims,
            isSelected = isSelected,
            isCopiedOtp = isCopiedOtp,
            onClick = onClick,
            onLongClick = onLongClick,
            onCopyOtp = onCopyOtp,
        )
    }
}

@Composable
private fun ConversationCard(
    item: ConversationItem,
    index: Int,
    count: Int,
    metrics: MessagingLayoutMetrics,
    activeSims: List<SimInfo>,
    isSelected: Boolean,
    isCopiedOtp: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCopyOtp: (String) -> Unit,
) {
    val itemSim = remember(activeSims, item.subId) {
        if (activeSims.size > 1) {
            activeSims.firstOrNull { it.subscriptionId == item.subId }
        } else {
            null
        }
    }
    val context = LocalContext.current
    val hasUnread = item.unreadCount > 0
    val cardColor = when {
        isSelected -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceBright
    }
    val rowSpacing = if (metrics.isNarrowWidth) 10.dp else 13.dp

    ExpressiveSegmentedItemSurface(
        index = index,
        count = count,
        onClick = onClick,
        onLongClick = onLongClick,
        containerColor = cardColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (metrics.isNarrowWidth) 12.dp else 14.dp,
                    vertical = if (metrics.isCompactHeight) 10.dp else 13.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(rowSpacing),
            ) {
                Box {
                    MonetAvatar(
                        label = item.avatarLabel,
                        seed = item.address.ifBlank { item.displayName },
                        photoUri = item.contactPhotoUri,
                        size = metrics.avatarSize,
                        selected = isSelected,
                        isServiceOrOtp = !item.detectedOtp.isNullOrBlank(),
                    )
                    if (hasUnread && !isSelected) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .align(Alignment.TopEnd)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(2.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = item.displayName,
                            style = if (hasUnread) {
                                MaterialTheme.typography.titleMediumEmphasized
                            } else {
                                MaterialTheme.typography.titleMedium
                            },
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (item.isMuted) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.NotificationsOff,
                                contentDescription = stringResource(R.string.muted_label),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        if (item.isPinned) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.PushPin,
                                contentDescription = stringResource(R.string.pinned_label),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = formatConversationTimestamp(context, item.dateMillis),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (hasUnread) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            softWrap = false,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val displaySnippet = if (!item.draftText.isNullOrBlank()) {
                            "${stringResource(R.string.draft_prefix)}: ${item.draftText}"
                        } else {
                            item.snippet
                        }
                        Text(
                            text = displaySnippet,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (hasUnread || !item.draftText.isNullOrBlank()) FontWeight.Medium else FontWeight.Normal,
                            ),
                            color = when {
                                !item.draftText.isNullOrBlank() -> MaterialTheme.colorScheme.error
                                hasUnread -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (itemSim != null) {
                            SimSlotBadge(sim = itemSim)
                        }
                        if (hasUnread) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(MaterialTheme.colorScheme.primary)
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (item.unreadCount > 99) "99+" else item.unreadCount.toString(),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }

            // Inline MD3E one-tap "Copy OTP" pill chip directly on OTP conversation items
            AnimatedVisibility(
                visible = !item.detectedOtp.isNullOrBlank() && !isSelected,
                enter = fadeIn(tween(180)) + expandVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = 440f,
                    ),
                ),
                exit = fadeOut(tween(130)) + shrinkVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = 460f,
                    ),
                ),
            ) {
                val otp = item.detectedOtp.orEmpty()
                val pillColor by animateColorAsState(
                    targetValue = if (isCopiedOtp) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    animationSpec = spring(stiffness = 460f),
                    label = "list_otp_pill_bg",
                )
                val pillContentColor by animateColorAsState(
                    targetValue = if (isCopiedOtp) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                    animationSpec = spring(stiffness = 460f),
                    label = "list_otp_pill_fg",
                )
                Row(
                    modifier = Modifier.padding(start = metrics.avatarSize + rowSpacing),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExpressivePressSurface(
                        onClick = { onCopyOtp(otp) },
                        shape = RoundedCornerShape(50),
                        color = pillColor,
                        contentColor = pillContentColor,
                        pressedScale = 0.93f,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = if (isCopiedOtp) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = if (isCopiedOtp) {
                                    stringResource(R.string.copied_code_inline, otp)
                                } else {
                                    stringResource(R.string.copy_otp_button, otp)
                                },
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyConversationsState(
    filter: ConversationFilter,
    hasQuery: Boolean,
    modifier: Modifier = Modifier,
) {
    val (titleRes, subtitleRes) = when {
        hasQuery -> R.string.empty_search_title to R.string.empty_search_subtitle
        filter == ConversationFilter.UNREAD -> R.string.empty_unread_title to R.string.empty_unread_subtitle
        filter == ConversationFilter.OTP -> R.string.empty_otp_title to R.string.empty_otp_subtitle
        filter == ConversationFilter.ARCHIVED -> R.string.empty_archived_title to R.string.empty_archived_subtitle
        else -> R.string.empty_conversations_title to R.string.empty_conversations_subtitle
    }

    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            shape = MaterialShapes.SoftBurst.toShape(),
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(76.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Sms,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(32.dp),
                )
            }
        }
        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.headlineSmallEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(subtitleRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
