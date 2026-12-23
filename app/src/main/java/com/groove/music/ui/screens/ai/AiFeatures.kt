package com.groove.music.ui.screens.ai

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.groove.music.data.remote.ai.GrooveAi
import com.groove.music.domain.model.JamRoomState
import com.groove.music.domain.model.SonicBlendResult
import com.groove.music.domain.model.Track
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.ClayCard
import com.groove.music.ui.design.ClayChip
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.PorcelainCover
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Spinner
import com.groove.music.ui.design.Tag
import com.groove.music.ui.design.TagTone
import com.groove.music.ui.design.WellBox
import com.groove.music.ui.design.WellField
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.coverFor
import com.groove.music.ui.design.groove
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.TrackRow
import kotlinx.coroutines.launch

/*
 * Groove AI on Android: describe-it playlists with a mood curve, tuning the queue in plain words,
 * lyric meanings, finding a song by its words, the weekly diary, Blend stories, playlist names and
 * the Jam "finish the line" quiz. Same features as the Windows app.
 */

/** True when Groove AI is switched on and the listener is signed in. */
@Composable
fun rememberAiOn(main: MainViewModel): Boolean {
    val settings by main.userSettings.collectAsState()
    val cloud by main.cloudAccount.collectAsState()
    return settings.aiEnabled && cloud.isSignedIn
}

@Composable
fun AiBadge() {
    val p = groove
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(GrooveIcons.Sparkle, contentDescription = null, tint = p.bronzeInk, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(4.dp))
        MonoLabel("Groove AI", color = p.bronzeInk)
    }
}

@Composable
private fun AiHeader(title: String) {
    val p = groove
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Text(title, style = GrooveType.Section, color = p.ink, modifier = Modifier.weight(1f))
        AiBadge()
    }
}

@Composable
private fun Waiting(text: String) {
    val p = groove
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        com.groove.music.ui.design.SkeletonGroup(delayMs = 0) {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                com.groove.music.ui.design.Bone(Modifier.fillMaxWidth(0.94f).height(12.dp), com.groove.music.ui.design.Radii.Pill)
                com.groove.music.ui.design.Bone(Modifier.fillMaxWidth(0.8f).height(12.dp), com.groove.music.ui.design.Radii.Pill)
                com.groove.music.ui.design.Bone(Modifier.fillMaxWidth(0.56f).height(12.dp), com.groove.music.ui.design.Radii.Pill)
            }
        }
        Text(text, style = GrooveType.Small, color = p.inkSecondary)
    }
}

// ------------------------------------------------------------------ mood curve
/** Drag the five points: bottom is calm, top is hype. The queue follows the line. */
@Composable
fun MoodCurveEditor(values: List<Float>, onChange: (List<Float>) -> Unit, modifier: Modifier = Modifier) {
    val p = groove
    var dragging by remember { mutableIntStateOf(-1) }
    WellBox(modifier.fillMaxWidth().height(110.dp), shape = Radii.Card) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(110.dp)
                .pointerInput(values.size) {
                    val pad = 14.dp.toPx()
                    fun xOf(i: Int) = pad + i * (size.width - pad * 2) / (values.size - 1)
                    detectDragGestures(
                        onDragStart = { at -> dragging = values.indices.minByOrNull { kotlin.math.abs(xOf(it) - at.x) } ?: -1 },
                        onDragEnd = { dragging = -1 },
                        onDragCancel = { dragging = -1 },
                    ) { change, _ ->
                        val i = dragging
                        if (i >= 0) {
                            val v = (1f - (change.position.y - pad) / (size.height - pad * 2)).coerceIn(0f, 1f)
                            onChange(values.mapIndexed { j, old -> if (j == i) Math.round(v * 20) / 20f else old })
                        }
                    }
                },
        ) {
            val pad = 14.dp.toPx()
            val pts = values.mapIndexed { i, v -> Offset(pad + i * (size.width - pad * 2) / (values.size - 1), pad + (1 - v) * (size.height - pad * 2)) }
            val path = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) {
                    val mx = (pts[i - 1].x + pts[i].x) / 2
                    cubicTo(mx, pts[i - 1].y, mx, pts[i].y, pts[i].x, pts[i].y)
                }
            }
            val fill = Path().apply {
                addPath(path)
                lineTo(pts.last().x, size.height)
                lineTo(pts.first().x, size.height)
                close()
            }
            drawPath(fill, p.bronze.copy(alpha = 0.14f))
            drawPath(path, p.bronze, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
            pts.forEachIndexed { i, pt ->
                val r = if (i == dragging) 10.dp.toPx() else 8.dp.toPx()
                drawCircle(p.ground, r, pt)
                drawCircle(p.bronze, r, pt, style = Stroke(2.5.dp.toPx()))
            }
        }
        MonoLabel("HYPE", Modifier.padding(start = 10.dp, top = 4.dp), color = p.inkMuted)
        MonoLabel("CALM", Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 4.dp), color = p.inkMuted)
    }
}

