package com.groove.music.data.remote.accounts

import android.content.Context
import android.net.Uri
import com.groove.music.data.remote.cloud.CloudHttpException
import com.groove.music.data.remote.cloud.CloudSyncRepository
import com.groove.music.data.remote.dto.OAuthSignInRequestDto
import com.groove.music.data.remote.importer.ImportState
import com.groove.music.data.remote.importer.ImportOutcome
import com.groove.music.data.remote.importer.PlaylistImporter
import com.groove.music.domain.model.AccountImportProgress
import com.groove.music.domain.model.AccountImportResult
import com.groove.music.domain.model.AccountImportState
import com.groove.music.domain.model.ConnectedAccounts
import com.groove.music.domain.model.ConnectedService
import com.groove.music.domain.model.ImportablePlaylist
import com.groove.music.domain.model.MusicService
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.PlaylistSource
import com.groove.music.domain.repository.LibraryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Everything about Spotify / YouTube Music accounts: signing in to Groove with them, connecting
 * them for import, listing their playlists, importing the ones the user picks, and updating an
 * imported playlist from its source later.
 *
 * Work runs in its own scope so an import keeps going if the user closes the sheet.
 */
@Singleton
class AccountImportRepository @Inject constructor(
    private val spotifyAuth: SpotifyAuthManager,
    private val spotifyApi: SpotifyWebApi,
    private val youtube: YouTubeAccountManager,
    private val importer: PlaylistImporter,
    private val libraryRepository: LibraryRepository,
    private val cloudSyncRepository: CloudSyncRepository,
    private val cloudClient: com.groove.music.data.remote.cloud.GrooveCloudClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.groove.music.Guard.handler)

    init {
        scope.launch {
            cloudClient.fetchOAuthConfig()
        }
    }

    val connectedAccounts: StateFlow<ConnectedAccounts> =
        youtube.connection.map { yt ->
            ConnectedAccounts(
                spotify = ConnectedService(MusicService.SPOTIFY, isConnected = false, accountName = null, isAvailable = false),
                youtube = ConnectedService(MusicService.YOUTUBE, yt.isConnected, yt.accountName, isAvailable = true),
            )
        }.stateIn(scope, SharingStarted.Eagerly, ConnectedAccounts())

    private val _state = MutableStateFlow(AccountImportState())
    val state: StateFlow<AccountImportState> = _state.asStateFlow()

    /** Groove playlist ids currently being updated from their source. */
    private val _refreshing = MutableStateFlow<Set<String>>(emptySet())
    val refreshing: StateFlow<Set<String>> = _refreshing.asStateFlow()

    /** Set after a successful sign-in/connect so the app can open the playlist picker once. */
    private val _pickerRequest = MutableStateFlow<MusicService?>(null)
    val pickerRequest: StateFlow<MusicService?> = _pickerRequest.asStateFlow()

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val notices = _notices.asSharedFlow()

    /** True while a provider sign-in is in flight (button spinners). */
    private val _busy = MutableStateFlow<MusicService?>(null)
    val busy: StateFlow<MusicService?> = _busy.asStateFlow()

    private var importJob: Job? = null

    // ---------------------------------------------------------------- Google / YouTube Music

    fun signInWithGoogle() {
        scope.launch {
            _busy.value = MusicService.YOUTUBE
            try {
                val token = youtube.accessToken(interactive = true)
                cloudSyncRepository.signInWithProvider(
                    OAuthSignInRequestDto(provider = "google", accessToken = token),
                    linkToCurrent = false,
                ).getOrElse {
                    notify(it.message ?: "Google sign-in failed.")
                    return@launch
                }
                youtube.markConnected(youtube.accountName(token))
                _pickerRequest.value = MusicService.YOUTUBE
            } catch (e: CancellationException) {
                throw e
            } catch (e: YouTubeSignInCancelled) {
                // User closed the Google sheet; nothing to say.
            } catch (e: Exception) {
                notify(e.message ?: "Google sign-in failed.")
            } finally {
                _busy.value = null
            }
        }
    }

    fun connectYouTube() {
        scope.launch {
            _busy.value = MusicService.YOUTUBE
            try {
                val token = youtube.accessToken(interactive = true)
                youtube.markConnected(youtube.accountName(token))
                if (cloudSyncRepository.accountState.value.isSignedIn) {
                    // Link so "Continue with Google" opens this same Groove account later. Optional.
                    cloudSyncRepository.signInWithProvider(
                        OAuthSignInRequestDto(provider = "google", accessToken = token),
                        linkToCurrent = true,
                    )
                }
                _pickerRequest.value = MusicService.YOUTUBE
            } catch (e: CancellationException) {
                throw e
            } catch (e: YouTubeSignInCancelled) {
            } catch (e: Exception) {
                notify(e.message ?: "Couldn't connect YouTube Music.")
            } finally {
                _busy.value = null
            }
        }
    }

    // ---------------------------------------------------------------- Accounts

    fun disconnect(service: MusicService) {
        scope.launch {
            when (service) {
                MusicService.SPOTIFY -> Unit
                MusicService.YOUTUBE -> youtube.disconnect()
            }
            if (_state.value.service == service && !_state.value.isImporting) _state.value = AccountImportState()
            notify("${service.label} disconnected")
        }
    }

    fun consumePickerRequest() {
        _pickerRequest.value = null
    }

    // ---------------------------------------------------------------- Browse + import

    fun loadPlaylists(service: MusicService) {
        scope.launch {
            _state.update {
                it.copy(
                    service = service,
                    playlists = emptyList(),
                    isLoadingPlaylists = true,
                    error = null,
                    results = if (it.isImporting) it.results else emptyList(),
                )
            }
            val listed = runCatching {
                when (service) {
                    MusicService.SPOTIFY -> emptyList()
                    MusicService.YOUTUBE -> youtube.importablePlaylists(youtube.accessToken(interactive = true))
                }
            }
            listed.onSuccess { playlists ->
                val marked = playlists.map { p ->
                    p.copy(alreadyImported = libraryRepository.findPlaylistBySource(service.providerKey, p.id) != null)
                }
                _state.update { it.copy(playlists = marked, isLoadingPlaylists = false) }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                if (err is SpotifyNotConnected) spotifyAuth.disconnect()
                _state.update {
                    it.copy(
                        isLoadingPlaylists = false,
                        error = if (err is YouTubeSignInCancelled) null else err.message ?: "Couldn't load your playlists.",
                    )
                }
            }
        }
    }

    fun importPlaylists(service: MusicService, selection: List<ImportablePlaylist>) {
        if (selection.isEmpty() || _state.value.isImporting) return
        importJob = scope.launch {
            _state.update { it.copy(results = emptyList(), error = null) }
            val results = mutableListOf<AccountImportResult>()
            selection.forEachIndexed { index, playlist ->
                _state.update {
                    it.copy(
                        progress = AccountImportProgress(service, index + 1, selection.size, playlist.name, 0, playlist.trackCount),
                    )
                }
                val result = try {
                    val outcome = importOne(service, playlist) { done, total ->
                        _state.update { s ->
                            s.copy(progress = s.progress?.copy(songsDone = done, songsTotal = total))
                        }
                    }
                    AccountImportResult(outcome.playlist.name, outcome.playlist.id, outcome.matchedCount, outcome.totalCount, outcome.unmatched)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AccountImportResult(playlist.name, null, 0, playlist.trackCount, error = e.message ?: "Import failed")
                }
                results += result
                _state.update { it.copy(results = results.toList()) }
            }
            _state.update { s ->
                s.copy(
                    progress = null,
                    playlists = s.playlists.map { p ->
                        if (selection.any { it.id == p.id }) p.copy(alreadyImported = true) else p
                    },
                )
            }
            val ok = results.count { it.error == null }
            cloudSyncRepository.trackAction(
                type = "playlist_import",
                targetTitle = service.label,
                numericValue = ok.toLong(),
                triggerVaultSync = true,
            )
            notify(if (ok == 1) "Imported 1 playlist from ${service.label}" else "Imported $ok playlists from ${service.label}")
        }
    }

    fun cancelImport() {
        importJob?.cancel()
        _state.update { it.copy(progress = null) }
    }

    fun clearResults() {
        if (!_state.value.isImporting) _state.update { it.copy(results = emptyList(), error = null) }
    }

    /** "Update from Spotify / YouTube Music": makes an imported playlist match its source again. */
    fun refreshPlaylist(playlist: Playlist) {
        val source = playlist.source ?: return
        if (playlist.id in _refreshing.value) return
        scope.launch {
            _refreshing.update { it + playlist.id }
            try {
                val outcome = refreshFromSource(playlist, source)
                val missing = outcome.totalCount - outcome.matchedCount
                notify(
                    if (missing > 0) "Updated \"${playlist.name}\": ${outcome.matchedCount} songs, $missing not found"
                    else "Updated \"${playlist.name}\": ${outcome.matchedCount} songs"
                )
                cloudSyncRepository.trackAction("playlist_refresh", targetId = playlist.id, triggerVaultSync = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notify(e.message ?: "Couldn't update this playlist.")
            } finally {
                _refreshing.update { it - playlist.id }
            }
        }
    }

    private suspend fun refreshFromSource(playlist: Playlist, source: PlaylistSource): ImportOutcome {
        val accounts = connectedAccounts.value
        val asImportable = { service: MusicService ->
            ImportablePlaylist(
                service = service,
                id = source.id,
                name = playlist.name,
                trackCount = playlist.trackCount,
                artworkUrl = playlist.artworkUrl,
                owner = null,
                isLikedSongs = source.id == PlaylistSource.LIKED_ID || source.id == YouTubeAccountManager.LIKED_PLAYLIST_ID,
            )
        }
        return when (source.provider) {
            PlaylistSource.SPOTIFY -> when {
                source.url != null -> importFromLink(source.url, playlist.name)
                else -> error("Paste the Spotify playlist link in Import to refresh this playlist.")
            }
            PlaylistSource.YOUTUBE -> when {
                accounts.youtube.isConnected -> importOne(MusicService.YOUTUBE, asImportable(MusicService.YOUTUBE)) { _, _ -> }
                source.id != YouTubeAccountManager.LIKED_PLAYLIST_ID ->
                    importFromLink(source.url ?: "https://music.youtube.com/playlist?list=${source.id}", playlist.name)
                else -> error("Connect YouTube Music to update this playlist.")
            }
            else -> error("This playlist can't be updated automatically.")
        }
    }

    private suspend fun importFromLink(url: String, name: String): ImportOutcome {
        return when (val last = importer.importFromInput(url, customName = name).last()) {
            is ImportState.Completed -> ImportOutcome(last.playlist, last.matchedCount, last.totalCount, last.unmatched)
            is ImportState.Failed -> error(last.errorMessage)
            else -> error("Couldn't update this playlist.")
        }
    }

    private suspend fun importOne(
        service: MusicService,
        playlist: ImportablePlaylist,
        onProgress: suspend (Int, Int) -> Unit,
    ): ImportOutcome = when (service) {
        MusicService.SPOTIFY -> {
            val stubUrl = "https://open.spotify.com/playlist/${playlist.id}"
            importFromLink(stubUrl, playlist.name)
        }
        MusicService.YOUTUBE -> {
            val token = youtube.accessToken(interactive = false)
            val tracks = youtube.playlistTracks(token, playlist.id)
            if (tracks.isEmpty()) error("\"${playlist.name}\" has no playable videos.")
            onProgress(tracks.size, tracks.size)
            importer.saveYouTubeTracks(
                name = playlist.name,
                description = "From YouTube Music",
                artworkUrl = playlist.artworkUrl,
                tracks = tracks,
                source = PlaylistSource(
                    provider = PlaylistSource.YOUTUBE,
                    id = playlist.id,
                    url = if (playlist.isLikedSongs) null else "https://music.youtube.com/playlist?list=${playlist.id}",
                ),
            )
        }
    }

    private fun notify(message: String) {
        _notices.tryEmit(message)
    }
}
