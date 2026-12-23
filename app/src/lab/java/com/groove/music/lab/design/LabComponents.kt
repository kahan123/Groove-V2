package com.groove.music.lab.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.Track
import com.groove.music.ui.design.PorcelainCover
import com.groove.music.ui.design.isGrooveCover
import kotlin.math.abs
import kotlin.math.roundToInt

// ------------------------------------------------------------------ format helpers
fun formatTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L)
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun relativeTime(ts: Long): String {
    val sec = ((System.currentTimeMillis() - ts) / 1000L).coerceAtLeast(1L)
    return when {
        sec < 60 -> "now"
        sec < 3600 -> "${sec / 60}m"
        sec < 86_400 -> "${sec / 3600}h"
        sec < 604_800 -> "${sec / 86_400}d"
        else -> "${sec / 604_800}w"
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "0 MB"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
    bytes < 1024L * 1024L * 1024L -> "%.1f MB".format(bytes / (1024f * 1024f))
    else -> "%.2f GB".format(bytes / (1024f * 1024f * 1024f))
}

private val SeedTones = listOf(
    Color(0xFF1F2329), Color(0xFF2A1E22), Color(0xFF1B2623),
    Color(0xFF2B221B), Color(0xFF221E2D), Color(0xFF1E252B),
)

// ------------------------------------------------------------------ artwork & avatars
@Composable
fun LabArt(
    url: String?,
    seed: String,
    modifier: Modifier = Modifier,
    shape: Shape = LabRadii.Thumb,
    fallbackIcon: ImageVector = Icons.Rounded.MusicNote,
) {
    val p = lab
    val tone = remember(seed) { SeedTones[abs(seed.hashCode()) % SeedTones.size] }
    Box(modifier.clip(shape).background(if (p.isDark) tone else p.surface1), contentAlignment = Alignment.Center) {
        Icon(fallbackIcon, contentDescription = null, tint = if (p.isDark) Color.White.copy(alpha = 0.22f) else p.inkMuted, modifier = Modifier.fillMaxSize(0.36f))
        if (!url.isNullOrBlank()) {
            if (isGrooveCover(url)) {
                PorcelainCover(url, Modifier.fillMaxSize())
            } else {
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
fun LabPlaylistCover(playlist: Playlist, modifier: Modifier = Modifier, shape: Shape = LabRadii.Art) {
    val art = playlist.artworkUrl
    val thumbs = remember(playlist.tracks) { playlist.tracks.mapNotNull { it.artworkUrl }.distinct().take(4) }
    when {
        !art.isNullOrBlank() && isGrooveCover(art) -> Box(modifier.clip(shape)) { PorcelainCover(art, Modifier.fillMaxSize()) }
        !art.isNullOrBlank() -> LabArt(art, playlist.id, modifier, shape)
        thumbs.size >= 4 -> Column(modifier.clip(shape)) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                LabArt(thumbs[0], thumbs[0], Modifier.weight(1f).fillMaxHeight(), RectangleShape)
                LabArt(thumbs[1], thumbs[1], Modifier.weight(1f).fillMaxHeight(), RectangleShape)
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                LabArt(thumbs[2], thumbs[2], Modifier.weight(1f).fillMaxHeight(), RectangleShape)
                LabArt(thumbs[3], thumbs[3], Modifier.weight(1f).fillMaxHeight(), RectangleShape)
            }
        }
        thumbs.isNotEmpty() -> LabArt(thumbs.first(), playlist.id, modifier, shape)
        else -> LabArt(null, playlist.name.ifBlank { playlist.id }, modifier, shape)
    }
}

@Composable
fun LabAvatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    online: Boolean = false,
) {
    val p = lab
    val letter = name.trim().removePrefix("@").firstOrNull()?.uppercaseChar()?.toString() ?: "G"
    val tone = remember(name) { SeedTones[abs(name.hashCode()) % SeedTones.size] }
    Box(modifier.size(size)) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(if (p.isDark) tone else p.surface2),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                letter,
                style = LabType.Label.copy(fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Bold),
                color = p.ink,
            )
        }
        if (online) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size((size * 0.27f).coerceIn(8.dp, 12.dp))
                    .clip(CircleShape)
                    .background(p.canvas)
                    .padding(1.5.dp)
                    .clip(CircleShape)
                    .background(p.live),
            )
        }
    }
}

// ------------------------------------------------------------------ buttons & controls
enum class LabBtnKind { Primary, Chalk, Subtle, Ghost, Danger }

