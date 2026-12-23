package com.groove.music.ui.screens.together

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.domain.model.JamRoomState
import com.groove.music.ui.LocalBottomInset
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.Art
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.ClayProgress
import com.groove.music.ui.design.CountUpText
import com.groove.music.ui.design.EmptyState
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.LetterAvatar
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.MorphPlayPause
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Segmented
import com.groove.music.ui.design.Tag
import com.groove.music.ui.design.TagTone
import com.groove.music.ui.design.WellField
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.riseIn
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.ScreenHeader
import com.groove.music.ui.shell.TrackRow
import com.groove.music.ui.shell.formatDuration
import kotlinx.coroutines.delay
import kotlin.random.Random

@Composable
fun TogetherScreen(main: MainViewModel, startOnBlend: Boolean) {
    val actions = LocalActions.current
    var tab by rememberSaveable { mutableIntStateOf(if (startOnBlend) 1 else 0) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Together", actions::back)
        Segmented(listOf("Jam room", "Blend"), tab, { tab = it }, Modifier.padding(horizontal = 20.dp).fillMaxWidth(), height = 44.dp)
        AnimatedContent(tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "together_tab", modifier = Modifier.weight(1f)) { t ->
            if (t == 0) JamTab(main) else BlendTab(main)
        }
    }
}

// --------------------------------------------------------------------------------------------- Jam

@Composable
private fun JamTab(main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val context = LocalContext.current
    val room by main.jamRoom.collectAsStateWithLifecycle()
    val player by main.playerState.collectAsStateWithLifecycle()
    val bottom = LocalBottomInset.current
    var code by rememberSaveable { mutableStateOf("") }
    val floating = remember { mutableStateListOf<Pair<Long, String>>() }
    val r = room
    // Reactions from others float up too.
    LaunchedEffect(r?.latestPulseEmoji, r?.latestPulseFrom) {
        r?.latestPulseEmoji?.let { floating += System.nanoTime() to it }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = bottom + 24.dp)) {
            if (r == null) {
                item("intro") {
                    Column(Modifier.fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(20.dp)) {
                        Text("Listen together, in sync", style = GrooveType.TitleS, color = p.ink)
                        Spacer(Modifier.height(6.dp))
                        Text("Start a room and share the code. Everyone hears the same song at the same moment, and anyone can add to the queue.", style = GrooveType.BodyS, color = p.inkSecondary)
                        Spacer(Modifier.height(16.dp))
                        ClayButton("Create a room", main::createJamRoom, Modifier.fillMaxWidth(), icon = GrooveIcons.Users)
                    }
                }
            } else {
                item("room") { RoomCard(r, onCopy = {
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Groove room", r.roomCode))
                    actions.toast("Room code copied")
                }, onLeave = main::leaveJamRoom) }
                item("now") {
                    val t = r.queue.getOrNull(r.currentIndex) ?: player.currentTrack
                    if (t != null) {
                        Column(Modifier.padding(top = 14.dp).fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Art(t.artworkUrl, t.title, Modifier.size(56.dp), Radii.Thumb)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(t.title, style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${t.artist} · in sync", style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1)
                                }
                                MorphPlayPause(player.isPlaying, actions::togglePlay, size = 48.dp, kind = Clay.Cream)
                            }
                            Spacer(Modifier.height(12.dp))
                            ClayProgress(if (player.durationMs > 0) player.positionMs / player.durationMs.toFloat() else 0f, height = 6.dp)
                            Row(Modifier.padding(top = 6.dp)) {
                                MonoLabel(formatDuration(player.positionMs), Modifier.weight(1f))
                                MonoLabel(formatDuration(player.durationMs))
                            }
                        }
                    }
                }
                item("add") {
                    Column(Modifier.padding(top = 14.dp)) {
                        ClayButton("Add what I'm playing", { player.currentTrack?.let { main.addTrackToJamRoom(it); actions.toast("Added to the room") } }, Modifier.fillMaxWidth(), icon = GrooveIcons.Add, enabled = player.currentTrack != null)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf("🔥" to "fire", "💜" to "purple heart", "⚡" to "lightning", "🎧" to "headphones").forEach { (e, name) ->
                                Box(
                                    Modifier.weight(1f).height(48.dp).clayClick(strength = 0.8f, label = "React with $name") {
                                        main.sendJamPulse(e); floating += System.nanoTime() to e
                                    }.clay(Clay.Cream, Radii.Pill),
                                    contentAlignment = Alignment.Center,
                                ) { Text(e, fontSize = 22.sp) }
                            }
                        }
                    }
                }
                item("quiz") { com.groove.music.ui.screens.ai.JamQuizCard(main, r, Modifier.padding(top = 14.dp)) }
                if (r.queue.isNotEmpty()) {
                    item("q_h") { Text("Room queue", style = GrooveType.Section, color = p.ink, modifier = Modifier.padding(top = 22.dp, bottom = 6.dp)) }
                    itemsIndexed(r.queue.drop(r.currentIndex + 1), key = { i, t -> "jq_${t.id}_$i" }) { i, t ->
                        TrackRow(t, r.queue, Modifier.riseIn(i, "jq_${t.id}"), currentId = player.currentTrack?.id, isPlaying = player.isPlaying)
                    }
                }
            }
            item("join") {
                Column(Modifier.padding(top = 24.dp)) {
                    Text(if (r == null) "Join a room" else "Join another room", style = GrooveType.Section, color = p.ink)
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        WellField(
                            code, { code = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(6) }, "6-character code", Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { if (code.length == 6) main.joinJamRoom(code) }),
                            textStyle = GrooveType.Mono.copy(fontSize = 16.sp, letterSpacing = 3.sp),
                        )
                        Spacer(Modifier.width(10.dp))
                        ClayButton("Join", { main.joinJamRoom(code) }, kind = Clay.Cream, enabled = code.length == 6)
                    }
                    if (r != null) {
                        Spacer(Modifier.height(8.dp))
                        Text("Create a new room", style = GrooveType.Label, color = p.bronzeInk, modifier = Modifier.clayClick(strength = 0.4f) { main.leaveJamRoom(); main.createJamRoom() }.padding(vertical = 8.dp))
                    }
                }
            }
        }
        // Floating reactions.
        floating.forEach { (id, emoji) ->
            FloatingEmoji(id, emoji, Modifier.align(Alignment.BottomCenter)) { floating.removeAll { it.first == id } }
        }
    }
}