// ------------------------------------------------------------------ describe it, Groove plays it
private val EXAMPLES = listOf("Rainy evening drive, old Bollywood, slowly getting happier", "Late-night coding, no lyrics, lo-fi", "Punjabi wedding dance floor", "Sunday morning chai, soft acoustic")

@Composable
fun DescribeCard(main: MainViewModel, modifier: Modifier = Modifier) {
    if (!rememberAiOn(main)) return
    val p = groove
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf("") }
    var curveOn by rememberSaveable { mutableStateOf(false) }
    var curve by remember { mutableStateOf(listOf(0.25f, 0.5f, 0.85f, 0.6f, 0.3f)) }
    var busy by remember { mutableStateOf<String?>(null) }
    var made by remember { mutableStateOf<Triple<String, String, List<Track>>?>(null) }
    var saved by remember { mutableStateOf(false) }

    fun go(prompt: String) {
        if (prompt.trim().length < 3 || busy != null) return
        text = prompt
        made = null
        saved = false
        scope.launch {
            busy = "Picking songs…"
            try {
                val r = main.ai.describe(prompt.trim(), if (curveOn) curve else null)
                busy = "Finding them…"
                val tracks = main.ai.resolve(r.songs.map { it.title to it.artist })
                if (tracks.isEmpty()) throw IllegalStateException("Couldn't find those songs. Try describing it differently.")
                made = Triple(r.title.ifBlank { "Your mix" }, r.description, tracks)
                actions.playAll(tracks)
            } catch (t: Throwable) {
                main.showNotice(t.message ?: "Groove AI hit a problem")
            } finally {
                busy = null
            }
        }
    }

    ClayCard(modifier.fillMaxWidth()) {
        AiHeader("Describe it, Groove plays it")
        WellField(
            text, { text = it }, "Rainy evening drive, old Bollywood, slowly getting happier", Modifier.fillMaxWidth(),
            leading = GrooveIcons.Sparkle,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { go(text) }),
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EXAMPLES.forEach { ClayChip(it, false, { go(it) }, height = 32.dp) }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ClayChip("Mood curve", curveOn, { curveOn = !curveOn }, height = 34.dp, icon = GrooveIcons.Activity)
            Spacer(Modifier.weight(1f))
            ClayButton(busy ?: "Play it", { go(text) }, size = ButtonSize.Medium, icon = GrooveIcons.Play, enabled = text.trim().length >= 3, loading = busy != null)
        }
        AnimatedVisibility(curveOn) {
            Column(Modifier.padding(top = 10.dp)) {
                MoodCurveEditor(curve, { curve = it })
                Text("Drag the points: the queue follows the line.", style = GrooveType.Small, color = p.inkSecondary, modifier = Modifier.padding(top = 6.dp))
            }
        }
        made?.let { (title, desc, tracks) ->
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PorcelainCover(coverFor(title), Modifier.size(52.dp).clayClick(strength = 0.1f) {})
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = GrooveType.Item, color = p.ink, maxLines = 1)
                    Text("${tracks.size} songs · $desc", style = GrooveType.Meta, color = p.inkSecondary, maxLines = 2)
                }
                ClayButton(if (saved) "Saved" else "Save", {
                    main.saveAiPlaylist(title, desc, tracks, coverFor(title))
                    saved = true
                }, kind = Clay.Cream, size = ButtonSize.Small, enabled = !saved, icon = if (saved) GrooveIcons.Check else GrooveIcons.Add)
            }
        }
    }
}

// ------------------------------------------------------------------ tune the queue in plain words
private val TUNES = listOf("Fewer sad songs", "More Punjabi", "Faster, same vibe", "Only old classics")

private fun interleave(kept: List<Track>, added: List<Track>): List<Track> {
    if (kept.isEmpty()) return added
    val every = maxOf(1, Math.round(kept.size.toFloat() / maxOf(1, added.size)))
    val out = mutableListOf<Track>()
    var a = 0
    kept.forEachIndexed { i, t ->
        out += t
        if ((i + 1) % every == 0 && a < added.size) out += added[a++]
    }
    return out + added.drop(a)
}

