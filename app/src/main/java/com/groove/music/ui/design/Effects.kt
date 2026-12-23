package com.groove.music.ui.design

import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

// ======================================================================= morphing play/pause

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

/**
 * The play triangle splits into two halves that reshape into the pause bars (and back), with a
 * small twist and a bronze "echo" ring on every press. Used by every play control.
 */
@Composable
fun MorphPlayPause(
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 76.dp,
    kind: Clay = Clay.Bronze,
    iconScale: Float = 0.42f,
    contentDescription: String = if (isPlaying) "Pause" else "Play",
) {
    val reduced = rememberReducedMotion()
    val t by animateFloatAsState(
        if (isPlaying) 1f else 0f,
        if (reduced) tween(0) else spring(dampingRatio = 0.62f, stiffness = 420f),
        label = "morph",
    )
    val echo = remember { Animatable(1f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val h = LocalHapticFeedback.current
    val ink = inkOn(kind)
    val ringColor = groove.bronze
    Box(
        modifier
            .size(size)
            .drawBehind {
                val e = echo.value
                if (e < 1f) {
                    drawCircle(ringColor, radius = this.size.minDimension / 2f * (1f + e * 0.55f), alpha = (1f - e) * 0.45f, style = Stroke(2.5.dp.toPx() * (1f - e) + 0.5f))
                }
            }
            .clayClick(strength = 1.1f, haptic = false, label = contentDescription) {
                h.performHapticFeedback(HapticFeedbackType.LongPress)
                scope.launch { echo.snapTo(0f); echo.animateTo(1f, tween(620, easing = FastOutSlowInEasing)) }
                onClick()
            }
            .clay(kind, Radii.Circle)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size * iconScale).graphicsLayer { rotationZ = sin(t * PI.toFloat()) * -14f }) {
            val s = this.size.width / 24f
            // Play halves (A: left, B: right) → pause bars.
            val aPlay = listOf(7f to 4.5f, 13.25f to 8.25f, 13.25f to 15.75f, 7f to 19.5f)
            val aPause = listOf(6f to 4.5f, 10f to 4.5f, 10f to 19.5f, 6f to 19.5f)
            val bPlay = listOf(13.25f to 8.25f, 19.6f to 12f, 19.6f to 12f, 13.25f to 15.75f)
            val bPause = listOf(14f to 4.5f, 18f to 4.5f, 18f to 19.5f, 14f to 19.5f)
            fun quad(from: List<Pair<Float, Float>>, to: List<Pair<Float, Float>>): Path = Path().apply {
                from.indices.forEach { i ->
                    val x = lerp(from[i].first, to[i].first, t) * s
                    val y = lerp(from[i].second, to[i].second, t) * s
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
            drawPath(quad(aPlay, aPause), ink)
            drawPath(quad(bPlay, bPause), ink)
            // Soften the joint so the two play halves read as one triangle.
            if (t < 0.15f) drawLine(ink, Offset(13.25f * s, 8.6f * s), Offset(13.25f * s, 15.4f * s), strokeWidth = 1.2f * s * (1f - t / 0.15f))
        }
    }
}

// ============================================================================== like / dislike

private val FilledHeart: Path
    get() = Path().apply {
        moveTo(12f, 20.5f); lineTo(4.6f, 13.2f)
        cubicTo(2.6f, 11.2f, 2.6f, 8f, 4.6f, 6.1f); cubicTo(6.6f, 4.1f, 9.9f, 4.2f, 12f, 6.6f)
        cubicTo(14.1f, 4.2f, 17.4f, 4.1f, 19.4f, 6.1f); cubicTo(21.4f, 8f, 21.4f, 11.2f, 19.4f, 13.2f); close()
    }

/**
 * Heart that fills with bronze ink. Liking squashes it, bursts eight bronze particles that fall
 * under gravity and sends out a shockwave ring.
 */
@Composable
fun HeartButton(
    liked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    box: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    tint: Color = groove.ink,
) {
    val p = groove
    val burst = remember { Animatable(1f) }
    val pop = remember { Animatable(1f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val reduced = rememberReducedMotion()
    val h = LocalHapticFeedback.current
    val fill by animateFloatAsState(if (liked) 1f else 0f, tween(160), label = "heart_fill")
    Box(
        modifier
            .size(box)
            .clip(Radii.Circle)
            .clayClick(haptic = false, label = if (liked) "Unlike" else "Like") {
                h.performHapticFeedback(HapticFeedbackType.LongPress)
                if (!liked && !reduced) {
                    scope.launch { burst.snapTo(0f); burst.animateTo(1f, tween(700, easing = LinearEasing)) }
                    scope.launch {
                        pop.snapTo(0.55f)
                        pop.animateTo(1f, spring(0.32f, 520f))
                    }
                }
                onToggle()
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(box)) {
            val b = burst.value
            if (b < 1f) {
                val c = center
                drawCircle(p.bronze, radius = size.minDimension * (0.2f + b * 0.5f), center = c, alpha = (1f - b) * 0.5f, style = Stroke(2.dp.toPx() * (1f - b)))
                for (i in 0 until 8) {
                    val ang = (i / 8f) * 2f * PI.toFloat() + 0.3f
                    val dist = size.minDimension * 0.55f * b
                    val gravity = b * b * size.minDimension * 0.25f
                    val pos = Offset(c.x + cos(ang) * dist, c.y + sin(ang) * dist + gravity)
                    drawCircle(if (i % 2 == 0) p.bronze else p.bronzeTop, radius = 2.6.dp.toPx() * (1f - b), center = pos)
                }
            }
        }
        Canvas(Modifier.size(iconSize).graphicsLayer { scaleX = pop.value * (if (pop.value < 1f) 1.25f else 1f); scaleY = pop.value }) {
            val s = size.width / 24f
            withTransform({ scale(s, s, Offset.Zero) }) {
                if (fill > 0f) drawPath(FilledHeart, p.bronzeInk, alpha = fill)
                drawPath(FilledHeart, if (fill > 0.5f) p.bronzeInk else tint, style = Stroke(1.8f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
        }
    }
}

/** Thumbs-down that crumples (quick shake + shrink) when switched on. */
@Composable
fun DislikeButton(
    disliked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    box: Dp = 44.dp,
    iconSize: Dp = 21.dp,
    tint: Color = groove.ink,
    clayWhenOn: Boolean = true,
) {
    val shake = remember { Animatable(0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val h = LocalHapticFeedback.current
    Box(
        modifier
            .size(box)
            .clayClick(haptic = false, label = if (disliked) "Remove dislike" else "Dislike") {
                h.performHapticFeedback(HapticFeedbackType.LongPress)
                if (!disliked) scope.launch {
                    shake.snapTo(1f)
                    shake.animateTo(0f, spring(0.18f, 900f))
                }
                onToggle()
            }
            .then(if (disliked && clayWhenOn) Modifier.clay(Clay.Mocha, Radii.Circle) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            GrooveIcons.ThumbDown,
            contentDescription = null,
            tint = if (disliked && clayWhenOn) groove.onMocha else tint,
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer {
                    rotationZ = shake.value * 18f
                    val s = 1f - abs(shake.value) * 0.18f
                    scaleX = s; scaleY = s
                },
        )
    }
}

// ================================================================================== kiln glow

/**
 * Slowly drifting, album-tinted light blobs behind a screen ("kiln glow"). [energy] 0..1 from the
 * live audio makes the blobs swell and drift faster with the music. Pure gradients: no blur pass.
 */
@Composable
fun KilnGlow(
    colors: List<Color>,
    modifier: Modifier = Modifier,
    energy: Float = 0f,
    intensity: Float = 1f,
) {
    val reduced = rememberReducedMotion()
    val t = rememberInfiniteTransition(label = "kiln")
    val time by t.animateFloat(0f, 1f, infiniteRepeatable(tween(26_000, easing = LinearEasing)), label = "time")
    val e by animateFloatAsState(energy.coerceIn(0f, 1f), spring(0.9f, 120f), label = "energy")
    val tones = if (colors.isEmpty()) listOf(groove.bronze, groove.bronzeBottom, groove.satinTop) else colors
    val baseAlpha = (if (groove.isDark) 0.30f else 0.22f) * intensity
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val phase = if (reduced) 0f else time * 2f * PI.toFloat()
        val anchors = listOf(
            Triple(0.18f, 0.12f, 0.75f),
            Triple(0.86f, 0.28f, 0.6f),
            Triple(0.48f, 0.62f, 0.7f),
        )
        anchors.forEachIndexed { i, (ax, ay, r) ->
            val k = i + 1
            val cx = w * (ax + 0.10f * sin(phase * k + i))
            val cy = h * (ay + 0.06f * cos(phase * (k + 0.5f) + i * 1.7f))
            val radius = w * r * (1f + e * 0.18f)
            val c = tones[i % tones.size]
            drawCircle(
                Brush.radialGradient(listOf(c.copy(alpha = baseAlpha * (1f + e * 0.6f)), Color.Transparent), center = Offset(cx, cy), radius = radius),
                radius = radius,
                center = Offset(cx, cy),
            )
        }
    }
}

// =================================================================================== numbers

/** Number that counts up from 0 the first time it appears (stats, wrapped). */
@Composable
fun CountUpText(
    value: Long,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    format: (Long) -> String = { "%,d".format(it) },
    durationMs: Int = 1100,
) {
    val anim = remember(value) { Animatable(0f) }
    val reduced = rememberReducedMotion()
    LaunchedEffect(value) {
        if (reduced) anim.snapTo(1f) else anim.animateTo(1f, tween(durationMs, easing = GrooveMotion.EmphasizedDecelerate))
    }
    Text(format((value * anim.value).toLong()), style = style, color = color, modifier = modifier, maxLines = 1)
}

// =========================================================================== waveform seeking

/** Deterministic bar heights (0.2..1) for a track so its waveform is stable between plays. */
fun waveformFor(seed: String, bars: Int = 48): List<Float> {
    var x = seed.hashCode().toLong() and 0xFFFFFFFFL
    return List(bars) { i ->
        x = (x * 1103515245L + 12345L) and 0x7FFFFFFFL
        val noise = (x % 1000) / 1000f
        val shape = abs(sin(i * 0.5f) * 0.7f + sin(i * 1.9f) * 0.3f)
        (0.22f + 0.78f * (shape * 0.75f + noise * 0.25f)).coerceIn(0.2f, 1f)
    }
}

/**
 * Seek bar drawn as a waveform. Played bars are bronze ink. While dragging, the bars near the
 * thumb swell like iron filings under a magnet, and a cream thumb rides the bars.
 */
@Composable
fun WaveSeek(
    progress: Float,
    onSeek: (Float) -> Unit,
    seed: String,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
    live: List<Float> = emptyList(),
) {
    val p = groove
    val bars = remember(seed) { waveformFor(seed) }
    var dragFrac by remember { mutableStateOf<Float?>(null) }
    var width by remember { mutableFloatStateOf(1f) }
    val magnet by animateFloatAsState(if (dragFrac != null) 1f else 0f, spring(0.6f, 400f), label = "magnet")
    val shown = dragFrac ?: progress.coerceIn(0f, 1f)
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .semantics { contentDescription = "Seek" }
            .pointerInput(seed) { detectTapGestures { onSeek((it.x / width).coerceIn(0f, 1f)) } }
            .pointerInput(seed) {
                detectDragGestures(
                    onDragStart = { dragFrac = (it.x / width).coerceIn(0f, 1f) },
                    onDragEnd = { dragFrac?.let(onSeek); dragFrac = null },
                    onDragCancel = { dragFrac = null },
                ) { change, _ -> dragFrac = (change.position.x / width).coerceIn(0f, 1f) }
            },
    ) {
        Canvas(Modifier.matchParentSize()) {
            val n = bars.size
            val gap = size.width / n
            val barW = (gap * 0.42f).coerceAtLeast(2f)
            val mid = size.height / 2f
            for (i in 0 until n) {
                val x = gap * i + gap / 2f
                val frac = x / size.width
                val liveBoost = live.getOrNull(i * live.size / n)?.coerceIn(0f, 1f) ?: 0f
                val dist = abs(frac - shown)
                val pull = magnet * exp(-(dist * dist) / 0.004f)
                val hh = size.height * 0.5f * (bars[i] * (0.62f + liveBoost * 0.25f) + pull * 0.45f).coerceAtMost(1f)
                val color = when {
                    frac <= shown -> p.bronzeInk
                    else -> p.ink.copy(alpha = if (p.isDark) 0.22f else 0.25f)
                }
                drawLine(color, Offset(x, mid - hh), Offset(x, mid + hh), strokeWidth = barW, cap = StrokeCap.Round)
            }
        }
        val knob = if (dragFrac != null) 24.dp else 18.dp
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .graphicsLayer {
                    translationX = shown * width - knob.toPx() / 2f
                }
                .size(knob)
                .clay(Clay.Cream, Radii.Circle, lift = 1f + magnet * 0.6f),
        )
    }
}

// ===================================================================================== vinyl

/**
 * A pressed record: grooves, a fixed studio-light sheen (the record turns under it), the album
 * art as the centre label, and a tonearm that swings onto the groove when playing.
 */
@Composable
fun VinylRecord(
    artworkUrl: String?,
    seed: String,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val spin = rememberInfiniteTransition(label = "vinyl")
    val rot by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(5200, easing = LinearEasing)), label = "rot")
    // Keep the angle when paused: accumulate only while playing.
    var base by remember { mutableFloatStateOf(0f) }
    var last by remember { mutableFloatStateOf(0f) }
    val angle = if (isPlaying && !reduced) {
        val d = (rot - last + 360f) % 360f
        if (d < 90f) base = (base + d) % 360f
        last = rot
        base
    } else {
        last = rot
        base
    }
    val arm by animateFloatAsState(if (isPlaying) 1f else 0f, spring(0.55f, 90f), label = "arm")
    val p = groove
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().graphicsLayer { rotationZ = angle }) {
            Canvas(Modifier.matchParentSize()) {
                val r = size.minDimension / 2f
                drawCircle(Color(0xFF14100D), radius = r)
                var gr = r * 0.97f
                var i = 0
                while (gr > r * 0.36f) {
                    drawCircle(Color.White.copy(alpha = if (i % 3 == 0) 0.06f else 0.025f), radius = gr, style = Stroke(1.dp.toPx()))
                    gr -= r * 0.022f
                    i++
                }
                drawCircle(Color.Black.copy(alpha = 0.5f), radius = r * 0.37f, style = Stroke(2.dp.toPx()))
            }
            Art(
                artworkUrl, seed,
                Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth(0.37f)
                    .aspectRatio(1f),
                shape = Radii.Circle,
            )
            Box(Modifier.align(Alignment.Center).size(14.dp).clay(Clay.Well, Radii.Circle))
        }
        // Light sheen stays still while the record spins under it.
        Canvas(Modifier.matchParentSize()) {
            val r = size.minDimension / 2f
            rotate(-35f) {
                drawCircle(
                    Brush.sweepGradient(
                        0f to Color.Transparent, 0.08f to Color.White.copy(alpha = 0.10f), 0.16f to Color.Transparent,
                        0.5f to Color.Transparent, 0.58f to Color.White.copy(alpha = 0.07f), 0.66f to Color.Transparent,
                        1f to Color.Transparent,
                    ),
                    radius = r,
                )
            }
        }
        // Tonearm.
        Canvas(Modifier.matchParentSize()) {
            val r = size.minDimension / 2f
            val pivot = Offset(size.width / 2f + r * 0.98f, size.height / 2f - r * 0.92f)
            val swing = lerp(-28f, 0f, arm)
            rotate(swing, pivot) {
                val elbow = Offset(pivot.x - r * 0.12f, pivot.y + r * 0.95f)
                val head = Offset(elbow.x - r * 0.18f, elbow.y + r * 0.26f)
                drawLine(p.creamTop, pivot, elbow, strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
                drawLine(p.creamTop, elbow, head, strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
                drawRoundRect(p.bronze, topLeft = Offset(head.x - 9.dp.toPx(), head.y - 4.dp.toPx()), size = Size(18.dp.toPx(), 12.dp.toPx()), cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
                drawCircle(p.bronze, radius = 11.dp.toPx(), center = pivot)
                drawCircle(p.creamTop, radius = 5.dp.toPx(), center = pivot)
            }
        }
    }
}


/** Just the record: grooves, the cover as its label, and a shine that stays still while it turns. */
@Composable
fun Disc(artworkUrl: String?, seed: String, turning: Boolean, modifier: Modifier = Modifier) {
    val reduced = rememberReducedMotion()
    val angle = remember { Animatable(0f) }
    LaunchedEffect(turning, reduced) {
        if (turning && !reduced) while (true) angle.animateTo(angle.value + 360f, tween(3200, easing = LinearEasing))
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().graphicsLayer { rotationZ = angle.value }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val r = size.minDimension / 2f
                drawCircle(Color(0xFF0B0B0B), radius = r)
                var g = r * 0.97f
                while (g > r * 0.38f) {
                    drawCircle(Color.White.copy(alpha = 0.055f), radius = g, style = Stroke(0.7.dp.toPx()))
                    g -= 2.6.dp.toPx()
                }
            }
            Art(artworkUrl, seed, Modifier.fillMaxWidth(0.34f).aspectRatio(1f), shape = Radii.Circle)
        }
        Canvas(Modifier.matchParentSize()) {
            val r = size.minDimension / 2f
            rotate(-48f) {
                drawCircle(Brush.sweepGradient(0f to Color.Transparent, 0.09f to Color.White.copy(alpha = 0.18f), 0.15f to Color.Transparent, 0.51f to Color.Transparent, 0.58f to Color.White.copy(alpha = 0.12f), 0.65f to Color.Transparent, 1f to Color.Transparent), radius = r)
            }
            drawCircle(Color.White.copy(alpha = 0.08f), radius = r - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
        }
    }
}

// ============================================================================ artwork dealing

/**
 * Swaps content like dealing record sleeves: the old sleeve swings out on a 3D hinge while the
 * new one swings in from the other side. [direction] +1 = next, -1 = previous.
 */
@Composable
fun <K> DealSwap(
    key: K,
    direction: Int,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(K) -> Unit,
) {
    val reduced = rememberReducedMotion()
    var current by remember { mutableStateOf(key) }
    var previous by remember { mutableStateOf<K?>(null) }
    var dir by remember { mutableIntStateOf(1) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(key) {
        if (key != current) {
            previous = current
            current = key
            dir = if (direction >= 0) 1 else -1
            if (reduced) {
                progress.snapTo(1f)
            } else {
                progress.snapTo(0f)
                progress.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 190f))
            }
            previous = null
        }
    }
    Box(modifier) {
        val pv = progress.value
        previous?.let { old ->
            key(old) {
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            cameraDistance = 18f * density
                            transformOrigin = TransformOrigin(if (dir > 0) 0f else 1f, 0.5f)
                            rotationY = -dir * 72f * pv
                            translationX = -dir * size.width * 0.18f * pv
                            alpha = (1f - pv * 1.3f).coerceIn(0f, 1f)
                            val s = 1f - 0.12f * pv
                            scaleX = s; scaleY = s
                        },
                ) { content(old) }
            }
        }
        key(current) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        cameraDistance = 18f * density
                        transformOrigin = TransformOrigin(if (dir > 0) 1f else 0f, 0.5f)
                        rotationY = dir * 60f * (1f - pv)
                        translationX = dir * size.width * 0.22f * (1f - pv)
                        alpha = (pv * 1.4f).coerceIn(0f, 1f)
                        val s = 0.9f + 0.1f * pv
                        scaleX = s; scaleY = s
                    },
            ) { content(current) }
        }
    }
}

