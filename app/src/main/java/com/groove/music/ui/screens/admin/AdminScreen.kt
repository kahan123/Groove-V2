package com.groove.music.ui.screens.admin

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.data.remote.dto.AdminUserSummaryDto
import com.groove.music.ui.LocalBottomInset
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.ClayChip
import com.groove.music.ui.design.ClaySwitch
import com.groove.music.ui.design.CountUpText
import com.groove.music.ui.design.EmptyState
import com.groove.music.ui.design.FieldLabel
import com.groove.music.ui.design.FlatIcon
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.HairDivider
import com.groove.music.ui.design.LetterAvatar
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Skeleton
import com.groove.music.ui.design.Spinner
import com.groove.music.ui.design.Tag
import com.groove.music.ui.design.TagTone
import com.groove.music.ui.design.WellField
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.riseIn
import com.groove.music.ui.shell.ConfirmDialog
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.ScreenHeader
import com.groove.music.ui.shell.formatDuration
import com.groove.music.ui.shell.relativeTime

private fun hours(ms: Long): Long = ms / 3_600_000L

@Composable
fun AdminScreen(main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val overview by main.adminOverview.collectAsStateWithLifecycle()
    val loading by main.isAdminLoading.collectAsStateWithLifecycle()
    val error by main.adminError.collectAsStateWithLifecycle()
    val messages by main.adminMessages.collectAsStateWithLifecycle()
    val bottom = LocalBottomInset.current
    var query by rememberSaveable { mutableStateOf("") }
    var composing by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { main.loadAdminOverview() }

    val users = overview?.users.orEmpty()
        .filter { query.isBlank() || it.username.contains(query, true) || it.email.contains(query, true) }
        .sortedWith(compareByDescending<AdminUserSummaryDto> { it.isOnline }.thenByDescending { it.lastSeenAt })

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom + 24.dp)) {
        item("head") {
            ScreenHeader("Admin", actions::back) {
                if (loading) Spinner(p.ink, 18.dp, Modifier.padding(end = 14.dp))
                else FlatIcon(GrooveIcons.Refresh, "Refresh", main::loadAdminOverview)
            }
        }
        error?.let { e -> item("err") { Text(e, style = GrooveType.BodyS, color = p.alert, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) } }
        item("stats") {
            val s = overview?.summary
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile("Listeners", s?.totalUsers?.toLong(), Modifier.weight(1f), 0)
                    StatTile("Online now", s?.onlineNowCount?.toLong(), Modifier.weight(1f), 1, live = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile("Plays", s?.totalPlays?.toLong(), Modifier.weight(1f), 2)
                    StatTile("Hours listened", s?.totalListeningMs?.let(::hours), Modifier.weight(1f), 3)
                }
            }
        }
        item("broadcast") {
            Column(Modifier.padding(horizontal = 20.dp).padding(top = 22.dp).fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(16.dp)) {
                Row(Modifier.fillMaxWidth().clayClick(strength = 0.2f) { composing = !composing }, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clay(Clay.Bronze, Radii.Thumb), contentAlignment = Alignment.Center) {
                        Icon(GrooveIcons.Megaphone, contentDescription = null, tint = p.onBronze, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("New broadcast", style = GrooveType.Item, color = p.ink)
                        Text("A banner in everyone's app, or one person's", style = GrooveType.Meta, color = p.inkSecondary)
                    }
                    Icon(if (composing) GrooveIcons.ChevronUp else GrooveIcons.ChevronDown, contentDescription = null, tint = p.inkSecondary, modifier = Modifier.size(18.dp))
                }
                AnimatedVisibility(composing, enter = expandVertically(spring(0.85f, 300f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Composer(main, null) { composing = false }
                }
            }
        }
        if (messages.isNotEmpty()) {
            item("msgs_h") { Text("Broadcasts", style = GrooveType.Section, color = p.ink, modifier = Modifier.padding(start = 20.dp, top = 24.dp, bottom = 8.dp)) }
            itemsIndexed(messages, key = { _, m -> "m_${m.id}" }) { i, m ->
                Row(Modifier.animateItem().padding(horizontal = 20.dp, vertical = 5.dp).riseIn(i, "m_${m.id}").fillMaxWidth().clay(Clay.Satin, Radii.Tile).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Tag(m.type.replaceFirstChar { it.uppercase() }, tone = when (m.type) { "warning" -> TagTone.Alert; "update" -> TagTone.Mist; else -> TagTone.Well })
                            Spacer(Modifier.width(6.dp))
                            if (m.isDirect) Tag("To ${m.targetLabel ?: "one user"}", tone = TagTone.Ink)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(m.title.ifBlank { m.body }, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (m.title.isNotBlank()) Text(m.body, style = GrooveType.Small, color = p.inkSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(relativeTime(m.createdAt) + " ago", style = GrooveType.Small, color = p.inkMuted)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        ClaySwitch(m.active, { main.toggleAdminMessage(m.id, it) }, label = "Show ${m.title}")
                        FlatIcon(GrooveIcons.Trash, "Delete broadcast", { deleting = m.id }, box = 36.dp, iconSize = 16.dp, tint = p.inkSecondary)
                    }
                }
            }
        }
        item("users_h") {
            Column(Modifier.padding(horizontal = 20.dp).padding(top = 24.dp)) {
                Text("Listeners", style = GrooveType.Section, color = p.ink)
                Spacer(Modifier.height(10.dp))
                WellField(query, { query = it }, "Search by name or email", Modifier.fillMaxWidth(), leading = GrooveIcons.Search, height = 46.dp)
                Spacer(Modifier.height(6.dp))
            }
        }
        if (overview == null && loading) {
            item("u_loading") { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { repeat(5) { Skeleton(Modifier.fillMaxWidth().height(56.dp), Radii.Tile) } } }
        }
        itemsIndexed(users, key = { _, u -> "u_${u.id}" }) { i, u ->
            Row(
                Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(72.dp).riseIn(i, "u_${u.id}").clayClick(strength = 0.15f) { actions.openAdminUser(u.id) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LetterAvatar(u.username, size = 44.dp, kind = if (u.isAdmin) Clay.Bronze else Clay.Cream, online = u.isOnline)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(u.username, style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (u.isAdmin) { Spacer(Modifier.width(6.dp)); Tag("Admin", tone = TagTone.Ink) }
                    }
                    val np = u.nowPlaying
                    Text(
                        when {
                            u.isOnline && np != null && np.title.isNotBlank() -> "♪ ${np.title} — ${np.artist}"
                            u.isOnline -> "Online · ${u.lastPlatform ?: "app"}"
                            u.lastSeenAt > 0 -> "Seen ${relativeTime(u.lastSeenAt)} ago · ${u.lastPlatform ?: ""}".trimEnd(' ', '·')
                            else -> u.email
                        },
                        style = GrooveType.Meta,
                        color = if (u.isOnline) p.sage else p.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${u.totalPlays}", style = GrooveType.MonoNum, color = p.ink)
                    Text(if (u.aiToday > 0) "plays · AI ${u.aiToday}" else "plays", style = GrooveType.Small, color = p.inkSecondary)
                }
            }
        }
        if (overview != null && users.isEmpty()) {
            item("u_empty") { EmptyState(GrooveIcons.Users, "No one matches", "Try part of a name or email.") }
        }
    }

    deleting?.let { id ->
        ConfirmDialog("Delete this broadcast?", "It disappears from every device right away.", "Delete", { main.deleteAdminMessage(id) }, { deleting = null }, destructive = true)
    }
}

@Composable
private fun StatTile(label: String, value: Long?, modifier: Modifier, index: Int, live: Boolean = false) {
    val p = groove
    Column(modifier.riseIn(index, "stat_$label").clay(Clay.Satin, Radii.Tile).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (live) { Box(Modifier.size(8.dp).clay(Clay.Satin, Radii.Circle).padding(1.dp)) { Box(Modifier.fillMaxSize().clay(Clay.Mocha, Radii.Circle)) }; Spacer(Modifier.width(6.dp)) }
            MonoLabel(label)
        }
        Spacer(Modifier.height(6.dp))
        if (value == null) Skeleton(Modifier.width(60.dp).height(26.dp))
        else CountUpText(value, GrooveType.Numeric.copy(fontSize = 26.sp), p.ink)
    }
}

/** Broadcast composer. With [targetUserId] it sends a direct message to that one person. */
@Composable
private fun Composer(main: MainViewModel, targetUserId: String?, onSent: () -> Unit) {
    val p = groove
    val busy by main.isAdminMessageBusy.collectAsStateWithLifecycle()
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf("info") }
    var handle by rememberSaveable { mutableStateOf("") }
    var dismissible by rememberSaveable { mutableStateOf(true) }
    Column(Modifier.padding(top = 14.dp)) {
        FieldLabel("Title"); WellField(title, { title = it }, "New: lyric posters", Modifier.fillMaxWidth(), height = 46.dp)
        Spacer(Modifier.height(10.dp))
        FieldLabel("Message"); WellField(body, { body = it }, "What should people know?", Modifier.fillMaxWidth(), singleLine = false, height = 96.dp, textStyle = GrooveType.BodyS)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("info" to "Info", "update" to "Update", "warning" to "Warning").forEach { (k, l) -> ClayChip(l, type == k, { type = k }, height = 34.dp) }
        }
        if (targetUserId == null) {
            Spacer(Modifier.height(10.dp))
            FieldLabel("Send to"); WellField(handle, { handle = it }, "Everyone (or an email / @name)", Modifier.fillMaxWidth(), leading = GrooveIcons.User, height = 46.dp)
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("People can dismiss it", style = GrooveType.BodyS, color = p.ink, modifier = Modifier.weight(1f))
            ClaySwitch(dismissible, { dismissible = it })
        }
        Spacer(Modifier.height(12.dp))
        ClayButton(
            if (targetUserId != null || handle.isNotBlank()) "Send message" else "Broadcast to everyone",
            {
                main.createAdminMessage(title.trim(), body.trim(), type, targetUserId = targetUserId, targetHandle = handle.trim().removePrefix("@").ifBlank { null }, dismissible = dismissible)
                title = ""; body = ""; handle = ""
                onSent()
            },
            Modifier.fillMaxWidth(),
            icon = GrooveIcons.Megaphone,
            enabled = body.isNotBlank() && !busy,
            loading = busy,
        )
    }
}

