package com.groove.music.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.groove.music.data.remote.cloud.CloudSyncRepository
import com.groove.music.domain.model.HomeFeed
import com.groove.music.domain.model.HomeShelf
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.SearchFilter
import com.groove.music.domain.model.Track
import com.groove.music.domain.repository.LibraryRepository
import com.groove.music.domain.repository.MusicRepository
import com.groove.music.domain.usecase.DurationParser
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import javax.inject.Inject

data class QuickAccessTile(
    val id: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String?,
    val collageUrls: List<String> = emptyList(),
    val type: QuickAccessType,
    val playlistId: String? = null,
)

enum class QuickAccessType {
    LIKED_SONGS,
    ON_REPEAT,
    LOCAL_FILES,
    DOWNLOADS,
    PLAYLIST,
}

enum class HomeMoodChip(val label: String, val searchSeed: String?) {
    ALL("All", null),
    CHILL("Chill", "chill lo-fi late night vibes"),
    ENERGIZE("Energize", "upbeat pop dance hits"),
    FOCUS("Focus", "deep focus ambient instrumental"),
    WORKOUT("Workout", "high energy workout phonk electronic"),
    PARTY("Party", "party club hits remix"),
}

data class HomeUiState(
    val greeting: String = "Good evening",
    val selectedMood: HomeMoodChip = HomeMoodChip.ALL,
    val isLoading: Boolean = true,
    val isMoodLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val quickAccessTiles: List<QuickAccessTile> = emptyList(),
    val continueListening: List<Track> = emptyList(),
    val onRepeatTracks: List<Track> = emptyList(),
    val moodTracks: List<Track> = emptyList(),
    val feed: HomeFeed = HomeFeed(),
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    libraryRepository: LibraryRepository,
    private val cloudSyncRepository: CloudSyncRepository,
) : ViewModel() {

    private val feedState = MutableStateFlow(HomeFeed())
    private val selectedMoodState = MutableStateFlow(HomeMoodChip.ALL)
    private val moodTracksState = MutableStateFlow<List<Track>>(emptyList())
    private val moodLoadingState = MutableStateFlow(false)
    private val loadingState = MutableStateFlow(true)
    private val refreshingState = MutableStateFlow(false)
    private val errorState = MutableStateFlow<String?>(null)

    val uiState: StateFlow<HomeUiState> = combine(
        libraryRepository.observePlaylists(),
        libraryRepository.observeLikedTracks(),
        libraryRepository.observeLocalTracks(),
        libraryRepository.observeDownloadedTracks(),
        libraryRepository.observeRecentHistory(16),
        libraryRepository.observeMostPlayedTracks(12),
        feedState,
        selectedMoodState,
        moodTracksState,
        moodLoadingState,
        loadingState,
        refreshingState,
        errorState,
        libraryRepository.observeDislikedTrackIds(),
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val playlists = values[0] as List<Playlist>
        @Suppress("UNCHECKED_CAST")
        val liked = values[1] as List<Track>
        @Suppress("UNCHECKED_CAST")
        val local = values[2] as List<Track>
        @Suppress("UNCHECKED_CAST")
        val downloaded = values[3] as List<Track>
        @Suppress("UNCHECKED_CAST")
        val history = values[4] as List<Track>
        @Suppress("UNCHECKED_CAST")
        val onRepeat = values[5] as List<Track>
        val feed = values[6] as HomeFeed
        val mood = values[7] as HomeMoodChip
        @Suppress("UNCHECKED_CAST")
        val moodTracks = values[8] as List<Track>
        val isMoodLoading = values[9] as Boolean
        val isLoading = values[10] as Boolean
        val isRefreshing = values[11] as Boolean
        val error = values[12] as String?
        @Suppress("UNCHECKED_CAST")
        val dislikedIds = values[13] as Set<String>

        val tiles = buildQuickAccessTiles(playlists, liked, onRepeat, local, downloaded)
        val likedIds = liked.map { it.id }.toHashSet()
        val downloadedIds = downloaded.map { it.id }.toHashSet()
        fun Track.hydrateFlags() = copy(
            isLiked = isLiked || id in likedIds,
            isDisliked = isDisliked || id in dislikedIds,
            isDownloaded = isDownloaded || id in downloadedIds,
        )
        val hydratedFeed = feed.copy(
            quickPicks = feed.quickPicks.map { it.hydrateFlags() },
            trendingTracks = feed.trendingTracks.map { it.hydrateFlags() },
            shelves = feed.shelves.map { shelf ->
                shelf.copy(
                    items = shelf.items.map { item ->
                        if (item is com.groove.music.domain.model.BrowseItem.TrackItem) {
                            item.copy(track = item.track.hydrateFlags())
                        } else {
                            item
                        }
                    }
                )
            },
        )
        HomeUiState(
            greeting = computeGreeting(),
            selectedMood = mood,
            isLoading = isLoading,
            isMoodLoading = isMoodLoading,
            isRefreshing = isRefreshing,
            errorMessage = error,
            quickAccessTiles = tiles,
            continueListening = history.map { it.hydrateFlags() },
            onRepeatTracks = onRepeat.map { it.hydrateFlags() },
            moodTracks = moodTracks.map { it.hydrateFlags() },
            feed = hydratedFeed,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    init {
        loadHomeFeed()
    }

    fun loadHomeFeed(isRefresh: Boolean = false) {
        viewModelScope.launch {
            if (isRefresh) {
                refreshingState.value = true
                cloudSyncRepository.trackAction("home_refresh")
            } else {
                loadingState.value = true
            }
            errorState.value = null

            musicRepository.getHomeFeed()
                .onSuccess { feed ->
                    feedState.value = feed
                }
                .onFailure { err ->
                    if (feedState.value.shelves.isEmpty()) {
                        errorState.value = err.localizedMessage ?: "Unable to connect to YouTube Music"
                    }
                }

            loadingState.value = false
            refreshingState.value = false
        }
    }

    fun selectMood(mood: HomeMoodChip) {
        if (selectedMoodState.value == mood) return
        selectedMoodState.value = mood
        cloudSyncRepository.trackAction(
            type = "mood_chip_select",
            targetId = mood.name,
            targetTitle = mood.label,
        )
        moodJob?.cancel()
        if (mood == HomeMoodChip.ALL || mood.searchSeed == null) {
            moodTracksState.value = emptyList()
            moodLoadingState.value = false
            return
        }
        // Only the latest chip's results may land: tapping chips quickly used to show an older mood's songs.
        moodJob = viewModelScope.launch {
            moodLoadingState.value = true
            moodTracksState.value = emptyList()
            val result = musicRepository.search(mood.searchSeed, SearchFilter.SONGS)
            if (selectedMoodState.value != mood) return@launch
            moodTracksState.value = result.getOrNull()?.tracks?.take(16).orEmpty()
            moodLoadingState.value = false
        }
    }

    private var moodJob: kotlinx.coroutines.Job? = null

    private fun buildQuickAccessTiles(
        playlists: List<Playlist>,
        liked: List<Track>,
        onRepeat: List<Track>,
        local: List<Track>,
        downloaded: List<Track>,
    ): List<QuickAccessTile> {
        val tiles = mutableListOf<QuickAccessTile>()
        tiles.add(
            QuickAccessTile(
                id = "quick_liked",
                title = "Liked Songs",
                subtitle = "${liked.size} tracks",
                artworkUrl = liked.firstOrNull()?.artworkUrl,
                collageUrls = liked.mapNotNull { it.artworkUrl }.distinct().take(4),
                type = QuickAccessType.LIKED_SONGS,
            )
        )
        if (onRepeat.isNotEmpty()) {
            tiles.add(
                QuickAccessTile(
                    id = "quick_repeat",
                    title = "On Repeat",
                    subtitle = "${onRepeat.size} favorites",
                    artworkUrl = onRepeat.firstOrNull()?.artworkUrl,
                    collageUrls = onRepeat.mapNotNull { it.artworkUrl }.distinct().take(4),
                    type = QuickAccessType.ON_REPEAT,
                )
            )
        }
        tiles.add(
            QuickAccessTile(
                id = "quick_local",
                title = "Local Files",
                subtitle = "${local.size} files",
                artworkUrl = local.firstOrNull()?.artworkUrl,
                collageUrls = local.mapNotNull { it.artworkUrl }.distinct().take(4),
                type = QuickAccessType.LOCAL_FILES,
            )
        )
        if (downloaded.isNotEmpty()) {
            tiles.add(
                QuickAccessTile(
                    id = "quick_downloads",
                    title = "Downloads",
                    subtitle = "${downloaded.size} songs",
                    artworkUrl = downloaded.firstOrNull()?.artworkUrl,
                    collageUrls = downloaded.mapNotNull { it.artworkUrl }.distinct().take(4),
                    type = QuickAccessType.DOWNLOADS,
                )
            )
        }
        playlists.take(6 - tiles.size).forEach { playlist ->
            tiles.add(
                QuickAccessTile(
                    id = "quick_pl_${playlist.id}",
                    title = playlist.name,
                    subtitle = DurationParser.formatCollectionSummary(playlist.trackCount, playlist.totalDurationMs),
                    artworkUrl = playlist.artworkUrl,
                    collageUrls = playlist.collageArtworkUrls,
                    type = QuickAccessType.PLAYLIST,
                    playlistId = playlist.id,
                )
            )
        }
        return tiles.take(6)
    }

    private fun computeGreeting(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Late night vibes"
        }
    }
}
