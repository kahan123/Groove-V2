package com.groove.music.ui.screens.player

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.domain.model.Track
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.Art
import com.groove.music.ui.design.ArtAura
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.ClayChip
import com.groove.music.ui.design.ClaySlider
import com.groove.music.ui.design.EmptyState
import com.groove.music.ui.design.EqBars
import com.groove.music.ui.design.FlatIcon
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.HankenGrotesk
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.PlexMono
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Segmented
import com.groove.music.ui.design.Tag
import com.groove.music.ui.design.WellField
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.shell.ClaySheet
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.SheetHeader
import com.groove.music.ui.shell.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

// ---------------------------------------------------------------------------------------------
// Queue & sleep timer
// ---------------------------------------------------------------------------------------------

private fun hoursMinutes(ms: Long): String {
    val m = ms / 60_000L
    return if (m >= 60) "${m / 60} h ${"%02d".format(m % 60)} min" else "$m min"
}

@Composable
fun QueueSheet(main: MainViewModel, onDismiss: () -> Unit) {
    val p = groove
    val actions = LocalActions.current
    val state by main.playerState.collectAsStateWithLifecycle()
    val settings by main.userSettings.collectAsStateWithLifecycle()
    val disliked by main.dislikedTracks.collectAsStateWithLifecycle()
    val controller = main.playbackController
    val density = LocalDensity.current
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    val current = state.currentTrack
    val base = state.currentIndex + 1

    // Local copy of the upcoming songs so a drag can reorder instantly; committed on release.
    val upcoming = remember(state.queue, state.currentIndex) {
        val seen = HashMap<String, Int>()
        state.queue.drop(base.coerceAtLeast(0)).map { t ->
            val n = seen.merge(t.id, 1, Int::plus) ?: 1
            "${t.id}#$n" to t
        }
    }
    var local by remember(upcoming) { mutableStateOf(upcoming) }
    var dragFrom by remember { mutableIntStateOf(-1) }
    var dragAt by remember { mutableIntStateOf(-1) }
    var dragDy by remember { mutableFloatStateOf(0f) }
    var savingName by remember { mutableStateOf<String?>(null) }
    var sleepChoice by remember { mutableStateOf<Int?>(null) }
    var fade by remember(settings.sleepFadeSeconds) { mutableFloatStateOf(settings.sleepFadeSeconds.toFloat()) }
    val rowPx = with(density) { 62.dp.toPx() }

    ClaySheet(onDismiss) {
        SheetHeader("Up next", onDismiss, closeIcon = GrooveIcons.ChevronDown)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = screenH * 0.82f)) {
            item("now") {
                Column(Modifier.padding(top = 8.dp).fillMaxWidth().clay(Clay.Satin, Radii.Tile).padding(14.dp)) {
                    if (current != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(contentAlignment = Alignment.Center) {
                                Art(current.artworkUrl, current.title, Modifier.size(48.dp), Radii.Thumb)
                                Box(Modifier.size(48.dp).background(p.scrim.copy(alpha = 0.35f), Radii.Thumb))
                                EqBars(state.isPlaying, color = Color.White, height = 14.dp)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(current.title, style = GrooveType.Item, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${current.artist} · now playing", style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(formatDuration(state.positionMs), style = GrooveType.MonoNum, color = p.inkSecondary)
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ClayButton("Refresh", { controller.rebuildSmartRadioTail(); actions.toast("Smart Queue refreshed") }, Modifier.weight(1f), kind = Clay.Cream, size = ButtonSize.Medium, icon = GrooveIcons.Refresh)
                        ClayButton("Clear", { controller.clearUpcomingQueue() }, Modifier.weight(1f), kind = Clay.Cream, size = ButtonSize.Medium, enabled = local.isNotEmpty())
                        ClayButton("Save", { savingName = savingName?.let { null } ?: "Queue · ${current?.title ?: "Groove"}" }, Modifier.weight(1f), kind = Clay.Cream, size = ButtonSize.Medium, enabled = state.queue.isNotEmpty())
                    }
                    com.groove.music.ui.screens.ai.TuneQueueBox(main, Modifier.padding(top = 12.dp))
                    AnimatedVisibility(savingName != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            WellField(savingName.orEmpty(), { savingName = it }, "Playlist name", Modifier.weight(1f), height = 44.dp)
                            Spacer(Modifier.width(8.dp))
                            ClayButton("Save", {
                                main.saveQueueAsPlaylist(savingName.orEmpty().ifBlank { "Saved queue" })
                                savingName = null
                            }, size = ButtonSize.Medium)
                        }
                    }
                    if (disliked.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text("Refreshing Smart Queue always skips your ${disliked.size} disliked song${if (disliked.size == 1) "" else "s"}.", style = GrooveType.Small, color = p.inkSecondary)
                    }
                }
            }
            item("count") {
                Row(Modifier.padding(top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${local.size} songs · ${hoursMinutes(local.sumOf { it.second.durationMs })}", style = GrooveType.ItemS.copy(fontSize = 13.sp), color = p.ink, modifier = Modifier.weight(1f))
                    if (local.size > 1) Text("Drag to reorder", style = GrooveType.Small, color = p.inkSecondary)
                }
            }
            if (local.isEmpty()) {
                item("empty") { Text("Nothing queued. Smart Queue will keep the music going.", style = GrooveType.BodyS, color = p.inkSecondary, modifier = Modifier.padding(vertical = 16.dp)) }
            }
            itemsIndexed(local, key = { _, (k, _) -> k }) { i, (_, t) ->
                val dragging = i == dragAt
                val lift by animateFloatAsState(if (dragging) 1f else 0f, spring(0.7f, 500f), label = "lift")
                val smart = state.smartQueueActive && t.id !in state.userAddedTrackIds
                Row(
                    Modifier
                        .then(if (dragging) Modifier else Modifier.animateItem())
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (dragging) dragDy else 0f
                            val s = 1f + lift * 0.03f
                            scaleX = s; scaleY = s
                        }
                        .fillMaxWidth()
                        .height(62.dp)
                        .then(if (lift > 0.01f) Modifier.clay(Clay.Cream, RoundedCornerShape(16.dp), lift = lift) else Modifier)
                        .clayClick(strength = 0.15f) { controller.jumpToQueueIndex(base + i) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(width = 36.dp, height = 62.dp)
                            .pointerInput(local.size) {
                                detectDragGestures(
                                    onDragStart = { dragFrom = i; dragAt = i; dragDy = 0f },
                                    onDragEnd = {
                                        if (dragFrom >= 0 && dragAt >= 0 && dragFrom != dragAt) controller.moveQueueItem(base + dragFrom, base + dragAt)
                                        dragFrom = -1; dragAt = -1; dragDy = 0f
                                    },
                                    onDragCancel = { local = upcoming; dragFrom = -1; dragAt = -1; dragDy = 0f },
                                ) { change, drag ->
                                    change.consume()
                                    dragDy += drag.y
                                    while (dragDy > rowPx / 2 && dragAt < local.lastIndex) {
                                        local = local.toMutableList().also { val x = it.removeAt(dragAt); it.add(dragAt + 1, x) }
                                        dragAt++; dragDy -= rowPx
                                    }
                                    while (dragDy < -rowPx / 2 && dragAt > 0) {
                                        local = local.toMutableList().also { val x = it.removeAt(dragAt); it.add(dragAt - 1, x) }
                                        dragAt--; dragDy += rowPx
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) { Icon(GrooveIcons.Drag, contentDescription = "Drag ${t.title}", tint = p.inkMuted, modifier = Modifier.size(18.dp)) }
                    Art(t.artworkUrl, t.title, Modifier.size(44.dp), RoundedCornerShape(11.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.title, style = GrooveType.Item.copy(fontSize = 14.5.sp), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t.artist, style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            if (smart) { Spacer(Modifier.width(6.dp)); Tag("Smart") }
                        }
                    }
                    FlatIcon(GrooveIcons.Close, "Remove from queue", { controller.removeQueueItem(base + i) }, box = 36.dp, iconSize = 16.dp, tint = p.inkSecondary)
                }
            }
            item("sleep") {
                Column(Modifier.padding(top = 20.dp).fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(GrooveIcons.Moon, contentDescription = null, tint = p.ink, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Sleep timer", style = GrooveType.Item.copy(fontSize = 16.sp), color = p.ink, modifier = Modifier.weight(1f))
                        val remaining = state.sleepTimerRemainingMs
                        if (remaining != null) {
                            Text(formatDuration(remaining), style = GrooveType.Numeric.copy(fontSize = 20.sp), color = p.bronzeInk)
                            Spacer(Modifier.width(4.dp))
                            FlatIcon(GrooveIcons.Close, "Turn off sleep timer", { controller.setSleepTimer(null); sleepChoice = null }, box = 32.dp, iconSize = 14.dp)
                        } else {
                            Text("Off", style = GrooveType.MonoNum, color = p.inkSecondary)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15, 30, 45, 60).forEach { m ->
                            ClayChip("$m min", sleepChoice == m && state.sleepTimerRemainingMs != null, { sleepChoice = m; controller.setSleepTimer(m); actions.toast("Music stops in $m minutes") }, Modifier.weight(1f), height = 40.dp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    ClayChip("End of current track", sleepChoice == 0 && state.sleepTimerRemainingMs != null, {
                        sleepChoice = 0
                        val left = (state.durationMs - state.positionMs).coerceAtLeast(1_000L)
                        controller.setSleepTimerMillis(left)
                        actions.toast("Music stops after this song")
                    }, Modifier.fillMaxWidth(), height = 40.dp)
                    Spacer(Modifier.height(14.dp))
                    Row {
                        Text("Fade out", style = GrooveType.BodyS, color = p.ink, modifier = Modifier.weight(1f))
                        Text("${fade.toInt()} s of 60", style = GrooveType.MonoNum, color = p.inkSecondary)
                    }
                    Spacer(Modifier.height(8.dp))
                    ClaySlider(fade, { fade = it }, range = 0f..60f, onValueChangeFinished = { main.updateSleepFadeSeconds(fade.toInt()) }, label = "Fade-out duration")
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Lyric poster
// ---------------------------------------------------------------------------------------------

private enum class Finish(val label: String) { Mocha("Oxblood"), Bronze("Graphite"), OffWhite("Paper"), Artwork("Artwork") }

@Composable
fun PosterSheet(main: MainViewModel, onDismiss: () -> Unit) {
    val p = groove
    val actions = LocalActions.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by main.playerState.collectAsStateWithLifecycle()
    val lyrics by main.lyrics.collectAsStateWithLifecycle()
    val track = state.currentTrack
    val lines = remember(lyrics) {
        val l = lyrics
        when {
            l == null -> emptyList()
            l.hasSyncedLyrics -> l.syncedLines.map { it.text.trim() }.filter { it.isNotBlank() }.distinct()
            else -> l.plainText.orEmpty().lines().map { it.trim() }.filter { it.isNotBlank() }.distinct()
        }
    }
    val startAt = remember(lyrics) {
        val l = lyrics
        if (l == null || !l.hasSyncedLyrics) 0
        else lines.indexOf(l.syncedLines.lastOrNull { it.timestampMs <= state.positionMs }?.text?.trim()).coerceAtLeast(0)
    }
    var picked by remember(lines) { mutableStateOf(lines.indices.drop(startAt).take(2).toSet()) }
    var finish by remember { mutableStateOf(Finish.Mocha) }
    var format by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val layer = rememberGraphicsLayer()

    ClaySheet(onDismiss) {
        SheetHeader("Lyric poster", onDismiss)
        if (track == null || lines.isEmpty()) {
            EmptyState(GrooveIcons.Lyrics, "No lyrics to share", "Open the lyrics for a song first, then make a poster from your favourite lines.")
            return@ClaySheet
        }
        val chosen = lines.filterIndexed { i, _ -> i in picked }
        val (w, h) = when (format) { 0 -> 228.dp to 285.dp; 1 -> 190.dp to 338.dp; else -> 240.dp to 240.dp }
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(w, h).clay(Clay.Satin, Radii.Card), contentAlignment = Alignment.Center) {
                // Laid out at 2x and scaled down so the saved image is sharp.
                Box(
                    Modifier
                        .requiredSize(w * 2, h * 2)
                        .graphicsLayer { scaleX = 0.5f; scaleY = 0.5f }
                        .drawWithContent {
                            layer.record { this@drawWithContent.drawContent() }
                            drawLayer(layer)
                        },
                ) { Poster(track, chosen, finish, w * 2) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                Finish.entries.forEach { f ->
                    val on = f == finish
                    val ring by animateFloatAsState(if (on) 1f else 0f, spring(0.5f, 500f), label = "ring")
                    Box(
                        Modifier
                            .size(32.dp)
                            .graphicsLayer { val s = 1f + ring * 0.12f; scaleX = s; scaleY = s }
                            .clayClick(strength = 0.6f, label = f.label) { finish = f }
                            .then(
                                when (f) {
                                    Finish.Mocha -> Modifier.clay(Clay.Bronze, Radii.Circle)
                                    Finish.Bronze -> Modifier.background(Color(0xFF292929), Radii.Circle)
                                    Finish.OffWhite -> Modifier.background(Color(0xFFEDEDE4), Radii.Circle)
                                    Finish.Artwork -> Modifier.clay(Clay.Satin, Radii.Circle)
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (f == Finish.Artwork) Art(track.artworkUrl, track.title, Modifier.size(32.dp), Radii.Circle)
                        if (on) Box(Modifier.size(8.dp).background(if (f == Finish.OffWhite) Color(0xFF111111) else Color.White, Radii.Circle))
                    }
                }
            }
            Segmented(listOf("4:5", "9:16", "1:1"), format, { format = it }, Modifier.width(150.dp), height = 34.dp)
        }
        Spacer(Modifier.height(14.dp))
        Row {
            Text("Choose up to 4 lines", style = GrooveType.BodyS, color = p.ink, modifier = Modifier.weight(1f))
            MonoLabel("${picked.size} / 4")
        }
        Spacer(Modifier.height(8.dp))
        Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).clay(Clay.Satin, Radii.Tile)) {
            LazyColumn(Modifier.padding(vertical = 4.dp)) {
                itemsIndexed(lines) { i, line ->
                    val on = i in picked
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clayClick(strength = 0.1f, role = androidx.compose.ui.semantics.Role.Checkbox, label = line) {
                                picked = if (on) picked - i else if (picked.size < 4) picked + i else picked.also { actions.toast("Four lines fit on a poster") }
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(22.dp).clay(if (on) Clay.Mocha else Clay.Well, RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
                            if (on) Icon(GrooveIcons.Check, contentDescription = null, tint = p.onMocha, modifier = Modifier.size(14.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(line, style = GrooveType.Body.copy(fontSize = 14.sp), color = p.ink)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ClayButton("Save image", {
                scope.launch {
                    busy = true
                    val bmp = layer.toImageBitmap().asAndroidBitmap()
                    val ok = withContext(Dispatchers.IO) { savePoster(context, bmp) }
                    busy = false
                    if (ok) actions.toast("Saved to Pictures/Groove") else sharePoster(context, bmp, track, chosen)
                }
            }, Modifier.weight(1.4f), icon = GrooveIcons.Download, enabled = picked.isNotEmpty(), loading = busy)
            ClayButton("Share", {
                scope.launch {
                    val bmp = layer.toImageBitmap().asAndroidBitmap()
                    sharePoster(context, bmp, track, chosen)
                }
            }, Modifier.weight(1f), kind = Clay.Cream, icon = GrooveIcons.Share, enabled = picked.isNotEmpty())
        }
    }
}

/** The poster itself, designed at 2x (width [w]). */
@Composable
private fun Poster(track: Track, lines: List<String>, finish: Finish, w: Dp) {
    val (bg, ink, sub) = when (finish) {
        Finish.Mocha -> Triple(Brush.linearGradient(listOf(Color(0xFFA94740), Color(0xFF931910), Color(0xFF5E100A))), Color(0xFFFFFFFF), Color(0xFFF4C9C3))
        Finish.Bronze -> Triple(Brush.linearGradient(listOf(Color(0xFF2E2E2E), Color(0xFF141414))), Color(0xFFF5F5F4), Color(0xFFA8A8A6))
        Finish.OffWhite -> Triple(Brush.linearGradient(listOf(Color(0xFFF4F4EE), Color(0xFFDDDDD0))), Color(0xFF111111), Color(0xFF5C5C5A))
        Finish.Artwork -> Triple(Brush.linearGradient(listOf(Color(0x99000000), Color(0xCC000000))), Color.White, Color(0xFFE6DCD2))
    }
    Box(Modifier.fillMaxSize().background(Color(0xFF111111))) {
        if (finish == Finish.Artwork) ArtAura(track.artworkUrl, Modifier.fillMaxSize(), alpha = 1f)
        Box(Modifier.fillMaxSize().background(bg))
        Column(Modifier.fillMaxSize().padding(36.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Art(track.artworkUrl, track.title, Modifier.size(68.dp), RoundedCornerShape(18.dp))
                Spacer(Modifier.width(18.dp))
                Column {
                    Text(track.title, style = GrooveType.Item.copy(fontSize = 24.sp), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, style = GrooveType.Meta.copy(fontSize = 22.sp), color = sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.weight(1f))
            val size = when {
                lines.size <= 1 -> 52.sp
                lines.size == 2 -> 46.sp
                else -> 38.sp
            } * (w.value / 456f).coerceIn(0.8f, 1.1f)
            Text(
                lines.joinToString("\n"),
                style = androidx.compose.ui.text.TextStyle(fontFamily = HankenGrotesk, fontWeight = FontWeight.Bold, fontSize = size, lineHeight = size * 1.18f, letterSpacing = (-0.02).sp),
                color = ink,
            )
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("GROOVE", style = androidx.compose.ui.text.TextStyle(fontFamily = PlexMono, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, letterSpacing = 3.sp), color = sub, modifier = Modifier.weight(1f))
                Box(Modifier.size(36.dp).background(Brush.radialGradient(listOf(Color(0xFFFF7A70), Color(0xFF931910))), Radii.Circle))
            }
        }
    }
}

private fun savePoster(context: Context, bmp: Bitmap): Boolean {
    if (Build.VERSION.SDK_INT < 29) return false
    return runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "groove_poster_${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Groove")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        context.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: return false
        true
    }.getOrDefault(false)
}

private suspend fun sharePoster(context: Context, bmp: Bitmap, track: Track, lines: List<String>) {
    val uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val out = File(dir, "groove_lyric_poster.png")
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out)
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, "“${lines.firstOrNull().orEmpty()}” — ${track.title} by ${track.artist}")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share lyric poster"))
}
