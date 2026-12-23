package com.groove.music.ui.screens.social

import com.groove.music.ui.shell.tourTarget
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.groove.music.data.remote.dto.PublicJamRoomDto
import com.groove.music.data.remote.dto.PublicPlaylistDto
import com.groove.music.social.GrooveSocial
import com.groove.music.ui.LocalBottomInset
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.Art
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.FlatIcon
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.LetterAvatar
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.Mosaic
import com.groove.music.ui.design.PorcelainCover
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Spinner
import com.groove.music.ui.design.Tag
import com.groove.music.ui.design.TagTone
import com.groove.music.ui.design.WellField
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.isGrooveCover
import com.groove.music.ui.shell.ClaySheet
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.ScreenHeader
import com.groove.music.ui.shell.SheetHeader
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Community: curator charts, playlist battles, song bounties, public Jam rooms and taste twins,
 * with your music personality on top.
 */
@Composable
fun CommunityScreen(main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val bottom = LocalBottomInset.current
    var tab by rememberSaveable { mutableStateOf("charts") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom + 24.dp)) {
        item("head") {
            ScreenHeader("Community", actions::back)
            if (main.userSettings.value.aiEnabled) PersonalityCard(main, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 14.dp))
            Row(Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp).tourTarget("community_tabs"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("charts" to "Charts", "battles" to "Battles", "bounties" to "Asks", "rooms" to "Rooms", "twins" to "Twins").forEach { (k, l) ->
                    com.groove.music.ui.design.ClayChip(l, tab == k, { tab = k }, height = 34.dp)
                }
            }
        }
        item(tab) {
            when (tab) {
                "charts" -> Charts(main)
                "battles" -> Battles(main)
                "bounties" -> Bounties(main)
                "rooms" -> Rooms(main)
                else -> Twins(main)
            }
        }
    }
}

@Composable
private fun Loading() = Spinner(groove.ink, 20.dp, Modifier.padding(20.dp))

@Composable
private fun Note(text: String) = Text(text, style = GrooveType.BodyS, color = groove.inkSecondary, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))

@Composable
private fun CardArt(card: GrooveSocial.PublicCard, size: androidx.compose.ui.unit.Dp) {
    if (isGrooveCover(card.artworkUrl)) PorcelainCover(card.artworkUrl!!, Modifier.size(size).clip(Radii.Thumb))
    else Mosaic(card.previewArt.ifEmpty { listOfNotNull(card.artworkUrl) }, card.publicId, Modifier.size(size), Radii.Thumb)
}

