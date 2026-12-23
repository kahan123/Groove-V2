package com.groove.music.lab.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.groove.music.domain.model.AmbientPalette
import com.groove.music.domain.model.RepeatMode
import com.groove.music.lab.LabRoutes
import com.groove.music.lab.LabSendPayload
import com.groove.music.lab.LocalLabActions
import com.groove.music.lab.design.GrooveDiscButton
import com.groove.music.lab.design.GrooveGlyphs
import com.groove.music.lab.design.GrooveWaveScrubber
import com.groove.music.lab.design.LabArt
import com.groove.music.lab.design.LabEqBars
import com.groove.music.lab.design.LabIconButton
import com.groove.music.lab.design.LabMotion
import com.groove.music.lab.design.LabRadii
import com.groove.music.lab.design.LabSegmented
import com.groove.music.lab.design.LabSheet
import com.groove.music.lab.design.LabType
import com.groove.music.lab.design.formatTime
import com.groove.music.lab.design.lab
import com.groove.music.lab.design.labPress
import com.groove.music.lab.design.labRowPress
import com.groove.music.social.GrooveSocial
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.screens.player.MusicVideoStage
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun LabPlayerScreen(main: MainViewModel, visible: Boolean, onClose: () -> Unit) {
    val player by main.playerState.collectAsState()
    val lyrics by main.lyrics.collectAsState()
    val lyricsLoading by main.isLyricsLoading.collectAsState()
    val videoMode by main.videoMode.collectAsState()
    val track = player.currentTrack
    val p = lab
    val actions = LocalLabActions.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var showLyrics by remember { mutableStateOf(false) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubPos by remember { mutableFloatStateOf(0f) }
    val dragY = remember { Animatable(0f) }
    val artDragX = remember { Animatable(0f) }
    val dismissPx = with(density) { 140.dp.toPx() }
    val swipePx = with(density) { 72.dp.toPx() }

    LaunchedEffect(visible) { if (visible) dragY.snapTo(0f) }
    BackHandler(visible) { if (showLyrics) showLyrics = false else onClose() }

    AnimatedVisibility(
        visible = visible && track != null,
        enter = slideInVertically(tween(320, easing = LabMotion.SilkEase)) { it },
        exit = slideOutVertically(tween(260, easing = LabMotion.SilkEase)) { it },
    ) {
        val t = track ?: return@AnimatedVisibility
        val albumName = t.album
        val artistId = t.artistId
        val pal = player.ambientPalette
        val rawGlow = if (pal == AmbientPalette.Default) p.ambientDefault else Color(pal.vibrantArgb)
        val glowTop by animateColorAsState(rawGlow.copy(alpha = if (p.isDark) 0.62f else 0.28f), tween(650), label = "plGlow")
        val glowMid by animateColorAsState(rawGlow.copy(alpha = if (p.isDark) 0.22f else 0.10f), tween(650), label = "plGlowMid")
        val artScale by animateFloatAsState(if (player.isPlaying) 1f else 0.89f, tween(320, easing = LabMotion.SilkEase), label = "artScale")

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { translationY = dragY.value.coerceAtLeast(0f) }
                .background(p.canvas)
                .background(Brush.verticalGradient(listOf(glowTop, glowMid, p.canvas)))
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            scope.launch {
                                if (dragY.value > dismissPx) onClose()
                                else dragY.animateTo(0f, tween(240, easing = LabMotion.SilkEase))
                            }
                        },
                        onDragCancel = { scope.launch { dragY.animateTo(0f, tween(240, easing = LabMotion.SilkEase)) } },
                    ) { _, dy ->
                        if (!showLyrics) scope.launch { dragY.snapTo((dragY.value + dy).coerceAtLeast(0f)) }
                    }
                },
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp),
            ) {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(width = 36.dp, height = 4.dp).clip(LabRadii.Pill).background(p.ink.copy(alpha = 0.26f)))
                }

                Row(Modifier.fillMaxWidth().height(50.dp), verticalAlignment = Alignment.CenterVertically) {
                    LabIconButton(GrooveGlyphs.DownChevron, "Collapse", onClose, size = 38.dp, iconSize = 22.dp, tint = p.ink.copy(0.86f))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        if (!showLyrics && !t.isLocal) {
                            Box(Modifier.width(138.dp)) {
                                LabSegmented(
                                    options = listOf("Song", "Video"),
                                    selectedIndex = if (videoMode) 1 else 0,
                                    onSelect = { idx -> main.setVideoMode(idx == 1) },
                                    height = 30.dp,
                                    subtle = p.isDark,
                                )
                            }
                        } else if (!albumName.isNullOrBlank()) {
                            Text(albumName, style = LabType.Meta.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = p.inkSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    LabIconButton(GrooveGlyphs.More, "More", { actions.openTrackMenu(t) }, size = 38.dp, iconSize = 22.dp, tint = p.ink.copy(0.86f))
                }

                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    AnimatedContent(
                        targetState = when {
                            showLyrics -> "lyrics"
                            !t.isLocal && videoMode -> "video"
                            else -> "art"
                        },
                        transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(160)) },
                        label = "playerStage",
                    ) { stage ->
                        when (stage) {
                            "lyrics" -> {
                                val lines = lyrics?.syncedLines.orEmpty()
                                val activeIdx = lines.indexOfLast { it.timestampMs <= player.positionMs + 200L }.coerceAtLeast(0)
                                val listState = rememberLazyListState()
                                LaunchedEffect(activeIdx) {
                                    if (activeIdx in lines.indices) listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
                                }
                                when {
                                    lyricsLoading -> CircularProgressIndicator(strokeWidth = 2.dp, color = p.ink)
                                    lines.isEmpty() -> {
                                        val plain = lyrics?.plainText
                                        if (!plain.isNullOrBlank()) {
                                            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 24.dp)) {
                                                item { Text(plain, style = LabType.Body.copy(fontSize = 19.sp, lineHeight = 32.sp), color = p.ink.copy(0.88f), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
                                            }
                                        } else {
                                            Text("No lyrics available for this song.", style = LabType.Body, color = p.inkSub, textAlign = TextAlign.Center)
                                        }
                                    }
                                    else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 48.dp)) {
                                        itemsIndexed(lines) { idx, line ->
                                            val isNow = idx == activeIdx
                                            Text(
                                                line.text,
                                                style = LabType.TitleS.copy(fontSize = if (isNow) 25.sp else 20.sp, lineHeight = 32.sp, fontWeight = if (isNow) FontWeight.Bold else FontWeight.Medium),
                                                color = if (isNow) p.ink else p.ink.copy(alpha = 0.30f),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .labRowPress { main.playbackController.seekTo(line.timestampMs) }
                                                    .padding(vertical = 10.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            "video" -> {
                                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
                                    MusicVideoStage(main, t, rememberUpdatedState(player.positionMs), player.isPlaying, Modifier.fillMaxSize())
                                }
                            }
                            else -> {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1f)
                                        .graphicsLayer {
                                            scaleX = artScale
                                            scaleY = artScale
                                            translationX = artDragX.value * 0.45f
                                        }
                                        .pointerInput(t.id) {
                                            detectDragGestures(
                                                onDragEnd = {
                                                    val dx = artDragX.value
                                                    scope.launch {
                                                        if (abs(dx) > swipePx) {
                                                            if (dx < 0) main.playbackController.skipToNext()
                                                            else main.playbackController.skipToPrevious()
                                                        }
                                                        artDragX.animateTo(0f, LabMotion.crisp())
                                                    }
                                                },
                                                onDragCancel = { scope.launch { artDragX.animateTo(0f, LabMotion.crisp()) } },
                                            ) { change, amt ->
                                                change.consume()
                                                scope.launch { artDragX.snapTo(artDragX.value + amt.x) }
                                            }
                                        }
                                        .shadow(28.dp, RoundedCornerShape(14.dp), ambientColor = Color.Black.copy(0.6f), spotColor = Color.Black.copy(0.6f))
                                        .clip(RoundedCornerShape(14.dp)),
                                ) {
                                    LabArt(t.artworkUrl, t.id, Modifier.fillMaxSize(), RoundedCornerShape(14.dp))
                                }
                            }
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.title, style = LabType.TitleS.copy(fontSize = 23.sp), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            t.artist,
                            style = LabType.Body,
                            color = p.inkSub,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.labPress {
                                if (!artistId.isNullOrBlank()) {
                                    onClose()
                                    actions.openArtist(artistId, t.artist)
                                }
                            },
                        )
                    }
                    LabIconButton(
                        GrooveGlyphs.Dislike,
                        "Dislike",
                        { main.toggleDislike(t) },
                        size = 40.dp,
                        iconSize = 20.dp,
                        tint = if (t.isDisliked) p.warn else p.inkSub,
                        haptic = true,
                    )
                    LabIconButton(
                        if (t.isLiked) GrooveGlyphs.HeartActive else GrooveGlyphs.HeartIdle,
                        "Like",
                        { main.toggleLike(t) },
                        size = 42.dp,
                        iconSize = 23.dp,
                        tint = if (t.isLiked) p.accent else p.ink,
                        haptic = true,
                    )
                }

                Spacer(Modifier.height(10.dp))

                val dur = player.durationMs.coerceAtLeast(1L).toFloat()
                val shown = if (scrubbing) scrubPos else (player.positionMs.toFloat() / dur).coerceIn(0f, 1f)
                GrooveWaveScrubber(
                    trackId = t.id,
                    value = shown,
                    durationMs = player.durationMs,
                    onValueChange = { scrubbing = true; scrubPos = it },
                    onValueChangeFinished = {
                        main.playbackController.seekTo((scrubPos * dur).toLong())
                        scrubbing = false
                    },
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(formatTime(if (scrubbing) (scrubPos * dur).toLong() else player.positionMs), style = LabType.Time, color = p.inkSub)
                    Spacer(Modifier.weight(1f))
                    Text(formatTime(player.durationMs), style = LabType.Time, color = p.inkMuted)
                }

                Spacer(Modifier.height(14.dp))

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    LabIconButton(GrooveGlyphs.Shuffle, "Shuffle", { main.playbackController.toggleShuffle() }, size = 44.dp, iconSize = 22.dp, tint = if (player.shuffleEnabled) p.ink else p.ink.copy(0.62f), haptic = true)
                    LabIconButton(GrooveGlyphs.Prev, "Previous", { main.playbackController.skipToPrevious() }, size = 50.dp, iconSize = 28.dp, haptic = true)
                    GrooveDiscButton(
                        isPlaying = player.isPlaying,
                        isBuffering = player.isBuffering,
                        size = 68.dp,
                        onClick = { main.playbackController.togglePlayPause() },
                    )
                    LabIconButton(GrooveGlyphs.Next, "Next", { main.playbackController.skipToNext() }, size = 50.dp, iconSize = 28.dp, haptic = true)
                    LabIconButton(
                        if (player.repeatMode == RepeatMode.ONE) GrooveGlyphs.RepeatOne else GrooveGlyphs.Repeat,
                        "Repeat",
                        { main.playbackController.cycleRepeatMode() },
                        size = 44.dp,
                        iconSize = 22.dp,
                        tint = if (player.repeatMode != RepeatMode.OFF) p.ink else p.ink.copy(0.62f),
                        haptic = true,
                    )
                }

                Spacer(Modifier.height(16.dp))

                Row(
                    Modifier.fillMaxWidth().padding(bottom = 14.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LabIconButton(GrooveGlyphs.Lyrics, "Lyrics", { showLyrics = !showLyrics }, size = 44.dp, iconSize = 22.dp, tint = if (showLyrics) p.ink else p.ink.copy(0.74f), haptic = true)
                    LabIconButton(GrooveGlyphs.Queue, "Queue", { actions.openQueue() }, size = 44.dp, iconSize = 22.dp, tint = p.ink.copy(0.74f))
                    LabIconButton(GrooveGlyphs.AcousticBars, "Sound", { onClose(); actions.navigate(LabRoutes.Sound) }, size = 44.dp, iconSize = 22.dp, tint = p.ink.copy(0.74f))
                    LabIconButton(GrooveGlyphs.Send, "Share", {
                        val lines = lyrics?.syncedLines.orEmpty().filter { it.timestampMs >= player.positionMs - 1000 && it.timestampMs <= player.positionMs + 15_000 }.take(4).map { it.text }
                        if (showLyrics && lines.isNotEmpty()) {
                            actions.openSend(LabSendPayload.Clip(t, GrooveSocial.Clip(player.positionMs, (player.positionMs + 15_000).coerceAtMost(player.durationMs.coerceAtLeast(player.positionMs + 5_000)), lines), "Lyric clip from"))
                        } else {
                            actions.openSend(LabSendPayload.Song(t))
                        }
                    }, size = 44.dp, iconSize = 21.dp, tint = p.ink.copy(0.74f))
                }
            }
        }
    }
}

