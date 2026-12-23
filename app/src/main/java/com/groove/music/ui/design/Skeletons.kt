package com.groove.music.ui.design

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/*
 * Loading placeholders shaped like the content that's coming. Every bone on screen shares one
 * light sweep that travels diagonally across the whole screen (not one per bone), the bones breathe
 * gently, and they fade in only if loading takes longer than a blink, so fast loads never flash.
 */

@Stable
class ShimmerClock(val sweep: State<Float>, val breath: State<Float>, val widthPx: Float, val onDark: Boolean)

private val LocalShimmer = staticCompositionLocalOf<ShimmerClock?> { null }

@Composable
private fun rememberShimmerClock(onDark: Boolean): ShimmerClock {
    val t = rememberInfiniteTransition(label = "shimmer")
    val sweep = t.animateFloat(0f, 1f, infiniteRepeatable(tween(1650, easing = LinearEasing)), label = "sweep")
    val breath = t.animateFloat(0.72f, 1f, infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath")
    val w = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    return remember(sweep, breath, w, onDark) { ShimmerClock(sweep, breath, w, onDark) }
}

/**
 * Wraps a group of bones so they share one sweep. [onDark] is for bones drawn over black (Hooks,
 * the player). The group fades in after [delayMs], so quick loads show nothing at all.
 */
@Composable
fun SkeletonGroup(modifier: Modifier = Modifier, onDark: Boolean = false, delayMs: Long = 90, content: @Composable BoxScope.() -> Unit) {
    val clock = rememberShimmerClock(onDark)
    var shown by remember { mutableStateOf(delayMs <= 0) }
    val alpha = remember { androidx.compose.animation.core.Animatable(if (delayMs <= 0) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!shown) { delay(delayMs); shown = true }
        alpha.animateTo(1f, tween(260))
    }
    CompositionLocalProvider(LocalShimmer provides clock) {
        Box(modifier.graphicsLayer { this.alpha = alpha.value }, content = content)
    }
}

/** One placeholder shape. Inside a [SkeletonGroup] it joins the shared sweep. */
@Composable
fun Bone(modifier: Modifier = Modifier, shape: Shape = Radii.Thumb) {
    val p = groove
    val shared = LocalShimmer.current
    val clock = shared ?: rememberShimmerClock(false)
    val dark = clock.onDark
    val base = when {
        dark -> Color.White.copy(alpha = 0.09f)
        p.isDark -> p.well
        else -> p.well
    }
    val rim = if (dark) Color.White.copy(alpha = 0.07f) else p.rimLight.copy(alpha = if (p.isDark) 0.06f else 0.5f)
    val glow = when {
        dark -> Color.White.copy(alpha = 0.13f)
        p.isDark -> Color.White.copy(alpha = 0.075f)
        else -> Color.White.copy(alpha = 0.7f)
    }
    val tint = p.bronze.copy(alpha = if (dark || p.isDark) 0.05f else 0.06f)
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            .onGloballyPositioned { origin = it.positionInRoot() }
            .graphicsLayer { alpha = clock.breath.value }
            .clip(shape)
            .background(base)
            .drawWithCache {
                val rimBrush = Brush.verticalGradient(listOf(rim, Color.Transparent), endY = size.height.coerceAtMost(28.dp.toPx()))
                onDrawBehind {
                    drawRect(rimBrush)
                    // The band travels across the screen; each bone shows the slice that passes over it.
                    val band = clock.widthPx * 0.55f
                    val travel = clock.widthPx + band * 2
                    val center = -band + travel * clock.sweep.value - origin.x + origin.y * 0.18f
                    drawRect(
                        Brush.linearGradient(
                            0f to Color.Transparent,
                            0.42f to tint,
                            0.5f to glow,
                            0.58f to tint,
                            1f to Color.Transparent,
                            start = Offset(center - band / 2, 0f),
                            end = Offset(center + band / 2, size.height * 0.35f),
                        ),
                    )
                }
            },
    )
}

/** Shows [skeleton] while [loading], then fades the real content in. */
@Composable
fun <T> Loadable(state: T, isLoading: (T) -> Boolean, skeleton: @Composable () -> Unit, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    AnimatedContent(
        state,
        modifier = modifier,
        transitionSpec = { fadeIn(tween(320, delayMillis = 40)) togetherWith fadeOut(tween(160)) },
        contentKey = { isLoading(it) },
        label = "loadable",
    ) { s -> if (isLoading(s)) skeleton() else content(s) }
}

// Steady "random" widths so rows look like real text, not a barcode.
private val widths = floatArrayOf(0.72f, 0.48f, 0.86f, 0.6f, 0.78f, 0.42f, 0.66f, 0.9f, 0.54f, 0.7f)
private fun w(i: Int) = widths[i.mod(widths.size)]