@Composable
fun TuneQueueBox(main: MainViewModel, modifier: Modifier = Modifier) {
    if (!rememberAiOn(main)) return
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun run(instruction: String) {
        val st = main.playerState.value
        val up = st.queue.drop(st.currentIndex + 1)
        if (up.isEmpty()) return main.showNotice("Nothing is coming up yet.")
        if (instruction.trim().length < 2 || busy) return
        text = instruction
        scope.launch {
            busy = true
            try {
                val r = main.ai.tune(instruction.trim(), st.currentTrack, up)
                val kept = r.keep.mapNotNull { up.getOrNull(it) }
                val keptIds = kept.map { it.id }.toSet()
                val added = main.ai.resolve(r.add.map { it.title to it.artist }).filter { it.id !in keptIds && it.id != st.currentTrack?.id }
                main.replaceUpcoming(interleave(kept, added))
                main.showNotice(r.note)
                text = ""
            } catch (t: Throwable) {
                main.showNotice(t.message ?: "Groove AI hit a problem")
            } finally {
                busy = false
            }
        }
    }
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WellField(
                text, { text = it }, "Tune it: fewer sad songs…", Modifier.weight(1f),
                leading = GrooveIcons.Sparkle, height = 46.dp,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { run(text) }),
            )
            Spacer(Modifier.width(8.dp))
            ClayButton("Tune", { run(text) }, size = ButtonSize.Small, enabled = text.trim().length >= 2, loading = busy)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TUNES.forEach { ClayChip(it, false, { run(it) }, height = 30.dp) }
        }
    }
}

// ------------------------------------------------------------------ lyric meanings
@Composable
fun AboutSongCard(main: MainViewModel, track: Track, lines: List<String>, modifier: Modifier = Modifier) {
    val p = groove
    var data by remember(track.id) { mutableStateOf<GrooveAi.About?>(null) }
    var error by remember(track.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(track.id) {
        runCatching { main.ai.about(track, lines) }.onSuccess { data = it }.onFailure { error = it.message }
    }
    ClayCard(modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        AiHeader("What this song is about")
        val d = data
        when {
            d != null -> {
                Text(d.about, style = GrooveType.Body, color = p.ink)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (d.mood.isNotBlank()) Tag(d.mood, tone = TagTone.Mist)
                    d.themes.forEach { Tag(it) }
                }
            }
            error != null -> Text(error.orEmpty(), style = GrooveType.BodyS, color = p.inkSecondary)
            else -> Waiting("Reading the lyrics…")
        }
    }
}

@Composable
fun LineMeaningCard(main: MainViewModel, track: Track, lines: List<String>, index: Int, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val p = groove
    var data by remember(track.id, index) { mutableStateOf<GrooveAi.LineMeaning?>(null) }
    var error by remember(track.id, index) { mutableStateOf<String?>(null) }
    LaunchedEffect(track.id, index) {
        runCatching { main.ai.lineMeaning(track, lines, index) }.onSuccess { data = it }.onFailure { error = it.message }
    }
    ClayCard(modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Text("“${lines.getOrNull(index).orEmpty()}”", style = GrooveType.Item, color = p.ink, modifier = Modifier.weight(1f))
            Icon(GrooveIcons.Close, "Close", tint = p.inkSecondary, modifier = Modifier.size(20.dp).clayClick(strength = 0.1f, onClick = onClose))
        }
        Spacer(Modifier.height(6.dp))
        val d = data
        when {
            d != null -> {
                Text(d.meaning, style = GrooveType.Body, color = p.ink)
                d.words.forEach { w ->
                    Row(Modifier.padding(top = 4.dp)) {
                        Text(w.word, style = GrooveType.ItemS, color = p.bronzeInk)
                        Text(" — ${w.meaning}", style = GrooveType.BodyS, color = p.inkSecondary)
                    }
                }
            }
            error != null -> Text(error.orEmpty(), style = GrooveType.BodyS, color = p.inkSecondary)
            else -> Waiting("Thinking about this line…")
        }
    }
}

