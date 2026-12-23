package com.groove.music.lab.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.groove.music.domain.model.Playlist
import kotlin.math.PI
import kotlin.math.sin

/**
 * Clean refined artwork frame — no fake cardboard props or noisy textures.
 */
@Composable
fun GrooveSleeveCard(
    artworkUrl: String?,
    seed: String,
    modifier: Modifier = Modifier,
    size: Dp = 116.dp,
    peekDisc: Boolean = false,
    spinning: Boolean = false,
) {
    Box(
        modifier
            .size(size)
            .shadow(18.dp, RoundedCornerShape(10.dp), ambientColor = Color.Black.copy(0.6f), spotColor = Color.Black.copy(0.6f))
            .clip(RoundedCornerShape(10.dp)),
    ) {
        LabArt(artworkUrl, seed, Modifier.fillMaxSize(), RoundedCornerShape(10.dp))
    }
}

/**
 * Clean playlist artwork tile (single square or crisp 2x2 mosaic, zero fake stacked borders).
 */
@Composable
fun GrooveCrateCover(playlist: Playlist, modifier: Modifier = Modifier) {
    val thumbs = remember(playlist.tracks) { playlist.tracks.mapNotNull { it.artworkUrl }.distinct().take(4) }
    val art = playlist.artworkUrl
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp)),
    ) {
        when {
            !art.isNullOrBlank() -> LabArt(art, playlist.id, Modifier.fillMaxSize(), RectangleShape)
            thumbs.size >= 4 -> Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    LabArt(thumbs[0], thumbs[0], Modifier.weight(1f).fillMaxHeight(), RectangleShape)
                    LabArt(thumbs[1], thumbs[1], Modifier.weight(1f).fillMaxHeight(), RectangleShape)
                }
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    LabArt(thumbs[2], thumbs[2], Modifier.weight(1f).fillMaxHeight(), RectangleShape)
                    LabArt(thumbs[3], thumbs[3], Modifier.weight(1f).fillMaxHeight(), RectangleShape)
                }
            }
            thumbs.isNotEmpty() -> LabArt(thumbs.first(), playlist.id, Modifier.fillMaxSize(), RectangleShape)
            else -> LabArt(null, playlist.name.ifBlank { playlist.id }, Modifier.fillMaxSize(), RectangleShape)
        }
    }
}

/**
 * Ultra-sleek precision hairline scrub bar — expands smoothly on drag with a quiet floating time pill.
 */
