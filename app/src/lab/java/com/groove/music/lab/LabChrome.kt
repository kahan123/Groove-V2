package com.groove.music.lab

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.groove.music.domain.model.AmbientPalette
import com.groove.music.domain.model.PlayerState
import com.groove.music.domain.model.Track
import com.groove.music.lab.design.GrooveGlyphs
import com.groove.music.lab.design.LabArt
import com.groove.music.lab.design.LabAvatar
import com.groove.music.lab.design.LabBtnKind
import com.groove.music.lab.design.LabButton
import com.groove.music.lab.design.LabEmptyState
import com.groove.music.lab.design.LabField
import com.groove.music.lab.design.LabIconButton
import com.groove.music.lab.design.LabListRow
import com.groove.music.lab.design.LabMotion
import com.groove.music.lab.design.LabPlaylistCover
import com.groove.music.lab.design.LabRadii
import com.groove.music.lab.design.LabSheet
import com.groove.music.lab.design.LabSkeleton
import com.groove.music.lab.design.LabType
import com.groove.music.lab.design.lab
import com.groove.music.lab.design.labPress
import com.groove.music.lab.design.labRowPress
import com.groove.music.ui.MainViewModel
import kotlinx.coroutines.launch
import kotlin.math.abs

private data class LabDockTab(
    val route: String,
    val label: String,
    val activeIcon: ImageVector,
    val idleIcon: ImageVector,
)

private val LabTabs = listOf(
    LabDockTab(LabRoutes.Home, "Home", GrooveGlyphs.HomeActive, GrooveGlyphs.HomeIdle),
    LabDockTab(LabRoutes.Search, "Search", GrooveGlyphs.SearchActive, GrooveGlyphs.SearchIdle),
    LabDockTab(LabRoutes.Hooks, "Hooks", GrooveGlyphs.HooksActive, GrooveGlyphs.HooksIdle),
    LabDockTab(LabRoutes.Library, "Library", GrooveGlyphs.CrateActive, GrooveGlyphs.CrateIdle),
)

/**
 * Immaculate quiet translucent tab bar — custom icons, subtle active dot, zero flashy bars.
 */
