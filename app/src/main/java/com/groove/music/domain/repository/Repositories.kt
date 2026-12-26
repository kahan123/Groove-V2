package com.groove.music.domain.repository

import com.groove.music.domain.model.Album
import com.groove.music.domain.model.AppIconStyle
import com.groove.music.domain.model.Artist
import com.groove.music.domain.model.AudioFxSettings
import com.groove.music.domain.model.AudioQualityPreference
import com.groove.music.domain.model.BrowseCategory
import com.groove.music.domain.model.EqualizerPreset
import com.groove.music.domain.model.HomeFeed
import com.groove.music.domain.model.HomeShelf
import com.groove.music.domain.model.ListeningStats
import com.groove.music.domain.model.LyricsData
import com.groove.music.domain.model.PendingCloudEventRecord
import com.groove.music.domain.model.PlayHistoryRecord
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.PlaylistSource
import com.groove.music.domain.model.ResolvedStream
import com.groove.music.domain.model.SearchFilter
import com.groove.music.domain.model.SearchHistoryRecord
import com.groove.music.domain.model.SearchResult
import com.groove.music.domain.model.SearchSuggestion
import com.groove.music.domain.model.StudioThemePack
import com.groove.music.domain.model.Track
import com.groove.music.domain.model.TrackMemory
import com.groove.music.domain.model.UserProfile
import com.groove.music.domain.model.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface MusicRepository {
    suspend fun getHomeFeed(): Result<HomeFeed>
    suspend fun getSearchSuggestions(query: String): List<SearchSuggestion>
    suspend fun search(query: String, filter: SearchFilter = SearchFilter.SONGS): Result<SearchResult>
    suspend fun getBrowseCategories(): Result<List<BrowseCategory>>
    suspend fun getCategoryContent(browseId: String, params: String? = null): Result<List<HomeShelf>>
    suspend fun getAlbum(browseId: String): Result<Album>
    suspend fun getArtist(browseId: String): Result<Artist>
    suspend fun getPlaylist(browseId: String): Result<Playlist>
    suspend fun getUpNextRadio(videoId: String, excludeIds: Set<String> = emptySet()): Result<List<Track>>
}

interface LibraryRepository {
    fun observeLikedTracks(): Flow<List<Track>>
    fun observeLikedTrackIds(): Flow<Set<String>>
    fun observeDislikedTracks(): Flow<List<Track>> = kotlinx.coroutines.flow.emptyFlow()
    fun observeDislikedTrackIds(): Flow<Set<String>> = kotlinx.coroutines.flow.emptyFlow()
    fun observeLocalTracks(): Flow<List<Track>>
    fun observeDownloadedTracks(): Flow<List<Track>>
    fun observePlaylists(): Flow<List<Playlist>>
    fun observePlaylistWithTracks(playlistId: String): Flow<Playlist?>
    fun observeRecentHistory(limit: Int = 30): Flow<List<Track>>
    fun observeMostPlayedTracks(limit: Int = 25): Flow<List<Track>>
    fun observeSearchHistory(limit: Int = 15): Flow<List<String>>
    fun observeListeningStats(): Flow<ListeningStats>

