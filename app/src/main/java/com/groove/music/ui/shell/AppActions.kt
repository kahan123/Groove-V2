package com.groove.music.ui.shell

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import com.groove.music.domain.model.BrowseItem
import com.groove.music.domain.model.Track
import com.groove.music.ui.MainViewModel
import java.net.URLEncoder

/** Top-level destinations and full-screen routes. */
object Routes {
    const val Home = "home"
    const val Explore = "explore"
    const val Library = "library"
    const val Hooks = "hooks"
    const val Community = "community"
    const val Detail = "detail/{type}/{id}?title={title}&params={params}"
    const val Import = "import?tab={tab}"
    const val Settings = "settings"
    const val Disliked = "disliked"
    const val Stats = "stats"
    const val Together = "together?tab={tab}"
    const val Sound = "sound"
    const val Admin = "admin"
    const val AdminUser = "admin/user/{id}"
    const val Chat = "chat"
    const val Public = "public/{id}"
    const val Friends = "friends?tab={tab}"
    const val Profile = "profile/{id}"
    const val Messages = "messages"
    const val Thread = "chat/{id}"
    const val Notifications = "notifications"

    val tabs = listOf(Home, Explore, Hooks, Library)

    fun isTab(route: String?) = route in tabs
}

/** Where a track menu was opened from (decides which actions it offers). */
sealed interface MenuContext {
    data object General : MenuContext
    data class InPlaylist(val playlistId: String) : MenuContext
    data object NowPlaying : MenuContext
}

enum class PlayerStage { Artwork, Vinyl, Lyrics }

/** Overlays the shell owns (sheets, drawer, player). */
@Stable
class ShellUiState {
    var playerOpen by mutableStateOf(false)
    var playerStage by mutableStateOf(PlayerStage.Artwork)
    var accountOpen by mutableStateOf(false)
    var queueOpen by mutableStateOf(false)
    var posterOpen by mutableStateOf(false)
    var menu by mutableStateOf<Pair<Track, MenuContext>?>(null)
    var addToPlaylist by mutableStateOf<Track?>(null)
    var editTrack by mutableStateOf<Track?>(null)
    var sendToFriend by mutableStateOf<com.groove.music.ui.screens.social.SendItem?>(null)
}

/**
 * Everything a screen can do, in one place: playback, library actions, menus and navigation.
 * Provided to the whole tree through [LocalActions].
 */
@Stable
class AppActions(
    val main: MainViewModel,
    private val nav: NavHostController,
    val ui: ShellUiState,
    private val toasts: ToastState,
) {
    val player get() = main.playbackController

    // ---------------------------------------------------------------- playback
    fun play(track: Track, queue: List<Track> = listOf(track)) = player.playTrack(track, queue)
    fun playAll(tracks: List<Track>, start: Int = 0, shuffle: Boolean = false) {
        if (tracks.isNotEmpty()) player.playQueue(tracks, start, shuffle)
    }
    fun playNext(track: Track) { player.playNext(track); toast("Plays next: ${track.title}") }
    fun addToQueue(track: Track) { player.addToQueue(track); toast("Added to queue") }
    fun radio(track: Track) { player.startTrackRadio(track); toast("Smart radio from ${track.title}") }
    fun togglePlay() = player.togglePlayPause()
    fun next() = player.skipToNext()
    fun previous() = player.skipToPrevious()

    // ---------------------------------------------------------------- library
    fun like(track: Track) = main.toggleLike(track)
    fun dislike(track: Track) = main.toggleDislike(track)
    fun download(track: Track) = main.downloadToggle(track)
    fun menu(track: Track, context: MenuContext = MenuContext.General) { ui.menu = track to context }
    fun addToPlaylist(track: Track) { ui.addToPlaylist = track }
    fun editTrack(track: Track) { ui.editTrack = track }
    fun sendToFriend(item: com.groove.music.ui.screens.social.SendItem) { ui.sendToFriend = item }

    fun toast(message: String, action: String? = null, onAction: (() -> Unit)? = null) =
        toasts.show(message, action, onAction)

    // ---------------------------------------------------------------- overlays
    fun openPlayer(stage: PlayerStage? = null) {
        if (stage != null) ui.playerStage = stage
        ui.playerOpen = true
    }
    fun closePlayer() { ui.playerOpen = false }
    fun openAccount() { ui.accountOpen = true }
    fun openQueue() { ui.queueOpen = true }
    fun openPoster() { ui.posterOpen = true }

    // ---------------------------------------------------------------- navigation
    private fun enc(v: String) = URLEncoder.encode(v, "UTF-8")

    fun openDetail(type: String, id: String, title: String = "", params: String = "") {
        ui.playerOpen = false
        ui.accountOpen = false
        nav.navigate("detail/$type/${enc(id)}?title=${enc(title)}&params=${enc(params)}")
    }
    fun openPlaylist(id: String) = openDetail("local_playlist", id)
    fun openAlbum(browseId: String) = openDetail("album", browseId)
    fun openArtist(browseId: String) = openDetail("artist", browseId)

    fun openBrowseItem(item: BrowseItem, siblings: List<Track> = emptyList()) {
        when (item) {
            is BrowseItem.TrackItem -> play(item.track, siblings.ifEmpty { listOf(item.track) })
            is BrowseItem.AlbumItem -> openAlbum(item.album.browseId)
            is BrowseItem.ArtistItem -> openArtist(item.artist.browseId)
            is BrowseItem.PlaylistItem -> {
                val pl = item.playlist
                if (pl.isLocal && pl.browseId == null) openPlaylist(pl.id) else openDetail("remote_playlist", pl.browseId ?: pl.id)
            }
            is BrowseItem.MoodCategoryItem -> openDetail("category", item.category.browseId, item.category.title, item.category.params.orEmpty())
        }
    }

    fun tab(route: String) {
        ui.playerOpen = false
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun popToHome() {
        ui.playerOpen = false
        ui.accountOpen = false
        if (!nav.popBackStack(Routes.Home, inclusive = false)) tab(Routes.Home)
    }

    fun open(route: String) {
        ui.playerOpen = false
        ui.accountOpen = false
        nav.navigate(route) { launchSingleTop = true }
    }

    fun openImport(youtube: Boolean = false) = open("import?tab=${if (youtube) "youtube" else "link"}")
    fun openTogether(blend: Boolean = false) = open("together?tab=${if (blend) "blend" else "jam"}")
    fun openAdminUser(id: String) = open("admin/user/${enc(id)}")
    fun openChat() = open(Routes.Chat)
    fun openPublic(publicId: String) = open("public/${enc(publicId)}")

    fun back() { if (!nav.popBackStack()) tab(Routes.Home) }

    /** Set by the shell: lets any screen open Library on a given filter. */
    var libraryFilterSink: (com.groove.music.domain.model.LibraryFilter) -> Unit = {}
    /** Set by the shell: clears search history (owned by the Explore view model). */
    var clearSearchHistorySink: () -> Unit = {}

    fun openLibrary(filter: com.groove.music.domain.model.LibraryFilter) {
        libraryFilterSink(filter)
        tab(Routes.Library)
    }
}

val LocalActions = staticCompositionLocalOf<AppActions> { error("AppActions not provided") }
