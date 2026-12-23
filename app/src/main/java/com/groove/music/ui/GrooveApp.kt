package com.groove.music.ui

import com.groove.music.ui.design.LocalLamp
import com.groove.music.ui.design.rememberLamp
import com.groove.music.ui.design.StageLight
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.groove.music.domain.model.AmbientPalette
import com.groove.music.ui.design.Clay
import com.groove.music.ui.design.GrooveMotion
import com.groove.music.ui.design.GrooveTheme
import com.groove.music.ui.design.Radii
import com.groove.music.ui.design.clay
import com.groove.music.ui.design.groove
import com.groove.music.ui.design.rememberReducedMotion
import com.groove.music.ui.screens.accounts.AccountsViewModel
import com.groove.music.ui.screens.account.AccountDrawer
import com.groove.music.ui.screens.admin.AdminScreen
import com.groove.music.ui.screens.admin.AdminUserScreen
import com.groove.music.ui.screens.auth.AuthScreen
import com.groove.music.ui.screens.detail.DetailScreen
import com.groove.music.ui.screens.disliked.DislikedScreen
import com.groove.music.ui.screens.explore.ExploreScreen
import com.groove.music.ui.screens.home.HomeScreen
import com.groove.music.ui.screens.home.HomeViewModel
import com.groove.music.ui.screens.importer.ImportScreen
import com.groove.music.ui.screens.library.LibraryScreen
import com.groove.music.ui.screens.library.LibraryViewModel
import com.groove.music.ui.screens.player.PlayerScreen
import com.groove.music.ui.screens.player.PosterSheet
import com.groove.music.ui.screens.player.QueueSheet
import com.groove.music.ui.screens.search.SearchViewModel
import com.groove.music.ui.screens.settings.SettingsScreen
import com.groove.music.ui.screens.sound.SoundScreen
import com.groove.music.ui.screens.stats.StatsScreen
import com.groove.music.ui.screens.together.TogetherScreen
import com.groove.music.ui.screens.update.UpdateDialog
import com.groove.music.ui.shell.AddToPlaylistSheet
import com.groove.music.ui.shell.AppActions
import com.groove.music.ui.shell.Dock
import com.groove.music.ui.shell.EditTrackSheet
import com.groove.music.ui.shell.LocalActions
import com.groove.music.ui.shell.MiniPlayer
import com.groove.music.ui.shell.Routes
import com.groove.music.ui.shell.ShellUiState
import com.groove.music.ui.shell.ToastHost
import com.groove.music.ui.design.LocalGlass
import com.groove.music.ui.design.Surface
import com.groove.music.ui.design.texture
import androidx.compose.ui.graphics.RectangleShape
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import com.groove.music.ui.shell.ToastState
import com.groove.music.ui.shell.tourTarget
import java.net.URLDecoder

/** Space screens leave at the bottom so content clears the mini player and dock. */
val LocalBottomInset = compositionLocalOf { 160.dp }

/** How far a message box must sit above the navigation bar to clear the mini player. */
val LocalMiniPlayerLift = compositionLocalOf { 0.dp }

