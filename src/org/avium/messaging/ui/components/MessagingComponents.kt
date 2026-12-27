@file:OptIn(
    ExperimentalFoundationApi::class,
    ExperimentalMaterial3ExpressiveApi::class,
)

package org.avium.messaging.ui.components

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import kotlin.math.exp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.util.LruCache
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.avium.messaging.R
import org.avium.messaging.data.MessagingRepository
import org.avium.messaging.model.SimInfo
import org.avium.messaging.ui.theme.avatarColorsFor
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Multi-resolution layout metrics adapting across narrow phones (<360dp), standard phones,
 * short/landscape/split-screen viewports (<540dp height), foldables (>=600dp), and tablets (>=840dp).
 */
data class MessagingLayoutMetrics(
    val isNarrowWidth: Boolean,
    val isCompactHeight: Boolean,
    val isExpandedWidth: Boolean,
    val isTabletWidth: Boolean,
    val horizontalPadding: Dp,
    val listMaxWidth: Dp,
    val chatMaxWidth: Dp,
    val bubbleMaxWidth: Dp,
    val avatarSize: Dp,
)

fun computeMessagingLayoutMetrics(maxWidth: Dp, maxHeight: Dp): MessagingLayoutMetrics {
    val isNarrowWidth = maxWidth < 360.dp
    val isCompactHeight = maxHeight < 540.dp
    val isExpandedWidth = maxWidth >= 600.dp
    val isTabletWidth = maxWidth >= 840.dp

    val horizontalPadding = when {
        isNarrowWidth -> 12.dp
        isExpandedWidth -> 24.dp
        else -> 16.dp
    }
    val listMaxWidth = 720.dp
    val chatMaxWidth = 840.dp
    val effectiveChatWidth = minOf(maxWidth, chatMaxWidth)
    val availableBubbleTrack = (effectiveChatWidth - horizontalPadding * 2).coerceAtLeast(220.dp)
    val bubbleMaxWidth = minOf(availableBubbleTrack * 0.78f, 440.dp).coerceAtLeast(180.dp)
    val avatarSize = if (isNarrowWidth) 42.dp else 48.dp

    return MessagingLayoutMetrics(
        isNarrowWidth = isNarrowWidth,
        isCompactHeight = isCompactHeight,
        isExpandedWidth = isExpandedWidth,
        isTabletWidth = isTabletWidth,
        horizontalPadding = horizontalPadding,
        listMaxWidth = listMaxWidth,
        chatMaxWidth = chatMaxWidth,
        bubbleMaxWidth = bubbleMaxWidth,
        avatarSize = avatarSize,
    )
}

/**
 * Material 3 Expressive segmented list item corner geometry.
 * Outer ends of a section use generous 24dp corners; adjacent items inside a group
 * share tight 6dp inner corners separated by a 2dp gap.
 */
fun md3eSegmentedShape(
    index: Int,
    count: Int,
    outerRadius: Dp = 24.dp,
    innerRadius: Dp = 6.dp,
): RoundedCornerShape {
    if (count <= 1) return RoundedCornerShape(outerRadius)
    return when (index) {
        0 -> RoundedCornerShape(
            topStart = outerRadius,
            topEnd = outerRadius,
            bottomStart = innerRadius,
            bottomEnd = innerRadius,
        )
        count - 1 -> RoundedCornerShape(
            topStart = innerRadius,
            topEnd = innerRadius,
            bottomStart = outerRadius,
            bottomEnd = outerRadius,
        )
        else -> RoundedCornerShape(innerRadius)
    }
}

/**
 * Material 3 Expressive segmented list card with dynamic corner morphing on press
 * (inner 6dp -> 14dp), subtle spring press scale (0.985f), bounded ripple, optional
 * long-press support, and crisp haptic feedback.
 */
