package com.groove.music.ui.screens.ai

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.groove.music.data.remote.dto.PublicPlaylistDto
import com.groove.music.ui.LocalBottomInset
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.ClayChip
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.Mosaic
import com.groove.music.ui.design.PorcelainCover
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Skeleton
import com.groove.music.ui.design.Spinner
import com.groove.music.ui.design.Tag
import com.groove.music.ui.design.TagTone
import com.groove.music.ui.design.WellField
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.isGrooveCover
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.ScreenHeader
import com.groove.music.ui.shell.TrackRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Public playlists: search them and "steal" one into your library. Each listener's first steal
 * adds one to the playlist's steal count.
 */

private fun stolenTimes(n: Int) = if (n == 1) "Stolen once" else "Stolen $n times"

@Composable
private fun PublicCover(p: PublicPlaylistDto, modifier: Modifier) {
    if (isGrooveCover(p.artworkUrl)) PorcelainCover(p.artworkUrl!!, modifier.clip(Radii.Tile))
    else Mosaic(p.previewArt.ifEmpty { listOfNotNull(p.artworkUrl) }, p.publicId, modifier, Radii.Tile)
}

/** Explore: browse and search public playlists. */
@Composable
fun PublicPlaylistsSection(main: MainViewModel, modifier: Modifier = Modifier) {
    val p = groove
    val actions = LocalActions.current
    var q by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf("steals") }
    var list by remember { mutableStateOf<List<PublicPlaylistDto>?>(null) }
    LaunchedEffect(q, sort) {
        if (q.isNotBlank()) delay(350)
        list = main.publicPlaylists(q, sort)
    }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Public playlists", style = GrooveType.Section, color = p.ink, modifier = Modifier.weight(1f))
            ClayChip("Most stolen", sort == "steals", { sort = "steals" }, height = 30.dp)
            Spacer(Modifier.width(6.dp))
            ClayChip("New", sort == "new", { sort = "new" }, height = 30.dp)
        }
        WellField(q, { q = it }, "Search public playlists, people, artists", Modifier.padding(horizontal = 20.dp, vertical = 10.dp).fillMaxWidth(), leading = GrooveIcons.Search, height = 46.dp)
        val l = list
        when {
            l == null -> Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { repeat(3) { Skeleton(Modifier.size(150.dp, 200.dp), Radii.Card) } }
            l.isEmpty() -> Text(
                if (q.isBlank()) "No public playlists yet. Make one of yours public from its page." else "No public playlists match that yet.",
                style = GrooveType.BodyS,
                color = p.inkSecondary,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            else -> LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(l, key = { it.publicId }) { pl ->
                    Column(Modifier.width(150.dp).clayClick(strength = 0.3f) { actions.openPublic(pl.publicId) }) {
                        PublicCover(pl, Modifier.fillMaxWidth().aspectRatio(1f))
                        Text(pl.name, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                        Text("by ${pl.ownerName} · ${pl.trackCount} songs", style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        MonoLabel(stolenTimes(pl.steals), color = p.bronzeInk)
                    }
                }
            }
        }
    }
}

