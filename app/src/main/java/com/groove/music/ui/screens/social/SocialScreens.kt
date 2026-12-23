package com.groove.music.ui.screens.social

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.Track
import com.groove.music.social.GroovePush
import com.groove.music.social.GrooveSocial
import com.groove.music.ui.LocalBottomInset
import com.groove.music.ui.composerInsets
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.Art
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.ClayChip
import com.groove.music.ui.design.ClayIconButton
import com.groove.music.ui.design.FlatIcon
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.LetterAvatar
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.Mosaic
import com.groove.music.ui.design.PorcelainCover
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Segmented
import com.groove.music.ui.design.Spinner
import com.groove.music.ui.design.SwitchRow
import com.groove.music.ui.design.Tag
import com.groove.music.ui.design.TagTone
import com.groove.music.ui.design.WellField
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.isGrooveCover
import com.groove.music.ui.shell.ClaySheet
import com.groove.music.ui.shell.ConfirmDialog
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.ScreenHeader
import com.groove.music.ui.shell.SheetHeader
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Friends, profiles, messages, notifications and followed artists on Android. Same features as the
 * Windows app; everything goes through Groove's main API to the social service.
 */

private fun ago(ts: Long): String {
    val s = ((System.currentTimeMillis() - ts) / 1000).coerceAtLeast(1)
    return when {
        s < 60 -> "now"
        s < 3600 -> "${s / 60}m"
        s < 86_400 -> "${s / 3600}h"
        else -> "${s / 86_400}d"
    }
}

private fun hours(ms: Long): String {
    val h = ms / 3_600_000.0
    return when {
        h >= 10 -> "${h.toInt()} h"
        h >= 1 -> String.format(java.util.Locale.US, "%.1f h", h).replace(".0 h", " h")
        else -> "${ms / 60_000} min"
    }
}

@Composable
private fun PersonRow(name: String, sub: String?, online: Boolean = false, subColor: Color? = null, onOpen: () -> Unit, trailing: @Composable () -> Unit = {}) {
    val p = groove
    Row(Modifier.fillMaxWidth().clayClick(strength = 0.15f, onClick = onOpen).padding(horizontal = 20.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        LetterAvatar(name, size = 42.dp, online = online)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            sub?.let { Text(it, style = GrooveType.Meta, color = subColor ?: p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        trailing()
    }
}

// ================================================================== friends
@Composable
fun FriendsScreen(main: MainViewModel, initialTab: String = "friends") {
    val p = groove
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val bottom = LocalBottomInset.current
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    LaunchedEffect(initialTab) { tab = initialTab }
    val cachedFriends by main.social.friendsFlow.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    suspend fun load() {
        runCatching { main.social.friends() }.onSuccess { error = null }.onFailure { if (cachedFriends == null) error = it.message }
    }
    LaunchedEffect(Unit) {
        load()
        while (true) {
            delay(30_000)
            main.social.syncNow(includePresence = true)
        }
    }
    fun act(action: String, id: String, done: String? = null) {
        scope.launch {
            runCatching { main.social.friendAction(action, id) }
                .onSuccess { done?.let(main::showNotice); main.social.syncNow(includePresence = true) }
                .onFailure { main.showNotice(it.message ?: "Something went wrong") }
        }
    }
    val d = cachedFriends
    val req = (d?.incoming?.size ?: 0) + (d?.outgoing?.size ?: 0)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom + 24.dp)) {
        item("head") {
            ScreenHeader("Friends", actions::back) { FlatIcon(GrooveIcons.Chat, "Messages", { actions.open("messages") }) }
            KeyedSegmented(
                listOf("friends" to "Friends", "requests" to if (req > 0) "Requests · $req" else "Requests", "find" to "Find", "activity" to "Activity"),
                tab,
                { tab = it },
                Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp),
            )
            error?.let { Text(it, style = GrooveType.BodyS, color = p.alert, modifier = Modifier.padding(horizontal = 20.dp)) }
        }
        if (tab == "friends" || tab == "find") item("suggest") { SuggestionsRow(main) { scope.launch { load() } } }
        when (tab) {
            "friends" -> {
                if (d == null) item("wait") { if (error == null) com.groove.music.ui.design.SkeletonPeople(6) }
                else if (d.friends.isEmpty()) item("none") {
                    Column(Modifier.padding(20.dp)) {
                        Text("No friends yet", style = GrooveType.Section, color = p.ink)
                        Text("Find people by their Groove name and send a request.", style = GrooveType.BodyS, color = p.inkSecondary)
                        Spacer(Modifier.height(12.dp))
                        ClayButton("Find people", { tab = "find" }, size = ButtonSize.Medium)
                    }
                }
                else items(d.friends, key = { it.id }) { f ->
                    PersonRow(
                        f.username,
                        f.nowPlaying?.let { "♪ ${it.title} — ${it.artist}" } ?: if (f.online) "Online" else "Friends",
                        online = f.online,
                        subColor = if (f.nowPlaying != null) p.bronzeInk else null,
                        onOpen = { actions.open("profile/${f.id}") },
                    ) { FlatIcon(GrooveIcons.Chat, "Message ${f.username}", { actions.open("chat/${f.id}") }) }
                }
            }
            "requests" -> {
                item("in_h") { MonoLabel("WAITING FOR YOU", Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
                items(d?.incoming.orEmpty(), key = { "in_${it.id}" }) { r ->
                    PersonRow(r.username, "Sent ${ago(r.at)} ago", onOpen = { actions.open("profile/${r.id}") }) {
                        ClayButton("Accept", { act("accept", r.id, "You and ${r.username} are now friends") }, size = ButtonSize.Small)
                        Spacer(Modifier.width(6.dp))
                        ClayButton("Decline", { act("decline", r.id) }, kind = Clay.Cream, size = ButtonSize.Small)
                    }
                }
                if (d?.incoming.isNullOrEmpty()) item("in_none") { Text("No requests right now.", style = GrooveType.BodyS, color = p.inkSecondary, modifier = Modifier.padding(horizontal = 20.dp)) }
                item("out_h") { MonoLabel("YOU SENT", Modifier.padding(horizontal = 20.dp).padding(top = 18.dp, bottom = 8.dp)) }
                items(d?.outgoing.orEmpty(), key = { "out_${it.id}" }) { r ->
                    PersonRow(r.username, "Waiting for them", onOpen = { actions.open("profile/${r.id}") }) {
                        ClayButton("Cancel", { act("cancel", r.id) }, kind = Clay.Cream, size = ButtonSize.Small)
                    }
                }
            }
            "find" -> item("find") { FindPeople(main) { scope.launch { load() } } }
            else -> item("activity") { FriendsActivity(main) }
        }
    }
}

@Composable
private fun FindPeople(main: MainViewModel, onChanged: () -> Unit) {
    val p = groove
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    var q by rememberSaveable { mutableStateOf("") }
    var people by remember { mutableStateOf<List<GrooveSocial.Found>?>(null) }
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(q) {
        if (q.trim().removePrefix("@").length < 2) { people = null; searching = false; return@LaunchedEffect }
        searching = true
        delay(300)
        people = runCatching { main.social.search(q) }.getOrDefault(emptyList())
        searching = false
    }
    Column {
        WellField(q, { q = it }, "Search by Groove name, like @kahan", Modifier.padding(horizontal = 20.dp).fillMaxWidth(), leading = GrooveIcons.Search)
        Spacer(Modifier.height(8.dp))
        val list = people
        when {
            searching -> com.groove.music.ui.design.SkeletonPeople(3)
            list == null -> Text("Type at least two letters of their Groove name.", style = GrooveType.BodyS, color = p.inkSecondary, modifier = Modifier.padding(horizontal = 20.dp))
            list.isEmpty() -> Text("No one found. They may have hidden themselves from search.", style = GrooveType.BodyS, color = p.inkSecondary, modifier = Modifier.padding(horizontal = 20.dp))
            else -> list.forEach { f ->
                PersonRow(f.username, if (f.mutualFriends > 0) "${f.mutualFriends} mutual" else null, onOpen = { actions.open("profile/${f.id}") }) {
                    when (f.relation) {
                        "friends" -> Tag("Friends", tone = TagTone.Mist)
                        "outgoing" -> Tag("Requested")
                        "incoming" -> ClayButton("Respond", { actions.open("profile/${f.id}") }, size = ButtonSize.Small)
                        "blocked" -> Tag("Blocked", tone = TagTone.Alert)
                        else -> ClayButton("Add", {
                            scope.launch {
                                runCatching { main.social.friendAction("request", f.id) }
                                    .onSuccess { rel ->
                                        people = people?.map { x -> if (x.id == f.id) x.copy(relation = rel) else x }
                                        main.showNotice(if (rel == "friends") "You and ${f.username} are now friends" else "Request sent to ${f.username}")
                                        onChanged()
                                    }
                                    .onFailure { main.showNotice(it.message ?: "Couldn't send the request") }
                            }
                        }, size = ButtonSize.Small, icon = GrooveIcons.Add)
                    }
                }
            }
        }
    }
}

@Composable
private fun FriendsActivity(main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val items by main.social.feedFlow.collectAsState()
    LaunchedEffect(Unit) { while (true) { runCatching { main.social.feed() }; delay(30_000) } }
    val list = items
    Column {
        when {
            list == null -> com.groove.music.ui.design.SkeletonPeople(4, button = false)
            list.isEmpty() -> Text("When your friends play music, it shows up here.", style = GrooveType.BodyS, color = p.inkSecondary, modifier = Modifier.padding(20.dp))
            else -> list.forEach { it ->
                val t = it.track.toTrack()
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.clayClick(strength = 0.2f) { actions.open("profile/${it.friend.id}") }) { LetterAvatar(it.friend.username, size = 34.dp, online = it.live) }
                    Spacer(Modifier.width(10.dp))
                    Art(t.artworkUrl, t.title, Modifier.size(44.dp), Radii.Thumb)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.title, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (it.live) "${t.artist} · ${it.friend.username} is playing now" else "${t.artist} · ${it.friend.username}, ${ago(it.at)} ago",
                            style = GrooveType.Meta,
                            color = if (it.live) p.bronzeInk else p.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (t.id.isNotBlank()) {
                        FlatIcon(GrooveIcons.Play, "Play ${t.title}", { actions.playAll(listOf(t)) })
                        ClayButton("Snatch", {
                            main.playbackController.addToQueue(t)
                            main.showNotice("Snatched ${t.title} into your queue")
                            scope.launch { runCatching { main.social.friendAction("snatch", it.friend.id, t) } }
                        }, kind = Clay.Cream, size = ButtonSize.Small)
                    }
                }
            }
        }
    }
}

