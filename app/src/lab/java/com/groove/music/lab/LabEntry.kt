package com.groove.music.lab

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.groove.music.domain.model.StudioThemePack
import com.groove.music.domain.model.Track
import com.groove.music.lab.design.LabGrainBackdrop
import com.groove.music.lab.design.LabMotion
import com.groove.music.lab.design.LabTheme
import com.groove.music.lab.design.lab
import com.groove.music.lab.screens.LabAccountSheet
import com.groove.music.lab.screens.LabAdminScreen
import com.groove.music.lab.screens.LabAdminUserScreen
import com.groove.music.lab.screens.LabAiChatScreen
import com.groove.music.lab.screens.LabChatThreadScreen
import com.groove.music.lab.screens.LabCommunityScreen
import com.groove.music.lab.screens.LabDetailScreen
import com.groove.music.lab.screens.LabDislikedScreen
import com.groove.music.lab.screens.LabHomeScreen
import com.groove.music.lab.screens.LabHooksScreen
import com.groove.music.lab.screens.LabImportScreen
import com.groove.music.lab.screens.LabLibraryScreen
import com.groove.music.lab.screens.LabPlayerScreen
import com.groove.music.lab.screens.LabProfileScreen
import com.groove.music.lab.screens.LabPublicPlaylistScreen
import com.groove.music.lab.screens.LabQueueSheet
import com.groove.music.lab.screens.LabSearchScreen
import com.groove.music.lab.screens.LabSettingsScreen
import com.groove.music.lab.screens.LabSocialHubScreen
import com.groove.music.lab.screens.LabSoundScreen
import com.groove.music.lab.screens.LabStatsScreen
import com.groove.music.lab.screens.LabTogetherScreen
import com.groove.music.ui.MainViewModel
import com.groove.music.ui.screens.home.HomeViewModel
import com.groove.music.ui.screens.library.LibraryViewModel
import com.groove.music.ui.screens.search.SearchViewModel
import java.net.URLDecoder

@Composable
fun GrooveLabApp(mainViewModel: MainViewModel) {
    val settings by mainViewModel.userSettings.collectAsState()
    var dark by remember(settings.themePack) { mutableStateOf(settings.themePack != StudioThemePack.DYNAMIC_ALBUM) }

    CompositionLocalProvider(LocalLabDark provides dark, LocalLabDarkToggle provides { dark = it }) {
        LabTheme(dark = dark) {
            val cloud by mainViewModel.cloudAccount.collectAsState()
            val adding by mainViewModel.isAddingAnotherAccount.collectAsState()
            when {
                !cloud.isSignedIn || adding -> LabAuthScreen(mainViewModel, addingAnother = cloud.isSignedIn && adding)
                else -> LabShell(mainViewModel)
            }
        }
    }
}

private fun parseQueryParam(route: String, key: String): String {
    val qIdx = route.indexOf('?')
    if (qIdx < 0) return ""
    val query = route.substring(qIdx + 1)
    for (part in query.split('&')) {
        val eq = part.indexOf('=')
        if (eq > 0 && part.substring(0, eq) == key) {
            return runCatching { URLDecoder.decode(part.substring(eq + 1), "UTF-8") }.getOrDefault("")
        }
    }
    return ""
}

private fun decPath(s: String): String = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

