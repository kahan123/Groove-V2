package com.groove.music.ui.screens.player

import com.groove.music.ui.design.splitTitle
import com.groove.music.ui.design.glare
import com.groove.music.ui.design.LocalLamp
import com.groove.music.ui.design.StageLight
import androidx.compose.foundation.gestures.detectTapGestures
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.domain.model.AmbientPalette
import com.groove.music.domain.model.LyricsData
import com.groove.music.domain.model.LyricsTimingSource
import com.groove.music.domain.model.LyricsTiming
import com.groove.music.domain.model.PlayerState
import com.groove.music.domain.model.RepeatMode
import com.groove.music.domain.model.Track
import com.groove.music.ui.MainViewModel
import com.groove.music.social.GrooveSocial
import com.groove.music.ui.design.Art
import com.groove.music.ui.design.ArtAura
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayChip
import com.groove.music.ui.design.WellBox
import com.groove.music.ui.design.ClayIconButton
import com.groove.music.ui.design.DislikeButton
import com.groove.music.ui.design.FlatIcon
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveMotion
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.HeartButton
import com.groove.music.ui.design.KineticTitle
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.MorphPlayPause
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Segmented
import com.groove.music.ui.design.Skeleton
import com.groove.music.ui.design.Spinner
import com.groove.music.ui.design.Tag
import com.groove.music.ui.design.TagTone
import com.groove.music.ui.design.VinylRecord
import com.groove.music.ui.design.WaveSeek
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.rememberReducedMotion
import com.groove.music.ui.design.texture
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.MenuContext
import com.groove.music.ui.shell.MoreButton
import com.groove.music.ui.shell.PlayerStage
import com.groove.music.ui.shell.Routes
import com.groove.music.ui.shell.formatDuration
import com.groove.music.ui.shell.trackMenuEntries
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max

/** Position that keeps moving between the controller's (coarse) updates, so seek bars and lyrics glide. */
@Composable
fun rememberSmoothPosition(state: PlayerState): State<Long> = produceState(state.positionMs, state.positionMs, state.isPlaying, state.currentTrack?.id) {
    val base = state.positionMs
    val start = System.nanoTime()
    value = base
    if (!state.isPlaying) return@produceState
    val cap = state.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE
    while (true) {
        withFrameMillis { }
        value = (base + (System.nanoTime() - start) / 1_000_000L).coerceAtMost(cap)
    }
}

@Composable
fun PlayerScreen(main: MainViewModel, visible: Boolean, onClose: () -> Unit) {
    AnimatedVisibility(
        visible,
        enter = slideInVertically(spring(dampingRatio = 0.86f, stiffness = 300f)) { it } + fadeIn(tween(160)),
        exit = slideOutVertically(tween(320, easing = GrooveMotion.EmphasizedAccelerate)) { it } + fadeOut(tween(260, 60)),
    ) {
        BackHandler(onBack = onClose)
        PlayerBody(main, onClose)
    }
}