/** Song rows: artwork, title, artist. */
@Composable
fun SkeletonSongRows(count: Int = 7, modifier: Modifier = Modifier, art: Dp = 52.dp, horizontal: Dp = 20.dp) {
    SkeletonGroup(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = horizontal, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            repeat(count) { i ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Bone(Modifier.size(art), Radii.Thumb)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Bone(Modifier.fillMaxWidth(w(i)).height(14.dp), Radii.Pill)
                        Bone(Modifier.fillMaxWidth(w(i + 3) * 0.6f).height(11.dp), Radii.Pill)
                    }
                    Spacer(Modifier.width(14.dp))
                    Bone(Modifier.size(22.dp), Radii.Circle)
                }
            }
        }
    }
}

/** A section title and a sideways row of covers. */
@Composable
fun SkeletonRail(modifier: Modifier = Modifier, card: Dp = 148.dp, count: Int = 4, round: Boolean = false, title: Boolean = true) {
    SkeletonGroup(modifier.fillMaxWidth()) {
        Column {
            if (title) Bone(Modifier.padding(horizontal = 20.dp).width(150.dp).height(18.dp), Radii.Pill)
            Row(Modifier.horizontalScroll(rememberScrollState(), enabled = false).padding(horizontal = 20.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(count) { i ->
                    Column(Modifier.width(card), horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start) {
                        Bone(Modifier.size(card), if (round) Radii.Circle else Radii.Tile)
                        Spacer(Modifier.height(10.dp))
                        Bone(Modifier.fillMaxWidth(w(i) * 0.95f).height(13.dp), Radii.Pill)
                        Spacer(Modifier.height(6.dp))
                        Bone(Modifier.fillMaxWidth(w(i + 4) * 0.6f).height(10.dp), Radii.Pill)
                    }
                }
            }
        }
    }
}

/** Home: greeting, mood chips, a wide card, then rails. */
@Composable
fun SkeletonHome(modifier: Modifier = Modifier) {
    SkeletonGroup(modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(4) { i -> Bone(Modifier.width((64 + (i % 3) * 18).dp).height(34.dp), Radii.Pill) }
            }
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(4) { i ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Bone(Modifier.size(56.dp), Radii.Thumb)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Bone(Modifier.fillMaxWidth(w(i + 1)).height(14.dp), Radii.Pill)
                            Bone(Modifier.fillMaxWidth(w(i + 5) * 0.55f).height(11.dp), Radii.Pill)
                        }
                    }
                }
            }
            SkeletonRail()
            SkeletonRail(card = 128.dp, round = true)
        }
    }
}

/** People: avatar, name, a line, and a button. */
@Composable
fun SkeletonPeople(count: Int = 6, modifier: Modifier = Modifier, button: Boolean = true, horizontal: Dp = 20.dp) {
    SkeletonGroup(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = horizontal, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            repeat(count) { i ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Bone(Modifier.size(46.dp), Radii.Circle)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Bone(Modifier.fillMaxWidth(w(i + 2) * 0.7f).height(14.dp), Radii.Pill)
                        Bone(Modifier.fillMaxWidth(w(i + 6) * 0.85f).height(11.dp), Radii.Pill)
                    }
                    if (button) {
                        Spacer(Modifier.width(12.dp))
                        Bone(Modifier.width(74.dp).height(34.dp), Radii.Pill)
                    }
                }
            }
        }
    }
}

/** Suggested people as cards in a row. */
@Composable
fun SkeletonPeopleCards(modifier: Modifier = Modifier) {
    SkeletonGroup(modifier.fillMaxWidth()) {
        Row(Modifier.horizontalScroll(rememberScrollState(), enabled = false).padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(4) { i ->
                Column(Modifier.width(138.dp).clip(Radii.Card).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Bone(Modifier.size(64.dp), Radii.Circle)
                    Spacer(Modifier.height(10.dp))
                    Bone(Modifier.width((70 + (i % 3) * 12).dp).height(13.dp), Radii.Pill)
                    Spacer(Modifier.height(6.dp))
                    Bone(Modifier.width(96.dp).height(10.dp), Radii.Pill)
                    Spacer(Modifier.height(12.dp))
                    Bone(Modifier.width(92.dp).height(32.dp), Radii.Pill)
                }
            }
        }
    }
}

