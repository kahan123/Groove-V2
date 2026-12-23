package com.groove.music.ui.screens.library

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.domain.model.LibraryFilter
import com.groove.music.domain.model.LibrarySortOrder
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.PlaylistSource
import com.groove.music.domain.model.Track
import com.groove.music.ui.LocalBottomInset
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.ClayChip
import com.groove.music.ui.design.ClayIconButton
import com.groove.music.ui.design.ClayProgress
import com.groove.music.ui.design.EmptyState
import com.groove.music.ui.design.FieldLabel
import com.groove.music.ui.design.FlatIcon
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.LetterAvatar
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Spinner
import com.groove.music.ui.design.WellField
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.riseIn
import com.groove.music.ui.screens.accounts.AccountsViewModel
import com.groove.music.ui.shell.ClayMenu
import com.groove.music.ui.shell.ClaySheet
import com.groove.music.ui.shell.ConfirmDialog
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.MenuEntry
import com.groove.music.ui.shell.MoreButton
import com.groove.music.ui.shell.PlaylistMosaicTile
import com.groove.music.ui.shell.Routes
import com.groove.music.ui.shell.SheetHeader
import com.groove.music.ui.shell.TrackRow

fun Playlist.sourceLabel(): String = when (source?.provider) {
    PlaylistSource.SPOTIFY -> "Spotify"
    PlaylistSource.YOUTUBE -> "YouTube"
    PlaylistSource.LINK -> "Link"
    else -> if (tracks.isNotEmpty() && tracks.all { it.isLocal }) "Local" else "Groove"
}

