@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
)

package org.avium.messaging.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MarkChatRead
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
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
import org.avium.messaging.ui.components.ExpressiveIconButton
import org.avium.messaging.ui.components.ExpressivePressSurface
import org.avium.messaging.ui.components.ExpressiveSegmentedItemSurface
import org.avium.messaging.ui.components.MessagingLayoutMetrics
import org.avium.messaging.ui.components.MonetAvatar
import org.avium.messaging.ui.components.computeMessagingLayoutMetrics
import org.avium.messaging.ui.components.formatConversationTimestamp
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalFocusManager

private fun filterConversationsForTab(
    conversations: List<ConversationItem>,
    query: String,
    filter: ConversationFilter,
): List<ConversationItem> {
    val byFilter = when (filter) {
        ConversationFilter.ALL -> conversations
        ConversationFilter.UNREAD -> conversations.filter { it.unreadCount > 0 }
        ConversationFilter.OTP -> conversations.filter { !it.detectedOtp.isNullOrBlank() }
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

@Composable
fun ConversationListScreen(
    state: MessagingUiState,
    onSearchQueryChange: (String) -> Unit,
    onSelectFilter: (ConversationFilter) -> Unit,
    onOpenConversation: (ConversationItem) -> Unit,
    onToggleSelectConversation: (Long) -> Unit,
    onClearSelection: () -> Unit,
    onPinSelected: () -> Unit,
    onMarkSelectedRead: () -> Unit,
    onDeleteSelected: () -> Unit,
    onMarkAllRead: () -> Unit,
    onCopyOtp: (String, Long) -> Unit,
    onStartNewChat: () -> Unit,
    onRequestDefaultSms: () -> Unit,
    onRequestPermissions: () -> Unit,
    snackbarHost: @Composable () -> Unit,
) {
    val isMultiSelect = state.selectedThreadIds.isNotEmpty()
    val haptic = LocalHapticFeedback.current
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showDeleteSelectedDialog by remember { mutableStateOf(false) }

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
            containerColor = MaterialTheme.colorScheme.surface,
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
                        val actionBtnSize = if (metrics.isNarrowWidth) 36.dp else 40.dp
                        TopAppBar(
                            windowInsets = topSafeInsets,
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                            navigationIcon = {
                                ExpressiveIconButton(
                                    onClick = onClearSelection,
                                    size = actionBtnSize,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(start = 6.dp),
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
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            actions = {
                                ExpressiveIconButton(
                                    onClick = onPinSelected,
                                    size = actionBtnSize,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PushPin,
                                        contentDescription = stringResource(R.string.pin_conversation),
                                    )
                                }
                                ExpressiveIconButton(
                                    onClick = onMarkSelectedRead,
                                    size = actionBtnSize,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MarkChatRead,
                                        contentDescription = stringResource(R.string.mark_as_read),
                                    )
                                }
                                ExpressiveIconButton(
                                    onClick = { showDeleteSelectedDialog = true },
                                    size = actionBtnSize,
                                    contentColor = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(end = 6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = stringResource(R.string.delete),
                                    )
                                }
                            },
                        )
                    } else {
                        ExpressiveListHeader(
                            metrics = metrics,
                            topSafeInsets = topSafeInsets,
                            searchQuery = state.searchQuery,
                            onSearchQueryChange = onSearchQueryChange,
                            activeFilter = state.activeFilter,
                            onSelectFilter = onSelectFilter,
                            totalCount = state.conversations.size,
                            unreadCount = state.unreadConversationCount,
                            otpCount = state.otpConversationCount,
                            showOverflowMenu = showOverflowMenu,
                            onOverflowMenuToggle = { showOverflowMenu = it },
                            onMarkAllRead = {
                                showOverflowMenu = false
                                onMarkAllRead()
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
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                    )
                } else {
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
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = metrics.listMaxWidth),
                        label = "conversationFilterContent",
                    ) { filterTab ->
                        val tabItems = remember(state.conversations, state.searchQuery, filterTab) {
                            filterConversationsForTab(state.conversations, state.searchQuery, filterTab)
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
                                        ConversationCard(
                                            item = conversation,
                                            index = index,
                                            count = pinnedItems.size,
                                            metrics = metrics,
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
                                        ConversationCard(
                                            item = conversation,
                                            index = index,
                                            count = regularItems.size,
                                            metrics = metrics,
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
                                        )
                                    }
                                }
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
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteSelectedDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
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
    showOverflowMenu: Boolean,
    onOverflowMenuToggle: (Boolean) -> Unit,
    onMarkAllRead: () -> Unit,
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
                        MaterialTheme.typography.titleLarge
                    } else {
                        MaterialTheme.typography.headlineMedium
                    },
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp, end = 8.dp),
                )
                Box {
                    ExpressiveIconButton(
                        onClick = { onOverflowMenuToggle(true) },
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    }
                }
            }

            // Floating 28dp Pill Search Bar (uses heightIn so large font scale never clips)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (metrics.isCompactHeight) 44.dp else 50.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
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

            // Horizontal MD3E Filter Pills (All / Unread / Codes)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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

                ExpressiveFilterPill(
                    label = allLabel,
                    selected = activeFilter == ConversationFilter.ALL,
                    onClick = { onSelectFilter(ConversationFilter.ALL) },
                )
                ExpressiveFilterPill(
                    label = unreadLabel,
                    selected = activeFilter == ConversationFilter.UNREAD,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.MarkChatUnread,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = { onSelectFilter(ConversationFilter.UNREAD) },
                )
                ExpressiveFilterPill(
                    label = otpLabel,
                    selected = activeFilter == ConversationFilter.OTP,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Password,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = { onSelectFilter(ConversationFilter.OTP) },
                )
            }
        }
    }
}

@Composable
private fun ExpressiveFilterPill(
    label: String,
    selected: Boolean,
    leadingIcon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = spring(stiffness = 480f),
        label = "filter_pill_bg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = spring(stiffness = 480f),
        label = "filter_pill_fg",
    )

    ExpressivePressSurface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = containerColor,
        contentColor = contentColor,
        pressedScale = 0.93f,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (leadingIcon != null) {
                leadingIcon()
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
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
                ExpressivePressSurface(
                    onClick = onAction,
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                    pressedScale = 0.93f,
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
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
                ExpressivePressSurface(
                    onClick = onAction,
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                    pressedScale = 0.93f,
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ConversationCard(
    item: ConversationItem,
    index: Int,
    count: Int,
    metrics: MessagingLayoutMetrics,
    isSelected: Boolean,
    isCopiedOtp: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCopyOtp: (String) -> Unit,
) {
    val context = LocalContext.current
    val hasUnread = item.unreadCount > 0
    val cardColor = when {
        isSelected -> MaterialTheme.colorScheme.secondaryContainer
        hasUnread -> MaterialTheme.colorScheme.surfaceContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLow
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
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = if (hasUnread) FontWeight.Bold else FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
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
        else -> R.string.empty_conversations_title to R.string.empty_conversations_subtitle
    }

    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(64.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Sms,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.titleLarge,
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
