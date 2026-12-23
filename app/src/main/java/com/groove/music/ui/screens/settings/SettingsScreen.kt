package com.groove.music.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.BuildConfig
import com.groove.music.domain.model.AppIconStyle
import com.groove.music.domain.model.AudioQualityPreference
import com.groove.music.domain.model.StudioThemePack
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClaySlider
import com.groove.music.ui.design.GroovePalette
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.HairDivider
import com.groove.music.ui.design.MonoLabel
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Spinner
import com.groove.music.ui.design.SwitchRow
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.palette
import com.groove.music.ui.design.riseIn
import com.groove.music.ui.screens.account.formatBytes
import com.groove.music.ui.shell.ConfirmDialog
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.Routes
import com.groove.music.ui.shell.ScreenHeader

private val ThemeChoices = listOf(StudioThemePack.MONOCHROME_INK, StudioThemePack.DYNAMIC_ALBUM)

@Composable
fun SettingsScreen(main: MainViewModel) {
    val p = groove
    val actions = LocalActions.current
    val settings by main.userSettings.collectAsStateWithLifecycle()
    val cache by main.cacheSizeBytes.collectAsStateWithLifecycle()
    val disliked by main.dislikedTracks.collectAsStateWithLifecycle()
    val checking by main.isCheckingUpdate.collectAsStateWithLifecycle()
    val update by main.availableUpdate.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmClearCache by remember { mutableStateOf(false) }
    var crossfade by remember(settings.crossfadeSeconds) { mutableFloatStateOf(settings.crossfadeSeconds.toFloat()) }
    LaunchedEffect(Unit) { main.refreshCacheSize() }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let(main::exportVaultBackup) }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(main::importVaultBackup) }
    // Older saved packs map onto the two finishes: the light ones to Light, everything else to Dark.
    val pack = when (settings.themePack) { StudioThemePack.DYNAMIC_ALBUM, StudioThemePack.ANALOG_GOLD -> StudioThemePack.DYNAMIC_ALBUM; else -> StudioThemePack.MONOCHROME_INK }

    val bottom = com.groove.music.ui.LocalBottomInset.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom + 24.dp)) {
        item("head") { ScreenHeader("Settings", actions::back) }

        item("appearance") {
            Section("Appearance", 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ThemeChoices.forEach { t -> ThemeTile(t, t == pack, Modifier.weight(1f)) { main.setThemePack(t) } }
                }
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("App icon", style = GrooveType.Item, color = p.ink)
                        Text(settings.appIconStyle.label, style = GrooveType.Meta, color = p.inkSecondary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AppIconStyle.entries.forEach { s ->
                            val on = s == settings.appIconStyle
                            val ring by animateFloatAsState(if (on) 1f else 0f, spring(0.5f, 500f), label = "icon_ring")
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .graphicsLayer { val k = 1f + ring * 0.1f; scaleX = k; scaleY = k }
                                    .clayClick(strength = 0.6f, label = s.label) { main.setAppIconStyle(s) }
                                    .clay(Clay.Cream, RoundedCornerShape(11.dp))
                                    .background(androidx.compose.ui.graphics.Color(s.accentHex), RoundedCornerShape(11.dp))
                                    .then(if (on) Modifier.border(2.dp, p.bronzeInk, RoundedCornerShape(11.dp)) else Modifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(GrooveIcons.Wave, contentDescription = null, tint = if (s == AppIconStyle.MONOCHROME) androidx.compose.ui.graphics.Color(0xFF141414) else androidx.compose.ui.graphics.Color(0xFFDDDDD0), modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }

        item("playback") {
            Section("Playback", 1) {
                Row {
                    Text("Crossfade", style = GrooveType.Item, color = p.ink, modifier = Modifier.weight(1f))
                    Text(if (crossfade < 0.5f) "Off" else "${crossfade.toInt()} s", style = GrooveType.MonoNum, color = p.inkSecondary)
                }
                Spacer(Modifier.height(10.dp))
                ClaySlider(crossfade, { crossfade = it }, range = 0f..12f, onValueChangeFinished = { main.updateCrossfadeSeconds(crossfade.toInt()) }, label = "Crossfade")
                Spacer(Modifier.height(18.dp))
                Text("Audio quality", style = GrooveType.Item, color = p.ink)
                Spacer(Modifier.height(10.dp))
                Column(Modifier.fillMaxWidth().clay(Clay.Well, Radii.Tile).padding(4.dp)) {
                    AudioQualityPreference.entries.forEach { q ->
                        val on = q == settings.qualityPreference
                        val (title, note) = when (q) {
                            AudioQualityPreference.HIGHEST_OPUS -> "Ultra · Opus 160+" to "Best available, Hi-Res when offered"
                            AudioQualityPreference.BALANCED_M4A -> "Balanced · M4A" to "Great sound, lighter on data"
                            AudioQualityPreference.DATA_SAVER -> "Data saver" to "64 kbps on mobile data"
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .then(if (on) Modifier.clay(Clay.Cream, Radii.Input) else Modifier)
                                .clayClick(strength = 0.2f, role = androidx.compose.ui.semantics.Role.RadioButton) { main.updateQualityPreference(q) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(title, style = GrooveType.ItemS, color = p.ink)
                                Text(note, style = GrooveType.Small, color = p.inkSecondary)
                            }
                            val dot by animateFloatAsState(if (on) 1f else 0f, spring(0.5f, 600f), label = "q_dot")
                            Box(Modifier.size(20.dp).clay(Clay.Well, Radii.Circle), contentAlignment = Alignment.Center) {
                                Box(Modifier.size(10.dp).graphicsLayer { scaleX = dot; scaleY = dot }.background(p.bronzeInk, Radii.Circle))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                SwitchRow("Keep the music going", settings.autoRadioEnabled, main::updateAutoRadioEnabled, note = "Plays similar songs when your queue ends")
                SwitchRow("Smart Queue", settings.smartQueueEnabled, main::updateSmartQueueEnabled, note = "Learns from skips and likes")
                SwitchRow("Play album audio instead of music videos", settings.preferAlbumAudio, main::updatePreferAlbumAudio, note = "Keeps lyrics in time and skips video intros")
                SwitchRow("Groove AI", settings.aiEnabled, main::updateAiEnabled, note = "AI chat, describe-it playlists, song meanings, translations, your weekly diary. Uses your plays, likes and playlists for suggestions.")
                if (settings.aiEnabled) {
                    SwitchRow("AI DJ between songs", settings.aiDjEnabled, main::updateAiDjEnabled, note = "A short spoken intro as each song starts, in your phone's own voice, with the music lowered")
                }
                SwitchRow("Skip intros & sponsor segments", settings.sponsorBlockEnabled, main::updateSponsorBlockEnabled)
                SwitchRow("Skip silence", settings.skipSilenceEnabled, main::updateSkipSilenceEnabled)
                SwitchRow("Live waveform", settings.liveVisualizerEnabled, main::updateLiveVisualizerEnabled, note = "The seek bar dances with the music")
                SwitchRow("Remember speed & EQ per song", settings.perTrackMemoryEnabled, main::updatePerTrackMemoryEnabled)
                SwitchRow("Download liked songs on Wi-Fi", settings.autoCacheLikedWifi, main::updateAutoCacheLikedWifi)
            }
        }

        item("privacy") {
            Section("Privacy & data", 2) {
                SwitchRow("Incognito listening", settings.incognitoModeEnabled, main::toggleIncognitoMode, note = "Pauses history and hides your live presence", icon = GrooveIcons.Eye)
                HairDivider()
                LinkRow(GrooveIcons.ThumbDown, "Disliked songs", disliked.size.toString(), chevron = true) { actions.open(Routes.Disliked) }
                LinkRow(GrooveIcons.History, "Clear search history") { actions.clearSearchHistorySink(); actions.toast("Search history cleared") }
                LinkRow(GrooveIcons.Trash, "Clear audio cache", formatBytes(cache)) { confirmClearCache = true }
                LinkRow(GrooveIcons.Upload, "Export vault backup", ".json") { export.launch("groove-backup-${System.currentTimeMillis() / 1000}.json") }
                LinkRow(GrooveIcons.Download, "Restore from backup", ".json") { restore.launch(arrayOf("application/json", "text/plain", "*/*")) }
                HairDivider()
                LinkRow(GrooveIcons.Trash, "Delete cloud account", danger = true) { confirmDelete = true }
            }
        }

        item("social_privacy") {
            val cloud by main.cloudAccount.collectAsStateWithLifecycle()
            if (cloud.isSignedIn) {
                com.groove.music.ui.screens.social.PrivacySection(
                    main,
                    Modifier.padding(horizontal = 20.dp).padding(top = 22.dp),
                    inCard = true,
                )
            }
        }

        item("about") {
            Section("About", 3) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).clay(Clay.Bronze, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                        Icon(GrooveIcons.Wave, contentDescription = null, tint = p.onBronze, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Groove ${BuildConfig.VERSION_NAME}", style = GrooveType.Item, color = p.ink)
                        Text(
                            when {
                                checking -> "Checking…"
                                update != null -> "Version ${update?.latestVersionName} is available"
                                else -> "Build ${BuildConfig.VERSION_CODE}"
                            },
                            style = GrooveType.Meta,
                            color = if (update != null) p.bronzeInk else p.inkSecondary,
                        )
                    }
                    if (checking) Spinner(p.ink, 18.dp)
                    else Text("Check", style = GrooveType.Label, color = p.bronzeInk, modifier = Modifier.clayClick(strength = 0.4f) { main.checkForAppUpdates(silent = false) }.clay(Clay.Cream, Radii.Pill).padding(horizontal = 16.dp, vertical = 9.dp))
                }
                val tour = com.groove.music.ui.shell.LocalTour.current
                if (tour != null) {
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        com.groove.music.ui.design.ClayButton("What's new", { tour.showWhatsNew() }, kind = Clay.Cream, size = com.groove.music.ui.design.ButtonSize.Small, icon = GrooveIcons.Star)
                        com.groove.music.ui.design.ClayButton("Take the tour", { tour.startTour() }, kind = Clay.Cream, size = com.groove.music.ui.design.ButtonSize.Small, icon = GrooveIcons.Explore)
                    }
                }
            }
        }
    }

    if (confirmClearCache) ConfirmDialog("Clear audio cache?", "Streamed audio saved for faster replays is removed. Downloads you chose to keep stay.", "Clear", { main.clearCache() }, { confirmClearCache = false })
    if (confirmDelete) ConfirmDialog(
        "Delete your cloud account?",
        "Your playlists, likes and history are removed from Groove's servers on every device. This can't be undone.",
        "Delete account",
        { main.deleteCloudAccount() },
        { confirmDelete = false },
        destructive = true,
    )
}

@Composable
private fun Section(title: String, index: Int, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp).padding(top = 22.dp).riseIn(index, "settings_$title")) {
        MonoLabel(title, Modifier.padding(start = 4.dp, bottom = 10.dp))
        Column(Modifier.fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(16.dp), content = content)
    }
}

@Composable
private fun LinkRow(icon: ImageVector, label: String, value: String? = null, chevron: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
    val p = groove
    Row(Modifier.fillMaxWidth().height(52.dp).clayClick(strength = 0.15f, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = if (danger) p.alert else p.inkSecondary, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, style = GrooveType.Body.copy(fontWeight = FontWeight.Medium), color = if (danger) p.alert else p.ink, modifier = Modifier.weight(1f))
        value?.let { Text(it, style = GrooveType.MonoNum, color = p.inkSecondary) }
        if (chevron) { Spacer(Modifier.width(4.dp)); Icon(GrooveIcons.ChevronRight, contentDescription = null, tint = p.inkMuted, modifier = Modifier.size(16.dp)) }
    }
}

/** A tiny phone mock in that theme's colours: ground, a satin card, a bronze button. */
@Composable
private fun ThemeTile(pack: StudioThemePack, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = groove
    val t: GroovePalette = pack.palette()
    val lift by animateFloatAsState(if (selected) 1f else 0f, spring(0.55f, 420f), label = "theme_lift")
    Column(modifier.clayClick(strength = 0.5f, role = androidx.compose.ui.semantics.Role.RadioButton, label = pack.label, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .graphicsLayer { translationY = -lift * 4.dp.toPx() }
                .clay(Clay.Satin, Radii.Tile, lift = 0.6f + lift * 0.6f)
                .background(t.ground, Radii.Tile)
                .then(if (selected) Modifier.border(2.dp, p.bronzeInk, Radii.Tile) else Modifier)
                .padding(10.dp),
        ) {
            Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth(0.6f).height(6.dp).background(t.ink.copy(alpha = 0.8f), Radii.Pill))
                Box(Modifier.fillMaxWidth().weight(1f).background(Brush.verticalGradient(listOf(t.satinTop, t.satinBottom)), RoundedCornerShape(8.dp)))
                Box(Modifier.fillMaxWidth().height(14.dp).background(Brush.verticalGradient(listOf(t.bronzeTop, t.bronzeBottom)), Radii.Pill))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(pack.label, style = GrooveType.ItemS.copy(fontSize = 13.sp), color = if (selected) p.ink else p.inkSecondary)
    }
}
