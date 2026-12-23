package com.groove.music.lab.screens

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
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.domain.model.BrowseItem
import com.groove.music.lab.LabSendPayload
import com.groove.music.lab.LocalLabActions
import com.groove.music.lab.LocalLabBottomInset
import com.groove.music.lab.design.GrooveDiscButton
import com.groove.music.lab.design.GrooveGlyphs
import com.groove.music.lab.design.GrooveSleeveCard
import com.groove.music.lab.design.LabArt
import com.groove.music.lab.design.LabBtnKind
import com.groove.music.lab.design.LabButton
import com.groove.music.lab.design.LabIconButton
import com.groove.music.lab.design.LabPlaylistCover
import com.groove.music.lab.design.LabRadii
import com.groove.music.lab.design.LabSectionHeader
import com.groove.music.lab.design.LabSkeleton
import com.groove.music.lab.design.LabTrackRow
import com.groove.music.lab.design.LabType
import com.groove.music.lab.design.lab
import com.groove.music.lab.design.labPress
import com.groove.music.social.GrooveSocial
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.screens.detail.DetailTarget
import com.groove.music.ui.screens.detail.DetailViewModel
import kotlinx.coroutines.launch

@Composable
fun LabDetailScreen(
    type: String,
    id: String,
    titleHint: String,
    params: String,
    main: MainViewModel,
    vm: DetailViewModel = hiltViewModel(),
) {
    val p = lab
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val scope = rememberCoroutineScope()
    val state by vm.uiState.collectAsStateWithLifecycle()
    val player by main.playerState.collectAsStateWithLifecycle()
    val followedArtists by main.social.followedArtistsFlow.collectAsState()
    var artistStatus by remember(id) {
        mutableStateOf(
            if (type == "artist") followedArtists?.let { list -> GrooveSocial.ArtistStatus(following = list.any { it.id == id }) } else null,
        )
    }

    LaunchedEffect(type, id, params) {
        val target = when (type) {
            "album" -> DetailTarget.AlbumTarget(id)
            "artist" -> DetailTarget.ArtistTarget(id)
            "remote_playlist" -> DetailTarget.RemotePlaylistTarget(id)
            "local_playlist" -> DetailTarget.LocalPlaylistTarget(id)
            else -> DetailTarget.CategoryTarget(titleHint, id, params.ifBlank { null })
        }
        vm.load(target)
        if (type == "artist") {
            runCatching { main.social.artistStatus(id) }.getOrNull()?.let { artistStatus = it }
        }
    }

    Box(Modifier.fillMaxSize().background(p.canvas)) {
        // Dreamy blurred artwork bloom fading seamlessly into the canvas.
        val heroArt = state.artworkUrl ?: state.playlist?.artworkUrl ?: state.tracks.firstOrNull()?.artworkUrl
        if (!heroArt.isNullOrBlank() && android.os.Build.VERSION.SDK_INT >= 31) {
            coil3.compose.AsyncImage(
                model = heroArt,
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp)
                    .blur(64.dp)
                    .alpha(if (p.isDark) 0.56f else 0.30f),
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(360.dp)
                .background(Brush.verticalGradient(0f to p.canvas.copy(alpha = 0.35f), 0.55f to p.canvas.copy(alpha = 0.72f), 1f to p.canvas)),
        )
        LazyColumn(contentPadding = PaddingValues(bottom = bottom), modifier = Modifier.fillMaxSize()) {
            item("nav") {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().height(54.dp).padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LabIconButton(GrooveGlyphs.TonearmBack, "Back", { actions.back() }, size = 40.dp, iconSize = 22.dp, tint = p.ink, haptic = true)
                    Spacer(Modifier.weight(1f))
                    if (state.isLocalPlaylist && state.playlist != null) {
                        LabIconButton(GrooveGlyphs.Send, "Share playlist", { actions.openSend(LabSendPayload.PlaylistItem(state.playlist!!)) }, size = 40.dp, tint = p.ink)
                    }
                    if (state.tracks.isNotEmpty()) {
                        LabIconButton(GrooveGlyphs.Download, "Download all", {
                            main.downloadPlaylistBulk(state.tracks)
                            actions.notify("Downloading ${state.tracks.size} songs")
                        }, size = 40.dp, tint = p.brass)
                    }
                }
            }

            if (state.isLoading && state.tracks.isEmpty()) {
                item("loading") {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        LabSkeleton(Modifier.size(200.dp), if (type == "artist") CircleShape else LabRadii.Panel)
                        LabSkeleton(Modifier.width(180.dp).height(24.dp))
                        LabSkeleton(Modifier.width(120.dp).height(14.dp))
                        Spacer(Modifier.height(12.dp))
                        repeat(5) { LabSkeleton(Modifier.fillMaxWidth().height(54.dp)) }
                    }
                }
            } else {
                item("hero") {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (type == "artist" || state.isCircularArtwork) {
                            LabArt(state.artworkUrl, id, Modifier.size(196.dp), CircleShape)
                        } else {
                            val coverUrl = state.artworkUrl ?: state.playlist?.artworkUrl ?: state.tracks.firstOrNull()?.artworkUrl
                            GrooveSleeveCard(
                                artworkUrl = coverUrl,
                                seed = id,
                                size = 216.dp,
                            )
                        }
                        Spacer(Modifier.height(18.dp))
                        Text(
                            state.title.ifBlank { titleHint },
                            style = LabType.Title,
                            color = p.ink,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (state.subtitle.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(state.subtitle, style = LabType.Meta, color = p.inkSub, textAlign = TextAlign.Center)
                        }
                        if (!state.description.isNullOrBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(state.description!!, style = LabType.Meta, color = p.inkMuted, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.height(18.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (state.tracks.isNotEmpty()) {
                                LabButton("Play", { main.playbackController.playQueue(state.tracks, 0) }, Modifier.weight(1f), kind = LabBtnKind.Chalk, icon = GrooveGlyphs.Play)
                                LabButton("Shuffle", { main.playbackController.playQueue(state.tracks, 0, shuffle = true) }, Modifier.weight(1f), kind = LabBtnKind.Subtle, icon = GrooveGlyphs.Shuffle)
                            }
                            if (type == "artist" && artistStatus != null) {
                                val st = artistStatus!!
                                LabButton(
                                    text = if (st.following) "Following" else "Follow",
                                    icon = if (st.following) Icons.Rounded.Check else Icons.Rounded.Add,
                                    kind = if (st.following) LabBtnKind.Subtle else LabBtnKind.Primary,
                                    onClick = {
                                        scope.launch {
                                            runCatching {
                                                main.social.follow(GrooveSocial.Artist(id, state.title.ifBlank { titleHint }, state.artworkUrl), !st.following)
                                            }.onSuccess { artistStatus = it }
                                                .onFailure { actions.notify(it.message ?: "Couldn't update follow") }
                                        }
                                    },
                                )
                            }
                        }
                        if (state.duplicateCount > 0 && state.localPlaylistId != null) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "Remove ${state.duplicateCount} duplicate song${if (state.duplicateCount == 1) "" else "s"}",
                                style = LabType.Meta,
                                color = p.accentInk,
                                modifier = Modifier.labPress {
                                    vm.removeDuplicatesFromPlaylist(state.localPlaylistId!!) { n -> actions.notify("Removed $n duplicate(s)") }
                                }.padding(6.dp),
                            )
                        }
                    }
                }

                if (state.tracks.isNotEmpty()) {
                    item("tracks_hdr") {
                        LabSectionHeader(if (type == "artist") "Top Songs" else "Tracks", Modifier.padding(horizontal = 16.dp).padding(top = 20.dp, bottom = 6.dp))
                    }
                    itemsIndexed(state.tracks, key = { i, t -> "dt_${t.id}_$i" }) { idx, track ->
                        LabTrackRow(
                            track = track,
                            index = if (type != "artist") idx else null,
                            isCurrent = player.currentTrack?.id == track.id,
                            isPlaying = player.isPlaying,
                            showDivider = idx < state.tracks.lastIndex,
                            onClick = { main.playbackController.playQueue(state.tracks, idx) },
                            onLike = { main.toggleLike(track) },
                            onMore = { actions.openTrackMenu(track) },
                        )
                    }
                }

                if (state.albums.isNotEmpty()) {
                    item("albums") {
                        Column(Modifier.padding(top = 26.dp)) {
                            LabSectionHeader("Albums & releases", Modifier.padding(horizontal = 20.dp))
                            Spacer(Modifier.height(12.dp))
                            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(state.albums, key = { it.id }) { al ->
                                    Column(Modifier.width(138.dp).labPress { actions.openAlbum(al.id, al.title) }) {
                                        LabArt(al.artworkUrl, al.id, Modifier.fillMaxWidth().aspectRatio(1f), LabRadii.Card)
                                        Spacer(Modifier.height(8.dp))
                                        Text(al.title, style = LabType.Row.copy(fontSize = 13.5.sp), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(al.year ?: "Album", style = LabType.Meta, color = p.inkMuted, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }

                state.extraShelves.forEachIndexed { sIdx, shelf ->
                    if (shelf.items.isNotEmpty()) {
                        item("xs_$sIdx") {
                            Column(Modifier.padding(top = 26.dp)) {
                                LabSectionHeader(shelf.title, Modifier.padding(horizontal = 20.dp))
                                Spacer(Modifier.height(12.dp))
                                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    itemsIndexed(shelf.items, key = { i, _ -> "xsi_${sIdx}_$i" }) { _, item ->
                                        when (item) {
                                            is BrowseItem.TrackItem -> Column(Modifier.width(134.dp).labPress { main.playbackController.playTrackSmart(item.track) }) {
                                                LabArt(item.track.artworkUrl, item.track.id, Modifier.fillMaxWidth().aspectRatio(1f), LabRadii.Card)
                                                Spacer(Modifier.height(6.dp))
                                                Text(item.track.title, style = LabType.Meta, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            is BrowseItem.AlbumItem -> Column(Modifier.width(134.dp).labPress { actions.openAlbum(item.album.id, item.album.title) }) {
                                                LabArt(item.album.artworkUrl, item.album.id, Modifier.fillMaxWidth().aspectRatio(1f), LabRadii.Card)
                                                Spacer(Modifier.height(6.dp))
                                                Text(item.album.title, style = LabType.Meta, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            is BrowseItem.ArtistItem -> Column(Modifier.width(106.dp).labPress { actions.openArtist(item.artist.id, item.artist.name) }, horizontalAlignment = Alignment.CenterHorizontally) {
                                                LabArt(item.artist.artworkUrl, item.artist.id, Modifier.fillMaxWidth().aspectRatio(1f), CircleShape)
                                                Spacer(Modifier.height(6.dp))
                                                Text(item.artist.name, style = LabType.Meta, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            is BrowseItem.PlaylistItem -> Column(Modifier.width(134.dp).labPress { actions.openRemotePlaylist(item.playlist.id, item.playlist.name) }) {
                                                LabArt(item.playlist.artworkUrl, item.playlist.id, Modifier.fillMaxWidth().aspectRatio(1f), LabRadii.Card)
                                                Spacer(Modifier.height(6.dp))
                                                Text(item.playlist.name, style = LabType.Meta, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            else -> {}
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
