package com.groove.music.ui.screens.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.groove.music.data.remote.cloud.CloudSyncRepository
import com.groove.music.domain.model.Album
import com.groove.music.domain.model.Artist
import com.groove.music.domain.model.BrowseItem
import com.groove.music.domain.model.HomeShelf
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.Track
import com.groove.music.domain.repository.LibraryRepository
import com.groove.music.domain.repository.MusicRepository
import com.groove.music.domain.usecase.DurationParser
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface DetailTarget {
    data class AlbumTarget(val browseId: String) : DetailTarget
    data class ArtistTarget(val browseId: String) : DetailTarget
    data class RemotePlaylistTarget(val browseId: String) : DetailTarget
    data class LocalPlaylistTarget(val playlistId: String) : DetailTarget
    data class CategoryTarget(val title: String, val browseId: String, val params: String?) : DetailTarget
}

data class DetailUiState(
    val isLoading: Boolean = true,
    val title: String = "",
    val subtitle: String = "",
    val description: String? = null,
    val artworkUrl: String? = null,
    val isCircularArtwork: Boolean = false,
    val isLocalPlaylist: Boolean = false,
    val localPlaylistId: String? = null,
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val extraShelves: List<HomeShelf> = emptyList(),
    val playlist: Playlist? = null,
    val duplicateCount: Int = 0,
    val errorMessage: String? = null,
)