/** A conversation: bubbles on both sides, some with a song card. */
@Composable
fun SkeletonChat(modifier: Modifier = Modifier, count: Int = 7) {
    SkeletonGroup(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(count) { i ->
                val mine = i % 3 == 1 || i % 5 == 4
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Bottom) {
                    if (!mine) {
                        Bone(Modifier.size(28.dp), Radii.Circle)
                        Spacer(Modifier.width(8.dp))
                    }
                    if (i == 2) {
                        Bone(Modifier.width(230.dp).height(76.dp), Radii.Tile)
                    } else {
                        Bone(Modifier.fillMaxWidth(w(i) * 0.72f).height(if (i % 4 == 0) 58.dp else 40.dp), Radii.Tile)
                    }
                }
            }
        }
    }
}

/** Groove AI writing a reply: its mark and a bubble of lines being written. */
@Composable
fun SkeletonAiReply(modifier: Modifier = Modifier) {
    SkeletonGroup(modifier.fillMaxWidth(), delayMs = 0) {
        Row(verticalAlignment = Alignment.Top) {
            GrooveLogo(size = 28.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.fillMaxWidth(0.82f).clay(Clay.Satin, Radii.Tile).padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Bone(Modifier.fillMaxWidth(0.92f).height(12.dp), Radii.Pill)
                Bone(Modifier.fillMaxWidth(0.78f).height(12.dp), Radii.Pill)
                Bone(Modifier.fillMaxWidth(0.5f).height(12.dp), Radii.Pill)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    repeat(3) { Bone(Modifier.size(44.dp), Radii.Thumb) }
                }
            }
        }
    }
}

/** A profile: avatar, name, numbers, buttons, then their music. */
@Composable
fun SkeletonProfile(modifier: Modifier = Modifier) {
    SkeletonGroup(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Bone(Modifier.size(104.dp), Radii.Circle)
            Spacer(Modifier.height(14.dp))
            Bone(Modifier.width(160.dp).height(22.dp), Radii.Pill)
            Spacer(Modifier.height(8.dp))
            Bone(Modifier.width(110.dp).height(12.dp), Radii.Pill)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                repeat(3) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Bone(Modifier.width(36.dp).height(18.dp), Radii.Pill)
                        Spacer(Modifier.height(6.dp))
                        Bone(Modifier.width(56.dp).height(10.dp), Radii.Pill)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Bone(Modifier.width(130.dp).height(42.dp), Radii.Pill)
                Bone(Modifier.width(110.dp).height(42.dp), Radii.Pill)
            }
            Spacer(Modifier.height(20.dp))
            Bone(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(120.dp), Radii.Card)
            Spacer(Modifier.height(18.dp))
            SkeletonSongRows(4)
        }
    }
}

/** An album, playlist or artist page: big cover, title, buttons, songs. */
@Composable
fun SkeletonDetail(modifier: Modifier = Modifier) {
    SkeletonGroup(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Bone(Modifier.padding(top = 8.dp).fillMaxWidth(0.62f).aspectRatio(1f), Radii.Card)
            Spacer(Modifier.height(18.dp))
            Bone(Modifier.width(210.dp).height(24.dp), Radii.Pill)
            Spacer(Modifier.height(8.dp))
            Bone(Modifier.width(140.dp).height(13.dp), Radii.Pill)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Bone(Modifier.size(44.dp), Radii.Circle)
                Bone(Modifier.width(132.dp).height(52.dp), Radii.Pill)
                Bone(Modifier.size(44.dp), Radii.Circle)
            }
            Spacer(Modifier.height(16.dp))
            SkeletonSongRows(6)
        }
    }
}

/** Ranked rows: a number, a cover, two lines and a count. */
@Composable
fun SkeletonRanked(count: Int = 8, modifier: Modifier = Modifier) {
    SkeletonGroup(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            repeat(count) { i ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Bone(Modifier.width(18.dp).height(18.dp), Radii.Thumb)
                    Spacer(Modifier.width(14.dp))
                    Bone(Modifier.size(50.dp), Radii.Thumb)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Bone(Modifier.fillMaxWidth(w(i + 1) * 0.85f).height(14.dp), Radii.Pill)
                        Bone(Modifier.fillMaxWidth(w(i + 4) * 0.5f).height(11.dp), Radii.Pill)
                    }
                    Spacer(Modifier.width(12.dp))
                    Bone(Modifier.width(44.dp).height(26.dp), Radii.Pill)
                }
            }
        }
    }
}