@Composable
private fun LabShell(main: MainViewModel) {
    val p = lab
    val curtain = rememberLabCurtainController(LabRoutes.Home)
    val route = curtain.currentRoute
    val player by main.playerState.collectAsState()
    val notice by main.transientNotice.collectAsState()
    val toasts = remember { LabToastState() }

    val homeVm: HomeViewModel = hiltViewModel()
    val searchVm: SearchViewModel = hiltViewModel()
    val libraryVm: LibraryViewModel = hiltViewModel()

    var playerOpen by remember { mutableStateOf(false) }
    var accountOpen by remember { mutableStateOf(false) }
    var queueOpen by remember { mutableStateOf(false) }
    var menuTrack by remember { mutableStateOf<Track?>(null) }
    var playlistTrack by remember { mutableStateOf<Track?>(null) }
    var sendPayload by remember { mutableStateOf<LabSendPayload?>(null) }

    val actions = remember(curtain) {
        LabActions(
            navigate = { r -> curtain.navigate(r) },
            tab = { t -> curtain.selectTab(t) },
            back = { curtain.pop() },
            openPlayer = { playerOpen = true },
            closePlayer = { playerOpen = false },
            openAccount = { accountOpen = true },
            openQueue = { queueOpen = true },
            openTrackMenu = { menuTrack = it },
            openAddToPlaylist = { playlistTrack = it },
            openSend = { sendPayload = it },
            toast = { msg, act, cb -> toasts.show(msg, act, cb) },
        )
    }

    LaunchedEffect(notice) { notice?.takeIf { it.isNotBlank() }?.let { toasts.show(it); main.dismissTransientNotice() } }
    LaunchedEffect(player.errorMessage) { player.errorMessage?.takeIf { it.isNotBlank() }?.let { toasts.show(it); main.playbackController.dismissError() } }

    val pendingRoute by main.pendingRoute.collectAsState()
    LaunchedEffect(pendingRoute) {
        pendingRoute?.let { r ->
            main.consumeRoute()
            when {
                r.startsWith("chat/") -> actions.openChat(r.removePrefix("chat/"))
                r.startsWith("profile/") -> actions.openProfile(r.removePrefix("profile/"))
                r.startsWith("friends") -> actions.openSocial("friends")
                r == "notifications" -> actions.openSocial("updates")
                r == "community" -> actions.navigate(LabRoutes.Community)
                r == "messages" -> actions.openSocial("chats")
            }
        }
    }

    BackHandler(accountOpen) { accountOpen = false }

    val hasTrack = player.currentTrack != null
    val onTab = route in LabRoutes.Tabs
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomInset = navBottom + 16.dp + (if (onTab) 60.dp else 0.dp) + (if (hasTrack) 68.dp else 0.dp)

    CompositionLocalProvider(LocalLabActions provides actions, LocalLabBottomInset provides bottomInset) {
        Box(Modifier.fillMaxSize().background(p.canvas)) {
            LabCurtainHost(controller = curtain, modifier = Modifier.fillMaxSize()) { r ->
                val basePath = r.substringBefore('?')
                val isHooks = basePath == LabRoutes.Hooks
                Box(Modifier.fillMaxSize().background(if (isHooks) Color.Black else p.canvas)) {
                    if (!isHooks) LabGrainBackdrop()
                    when {
                        basePath == LabRoutes.Home -> LabHomeScreen(homeVm, main) { libraryVm.selectFilter(it) }
                        basePath == LabRoutes.Search -> LabSearchScreen(searchVm, main)
                        basePath == LabRoutes.Hooks -> LabHooksScreen(main)
                        basePath == LabRoutes.Library -> LabLibraryScreen(libraryVm, main)
                        basePath == "social" -> LabSocialHubScreen(main, parseQueryParam(r, "tab").ifBlank { "chats" })
                        basePath.startsWith("chat/") -> LabChatThreadScreen(main, decPath(basePath.removePrefix("chat/")))
                        basePath.startsWith("profile/") -> LabProfileScreen(main, decPath(basePath.removePrefix("profile/")))
                        basePath == LabRoutes.Community -> LabCommunityScreen(main)
                        basePath == LabRoutes.Ai -> LabAiChatScreen(main)
                        basePath.startsWith("detail/") -> {
                            val parts = basePath.removePrefix("detail/").split('/', limit = 2)
                            val type = parts.getOrNull(0).orEmpty()
                            val id = decPath(parts.getOrNull(1).orEmpty())
                            LabDetailScreen(type, id, parseQueryParam(r, "title"), parseQueryParam(r, "params"), main)
                        }
                        basePath.startsWith("public/") -> LabPublicPlaylistScreen(main, decPath(basePath.removePrefix("public/")))
                        basePath == LabRoutes.Sound -> LabSoundScreen(main)
                        basePath == "together" -> LabTogetherScreen(main, parseQueryParam(r, "tab") == "blend")
                        basePath == "import" -> LabImportScreen(libraryVm, main)
                        basePath == LabRoutes.Settings -> LabSettingsScreen(main)
                        basePath == LabRoutes.Stats -> LabStatsScreen(main)
                        basePath == LabRoutes.Disliked -> LabDislikedScreen(main)
                        basePath == LabRoutes.Admin -> LabAdminScreen(main)
                        basePath.startsWith("admin_user/") -> LabAdminUserScreen(main, decPath(basePath.removePrefix("admin_user/")))
                        else -> LabHomeScreen(homeVm, main) { libraryVm.selectFilter(it) }
                    }
                }
            }

            // Bottom chrome (opaque quiet dock + bottom velvet fade scrim so floating mini-player never cuts bright knobs)
            val hideChromeForChat = route.startsWith("chat/") || route == LabRoutes.Ai
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.45f to p.canvas.copy(alpha = 0.86f),
                            1f to p.canvas,
                        ),
                    ),
            ) {
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LabToastHost(toasts)
                    AnimatedVisibility(
                        visible = hasTrack && !playerOpen && !hideChromeForChat,
                        enter = slideInVertically(tween(220, easing = LabMotion.SilkEase)) { it } + fadeIn(tween(150)),
                        exit = slideOutVertically(tween(170, easing = LabMotion.SilkEase)) { it } + fadeOut(tween(110)),
                        modifier = if (!onTab) Modifier.padding(bottom = navBottom + 8.dp) else Modifier,
                    ) {
                        LabMiniPlayer(
                            state = player,
                            onOpen = { playerOpen = true },
                            onToggle = { main.playbackController.togglePlayPause() },
                            onNext = { main.playbackController.skipToNext() },
                            onPrevious = { main.playbackController.skipToPrevious() },
                            onLike = { player.currentTrack?.let(main::toggleLike) },
                        )
                    }
                    AnimatedVisibility(
                        visible = onTab && !playerOpen,
                        enter = fadeIn(tween(120)),
                        exit = fadeOut(tween(100)),
                    ) {
                        LabDock(route, onSelect = { actions.tab(it) })
                    }
                }
            }

            // Full-screen Now Playing Console
            LabPlayerScreen(main, visible = playerOpen && hasTrack, onClose = { playerOpen = false })

            // Shared sheets
            if (accountOpen) LabAccountSheet(main) { accountOpen = false }
            if (queueOpen) LabQueueSheet(main) { queueOpen = false }
            menuTrack?.let { t -> LabTrackSheet(main, t) { menuTrack = null } }
            playlistTrack?.let { t -> LabAddToPlaylistSheet(main, t) { playlistTrack = null } }
            sendPayload?.let { payload -> LabSendSheet(main, payload) { sendPayload = null } }
        }
    }
}