@HiltViewModel
class DetailViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    private val libraryRepository: LibraryRepository,
    private val cloudSyncRepository: CloudSyncRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DetailUiState())
    val uiState: StateFlow<DetailUiState> = combine(
        _uiState,
        libraryRepository.observeLikedTrackIds(),
        libraryRepository.observeDislikedTrackIds(),
        libraryRepository.observeDownloadedTracks(),
    ) { state, likedIds, dislikedIds, downloadedTracks ->
        val dlIds = downloadedTracks.map { it.id }.toHashSet()
        fun Track.hydrate() = copy(
            isLiked = isLiked || id in likedIds,
            isDisliked = id in dislikedIds,
            isDownloaded = isDownloaded || id in dlIds,
        )
        state.copy(
            tracks = state.tracks.map { it.hydrate() },
            extraShelves = state.extraShelves.map { shelf ->
                shelf.copy(
                    items = shelf.items.map { item ->
                        if (item is BrowseItem.TrackItem) item.copy(track = item.track.hydrate()) else item
                    }
                )
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailUiState())

    private var loadJob: Job? = null

    fun load(target: DetailTarget) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.value = DetailUiState(isLoading = true)
            when (target) {
                is DetailTarget.AlbumTarget -> {
                    musicRepository.getAlbum(target.browseId)
                        .onSuccess { album ->
                            cloudSyncRepository.trackAction(
                                type = "detail_open_album",
                                targetId = target.browseId,
                                targetTitle = album.title,
                                targetSubtitle = album.artist,
                            )
                            _uiState.value = DetailUiState(
                                isLoading = false,
                                title = album.title,
                                subtitle = listOfNotNull(album.artist, album.year, "${album.tracks.size} tracks")
                                    .joinToString(" • "),
                                artworkUrl = album.artworkUrl,
                                tracks = album.tracks,
                            )
                        }
                        .onFailure { err ->
                            _uiState.update { it.copy(isLoading = false, errorMessage = err.localizedMessage) }
                        }
                }

                is DetailTarget.ArtistTarget -> {
                    musicRepository.getArtist(target.browseId)
                        .onSuccess { artist ->
                            cloudSyncRepository.trackAction(
                                type = "detail_open_artist",
                                targetId = target.browseId,
                                targetTitle = artist.name,
                            )
                            _uiState.value = DetailUiState(
                                isLoading = false,
                                title = artist.name,
                                subtitle = artist.subscriberCount ?: "Artist",
                                description = artist.description,
                                artworkUrl = artist.artworkUrl,
                                isCircularArtwork = true,
                                tracks = artist.topTracks,
                                albums = artist.albums,
                            )
                        }
                        .onFailure { err ->
                            _uiState.update { it.copy(isLoading = false, errorMessage = err.localizedMessage) }
                        }
                }

                is DetailTarget.RemotePlaylistTarget -> {
                    musicRepository.getPlaylist(target.browseId)
                        .onSuccess { pl ->
                            cloudSyncRepository.trackAction(
                                type = "detail_open_remote_playlist",
                                targetId = target.browseId,
                                targetTitle = pl.name,
                                numericValue = pl.tracks.size.toLong(),
                            )
                            _uiState.value = DetailUiState(
                                isLoading = false,
                                title = pl.name,
                                subtitle = pl.description?.takeIf { it.isNotBlank() }
                                    ?: DurationParser.formatCollectionSummary(pl.tracks.size, pl.totalDurationMs),
                                artworkUrl = pl.artworkUrl,
                                tracks = pl.tracks,
                            )
                        }
                        .onFailure { err ->
                            _uiState.update { it.copy(isLoading = false, errorMessage = err.localizedMessage) }
                        }
                }

                is DetailTarget.LocalPlaylistTarget -> {
                    var loggedOpen = false
                    libraryRepository.observePlaylistWithTracks(target.playlistId).collect { pl ->
                        if (pl != null) {
                            if (!loggedOpen) {
                                loggedOpen = true
                                cloudSyncRepository.trackAction(
                                    type = "detail_open_local_playlist",
                                    targetId = pl.id,
                                    targetTitle = pl.name,
                                    numericValue = pl.tracks.size.toLong(),
                                )
                            }
                            val seenSig = HashSet<String>(pl.tracks.size)
                            val dups = pl.tracks.count { t ->
                                !seenSig.add("${t.title.trim().lowercase()}::${t.artist.trim().lowercase()}")
                            }
                            _uiState.value = DetailUiState(
                                isLoading = false,
                                title = pl.name,
                                subtitle = pl.description?.takeIf { it.isNotBlank() }
                                    ?: DurationParser.formatCollectionSummary(pl.tracks.size, pl.totalDurationMs),
                                artworkUrl = pl.artworkUrl,
                                isLocalPlaylist = true,
                                localPlaylistId = pl.id,
                                tracks = pl.tracks,
                                playlist = pl,
                                duplicateCount = dups,
                            )
                        } else {
                            _uiState.update { it.copy(isLoading = false, errorMessage = "Playlist not found") }
                        }
                    }
                }

                is DetailTarget.CategoryTarget -> {
                    cloudSyncRepository.trackAction(
                        type = "detail_open_category",
                        targetId = target.browseId,
                        targetTitle = target.title,
                    )
                    musicRepository.getCategoryContent(target.browseId, target.params)
                        .onSuccess { shelves ->
                            val firstArt = shelves.firstOrNull()?.items?.firstOrNull()?.artworkUrl
                            val tracks = shelves.flatMap { shelf ->
                                shelf.items.filterIsInstance<BrowseItem.TrackItem>().map { it.track }
                            }
                            _uiState.value = DetailUiState(
                                isLoading = false,
                                title = target.title,
                                subtitle = "Moods & Genres",
                                artworkUrl = firstArt,
                                tracks = tracks,
                                extraShelves = shelves,
                            )
                        }
                        .onFailure { err ->
                            _uiState.update { it.copy(isLoading = false, errorMessage = err.localizedMessage) }
                        }
                }
            }
        }
    }

    fun removeTrackFromLocalPlaylist(playlistId: String, trackId: String) {
        viewModelScope.launch {
            libraryRepository.removeTrackFromPlaylist(playlistId, trackId)
            cloudSyncRepository.trackAction(
                type = "playlist_remove_track",
                targetId = playlistId,
                metadata = mapOf("trackId" to trackId),
                triggerVaultSync = true,
            )
        }
    }

    fun removeDuplicatesFromPlaylist(playlistId: String, onDone: (Int) -> Unit = {}) {
        viewModelScope.launch {
            val removed = libraryRepository.removeDuplicateTracksFromPlaylist(playlistId)
            if (removed > 0) {
                cloudSyncRepository.trackAction(
                    type = "playlist_deduplicate",
                    targetId = playlistId,
                    numericValue = removed.toLong(),
                    triggerVaultSync = true,
                )
            }
            onDone(removed)
        }
    }
}
