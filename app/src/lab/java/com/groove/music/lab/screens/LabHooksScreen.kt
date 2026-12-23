package com.groove.music.lab.screens

import android.view.TextureView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.ThumbDownOffAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.groove.music.lab.LabSendPayload
import com.groove.music.lab.LocalLabActions
import com.groove.music.lab.LocalLabBottomInset
import com.groove.music.lab.design.GrooveGlyphs
import com.groove.music.lab.design.LabArt
import com.groove.music.lab.design.LabBtnKind
import com.groove.music.lab.design.LabButton
import com.groove.music.lab.design.LabChip
import com.groove.music.lab.design.LabEmptyState
import com.groove.music.lab.design.LabRadii
import com.groove.music.lab.design.LabType
import com.groove.music.lab.design.lab
import com.groove.music.lab.design.labPress
import com.groove.music.social.GrooveSocial
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.screens.hooks.HooksViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun LabHooksScreen(main: MainViewModel, vm: HooksViewModel = hiltViewModel()) {
    val p = lab
    val actions = LocalLabActions.current
    val scope = rememberCoroutineScope()
    val bottom = LocalLabBottomInset.current
    val items by vm.items.collectAsState()
    val loading by vm.loading.collectAsState()
    val ready by vm.ready.collectAsState()
    val needsArtists by vm.needsArtists.collectAsState()
    val snip by vm.snippet.state.collectAsState()
    val framed by vm.snippet.framed.collectAsState()
    val likedList by main.likedTracks.collectAsState()
    val liked = remember(likedList) { likedList.map { it.id }.toSet() }

    if (needsArtists) {
        var picked by remember { mutableStateOf(setOf<String>()) }
        Column(
            Modifier.fillMaxSize().background(p.canvas).statusBarsPadding().padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("Pick a few artists\nyou love", style = LabType.Display, color = p.ink)
            Spacer(Modifier.height(8.dp))
            Text("Hooks learns fast and preloads songs so every swipe feels instant.", style = LabType.Body, color = p.inkSub)
            Spacer(Modifier.height(22.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                vm.popularArtists.forEach { name ->
                    LabChip(name, name in picked, { picked = if (name in picked) picked - name else picked + name })
                }
            }
            Spacer(Modifier.height(28.dp))
            LabButton("Start watching", { vm.chooseArtists(picked.toList()) }, Modifier.fillMaxWidth(), kind = LabBtnKind.Chalk, enabled = picked.size >= 2)
        }
        return
    }

    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            if (loading || !ready) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(strokeWidth = 2.dp, color = p.accent, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.height(14.dp))
                    Text("Finding the best parts of songs…", style = LabType.Meta, color = Color.White.copy(0.75f))
                }
            } else {
                LabEmptyState(Icons.Rounded.Refresh, "No hooks right now", "Check your connection and try again.", action = "Retry", onAction = { vm.loadMore() })
            }
        }
        return
    }

    val initial = remember(items.isNotEmpty()) { vm.initialPage.value.coerceIn(0, (items.size - 1).coerceAtLeast(0)) }
    val pager = rememberPagerState(initialPage = initial) { items.size }
    var finished by remember { mutableStateOf(setOf<String>()) }
    var lastPage by remember { mutableStateOf(-1) }

    LaunchedEffect(pager.settledPage) {
        val page = pager.settledPage
        vm.setCurrentPage(page)
        val prev = items.getOrNull(lastPage)
        if (prev?.hook != null && lastPage != page) {
            val k = vm.keyOf(prev.track, lastPage)
            if (k !in finished) {
                val st = vm.snippet.state.value
                val heard = if (st.key == k) (st.positionMs - prev.hook.startMs).toFloat() / (prev.hook.endMs - prev.hook.startMs).coerceAtLeast(1) else 0f
                vm.signal(prev.track, if (heard < 0.25f) "skip" else "watched")
            }
        }
        lastPage = page
        vm.warm(page)
        val item = vm.ensure(page) ?: return@LaunchedEffect
        val hook = item.hook ?: return@LaunchedEffect
        val play = item.play ?: return@LaunchedEffect
        val k = vm.keyOf(item.track, page)
        vm.snippet.play(k, play, hook.startMs, hook.endMs, videoHeight = if (item.video) HooksViewModel.VIDEO_HEIGHT else null) {
            finished = finished + k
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
        val k = vm.keyOf(item.track, page)
        val mine = snip.key == k
        val progress = if (mine && item.hook != null) ((snip.positionMs - item.hook.startMs).toFloat() / (item.hook.endMs - item.hook.startMs).coerceAtLeast(1)).coerceIn(0f, 1f) else 0f
        val isLiked = item.track.id in liked
        val burst = remember { Animatable(0f) }

        Box(
            Modifier.fillMaxSize().pointerInput(k) {
                detectTapGestures(
                    onTap = { if (mine && snip.playing) vm.snippet.pause() else vm.snippet.resume() },
                    onDoubleTap = {
                        scope.launch { burst.snapTo(1f); burst.animateTo(0f, tween(700)) }
                        if (!isLiked) {
                            main.toggleLike(item.track)
                            vm.signal(item.track, "keep")
                            vm.boost(item.track, page)
                        }
                    },
                )
            },
        ) {
            val showingVideo = item.video && k in framed
            val artAlpha by animateFloatAsState(if (showingVideo) 0f else 1f, tween(220), label = "hookArt")

            // Media stage
            Box(Modifier.fillMaxSize().padding(bottom = 110.dp), contentAlignment = Alignment.Center) {
                LabArt(item.track.artworkUrl, item.track.id, Modifier.fillMaxWidth(0.84f).aspectRatio(1f).graphicsLayer { alpha = artAlpha }, LabRadii.Panel)
                if (item.video) {
                    key(k) {
                        AndroidView(
                            factory = { ctx -> TextureView(ctx).also { tv -> vm.snippet.bindVideo(k, tv) } },
                            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).graphicsLayer { alpha = if (showingVideo) 1f else 0f },
                        )
                    }
                }
            }

            // Vignette scrim
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Black.copy(0.45f), Color.Transparent, Color.Transparent, Color.Black.copy(0.88f))),
                ),
            )

            // Double-tap heart burst
            if (burst.value > 0.01f) {
                Icon(
                    Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = p.accent.copy(alpha = burst.value),
                    modifier = Modifier.align(Alignment.Center).size(96.dp).graphicsLayer {
                        val s = 0.7f + (1f - burst.value) * 0.5f
                        scaleX = s
                        scaleY = s
                    },
                )
            }

            // Top floating pill
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
                    .clip(LabRadii.Pill)
                    .background(Color.Black.copy(0.52f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(item.reason, style = LabType.Meta.copy(fontSize = 12.sp), color = Color.White.copy(0.92f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            // Loading / Error Retry overlay (never auto-skips on error!)
            if (mine && snip.error != null) {
                Column(
                    Modifier
                        .align(Alignment.Center)
                        .clip(LabRadii.Card)
                        .background(Color.Black.copy(0.76f))
                        .labPress { vm.snippet.retry() }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.height(6.dp))
                    Text("Couldn't load this part · Tap to retry", style = LabType.Label, color = Color.White)
                }
            } else if (mine && snip.loading) {
                CircularProgressIndicator(strokeWidth = 2.dp, color = Color.White.copy(0.85f), modifier = Modifier.align(Alignment.Center).size(30.dp))
            }

            // Right rail actions
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = bottom + 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                HookAction(if (isLiked) GrooveGlyphs.HeartActive else GrooveGlyphs.HeartIdle, if (isLiked) "Saved" else "Like", if (isLiked) p.coral else Color.White) {
                    main.toggleLike(item.track)
                    if (!isLiked) { vm.signal(item.track, "keep"); vm.boost(item.track, page) }
                }
                HookAction(GrooveGlyphs.Dislike, "Skip", Color.White) {
                    vm.signal(item.track, "dislike")
                    scope.launch { if (page + 1 < items.size) pager.animateScrollToPage(page + 1) }
                }
                HookAction(GrooveGlyphs.Send, "Send", Color.White) {
                    vm.signal(item.track, "send")
                    val hook = item.hook
                    if (hook != null) {
                        actions.openSend(LabSendPayload.Clip(item.track, GrooveSocial.Clip(hook.startMs, hook.endMs), "A hook from"))
                    } else {
                        actions.openSend(LabSendPayload.Song(item.track))
                    }
                }
                HookAction(GrooveGlyphs.Replay, "Replay", Color.White) {
                    vm.signal(item.track, "replay")
                    vm.snippet.replay()
                }
                HookAction(GrooveGlyphs.Play, "Full", p.coral) {
                    vm.snippet.stop()
                    main.playbackController.playTrackSmart(item.track)
                    actions.openPlayer()
                }
            }

            // Bottom song info + thin precision progress bar
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 20.dp, end = 86.dp, bottom = bottom + 10.dp)) {
                Text(item.track.title, style = LabType.TitleS, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(item.track.artist, style = LabType.Body, color = Color.White.copy(0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(2.5.dp).clip(LabRadii.Pill).background(Color.White.copy(0.24f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(Color.White))
                }
            }
        }
    }
}

@Composable
private fun HookAction(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(0.48f))
                .labPress(scaleTo = 0.9f, haptic = true, label = label, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.height(3.dp))
        Text(label, style = LabType.Micro.copy(fontSize = 9.5.sp), color = Color.White.copy(0.85f))
    }
}