// ================================================================== profile
@Composable
fun ProfileScreen(main: MainViewModel, userId: String) {
    val p = groove
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val bottom = LocalBottomInset.current
    var prof by remember(userId) { mutableStateOf(main.social.cachedProfile(userId)) }
    var error by remember(userId) { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var bio by remember(userId) { mutableStateOf(prof?.user?.bio.orEmpty()) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var reporting by remember { mutableStateOf(false) }
    suspend fun load(force: Boolean = false) {
        runCatching { main.social.profile(userId, force = force) }.onSuccess { prof = it; bio = it.user.bio; error = null }.onFailure { if (prof == null) error = it.message }
    }
    LaunchedEffect(userId) { load() }
    fun act(action: String, done: String? = null) {
        scope.launch {
            runCatching { main.social.friendAction(action, userId) }
                .onSuccess { done?.let(main::showNotice); load(force = true); main.social.syncNow(includePresence = true) }
                .onFailure { main.showNotice(it.message ?: "Something went wrong") }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom + 24.dp)) {
        item("head") { ScreenHeader("Profile", actions::back) }
        val d = prof
        if (d == null) {
            item("wait") {
                if (error != null) Text(error.orEmpty(), style = GrooveType.Body, color = p.inkSecondary, modifier = Modifier.padding(20.dp))
                else com.groove.music.ui.design.SkeletonProfile()
            }
            return@LazyColumn
        }
        val isMe = d.relation == "self"
        item("who") {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LetterAvatar(d.user.username, size = 84.dp, online = d.nowPlaying != null)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text("@${d.user.username}", style = GrooveType.Title, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull("${d.friendCount} friends", d.mutualFriends.count.takeIf { it > 0 }?.let { "$it mutual" }, d.blend?.let { "${it.matchPercent}% match" }).joinToString(" · "),
                            style = GrooveType.Meta,
                            color = p.inkSecondary,
                        )
                    }
                }
                if (editing) {
                    WellField(bio, { bio = it }, "A line about you and your music", Modifier.padding(top = 12.dp).fillMaxWidth())
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ClayButton("Save", { scope.launch { runCatching { main.social.saveProfile(bio = bio) }; editing = false; load() } }, size = ButtonSize.Small)
                        ClayButton("Cancel", { editing = false }, kind = Clay.Cream, size = ButtonSize.Small)
                    }
                } else if (d.user.bio.isNotBlank() || isMe) {
                    Text(d.user.bio.ifBlank { "Add a line about you and your music." }, style = GrooveType.Body, color = p.inkSecondary, modifier = Modifier.padding(top = 10.dp))
                }
                d.curator?.let { c ->
                    val bits = listOfNotNull(c.steals.takeIf { it > 0 }?.let { "Playlists stolen $it times" }, c.bountyPoints.takeIf { it > 0 }?.let { "$it song finder points" })
                    if (bits.isNotEmpty()) Text(bits.joinToString(" · "), style = GrooveType.Meta, color = p.inkSecondary, modifier = Modifier.padding(top = 8.dp))
                    c.badge?.let { CuratorBadge(it, Modifier.padding(top = 8.dp)) }
                }
                if (main.userSettings.value.aiEnabled && (isMe || (d.relation == "friends" && d.listening != null))) {
                    PersonalityCard(main, if (isMe) null else userId, if (isMe) null else d.user.username, Modifier.padding(top = 14.dp))
                }
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (d.relation) {
                        "self" -> ClayButton("Edit bio", { editing = true }, kind = Clay.Cream, size = ButtonSize.Small, icon = GrooveIcons.Edit)
                        "friends" -> {
                            ClayButton("Message", { actions.open("chat/$userId") }, size = ButtonSize.Small, icon = GrooveIcons.Chat)
                            ClayButton("Ask to Blend", {
                                scope.launch {
                                    runCatching { main.social.askToBlend(userId) }
                                        .onSuccess { main.showNotice("Blend request sent"); actions.open("chat/$userId") }
                                        .onFailure { main.showNotice(it.message ?: "Couldn't send it") }
                                }
                            }, kind = Clay.Cream, size = ButtonSize.Small, icon = GrooveIcons.Sparkle)
                        }
                        "incoming" -> {
                            ClayButton("Accept", { act("accept", "You and ${d.user.username} are now friends") }, size = ButtonSize.Small)
                            ClayButton("Decline", { act("decline") }, kind = Clay.Cream, size = ButtonSize.Small)
                        }
                        "outgoing" -> ClayButton("Cancel request", { act("cancel") }, kind = Clay.Cream, size = ButtonSize.Small)
                        "blocked" -> ClayButton("Unblock", { act("unblock", "Unblocked") }, kind = Clay.Cream, size = ButtonSize.Small)
                        else -> ClayButton("Add friend", { act("request", "Request sent to ${d.user.username}") }, size = ButtonSize.Small, icon = GrooveIcons.Add)
                    }
                }
                if (!isMe && d.relation != "blocked") {
                    Row(Modifier.padding(top = 6.dp)) {
                        if (d.relation == "friends") Text("Remove", style = GrooveType.ItemS, color = p.inkSecondary, modifier = Modifier.clayClick(strength = 0.1f) { confirm = "remove" }.padding(8.dp))
                        Text("Block", style = GrooveType.ItemS, color = p.inkSecondary, modifier = Modifier.clayClick(strength = 0.1f) { confirm = "block" }.padding(8.dp))
                        Text("Report", style = GrooveType.ItemS, color = p.inkSecondary, modifier = Modifier.clayClick(strength = 0.1f) { reporting = true }.padding(8.dp))
                    }
                }
            }
        }
        item("listening") {
            Column(Modifier.padding(20.dp).fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(16.dp)) {
                MonoLabel("LISTENING")
                val l = d.listening
                if (l == null) {
                    Text(if (d.relation == "friends") "${d.user.username} keeps their listening private." else "Become friends to see their listening.", style = GrooveType.BodyS, color = p.inkSecondary, modifier = Modifier.padding(top = 6.dp))
                } else {
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                        Column { Text(hours(l.weekMs), style = GrooveType.Numeric, color = p.ink); Text("this week · ${l.weekPlays} plays", style = GrooveType.Meta, color = p.inkSecondary) }
                        Column { Text(hours(l.totalMs), style = GrooveType.Numeric, color = p.ink); Text("in total · ${l.totalPlays} plays", style = GrooveType.Meta, color = p.inkSecondary) }
                    }
                    d.nowPlaying?.let { Text("♪ Now playing ${it.title} — ${it.artist}", style = GrooveType.BodyS, color = p.bronzeInk, modifier = Modifier.padding(top = 8.dp)) }
                    if (l.topArtists.isNotEmpty()) {
                        LazyRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(l.topArtists) { a -> Tag(a.artist) } }
                    }
                }
            }
        }
        if (d.followedArtists.isNotEmpty()) item("artists") {
            Column {
                Text(if (isMe) "Artists you follow" else "Artists ${d.user.username} follows", style = GrooveType.Section, color = p.ink, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                ArtistRow(d.followedArtists)
            }
        }
        if (d.publicPlaylists.isNotEmpty()) item("public") {
            Column {
                Text("Public playlists", style = GrooveType.Section, color = p.ink, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 18.dp, bottom = 8.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(d.publicPlaylists, key = { it.publicId }) { pl ->
                        Column(Modifier.width(140.dp).clayClick(strength = 0.3f) { actions.openPublic(pl.publicId) }) {
                            if (isGrooveCover(pl.artworkUrl)) PorcelainCover(pl.artworkUrl!!, Modifier.fillMaxWidth().aspectRatio(1f).clip(Radii.Tile))
                            else Mosaic(pl.previewArt.ifEmpty { listOfNotNull(pl.artworkUrl) }, pl.publicId, Modifier.fillMaxWidth().aspectRatio(1f), Radii.Tile)
                            Text(pl.name, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                            MonoLabel("Stolen ${pl.steals}×")
                        }
                    }
                }
            }
        }
        if (isMe) item("privacy") { PrivacySection(main, Modifier.padding(20.dp)) }
    }
    confirm?.let { which ->
        ConfirmDialog(
            if (which == "block") "Block ${prof?.user?.username}?" else "Remove ${prof?.user?.username}?",
            if (which == "block") "They won't be able to find you, message you or send requests. They aren't told." else "You can send a new request later.",
            if (which == "block") "Block" else "Remove",
            onConfirm = { confirm = null; act(which, if (which == "block") "Blocked" else null) },
            onDismiss = { confirm = null },
            destructive = true,
        )
    }
    if (reporting) ReportSheet(main, userId, prof?.user?.username.orEmpty()) { reporting = false }
}