@Composable
fun ExpressiveSegmentedItemSurface(
    index: Int,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    outerRadius: Dp = 20.dp,
    innerRadius: Dp = 4.dp,
    containerColor: Color = MaterialTheme.colorScheme.surfaceBright,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    hapticEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val isTop = count <= 1 || index == 0
    val isBottom = count <= 1 || index == count - 1

    val topRadius by animateDpAsState(
        targetValue = when {
            isTop -> if (isPressed && enabled) (outerRadius - 4.dp).coerceAtLeast(12.dp) else outerRadius
            isPressed && enabled -> 14.dp
            else -> innerRadius
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 520f,
        ),
        label = "md3e_seg_top_r",
    )
    val bottomRadius by animateDpAsState(
        targetValue = when {
            isBottom -> if (isPressed && enabled) (outerRadius - 4.dp).coerceAtLeast(12.dp) else outerRadius
            isPressed && enabled -> 14.dp
            else -> innerRadius
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 520f,
        ),
        label = "md3e_seg_bot_r",
    )
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 560f),
        label = "md3e_seg_scale",
    )
    val animatedColor by animateColorAsState(
        targetValue = containerColor,
        animationSpec = spring(stiffness = 460f),
        label = "md3e_seg_color",
    )

    val shape = RoundedCornerShape(
        topStart = topRadius.coerceAtLeast(0.dp),
        topEnd = topRadius.coerceAtLeast(0.dp),
        bottomStart = bottomRadius.coerceAtLeast(0.dp),
        bottomEnd = bottomRadius.coerceAtLeast(0.dp),
    )

    val clickModifier = if (onLongClick != null) {
        Modifier.combinedClickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = ripple(bounded = true),
            onClick = {
                if (hapticEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            },
            onLongClick = {
                if (hapticEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                onLongClick()
            },
        )
    } else {
        Modifier.clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = ripple(bounded = true),
            onClick = {
                if (hapticEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            },
        )
    }

    Surface(
        shape = shape,
        color = animatedColor,
        contentColor = contentColor,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
                clip = false
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .then(clickModifier),
            propagateMinConstraints = true,
        ) {
            content()
        }
    }
}

/**
 * Reusable MD3E tactile surface with spring press scale, bounded ripple, unclipped shadow,
 * and crisp haptic feedback.
 */
@Composable
fun ExpressivePressSurface(
    onClick: () -> Unit,
    shape: Shape,
    color: Color,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
    pressedScale: Float = 0.95f,
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    hapticType: HapticFeedbackType? = HapticFeedbackType.TextHandleMove,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = 560f),
        label = "expressive_press_scale",
    )

    val clickModifier = if (onLongClick != null) {
        Modifier.combinedClickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = ripple(bounded = true),
            onClick = {
                if (hapticType != null) {
                    haptic.performHapticFeedback(hapticType)
                }
                onClick()
            },
            onLongClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onLongClick()
            },
        )
    } else {
        Modifier.clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = ripple(bounded = true),
            onClick = {
                if (hapticType != null) {
                    haptic.performHapticFeedback(hapticType)
                }
                onClick()
            },
        )
    }

    Surface(
        shape = shape,
        color = color,
        contentColor = contentColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
            clip = false
        },
    ) {
        Box(
            modifier = Modifier
                .clip(shape)
                .then(clickModifier),
            propagateMinConstraints = true,
        ) {
            content()
        }
    }
}

/**
 * Tactile MD3E circular-to-squircle icon button with spring press scale,
 * non-bouncy corner morph, bounded ripple, and crisp haptic feedback.
 */
@Composable
fun ExpressiveIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 40.dp,
    containerColor: Color = Color.Transparent,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    disabledContainerColor: Color = Color.Transparent,
    disabledContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
    pressedScale: Float = 0.88f,
    hapticEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 580f),
        label = "expressive_icon_scale",
    )
    val corner by animateDpAsState(
        targetValue = if (isPressed && enabled) (size * 0.30f).coerceAtLeast(8.dp) else (size / 2),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 560f,
        ),
        label = "expressive_icon_corner",
    )
    val bgColor by animateColorAsState(
        targetValue = if (enabled) containerColor else disabledContainerColor,
        animationSpec = spring(stiffness = 460f),
        label = "expressive_icon_bg",
    )
    val fgColor by animateColorAsState(
        targetValue = if (enabled) contentColor else disabledContentColor,
        animationSpec = spring(stiffness = 460f),
        label = "expressive_icon_fg",
    )

    val shape = RoundedCornerShape(corner.coerceAtLeast(0.dp))

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                clip = false
            }
            .clip(shape)
            .background(bgColor)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                onClick = {
                    if (hapticEnabled) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides fgColor) {
            content()
        }
    }
}

private val avatarBitmapCache = object : LruCache<String, Bitmap>(4 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int {
        return (value.allocationByteCount / 1024).coerceAtLeast(1)
    }
}

