@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalFoundationApi::class,
)

package org.avium.messaging.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.telephony.SmsMessage
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.avium.messaging.R
import org.avium.messaging.data.MessagingRepository
import org.avium.messaging.data.MmsPduBuilder
import org.avium.messaging.model.ChatMessage
import org.avium.messaging.model.MessageStatus
import org.avium.messaging.model.MessagingDestination
import org.avium.messaging.model.MessagingUiState
import org.avium.messaging.model.MmsPart
import org.avium.messaging.model.SimInfo
import org.avium.messaging.ui.components.ExpressiveIconButton
import org.avium.messaging.ui.components.ExpressivePressSurface
import org.avium.messaging.ui.components.ExpressiveSegmentedItemSurface
import org.avium.messaging.ui.components.FullscreenMmsImageDialog
import org.avium.messaging.ui.components.MessagingLayoutMetrics
import org.avium.messaging.ui.components.MmsImageThumbnail
import org.avium.messaging.ui.components.MonetAvatar
import org.avium.messaging.ui.components.SimSlotBadge
import org.avium.messaging.ui.components.computeMessagingLayoutMetrics
import org.avium.messaging.ui.components.formatDayDivider
import org.avium.messaging.ui.components.formatMessageTime
import org.avium.messaging.ui.components.simColorFor
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val GROUP_THRESHOLD_MS = 3L * 60L * 1000L // 3 minutes
private const val DAY_DIVIDER_GAP_MS = 30L * 60L * 1000L // 30 minutes
private val CHAT_URL_REGEX = Regex("(?i)(?:https?://[^\\s\\u4e00-\\u9fa5<>\"]+|www\\.[^\\s\\u4e00-\\u9fa5<>\"]+)")
private val CHAT_PHONE_REGEX = Regex("(?<![0-9A-Za-z])(?:\\+?\\d{1,3}[-\\s]?)?(?:1[3-9]\\d{9}|(?:400|800)[-\\s]?\\d{3}[-\\s]?\\d{4}|0\\d{2,3}-\\d{7,8}|95\\d{3}|100\\d{2}|123\\d{2})(?![0-9A-Za-z])")

private data class MessageDialogAction(
    val icon: ImageVector,
    val label: String,
    val containerColor: Color,
    val contentColor: Color,
    val onClick: () -> Unit,
)