@Composable
fun AdminUserScreen(main: MainViewModel, id: String) {
    val p = groove
    val actions = LocalActions.current
    val detail by main.adminUserDetail.collectAsStateWithLifecycle()
    val loading by main.isAdminDetailLoading.collectAsStateWithLifecycle()
    val bottom = LocalBottomInset.current
    var messaging by remember { mutableStateOf(false) }
    LaunchedEffect(id) { main.loadAdminUserDetail(id) }
    DisposableEffect(id) { onDispose { main.clearAdminUserDetail() } }
    val d = detail?.takeIf { it.user.id == id }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom + 24.dp)) {
        item("head") {
            ScreenHeader("Listener", actions::back) {
                if (loading) Spinner(p.ink, 18.dp, Modifier.padding(end = 14.dp))
                else FlatIcon(GrooveIcons.Refresh, "Refresh", { main.loadAdminUserDetail(id) })
            }
        }
        if (d == null) {
            item("loading") { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Skeleton(Modifier.fillMaxWidth().height(120.dp), Radii.Card); repeat(4) { Skeleton(Modifier.fillMaxWidth().height(48.dp), Radii.Tile) } } }
            return@LazyColumn
        }
        val u = d.user
        item("profile") {
            Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LetterAvatar(u.username, size = 60.dp, kind = if (u.isAdmin) Clay.Bronze else Clay.Cream, online = u.isOnline)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(u.username, style = GrooveType.TitleS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(u.email, style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Tag(if (u.isOnline) "Online" else "Offline", tone = if (u.isOnline) TagTone.Live else TagTone.Well)
                    Tag(u.authProvider.replaceFirstChar { it.uppercase() }, tone = TagTone.Mist)
                    u.lastPlatform?.let { Tag(it, tone = TagTone.Well) }
                    u.lastVersionName?.let { Tag("v$it", tone = TagTone.Well) }
                    if (u.isAdmin) Tag("Admin", tone = TagTone.Ink)
                }
                Spacer(Modifier.height(10.dp))
                Text("Joined ${relativeTime(u.createdAt)} ago · last seen ${if (u.isOnline) "now" else relativeTime(u.lastSeenAt) + " ago"} · ${u.deviceCount} device${if (u.deviceCount == 1) "" else "s"}", style = GrooveType.Small, color = p.inkSecondary)
                u.nowPlaying?.takeIf { u.isOnline && it.title.isNotBlank() }?.let { np ->
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth().clay(Clay.Mocha, Radii.Tile).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(GrooveIcons.Music, contentDescription = null, tint = p.onMocha, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(np.title, style = GrooveType.ItemS, color = p.onMocha, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(np.artist, style = GrooveType.Small, color = p.onMocha.copy(alpha = 0.75f), maxLines = 1)
                        }
                        MonoLabel(if (np.isPlaying) "Playing" else "Paused", color = p.onMocha)
                    }
                }
                Spacer(Modifier.height(14.dp))
                ClayButton(if (messaging) "Close" else "Message ${u.username}", { messaging = !messaging }, Modifier.fillMaxWidth(), kind = Clay.Cream, size = ButtonSize.Medium, icon = GrooveIcons.Mail)
                AnimatedVisibility(messaging, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { Composer(main, u.id) { messaging = false } }
            }
        }
        item("stats") {
            val s = d.stats
            Column(Modifier.padding(horizontal = 20.dp).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile("Plays", s.totalPlays.toLong(), Modifier.weight(1f), 0)
                    StatTile("Hours", hours(s.totalListeningMs), Modifier.weight(1f), 1)
                    StatTile("Liked", s.likedCount.toLong(), Modifier.weight(1f), 2)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile("Playlists", s.playlistCount.toLong(), Modifier.weight(1f), 3)
                    StatTile("Searches", s.searchCount.toLong(), Modifier.weight(1f), 4)
                    StatTile("Events", s.eventCount.toLong(), Modifier.weight(1f), 5)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile("AI today", (d.ai?.today ?: 0).toLong(), Modifier.weight(1f), 6)
                    StatTile("AI total", (d.ai?.total ?: 0).toLong(), Modifier.weight(1f), 7)
                    StatTile("Stolen", d.stolenPlaylists.size.toLong(), Modifier.weight(1f), 8)
                }
            }
        }
        if (d.topArtists.isNotEmpty()) {
            item("artists") {
                Section("Top artists") {
                    val max = d.topArtists.maxOf { it.plays }.coerceAtLeast(1)
                    d.topArtists.take(6).forEachIndexed { i, a ->
                        val grow by animateFloatAsState(a.plays / max.toFloat(), spring(0.7f, 90f), label = "ta$i")
                        Column(Modifier.padding(vertical = 5.dp)) {
                            Row {
                                Text(a.artist, style = GrooveType.BodyS, color = p.ink, modifier = Modifier.weight(1f), maxLines = 1)
                                Text("${a.plays}", style = GrooveType.MonoNum, color = p.inkSecondary)
                            }
                            Spacer(Modifier.height(4.dp))
                            Box(Modifier.fillMaxWidth().height(6.dp).clay(Clay.Well, Radii.Pill)) { Box(Modifier.fillMaxWidth(grow).fillMaxHeight().clay(Clay.Bronze, Radii.Pill, lift = 0f)) }
                        }
                    }
                }
            }
        }
        if (d.playHistory.isNotEmpty()) {
            item("plays") {
                Section("Recent plays") {
                    d.playHistory.take(12).forEachIndexed { i, e ->
                        if (i > 0) HairDivider()
                        Row(Modifier.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(e.title, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(e.artist, style = GrooveType.Small, color = p.inkSecondary, maxLines = 1)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(formatDuration(e.durationPlayedMs), style = GrooveType.MonoNum, color = p.ink)
                                Text(relativeTime(e.playedAt) + " ago", style = GrooveType.Small, color = p.inkMuted)
                            }
                        }
                    }
                }
            }
        }
        if (d.searches.isNotEmpty()) {
            item("searches") {
                Column(Modifier.padding(top = 20.dp)) {
                    Text("Searches", style = GrooveType.Section, color = p.ink, modifier = Modifier.padding(horizontal = 20.dp))
                    Spacer(Modifier.height(10.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(d.searches.take(20)) { s -> Text(s.query, style = GrooveType.ButtonS, color = p.ink, modifier = Modifier.clay(Clay.Cream, Radii.Pill).padding(horizontal = 14.dp, vertical = 9.dp)) }
                    }
                }
            }
        }
        if (d.playlists.isNotEmpty()) {
            item("playlists") {
                Section("Playlists") {
                    d.playlists.forEachIndexed { i, pl ->
                        if (i > 0) HairDivider()
                        val pub = d.publicPlaylists.firstOrNull { it.playlistId == pl.id }
                        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(pl.name, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${pl.trackCount} songs" + (pub?.let { " · public, stolen ${it.steals}×" } ?: ""), style = GrooveType.Small, color = p.inkSecondary)
                            }
                            FlatIcon(GrooveIcons.Add, "Add ${pl.name} to my library", { main.adminCopyPlaylist(pl) }, enabled = pl.tracks.isNotEmpty())
                        }
                    }
                }
            }
        }
        item("ai") {
            Section("Groove AI") {
                val ai = d.ai
                Text(
                    "${ai?.today ?: 0} today" + if (ai?.unlimited == true) " · unlimited (admin)" else " of ${ai?.dailyLimit ?: 150} · ${ai?.total ?: 0} in total",
                    style = GrooveType.ItemS,
                    color = p.ink,
                )
                if (d.aiLog.isEmpty()) Text("No AI use yet.", style = GrooveType.Small, color = p.inkSecondary, modifier = Modifier.padding(top = 6.dp))
                d.aiLog.take(40).forEach { a ->
                    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
                        Tag(a.task.replace('_', ' '), tone = if (a.ok) TagTone.Well else TagTone.Alert)
                        Spacer(Modifier.width(8.dp))
                        Text(a.summary + if (a.cached) " · cached" else "", style = GrooveType.Small, color = p.ink, modifier = Modifier.weight(1f))
                        Text(relativeTime(a.at), style = GrooveType.Small, color = p.inkMuted)
                    }
                }
            }
        }
        if (d.aiChat.isNotEmpty()) {
            item("ai_chat") {
                Section("AI chat") {
                    d.aiChat.takeLast(30).forEach { m ->
                        val mine = m.role == "user"
                        Column(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                            Text(
                                m.text,
                                style = GrooveType.Small,
                                color = if (mine) p.onMocha else p.ink,
                                modifier = Modifier.clay(if (mine) Clay.Mocha else Clay.Well, Radii.Tile).padding(horizontal = 10.dp, vertical = 7.dp),
                            )
                            if (m.songs.isNotEmpty()) Text("♪ " + m.songs.joinToString { it.title }, style = GrooveType.Small, color = p.inkSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            m.playlist?.let { Text("Playlist: ${it.name} (${it.songCount} songs)", style = GrooveType.Small, color = p.inkSecondary) }
                        }
                    }
                }
            }
        }
        item("friends") {
            Section("Friends · ${d.friends.size}" + if (d.pendingFriendRequests > 0) " (+${d.pendingFriendRequests} pending)" else "") {
                if (d.friends.isEmpty()) Text("No friends yet.", style = GrooveType.Small, color = p.inkSecondary)
                d.friends.forEach { f ->
                    Text(f.username, style = GrooveType.ItemS, color = p.ink, modifier = Modifier.fillMaxWidth().clayClick(strength = 0.1f) { actions.openAdminUser(f.id) }.padding(vertical = 6.dp))
                }
            }
        }
        if (d.conversations.isNotEmpty()) {
            item("messages") {
                Section("Messages") {
                    d.conversations.forEach { c ->
                        var open by remember(c.with.id) { mutableStateOf(false) }
                        Text(
                            "With ${c.with.username} · ${c.messages.size} messages",
                            style = GrooveType.ItemS,
                            color = p.ink,
                            modifier = Modifier.fillMaxWidth().clayClick(strength = 0.1f) { open = !open }.padding(vertical = 8.dp),
                        )
                        if (open) c.messages.forEach { m ->
                            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
                                Text(
                                    m.text,
                                    style = GrooveType.Small,
                                    color = if (m.mine) p.onMocha else p.ink,
                                    modifier = Modifier.clay(if (m.mine) Clay.Mocha else Clay.Well, Radii.Tile).padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                                Text(relativeTime(m.createdAt), style = GrooveType.Small, color = p.inkMuted)
                            }
                        }
                    }
                }
            }
        }
        val reports = d.reports?.let { r -> r.against.map { it to "against them" } + r.filed.map { it to "by them" } }.orEmpty()
        if (reports.isNotEmpty()) {
            item("reports") {
                Section("Reports") {
                    reports.forEach { (r, dir) ->
                        Column(Modifier.padding(vertical = 5.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Tag(dir, tone = if (dir == "against them") TagTone.Alert else TagTone.Well)
                                Spacer(Modifier.width(8.dp))
                                Text("${r.reporter} → ${r.target}", style = GrooveType.ItemS, color = p.ink, modifier = Modifier.weight(1f))
                                Text(relativeTime(r.createdAt), style = GrooveType.Small, color = p.inkMuted)
                            }
                            Text(r.reason, style = GrooveType.Small, color = p.inkSecondary)
                        }
                    }
                }
            }
        }
        if (d.stolenPlaylists.isNotEmpty()) {
            item("stolen") {
                Section("Playlists they stole") {
                    d.stolenPlaylists.forEach { st ->
                        Row(Modifier.padding(vertical = 5.dp)) {
                            Text(st.name, style = GrooveType.ItemS, color = p.ink, modifier = Modifier.weight(1f))
                            Text(relativeTime(st.at), style = GrooveType.Small, color = p.inkMuted)
                        }
                    }
                }
            }
        }
        if (d.recentActivity.isNotEmpty()) {
            item("activity") {
                Section("Activity") {
                    d.recentActivity.take(14).forEach { a ->
                        Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clay(Clay.Bronze, Radii.Circle))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(a.type.replace('_', ' ').replaceFirstChar { it.uppercase() }, style = GrooveType.ItemS, color = p.ink)
                                a.targetTitle?.let { Text(listOfNotNull(it, a.targetSubtitle).joinToString(" · "), style = GrooveType.Small, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                            Text(relativeTime(a.timestamp), style = GrooveType.Small, color = p.inkMuted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    val p = groove
    Column(Modifier.padding(horizontal = 20.dp).padding(top = 20.dp)) {
        Text(title, style = GrooveType.Section, color = p.ink)
        Spacer(Modifier.height(10.dp))
        Column(Modifier.fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(horizontal = 16.dp, vertical = 8.dp)) { content() }
    }
}
