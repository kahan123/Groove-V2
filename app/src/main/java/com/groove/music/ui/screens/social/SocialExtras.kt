package com.groove.music.ui.screens.social

import com.groove.music.ui.shell.tourTarget
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.groove.music.domain.model.Track
import com.groove.music.social.GrooveSocial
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
import com.groove.music.ui.design.PorcelainCover
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Spinner
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.shell.LocalActions
import kotlinx.coroutines.launch

val Reactions = listOf("❤️", "🔥", "😂", "😮", "😢", "👍")

/** A row of quick reactions under a message (shown on long-press). */
@Composable
fun ReactionPicker(onPick: (String) -> Unit) {
    Row(Modifier.clay(Clay.Bar, Radii.Pill).padding(horizontal = 4.dp, vertical = 2.dp)) {
        Reactions.forEach { r ->
            Box(Modifier.size(38.dp).clip(Radii.Circle).clayClick(strength = 0.3f) { onPick(r) }, contentAlignment = Alignment.Center) {
                Text(r, fontSize = 18.sp)
            }
        }
    }
}

private fun secondsOf(c: GrooveSocial.Clip) = ((c.endMs - c.startMs) / 1000).coerceAtLeast(1)

/**
 * A part of a song: plays only that part, with its lines lighting up as they're sung. Used for
 * lyric clips and hooks in chats.
 */
@Composable
fun ClipBubble(main: MainViewModel, id: String, track: Track, clip: GrooveSocial.Clip, label: String) {
    val p = groove
    val actions = LocalActions.current
    val s by main.snippet.state.collectAsState()
    val mine = s.key == id
    val playing = mine && s.playing
    val progress = if (mine) ((s.positionMs - clip.startMs).toFloat() / (clip.endMs - clip.startMs).coerceAtLeast(1)).coerceIn(0f, 1f) else 0f
    val times = clip.times?.takeIf { it.size == clip.lines.size } ?: clip.lines.indices.map { i -> (clip.endMs - clip.startMs) / clip.lines.size.coerceAtLeast(1) * i }
    val active = if (mine) times.indexOfLast { it <= s.positionMs - clip.startMs + 150 } else -1
    Column(Modifier.widthIn(max = 320.dp).clay(Clay.Satin, Radii.Card).padding(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Art(track.artworkUrl, track.id, Modifier.size(46.dp), Radii.Thumb)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                MonoLabel("$label · ${secondsOf(clip)} S")
                Text(track.title, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier.size(44.dp).clay(Clay.Mocha, Radii.Circle).clayClick {
                    when {
                        playing -> main.snippet.pause()
                        mine && !s.loading -> main.snippet.resume()
                        else -> main.snippet.play(id, track, clip.startMs, clip.endMs)
                    }
                },
                contentAlignment = Alignment.Center,
            ) {
                if (mine && s.loading) Spinner(p.onMocha, 16.dp)
                else Icon(if (playing) GrooveIcons.Pause else GrooveIcons.Play, contentDescription = if (playing) "Pause the clip" else "Play the clip", tint = p.onMocha, modifier = Modifier.size(20.dp))
            }
        }
        clip.lines.forEachIndexed { i, l ->
            Text(
                l,
                style = GrooveType.Item.copy(fontSize = 16.sp),
                color = if (i == active) p.ink else if (mine) p.inkMuted else p.inkSecondary,
                modifier = Modifier.padding(top = if (i == 0) 8.dp else 2.dp),
            )
        }
        Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(4.dp).clip(Radii.Pill).background(p.ink.copy(alpha = 0.12f))) {
            Box(Modifier.fillMaxWidth(progress).height(4.dp).background(p.bronze))
        }
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Play the whole song", style = GrooveType.ButtonS, color = p.inkSecondary, modifier = Modifier.clayClick(strength = 0.2f) { main.snippet.stop(); actions.playAll(listOf(track)) }.padding(vertical = 4.dp))
            Spacer(Modifier.weight(1f))
            FlatIcon(GrooveIcons.Heart, "Like", { main.toggleLike(track) }, iconSize = 18.dp, box = 34.dp)
        }
    }
}

