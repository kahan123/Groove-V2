package com.groove.music.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface GrooveDao {
    @Query("SELECT * FROM tracks WHERE id = :trackId LIMIT 1")
    suspend fun getTrackById(trackId: String): TrackEntity?

    /*
     * IMPORTANT: tracks and playlists are parents of playlist_tracks (ON DELETE CASCADE).
     * INSERT OR REPLACE deletes the old row before inserting, which cascades and silently strips
     * the song from every playlist. Always update in place with @Upsert.
     */
    @Upsert
    suspend fun upsertTrack(track: TrackEntity)

    @Upsert
    suspend fun upsertTracks(tracks: List<TrackEntity>)

    @Query("SELECT * FROM tracks WHERE id IN (:ids)")
    suspend fun getTracksByIds(ids: List<String>): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE isLiked = 1 ORDER BY likedAt DESC, addedAt DESC")
    fun observeLikedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT id FROM tracks WHERE isLiked = 1")
    fun observeLikedTrackIds(): Flow<List<String>>

    @Query("SELECT * FROM tracks WHERE isDisliked = 1 ORDER BY dislikedAt DESC, addedAt DESC")
    fun observeDislikedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT id FROM tracks WHERE isDisliked = 1")
    fun observeDislikedTrackIds(): Flow<List<String>>

    @Query("SELECT id FROM tracks WHERE isDisliked = 1")
    suspend fun getDislikedTrackIdsOnce(): List<String>

    @Query("SELECT * FROM tracks WHERE sourceType = 'LOCAL' ORDER BY addedAt DESC, title ASC")
    fun observeLocalTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isDownloaded = 1 ORDER BY downloadedAt DESC")
    fun observeDownloadedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT COUNT(*) FROM tracks WHERE isLiked = 1")
    fun observeLikedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM tracks WHERE sourceType = 'LOCAL'")
    fun observeLocalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM tracks WHERE isDownloaded = 1")
    fun observeDownloadedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM playlists")
    fun observePlaylistCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM listening_history")
    fun observeTotalPlayCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(durationPlayedMs), 0) FROM listening_history")
    fun observeTotalListeningMs(): Flow<Long>

    @Query("UPDATE tracks SET isLiked = :liked, likedAt = :likedAt, isDisliked = CASE WHEN :liked = 1 THEN 0 ELSE isDisliked END, dislikedAt = CASE WHEN :liked = 1 THEN 0 ELSE dislikedAt END WHERE id = :trackId")
    suspend fun setTrackLiked(trackId: String, liked: Boolean, likedAt: Long)

    @Query("UPDATE tracks SET isDisliked = :disliked, dislikedAt = :dislikedAt, isLiked = CASE WHEN :disliked = 1 THEN 0 ELSE isLiked END, likedAt = CASE WHEN :disliked = 1 THEN 0 ELSE likedAt END WHERE id = :trackId")
    suspend fun setTrackDisliked(trackId: String, disliked: Boolean, dislikedAt: Long)

    @Query("UPDATE tracks SET isDownloaded = :downloaded, downloadedAt = :downloadedAt, localUri = COALESCE(:localUri, localUri) WHERE id = :trackId")
    suspend fun setTrackDownloaded(trackId: String, downloaded: Boolean, downloadedAt: Long, localUri: String?)

    @Query("UPDATE tracks SET isDownloaded = 0, downloadedAt = 0, localUri = NULL WHERE id = :trackId AND sourceType = 'STREAM'")
    suspend fun clearStreamDownload(trackId: String)

    @Query("UPDATE tracks SET title = :title, artist = :artist, album = :album, artworkUrl = :artworkUrl WHERE id = :trackId")
    suspend fun updateTrackMetadata(trackId: String, title: String, artist: String, album: String?, artworkUrl: String?)

    @Query("SELECT id FROM tracks WHERE sourceType = 'LOCAL'")
    suspend fun getLocalTrackIdsOnce(): List<String>

    @Query("DELETE FROM tracks WHERE sourceType = 'LOCAL' AND id IN (:staleIds) AND isLiked = 0 AND isDisliked = 0 AND id NOT IN (SELECT trackId FROM playlist_tracks)")
    suspend fun deleteRemovedLocalTracksBatch(staleIds: List<String>)

    // Playlists
    @Query("SELECT * FROM playlists ORDER BY updatedAt DESC")
    fun observeAllPlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    fun observePlaylist(playlistId: String): Flow<PlaylistEntity?>

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON t.id = pt.trackId
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.position ASC, pt.addedAt ASC
        """
    )
    fun observeTracksForPlaylist(playlistId: String): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT pt.* FROM playlist_tracks pt
        ORDER BY pt.playlistId, pt.position ASC
        """
    )
    fun observeAllPlaylistRefs(): Flow<List<PlaylistTrackCrossRef>>

    @Query("SELECT * FROM tracks")
    fun observeAllTracks(): Flow<List<TrackEntity>>

    @Upsert
    suspend fun insertPlaylist(playlist: PlaylistEntity)

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistById(playlistId: String): PlaylistEntity?

    @Query("SELECT * FROM playlists WHERE sourceProvider = :provider AND sourceId = :sourceId LIMIT 1")
    suspend fun getPlaylistBySource(provider: String, sourceId: String): PlaylistEntity?

    @Query("SELECT * FROM playlists WHERE sourceProvider IS NOT NULL")
    suspend fun getImportedPlaylists(): List<PlaylistEntity>

    @Query("UPDATE playlists SET sourceProvider = :provider, sourceId = :sourceId, sourceUrl = :sourceUrl, lastSyncedAt = :syncedAt WHERE id = :playlistId")
    suspend fun updatePlaylistSource(playlistId: String, provider: String?, sourceId: String?, sourceUrl: String?, syncedAt: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistTrackRefs(refs: List<PlaylistTrackCrossRef>)

    /** Rewrites a playlist's contents atomically, so an interrupted write never leaves it empty. */
    @Transaction
    suspend fun replacePlaylistContents(playlistId: String, refs: List<PlaylistTrackCrossRef>) {
        clearTracksForPlaylist(playlistId)
        if (refs.isNotEmpty()) insertPlaylistTrackRefs(refs)
    }

    @Query("UPDATE playlists SET name = :name, description = :description, updatedAt = :updatedAt WHERE id = :playlistId")
    suspend fun updatePlaylistInfo(playlistId: String, name: String, description: String?, updatedAt: Long)

    @Query("UPDATE playlists SET artworkUrl = :artworkUrl, updatedAt = :updatedAt WHERE id = :playlistId")
    suspend fun updatePlaylistArtwork(playlistId: String, artworkUrl: String?, updatedAt: Long)

    @Query("UPDATE playlists SET updatedAt = :updatedAt WHERE id = :playlistId")
    suspend fun touchPlaylistUpdatedAt(playlistId: String, updatedAt: Long)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: String)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getNextPlaylistPosition(playlistId: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistTrackRef(ref: PlaylistTrackCrossRef)

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC")
    suspend fun getPlaylistRefs(playlistId: String): List<PlaylistTrackCrossRef>

    @Update
    suspend fun updatePlaylistRefs(refs: List<PlaylistTrackCrossRef>)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearTracksForPlaylist(playlistId: String)

    // Listening History
    @Insert
    suspend fun insertListeningHistory(entry: ListeningHistoryEntity): Long

    @Query("UPDATE listening_history SET durationPlayedMs = MAX(durationPlayedMs, :durationPlayedMs) WHERE historyId = :historyId")
    suspend fun updateListeningHistoryDuration(historyId: Long, durationPlayedMs: Long)

    @Query("SELECT * FROM listening_history ORDER BY playedAt DESC LIMIT :limit")
    suspend fun getRecentListeningHistoryRaw(limit: Int): List<ListeningHistoryEntity>

    @Query("SELECT * FROM listening_history WHERE playedAt >= :since")
    suspend fun getListeningHistorySince(since: Long): List<ListeningHistoryEntity>

    @Insert
    suspend fun insertListeningHistory(entries: List<ListeningHistoryEntity>)

    @Query("SELECT COUNT(*) FROM listening_history WHERE trackId = :trackId AND playedAt BETWEEN :minTime AND :maxTime")
    suspend fun countListeningEventsNear(trackId: String, minTime: Long, maxTime: Long): Int

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN (
            SELECT trackId, MAX(playedAt) AS latestPlay
            FROM listening_history
            GROUP BY trackId
        ) h ON t.id = h.trackId
        ORDER BY h.latestPlay DESC
        LIMIT :limit
        """
    )
    fun observeRecentHistoryTracks(limit: Int): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN (
            SELECT trackId, MAX(playedAt) AS latestPlay
            FROM listening_history
            GROUP BY trackId
        ) h ON t.id = h.trackId
        ORDER BY h.latestPlay DESC
        LIMIT :limit
        """
    )
    suspend fun getRecentHistoryTracksOnce(limit: Int): List<TrackEntity>

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN (
            SELECT trackId, COUNT(*) AS playCount, MAX(playedAt) AS latestPlay
            FROM listening_history
            GROUP BY trackId
        ) h ON t.id = h.trackId
        ORDER BY h.playCount DESC, h.latestPlay DESC
        LIMIT :limit
        """
    )
    fun observeMostPlayedTracks(limit: Int): Flow<List<TrackEntity>>

    // Search History
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSearchQuery(entry: SearchHistoryEntity)

    @Query("SELECT query FROM search_history ORDER BY searchedAt DESC LIMIT :limit")
    fun observeSearchHistory(limit: Int): Flow<List<String>>

    @Query("SELECT * FROM search_history ORDER BY searchedAt DESC LIMIT :limit")
    suspend fun getSearchHistoryRaw(limit: Int): List<SearchHistoryEntity>

    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun deleteSearchQuery(query: String)

    @Query("DELETE FROM search_history WHERE searchedAt <= :until")
    suspend fun deleteSearchesUntil(until: Long)

    @Query("DELETE FROM search_history")
    suspend fun clearSearchHistory()

    // Cached Lyrics
    @Query("SELECT * FROM cached_lyrics WHERE trackId = :trackId LIMIT 1")
    suspend fun getCachedLyrics(trackId: String): CachedLyricsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveCachedLyrics(lyrics: CachedLyricsEntity)

    // Lyrics timing fixes
    @Query("SELECT * FROM lyrics_offsets WHERE trackId = :trackId LIMIT 1")
    suspend fun getLyricsOffset(trackId: String): LyricsOffsetEntity?

    @Query("SELECT * FROM lyrics_offsets")
    suspend fun getAllLyricsOffsets(): List<LyricsOffsetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveLyricsOffset(offset: LyricsOffsetEntity)

    @Query("DELETE FROM lyrics_offsets WHERE trackId = :trackId")
    suspend fun deleteLyricsOffset(trackId: String)

    // Per-Track Memory Locker
    @Query("SELECT * FROM track_memories WHERE trackId = :trackId LIMIT 1")
    suspend fun getTrackMemory(trackId: String): TrackMemoryEntity?

    @Query("SELECT * FROM track_memories ORDER BY updatedAt DESC")
    suspend fun getAllTrackMemoriesOnce(): List<TrackMemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveTrackMemory(memory: TrackMemoryEntity)

    @Query("DELETE FROM track_memories WHERE trackId = :trackId")
    suspend fun deleteTrackMemory(trackId: String)

    // Pending Cloud Outbox Events
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPendingCloudEvent(event: PendingCloudEventEntity)

    @Query("SELECT * FROM pending_cloud_events ORDER BY createdAt ASC LIMIT :limit")
    suspend fun getPendingCloudEvents(limit: Int): List<PendingCloudEventEntity>

    @Query("DELETE FROM pending_cloud_events WHERE eventId IN (:eventIds)")
    suspend fun deletePendingCloudEvents(eventIds: List<String>)

    // Cleanly isolate user data when switching Groove accounts while keeping scanned LOCAL device files.
    @Query("DELETE FROM playlist_tracks")
    suspend fun clearAllPlaylistRefs()

    @Query("DELETE FROM playlists")
    suspend fun clearAllPlaylists()

    @Query("DELETE FROM listening_history")
    suspend fun clearAllListeningHistory()

    @Query("DELETE FROM track_memories")
    suspend fun clearAllTrackMemories()

    @Query("DELETE FROM pending_cloud_events")
    suspend fun clearAllPendingCloudEvents()

    @Query("DELETE FROM tracks WHERE sourceType != 'LOCAL'")
    suspend fun deleteAllNonLocalTracks()

    @Query("UPDATE tracks SET isLiked = 0, likedAt = 0, isDisliked = 0, dislikedAt = 0 WHERE sourceType = 'LOCAL'")
    suspend fun resetLocalTrackFlags()

    /** One playlist, its songs and their order in one go, so the screens redraw once. */
    @Transaction
    suspend fun savePlaylist(playlist: PlaylistEntity, tracks: List<TrackEntity>, refs: List<PlaylistTrackCrossRef>) {
        insertPlaylist(playlist)
        if (tracks.isNotEmpty()) upsertTracks(tracks)
        replacePlaylistContents(playlist.id, refs)
    }

    /** Puts [new] where [old] is in every playlist and keeps the heart on it. */
    @Transaction
    suspend fun swapTrack(old: String, new: TrackEntity) {
        val was = getTrackById(old) ?: return
        upsertTrack(new.copy(isLiked = was.isLiked || new.isLiked, likedAt = maxOf(was.likedAt, new.likedAt)))
        repointPlaylists(old, new.id)
        dropFromPlaylists(old) // it was in there already
        if (was.isLiked) setTrackLiked(old, false, 0L)
    }

    @Query("UPDATE OR IGNORE playlist_tracks SET trackId = :to WHERE trackId = :from")
    suspend fun repointPlaylists(from: String, to: String)

    @Query("DELETE FROM playlist_tracks WHERE trackId = :trackId")
    suspend fun dropFromPlaylists(trackId: String)

    @Query("SELECT DISTINCT playlistId FROM playlist_tracks WHERE trackId = :trackId")
    suspend fun playlistsWith(trackId: String): List<String>

    @Transaction
    suspend fun clearUserLibraryTables() {
        clearAllPlaylistRefs()
        clearAllPlaylists()
        clearAllListeningHistory()
        clearSearchHistory()
        clearAllTrackMemories()
        clearAllPendingCloudEvents()
        deleteAllNonLocalTracks()
        resetLocalTrackFlags()
    }
}
