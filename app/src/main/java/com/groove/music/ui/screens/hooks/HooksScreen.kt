package com.groove.music.ui.screens.hooks

import android.view.TextureView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import com.groove.music.social.GrooveSocial
import com.groove.music.ui.LocalBottomInset
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.Art
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.ClayChip
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Spinner
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.screens.social.SendItem
import com.groove.music.ui.shell.LocalActions
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Hooks: the best part of song after song, as music videos. Swipe up for the next one; what you
 * like, dislike, replay, send or skip shapes what comes next.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HooksScreen(main: MainViewModel, vm: HooksViewModel = hiltViewModel()) {
    val p = groove
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val items by vm.items.collectAsState()
    val loading by vm.loading.collectAsState()
    val ready by vm.ready.collectAsState()
    val needsArtists by vm.needsArtists.collectAsState()
    val snip by vm.snippet.state.collectAsState()
    val framed by vm.snippet.framed.collectAsState()
    val likedList by main.likedTracks.collectAsState()
    val liked = remember(likedList) { likedList.map { t -> t.id }.toSet() }
    val bottom = LocalBottomInset.current

    if (needsArtists) {
        PickArtists(vm)
        return
    }
    if (items.isEmpty()) {
        if (loading || !ready) {
            com.groove.music.ui.design.SkeletonHook(bottom = bottom, label = "Finding the best parts of songs for you…")
            return
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("No hooks right now", style = GrooveType.Section, color = p.ink)
                ClayButton("Try again", { vm.loadMore() }, Modifier.padding(top = 12.dp), size = ButtonSize.Medium)
            }
        }
        return
    }

    val initialPage = remember(items.isNotEmpty()) { vm.initialPage.value.coerceIn(0, (items.size - 1).coerceAtLeast(0)) }
    val pager = rememberPagerState(initialPage = initialPage) { items.size }
    var finished by remember { mutableStateOf(setOf<String>()) }
    var lastPage by remember { mutableStateOf(-1) }

    // Play the hook on screen; record what happened to the one you left; warm the next ones.
    LaunchedEffect(pager.settledPage) {
        val page = pager.settledPage
        vm.setCurrentPage(page)
        val prev = items.getOrNull(lastPage)
        if (prev?.hook != null && lastPage != page) {
            val key = "hook:${prev.track.id}:$lastPage"
            if (key !in finished) {
                val st = vm.snippet.state.value
                val heard = if (st.key == key) (st.positionMs - prev.hook.startMs).toFloat() / (prev.hook.endMs - prev.hook.startMs).coerceAtLeast(1) else 0f
                vm.signal(prev.track, if (heard < 0.25f) "skip" else "watched")
            }
        }
        lastPage = page
        // Get the ones after this ready while this one starts.
        vm.warm(page)
        val item = vm.ensure(page) ?: return@LaunchedEffect
        val hook = item.hook ?: return@LaunchedEffect
        val play = item.play ?: return@LaunchedEffect
        val key = vm.keyOf(item.track, page)
        vm.snippet.play(key, play, hook.startMs, hook.endMs, videoHeight = if (item.video) HooksViewModel.VIDEO_HEIGHT else null) {
            finished = finished + key
            vm.signal(item.track, "full")
            scope.launch {
                delay(700)
                if (pager.settledPage == page && page + 1 < items.size) pager.animateScrollToPage(page + 1)
            }
        }
    }
    DisposableEffect(Unit) { onDispose { vm.snippet.stop(); vm.flush() } }

    VerticalPager(pager, Modifier.fillMaxSize().background(Color.Black), beyondViewportPageCount = 1) { page ->
        val item = items[page]
        val current = page == pager.settledPage
        val key = vm.keyOf(item.track, page)
        val mine = snip.key == key
        val progress = if (mine && item.hook != null) ((snip.positionMs - item.hook.startMs).toFloat() / (item.hook.endMs - item.hook.startMs).coerceAtLeast(1)).coerceIn(0f, 1f) else 0f
        val isLiked = item.track.id in liked
        val burst = remember { Animatable(0f) }
        Box(
            Modifier.fillMaxSize().pointerInput(key) {
                detectTapGestures(
                    onTap = { if (mine && snip.playing) vm.snippet.pause() else vm.snippet.resume() },
                    onDoubleTap = {
                        scope.launch { burst.snapTo(1f); burst.animateTo(0f, tween(900)) }
                        if (!isLiked) {
                            main.toggleLike(item.track)
                            vm.signal(item.track, "keep")
                            vm.boost(item.track, page)
                        }
                    },
                )
            },
        ) {
            // The picture: the music video while this hook plays, else the artwork.
            // The next hook's player draws its first frame here before you swipe, so it's already showing.
            val showing = item.video && key in framed
            val artAlpha by androidx.compose.animation.core.animateFloatAsState(if (showing) 0f else 1f, tween(260), label = "art")
            Box(Modifier.fillMaxSize().padding(bottom = 120.dp), contentAlignment = Alignment.Center) {
                Art(item.track.artworkUrl, item.track.id, Modifier.fillMaxWidth(0.82f).aspectRatio(1f).graphicsLayer { alpha = artAlpha }, Radii.Card)
                if (item.video) {
                    androidx.compose.runtime.key(key) {
                        AndroidView(
                            factory = { ctx -> TextureView(ctx).also { tv -> vm.snippet.bindVideo(key, tv) } },
                            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).graphicsLayer { alpha = 1f - artAlpha },
                            onRelease = { tv -> vm.snippet.unbindVideo(key, tv) },
                        )
                    }
                }
            }
            if (current && ((mine && snip.loading && !showing && snip.error == null) || item.hook == null)) {
                Row(Modifier.statusBarsPadding().padding(16.dp).clay(Clay.Bar, Radii.Pill).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spinner(p.ink, 14.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(if (item.hook == null) "Finding the best part" else "Loading", style = GrooveType.ButtonS, color = p.ink)
                }
            }
            if (current && mine && snip.error != null) {
                Row(
                    Modifier.statusBarsPadding().padding(16.dp).clay(Clay.Bar, Radii.Pill).clayClick { vm.snippet.retry() }.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(GrooveIcons.Repeat, contentDescription = null, tint = p.ink, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("${snip.error} · Tap to retry", style = GrooveType.ButtonS, color = p.ink)
                }
            }
            if (burst.value > 0.01f) {
                Icon(GrooveIcons.Heart, contentDescription = null, tint = Color(0xFFFF3B4A), modifier = Modifier.align(Alignment.Center).size(120.dp).graphicsLayer { alpha = burst.value; scaleX = 0.6f + 0.6f * (1 - burst.value); scaleY = scaleX })
            }
            // Title over the picture, like a reel.
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                    .padding(start = 18.dp, end = 86.dp, top = 40.dp, bottom = bottom + 18.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.reason, style = GrooveType.Small, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).clip(Radii.Pill).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 9.dp, vertical = 3.dp))
                    when (item.hook?.source) {
                        "heatmap" -> "Most replayed part"
                        "chorus" -> "The chorus"
                        else -> null
                    }?.let { s -> Text(s, style = GrooveType.Small, color = Color.White, modifier = Modifier.clip(Radii.Pill).background(Color.White.copy(alpha = 0.12f)).padding(horizontal = 9.dp, vertical = 3.dp)) }
                }
                Text(item.track.title, style = GrooveType.TitleM, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                Text(item.track.artist, style = GrooveType.Body, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.2f))) {
                    Box(Modifier.fillMaxWidth(progress).height(3.dp).background(p.bronze))
                }
            }
            // Side buttons.
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = bottom + 70.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SideButton(GrooveIcons.Heart, if (isLiked) "Liked" else "Like", isLiked) {
                    scope.launch { burst.snapTo(1f); burst.animateTo(0f, tween(900)) }
                    if (!isLiked) {
                        main.toggleLike(item.track)
                        vm.signal(item.track, "keep")
                        vm.boost(item.track, page)
                    }
                }
                SideButton(GrooveIcons.ThumbDown, "Dislike", false) {
                    main.toggleDislike(item.track)
                    vm.signal(item.track, "dislike")
                    finished = finished + key
                    scope.launch { if (page + 1 < items.size) pager.animateScrollToPage(page + 1) }
                }
                SideButton(GrooveIcons.Share, "Send", false) {
                    val h = item.hook ?: return@SideButton
                    vm.signal(item.track, "send")
                    vm.boost(item.track, page)
                    actions.sendToFriend(SendItem.Clip(item.play ?: item.track, GrooveSocial.Clip(h.startMs, h.endMs, emptyList()), "The hook of"))
                }
                SideButton(GrooveIcons.Repeat, "Replay", false) {
                    vm.signal(item.track, "replay")
                    vm.boost(item.track, page)
                    finished = finished - key
                    vm.snippet.replay()
                }
                SideButton(GrooveIcons.Play, "Full song", false) {
                    vm.signal(item.track, "keep")
                    vm.snippet.stop()
                    actions.play(item.track, listOf(item.track))
                }
                SideButton(GrooveIcons.Add, "Playlist", false) { actions.addToPlaylist(item.track) }
            }
        }
    }
}

