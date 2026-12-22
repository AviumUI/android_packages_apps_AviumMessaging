@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
)

package org.avium.messaging.ui

import android.graphics.Bitmap
import android.net.Uri
import android.telephony.SmsMessage
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.avium.messaging.R
import org.avium.messaging.model.ChatMessage
import org.avium.messaging.model.MessageStatus
import org.avium.messaging.model.MessagingDestination
import org.avium.messaging.model.MessagingUiState
import org.avium.messaging.model.SimInfo
import org.avium.messaging.ui.components.FullscreenMmsImageDialog
import org.avium.messaging.ui.components.MmsImageThumbnail
import org.avium.messaging.ui.components.MonetAvatar
import org.avium.messaging.ui.components.formatDayDivider
import org.avium.messaging.ui.components.formatMessageTime

private const val GROUP_THRESHOLD_MS = 3L * 60L * 1000L // 3 minutes
private const val DAY_DIVIDER_GAP_MS = 30L * 60L * 1000L // 30 minutes

@Composable
fun ChatScreen(
    chat: MessagingDestination.Chat,
    state: MessagingUiState,
    onBack: () -> Unit,
    onCall: (String) -> Unit,
    onComposerTextChange: (String) -> Unit,
    onSend: () -> Unit,
    onSelectSim: (Int) -> Unit,
    onCopyOtp: (String, Long) -> Unit,
    onCopyMessageText: (String) -> Unit,
    onDeleteMessage: (ChatMessage) -> Unit,
    onRetryMessage: (ChatMessage) -> Unit,
    onDeleteThread: () -> Unit,
    onToggleChatSearch: () -> Unit,
    onChatSearchQueryChange: (String) -> Unit,
    loadMmsBitmap: suspend (Uri, Int) -> Bitmap?,
    snackbarHost: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()

    var showMenu by remember { mutableStateOf(false) }
    var showDeleteThreadDialog by remember { mutableStateOf(false) }
    var showSimDialog by remember { mutableStateOf(false) }
    var activeMessageAction by remember { mutableStateOf<ChatMessage?>(null) }
    var fullscreenImageUri by remember { mutableStateOf<Uri?>(null) }

    val displayedMessages = remember(state.currentMessages, state.chatSearchQuery) {
        val query = state.chatSearchQuery.trim()
        if (query.isEmpty()) {
            state.currentMessages
        } else {
            state.currentMessages.filter { it.body.contains(query, ignoreCase = true) }
        }
    }

    LaunchedEffect(chat.threadId, displayedMessages.size, displayedMessages.lastOrNull()?.uniqueKey) {
        if (displayedMessages.isNotEmpty()) {
            listState.scrollToItem(displayedMessages.lastIndex)
        }
    }

    val activeSim = remember(state.activeSims, state.selectedSubId) {
        state.activeSims.firstOrNull { it.subscriptionId == state.selectedSubId }
            ?: state.activeSims.firstOrNull()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = snackbarHost,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .statusBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FilledTonalIconButton(
                        onClick = onBack,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }

                    MonetAvatar(
                        label = chat.displayName.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#",
                        seed = chat.address.ifBlank { chat.displayName },
                        photoUri = chat.photoUri,
                        size = 40.dp,
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        val headerTitle = chat.displayName
                            .ifBlank { chat.address }
                            .ifBlank { stringResource(R.string.unknown_sender) }
                        Text(
                            text = headerTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val subtitle = buildString {
                            if (chat.address.isNotBlank() && chat.address != chat.displayName) {
                                append(chat.address)
                            }
                            if (activeSim != null) {
                                if (isNotEmpty()) append(" · ")
                                append(activeSim.shortLabel)
                            }
                        }
                        if (subtitle.isNotEmpty()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    val canDial = chat.address.isNotBlank() &&
                        !chat.address.contains(',') &&
                        !chat.address.contains(';') &&
                        chat.address.any { it.isDigit() }
                    if (canDial) {
                        FilledTonalIconButton(
                            onClick = { onCall(chat.address) },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Call,
                                contentDescription = stringResource(R.string.call),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.more_options),
                            )
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.search_in_chat)) },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    onToggleChatSearch()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.delete_conversation)) },
                                leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    showDeleteThreadDialog = true
                                },
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = state.isChatSearchVisible) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
                            .height(44.dp),
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Box(modifier = Modifier.weight(1f)) {
                                if (state.chatSearchQuery.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.search_in_chat_hint),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                BasicTextField(
                                    value = state.chatSearchQuery,
                                    onValueChange = onChatSearchQueryChange,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            IconButton(
                                onClick = onToggleChatSearch,
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.close),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
            }
        },
        bottomBar = {
            ExpressiveComposerBar(
                text = state.composerText,
                onTextChange = onComposerTextChange,
                onSend = onSend,
                activeSims = state.activeSims,
                selectedSim = activeSim,
                onOpenSimPicker = { showSimDialog = true },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (state.isLoadingMessages) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else if (displayedMessages.isEmpty()) {
                Text(
                    text = stringResource(R.string.empty_chat_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    itemsIndexed(
                        items = displayedMessages,
                        key = { _, msg -> msg.uniqueKey },
                    ) { index, msg ->
                        val prev = displayedMessages.getOrNull(index - 1)
                        val next = displayedMessages.getOrNull(index + 1)

                        val showTimeHeader = prev == null ||
                            (msg.dateMillis - prev.dateMillis) > DAY_DIVIDER_GAP_MS

                        val sameAsPrev = prev != null &&
                            !showTimeHeader &&
                            prev.isOutgoing == msg.isOutgoing &&
                            (msg.dateMillis - prev.dateMillis) <= GROUP_THRESHOLD_MS

                        val sameAsNext = next != null &&
                            next.isOutgoing == msg.isOutgoing &&
                            (next.dateMillis - msg.dateMillis) <= GROUP_THRESHOLD_MS

                        if (showTimeHeader) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = if (index == 0) 2.dp else 14.dp, bottom = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                ) {
                                    Text(
                                        text = formatDayDivider(context, msg.dateMillis),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }

                        MessageBubbleItem(
                            message = msg,
                            sameSenderAbove = sameAsPrev,
                            sameSenderBelow = sameAsNext,
                            showFooter = !sameAsNext || msg.status == MessageStatus.FAILED,
                            isOtpCopied = msg.detectedOtp != null && msg.detectedOtp == state.recentlyCopiedOtp,
                            onCopyOtp = { otp -> onCopyOtp(otp, chat.threadId) },
                            onLongClick = { activeMessageAction = msg },
                            onRetry = { onRetryMessage(msg) },
                            onImageClick = { uri -> fullscreenImageUri = uri },
                            loadMmsBitmap = loadMmsBitmap,
                        )

                        Spacer(modifier = Modifier.height(if (sameAsNext) 3.dp else 10.dp))
                    }
                }
            }
        }
    }

    // Message Action Dialog (Copy / Retry / Delete)
    val actionMsg = activeMessageAction
    if (actionMsg != null) {
        AlertDialog(
            onDismissRequest = { activeMessageAction = null },
            title = {
                Text(
                    text = formatMessageTime(actionMsg.dateMillis),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (actionMsg.body.isNotBlank()) {
                        Surface(
                            onClick = {
                                onCopyMessageText(actionMsg.body)
                                activeMessageAction = null
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                                Text(stringResource(R.string.copy_message))
                            }
                        }
                    }
                    if (actionMsg.status == MessageStatus.FAILED) {
                        Surface(
                            onClick = {
                                onRetryMessage(actionMsg)
                                activeMessageAction = null
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null)
                                Text(stringResource(R.string.retry_send))
                            }
                        }
                    }
                    Surface(
                        onClick = {
                            onDeleteMessage(actionMsg)
                            activeMessageAction = null
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Text(
                                text = stringResource(R.string.delete),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { activeMessageAction = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showDeleteThreadDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteThreadDialog = false },
            title = { Text(stringResource(R.string.delete_thread_title)) },
            text = { Text(stringResource(R.string.delete_thread_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteThreadDialog = false
                        onDeleteThread()
                    },
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteThreadDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showSimDialog && state.activeSims.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showSimDialog = false },
            title = { Text(stringResource(R.string.choose_sim_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (sim in state.activeSims) {
                        val isCurrent = sim.subscriptionId == state.selectedSubId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable {
                                    onSelectSim(sim.subscriptionId)
                                    showSimDialog = false
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            RadioButton(
                                selected = isCurrent,
                                onClick = {
                                    onSelectSim(sim.subscriptionId)
                                    showSimDialog = false
                                },
                            )
                            Column {
                                Text(
                                    text = "${stringResource(R.string.sim_slot_label, sim.slotIndex + 1)} · ${sim.shortLabel}",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                if (!sim.number.isNullOrBlank()) {
                                    Text(
                                        text = sim.number,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSimDialog = false }) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }

    fullscreenImageUri?.let { uri ->
        FullscreenMmsImageDialog(
            uri = uri,
            loadBitmap = loadMmsBitmap,
            onDismiss = { fullscreenImageUri = null },
        )
    }
}

@Composable
private fun MessageBubbleItem(
    message: ChatMessage,
    sameSenderAbove: Boolean,
    sameSenderBelow: Boolean,
    showFooter: Boolean,
    isOtpCopied: Boolean,
    onCopyOtp: (String) -> Unit,
    onLongClick: () -> Unit,
    onRetry: () -> Unit,
    onImageClick: (Uri) -> Unit,
    loadMmsBitmap: suspend (Uri, Int) -> Bitmap?,
) {
    // Adaptive MD3E grouped bubble corner radii: 22dp outer, 6dp inner between grouped messages
    val bubbleShape = if (message.isOutgoing) {
        RoundedCornerShape(
            topStart = 22.dp,
            topEnd = if (sameSenderAbove) 6.dp else 22.dp,
            bottomEnd = if (sameSenderBelow) 6.dp else if (sameSenderAbove) 18.dp else 6.dp,
            bottomStart = 22.dp,
        )
    } else {
        RoundedCornerShape(
            topStart = if (sameSenderAbove) 6.dp else 22.dp,
            topEnd = 22.dp,
            bottomEnd = 22.dp,
            bottomStart = if (sameSenderBelow) 6.dp else if (sameSenderAbove) 18.dp else 6.dp,
        )
    }

    val bubbleColor = when {
        message.status == MessageStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
        message.isOutgoing -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val textColor = when {
        message.status == MessageStatus.FAILED -> MaterialTheme.colorScheme.onErrorContainer
        message.isOutgoing -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.isOutgoing) Alignment.End else Alignment.Start,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 304.dp)
                .clip(bubbleShape)
                .combinedClickable(
                    onClick = {
                        if (message.status == MessageStatus.FAILED) onRetry()
                    },
                    onLongClick = onLongClick,
                ),
            shape = bubbleShape,
            color = bubbleColor,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (imgPart in message.imageParts) {
                    MmsImageThumbnail(
                        uri = imgPart.uri,
                        loadBitmap = loadMmsBitmap,
                        onClick = { onImageClick(imgPart.uri) },
                    )
                }
                if (message.body.isNotBlank()) {
                    Text(
                        text = message.body,
                        style = MaterialTheme.typography.bodyLarge,
                        color = textColor,
                    )
                }
            }
        }

        // Inline MD3E "Copy code XXXXXX" pill button directly under incoming OTP bubbles
        if (!message.isOutgoing && !message.detectedOtp.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                onClick = { onCopyOtp(message.detectedOtp) },
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (isOtpCopied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (isOtpCopied) {
                            stringResource(R.string.copied_code_inline, message.detectedOtp)
                        } else {
                            stringResource(R.string.copy_code_inline, message.detectedOtp)
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        if (showFooter) {
            Spacer(modifier = Modifier.height(3.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 6.dp),
            ) {
                if (message.status == MessageStatus.FAILED) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = stringResource(R.string.status_failed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.clickable(onClick = onRetry),
                    )
                } else {
                    Text(
                        text = formatMessageTime(message.dateMillis),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (message.isOutgoing) {
                        val (icon, tint) = when (message.status) {
                            MessageStatus.SENDING -> Icons.Rounded.Schedule to MaterialTheme.colorScheme.onSurfaceVariant
                            MessageStatus.DELIVERED -> Icons.Rounded.DoneAll to MaterialTheme.colorScheme.primary
                            else -> Icons.Rounded.Done to MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpressiveComposerBar(
    text: String,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    activeSims: List<SimInfo>,
    selectedSim: SimInfo?,
    onOpenSimPicker: () -> Unit,
) {
    val canSend = text.isNotBlank()
    val sendScale by animateFloatAsState(
        targetValue = if (canSend) 1f else 0.88f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "sendButtonScale",
    )

    // Real GSM/UCS-2 SMS character & segment count
    val lengthInfo = remember(text) {
        if (text.isEmpty()) null
        else runCatching { SmsMessage.calculateLength(text, false) }.getOrNull()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (lengthInfo != null && lengthInfo.size >= 3) {
            val segments = lengthInfo[0]
            val used = lengthInfo[1]
            val remaining = lengthInfo[2]
            val totalForSegment = used + remaining
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    text = "$used/$totalForSegment ($segments)",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (segments > 1) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Dual-SIM Switcher Pill
            if (activeSims.size > 1 && selectedSim != null) {
                Surface(
                    onClick = onOpenSimPicker,
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.height(48.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SimCard,
                            contentDescription = stringResource(R.string.choose_sim_title),
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "${selectedSim.slotIndex + 1}",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }

            // 28dp Pill Input Field
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp, max = 140.dp),
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 13.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (text.isEmpty()) {
                        val hint = if (selectedSim != null) {
                            stringResource(R.string.compose_hint_sim, selectedSim.shortLabel)
                        } else {
                            stringResource(R.string.compose_hint)
                        }
                        Text(
                            text = hint,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = onTextChange,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Spring-animated Circular Send Button
            FilledIconButton(
                onClick = onSend,
                enabled = canSend,
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                ),
                modifier = Modifier
                    .size(48.dp)
                    .scale(sendScale),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = stringResource(R.string.send),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