@Composable
fun LibraryScreen(vm: LibraryViewModel, main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val accounts: AccountsViewModel = hiltViewModel()
    val state by vm.uiState.collectAsStateWithLifecycle()
    val player by main.playerState.collectAsStateWithLifecycle()
    val cloud by main.cloudAccount.collectAsStateWithLifecycle()
    val refreshing by accounts.refreshingPlaylistIds.collectAsStateWithLifecycle()
    val bulk by main.bulkDownloadProgress.collectAsStateWithLifecycle()
    val bottom = LocalBottomInset.current
    val context = LocalContext.current
    var grid by rememberSaveable { mutableStateOf(true) }
    var sortOpen by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Playlist?>(null) }
    var deleting by remember { mutableStateOf<Playlist?>(null) }
    var filterText by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    // "Add from files": songs people already have elsewhere are copied into Music/Groove.
    val addFiles = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> vm.importAudioFiles(uris) { main.showNotice(it) } }
    val pickFiles = { runCatching { addFiles.launch(arrayOf("audio/*")) } }

    val tracks: List<Track> = when (state.selectedFilter) {
        LibraryFilter.LOCAL_FILES -> state.localTracks
        LibraryFilter.LIKED_SONGS -> state.likedTracks
        LibraryFilter.DOWNLOADS -> state.downloadedTracks
        LibraryFilter.ON_REPEAT -> state.onRepeatTracks
        else -> emptyList()
    }.filter { filterText.isBlank() || it.title.contains(filterText, true) || it.artist.contains(filterText, true) }
    val playlists = state.playlists.filter { filterText.isBlank() || it.name.contains(filterText, true) }

    fun playlistMenu(pl: Playlist): List<MenuEntry> = buildList {
        if (pl.source != null) add(MenuEntry(if (pl.id in refreshing) "Updating…" else "Refresh from source", GrooveIcons.Refresh) { accounts.refreshPlaylist(pl) })
        add(MenuEntry("Download all", GrooveIcons.Download) { main.downloadPlaylistBulk(pl.tracks) })
        add(MenuEntry("Send to a friend", GrooveIcons.Share) { actions.sendToFriend(com.groove.music.ui.screens.social.SendItem.PlaylistItem(pl)) })
        add(MenuEntry("Share to collaborate", GrooveIcons.Users) {
            main.sharePlaylistToCloud(pl.id) { link ->
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), "Share playlist"))
            }
        })
        if (pl.isEditable) add(MenuEntry("Rename", GrooveIcons.Edit) { renaming = pl })
        if (pl.isEditable) add(MenuEntry("Delete", GrooveIcons.Trash, destructive = true) { deleting = pl })
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom)) {
        item("head") {
            Column(Modifier.statusBarsPadding().padding(start = 20.dp, end = 16.dp, top = 8.dp)) {
                Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Library", style = GrooveType.Title, color = p.ink, modifier = Modifier.weight(1f))
                    FlatIcon(GrooveIcons.Search, "Search library", { searching = !searching; if (!searching) filterText = "" })
                    Spacer(Modifier.width(4.dp))
                    LetterAvatar(cloud.username ?: "G", Modifier.clayClick(label = "Account", onClick = actions::openAccount), size = 40.dp, online = cloud.isSignedIn)
                }
                if (searching) {
                    Spacer(Modifier.height(12.dp))
                    WellField(filterText, { filterText = it }, "Filter your library", Modifier.fillMaxWidth(), leading = GrooveIcons.Search)
                }
            }
        }
        item("import") {
            Column(Modifier.padding(horizontal = 20.dp).padding(top = 18.dp).riseIn(0, "lib_import").fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(18.dp)) {
                Text("YouTube Music & link import", style = GrooveType.Item.copy(fontSize = GrooveType.Section.fontSize.times(0.9f)), color = p.ink)
                Text("Bring playlists from anywhere, matched in one pass.", style = GrooveType.Meta, color = p.inkSecondary)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ClayButton("Paste a link", { actions.openImport() }, Modifier.weight(1f), kind = Clay.Cream, size = ButtonSize.Medium, icon = GrooveIcons.Link)
                    Row(
                        Modifier.weight(1f).height(44.dp).clayClick { actions.openImport(youtube = true) }.clay(Clay.Cream, Radii.Pill),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(GrooveIcons.Google, contentDescription = null, tint = Color.Unspecified, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("YT Music", style = GrooveType.ButtonS, color = p.ink)
                    }
                }
            }
        }
        item("filters") {
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(LibraryFilter.entries.toList()) { f ->
                    ClayChip(
                        when (f) {
                            LibraryFilter.LOCAL_FILES -> "Local files"
                            LibraryFilter.LIKED_SONGS -> "Liked"
                            LibraryFilter.ON_REPEAT -> "On repeat"
                            else -> f.label
                        },
                        state.selectedFilter == f,
                        { vm.selectFilter(f) },
                    )
                }
                item { ClayChip("Disliked", false, { actions.open(Routes.Disliked) }) }
            }
        }
        item("toolbar") {
            Row(Modifier.padding(start = 12.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    Row(
                        Modifier.height(44.dp).clayClick(strength = 0.3f) { sortOpen = true }.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(GrooveIcons.Sort, contentDescription = null, tint = p.ink, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(state.sortOrder.label, style = GrooveType.ItemS, color = p.ink)
                        Icon(GrooveIcons.ChevronDown, contentDescription = null, tint = p.inkSecondary, modifier = Modifier.size(16.dp))
                    }
                    ClayMenu(sortOpen, { sortOpen = false }, LibrarySortOrder.entries.map { o -> MenuEntry(o.label, if (o == state.sortOrder) GrooveIcons.Check else GrooveIcons.Sort) { vm.selectSortOrder(o) } }, width = 220.dp)
                }
                Spacer(Modifier.weight(1f))
                if (state.selectedFilter == LibraryFilter.PLAYLISTS) {
                    Row(Modifier.clay(Clay.Well, Radii.Pill).padding(3.dp)) {
                        listOf(true to GrooveIcons.Grid, false to GrooveIcons.ListView).forEach { (g, icon) ->
                            Box(
                                Modifier
                                    .size(width = 38.dp, height = 32.dp)
                                    .then(if (grid == g) Modifier.clay(Clay.Cream, Radii.Pill) else Modifier)
                                    .clayClick(strength = 0.4f, label = if (g) "Grid view" else "List view") { grid = g },
                                contentAlignment = Alignment.Center,
                            ) { Icon(icon, contentDescription = null, tint = if (grid == g) p.ink else p.inkSecondary, modifier = Modifier.size(17.dp)) }
                        }
                    }
                }
                if (state.selectedFilter == LibraryFilter.LOCAL_FILES) {
                    if (state.isScanningLocal) Spinner(p.ink, 18.dp, Modifier.padding(12.dp))
                    else {
                        FlatIcon(GrooveIcons.Refresh, "Refresh", vm::scanLocalAudio)
                        FlatIcon(GrooveIcons.Upload, "Add from files", { pickFiles() })
                    }
                }
                Spacer(Modifier.width(8.dp))
                ClayIconButton(GrooveIcons.Add, "New playlist", { creating = true })
            }
        }

        bulk?.let { (done, total) ->
            item("bulk") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    Row { Text("Downloading", style = GrooveType.Meta, color = p.inkSecondary, modifier = Modifier.weight(1f)); MonoLabel("$done/$total") }
                    Spacer(Modifier.height(6.dp))
                    ClayProgress(done / total.coerceAtLeast(1).toFloat())
                }
            }
        }

        if (state.selectedFilter == LibraryFilter.ARTISTS) {
            item("artists") { com.groove.music.ui.screens.social.FollowedArtists(main) }
        } else if (state.selectedFilter == LibraryFilter.PLAYLISTS) {
            if (playlists.isEmpty()) {
                item("empty") {
                    EmptyState(GrooveIcons.Library, "No playlists yet", "Make one, or bring your playlists in from YouTube Music or a link.", action = "Import playlists") { actions.openImport() }
                }
            } else if (grid) {
                itemsIndexed(playlists.chunked(2), key = { _, row -> "pl_" + row.joinToString { it.id } }) { r, row ->
                    Row(Modifier.padding(horizontal = 20.dp).padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        row.forEachIndexed { c, pl ->
                            PlaylistCard(pl, playlistMenu(pl), pl.id in refreshing, Modifier.weight(1f).riseIn(r * 2 + c, "pl_${pl.id}"))
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                itemsIndexed(playlists, key = { _, pl -> "pll_${pl.id}" }) { i, pl ->
                    Row(
                        Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(72.dp).riseIn(i, "pll_${pl.id}").clayClick(strength = 0.18f) { actions.openPlaylist(pl.id) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlaylistMosaicTile(pl, Modifier.size(56.dp))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(pl.name, style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${pl.trackCount} songs · ${pl.sourceLabel()}", style = GrooveType.Meta, color = p.inkSecondary)
                        }
                        MoreButton(playlistMenu(pl), "More for ${pl.name}")
                    }
                }
            }
        } else {
            if (state.selectedFilter == LibraryFilter.LOCAL_FILES && tracks.isNotEmpty()) {
                item("local_where") {
                    Row(Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Songs in Music/Groove on your phone", style = GrooveType.Meta, color = p.inkSecondary, modifier = Modifier.weight(1f))
                        Text("Add from files", style = GrooveType.ItemS, color = p.bronzeInk, modifier = Modifier.clayClick(strength = 0.1f) { pickFiles() }.padding(6.dp))
                    }
                }
            }
            if (tracks.isNotEmpty()) {
                item("play") {
                    Row(Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ClayButton("Play all", { actions.playAll(tracks) }, Modifier.weight(1f), size = ButtonSize.Medium, icon = GrooveIcons.Play)
                        ClayButton("Shuffle", { actions.playAll(tracks, shuffle = true) }, Modifier.weight(1f), kind = Clay.Cream, size = ButtonSize.Medium, icon = GrooveIcons.Shuffle)
                    }
                }
                itemsIndexed(tracks, key = { i, t -> "lt_${t.id}_$i" }) { i, t ->
                    TrackRow(t, tracks, Modifier.padding(horizontal = 20.dp).riseIn(i, "lt_${state.selectedFilter}_${t.id}"), currentId = player.currentTrack?.id, isPlaying = player.isPlaying)
                }
            } else {
                item("empty_t") {
                    when (state.selectedFilter) {
                        LibraryFilter.LOCAL_FILES -> EmptyState(GrooveIcons.Folder, "No songs in your Groove folder", "Downloads and songs you add are kept in Music/Groove on your phone, and play offline.", action = "Add from files", onAction = { pickFiles() })
                        LibraryFilter.LIKED_SONGS -> EmptyState(GrooveIcons.Heart, "No liked songs", "Tap the heart on any song to keep it here.")
                        LibraryFilter.DOWNLOADS -> EmptyState(GrooveIcons.Download, "Nothing offline yet", "Download songs or whole playlists to listen without a connection.")
                        else -> EmptyState(GrooveIcons.Repeat, "Nothing on repeat", "Your most-played songs will collect here.")
                    }
                }
            }
        }
    }

    if (creating) PlaylistNameSheet("New playlist", "", "Create", { creating = false }) { name, desc -> vm.createPlaylist(name, desc) }
    renaming?.let { pl ->
        PlaylistNameSheet("Rename playlist", pl.name, "Save", { renaming = null }, pl.description.orEmpty(), aiFor = pl.id, main = main) { name, desc -> vm.renamePlaylist(pl.id, name, desc) }
    }
    deleting?.let { pl ->
        ConfirmDialog("Delete “${pl.name}”?", "The playlist is removed from all your devices. The songs stay in your library.", "Delete", { vm.deletePlaylist(pl.id) }, { deleting = null }, destructive = true)
    }
}

@Composable
private fun PlaylistCard(pl: Playlist, menu: List<MenuEntry>, refreshing: Boolean, modifier: Modifier = Modifier) {
    val p = groove
    val actions = LocalActions.current
    val streamable = pl.tracks.filter { !it.isLocal }
    val downloaded = streamable.count { it.isDownloaded }
    Column(modifier.clayClick(strength = 0.4f) { actions.openPlaylist(pl.id) }) {
        Box {
            PlaylistMosaicTile(pl, Modifier.fillMaxWidth().aspectRatio(1f).clay(Clay.Satin, Radii.Tile))
            if (refreshing) {
                Box(Modifier.matchParentSize().background(p.scrim.copy(alpha = 0.4f), Radii.Tile), contentAlignment = Alignment.Center) { Spinner(p.ground, 26.dp) }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(pl.name, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${pl.trackCount} songs · ${pl.sourceLabel()}", style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1)
            }
            MoreButton(menu, "More for ${pl.name}", box = 32.dp)
        }
        if (streamable.isNotEmpty() && downloaded in 1 until streamable.size) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ClayProgress(downloaded / streamable.size.toFloat(), Modifier.weight(1f), height = 6.dp)
                Spacer(Modifier.width(8.dp))
                MonoLabel("$downloaded/${streamable.size}")
            }
        } else if (streamable.isNotEmpty() && downloaded == streamable.size) {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(GrooveIcons.Check, contentDescription = null, tint = p.sage, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Available offline", style = GrooveType.Small, color = p.inkSecondary)
            }
        }
    }
}

@Composable
private fun PlaylistNameSheet(
    title: String,
    initial: String,
    cta: String,
    onDismiss: () -> Unit,
    initialDesc: String = "",
    aiFor: String? = null,
    main: MainViewModel? = null,
    onSave: (String, String?) -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    var desc by remember { mutableStateOf(initialDesc) }
    var cover by remember { mutableStateOf<String?>(null) }
    ClaySheet(onDismiss) {
        SheetHeader(title, onDismiss)
        Spacer(Modifier.height(10.dp))
        FieldLabel("Name"); WellField(name, { name = it }, "Road Trip Mix", Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        FieldLabel("Description"); WellField(desc, { desc = it }, "Optional", Modifier.fillMaxWidth())
        if (aiFor != null && main != null) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                cover?.let {
                    com.groove.music.ui.design.PorcelainCover(it, Modifier.size(44.dp).clip(Radii.Thumb))
                    Spacer(Modifier.width(10.dp))
                }
                com.groove.music.ui.screens.ai.SuggestPlaylistNameButton(main, aiFor) { n, d, c ->
                    name = n
                    desc = d
                    cover = c
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        ClayButton(cta, {
            onSave(name.trim(), desc.trim().ifBlank { null })
            if (aiFor != null) cover?.let { main?.setPlaylistCover(aiFor, it) }
            onDismiss()
        }, Modifier.fillMaxWidth(), enabled = name.isNotBlank())
    }
}