@Composable
fun ReportSheet(main: MainViewModel, userId: String, name: String, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var reason by remember { mutableStateOf("") }
    ClaySheet(onDismiss) {
        SheetHeader("Report $name", onDismiss)
        WellField(reason, { reason = it }, "What happened?", Modifier.fillMaxWidth().padding(top = 8.dp))
        Spacer(Modifier.height(16.dp))
        ClayButton("Send report", {
            scope.launch {
                runCatching { main.social.report(userId, reason) }
                main.showNotice("Thanks. An admin will look at it.")
                onDismiss()
            }
        }, Modifier.fillMaxWidth(), enabled = reason.trim().length >= 3)
    }
}

/** Privacy: who can find you, and what friends see. */
@Composable
fun PrivacySection(main: MainViewModel, modifier: Modifier = Modifier, inCard: Boolean = false) {
    val p = groove
    val scope = rememberCoroutineScope()
    val myProf by main.social.myProfileFlow.collectAsState()
    var privacy by remember(myProf?.privacy) { mutableStateOf(myProf?.privacy) }
    LaunchedEffect(Unit) { privacy = runCatching { main.social.myProfile().privacy }.getOrNull() ?: privacy }
    val pr = privacy ?: return
    fun save(next: GrooveSocial.Privacy) {
        privacy = next
        scope.launch { runCatching { main.social.saveProfile(privacy = next) } }
    }
    val cardMod = if (inCard) modifier.fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(16.dp) else modifier.fillMaxWidth()
    Column(cardMod) {
        Text("Privacy", style = GrooveType.Section, color = p.ink, modifier = Modifier.padding(bottom = 8.dp))
        Text("Who can find you by your Groove name", style = GrooveType.ItemS, color = p.ink, modifier = Modifier.padding(bottom = 6.dp))
        KeyedSegmented(listOf("everyone" to "Everyone", "friends_of_friends" to "Friends of friends", "nobody" to "No one"), pr.discoverable, { save(pr.copy(discoverable = it)) })
        Spacer(Modifier.height(8.dp))
        SwitchRow("Friends see what I'm playing", pr.showNowPlaying, { save(pr.copy(showNowPlaying = it)) }, note = "Your now playing and recent songs in their Activity")
        SwitchRow("Friends see my listening time", pr.showListening, { save(pr.copy(showListening = it)) }, note = "Hours, plays and top artists on your profile")
    }
}