@Composable
private fun RoomCard(r: JamRoomState, onCopy: () -> Unit, onLeave: () -> Unit) {
    val p = groove
    Column(Modifier.fillMaxWidth().clay(Clay.Mocha, Radii.Card).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tag("Live", tone = TagTone.Live)
            Spacer(Modifier.weight(1f))
            Text("Leave", style = GrooveType.Label, color = p.onMocha, modifier = Modifier.clayClick(strength = 0.4f, onClick = onLeave).padding(8.dp))
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${r.hostName}'s room · room code", style = GrooveType.Meta, color = p.onMocha.copy(alpha = 0.75f))
                Text(r.roomCode, style = GrooveType.Numeric.copy(fontSize = 32.sp, letterSpacing = 4.sp), color = p.onMocha)
            }
            Box(Modifier.size(44.dp).clayClick(label = "Copy room code", onClick = onCopy).clay(Clay.Cream, Radii.Circle), contentAlignment = Alignment.Center) {
                Icon(GrooveIcons.Copy, contentDescription = null, tint = p.ink, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.height(32.dp).width((22 * r.participants.take(4).size + 12).dp)) {
                r.participants.take(4).forEachIndexed { i, who ->
                    LetterAvatar(who.name, Modifier.offset(x = (i * 22).dp), size = 32.dp, kind = if (i % 2 == 0) Clay.Bronze else Clay.Cream)
                }
            }
            Spacer(Modifier.width(10.dp))
            val names = r.participants.map { it.name }
            Text(
                when {
                    names.isEmpty() -> "Just you so far"
                    names.size <= 3 -> names.joinToString(", ")
                    else -> names.take(2).joinToString(", ") + " +${names.size - 2}"
                },
                style = GrooveType.BodyS,
                color = p.onMocha,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun FloatingEmoji(id: Long, emoji: String, modifier: Modifier, onDone: () -> Unit) {
    val rise = remember(id) { Animatable(0f) }
    val drift = remember(id) { Random.nextFloat() * 2f - 1f }
    val spin = remember(id) { Random.nextFloat() * 40f - 20f }
    LaunchedEffect(id) {
        rise.animateTo(1f, tween(1800, easing = LinearEasing))
        onDone()
    }
    val t = rise.value
    Text(
        emoji,
        fontSize = 34.sp,
        modifier = modifier.padding(bottom = 120.dp).graphicsLayer {
            translationY = -t * 520.dp.toPx()
            translationX = drift * 90.dp.toPx() * t + kotlin.math.sin(t * 9f) * 14.dp.toPx()
            val s = if (t < 0.15f) t / 0.15f * 1.3f else 1.3f - (t - 0.15f) * 0.5f
            scaleX = s; scaleY = s
            rotationZ = spin * t
            alpha = if (t > 0.7f) (1f - t) / 0.3f else 1f
        },
    )
}

// ------------------------------------------------------------------------------------------- Blend

@Composable
private fun BlendTab(main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val result by main.sonicBlendResult.collectAsStateWithLifecycle()
    val blending by main.isBlending.collectAsStateWithLifecycle()
    val cloud by main.cloudAccount.collectAsStateWithLifecycle()
    val bottom = LocalBottomInset.current
    var friend by rememberSaveable { mutableStateOf("") }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = bottom + 24.dp)) {
        item("input") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WellField(
                    friend, { friend = it }, "Friend's email or @name", Modifier.weight(1f),
                    leading = GrooveIcons.User,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { if (friend.isNotBlank()) main.generateSonicBlend(friend.trim().removePrefix("@")) }),
                )
                Spacer(Modifier.width(10.dp))
                ClayButton("Blend", { main.generateSonicBlend(friend.trim().removePrefix("@")) }, enabled = friend.isNotBlank() && !blending, loading = blending)
            }
        }
        val res = result
        if (res == null) {
            item("empty") {
                EmptyState(GrooveIcons.Sparkle, "Mix your taste with a friend's", "Enter a friend's email or username and Groove builds a shared playlist from what you both love.", Modifier.padding(top = 24.dp))
            }
        } else {
            item("match") {
                Column(Modifier.padding(top = 18.dp).fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    // The two avatars slide in from the edges and overlap.
                    val meet = remember(res.savedPlaylistId) { Animatable(0f) }
                    LaunchedEffect(res.savedPlaylistId) { delay(120); meet.animateTo(1f, spring(0.55f, 140f)) }
                    Box(Modifier.fillMaxWidth().height(72.dp), contentAlignment = Alignment.Center) {
                        LetterAvatar(cloud.username ?: "You", Modifier.graphicsLayer { translationX = -(14f + (1f - meet.value) * 90f) * density }, size = 64.dp, kind = Clay.Bronze)
                        LetterAvatar(res.friendUsername, Modifier.graphicsLayer { translationX = (14f + (1f - meet.value) * 90f) * density }, size = 64.dp, kind = Clay.Mocha)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        CountUpText(res.matchPercent.toLong(), GrooveType.Display.copy(fontSize = 48.sp, lineHeight = 50.sp), p.ink)
                        Text("%", style = GrooveType.Title, color = p.ink, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    Text("taste match", style = GrooveType.Meta, color = p.inkSecondary)
                    if (res.sharedArtists.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("You and ${res.friendUsername} both play ${res.sharedArtists.take(2).joinToString(" and ")}.", style = GrooveType.BodyS, color = p.inkSecondary)
                    }
                }
            }
            if (res.sharedArtists.isNotEmpty()) {
                item("artists") {
                    Column(Modifier.padding(top = 20.dp)) {
                        Text("${res.sharedArtists.size} artists in common", style = GrooveType.Section, color = p.ink)
                        Spacer(Modifier.height(10.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            res.sharedArtists.take(14).forEachIndexed { i, a ->
                                Text(a, style = GrooveType.ButtonS, color = p.ink, modifier = Modifier.riseIn(i, "sa_$a").clay(Clay.Cream, Radii.Pill).padding(horizontal = 14.dp, vertical = 9.dp))
                            }
                        }
                    }
                }
            }
            item("story") { com.groove.music.ui.screens.ai.BlendStoryCard(main, res, Modifier.padding(top = 20.dp)) }
            item("playlist") {
                Row(Modifier.padding(top = 20.dp).fillMaxWidth().clay(Clay.Satin, Radii.Card).clayClick(strength = 0.3f) { actions.openPlaylist(res.savedPlaylistId) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(res.blendName, style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Blend · ${res.tracks.size} songs · saved to your library", style = GrooveType.Meta, color = p.inkSecondary)
                    }
                    MorphPlayPause(false, { actions.playAll(res.tracks) }, size = 52.dp, contentDescription = "Play blend")
                }
            }
            itemsIndexed(res.tracks.take(20), key = { i, t -> "bt_${t.id}_$i" }) { i, t ->
                TrackRow(t, res.tracks, Modifier.riseIn(i, "bt_${t.id}"))
            }
            item("again") {
                ClayButton("Blend with someone else", { main.dismissSonicBlendResult(); friend = "" }, Modifier.padding(top = 16.dp).fillMaxWidth(), kind = Clay.Cream, size = ButtonSize.Medium)
            }
        }
    }
}

