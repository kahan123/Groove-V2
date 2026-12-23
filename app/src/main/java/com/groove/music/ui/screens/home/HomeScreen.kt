package com.groove.music.ui.screens.home

import com.groove.music.ui.design.glare
import androidx.compose.ui.draw.clip
import com.groove.music.ui.shell.tourTarget
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.domain.model.BrowseItem
import com.groove.music.domain.model.HomeShelf
import com.groove.music.domain.model.Track
import com.groove.music.ui.LocalBottomInset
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
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.SectionHeader
import com.groove.music.ui.design.Skeleton
import com.groove.music.ui.design.Tag
import com.groove.music.ui.design.TagTone
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.riseIn
import com.groove.music.ui.shell.BroadcastBanner
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.MenuContext
import com.groove.music.ui.shell.MoreButton
import com.groove.music.ui.shell.PlaylistMosaicTile
import com.groove.music.ui.shell.Routes
import com.groove.music.ui.shell.TrackRow
import com.groove.music.ui.shell.trackMenuEntries
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: HomeViewModel, main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val state by vm.uiState.collectAsStateWithLifecycle()
    val player by main.playerState.collectAsStateWithLifecycle()
    val cloud by main.cloudAccount.collectAsStateWithLifecycle()
    val messages by main.activeMessages.collectAsStateWithLifecycle()
    val jam by main.jamRoom.collectAsStateWithLifecycle()
    val playlists by main.playlists.collectAsStateWithLifecycle()
    val bottom = LocalBottomInset.current
    val listState = rememberLazyListState()
    val pull = rememberPullToRefreshState()

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    val clock = remember(now) { SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date(now)) }

    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = { vm.loadHomeFeed(isRefresh = true) },
        state = pull,
        indicator = {
            RecordRefreshIndicator(
                progress = pull.distanceFraction,
                refreshing = state.isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp),
            )
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = bottom),
            modifier = Modifier.fillMaxSize(),
        ) {
            item("header") {
                Column(Modifier.statusBarsPadding().padding(start = 20.dp, end = 12.dp, top = 8.dp)) {
                    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                        MonoLabel(clock, Modifier.weight(1f))
                        FlatIcon(GrooveIcons.Search, "Search", { actions.tab(Routes.Explore) })
                        val badges by main.social.badges.collectAsStateWithLifecycle()
                        Box(Modifier.tourTarget("home_messages")) { com.groove.music.ui.screens.social.BadgedIcon(badges.messages) { FlatIcon(GrooveIcons.Chat, if (badges.messages > 0) "Messages, ${badges.messages} unread" else "Messages", { actions.open(Routes.Messages) }) } }
                        com.groove.music.ui.screens.social.BadgedIcon(badges.notifications) { FlatIcon(GrooveIcons.Megaphone, if (badges.notifications > 0) "Notifications, ${badges.notifications} new" else "Notifications", { actions.open(Routes.Notifications) }) }
                        com.groove.music.ui.screens.ai.AiCreditsRing(main)
                        Spacer(Modifier.width(4.dp))
                        LetterAvatar(
                            cloud.username ?: "G",
                            Modifier.tourTarget("account").clayClick(label = "Account", onClick = actions::openAccount),
                            size = 40.dp,
                            online = cloud.isSignedIn && System.currentTimeMillis() - cloud.lastSyncAtMs < 15 * 60_000L,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val parallax = if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset else 400
                        Text(
                            state.greeting,
                            style = GrooveType.Hero,
                            color = p.ink,
                            modifier = Modifier
                                .weight(1f)
                                .riseIn(0, "home_title")
                                .graphicsLayer {
                                    translationY = parallax * 0.35f
                                    alpha = (1f - parallax / 260f).coerceIn(0f, 1f)
                                },
                        )
                        jam?.let { room ->
                            Tag("Live Jam · ${room.participants.size}", tone = TagTone.Live, modifier = Modifier.clayClick { actions.openTogether() })
                        }
                    }
                }
            }

            if (messages.isNotEmpty()) {
                item("broadcasts") {
                    Column(Modifier.padding(horizontal = 20.dp).padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        messages.take(2).forEach { m ->
                            BroadcastBanner(m, onDismiss = { main.dismissBroadcastMessage(m.id) }, modifier = Modifier.riseIn(1, "bc_${m.id}"))
                        }
                    }
                }
            }

            val lead = player.currentTrack ?: state.continueListening.firstOrNull() ?: state.feed.quickPicks.firstOrNull() ?: state.feed.trendingTracks.firstOrNull()
            if (lead != null) {
                item("lead") {
                    val mine = player.currentTrack?.id == lead.id
                    LeadCard(
                        lead, mine, mine && player.isPlaying,
                        progress = if (mine && player.durationMs > 0) player.positionMs / player.durationMs.toFloat() else 0f,
                        onSeek = { f -> main.playbackController.seekTo((f * player.durationMs).toLong()) },
                        onPlay = { if (mine) actions.togglePlay() else actions.play(lead, state.continueListening.ifEmpty { state.feed.quickPicks }.ifEmpty { listOf(lead) }) },
                        onOpen = { if (mine) actions.openPlayer() else actions.play(lead, state.continueListening.ifEmpty { state.feed.quickPicks }.ifEmpty { listOf(lead) }) },
                        onRadio = { actions.radio(lead) },
                        onLike = { actions.like(lead) },
                        modifier = Modifier.padding(horizontal = 16.dp).padding(top = 20.dp).riseIn(1, "lead"),
                    )
                }
            }

            item("tiles") {
                QuickTiles(state.quickAccessTiles, Modifier.padding(horizontal = 20.dp).padding(top = 20.dp))
            }
            if (state.errorMessage != null && state.feed.shelves.isEmpty() && !state.isLoading) {
                item("offline") {
                    Column(
                        Modifier
                            .padding(20.dp)
                            .fillMaxWidth()
                            .clay(Clay.Satin, Radii.Card)
                            .padding(22.dp),
                    ) {
                        Icon(GrooveIcons.WifiOff, contentDescription = null, tint = p.inkSecondary, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.height(12.dp))
                        Text("You're offline", style = GrooveType.TitleS, color = p.ink)
                        Spacer(Modifier.height(6.dp))
                        Text("Your downloads and local files are ready to play.", style = GrooveType.BodyS, color = p.inkSecondary)
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ClayButton("Retry", { vm.loadHomeFeed(true) }, size = ButtonSize.Medium)
                            ClayButton("Open library", { actions.tab(Routes.Library) }, kind = Clay.Cream, size = ButtonSize.Medium)
                        }
                    }
                }
            }

            item("evening") {
                Column(Modifier.padding(top = 28.dp)) {
                    SectionHeader(if (state.greeting.startsWith("Good ")) "For your " + state.greeting.removePrefix("Good ") else "For the late hours", Modifier.padding(horizontal = 20.dp), action = "See all") { actions.tab(Routes.Explore) }
                    Spacer(Modifier.height(10.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(HomeMoodChip.entries.toList()) { _, mood ->
                            ClayChip(if (mood == HomeMoodChip.ALL) "For you" else mood.label, state.selectedMood == mood, { vm.selectMood(mood) })
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    val picks = if (state.selectedMood == HomeMoodChip.ALL) state.feed.quickPicks.ifEmpty { state.feed.trendingTracks } else state.moodTracks
                    val loading = (state.selectedMood != HomeMoodChip.ALL && state.isMoodLoading) || (state.isLoading && picks.isEmpty())
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (loading) {
                            items(4) { i ->
                                Column(Modifier.width(148.dp)) {
                                    Skeleton(Modifier.size(148.dp), Radii.Tile)
                                    Spacer(Modifier.height(10.dp))
                                    Skeleton(Modifier.fillMaxWidth(if (i % 2 == 0) 0.8f else 0.62f).height(13.dp), Radii.Pill)
                                    Spacer(Modifier.height(6.dp))
                                    Skeleton(Modifier.fillMaxWidth(0.5f).height(10.dp), Radii.Pill)
                                }
                            }
                        } else {
                            itemsIndexed(picks.take(16), key = { _, t -> "pick_${t.id}" }) { i, t ->
                                PickTile(t, picks, Modifier.riseIn(i, "pick_${state.selectedMood}_${t.id}"))
                            }
                        }
                    }
                }
            }

            val recentPlaylists = playlists.sortedByDescending { it.updatedAt }.take(4)
            if (recentPlaylists.isNotEmpty()) {
                item("jump") {
                    Column(Modifier.padding(horizontal = 20.dp).padding(top = 28.dp)) {
                        SectionHeader("Jump back in", action = "Library") { actions.tab(Routes.Library) }
                        Spacer(Modifier.height(6.dp))
                        recentPlaylists.forEachIndexed { i, pl ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .height(64.dp)
                                    .riseIn(i, "jump_${pl.id}")
                                    .clayClick(strength = 0.18f) { actions.openPlaylist(pl.id) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PlaylistMosaicTile(pl, Modifier.size(52.dp))
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(pl.name, style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("Playlist · ${pl.trackCount} songs", style = GrooveType.Meta, color = p.inkSecondary)
                                }
                                Icon(GrooveIcons.ChevronRight, contentDescription = null, tint = p.inkSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            item("describe") {
                com.groove.music.ui.screens.ai.DescribeCard(main, Modifier.padding(horizontal = 20.dp).padding(top = 28.dp))
            }

            if (state.continueListening.isNotEmpty()) {
                item("recent") {
                    Column(Modifier.padding(horizontal = 20.dp).padding(top = 24.dp)) {
                        SectionHeader("Recently played")
                        state.continueListening.take(5).forEachIndexed { i, t ->
                            TrackRow(
                                t, state.continueListening,
                                Modifier.riseIn(i, "recent_${t.id}"),
                                currentId = player.currentTrack?.id,
                                isPlaying = player.isPlaying,
                            )
                        }
                    }
                }
            }

            if (state.isLoading && state.feed.shelves.isEmpty()) {
                item("shelves_loading") {
                    Column(Modifier.padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(26.dp)) {
                        com.groove.music.ui.design.SkeletonRail()
                        com.groove.music.ui.design.SkeletonRail(card = 128.dp, round = true)
                        com.groove.music.ui.design.SkeletonRail(card = 160.dp, count = 3)
                    }
                }
            }
            state.feed.shelves.forEachIndexed { si, shelf ->
                item("shelf_${shelf.id}_$si") { ShelfRow(shelf, Modifier.padding(top = 28.dp)) }
            }
        }
    }
}

@Composable
private fun QuickTiles(tiles: List<QuickAccessTile>, modifier: Modifier = Modifier) {
    val p = groove
    val actions = LocalActions.current
    val wanted = listOf(QuickAccessType.LIKED_SONGS, QuickAccessType.DOWNLOADS, QuickAccessType.LOCAL_FILES, QuickAccessType.ON_REPEAT)
    val byType = tiles.associateBy { it.type }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        wanted.chunked(2).forEachIndexed { row, pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEachIndexed { col, type ->
                    val tile = byType[type]
                    val (label, icon) = when (type) {
                        QuickAccessType.LIKED_SONGS -> "Liked" to GrooveIcons.Heart
                        QuickAccessType.DOWNLOADS -> "Offline" to GrooveIcons.Download
                        QuickAccessType.LOCAL_FILES -> "Local files" to GrooveIcons.Folder
                        else -> "On repeat" to GrooveIcons.Repeat
                    }
                    Row(
                        Modifier
                            .weight(1f)
                            .height(68.dp)
                            .riseIn(row * 2 + col, "tile_$type")
                            .clayClick(strength = 0.6f) {
                                val filter = when (type) {
                                    QuickAccessType.LIKED_SONGS -> com.groove.music.domain.model.LibraryFilter.LIKED_SONGS
                                    QuickAccessType.DOWNLOADS -> com.groove.music.domain.model.LibraryFilter.DOWNLOADS
                                    QuickAccessType.LOCAL_FILES -> com.groove.music.domain.model.LibraryFilter.LOCAL_FILES
                                    else -> com.groove.music.domain.model.LibraryFilter.ON_REPEAT
                                }
                                actions.openLibrary(filter)
                            }
                            .clay(Clay.Satin, Radii.Tile)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(36.dp).clay(Clay.Well, Radii.Circle), contentAlignment = Alignment.Center) {
                            Icon(icon, contentDescription = null, tint = p.bronzeInk, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(label, style = GrooveType.ItemS, color = p.ink, maxLines = 1)
                            MonoLabel(tile?.subtitle ?: "—")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickTile(track: Track, siblings: List<Track>, modifier: Modifier = Modifier) {
    val p = groove
    val actions = LocalActions.current
    Column(modifier.width(148.dp)) {
        Box(Modifier.size(148.dp).clayClick(strength = 0.5f) { actions.play(track, siblings) }) {
            Art(track.artworkUrl, track.title, Modifier.size(148.dp).clay(Clay.Satin, Radii.Tile), Radii.Tile)
            ClayIconButton(
                GrooveIcons.Play, "Play ${track.title}", { actions.play(track, siblings) },
                Modifier.align(Alignment.BottomEnd).padding(10.dp),
                size = 40.dp, iconSize = 16.dp,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(track.title, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            MoreButton(trackMenuEntries(track, MenuContext.General, actions), "More for ${track.title}", box = 32.dp)
        }
    }
}

/** A YouTube Music home shelf as a horizontal row of clay tiles. */
@Composable
fun ShelfRow(shelf: HomeShelf, modifier: Modifier = Modifier) {
    val p = groove
    val actions = LocalActions.current
    val tracks = shelf.items.filterIsInstance<BrowseItem.TrackItem>().map { it.track }
    Column(modifier) {
        SectionHeader(shelf.title, Modifier.padding(horizontal = 20.dp))
        shelf.subtitle?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = GrooveType.Meta, color = p.inkSecondary, modifier = Modifier.padding(horizontal = 20.dp))
        }
        Spacer(Modifier.height(12.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(shelf.items, key = { i, it -> "${shelf.id}_${it.id}_$i" }) { i, item ->
                val round = item is BrowseItem.ArtistItem
                Column(
                    Modifier
                        .width(140.dp)
                        .riseIn(i, "shelf_${shelf.id}_${item.id}")
                        .clayClick(strength = 0.4f) { actions.openBrowseItem(item, tracks) },
                ) {
                    Art(
                        item.artworkUrl, item.title,
                        Modifier.fillMaxWidth().aspectRatio(1f).clay(Clay.Satin, if (round) Radii.Circle else Radii.Tile),
                        if (round) Radii.Circle else Radii.Tile,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(item.title, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.subtitle, style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Pull-to-refresh as a little record: it slides down with the pull and spins while loading. */
@Composable
private fun RecordRefreshIndicator(progress: Float, refreshing: Boolean, modifier: Modifier = Modifier) {
    val p = groove
    val t = rememberInfiniteTransition(label = "refresh")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "spin")
    val shown = if (refreshing) 1f else progress.coerceIn(0f, 1.4f)
    if (shown <= 0.01f) return
    Box(
        modifier
            .graphicsLayer {
                translationY = (shown.coerceAtMost(1f) - 1f) * 40.dp.toPx()
                alpha = shown.coerceIn(0f, 1f)
                rotationZ = if (refreshing) spin else shown * 270f
                val s = 0.6f + 0.4f * shown.coerceAtMost(1f)
                scaleX = s; scaleY = s
            }
            .size(44.dp)
            .clay(Clay.Satin, Radii.Circle),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(30.dp)) {
            drawCircle(p.ink.copy(alpha = 0.85f))
            for (i in 1..3) drawCircle(p.ground.copy(alpha = 0.12f), radius = size.minDimension / 2f * (1f - i * 0.18f), style = Stroke(1f))
            drawCircle(p.bronze, radius = size.minDimension * 0.16f)
            drawArc(p.bronzeTop, -40f, 50f, false, style = Stroke(2f), topLeft = androidx.compose.ui.geometry.Offset(3f, 3f), size = androidx.compose.ui.geometry.Size(size.width - 6f, size.height - 6f))
        }
    }
}

/** The song you're on (or the first pick): its cover with the record half out of the sleeve, ready to go. */
@Composable
private fun LeadCard(
    track: Track,
    mine: Boolean,
    playing: Boolean,
    progress: Float,
    onSeek: (Float) -> Unit,
    onPlay: () -> Unit,
    onOpen: () -> Unit,
    onRadio: () -> Unit,
    onLike: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = groove
    val (name, small) = remember(track.title) { com.groove.music.ui.design.splitTitle(track.title) }
    // The record waits just inside the sleeve and slides out while it plays.
    val out by androidx.compose.animation.core.animateFloatAsState(if (playing) 0.36f else 0.14f, androidx.compose.animation.core.spring(0.68f, 90f), label = "record")
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
    Box(modifier.fillMaxWidth().clay(Clay.Satin, androidx.compose.foundation.shape.RoundedCornerShape(30.dp)).clip(androidx.compose.foundation.shape.RoundedCornerShape(30.dp))) {
        com.groove.music.ui.design.ArtAura(
            track.artworkUrl,
            Modifier.matchParentSize().graphicsLayer { scaleX = 1.5f; scaleY = 1.5f },
            alpha = if (p.isDark) 0.34f else 0.26f,
        )
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(132.dp).clayClick(strength = 0.3f, label = if (mine) "Open player" else "Play ${track.title}", onClick = onOpen)) {
                    com.groove.music.ui.design.Disc(
                        track.artworkUrl, track.id, playing,
                        Modifier.size(122.dp).align(Alignment.CenterStart).graphicsLayer { translationX = 10.dp.toPx() + out * 132.dp.toPx() },
                    )
                    Art(track.artworkUrl, track.title, Modifier.fillMaxSize().glare(shape), shape)
                }
                Spacer(Modifier.width(62.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (playing) "Playing now" else if (mine) "Carry on" else "Start here", style = GrooveType.Label, color = p.inkSecondary)
                    Spacer(Modifier.height(4.dp))
                    Text(name, style = GrooveType.TitleM, color = p.ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Text(track.artist, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (small.isNotEmpty()) Text(small, style = GrooveType.Small, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(16.dp))
            if (mine) {
                com.groove.music.ui.design.WaveSeek(progress, onSeek, track.id, height = 34.dp)
                Spacer(Modifier.height(14.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                com.groove.music.ui.design.MorphPlayPause(playing, onPlay, size = 56.dp)
                com.groove.music.ui.design.HeartButton(track.isLiked, onLike, box = 46.dp, iconSize = 23.dp)
                Spacer(Modifier.weight(1f))
                ClayButton("More like this", onRadio, kind = Clay.Cream, size = ButtonSize.Medium, icon = GrooveIcons.Radio)
            }
        }
    }
}