// ------------------------------------------------------------------ find it by the lyric
@Composable
fun FindByLyricCard(main: MainViewModel, modifier: Modifier = Modifier) {
    if (!rememberAiOn(main)) return
    val p = groove
    val scope = rememberCoroutineScope()
    val player by main.playerState.collectAsState()
    var text by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val found = remember { mutableStateListOf<Track>() }
    var searched by remember { mutableStateOf(false) }
    fun run() {
        if (text.trim().length < 3 || busy) return
        scope.launch {
            busy = true
            try {
                val guesses = main.ai.resolve(main.ai.findLyric(text.trim()).map { it.title to it.artist })
                found.clear()
                found.addAll(guesses)
                searched = true
            } catch (t: Throwable) {
                main.showNotice(t.message ?: "Groove AI hit a problem")
            } finally {
                busy = false
            }
        }
    }
    ClayCard(modifier.fillMaxWidth()) {
        AiHeader("Find a song by its words")
        Row(verticalAlignment = Alignment.CenterVertically) {
            WellField(
                text, { text = it }, "The song that goes “tere bina…”", Modifier.weight(1f),
                leading = GrooveIcons.Lyrics,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { run() }),
            )
            Spacer(Modifier.width(8.dp))
            ClayButton("Find", { run() }, size = ButtonSize.Medium, enabled = text.trim().length >= 3, loading = busy)
        }
        if (searched) {
            Spacer(Modifier.height(8.dp))
            if (found.isEmpty()) Text("No match yet. Try a few more words.", style = GrooveType.BodyS, color = p.inkSecondary)
            found.forEach { t -> TrackRow(t, found.toList(), currentId = player.currentTrack?.id, isPlaying = player.isPlaying) }
        }
    }
}

// ------------------------------------------------------------------ weekly listening diary
@Composable
fun WeekDiaryCard(main: MainViewModel, modifier: Modifier = Modifier) {
    if (!rememberAiOn(main)) return
    val p = groove
    val scope = rememberCoroutineScope()
    var diary by remember { mutableStateOf<GrooveAi.Diary?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun write() {
        scope.launch {
            busy = true
            try {
                diary = main.ai.diary()
            } catch (t: Throwable) {
                main.showNotice(t.message ?: "Groove AI hit a problem")
            } finally {
                busy = false
            }
        }
    }
    ClayCard(modifier.fillMaxWidth()) {
        AiHeader(diary?.headline?.ifBlank { null } ?: "Your week in music")
        val d = diary
        if (d == null) {
            Text("Groove can write your listening diary from this week's plays.", style = GrooveType.BodyS, color = p.inkSecondary)
            Spacer(Modifier.height(10.dp))
            ClayButton("Write my week", { write() }, size = ButtonSize.Medium, icon = GrooveIcons.Sparkle, loading = busy)
        } else {
            d.days.forEach { day ->
                Row(Modifier.padding(vertical = 3.dp)) {
                    MonoLabel(day.day.uppercase(), Modifier.width(44.dp).padding(top = 2.dp))
                    Text(day.line, style = GrooveType.Body, color = p.ink)
                }
            }
            if (d.closing.isNotBlank()) Text(d.closing, style = GrooveType.BodyS, color = p.inkSecondary, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(8.dp))
            ClayButton("Write it again", { write() }, kind = Clay.Cream, size = ButtonSize.Small, loading = busy)
        }
    }
}

// ------------------------------------------------------------------ Blend, explained
@Composable
fun BlendStoryCard(main: MainViewModel, blend: SonicBlendResult, modifier: Modifier = Modifier) {
    if (!rememberAiOn(main)) return
    val p = groove
    var story by remember(blend.savedPlaylistId) { mutableStateOf<GrooveAi.BlendStory?>(null) }
    var error by remember(blend.savedPlaylistId) { mutableStateOf<String?>(null) }
    var named by remember(blend.savedPlaylistId) { mutableStateOf(false) }
    LaunchedEffect(blend.savedPlaylistId) {
        runCatching { main.ai.blend(blend.matchPercent, blend.sharedArtists, blend.tracks) }.onSuccess { story = it }.onFailure { error = it.message }
    }
    ClayCard(modifier.fillMaxWidth()) {
        AiHeader("Why you match")
        val s = story
        when {
            s != null -> {
                Text(s.why, style = GrooveType.Body, color = p.ink)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PorcelainCover(coverFor(s.name), Modifier.size(48.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.name, style = GrooveType.Item, color = p.ink, maxLines = 1)
                        Text(s.description, style = GrooveType.Meta, color = p.inkSecondary, maxLines = 2)
                    }
                    if (blend.savedPlaylistId.isNotBlank()) {
                        ClayButton(if (named) "Named" else "Use name", {
                            main.renameBlendPlaylist(blend.savedPlaylistId, s.name, s.description)
                            named = true
                        }, kind = Clay.Cream, size = ButtonSize.Small, enabled = !named)
                    }
                }
            }
            error != null -> Text(error.orEmpty(), style = GrooveType.BodyS, color = p.inkSecondary)
            else -> Waiting("Comparing your tastes…")
        }
    }
}

