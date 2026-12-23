package com.groove.music.ui.screens.ai

import androidx.compose.animation.togetherWith
import com.groove.music.ui.shell.tourTarget
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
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
import com.groove.music.ui.composerInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.groove.music.data.remote.ai.GrooveAi
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.Art
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.ClayChip
import com.groove.music.ui.design.ClayIconButton
import com.groove.music.ui.design.FlatIcon
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveLogo
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.PorcelainCover
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Spinner
import com.groove.music.ui.design.WellField
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.shell.ConfirmDialog
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.ScreenHeader

private val STARTERS = listOf("Something chill for studying tonight", "Make me a gym playlist and save it", "Songs like what I played this week", "What does Kesariya mean?")

/** Groove AI chat: knows your plays and playlists, suggests playable songs, designs and saves playlists. */
@Composable
fun ChatScreen(main: MainViewModel, vm: AiChatViewModel = hiltViewModel()) {
    val p = groove
    val actions = LocalActions.current
    val quota by vm.ai.quota.collectAsState()
    val aiOn = rememberAiOn(main)
    var text by rememberSaveable { mutableStateOf("") }
    var clearing by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(vm.notice) { vm.notice?.let { main.showNotice(it); vm.notice = null } }
    LaunchedEffect(vm.messages.size, vm.busy) { if (vm.messages.isNotEmpty()) list.animateScrollToItem(vm.messages.size) }
    // Follow the reply as it's written.
    val streamed = vm.streaming?.shown?.length ?: 0
    LaunchedEffect(streamed / 48, vm.streaming?.cards) { if (vm.streaming != null) list.animateScrollToItem(vm.messages.size) }

    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenHeader("Groove AI", actions::back) {
            if (vm.messages.isNotEmpty()) FlatIcon(GrooveIcons.Trash, "Clear chat", { clearing = true })
        }
        quota?.let { q ->
            MonoLabel(
                if (q.unlimited) "AI credits · unlimited" else "AI credits · ${q.remaining ?: 0} of ${q.limit} left today",
                Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
            )
        }
        if (!aiOn) {
            Text("Groove AI is switched off. Turn it on in Settings → Playback.", style = GrooveType.Body, color = p.inkSecondary, modifier = Modifier.padding(20.dp))
            return@Column
        }
        Box(Modifier.weight(1f)) {
            when {
                vm.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { MusicThinking(captions = listOf("Loading your chat…")) }
                vm.messages.isEmpty() -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    GrooveLogo(size = 84.dp)
                    Spacer(Modifier.height(18.dp))
                    Text("What do you feel like hearing?", style = GrooveType.TitleS, color = p.ink, textAlign = TextAlign.Center)
                    Text(
                        "Describe a mood, ask for a playlist, or ask what a lyric means. Groove AI knows what you've been playing.",
                        style = GrooveType.BodyS,
                        color = p.inkSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    STARTERS.forEach { s -> ClayChip(s, false, { vm.send(s) }, Modifier.padding(vertical = 4.dp), height = 34.dp) }
                }
                else -> LazyColumn(state = list, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(vm.messages, key = { it.id }) { m -> ChatBubble(main, m, finding = m.id in vm.finding) }
                    if (vm.busy) {
                        val s = vm.streaming
                        if (s == null || s.shown.isBlank()) item("thinking") { MusicThinking() }
                        else item("streaming") { StreamingBubble(s) }
                    }
                }
            }
        }
        val last = vm.messages.lastOrNull { it.role == "assistant" }
        if (last != null && !vm.busy && last.followups.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                last.followups.forEach { f -> ClayChip(f, false, { vm.send(f) }, height = 32.dp) }
            }
        }
        Row(Modifier.composerInsets().padding(horizontal = 12.dp, vertical = 8.dp).tourTarget("ai_composer"), verticalAlignment = Alignment.CenterVertically) {
            WellField(
                text, { text = it }, "A mood, a playlist, a lyric…", Modifier.weight(1f),
                leading = GrooveIcons.Sparkle,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { vm.send(text) { text = it }; text = "" }),
            )
            Spacer(Modifier.width(8.dp))
            ClayIconButton(GrooveIcons.Next, "Send", { vm.send(text) { text = it }; text = "" }, size = 48.dp)
        }
    }
    if (clearing) {
        ConfirmDialog(
            "Clear the chat?",
            "This deletes your Groove AI conversation on all your devices. Playlists it saved stay in your library.",
            "Clear chat",
            onConfirm = { vm.clear(); clearing = false },
            onDismiss = { clearing = false },
            destructive = true,
        )
    }
}

@Composable
private fun Typing() {
    val p = groove
    val t = rememberInfiniteTransition(label = "typing")
    val a by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "dot")
    Row(verticalAlignment = Alignment.CenterVertically) {
        GrooveLogo(size = 28.dp)
        Spacer(Modifier.width(10.dp))
        Row(Modifier.clay(Clay.Satin, Radii.Pill).padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(3) { i -> Box(Modifier.size(8.dp).alpha(if (i == 1) 1.3f - a else a).clay(Clay.Bronze, Radii.Circle)) }
        }
    }
}