@Composable
fun LabButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: LabBtnKind = LabBtnKind.Primary,
    icon: ImageVector? = null,
    height: Dp = 46.dp,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val p = lab
    val bg = when (kind) {
        LabBtnKind.Primary -> p.accent
        LabBtnKind.Chalk -> p.chalk
        LabBtnKind.Subtle -> p.surface2
        LabBtnKind.Ghost -> Color.Transparent
        LabBtnKind.Danger -> p.danger.copy(alpha = 0.14f)
    }
    val fg = when (kind) {
        LabBtnKind.Primary -> Color.White
        LabBtnKind.Chalk -> p.onChalk
        LabBtnKind.Subtle -> p.ink
        LabBtnKind.Ghost -> p.inkSub
        LabBtnKind.Danger -> p.danger
    }
    val finalBg = if (enabled) bg else when (kind) {
        LabBtnKind.Primary, LabBtnKind.Chalk -> p.surface2
        LabBtnKind.Ghost -> Color.Transparent
        else -> p.surface1
    }
    val finalFg = if (enabled) fg else p.inkMuted
    val shape = LabRadii.Pill
    Row(
        modifier
            .height(height)
            .clip(shape)
            .background(finalBg)
            .labPress(enabled = enabled && !loading, scaleTo = 0.975f, haptic = true, label = text, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(strokeWidth = 2.dp, color = finalFg, modifier = Modifier.size(16.dp))
        } else {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = finalFg, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
            }
            Text(text, style = LabType.Label.copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold), color = finalFg, maxLines = 1)
        }
    }
}

@Composable
fun LabIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 22.dp,
    tint: Color? = null,
    filled: Boolean = false,
    haptic: Boolean = false,
) {
    val p = lab
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .then(if (filled) Modifier.background(p.surface2) else Modifier)
            .labRowPress(haptic = haptic, label = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = tint ?: p.ink, modifier = Modifier.size(iconSize))
    }
}

@Composable
fun LabChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val p = lab
    val bg by animateColorAsState(if (selected) p.ink else p.surface2, tween(160), label = "chipBg")
    val fg by animateColorAsState(if (selected) p.canvas else p.ink, tween(160), label = "chipFg")
    Row(
        modifier
            .height(34.dp)
            .clip(LabRadii.Pill)
            .background(bg)
            .labPress(scaleTo = 0.96f, haptic = true, label = text, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(text, style = LabType.Label.copy(fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium), color = fg, maxLines = 1)
    }
}

