package com.groove.music.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.groove.music.data.local.prefs.UserPreferencesDataStore
import com.groove.music.data.remote.cloud.CloudSyncRepository
import com.groove.music.data.remote.importer.ImportState
import com.groove.music.data.remote.importer.PlaylistImporter
import com.groove.music.domain.model.LibraryFilter
import com.groove.music.domain.model.LibrarySortOrder
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.Track
import com.groove.music.domain.repository.LibraryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LibraryUiState(
    val selectedFilter: LibraryFilter = LibraryFilter.PLAYLISTS,
    val sortOrder: LibrarySortOrder = LibrarySortOrder.RECENT,
    val playlists: List<Playlist> = emptyList(),
    val localTracks: List<Track> = emptyList(),
    val likedTracks: List<Track> = emptyList(),
    val downloadedTracks: List<Track> = emptyList(),
    val onRepeatTracks: List<Track> = emptyList(),
    val isScanningLocal: Boolean = false,
    val lastScanCount: Int? = null,
    val importState: ImportState = ImportState.Idle,
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val playlistImporter: PlaylistImporter,
    private val cloudSyncRepository: CloudSyncRepository,
    private val preferencesDataStore: UserPreferencesDataStore,
    private val localAudioImporter: com.groove.music.data.mediastore.LocalAudioImporter,
) : ViewModel() {

    private val filterFlow = MutableStateFlow(LibraryFilter.PLAYLISTS)
    private val sortFlow = MutableStateFlow(LibrarySortOrder.RECENT)
    private val scanningFlow = MutableStateFlow(false)
    private val lastScanCountFlow = MutableStateFlow<Int?>(null)
    private val importStateFlow = MutableStateFlow<ImportState>(ImportState.Idle)
    private var importJob: Job? = null

    val uiState: StateFlow<LibraryUiState> = combine(
        filterFlow,
        sortFlow,
        libraryRepository.observePlaylists(),
        libraryRepository.observeLocalTracks(),
        libraryRepository.observeLikedTracks(),
        libraryRepository.observeDownloadedTracks(),
        libraryRepository.observeMostPlayedTracks(30),
        scanningFlow,
        lastScanCountFlow,
        importStateFlow,
        libraryRepository.observeDislikedTrackIds(),
    ) { values ->
        val filter = values[0] as LibraryFilter
        val sort = values[1] as LibrarySortOrder
        @Suppress("UNCHECKED_CAST")
        val playlists = values[2] as List<Playlist>
        @Suppress("UNCHECKED_CAST")
        val local = sortTracks(values[3] as List<Track>, sort)
        @Suppress("UNCHECKED_CAST")
        val liked = sortTracks(values[4] as List<Track>, sort)
        @Suppress("UNCHECKED_CAST")
        val downloaded = sortTracks(values[5] as List<Track>, sort)
        @Suppress("UNCHECKED_CAST")
        val onRepeatRaw = values[6] as List<Track>
        @Suppress("UNCHECKED_CAST")
        val dislikedIds = values[10] as Set<String>
        val onRepeat = onRepeatRaw.map { it.copy(isDisliked = it.id in dislikedIds) }
        val scanning = values[7] as Boolean
        val scanCount = values[8] as Int?
        val importState = values[9] as ImportState

        val sortedPlaylists = when (sort) {
            LibrarySortOrder.RECENT -> playlists.sortedByDescending { it.updatedAt }
            LibrarySortOrder.TITLE -> playlists.sortedBy { it.name.lowercase() }
            LibrarySortOrder.ARTIST -> playlists.sortedBy { it.name.lowercase() }
            LibrarySortOrder.DURATION -> playlists.sortedWith(
                compareByDescending<Playlist> { it.totalDurationMs }.thenByDescending { it.trackCount }
            )
        }

        LibraryUiState(
            selectedFilter = filter,
            sortOrder = sort,
            playlists = sortedPlaylists,
            localTracks = local,
            likedTracks = liked,
            downloadedTracks = downloaded,
            onRepeatTracks = onRepeat,
            isScanningLocal = scanning,
            lastScanCount = scanCount,
            importState = importState,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun selectFilter(filter: LibraryFilter) {
        filterFlow.value = filter
        cloudSyncRepository.trackAction("library_filter_change", targetId = filter.name, targetTitle = filter.label)
    }

    fun selectSortOrder(order: LibrarySortOrder) {
        sortFlow.value = order
        cloudSyncRepository.trackAction("library_sort_change", targetId = order.name, targetTitle = order.label)
    }

    fun createPlaylist(name: String, description: String? = null) {
        viewModelScope.launch {
            val created = libraryRepository.createPlaylist(name = name, description = description)
            cloudSyncRepository.trackAction(
                type = "playlist_create",
                targetId = created.id,
                targetTitle = created.name,
                targetSubtitle = created.description,
                triggerVaultSync = true,
            )
        }
    }

    fun renamePlaylist(playlistId: String, newName: String, newDescription: String? = null) {
        viewModelScope.launch {
            libraryRepository.renamePlaylist(playlistId, newName, newDescription)
            cloudSyncRepository.trackAction(
                type = "playlist_rename",
                targetId = playlistId,
                targetTitle = newName,
                targetSubtitle = newDescription,
                triggerVaultSync = true,
            )
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            preferencesDataStore.recordDeletedPlaylistId(playlistId)
            libraryRepository.deletePlaylist(playlistId)
            cloudSyncRepository.trackAction(
                type = "playlist_delete",
                targetId = playlistId,
                triggerVaultSync = true,
            )
        }
    }

    fun scanLocalAudio() {
        viewModelScope.launch {
            scanningFlow.value = true
            val count = runCatching { libraryRepository.scanLocalAudio() }.getOrDefault(0)
            lastScanCountFlow.value = count
            scanningFlow.value = false
            cloudSyncRepository.trackAction(
                type = "local_scan",
                numericValue = count.toLong(),
                triggerVaultSync = true,
            )
        }
    }

    /** "Add from files": copies the picked songs into Music/Groove, then refreshes Local files. */
    fun importAudioFiles(uris: List<android.net.Uri>, onDone: (String) -> Unit) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            scanningFlow.value = true
            val result = localAudioImporter.import(uris)
            val count = runCatching { libraryRepository.scanLocalAudio() }.getOrDefault(0)
            lastScanCountFlow.value = count
            scanningFlow.value = false
            onDone(
                buildList {
                    if (result.added > 0) add("Added ${result.added} ${if (result.added == 1) "song" else "songs"} to Music/Groove")
                    if (result.alreadyThere > 0) add("${result.alreadyThere} already there")
                    if (result.failed > 0) add("${result.failed} couldn't be added")
                }.joinToString(" · ").ifBlank { "Nothing added" }
            )
            if (result.added > 0) {
                cloudSyncRepository.trackAction(type = "local_import", numericValue = result.added.toLong())
            }
        }
    }

    fun startPlaylistImport(rawInput: String, customName: String?) {
        importJob?.cancel()
        importJob = viewModelScope.launch {
            playlistImporter.importFromInput(rawInput, customName)
                .catch { err ->
                    emit(ImportState.Failed(err.message ?: "Failed to import playlist"))
                }
                .collect { state ->
                    importStateFlow.value = state
                    if (state is ImportState.Completed) {
                        cloudSyncRepository.trackAction(
                            type = "playlist_import",
                            targetId = state.playlist.id,
                            targetTitle = state.playlist.name,
                            numericValue = state.playlist.trackCount.toLong(),
                            metadata = mapOf(
                                "matched" to state.matchedCount.toString(),
                                "total" to state.totalCount.toString(),
                            ),
                            triggerVaultSync = true,
                        )
                    }
                }
        }
    }

    fun resetImportState() {
        importJob?.cancel()
        importStateFlow.value = ImportState.Idle
    }

    private fun sortTracks(tracks: List<Track>, order: LibrarySortOrder): List<Track> = when (order) {
        LibrarySortOrder.RECENT -> tracks
        LibrarySortOrder.TITLE -> tracks.sortedBy { it.title.lowercase() }
        LibrarySortOrder.ARTIST -> tracks.sortedBy { it.artist.lowercase() }
        LibrarySortOrder.DURATION -> tracks.sortedByDescending { it.durationMs }
    }
}