@Composable
fun LabDock(selectedRoute: String?, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val p = lab
    val haptics = LocalHapticFeedback.current

    Column(modifier.fillMaxWidth().background(p.tabBar)) {
        HorizontalDivider(thickness = 0.5.dp, color = p.divider)
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LabTabs.forEach { tab ->
                val selected = tab.route == selectedRoute
                val tint by animateColorAsState(if (selected) p.ink else p.inkMuted, tween(140), label = "tabTint")
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .labRowPress(label = tab.label) {
                            if (!selected) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(tab.route)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(if (selected) tab.activeIcon else tab.idleIcon, contentDescription = tab.label, tint = tint, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.height(3.dp))
                    Text(
                        tab.label,
                        style = LabType.Micro.copy(fontSize = 10.5.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                        color = tint,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    Box(Modifier.size(3.5.dp).clip(CircleShape).background(if (selected) p.ink else Color.Transparent))
                }
            }
        }
    }
}

/**
 * Clean floating mini-player softly tinted by current album art — zero bitmap noise or toy discs.
 */
@Composable
fun LabMiniPlayer(
    state: PlayerState,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onLike: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.currentTrack ?: return
    val p = lab
    val pal = state.ambientPalette
    val targetBg = if (pal == AmbientPalette.Default) {
        p.surface2
    } else if (p.isDark) {
        lerp(p.surface1, Color(pal.vibrantArgb), 0.30f)
    } else {
        lerp(p.surface1, Color(pal.vibrantArgb), 0.14f)
    }
    val bg by animateColorAsState(targetBg, tween(450), label = "miniBg")
    val dragX = remember { Animatable(0f) }
    val dragY = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val threshold = with(LocalDensity.current) { 64.dp.toPx() }
    val progress = if (state.durationMs > 0L) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f

    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .height(58.dp)
            .graphicsLayer {
                translationX = dragX.value * 0.35f
                translationY = (dragY.value * 0.25f).coerceAtMost(0f)
            }
            .pointerInput(track.id) {
                detectDragGestures(
                    onDragEnd = {
                        val dx = dragX.value
                        val dy = dragY.value
                        scope.launch {
                            when {
                                dy < -threshold -> {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpen()
                                }
                                abs(dx) > threshold && abs(dx) > abs(dy) -> {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (dx < 0) onNext() else onPrevious()
                                }
                            }
                            launch { dragX.animateTo(0f, LabMotion.crisp()) }
                            launch { dragY.animateTo(0f, LabMotion.crisp()) }
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            launch { dragX.animateTo(0f, LabMotion.crisp()) }
                            launch { dragY.animateTo(0f, LabMotion.crisp()) }
                        }
                    },
                ) { change, amount ->
                    change.consume()
                    scope.launch {
                        dragX.snapTo(dragX.value + amount.x)
                        dragY.snapTo((dragY.value + amount.y).coerceAtMost(0f))
                    }
                }
            }
            .shadow(16.dp, RoundedCornerShape(12.dp), ambientColor = Color.Black.copy(0.5f), spotColor = Color.Black.copy(0.5f))
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .labRowPress(label = "Open player", onClick = onOpen),
    ) {
        Row(
            Modifier.fillMaxSize().padding(start = 9.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LabArt(track.artworkUrl, track.id, Modifier.size(42.dp), RoundedCornerShape(7.dp))
            Spacer(Modifier.width(12.dp))
            AnimatedContent(
                targetState = track,
                transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(100)) },
                modifier = Modifier.weight(1f),
                label = "miniMeta",
            ) { t ->
                Column {
                    Text(t.title, style = LabType.RowBold.copy(fontSize = 14.sp), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t.artist, style = LabType.Meta.copy(fontSize = 12.sp), color = if (p.isDark) Color.White.copy(0.68f) else p.inkSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            LabIconButton(
                icon = if (track.isLiked) GrooveGlyphs.HeartActive else GrooveGlyphs.HeartIdle,
                label = if (track.isLiked) "Unlike" else "Like",
                onClick = onLike,
                size = 36.dp,
                iconSize = 18.dp,
                tint = if (track.isLiked) p.accent else p.inkSub,
                haptic = true,
            )
            LabIconButton(
                icon = if (state.isPlaying) GrooveGlyphs.Pause else GrooveGlyphs.Play,
                label = if (state.isPlaying) "Pause" else "Play",
                onClick = onToggle,
                size = 38.dp,
                iconSize = 20.dp,
                tint = p.ink,
                haptic = true,
            )
            LabIconButton(
                icon = GrooveGlyphs.Next,
                label = "Next",
                onClick = onNext,
                size = 34.dp,
                iconSize = 18.dp,
                tint = p.ink.copy(0.82f),
                haptic = true,
            )
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp).background(p.ink.copy(0.12f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(p.ink))
        }
    }
}

@Composable
fun LabToastHost(state: LabToastState, modifier: Modifier = Modifier) {
    val item = state.current
    val p = lab
    LaunchedEffect(item?.id) { state.autoDismissLoop() }
    AnimatedVisibility(
        visible = item != null,
        enter = slideInVertically(tween(180, easing = LabMotion.SilkEase)) { it / 2 } + fadeIn(tween(140)),
        exit = slideOutVertically(tween(150)) { it / 2 } + fadeOut(tween(120)),
        modifier = modifier.padding(horizontal = 12.dp),
    ) {
        val current = item ?: return@AnimatedVisibility
        Row(
            Modifier
                .fillMaxWidth()
                .shadow(12.dp, LabRadii.Control)
                .clip(LabRadii.Control)
                .background(p.chalk)
                .padding(horizontal = 15.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(current.message, style = LabType.Label.copy(fontSize = 13.5.sp), color = p.onChalk, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (current.actionLabel != null && current.onAction != null) {
                Spacer(Modifier.width(12.dp))
                Text(
                    current.actionLabel,
                    style = LabType.Label.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                    color = p.accent,
                    modifier = Modifier
                        .clip(LabRadii.Thumb)
                        .labPress {
                            current.onAction.invoke()
                            state.dismiss()
                        }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
fun LabTrackSheet(main: MainViewModel, track: Track, onDismiss: () -> Unit) {
    val p = lab
    val actions = LocalLabActions.current
    val dlIds by main.downloadedTrackIds.collectAsState()
    val isDl = track.id in dlIds
    val artistId = track.artistId
    LabSheet(onDismiss) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            LabArt(track.artworkUrl, track.id, Modifier.size(50.dp), LabRadii.Thumb)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, style = LabType.RowBold, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = LabType.Meta, color = p.inkSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HorizontalDivider(color = p.divider, thickness = 0.5.dp, modifier = Modifier.padding(vertical = 8.dp))
        LabListRow(
            if (track.isLiked) GrooveGlyphs.HeartActive else GrooveGlyphs.HeartIdle,
            if (track.isLiked) "Remove from Liked Songs" else "Save to Liked Songs",
            tint = if (track.isLiked) p.accent else p.ink,
            onClick = { main.toggleLike(track); actions.notify(if (track.isLiked) "Removed from Liked" else "Saved to Liked"); onDismiss() },
        )
        LabListRow(GrooveGlyphs.Queue, "Play next", tint = p.ink, onClick = { main.playbackController.playNext(track); actions.notify("Playing next"); onDismiss() })
        LabListRow(GrooveGlyphs.Plus, "Add to queue", tint = p.ink, onClick = { main.playbackController.addToQueue(track); actions.notify("Added to queue"); onDismiss() })
        LabListRow(GrooveGlyphs.CrateIdle, "Add to playlist", tint = p.ink, onClick = { onDismiss(); actions.openAddToPlaylist(track) })
        LabListRow(GrooveGlyphs.Send, "Send to a friend", tint = p.ink, onClick = { onDismiss(); actions.openSend(LabSendPayload.Song(track)) })
        LabListRow(GrooveGlyphs.Radio, "Start song radio", tint = p.ink, onClick = { main.playbackController.startTrackRadio(track); actions.notify("Radio started"); onDismiss() })
        if (!track.isLocal) {
            LabListRow(
                if (isDl) GrooveGlyphs.Downloaded else GrooveGlyphs.Download,
                if (isDl) "Remove download" else "Download offline",
                tint = p.ink,
                onClick = { main.downloadToggle(track); actions.notify(if (isDl) "Removed download" else "Downloading…"); onDismiss() },
            )
        }
        if (!artistId.isNullOrBlank()) {
            LabListRow(Icons.Rounded.Person, "Go to artist", subtitle = track.artist, tint = p.ink, onClick = { onDismiss(); actions.openArtist(artistId, track.artist) })
        }
        LabListRow(
            GrooveGlyphs.Dislike,
            if (track.isDisliked) "Undo dislike" else "Don't recommend this",
            tint = p.inkSub,
            onClick = { main.toggleDislike(track); actions.notify(if (track.isDisliked) "Restored" else "Hidden from smart queue"); onDismiss() },
        )
    }
}

@Composable
fun LabAddToPlaylistSheet(main: MainViewModel, track: Track, onDismiss: () -> Unit) {
    val p = lab
    val actions = LocalLabActions.current
    val playlists by main.playlists.collectAsState()
    var name by remember { mutableStateOf("") }
    LabSheet(onDismiss) {
        Text("Add to playlist", style = LabType.Section, color = p.ink, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            LabField(name, { name = it }, "New playlist name", Modifier.weight(1f), clearable = true)
            Spacer(Modifier.width(10.dp))
            LabButton("Create", {
                val clean = name.trim()
                if (clean.isNotEmpty()) {
                    main.createPlaylistWithTrack(clean, track)
                    actions.notify("Created \"$clean\"")
                    onDismiss()
                }
            }, kind = LabBtnKind.Chalk, height = 44.dp, enabled = name.trim().isNotEmpty())
        }
        if (playlists.isEmpty()) {
            Text("No playlists yet.", style = LabType.Meta, color = p.inkMuted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp))
        } else {
            playlists.forEach { pl ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .labRowPress {
                            main.addTrackToPlaylist(pl.id, track)
                            actions.notify("Added to ${pl.name}")
                            onDismiss()
                        }
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LabPlaylistCover(pl, Modifier.size(42.dp), LabRadii.Thumb)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(pl.name, style = LabType.Row, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${pl.tracks.size} songs", style = LabType.Meta, color = p.inkMuted)
                    }
                    Icon(GrooveGlyphs.Plus, contentDescription = null, tint = p.inkSub, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
fun LabSendSheet(main: MainViewModel, payload: LabSendPayload, onDismiss: () -> Unit) {
    val p = lab
    val actions = LocalLabActions.current
    val scope = rememberCoroutineScope()
    val overview by main.social.friendsFlow.collectAsState()
    var note by remember { mutableStateOf("") }
    var sentIds by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(Unit) { runCatching { main.social.friends() } }
    val title = when (payload) {
        is LabSendPayload.Song -> payload.track.title
        is LabSendPayload.PlaylistItem -> payload.playlist.name
        is LabSendPayload.Clip -> "${payload.label} ${payload.track.title}"
    }
    LabSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text("Send to friend", style = LabType.Section, color = p.ink)
            Text(title, style = LabType.Meta, color = p.inkSub, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.height(12.dp))
            LabField(note, { note = it }, "Add a note (optional)", Modifier.fillMaxWidth(), clearable = true)
        }
        Spacer(Modifier.height(10.dp))
        val friends = overview?.friends
        when {
            friends == null -> Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(3) { LabSkeleton(Modifier.fillMaxWidth().height(52.dp)) }
            }
            friends.isEmpty() -> LabEmptyState(Icons.Rounded.Person, "No friends yet", "Add friends in Social to share songs directly.")
            else -> friends.forEach { f ->
                val done = f.id in sentIds
                Row(
                    Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LabAvatar(f.username, size = 40.dp, online = f.online)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.username, style = LabType.Row, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(f.nowPlaying?.title?.let { "Playing $it" } ?: if (f.online) "Online" else "Offline", style = LabType.Meta, color = if (f.nowPlaying != null) p.live else p.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    LabButton(
                        text = if (done) "Sent" else "Send",
                        icon = if (done) Icons.Rounded.Check else GrooveGlyphs.Send,
                        kind = if (done) LabBtnKind.Subtle else LabBtnKind.Chalk,
                        height = 36.dp,
                        enabled = !done,
                        onClick = {
                            scope.launch {
                                runCatching {
                                    when (payload) {
                                        is LabSendPayload.Song -> main.social.sendSong(f.id, payload.track, note)
                                        is LabSendPayload.PlaylistItem -> main.social.sendPlaylist(f.id, payload.playlist, note)
                                        is LabSendPayload.Clip -> main.social.sendClip(f.id, payload.track, payload.clip, note)
                                    }
                                }.onSuccess {
                                    sentIds = sentIds + f.id
                                }.onFailure {
                                    actions.notify(it.message ?: "Couldn't send")
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}