@Composable
fun LabSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    subtle: Boolean = false,
) {
    val p = lab
    val safeIndex = selectedIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0))
    val pos = remember { Animatable(safeIndex.toFloat()) }
    LaunchedEffect(safeIndex) { pos.animateTo(safeIndex.toFloat(), tween(190, easing = LabMotion.NavEase)) }
    var widthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(LabRadii.Control)
            .background(if (subtle) Color.White.copy(alpha = 0.12f) else p.surface1)
            .padding(2.dp)
            .onSizeChanged { widthPx = it.width },
    ) {
        if (widthPx > 0 && options.isNotEmpty()) {
            val seg = widthPx / options.size.toFloat()
            Box(
                Modifier
                    .offset { IntOffset((pos.value * seg).roundToInt(), 0) }
                    .width(with(density) { seg.toDp() })
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (subtle) Color.White.copy(alpha = 0.22f) else p.surface3),
            )
        }
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { idx, label ->
                val active = idx == safeIndex
                val fg by animateColorAsState(
                    if (subtle) (if (active) Color.White else Color.White.copy(0.68f))
                    else (if (active) p.ink else p.inkSub),
                    tween(140),
                    label = "segFg",
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            if (idx != safeIndex) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(idx)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = LabType.Label.copy(fontSize = 13.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun LabField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    singleLine: Boolean = true,
    clearable: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailing: (@Composable () -> Unit)? = null,
) {
    val p = lab
    Row(
        modifier
            .height(if (singleLine) 48.dp else Dp.Unspecified)
            .clip(RoundedCornerShape(12.dp))
            .background(p.surface2)
            .padding(horizontal = 15.dp, vertical = if (singleLine) 0.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, contentDescription = null, tint = p.inkMuted, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(9.dp))
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(placeholder, style = LabType.Body, color = p.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                textStyle = LabType.Body.copy(color = p.ink),
                cursorBrush = SolidColor(p.accent),
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (clearable && value.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            LabIconButton(GrooveGlyphs.Close, "Clear", { onValueChange("") }, size = 26.dp, iconSize = 15.dp, tint = p.inkSub)
        }
        trailing?.invoke()
    }
}

/**
 * Sleek custom music scrubber — replaces the chunky default Material3 Slider on the Player.
 */
@Composable
fun LabScrubber(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = Color.White,
    trackColor: Color = Color.White.copy(alpha = 0.22f),
) {
    var dragging by remember { mutableStateOf(false) }
    var widthPx by remember { mutableIntStateOf(1) }
    val clamped = value.coerceIn(0f, 1f)
    Box(
        modifier
            .fillMaxWidth()
            .height(28.dp)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val f = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                    onValueChange(f)
                    onValueChangeFinished()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        onValueChange((offset.x / widthPx.toFloat()).coerceIn(0f, 1f))
                    },
                    onDragEnd = {
                        dragging = false
                        onValueChangeFinished()
                    },
                    onDragCancel = {
                        dragging = false
                        onValueChangeFinished()
                    },
                ) { change, _ ->
                    change.consume()
                    onValueChange((change.position.x / widthPx.toFloat()).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
            val cy = size.height / 2f
            val h = if (dragging) 7.dp.toPx() else 3.5.dp.toPx()
            val w = size.width
            drawLine(trackColor, Offset(0f, cy), Offset(w, cy), strokeWidth = h, cap = StrokeCap.Round)
            val fillX = (w * clamped).coerceIn(0f, w)
            if (fillX > 0f) {
                drawLine(activeColor, Offset(0f, cy), Offset(fillX, cy), strokeWidth = h, cap = StrokeCap.Round)
            }
        }
    }
}

/**
 * Clean inset grouped container (iOS Settings / Apple Music style) — borderless, subtle dividers.
 */
@Composable
fun LabGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = lab
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (!title.isNullOrBlank()) {
            Text(
                title,
                style = LabType.Group,
                color = p.inkSub,
                modifier = Modifier.padding(start = 12.dp, bottom = 7.dp),
            )
        }
        Column(
            Modifier.fillMaxWidth().clip(LabRadii.Panel).background(p.surface1),
            content = content,
        )
        if (!footer.isNullOrBlank()) {
            Text(
                footer,
                style = LabType.Meta.copy(fontSize = 12.sp),
                color = p.inkMuted,
                modifier = Modifier.padding(start = 12.dp, top = 7.dp, end = 12.dp),
            )
        }
    }
}

// ------------------------------------------------------------------ headers, rows, dividers
@Composable
fun LabHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val p = lab
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(54.dp)
            .padding(start = if (onBack != null) 6.dp else 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            LabIconButton(GrooveGlyphs.TonearmBack, "Back", onBack, size = 40.dp, iconSize = 22.dp, tint = p.ink, haptic = true)
        }
        Column(Modifier.weight(1f).padding(start = if (onBack != null) 4.dp else 0.dp)) {
            Text(title, style = LabType.TitleS.copy(fontSize = 18.sp), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = LabType.Meta.copy(fontSize = 12.sp), color = p.inkSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing()
    }
}

