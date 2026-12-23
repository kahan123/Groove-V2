package com.groove.music.ui.screens.account

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import com.groove.music.ui.design.texture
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.design.ButtonSize
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.ClayButton
import com.groove.music.ui.design.ClaySwitch
import com.groove.music.ui.design.FlatIcon
import com.groove.music.ui.design.GroupLabel
import com.groove.music.ui.design.GrooveIcons
import com.groove.music.ui.design.GrooveType
import com.groove.music.ui.design.HairDivider
import com.groove.music.ui.design.LetterAvatar
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.Tag
import com.groove.music.ui.design.TagTone
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.clayClick
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.riseIn
import com.groove.music.ui.screens.stats.StatsMath
import com.groove.music.ui.shell.ConfirmDialog
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.Routes
import com.groove.music.ui.shell.relativeTime

@Composable
fun AccountDrawer(main: MainViewModel, open: Boolean, onClose: () -> Unit) {
    val p = groove
    val scrim by animateFloatAsState(if (open) 1f else 0f, tween(320), label = "scrim")
    if (scrim > 0.01f) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = scrim }
                .background(p.scrim)
                .clayClick(haptic = false, strength = 0f, label = "Close account", onClick = onClose),
        )
    }
    BackHandler(open, onClose)
    AnimatedVisibility(
        open,
        enter = slideInHorizontally(spring(0.82f, 260f)) { it } + fadeIn(tween(200)),
        exit = slideOutHorizontally(tween(260)) { it } + fadeOut(tween(220)),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            Column(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.93f)
                    .background(p.ground, RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp))
                    .texture(com.groove.music.ui.design.Surface.Ground, RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp))
                    .verticalScroll(rememberScrollState())
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                DrawerContent(main, onClose)
            }
        }
    }
}

