package com.groove.music.ui.screens.stats

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.data.remote.dto.CloudListeningHistoryItemDto
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.Art
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.CountUpText
import com.groove.music.ui.design.FlatIcon
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.riseIn
import com.groove.music.ui.shell.LocalActions
import java.util.Calendar
import kotlin.math.roundToInt

/** Small, pure helpers turning play history into chart data. */
object StatsMath {
    fun lastSevenDaysMinutes(recent: List<CloudListeningHistoryItemDto>, now: Long = System.currentTimeMillis()): List<Int> {
        val day = 86_400_000L
        val startOfToday = Calendar.getInstance().apply {
            timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val out = IntArray(7)
        recent.forEach { r ->
            val idx = 6 - ((startOfToday - r.playedAt + day - 1) / day).toInt().let { if (r.playedAt >= startOfToday) 0 else it }
            if (idx in 0..6) out[idx] += (r.durationPlayedMs / 60_000L).toInt()
        }
        return out.toList()
    }

    fun monthlyMinutes(recent: List<CloudListeningHistoryItemDto>): List<Int> {
        val year = Calendar.getInstance().get(Calendar.YEAR)
        val out = IntArray(12)
        val cal = Calendar.getInstance()
        recent.forEach { r ->
            cal.timeInMillis = r.playedAt
            if (cal.get(Calendar.YEAR) == year) out[cal.get(Calendar.MONTH)] += (r.durationPlayedMs / 60_000L).toInt()
        }
        return out.toList()
    }

    fun peakHour(recent: List<CloudListeningHistoryItemDto>): Int? {
        if (recent.isEmpty()) return null
        val cal = Calendar.getInstance()
        val buckets = LongArray(24)
        recent.forEach { cal.timeInMillis = it.playedAt; buckets[cal.get(Calendar.HOUR_OF_DAY)] += it.durationPlayedMs.coerceAtLeast(1L) }
        return buckets.indices.maxByOrNull { buckets[it] }
    }

    fun persona(hour: Int?): Pair<String, String> = when (hour) {
        null -> "Just getting started" to "Play a few more songs and your listening clock will show up here."
        in 5..10 -> "You're an early riser" to "Most of your listening happens in the morning, before the day gets loud."
        in 11..16 -> "You're a daytime drifter" to "You keep music on through the working day."
        in 17..21 -> "You're an evening regular" to "Your listening peaks as the day winds down."
        else -> "You're a night owl" to "Most of your listening happens after dark, when everything else is quiet."
    }
}

private val Months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

@Composable
fun StatsScreen(main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val context = LocalContext.current
    val wrapped by main.cloudWrappedStats.collectAsStateWithLifecycle()
    val stats by main.listeningStats.collectAsStateWithLifecycle()
    val mostPlayed by main.mostPlayedTracks.collectAsStateWithLifecycle()
    var slide by remember { mutableIntStateOf(0) }
    // With Groove AI on, a fourth slide holds the weekly listening diary.
    val count = if (com.groove.music.ui.screens.ai.rememberAiOn(main)) 4 else 3
    val timer = remember { Animatable(0f) }
    LaunchedEffect(slide) {
        timer.snapTo(0f)
        timer.animateTo(1f, tween(8000, easing = LinearEasing))
        if (slide < count - 1) slide++
    }
    val recent = wrapped?.recent.orEmpty()
    val minutes = (wrapped?.totalListeningMs ?: stats.totalListeningMs) / 60_000L
    val year = Calendar.getInstance().get(Calendar.YEAR)
    val dark = slide == 0
    val bg = when (slide) {
        0 -> Brush.linearGradient(listOf(Color(0xFFA94740), Color(0xFF931910), Color(0xFF5E100A)))
        1 -> Brush.linearGradient(listOf(p.ground, p.ground))
        else -> Brush.linearGradient(listOf(p.satinTop, p.satinBottom))
    }
    val ink = if (dark) Color(0xFFFFFFFF) else p.ink
    val ink2 = if (dark) Color(0xFFF4C9C3) else p.inkSecondary

    Box(
        Modifier
            .fillMaxSize()
            .background(bg)
            .pointerInput(Unit) {
                detectTapGestures { o ->
                    slide = if (o.x < size.width / 3f) (slide - 1).coerceAtLeast(0) else (slide + 1).coerceAtMost(count - 1)
                }
            },
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(count) { i ->
                    val fill = when {
                        i < slide -> 1f
                        i == slide -> timer.value
                        else -> 0f
                    }
                    Box(Modifier.weight(1f).height(4.dp).background(ink.copy(alpha = 0.2f), Radii.Pill)) {
                        Box(Modifier.fillMaxWidth(fill).fillMaxHeight().background(ink, Radii.Pill))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                MonoLabel("Your $year in sound", Modifier.weight(1f), color = ink2)
                FlatIcon(GrooveIcons.Close, "Close", actions::back, tint = ink)
            }
            AnimatedContent(
                slide,
                transitionSpec = {
                    val fwd = targetState > initialState
                    (slideInHorizontally(spring(0.86f, 220f)) { if (fwd) it / 2 else -it / 2 } + fadeIn(tween(260)) + scaleIn(initialScale = 0.96f)) togetherWith
                        (slideOutHorizontally(tween(260)) { if (fwd) -it / 3 else it / 3 } + fadeOut(tween(200)))
                },
                modifier = Modifier.weight(1f),
                label = "stats_slide",
            ) { s ->
                Column(Modifier.fillMaxSize().padding(top = 16.dp)) {
                    when (s) {
                        0 -> SlideTime(minutes, StatsMath.monthlyMinutes(recent), wrapped?.totalPlays ?: stats.totalPlays, stats.likedCount, stats.playlistCount, ink, ink2)
                        1 -> SlideRotation(wrapped?.topTracks.orEmpty().map { Triple(it.title, it.artist, it.plays) to it.artworkUrl }
                            .ifEmpty { mostPlayed.map { Triple(it.title, it.artist, 0) to it.artworkUrl } }, wrapped?.topArtists.orEmpty().map { it.artist })
                        2 -> SlideClock(recent, wrapped?.topArtists.orEmpty().map { it.artist to it.plays })
                        else -> {
                            MonoLabel("04 · Your week", color = ink2)
                            Spacer(Modifier.height(12.dp))
                            com.groove.music.ui.screens.ai.WeekDiaryCard(main)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clayClick { slide = (slide - 1).coerceAtLeast(0) }.clay(if (dark) Clay.Cream else Clay.Satin, Radii.Circle), contentAlignment = Alignment.Center) {
                    Icon(GrooveIcons.ChevronLeft, contentDescription = "Previous slide", tint = p.ink, modifier = Modifier.size(20.dp))
                }
                Row(
                    Modifier
                        .weight(1f)
                        .height(52.dp)
                        .clayClick {
                            val text = "My $year on Groove: ${minutes / 60} hours of music, ${wrapped?.totalPlays ?: stats.totalPlays} plays." +
                                (wrapped?.topArtists?.firstOrNull()?.let { " Top artist: ${it.artist}." } ?: "")
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share"))
                        }
                        .clay(Clay.Bronze, Radii.Pill),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(GrooveIcons.Share, contentDescription = null, tint = p.onBronze, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Share this card", style = GrooveType.Button, color = p.onBronze)
                }
                Box(Modifier.size(52.dp).clayClick { slide = (slide + 1).coerceAtMost(count - 1) }.clay(if (dark) Clay.Cream else Clay.Satin, Radii.Circle), contentAlignment = Alignment.Center) {
                    Icon(GrooveIcons.ChevronRight, contentDescription = "Next slide", tint = p.ink, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.SlideTime(minutes: Long, monthly: List<Int>, plays: Int, liked: Int, playlists: Int, ink: Color, ink2: Color) {
    MonoLabel("01 · Time in sound", color = ink2)
    Spacer(Modifier.height(12.dp))
    CountUpText(minutes, GrooveType.Display.copy(fontSize = 84.sp, lineHeight = 84.sp), ink)
    Text("minutes listened", style = GrooveType.Section.copy(fontSize = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), color = ink)
    Spacer(Modifier.height(6.dp))
    val days = minutes / (60 * 24)
    Text(
        if (days >= 1) "About $days full day${if (days > 1) "s" else ""} of music." else "About ${minutes / 60} hours of music so far.",
        style = GrooveType.Body,
        color = ink2,
    )
    Spacer(Modifier.weight(1f))
    val max = (monthly.maxOrNull() ?: 0).coerceAtLeast(1)
    val peak = monthly.indices.maxByOrNull { monthly[it] } ?: 0
    Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        monthly.forEachIndexed { i, v ->
            val grow = remember { Animatable(0f) }
            LaunchedEffect(Unit) { kotlinx.coroutines.delay(i * 60L); grow.animateTo(1f, spring(0.55f, 140f)) }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight(((v / max.toFloat()).coerceIn(0.06f, 1f)) * grow.value)
                    .then(if (i == peak && v > 0) Modifier.clay(Clay.Bronze, RoundedCornerShape(6.dp), lift = 0.4f) else Modifier.background(ink.copy(alpha = 0.22f), RoundedCornerShape(6.dp))),
            )
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text("Jan", style = GrooveType.Small, color = ink2, modifier = Modifier.weight(1f))
        Text("Peak · ${Months[peak]}", style = GrooveType.Small, color = ink2)
        Text("Dec", style = GrooveType.Small, color = ink2, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
    Spacer(Modifier.height(22.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(plays.toLong() to "plays", liked.toLong() to "songs saved", playlists.toLong() to "playlists").forEach { (v, label) ->
            Column(Modifier.weight(1f).background(ink.copy(alpha = 0.08f), Radii.Tile).padding(14.dp)) {
                CountUpText(v, GrooveType.Numeric.copy(fontSize = 24.sp), ink)
                Text(label, style = GrooveType.Small, color = ink2)
            }
        }
    }
}

@Composable
private fun ColumnScope.SlideRotation(top: List<Pair<Triple<String, String, Int>, String?>>, artists: List<String>) {
    val p = groove
    MonoLabel("02 · Heavy rotation")
    Spacer(Modifier.height(10.dp))
    Text("The songs you couldn't put down", style = GrooveType.Hero, color = p.ink)
    Spacer(Modifier.height(18.dp))
    if (top.isEmpty()) {
        Text("Play a few songs and your top tracks will show up here.", style = GrooveType.Body, color = p.inkSecondary)
    }
    top.take(5).forEachIndexed { i, (info, art) ->
        val (title, artist, plays) = info
        Row(Modifier.fillMaxWidth().height(64.dp).riseIn(i, "rot_$title"), verticalAlignment = Alignment.CenterVertically) {
            Text("${i + 1}", style = GrooveType.Numeric.copy(fontSize = 22.sp), color = if (i == 0) p.bronzeInk else p.inkSecondary, modifier = Modifier.width(30.dp))
            Art(art, title, Modifier.size(48.dp), Radii.Thumb)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(artist, style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (plays > 0) Text("$plays", style = GrooveType.MonoNum, color = p.inkSecondary)
        }
    }
    if (artists.isNotEmpty()) {
        Spacer(Modifier.height(18.dp))
        Text("Top artists", style = GrooveType.Meta, color = p.inkSecondary)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            artists.take(3).forEachIndexed { i, a ->
                Row(Modifier.height(40.dp).riseIn(i, "art_$a").clay(Clay.Cream, Radii.Pill).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(a, style = GrooveType.ButtonS, color = p.ink, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.SlideClock(recent: List<CloudListeningHistoryItemDto>, artists: List<Pair<String, Int>>) {
    val p = groove
    val hour = StatsMath.peakHour(recent)
    val (headline, line) = StatsMath.persona(hour)
    MonoLabel("03 · Your listening clock")
    Spacer(Modifier.height(10.dp))
    Text(headline, style = GrooveType.Hero, color = p.ink)
    Spacer(Modifier.height(8.dp))
    Text(line, style = GrooveType.Body, color = p.inkSecondary)
    Spacer(Modifier.height(22.dp))
    val total = artists.take(5).sumOf { it.second }.coerceAtLeast(1)
    artists.take(5).forEachIndexed { i, (name, plays) ->
        val share = plays / total.toFloat()
        val grown by animateFloatAsState(share, spring(0.7f, 90f), label = "share$i")
        Column(Modifier.padding(bottom = 12.dp)) {
            Row {
                Text(name, style = GrooveType.BodyS.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = p.ink, modifier = Modifier.weight(1f), maxLines = 1)
                Text("${(share * 100).roundToInt()}%", style = GrooveType.MonoNum, color = p.inkSecondary)
            }
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(8.dp).clay(Clay.Well, Radii.Pill)) {
                Box(Modifier.fillMaxWidth(grown).fillMaxHeight().clay(if (i == 0) Clay.Bronze else Clay.Mocha, Radii.Pill, lift = 0f))
            }
        }
    }
    Spacer(Modifier.weight(1f))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).clay(Clay.Satin, Radii.Tile).padding(16.dp)) {
            Text(hour?.let { "%02d:00".format(it) } ?: "—", style = GrooveType.Numeric.copy(fontSize = 24.sp), color = p.ink)
            Text("peak hour", style = GrooveType.Small, color = p.inkSecondary)
        }
        Column(Modifier.weight(1f).clay(Clay.Satin, Radii.Tile).padding(16.dp)) {
            CountUpText(recent.map { it.artist }.distinct().size.toLong(), GrooveType.Numeric.copy(fontSize = 24.sp), p.ink)
            Text("artists played", style = GrooveType.Small, color = p.inkSecondary)
        }
    }
}
