package com.groove.music.ui.screens.explore

import com.groove.music.ui.shell.tourTarget
import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.domain.model.Artist
import com.groove.music.domain.model.BrowseCategory
import com.groove.music.domain.model.BrowseItem
import com.groove.music.domain.model.SearchFilter
import com.groove.music.ui.LocalBottomInset
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.Art
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.ClayChip
import com.groove.music.ui.design.EmptyState
import com.groove.music.ui.design.FlatIcon
import com.groove.music.ui.design.GroupLabel
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.LetterAvatar
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.SectionHeader
import com.groove.music.ui.design.Skeleton
import com.groove.music.ui.design.WellField
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.riseIn
import com.groove.music.ui.screens.search.SearchViewModel
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.TrackRow

@Composable
fun ExploreScreen(vm: SearchViewModel, main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val state by vm.uiState.collectAsStateWithLifecycle()
    val player by main.playerState.collectAsStateWithLifecycle()
    val cloud by main.cloudAccount.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val bottom = LocalBottomInset.current
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { vm.onQueryChanged(it); vm.submitSearch(it) }
        }
    }
    val result = state.searchResult
    val hasQuery = state.query.isNotBlank()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom)) {
        item("head") {
            Column(Modifier.statusBarsPadding().padding(start = 20.dp, end = 16.dp, top = 8.dp)) {
                Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Explore", style = GrooveType.Title, color = p.ink, modifier = Modifier.weight(1f))
                    LetterAvatar(cloud.username ?: "G", Modifier.clayClick(label = "Account", onClick = actions::openAccount), size = 40.dp, online = cloud.isSignedIn)
                }
                Spacer(Modifier.height(14.dp))
                WellField(
                    state.query,
                    { vm.onQueryChanged(it); vm.setSearchActive(true) },
                    "Songs, artists, playlists",
                    Modifier.fillMaxWidth().padding(end = 4.dp).tourTarget("search_field"),
                    leading = GrooveIcons.Search,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); vm.submitSearch() }),
                    trailing = {
                        if (hasQuery) {
                            FlatIcon(GrooveIcons.Close, "Clear search", { vm.onQueryChanged(""); vm.setSearchActive(false) }, tint = p.inkSecondary, iconSize = 18.dp)
                        } else {
                            FlatIcon(GrooveIcons.Mic, "Voice search", {
                                runCatching {
                                    voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
                                }.onFailure { actions.toast("Voice search isn't available on this phone") }
                            }, tint = p.inkSecondary, iconSize = 19.dp)
                        }
                    },
                )
            }
        }

        if (hasQuery && result == null) {
            // Live suggestions while typing.
            if (state.suggestions.isNotEmpty()) {
                itemsIndexed(state.suggestions.take(8), key = { i, s -> "sug_${s.query}_$i" }) { i, s ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .riseIn(i, "sug_${state.query}_$i")
                            .clayClick(strength = 0.15f) { focus.clearFocus(); vm.onQueryChanged(s.query); vm.submitSearch(s.query) }
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(if (s.isHistory) GrooveIcons.History else GrooveIcons.Search, contentDescription = null, tint = p.inkSecondary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(14.dp))
                        Text(s.text, style = GrooveType.Body, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (state.isLoading) item("loading") { LoadingRows() }
        } else if (result != null && hasQuery) {
            item("filters") {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SearchFilter.entries.filter { it != SearchFilter.VIDEOS }) { f -> ClayChip(f.label, state.selectedFilter == f, { vm.selectFilter(f) }) }
                }
            }
            if (state.isLoading) {
                item("rloading") { LoadingRows() }
            } else {
                result.topResult?.let { top -> item("top") { TopResult(top, result.tracks, Modifier.padding(horizontal = 20.dp)) } }
                if (result.tracks.isNotEmpty()) {
                    item("songs_h") { SectionHeader("Songs", Modifier.padding(horizontal = 20.dp).padding(top = 22.dp)) }
                    itemsIndexed(result.tracks.take(if (state.selectedFilter == SearchFilter.SONGS) 30 else 6), key = { i, t -> "s_${t.id}_$i" }) { i, t ->
                        TrackRow(t, result.tracks, Modifier.padding(horizontal = 20.dp).riseIn(i, "s_${result.query}_${t.id}"), currentId = player.currentTrack?.id, isPlaying = player.isPlaying)
                    }
                }
                if (result.artists.isNotEmpty()) {
                    item("artists") {
                        Column(Modifier.padding(top = 22.dp)) {
                            SectionHeader("Artists", Modifier.padding(horizontal = 20.dp))
                            Spacer(Modifier.height(10.dp))
                            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                itemsIndexed(result.artists, key = { i, a -> "a_${a.browseId}_$i" }) { i, a -> ArtistBubble(a, Modifier.riseIn(i, "a_${a.browseId}")) }
                            }
                        }
                    }
                }
                val grid = result.albums.map { BrowseItem.AlbumItem(it) } + result.playlists.map { BrowseItem.PlaylistItem(it) }
                if (grid.isNotEmpty()) {
                    item("grid_h") { SectionHeader("Albums & playlists", Modifier.padding(horizontal = 20.dp).padding(top = 22.dp, bottom = 10.dp)) }
                    items(grid.chunked(2), key = { row -> "g_" + row.joinToString { it.id } }) { row ->
                        Row(Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            row.forEach { item -> GridTile(item, Modifier.weight(1f)) }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                if (result.tracks.isEmpty() && grid.isEmpty() && result.artists.isEmpty() && result.topResult == null) {
                    item("none") { EmptyState(GrooveIcons.Search, "Nothing matched", "Try a different spelling or fewer words.") }
                }
            }
        } else {
            item("public_playlists") {
                com.groove.music.ui.screens.ai.PublicPlaylistsSection(main, Modifier.padding(top = 22.dp))
            }
            if (state.recentSearches.isNotEmpty()) {
                item("recent") {
                    Column(Modifier.padding(top = 22.dp)) {
                        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            GroupLabel("Recent", Modifier.weight(1f))
                            Text("Clear all", style = GrooveType.Label, color = p.bronzeInk, modifier = Modifier.clayClick(strength = 0.4f, onClick = vm::clearSearchHistory).padding(8.dp))
                        }
                        Spacer(Modifier.height(6.dp))
                        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(state.recentSearches.take(12), key = { _, q -> "rq_$q" }) { i, q ->
                                Row(Modifier.height(36.dp).riseIn(i, "rq_$q").clay(Clay.Cream, Radii.Pill).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(q, style = GrooveType.ButtonS, color = p.ink, maxLines = 1, modifier = Modifier.clayClick(strength = 0.3f) { vm.onQueryChanged(q); vm.submitSearch(q) })
                                    FlatIcon(GrooveIcons.Close, "Remove from history", { vm.removeSearchHistory(q) }, box = 30.dp, iconSize = 14.dp, tint = p.inkSecondary)
                                }
                            }
                        }
                    }
                }
            }
            item("moods_h") { SectionHeader("Moods & genres", Modifier.padding(horizontal = 20.dp).padding(top = 26.dp, bottom = 12.dp)) }
            if (state.isCategoriesLoading && state.browseCategories.isEmpty()) {
                item("cat_loading") {
                    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        repeat(3) { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Skeleton(Modifier.weight(1f).height(92.dp), Radii.Tile); Skeleton(Modifier.weight(1f).height(92.dp), Radii.Tile) } }
                    }
                }
            }
            itemsIndexed(state.browseCategories.chunked(2), key = { i, row -> "cat_${i}_" + row.joinToString { it.id } }) { r, row ->
                Row(Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEachIndexed { c, cat -> MoodTile(cat, r * 2 + c, Modifier.weight(1f).riseIn(r * 2 + c, "cat_${cat.id}")) }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun LoadingRows() = com.groove.music.ui.design.SkeletonSongRows(8)

@Composable
private fun TopResult(item: BrowseItem, tracks: List<com.groove.music.domain.model.Track>, modifier: Modifier = Modifier) {
    val p = groove
    val actions = LocalActions.current
    val round = item is BrowseItem.ArtistItem
    val kind = when (item) {
        is BrowseItem.ArtistItem -> "Artist"
        is BrowseItem.AlbumItem -> "Album"
        is BrowseItem.PlaylistItem -> "Playlist"
        is BrowseItem.TrackItem -> "Song"
        else -> "Top result"
    }
    Column(modifier.riseIn(0, "top_${item.id}").fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Art(item.artworkUrl, item.title, Modifier.size(84.dp), if (round) Radii.Circle else Radii.Tile)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("Top result · $kind", style = GrooveType.Meta, color = p.inkSecondary)
                Text(item.title, style = GrooveType.TitleM, color = p.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (item.subtitle.isNotBlank()) Text(item.subtitle, style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            ClayButton("Play", {
                when (item) {
                    is BrowseItem.TrackItem -> actions.play(item.track, tracks)
                    is BrowseItem.ArtistItem -> actions.playAll(tracks.filter { it.artist.contains(item.title, true) }.ifEmpty { tracks })
                    else -> actions.openBrowseItem(item, tracks)
                }
            }, size = ButtonSize.Medium, icon = GrooveIcons.Play)
            if (item is BrowseItem.TrackItem) {
                ClayButton("Radio", { actions.radio(item.track) }, kind = Clay.Cream, size = ButtonSize.Medium, icon = GrooveIcons.Radio)
            } else {
                ClayButton("Open", { actions.openBrowseItem(item, tracks) }, kind = Clay.Cream, size = ButtonSize.Medium, icon = GrooveIcons.ChevronRight)
            }
        }
    }
}

@Composable
private fun ArtistBubble(artist: Artist, modifier: Modifier = Modifier) {
    val p = groove
    val actions = LocalActions.current
    Column(modifier.width(104.dp).clayClick(strength = 0.4f) { actions.openArtist(artist.browseId) }, horizontalAlignment = Alignment.CenterHorizontally) {
        Art(artist.artworkUrl, artist.name, Modifier.size(96.dp).clay(Clay.Satin, Radii.Circle), Radii.Circle)
        Spacer(Modifier.height(8.dp))
        Text(artist.name, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun GridTile(item: BrowseItem, modifier: Modifier = Modifier) {
    val p = groove
    val actions = LocalActions.current
    Column(modifier.clayClick(strength = 0.4f) { actions.openBrowseItem(item) }) {
        Art(item.artworkUrl, item.title, Modifier.fillMaxWidth().aspectRatio(1f).clay(Clay.Satin, Radii.Tile), Radii.Tile)
        Spacer(Modifier.height(10.dp))
        Text(item.title, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(item.subtitle, style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Mood tile: a coloured clay slab with a big disc peeking from the corner. */
@Composable
private fun MoodTile(category: BrowseCategory, index: Int, modifier: Modifier = Modifier) {
    val p = groove
    val actions = LocalActions.current
    // Porcelain & Red: oxblood, graphite, vintage white and paper, each with a contrasting disc.
    val combos = if (p.isDark) {
        listOf(
            Triple(Color(0xFF931910), Color(0xFFFFFFFF), Color(0x24FFFFFF)),
            Triple(Color(0xFF292929), Color(0xFFF5F5F4), Color(0xFF931910)),
            Triple(Color(0xFFDDDDD0), Color(0xFF111111), Color(0x1F000000)),
            Triple(Color(0xFF1A1A1A), Color(0xFFF5F5F4), Color(0xFFDDDDD0)),
            Triple(Color(0xFF5E100A), Color(0xFFF5F5F4), Color(0xFFFF7A70)),
            Triple(Color(0xFFA8A8A6), Color(0xFF111111), Color(0xFF111111)),
        )
    } else {
        listOf(
            Triple(Color(0xFFF2584C), Color(0xFF1A0503), Color(0x33FFFFFF)),
            Triple(Color(0xFF161616), Color(0xFFF5F5F3), Color(0xFFF2584C)),
            Triple(Color(0xFFE5E5E0), Color(0xFF141414), Color(0x14000000)),
            Triple(Color(0xFFFFFFFF), Color(0xFF141414), Color(0xFF161616)),
            Triple(Color(0xFF931910), Color(0xFFFFFFFF), Color(0xFFF4C9C3)),
            Triple(Color(0xFFCFCFCB), Color(0xFF141414), Color(0xFF141414)),
        )
    }
    val (bg, ink, dot) = combos[index % combos.size]
    Box(
        modifier
            .height(92.dp)
            .clayClick(strength = 0.5f) { actions.openDetail("category", category.browseId, category.title, category.params.orEmpty()) }
            .clay(Clay.Satin, Radii.Tile)
            .clip(Radii.Tile)
            .background(bg),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(dot, radius = 36.dp.toPx(), center = Offset(size.width - 14.dp.toPx(), size.height - 10.dp.toPx()))
        }
        Text(category.title, style = GrooveType.Item.copy(fontSize = GrooveType.Section.fontSize.times(0.9f)), color = ink, modifier = Modifier.padding(16.dp), maxLines = 2)
    }
}