/*
 * While Groove AI answers: before the first words, a little equaliser with what it's doing; then the
 * reply appears as it's written, with a cursor. Placeholders show only for song cards on the way.
 */
private val ThinkingCaptions = listOf("Listening…", "Digging through the crates…", "Finding the right notes…", "Tuning in…")

@Composable
private fun MusicThinking(captions: List<String> = ThinkingCaptions) {
    val p = groove
    var index by remember { mutableStateOf(0) }
    LaunchedEffect(captions) {
        while (captions.size > 1) {
            kotlinx.coroutines.delay(2_200)
            index = (index + 1) % captions.size
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        GrooveLogo(size = 28.dp)
        Spacer(Modifier.width(10.dp))
        Row(Modifier.clay(Clay.Satin, Radii.Pill).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            EqualizerBars(p.bronze, Modifier.size(width = 26.dp, height = 18.dp))
            Spacer(Modifier.width(10.dp))
            androidx.compose.animation.AnimatedContent(
                captions[index.coerceIn(0, captions.lastIndex)],
                transitionSpec = {
                    (androidx.compose.animation.fadeIn(tween(260)) + androidx.compose.animation.slideInVertically(tween(260)) { it / 2 }) togetherWith
                        (androidx.compose.animation.fadeOut(tween(180)) + androidx.compose.animation.slideOutVertically(tween(180)) { -it / 2 })
                },
                label = "caption",
            ) { c -> Text(c, style = GrooveType.BodyS, color = p.inkSecondary) }
        }
    }
}

/** Five bars bouncing like a level meter. */
@Composable
fun EqualizerBars(color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier, bars: Int = 5) {
    val t = rememberInfiniteTransition(label = "eq")
    val phase by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1_100, easing = androidx.compose.animation.core.LinearEasing)), label = "phase")
    Canvas(modifier) {
        val gap = size.width * 0.12f
        val w = (size.width - gap * (bars - 1)) / bars
        repeat(bars) { i ->
            val a = kotlin.math.abs(kotlin.math.sin((phase * 2f + i * 0.23f) * Math.PI.toFloat()))
            val b = kotlin.math.abs(kotlin.math.sin((phase * 3f + i * 0.41f) * Math.PI.toFloat()))
            val h = size.height * (0.22f + 0.78f * (0.6f * a + 0.4f * b))
            drawRoundRect(
                color,
                topLeft = Offset(i * (w + gap), size.height - h),
                size = Size(w, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2, w / 2),
            )
        }
    }
}

@Composable
private fun StreamingBubble(s: AiChatViewModel.Streaming) {
    val p = groove
    val t = rememberInfiniteTransition(label = "caret")
    val blink by t.animateFloat(1f, 0f, infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "blink")
    Row(verticalAlignment = Alignment.Top) {
        GrooveLogo(Modifier.padding(top = 2.dp), size = 28.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            val caret = p.bronze.copy(alpha = blink)
            Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    append(s.shown.trimStart())
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = caret))
                    append(" ▍")
                    pop()
                },
                style = GrooveType.Body,
                color = p.ink,
                modifier = Modifier.clay(Clay.Satin, Radii.Card).padding(horizontal = 14.dp, vertical = 10.dp),
            )
            if (s.cards != null) {
                Spacer(Modifier.height(8.dp))
                SongCardsSkeleton(if (s.cards == "playlist") 3 else 4, playlist = s.cards == "playlist")
            }
        }
    }
}