    suspend fun toggleLike(track: Track): Boolean
    suspend fun setTrackLiked(track: Track, liked: Boolean, likedAt: Long = System.currentTimeMillis()) {}
    suspend fun isLiked(trackId: String): Boolean
    suspend fun toggleDislike(track: Track): Boolean = false
    suspend fun setTrackDisliked(track: Track, disliked: Boolean, dislikedAt: Long = System.currentTimeMillis()) {}
    suspend fun isDisliked(trackId: String): Boolean = false
    /** Likes and dislikes from another device, with when each was given, joined with this phone's in one write. */
    suspend fun restoreTaste(liked: List<Pair<Track, Long>>, disliked: List<Pair<Track, Long>>, unliked: Map<String, Long>, undisliked: Map<String, Long>) {}
    suspend fun likedTimes(): Map<String, Long> = emptyMap()
    suspend fun dislikedTimes(): Map<String, Long> = emptyMap()
    /** Puts another upload of the same song in its place, in every playlist and in Liked. */
    suspend fun replaceEverywhere(oldId: String, new: Track): Int = 0
    suspend fun clearUserLibraryForAccountSwitch() {}
    suspend fun upsertTrack(track: Track)
    suspend fun upsertTracks(tracks: List<Track>)
    suspend fun updateTrackMetadata(trackId: String, title: String, artist: String, album: String?, artworkUrl: String?)
    suspend fun recordPlay(track: Track, playedMs: Long = 0L)
    suspend fun recordPlaySession(track: Track, playedMs: Long = 0L, playedAt: Long = System.currentTimeMillis()): Long = -1L
    suspend fun updatePlayDuration(historyId: Long, totalPlayedMs: Long) {}
    suspend fun getRecentPlayRecords(limit: Int = 100): List<PlayHistoryRecord> = emptyList()
    suspend fun restorePlayHistory(records: List<PlayHistoryRecord>) {}
    suspend fun saveSearchQuery(query: String)
    suspend fun deleteSearchQuery(query: String)
    suspend fun clearSearchHistory()
    suspend fun forgetSearchesUntil(until: Long, one: Map<String, Long>) {}
    suspend fun getSearchHistoryRecords(limit: Int = 60): List<SearchHistoryRecord> = emptyList()
    suspend fun restoreSearchQueries(records: List<SearchHistoryRecord>) {}

    suspend fun createPlaylist(
        name: String,
        description: String? = null,
        initialTrack: Track? = null,
    ): Playlist

    suspend fun saveQueueAsPlaylist(name: String, tracks: List<Track>): Playlist
    /**
     * Saves an imported playlist. When [source] is given and a playlist from that same source
     * already exists, it is refreshed in place (same id, new contents) instead of duplicated.
     */
    suspend fun saveImportedPlaylist(
        name: String,
        description: String?,
        artworkUrl: String?,
        tracks: List<Track>,
        source: PlaylistSource? = null,
    ): Playlist

    suspend fun findPlaylistBySource(provider: String, sourceId: String): Playlist? = null
    suspend fun setPlaylistSource(playlistId: String, source: PlaylistSource?) {}

    suspend fun upsertPlaylistFromCloud(
        id: String,
        name: String,
        description: String?,
        artworkUrl: String?,
        tracks: List<Track>,
        createdAt: Long,
        updatedAt: Long,
        source: PlaylistSource? = null,
        lastSyncedAt: Long = 0L,
    ): Playlist = saveImportedPlaylist(name, description, artworkUrl, tracks, source)

    suspend fun removeDuplicateTracksFromPlaylist(playlistId: String): Int = 0

    suspend fun renamePlaylist(playlistId: String, newName: String, newDescription: String? = null)
    /** A playlist's own cover (a Porcelain recipe or image URL); null goes back to the collage. */
    suspend fun setPlaylistCover(playlistId: String, artworkUrl: String?) {}
    suspend fun deletePlaylist(playlistId: String)
    /** Takes it off this phone because another device deleted it. */
    suspend fun dropPlaylist(playlistId: String) {}
    suspend fun addTrackToPlaylist(playlistId: String, track: Track)
    suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String)
    /** Adds the ones that aren't in it yet. Returns how many that were. */
    suspend fun addTracksToPlaylist(playlistId: String, tracks: List<Track>): Int = 0
    /** These songs, in this order. */
    suspend fun setPlaylistTracks(playlistId: String, tracks: List<Track>) {}
    suspend fun reorderPlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int)
    suspend fun replacePlaylistTracks(playlistId: String, tracks: List<Track>, updatedAt: Long) {}
    suspend fun scanLocalAudio(): Int
    suspend fun getTrackById(trackId: String): Track?
    suspend fun getTracks(ids: List<String>): Map<String, Track> = emptyMap()
    suspend fun markTrackDownloaded(track: Track, downloaded: Boolean, exportedUri: String? = null)
    suspend fun getTrackMemory(trackId: String): TrackMemory?
    suspend fun getAllTrackMemories(): List<TrackMemory> = emptyList()
    suspend fun saveTrackMemory(memory: TrackMemory)
    suspend fun deleteTrackMemory(trackId: String)
    /** Your lyrics timing fix for a song (null = none), and when it changed. */
    suspend fun getLyricsOffset(trackId: String): Pair<Long, Long>? = null
    suspend fun getAllLyricsOffsets(): Map<String, Pair<Long, Long>> = emptyMap()
    suspend fun saveLyricsOffset(trackId: String, offsetMs: Long?, updatedAt: Long = 0L) {}

    suspend fun enqueuePendingCloudEvent(eventId: String, kind: String, payloadJson: String) {}
    suspend fun getPendingCloudEvents(limit: Int = 50): List<PendingCloudEventRecord> = emptyList()
    suspend fun deletePendingCloudEvents(eventIds: List<String>) {}
}