/**
 * For a message box at the bottom of a screen: above the mini player while it shows, and right
 * on the keyboard while typing (the keyboard covers the mini player then).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun Modifier.composerInsets(): Modifier {
    val ime = WindowInsets.isImeVisible
    val lift = LocalMiniPlayerLift.current
    val bottom by androidx.compose.animation.core.animateDpAsState(if (ime) 0.dp else lift, androidx.compose.animation.core.tween(220), label = "composerLift")
    return this.navigationBarsPadding().padding(bottom = bottom)
}

private enum class Gate { Splash, Auth, Main }

@Composable
fun GrooveApp(mainViewModel: MainViewModel = hiltViewModel()) {
    val settings by mainViewModel.userSettings.collectAsStateWithLifecycle()
    val cloud by mainViewModel.cloudAccount.collectAsStateWithLifecycle()
    val addingAccount by mainViewModel.isAddingAnotherAccount.collectAsStateWithLifecycle()
    val update by mainViewModel.availableUpdate.collectAsStateWithLifecycle()
    val accounts: AccountsViewModel = hiltViewModel()
    val toasts = remember { ToastState() }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        accounts.onGoogleConsentResult(it.resultCode, it.data)
    }
    LaunchedEffect(accounts) {
        accounts.googleConsentRequests.collect { consent.launch(IntentSenderRequest.Builder(it.intentSender).build()) }
    }
    LaunchedEffect(accounts) { accounts.notices.collect { if (it.isNotBlank()) toasts.show(it) } }

    GrooveTheme(settings.themePack) {
        val p = groove
        val context = LocalContext.current
        val view = LocalView.current
        SideEffect {
            (context as? android.app.Activity)?.window?.let { w ->
                val c = WindowCompat.getInsetsController(w, view)
                c.isAppearanceLightStatusBars = !p.isDark
                c.isAppearanceLightNavigationBars = !p.isDark
                w.decorView.setBackgroundColor(android.graphics.Color.argb(255, (p.ground.red * 255).toInt(), (p.ground.green * 255).toInt(), (p.ground.blue * 255).toInt()))
            }
        }
        val gate = when {
            !cloud.isSessionLoaded -> Gate.Splash
            !cloud.isSignedIn || addingAccount -> Gate.Auth
            else -> Gate.Main
        }
        Box(Modifier.fillMaxSize().background(p.ground).texture(Surface.Ground, RectangleShape)) {
            AnimatedContent(
                gate,
                transitionSpec = {
                    (fadeIn(tween(420)) + scaleIn(tween(520, easing = GrooveMotion.Emphasized), initialScale = 1.04f)) togetherWith
                        (fadeOut(tween(260)) + scaleOut(tween(320), targetScale = 0.96f))
                },
                label = "gate",
            ) { g ->
                when (g) {
                    Gate.Splash -> Splash()
                    Gate.Auth -> AuthScreen(mainViewModel, accounts)
                    Gate.Main -> AppShell(mainViewModel, toasts)
                }
            }
            update?.let { UpdateDialog(it, mainViewModel) }
            if (gate != Gate.Main) {
                ToastHost(toasts, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 24.dp))
            }
        }
    }
}

@Composable
private fun Splash() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        com.groove.music.ui.design.GrooveLogo(size = 88.dp, contentDescription = "Groove")
    }
}

@Composable
private fun AppShell(main: MainViewModel, toasts: ToastState) {
    val p = groove
    val nav = rememberNavController()
    val ui = remember { ShellUiState() }
    val actions = remember(nav) { AppActions(main, nav, ui, toasts) }
    val homeVm: HomeViewModel = hiltViewModel()
    val searchVm: SearchViewModel = hiltViewModel()
    val libraryVm: LibraryViewModel = hiltViewModel()
    val player by main.playerState.collectAsStateWithLifecycle()
    val playlists by main.playlists.collectAsStateWithLifecycle()
    val pendingImport by main.pendingImportUrl.collectAsStateWithLifecycle()
    val notice by main.transientNotice.collectAsStateWithLifecycle()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val reduced = rememberReducedMotion()

    SideEffect {
        actions.libraryFilterSink = libraryVm::selectFilter
        actions.clearSearchHistorySink = searchVm::clearSearchHistory
    }
    LaunchedEffect(notice) { notice?.takeIf { it.isNotBlank() }?.let { toasts.show(it); main.dismissTransientNotice() } }
    LaunchedEffect(player.errorMessage) {
        player.errorMessage?.takeIf { it.isNotBlank() }?.let { toasts.show(it); main.playbackController.dismissError() }
    }
    LaunchedEffect(player.skippedSponsorNotice) {
        player.skippedSponsorNotice?.takeIf { it.isNotBlank() }?.let { toasts.show(it); main.playbackController.dismissSponsorNotice() }
    }
    LaunchedEffect(pendingImport) { if (!pendingImport.isNullOrBlank()) actions.openImport() }

    val navBottom: Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val hasTrack = player.currentTrack != null
    val onTab = Routes.isTab(route)
    val bottomInset = navBottom + 16.dp + (if (onTab) 76.dp else 0.dp) + (if (hasTrack) 74.dp else 0.dp) + 12.dp

    BackHandler(ui.accountOpen) { ui.accountOpen = false }

    val palette = player.ambientPalette
    val glow = if (palette == AmbientPalette.Default) emptyList() else listOf(Color(palette.vibrantArgb), Color(palette.dominantArgb), Color(palette.mutedArgb))
    val energy = player.fftBands.takeIf { it.isNotEmpty() }?.let { b -> b.take(6).average().toFloat() } ?: 0f

    // Frosted bars blur whatever scrolls under them.
    val haze = rememberHazeState()
    // What's new / Welcome, then the guided tour.
    val tour = remember { com.groove.music.ui.shell.TourController() }
    val cloudAcc by main.cloudAccount.collectAsStateWithLifecycle()
    val newAccount by main.newAccountId.collectAsStateWithLifecycle()
    com.groove.music.ui.shell.rememberStartupIntro(tour, cloudAcc.userId, newAccount, main::consumeNewAccount)
    // The mini player is 64dp tall and sits 12dp above the navigation bar.
    val miniLift = if (hasTrack && !onTab && !ui.playerOpen) 64.dp + 12.dp + 4.dp else 0.dp
    CompositionLocalProvider(LocalActions provides actions, LocalBottomInset provides bottomInset, LocalMiniPlayerLift provides miniLift, com.groove.music.ui.shell.LocalTour provides tour, LocalLamp provides rememberLamp()) {
        Box(Modifier.fillMaxSize().background(p.ground).texture(Surface.Ground, RectangleShape)) {
            StageLight(player.currentTrack?.artworkUrl, Modifier.fillMaxSize(), playing = player.isPlaying, fallback = glow) { energy }

            NavHost(
                navController = nav,
                startDestination = Routes.Home,
                modifier = Modifier.fillMaxSize().hazeSource(haze),
                enterTransition = {
                    if (reduced) fadeIn(tween(120))
                    else if (Routes.isTab(targetState.destination.route) && Routes.isTab(initialState.destination.route)) {
                        fadeIn(tween(260, delayMillis = 60)) + scaleIn(tween(420, easing = GrooveMotion.Emphasized), initialScale = 0.97f)
                    } else {
                        slideInHorizontally(tween(440, easing = GrooveMotion.Emphasized)) { (it * 0.3f).toInt() } + fadeIn(tween(300))
                    }
                },
                exitTransition = {
                    if (reduced) fadeOut(tween(100))
                    else if (Routes.isTab(targetState.destination.route) && Routes.isTab(initialState.destination.route)) fadeOut(tween(160))
                    else slideOutHorizontally(tween(440, easing = GrooveMotion.Emphasized)) { -(it * 0.12f).toInt() } + fadeOut(tween(360), targetAlpha = 0.2f)
                },
                popEnterTransition = {
                    if (reduced) fadeIn(tween(120))
                    else slideInHorizontally(tween(420, easing = GrooveMotion.Emphasized)) { -(it * 0.12f).toInt() } + fadeIn(tween(320), initialAlpha = 0.2f)
                },
                popExitTransition = {
                    if (reduced) fadeOut(tween(100))
                    else slideOutHorizontally(tween(360, easing = GrooveMotion.EmphasizedAccelerate)) { (it * 0.32f).toInt() } + fadeOut(tween(260))
                },
            ) {
                composable(Routes.Home) { HomeScreen(homeVm, main) }
                composable(Routes.Explore) { ExploreScreen(searchVm, main) }
                composable(Routes.Library) { LibraryScreen(libraryVm, main) }
                composable(Routes.Hooks) { com.groove.music.ui.screens.hooks.HooksScreen(main) }
                composable(Routes.Community) { com.groove.music.ui.screens.social.CommunityScreen(main) }
                composable(
                    Routes.Detail,
                    arguments = listOf(
                        navArgument("type") { type = NavType.StringType },
                        navArgument("id") { type = NavType.StringType },
                        navArgument("title") { type = NavType.StringType; defaultValue = "" },
                        navArgument("params") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { entry ->
                    fun arg(k: String) = runCatching { URLDecoder.decode(entry.arguments?.getString(k).orEmpty(), "UTF-8") }.getOrDefault("")
                    DetailScreen(arg("type"), arg("id"), arg("title"), arg("params"), main)
                }
                composable(Routes.Import, arguments = listOf(navArgument("tab") { type = NavType.StringType; defaultValue = "link" })) { e ->
                    ImportScreen(libraryVm, main, startOnYouTube = e.arguments?.getString("tab") == "youtube")
                }
                composable(Routes.Settings) { SettingsScreen(main) }
                composable(Routes.Disliked) { DislikedScreen(main) }
                composable(Routes.Stats) { StatsScreen(main) }
                composable(Routes.Together, arguments = listOf(navArgument("tab") { type = NavType.StringType; defaultValue = "jam" })) { e ->
                    TogetherScreen(main, startOnBlend = e.arguments?.getString("tab") == "blend")
                }
                composable(Routes.Sound) { SoundScreen(main) }
                composable(Routes.Admin) { AdminScreen(main) }
                composable(Routes.Chat) { com.groove.music.ui.screens.ai.ChatScreen(main) }
                composable(Routes.Friends, arguments = listOf(navArgument("tab") { type = NavType.StringType; defaultValue = "friends" })) { e ->
                    com.groove.music.ui.screens.social.FriendsScreen(main, e.arguments?.getString("tab") ?: "friends")
                }
                composable(Routes.Profile, arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                    com.groove.music.ui.screens.social.ProfileScreen(main, e.arguments?.getString("id").orEmpty())
                }
                composable(Routes.Messages) { com.groove.music.ui.screens.social.MessagesScreen(main) }
                composable(Routes.Thread, arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                    com.groove.music.ui.screens.social.ChatThreadScreen(main, e.arguments?.getString("id").orEmpty())
                }
                composable(Routes.Notifications) { com.groove.music.ui.screens.social.NotificationsScreen(main) }
                composable(Routes.Public, arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                    com.groove.music.ui.screens.ai.PublicPlaylistScreen(main, e.arguments?.getString("id").orEmpty())
                }
                composable(Routes.AdminUser, arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                    AdminUserScreen(main, URLDecoder.decode(e.arguments?.getString("id").orEmpty(), "UTF-8"))
                }
            }

            // Bottom chrome: toast, mini player, dock.
            CompositionLocalProvider(LocalGlass provides haze) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ToastHost(toasts)
                AnimatedVisibility(
                    hasTrack && !ui.playerOpen,
                    enter = slideInVertically(GrooveMotion.settle()) { it } + fadeIn(),
                    exit = slideOutVertically(tween(220)) { it } + fadeOut(tween(160)),
                ) {
                    Box(Modifier.tourTarget("mini_player")) {
                        MiniPlayer(
                            state = player,
                            onOpen = { actions.openPlayer() },
                            onToggle = actions::togglePlay,
                            onNext = actions::next,
                            onPrevious = actions::previous,
                            onLike = { player.currentTrack?.let(actions::like) },
                        )
                    }
                }
                AnimatedVisibility(
                    onTab && !ui.playerOpen,
                    enter = slideInVertically(GrooveMotion.settle()) { it } + fadeIn(),
                    exit = slideOutVertically(tween(200)) { it } + fadeOut(tween(140)),
                ) {
                    Dock(route, onSelect = actions::tab)
                }
            }
            }

            PlayerScreen(main, visible = ui.playerOpen && hasTrack, onClose = actions::closePlayer)

            AccountDrawer(main, open = ui.accountOpen, onClose = { ui.accountOpen = false })

            if (ui.queueOpen) QueueSheet(main) { ui.queueOpen = false }
            if (ui.posterOpen) PosterSheet(main) { ui.posterOpen = false }
            ui.addToPlaylist?.let { t -> AddToPlaylistSheet(t, playlists) { ui.addToPlaylist = null } }
            ui.editTrack?.let { t -> EditTrackSheet(t) { ui.editTrack = null } }
            ui.sendToFriend?.let { item -> com.groove.music.ui.screens.social.SendToFriendSheet(main, item) { ui.sendToFriend = null } }
            com.groove.music.ui.shell.OnboardingLayer(tour, actions, cloudAcc.username)
            // A tapped notification opens the chat, request or profile it's about.
            val pendingRoute by main.pendingRoute.collectAsStateWithLifecycle()
            LaunchedEffect(pendingRoute) {
                pendingRoute?.let { route ->
                    actions.open(route)
                    main.consumeRoute()
                }
            }
        }
    }
}
