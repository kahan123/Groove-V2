package com.groove.music.domain.model

/** Music services Groove can sign in with and import playlists from. */
enum class MusicService(val label: String, val providerKey: String) {
    SPOTIFY("Spotify", PlaylistSource.SPOTIFY),
    YOUTUBE("YouTube Music", PlaylistSource.YOUTUBE),
}

data class ConnectedService(
    val service: MusicService,
    val isConnected: Boolean = false,
    val accountName: String? = null,
    /** False when this build has no keys for the service (see README / local.properties). */
    val isAvailable: Boolean = true,
)

data class ConnectedAccounts(
    val spotify: ConnectedService = ConnectedService(MusicService.SPOTIFY),
    val youtube: ConnectedService = ConnectedService(MusicService.YOUTUBE),
) {
    fun of(service: MusicService) = if (service == MusicService.SPOTIFY) spotify else youtube
}

/** A playlist on Spotify / YouTube Music that the user can choose to import. */
data class ImportablePlaylist(
    val service: MusicService,
    val id: String,
    val name: String,
    val trackCount: Int,
    val artworkUrl: String?,
    val owner: String?,
    /** The account's liked songs, shown as a playlist. */
    val isLikedSongs: Boolean = false,
    /** Already in the library from an earlier import; importing again updates it. */
    val alreadyImported: Boolean = false,
)

data class AccountImportProgress(
    val service: MusicService,
    val playlistIndex: Int,
    val playlistCount: Int,
    val currentName: String,
    val songsDone: Int,
    val songsTotal: Int,
)

data class AccountImportResult(
    val name: String,
    val playlistId: String?,
    val matched: Int,
    val total: Int,
    val unmatched: List<String> = emptyList(),
    val error: String? = null,
)

data class AccountImportState(
    val service: MusicService? = null,
    val playlists: List<ImportablePlaylist> = emptyList(),
    val isLoadingPlaylists: Boolean = false,
    val progress: AccountImportProgress? = null,
    val results: List<AccountImportResult> = emptyList(),
    val error: String? = null,
) {
    val isImporting: Boolean get() = progress != null
}
