package com.groove.music.lab.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.domain.model.SearchFilter
import com.groove.music.lab.LabRoutes
import com.groove.music.lab.LocalLabActions
import com.groove.music.lab.LocalLabBottomInset
import com.groove.music.lab.design.GrooveGlyphs
import com.groove.music.lab.design.LabArt
import com.groove.music.lab.design.LabChip
import com.groove.music.lab.design.LabEmptyState
import com.groove.music.lab.design.LabField
import com.groove.music.lab.design.LabRadii
import com.groove.music.lab.design.LabSectionHeader
import com.groove.music.lab.design.LabSkeleton
import com.groove.music.lab.design.LabTrackRow
import com.groove.music.lab.design.LabType
import com.groove.music.lab.design.lab
import com.groove.music.lab.design.labPress
import com.groove.music.lab.design.labRowPress
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.screens.search.SearchViewModel
import kotlin.math.abs

private val EditorialGenrePairs = listOf(
    Pair(Color(0xFF4A2531), Color(0xFF28161C)),
    Pair(Color(0xFF1E3247), Color(0xFF121E2B)),
    Pair(Color(0xFF1F3B31), Color(0xFF12231D)),
    Pair(Color(0xFF473321), Color(0xFF261B12)),
    Pair(Color(0xFF33274A), Color(0xFF1B1529)),
    Pair(Color(0xFF1C3A40), Color(0xFF102226)),
    Pair(Color(0xFF422334), Color(0xFF24131D)),
    Pair(Color(0xFF2C2D35), Color(0xFF18191F)),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LabSearchScreen(vm: SearchViewModel, main: MainViewModel) {
    val p = lab
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val state by vm.uiState.collectAsStateWithLifecycle()
    val player by main.playerState.collectAsStateWithLifecycle()
    val settings by main.userSettings.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().background(p.canvas).statusBarsPadding()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text("Search", style = LabType.Title, color = p.ink)
            Spacer(Modifier.height(12.dp))
            LabField(
                value = state.query,
                onValueChange = { vm.onQueryChanged(it) },
                placeholder = "Songs, artists, albums, playlists",
                leadingIcon = GrooveGlyphs.SearchIdle,
                clearable = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.submitSearch(state.query) }),
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.query.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SearchFilter.entries.filter { it != SearchFilter.ALL && it != SearchFilter.VIDEOS }) { f ->
                        LabChip(f.label, state.selectedFilter == f, { vm.selectFilter(f) })
                    }
                }
            }
        }

        LazyColumn(contentPadding = PaddingValues(bottom = bottom), modifier = Modifier.fillMaxSize()) {
            if (state.query.isBlank()) {
                item("actions") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (settings.aiEnabled) {
                            Row(
                                Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(10.dp)).background(p.surface1).labRowPress { actions.navigate(LabRoutes.Ai) }.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(GrooveGlyphs.Spark, contentDescription = null, tint = p.ink, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(9.dp))
                                Text("Groove AI", style = LabType.Row.copy(fontSize = 14.sp), color = p.ink)
                            }
                        }
                        Row(
                            Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(10.dp)).background(p.surface1).labRowPress { actions.openImport("link") }.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(GrooveGlyphs.Link, contentDescription = null, tint = p.inkSub, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(9.dp))
                            Text("Import link", style = LabType.Row.copy(fontSize = 14.sp), color = p.ink)
                        }
                    }
                }

                if (state.recentSearches.isNotEmpty()) {
                    item("recent") {
                        Column(Modifier.padding(horizontal = 20.dp).padding(top = 22.dp)) {
                            LabSectionHeader("Recent", action = "Clear", onAction = { vm.clearSearchHistory() })
                            Spacer(Modifier.height(10.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                state.recentSearches.take(8).forEach { q ->
                                    LabChip(q, false, { vm.submitSearch(q) }, icon = Icons.Rounded.History)
                                }
                            }
                        }
                    }
                }

                item("genres_header") {
                    LabSectionHeader("Browse", Modifier.padding(horizontal = 20.dp).padding(top = 26.dp, bottom = 12.dp))
                }
                if (state.isCategoriesLoading && state.browseCategories.isEmpty()) {
                    item("genres_sk") {
                        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            repeat(4) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    LabSkeleton(Modifier.weight(1f).height(76.dp), RoundedCornerShape(10.dp))
                                    LabSkeleton(Modifier.weight(1f).height(76.dp), RoundedCornerShape(10.dp))
                                }
                            }
                        }
                    }
                } else {
                    val rows = state.browseCategories.chunked(2)
                    itemsIndexed(rows) { _, pair ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { cat ->
                                val (c1, c2) = EditorialGenrePairs[abs(cat.title.hashCode()) % EditorialGenrePairs.size]
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(78.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Brush.linearGradient(listOf(c1, c2)))
                                        .labPress(scaleTo = 0.965f) { actions.openCategory(cat.title, cat.browseId, cat.params.orEmpty()) }
                                        .padding(14.dp),
                                    contentAlignment = Alignment.BottomStart,
                                ) {
                                    Text(
                                        cat.title,
                                        style = LabType.RowBold.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                                        color = Color(0xFFF4F3EF),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            } else {
                if (state.isLoading) {
                    item("search_sk") {
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            repeat(7) { LabSkeleton(Modifier.fillMaxWidth().height(54.dp)) }
                        }
                    }
                } else if (state.searchResult == null && state.suggestions.isNotEmpty()) {
                    items(state.suggestions) { s ->
                        Row(
                            Modifier.fillMaxWidth().height(48.dp).labRowPress { vm.submitSearch(s.text) }.padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(GrooveGlyphs.SearchIdle, contentDescription = null, tint = p.inkMuted, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(s.text, style = LabType.Row, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else {
                    val res = state.searchResult
                    when (state.selectedFilter) {
                        SearchFilter.SONGS -> {
                            val tracks = res?.tracks.orEmpty()
                            if (tracks.isEmpty()) item("empty") { LabEmptyState(GrooveGlyphs.SearchIdle, "No songs found", "Try a different keyword or artist.") }
                            else itemsIndexed(tracks, key = { i, t -> "sr_${t.id}_$i" }) { idx, track ->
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
                        SearchFilter.ARTISTS -> {
                            val artists = res?.artists.orEmpty()
                            if (artists.isEmpty()) item("empty") { LabEmptyState(GrooveGlyphs.SearchIdle, "No artists found", "Try checking spelling.") }
                            else items(artists, key = { it.id }) { a ->
                                Row(
                                    Modifier.fillMaxWidth().height(64.dp).labRowPress { actions.openArtist(a.id, a.name) }.padding(horizontal = 20.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    LabArt(a.artworkUrl, a.id, Modifier.size(48.dp), CircleShape)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(a.name, style = LabType.Row, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(a.subscriberCount ?: "Artist", style = LabType.Meta, color = p.inkSub, maxLines = 1)
                                    }
                                }
                            }
                        }
                        SearchFilter.ALBUMS -> {
                            val albums = res?.albums.orEmpty()
                            if (albums.isEmpty()) item("empty") { LabEmptyState(GrooveGlyphs.SearchIdle, "No albums found", "Try another search.") }
                            else items(albums, key = { it.id }) { al ->
                                Row(
                                    Modifier.fillMaxWidth().height(66.dp).labRowPress { actions.openAlbum(al.id, al.title) }.padding(horizontal = 20.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    LabArt(al.artworkUrl, al.id, Modifier.size(50.dp), LabRadii.Thumb)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(al.title, style = LabType.Row, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(listOfNotNull(al.artist, al.year).joinToString(" · "), style = LabType.Meta, color = p.inkSub, maxLines = 1)
                                    }
                                }
                            }
                        }
                        SearchFilter.PLAYLISTS -> {
                            val playlists = res?.playlists.orEmpty()
                            if (playlists.isEmpty()) item("empty") { LabEmptyState(GrooveGlyphs.SearchIdle, "No playlists found", "Try another search.") }
                            else items(playlists, key = { it.id }) { pl ->
                                Row(
                                    Modifier.fillMaxWidth().height(66.dp).labRowPress { actions.openRemotePlaylist(pl.id, pl.name) }.padding(horizontal = 20.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    LabArt(pl.artworkUrl, pl.id, Modifier.size(50.dp), LabRadii.Thumb)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(pl.name, style = LabType.Row, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(pl.description ?: "Playlist", style = LabType.Meta, color = p.inkSub, maxLines = 1)
                                    }
                                }
                            }
                        }
                        else -> {}
                    }
                }
            }
        }
    }
}