@Composable
fun LabSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    meta: String? = null,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val p = lab
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = LabType.Section, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!meta.isNullOrBlank()) {
                Text(meta, style = LabType.Meta, color = p.inkSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (action != null && onAction != null) {
            Text(
                action,
                style = LabType.Label.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                color = p.accent,
                modifier = Modifier
                    .clip(LabRadii.Control)
                    .labRowPress(label = action, onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
fun LabEqBars(playing: Boolean, color: Color = lab.accent, modifier: Modifier = Modifier.size(16.dp)) {
    val inf = rememberInfiniteTransition(label = "eq")
    val a by inf.animateFloat(0.25f, 1f, infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse), label = "a")
    val b by inf.animateFloat(0.9f, 0.25f, infiniteRepeatable(tween(520, easing = LinearEasing), RepeatMode.Reverse), label = "b")
    val c by inf.animateFloat(0.4f, 0.95f, infiniteRepeatable(tween(370, easing = LinearEasing), RepeatMode.Reverse), label = "c")
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val bw = w / 5f
        val vals = if (playing) floatArrayOf(a, b, c) else floatArrayOf(0.32f, 0.32f, 0.32f)
        vals.forEachIndexed { idx, v ->
            val bh = h * v
            drawRoundRect(
                color = color,
                topLeft = Offset(idx * bw * 2f, h - bh),
                size = Size(bw, bh),
                cornerRadius = CornerRadius(bw / 2f, bw / 2f),
            )
        }
    }
}

@Composable
fun LabTrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    index: Int? = null,
    showDivider: Boolean = true,
    onLike: (() -> Unit)? = null,
    onMore: (() -> Unit)? = null,
) {
    val p = lab
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(62.dp)
                .labRowPress(label = track.title, onClick = onClick)
                .padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (index != null) {
                Box(Modifier.width(26.dp), contentAlignment = Alignment.CenterStart) {
                    if (isCurrent) LabEqBars(isPlaying, p.accent, Modifier.size(13.dp))
                    else Text("${index + 1}", style = LabType.Time, color = p.inkMuted)
                }
            }
            Box(Modifier.size(48.dp)) {
                LabArt(track.artworkUrl, track.id, Modifier.fillMaxSize(), LabRadii.Thumb)
                if (isCurrent && index == null) {
                    Box(Modifier.fillMaxSize().clip(LabRadii.Thumb).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                        LabEqBars(isPlaying, Color.White, Modifier.size(15.dp))
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    style = LabType.Row,
                    color = if (isCurrent) p.accent else p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    track.artist + if (track.isDownloaded) " · Downloaded" else "",
                    style = LabType.Meta,
                    color = p.inkSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (track.durationMs > 0L && onLike == null) {
                Text(formatTime(track.durationMs), style = LabType.Time, color = p.inkMuted, modifier = Modifier.padding(end = 6.dp))
            }
            if (onLike != null) {
                LabIconButton(
                    icon = if (track.isLiked) GrooveGlyphs.HeartActive else GrooveGlyphs.HeartIdle,
                    label = if (track.isLiked) "Unlike" else "Like",
                    onClick = onLike,
                    size = 36.dp,
                    iconSize = 18.dp,
                    tint = if (track.isLiked) p.accent else p.inkMuted,
                    haptic = true,
                )
            }
            if (onMore != null) {
                LabIconButton(GrooveGlyphs.More, "More", onMore, size = 36.dp, iconSize = 20.dp, tint = p.inkMuted)
            }
        }
        if (showDivider) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = p.divider,
                modifier = Modifier.padding(start = if (index != null) 102.dp else 76.dp, end = 16.dp),
            )
        }
    }
}

@Composable
fun LabSkeleton(modifier: Modifier, shape: Shape = LabRadii.Art) {
    val p = lab
    val inf = rememberInfiniteTransition(label = "shimmer")
    val x by inf.animateFloat(-1f, 2f, infiniteRepeatable(tween(1150, easing = LinearEasing)), label = "sx")
    val base = if (p.isDark) Color(0xFF151518) else Color(0xFFEBEBEF)
    val hi = if (p.isDark) Color(0xFF232328) else Color(0xFFF6F6F9)
    Box(
        modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(base, hi, base),
                    start = Offset(x * 320f, 0f),
                    end = Offset((x + 0.7f) * 320f, 80f),
                ),
            ),
    )
}

@Composable
fun LabEmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val p = lab
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GrooveEmptyTonearm(Modifier.size(78.dp))
        Spacer(Modifier.height(14.dp))
        Text(title, style = LabType.Section, color = p.ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, style = LabType.Body, color = p.inkSub, textAlign = TextAlign.Center)
        if (action != null && onAction != null) {
            Spacer(Modifier.height(18.dp))
            LabButton(action, onAction, kind = LabBtnKind.Primary, height = 42.dp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabSheet(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = lab
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        shape = LabRadii.Sheet,
        containerColor = p.surface1,
        contentColor = p.ink,
        scrimColor = p.scrim,
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(width = 36.dp, height = 4.dp).clip(LabRadii.Pill).background(p.borderStrong))
        },
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp), content = content)
    }
}

@Composable
fun LabListRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
    tint: Color? = null,
    showDivider: Boolean = false,
) {
    val p = lab
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(if (subtitle != null) 58.dp else 50.dp)
                .labRowPress(label = title, onClick = onClick)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = tint ?: p.accent, modifier = Modifier.size(21.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = LabType.Row, color = tint ?: p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = LabType.Meta.copy(fontSize = 12.5.sp), color = p.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            trailing?.invoke()
        }
        if (showDivider) {
            HorizontalDivider(thickness = 0.5.dp, color = p.divider, modifier = Modifier.padding(start = 51.dp))
        }
    }
}
