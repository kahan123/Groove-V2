package com.groove.music.lab.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ThumbDownOffAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.groove.music.domain.model.StudioThemePack
import com.groove.music.lab.LabRoutes
import com.groove.music.lab.LocalLabActions
import com.groove.music.lab.LocalLabBottomInset
import com.groove.music.lab.LocalLabDark
import com.groove.music.lab.LocalLabDarkToggle
import com.groove.music.lab.design.GrooveGlyphs
import com.groove.music.lab.design.GrooveStatsBars
import com.groove.music.lab.design.LabAvatar
import com.groove.music.lab.design.LabBtnKind
import com.groove.music.lab.design.LabButton
import com.groove.music.lab.design.LabEmptyState
import com.groove.music.lab.design.LabField
import com.groove.music.lab.design.LabGroup
import com.groove.music.lab.design.LabHeader
import com.groove.music.lab.design.LabListRow
import com.groove.music.lab.design.LabRadii
import com.groove.music.lab.design.LabSectionHeader
import com.groove.music.lab.design.LabSheet
import com.groove.music.lab.design.LabTrackRow
import com.groove.music.lab.design.LabType
import com.groove.music.lab.design.formatBytes
import com.groove.music.lab.design.lab
import com.groove.music.lab.design.labRowPress
import com.groove.music.ui.MainViewModel

@Composable
fun LabAccountSheet(main: MainViewModel, onDismiss: () -> Unit) {
    val p = lab
    val actions = LocalLabActions.current
    val cloud by main.cloudAccount.collectAsState()
    val saved by main.savedAccounts.collectAsState()
    val dark = LocalLabDark.current
    val setDark = LocalLabDarkToggle.current

    LabSheet(onDismiss) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            LabAvatar(cloud.username ?: "G", size = 46.dp, online = cloud.isSignedIn)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(cloud.username ?: "Account", style = LabType.RowBold, color = p.ink)
                Text(cloud.email.orEmpty(), style = LabType.Meta, color = p.inkMuted)
            }
            LabButton(if (dark) "Light" else "Dark", { setDark(!dark) }, kind = LabBtnKind.Subtle, height = 34.dp, icon = if (dark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode)
        }
        HorizontalDivider(color = p.divider, thickness = 0.5.dp, modifier = Modifier.padding(vertical = 8.dp))
        LabListRow(Icons.Rounded.Group, "Social & Messages", onClick = { onDismiss(); actions.openSocial("chats") }, showDivider = true)
        LabListRow(GrooveGlyphs.Community, "Community", onClick = { onDismiss(); actions.navigate(LabRoutes.Community) }, showDivider = true)
        LabListRow(GrooveGlyphs.AcousticBars, "Sound Deck", onClick = { onDismiss(); actions.navigate(LabRoutes.Sound) }, showDivider = true)
        LabListRow(GrooveGlyphs.Stats, "Listening Stats", onClick = { onDismiss(); actions.navigate(LabRoutes.Stats) }, showDivider = true)
        LabListRow(GrooveGlyphs.Dislike, "Disliked Songs", onClick = { onDismiss(); actions.navigate(LabRoutes.Disliked) }, showDivider = true)
        LabListRow(GrooveGlyphs.DialGear, "Settings", onClick = { onDismiss(); actions.navigate(LabRoutes.Settings) }, showDivider = cloud.isAdmin)
        if (cloud.isAdmin) {
            LabListRow(Icons.Rounded.AdminPanelSettings, "Admin Console", tint = p.accent, onClick = { onDismiss(); actions.navigate(LabRoutes.Admin) })
        }
        if (saved.size > 1) {
            HorizontalDivider(color = p.divider, thickness = 0.5.dp, modifier = Modifier.padding(vertical = 6.dp))
            Text("Switch account", style = LabType.Group, color = p.inkSub, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            saved.forEach { acc ->
                val active = acc.userId == cloud.userId
                LabListRow(
                    icon = if (active) Icons.Rounded.Check else Icons.Rounded.PersonAdd,
                    title = acc.username,
                    subtitle = acc.email,
                    tint = if (active) p.accent else p.ink,
                    onClick = { if (!active) { main.switchSavedAccount(acc.userId); onDismiss() } },
                )
            }
        }
        HorizontalDivider(color = p.divider, thickness = 0.5.dp, modifier = Modifier.padding(vertical = 6.dp))
        LabListRow(Icons.Rounded.PersonAdd, "Add another account", tint = p.ink, onClick = { onDismiss(); main.openAddAccountScreen() }, showDivider = true)
        LabListRow(Icons.AutoMirrored.Rounded.Logout, "Sign Out", tint = p.danger, onClick = { onDismiss(); main.signOutCloudAccount() })
    }
}