@Composable
fun LabQueueSheet(main: MainViewModel, onDismiss: () -> Unit) {
    val p = lab
    val actions = LocalLabActions.current
    val player by main.playerState.collectAsState()
    val queue = player.queue
    LabSheet(onDismiss) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Up Next", style = LabType.Section, color = p.ink)
                Text("${queue.size} songs", style = LabType.Meta, color = p.inkSub)
            }
            if (queue.size > 1) {
                Text(
                    "Clear",
                    style = LabType.Label,
                    color = p.inkSub,
                    modifier = Modifier.labRowPress { main.playbackController.clearUpcomingQueue(); actions.notify("Cleared upcoming queue") }.padding(8.dp),
                )
            }
        }
        LazyColumn(Modifier.fillMaxWidth().height(380.dp)) {
            itemsIndexed(queue, key = { i, t -> "q_${t.id}_$i" }) { idx, track ->
                val isCur = idx == player.currentIndex
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .labRowPress { main.playbackController.jumpToQueueIndex(idx) }
                        .padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isCur) LabEqBars(player.isPlaying, p.ink, Modifier.size(16.dp))
                    else LabArt(track.artworkUrl, track.id, Modifier.size(40.dp), LabRadii.Thumb)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(track.title, style = LabType.Row, color = if (isCur) p.ink else p.ink.copy(0.92f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.artist, style = LabType.Meta, color = p.inkSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!isCur) {
                        LabIconButton(GrooveGlyphs.Close, "Remove", {
                            main.playbackController.removeQueueItem(idx)
                            actions.toast("Removed ${track.title}", "Undo") {
                                main.playbackController.addToQueue(track)
                            }
                        }, size = 34.dp, iconSize = 15.dp, tint = p.inkMuted)
                    }
                }
            }
        }
    }
}
