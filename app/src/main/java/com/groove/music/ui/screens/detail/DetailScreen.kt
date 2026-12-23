package com.groove.music.ui.screens.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.domain.model.Track
import com.groove.music.ui.LocalBottomInset
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.Art
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.ClayChip
import com.groove.music.ui.design.EmptyState
import com.groove.music.ui.design.FlatIcon
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.Mosaic
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.RingProgress
import com.groove.music.ui.design.SectionHeader
import com.groove.music.ui.design.Skeleton
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.riseIn
import com.groove.music.ui.screens.accounts.AccountsViewModel
import com.groove.music.ui.screens.home.ShelfRow
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.MenuContext
import com.groove.music.ui.shell.MenuEntry
import com.groove.music.ui.shell.MoreButton
import com.groove.music.ui.shell.TrackRow
import com.groove.music.ui.shell.formatDuration
import com.groove.music.ui.shell.relativeTime

@Composable
fun DetailScreen(type: String, id: String, title: String, params: String, main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val vm: DetailViewModel = hiltViewModel()
    val accounts: AccountsViewModel = hiltViewModel()
    val state by vm.uiState.collectAsStateWithLifecycle()
    val player by main.playerState.collectAsStateWithLifecycle()
    val refreshing by accounts.refreshingPlaylistIds.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val bottom = LocalBottomInset.current
    LaunchedEffect(type, id) {
        vm.load(
            when (type) {
                "album" -> DetailTarget.AlbumTarget(id)
                "artist" -> DetailTarget.ArtistTarget(id)
                "remote_playlist" -> DetailTarget.RemotePlaylistTarget(id)
                "local_playlist" -> DetailTarget.LocalPlaylistTarget(id)
                else -> DetailTarget.CategoryTarget(title.ifBlank { "Explore" }, id, params.ifBlank { null })
            },
        )
    }
    val list = rememberLazyListState()
    val scroll by remember { derivedStateOf { if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset.toFloat() else 2000f } }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var shareLink by remember { mutableStateOf<String?>(null) }
    BackHandler(selecting) { selecting = false; selected = emptySet() }

    val tracks = state.tracks
    val totalMs = tracks.sumOf { it.durationMs }
    val streamable = tracks.filter { !it.isLocal }
    val downloaded = streamable.count { it.isDownloaded }
    val playlist = state.playlist
    val isRefreshing = playlist?.id in refreshing

    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom + if (selecting) 80.dp else 0.dp)) {
            item("hero") {
                Column(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(top = 56.dp, start = 20.dp, end = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val s = (1f - scroll / 900f).coerceIn(0.7f, 1f)
                    Box(
                        Modifier
                            .size(224.dp)
                            .graphicsLayer {
                                scaleX = s; scaleY = s
                                translationY = scroll * 0.35f
                                alpha = (1f - scroll / 700f).coerceIn(0f, 1f)
                            }
                            .clay(Clay.Satin, if (state.isCircularArtwork) Radii.Circle else Radii.Card),
                    ) {
                        if (state.isLocalPlaylist && playlist != null) {
                            Mosaic(playlist.collageArtworkUrls.ifEmpty { tracks.mapNotNull { it.artworkUrl }.distinct().take(4) }, state.title, Modifier.matchParentSize(), Radii.Card)
                        } else {
                            Art(state.artworkUrl, state.title, Modifier.matchParentSize(), if (state.isCircularArtwork) Radii.Circle else Radii.Card)
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    if (state.isLoading && state.title.isBlank()) {
                        Skeleton(Modifier.width(200.dp).height(26.dp))
                    } else {
                        Text(state.title.ifBlank { title }, style = GrooveType.TitleM.copy(fontSize = GrooveType.Title.fontSize.times(0.93f)), color = p.ink, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(6.dp))
                    val meta = listOfNotNull(
                        state.subtitle.takeIf { it.isNotBlank() },
                        "${tracks.size} songs".takeIf { tracks.isNotEmpty() },
                        formatDuration(totalMs).takeIf { totalMs > 0 }?.let { d -> d.split(":").let { if (it.size == 3) "${it[0]} h ${it[1]} min" else "${it[0]} min" } },
                    ).joinToString(" · ")
                    Text(meta, style = GrooveType.BodyS, color = p.inkSecondary, textAlign = TextAlign.Center, maxLines = 2)
                    if (type == "artist" && state.title.isNotBlank()) {
                        Spacer(Modifier.height(12.dp))
                        com.groove.music.ui.screens.social.FollowArtistButton(
                            main,
                            com.groove.music.social.GrooveSocial.Artist(id = id, name = state.title, artworkUrl = state.artworkUrl),
                        )
                    }
                    playlist?.source?.let { src ->
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(GrooveIcons.Cloud, contentDescription = null, tint = p.inkSecondary, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            val provider = src.provider.replaceFirstChar { it.uppercase() }.replace("Youtube", "YouTube")
                            val synced = playlist.lastSyncedAt.takeIf { it > 0 }?.let { " · synced ${relativeTime(it)} ago".replace("now ago", "just now") }.orEmpty()
                            Text("$provider$synced", style = GrooveType.Meta, color = p.inkSecondary)
                        }
                    }
                    state.description?.takeIf { it.isNotBlank() && !state.isLocalPlaylist }?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, style = GrooveType.Meta, color = p.inkSecondary, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (tracks.isNotEmpty() || (state.isLoading && state.extraShelves.isEmpty() && state.albums.isEmpty())) item("actions") {
                Column(Modifier.padding(horizontal = 20.dp).padding(top = 20.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ClayButton("Play all", { actions.playAll(tracks) }, Modifier.weight(1f), icon = GrooveIcons.Play, enabled = tracks.isNotEmpty())
                        ClayButton("Shuffle", { actions.playAll(tracks, shuffle = true) }, Modifier.weight(1f), kind = Clay.Cream, icon = GrooveIcons.Shuffle, enabled = tracks.isNotEmpty())
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (streamable.isNotEmpty()) {
                            Row(
                                Modifier.height(44.dp).clayClick(strength = 0.4f, label = "Download all") { main.downloadPlaylistBulk(tracks) }.padding(end = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RingProgress(downloaded / streamable.size.toFloat(), size = 32.dp) {
                                    Icon(GrooveIcons.Download, contentDescription = null, tint = p.ink, modifier = Modifier.size(15.dp))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text("$downloaded/${streamable.size}", style = GrooveType.MonoNum, color = p.inkSecondary)
                            }
                        }
                        if (playlist?.source != null) {
                            FlatIcon(GrooveIcons.Refresh, if (isRefreshing) "Updating" else "Refresh from source", { accounts.refreshPlaylist(playlist) },
                                modifier = Modifier.graphicsLayer { rotationZ = if (isRefreshing) (System.currentTimeMillis() / 4 % 360).toFloat() else 0f })
                        }
                        if (state.isLocalPlaylist && playlist != null) {
                            FlatIcon(GrooveIcons.Users, "Share and collaborate", { main.sharePlaylistToCloud(playlist.id) { shareLink = it } })
                            com.groove.music.ui.screens.ai.PublicToggle(main, playlist.id)
                        }
                        Spacer(Modifier.weight(1f))
                        if (state.duplicateCount > 0 && playlist != null) {
                            ClayChip("Clean ${state.duplicateCount} dupes", false, {
                                vm.removeDuplicatesFromPlaylist(playlist.id) { n -> actions.toast("Removed $n duplicates") }
                            })
                            Spacer(Modifier.width(8.dp))
                        }
                        if (tracks.isNotEmpty()) ClayChip("Select", selecting, { selecting = !selecting; selected = emptySet() })
                    }
                    shareLink?.let { link ->
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth().clay(Clay.Satin, Radii.Tile).padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(GrooveIcons.Link, contentDescription = null, tint = p.bronzeInk, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(link.removePrefix("https://"), style = GrooveType.BodyS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Anyone with the link can add songs", style = GrooveType.Small, color = p.inkSecondary)
                            }
                            ClayButton("Copy", {
                                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Groove playlist", link))
                                actions.toast("Link copied")
                            }, kind = Clay.Cream, size = ButtonSize.Small)
                        }
                    }
                }
            }
            if (state.isLoading && tracks.isEmpty()) {
                item("loading") {
                    com.groove.music.ui.design.SkeletonSongRows(8)
                }
            }
            state.errorMessage?.takeIf { tracks.isEmpty() && !state.isLoading }?.let {
                item("error") { EmptyState(GrooveIcons.WifiOff, "Couldn't load this", "Check your connection and try again.") }
            }
            itemsIndexed(tracks, key = { i, t -> "dt_${t.id}_$i" }) { i, t ->
                Row(Modifier.padding(horizontal = 20.dp).riseIn(i, "dt_${id}_${t.id}"), verticalAlignment = Alignment.CenterVertically) {
                    AnimatedVisibility(selecting) {
                        val on = t.id in selected
                        Box(
                            Modifier
                                .padding(end = 12.dp)
                                .size(24.dp)
                                .clayClick(strength = 0.6f, label = "Select ${t.title}") { selected = if (on) selected - t.id else selected + t.id }
                                .clay(if (on) Clay.Mocha else Clay.Well, Radii.Circle),
                            contentAlignment = Alignment.Center,
                        ) { if (on) Icon(GrooveIcons.Check, contentDescription = null, tint = p.onMocha, modifier = Modifier.size(14.dp)) }
                    }
                    TrackRow(
                        t, tracks, Modifier.weight(1f),
                        currentId = player.currentTrack?.id,
                        isPlaying = player.isPlaying,
                        context = if (state.isLocalPlaylist && state.localPlaylistId != null) MenuContext.InPlaylist(state.localPlaylistId!!) else MenuContext.General,
                        onRemoveFromPlaylist = state.localPlaylistId?.let { pid -> { vm.removeTrackFromLocalPlaylist(pid, t.id) } },
                        onClick = if (selecting) ({ selected = if (t.id in selected) selected - t.id else selected + t.id }) else null,
                    )
                }
            }
            if (state.albums.isNotEmpty()) {
                item("albums") {
                    Column(Modifier.padding(top = 24.dp)) {
                        SectionHeader("Albums and singles", Modifier.padding(horizontal = 20.dp))
                        Spacer(Modifier.height(12.dp))
                        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            itemsIndexed(state.albums, key = { i, a -> "al_${a.browseId}_$i" }) { i, a ->
                                Column(Modifier.width(140.dp).riseIn(i, "al_${a.browseId}").clayClick(strength = 0.4f) { actions.openAlbum(a.browseId) }) {
                                    Art(a.artworkUrl, a.title, Modifier.fillMaxWidth().aspectRatio(1f).clay(Clay.Satin, Radii.Tile), Radii.Tile)
                                    Spacer(Modifier.height(8.dp))
                                    Text(a.title, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(listOfNotNull(a.year, "Album").joinToString(" · "), style = GrooveType.Meta, color = p.inkSecondary)
                                }
                            }
                        }
                    }
                }
            }
            state.extraShelves.forEachIndexed { i, shelf -> item("xs_$i") { ShelfRow(shelf, Modifier.padding(top = 24.dp)) } }
        }

        // Top bar: back + collapsing title + options.
        val titleIn by animateFloatAsState(if (scroll > 520f) 1f else 0f, spring(0.9f, 400f), label = "title_in")
        Row(
            Modifier
                .fillMaxWidth()
                .background(p.ground.copy(alpha = titleIn * 0.94f))
                .statusBarsPadding()
                .padding(horizontal = 8.dp)
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FlatIcon(GrooveIcons.ChevronLeft, "Back", actions::back)
            Text(
                state.title,
                style = GrooveType.Item,
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).graphicsLayer { alpha = titleIn; translationY = (1f - titleIn) * 12.dp.toPx() },
            )
            if (tracks.isNotEmpty()) {
                MoreButton(
                    buildList {
                        add(MenuEntry("Download all", GrooveIcons.Download) { main.downloadPlaylistBulk(tracks) })
                        add(MenuEntry("Add all to queue", GrooveIcons.Queue) { tracks.forEach { actions.player.addToQueue(it) }; actions.toast("Added ${tracks.size} songs to the queue") })
                        if (!state.isLocalPlaylist) add(MenuEntry("Save as playlist", GrooveIcons.Add) {
                            actions.main.createPlaylistWithTrack(state.title, tracks.first())
                            actions.toast("Saved. Add the rest from Select.")
                        })
                    },
                    "Playlist options",
                )
            }
        }

        // Selection bar.
        AnimatedVisibility(
            selecting,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(spring(0.7f, 380f)) { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            val chosen: List<Track> = tracks.filter { it.id in selected }
            Row(
                Modifier
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 16.dp)
                    .fillMaxWidth()
                    .height(64.dp)
                    .clay(Clay.Mocha, Radii.Pill)
                    .padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${chosen.size} selected", style = GrooveType.Item, color = p.onMocha, modifier = Modifier.weight(1f))
                FlatIcon(GrooveIcons.Heart, "Like selected", { chosen.filter { !it.isLiked }.forEach(actions::like); actions.toast("Liked ${chosen.size} songs") }, tint = p.onMocha, enabled = chosen.isNotEmpty())
                FlatIcon(GrooveIcons.ThumbDown, "Dislike selected", { chosen.filter { !it.isDisliked }.forEach(actions::dislike) }, tint = p.onMocha, enabled = chosen.isNotEmpty())
                FlatIcon(GrooveIcons.Queue, "Queue selected", { chosen.forEach { actions.player.addToQueue(it) }; actions.toast("Queued ${chosen.size} songs") }, tint = p.onMocha, enabled = chosen.isNotEmpty())
                FlatIcon(GrooveIcons.Download, "Download selected", { main.downloadPlaylistBulk(chosen) }, tint = p.onMocha, enabled = chosen.isNotEmpty())
                FlatIcon(GrooveIcons.Close, "Exit selection", { selecting = false; selected = emptySet() }, tint = p.onMocha)
            }
        }
    }
}