@Composable
private fun ColumnScope.DrawerContent(main: MainViewModel, onClose: () -> Unit) {
    val p = groove
    val actions = LocalActions.current
    val cloud by main.cloudAccount.collectAsStateWithLifecycle()
    val saved by main.savedAccounts.collectAsStateWithLifecycle()
    val settings by main.userSettings.collectAsStateWithLifecycle()
    val disliked by main.dislikedTracks.collectAsStateWithLifecycle()
    val cache by main.cacheSizeBytes.collectAsStateWithLifecycle()
    val stats by main.listeningStats.collectAsStateWithLifecycle()
    val wrapped by main.cloudWrappedStats.collectAsStateWithLifecycle()
    val overview by main.adminOverview.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }

    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Account", style = GrooveType.TitleS, color = p.ink, modifier = Modifier.weight(1f))
        FlatIcon(GrooveIcons.Close, "Close", onClose)
    }

    // Profile card.
    Column(Modifier.riseIn(0, "acct_open").fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LetterAvatar(cloud.username ?: "G", size = 60.dp, online = cloud.isSignedIn)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(cloud.username ?: "Groove listener", style = GrooveType.Section, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                cloud.email?.takeIf { it.isNotBlank() }?.let { Text(it, style = GrooveType.Meta, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (cloud.isAdmin) Tag("Admin", tone = TagTone.Ink)
                    Tag("Cloud", tone = TagTone.Synced)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        HairDivider()
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(if (cloud.isSyncing) p.bronzeInk else p.sage, Radii.Circle))
            Spacer(Modifier.width(8.dp))
            Text(
                when {
                    cloud.isSyncing -> "Syncing…"
                    cloud.lastSyncAtMs > 0 -> "Synced ${relativeTime(cloud.lastSyncAtMs)} ago".replace("now ago", "just now")
                    else -> "Not synced yet"
                },
                style = GrooveType.Meta,
                color = p.inkSecondary,
                modifier = Modifier.weight(1f),
            )
            ClayButton("Sync now", main::syncCloudVaultNow, kind = Clay.Cream, size = ButtonSize.Small, icon = GrooveIcons.Refresh, loading = cloud.isSyncing)
        }
    }

    // Accounts on this device.
    Column(Modifier.riseIn(1, "acct_open")) {
        GroupLabel("Accounts on this device")
        Spacer(Modifier.height(8.dp))
        Column(Modifier.fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(horizontal = 16.dp, vertical = 4.dp)) {
            val others = saved.filter { it.userId != cloud.userId }
            Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                LetterAvatar(cloud.username ?: "G", size = 36.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(cloud.username ?: "You", style = GrooveType.ItemS, color = p.ink, maxLines = 1)
                    Text("Active", style = GrooveType.Small, color = p.inkSecondary)
                }
                Icon(GrooveIcons.Check, contentDescription = "Active", tint = p.bronzeInk, modifier = Modifier.size(20.dp))
            }
            others.forEach { acct ->
                HairDivider()
                Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                    LetterAvatar(acct.username, size = 36.dp, kind = Clay.Mocha)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(acct.username, style = GrooveType.ItemS, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(acct.email, style = GrooveType.Small, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(
                        "Switch",
                        style = GrooveType.Label,
                        color = p.bronzeInk,
                        modifier = Modifier.clayClick(strength = 0.4f) { main.switchSavedAccount(acct.userId); onClose() }.padding(10.dp),
                    )
                    FlatIcon(GrooveIcons.SignOut, "Remove ${acct.username}", { main.removeSavedAccount(acct.userId) }, box = 36.dp, iconSize = 18.dp, tint = p.inkSecondary)
                }
            }
            HairDivider()
            Row(
                Modifier.fillMaxWidth().height(60.dp).clayClick(strength = 0.15f) { onClose(); main.openAddAccountScreen() },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(36.dp).clay(Clay.Well, Radii.Circle), contentAlignment = Alignment.Center) {
                    Icon(GrooveIcons.Add, contentDescription = null, tint = p.ink, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text("Add another account", style = GrooveType.ItemS, color = p.ink)
            }
        }
    }

    // Listening card.
    val minutes = (wrapped?.totalListeningMs ?: stats.totalListeningMs) / 60_000L
    val week = remember(wrapped) { StatsMath.lastSevenDaysMinutes(wrapped?.recent.orEmpty()) }
    val topArtist = wrapped?.topArtists?.firstOrNull()?.artist
    Row(
        Modifier
            .riseIn(2, "acct_open")
            .fillMaxWidth()
            .clayClick(strength = 0.3f) { actions.open(Routes.Stats) }
            .clay(Clay.Satin, Radii.Card)
            .padding(18.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Listening so far", style = GrooveType.Meta, color = p.inkSecondary)
            Text("${minutes / 60}h ${minutes % 60}m", style = GrooveType.Numeric, color = p.ink)
            Text(
                listOfNotNull("${wrapped?.totalPlays ?: stats.totalPlays} plays", topArtist?.let { "$it on top" }).joinToString(" · "),
                style = GrooveType.Meta,
                color = p.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val max = (week.maxOrNull() ?: 0).coerceAtLeast(1)
        Row(Modifier.height(52.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            week.forEachIndexed { i, v ->
                val h by animateFloatAsState((v / max.toFloat()).coerceIn(0.12f, 1f), spring(0.6f, 120f), label = "bar$i")
                Box(
                    Modifier
                        .width(8.dp)
                        .fillMaxHeight(h)
                        .background(if (i == week.lastIndex) p.bronze else p.bronzeInk.copy(alpha = 0.45f), RoundedCornerShape(4.dp)),
                )
            }
        }
    }

    // Settings & privacy.
    Column(Modifier.riseIn(3, "acct_open")) {
        GroupLabel("Settings & privacy")
        Spacer(Modifier.height(8.dp))
        Column(Modifier.fillMaxWidth().clay(Clay.Satin, Radii.Card).padding(horizontal = 16.dp)) {
            DrawerRow(GrooveIcons.Volume, "Settings", chevron = true) { actions.open(Routes.Settings) }
            HairDivider()
            Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(GrooveIcons.Eye, contentDescription = null, tint = p.inkSecondary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(14.dp))
                Text("Private session", style = GrooveType.Body, color = p.ink, modifier = Modifier.weight(1f))
                ClaySwitch(settings.incognitoModeEnabled, main::toggleIncognitoMode, label = "Private session")
            }
            HairDivider()
            DrawerRow(GrooveIcons.Users, "Friends", chevron = true) { actions.open("friends?tab=friends") }
            HairDivider()
            DrawerRow(GrooveIcons.Chat, "Messages", chevron = true) { actions.open(Routes.Messages) }
            HairDivider()
            DrawerRow(GrooveIcons.Sparkle, "AI chat", chevron = true) { actions.openChat() }
            DrawerRow(GrooveIcons.Globe, "Community", chevron = true) { actions.open("community") }
            HairDivider()
            DrawerRow(GrooveIcons.User, "My profile", chevron = true) { main.cloudAccount.value.userId?.let { actions.open("profile/$it") } }
            HairDivider()
            DrawerRow(GrooveIcons.ThumbDown, "Disliked songs", value = "${disliked.size}", chevron = true) { actions.open(Routes.Disliked) }
            HairDivider()
            DrawerRow(GrooveIcons.Upload, "Import YouTube Music", chevron = true) { actions.openImport(youtube = true) }
            HairDivider()
            DrawerRow(GrooveIcons.History, "Clear search history") { actions.clearSearchHistorySink(); actions.toast("Search history cleared") }
            HairDivider()
            DrawerRow(GrooveIcons.Wave, "Clear audio cache", value = formatBytes(cache)) { main.clearCache(); actions.toast("Audio cache cleared") }
            HairDivider()
            DrawerRow(GrooveIcons.Trash, "Delete account", danger = true) { confirmDelete = true }
        }
    }

    if (cloud.isAdmin) {
        Row(
            Modifier
                .riseIn(4, "acct_open")
                .fillMaxWidth()
                .clayClick(strength = 0.3f) { actions.open(Routes.Admin) }
                .clay(Clay.Mocha, Radii.Card)
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).background(p.onMocha.copy(alpha = 0.12f), Radii.Thumb), contentAlignment = Alignment.Center) {
                Icon(GrooveIcons.Shield, contentDescription = null, tint = p.onMocha, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Admin console", style = GrooveType.Item.copy(fontSize = GrooveType.Section.fontSize.times(0.9f)), color = p.onMocha)
                val o = overview
                Text(
                    if (o != null) "${o.summary.onlineNowCount} online · ${o.messages.count { it.active }} live broadcasts" else "Users, broadcasts and activity",
                    style = GrooveType.Meta,
                    color = p.onMocha.copy(alpha = 0.75f),
                )
            }
            Icon(GrooveIcons.ChevronRight, contentDescription = null, tint = p.onMocha, modifier = Modifier.size(18.dp))
        }
    }

    Text(
        "Sign out",
        style = GrooveType.ItemS,
        color = p.inkSecondary,
        modifier = Modifier
            .riseIn(5, "acct_open")
            .align(Alignment.CenterHorizontally)
            .clayClick(strength = 0.4f) { confirmSignOut = true }
            .padding(12.dp),
    )
    Spacer(Modifier.height(8.dp))

    if (confirmDelete) {
        ConfirmDialog(
            "Delete your account?",
            "Your cloud library, likes and history are removed from Groove's servers. Songs on this phone stay.",
            "Delete",
            onConfirm = { main.deleteCloudAccount(); onClose() },
            onDismiss = { confirmDelete = false },
            destructive = true,
        )
    }
    if (confirmSignOut) {
        ConfirmDialog(
            "Sign out?",
            "Your library stays in the cloud. Sign in again any time.",
            "Sign out",
            onConfirm = { main.signOutCloudAccount(); onClose() },
            onDismiss = { confirmSignOut = false },
        )
    }
}

@Composable
private fun DrawerRow(icon: ImageVector, label: String, value: String? = null, chevron: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
    val p = groove
    Row(
        Modifier.fillMaxWidth().height(54.dp).clayClick(strength = 0.15f, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (danger) p.alert else p.inkSecondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, style = GrooveType.Body, color = if (danger) p.alert else p.ink, modifier = Modifier.weight(1f))
        value?.let { Text(it, style = GrooveType.BodyS, color = p.inkSecondary) }
        if (chevron) {
            Spacer(Modifier.width(6.dp))
            Icon(GrooveIcons.ChevronRight, contentDescription = null, tint = p.inkSecondary, modifier = Modifier.size(18.dp))
        }
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "%.1f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> "${bytes / 1_048_576L} MB"
    bytes >= 1024L -> "${bytes / 1024L} KB"
    else -> "$bytes B"
}
