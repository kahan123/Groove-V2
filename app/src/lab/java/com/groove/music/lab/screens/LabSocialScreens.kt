package com.groove.music.lab.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.groove.music.lab.LabRoutes
import com.groove.music.lab.LocalLabActions
import com.groove.music.lab.LocalLabBottomInset
import com.groove.music.lab.design.GrooveGlyphs
import com.groove.music.lab.design.GrooveSleeveCard
import com.groove.music.lab.design.LabArt
import com.groove.music.lab.design.LabAvatar
import com.groove.music.lab.design.LabBtnKind
import com.groove.music.lab.design.LabButton
import com.groove.music.lab.design.LabChip
import com.groove.music.lab.design.LabEmptyState
import com.groove.music.lab.design.LabField
import com.groove.music.lab.design.LabHeader
import com.groove.music.lab.design.LabIconButton
import com.groove.music.lab.design.LabRadii
import com.groove.music.lab.design.LabSectionHeader
import com.groove.music.lab.design.LabSegmented
import com.groove.music.lab.design.LabSkeleton
import com.groove.music.lab.design.LabType
import com.groove.music.lab.design.lab
import com.groove.music.lab.design.labPress
import com.groove.music.lab.design.labRowPress
import com.groove.music.lab.design.labSurface
import com.groove.music.lab.design.relativeTime
import com.groove.music.social.GroovePush
import com.groove.music.social.GrooveSocial
import com.groove.music.ui.MainViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Unified Social Hub: Chats, Friends (+Find/Requests), Activity, and Updates in one calm screen. */
@Composable
fun LabSocialHubScreen(main: MainViewModel, initialTab: String = "chats") {
    val p = lab
    val actions = LocalLabActions.current
    val tabs = listOf("chats", "friends", "activity", "updates")
    var tab by rememberSaveable { mutableStateOf(initialTab.takeIf { it in tabs } ?: "chats") }
    LaunchedEffect(initialTab) { if (initialTab in tabs) tab = initialTab }

    Column(Modifier.fillMaxSize()) {
        LabHeader("Social", onBack = { actions.back() }) {
            LabIconButton(GrooveGlyphs.Community, "Community", { actions.navigate(LabRoutes.Community) }, size = 40.dp, tint = p.brass)
        }
        Box(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
            LabSegmented(listOf("Chats", "Friends", "Activity", "Updates"), tabs.indexOf(tab).coerceAtLeast(0), { tab = tabs[it] })
        }
        when (tab) {
            "chats" -> SocialChats(main)
            "friends" -> SocialFriends(main)
            "activity" -> SocialActivity(main)
            else -> SocialUpdates(main)
        }
    }
}

