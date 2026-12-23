package com.groove.music.lab.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.groove.music.data.remote.importer.ImportState
import com.groove.music.lab.LocalLabActions
import com.groove.music.lab.LocalLabBottomInset
import com.groove.music.lab.design.GrooveGlyphs
import com.groove.music.lab.design.LabArt
import com.groove.music.lab.design.LabBtnKind
import com.groove.music.lab.design.LabButton
import com.groove.music.lab.design.LabChip
import com.groove.music.lab.design.LabEqBars
import com.groove.music.lab.design.LabField
import com.groove.music.lab.design.LabHeader
import com.groove.music.lab.design.LabIconButton
import com.groove.music.lab.design.LabRadii
import com.groove.music.lab.design.LabSegmented
import com.groove.music.lab.design.LabTrackRow
import com.groove.music.lab.design.LabType
import com.groove.music.lab.design.lab
import com.groove.music.lab.design.labPress
import com.groove.music.lab.design.labRowPress
import com.groove.music.lab.design.labSurface
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.screens.ai.AiChatViewModel
import com.groove.music.ui.screens.library.LibraryViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LabAiChatScreen(main: MainViewModel, vm: AiChatViewModel = hiltViewModel()) {
    val p = lab
    val actions = LocalLabActions.current
    val quota by vm.ai.quota.collectAsState()
    var input by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(vm.notice) { vm.notice?.let { actions.notify(it); vm.notice = null } }
    LaunchedEffect(vm.messages.size, vm.streaming?.shown?.length) {
        if (vm.messages.isNotEmpty() || vm.streaming != null) {
            listState.animateScrollToItem((vm.messages.size + if (vm.streaming != null) 1 else 0 - 1).coerceAtLeast(0))
        }
    }

    Column(Modifier.fillMaxSize().background(p.canvas).imePadding()) {
        LabHeader(
            title = "Groove AI",
            subtitle = quota?.let { if (it.unlimited) "Unlimited credits" else "${it.remaining ?: 0} of ${it.limit} left today" },
            onBack = { actions.back() },
        ) {
            if (vm.messages.isNotEmpty()) {
                LabIconButton(Icons.Rounded.DeleteOutline, "Clear chat", { vm.clear() }, size = 40.dp, tint = p.inkSub)
            }
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            if (!vm.loading && vm.messages.isEmpty() && vm.streaming == null) {
                item("empty") {
                    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(54.dp).labSurface(LabRadii.Card, color = p.brassSoft), contentAlignment = Alignment.Center) {
                            Icon(GrooveGlyphs.Spark, contentDescription = null, tint = p.brass, modifier = Modifier.size(26.dp))
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("What should we build?", style = LabType.Section, color = p.ink)
                        Spacer(Modifier.height(16.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Late-night chill mix", "Gym hype playlist", "Songs like this week", "Acoustic study vibe").forEach { prompt ->
                                LabChip(prompt, false, { vm.send(prompt) { input = it } })
                            }
                        }
                    }
                }
            }
            items(vm.messages, key = { it.id }) { m ->
                val isUser = m.role == "user"
                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (isUser) Alignment.End else Alignment.Start) {
                    Column(
                        Modifier
                            .widthIn(max = 304.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (isUser) p.accent else p.surface2)
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                    ) {
                        if (m.text.isNotBlank()) Text(m.text, style = LabType.Body, color = if (isUser) Color.White else p.ink)
                        m.songs.take(6).forEach { s ->
                            Row(
                                Modifier.fillMaxWidth().padding(top = 8.dp).clip(LabRadii.Thumb).background(if (isUser) Color.Black.copy(0.22f) else p.surface3).labRowPress {
                                    main.playSearchQuery("${s.title} ${s.artist}")
                                }.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(GrooveGlyphs.Play, contentDescription = null, tint = if (isUser) Color.White else p.coral, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(s.title, style = LabType.RowBold.copy(fontSize = 13.sp), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(s.artist, style = LabType.Meta.copy(fontSize = 11.5.sp), color = p.inkSub, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
            vm.streaming?.let { st ->
                item("streaming") {
                    Row(
                        Modifier.widthIn(max = 304.dp).labSurface(LabRadii.Card).padding(13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (st.shown.isBlank()) {
                            LabEqBars(true, p.accent, Modifier.size(16.dp))
                            Spacer(Modifier.width(10.dp))
                            Text("Thinking…", style = LabType.Meta, color = p.inkSub)
                        } else {
                            Text(st.shown, style = LabType.Body, color = p.ink)
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LabField(
                input,
                { input = it },
                "Ask for songs or a playlist…",
                Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    val t = input; input = ""; vm.send(t) { input = it }
                }),
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(if (input.isNotBlank() && !vm.busy) p.accent else p.surface2).labPress(enabled = input.isNotBlank() && !vm.busy) {
                    val t = input; input = ""; vm.send(t) { input = it }
                },
                contentAlignment = Alignment.Center,
            ) {
                if (vm.busy) CircularProgressIndicator(strokeWidth = 2.dp, color = p.ink, modifier = Modifier.size(18.dp))
                else Icon(GrooveGlyphs.Send, contentDescription = "Send", tint = if (input.isNotBlank()) Color.White else p.inkMuted, modifier = Modifier.size(19.dp))
            }
        }
    }
}

@Composable
fun LabTogetherScreen(main: MainViewModel, startOnBlend: Boolean = false) {
    val p = lab
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val jam by main.jamRoom.collectAsState()
    val blend by main.sonicBlendResult.collectAsState()
    val blending by main.isBlending.collectAsState()
    var tab by rememberSaveable { mutableStateOf(if (startOnBlend) 1 else 0) }
    var code by remember { mutableStateOf("") }
    var friend by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        LabHeader("Listen Together", onBack = { actions.back() })
        Box(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
            LabSegmented(listOf("Jam Room", "Sonic Blend"), tab, { tab = it })
        }
        LazyColumn(contentPadding = PaddingValues(20.dp, 12.dp, 20.dp, bottom), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (tab == 0) {
                val room = jam
                if (room == null) {
                    item {
                        Column(Modifier.fillMaxWidth().labSurface(LabRadii.Panel).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Start a synced Jam", style = LabType.Section, color = p.ink)
                            Text("Share a room code so friends listen in perfect sync.", style = LabType.Meta, color = p.inkSub)
                            LabButton("Create room", { main.createJamRoom() }, Modifier.fillMaxWidth(), kind = LabBtnKind.Chalk, icon = Icons.Rounded.Group)
                        }
                    }
                    item {
                        Column(Modifier.fillMaxWidth().labSurface(LabRadii.Panel).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Join with code", style = LabType.Section, color = p.ink)
                            LabField(code, { code = it.uppercase() }, "Room code", Modifier.fillMaxWidth())
                            LabButton("Join room", { main.joinJamRoom(code.trim()) }, Modifier.fillMaxWidth(), enabled = code.trim().length >= 4)
                        }
                    }
                } else {
                    item {
                        Column(Modifier.fillMaxWidth().labSurface(LabRadii.Panel).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Live room", style = LabType.Group, color = p.live)
                            Text(room.roomCode, style = LabType.Display, color = p.ink)
                            Text("${room.participants.size} listening now", style = LabType.Meta, color = p.inkSub)
                            LabButton("Leave room", { main.leaveJamRoom() }, kind = LabBtnKind.Danger, height = 38.dp)
                        }
                    }
                }
            } else {
                item {
                    Column(Modifier.fillMaxWidth().labSurface(LabRadii.Panel).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Blend with a friend", style = LabType.Section, color = p.ink)
                        Text("Generate a shared playlist matching both of your libraries.", style = LabType.Meta, color = p.inkSub)
                        LabField(friend, { friend = it }, "@username", Modifier.fillMaxWidth())
                        LabButton("Generate Blend", { main.generateSonicBlend(friend.trim()) }, Modifier.fillMaxWidth(), kind = LabBtnKind.Chalk, loading = blending, enabled = friend.trim().length >= 2)
                    }
                }
                blend?.let { res ->
                    item {
                        Column(Modifier.fillMaxWidth().labSurface(LabRadii.Panel).padding(18.dp)) {
                            Text("${res.matchPercent}% match", style = LabType.Group, color = p.accent)
                            Text(res.blendName, style = LabType.TitleS, color = p.ink)
                            Text("${res.tracks.size} blended songs ready", style = LabType.Meta, color = p.inkSub, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LabImportScreen(vm: LibraryViewModel, main: MainViewModel) {
    val p = lab
    val actions = LocalLabActions.current
    val state by vm.uiState.collectAsState()
    var url by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        LabHeader("Import Playlist", onBack = { actions.back() }, subtitle = "Paste Spotify or YouTube Music URL")
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.fillMaxWidth().labSurface(LabRadii.Panel).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LabField(url, { url = it }, "https://open.spotify.com/playlist/...", Modifier.fillMaxWidth(), Icons.Rounded.Link, clearable = true)
                LabField(name, { name = it }, "Custom playlist name (optional)", Modifier.fillMaxWidth(), clearable = true)
                val busy = state.importState is ImportState.Parsing || state.importState is ImportState.Resolving
                LabButton("Import playlist", {
                    vm.startPlaylistImport(url.trim(), name.trim().ifBlank { null })
                }, Modifier.fillMaxWidth(), kind = LabBtnKind.Chalk, enabled = url.trim().startsWith("http"), loading = busy)
            }
            when (val st = state.importState) {
                is ImportState.Parsing -> Text(st.message, style = LabType.Meta, color = p.inkSub)
                is ImportState.Resolving -> Text("Matching ${st.playlistName}: ${st.resolvedCount} / ${st.totalCount}", style = LabType.Meta, color = p.inkSub)
                is ImportState.Failed -> Text(st.errorMessage, style = LabType.Meta, color = p.danger)
                is ImportState.Completed -> {
                    Text("Imported \"${st.playlist.name}\" (${st.matchedCount} / ${st.totalCount} songs)", style = LabType.RowBold, color = p.live)
                    st.note?.let { Text(it, style = LabType.Meta, color = p.inkSub) }
                    LabButton("Done", { vm.resetImportState(); actions.back() }, kind = LabBtnKind.Subtle)
                }
                ImportState.Idle -> {}
            }
        }
    }
}

@Composable
fun LabPublicPlaylistScreen(main: MainViewModel, publicId: String) {
    val p = lab
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val player by main.playerState.collectAsState()
    val scope = rememberCoroutineScope()
    var pl by remember(publicId) { mutableStateOf<com.groove.music.data.remote.dto.PublicPlaylistDto?>(null) }
    var error by remember(publicId) { mutableStateOf<String?>(null) }
    var stealing by remember(publicId) { mutableStateOf(false) }
    var stolenId by remember(publicId) { mutableStateOf<String?>(null) }

    LaunchedEffect(publicId) {
        main.publicPlaylist(publicId)
            .onSuccess { pl = it }
            .onFailure { error = it.message ?: "Couldn't load playlist" }
    }
    val tracks = remember(pl) { pl?.tracks?.map { it.toDomain() }.orEmpty() }
    val stealsLabel: (Int) -> String = { n -> if (n == 1) "Stolen once" else "Stolen $n times" }

    Column(Modifier.fillMaxSize()) {
        LabHeader(pl?.name ?: "Public Playlist", onBack = { actions.back() }, subtitle = pl?.let { "by ${it.ownerName} · ${it.trackCount} songs" })
        LazyColumn(contentPadding = PaddingValues(bottom = bottom + 16.dp), modifier = Modifier.fillMaxSize()) {
            val d = pl
            if (d == null) {
                item("wait") {
                    if (error != null) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(error.orEmpty(), style = LabType.Body, color = p.danger)
                            LabButton("Go back", { actions.back() }, kind = LabBtnKind.Subtle, height = 38.dp)
                        }
                    } else {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            com.groove.music.lab.design.LabSkeleton(Modifier.size(168.dp), LabRadii.Panel)
                            com.groove.music.lab.design.LabSkeleton(Modifier.width(180.dp).height(22.dp))
                            repeat(5) { com.groove.music.lab.design.LabSkeleton(Modifier.fillMaxWidth().height(54.dp)) }
                        }
                    }
                }
                return@LazyColumn
            }
            item("hero") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        LabArt(d.artworkUrl ?: d.previewArt.firstOrNull(), d.publicId, Modifier.size(116.dp), LabRadii.Card)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stealsLabel(d.steals), style = LabType.Meta.copy(fontWeight = FontWeight.Medium), color = p.accent)
                            Text(d.name, style = LabType.TitleS, color = p.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("by ${d.ownerName}", style = LabType.Meta, color = p.inkSub)
                            if (d.trophies > 0 || d.remixes > 0) {
                                Text(
                                    listOfNotNull(
                                        d.trophies.takeIf { it > 0 }?.let { if (it == 1) "1 battle win" else "$it battle wins" },
                                        d.remixes.takeIf { it > 0 }?.let { if (it == 1) "1 remix" else "$it remixes" },
                                    ).joinToString(" · "),
                                    style = LabType.Meta,
                                    color = p.inkMuted,
                                )
                            }
                        }
                    }
                    d.description?.takeIf { it.isNotBlank() }?.let { Text(it, style = LabType.Meta, color = p.inkSub) }
                    d.remixOf?.let { r ->
                        Text(
                            "Remix of \"${r.name}\" by ${r.ownerName}",
                            style = LabType.Meta,
                            color = p.accentInk,
                            modifier = Modifier.labPress { actions.openPublic(r.publicId) },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LabButton("Play", {
                            if (tracks.isNotEmpty()) main.playbackController.playQueue(tracks, 0)
                        }, kind = LabBtnKind.Chalk, icon = GrooveGlyphs.Play, enabled = tracks.isNotEmpty(), height = 40.dp)
                        when {
                            d.isMine -> LabButton("Your playlist", {}, kind = LabBtnKind.Subtle, enabled = false, height = 40.dp)
                            stolenId != null -> LabButton("Open in Library", { actions.openLocalPlaylist(stolenId!!) }, kind = LabBtnKind.Subtle, height = 40.dp)
                            else -> LabButton("Steal it", {
                                scope.launch {
                                    stealing = true
                                    main.stealPlaylist(d.publicId)
                                        .onSuccess { (newId, steals) ->
                                            stolenId = newId
                                            pl = d.copy(steals = steals)
                                            actions.notify("Stole \"${d.name}\" into your library")
                                        }
                                        .onFailure { actions.notify(it.message ?: "Couldn't steal playlist") }
                                    stealing = false
                                }
                            }, kind = LabBtnKind.Primary, loading = stealing, height = 40.dp)
                        }
                    }
                }
            }
            items(tracks.size, key = { i -> "pub_${tracks[i].id}_$i" }) { idx ->
                val t = tracks[idx]
                LabTrackRow(
                    track = t,
                    isCurrent = player.currentTrack?.id == t.id,
                    isPlaying = player.isPlaying,
                    showDivider = idx < tracks.lastIndex,
                    onClick = { main.playbackController.playQueue(tracks, idx) },
                    onLike = { main.toggleLike(t) },
                    onMore = { actions.openTrackMenu(t) },
                )
            }
            if (d.remixList.isNotEmpty()) {
                item("remix_hdr") {
                    Text("Remixes", style = LabType.Group, color = p.inkSub, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 20.dp, bottom = 6.dp))
                }
                items(d.remixList, key = { "rmx_${it.publicId}" }) { r ->
                    Row(
                        Modifier.fillMaxWidth().height(58.dp).labPress { actions.openPublic(r.publicId) }.padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LabArt(r.artworkUrl ?: r.previewArt.firstOrNull(), r.publicId, Modifier.size(42.dp), LabRadii.Thumb)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.name, style = LabType.Row, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("by ${r.ownerName}", style = LabType.Meta, color = p.inkSub, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
