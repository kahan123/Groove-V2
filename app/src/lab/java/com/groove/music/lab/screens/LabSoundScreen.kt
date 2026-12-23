package com.groove.music.lab.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.groove.music.domain.model.EqualizerPreset
import com.groove.music.domain.model.ReverbPreset
import com.groove.music.lab.LocalLabActions
import com.groove.music.lab.LocalLabBottomInset
import com.groove.music.lab.design.GrooveEqCurve
import com.groove.music.lab.design.GrooveFader
import com.groove.music.lab.design.GrooveRocker
import com.groove.music.lab.design.LabChip
import com.groove.music.lab.design.LabGroup
import com.groove.music.lab.design.LabHeader
import com.groove.music.lab.design.LabType
import com.groove.music.lab.design.lab
import com.groove.music.ui.MainViewModel

@Composable
fun LabSoundScreen(main: MainViewModel) {
    val p = lab
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val settings by main.userSettings.collectAsState()
    val fx = settings.audioFx

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom + 20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item("head") { LabHeader("Sound Deck", onBack = { actions.back() }) }

        // Live animated EQ frequency response faceplate
        item("curve") {
            Column(
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.surface1)
                    .padding(16.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (fx.enabled) fx.preset.label else "Bypassed", style = LabType.RowBold, color = p.ink, modifier = Modifier.weight(1f))
                    Text(if (fx.enabled) "Active" else "Off", style = LabType.Meta, color = if (fx.enabled) p.live else p.inkMuted)
                }
                Spacer(Modifier.height(10.dp))
                GrooveEqCurve(
                    bassFraction = fx.bassBoostStrength / 1000f,
                    stereoWidth = fx.stereoWidth,
                    enabled = fx.enabled,
                )
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("60 Hz", style = LabType.Stamp, color = p.inkMuted)
                    Text("400 Hz", style = LabType.Stamp, color = p.inkMuted)
                    Text("2.4 kHz", style = LabType.Stamp, color = p.inkMuted)
                    Text("14 kHz", style = LabType.Stamp, color = p.inkMuted)
                }
            }
        }

        item("master") {
            LabGroup(title = "Processing") {
                LabToggleRow("Audio Effects", "EQ, bass boost, reverb & spatial", fx.enabled) { main.toggleAudioFx(it) }
                LabGroupDivider()
                LabToggleRow("Loudness Normalization", "Consistent volume across tracks", fx.loudnessNormalize) { main.toggleLoudnessNormalize(it) }
                LabGroupDivider()
                LabToggleRow("Spatial Orbit", "Subtle rotating soundstage", fx.spatialOrbitEnabled) { main.toggleSpatialOrbit(it) }
                LabGroupDivider()
                LabToggleRow("Vocal Reduce", "Attenuate centered vocals", fx.vocalReduceEnabled) { main.toggleVocalReduce(it) }
            }
        }

        item("presets") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Profiles", style = LabType.Group, color = p.inkSub, modifier = Modifier.padding(horizontal = 28.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(EqualizerPreset.entries) { preset ->
                        LabChip(preset.label, fx.preset == preset, { main.selectEqualizerPreset(preset) })
                    }
                }
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { LabChip("Slowed + Reverb", false, { main.applySlowedReverbPreset() }) }
                    item { LabChip("Nightcore", false, { main.applyNightcorePreset() }) }
                    items(ReverbPreset.entries) { rev ->
                        LabChip(rev.label, fx.reverbPreset == rev, { main.selectReverbPreset(rev) })
                    }
                }
            }
        }

        item("sliders") {
            LabGroup(title = "Tuning") {
                LabFaderRow("Bass Boost", "${fx.bassBoostStrength / 10}%", fx.bassBoostStrength / 1000f) { main.updateBassBoost((it * 1000f).toInt()) }
                LabGroupDivider()
                LabFaderRow("Speed", "%.2fx".format(fx.playbackSpeed), (fx.playbackSpeed - 0.5f) / 1.5f) { main.setPlaybackSpeed(0.5f + it * 1.5f) }
                LabGroupDivider()
                LabFaderRow("Pitch", "%.2fx".format(fx.playbackPitch), (fx.playbackPitch - 0.5f) / 1.5f) { main.setPlaybackPitch(0.5f + it * 1.5f) }
                LabGroupDivider()
                LabFaderRow("Stereo Width", "%.1fx".format(fx.stereoWidth), fx.stereoWidth / 2f) { main.updateStereoWidth(it * 2f) }
            }
        }

        item("playback") {
            LabGroup(title = "Playback") {
                LabFaderRow("Crossfade", "${settings.crossfadeSeconds}s", settings.crossfadeSeconds / 12f) { main.updateCrossfadeSeconds((it * 12f).toInt()) }
                LabGroupDivider()
                LabToggleRow("Skip Silence", "Trim dead air between tracks", settings.skipSilenceEnabled) { main.updateSkipSilenceEnabled(it) }
                LabGroupDivider()
                LabToggleRow("SponsorBlock", "Skip non-music video segments", settings.sponsorBlockEnabled) { main.updateSponsorBlockEnabled(it) }
                LabGroupDivider()
                LabToggleRow("Prefer Album Audio", "Use studio audio over music videos", settings.preferAlbumAudio) { main.updatePreferAlbumAudio(it) }
                LabGroupDivider()
                LabToggleRow("Smart Queue", "Reorder upcoming songs by mood", settings.smartQueueEnabled) { main.updateSmartQueueEnabled(it) }
            }
        }
    }
}

@Composable
internal fun LabGroupDivider() {
    HorizontalDivider(thickness = 0.5.dp, color = lab.divider, modifier = Modifier.padding(start = 16.dp))
}

@Composable
internal fun LabToggleRow(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    val p = lab
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = LabType.Row, color = p.ink)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = LabType.Meta.copy(fontSize = 12.5.sp), color = p.inkMuted)
        }
        GrooveRocker(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun LabFaderRow(label: String, valueText: String, fraction: Float, onValue: (Float) -> Unit) {
    val p = lab
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = LabType.Row, color = p.ink, modifier = Modifier.weight(1f))
            Text(valueText, style = LabType.Time, color = p.brass)
        }
        Spacer(Modifier.height(6.dp))
        GrooveFader(value = fraction.coerceIn(0f, 1f), onValueChange = onValue)
    }
}