/** Tall cards (battles, asks, rooms): header line, body, a footer of chips. */
@Composable
fun SkeletonCards(count: Int = 3, modifier: Modifier = Modifier, tall: Boolean = false) {
    SkeletonGroup(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(count) { i ->
                Column(Modifier.fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Bone(Modifier.size(34.dp), Radii.Circle)
                        Spacer(Modifier.width(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Bone(Modifier.width((100 + (i % 3) * 30).dp).height(13.dp), Radii.Pill)
                            Bone(Modifier.width(70.dp).height(10.dp), Radii.Pill)
                        }
                    }
                    Bone(Modifier.fillMaxWidth(w(i + 2)).height(16.dp), Radii.Pill)
                    if (tall) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Bone(Modifier.weight(1f).aspectRatio(1f), Radii.Tile)
                            Bone(Modifier.weight(1f).aspectRatio(1f), Radii.Tile)
                        }
                    } else {
                        Bone(Modifier.fillMaxWidth(w(i + 5) * 0.8f).height(12.dp), Radii.Pill)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Bone(Modifier.width(84.dp).height(30.dp), Radii.Pill)
                        Bone(Modifier.width(64.dp).height(30.dp), Radii.Pill)
                    }
                }
            }
        }
    }
}

/** A hook loading: the video frame, side buttons and the title, over black. */
@Composable
fun SkeletonHook(modifier: Modifier = Modifier, bottom: Dp = 120.dp, label: String? = null) {
    SkeletonGroup(modifier.fillMaxSize().background(Color.Black), onDark = true, delayMs = 0) {
        Bone(Modifier.align(Alignment.Center).padding(bottom = 120.dp).fillMaxWidth().aspectRatio(16f / 9f), RoundedRect0)
        Column(Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = bottom + 22.dp), verticalArrangement = Arrangement.spacedBy(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            repeat(5) { Bone(Modifier.size(46.dp), Radii.Circle) }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = bottom + 22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Bone(Modifier.width(170.dp).height(22.dp), Radii.Pill)
            Bone(Modifier.width(230.dp).height(26.dp), Radii.Pill)
            Bone(Modifier.width(130.dp).height(16.dp), Radii.Pill)
            Bone(Modifier.width(250.dp).height(4.dp), Radii.Pill)
        }
        if (label != null) {
            androidx.compose.material3.Text(
                label,
                style = GrooveType.ButtonS,
                color = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.align(Alignment.Center).padding(bottom = 120.dp),
            )
        }
    }
}

private val RoundedRect0 = androidx.compose.foundation.shape.RoundedCornerShape(0.dp)

/** Synced lyrics on their way. */
@Composable
fun SkeletonLyrics(modifier: Modifier = Modifier, onDark: Boolean = false) {
    SkeletonGroup(modifier.fillMaxWidth(), onDark = onDark) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            repeat(8) { i -> Bone(Modifier.fillMaxWidth(w(i + 2)).height(if (i == 2) 26.dp else 20.dp), Radii.Pill) }
        }
    }
}

/** Your notifications or messages list. */
@Composable
fun SkeletonInbox(count: Int = 7, modifier: Modifier = Modifier) {
    SkeletonGroup(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            repeat(count) { i ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Bone(Modifier.size(50.dp), Radii.Circle)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row {
                            Bone(Modifier.fillMaxWidth(w(i) * 0.55f).height(14.dp), Radii.Pill)
                            Spacer(Modifier.weight(1f))
                            Bone(Modifier.width(34.dp).height(10.dp), Radii.Pill)
                        }
                        Bone(Modifier.fillMaxWidth(w(i + 3) * 0.9f).height(11.dp), Radii.Pill)
                    }
                }
            }
        }
    }
}

/** A grid of covers (playlists, rooms). */
@Composable
fun SkeletonGrid(count: Int = 6, modifier: Modifier = Modifier) {
    SkeletonGroup(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            repeat((count + 1) / 2) { r ->
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    repeat(2) { c ->
                        Column(Modifier.weight(1f)) {
                            Bone(Modifier.fillMaxWidth().aspectRatio(1f), Radii.Tile)
                            Spacer(Modifier.height(10.dp))
                            Bone(Modifier.fillMaxWidth(w(r * 2 + c)).height(13.dp), Radii.Pill)
                            Spacer(Modifier.height(6.dp))
                            Bone(Modifier.fillMaxWidth(w(r * 2 + c + 3) * 0.6f).height(10.dp), Radii.Pill)
                        }
                    }
                }
            }
        }
    }
}

/** A single wide card (personality, stats). */
@Composable
fun SkeletonFeature(modifier: Modifier = Modifier, height: Dp = 220.dp) {
    SkeletonGroup(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Bone(Modifier.fillMaxWidth().height(height), Radii.Card)
            Bone(Modifier.fillMaxWidth(0.7f).height(16.dp), Radii.Pill)
            Bone(Modifier.fillMaxWidth(0.5f).height(12.dp), Radii.Pill)
        }
    }
}