@Composable
fun JamInviteBubble(main: MainViewModel, jam: GrooveSocial.JamRef, mine: Boolean) {
    val p = groove
    val actions = LocalActions.current
    val state by main.playerState.collectAsState()
    val joined = state.jamRoom?.roomCode == jam.roomCode
    Column(Modifier.widthIn(max = 300.dp).clay(Clay.Satin, Radii.Card).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(GrooveIcons.Users, contentDescription = null, tint = p.bronzeInk, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (mine) "You started a Jam" else "Join my Jam", style = GrooveType.Item, color = p.ink)
        }
        Text("Listen together, in sync. Room ${jam.roomCode}.", style = GrooveType.Meta, color = p.inkSecondary)
        if (!mine) {
            ClayButton(if (joined) "You're in" else "Join", {
                main.joinJamRoom(jam.roomCode)
                actions.openTogether()
            }, Modifier.padding(top = 8.dp), size = ButtonSize.Small, icon = GrooveIcons.Play, enabled = !joined)
        }
    }
}

@Composable
fun GroovePickBubble(main: MainViewModel, m: GrooveSocial.Message) {
    val p = groove
    val actions = LocalActions.current
    val tracks = m.groove?.tracks.orEmpty().map { it.toTrack() }
    Column(Modifier.widthIn(max = 330.dp).clay(Clay.Satin, Radii.Card).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(GrooveIcons.Sparkle, contentDescription = null, tint = p.bronzeInk, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            MonoLabel("GROOVE AI · FOR YOU BOTH")
        }
        if (m.text.isNotBlank()) Text(m.text, style = GrooveType.BodyS, color = p.ink, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
        tracks.forEach { t ->
            Row(Modifier.fillMaxWidth().clayClick(strength = 0.2f) { actions.play(t, tracks) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Art(t.artworkUrl, t.id, Modifier.size(36.dp), Radii.Thumb)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t.artist, style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ClayButton("Play all", { actions.playAll(tracks) }, size = ButtonSize.Small, icon = GrooveIcons.Play)
            ClayButton("Save", { main.saveAiPlaylist("Groove AI picks", "Songs for you both", tracks, null) }, kind = Clay.Cream, size = ButtonSize.Small, icon = GrooveIcons.Add)
        }
    }
}

// ================================================================== people you may know
@Composable
fun SuggestionsRow(main: MainViewModel, onChanged: () -> Unit) {
    val p = groove
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val cached by main.social.suggestionsFlow.collectAsState()
    var dismissed by remember { mutableStateOf(setOf<String>()) }
    var asked by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(Unit) { runCatching { main.social.suggestions() } }
    val l = cached?.filterNot { it.id in dismissed } ?: return Column(Modifier.padding(bottom = 16.dp).tourTarget("friends_suggest")) {
        Text("Suggested for you", style = GrooveType.Section, color = p.ink, modifier = Modifier.padding(horizontal = 20.dp))
        com.groove.music.ui.design.SkeletonPeopleCards()
    }
    if (l.isEmpty()) return
    Column(Modifier.padding(bottom = 16.dp).tourTarget("friends_suggest")) {
        Text("Suggested for you", style = GrooveType.Section, color = p.ink, modifier = Modifier.padding(horizontal = 20.dp))
        Text("From mutual friends, taste and artists you follow", style = GrooveType.Small, color = p.inkSecondary, modifier = Modifier.padding(horizontal = 20.dp))
        Spacer(Modifier.height(10.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(l, key = { it.id }) { s ->
                Box(Modifier.width(156.dp).clay(Clay.Satin, Radii.Card)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.clayClick(strength = 0.2f) { actions.open("profile/${s.id}") }) { LetterAvatar(s.username, size = 58.dp, online = s.online) }
                        Text(s.username, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                        Text(s.reason, style = GrooveType.Small, color = p.inkSecondary, maxLines = 2, minLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        val done = s.id in asked
                        ClayButton(if (done) "Requested" else "Add friend", {
                            scope.launch {
                                runCatching { main.social.friendAction("request", s.id) }
                                    .onSuccess { asked = asked + s.id; onChanged() }
                                    .onFailure { main.showNotice(it.message ?: "Couldn't send the request") }
                            }
                        }, Modifier.padding(top = 8.dp).fillMaxWidth(), kind = if (done) Clay.Cream else Clay.Bronze, size = ButtonSize.Small, enabled = !done)
                    }
                    Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                        FlatIcon(GrooveIcons.Close, "Not now: ${s.username}", {
                            dismissed = dismissed + s.id
                            scope.launch { runCatching { main.social.friendAction("dismiss_suggestion", s.id) } }
                        }, iconSize = 14.dp, box = 30.dp)
                    }
                }
            }
        }
    }
}

// ================================================================== badges and personality
@Composable
fun CuratorBadge(badge: String, modifier: Modifier = Modifier) {
    val tone = when {
        badge.startsWith("Gold") -> Color(0xFFD4A017)
        badge.startsWith("Silver") -> Color(0xFF9AA4AD)
        else -> Color(0xFFB87333)
    }
    Row(modifier.clip(Radii.Pill).background(tone.copy(alpha = 0.22f)).padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(GrooveIcons.Star, contentDescription = null, tint = tone, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Text(badge, style = GrooveType.Small.copy(fontSize = 12.sp), color = tone)
    }
}

/** Groove AI's music personality: yours, or a friend's who shares their listening. Changes weekly. */
@Composable
fun PersonalityCard(main: MainViewModel, userId: String? = null, name: String? = null, modifier: Modifier = Modifier) {
    val p = groove
    val scope = rememberCoroutineScope()
    var card by remember(userId) { mutableStateOf<com.groove.music.data.remote.ai.GrooveAi.Personality?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val c = card
    if (c == null && busy) {
        com.groove.music.ui.design.SkeletonGroup(modifier.fillMaxWidth(), delayMs = 0) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clay(Clay.Satin, Radii.Card).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                com.groove.music.ui.design.Bone(Modifier.width(170.dp).height(11.dp), Radii.Pill)
                com.groove.music.ui.design.Bone(Modifier.width(230.dp).height(26.dp), Radii.Pill)
                com.groove.music.ui.design.Bone(Modifier.fillMaxWidth(0.85f).height(13.dp), Radii.Pill)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { repeat(3) { com.groove.music.ui.design.Bone(Modifier.width(70.dp).height(24.dp), Radii.Pill) } }
                Text("Groove AI is reading your listening…", style = GrooveType.Small, color = p.inkSecondary)
            }
        }
        return
    }
    if (c == null) {
        Row(modifier.fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clay(Clay.Mocha, Radii.Circle), contentAlignment = Alignment.Center) {
                Icon(GrooveIcons.Sparkle, contentDescription = null, tint = p.onMocha, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (name != null) "$name's music personality" else "Your music personality", style = GrooveType.Item, color = p.ink)
                Text(error ?: "Groove AI sums up the listening in a card. Changes weekly.", style = GrooveType.Small, color = p.inkSecondary)
            }
            ClayButton("Reveal", {
                busy = true
                error = null
                scope.launch {
                    runCatching { main.ai.personality(userId) }.onSuccess { card = it }.onFailure { error = it.message }
                    busy = false
                }
            }, size = ButtonSize.Small, loading = busy)
        }
        return
    }
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))) {
        if (c.cover.isNotBlank()) PorcelainCover(c.cover, Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.78f), Color.Black.copy(alpha = 0.5f), Color.Black.copy(alpha = 0.12f)))))
        Column(Modifier.padding(18.dp)) {
            MonoLabel(if (name != null) "${name.uppercase()}'S MUSIC PERSONALITY" else "YOUR MUSIC PERSONALITY", color = Color.White.copy(alpha = 0.75f))
            Text(c.title, style = GrooveType.TitleM, color = Color.White, modifier = Modifier.padding(top = 4.dp))
            if (c.tagline.isNotBlank()) Text(c.tagline, style = GrooveType.BodyS, color = Color.White.copy(alpha = 0.88f), modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                c.traits.take(3).forEach { t ->
                    Text(t, style = GrooveType.Small, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).clip(Radii.Pill).background(Color.White.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 4.dp))
                }
            }
        }
    }
}
