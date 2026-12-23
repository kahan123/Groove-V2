package com.groove.music.lab.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.domain.model.LibraryFilter
import com.groove.music.domain.model.LibrarySortOrder
import com.groove.music.lab.LocalLabActions
import com.groove.music.lab.LocalLabBottomInset
import com.groove.music.lab.design.GrooveCrateCover
import com.groove.music.lab.design.GrooveGlyphs
import com.groove.music.lab.design.LabArt
import com.groove.music.lab.design.LabBtnKind
import com.groove.music.lab.design.LabButton
import com.groove.music.lab.design.LabChip
import com.groove.music.lab.design.LabEmptyState
import com.groove.music.lab.design.LabField
import com.groove.music.lab.design.LabIconButton
import com.groove.music.lab.design.LabPlaylistCover
import com.groove.music.lab.design.LabRadii
import com.groove.music.lab.design.LabSheet
import com.groove.music.lab.design.LabTrackRow
import com.groove.music.lab.design.LabType
import com.groove.music.lab.design.lab
import com.groove.music.lab.design.labPress
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.screens.library.LibraryViewModel

@Composable
fun LabLibraryScreen(vm: LibraryViewModel, main: MainViewModel) {
    val p = lab
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val state by vm.uiState.collectAsStateWithLifecycle()
    val player by main.playerState.collectAsStateWithLifecycle()
    val artists by main.social.followedArtistsFlow.collectAsState()
    var showCreate by remember { mutableStateOf(false) }
    var showArtists by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { runCatching { main.social.followedArtists() } }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().height(58.dp).padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Library", style = LabType.Title, color = p.ink, modifier = Modifier.weight(1f))
            LabIconButton(GrooveGlyphs.Link, "Import playlist", { actions.openImport("link") }, size = 40.dp, tint = p.brass)
            LabIconButton(GrooveGlyphs.Plus, "New playlist", { showCreate = true }, size = 40.dp, tint = p.ink, haptic = true)
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { LabChip("Playlists", !showArtists && state.selectedFilter == LibraryFilter.PLAYLISTS, { showArtists = false; vm.selectFilter(LibraryFilter.PLAYLISTS) }) }
            item { LabChip("Liked", !showArtists && state.selectedFilter == LibraryFilter.LIKED_SONGS, { showArtists = false; vm.selectFilter(LibraryFilter.LIKED_SONGS) }) }
            item { LabChip("Downloads", !showArtists && state.selectedFilter == LibraryFilter.DOWNLOADS, { showArtists = false; vm.selectFilter(LibraryFilter.DOWNLOADS) }) }
            item { LabChip("On Repeat", !showArtists && state.selectedFilter == LibraryFilter.ON_REPEAT, { showArtists = false; vm.selectFilter(LibraryFilter.ON_REPEAT) }) }
            item { LabChip("Local", !showArtists && state.selectedFilter == LibraryFilter.LOCAL_FILES, { showArtists = false; vm.selectFilter(LibraryFilter.LOCAL_FILES) }) }
            item { LabChip("Artists", showArtists, { showArtists = true }) }
        }

        if (!showArtists) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    when (state.selectedFilter) {
                        LibraryFilter.PLAYLISTS -> "${state.playlists.size} playlists"
                        LibraryFilter.LIKED_SONGS -> "${state.likedTracks.size} songs"
                        LibraryFilter.DOWNLOADS -> "${state.downloadedTracks.size} downloaded"
                        LibraryFilter.ON_REPEAT -> "${state.onRepeatTracks.size} songs"
                        LibraryFilter.LOCAL_FILES -> "${state.localTracks.size} local files"
                        LibraryFilter.ARTISTS -> "${artists.orEmpty().size} artists"
                    },
                    style = LabType.Meta,
                    color = p.inkMuted,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    state.sortOrder.label,
                    style = LabType.Meta.copy(color = p.accent),
                    modifier = Modifier.labPress {
                        val all = LibrarySortOrder.entries
                        vm.selectSortOrder(all[(all.indexOf(state.sortOrder) + 1) % all.size])
                    }.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }

        LazyColumn(contentPadding = PaddingValues(bottom = bottom), modifier = Modifier.fillMaxSize()) {
            when {
                showArtists -> {
                    val list = artists.orEmpty()
                    if (list.isEmpty()) item("empty") { LabEmptyState(Icons.Rounded.Person, "No followed artists", "Tap Follow on any artist page to pin them here.") }
                    else {
                        val rows = list.chunked(3)
                        itemsIndexed(rows) { _, row ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                row.forEach { a ->
                                    Column(Modifier.weight(1f).labPress { actions.openArtist(a.id, a.name) }, horizontalAlignment = Alignment.CenterHorizontally) {
                                        LabArt(a.artworkUrl, a.id, Modifier.fillMaxWidth().aspectRatio(1f), CircleShape)
                                        Spacer(Modifier.height(6.dp))
                                        Text(a.name, style = LabType.Meta.copy(fontSize = 12.sp), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                state.selectedFilter == LibraryFilter.PLAYLISTS -> {
                    if (state.playlists.isEmpty()) {
                        item("empty") {
                            LabEmptyState(
                                Icons.Rounded.LibraryMusic,
                                "No playlists yet",
                                "Create one or paste a Spotify / YouTube Music link.",
                                action = "Create playlist",
                                onAction = { showCreate = true },
                            )
                        }
                    } else {
                        val rows = state.playlists.chunked(2)
                        itemsIndexed(rows) { _, pair ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                pair.forEach { pl ->
                                    Column(Modifier.weight(1f).labPress(scaleTo = 0.965f) { actions.openLocalPlaylist(pl.id) }) {
                                        GrooveCrateCover(pl, Modifier.fillMaxWidth())
                                        Spacer(Modifier.height(8.dp))
                                        Text(pl.name, style = LabType.Row.copy(fontSize = 14.5.sp), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${pl.tracks.size} songs", style = LabType.Meta.copy(fontSize = 12.5.sp), color = p.inkMuted)
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                else -> {
                    val tracks = when (state.selectedFilter) {
                        LibraryFilter.LIKED_SONGS -> state.likedTracks
                        LibraryFilter.DOWNLOADS -> state.downloadedTracks
                        LibraryFilter.ON_REPEAT -> state.onRepeatTracks
                        LibraryFilter.LOCAL_FILES -> state.localTracks
                        else -> emptyList()
                    }
                    if (tracks.isEmpty()) {
                        val (icon, title, body) = when (state.selectedFilter) {
                            LibraryFilter.LIKED_SONGS -> Triple(Icons.Rounded.Favorite, "No liked songs", "Heart any song while listening to keep it here.")
                            LibraryFilter.DOWNLOADS -> Triple(Icons.Rounded.DownloadDone, "Nothing offline yet", "Download songs to listen without internet.")
                            LibraryFilter.ON_REPEAT -> Triple(Icons.Rounded.Repeat, "No repeats yet", "Play songs you love and your top list appears here.")
                            else -> Triple(Icons.Rounded.Folder, "No local audio", "Allow audio permission or scan device storage.")
                        }
                        item("empty") { LabEmptyState(icon, title, body) }
                    } else {
                        itemsIndexed(tracks, key = { i, t -> "lib_${state.selectedFilter.name}_${t.id}_$i" }) { idx, track ->
                            LabTrackRow(
                                track = track,
                                isCurrent = player.currentTrack?.id == track.id,
                                isPlaying = player.isPlaying,
                                showDivider = idx < tracks.lastIndex,
                                onClick = { main.playbackController.playQueue(tracks, idx) },
                                onLike = { main.toggleLike(track) },
                                onMore = { actions.openTrackMenu(track) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        var name by remember { mutableStateOf("") }
        LabSheet({ showCreate = false }) {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("New playlist", style = LabType.Section, color = p.ink)
                LabField(name, { name = it }, "Playlist name", Modifier.fillMaxWidth(), clearable = true)
                LabButton("Create", {
                    val clean = name.trim()
                    if (clean.isNotEmpty()) {
                        vm.createPlaylist(clean)
                        actions.notify("Created \"$clean\"")
                        showCreate = false
                    }
                }, Modifier.fillMaxWidth(), kind = LabBtnKind.Chalk, enabled = name.trim().isNotEmpty())
            }
        }
    }
}
