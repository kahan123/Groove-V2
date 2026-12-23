package com.groove.music.lab

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.Track
import com.groove.music.social.GrooveSocial
import kotlinx.coroutines.delay
import java.net.URLEncoder

object LabRoutes {
    const val Home = "home"
    const val Search = "search"
    const val Hooks = "hooks"
    const val Library = "library"
    const val Social = "social?tab={tab}"
    const val Chat = "chat/{id}"
    const val Profile = "profile/{id}"
    const val Community = "community"
    const val Ai = "ai"
    const val Detail = "detail/{type}/{id}?title={title}&params={params}"
    const val Public = "public/{id}"
    const val Sound = "sound"
    const val Together = "together?tab={tab}"
    const val Import = "import?tab={tab}"
    const val Settings = "settings"
    const val Stats = "stats"
    const val Disliked = "disliked"
    const val Admin = "admin"
    const val AdminUser = "admin_user/{id}"

    val Tabs = setOf(Home, Search, Hooks, Library)

    fun detail(type: String, id: String, title: String = "", params: String = ""): String {
        fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
        return "detail/$type/${enc(id)}?title=${enc(title)}&params=${enc(params)}"
    }
    fun social(tab: String = "chats") = "social?tab=$tab"
    fun chat(userId: String) = "chat/$userId"
    fun profile(userId: String) = "profile/$userId"
    fun publicPlaylist(publicId: String) = "public/$publicId"
    fun together(tab: String = "jam") = "together?tab=$tab"
    fun importer(tab: String = "link") = "import?tab=$tab"
    fun adminUser(userId: String) = "admin_user/${URLEncoder.encode(userId, "UTF-8")}"
}

sealed interface LabSendPayload {
    data class Song(val track: Track) : LabSendPayload
    data class PlaylistItem(val playlist: Playlist) : LabSendPayload
    data class Clip(val track: Track, val clip: GrooveSocial.Clip, val label: String = "A hook from") : LabSendPayload
}

data class LabToastItem(
    val id: Long,
    val message: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
)

@Stable
class LabToastState {
    var current by mutableStateOf<LabToastItem?>(null)
        private set
    private var seq = 0L

    fun show(message: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        current = LabToastItem(++seq, message, actionLabel, onAction)
    }

    fun dismiss() {
        current = null
    }

    suspend fun autoDismissLoop() {
        val item = current ?: return
        delay(if (item.actionLabel != null) 4_200L else 2_400L)
        if (current?.id == item.id) current = null
    }
}

@Stable
class LabActions(
    val navigate: (String) -> Unit,
    val tab: (String) -> Unit,
    val back: () -> Unit,
    val openPlayer: () -> Unit,
    val closePlayer: () -> Unit,
    val openAccount: () -> Unit,
    val openQueue: () -> Unit,
    val openTrackMenu: (Track) -> Unit,
    val openAddToPlaylist: (Track) -> Unit,
    val openSend: (LabSendPayload) -> Unit,
    val toast: (String, String?, (() -> Unit)?) -> Unit,
) {
    fun notify(msg: String) = toast(msg, null, null)
    fun openDetail(type: String, id: String, title: String = "", params: String = "") =
        navigate(LabRoutes.detail(type, id, title, params))
    fun openArtist(id: String, name: String = "") = openDetail("artist", id, name)
    fun openAlbum(id: String, title: String = "") = openDetail("album", id, title)
    fun openRemotePlaylist(id: String, title: String = "") = openDetail("remote_playlist", id, title)
    fun openLocalPlaylist(id: String) = openDetail("local_playlist", id)
    fun openCategory(title: String, id: String, params: String = "") = openDetail("category", id, title, params)
    fun openSocial(tab: String = "chats") = navigate(LabRoutes.social(tab))
    fun openChat(userId: String) = navigate(LabRoutes.chat(userId))
    fun openProfile(userId: String) = navigate(LabRoutes.profile(userId))
    fun openPublic(publicId: String) = navigate(LabRoutes.publicPlaylist(publicId))
    fun openTogether(tab: String = "jam") = navigate(LabRoutes.together(tab))
    fun openImport(tab: String = "link") = navigate(LabRoutes.importer(tab))
    fun openAdminUser(userId: String) = navigate(LabRoutes.adminUser(userId))
}

val LocalLabActions = staticCompositionLocalOf<LabActions> { error("LabActions missing") }
val LocalLabBottomInset = compositionLocalOf<Dp> { 120.dp }
val LocalLabDark = compositionLocalOf { true }
val LocalLabDarkToggle = staticCompositionLocalOf<(Boolean) -> Unit> { {} }