/** One public playlist: play it or steal it. */
@Composable
fun PublicPlaylistScreen(main: MainViewModel, id: String) {
    val p = groove
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val bottom = LocalBottomInset.current
    val player by main.playerState.collectAsState()
    var pl by remember(id) { mutableStateOf<PublicPlaylistDto?>(null) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var stealing by remember { mutableStateOf(false) }
    var stolenId by remember(id) { mutableStateOf<String?>(null) }
    LaunchedEffect(id) { main.publicPlaylist(id).onSuccess { pl = it }.onFailure { error = it.message } }
    val tracks = remember(pl) { pl?.tracks?.map { it.toDomain() }.orEmpty() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom + 24.dp)) {
        item("head") { ScreenHeader("Public playlist", actions::back) }
        val d = pl
        if (d == null) {
            item("wait") {
                if (error != null) Text(error.orEmpty(), style = GrooveType.Body, color = p.inkSecondary, modifier = Modifier.padding(20.dp))
                else com.groove.music.ui.design.SkeletonDetail()
            }
            return@LazyColumn
        }
        item("info") {
            Column(Modifier.padding(horizontal = 20.dp)) {
                PublicCover(d, Modifier.size(200.dp))
                Text(d.name, style = GrooveType.Title, color = p.ink, modifier = Modifier.padding(top = 14.dp))
                d.description?.let { Text(it, style = GrooveType.BodyS, color = p.inkSecondary, modifier = Modifier.padding(top = 4.dp)) }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("by ${d.ownerName} · ${d.trackCount} songs", style = GrooveType.Meta, color = p.inkSecondary)
                    Spacer(Modifier.width(8.dp))
                    Tag(stolenTimes(d.steals), tone = TagTone.Mist)
                }
                if (d.trophies > 0 || d.remixes > 0) {
                    Text(
                        listOfNotNull(
                            d.trophies.takeIf { it > 0 }?.let { if (it == 1) "🏆 Won a battle" else "🏆 Won $it battles" },
                            d.remixes.takeIf { it > 0 }?.let { if (it == 1) "Remixed once" else "Remixed $it times" },
                        ).joinToString(" · "),
                        style = GrooveType.Meta,
                        color = p.inkSecondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                d.remixOf?.let { r ->
                    Text(
                        "A remix of “${r.name}” by ${r.ownerName}",
                        style = GrooveType.ItemS,
                        color = p.bronzeInk,
                        modifier = Modifier.padding(top = 6.dp).clayClick(strength = 0.2f) { actions.openPublic(r.publicId) },
                    )
                }
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ClayButton("Play", { actions.playAll(tracks) }, size = ButtonSize.Medium, icon = GrooveIcons.Play, enabled = tracks.isNotEmpty())
                    when {
                        d.isMine -> ClayButton("Your playlist", {}, kind = Clay.Cream, size = ButtonSize.Medium, enabled = false)
                        stolenId != null -> ClayButton("In your library", { actions.openPlaylist(stolenId!!) }, kind = Clay.Cream, size = ButtonSize.Medium, icon = GrooveIcons.Check)
                        else -> ClayButton("Steal it", {
                            scope.launch {
                                stealing = true
                                main.stealPlaylist(d.publicId)
                                    .onSuccess { (newId, steals) ->
                                        stolenId = newId
                                        pl = d.copy(steals = steals)
                                        main.showNotice("Stole “${d.name}” into your library")
                                    }
                                    .onFailure { main.showNotice(it.message ?: "Couldn't steal it") }
                                stealing = false
                            }
                        }, kind = Clay.Mocha, size = ButtonSize.Medium, icon = GrooveIcons.Download, loading = stealing)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
        itemsIndexed(tracks, key = { i, t -> "pt_${t.id}_$i" }) { _, t ->
            TrackRow(t, tracks, Modifier.padding(horizontal = 20.dp), currentId = player.currentTrack?.id, isPlaying = player.isPlaying)
        }
        if (d.remixList.isNotEmpty()) {
            item("remix_head") {
                Text("Remixes", style = GrooveType.Section, color = p.ink, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 20.dp))
                Text("Playlists people built from this one after stealing it.", style = GrooveType.Small, color = p.inkSecondary, modifier = Modifier.padding(horizontal = 20.dp))
            }
            items(d.remixList, key = { "remix_${it.publicId}" }) { r ->
                Row(Modifier.fillMaxWidth().clayClick(strength = 0.2f) { actions.openPublic(r.publicId) }.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PublicCover(r, Modifier.size(48.dp))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(r.name, style = GrooveType.Item, color = p.ink)
                        Text("by ${r.ownerName}", style = GrooveType.Meta, color = p.inkSecondary)
                    }
                }
            }
        }
    }
}

/** On your own playlist: make it public (or private again) and see how often it's been stolen. */
@Composable
fun PublicToggle(main: MainViewModel, playlistId: String) {
    val cloud by main.cloudAccount.collectAsState()
    val scope = rememberCoroutineScope()
    var published by remember(playlistId) { mutableStateOf<PublicPlaylistDto?>(null) }
    var loaded by remember(playlistId) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(playlistId, cloud.isSignedIn) {
        if (cloud.isSignedIn) published = main.myPublicPlaylists().firstOrNull { it.playlistId == playlistId }
        loaded = true
    }
    if (!cloud.isSignedIn || !loaded) return
    val pub = published
    ClayChip(
        if (busy) "…" else if (pub != null) "Public · ${stolenTimes(pub.steals).lowercase()}" else "Make public",
        pub != null,
        {
            scope.launch {
                busy = true
                if (pub != null) {
                    main.setPlaylistPublic(playlistId, false).onSuccess { published = null; main.showNotice("Your playlist is private again") }
                } else {
                    main.setPlaylistPublic(playlistId, true).onSuccess { published = it; main.showNotice("Your playlist is public. Others can find and steal it.") }
                }
                busy = false
            }
        },
        height = 32.dp,
        icon = if (pub != null) GrooveIcons.Globe else GrooveIcons.Lock,
    )
}