// ---------------------------------------------------------------- charts
@Composable
private fun Charts(main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val d by main.social.chartsFlow.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { runCatching { main.social.charts() }.onFailure { if (d == null) error = it.message } }
    val c = d ?: return if (error != null) Note(error.orEmpty()) else com.groove.music.ui.design.SkeletonRanked(8)
    Column {
        Text("Top curators this week", style = GrooveType.Section, color = p.ink, modifier = Modifier.padding(horizontal = 20.dp))
        Note("Whose playlists got stolen the most. Badges at 5, 25 and 100 steals.")
        if (c.curators.isEmpty()) Note("No steals yet this week. Make a playlist public to get on the chart.")
        c.curators.forEachIndexed { i, row ->
            Row(Modifier.fillMaxWidth().clayClick(strength = 0.2f) { actions.open("profile/${row.user.id}") }.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", style = GrooveType.Item, color = p.inkSecondary, modifier = Modifier.width(24.dp))
                LetterAvatar(row.user.username, size = 38.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(row.user.username, style = GrooveType.Item, color = p.ink)
                    Text("${row.stealsThisWeek} this week · ${row.stealsTotal} all time", style = GrooveType.Meta, color = p.inkSecondary)
                }
                row.badge?.let { CuratorBadge(it) }
            }
        }
        Text("Most stolen playlists", style = GrooveType.Section, color = p.ink, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 18.dp))
        if (c.playlists.isEmpty()) Note("Nothing here yet.")
        c.playlists.forEach { pl ->
            Row(Modifier.fillMaxWidth().clayClick(strength = 0.2f) { actions.openPublic(pl.publicId) }.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                CardArt(pl, 48.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(pl.name, style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("by ${pl.ownerName} · ${pl.stealsThisWeek} steals", style = GrooveType.Meta, color = p.inkSecondary)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- battles
@Composable
private fun Battles(main: MainViewModel) {
    val p = groove
    val scope = rememberCoroutineScope()
    val d by main.social.battlesFlow.collectAsState()
    var starting by remember { mutableStateOf(false) }
    suspend fun load(force: Boolean = false) { runCatching { main.social.battles(force = force) } }
    LaunchedEffect(Unit) { load() }
    val b = d ?: return com.groove.music.ui.design.SkeletonCards(2, tall = true)
    Column {
        Note("Two public playlists, one theme, a week of votes. The winner gets a trophy.")
        ClayButton("Start a battle", { starting = true }, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), size = ButtonSize.Small, icon = GrooveIcons.Add)
        if (b.active.isEmpty()) Note("No battles running. Start one with your playlist.")
        b.active.forEach { battle -> BattleCard(battle) { side -> scope.launch { runCatching { main.social.vote(battle.id, side) }.onFailure { main.showNotice(it.message ?: "Couldn't vote") }; load(force = true) } } }
        if (b.recent.isNotEmpty()) Text("Recent results", style = GrooveType.Section, color = p.ink, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 16.dp))
        b.recent.forEach { battle -> BattleCard(battle, null) }
    }
    if (starting) StartBattleSheet(main, onDismiss = { starting = false }) { starting = false; scope.launch { load(force = true) } }
}

@Composable
private fun BattleCard(b: GrooveSocial.Battle, onVote: ((String) -> Unit)?) {
    val p = groove
    val actions = LocalActions.current
    val total = (b.votes.a + b.votes.b).coerceAtLeast(0)
    val showCounts = b.myVote != null || b.status == "finished"
    val daysLeft = ((b.endsAt - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0) + 1
    Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(b.theme, style = GrooveType.Item, color = p.ink, modifier = Modifier.weight(1f))
            Tag(if (b.status == "finished") (if (b.winner == "tie") "Tie" else "Finished") else if (daysLeft <= 1) "Ends today" else "$daysLeft days left", tone = TagTone.Mist)
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("a" to b.a, "b" to b.b).forEach { (side, card) ->
                val votes = if (side == "a") b.votes.a else b.votes.b
                val pct = if (total > 0) votes * 100 / total else 0
                Column(Modifier.weight(1f).clip(Radii.Card).then(if (b.winner == side) Modifier.background(p.bronze.copy(alpha = 0.18f)) else Modifier).padding(6.dp)) {
                    if (card != null) {
                        Box(Modifier.clayClick(strength = 0.2f) { actions.openPublic(card.publicId) }) { CardArt(card, 110.dp) }
                        Text(card.name, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        Text("by ${card.ownerName}", style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1)
                    } else Text("Made private", style = GrooveType.Meta, color = p.inkSecondary)
                    if (showCounts) Text("$pct% · $votes votes" + if (b.winner == side) " · 🏆" else "", style = GrooveType.Small, color = p.ink, modifier = Modifier.padding(top = 4.dp))
                    if (onVote != null && b.status == "active") ClayButton(if (b.myVote == side) "Your vote" else "Vote", { onVote(side) }, Modifier.padding(top = 6.dp).fillMaxWidth(), kind = if (b.myVote == side) Clay.Bronze else Clay.Cream, size = ButtonSize.Small)
                }
            }
        }
    }
}

@Composable
private fun StartBattleSheet(main: MainViewModel, onDismiss: () -> Unit, onStarted: () -> Unit) {
    val p = groove
    val scope = rememberCoroutineScope()
    var mine by remember { mutableStateOf<List<PublicPlaylistDto>?>(null) }
    var others by remember { mutableStateOf<List<PublicPlaylistDto>>(emptyList()) }
    var q by remember { mutableStateOf("") }
    var a by remember { mutableStateOf<String?>(null) }
    var b by remember { mutableStateOf<String?>(null) }
    var theme by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { mine = runCatching { main.myPublicPlaylists() }.getOrDefault(emptyList()) }
    LaunchedEffect(q, mine) { delay(300); others = runCatching { main.publicPlaylists(q, "steals") }.getOrDefault(emptyList()).filter { o -> mine.orEmpty().none { it.publicId == o.publicId } }.take(10) }
    ClaySheet(onDismiss) {
        SheetHeader("Start a playlist battle", onDismiss)
        WellField(theme, { theme = it }, "The theme, like “Best road trip playlist”", Modifier.fillMaxWidth())
        MonoLabel("YOUR PUBLIC PLAYLIST", Modifier.padding(top = 12.dp))
        val m = mine
        when {
            m == null -> com.groove.music.ui.design.SkeletonSongRows(3, horizontal = 0.dp)
            m.isEmpty() -> Text("Make one of your playlists public first (from its page).", style = GrooveType.BodyS, color = p.inkSecondary)
            else -> m.forEach { pl -> PickRow(pl.name, pl.publicId == a) { a = pl.publicId } }
        }
        MonoLabel("AGAINST", Modifier.padding(top = 12.dp))
        WellField(q, { q = it }, "Search public playlists", Modifier.fillMaxWidth(), leading = GrooveIcons.Search)
        others.forEach { pl -> PickRow("${pl.name} · ${pl.ownerName}", pl.publicId == b) { b = pl.publicId } }
        ClayButton("Start the battle", {
            val aa = a ?: return@ClayButton
            val bb = b ?: return@ClayButton
            busy = true
            scope.launch {
                runCatching { main.social.startBattle(aa, bb, theme.trim()) }
                    .onSuccess { main.showNotice("The battle is on. Voting runs for a week."); onStarted() }
                    .onFailure { main.showNotice(it.message ?: "Couldn't start it") }
                busy = false
            }
        }, Modifier.padding(top = 14.dp).fillMaxWidth(), enabled = a != null && b != null && theme.trim().length >= 2, loading = busy)
    }
}

@Composable
private fun PickRow(label: String, on: Boolean, onClick: () -> Unit) {
    val p = groove
    Row(Modifier.fillMaxWidth().clip(Radii.Thumb).then(if (on) Modifier.background(p.bronze.copy(alpha = 0.18f)) else Modifier).clayClick(strength = 0.2f, onClick = onClick).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (on) androidx.compose.material3.Icon(GrooveIcons.Check, contentDescription = null, tint = p.bronzeInk, modifier = Modifier.size(18.dp))
    }
}

// ---------------------------------------------------------------- bounties
@Composable
private fun Bounties(main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val d by main.social.bountiesFlow.collectAsState()
    var text by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>(null) }
    suspend fun load(force: Boolean = false) { runCatching { main.social.bounties(force = force) } }
    LaunchedEffect(Unit) { load() }
    Column {
        Note("Ask for songs, or answer someone else. When they pick your song, you get 10 points.")
        Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            WellField(text, { text = it }, "Looking for songs like…", Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            ClayButton("Ask", {
                val t = text.trim()
                scope.launch {
                    runCatching { main.social.postBounty(t) }.onSuccess { text = ""; load(force = true) }.onFailure { main.showNotice(it.message ?: "Couldn't post it") }
                }
            }, size = ButtonSize.Small, enabled = text.trim().length >= 4)
        }
        val b = d ?: return@Column com.groove.music.ui.design.SkeletonInbox(5)
        if (b.bounties.isEmpty()) Note("No open asks right now. Be the first.")
        b.bounties.forEach { x ->
            Row(Modifier.fillMaxWidth().clayClick(strength = 0.2f) { open = x.id }.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                LetterAvatar(x.username, size = 34.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(x.text, style = GrooveType.Item, color = p.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${x.username} · ${if (x.answers == 1) "1 answer" else "${x.answers} answers"}", style = GrooveType.Meta, color = p.inkSecondary)
                }
            }
        }
        if (b.leaders.isNotEmpty()) {
            Text("Top song finders", style = GrooveType.Section, color = p.ink, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 14.dp))
            b.leaders.forEachIndexed { i, l ->
                Row(Modifier.fillMaxWidth().clayClick(strength = 0.2f) { actions.open("profile/${l.id}") }.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", style = GrooveType.Item, color = p.inkSecondary, modifier = Modifier.width(24.dp))
                    Text(l.username, style = GrooveType.Item, color = p.ink, modifier = Modifier.weight(1f))
                    Tag("${l.points} pts", tone = TagTone.Mist)
                }
            }
        }
    }
    open?.let { id -> BountySheet(main, id) { open = null; scope.launch { load(force = true) } } }
}

@Composable
private fun BountySheet(main: MainViewModel, id: String, onDismiss: () -> Unit) {
    val p = groove
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    var d by remember { mutableStateOf<GrooveSocial.BountyDetail?>(null) }
    var picking by remember { mutableStateOf(false) }
    suspend fun load() { d = runCatching { main.social.bounty(id) }.getOrNull() }
    LaunchedEffect(id) { load() }
    ClaySheet(onDismiss) {
        val x = d
        SheetHeader(x?.bounty?.text ?: "Looking for songs", onDismiss)
        if (x == null) { com.groove.music.ui.design.SkeletonSongRows(4, horizontal = 0.dp); return@ClaySheet }
        if (x.answers.isEmpty()) Text("No answers yet.", style = GrooveType.BodyS, color = p.inkSecondary)
        x.answers.forEach { a ->
            val t = a.track.toTrack()
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Art(t.artworkUrl, t.id, Modifier.size(42.dp), Radii.Thumb)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title + if (a.picked) " · ✓ Picked" else "", style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${t.artist} · from ${a.username}" + if (a.note.isNotBlank()) " · “${a.note}”" else "", style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FlatIcon(GrooveIcons.Play, "Play ${t.title}", { actions.play(t) }, iconSize = 18.dp, box = 36.dp)
                if (x.isMine && !a.picked) ClayButton("Pick", { scope.launch { runCatching { main.social.pickAnswer(a.id) }; load() } }, kind = Clay.Cream, size = ButtonSize.Small)
            }
        }
        if (x.isMine) {
            if (x.bounty.status == "open") ClayButton("Close this ask", { scope.launch { runCatching { main.social.closeBounty(x.bounty.id) }; onDismiss() } }, Modifier.padding(top = 10.dp), kind = Clay.Cream, size = ButtonSize.Small)
        } else {
            ClayButton("Suggest a song", { picking = true }, Modifier.padding(top = 10.dp), size = ButtonSize.Small, icon = GrooveIcons.Music)
        }
    }
    if (picking) SongPickerSheet(main, onDismiss = { picking = false }) { track, note ->
        picking = false
        scope.launch { runCatching { main.social.answerBounty(id, track, note) }.onSuccess { load() }.onFailure { main.showNotice(it.message ?: "Couldn't send it") } }
    }
}

// ---------------------------------------------------------------- public Jam rooms
@Composable
private fun Rooms(main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    var rooms by remember { mutableStateOf<List<PublicJamRoomDto>?>(null) }
    var title by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { while (true) { rooms = main.publicJamRooms(); delay(15_000) } }
    Column {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            WellField(title, { title = it }, "Name your public room (optional)", Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            ClayButton("Start", { scope.launch { if (main.startPublicJam(title)) actions.openTogether() } }, size = ButtonSize.Small, icon = GrooveIcons.Users)
        }
        Note("Anyone can join a public room and listen along. The host picks the music.")
        val r = rooms ?: return@Column com.groove.music.ui.design.SkeletonCards(3)
        if (r.isEmpty()) Note("No public rooms are live right now.")
        r.forEach { room ->
            Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Art(room.nowPlaying?.artworkUrl, room.roomCode, Modifier.size(48.dp), Radii.Thumb)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(room.title, style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(room.nowPlaying?.let { "${it.title} · ${it.artist}" } ?: "Picking a song", style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${room.hostName} · ${room.listeners} listening", style = GrooveType.Small, color = p.inkMuted)
                }
                ClayButton("Join", { main.joinJamRoom(room.roomCode); actions.openTogether() }, size = ButtonSize.Small)
            }
        }
    }
}

// ---------------------------------------------------------------- taste twins
@Composable
private fun Twins(main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val d by main.social.twinsFlow.collectAsState()
    var asked by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(Unit) { runCatching { main.social.twins() } }
    val t = d ?: return Column { Note("Comparing your taste with other listeners…"); com.groove.music.ui.design.SkeletonPeople(5) }
    Column {
        Note("Listeners whose taste is closest to yours. Only people who let everyone find them show up (Settings → Privacy).")
        if (t.needMore) Note("Listen a little more first: twins need a few artists in your history to compare.")
        else if (t.twins.isEmpty()) Note("No twins yet. Check back as more people listen.")
        t.twins.forEach { tw ->
            Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.clayClick(strength = 0.2f) { actions.open("profile/${tw.id}") }) { LetterAvatar(tw.username, size = 42.dp) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(tw.username, style = GrooveType.Item, color = p.ink)
                    Text(if (tw.sharedArtists.isNotEmpty()) "You both play ${tw.sharedArtists.take(3).joinToString()}" else "Similar taste", style = GrooveType.Meta, color = p.inkSecondary, maxLines = 2)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${tw.match}%", style = GrooveType.Section, color = p.bronzeInk)
                    if (tw.isFriend) Tag("Friends", tone = TagTone.Mist)
                    else {
                        val done = tw.id in asked
                        ClayButton(if (done) "Requested" else "Add", {
                            scope.launch { runCatching { main.social.friendAction("request", tw.id) }.onSuccess { asked = asked + tw.id }.onFailure { main.showNotice(it.message ?: "Couldn't send it") } }
                        }, size = ButtonSize.Small, kind = if (done) Clay.Cream else Clay.Bronze, enabled = !done)
                    }
                }
            }
        }
    }
}