interface LyricsRepository {
    suspend fun getLyrics(track: Track): Result<LyricsData>
}

interface ProfileRepository {
    val userProfile: Flow<UserProfile>
    val userSettings: Flow<UserSettings>

    suspend fun ensureProfileInitialized(): UserProfile
    suspend fun updateProfile(username: String, avatarIndex: Int, avatarColorArgb: Long)
    suspend fun updateCrossfadeSeconds(seconds: Int)
    suspend fun updateQualityPreference(preference: AudioQualityPreference)
    suspend fun updateAutoRadioEnabled(enabled: Boolean)
    suspend fun updateSmartQueueEnabled(enabled: Boolean)
    suspend fun updateSponsorBlockEnabled(enabled: Boolean)
    suspend fun updatePreferAlbumAudio(enabled: Boolean) {}
    suspend fun updateAiEnabled(enabled: Boolean) {}
    suspend fun updateAiDjEnabled(enabled: Boolean) {}
    suspend fun updateSkipSilenceEnabled(enabled: Boolean)
    suspend fun updateAutoCacheLikedWifi(enabled: Boolean)
    suspend fun updateAutoCacheRepeatWifi(enabled: Boolean)
    suspend fun updateLiveVisualizerEnabled(enabled: Boolean)
    suspend fun updateGaplessEnabled(enabled: Boolean)
    suspend fun updateVinylModePreferred(enabled: Boolean)
    suspend fun updateIncognitoMode(enabled: Boolean)
    suspend fun updatePerTrackMemoryEnabled(enabled: Boolean)
    suspend fun updateSleepFadeSeconds(seconds: Int)
    suspend fun updateThemePack(pack: StudioThemePack)
    suspend fun updateAppIconStyle(style: AppIconStyle)
    suspend fun saveDeviceEqProfile(deviceKey: String, preset: EqualizerPreset?)
    suspend fun updateAudioFx(settings: AudioFxSettings)
}

interface StreamResolver {
    val lastResolvedStream: StateFlow<ResolvedStream?>
    suspend fun resolveStream(videoId: String, forceRefresh: Boolean = false): Result<ResolvedStream>
    suspend fun resolveDownloadStream(videoId: String, forceRefresh: Boolean = false): Result<ResolvedStream> =
        resolveStream(videoId, forceRefresh)
    fun resolveStreamBlocking(videoId: String, forceRefresh: Boolean = false): ResolvedStream?
    fun invalidate(videoId: String)
    /** YouTube itself says this one is gone, private or not for this country (not just a bad moment). */
    fun isGone(videoId: String): Boolean = false
    /** What YouTube said the last time this song couldn't be looked up. */
    fun whyNot(videoId: String): String? = null
    /** What to tell people when no song can be looked up for a while, or null when all is well. */
    fun resting(): String? = null
}