private fun decodeDownsampledAvatar(context: Context, uriString: String, maxSizePx: Int = 192): Bitmap? {
    avatarBitmapCache.get(uriString)?.takeIf { !it.isRecycled }?.let { return it }
    val uri = Uri.parse(uriString)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    var width = bounds.outWidth
    var height = bounds.outHeight
    while (width / 2 >= maxSizePx || height / 2 >= maxSizePx) {
        width /= 2
        height /= 2
        sampleSize *= 2
    }
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, opts)
    }
    if (decoded != null) {
        avatarBitmapCache.put(uriString, decoded)
    }
    return decoded
}

@Composable
fun MonetAvatar(
    label: String,
    seed: String,
    photoUri: String?,
    size: Dp = 46.dp,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    isServiceOrOtp: Boolean = false,
) {
    val context = LocalContext.current
    val (containerColor, contentColor) = MaterialTheme.colorScheme.avatarColorsFor(seed)
    var photoBitmap by remember(photoUri) {
        mutableStateOf<Bitmap?>(photoUri?.let { avatarBitmapCache.get(it)?.takeIf { bmp -> !bmp.isRecycled } })
    }

    LaunchedEffect(photoUri) {
        if (photoUri.isNullOrBlank()) {
            photoBitmap = null
        } else if (photoBitmap == null) {
            photoBitmap = withContext(Dispatchers.IO) {
                runCatching { decodeDownsampledAvatar(context, photoUri) }.getOrNull()
            }
        }
    }

    val avatarShape: Shape = CircleShape

    Box(
        modifier = modifier
            .size(size)
            .clip(avatarShape)
            .background(if (selected) MaterialTheme.colorScheme.primary else containerColor),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(size * 0.5f),
            )
        } else if (photoBitmap != null) {
            Image(
                bitmap = photoBitmap!!.asImageBitmap(),
                contentDescription = label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = label.take(1).ifBlank { "#" },
                color = contentColor,
                fontSize = (size.value * 0.38f).sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
fun MmsImageThumbnail(
    uri: Uri,
    loadBitmap: suspend (Uri, Int) -> Bitmap?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(uri) { mutableStateOf(true) }

    LaunchedEffect(uri) {
        isLoading = true
        bitmap = loadBitmap(uri, 720)
        isLoading = false
    }

    ExpressivePressSurface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        pressedScale = 0.97f,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 120.dp, max = 260.dp),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = stringResource(R.string.mms_image_label),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (isLoading) {
                LinearWavyProgressIndicator(
                    modifier = Modifier.fillMaxWidth(0.55f),
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Image,
                    contentDescription = stringResource(R.string.mms_image_label),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(36.dp),
                )
            }
        }
    }
}

@Composable
fun simColorFor(sim: SimInfo): Color {
    if (sim.iconTint != 0) {
        return Color(sim.iconTint)
    }
    val cs = MaterialTheme.colorScheme
    return when (sim.slotIndex) {
        0 -> cs.primary
        1 -> cs.tertiary
        else -> cs.secondary
    }
}

@Composable
fun SimSlotBadge(
    sim: SimInfo,
    modifier: Modifier = Modifier,
) {
    val accent = simColorFor(sim)
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = accent.copy(alpha = 0.16f),
        contentColor = accent,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.SimCard,
                contentDescription = stringResource(R.string.sim_slot_label, sim.slotIndex + 1),
                modifier = Modifier.size(11.dp),
            )
            Text(
                text = "${sim.slotIndex + 1}",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
fun FullscreenMmsImageDialog(
    uri: Uri,
    loadBitmap: suspend (Uri, Int) -> Bitmap?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(uri) { mutableStateOf(true) }
    var scale by remember(uri) { mutableFloatStateOf(1f) }
    var offset by remember(uri) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(uri) {
        isLoading = true
        bitmap = loadBitmap(uri, 2048)
        isLoading = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .pointerInput(uri) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 5f)
                        scale = nextScale
                        if (nextScale <= 1.01f) {
                            offset = Offset.Zero
                        } else {
                            val maxX = (size.width * (nextScale - 1f)) / 2f
                            val maxY = (size.height * (nextScale - 1f)) / 2f
                            offset = Offset(
                                x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                y = (offset.y + pan.y).coerceIn(-maxY, maxY),
                            )
                        }
                    }
                }
                .pointerInput(uri) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.5f
                                offset = Offset.Zero
                            }
                        },
                    )
                },
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = stringResource(R.string.mms_image_label),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        },
                )
            } else if (isLoading) {
                ContainedLoadingIndicator(
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(
                        WindowInsets.statusBars
                            .union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                    )
                    .padding(top = 16.dp, end = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = {
                        scope.launch {
                            val saved = saveImageUriToGallery(context, uri, bitmap)
                            Toast.makeText(
                                context,
                                context.getString(
                                    if (saved) R.string.image_saved_toast else R.string.image_save_failed_toast
                                ),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = stringResource(R.string.save_to_gallery),
                    )
                }
                FilledTonalIconButton(
                    onClick = {
                        scope.launch {
                            shareImageUri(context, uri, bitmap)
                        }
                    },
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = stringResource(R.string.share_image),
                    )
                }
                FilledTonalIconButton(
                    onClick = onDismiss,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.close),
                    )
                }
            }
        }
    }
}

