package com.groove.music.ui.screens.sound

import com.groove.music.ui.shell.tourTarget
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.domain.model.ReverbPreset
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClaySwitch
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.SwitchRow
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.riseIn
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.ScreenHeader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.sin


@Composable
fun SoundScreen(main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val state by main.playerState.collectAsStateWithLifecycle()
    val fx = state.audioFx

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
        item("head") {
            ScreenHeader("Sound", actions::back) {
                ClaySwitch(fx.enabled, main::toggleAudioFx, label = "Audio effects")
                Spacer(Modifier.width(10.dp))
            }
        }
        item("moods") {
            // Moods: one tap changes the whole feel.
            Column(Modifier.padding(horizontal = 20.dp).riseIn(0, "fx").tourTarget("sound_moods")) {
                val slowed = fx.playbackSpeed < 0.95f && fx.reverbPreset != ReverbPreset.NONE
                val nightcore = fx.playbackSpeed > 1.1f
                MoodPreset("Slowed + Reverb", "Slower, deeper, with a big hall around it", "0.85× speed", GrooveIcons.Moon, slowed, Modifier.fillMaxWidth()) {
                    if (slowed) main.clearMood() else main.applySlowedReverbPreset()
                }
                Spacer(Modifier.height(12.dp))
                MoodPreset("Nightcore", "Faster and brighter, no reverb", "1.25× speed", GrooveIcons.Bolt, nightcore, Modifier.fillMaxWidth()) {
                    if (nightcore) main.clearMood() else main.applyNightcorePreset()
                }
            }
        }
        item("spatial") {
            Column(Modifier.padding(top = 24.dp, start = 20.dp, end = 20.dp)) {
                Text("Spatial & dynamics", style = GrooveType.Section, color = p.ink)
                Text("Drag a knob up or down.", style = GrooveType.Small, color = p.inkSecondary)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(vertical = 18.dp, horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    ClayKnob("Bass", fx.bassBoostStrength / 1000f, "${(fx.bassBoostStrength / 10f).roundToInt()}%") { main.updateBassBoost((it * 1000).roundToInt()) }
                    ClayKnob("Width", (fx.stereoWidth - 0.5f) / 1.3f, "${(fx.stereoWidth * 100).roundToInt()}%") { main.updateStereoWidth(0.5f + it * 1.3f) }
                    ClayKnob("Speed", (fx.playbackSpeed - 0.5f) / 1f, "%.2f×".format(fx.playbackSpeed)) { main.setPlaybackSpeed(((0.5f + it) * 20).roundToInt() / 20f) }
                    val st = 12f * log2(fx.playbackPitch.coerceAtLeast(0.01f))
                    ClayKnob("Pitch", (st + 6f) / 12f, (if (st >= 0) "+" else "") + "%.0f st".format(st)) { v ->
                        val semis = (v * 12f - 6f).roundToInt()
                        main.setPlaybackPitch(Math.pow(2.0, semis / 12.0).toFloat())
                    }
                }
                Spacer(Modifier.height(12.dp))
                Column(Modifier.fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(horizontal = 16.dp, vertical = 6.dp)) {
                    SwitchRow("Loudness normalize", fx.enabled && fx.loudnessNormalize, main::toggleLoudnessNormalize, note = "Every song sits at the same level")
                    SwitchRow("Vocal reduce", fx.enabled && fx.vocalReduceEnabled, main::toggleVocalReduce, note = "Pulls the lead vocal back for sing-alongs")
                    SwitchRow("Spatial orbit", fx.enabled && fx.spatialOrbitEnabled, main::toggleSpatialOrbit, note = "Sound slowly circles around your head (best on headphones)")
                }
            }
        }
        item("note") {
            Text(
                "Effects follow you between songs. Speed and pitch reset when you turn effects off.",
                style = GrooveType.Small,
                color = p.inkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 32.dp, vertical = 24.dp),
            )
        }
    }
}

@Composable
private fun MoodPreset(title: String, body: String, meta: String, icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = groove
    val ink = if (on) p.onMocha else p.ink
    Row(
        modifier
            .height(96.dp)
            .clayClick(onClick = onClick)
            .clay(if (on) Clay.Mocha else Clay.Satin, RoundedCornerShape(22.dp))
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clay(if (on) Clay.Bronze else Clay.Well, Radii.Thumb), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = if (on) p.onBronze else p.ink, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = GrooveType.Item.copy(fontSize = 17.sp), color = ink, maxLines = 1)
            Text(body, style = GrooveType.Small, color = ink.copy(alpha = 0.78f), maxLines = 1)
            MonoLabel(meta, color = ink.copy(alpha = 0.6f))
        }
        Text(if (on) "On" else "Off", style = GrooveType.ButtonS, color = ink.copy(alpha = if (on) 1f else 0.55f))
    }
}

/** Rotary clay knob: drag up/down (or around) to turn. A bronze arc shows the value. */
@Composable
private fun ClayKnob(label: String, value: Float, display: String, onChange: (Float) -> Unit) {
    val p = groove
    val h = LocalHapticFeedback.current
    var local by remember { mutableFloatStateOf(value) }
    var active by remember { mutableStateOf(false) }
    if (!active) local = value.coerceIn(0f, 1f)
    val shown by animateFloatAsState(local, spring(0.8f, 500f), label = "knob")
    val press by animateFloatAsState(if (active) 0.94f else 1f, spring(0.5f, 600f), label = "knob_press")
    val change by rememberUpdatedState(onChange)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(76.dp)) {
        Box(
            Modifier
                .size(64.dp)
                .semantics { contentDescription = label; stateDescription = display }
                .pointerInput(Unit) {
                    var lastTick = 0
                    detectDragGestures(onDragStart = { active = true }, onDragEnd = { active = false; change(local) }, onDragCancel = { active = false }) { c, d ->
                        c.consume()
                        local = (local + (-d.y + d.x * 0.5f) / 260f).coerceIn(0f, 1f)
                        change(local)
                        val tick = (local * 20).toInt()
                        if (tick != lastTick) { lastTick = tick; h.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 4.dp.toPx()
                drawArc(p.wellShade.copy(alpha = 0.35f), 135f, 270f, false, style = Stroke(stroke, cap = StrokeCap.Round), topLeft = Offset(stroke, stroke), size = androidx.compose.ui.geometry.Size(size.width - 2 * stroke, size.height - 2 * stroke))
                drawArc(p.bronzeInk, 135f, 270f * shown, false, style = Stroke(stroke, cap = StrokeCap.Round), topLeft = Offset(stroke, stroke), size = androidx.compose.ui.geometry.Size(size.width - 2 * stroke, size.height - 2 * stroke))
            }
            Box(Modifier.size(44.dp).graphicsLayer { scaleX = press; scaleY = press; rotationZ = -135f + 270f * shown }.clay(Clay.Cream, RoundedCornerShape(50))) {
                Canvas(Modifier.fillMaxSize()) {
                    val a = (-90f) * (PI / 180f).toFloat()
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val r = size.width * 0.32f
                    drawCircle(p.bronzeInk, 3.dp.toPx(), c + Offset(cos(a) * r, sin(a) * r))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(display, style = GrooveType.MonoNum.copy(fontSize = 12.sp), color = p.ink)
        Text(label, style = GrooveType.Small, color = p.inkSecondary)
    }
}
