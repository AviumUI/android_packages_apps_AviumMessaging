@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
)

package org.avium.messaging.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.avium.messaging.R
import org.avium.messaging.model.ConversationFilter
import org.avium.messaging.model.ConversationItem
import org.avium.messaging.model.MessagingUiState
import org.avium.messaging.ui.components.MonetAvatar
import org.avium.messaging.ui.components.formatConversationTimestamp

@Composable
fun ConversationListScreen(
    state: MessagingUiState,
    onSearchQueryChange: (String) -> Unit,
    onSelectFilter: (ConversationFilter) -> Unit,
    onOpenConversation: (ConversationItem) -> Unit,
    onToggleSelectConversation: (Long) -> Unit,
    onClearSelection: () -> Unit,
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
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showDeleteSelectedDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = snackbarHost,
        topBar = {
            if (isMultiSelect) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    navigationIcon = {
                        IconButton(onClick = onClearSelection) {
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
                        )
                    },
                    actions = {
                        IconButton(onClick = onMarkSelectedRead) {
                            Icon(
                                imageVector = Icons.Rounded.MarkChatRead,
                                contentDescription = stringResource(R.string.mark_as_read),
                            )
                        }
                        IconButton(onClick = { showDeleteSelectedDialog = true }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(R.string.delete),
                            )
                        }
                    },
                )
            } else {
                ExpressiveListHeader(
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
        },
        floatingActionButton = {
            if (!isMultiSelect && state.hasSmsPermission) {
                ExtendedFloatingActionButton(
                    onClick = onStartNewChat,
                    shape = RoundedCornerShape(20.dp),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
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
                        )
                    },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (state.isLoadingConversations) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 6.dp,
                        bottom = 96.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!state.hasSmsPermission) {
                        item(key = "perm_banner") {
                            ActionBannerCard(
                                title = stringResource(R.string.permission_banner_title),
                                subtitle = stringResource(R.string.permission_banner_subtitle),
                                actionLabel = stringResource(R.string.permission_banner_action),
                                onAction = onRequestPermissions,
                            )
                        }
                    } else if (!state.isDefaultSmsApp) {
                        item(key = "default_sms_banner") {
                            ActionBannerCard(
                                title = stringResource(R.string.default_sms_banner_title),
                                subtitle = stringResource(R.string.default_sms_banner_subtitle),
                                actionLabel = stringResource(R.string.default_sms_banner_action),
                                onAction = onRequestDefaultSms,
                            )
                        }
                    }

                    if (state.filteredConversations.isEmpty()) {
                        item(key = "empty_state") {
                            EmptyConversationsState(
                                filter = state.activeFilter,
                                hasQuery = state.searchQuery.isNotBlank(),
                                modifier = Modifier
                                    .fillParentMaxWidth()
                                    .padding(top = 72.dp),
                            )
                        }
                    } else {
                        items(
                            items = state.filteredConversations,
                            key = { it.threadId },
                        ) { conversation ->
                            val isSelected = conversation.threadId in state.selectedThreadIds
                            ConversationCard(
                                item = conversation,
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Large Expressive Title Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(start = 4.dp),
            )
            Box {
                IconButton(onClick = { onOverflowMenuToggle(true) }) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.more_options),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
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

        // Floating 28dp Pill Search Bar
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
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
                    IconButton(
                        onClick = { onSearchQueryChange("") },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.clear),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        // Horizontal MD3E Filter Chips (All / Unread / Codes)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val allLabel = if (totalCount > 0) {
                "${stringResource(R.string.filter_all)} · $totalCount"
            } else {
                stringResource(R.string.filter_all)
            }
            val unreadLabel = if (unreadCount > 0) {
                "${stringResource(R.string.filter_unread)} · $unreadCount"
            } else {
                stringResource(R.string.filter_unread)
            }
            val otpLabel = if (otpCount > 0) {
                "${stringResource(R.string.filter_otp)} · $otpCount"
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

@Composable
private fun ExpressiveFilterPill(
    label: String,
    selected: Boolean,
    leadingIcon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(50),
        leadingIcon = leadingIcon,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        border = null,
    )
}

@Composable
private fun ActionBannerCard(
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
    ) {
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
            FilledTonalButton(
                onClick = onAction,
                shape = RoundedCornerShape(50),
            ) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun ConversationCard(
    item: ConversationItem,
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

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = RoundedCornerShape(22.dp),
        color = cardColor,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(13.dp),
            ) {
                Box {
                    MonetAvatar(
                        label = item.avatarLabel,
                        seed = item.address.ifBlank { item.displayName },
                        photoUri = item.contactPhotoUri,
                        size = 48.dp,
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
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = item.snippet,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (hasUnread) FontWeight.Medium else FontWeight.Normal,
                            ),
                            color = if (hasUnread) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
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
                                )
                            }
                        }
                    }
                }
            }

            // Inline MD3E one-tap "Copy OTP" pill chip directly on OTP conversation items
            AnimatedVisibility(
                visible = !item.detectedOtp.isNullOrBlank() && !isSelected,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                val otp = item.detectedOtp.orEmpty()
                Row(
                    modifier = Modifier.padding(start = 61.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        onClick = { onCopyOtp(otp) },
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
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
        )
        Text(
            text = stringResource(subtitleRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