@Composable
private fun SideButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clayClick(strength = 0.4f, onClick = onClick)) {
        Box(Modifier.size(48.dp).clip(Radii.Circle).background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = if (active) Color(0xFFFF3B4A) else Color.White, modifier = Modifier.size(24.dp))
        }
        Text(label, style = GrooveType.Small.copy(fontSize = 11.sp), color = Color.White, modifier = Modifier.padding(top = 3.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickArtists(vm: HooksViewModel) {
    val p = groove
    var picked by remember { mutableStateOf(listOf<String>()) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp)) {
        MonoLabel("HOOKS")
        Text("Pick three artists you love", style = GrooveType.Title, color = p.ink, modifier = Modifier.padding(top = 4.dp))
        Text("Hooks plays the best part of song after song. It starts here, then learns from what you like and skip.", style = GrooveType.BodyS, color = p.inkSecondary, modifier = Modifier.padding(top = 6.dp))
        FlowRow(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            vm.popularArtists.forEach { n ->
                ClayChip(n, n in picked, { picked = if (n in picked) picked - n else picked + n })
            }
        }
        Spacer(Modifier.height(22.dp))
        ClayButton(if (picked.size < 3) "Pick ${3 - picked.size} more" else "Start Hooks", { vm.chooseArtists(picked) }, enabled = picked.size >= 3)
    }
}
