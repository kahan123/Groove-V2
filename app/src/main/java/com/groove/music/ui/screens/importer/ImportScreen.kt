package com.groove.music.ui.screens.importer

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.data.remote.importer.ImportState
import com.groove.music.domain.model.ImportablePlaylist
import com.groove.music.domain.model.MusicService
import com.groove.music.ui.LocalBottomInset
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.Art
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.ClayChip
import com.groove.music.ui.design.ClayProgress
import com.groove.music.ui.design.CountUpText
import com.groove.music.ui.design.FieldLabel
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.LetterAvatar
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.RingProgress
import com.groove.music.ui.design.Segmented
import com.groove.music.ui.design.Skeleton
import com.groove.music.ui.design.Spinner
import com.groove.music.ui.design.Tag
import com.groove.music.ui.design.TagTone
import com.groove.music.ui.design.WellField
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.riseIn
import com.groove.music.ui.screens.accounts.AccountsViewModel
import com.groove.music.ui.screens.library.LibraryViewModel
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.ScreenHeader

@Composable
fun ImportScreen(vm: LibraryViewModel, main: MainViewModel, startOnYouTube: Boolean) {
    val actions = LocalActions.current
    var tab by rememberSaveable { mutableIntStateOf(if (startOnYouTube) 1 else 0) }
    val accounts: AccountsViewModel = hiltViewModel()
    val picker by accounts.pickerRequest.collectAsStateWithLifecycle()
    LaunchedEffect(picker) {
        if (picker == MusicService.YOUTUBE) { tab = 1; accounts.loadPlaylists(MusicService.YOUTUBE); accounts.consumePickerRequest() }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Import", actions::back)
        Segmented(listOf("Link or list", "YouTube Music"), tab, { tab = it }, Modifier.padding(horizontal = 20.dp).fillMaxWidth(), height = 44.dp)
        Spacer(Modifier.height(6.dp))
        AnimatedContent(tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "import_tab", modifier = Modifier.weight(1f)) { t ->
            if (t == 0) LinkImport(vm, main) else YouTubeImport(accounts)
        }
    }
}