// ============================================================================ kinetic title

/** Title whose letters cascade in (drop + fade, staggered) whenever the text changes. */
@Composable
fun KineticTitle(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val reduced = rememberReducedMotion()
    if (reduced || text.length > 34) {
        Text(text, style = style, color = color, modifier = modifier, maxLines = 1, overflow = TextOverflow.Ellipsis)
        return
    }
    key(text) {
        val anim = remember { Animatable(0f) }
        LaunchedEffect(Unit) { anim.animateTo(1f, tween(380 + text.length * 22, easing = LinearEasing)) }
        Row(modifier) {
            text.forEachIndexed { i, ch ->
                val start = i / (text.length + 6f)
                val local = ((anim.value - start) / 0.35f).coerceIn(0f, 1f)
                val eased = 1f - (1f - local) * (1f - local) * (1f - local)
                Text(
                    ch.toString(),
                    style = style,
                    color = color,
                    maxLines = 1,
                    modifier = Modifier.graphicsLayer {
                        alpha = eased
                        translationY = (1f - eased) * -14.dp.toPx()
                        rotationX = (1f - eased) * 70f
                    },
                )
            }
        }
    }
}

// ================================================================================== blurred bg

/** Large blurred copy of the artwork used as an ambient layer (API 31+ blur; dimmed fallback). */
@Composable
fun ArtAura(url: String?, modifier: Modifier = Modifier, alpha: Float = 0.5f) {
    if (url.isNullOrBlank()) return
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        modifier = modifier.graphicsLayer {
            this.alpha = alpha
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                renderEffect = android.graphics.RenderEffect
                    .createBlurEffect(90f, 90f, android.graphics.Shader.TileMode.MIRROR)
                    .asComposeRenderEffect()
            }
        },
    )
}