// ------------------------------------------------------------------ name a playlist
@Composable
fun SuggestPlaylistNameButton(main: MainViewModel, playlistId: String, onIdea: (name: String, description: String, cover: String) -> Unit) {
    if (!rememberAiOn(main)) return
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    ClayButton("Suggest a name & cover", {
        scope.launch {
            busy = true
            try {
                val idea = main.suggestPlaylistIdea(playlistId)
                onIdea(idea.name, idea.description, idea.cover)
            } catch (t: Throwable) {
                main.showNotice(t.message ?: "Groove AI hit a problem")
            } finally {
                busy = false
            }
        }
    }, kind = Clay.Cream, size = ButtonSize.Small, icon = GrooveIcons.Sparkle, loading = busy)
}

// ------------------------------------------------------------------ Jam: finish the line
@Composable
fun JamQuizCard(main: MainViewModel, room: JamRoomState, modifier: Modifier = Modifier) {
    val p = groove
    val scope = rememberCoroutineScope()
    val aiOn = rememberAiOn(main)
    var busy by remember { mutableStateOf(false) }
    val game = room.game
    val mine = remember(game?.id) { mutableStateMapOf<Int, Pair<Boolean, Int>>() }

    if (game == null) {
        ClayCard(modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(GrooveIcons.Mic, null, tint = p.bronzeInk, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Finish the line", style = GrooveType.Item, color = p.ink)
                    Text(if (room.isHost) "A lyrics quiz from the songs in this room." else "The host can start a lyrics quiz for everyone.", style = GrooveType.Meta, color = p.inkSecondary)
                }
                if (room.isHost && aiOn) {
                    ClayButton("Start", {
                        scope.launch {
                            busy = true
                            try {
                                main.startJamQuiz()
                            } catch (t: Throwable) {
                                main.showNotice(t.message ?: "Couldn't start the quiz")
                            } finally {
                                busy = false
                            }
                        }
                    }, size = ButtonSize.Small, loading = busy)
                }
            }
        }
        return
    }

    val qi = game.questions.indices.firstOrNull { it !in mine }
    val last = mine.maxByOrNull { it.key }
    ClayCard(modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Finish the line", style = GrooveType.Item, color = p.ink, modifier = Modifier.weight(1f))
            MonoLabel("${minOf((qi ?: game.questions.size) + if (qi != null) 1 else 0, game.questions.size)}/${game.questions.size}")
            if (room.isHost) {
                Spacer(Modifier.width(10.dp))
                Text("End", style = GrooveType.ItemS, color = p.bronzeInk, modifier = Modifier.clayClick(strength = 0.1f) { main.endJamQuiz() }.padding(6.dp))
            }
        }
        last?.let { (q, res) ->
            val (correct, answer) = res
            Text(
                if (correct) "Right! +100" else "Not quite — it was “${game.questions.getOrNull(q)?.options?.getOrNull(answer).orEmpty()}”",
                style = GrooveType.BodyS,
                color = if (correct) p.sage else p.inkSecondary,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (qi != null) {
            val q = game.questions[qi]
            MonoLabel("${q.title} · ${q.artist}", Modifier.padding(top = 8.dp))
            Text("“${q.start} …”", style = GrooveType.TitleS, color = p.ink, modifier = Modifier.padding(vertical = 8.dp))
            q.options.forEachIndexed { i, o ->
                ClayButton(o, {
                    scope.launch {
                        runCatching { main.answerJamQuiz(game.id, qi, i) }
                            .onSuccess { mine[qi] = it }
                            .onFailure { main.showNotice(it.message ?: "Couldn't send your answer") }
                    }
                }, Modifier.fillMaxWidth().padding(vertical = 3.dp), kind = Clay.Cream, size = ButtonSize.Medium)
            }
        } else {
            Text("You've answered them all. Scores update as others finish.", style = GrooveType.Body, color = p.ink, modifier = Modifier.padding(top = 8.dp))
        }
        if (game.scores.isNotEmpty()) {
            MonoLabel("SCORES", Modifier.padding(top = 12.dp, bottom = 4.dp))
            game.scores.forEachIndexed { i, (name, points) ->
                Row(Modifier.padding(vertical = 2.dp)) {
                    MonoLabel("${i + 1}", Modifier.width(22.dp))
                    Text(name, style = GrooveType.BodyS, color = p.ink, modifier = Modifier.weight(1f))
                    Text("$points", style = GrooveType.ItemS, color = p.ink)
                }
            }
        }
    }
}