@Composable
private fun PlayerBody(main: MainViewModel, onClose: () -> Unit) {
    val p = groove
    val actions = LocalActions.current
    val state by main.playerState.collectAsStateWithLifecycle()
    val settings by main.userSettings.collectAsStateWithLifecycle()
    val liked by main.likedTracks.collectAsStateWithLifecycle()
    val disliked by main.dislikedTracks.collectAsStateWithLifecycle()
    val track = state.currentTrack ?: return
    val likedIds = remember(liked) { liked.mapTo(HashSet()) { it.id } }
    val dislikedIds = remember(disliked) { disliked.mapTo(HashSet()) { it.id } }
    // An album version standing in for a music video shares the video's like.
    val isLiked = if (track.albumAudioOf != null) track.id in likedIds || track.albumAudioOf in likedIds else track.isLiked || track.id in likedIds
    val isDisliked = track.id in dislikedIds
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dragY = remember { Animatable(0f) }
    val position = rememberSmoothPosition(state)

    // Direction of the last track change, for the card-deal swap.
    var lastIndex by remember { mutableIntStateOf(state.currentIndex) }
    var direction by remember { mutableIntStateOf(1) }
    LaunchedEffect(state.currentIndex) {
        if (state.currentIndex != lastIndex) direction = if (state.currentIndex > lastIndex) 1 else -1
        lastIndex = state.currentIndex
    }

    val dismissDrag = Modifier.pointerInput(Unit) {
        detectDragGestures(
            onDragEnd = {
                scope.launch {
                    if (dragY.value > with(density) { 140.dp.toPx() }) onClose()
                    dragY.animateTo(0f, spring(0.8f, 380f))
                }
            },
            onDragCancel = { scope.launch { dragY.animateTo(0f) } },
        ) { change, drag ->
            change.consume()
            scope.launch { dragY.snapTo((dragY.value + drag.y).coerceAtLeast(0f)) }
        }
    }

    val dragFrac = (dragY.value / with(density) { 400.dp.toPx() }).coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = dragY.value
                shape = androidx.compose.foundation.shape.RoundedCornerShape((dragFrac * 120).dp.coerceAtMost(32.dp))
                clip = dragFrac > 0f
            }
            .background(p.ground)
            .texture(com.groove.music.ui.design.Surface.Ground, androidx.compose.ui.graphics.RectangleShape),
    ) {
        // The cover's light fills the room, brighter with the bass.
        val level = if (state.fftBands.isNotEmpty()) state.fftBands.take(6).average().toFloat() else 0f
        StageLight(track.artworkUrl, Modifier.fillMaxSize(), full = true, playing = state.isPlaying, fallback = ambientColors(state.ambientPalette)) { level }

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // Top bar.
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp).then(dismissDrag), verticalAlignment = Alignment.CenterVertically) {
                FlatIcon(GrooveIcons.ChevronDown, "Collapse player", onClose)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    MonoLabel("Playing from")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (state.jamRoom != null) "Jam · ${state.jamRoom?.roomCode}" else if (state.smartQueueActive) "Smart Queue" else "Your queue",
                            style = GrooveType.ItemS.copy(fontSize = 14.sp),
                            color = p.ink,
                            maxLines = 1,
                        )
                        state.sleepTimerRemainingMs?.let { ms ->
                            Spacer(Modifier.width(8.dp))
                            Icon(GrooveIcons.Moon, contentDescription = "Sleep timer", tint = p.bronzeInk, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(formatDuration(ms), style = GrooveType.MonoNum.copy(fontSize = 11.sp), color = p.bronzeInk)
                        }
                    }
                }
                if (track.sourceType == com.groove.music.domain.model.AudioSourceType.STREAM) {
                    val videoOn by main.videoMode.collectAsStateWithLifecycle()
                    ClayChip(
                        "Video",
                        videoOn,
                        {
                            val next = !videoOn
                            main.setVideoMode(next)
                            if (next) actions.ui.playerStage = PlayerStage.Artwork
                        },
                        height = 32.dp,
                        icon = GrooveIcons.Image,
                    )
                }
                FlatIcon(GrooveIcons.Equalizer, "Audio effects", { onClose(); actions.open(Routes.Sound) })
                MoreButton(trackMenuEntries(track, MenuContext.NowPlaying, actions, null), "More options")
            }

            Spacer(Modifier.height(6.dp))
            Segmented(
                listOf("Artwork", "Vinyl", "Lyrics"),
                actions.ui.playerStage.ordinal,
                { actions.ui.playerStage = PlayerStage.entries[it] },
                Modifier.align(Alignment.CenterHorizontally).width(264.dp),
                height = 40.dp,
            )
            Spacer(Modifier.height(14.dp))

            // Stage.
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                AnimatedContent(
                    actions.ui.playerStage,
                    transitionSpec = {
                        (fadeIn(tween(260, 60)) + scaleIn(spring(0.8f, 260f), initialScale = 0.86f)) togetherWith
                            (fadeOut(tween(160)) + scaleOut(tween(200), targetScale = 1.06f))
                    },
                    label = "stage",
                ) { stage ->
                    when (stage) {
                        PlayerStage.Artwork -> {
                            val videoOn by main.videoMode.collectAsStateWithLifecycle()
                            if (videoOn && track.musicVideoOf != null) MusicVideoStage(main, track, position, state.isPlaying, Modifier.padding(horizontal = 16.dp))
                            else CoverDeck(track, state, isLiked, dismissDrag)
                        }
                        PlayerStage.Vinyl -> VinylStage(track, state.isPlaying, dismissDrag)
                        PlayerStage.Lyrics -> LyricsStage(main, track, position)
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    isDisliked,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp),
                    enter = slideInVertically(spring(0.7f, 420f)) { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    Row(
                        Modifier.fillMaxWidth().height(52.dp).clay(Clay.Mocha, androidx.compose.foundation.shape.RoundedCornerShape(18.dp)).padding(start = 16.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Hidden from Smart Queue", style = GrooveType.BodyS.copy(fontWeight = FontWeight.SemiBold), color = p.onMocha, modifier = Modifier.weight(1f))
                        Text("Skip", style = GrooveType.ButtonS, color = p.onMocha, modifier = Modifier.clayClick(strength = 0.4f, onClick = actions::next).padding(horizontal = 12.dp, vertical = 10.dp))
                        Text("Undo", style = GrooveType.ButtonS, color = p.onMocha.copy(alpha = 0.8f), modifier = Modifier.clayClick(strength = 0.4f) { actions.dislike(track) }.padding(horizontal = 12.dp, vertical = 10.dp))
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            // Title block.
            Column(Modifier.padding(horizontal = 28.dp)) {
                val (name, small) = remember(track.title) { splitTitle(track.title) }
                KineticTitle(name, GrooveType.Title.copy(fontSize = 32.sp, lineHeight = 37.sp), p.ink)
                if (small.isNotEmpty()) Text(small, style = GrooveType.Label, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        track.artist,
                        style = GrooveType.Body.copy(fontSize = 15.sp),
                        color = p.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).clayClick(strength = 0.2f, haptic = false) {
                            track.artistId?.let { id -> onClose(); actions.openArtist(id) }
                        },
                    )
                    if (state.activeQualityBadge.isNotBlank()) {
                        Spacer(Modifier.width(10.dp))
                        Tag(state.activeQualityBadge, tone = TagTone.Well)
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            SeekBlock(track, state, position, settings.liveVisualizerEnabled) { main.playbackController.seekTo(it) }

            Spacer(Modifier.height(10.dp))
            // Transport.
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                ToggleIcon(GrooveIcons.Shuffle, if (state.shuffleEnabled) "Shuffle on" else "Shuffle off", state.shuffleEnabled) { main.playbackController.toggleShuffle() }
                SkipButton(-1, actions::previous)
                Box(contentAlignment = Alignment.Center) {
                    MorphPlayPause(state.isPlaying, actions::togglePlay, size = 76.dp)
                    if (state.isBuffering) Spinner(p.onBronze, 82.dp)
                }
                SkipButton(1, actions::next)
                Box(contentAlignment = Alignment.Center) {
                    ToggleIcon(
                        GrooveIcons.Repeat,
                        when (state.repeatMode) { RepeatMode.OFF -> "Repeat off"; RepeatMode.ALL -> "Repeat all"; RepeatMode.ONE -> "Repeat one" },
                        state.repeatMode != RepeatMode.OFF,
                    ) { main.playbackController.cycleRepeatMode() }
                    androidx.compose.animation.AnimatedVisibility(state.repeatMode == RepeatMode.ONE, Modifier.align(Alignment.TopEnd).offset(x = (-6).dp, y = 6.dp), enter = scaleIn(spring(0.4f, 600f)), exit = scaleOut()) {
                        Box(Modifier.size(15.dp).background(p.bronze, Radii.Circle), contentAlignment = Alignment.Center) {
                            Text("1", style = GrooveType.Mono.copy(fontSize = 9.sp), color = p.onBronze)
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            // Action pill.
            Row(
                Modifier.padding(horizontal = 28.dp).fillMaxWidth().height(56.dp).clay(Clay.Bar, Radii.Pill).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                DislikeButton(isDisliked, { actions.dislike(track) })
                HeartButton(isLiked, { actions.like(track) })
                FlatIcon(GrooveIcons.Queue, "Queue and sleep timer", actions::openQueue)
                FlatIcon(GrooveIcons.Users, "Listen together", { onClose(); actions.openTogether() })
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ambientColors(palette: AmbientPalette): List<Color> {
    val p = groove
    if (palette == AmbientPalette.Default) return listOf(p.bronze, p.bronzeBottom, p.satinTop)
    return listOf(Color(palette.vibrantArgb.toInt()), Color(palette.dominantArgb.toInt()), Color(palette.mutedArgb.toInt()))
}

@Composable
private fun ToggleIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    val p = groove
    Box(contentAlignment = Alignment.Center) {
        FlatIcon(icon, label, onClick, tint = if (on) p.bronzeInk else p.inkSecondary, iconSize = 21.dp)
        val dot by animateFloatAsState(if (on) 1f else 0f, spring(0.45f, 500f), label = "dot")
        Box(Modifier.align(Alignment.BottomCenter).offset(y = (-4).dp).size(4.dp).graphicsLayer { scaleX = dot; scaleY = dot }.background(p.bronzeInk, Radii.Circle))
    }
}

/** Previous/next that lunges in its direction when tapped. */
@Composable
private fun SkipButton(direction: Int, onClick: () -> Unit) {
    val p = groove
    val nudge = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(
        Modifier.size(56.dp).clayClick(strength = 0.6f, label = if (direction > 0) "Next" else "Previous") {
            onClick()
            scope.launch {
                nudge.animateTo(direction * 10f, tween(90))
                nudge.animateTo(0f, spring(0.4f, 500f))
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (direction > 0) GrooveIcons.Next else GrooveIcons.Previous,
            contentDescription = null,
            tint = p.ink,
            modifier = Modifier.size(30.dp).graphicsLayer { translationX = nudge.value * density },
        )
    }
}

@Composable
private fun SeekBlock(track: Track, state: PlayerState, position: State<Long>, live: Boolean, onSeek: (Long) -> Unit) {
    val p = groove
    val pos by position
    val dur = state.durationMs.takeIf { it > 0 } ?: track.durationMs
    Column(Modifier.padding(horizontal = 28.dp)) {
        WaveSeek(
            progress = if (dur > 0) pos / dur.toFloat() else 0f,
            onSeek = { f -> onSeek((f * dur).toLong()) },
            seed = track.id,
            height = 36.dp,
            live = if (live && state.isPlaying) state.fftBands else emptyList(),
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(formatDuration(pos), style = GrooveType.MonoNum, color = p.inkSecondary)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                androidx.compose.animation.AnimatedVisibility(state.skippedSponsorNotice != null, enter = fadeIn() + scaleIn(initialScale = 0.9f), exit = fadeOut()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(GrooveIcons.Skip, contentDescription = null, tint = p.inkSecondary, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(state.skippedSponsorNotice.orEmpty(), style = GrooveType.Small, color = p.inkSecondary, maxLines = 1)
                    }
                }
            }
            Text("−" + formatDuration((dur - pos).coerceAtLeast(0)), style = GrooveType.MonoNum, color = p.inkSecondary)
        }
    }
}

/**
 * The covers as things you can pick up: the song you're on in front, the last and next ones leaning
 * behind it. Throw the front one left for the next song, right for the one before; tap twice to like.
 */
@Composable
private fun CoverDeck(track: Track, state: PlayerState, liked: Boolean, dismissDrag: Modifier) {
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val reduced = rememberReducedMotion()
    val lamp = LocalLamp.current
    val p = groove
    val index = state.currentIndex
    // Where the deck is, counted in songs; it springs to the current one and follows your finger between.
    val at = remember { Animatable(index.toFloat()) }
    val stamp = remember { Animatable(1f) }
    val breathe by animateFloatAsState(if (state.isPlaying || reduced) 1f else 0.88f, spring(0.62f, 160f), label = "breathe")
    LaunchedEffect(index) {
        if (reduced) return@LaunchedEffect at.snapTo(index.toFloat())
        // A jump further along still arrives from the side it came from.
        if (abs(index - at.value) > 1.5f) at.snapTo(index - (if (index > at.value) 1f else -1f))
        at.animateTo(index.toFloat(), spring(0.8f, 240f))
    }
    val level = if (state.isPlaying && state.fftBands.isNotEmpty()) state.fftBands.take(6).average().toFloat() else 0f
    val beat by animateFloatAsState(if (reduced) 0f else level, spring(1f, 900f), label = "beat")
    BoxWithConstraints(Modifier.fillMaxSize().then(dismissDrag), contentAlignment = Alignment.Center) {
        val side: Dp = minOf(maxWidth - 72.dp, maxHeight - 28.dp).coerceAtMost(380.dp)
        val step = with(LocalDensity.current) { (side * 0.88f).toPx() }
        val shape = androidx.compose.foundation.shape.RoundedCornerShape(30.dp)
        val latest by androidx.compose.runtime.rememberUpdatedState(index)
        val count by androidx.compose.runtime.rememberUpdatedState(state.queue.size)
        val likedNow by androidx.compose.runtime.rememberUpdatedState(liked)
        val trackNow by androidx.compose.runtime.rememberUpdatedState(track)
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = {
                        if (!likedNow) actions.like(trackNow)
                        scope.launch { stamp.snapTo(0f); stamp.animateTo(1f, tween(900)) }
                    })
                }
                .pointerInput(step) {
                    val speed = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    var total = androidx.compose.ui.geometry.Offset.Zero
                    var from = 0f
                    fun settle() = scope.launch { at.animateTo(latest.toFloat(), spring(0.72f, 260f)) }
                    detectDragGestures(
                        onDragStart = { total = androidx.compose.ui.geometry.Offset.Zero; from = at.value; speed.resetTracking() },
                        onDragCancel = { settle() },
                        onDragEnd = {
                            if (abs(total.x) > abs(total.y)) {
                                // Where it would land if you let it fly.
                                val thrown = (total.x + speed.calculateVelocity().x * 0.14f) / step
                                when {
                                    thrown < -0.32f && latest < count - 1 -> actions.next()
                                    thrown > 0.32f && latest > 0 -> actions.previous()
                                    else -> settle()
                                }
                                // If nothing changes (the first song restarts), come back anyway.
                                scope.launch { kotlinx.coroutines.delay(700); if (abs(at.targetValue - latest) > 0.01f || abs(at.value - latest) > 0.2f) settle() }
                            } else settle()
                        },
                    ) { change, drag ->
                        total += drag
                        speed.addPosition(change.uptimeMillis, change.position)
                        if (abs(total.x) > abs(total.y)) {
                            change.consume()
                            // Nothing on that side: it resists.
                            val stuck = (total.x > 0 && latest <= 0) || (total.x < 0 && latest >= count - 1)
                            scope.launch { at.snapTo(from - total.x / step * (if (stuck) 0.22f else 1f)) }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            for (i in listOf(index - 2, index + 2, index - 1, index + 1, index)) {
                val t = if (i == index) track else state.queue.getOrNull(i) ?: continue
                // With shuffle on, what's next isn't what's next in the list.
                if (i > index && state.shuffleEnabled) continue
                androidx.compose.runtime.key(i, t.id) {
                    Box(
                        Modifier
                            .size(side)
                            .graphicsLayer {
                                val d = i - at.value
                                val far = abs(d).coerceAtMost(1f)
                                cameraDistance = 16f * density
                                translationX = d * step
                                rotationY = -d.coerceIn(-1f, 1f) * 36f + (1f - far) * lamp.value.x * 7f
                                rotationX = -(1f - far) * lamp.value.y * 7f
                                rotationZ = if (i == index) -(at.value - index) * -5f else 0f
                                val s = (1f - 0.28f * far) * (1f + (breathe + beat * 0.03f - 1f) * (1f - far))
                                scaleX = s; scaleY = s
                                alpha = (1f - (abs(d) - 0.15f).coerceAtLeast(0f) * 0.62f).coerceIn(0f, 1f)
                            },
                    ) {
                        if (i == index) {
                            // Its own colours, thrown on whatever is behind it.
                            ArtAura(t.artworkUrl, Modifier.matchParentSize().graphicsLayer { translationY = size.height * 0.07f; scaleX = 0.94f; scaleY = 0.94f }, alpha = 0.6f)
                        }
                        Art(t.artworkUrl, t.title, Modifier.fillMaxSize().glare(shape), shape)
                    }
                }
            }
            if (stamp.value < 1f) {
                val k = stamp.value
                Icon(
                    GrooveIcons.Heart, contentDescription = null, tint = p.bronzeInk,
                    modifier = Modifier.size(side * 0.4f).graphicsLayer {
                        val grow = if (k < 0.3f) 0.3f + k / 0.3f * 0.86f else 1.16f - ((k - 0.3f) * 1.4f).coerceAtMost(0.16f)
                        scaleX = grow; scaleY = grow
                        rotationZ = (1f - (k / 0.3f).coerceAtMost(1f)) * -18f
                        alpha = if (k > 0.7f) (1f - k) / 0.3f else 1f
                        translationY = -(k - 0.7f).coerceAtLeast(0f) * 90.dp.toPx()
                    },
                )
            }
        }
    }
}

@Composable
private fun VinylStage(track: Track, isPlaying: Boolean, dismissDrag: Modifier) {
    // The record slides out of its sleeve when this stage opens.
    val slide = remember { Animatable(0f) }
    LaunchedEffect(Unit) { slide.animateTo(1f, spring(0.72f, 120f)) }
    BoxWithConstraints(Modifier.fillMaxSize().then(dismissDrag), contentAlignment = Alignment.Center) {
        val side: Dp = minOf(maxWidth - 64.dp, maxHeight).coerceAtMost(350.dp)
        Art(
            track.artworkUrl,
            track.title,
            Modifier
                .size(side * 0.92f)
                .graphicsLayer {
                    translationX = -slide.value * side.toPx() * 0.2f
                    rotationZ = -5f * slide.value
                    alpha = 1f - slide.value * 0.45f
                    scaleX = 1f - slide.value * 0.08f; scaleY = scaleX
                }
                .clay(Clay.Satin, Radii.Tile),
            Radii.Tile,
        )
        VinylRecord(
            track.artworkUrl,
            track.id,
            isPlaying,
            Modifier.size(side).graphicsLayer {
                translationX = (1f - slide.value) * -side.toPx() * 0.25f + slide.value * side.toPx() * 0.05f
                rotationZ = (1f - slide.value) * -90f
            },
        )
    }
}

@Composable
private fun LyricsStage(main: MainViewModel, track: Track, position: State<Long>) {
    val p = groove
    val actions = LocalActions.current
    val lyrics by main.lyrics.collectAsStateWithLifecycle()
    val loading by main.isLyricsLoading.collectAsStateWithLifecycle()
    val translated by main.translatedLyrics.collectAsStateWithLifecycle()
    val translating by main.isTranslatingLyrics.collectAsStateWithLifecycle()
    val showTranslation by main.showLyricTranslation.collectAsStateWithLifecycle()
    var romanize by remember(track.id) { mutableStateOf(false) }
    val timing by main.lyricsTiming.collectAsStateWithLifecycle()
    var syncing by remember(track.id) { mutableStateOf(false) }
    // Meaning mode: tapping a line explains it (Groove AI) instead of seeking.
    val aiOn = com.groove.music.ui.screens.ai.rememberAiOn(main)
    var meaning by remember(track.id) { mutableStateOf(false) }
    var explain by remember(track.id) { mutableStateOf<Int?>(null) }
    // Clip mode: pick lines to send to a friend; only that part plays for them.
    var clipMode by remember(track.id) { mutableStateOf(false) }
    var sel by remember(track.id) { mutableStateOf<IntRange?>(null) }
    val textLines = remember(lyrics) {
        val l = lyrics
        when {
            l == null -> emptyList()
            l.hasSyncedLyrics -> l.syncedLines.map { it.text.trim() }
            else -> l.plainText.orEmpty().lines().filter { it.isNotBlank() }.map { it.trim() }
        }
    }
    // Lyrics are timed to the album recording; shift by the current timing fix.
    val offset = timing.offsetMs
    val lyricsPosition = remember(offset) { derivedStateOf { position.value - offset } }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ClayChip(if (translating && showTranslation) "Translating…" else "Translate", showTranslation, { main.toggleTranslateLyrics() }, height = 32.dp)
            ClayChip("Romanize", romanize, {
                romanize = !romanize
                if (romanize && translated == null && !translating) {
                    // Fetch once without turning translations on.
                    val wasShowing = main.showLyricTranslation.value
                    main.toggleTranslateLyrics()
                    if (!wasShowing) main.toggleTranslateLyrics()
                }
            }, height = 32.dp)
            ClayChip("Poster", false, actions::openPoster, height = 32.dp, icon = GrooveIcons.Image)
            if (lyrics?.hasSyncedLyrics == true) {
                ClayChip("Timing", syncing, { syncing = !syncing }, height = 32.dp, icon = GrooveIcons.Timer)
            }
            if (aiOn && textLines.count { it.isNotBlank() } > 2) {
                ClayChip("Meaning", meaning, { meaning = !meaning; explain = null; syncing = false; clipMode = false }, height = 32.dp, icon = GrooveIcons.Sparkle)
            }
            if (lyrics?.hasSyncedLyrics == true && track.sourceType == com.groove.music.domain.model.AudioSourceType.STREAM) {
                ClayChip("Clip", clipMode, { clipMode = !clipMode; sel = null; syncing = false; meaning = false }, height = 32.dp, icon = GrooveIcons.Share)
            }
        }
        if (meaning) {
            Column(Modifier.padding(horizontal = 24.dp).padding(top = 8.dp)) {
                val ex = explain
                if (ex != null) {
                    com.groove.music.ui.screens.ai.LineMeaningCard(main, track, textLines, ex, onClose = { explain = null })
                } else {
                    com.groove.music.ui.screens.ai.AboutSongCard(main, track, textLines.filter { it.isNotBlank() })
                    Text("Tap any line to see what it means.", style = GrooveType.Small, color = p.inkSecondary, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (syncing && lyrics?.hasSyncedLyrics == true) {
            LyricsTimingBar(timing, onChange = main::setLyricsOffset, onDone = { syncing = false })
            Spacer(Modifier.height(8.dp))
        }
        if (clipMode && lyrics?.hasSyncedLyrics == true) {
            val synced = lyrics?.syncedLines.orEmpty()
            val r = sel
            val clip = if (r == null) null else {
                val start = (synced[r.first].timestampMs + offset - 300).coerceAtLeast(0L)
                val end = (synced.getOrNull(r.last + 1)?.timestampMs ?: (synced[r.last].timestampMs + 5000)) + offset + 300
                GrooveSocial.Clip(start, end, synced.slice(r).map { it.text.trim().ifBlank { "♪" } }, synced.slice(r).map { (it.timestampMs + offset - start).coerceAtLeast(0L) })
            }
            ClipBar(main, track, clip, clip != null && (clip.endMs - clip.startMs > 45_000 || clip.lines.size > 8))
            Spacer(Modifier.height(8.dp))
        }
        val l = lyrics
        when {
            l == null && loading -> com.groove.music.ui.design.SkeletonLyrics()
            l == null || (l.syncedLines.isEmpty() && l.plainText.isNullOrBlank() && !l.isInstrumental) -> LyricsMessage("No lyrics for this song yet", "We'll show them here as soon as they're available.")
            l.isInstrumental -> LyricsMessage("Instrumental", "No words — just let it play.")
            l.hasSyncedLyrics -> SyncedLyrics(l, lyricsPosition, translated?.lineTranslations.takeIf { showTranslation }, translated?.romanizedLines.takeIf { romanize }, if (clipMode) sel else null) { lineMs ->
                // While fixing timing, tapping the line being sung lines them all up; otherwise it seeks.
                val idx = l.syncedLines.indexOfFirst { it.timestampMs == lineMs }
                if (clipMode && idx >= 0) {
                    val r = sel
                    sel = when {
                        r == null -> idx..idx
                        r.first == r.last && idx == r.first -> null
                        idx < r.first -> idx..r.last
                        idx > r.last -> r.first..idx
                        idx == r.first -> (r.first + 1)..r.last
                        else -> r.first..idx
                    }
                } else if (meaning && idx >= 0) explain = idx
                else if (syncing) main.setLyricsOffset(position.value - lineMs) else main.playbackController.seekTo(lineMs + offset)
            }
            else -> {
                val lines = l.plainText.orEmpty().lines().filter { it.isNotBlank() }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp)) {
                    lines.forEachIndexed { i, line ->
                        Text(
                            romanize.let { if (it) translated?.romanizedLines?.get(i) ?: line else line },
                            style = GrooveType.Lyric.copy(fontSize = 21.sp),
                            color = p.ink,
                            modifier = Modifier.then(if (meaning) Modifier.clayClick(strength = 0.1f) { explain = i } else Modifier).padding(vertical = 6.dp),
                        )
                        if (showTranslation) translated?.lineTranslations?.get(i)?.let { Text(it, style = GrooveType.BodyS, color = p.inkSecondary) }
                    }
                }
            }
        }
    }
}

/** Earlier / later nudges for the lyrics, plus where the current timing came from. */
@Composable
private fun LyricsTimingBar(timing: LyricsTiming, onChange: (Long?) -> Unit, onDone: () -> Unit) {
    val p = groove
    val off = timing.offsetMs
    val secs = String.format(java.util.Locale.US, "%.1f", kotlin.math.abs(off) / 1000f).removeSuffix(".0")
    WellBox(Modifier.padding(horizontal = 24.dp).fillMaxWidth(), shape = Radii.Card) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ClayIconButton(GrooveIcons.ChevronLeft, "Lyrics earlier", { onChange(off - 500) }, kind = Clay.Cream, size = 36.dp)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (kotlin.math.abs(off) < 50) "On time" else "Lyrics $secs s ${if (off > 0) "later" else "earlier"}",
                        style = GrooveType.Item,
                        color = p.ink,
                    )
                    Text(
                        when (timing.source) {
                            LyricsTimingSource.YOU -> "Your timing, saved for this song"
                            LyricsTimingSource.COMMUNITY -> "Timing fixed by other listeners"
                            LyricsTimingSource.AUTO -> "Shifted past the video’s intro"
                            null -> "Tap the line being sung right now"
                        },
                        style = GrooveType.Small,
                        color = p.inkSecondary,
                    )
                }
                ClayIconButton(GrooveIcons.ChevronRight, "Lyrics later", { onChange(off + 500) }, kind = Clay.Cream, size = 36.dp)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Tap the line being sung to line them all up.", style = GrooveType.Small, color = p.inkSecondary, modifier = Modifier.weight(1f))
                if (timing.source == LyricsTimingSource.YOU) {
                    Text("Reset", style = GrooveType.ItemS, color = p.bronzeInk, modifier = Modifier.clayClick(strength = 0.1f) { onChange(null) }.padding(8.dp))
                }
                Text("Done", style = GrooveType.ItemS, color = p.ink, modifier = Modifier.clayClick(strength = 0.1f) { onDone() }.padding(8.dp))
            }
        }
    }
}

@Composable
private fun LyricsMessage(title: String, body: String) {
    val p = groove
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(GrooveIcons.Lyrics, contentDescription = null, tint = p.inkMuted, modifier = Modifier.size(36.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, style = GrooveType.Section, color = p.ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(body, style = GrooveType.BodyS, color = p.inkSecondary, textAlign = TextAlign.Center)
    }
}

/**
 * Karaoke lyrics: the current line is lit and sweeps left to right with the song, lines around it
 * recede in size, opacity and focus (depth-of-field blur), and the list glides to keep it in view.
 */
@Composable
private fun SyncedLyrics(
    lyrics: LyricsData,
    position: State<Long>,
    translations: Map<Int, String>?,
    romanized: Map<Int, String>?,
    picked: IntRange? = null,
    onSeek: (Long) -> Unit,
) {
    val p = groove
    val lines = lyrics.syncedLines
    val active by remember(lines) {
        derivedStateOf {
            val pos = position.value + 250
            var idx = -1
            for (i in lines.indices) if (lines[i].timestampMs <= pos) idx = i else break
            idx
        }
    }
    val list = rememberLazyListState()
    LaunchedEffect(active) {
        if (active < 0) return@LaunchedEffect
        val viewport = list.layoutInfo.viewportSize.height
        list.animateScrollToItem(active, scrollOffset = -(viewport / 3))
    }
    LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 160.dp)) {
        itemsIndexed(lines, key = { i, l -> "${l.timestampMs}_$i" }) { i, line ->
            val distance = if (active < 0) 2 else abs(i - active)
            val isActive = i == active
            val scale by animateFloatAsState(if (isActive) 1f else 0.9f, spring(0.7f, 220f), label = "ls")
            val inPick = picked != null && i in picked
            val alpha by animateFloatAsState(if (isActive || inPick) 1f else max(0.18f, 0.62f - distance * 0.12f), tween(320), label = "la")
            val blur by animateDpAsState(if (isActive || Build.VERSION.SDK_INT < 31) 0.dp else (distance.coerceAtMost(3) * 1.1f).dp, tween(320), label = "lb")
            val text = romanized?.get(i) ?: line.text.ifBlank { "♪" }
            Column(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = scale; scaleY = scale
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                        this.alpha = alpha
                    }
                    .blur(if (inPick) 0.dp else blur)
                    .clip(Radii.Thumb)
                    .then(if (inPick) Modifier.background(p.bronze.copy(alpha = 0.22f)) else Modifier)
                    .clayClick(strength = 0.15f, haptic = false) { onSeek(line.timestampMs) }
                    .padding(vertical = 8.dp),
            ) {
                if (isActive) {
                    val next = lines.getOrNull(i + 1)?.timestampMs ?: (line.timestampMs + 4000)
                    KaraokeLine(text, line.timestampMs, next, position)
                } else {
                    Text(text, style = GrooveType.Lyric, color = p.ink)
                }
                translations?.get(i)?.let { Text(it, style = GrooveType.Body.copy(fontSize = 14.sp), color = p.inkSecondary, modifier = Modifier.padding(top = 4.dp)) }
            }
        }
    }
}

@Composable
private fun KaraokeLine(text: String, start: Long, end: Long, position: State<Long>) {
    val p = groove
    val pos by position
    val f = ((pos - start).toFloat() / (end - start).coerceAtLeast(1)).coerceIn(0f, 1f)
    val lit = p.ink
    val dim = p.ink.copy(alpha = 0.42f)
    val brush = Brush.horizontalGradient(
        0f to lit,
        (f - 0.05f).coerceIn(0f, 1f) to lit,
        (f + 0.05f).coerceIn(0f, 1f) to dim,
        1f to dim,
    )
    Text(text, style = GrooveType.Lyric.copy(brush = brush))
}