/** Song cards on their way: the same rows as the real ones, waiting. */
@Composable
private fun SongCardsSkeleton(count: Int, playlist: Boolean = false) {
    com.groove.music.ui.design.SkeletonGroup(Modifier.fillMaxWidth(), delayMs = 0) {
        Column {
            if (playlist) {
                Row(Modifier.fillMaxWidth().padding(bottom = 5.dp).clay(Clay.Satin, Radii.Card).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    com.groove.music.ui.design.Bone(Modifier.size(56.dp), Radii.Thumb)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        com.groove.music.ui.design.Bone(Modifier.fillMaxWidth(0.55f).height(13.dp), Radii.Pill)
                        com.groove.music.ui.design.Bone(Modifier.fillMaxWidth(0.85f).height(10.dp), Radii.Pill)
                        com.groove.music.ui.design.Bone(Modifier.fillMaxWidth(0.3f).height(9.dp), Radii.Pill)
                    }
                }
            }
            repeat(count) { i ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clay(Clay.Satin, Radii.Tile).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    com.groove.music.ui.design.Bone(Modifier.size(44.dp), Radii.Thumb)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        com.groove.music.ui.design.Bone(Modifier.fillMaxWidth(listOf(0.62f, 0.48f, 0.7f, 0.55f)[i % 4]).height(12.dp), Radii.Pill)
                        com.groove.music.ui.design.Bone(Modifier.fillMaxWidth(listOf(0.4f, 0.55f, 0.35f, 0.45f)[i % 4]).height(10.dp), Radii.Pill)
                    }
                    Spacer(Modifier.width(8.dp))
                    com.groove.music.ui.design.Bone(Modifier.size(28.dp), Radii.Circle)
                    Spacer(Modifier.width(8.dp))
                    com.groove.music.ui.design.Bone(Modifier.size(28.dp), Radii.Circle)
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(main: MainViewModel, m: GrooveAi.ChatMessage, finding: Boolean = false) {
    val p = groove
    val actions = LocalActions.current
    if (m.role == "user") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text(
                m.text,
                style = GrooveType.Body,
                color = p.onMocha,
                modifier = Modifier.widthIn(max = 300.dp).clay(Clay.Mocha, Radii.Card).padding(horizontal = 14.dp, vertical = 10.dp).alpha(if (m.id.startsWith("local_")) 0.7f else 1f),
            )
        }
        return
    }
    val tracks = m.tracks.map { it.toTrack() }
    Row(verticalAlignment = Alignment.Top) {
        GrooveLogo(Modifier.padding(top = 2.dp), size = 28.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(m.text, style = GrooveType.Body, color = p.ink, modifier = Modifier.clay(Clay.Satin, Radii.Card).padding(horizontal = 14.dp, vertical = 10.dp))
            m.playlist?.let { pl ->
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PorcelainCover(pl.cover, Modifier.size(56.dp).clip(Radii.Thumb))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(pl.name, style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(pl.description, style = GrooveType.Meta, color = p.inkSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        MonoLabel("${pl.songs.size} songs" + if (pl.savedPlaylistId != null) " · saved" else "")
                    }
                    if (tracks.isNotEmpty()) FlatIcon(GrooveIcons.Play, "Play playlist", { actions.playAll(tracks) })
                    pl.savedPlaylistId?.let { id -> FlatIcon(GrooveIcons.ChevronRight, "Open playlist", { actions.openPlaylist(id) }) }
                }
            }
            if (tracks.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                tracks.take(if (m.playlist != null) 6 else 8).forEachIndexed { i, t ->
                    val why = m.songs.firstOrNull { s -> s.title.contains(t.title.take(8), true) || t.title.contains(s.title, true) }?.why
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 3.dp).clay(Clay.Satin, Radii.Tile).clayClick(strength = 0.2f) { actions.playAll(tracks, i) }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Art(t.artworkUrl, t.title, Modifier.size(44.dp), Radii.Thumb)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.title, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(why?.takeIf { it.isNotBlank() } ?: t.artist, style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FlatIcon(GrooveIcons.Add, "Add ${t.title} to queue", { main.playbackController.addToQueue(t); main.showNotice("Added ${t.title} to the queue") }, iconSize = 18.dp, box = 36.dp)
                        FlatIcon(GrooveIcons.Play, "Play ${t.title}", { actions.playAll(tracks, i) }, iconSize = 18.dp, box = 36.dp)
                    }
                }
            } else if (finding && (m.songs.isNotEmpty() || m.playlist != null)) {
                Spacer(Modifier.height(8.dp))
                SongCardsSkeleton(m.songs.size.coerceIn(2, 4).takeIf { m.songs.isNotEmpty() } ?: 3)
            }
        }
    }
}

/** The AI credits ring beside the account circle; tap to open the AI chat. */
@Composable
fun AiCreditsRing(main: MainViewModel, modifier: Modifier = Modifier) {
    val p = groove
    val actions = LocalActions.current
    val quota by main.ai.quota.collectAsState()
    if (!rememberAiOn(main)) return
    val q = quota ?: return
    val frac = if (q.unlimited) 1f else ((q.remaining ?: 0).toFloat() / q.limit.coerceAtLeast(1)).coerceIn(0f, 1f)
    val low = !q.unlimited && frac < 0.15f
    val label = if (q.unlimited) "AI credits: unlimited. Open AI chat" else "AI credits: ${q.remaining} of ${q.limit} left today. Open AI chat"
    Box(modifier.size(40.dp).clayClick(strength = 0.4f, label = label) { actions.openChat() }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(34.dp)) {
            val w = 3.dp.toPx()
            val inset = Offset(w / 2, w / 2)
            val sz = Size(size.width - w, size.height - w)
            drawArc(p.ink.copy(alpha = 0.14f), 0f, 360f, false, inset, sz, style = Stroke(w))
            drawArc(if (low) p.alert else p.bronze, -90f, 360f * frac, false, inset, sz, style = Stroke(w, cap = StrokeCap.Round))
        }
        Icon(GrooveIcons.Sparkle, contentDescription = null, tint = if (low) p.alert else p.bronzeInk, modifier = Modifier.size(15.dp))
    }
}