// ================================================================== messages
@Composable
fun MessagesScreen(main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val bottom = LocalBottomInset.current
    val list by main.social.conversationsFlow.collectAsState()
    LaunchedEffect(Unit) {
        runCatching { main.social.conversations() }
        while (true) {
            delay(15_000)
            main.social.syncNow(includePresence = true)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom + 24.dp)) {
        item("head") { ScreenHeader("Messages", actions::back) { FlatIcon(GrooveIcons.Users, "Friends", { actions.open("friends?tab=friends") }) } }
        val l = list
        when {
            l == null -> item("wait") { com.groove.music.ui.design.SkeletonInbox(8) }
            l.isEmpty() -> item("none") { Text("No chats yet. Open a friend's profile and tap Message.", style = GrooveType.BodyS, color = p.inkSecondary, modifier = Modifier.padding(20.dp)) }
            else -> items(l, key = { it.convId }) { c ->
                PersonRow(c.with.username, c.last?.preview, online = c.with.online, onOpen = { actions.open("chat/${c.with.id}") }) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(ago(c.lastAt), style = GrooveType.Small, color = p.inkMuted)
                        if (c.unread > 0) Box(Modifier.padding(top = 4.dp).size(20.dp).clay(Clay.Bronze, Radii.Circle), contentAlignment = Alignment.Center) {
                            Text("${c.unread}", style = GrooveType.Small.copy(fontSize = 10.sp), color = p.onBronze)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChatThreadScreen(main: MainViewModel, withId: String) {
    val p = groove
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val cloud by main.cloudAccount.collectAsState()
    val me = cloud.userId.orEmpty()
    val cachedThread by remember(withId) { main.social.threadFlow(withId) }.collectAsState()
    var thread by remember(withId) { mutableStateOf(cachedThread) }
    LaunchedEffect(cachedThread) {
        if (cachedThread != null) thread = cachedThread
    }
    var error by remember { mutableStateOf<String?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    var blocking by remember { mutableStateOf(false) }
    var grooveBusy by remember { mutableStateOf(false) }
    val pendingMsgs = remember(withId) { mutableStateListOf<GrooveSocial.Message>() }
    var localSeq by remember(withId) { mutableStateOf(0) }
    val list = rememberLazyListState()
    DisposableEffect(withId) {
        GroovePush.currentActiveChatUserId = withId
        onDispose { if (GroovePush.currentActiveChatUserId == withId) GroovePush.currentActiveChatUserId = null }
    }
    suspend fun load() {
        runCatching { main.social.thread(withId) }
            .onSuccess { t ->
                val confirmedIds = t.messages.map { it.id }.toSet()
                val confirmedClientIds = t.messages.mapNotNull { it.clientId }.toSet()
                pendingMsgs.removeAll { it.id in confirmedIds || (it.clientId != null && it.clientId in confirmedClientIds) }
                thread = t.copy(songBox = t.songBox ?: thread?.songBox)
                error = null
            }
            .onFailure { if (thread == null) error = it.message }
    }
    fun appendConfirmed(cid: String, confirmed: GrooveSocial.Message?) {
        pendingMsgs.removeAll { it.id == cid || it.clientId == cid }
        if (confirmed != null) {
            thread = thread?.let { cur ->
                cur.copy(messages = cur.messages.filter { it.id != confirmed.id && (confirmed.clientId == null || it.clientId != confirmed.clientId) } + confirmed)
            }
        }
        scope.launch { runCatching { load() } }
    }
    fun markFailed(cid: String) {
        val idx = pendingMsgs.indexOfFirst { it.id == cid }
        if (idx >= 0) pendingMsgs[idx] = pendingMsgs[idx].copy(pending = false, failed = true)
    }
    fun sendTextNow(clean: String) {
        val cid = "local_${++localSeq}_${System.currentTimeMillis()}"
        pendingMsgs += GrooveSocial.Message(
            id = cid,
            clientId = cid,
            from = me,
            to = withId,
            kind = "text",
            text = clean,
            createdAt = System.currentTimeMillis(),
            pending = true,
        )
        scope.launch {
            runCatching { main.social.sendText(withId, clean, clientId = cid) }
                .onSuccess { appendConfirmed(cid, it) }
                .onFailure { markFailed(cid); main.showNotice(it.message ?: "Couldn't send it") }
        }
    }
    fun sendSongNow(track: Track, note: String) {
        val cleanNote = note.trim()
        val cid = "local_${++localSeq}_${System.currentTimeMillis()}"
        pendingMsgs += GrooveSocial.Message(
            id = cid,
            clientId = cid,
            from = me,
            to = withId,
            kind = "song",
            note = cleanNote,
            track = GrooveSocial.SongCard.fromTrack(track),
            createdAt = System.currentTimeMillis(),
            pending = true,
        )
        scope.launch {
            runCatching { main.social.sendSong(withId, track, cleanNote, clientId = cid) }
                .onSuccess { appendConfirmed(cid, it) }
                .onFailure { markFailed(cid); main.showNotice(it.message ?: "Couldn't send it") }
        }
    }
    fun sendBlendNow() {
        val cid = "local_${++localSeq}_${System.currentTimeMillis()}"
        pendingMsgs += GrooveSocial.Message(
            id = cid,
            clientId = cid,
            from = me,
            to = withId,
            kind = "blend_request",
            blend = GrooveSocial.BlendCard(status = "pending"),
            createdAt = System.currentTimeMillis(),
            pending = true,
        )
        scope.launch {
            runCatching { main.social.askToBlend(withId, clientId = cid) }
                .onSuccess { appendConfirmed(cid, it) }
                .onFailure { markFailed(cid); main.showNotice(it.message ?: "Couldn't send it") }
        }
    }
    fun retryPending(m: GrooveSocial.Message) {
        pendingMsgs.removeAll { it.id == m.id }
        when (m.kind) {
            "text" -> sendTextNow(m.text)
            "song" -> m.track?.let { sendSongNow(it.toTrack(), m.note) }
            "blend_request" -> sendBlendNow()
        }
    }
    val displayed = remember(thread?.messages, pendingMsgs.toList()) {
        val server = thread?.messages.orEmpty()
        val serverIds = server.map { it.id }.toSet()
        val serverClientIds = server.mapNotNull { it.clientId }.toSet()
        server + pendingMsgs.filter { it.id !in serverIds && (it.clientId == null || it.clientId !in serverClientIds) }
    }
    LaunchedEffect(withId) { while (true) { load(); delay(4_000) } }
    LaunchedEffect(displayed.size, grooveBusy) {
        val last = displayed.size + (if (grooveBusy) 1 else 0) - 1
        if (last >= 0) list.animateScrollToItem(last)
    }
    // @Groove: Groove AI picks songs for both of you and posts them in the chat.
    fun askGroove(prompt: String) {
        if (grooveBusy) return
        grooveBusy = true
        scope.launch {
            runCatching {
                val duo = main.ai.duo(withId, prompt)
                val tracks = main.resolveAiSongs(duo.songs.map { it.title to it.artist })
                if (tracks.isEmpty()) error("Groove AI couldn't find those songs right now. Try again.")
                main.social.sendGroovePick(withId, duo.reply, tracks)
            }.onSuccess { load() }.onFailure { main.showNotice(it.message ?: "Groove AI hit a problem") }
            grooveBusy = false
        }
    }
    // Listen together: open (or reuse) your Jam room and invite them into it.
    fun listenTogether() {
        scope.launch {
            val code = main.jamCodeForInvite() ?: return@launch
            val cid = "local_${++localSeq}_${System.currentTimeMillis()}"
            pendingMsgs += GrooveSocial.Message(
                id = cid,
                clientId = cid,
                from = me,
                to = withId,
                kind = "jam_invite",
                jam = GrooveSocial.JamRef(roomCode = code),
                createdAt = System.currentTimeMillis(),
                pending = true,
            )
            runCatching { main.social.sendJamInvite(withId, code, clientId = cid) }
                .onSuccess { appendConfirmed(cid, it); actions.openTogether() }
                .onFailure { markFailed(cid); main.showNotice(it.message ?: "Couldn't send it") }
        }
    }
    fun sendText() {
        val clean = text.trim()
        if (clean.isEmpty()) return
        Regex("^@groove\\b[\\s,:]*", RegexOption.IGNORE_CASE).find(clean)?.let { at ->
            text = ""
            askGroove(clean.substring(at.value.length))
            return
        }
        text = ""
        sendTextNow(clean)
    }
    val t = thread
    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenHeader(t?.with?.username ?: "Chat", actions::back) {
            FlatIcon(GrooveIcons.User, "Profile", { actions.open("profile/$withId") })
            if (t?.with?.relation == "friends") {
                FlatIcon(GrooveIcons.Radio, "Listen together", { listenTogether() })
                FlatIcon(GrooveIcons.Users, "Ask to Blend", { sendBlendNow() })
            }
            if (t != null) FlatIcon(if (t.muted) GrooveIcons.Volume else GrooveIcons.Megaphone, if (t.muted) "Unmute" else "Mute", { scope.launch { runCatching { main.social.mute(withId, !t.muted) }; load() } })
            FlatIcon(GrooveIcons.Shield, "Report", { reporting = true })
        }
        if (t == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (error != null) Text(error.orEmpty(), style = GrooveType.Body, color = p.inkSecondary) else com.groove.music.ui.design.SkeletonChat()
            }
            return@Column
        }
        t.songBox?.takeIf { it.isNotEmpty() }?.let { box -> SongBox(main, box) }
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (displayed.isEmpty()) item("hi") { Text("Say hi, or send ${t.with.username} a song.", style = GrooveType.BodyS, color = p.inkSecondary, modifier = Modifier.padding(20.dp)) }
            items(displayed, key = { it.id }) { m -> MessageBubble(main, m, mine = m.from == me, onChanged = { scope.launch { load() } }, onRetry = { retryPending(m) }) }
            if (grooveBusy) item("groove_busy") {
                Row(Modifier.clay(Clay.Satin, Radii.Card).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(GrooveIcons.Sparkle, contentDescription = null, tint = p.bronzeInk, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Groove AI is picking songs for you both…", style = GrooveType.BodyS, color = p.ink)
                    Spacer(Modifier.width(10.dp))
                    com.groove.music.ui.screens.ai.EqualizerBars(p.bronze, Modifier.size(width = 22.dp, height = 14.dp))
                }
            }
        }
        if (t.with.relation == "friends") {
            Row(Modifier.composerInsets().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                FlatIcon(GrooveIcons.Music, "Send a song", { picking = true })
                FlatIcon(GrooveIcons.Sparkle, "Ask Groove AI for songs you'll both like", { askGroove(text.trim().also { text = "" }) })
                WellField(
                    text, { text = it }, "Message, or @Groove for songs", Modifier.weight(1f),
                    height = 46.dp,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { sendText() }),
                )
                Spacer(Modifier.width(6.dp))
                ClayIconButton(GrooveIcons.Next, "Send", { sendText() }, size = 44.dp)
            }
        } else {
            Text("You can only message friends.", style = GrooveType.BodyS, color = p.inkSecondary, modifier = Modifier.composerInsets().padding(16.dp))
        }
    }
    if (picking) SongPickerSheet(main, onDismiss = { picking = false }) { track, note ->
        picking = false
        sendSongNow(track, note)
    }
    if (reporting) ReportSheet(main, withId, t?.with?.username.orEmpty()) { reporting = false }
    if (blocking) ConfirmDialog("Block ${t?.with?.username}?", "They won't be able to message you or find you.", "Block", onConfirm = {
        blocking = false
        scope.launch { runCatching { main.social.friendAction("block", withId) }; actions.back() }
    }, onDismiss = { blocking = false }, destructive = true)
}

@Composable
private fun SongBox(main: MainViewModel, items: List<GrooveSocial.Message>) {
    val p = groove
    val actions = LocalActions.current
    Column(Modifier.padding(bottom = 4.dp)) {
        MonoLabel("SONG BOX · ${items.size}", Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(items, key = { "box_${it.id}" }) { m ->
                val tracks = when (m.kind) {
                    "song", "clip" -> listOfNotNull(m.track?.toTrack())
                    "playlist" -> m.playlist?.tracks.orEmpty().map { it.toTrack() }
                    "groove_pick" -> m.groove?.tracks.orEmpty().map { it.toTrack() }
                    else -> m.blend?.tracks.orEmpty().map { it.toTrack() }
                }
                val title = m.track?.title ?: m.playlist?.name ?: m.blend?.name ?: if (m.kind == "groove_pick") "Groove AI picks" else ""
                val art = m.track?.artworkUrl ?: m.playlist?.artworkUrl ?: tracks.firstOrNull()?.artworkUrl
                Column(Modifier.width(96.dp).clayClick(strength = 0.3f) {
                    val clip = m.clip
                    if (m.kind == "clip" && clip != null && tracks.isNotEmpty()) main.snippet.play(m.id, tracks.first(), clip.startMs, clip.endMs)
                    else if (tracks.isNotEmpty()) actions.playAll(tracks)
                }) {
                    if (isGrooveCover(art)) PorcelainCover(art!!, Modifier.size(96.dp).clip(Radii.Thumb)) else Art(art, m.id, Modifier.size(96.dp), Radii.Thumb)
                    Text(title, style = GrooveType.Small, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(main: MainViewModel, m: GrooveSocial.Message, mine: Boolean, onChanged: () -> Unit, onRetry: () -> Unit = {}) {
    val p = groove
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    var reacting by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().alpha(if (m.pending) 0.78f else 1f).pointerInput(m.id, m.pending, m.failed) {
            detectTapGestures(onLongPress = { if (!m.pending && !m.failed) reacting = !reacting })
        },
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
    ) {
        if (m.note.isNotBlank()) Text("“${m.note}”", style = GrooveType.BodyS, color = p.inkSecondary, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
        when (m.kind) {
            "text" -> Text(
                m.text,
                style = GrooveType.Body,
                color = if (mine) p.onMocha else p.ink,
                modifier = Modifier.widthIn(max = 290.dp).clay(if (mine) Clay.Mocha else Clay.Satin, Radii.Card).padding(horizontal = 14.dp, vertical = 9.dp),
            )
            "song" -> m.track?.let { c ->
                val t = c.toTrack()
                Row(Modifier.widthIn(max = 320.dp).clay(Clay.Satin, Radii.Card).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Art(t.artworkUrl, t.id, Modifier.size(48.dp), Radii.Thumb)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f, fill = false).widthIn(max = 150.dp)) {
                        Text(t.title, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(t.artist, style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FlatIcon(GrooveIcons.Heart, "Like", { main.toggleLike(t) }, iconSize = 18.dp, box = 36.dp)
                    FlatIcon(GrooveIcons.Add, "Add to queue", { main.playbackController.addToQueue(t); main.showNotice("Added ${t.title} to the queue") }, iconSize = 18.dp, box = 36.dp)
                    FlatIcon(GrooveIcons.Play, "Play ${t.title}", { actions.playAll(listOf(t)) }, iconSize = 18.dp, box = 36.dp)
                }
            }
            "playlist" -> m.playlist?.let { pl ->
                val tracks = pl.tracks.map { it.toTrack() }
                Column(Modifier.widthIn(max = 320.dp).clay(Clay.Satin, Radii.Card).padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isGrooveCover(pl.artworkUrl)) PorcelainCover(pl.artworkUrl!!, Modifier.size(56.dp).clip(Radii.Thumb))
                        else Mosaic(tracks.mapNotNull { it.artworkUrl }.take(4), m.id, Modifier.size(56.dp), Radii.Thumb)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(pl.name, style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${tracks.size} songs", style = GrooveType.Meta, color = p.inkSecondary)
                        }
                    }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ClayButton("Play", { actions.playAll(tracks) }, size = ButtonSize.Small, icon = GrooveIcons.Play)
                        ClayButton("Save", { main.saveAiPlaylist(pl.name, pl.description.orEmpty(), tracks, pl.artworkUrl?.takeIf { isGrooveCover(it) }) }, kind = Clay.Cream, size = ButtonSize.Small, icon = GrooveIcons.Add)
                    }
                }
            }
            "blend_request" -> {
                val status = m.blend?.status ?: "pending"
                Column(Modifier.widthIn(max = 300.dp).clay(Clay.Satin, Radii.Card).padding(12.dp)) {
                    Text(if (mine) "You asked to Blend" else "Wants to Blend with you", style = GrooveType.Item, color = p.ink)
                    Text("A playlist mixed from both of your tastes.", style = GrooveType.Meta, color = p.inkSecondary)
                    if (status == "pending" && !mine) {
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ClayButton("Accept", { scope.launch { runCatching { main.social.answerBlend(m.id, true) }.onFailure { main.showNotice(it.message ?: "Couldn't Blend") }; onChanged() } }, size = ButtonSize.Small)
                            ClayButton("Decline", { scope.launch { runCatching { main.social.answerBlend(m.id, false) }; onChanged() } }, kind = Clay.Cream, size = ButtonSize.Small)
                        }
                    } else {
                        Tag(when (status) { "accepted" -> "Accepted"; "declined" -> "Declined"; else -> "Waiting" }, Modifier.padding(top = 8.dp), tone = if (status == "accepted") TagTone.Mist else TagTone.Well)
                    }
                }
            }
            "clip" -> m.track?.let { c -> m.clip?.let { clip -> ClipBubble(main, m.id, c.toTrack(), clip, if (clip.lines.isEmpty()) "HOOK" else "LYRIC CLIP") } }
            "jam_invite" -> m.jam?.let { JamInviteBubble(main, it, mine) }
            "groove_pick" -> GroovePickBubble(main, m)
            "blend_ready" -> m.blend?.let { b ->
                val tracks = b.tracks.map { it.toTrack() }
                Column(Modifier.widthIn(max = 320.dp).clay(Clay.Satin, Radii.Card).padding(12.dp)) {
                    MonoLabel("BLEND READY")
                    Text(b.name.orEmpty(), style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${b.matchPercent}% match · ${tracks.size} songs", style = GrooveType.Meta, color = p.inkSecondary)
                    if (b.sharedArtists.isNotEmpty()) Text("You both play ${b.sharedArtists.take(3).joinToString()}.", style = GrooveType.Small, color = p.inkSecondary)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ClayButton("Play", { actions.playAll(tracks) }, size = ButtonSize.Small, icon = GrooveIcons.Play)
                        ClayButton("Save", { main.saveAiPlaylist(b.name ?: "Blend", "${b.matchPercent}% taste match", tracks, null) }, kind = Clay.Cream, size = ButtonSize.Small, icon = GrooveIcons.Add)
                    }
                }
            }
        }
        if (reacting) ReactionPicker { emoji ->
            reacting = false
            scope.launch { runCatching { main.social.react(m.id, emoji) }.onSuccess { onChanged() } }
        }
        Row(
            Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(ago(m.createdAt), style = GrooveType.Small.copy(fontSize = 10.sp), color = p.inkMuted)
            if (mine) {
                when {
                    m.failed -> Text(
                        "· Tap to retry",
                        style = GrooveType.Small.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        color = p.alert,
                        modifier = Modifier.clayClick(strength = 0.2f, onClick = onRetry),
                    )
                    m.pending -> Text("· ♪ cueing", style = GrooveType.Small.copy(fontSize = 10.sp), color = p.inkMuted)
                    m.readAt != null -> Text(
                        "· ♫ heard",
                        style = GrooveType.Small.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        color = p.bronzeInk,
                    )
                    else -> Text("· ♫", style = GrooveType.Small.copy(fontSize = 10.sp), color = p.inkMuted)
                }
            }
            if (m.reactions.isNotEmpty()) {
                Text("· ${m.reactions.values.joinToString(" ")}", style = GrooveType.Small.copy(fontSize = 10.sp), color = p.inkMuted)
            }
        }
    }
}

/** Search songs (or pick a recent play) to send. */
@Composable
fun SongPickerSheet(main: MainViewModel, onDismiss: () -> Unit, onPick: (Track, String) -> Unit) {
    val p = groove
    var q by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Track>?>(null) }
    val recent by main.recentHistory.collectAsState()
    LaunchedEffect(q) {
        if (q.trim().length < 2) { results = null; return@LaunchedEffect }
        delay(350)
        results = main.searchSongs(q.trim())
    }
    ClaySheet(onDismiss) {
        SheetHeader("Send a song", onDismiss)
        WellField(q, { q = it }, "Search songs", Modifier.fillMaxWidth().padding(top = 6.dp), leading = GrooveIcons.Search)
        WellField(note, { note = it }, "Add a note (optional)", Modifier.fillMaxWidth().padding(top = 8.dp))
        val list = (results ?: recent.filter { !it.isLocal }.distinctBy { it.id }.take(10))
        MonoLabel(if (results != null) "RESULTS" else "YOU PLAYED RECENTLY", Modifier.padding(top = 14.dp, bottom = 6.dp))
        Column {
            list.take(12).forEach { t ->
                Row(Modifier.fillMaxWidth().clayClick(strength = 0.15f) { onPick(t, note) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Art(t.artworkUrl, t.id, Modifier.size(42.dp), Radii.Thumb)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.title, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(t.artist, style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1)
                    }
                    Icon(GrooveIcons.Share, contentDescription = null, tint = p.inkSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

// ================================================================== notifications
@Composable
fun NotificationsScreen(main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val bottom = LocalBottomInset.current
    val items by main.social.notificationsFlow.collectAsState()
    LaunchedEffect(Unit) {
        runCatching { main.social.notifications() }
        runCatching { main.social.readNotifications() }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom + 24.dp)) {
        item("head") { ScreenHeader("Notifications", actions::back) }
        val l = items
        when {
            l == null -> item("wait") { com.groove.music.ui.design.SkeletonInbox(8) }
            l.isEmpty() -> item("none") { Text("Nothing new.", style = GrooveType.BodyS, color = p.inkSecondary, modifier = Modifier.padding(20.dp)) }
            else -> items(l, key = { it.id }) { n ->
                PersonRow(n.fromName ?: "Groove", n.title, onOpen = {
                    when {
                        n.type == "friend_request" -> actions.open("friends?tab=requests")
                        n.type == "steal" && n.data["publicId"] != null -> actions.openPublic(n.data["publicId"]!!)
                        (n.type == "blend_request" || n.type == "blend_accepted") && n.fromUserId != null -> actions.open("chat/${n.fromUserId}")
                        n.fromUserId != null -> actions.open("profile/${n.fromUserId}")
                    }
                }) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(ago(n.createdAt), style = GrooveType.Small, color = p.inkMuted)
                        if (n.readAt == null) Box(Modifier.padding(top = 4.dp).size(8.dp).clay(Clay.Bronze, Radii.Circle))
                    }
                }
            }
        }
    }
}

/** A small count badge drawn over an icon button. */
@Composable
fun BadgedIcon(count: Int, content: @Composable () -> Unit) {
    val p = groove
    Box {
        content()
        if (count > 0) {
            Box(Modifier.align(Alignment.TopEnd).offset(x = (-4).dp, y = 4.dp).size(18.dp).clay(Clay.Bronze, Radii.Circle), contentAlignment = Alignment.Center) {
                Text(if (count > 9) "9+" else "$count", style = GrooveType.Small.copy(fontSize = 9.sp), color = p.onBronze)
            }
        }
    }
}

// ================================================================== send to a friend
sealed interface SendItem {
    data class Song(val track: Track) : SendItem
    data class PlaylistItem(val playlist: Playlist) : SendItem
    /** A part of a song: lyric lines you picked, or a hook. Only that part plays for them. */
    data class Clip(val track: Track, val clip: GrooveSocial.Clip, val label: String = "A clip of") : SendItem
}

@Composable
fun SendToFriendSheet(main: MainViewModel, item: SendItem, onDismiss: () -> Unit) {
    val p = groove
    val scope = rememberCoroutineScope()
    val cachedOverview by main.social.friendsFlow.collectAsState()
    val friends = cachedOverview?.friends
    var note by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(Unit) { runCatching { main.social.friends() } }
    val title = when (item) {
        is SendItem.Song -> item.track.title
        is SendItem.PlaylistItem -> item.playlist.name
        is SendItem.Clip -> "${item.label} ${item.track.title}"
    }
    ClaySheet(onDismiss) {
        SheetHeader("Send “$title”", onDismiss)
        WellField(note, { note = it }, "Add a note (optional)", Modifier.fillMaxWidth().padding(top = 6.dp))
        Spacer(Modifier.height(8.dp))
        val list = friends
        when {
            list == null -> com.groove.music.ui.design.SkeletonPeople(4, button = false, horizontal = 0.dp)
            list.isEmpty() -> Text("Add friends first to send them music.", style = GrooveType.BodyS, color = p.inkSecondary)
            else -> list.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    LetterAvatar(f.username, size = 36.dp, online = f.online)
                    Spacer(Modifier.width(10.dp))
                    Text(f.username, style = GrooveType.Item, color = p.ink, modifier = Modifier.weight(1f))
                    val done = f.id in sent
                    ClayButton(if (done) "Sent" else "Send", {
                        scope.launch {
                            runCatching {
                                // The playlist's songs are loaded from the library first.
                                when (item) {
                                    is SendItem.Song -> main.social.sendSong(f.id, item.track, note)
                                    is SendItem.PlaylistItem -> main.social.sendPlaylist(f.id, main.playlistWithTracks(item.playlist), note)
                                    is SendItem.Clip -> main.social.sendClip(f.id, item.track, item.clip, note)
                                }
                            }.onSuccess { sent = sent + f.id }.onFailure { main.showNotice(it.message ?: "Couldn't send it") }
                        }
                    }, kind = if (done) Clay.Cream else Clay.Bronze, size = ButtonSize.Small, enabled = !done)
                }
            }
        }
    }
}

// ================================================================== following artists
@Composable
fun FollowArtistButton(main: MainViewModel, artist: GrooveSocial.Artist, modifier: Modifier = Modifier) {
    val p = groove
    val scope = rememberCoroutineScope()
    val cloud by main.cloudAccount.collectAsState()
    val followedList by main.social.followedArtistsFlow.collectAsState()
    var state by remember(artist.id) {
        mutableStateOf(followedList?.let { list -> GrooveSocial.ArtistStatus(following = list.any { it.id == artist.id }, followers = 0) })
    }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(artist.id, cloud.isSignedIn) {
        if (cloud.isSignedIn) runCatching { main.social.artistStatus(artist.id) }.getOrNull()?.let { state = it }
    }
    val s = state ?: return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        ClayButton(if (s.following) "Following" else "Follow", {
            scope.launch {
                busy = true
                runCatching { main.social.follow(artist, !s.following) }
                    .onSuccess { state = it; main.showNotice(if (it.following) "Following ${artist.name}" else "Unfollowed ${artist.name}") }
                    .onFailure { main.showNotice(it.message ?: "Couldn't follow") }
                busy = false
            }
        }, kind = if (s.following) Clay.Cream else Clay.Mocha, size = ButtonSize.Small, icon = if (s.following) GrooveIcons.Check else GrooveIcons.Add, loading = busy)
        if (s.followers > 0) {
            Spacer(Modifier.width(10.dp))
            MonoLabel(if (s.followers == 1) "1 Groove listener follows" else "${s.followers} Groove listeners follow", color = p.inkSecondary)
        }
    }
}

@Composable
fun ArtistRow(artists: List<GrooveSocial.Artist>) {
    val p = groove
    val actions = LocalActions.current
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(artists, key = { it.id }) { a ->
            Column(Modifier.width(96.dp).clayClick(strength = 0.3f) { actions.openArtist(a.id) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Art(a.artworkUrl, a.id, Modifier.size(96.dp), Radii.Circle)
                Text(a.name, style = GrooveType.Small, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

/** Library: the artists you follow. */
@Composable
fun FollowedArtists(main: MainViewModel) {
    val p = groove
    val list by main.social.followedArtistsFlow.collectAsState()
    LaunchedEffect(Unit) { runCatching { main.social.followedArtists() } }
    val l = list
    when {
        l == null -> com.groove.music.ui.design.SkeletonRail(card = 92.dp, round = true, title = false, count = 5)
        l.isEmpty() -> Text("No artists followed yet. Tap Follow on any artist's page to keep them here.", style = GrooveType.BodyS, color = p.inkSecondary, modifier = Modifier.padding(20.dp))
        else -> ArtistRow(l)
    }
}

/** The kit's segmented control, chosen by key instead of index. */
@Composable
private fun KeyedSegmented(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    Segmented(options.map { it.second }, options.indexOfFirst { it.first == selected }.coerceAtLeast(0), { onSelect(options[it].first) }, modifier)
}