@Composable
fun GrooveWaveScrubber(
    trackId: String,
    value: Float,
    durationMs: Long,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = lab
    var dragging by remember { mutableStateOf(false) }
    var widthPx by remember { mutableIntStateOf(1) }
    val clamped = value.coerceIn(0f, 1f)
    val density = LocalDensity.current

    Column(modifier.fillMaxWidth()) {
        if (dragging && durationMs > 0L) {
            val pillX = with(density) {
                ((clamped * widthPx).toInt() - 26.dp.roundToPx())
                    .coerceIn(0, (widthPx - 52.dp.roundToPx()).coerceAtLeast(0))
            }
            Box(Modifier.fillMaxWidth().height(26.dp)) {
                Box(
                    Modifier
                        .offset { IntOffset(pillX, 0) }
                        .clip(RoundedCornerShape(6.dp))
                        .background(p.chalk)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(formatTime((clamped * durationMs).toLong()), style = LabType.Time.copy(fontSize = 11.sp), color = p.onChalk)
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
                .pointerInput(trackId) {
                    detectTapGestures { offset ->
                        val f = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        onValueChange(f)
                        onValueChangeFinished()
                    }
                }
                .pointerInput(trackId) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            onValueChange((offset.x / widthPx.toFloat()).coerceIn(0f, 1f))
                        },
                        onDragEnd = { dragging = false; onValueChangeFinished() },
                        onDragCancel = { dragging = false; onValueChangeFinished() },
                    ) { change, _ ->
                        change.consume()
                        onValueChange((change.position.x / widthPx.toFloat()).coerceIn(0f, 1f))
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            val barH by animateDpAsState(if (dragging) 7.dp else 3.5.dp, tween(140), label = "scrubH")
            Canvas(Modifier.fillMaxWidth().height(12.dp)) {
                val cy = size.height / 2f
                val h = barH.toPx()
                val w = size.width
                drawLine(p.ink.copy(alpha = 0.18f), Offset(0f, cy), Offset(w, cy), strokeWidth = h, cap = StrokeCap.Round)
                val fillX = (w * clamped).coerceIn(0f, w)
                if (fillX > 0f) {
                    drawLine(p.ink, Offset(0f, cy), Offset(fillX, cy), strokeWidth = h, cap = StrokeCap.Round)
                }
            }
        }
    }
}

/**
 * Refined minimalist toggle switch (calm pill track, soft porcelain thumb).
 */
@Composable
fun GrooveRocker(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = lab
    val haptics = LocalHapticFeedback.current
    val knobX by animateDpAsState(if (checked) 22.dp else 3.dp, tween(170, easing = LabMotion.SilkEase), label = "swX")
    val trackBg by animateColorAsState(if (checked) p.live else p.surface3, tween(170), label = "swBg")

    Box(
        modifier
            .size(width = 48.dp, height = 28.dp)
            .clip(CircleShape)
            .background(trackBg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset(x = knobX)
                .size(22.dp)
                .shadow(3.dp, CircleShape, ambientColor = Color.Black.copy(0.4f), spotColor = Color.Black.copy(0.4f))
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

/**
 * Clean precision linear slider — pure alabaster active track & porcelain thumb.
 */
@Composable
fun GrooveFader(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = lab
    val clamped = value.coerceIn(0f, 1f)
    var widthPx by remember { mutableIntStateOf(1) }

    Box(
        modifier
            .fillMaxWidth()
            .height(30.dp)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectTapGestures { o -> onValueChange((o.x / widthPx.toFloat()).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    onValueChange((change.position.x / widthPx.toFloat()).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxWidth().height(24.dp)) {
            val cy = size.height / 2f
            val pad = 9.dp.toPx()
            val w = size.width - pad * 2f
            val x = pad + w * clamped
            drawLine(p.ink.copy(alpha = 0.16f), Offset(pad, cy), Offset(size.width - pad, cy), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            drawLine(p.chalk, Offset(pad, cy), Offset(x, cy), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(Color.Black.copy(0.28f), radius = 9.5.dp.toPx(), center = Offset(x, cy + 1.dp.toPx()))
            drawCircle(Color.White, radius = 9.dp.toPx(), center = Offset(x, cy))
        }
    }
}

/**
 * Calm alabaster frequency-response curve for Sound Deck.
 */
@Composable
fun GrooveEqCurve(
    bassFraction: Float,
    stereoWidth: Float,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val p = lab
    val b by animateFloatAsState(if (enabled) bassFraction.coerceIn(0f, 1f) else 0f, tween(280), label = "eqB")
    val w by animateFloatAsState(if (enabled) (stereoWidth / 2f).coerceIn(0f, 1f) else 0.5f, tween(280), label = "eqW")
    Canvas(modifier.fillMaxWidth().height(84.dp)) {
        val cw = size.width
        val ch = size.height
        val midY = ch * 0.56f
        listOf(0.24f, 0.56f, 0.86f).forEach { f ->
            drawLine(p.divider, Offset(0f, ch * f), Offset(cw, ch * f), strokeWidth = 0.8f)
        }
        val path = Path()
        val fill = Path()
        val steps = 40
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val x = cw * t
            val lowShelf = (1f - (t * 2.2f).coerceIn(0f, 1f)) * b * 0.34f
            val midDip = -sin(t * PI).toFloat() * 0.08f * b
            val airLift = ((t - 0.55f).coerceAtLeast(0f) / 0.45f) * (w - 0.35f) * 0.28f
            val y = (midY - (lowShelf + midDip + airLift) * ch).coerceIn(8.dp.toPx(), ch - 8.dp.toPx())
            if (i == 0) {
                path.moveTo(x, y)
                fill.moveTo(x, ch)
                fill.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fill.lineTo(x, y)
            }
        }
        fill.lineTo(cw, ch)
        fill.close()
        val strokeColor = if (enabled) p.chalk else p.inkMuted
        drawPath(fill, Brush.verticalGradient(listOf(strokeColor.copy(alpha = 0.14f), Color.Transparent)))
        drawPath(path, strokeColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}

/**
 * Pure solid alabaster play/pause circle — timeless, serene, zero rainbow gradients.
 */
@Composable
fun GrooveDiscButton(
    isPlaying: Boolean,
    isBuffering: Boolean,
    onClick: () -> Unit,
    size: Dp = 68.dp,
    modifier: Modifier = Modifier,
) {
    val p = lab
    Box(
        modifier
            .size(size)
            .shadow(14.dp, CircleShape, ambientColor = Color.Black.copy(0.45f), spotColor = Color.Black.copy(0.45f))
            .clip(CircleShape)
            .background(p.chalk)
            .labPress(scaleTo = 0.92f, haptic = true, label = if (isPlaying) "Pause" else "Play", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (isBuffering) {
            CircularProgressIndicator(strokeWidth = 2.4.dp, color = p.onChalk, modifier = Modifier.size(size * 0.36f))
        } else {
            Icon(
                if (isPlaying) GrooveGlyphs.Pause else GrooveGlyphs.Play,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = p.onChalk,
                modifier = Modifier.size(size * 0.38f),
            )
        }
    }
}

@Composable
fun GrooveStatsBars(values: List<Float>, modifier: Modifier = Modifier) {
    val p = lab
    val maxVal = (values.maxOrNull() ?: 1f).coerceAtLeast(1f)
    Canvas(modifier.fillMaxWidth().height(92.dp)) {
        if (values.isEmpty()) return@Canvas
        val slot = size.width / values.size
        val bw = (slot * 0.50f).coerceAtMost(20.dp.toPx())
        values.forEachIndexed { i, v ->
            val h = ((v / maxVal).coerceIn(0.08f, 1f)) * (size.height - 6.dp.toPx())
            val x = i * slot + (slot - bw) / 2f
            drawRoundRect(
                color = p.chalk.copy(alpha = 0.25f + 0.65f * (v / maxVal)),
                topLeft = Offset(x, size.height - h),
                size = Size(bw, h),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            )
        }
    }
}

@Composable
fun GrooveEmptyTonearm(modifier: Modifier = Modifier.size(48.dp)) {
    val p = lab
    Canvas(modifier) {
        val c = center
        val r = size.minDimension * 0.42f
        drawCircle(p.inkMuted.copy(0.28f), r, c, style = Stroke(1.3.dp.toPx()))
        drawCircle(p.inkMuted.copy(0.20f), r * 0.45f, c, style = Stroke(1.1.dp.toPx()))
        drawCircle(p.inkMuted.copy(0.35f), r * 0.14f, c)
    }
}
