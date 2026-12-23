package com.groove.music.lab.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.groove.music.domain.model.AmbientPalette
import com.groove.music.domain.model.BrowseItem
import com.groove.music.domain.model.LibraryFilter
import com.groove.music.lab.LabRoutes
import com.groove.music.lab.LocalLabActions
import com.groove.music.lab.LocalLabBottomInset
import com.groove.music.lab.design.GrooveGlyphs
import com.groove.music.lab.design.LabArt
import com.groove.music.lab.design.LabAvatar
import com.groove.music.lab.design.LabBtnKind
import com.groove.music.lab.design.LabButton
import com.groove.music.lab.design.LabChip
import com.groove.music.lab.design.LabIconButton
import com.groove.music.lab.design.LabRadii
import com.groove.music.lab.design.LabSectionHeader
import com.groove.music.lab.design.LabSkeleton
import com.groove.music.lab.design.LabTrackRow
import com.groove.music.lab.design.LabType
import com.groove.music.lab.design.lab
import com.groove.music.lab.design.labPress
import com.groove.music.lab.design.labRowPress
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.screens.home.HomeMoodChip
import com.groove.music.ui.screens.home.HomeViewModel
import com.groove.music.ui.screens.home.QuickAccessType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabHomeScreen(
    vm: HomeViewModel,
    main: MainViewModel,
    onLibraryFilter: (LibraryFilter) -> Unit,
) {
    val p = lab
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val state by vm.uiState.collectAsStateWithLifecycle()
    val player by main.playerState.collectAsStateWithLifecycle()
    val cloud by main.cloudAccount.collectAsStateWithLifecycle()
    val settings by main.userSettings.collectAsStateWithLifecycle()
    val badges by main.social.badges.collectAsState()
    val friendsOv by main.social.friendsFlow.collectAsState()
    val broadcasts by main.activeMessages.collectAsStateWithLifecycle()
    val jam by main.jamRoom.collectAsStateWithLifecycle()
    val unreadTotal = badges.messages + badges.notifications
    val hero = player.currentTrack ?: state.continueListening.firstOrNull()
    val pal = player.ambientPalette
    val ambient = if (pal != AmbientPalette.Default) Color(pal.vibrantArgb) else p.ambientDefault

    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = { vm.loadHomeFeed(isRefresh = true) },
        modifier = Modifier.fillMaxSize().background(p.canvas),
    ) {
        LazyColumn(
            contentPadding = PaddingValues(bottom = bottom + 16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // Full-bleed atmospheric editorial hero — art dissolves cleanly into canvas.
            item("hero") {
                Box(Modifier.fillMaxWidth()) {
                    // Dreamy GPU-blurred atmospheric color bloom (zero sharp duplicate photos or text!)
                    if (hero?.artworkUrl != null && android.os.Build.VERSION.SDK_INT >= 31) {
                        AsyncImage(
                            model = hero.artworkUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(340.dp)
                                .blur(64.dp)
                                .alpha(if (p.isDark) 0.56f else 0.30f),
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                            .background(
                                Brush.verticalGradient(
                                    0.0f to ambient.copy(alpha = if (p.isDark) 0.40f else 0.20f),
                                    0.45f to p.canvas.copy(alpha = 0.62f),
                                    1.0f to p.canvas,
                                ),
                            ),
                    )
                    Column(Modifier.fillMaxWidth().statusBarsPadding()) {
                        // Top bar: serene greeting + quiet Inbox & Avatar
                        Row(
                            Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                state.greeting,
                                style = LabType.Title,
                                color = p.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Box {
                                LabIconButton(
                                    icon = GrooveGlyphs.Inbox,
                                    label = "Inbox",
                                    onClick = { actions.openSocial(if (badges.messages > 0) "chats" else if (badges.notifications > 0) "updates" else "friends") },
                                    size = 40.dp,
                                    iconSize = 21.dp,
                                )
                                if (unreadTotal > 0) {
                                    Box(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp).size(7.dp).clip(CircleShape).background(p.accent))
                                }
                            }
                            Spacer(Modifier.width(4.dp))
                            LabAvatar(
                                name = cloud.username ?: "G",
                                size = 34.dp,
                                modifier = Modifier.labPress(scaleTo = 0.92f, label = "Account") { actions.openAccount() },
                            )
                        }

                        if (hero != null) {
                            Spacer(Modifier.height(22.dp))
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp)
                                    .labPress(scaleTo = 0.985f) {
                                        if (player.currentTrack?.id == hero.id) actions.openPlayer()
                                        else main.playbackController.playTrackSmart(hero)
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .size(112.dp)
                                        .shadow(22.dp, RoundedCornerShape(10.dp), ambientColor = Color.Black.copy(0.65f), spotColor = Color.Black.copy(0.65f))
                                        .clip(RoundedCornerShape(10.dp)),
                                ) {
                                    LabArt(hero.artworkUrl, hero.id, Modifier.fillMaxSize(), RoundedCornerShape(10.dp))
                                }
                                Spacer(Modifier.width(18.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        if (player.currentTrack?.id == hero.id && player.isPlaying) "Playing now" else "Jump back in",
                                        style = LabType.Meta.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                                        color = p.ink.copy(alpha = 0.72f),
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        hero.title,
                                        style = LabType.TitleS.copy(fontSize = 20.sp, lineHeight = 24.sp),
                                        color = p.ink,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        hero.artist,
                                        style = LabType.Meta,
                                        color = p.inkSub,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        LabButton(
                                            text = if (player.currentTrack?.id == hero.id && player.isPlaying) "Pause" else "Play",
                                            icon = if (player.currentTrack?.id == hero.id && player.isPlaying) GrooveGlyphs.Pause else GrooveGlyphs.Play,
                                            kind = LabBtnKind.Chalk,
                                            height = 36.dp,
                                            onClick = {
                                                if (player.currentTrack?.id == hero.id) main.playbackController.togglePlayPause()
                                                else main.playbackController.playTrackSmart(hero)
                                            },
                                        )
                                        LabIconButton(
                                            icon = if (hero.isLiked) GrooveGlyphs.HeartActive else GrooveGlyphs.HeartIdle,
                                            label = "Like",
                                            onClick = { main.toggleLike(hero) },
                                            size = 36.dp,
                                            iconSize = 19.dp,
                                            tint = if (hero.isLiked) p.accent else p.ink.copy(0.8f),
                                            haptic = true,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (jam != null) {
                item("jam") {
                    Row(
                        Modifier
                            .padding(horizontal = 20.dp, vertical = 6.dp)
                            .clip(LabRadii.Pill)
                            .background(p.surface2)
                            .labRowPress { actions.openTogether("jam") }
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(p.live))
                        Spacer(Modifier.width(8.dp))
                        Text("Live Jam · ${jam!!.participants.size} listening", style = LabType.Label.copy(fontSize = 12.5.sp), color = p.ink)
                    }
                }
            }

            if (broadcasts.isNotEmpty()) {
                item("broadcasts") {
                    broadcasts.take(1).forEach { m ->
                        Row(
                            Modifier
                                .padding(horizontal = 20.dp, vertical = 8.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(p.surface1)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(m.title, style = LabType.RowBold.copy(fontSize = 14.sp), color = p.ink)
                                if (m.body.isNotBlank()) Text(m.body, style = LabType.Meta, color = p.inkSub, modifier = Modifier.padding(top = 2.dp))
                            }
                            if (m.dismissible) {
                                LabIconButton(GrooveGlyphs.Close, "Dismiss", { main.dismissBroadcastMessage(m.id) }, size = 28.dp, iconSize = 14.dp, tint = p.inkMuted)
                            }
                        }
                    }
                }
            }

            // Quiet clean 2x2 shortcut grid (no borders, no muddy textures!)
            item("shortcuts") {
                val counts = mapOf(
                    QuickAccessType.LIKED_SONGS to (state.quickAccessTiles.firstOrNull { it.type == QuickAccessType.LIKED_SONGS }?.subtitle ?: "0"),
                    QuickAccessType.DOWNLOADS to (state.quickAccessTiles.firstOrNull { it.type == QuickAccessType.DOWNLOADS }?.subtitle ?: "0"),
                    QuickAccessType.ON_REPEAT to (state.quickAccessTiles.firstOrNull { it.type == QuickAccessType.ON_REPEAT }?.subtitle ?: ""),
                    QuickAccessType.LOCAL_FILES to (state.quickAccessTiles.firstOrNull { it.type == QuickAccessType.LOCAL_FILES }?.subtitle ?: "0"),
                )
                Column(Modifier.padding(horizontal = 20.dp).padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CleanShortcut(GrooveGlyphs.HeartActive, "Liked Songs", counts[QuickAccessType.LIKED_SONGS].orEmpty(), p.accent, Modifier.weight(1f)) {
                            onLibraryFilter(LibraryFilter.LIKED_SONGS); actions.tab(LabRoutes.Library)
                        }
                        CleanShortcut(GrooveGlyphs.Downloaded, "Downloads", counts[QuickAccessType.DOWNLOADS].orEmpty(), p.inkSub, Modifier.weight(1f)) {
                            onLibraryFilter(LibraryFilter.DOWNLOADS); actions.tab(LabRoutes.Library)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CleanShortcut(GrooveGlyphs.Repeat, "On Repeat", counts[QuickAccessType.ON_REPEAT].orEmpty(), p.inkSub, Modifier.weight(1f)) {
                            onLibraryFilter(LibraryFilter.ON_REPEAT); actions.tab(LabRoutes.Library)
                        }
                        CleanShortcut(GrooveGlyphs.CrateIdle, "Local Files", counts[QuickAccessType.LOCAL_FILES].orEmpty(), p.inkSub, Modifier.weight(1f)) {
                            onLibraryFilter(LibraryFilter.LOCAL_FILES); actions.tab(LabRoutes.Library)
                        }
                    }
                }
            }

            // Open circular Friends strip (zero boxes enclosing avatars!)
            val activeFriends = friendsOv?.friends.orEmpty().sortedByDescending { it.nowPlaying != null }.take(12)
            if (activeFriends.isNotEmpty()) {
                item("friends") {
                    Column(Modifier.padding(top = 28.dp)) {
                        LabSectionHeader("Friends", Modifier.padding(horizontal = 20.dp), action = "See all", onAction = { actions.openSocial("friends") })
                        Spacer(Modifier.height(14.dp))
                        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(activeFriends, key = { it.id }) { f ->
                                Column(
                                    Modifier.width(78.dp).labPress(scaleTo = 0.94f, label = f.username) { actions.openProfile(f.id) },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Box(
                                        Modifier
                                            .size(60.dp)
                                            .clip(CircleShape)
                                            .then(if (f.nowPlaying != null) Modifier.border(1.5.dp, p.live, CircleShape).padding(3.dp) else Modifier),
                                    ) {
                                        LabAvatar(f.username, size = if (f.nowPlaying != null) 54.dp else 60.dp, online = f.online && f.nowPlaying == null)
                                    }
                                    Spacer(Modifier.height(7.dp))
                                    Text(f.username, style = LabType.Meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    f.nowPlaying?.let { np ->
                                        Text(np.title, style = LabType.Micro, color = p.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Mood pills
            item("moods") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 24.dp),
                ) {
                    items(HomeMoodChip.entries) { chip ->
                        LabChip(chip.label, state.selectedMood == chip, { vm.selectMood(chip) })
                    }
                }
            }

            // Open Listen Again / Mood tracks
            val featuredTracks = if (state.selectedMood != HomeMoodChip.ALL) state.moodTracks else state.continueListening.take(5)
            if (state.isMoodLoading) {
                item("mood_sk") {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        repeat(4) { LabSkeleton(Modifier.fillMaxWidth().height(54.dp)) }
                    }
                }
            } else if (featuredTracks.isNotEmpty()) {
                item("ft_hdr") {
                    LabSectionHeader(
                        if (state.selectedMood != HomeMoodChip.ALL) state.selectedMood.label else "Listen again",
                        Modifier.padding(horizontal = 20.dp).padding(top = 24.dp, bottom = 6.dp),
                    )
                }
                itemsIndexed(featuredTracks, key = { i, t -> "ft_${t.id}_$i" }) { idx, track ->
                    LabTrackRow(
                        track = track,
                        isCurrent = player.currentTrack?.id == track.id,
                        isPlaying = player.isPlaying,
                        showDivider = idx < featuredTracks.lastIndex,
                        onClick = { main.playbackController.playQueue(featuredTracks, idx) },
                        onLike = { main.toggleLike(track) },
                        onMore = { actions.openTrackMenu(track) },
                    )
                }
            }

            if (state.errorMessage != null && state.feed.shelves.isEmpty() && !state.isLoading) {
                item("offline") {
                    Column(Modifier.padding(20.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface1).padding(20.dp)) {
                        Icon(Icons.Rounded.WifiOff, contentDescription = null, tint = p.inkSub, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("You're offline", style = LabType.Section, color = p.ink)
                        Text("Your downloads and local files are ready to play.", style = LabType.Meta, color = p.inkSub, modifier = Modifier.padding(top = 4.dp))
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            LabButton("Retry", { vm.loadHomeFeed(true) }, kind = LabBtnKind.Chalk, height = 38.dp)
                            LabButton("Library", { actions.tab(LabRoutes.Library) }, kind = LabBtnKind.Subtle, height = 38.dp)
                        }
                    }
                }
            }

            // Open editorial album-art shelves — pure artwork directly on the canvas!
            if (state.isLoading && state.feed.shelves.isEmpty()) {
                item("shelves_sk") {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        LabSkeleton(Modifier.width(150.dp).height(20.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            repeat(3) { LabSkeleton(Modifier.size(156.dp), RoundedCornerShape(10.dp)) }
                        }
                    }
                }
            } else {
                state.feed.shelves.forEachIndexed { sIdx, shelf ->
                    if (shelf.items.isNotEmpty()) {
                        item("shelf_$sIdx") {
                            Column(Modifier.padding(top = 30.dp)) {
                                LabSectionHeader(shelf.title, Modifier.padding(horizontal = 20.dp))
                                Spacer(Modifier.height(12.dp))
                                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    itemsIndexed(shelf.items, key = { idx, _ -> "sh_${sIdx}_$idx" }) { _, item ->
                                        when (item) {
                                            is BrowseItem.TrackItem -> EditorialShelfItem(item.track.artworkUrl, item.track.id, item.track.title, item.track.artist, false) {
                                                main.playbackController.playTrackSmart(item.track)
                                            }
                                            is BrowseItem.AlbumItem -> EditorialShelfItem(item.album.artworkUrl, item.album.id, item.album.title, item.album.artist, false) {
                                                actions.openAlbum(item.album.id, item.album.title)
                                            }
                                            is BrowseItem.PlaylistItem -> EditorialShelfItem(item.playlist.artworkUrl, item.playlist.id, item.playlist.name, item.playlist.description ?: "Playlist", false) {
                                                actions.openRemotePlaylist(item.playlist.id, item.playlist.name)
                                            }
                                            is BrowseItem.ArtistItem -> EditorialShelfItem(item.artist.artworkUrl, item.artist.id, item.artist.name, "Artist", true) {
                                                actions.openArtist(item.artist.id, item.artist.name)
                                            }
                                            else -> {}
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (settings.aiEnabled) {
                item("ai_link") {
                    Row(
                        Modifier
                            .padding(horizontal = 20.dp)
                            .padding(top = 32.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(p.surface1)
                            .labRowPress { actions.navigate(LabRoutes.Ai) }
                            .padding(horizontal = 16.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(GrooveGlyphs.Spark, contentDescription = null, tint = p.ink, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Groove AI", style = LabType.RowBold, color = p.ink)
                            Text("Ask for a playlist or discover something new", style = LabType.Meta, color = p.inkSub)
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.inkMuted, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CleanShortcut(
    icon: ImageVector,
    label: String,
    meta: String,
    iconTint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = lab
    Row(
        modifier
            .height(52.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(p.surface1)
            .labRowPress(label = label, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, style = LabType.Row.copy(fontSize = 14.sp), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (meta.isNotBlank() && meta != "0" && meta.length <= 5) {
            Text(meta, style = LabType.Time.copy(fontSize = 11.5.sp), color = p.inkMuted)
        }
    }
}

@Composable
private fun EditorialShelfItem(
    artworkUrl: String?,
    seed: String,
    title: String,
    subtitle: String,
    circular: Boolean,
    onClick: () -> Unit,
) {
    val p = lab
    val shape = if (circular) CircleShape else RoundedCornerShape(10.dp)
    Column(
        Modifier.width(156.dp).labPress(scaleTo = 0.965f, label = title, onClick = onClick),
        horizontalAlignment = if (circular) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .shadow(12.dp, shape, ambientColor = Color.Black.copy(0.42f), spotColor = Color.Black.copy(0.42f))
                .clip(shape),
        ) {
            LabArt(artworkUrl, seed, Modifier.fillMaxSize(), shape)
        }
        Spacer(Modifier.height(9.dp))
        Text(title, style = LabType.Row.copy(fontSize = 14.5.sp), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, style = LabType.Meta.copy(fontSize = 12.5.sp), color = p.inkSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
