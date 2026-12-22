@file:OptIn(ExperimentalMaterial3Api::class)

package org.avium.messaging.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.avium.messaging.R
import org.avium.messaging.model.ContactCandidate
import org.avium.messaging.model.MessagingUiState
import org.avium.messaging.model.SelectedRecipient
import org.avium.messaging.ui.components.ExpressiveIconButton
import org.avium.messaging.ui.components.ExpressivePressSurface
import org.avium.messaging.ui.components.ExpressiveSegmentedItemSurface
import org.avium.messaging.ui.components.MessagingLayoutMetrics
import org.avium.messaging.ui.components.MonetAvatar
import org.avium.messaging.ui.components.computeMessagingLayoutMetrics

private fun recipientMatchKey(raw: String): String {
    val trimmed = raw.trim()
    val hasLetters = trimmed.any { it.isLetter() }
    if (hasLetters) return trimmed.lowercase()
    return trimmed.filter { it.isDigit() || it == '+' }.ifBlank { trimmed }.lowercase()
}

@Composable
fun NewMessageScreen(
    initialText: String,
    initialAttachmentUri: Uri?,
    state: MessagingUiState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onAddRecipient: (address: String, displayName: String, photoUri: String?) -> Unit,
    onToggleRecipient: (address: String, displayName: String, photoUri: String?) -> Unit,
    onRemoveRecipient: (address: String) -> Unit,
    onConfirmRecipients: () -> Unit,
    onQuickOpenRecipient: (address: String, displayName: String, photoUri: String?) -> Unit,
    onRequestPermissions: () -> Unit,
    loadMmsBitmap: suspend (Uri, Int) -> Bitmap?,
) {
    var sharedBitmap by remember(initialAttachmentUri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(initialAttachmentUri) {
        sharedBitmap = if (initialAttachmentUri != null) {
            loadMmsBitmap(initialAttachmentUri, 360)
        } else {
            null
        }
    }
    val trimmedQuery = state.recipientQuery.trim()
    val looksLikePhoneNumber = trimmedQuery.any { it.isDigit() }
    val largeFont = LocalDensity.current.fontScale >= 1.2f
    val selectedKeys = remember(state.selectedRecipients) {
        state.selectedRecipients.mapTo(HashSet()) { recipientMatchKey(it.address) }
    }
    val hasSelectedRecipients = state.selectedRecipients.isNotEmpty()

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
        val bottomAndHorizontalSafeInsets = WindowInsets.navigationBars
            .union(WindowInsets.ime)
            .union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)

        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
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
                                vertical = if (metrics.isCompactHeight) 6.dp else 10.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(if (metrics.isCompactHeight) 8.dp else 10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            ExpressiveIconButton(
                                onClick = onBack,
                                size = if (metrics.isNarrowWidth) 36.dp else 40.dp,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = stringResource(R.string.back),
                                )
                            }
                            Text(
                                text = stringResource(R.string.new_conversation),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (hasSelectedRecipients) {
                                ExpressivePressSurface(
                                    onClick = onConfirmRecipients,
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                    pressedScale = 0.94f,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Text(
                                            text = if (state.selectedRecipients.size == 1) {
                                                stringResource(R.string.next_step)
                                            } else {
                                                stringResource(R.string.start_sending_multi, state.selectedRecipients.size)
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }

                        // Expressive 28dp Recipient Pill Input + Selected Recipient FlowRow Chips
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = if (metrics.isCompactHeight) 46.dp else 52.dp),
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (hasSelectedRecipients) {
                                    FlowRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 112.dp)
                                            .verticalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        for (recipient in state.selectedRecipients) {
                                            RecipientPillChip(
                                                recipient = recipient,
                                                onRemove = { onRemoveRecipient(recipient.address) },
                                            )
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.recipient_label),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    Box(
                                        modifier = Modifier.weight(1f),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        if (state.recipientQuery.isEmpty()) {
                                            Text(
                                                text = stringResource(
                                                    if (hasSelectedRecipients) {
                                                        R.string.selected_recipients_hint
                                                    } else {
                                                        R.string.recipient_hint
                                                    }
                                                ),
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        BasicTextField(
                                            value = state.recipientQuery,
                                            onValueChange = onQueryChange,
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                            keyboardActions = KeyboardActions(
                                                onDone = {
                                                    when {
                                                        looksLikePhoneNumber -> onAddRecipient(trimmedQuery, "", null)
                                                        state.contacts.size == 1 -> {
                                                            val only = state.contacts.first()
                                                            onAddRecipient(only.phoneNumber, only.displayName, only.photoUri)
                                                        }
                                                        hasSelectedRecipients -> onConfirmRecipients()
                                                    }
                                                },
                                            ),
                                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                                color = MaterialTheme.colorScheme.onSurface,
                                            ),
                                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                    if (state.recipientQuery.isNotEmpty()) {
                                        ExpressiveIconButton(
                                            onClick = { onQueryChange("") },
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
                        }
                    }
                }
            },
            bottomBar = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .windowInsetsPadding(bottomAndHorizontalSafeInsets),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = hasSelectedRecipients,
                        enter = fadeIn(tween(180)) + expandVertically(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = 460f,
                            ),
                        ),
                        exit = fadeOut(tween(130)) + shrinkVertically(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = 480f,
                            ),
                        ),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = metrics.listMaxWidth)
                                .padding(
                                    horizontal = metrics.horizontalPadding,
                                    vertical = if (metrics.isCompactHeight) 6.dp else 10.dp,
                                ),
                        ) {
                            ExpressivePressSurface(
                                onClick = onConfirmRecipients,
                                shape = RoundedCornerShape(28.dp),
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                pressedScale = 0.97f,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        text = if (state.selectedRecipients.size == 1) {
                                            "${stringResource(R.string.next_step)} \u00B7 ${state.selectedRecipients.first().label}"
                                        } else {
                                            stringResource(R.string.start_sending_multi, state.selectedRecipients.size)
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Send,
                                        contentDescription = null,
                                        modifier = Modifier
                                            .padding(start = 8.dp)
                                            .size(18.dp),
                                    )
                                }
                            }
                        }
                    }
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
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = metrics.listMaxWidth),
                    contentPadding = PaddingValues(
                        horizontal = metrics.horizontalPadding,
                        vertical = 8.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (initialAttachmentUri != null) {
                        item(key = "shared_photo_preview") {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.size(56.dp),
                                    ) {
                                        val bmp = sharedBitmap
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = stringResource(R.string.mms_image_label),
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clip(RoundedCornerShape(14.dp)),
                                            )
                                        } else {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier.fillMaxSize(),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Image,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                )
                                            }
                                        }
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.shared_photo_banner_title),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = stringResource(R.string.shared_photo_banner_subtitle),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (initialText.isNotBlank()) {
                        item(key = "forwarding_preview") {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.forwarding_label),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                    Text(
                                        text = initialText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    if (looksLikePhoneNumber) {
                        item(key = "direct_number_action") {
                            ExpressivePressSurface(
                                onClick = { onAddRecipient(trimmedQuery, "", null) },
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                pressedScale = 0.97f,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = if (hasSelectedRecipients) Icons.Rounded.PersonAdd else Icons.Rounded.Dialpad,
                                        contentDescription = null,
                                    )
                                    Text(
                                        text = stringResource(R.string.add_recipient_with_number, trimmedQuery),
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (!hasSelectedRecipients) {
                                        ExpressiveIconButton(
                                            onClick = { onQuickOpenRecipient(trimmedQuery, "", null) },
                                            size = 36.dp,
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                                contentDescription = stringResource(R.string.start_chat_with_number, trimmedQuery),
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (!state.hasContactsPermission) {
                        item(key = "contacts_perm_prompt") {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                            ) {
                                if (metrics.isNarrowWidth || largeFont) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.contacts_permission_hint),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        ExpressivePressSurface(
                                            onClick = onRequestPermissions,
                                            shape = RoundedCornerShape(50),
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                            pressedScale = 0.93f,
                                            modifier = Modifier.align(Alignment.End),
                                        ) {
                                            Text(
                                                text = stringResource(R.string.permission_banner_action),
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                            )
                                        }
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.contacts_permission_hint),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        ExpressivePressSurface(
                                            onClick = onRequestPermissions,
                                            shape = RoundedCornerShape(50),
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                            pressedScale = 0.93f,
                                        ) {
                                            Text(
                                                text = stringResource(R.string.permission_banner_action),
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (state.contacts.isNotEmpty()) {
                        item(key = "contacts_header") {
                            Text(
                                text = stringResource(R.string.contacts_section_title),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
                            )
                        }

                        itemsIndexed(
                            items = state.contacts,
                            key = { _, it -> "${it.contactId}_${it.phoneNumber}" },
                        ) { index, contact ->
                            val isSelected = recipientMatchKey(contact.phoneNumber) in selectedKeys
                            ContactRowCard(
                                contact = contact,
                                index = index,
                                count = state.contacts.size,
                                metrics = metrics,
                                isSelected = isSelected,
                                showQuickSend = !hasSelectedRecipients,
                                onClick = {
                                    onToggleRecipient(
                                        contact.phoneNumber,
                                        contact.displayName,
                                        contact.photoUri,
                                    )
                                },
                                onQuickSend = {
                                    onQuickOpenRecipient(
                                        contact.phoneNumber,
                                        contact.displayName,
                                        contact.photoUri,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecipientPillChip(
    recipient: SelectedRecipient,
    onRemove: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MonetAvatar(
                label = recipient.label.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#",
                seed = recipient.address,
                photoUri = recipient.photoUri,
                size = 22.dp,
            )
            Text(
                text = recipient.label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 160.dp),
            )
            ExpressiveIconButton(
                onClick = onRemove,
                size = 22.dp,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.remove_recipient),
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun ContactRowCard(
    contact: ContactCandidate,
    index: Int,
    count: Int,
    metrics: MessagingLayoutMetrics,
    isSelected: Boolean,
    showQuickSend: Boolean,
    onClick: () -> Unit,
    onQuickSend: () -> Unit,
) {
    ExpressiveSegmentedItemSurface(
        index = index,
        count = count,
        onClick = onClick,
        containerColor = if (isSelected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        contentColor = if (isSelected) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (metrics.isNarrowWidth) 12.dp else 14.dp,
                    vertical = if (metrics.isCompactHeight) 10.dp else 12.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (metrics.isNarrowWidth) 10.dp else 12.dp),
        ) {
            MonetAvatar(
                label = contact.displayName.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#",
                seed = contact.phoneNumber,
                photoUri = contact.photoUri,
                size = if (metrics.isNarrowWidth) 40.dp else 44.dp,
                selected = isSelected,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = contact.displayName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = buildString {
                    append(contact.phoneNumber)
                    if (!contact.label.isNullOrBlank()) {
                        append(" \u00B7 ")
                        append(contact.label)
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            } else if (showQuickSend) {
                ExpressiveIconButton(
                    onClick = onQuickSend,
                    size = 34.dp,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.primary,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = stringResource(R.string.start_chat),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