@Composable
private fun LinkImport(vm: LibraryViewModel, main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val context = LocalContext.current
    val state by vm.uiState.collectAsStateWithLifecycle()
    val pending by main.pendingImportUrl.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf("") }
    var input by rememberSaveable { mutableStateOf("") }
    var showMissing by remember { mutableStateOf(false) }
    LaunchedEffect(pending) { pending?.let { input = it; main.consumePendingImportUrl() } }
    val bottom = LocalBottomInset.current

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = bottom + 24.dp)) {
        item("form") {
            Column {
                FieldLabel("Playlist name")
                WellField(name, { name = it }, "Road Trip Mix", Modifier.fillMaxWidth())
                Spacer(Modifier.height(14.dp))
                FieldLabel("Paste links or songs")
                Box {
                    WellField(
                        input, { input = it },
                        "open.spotify.com/playlist/…\nyoutube.com/playlist?list=…\nshare:7XK2\nMoonwell - Lune Atlas",
                        Modifier.fillMaxWidth(),
                        singleLine = false,
                        height = 150.dp,
                        textStyle = GrooveType.BodyS,
                    )
                    Text(
                        "Paste clipboard",
                        style = GrooveType.Label,
                        color = p.ink,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                            .clayClick(strength = 0.5f) {
                                val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
                                val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                if (text.isBlank()) actions.toast("Clipboard is empty") else input = if (input.isBlank()) text else input.trimEnd() + "\n" + text
                            }
                            .clay(Clay.Cream, Radii.Pill)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text("Spotify playlists, albums & tracks · YouTube links · share:XXXX codes · “Song - Artist” lines", style = GrooveType.Small, color = p.inkSecondary)
                Spacer(Modifier.height(16.dp))
                val busy = state.importState is ImportState.Parsing || state.importState is ImportState.Resolving
                ClayButton(
                    if (busy) "Matching…" else "Match & import",
                    {
                        val trimmed = input.trim()
                        if (trimmed.startsWith("share:", true) || trimmed.contains("groove", true) && trimmed.contains("/p/")) main.importSharedGroovePlaylist(trimmed)
                        else vm.startPlaylistImport(trimmed, name.trim().ifBlank { null })
                    },
                    Modifier.fillMaxWidth(),
                    icon = GrooveIcons.Sparkle,
                    enabled = input.isNotBlank() && !busy,
                    loading = busy,
                )
            }
        }
        item("status") {
            AnimatedContent(state.importState, transitionSpec = { (fadeIn() + expandVertically()) togetherWith fadeOut() }, contentKey = { it::class }, label = "import_state") { s ->
                when (s) {
                    is ImportState.Parsing -> StatusCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Spinner(p.ink, 18.dp); Spacer(Modifier.width(12.dp))
                            Text(s.message, style = GrooveType.BodyS, color = p.ink)
                        }
                    }
                    is ImportState.Resolving -> StatusCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Matching “${s.playlistName}”", style = GrooveType.Item, color = p.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            MonoLabel("${s.resolvedCount} of ${s.totalCount}")
                        }
                        Spacer(Modifier.height(10.dp))
                        ClayProgress(s.resolvedCount / s.totalCount.coerceAtLeast(1).toFloat())
                    }
                    is ImportState.Completed -> StatusCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val pct = (s.matchedCount * 100 / s.totalCount.coerceAtLeast(1))
                            RingProgress(pct / 100f, size = 52.dp, stroke = 4.dp) { Text("$pct%", style = GrooveType.MonoNum.copy(fontSize = 11.sp), color = p.ink) }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text("${s.playlist.name} is ready", style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${s.matchedCount} of ${s.totalCount} matched · in your library", style = GrooveType.Meta, color = p.inkSecondary)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ClayButton("Open playlist", { actions.openPlaylist(s.playlist.id) }, Modifier.weight(1f), size = com.groove.music.ui.design.ButtonSize.Medium)
                            ClayButton("Import more", { vm.resetImportState(); input = ""; name = "" }, Modifier.weight(1f), kind = Clay.Cream, size = com.groove.music.ui.design.ButtonSize.Medium)
                        }
                        if (s.unmatched.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth().clayClick(strength = 0.2f) { showMissing = !showMissing }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${s.unmatched.size} not found", style = GrooveType.ItemS, color = p.bronzeInk, modifier = Modifier.weight(1f))
                                val rot by animateFloatAsState(if (showMissing) 180f else 0f, spring(0.7f, 400f), label = "chev")
                                Icon(GrooveIcons.ChevronDown, contentDescription = null, tint = p.bronzeInk, modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = rot })
                            }
                            AnimatedVisibility(showMissing, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                                Column {
                                    s.unmatched.forEach { miss ->
                                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(miss, style = GrooveType.BodyS, color = p.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("Find", style = GrooveType.Label, color = p.bronzeInk, modifier = Modifier.clayClick(strength = 0.4f) {
                                                actions.tab(com.groove.music.ui.shell.Routes.Explore)
                                                main.playSearchQuery(miss.replace(" — ", " "))
                                            }.padding(8.dp))
                                        }
                                    }
                                }
                            }
                        }
                        s.note?.let { Spacer(Modifier.height(6.dp)); Text(it, style = GrooveType.Small, color = p.inkSecondary) }
                    }
                    is ImportState.Failed -> StatusCard {
                        Text("Couldn't import that", style = GrooveType.Item, color = p.alert)
                        Text(s.errorMessage, style = GrooveType.BodyS, color = p.inkSecondary)
                    }
                    ImportState.Idle -> Spacer(Modifier.height(0.dp))
                }
            }
        }
    }
}