private suspend fun saveImageUriToGallery(
    context: Context,
    sourceUri: Uri,
    fallbackBitmap: Bitmap?,
): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val resolver = context.contentResolver
        val fileName = "MMS_${System.currentTimeMillis()}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Messages")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val destUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext false
        try {
            resolver.openOutputStream(destUri)?.use { out ->
                val copied = resolver.openInputStream(sourceUri)?.use { inp ->
                    inp.copyTo(out)
                    true
                } ?: false
                if (!copied) {
                    if (fallbackBitmap != null && !fallbackBitmap.isRecycled) {
                        fallbackBitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    } else {
                        throw IllegalStateException("Unable to read image")
                    }
                }
            } ?: throw IllegalStateException("Unable to open output stream")
            val doneValues = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(destUri, doneValues, null, null)
            true
        } catch (t: Throwable) {
            runCatching { resolver.delete(destUri, null, null) }
            throw t
        }
    }.getOrDefault(false)
}

private suspend fun shareImageUri(
    context: Context,
    sourceUri: Uri,
    fallbackBitmap: Bitmap?,
) {
    val shareUri = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "mms_downloads").apply { mkdirs() }
            val outFile = File(dir, "share_${System.currentTimeMillis()}.jpg")
            outFile.outputStream().use { out ->
                val copied = context.contentResolver.openInputStream(sourceUri)?.use { inp ->
                    inp.copyTo(out)
                    true
                } ?: false
                if (!copied && fallbackBitmap != null && !fallbackBitmap.isRecycled) {
                    fallbackBitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                }
            }
            FileProvider.getUriForFile(context, MessagingRepository.MMS_FILE_PROVIDER_AUTHORITY, outFile)
        }.getOrNull()
    } ?: return

    runCatching {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, shareUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.share_image)))
    }
}

fun formatConversationTimestamp(context: Context, timeMillis: Long): String {
    if (timeMillis <= 0L) return ""
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timeMillis }

    return when {
        DateUtils.isToday(timeMillis) -> {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timeMillis))
        }
        isYesterday(now, target) -> {
            context.getString(R.string.yesterday)
        }
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) -> {
            SimpleDateFormat("M/d", Locale.getDefault()).format(Date(timeMillis))
        }
        else -> {
            SimpleDateFormat("yyyy/M/d", Locale.getDefault()).format(Date(timeMillis))
        }
    }
}

fun formatMessageTime(timeMillis: Long): String {
    if (timeMillis <= 0L) return ""
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timeMillis))
}

fun formatDayDivider(context: Context, timeMillis: Long): String {
    if (timeMillis <= 0L) return ""
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timeMillis }
    val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timeMillis))

    return when {
        DateUtils.isToday(timeMillis) -> "${context.getString(R.string.today)} $timeStr"
        isYesterday(now, target) -> "${context.getString(R.string.yesterday)} $timeStr"
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) -> {
            val locale = Locale.getDefault()
            val pattern = DateFormat.getBestDateTimePattern(locale, "MMMdHHmm")
            SimpleDateFormat(pattern, locale).format(Date(timeMillis))
        }
        else -> {
            SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(timeMillis))
        }
    }
}

private fun isYesterday(now: Calendar, target: Calendar): Boolean {
    val yesterday = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    return yesterday.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
        yesterday.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)
}