@Composable
private fun SocialChats(main: MainViewModel) {
    val p = lab
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val convs by main.social.conversationsFlow.collectAsState()
    LaunchedEffect(Unit) {
        runCatching { main.social.conversations() }
        while (true) { delay(15_000); main.social.syncNow(true) }
    }
    LazyColumn(contentPadding = PaddingValues(bottom = bottom), modifier = Modifier.fillMaxSize()) {
        val list = convs
        when {
            list == null -> item { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { repeat(6) { LabSkeleton(Modifier.fillMaxWidth().height(60.dp)) } } }
            list.isEmpty() -> item { LabEmptyState(Icons.Rounded.ChatBubbleOutline, "No conversations yet", "Open a friend's profile and send a song or message.") }
            else -> items(list, key = { it.convId }) { c ->
                Row(
                    Modifier.fillMaxWidth().height(68.dp).labRowPress { actions.openChat(c.with.id) }.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LabAvatar(c.with.username, size = 46.dp, online = c.with.online)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.with.username, style = LabType.RowBold, color = p.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(relativeTime(c.lastAt), style = LabType.Time.copy(fontSize = 10.sp), color = p.inkMuted)
                        }
                        Spacer(Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.last?.preview.orEmpty(), style = LabType.Meta, color = if (c.unread > 0) p.ink else p.inkSub, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (c.unread > 0) {
                                Spacer(Modifier.width(8.dp))
                                Box(Modifier.size(20.dp).clip(CircleShape).background(p.accent), contentAlignment = Alignment.Center) {
                                    Text("${c.unread.coerceAtMost(99)}", style = LabType.Micro.copy(fontSize = 9.sp), color = Color.White)
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = p.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 78.dp, end = 20.dp))
            }
        }
    }
}

@Composable
private fun SocialFriends(main: MainViewModel) {
    val p = lab
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val scope = rememberCoroutineScope()
    val ov by main.social.friendsFlow.collectAsState()
    val suggestions by main.social.suggestionsFlow.collectAsState()
    var q by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<GrooveSocial.Found>?>(null) }

    LaunchedEffect(Unit) {
        runCatching { main.social.friends() }
        runCatching { main.social.suggestions() }
    }
    LaunchedEffect(q) {
        val clean = q.trim().removePrefix("@")
        if (clean.length < 2) { searchResults = null; return@LaunchedEffect }
        delay(280)
        searchResults = runCatching { main.social.search(clean) }.getOrDefault(emptyList())
    }

    LazyColumn(contentPadding = PaddingValues(bottom = bottom), modifier = Modifier.fillMaxSize()) {
        item("search") {
            LabField(q, { q = it }, "Find people by @username", Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), Icons.Rounded.Search, clearable = true)
        }
        val found = searchResults
        if (found != null) {
            items(found, key = { "fnd_${it.id}" }) { u ->
                Row(Modifier.fillMaxWidth().height(60.dp).labPress { actions.openProfile(u.id) }.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    LabAvatar(u.username, size = 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(u.username, style = LabType.Row, color = p.ink)
                        Text(if (u.mutualFriends > 0) "${u.mutualFriends} mutual" else u.relation, style = LabType.Meta, color = p.inkMuted)
                    }
                    if (u.relation == "none") {
                        LabButton("Add", {
                            scope.launch { runCatching { main.social.friendAction("request", u.id) }.onSuccess { actions.notify("Request sent") } }
                        }, kind = LabBtnKind.Chalk, height = 34.dp)
                    }
                }
            }
            return@LazyColumn
        }

        val incoming = ov?.incoming.orEmpty()
        if (incoming.isNotEmpty()) {
            item("req_hdr") { LabSectionHeader("Requests", Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 6.dp), meta = "${incoming.size} PENDING") }
            items(incoming, key = { "inc_${it.id}" }) { r ->
                Row(Modifier.fillMaxWidth().height(62.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    LabAvatar(r.username, size = 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(r.username, style = LabType.Row, color = p.ink, modifier = Modifier.weight(1f))
                    LabIconButton(Icons.Rounded.Close, "Decline", { scope.launch { runCatching { main.social.friendAction("decline", r.id) } } }, size = 36.dp, tint = p.inkSub)
                    Spacer(Modifier.width(4.dp))
                    LabButton("Accept", { scope.launch { runCatching { main.social.friendAction("accept", r.id) }.onSuccess { actions.notify("You're now friends!") } } }, kind = LabBtnKind.Chalk, height = 34.dp)
                }
            }
        }

        val friends = ov?.friends
        item("fr_hdr") { LabSectionHeader("Friends", Modifier.padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 6.dp), meta = friends?.let { "${it.size} CONNECTED" }) }
        when {
            friends == null -> item { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { repeat(4) { LabSkeleton(Modifier.fillMaxWidth().height(54.dp)) } } }
            friends.isEmpty() -> item { LabEmptyState(Icons.Rounded.Group, "No friends yet", "Search a @username above to connect.") }
            else -> items(friends, key = { it.id }) { f ->
                Row(
                    Modifier.fillMaxWidth().height(64.dp).labPress { actions.openProfile(f.id) }.padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LabAvatar(f.username, size = 44.dp, online = f.online || f.nowPlaying != null)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.username, style = LabType.RowBold, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            f.nowPlaying?.let { "Playing ${it.title}" } ?: if (f.online) "Online now" else "Offline",
                            style = LabType.Meta,
                            color = if (f.nowPlaying != null) p.live else p.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    LabIconButton(Icons.Rounded.ChatBubbleOutline, "Message", { actions.openChat(f.id) }, size = 38.dp, filled = true)
                }
            }
        }

        val sug = suggestions.orEmpty()
        if (sug.isNotEmpty()) {
            item("sug") {
                Column(Modifier.padding(top = 20.dp)) {
                    LabSectionHeader("Suggested", Modifier.padding(horizontal = 16.dp))
                    Spacer(Modifier.height(10.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(sug, key = { it.id }) { s ->
                            Column(
                                Modifier.width(148.dp).labSurface(LabRadii.Panel).padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                LabAvatar(s.username, size = 48.dp, online = s.online, modifier = Modifier.labPress { actions.openProfile(s.id) })
                                Spacer(Modifier.height(8.dp))
                                Text(s.username, style = LabType.RowBold.copy(fontSize = 13.5.sp), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(s.reason, style = LabType.Micro, color = p.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(10.dp))
                                LabButton("Add", { scope.launch { runCatching { main.social.friendAction("request", s.id) }.onSuccess { actions.notify("Request sent") } } }, Modifier.fillMaxWidth(), kind = LabBtnKind.Subtle, height = 32.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SocialActivity(main: MainViewModel) {
    val p = lab
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val feed by main.social.feedFlow.collectAsState()
    LaunchedEffect(Unit) { while (true) { runCatching { main.social.feed() }; delay(30_000) } }
    LazyColumn(contentPadding = PaddingValues(bottom = bottom), modifier = Modifier.fillMaxSize()) {
        val list = feed
        when {
            list == null -> item { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { repeat(5) { LabSkeleton(Modifier.fillMaxWidth().height(58.dp)) } } }
            list.isEmpty() -> item { LabEmptyState(Icons.Rounded.Headphones, "Quiet right now", "When friends play music, it shows up here.") }
            else -> items(list, key = { "${it.friend.id}_${it.track.id}_${it.at}" }) { item ->
                val t = item.track.toTrack()
                Row(Modifier.fillMaxWidth().height(68.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    LabAvatar(item.friend.username, size = 34.dp, online = item.live, modifier = Modifier.labPress { actions.openProfile(item.friend.id) })
                    Spacer(Modifier.width(10.dp))
                    LabArt(t.artworkUrl, t.id, Modifier.size(44.dp), LabRadii.Thumb)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.title, style = LabType.Row, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (item.live) "${item.friend.username} · listening now" else "${item.friend.username} · ${relativeTime(item.at)}", style = LabType.Meta, color = if (item.live) p.live else p.inkMuted, maxLines = 1)
                    }
                    LabIconButton(Icons.Rounded.PlayArrow, "Play", { main.playbackController.playTrackSmart(t) }, size = 38.dp, filled = true)
                }
            }
        }
    }
}

@Composable
private fun SocialUpdates(main: MainViewModel) {
    val p = lab
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val notes by main.social.notificationsFlow.collectAsState()
    LaunchedEffect(Unit) {
        runCatching { main.social.notifications() }
        runCatching { main.social.readNotifications() }
    }
    LazyColumn(contentPadding = PaddingValues(bottom = bottom), modifier = Modifier.fillMaxSize()) {
        val list = notes
        when {
            list == null -> item { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { repeat(6) { LabSkeleton(Modifier.fillMaxWidth().height(54.dp)) } } }
            list.isEmpty() -> item { LabEmptyState(Icons.Rounded.NotificationsNone, "All caught up", "Friend requests, Blends, and steals land here.") }
            else -> items(list, key = { it.id }) { n ->
                val fromId = n.fromUserId
                val pubId = n.data["publicId"]
                Row(
                    Modifier.fillMaxWidth().labRowPress {
                        when {
                            n.type == "friend_request" -> actions.openSocial("friends")
                            n.type == "steal" && pubId != null -> actions.openPublic(pubId)
                            (n.type == "blend_request" || n.type == "blend_accepted") && fromId != null -> actions.openChat(fromId)
                            fromId != null -> actions.openProfile(fromId)
                        }
                    }.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LabAvatar(n.fromName ?: "G", size = 38.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(n.title, style = LabType.Row, color = p.ink, maxLines = 2)
                        if (n.body.isNotBlank()) Text(n.body, style = LabType.Meta, color = p.inkSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(relativeTime(n.createdAt), style = LabType.Time.copy(fontSize = 10.sp), color = p.inkMuted)
                }
                HorizontalDivider(color = p.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 70.dp, end = 20.dp))
            }
        }
    }
}

// ------------------------------------------------------------------ chat thread
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LabChatThreadScreen(main: MainViewModel, withId: String) {
    val p = lab
    val actions = LocalLabActions.current
    val scope = rememberCoroutineScope()
    val cloud by main.cloudAccount.collectAsState()
    val me = cloud.userId.orEmpty()
    val cached by remember(withId) { main.social.threadFlow(withId) }.collectAsState()
    var thread by remember(withId) { mutableStateOf(cached) }
    LaunchedEffect(cached) { if (cached != null) thread = cached }
    val pending = remember(withId) { mutableStateListOf<GrooveSocial.Message>() }
    var text by rememberSaveable { mutableStateOf("") }
    var seq by remember(withId) { mutableStateOf(0) }
    var reactFor by remember { mutableStateOf<GrooveSocial.Message?>(null) }
    val listState = rememberLazyListState()

    DisposableEffect(withId) {
        GroovePush.currentActiveChatUserId = withId
        onDispose { if (GroovePush.currentActiveChatUserId == withId) GroovePush.currentActiveChatUserId = null }
    }
    LaunchedEffect(withId) {
        while (true) {
            runCatching { main.social.thread(withId) }.onSuccess { t ->
                val ids = t.messages.map { it.id }.toSet()
                val cids = t.messages.mapNotNull { it.clientId }.toSet()
                pending.removeAll { it.id in ids || (it.clientId != null && it.clientId in cids) }
                thread = t
            }
            delay(4_000)
        }
    }

    val displayed = remember(thread?.messages, pending.toList()) {
        val srv = thread?.messages.orEmpty()
        val ids = srv.map { it.id }.toSet()
        val cids = srv.mapNotNull { it.clientId }.toSet()
        srv + pending.filter { it.id !in ids && (it.clientId == null || it.clientId !in cids) }
    }
    LaunchedEffect(displayed.size) { if (displayed.isNotEmpty()) listState.animateScrollToItem(displayed.lastIndex) }

    fun sendNow(raw: String) {
        val clean = raw.trim()
        if (clean.isEmpty()) return
        val cid = "lab_${++seq}_${System.currentTimeMillis()}"
        pending += GrooveSocial.Message(id = cid, clientId = cid, from = me, to = withId, kind = "text", text = clean, createdAt = System.currentTimeMillis(), pending = true)
        text = ""
        scope.launch {
            runCatching { main.social.sendText(withId, clean, clientId = cid) }
                .onSuccess { confirmed ->
                    pending.removeAll { it.id == cid }
                    if (confirmed != null) thread = thread?.let { cur -> cur.copy(messages = cur.messages.filterNot { it.id == confirmed.id } + confirmed) }
                }
                .onFailure {
                    val idx = pending.indexOfFirst { it.id == cid }
                    if (idx >= 0) pending[idx] = pending[idx].copy(pending = false, failed = true)
                }
        }
    }

    Column(Modifier.fillMaxSize().background(p.canvas).imePadding()) {
        LabHeader(
            title = thread?.with?.username ?: "Chat",
            subtitle = if (thread?.with?.online == true) "Online" else "Tap to view profile",
            onBack = { actions.back() },
        ) {
            LabIconButton(Icons.Rounded.Group, "Profile", { actions.openProfile(withId) }, size = 40.dp)
        }
        HorizontalDivider(color = p.divider, thickness = 0.5.dp)

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            items(displayed, key = { it.id }) { m ->
                val mine = m.from == me
                val bubbleColor = if (mine) p.accent else p.surface2
                val bubbleInk = if (mine) Color.White else p.ink
                val bubbleSub = if (mine) Color.White.copy(0.78f) else p.inkSub
                val shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (mine) 18.dp else 4.dp, bottomEnd = if (mine) 4.dp else 18.dp)
                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                    Column(
                        Modifier
                            .widthIn(max = 286.dp)
                            .clip(shape)
                            .background(bubbleColor)
                            .combinedClickable(
                                onClick = {
                                    if (m.failed) {
                                        pending.removeAll { it.id == m.id }
                                        sendNow(m.text)
                                    } else {
                                        m.track?.let { tr -> main.playbackController.playTrackSmart(tr.toTrack()) }
                                    }
                                },
                                onLongClick = { if (!m.pending && !m.failed) reactFor = m },
                            )
                            .padding(horizontal = 13.dp, vertical = 9.dp),
                    ) {
                        val tr = m.track
                        if (tr != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(bottom = if (m.note.isNotBlank()) 8.dp else 2.dp),
                            ) {
                                LabArt(tr.artworkUrl, tr.id, Modifier.size(44.dp), LabRadii.Thumb)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f, fill = false)) {
                                    Text(tr.title, style = LabType.RowBold.copy(fontSize = 13.5.sp), color = bubbleInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(tr.artist, style = LabType.Meta.copy(fontSize = 11.5.sp), color = bubbleSub, maxLines = 1)
                                }
                            }
                        }
                        val body = m.text.ifBlank { m.note }
                        if (body.isNotBlank()) Text(body, style = LabType.Body, color = bubbleInk)
                        if (m.kind == "blend_request" && body.isBlank()) Text("Sent a Blend request", style = LabType.Row, color = bubbleInk)
                        if (m.kind == "jam_invite") Text("Join Jam room ${m.jam?.roomCode.orEmpty()}", style = LabType.RowBold, color = if (mine) Color.White else p.live)
                    }
                    Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val status = when {
                            m.failed -> "queued · tap to retry"
                            m.pending -> "♪ cueing"
                            mine && m.readAt != null -> "♫ heard"
                            mine -> "♫"
                            else -> null
                        }
                        Text(
                            buildString {
                                append(relativeTime(m.createdAt))
                                if (status != null) append(" · $status")
                            },
                            style = LabType.Micro.copy(fontSize = 9.5.sp),
                            color = if (mine && m.readAt != null) p.accentInk else if (m.failed) p.warn else p.inkMuted,
                        )
                        if (m.reactions.isNotEmpty()) {
                            Text(m.reactions.values.joinToString(" "), style = LabType.Meta.copy(fontSize = 12.sp))
                        }
                    }
                }
            }
        }

        // Composer
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LabField(
                text,
                { text = it },
                "Message…",
                Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { sendNow(text) }),
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(if (text.isNotBlank()) p.accent else p.surface2).labPress(enabled = text.isNotBlank(), haptic = true) { sendNow(text) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send", tint = if (text.isNotBlank()) Color.White else p.inkMuted, modifier = Modifier.size(19.dp))
            }
        }
    }

    reactFor?.let { msg ->
        Box(Modifier.fillMaxSize().background(p.scrim).labPress { reactFor = null }, contentAlignment = Alignment.Center) {
            Row(Modifier.labSurface(LabRadii.Pill, color = p.surface2).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf("❤️", "🔥", "😂", "👏", "😮", "😢").forEach { emoji ->
                    Text(emoji, fontSize = 24.sp, modifier = Modifier.labPress {
                        scope.launch { runCatching { main.social.react(msg.id, emoji) } }
                        reactFor = null
                    })
                }
            }
        }
    }
}

// ------------------------------------------------------------------ profile
@Composable
fun LabProfileScreen(main: MainViewModel, userId: String) {
    val p = lab
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val scope = rememberCoroutineScope()
    var prof by remember(userId) { mutableStateOf(main.social.cachedProfile(userId)) }
    LaunchedEffect(userId) { runCatching { main.social.profile(userId) }.onSuccess { prof = it } }

    LazyColumn(contentPadding = PaddingValues(bottom = bottom), modifier = Modifier.fillMaxSize()) {
        item("hdr") { LabHeader("Profile", onBack = { actions.back() }) }
        val d = prof ?: run {
            item("sk") { Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) { LabSkeleton(Modifier.size(84.dp), CircleShape); Spacer(Modifier.height(14.dp)); LabSkeleton(Modifier.width(140.dp).height(22.dp)) } }
            return@LazyColumn
        }
        item("hero") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                LabAvatar(d.user.username, size = 86.dp, online = d.nowPlaying != null)
                Spacer(Modifier.height(14.dp))
                Text(d.user.username, style = LabType.Title, color = p.ink)
                if (d.user.bio.isNotBlank()) Text(d.user.bio, style = LabType.Body, color = p.inkSub, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth().labSurface(LabRadii.Card).padding(vertical = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    StatCell("${d.friendCount}", "FRIENDS")
                    StatCell("${d.curator?.steals ?: 0}", "STEALS")
                    StatCell("${d.listening?.totalPlays ?: 0}", "PLAYS")
                }
                if (d.relation != "self") {
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (d.relation == "friends") {
                            LabButton("Message", { actions.openChat(userId) }, kind = LabBtnKind.Chalk, icon = Icons.Rounded.ChatBubbleOutline)
                        } else if (d.relation == "none") {
                            LabButton("Add friend", {
                                scope.launch { runCatching { main.social.friendAction("request", userId) }.onSuccess { actions.notify("Request sent") } }
                            }, kind = LabBtnKind.Chalk, icon = Icons.Rounded.Add)
                        } else if (d.relation == "incoming") {
                            LabButton("Accept", {
                                scope.launch { runCatching { main.social.friendAction("accept", userId) }.onSuccess { prof = main.social.profile(userId, force = true) } }
                            }, kind = LabBtnKind.Chalk, icon = Icons.Rounded.Check)
                        }
                    }
                }
            }
        }
        if (d.publicPlaylists.isNotEmpty()) {
            item("pub") {
                Column(Modifier.padding(top = 18.dp)) {
                    LabSectionHeader("Public playlists", Modifier.padding(horizontal = 20.dp))
                    Spacer(Modifier.height(10.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(d.publicPlaylists, key = { it.publicId }) { pl ->
                            Column(Modifier.width(136.dp).labPress { actions.openPublic(pl.publicId) }) {
                                LabArt(pl.artworkUrl ?: pl.previewArt.firstOrNull(), pl.publicId, Modifier.size(136.dp), LabRadii.Card)
                                Spacer(Modifier.height(6.dp))
                                Text(pl.name, style = LabType.Row.copy(fontSize = 13.5.sp), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${pl.trackCount} songs · ${pl.steals} steals", style = LabType.Meta, color = p.inkMuted, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun StatCell(value: String, label: String) {
    val p = lab
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = LabType.TitleS.copy(fontFeatureSettings = "tnum"), color = p.ink)
        Spacer(Modifier.height(2.dp))
        Text(label, style = LabType.Meta.copy(fontSize = 12.sp), color = p.inkMuted)
    }
}

// ------------------------------------------------------------------ community
@Composable
fun LabCommunityScreen(main: MainViewModel) {
    val p = lab
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val tabs = listOf("charts", "battles", "asks", "twins")
    var tab by rememberSaveable { mutableStateOf("charts") }
    val charts by main.social.chartsFlow.collectAsState()
    val battles by main.social.battlesFlow.collectAsState()
    val bounties by main.social.bountiesFlow.collectAsState()
    val twins by main.social.twinsFlow.collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(tab) {
        when (tab) {
            "charts" -> runCatching { main.social.charts() }
            "battles" -> runCatching { main.social.battles() }
            "asks" -> runCatching { main.social.bounties() }
            else -> runCatching { main.social.twins() }
        }
    }

    Column(Modifier.fillMaxSize()) {
        LabHeader("Community", onBack = { actions.back() })
        Box(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
            LabSegmented(listOf("Charts", "Battles", "Asks", "Twins"), tabs.indexOf(tab).coerceAtLeast(0), { tab = tabs[it] })
        }
        LazyColumn(contentPadding = PaddingValues(bottom = bottom, top = 8.dp), modifier = Modifier.fillMaxSize()) {
            when (tab) {
                "charts" -> {
                    val c = charts ?: run { item { LabSkeleton(Modifier.padding(20.dp).fillMaxWidth().height(120.dp)) }; return@LazyColumn }
                    items(c.curators, key = { it.user.id }) { row ->
                        Row(Modifier.fillMaxWidth().height(60.dp).labPress { actions.openProfile(row.user.id) }.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            LabAvatar(row.user.username, size = 38.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(row.user.username, style = LabType.RowBold, color = p.ink)
                                Text("${row.stealsThisWeek} this week · ${row.stealsTotal} total", style = LabType.Meta, color = p.inkMuted)
                            }
                            row.badge?.let { Text(it, style = LabType.Meta.copy(fontWeight = FontWeight.Medium), color = p.accent) }
                        }
                    }
                }
                "battles" -> {
                    val b = battles?.active.orEmpty()
                    if (b.isEmpty()) item { LabEmptyState(Icons.Rounded.Public, "No active battles", "Check back soon for new community matchups.") }
                    else items(b, key = { it.id }) { battle ->
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().labSurface(LabRadii.Card).padding(14.dp)) {
                            Text(battle.theme, style = LabType.RowBold, color = p.ink)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                listOf("a" to battle.a, "b" to battle.b).forEach { (side, card) ->
                                    LabButton(card?.name ?: side.uppercase(), {
                                        scope.launch { runCatching { main.social.vote(battle.id, side); main.social.battles(force = true) } }
                                    }, Modifier.weight(1f), kind = if (battle.myVote == side) LabBtnKind.Primary else LabBtnKind.Subtle, height = 38.dp)
                                }
                            }
                        }
                    }
                }
                "asks" -> {
                    val list = bounties?.bounties.orEmpty()
                    if (list.isEmpty()) item { LabEmptyState(Icons.Rounded.ChatBubbleOutline, "No open asks", "Post what vibe you're hunting for.") }
                    else items(list, key = { it.id }) { x ->
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().labSurface(LabRadii.Card).padding(14.dp)) {
                            Text(x.text, style = LabType.RowBold, color = p.ink)
                            Text("${x.username} · ${x.answers} answers", style = LabType.Meta, color = p.inkMuted, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                else -> {
                    val list = twins?.twins.orEmpty()
                    if (list.isEmpty()) item { LabEmptyState(Icons.Rounded.Group, "No twins yet", "Listen to a few more artists so we can match you.") }
                    else items(list, key = { it.id }) { tw ->
                        Row(Modifier.fillMaxWidth().height(64.dp).labPress { actions.openProfile(tw.id) }.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            LabAvatar(tw.username, size = 40.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(tw.username, style = LabType.RowBold, color = p.ink)
                                Text(tw.sharedArtists.take(3).joinToString(), style = LabType.Meta, color = p.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("${tw.match}%", style = LabType.TitleS, color = p.accentInk)
                        }
                    }
                }
            }
        }
    }
}