@Composable
private fun StatusCard(content: @Composable () -> Unit) {
    Column(Modifier.padding(top = 18.dp).fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(16.dp)) { content() }
}

@Composable
private fun YouTubeImport(accounts: AccountsViewModel) {
    val p = groove
    val actions = LocalActions.current
    val connected by accounts.connectedAccounts.collectAsStateWithLifecycle()
    val state by accounts.importState.collectAsStateWithLifecycle()
    val busy by accounts.busy.collectAsStateWithLifecycle()
    val yt = connected.youtube
    val bottom = LocalBottomInset.current
    var selected by remember(state.playlists) { mutableStateOf(state.playlists.filter { !it.alreadyImported }.map { it.id }.toSet()) }
    var onlyNew by remember { mutableStateOf(false) }
    LaunchedEffect(yt.isConnected) {
        if (yt.isConnected && state.playlists.isEmpty() && !state.isLoadingPlaylists) accounts.loadPlaylists(MusicService.YOUTUBE)
    }
    val shown: List<ImportablePlaylist> = state.playlists.filter { !onlyNew || !it.alreadyImported }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = bottom + 24.dp)) {
        item("account") {
            Column(Modifier.fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (yt.isConnected) LetterAvatar(yt.accountName ?: "Y", size = 44.dp, kind = Clay.Cream, online = true)
                    else Box(Modifier.size(44.dp).clay(Clay.Cream, Radii.Circle), contentAlignment = Alignment.Center) { Icon(GrooveIcons.Google, contentDescription = null, tint = Color.Unspecified, modifier = Modifier.size(20.dp)) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (yt.isConnected) yt.accountName ?: "Google account" else "Connect YouTube Music", style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (yt.isConnected) "YouTube Music connected" else "Bring in your playlists and liked music", style = GrooveType.Meta, color = p.inkSecondary)
                    }
                    if (yt.isConnected) Text("Switch", style = GrooveType.Label, color = p.bronzeInk, modifier = Modifier.clayClick(strength = 0.4f) { accounts.disconnect(MusicService.YOUTUBE); accounts.connectYouTube() }.padding(8.dp))
                }
                if (!yt.isConnected) {
                    Spacer(Modifier.height(14.dp))
                    ClayButton("Connect with Google", accounts::connectYouTube, Modifier.fillMaxWidth(), loading = busy == MusicService.YOUTUBE, enabled = yt.isAvailable)
                    if (!yt.isAvailable) { Spacer(Modifier.height(8.dp)); Text("YouTube Music sign-in isn't set up in this build.", style = GrooveType.Small, color = p.inkSecondary) }
                }
            }
        }
        if (yt.isConnected) {
            item("tools") {
                Row(Modifier.padding(top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val all = shown.isNotEmpty() && shown.all { it.id in selected }
                    Row(Modifier.weight(1f).clayClick(strength = 0.2f, role = androidx.compose.ui.semantics.Role.Checkbox) {
                        selected = if (all) selected - shown.map { it.id }.toSet() else selected + shown.map { it.id }
                    }, verticalAlignment = Alignment.CenterVertically) {
                        CheckBox(all)
                        Spacer(Modifier.width(10.dp))
                        Text("Select all", style = GrooveType.ItemS, color = p.ink)
                    }
                    ClayChip("Only new", onlyNew, { onlyNew = !onlyNew }, height = 34.dp)
                }
            }
            if (state.isLoadingPlaylists) {
                item("loading") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { repeat(5) { Skeleton(Modifier.fillMaxWidth().height(56.dp), Radii.Tile) } }
                }
            }
            state.progress?.let { pr ->
                item("progress") {
                    StatusCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Importing ${pr.currentName}", style = GrooveType.Item, color = p.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            MonoLabel("${pr.songsDone}/${pr.songsTotal}")
                        }
                        Spacer(Modifier.height(8.dp))
                        ClayProgress(pr.songsDone / pr.songsTotal.coerceAtLeast(1).toFloat())
                        Spacer(Modifier.height(6.dp))
                        Row {
                            Text("Playlist ${pr.playlistIndex + 1} of ${pr.playlistCount}", style = GrooveType.Small, color = p.inkSecondary, modifier = Modifier.weight(1f))
                            Text("Cancel", style = GrooveType.Label, color = p.bronzeInk, modifier = Modifier.clayClick(strength = 0.4f, onClick = accounts::cancelImport))
                        }
                    }
                }
            }
            if (state.results.isNotEmpty() && state.progress == null) {
                item("results") {
                    Column(Modifier.padding(vertical = 14.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ResultStat(state.results.count { it.error == null }.toLong(), "playlists", Modifier.weight(1f))
                            ResultStat(state.results.sumOf { it.matched }.toLong(), "songs added", Modifier.weight(1f))
                            ResultStat(state.results.sumOf { it.unmatched.size }.toLong(), "not found", Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ClayButton("Go to library", { accounts.clearResults(); actions.tab(com.groove.music.ui.shell.Routes.Library) }, Modifier.weight(1f), size = com.groove.music.ui.design.ButtonSize.Medium)
                            ClayButton("Done", accounts::clearResults, Modifier.weight(1f), kind = Clay.Cream, size = com.groove.music.ui.design.ButtonSize.Medium)
                        }
                    }
                }
            }
            itemsIndexed(shown, key = { _, pl -> pl.id }) { i, pl ->
                val on = pl.id in selected
                val queued = state.progress != null && on
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .riseIn(i, "yt_${pl.id}")
                        .clayClick(strength = 0.15f, role = androidx.compose.ui.semantics.Role.Checkbox) { selected = if (on) selected - pl.id else selected + pl.id },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CheckBox(on)
                    Spacer(Modifier.width(12.dp))
                    Art(pl.artworkUrl, pl.name, Modifier.size(48.dp), Radii.Thumb)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(pl.name, style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${pl.trackCount} songs" + if (queued) " · queued" else "", style = GrooveType.Meta, color = p.inkSecondary)
                    }
                    if (pl.alreadyImported) Tag("In library", tone = TagTone.Mist)
                    if (pl.isLikedSongs) Tag("Liked", tone = TagTone.Well)
                }
            }
            if (shown.isNotEmpty() && state.progress == null) {
                item("go") {
                    val chosen = state.playlists.filter { it.id in selected }
                    ClayButton(
                        if (chosen.isEmpty()) "Pick playlists to import" else "Import ${chosen.size} playlist${if (chosen.size == 1) "" else "s"}",
                        { accounts.importPlaylists(MusicService.YOUTUBE, chosen) },
                        Modifier.padding(top = 16.dp).fillMaxWidth(),
                        icon = GrooveIcons.Download,
                        enabled = chosen.isNotEmpty(),
                    )
                }
            }
            state.error?.let { err -> item("err") { Text(err, style = GrooveType.BodyS, color = p.alert, modifier = Modifier.padding(top = 12.dp)) } }
        }
    }
}

@Composable
private fun CheckBox(on: Boolean) {
    val p = groove
    val s by animateFloatAsState(if (on) 1f else 0f, spring(0.5f, 600f), label = "check")
    Box(Modifier.size(24.dp).clay(if (on) Clay.Mocha else Clay.Well, RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
        Icon(GrooveIcons.Check, contentDescription = null, tint = p.onMocha, modifier = Modifier.size(15.dp).graphicsLayer { scaleX = s; scaleY = s; alpha = s })
    }
}

@Composable
private fun ResultStat(value: Long, label: String, modifier: Modifier) {
    val p = groove
    Column(modifier.clay(Clay.Satin, Radii.Tile).padding(14.dp)) {
        CountUpText(value, GrooveType.Numeric.copy(fontSize = 22.sp), p.ink)
        Text(label, style = GrooveType.Small, color = p.inkSecondary)
    }
}