// ==================================================================================== covers

/** A hairline of light round a cover, and a shine across it that moves as you tilt the phone. */
fun Modifier.glare(shape: androidx.compose.ui.graphics.Shape): Modifier = composed {
    val lamp = LocalLamp.current
    drawWithContent {
        drawContent()
        val outline = shape.createOutline(size, layoutDirection, this)
        val at = Offset(size.width * (0.26f + lamp.value.x * 0.62f), size.height * (0.10f + lamp.value.y * 0.62f))
        drawOutline(outline, Brush.radialGradient(0f to Color.White.copy(alpha = 0.20f), 0.55f to Color.White.copy(alpha = 0.05f), 1f to Color.Transparent, center = at, radius = size.width * 0.8f))
        drawOutline(outline, Brush.verticalGradient(0f to Color.White.copy(alpha = 0.26f), 0.3f to Color.White.copy(alpha = 0.10f)), style = Stroke(1.dp.toPx()))
    }
}

private val SmallPrint = Regex("^(from|movie|film|feat|ft|with|prod|lofi|lo-fi|remix|acoustic|live|official|lyric|video|audio|slowed|reprise|unplugged|version|remaster|original|title|theme|ost|music|[a-z]+ (version|mix|remix|edit))\\b", RegexOption.IGNORE_CASE)
private val Brackets = Regex("\\s*[(\\[]([^()\\[\\]]*)[)\\]]")
private val Dash = Regex("^(.{2,}?)\\s+[-–]\\s+(.{2,})$")
private val DashWords = Regex("version|remix|remaster|lofi|lo-fi|live|edit|mix|acoustic|unplugged|reprise|from|single|slowed|reverb", RegexOption.IGNORE_CASE)
private val Noise = Regex("^(song|audio|video|lyrics?|full song|official.*)$", RegexOption.IGNORE_CASE)

/** A long title in two parts: the song itself, and the small print (film, version, guests). Same rules as the desktop app. */
fun splitTitle(title: String): Pair<String, String> {
    val extra = mutableListOf<String>()
    val pipe = title.split(Regex("\\s+[|｜]\\s+"))
    var main = title
    if (pipe.size > 1 && pipe[0].length > 1) {
        extra += pipe.drop(1).filterNot { Noise.matches(it.trim()) }
        main = pipe[0]
    }
    main = Brackets.replace(main) { m ->
        val inner = m.groupValues[1].trim()
        if (SmallPrint.containsMatchIn(inner)) { extra += inner; "" } else m.value
    }
    Dash.find(main)?.let { m ->
        if (DashWords.containsMatchIn(m.groupValues[2])) { main = m.groupValues[1]; extra.add(0, m.groupValues[2]) }
    }
    main = main.trim()
    return if (main.isEmpty()) title to "" else main to extra.joinToString(", ")
}