@Composable
fun ChatScreen(
    chat: MessagingDestination.Chat,
    state: MessagingUiState,
    onBack: () -> Unit,
    onCall: (String) -> Unit,
    onComposerTextChange: (String) -> Unit,
    onAttachMedia: (List<Uri>) -> Unit,
    onRemoveAttachment: (Uri) -> Unit,
    onClearAttachments: () -> Unit,
    onTogglePinThread: () -> Unit,
    onToggleMuteThread: () -> Unit,
    onToggleArchiveThread: () -> Unit,
    onBlockNumber: (String) -> Unit,
    onUnblockNumber: (String) -> Unit,
    onSend: () -> Unit,
    onSelectSim: (Int) -> Unit,
    onConfirmSendWithSim: (Int) -> Unit,
    onDismissSendSimChooser: () -> Unit,
    onCopyOtp: (String, Long) -> Unit,
    onCopyMessageText: (String) -> Unit,
    onForwardMessage: (String, Uri?) -> Unit,
    onDeleteMessage: (ChatMessage) -> Unit,
    onToggleMessageSelection: (String) -> Unit,
    onClearMessageSelection: () -> Unit,
    onDeleteSelectedMessages: () -> Unit,
    onRetryMessage: (ChatMessage) -> Unit,
    onDownloadMms: (ChatMessage) -> Unit,
    onDeleteThread: () -> Unit,
    onToggleChatSearch: () -> Unit,
    onChatSearchQueryChange: (String) -> Unit,
    onRequestDefaultSms: () -> Unit,
    loadMmsBitmap: suspend (Uri, Int) -> Bitmap?,
    snackbarHost: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var showMenu by remember { mutableStateOf(false) }
    var showDeleteThreadDialog by remember { mutableStateOf(false) }
    var showDeleteSelectedMessagesDialog by remember { mutableStateOf(false) }
    var showBlockDialog by remember { mutableStateOf(false) }
    var showSimDialog by remember { mutableStateOf(false) }
    var activeMessageAction by remember { mutableStateOf<ChatMessage?>(null) }
    var detailsMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var selectableText by remember { mutableStateOf<String?>(null) }
    var fullscreenImageUri by remember { mutableStateOf<Uri?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(
            maxItems = MmsPduBuilder.MAX_MMS_ATTACHMENTS,
        ),
    ) { uris ->
        if (uris.isNotEmpty()) {
            onAttachMedia(uris)
        }
    }
    val fallbackPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            onAttachMedia(uris)
        }
    }
    val launchMultiPhotoPicker: () -> Unit = {
        val launched = runCatching {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
            true
        }.getOrDefault(false)
        if (!launched) {
            runCatching { fallbackPhotoPickerLauncher.launch("image/*") }
        }
    }
    val isPinned = chat.threadId >= 0L && chat.threadId in state.pinnedThreadIds
    val isMuted = chat.threadId >= 0L && chat.threadId in state.mutedThreadIds
    val isArchived = chat.threadId >= 0L && chat.threadId in state.archivedThreadIds
    val isSelectingMessages = state.selectedMessageKeys.isNotEmpty()
    val recipientList = remember(chat.address) {
        chat.address.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
    }
    val isMultiRecipient = recipientList.size > 1
    val isSingleAddressBlocked = remember(chat.address, state.blockedNumbers, isMultiRecipient) {
        if (isMultiRecipient || chat.address.isBlank()) {
            false
        } else {
            val digits = chat.address.filter { it.isDigit() || it == '+' }
            state.blockedNumbers.any { b ->
                b.equals(chat.address.trim(), ignoreCase = true) ||
                    (digits.isNotEmpty() && b.filter { it.isDigit() || it == '+' } == digits)
            }
        }
    }

    // Keep full chat context during in-chat search so surrounding messages remain visible!
    val reversedMessages = remember(state.currentMessages) {
        state.currentMessages.asReversed()
    }
    val trimmedSearchQuery = state.chatSearchQuery.trim()
    val matchingIndices = remember(reversedMessages, trimmedSearchQuery) {
        if (trimmedSearchQuery.isEmpty()) {
            emptyList()
        } else {
            reversedMessages.mapIndexedNotNull { idx, msg ->
                if (msg.body.contains(trimmedSearchQuery, ignoreCase = true)) idx else null
            }
        }
    }
    var currentMatchPos by remember(trimmedSearchQuery, matchingIndices.size) {
        mutableIntStateOf(0)
    }
    val activeMatchedIndex = if (matchingIndices.isNotEmpty()) {
        matchingIndices[currentMatchPos.coerceIn(0, matchingIndices.lastIndex)]
    } else {
        -1
    }

    LaunchedEffect(activeMatchedIndex, trimmedSearchQuery) {
        if (activeMatchedIndex >= 0 && trimmedSearchQuery.isNotEmpty()) {
            listState.animateScrollToItem(activeMatchedIndex)
        }
    }

    // Snap to newest message when opening a conversation
    LaunchedEffect(chat.threadId) {
        if (reversedMessages.isNotEmpty()) {
            listState.scrollToItem(0)
        }
    }

    // Smoothly scroll to bottom when a new message arrives or is sent while user is near bottom
    val newestKey = state.currentMessages.lastOrNull()?.uniqueKey
    LaunchedEffect(newestKey) {
        if (trimmedSearchQuery.isEmpty() && reversedMessages.isNotEmpty() && listState.firstVisibleItemIndex <= 2) {
            listState.animateScrollToItem(0)
        }
    }

    val activeSim = remember(state.activeSims, state.selectedSubId) {
        state.activeSims.firstOrNull { it.subscriptionId == state.selectedSubId }
            ?: state.activeSims.firstOrNull()
    }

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
        val headerBtnSize = if (metrics.isNarrowWidth) 36.dp else 40.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = snackbarHost,
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .windowInsetsPadding(topSafeInsets),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = metrics.chatMaxWidth),
                    ) {
                        if (isSelectingMessages) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = metrics.horizontalPadding,
                                        vertical = if (metrics.isCompactHeight) 6.dp else 10.dp,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                FilledTonalIconButton(
                                    onClick = onClearMessageSelection,
                                    shapes = IconButtonDefaults.shapes(),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.close),
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.selected_count, state.selectedMessageKeys.size),
                                    style = MaterialTheme.typography.titleLargeEmphasized,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                FilledTonalIconButton(
                                    onClick = { showDeleteSelectedMessagesDialog = true },
                                    shapes = IconButtonDefaults.shapes(),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.errorContainer,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    ),
                                    modifier = Modifier.size(headerBtnSize),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = stringResource(R.string.delete),
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = metrics.horizontalPadding,
                                        vertical = if (metrics.isCompactHeight) 6.dp else 10.dp,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(if (metrics.isNarrowWidth) 8.dp else 10.dp),
                            ) {
                                FilledTonalIconButton(
                                    onClick = onBack,
                                    shapes = IconButtonDefaults.shapes(),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = stringResource(R.string.back),
                                    )
                                }

                                val hasOtpInThread = remember(state.currentMessages) {
                                    state.currentMessages.any { !it.detectedOtp.isNullOrBlank() }
                                }
                                MonetAvatar(
                                    label = chat.displayName.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#",
                                    seed = chat.address.ifBlank { chat.displayName },
                                    photoUri = chat.photoUri,
                                    size = headerBtnSize,
                                    isServiceOrOtp = hasOtpInThread,
                                )

                                Column(modifier = Modifier.weight(1f)) {
                                    val headerTitle = chat.displayName
                                        .ifBlank { chat.address }
                                        .ifBlank { stringResource(R.string.unknown_sender) }
                                    Text(
                                        text = headerTitle,
                                        style = MaterialTheme.typography.titleMediumEmphasized,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val subtitle = buildString {
                                        if (isMultiRecipient) {
                                            append(stringResource(R.string.multi_recipient_subtitle, recipientList.size))
                                        } else if (chat.address.isNotBlank() && chat.address != chat.displayName) {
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
                                    !isMultiRecipient &&
                                    chat.address.any { it.isDigit() }
                                if (canDial) {
                                    FilledTonalIconButton(
                                        onClick = { onCall(chat.address) },
                                        shapes = IconButtonDefaults.shapes(),
                                        modifier = Modifier.size(headerBtnSize),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Call,
                                            contentDescription = stringResource(R.string.call),
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }

                                Box {
                                    IconButton(
                                        onClick = { showMenu = true },
                                        shapes = IconButtonDefaults.shapes(),
                                        modifier = Modifier.size(headerBtnSize),
                                    ) {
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
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                showMenu = false
                                                onToggleChatSearch()
                                            },
                                        )
                                        if (chat.threadId >= 0L) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        stringResource(
                                                            if (isPinned) R.string.unpin_conversation else R.string.pin_conversation
                                                        )
                                                    )
                                                },
                                                leadingIcon = { Icon(Icons.Rounded.PushPin, contentDescription = null) },
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    showMenu = false
                                                    onTogglePinThread()
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        stringResource(
                                                            if (isMuted) R.string.unmute_conversation else R.string.mute_conversation
                                                        )
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        if (isMuted) Icons.Rounded.Notifications else Icons.Rounded.NotificationsOff,
                                                        contentDescription = null,
                                                    )
                                                },
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    showMenu = false
                                                    onToggleMuteThread()
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        stringResource(
                                                            if (isArchived) R.string.unarchive_conversation else R.string.archive_conversation
                                                        )
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        if (isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                                                        contentDescription = null,
                                                    )
                                                },
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    showMenu = false
                                                    onToggleArchiveThread()
                                                },
                                            )
                                        }
                                        if (!isMultiRecipient && chat.address.isNotBlank()) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        stringResource(
                                                            if (isSingleAddressBlocked) R.string.unblock_number else R.string.block_number
                                                        )
                                                    )
                                                },
                                                leadingIcon = { Icon(Icons.Rounded.Block, contentDescription = null) },
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    showMenu = false
                                                    if (isSingleAddressBlocked) {
                                                        onUnblockNumber(chat.address)
                                                    } else {
                                                        showBlockDialog = true
                                                    }
                                                },
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.delete_conversation)) },
                                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                showMenu = false
                                                showDeleteThreadDialog = true
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = !state.isDefaultSmsApp,
                            enter = fadeIn(tween(180)) + expandVertically(
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = 420f,
                                ),
                            ),
                            exit = fadeOut(tween(130)) + shrinkVertically(
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = 460f,
                                ),
                            ),
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = metrics.horizontalPadding, vertical = 4.dp),
                                shape = RoundedCornerShape(18.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.default_sms_banner_title),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Button(
                                        onClick = onRequestDefaultSms,
                                        shapes = ButtonDefaults.shapes(),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.tertiary,
                                            contentColor = MaterialTheme.colorScheme.onTertiary,
                                        ),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.default_sms_banner_action),
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = state.isChatSearchVisible,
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
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = metrics.horizontalPadding,
                                        end = metrics.horizontalPadding,
                                        bottom = 10.dp,
                                    )
                                    .heightIn(min = 44.dp),
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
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
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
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
                                    if (trimmedSearchQuery.isNotEmpty()) {
                                        Text(
                                            text = if (matchingIndices.isEmpty()) {
                                                "0/0"
                                            } else {
                                                "${currentMatchPos + 1}/${matchingIndices.size}"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                        ExpressiveIconButton(
                                            onClick = {
                                                if (matchingIndices.isNotEmpty()) {
                                                    currentMatchPos = (currentMatchPos + 1) % matchingIndices.size
                                                }
                                            },
                                            enabled = matchingIndices.isNotEmpty(),
                                            size = 28.dp,
                                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                                contentDescription = stringResource(R.string.previous_match),
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        ExpressiveIconButton(
                                            onClick = {
                                                if (matchingIndices.isNotEmpty()) {
                                                    currentMatchPos =
                                                        (currentMatchPos - 1 + matchingIndices.size) % matchingIndices.size
                                                }
                                            },
                                            enabled = matchingIndices.isNotEmpty(),
                                            size = 28.dp,
                                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                                contentDescription = stringResource(R.string.next_match),
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                    ExpressiveIconButton(
                                        onClick = onToggleChatSearch,
                                        size = 30.dp,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    }

                    val isMmsTransferActive = state.isSendingMms ||
                        state.currentMessages.any { it.isMms && it.status == MessageStatus.SENDING }
                    AnimatedVisibility(
                        visible = isMmsTransferActive,
                        enter = fadeIn(tween(180)) + expandVertically(),
                        exit = fadeOut(tween(150)) + shrinkVertically(),
                    ) {
                        LinearWavyProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = metrics.chatMaxWidth)
                                .padding(horizontal = metrics.horizontalPadding, vertical = 4.dp),
                        )
                    }
                }
            },
            bottomBar = {
                ExpressiveComposerBar(
                    metrics = metrics,
                    text = state.composerText,
                    pendingAttachmentUris = state.pendingAttachmentUris,
                    onTextChange = onComposerTextChange,
                    onPickImages = launchMultiPhotoPicker,
                    onRemoveAttachment = onRemoveAttachment,
                    onClearAttachments = onClearAttachments,
                    onSend = onSend,
                    activeSims = state.activeSims,
                    selectedSim = activeSim,
                    onOpenSimPicker = { showSimDialog = true },
                    loadMmsBitmap = loadMmsBitmap,
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .windowInsetsPadding(horizontalSafeInsets),
                contentAlignment = Alignment.TopCenter,
            ) {
                if (state.isLoadingMessages) {
                    ContainedLoadingIndicator(modifier = Modifier.align(Alignment.Center))
                } else if (reversedMessages.isEmpty()) {
                    Text(
                        text = stringResource(R.string.empty_chat_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 24.dp),
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        reverseLayout = true,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = metrics.chatMaxWidth),
                        contentPadding = PaddingValues(
                            horizontal = metrics.horizontalPadding,
                            vertical = if (metrics.isCompactHeight) 8.dp else 12.dp,
                        ),
                    ) {
                        itemsIndexed(
                            items = reversedMessages,
                            key = { _, msg -> msg.uniqueKey },
                        ) { index, msg ->
                            // In reversedMessages: index + 1 is chronologically older (above on screen),
                            // index - 1 is chronologically newer (below on screen).
                            val older = reversedMessages.getOrNull(index + 1)
                            val newer = reversedMessages.getOrNull(index - 1)

                            val showTimeHeader = older == null ||
                                (msg.dateMillis - older.dateMillis) > DAY_DIVIDER_GAP_MS

                            val sameAsAbove = older != null &&
                                !showTimeHeader &&
                                older.isOutgoing == msg.isOutgoing &&
                                (msg.dateMillis - older.dateMillis) <= GROUP_THRESHOLD_MS

                            val sameAsBelow = newer != null &&
                                newer.isOutgoing == msg.isOutgoing &&
                                (newer.dateMillis - msg.dateMillis) <= GROUP_THRESHOLD_MS

                            Column(modifier = Modifier.fillMaxWidth()) {
                                if (showTimeHeader) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = if (older == null) 2.dp else 14.dp, bottom = 10.dp),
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
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                            )
                                        }
                                    }
                                }

                                val isMsgSelected = msg.uniqueKey in state.selectedMessageKeys
                                MessageBubbleItem(
                                    message = msg,
                                    bubbleMaxWidth = metrics.bubbleMaxWidth,
                                    sameSenderAbove = sameAsAbove,
                                    sameSenderBelow = sameAsBelow,
                                    showFooter = !sameAsBelow || msg.status == MessageStatus.FAILED,
                                    isOtpCopied = msg.detectedOtp != null && msg.detectedOtp == state.recentlyCopiedOtp,
                                    isSelectingMode = isSelectingMessages,
                                    isSelected = isMsgSelected,
                                    searchQuery = trimmedSearchQuery,
                                    isActiveSearchMatch = index == activeMatchedIndex,
                                    onToggleSelect = { onToggleMessageSelection(msg.uniqueKey) },
                                    onCopyOtp = { otp -> onCopyOtp(otp, chat.threadId) },
                                    onLongClick = {
                                        if (isSelectingMessages) {
                                            onToggleMessageSelection(msg.uniqueKey)
                                        } else {
                                            activeMessageAction = msg
                                        }
                                    },
                                    onRetry = { onRetryMessage(msg) },
                                    onDownloadMms = { onDownloadMms(msg) },
                                    onImageClick = { uri -> fullscreenImageUri = uri },
                                    onOpenAttachment = { part ->
                                        scope.launch { openMmsAttachment(context, part) }
                                    },
                                    onOpenUrl = { url ->
                                        val target = if (url.startsWith("http://", ignoreCase = true) ||
                                            url.startsWith("https://", ignoreCase = true)
                                        ) {
                                            url
                                        } else {
                                            "https://$url"
                                        }
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                                        }
                                    },
                                    onDialNumber = onCall,
                                    loadMmsBitmap = loadMmsBitmap,
                                )

                                Spacer(modifier = Modifier.height(if (sameAsBelow) 3.dp else 10.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    // Message Action Dialog (MD3E Segmented List: Copy OTP / Copy text / Forward / Retry / Details / Delete)
    val actionMsg = activeMessageAction
    if (actionMsg != null) {
        val colors = MaterialTheme.colorScheme
        val actions = buildList {
            if (!actionMsg.detectedOtp.isNullOrBlank()) {
                add(
                    MessageDialogAction(
                        icon = Icons.Rounded.Password,
                        label = stringResource(R.string.copy_code_inline, actionMsg.detectedOtp),
                        containerColor = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                        onClick = {
                            onCopyOtp(actionMsg.detectedOtp, chat.threadId)
                            activeMessageAction = null
                        },
                    )
                )
            }
            if (actionMsg.body.isNotBlank()) {
                add(
                    MessageDialogAction(
                        icon = Icons.Rounded.ContentCopy,
                        label = stringResource(R.string.copy_message),
                        containerColor = colors.surfaceBright,
                        contentColor = colors.onSurface,
                        onClick = {
                            onCopyMessageText(actionMsg.body)
                            activeMessageAction = null
                        },
                    )
                )
                add(
                    MessageDialogAction(
                        icon = Icons.Rounded.TextFields,
                        label = stringResource(R.string.select_text),
                        containerColor = colors.surfaceBright,
                        contentColor = colors.onSurface,
                        onClick = {
                            selectableText = actionMsg.body
                            activeMessageAction = null
                        },
                    )
                )
            }
            if (actionMsg.body.isNotBlank() || actionMsg.imageParts.isNotEmpty()) {
                add(
                    MessageDialogAction(
                        icon = Icons.Rounded.Share,
                        label = stringResource(R.string.forward_message),
                        containerColor = colors.surfaceBright,
                        contentColor = colors.onSurface,
                        onClick = {
                            onForwardMessage(actionMsg.body, actionMsg.imageParts.firstOrNull()?.uri)
                            activeMessageAction = null
                        },
                    )
                )
            }
            if (actionMsg.status == MessageStatus.FAILED) {
                add(
                    MessageDialogAction(
                        icon = Icons.Rounded.Refresh,
                        label = stringResource(R.string.retry_send),
                        containerColor = colors.surfaceBright,
                        contentColor = colors.onSurface,
                        onClick = {
                            onRetryMessage(actionMsg)
                            activeMessageAction = null
                        },
                    )
                )
            }
            add(
                MessageDialogAction(
                    icon = Icons.Rounded.Info,
                    label = stringResource(R.string.message_details),
                    containerColor = colors.surfaceBright,
                    contentColor = colors.onSurface,
                    onClick = {
                        detailsMessage = actionMsg
                        activeMessageAction = null
                    },
                )
            )
            add(
                MessageDialogAction(
                    icon = Icons.Rounded.Checklist,
                    label = stringResource(R.string.select_messages),
                    containerColor = colors.surfaceBright,
                    contentColor = colors.onSurface,
                    onClick = {
                        onToggleMessageSelection(actionMsg.uniqueKey)
                        activeMessageAction = null
                    },
                )
            )
            add(
                MessageDialogAction(
                    icon = Icons.Rounded.DeleteOutline,
                    label = stringResource(R.string.delete),
                    containerColor = colors.errorContainer.copy(alpha = 0.72f),
                    contentColor = colors.onErrorContainer,
                    onClick = {
                        onDeleteMessage(actionMsg)
                        activeMessageAction = null
                    },
                )
            )
        }

        AlertDialog(
            onDismissRequest = { activeMessageAction = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = {
                Text(
                    text = formatDayDivider(context, actionMsg.dateMillis),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    actions.forEachIndexed { idx, action ->
                        ExpressiveSegmentedItemSurface(
                            index = idx,
                            count = actions.size,
                            outerRadius = 20.dp,
                            innerRadius = 4.dp,
                            containerColor = action.containerColor,
                            contentColor = action.contentColor,
                            onClick = action.onClick,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = action.icon,
                                    contentDescription = null,
                                    tint = action.contentColor,
                                )
                                Text(
                                    text = action.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = action.contentColor,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                OutlinedButton(
                    onClick = { activeMessageAction = null },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    // Message Details Dialog
    val detailMsg = detailsMessage
    if (detailMsg != null) {
        val exactTime = remember(detailMsg.dateMillis) {
            if (detailMsg.dateMillis > 0L) {
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(detailMsg.dateMillis))
            } else {
                ""
            }
        }
        val msgSim = remember(state.activeSims, detailMsg.subId) {
            state.activeSims.firstOrNull { it.subscriptionId == detailMsg.subId }
        }
        val statusLabel = when (detailMsg.status) {
            MessageStatus.RECEIVED -> stringResource(R.string.status_received)
            MessageStatus.SENDING -> stringResource(R.string.status_sending)
            MessageStatus.SENT -> stringResource(R.string.status_sent)
            MessageStatus.DELIVERED -> stringResource(R.string.status_delivered)
            MessageStatus.FAILED -> stringResource(R.string.status_failed)
        }
        val peerAddress = detailMsg.address.ifBlank { chat.address }.ifBlank { stringResource(R.string.unknown_sender) }
        AlertDialog(
            onDismissRequest = { detailsMessage = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.message_details)) },
            text = {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceBright,
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (detailMsg.isMms) {
                                stringResource(R.string.details_type_mms)
                            } else {
                                stringResource(R.string.details_type_sms)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = if (detailMsg.isOutgoing) {
                                stringResource(R.string.details_to, peerAddress)
                            } else {
                                stringResource(R.string.details_from, peerAddress)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (exactTime.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.details_time, exactTime),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Text(
                            text = stringResource(R.string.details_status, statusLabel),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (msgSim != null) {
                            Text(
                                text = stringResource(
                                    R.string.details_sim,
                                    "${stringResource(R.string.sim_slot_label, msgSim.slotIndex + 1)} \u00B7 ${msgSim.shortLabel}",
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                OutlinedButton(
                    onClick = { detailsMessage = null },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }

    selectableText?.let { copyable ->
        AlertDialog(
            onDismissRequest = { selectableText = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.select_text)) },
            text = {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceBright,
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    SelectionContainer {
                        Text(
                            text = copyable,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCopyMessageText(copyable)
                        selectableText = null
                    },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.copy_message))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { selectableText = null },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }

    if (showDeleteSelectedMessagesDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteSelectedMessagesDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = {
                Text(stringResource(R.string.delete_selected_messages_title, state.selectedMessageKeys.size))
            },
            text = { Text(stringResource(R.string.delete_selected_messages_confirm)) },
            confirmButton = {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showDeleteSelectedMessagesDialog = false
                        onDeleteSelectedMessages()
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
                    onClick = { showDeleteSelectedMessagesDialog = false },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showBlockDialog) {
        AlertDialog(
            onDismissRequest = { showBlockDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.block_number_title, chat.displayName.ifBlank { chat.address })) },
            text = { Text(stringResource(R.string.block_number_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showBlockDialog = false
                        onBlockNumber(chat.address)
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.block_number))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showBlockDialog = false },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showDeleteThreadDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteThreadDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.delete_thread_title)) },
            text = { Text(stringResource(R.string.delete_thread_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showDeleteThreadDialog = false
                        onDeleteThread()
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
                    onClick = { showDeleteThreadDialog = false },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showSimDialog && state.activeSims.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showSimDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.choose_sim_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    state.activeSims.forEachIndexed { idx, sim ->
                        val isCurrent = sim.subscriptionId == state.selectedSubId
                        SegmentedListItem(
                            selected = isCurrent,
                            onClick = {
                                onSelectSim(sim.subscriptionId)
                                showSimDialog = false
                            },
                            shapes = ListItemDefaults.segmentedShapes(
                                index = idx,
                                count = state.activeSims.size,
                            ),
                            colors = ListItemDefaults.segmentedColors(
                                containerColor = MaterialTheme.colorScheme.surfaceBright,
                                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            ),
                            leadingContent = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    RadioButton(
                                        selected = isCurrent,
                                        onClick = null,
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.SimCard,
                                        contentDescription = null,
                                        tint = simColorFor(sim),
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            },
                            supportingContent = sim.number?.takeIf { it.isNotBlank() }?.let { num ->
                                {
                                    Text(
                                        text = num,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            },
                        ) {
                            Text(
                                text = "${stringResource(R.string.sim_slot_label, sim.slotIndex + 1)} \u00B7 ${sim.shortLabel}",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                OutlinedButton(
                    onClick = { showSimDialog = false },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }

    if (state.showSendSimChooser && state.activeSims.size > 1) {
        SendSimChooserSheet(
            sims = state.activeSims,
            onSelectSimToSend = { sim ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onConfirmSendWithSim(sim.subscriptionId)
            },
            onDismiss = onDismissSendSimChooser,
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
private fun SendSimChooserSheet(
    sims: List<SimInfo>,
    onSelectSimToSend: (SimInfo) -> Unit,
    onDismiss: () -> Unit,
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
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.choose_sim_to_send_title),
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.choose_sim_ask_every_time_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                sims.forEachIndexed { idx, sim ->
                    val simTint = simColorFor(sim)
                    val detail = buildString {
                        append(stringResource(R.string.sim_slot_label, sim.slotIndex + 1))
                        if (!sim.number.isNullOrBlank()) {
                            append(" \u00B7 ")
                            append(sim.number)
                        }
                    }
                    SegmentedListItem(
                        onClick = { onSelectSimToSend(sim) },
                        modifier = Modifier.heightIn(min = 72.dp),
                        shapes = ListItemDefaults.segmentedShapes(
                            index = idx,
                            count = sims.size,
                        ),
                        colors = ListItemDefaults.segmentedColors(
                            containerColor = MaterialTheme.colorScheme.surfaceBright,
                        ),
                        leadingContent = {
                            SimSlotBadge(sim = sim)
                        },
                        supportingContent = {
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = stringResource(R.string.send),
                                tint = simTint,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                    ) {
                        Text(
                            text = sim.carrierName.ifBlank { sim.shortLabel },
                            style = MaterialTheme.typography.titleMediumEmphasized,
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

@Composable
private fun MessageBubbleItem(
    message: ChatMessage,
    bubbleMaxWidth: Dp,
    sameSenderAbove: Boolean,
    sameSenderBelow: Boolean,
    showFooter: Boolean,
    isOtpCopied: Boolean,
    isSelectingMode: Boolean,
    isSelected: Boolean,
    searchQuery: String,
    isActiveSearchMatch: Boolean,
    onToggleSelect: () -> Unit,
    onCopyOtp: (String) -> Unit,
    onLongClick: () -> Unit,
    onRetry: () -> Unit,
    onDownloadMms: () -> Unit,
    onImageClick: (Uri) -> Unit,
    onOpenAttachment: (MmsPart) -> Unit,
    onOpenUrl: (String) -> Unit,
    onDialNumber: (String) -> Unit,
    loadMmsBitmap: suspend (Uri, Int) -> Bitmap?,
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val bubblePressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.98f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 560f),
        label = "bubble_press_scale",
    )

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
        isSelected -> MaterialTheme.colorScheme.secondaryContainer
        message.status == MessageStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
        message.isOutgoing -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceBright
    }
    val textColor = when {
        isSelected -> MaterialTheme.colorScheme.onSecondaryContainer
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
                .widthIn(max = bubbleMaxWidth)
                .graphicsLayer {
                    scaleX = bubblePressScale
                    scaleY = bubblePressScale
                    clip = false
                }
                .clip(bubbleShape)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true),
                    onClick = {
                        when {
                            isSelectingMode -> {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleSelect()
                            }
                            message.status == MessageStatus.FAILED -> {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onRetry()
                            }
                            message.isMmsNotificationPlaceholder -> {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onDownloadMms()
                            }
                        }
                    },
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                    },
                ),
            shape = bubbleShape,
            color = bubbleColor,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (message.imageParts.size == 1) {
                    val imgPart = message.imageParts.first()
                    MmsImageThumbnail(
                        uri = imgPart.uri,
                        loadBitmap = loadMmsBitmap,
                        onClick = {
                            if (isSelectingMode) {
                                onToggleSelect()
                            } else {
                                onImageClick(imgPart.uri)
                            }
                        },
                    )
                } else if (message.imageParts.size > 1) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        for (rowParts in message.imageParts.chunked(2)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                for (imgPart in rowParts) {
                                    MmsImageThumbnail(
                                        uri = imgPart.uri,
                                        loadBitmap = loadMmsBitmap,
                                        onClick = {
                                            if (isSelectingMode) {
                                                onToggleSelect()
                                            } else {
                                                onImageClick(imgPart.uri)
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(124.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                for (part in message.otherAttachmentParts) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = textColor.copy(alpha = 0.08f),
                        contentColor = textColor,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = ripple(bounded = true),
                                onClick = {
                                    if (isSelectingMode) {
                                        onToggleSelect()
                                    } else {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenAttachment(part)
                                    }
                                },
                            ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AttachFile,
                                contentDescription = null,
                                tint = textColor,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = part.fileName?.takeIf { it.isNotBlank() }
                                    ?: "${stringResource(R.string.mms_attachment_label)} (${part.contentType})",
                                style = MaterialTheme.typography.bodyMedium,
                                color = textColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(
                                imageVector = Icons.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = textColor.copy(alpha = 0.72f),
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
                if (message.isMmsNotificationPlaceholder) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.mms_tap_to_download),
                            style = MaterialTheme.typography.bodyMedium,
                            color = textColor,
                        )
                    }
                }
                if (message.body.isNotBlank()) {
                    val linkColor = if (message.isOutgoing) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                    val matchBg = if (isActiveSearchMatch) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer
                    }
                    val matchFg = if (isActiveSearchMatch) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    }
                    val annotatedBody = remember(
                        message.body,
                        searchQuery,
                        isActiveSearchMatch,
                        isSelectingMode,
                        linkColor,
                        matchBg,
                        matchFg,
                    ) {
                        buildLinkedHighlightedBody(
                            body = message.body,
                            searchQuery = searchQuery,
                            linkColor = linkColor,
                            matchBg = matchBg,
                            matchFg = matchFg,
                            enableLinks = !isSelectingMode,
                            onOpenUrl = onOpenUrl,
                            onDialNumber = onDialNumber,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Text(
                            text = annotatedBody,
                            style = MaterialTheme.typography.bodyLarge,
                            color = textColor,
                        )
                    }
                } else if (
                    message.isMms &&
                    !message.isMmsNotificationPlaceholder &&
                    message.imageParts.isEmpty() &&
                    message.otherAttachmentParts.isEmpty()
                ) {
                    Text(
                        text = stringResource(R.string.mms_attachment_label),
                        style = MaterialTheme.typography.bodyMedium,
                        color = textColor.copy(alpha = 0.8f),
                    )
                }
            }
        }

        // Inline MD3E "Copy code XXXXXX" pill button directly under incoming OTP bubbles
        if (!message.isOutgoing && !message.detectedOtp.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            val otpPillColor by animateColorAsState(
                targetValue = if (isOtpCopied) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                animationSpec = spring(stiffness = 460f),
                label = "chat_otp_pill_bg",
            )
            val otpPillContentColor by animateColorAsState(
                targetValue = if (isOtpCopied) {
                    MaterialTheme.colorScheme.onTertiaryContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
                animationSpec = spring(stiffness = 460f),
                label = "chat_otp_pill_fg",
            )
            ExpressivePressSurface(
                onClick = { onCopyOtp(message.detectedOtp) },
                shape = RoundedCornerShape(50),
                color = otpPillColor,
                contentColor = otpPillContentColor,
                pressedScale = 0.93f,
                modifier = Modifier.widthIn(max = bubbleMaxWidth),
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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = ripple(bounded = true),
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onRetry()
                                },
                            )
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                } else {
                    Text(
                        text = formatMessageTime(message.dateMillis),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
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
private fun PendingAttachmentThumb(
    uri: Uri,
    thumbSize: Dp,
    loadMmsBitmap: suspend (Uri, Int) -> Bitmap?,
    onRemove: () -> Unit,
) {
    var previewBitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var isLoadingPreview by remember(uri) { mutableStateOf(true) }
    LaunchedEffect(uri) {
        isLoadingPreview = true
        previewBitmap = loadMmsBitmap(uri, 260)
        isLoadingPreview = false
    }
    Box(modifier = Modifier.size(thumbSize)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxSize(),
        ) {
            val bmp = previewBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = stringResource(R.string.mms_image_label),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (isLoadingPreview) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    LinearWavyProgressIndicator(
                        modifier = Modifier.fillMaxWidth(0.72f),
                    )
                }
            } else {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        ExpressiveIconButton(
            onClick = onRemove,
            size = 22.dp,
            containerColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f),
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(3.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.remove_attachment),
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

@Composable
private fun ExpressiveComposerBar(
    metrics: MessagingLayoutMetrics,
    text: String,
    pendingAttachmentUris: List<Uri>,
    onTextChange: (String) -> Unit,
    onPickImages: () -> Unit,
    onRemoveAttachment: (Uri) -> Unit,
    onClearAttachments: () -> Unit,
    onSend: () -> Unit,
    activeSims: List<SimInfo>,
    selectedSim: SimInfo?,
    onOpenSimPicker: () -> Unit,
    loadMmsBitmap: suspend (Uri, Int) -> Bitmap?,
) {
    val haptic = LocalHapticFeedback.current
    val hasAttachments = pendingAttachmentUris.isNotEmpty()
    val canSend = text.isNotBlank() || hasAttachments
    val controlSize = if (metrics.isNarrowWidth) 44.dp else 48.dp
    val rowSpacing = if (metrics.isNarrowWidth) 6.dp else 8.dp
    val composerBottomInsets = WindowInsets.navigationBars
        .union(WindowInsets.ime)
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)

    val sendReadyScale by animateFloatAsState(
        targetValue = if (canSend) 1f else 0.90f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "sendButtonReadyScale",
    )

    // Real GSM/UCS-2 SMS character & segment count
    val lengthInfo = remember(text) {
        if (text.isEmpty()) null
        else runCatching { SmsMessage.calculateLength(text, false) }.getOrNull()
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .windowInsetsPadding(composerBottomInsets),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = metrics.chatMaxWidth)
                .padding(
                    horizontal = metrics.horizontalPadding,
                    vertical = if (metrics.isCompactHeight) 6.dp else 8.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AnimatedVisibility(
                visible = hasAttachments,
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
                val thumbSize = if (metrics.isCompactHeight) 56.dp else 68.dp
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(
                                R.string.mms_attachments_count,
                                pendingAttachmentUris.size,
                                MmsPduBuilder.MAX_MMS_ATTACHMENTS,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (pendingAttachmentUris.size > 1) {
                            Text(
                                text = stringResource(R.string.clear),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = ripple(bounded = true),
                                        onClick = onClearAttachments,
                                    )
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (uri in pendingAttachmentUris) {
                            PendingAttachmentThumb(
                                uri = uri,
                                thumbSize = thumbSize,
                                loadMmsBitmap = loadMmsBitmap,
                                onRemove = { onRemoveAttachment(uri) },
                            )
                        }
                        if (pendingAttachmentUris.size < MmsPduBuilder.MAX_MMS_ATTACHMENTS) {
                            ExpressivePressSurface(
                                onClick = onPickImages,
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                pressedScale = 0.94f,
                                modifier = Modifier.size(thumbSize),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = stringResource(R.string.mms_add_more_photos),
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (!hasAttachments && lengthInfo != null && lengthInfo.size >= 3) {
                val segments = lengthInfo[0]
                val used = lengthInfo[1]
                val remaining = lengthInfo[2]
                val totalForSegment = used + remaining
                if (text.length >= 40 || segments > 1) {
                    val counterText = if (segments > 1) {
                        "$used · ${stringResource(R.string.sms_segment_count, segments)}"
                    } else {
                        "$used/$totalForSegment"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Text(
                            text = counterText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (segments > 1) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(rowSpacing),
            ) {
                // MMS Photo Attachment Picker Button (official MD3E corner-morphing FilledTonalIconButton)
                FilledTonalIconButton(
                    onClick = onPickImages,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(controlSize),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = stringResource(R.string.attach_photo),
                        modifier = Modifier.size(22.dp),
                    )
                }

                // Dual-SIM Switcher Pill
                if (activeSims.size > 1 && selectedSim != null) {
                    val simTint = simColorFor(selectedSim)
                    ExpressivePressSurface(
                        onClick = onOpenSimPicker,
                        shape = RoundedCornerShape(50),
                        color = simTint.copy(alpha = 0.16f),
                        contentColor = simTint,
                        pressedScale = 0.92f,
                        modifier = Modifier.height(controlSize),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = if (metrics.isNarrowWidth) 9.dp else 12.dp),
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
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                // 26dp Pill Input Field
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(
                            min = controlSize,
                            max = if (metrics.isCompactHeight) 96.dp else 140.dp,
                        ),
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surfaceBright,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = if (metrics.isNarrowWidth) 14.dp else 18.dp,
                                vertical = 12.dp,
                            ),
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

                // Official MD3E corner-morphing FilledIconButton Send button
                FilledIconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSend()
                    },
                    shapes = IconButtonDefaults.shapes(),
                    enabled = canSend,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    ),
                    modifier = Modifier
                        .size(controlSize)
                        .graphicsLayer {
                            scaleX = sendReadyScale
                            scaleY = sendReadyScale
                            clip = false
                        },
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
}

private fun buildLinkedHighlightedBody(
    body: String,
    searchQuery: String,
    linkColor: Color,
    matchBg: Color,
    matchFg: Color,
    enableLinks: Boolean,
    onOpenUrl: (String) -> Unit,
    onDialNumber: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    append(body)
    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = linkColor,
            textDecoration = TextDecoration.Underline,
        ),
    )
    if (enableLinks) {
        val urlRanges = ArrayList<IntRange>()
        for (match in CHAT_URL_REGEX.findAll(body)) {
            val raw = match.value
            val trimmed = raw.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '。', '，', '；', '）', '】', '》')
            if (trimmed.isEmpty()) continue
            val start = match.range.first
            val end = start + trimmed.length
            urlRanges.add(start until end)
            addLink(
                clickable = LinkAnnotation.Clickable(
                    tag = "url",
                    styles = linkStyles,
                    linkInteractionListener = LinkInteractionListener { onOpenUrl(trimmed) },
                ),
                start = start,
                end = end,
            )
        }
        for (match in CHAT_PHONE_REGEX.findAll(body)) {
            val start = match.range.first
            val end = match.range.last + 1
            if (urlRanges.any { r -> start <= r.last && r.first < end }) continue
            val phone = match.value.trim()
            if (phone.length < 5) continue
            addLink(
                clickable = LinkAnnotation.Clickable(
                    tag = "tel",
                    styles = linkStyles,
                    linkInteractionListener = LinkInteractionListener { onDialNumber(phone) },
                ),
                start = start,
                end = end,
            )
        }
    }
    if (searchQuery.isNotEmpty()) {
        var idx = body.indexOf(searchQuery, ignoreCase = true)
        while (idx >= 0) {
            addStyle(
                style = SpanStyle(
                    background = matchBg,
                    color = matchFg,
                    fontWeight = FontWeight.Bold,
                ),
                start = idx,
                end = idx + searchQuery.length,
            )
            idx = body.indexOf(searchQuery, startIndex = idx + searchQuery.length, ignoreCase = true)
        }
    }
}

private suspend fun openMmsAttachment(context: Context, part: MmsPart) {
    val mimeType = part.contentType.ifBlank { "*/*" }
    val shareUri = withContext(Dispatchers.IO) {
        runCatching {
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)
                ?.takeIf { it.isNotBlank() }
            val safeName = part.fileName
                ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
                ?.takeIf { it.isNotBlank() }
                ?: if (ext != null) "mms_part_${part.partId}.$ext" else "mms_part_${part.partId}"
            val dir = File(context.cacheDir, "mms_downloads").apply { mkdirs() }
            val outFile = File(dir, safeName)
            context.contentResolver.openInputStream(part.uri)?.use { inp ->
                outFile.outputStream().use { out -> inp.copyTo(out) }
            } ?: return@runCatching part.uri
            FileProvider.getUriForFile(context, MessagingRepository.MMS_FILE_PROVIDER_AUTHORITY, outFile)
        }.getOrDefault(part.uri)
    }
    val opened = runCatching {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(shareUri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)
    if (!opened) {
        Toast.makeText(
            context,
            context.getString(R.string.no_app_to_open_attachment),
            Toast.LENGTH_SHORT,
        ).show()
    }
}