private enum class AviumPtrPhase {
    IDLE,
    PULLING,
    READY,
    REFRESHING,
    DONE,
}

/**
 * Custom MD3E elastic pull-to-refresh container with rubber-band resistance,
 * content displacement, threshold haptic detent, official ContainedLoadingIndicator
 * morphing, and brief completion confirmation before spring-back.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AviumPullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val motionScheme = MaterialTheme.motionScheme

    val triggerPx = with(density) { 74.dp.toPx() }
    val maxPullPx = with(density) { 124.dp.toPx() }
    val restingPx = with(density) { 64.dp.toPx() }

    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnRefresh by rememberUpdatedState(onRefresh)
    val latestIsRefreshing by rememberUpdatedState(isRefreshing)

    val offsetAnim = remember { Animatable(0f) }
    var rawPullPx by remember { mutableFloatStateOf(0f) }
    var phase by remember { mutableStateOf(AviumPtrPhase.IDLE) }

    fun rubberBand(raw: Float): Float {
        if (raw <= 0f) return 0f
        return (maxPullPx * (1.0 - exp((-raw / (maxPullPx * 1.35f)).toDouble()))).toFloat()
    }

    LaunchedEffect(phase) {
        when (phase) {
            AviumPtrPhase.REFRESHING -> {
                val startedAt = SystemClock.uptimeMillis()
                val minVisualMs = 460L
                // Give ViewModel a short grace window to flip isRefreshing -> true, then wait for completion.
                delay(140L)
                if (latestIsRefreshing) {
                    withTimeoutOrNull(3500L) {
                        snapshotFlow { latestIsRefreshing }.first { !it }
                    }
                }
                val remaining = (minVisualMs - (SystemClock.uptimeMillis() - startedAt)).coerceAtLeast(0L)
                if (remaining > 0L) delay(remaining)
                phase = AviumPtrPhase.DONE
            }
            AviumPtrPhase.DONE -> {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                delay(420L)
                rawPullPx = 0f
                offsetAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = motionScheme.defaultSpatialSpec(),
                )
                phase = AviumPtrPhase.IDLE
            }
            else -> Unit
        }
    }

    val nestedScrollConnection = remember(triggerPx, maxPullPx, restingPx, motionScheme) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!latestEnabled || source != NestedScrollSource.UserInput) return Offset.Zero
                if ((phase == AviumPtrPhase.PULLING || phase == AviumPtrPhase.READY) && available.y < 0f && rawPullPx > 0f) {
                    val prevVisual = offsetAnim.value
                    rawPullPx = (rawPullPx + available.y).coerceAtLeast(0f)
                    val newVisual = rubberBand(rawPullPx)
                    scope.launch { offsetAnim.snapTo(newVisual) }
                    if (newVisual <= 0.5f) {
                        phase = AviumPtrPhase.IDLE
                    } else if (newVisual < triggerPx && phase == AviumPtrPhase.READY) {
                        phase = AviumPtrPhase.PULLING
                    }
                    return Offset(0f, (newVisual - prevVisual).coerceAtLeast(available.y))
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (!latestEnabled || source != NestedScrollSource.UserInput) return Offset.Zero
                if (phase == AviumPtrPhase.REFRESHING || phase == AviumPtrPhase.DONE) return Offset.Zero
                if (available.y > 0f) {
                    rawPullPx = (rawPullPx + available.y).coerceAtMost(maxPullPx * 5f)
                    val newVisual = rubberBand(rawPullPx)
                    scope.launch { offsetAnim.snapTo(newVisual) }
                    if (newVisual >= triggerPx) {
                        if (phase != AviumPtrPhase.READY) {
                            phase = AviumPtrPhase.READY
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    } else if (newVisual > 1f) {
                        phase = AviumPtrPhase.PULLING
                    }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!latestEnabled) return Velocity.Zero
                return when (phase) {
                    AviumPtrPhase.READY -> {
                        phase = AviumPtrPhase.REFRESHING
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        latestOnRefresh()
                        scope.launch {
                            offsetAnim.animateTo(
                                targetValue = restingPx,
                                animationSpec = motionScheme.fastSpatialSpec(),
                            )
                        }
                        Velocity(0f, available.y)
                    }
                    AviumPtrPhase.PULLING -> {
                        rawPullPx = 0f
                        phase = AviumPtrPhase.IDLE
                        scope.launch {
                            offsetAnim.animateTo(
                                targetValue = 0f,
                                animationSpec = motionScheme.defaultSpatialSpec(),
                            )
                        }
                        Velocity(0f, available.y)
                    }
                    else -> Velocity.Zero
                }
            }
        }
    }

    val currentOffset = offsetAnim.value
    val pullProgress = (currentOffset / triggerPx).coerceIn(0f, 1f)
    val pillScale by animateFloatAsState(
        targetValue = when (phase) {
            AviumPtrPhase.READY -> 1.06f
            AviumPtrPhase.DONE -> 1.03f
            else -> 1f
        },
        animationSpec = motionScheme.fastSpatialSpec(),
        label = "avium_ptr_pill_scale",
    )
    val pillBg by animateColorAsState(
        targetValue = when (phase) {
            AviumPtrPhase.READY -> MaterialTheme.colorScheme.primaryContainer
            AviumPtrPhase.REFRESHING -> MaterialTheme.colorScheme.secondaryContainer
            AviumPtrPhase.DONE -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHighest
        },
        animationSpec = motionScheme.fastEffectsSpec(),
        label = "avium_ptr_pill_bg",
    )
    val pillFg by animateColorAsState(
        targetValue = when (phase) {
            AviumPtrPhase.READY -> MaterialTheme.colorScheme.onPrimaryContainer
            AviumPtrPhase.REFRESHING -> MaterialTheme.colorScheme.onSecondaryContainer
            AviumPtrPhase.DONE -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = motionScheme.fastEffectsSpec(),
        label = "avium_ptr_pill_fg",
    )

    Box(
        modifier = modifier
            .clipToBounds()
            .nestedScroll(nestedScrollConnection),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = currentOffset
                },
            content = content,
        )

        if (currentOffset > 2f || phase == AviumPtrPhase.REFRESHING || phase == AviumPtrPhase.DONE) {
            val revealAlpha = (currentOffset / (triggerPx * 0.42f)).coerceIn(0f, 1f)
            val revealScale = (0.72f + 0.28f * revealAlpha) * pillScale
            Surface(
                shape = CircleShape,
                color = pillBg,
                contentColor = pillFg,
                tonalElevation = 3.dp,
                shadowElevation = 2.dp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer {
                        val centerY = (currentOffset - size.height) * 0.5f
                        translationY = centerY.coerceAtLeast(with(density) { 6.dp.toPx() })
                        alpha = revealAlpha
                        scaleX = revealScale
                        scaleY = revealScale
                    },
            ) {
                Row(
                    modifier = Modifier.padding(start = 6.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when (phase) {
                        AviumPtrPhase.REFRESHING -> {
                            ContainedLoadingIndicator(
                                modifier = Modifier.size(28.dp),
                                containerColor = pillFg.copy(alpha = 0.14f),
                                indicatorColor = pillFg,
                            )
                        }
                        AviumPtrPhase.DONE -> {
                            Box(
                                modifier = Modifier.size(28.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = pillFg,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        else -> {
                            ContainedLoadingIndicator(
                                progress = { pullProgress },
                                modifier = Modifier.size(28.dp),
                                containerColor = pillFg.copy(alpha = 0.12f),
                                indicatorColor = pillFg,
                            )
                        }
                    }

                    AnimatedContent(
                        targetState = phase,
                        transitionSpec = {
                            (fadeIn() + scaleIn(initialScale = 0.94f)) togetherWith
                                (fadeOut() + scaleOut(targetScale = 0.94f))
                        },
                        label = "avium_ptr_label",
                    ) { curPhase ->
                        val labelRes = when (curPhase) {
                            AviumPtrPhase.READY -> org.avium.messaging.R.string.avium_ptr_release
                            AviumPtrPhase.REFRESHING -> org.avium.messaging.R.string.avium_ptr_refreshing
                            AviumPtrPhase.DONE -> org.avium.messaging.R.string.avium_ptr_done
                            else -> org.avium.messaging.R.string.avium_ptr_pull
                        }
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (curPhase == AviumPtrPhase.READY || curPhase == AviumPtrPhase.DONE) {
                                    FontWeight.SemiBold
                                } else {
                                    FontWeight.Medium
                                },
                            ),
                            color = pillFg,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}