@Composable
fun LabSettingsScreen(main: MainViewModel) {
    val p = lab
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val settings by main.userSettings.collectAsState()
    val cacheBytes by main.cacheSizeBytes.collectAsState()
    val dark = LocalLabDark.current
    val setDark = LocalLabDarkToggle.current
    LaunchedEffect(Unit) { main.refreshCacheSize() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom + 16.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        item("hdr") { LabHeader("Settings", onBack = { actions.back() }) }

        item("appearance") {
            LabGroup(title = "Appearance") {
                LabToggleRow("Dark Mode", "True black OLED appearance", dark) {
                    setDark(it)
                    main.setThemePack(if (it) StudioThemePack.OBSIDIAN_EMERALD else StudioThemePack.DYNAMIC_ALBUM)
                }
            }
        }

        item("playback") {
            LabGroup(title = "Playback & AI") {
                LabToggleRow("Auto Radio", "Keep playing similar songs when queue ends", settings.autoRadioEnabled) { main.updateAutoRadioEnabled(it) }
                LabGroupDivider()
                LabToggleRow("Groove AI", "Chat, mixes & playlist generation", settings.aiEnabled) { main.updateAiEnabled(it) }
                LabGroupDivider()
                LabToggleRow("Incognito Listening", "Pause play history & presence updates", settings.incognitoModeEnabled) { main.toggleIncognitoMode(it) }
            }
        }

        item("storage") {
            LabGroup(title = "Storage", footer = "Clearing the song cache only deletes cached audio files. Chats, friends, and Hooks stay saved.") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Song Cache", style = LabType.Row, color = p.ink, modifier = Modifier.weight(1f))
                    Text(formatBytes(cacheBytes), style = LabType.Time, color = p.inkSub)
                }
                LabGroupDivider()
                LabListRow(
                    icon = Icons.Rounded.DeleteOutline,
                    title = "Clear Song Cache",
                    tint = p.danger,
                    onClick = {
                        main.clearCache()
                        actions.notify("Cleared cached songs")
                    },
                )
            }
        }
    }
}

@Composable
fun LabStatsScreen(main: MainViewModel) {
    val p = lab
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val stats by main.listeningStats.collectAsState()
    val top by main.mostPlayedTracks.collectAsState()
    val hrs = (stats.totalListeningMs / 3_600_000f)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom)) {
        item("hdr") { LabHeader("Listening Stats", onBack = { actions.back() }) }
        item("grid") {
            Column(
                Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().clip(LabRadii.Panel).background(p.surface1).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    StatCell("${stats.totalPlays}", "Plays")
                    StatCell("%.1fh".format(hrs), "Time")
                    StatCell("${stats.likedCount}", "Liked")
                    StatCell("${stats.playlistCount}", "Lists")
                }
                if (top.isNotEmpty()) {
                    GrooveStatsBars(values = top.take(10).mapIndexed { i, _ -> (top.size - i).toFloat() })
                }
            }
        }
        if (top.isNotEmpty()) {
            item("top_hdr") { LabSectionHeader("Most Played", Modifier.padding(horizontal = 16.dp).padding(top = 20.dp, bottom = 6.dp)) }
            items(top, key = { it.id }) { t ->
                LabTrackRow(t, onClick = { main.playbackController.playTrackSmart(t) }, onMore = { actions.openTrackMenu(t) })
            }
        }
    }
}

@Composable
fun LabDislikedScreen(main: MainViewModel) {
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val disliked by main.dislikedTracks.collectAsState()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom)) {
        item("hdr") { LabHeader("Disliked Songs", onBack = { actions.back() }, subtitle = "Hidden from Smart Queue") }
        if (disliked.isEmpty()) item { LabEmptyState(Icons.Rounded.ThumbDownOffAlt, "No disliked songs", "Songs you dislike stay out of recommendations.") }
        else items(disliked, key = { it.id }) { t ->
            LabTrackRow(t, onClick = { main.playbackController.playTrackSmart(t) }, onMore = {
                main.toggleDislike(t)
                actions.notify("Restored ${t.title}")
            })
        }
    }
}

@Composable
fun LabAdminScreen(main: MainViewModel) {
    val p = lab
    val actions = LocalLabActions.current
    val bottom = LocalLabBottomInset.current
    val overview by main.adminOverview.collectAsState()
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { main.loadAdminOverview() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item("hdr") { LabHeader("Admin Console", onBack = { actions.back() }) }
        overview?.let { ov ->
            item("metrics") {
                Row(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(LabRadii.Panel).background(p.surface1).padding(vertical = 20.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    StatCell("${ov.summary.totalUsers}", "Users")
                    StatCell("${ov.summary.onlineNowCount}", "Online")
                    StatCell("${ov.summary.totalPlays}", "Plays")
                }
            }
            item("broadcast") {
                LabGroup(title = "Broadcast") {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LabField(title, { title = it }, "Headline", Modifier.fillMaxWidth())
                        LabField(body, { body = it }, "Message", Modifier.fillMaxWidth())
                        LabButton("Send Broadcast", {
                            main.createAdminMessage(title.trim(), body.trim(), "info", targetUserId = null, targetHandle = null, dismissible = true)
                            title = ""; body = ""
                        }, Modifier.fillMaxWidth(), kind = LabBtnKind.Primary, enabled = title.isNotBlank() && body.isNotBlank(), height = 42.dp)
                    }
                }
            }
            items(ov.users, key = { it.id }) { u ->
                Row(
                    Modifier.fillMaxWidth().height(60.dp).labRowPress { actions.openAdminUser(u.id) }.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LabAvatar(u.username, size = 38.dp, online = u.isOnline)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(u.username, style = LabType.RowBold, color = p.ink)
                        Text(u.email, style = LabType.Meta, color = p.inkMuted)
                    }
                    Text("${u.totalPlays}", style = LabType.Time, color = p.inkSub)
                }
            }
        }
    }
}

@Composable
fun LabAdminUserScreen(main: MainViewModel, userId: String) {
    val p = lab
    val actions = LocalLabActions.current
    val detail by main.adminUserDetail.collectAsState()
    LaunchedEffect(userId) { main.loadAdminUserDetail(userId) }
    Column(Modifier.fillMaxSize()) {
        LabHeader(detail?.user?.username ?: "User", onBack = { actions.back() }, subtitle = detail?.user?.email)
        detail?.let { d ->
            Row(
                Modifier.padding(16.dp).fillMaxWidth().clip(LabRadii.Panel).background(p.surface1).padding(vertical = 20.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                StatCell("${d.stats.totalPlays}", "Plays")
                StatCell("${d.stats.totalListeningMs / 60_000L}m", "Minutes")
            }
        }
    }
}
