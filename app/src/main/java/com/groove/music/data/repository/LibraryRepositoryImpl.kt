package com.groove.music.data.repository

import com.groove.music.data.local.db.GrooveDao
import com.groove.music.data.local.db.ListeningHistoryEntity
import com.groove.music.data.local.db.PendingCloudEventEntity
import com.groove.music.data.local.db.PlaylistEntity
import com.groove.music.data.local.db.PlaylistTrackCrossRef
import com.groove.music.data.local.db.SearchHistoryEntity
import com.groove.music.data.local.db.TrackEntity
import com.groove.music.data.local.db.TrackMemoryEntity
import com.groove.music.data.local.prefs.UserPreferencesDataStore
import com.groove.music.data.mediastore.LocalAudioScanner
import com.groove.music.domain.model.ListeningStats
import com.groove.music.domain.model.PendingCloudEventRecord
import com.groove.music.domain.model.PlayHistoryRecord
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.PlaylistSource
import com.groove.music.domain.model.SearchHistoryRecord
import com.groove.music.domain.model.AudioSourceType
import com.groove.music.domain.model.Track
import com.groove.music.domain.model.TrackMemory
import com.groove.music.domain.repository.LibraryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryRepositoryImpl @Inject constructor(
    private val grooveDao: GrooveDao,
    private val localAudioScanner: LocalAudioScanner,
    private val preferencesDataStore: UserPreferencesDataStore,
) : LibraryRepository {

    override fun observeLikedTracks(): Flow<List<Track>> =
        grooveDao.observeLikedTracks().map { list -> list.map { it.toDomain() } }

    override fun observeLikedTrackIds(): Flow<Set<String>> =
        grooveDao.observeLikedTrackIds().map { it.toHashSet() }

    override fun observeDislikedTracks(): Flow<List<Track>> =
        grooveDao.observeDislikedTracks().map { list -> list.map { it.toDomain() } }

    override fun observeDislikedTrackIds(): Flow<Set<String>> =
        grooveDao.observeDislikedTrackIds().map { it.toHashSet() }

    override fun observeLocalTracks(): Flow<List<Track>> =
        grooveDao.observeLocalTracks().map { list -> list.map { it.toDomain() } }

    override fun observeDownloadedTracks(): Flow<List<Track>> =
        grooveDao.observeDownloadedTracks().map { list -> list.map { it.toDomain() } }

    override fun observePlaylists(): Flow<List<Playlist>> =
        combine(
            grooveDao.observeAllPlaylists(),
            grooveDao.observeAllPlaylistRefs(),
            grooveDao.observeAllTracks(),
        ) { playlists, refs, tracks ->
            val trackMap = tracks.associateBy { it.id }
            val refsByPlaylist = refs.groupBy { it.playlistId }
            playlists.map { entity ->
                val plTracks = refsByPlaylist[entity.id]
                    .orEmpty()
                    .sortedBy { it.position }
                    .mapNotNull { trackMap[it.trackId]?.toDomain() }
                val collages = plTracks.mapNotNull { it.artworkUrl }.distinct().take(4)
                Playlist(
                    id = entity.id,
                    name = entity.name,
                    description = entity.description,
                    artworkUrl = entity.artworkUrl ?: collages.firstOrNull(),
                    collageArtworkUrls = collages,
                    isLocal = entity.isLocal,
                    isEditable = entity.isEditable,
                    browseId = entity.browseId,
                    trackCount = plTracks.size,
                    tracks = plTracks,
                    createdAt = entity.createdAt,
                    updatedAt = entity.updatedAt,
                    source = entity.toSource(),
                    lastSyncedAt = entity.lastSyncedAt,
                )
            }
        }

    override fun observePlaylistWithTracks(playlistId: String): Flow<Playlist?> =
        combine(
            grooveDao.observePlaylist(playlistId),
            grooveDao.observeTracksForPlaylist(playlistId),
        ) { entity, trackEntities ->
            entity?.let {
                val tracks = trackEntities.map { t -> t.toDomain() }
                val collages = tracks.mapNotNull { t -> t.artworkUrl }.distinct().take(4)
                Playlist(
                    id = it.id,
                    name = it.name,
                    description = it.description,
                    artworkUrl = it.artworkUrl ?: collages.firstOrNull(),
                    collageArtworkUrls = collages,
                    isLocal = it.isLocal,
                    isEditable = it.isEditable,
                    browseId = it.browseId,
                    trackCount = tracks.size,
                    tracks = tracks,
                    createdAt = it.createdAt,
                    updatedAt = it.updatedAt,
                    source = it.toSource(),
                    lastSyncedAt = it.lastSyncedAt,
                )
            }
        }

    override fun observeRecentHistory(limit: Int): Flow<List<Track>> =
        grooveDao.observeRecentHistoryTracks(limit).map { list -> list.map { it.toDomain() } }

    override fun observeMostPlayedTracks(limit: Int): Flow<List<Track>> =
        grooveDao.observeMostPlayedTracks(limit).map { list -> list.map { it.toDomain() } }

    override fun observeSearchHistory(limit: Int): Flow<List<String>> =
        grooveDao.observeSearchHistory(limit)

    override fun observeListeningStats(): Flow<ListeningStats> =
        combine<Any, ListeningStats>(
            grooveDao.observeTotalPlayCount(),
            grooveDao.observeTotalListeningMs(),
            grooveDao.observeLikedCount(),
            grooveDao.observePlaylistCount(),
            grooveDao.observeLocalCount(),
            grooveDao.observeDownloadedCount(),
        ) { values ->
            ListeningStats(
                totalPlays = values[0] as Int,
                totalListeningMs = values[1] as Long,
                likedCount = values[2] as Int,
                playlistCount = values[3] as Int,
                localTrackCount = values[4] as Int,
                downloadedCount = values[5] as Int,
            )
        }

    override suspend fun toggleLike(track: Track): Boolean = withContext(Dispatchers.IO) {
        val existing = grooveDao.getTrackById(track.id)
        val newLiked = !(existing?.isLiked ?: track.isLiked)
        val now = System.currentTimeMillis()
        setTrackLiked(track, newLiked, now)
        newLiked
    }

    override suspend fun setTrackLiked(track: Track, liked: Boolean, likedAt: Long) = withContext(Dispatchers.IO) {
        val existing = grooveDao.getTrackById(track.id)
        if (existing == null) {
            grooveDao.upsertTrack(
                TrackEntity.fromDomain(
                    track = track,
                    preserveLiked = liked,
                    preserveDisliked = if (liked) false else track.isDisliked,
                    likedAt = if (liked) likedAt else 0L,
                )
            )
        } else {
            grooveDao.setTrackLiked(track.id, liked, if (liked) likedAt else 0L)
        }
    }

    override suspend fun isLiked(trackId: String): Boolean = withContext(Dispatchers.IO) {
        grooveDao.getTrackById(trackId)?.isLiked ?: false
    }

    override suspend fun toggleDislike(track: Track): Boolean = withContext(Dispatchers.IO) {
        val existing = grooveDao.getTrackById(track.id)
        val newDisliked = !(existing?.isDisliked ?: track.isDisliked)
        val now = System.currentTimeMillis()
        setTrackDisliked(track, newDisliked, now)
        newDisliked
    }

    override suspend fun setTrackDisliked(track: Track, disliked: Boolean, dislikedAt: Long) = withContext(Dispatchers.IO) {
        val existing = grooveDao.getTrackById(track.id)
        if (existing == null) {
            grooveDao.upsertTrack(
                TrackEntity.fromDomain(
                    track = track,
                    preserveLiked = if (disliked) false else track.isLiked,
                    preserveDisliked = disliked,
                    dislikedAt = if (disliked) dislikedAt else 0L,
                )
            )
        } else {
            grooveDao.setTrackDisliked(track.id, disliked, if (disliked) dislikedAt else 0L)
        }
    }

    override suspend fun isDisliked(trackId: String): Boolean = withContext(Dispatchers.IO) {
        grooveDao.getTrackById(trackId)?.isDisliked ?: false
    }

    override suspend fun clearUserLibraryForAccountSwitch() = withContext(Dispatchers.IO) {
        grooveDao.clearUserLibraryTables()
    }

    override suspend fun upsertTrack(track: Track) = withContext(Dispatchers.IO) {
        grooveDao.upsertTrack(mergeWithExisting(track, grooveDao.getTrackById(track.id)))
    }

    override suspend fun upsertTracks(tracks: List<Track>) = withContext(Dispatchers.IO) {
        saveTracks(tracks)
    }

    private suspend fun known(ids: Collection<String>): Map<String, TrackEntity> =
        ids.distinct().chunked(800).flatMap { grooveDao.getTracksByIds(it) }.associateBy { it.id }

    /** Only the ones that really changed are written, all together. */
    private suspend fun saveTracks(tracks: List<Track>) {
        val had = known(tracks.map { it.id })
        val changed = tracks.map { mergeWithExisting(it, had[it.id]) }.filter { it != had[it.id] }
        if (changed.isNotEmpty()) grooveDao.upsertTracks(changed)
    }

    override suspend fun restoreTaste(
        liked: List<Pair<Track, Long>>,
        disliked: List<Pair<Track, Long>>,
        unliked: Map<String, Long>,
        undisliked: Map<String, Long>,
    ) = withContext(Dispatchers.IO) {
        val ids = liked.map { it.first.id } + disliked.map { it.first.id } + unliked.keys + undisliked.keys
        val had = known(ids)
        val next = HashMap<String, TrackEntity>()
        fun now(t: Track) = next[t.id] ?: mergeWithExisting(t, had[t.id])
        for ((t, at) in liked) {
            val e = now(t)
            // What was decided last counts, here or on the other device.
            val on = (unliked[t.id] ?: 0L) <= at && e.dislikedAt <= at
            next[t.id] = if (on) e.copy(isLiked = true, likedAt = maxOf(at, e.likedAt), isDisliked = false, dislikedAt = 0L) else if (e.isLiked && (unliked[t.id] ?: 0L) >= e.likedAt) e.copy(isLiked = false, likedAt = 0L) else e
        }
        for ((t, at) in disliked) {
            val e = now(t)
            val on = (undisliked[t.id] ?: 0L) <= at && e.likedAt <= at
            next[t.id] = if (on) e.copy(isDisliked = true, dislikedAt = maxOf(at, e.dislikedAt), isLiked = false, likedAt = 0L) else e
        }
        for ((id, at) in unliked) (next[id] ?: had[id])?.let { if (it.isLiked && at >= it.likedAt) next[id] = it.copy(isLiked = false, likedAt = 0L) }
        for ((id, at) in undisliked) (next[id] ?: had[id])?.let { if (it.isDisliked && at >= it.dislikedAt) next[id] = it.copy(isDisliked = false, dislikedAt = 0L) }
        val changed = next.values.filter { it != had[it.id] }
        if (changed.isNotEmpty()) grooveDao.upsertTracks(changed)
    }

    override suspend fun likedTimes(): Map<String, Long> = withContext(Dispatchers.IO) {
        grooveDao.observeLikedTracks().first().associate { it.id to it.likedAt }
    }

    override suspend fun dislikedTimes(): Map<String, Long> = withContext(Dispatchers.IO) {
        grooveDao.observeDislikedTracks().first().associate { it.id to it.dislikedAt }
    }

    override suspend fun replaceEverywhere(oldId: String, new: Track): Int = withContext(Dispatchers.IO) {
        val at = System.currentTimeMillis()
        val lists = grooveDao.playlistsWith(oldId)
        grooveDao.swapTrack(oldId, mergeWithExisting(new, grooveDao.getTrackById(new.id)))
        // Another device must not bring the old one back.
        lists.forEach { preferencesDataStore.applyPlaylistTrackChanges(it, listOf(oldId), listOf(new.id), at); grooveDao.touchPlaylistUpdatedAt(it, at) }
        preferencesDataStore.recordUnlikedTrackId(oldId, at)
        lists.size
    }

    /**
     * Saving a song again (from search, an import or cloud sync) must not wipe what this device
     * knows about it: liked/disliked/downloaded state, the downloaded file, or when it was first added.
     */
    private fun mergeWithExisting(track: Track, existing: TrackEntity?): TrackEntity {
        val entity = TrackEntity.fromDomain(
            track = track,
            preserveLiked = existing?.isLiked ?: track.isLiked,
            preserveDisliked = existing?.isDisliked ?: track.isDisliked,
            preserveDownloaded = existing?.isDownloaded ?: track.isDownloaded,
            likedAt = existing?.likedAt ?: 0L,
            dislikedAt = existing?.dislikedAt ?: 0L,
            downloadedAt = existing?.downloadedAt ?: 0L,
        )
        if (existing == null) return entity
        return entity.copy(
            localUri = track.localUri ?: existing.localUri,
            addedAt = existing.addedAt.takeIf { it > 0L } ?: entity.addedAt,
            durationMs = if (entity.durationMs > 0L) entity.durationMs else existing.durationMs,
            artworkUrl = entity.artworkUrl ?: existing.artworkUrl,
        )
    }

    override suspend fun updateTrackMetadata(
        trackId: String,
        title: String,
        artist: String,
        album: String?,
        artworkUrl: String?,
    ) = withContext(Dispatchers.IO) {
        grooveDao.updateTrackMetadata(
            trackId = trackId,
            title = title.trim().ifBlank { "Untitled" },
            artist = artist.trim().ifBlank { "Unknown Artist" },
            album = album?.trim()?.takeIf { it.isNotBlank() },
            artworkUrl = artworkUrl?.trim()?.takeIf { it.isNotBlank() },
        )
    }

    override suspend fun recordPlay(track: Track, playedMs: Long) {
        recordPlaySession(track, playedMs, System.currentTimeMillis())
    }

    override suspend fun recordPlaySession(track: Track, playedMs: Long, playedAt: Long): Long =
        withContext(Dispatchers.IO) {
            upsertTrack(track)
            grooveDao.insertListeningHistory(
                ListeningHistoryEntity(
                    trackId = track.id,
                    playedAt = playedAt,
                    durationPlayedMs = playedMs.coerceAtLeast(0L),
                )
            )
        }

    override suspend fun updatePlayDuration(historyId: Long, totalPlayedMs: Long) = withContext(Dispatchers.IO) {
        if (historyId > 0L && totalPlayedMs >= 0L) {
            grooveDao.updateListeningHistoryDuration(historyId, totalPlayedMs)
        }
    }

    override suspend fun getRecentPlayRecords(limit: Int): List<PlayHistoryRecord> = withContext(Dispatchers.IO) {
        val rows = grooveDao.getRecentListeningHistoryRaw(limit)
        val songs = known(rows.map { it.trackId })
        rows.mapNotNull { row ->
            val track = songs[row.trackId]?.toDomain() ?: return@mapNotNull null
            PlayHistoryRecord(
                track = track,
                playedAt = row.playedAt,
                durationPlayedMs = row.durationPlayedMs,
            )
        }
    }

    override suspend fun restorePlayHistory(records: List<PlayHistoryRecord>) = withContext(Dispatchers.IO) {
        if (records.isEmpty()) return@withContext
        // The same play can be told by two devices a few seconds apart.
        val had = grooveDao.getListeningHistorySince(records.minOf { it.playedAt } - 30_000L).groupBy({ it.trackId }, { it.playedAt })
        val fresh = records.filter { r -> had[r.track.id].orEmpty().none { kotlin.math.abs(it - r.playedAt) < 30_000L } }
            .distinctBy { it.track.id to it.playedAt / 30_000L }
        if (fresh.isEmpty()) return@withContext
        saveTracks(fresh.map { it.track }.distinctBy { it.id })
        grooveDao.insertListeningHistory(fresh.map { ListeningHistoryEntity(trackId = it.track.id, playedAt = it.playedAt, durationPlayedMs = it.durationPlayedMs.coerceAtLeast(0L)) })
    }

    override suspend fun saveSearchQuery(query: String) = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isNotBlank()) {
            grooveDao.insertSearchQuery(SearchHistoryEntity(query = clean))
        }
    }

    override suspend fun deleteSearchQuery(query: String) = withContext(Dispatchers.IO) {
        preferencesDataStore.forgetSearch(query)
        grooveDao.deleteSearchQuery(query)
    }

    override suspend fun forgetSearchesUntil(until: Long, one: Map<String, Long>) = withContext(Dispatchers.IO) {
        if (until > 0L) grooveDao.deleteSearchesUntil(until)
        val had = grooveDao.getSearchHistoryRaw(200)
        had.filter { (one[it.query] ?: 0L) >= it.searchedAt }.forEach { grooveDao.deleteSearchQuery(it.query) }
    }

    override suspend fun clearSearchHistory() = withContext(Dispatchers.IO) {
        preferencesDataStore.forgetAllSearches()
        grooveDao.clearSearchHistory()
    }

    override suspend fun getSearchHistoryRecords(limit: Int): List<SearchHistoryRecord> = withContext(Dispatchers.IO) {
        grooveDao.getSearchHistoryRaw(limit).map {
            SearchHistoryRecord(query = it.query, searchedAt = it.searchedAt)
        }
    }

    override suspend fun restoreSearchQueries(records: List<SearchHistoryRecord>) = withContext(Dispatchers.IO) {
        val existing = grooveDao.getSearchHistoryRaw(100).associateBy { it.query }
        records.forEach { rec ->
            val clean = rec.query.trim()
            if (clean.isNotBlank()) {
                val cur = existing[clean]
                if (cur == null || rec.searchedAt > cur.searchedAt) {
                    grooveDao.insertSearchQuery(SearchHistoryEntity(query = clean, searchedAt = rec.searchedAt))
                }
            }
        }
    }

    override suspend fun createPlaylist(
        name: String,
        description: String?,
        initialTrack: Track?,
    ): Playlist = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val entity = PlaylistEntity(
            id = id,
            name = name.trim().ifBlank { "Untitled Playlist" },
            description = description?.trim()?.takeIf { it.isNotBlank() },
            artworkUrl = initialTrack?.artworkUrl,
            isLocal = true,
            isEditable = true,
            createdAt = now,
            updatedAt = now,
        )
        grooveDao.insertPlaylist(entity)
        if (initialTrack != null) {
            upsertTrack(initialTrack)
            grooveDao.insertPlaylistTrackRef(
                PlaylistTrackCrossRef(
                    playlistId = id,
                    trackId = initialTrack.id,
                    position = 0,
                    addedAt = now,
                )
            )
        }
        Playlist(
            id = entity.id,
            name = entity.name,
            description = entity.description,
            artworkUrl = entity.artworkUrl,
            collageArtworkUrls = listOfNotNull(initialTrack?.artworkUrl),
            isLocal = true,
            isEditable = true,
            trackCount = if (initialTrack != null) 1 else 0,
            tracks = listOfNotNull(initialTrack),
            createdAt = now,
            updatedAt = now,
        )
    }

    override suspend fun saveQueueAsPlaylist(name: String, tracks: List<Track>): Playlist =
        saveImportedPlaylist(
            name = name.trim().ifBlank { "Groove Mix" },
            description = "Saved from Up Next Queue (${tracks.distinctBy { it.id }.size} tracks)",
            artworkUrl = null,
            tracks = tracks,
        )

    override suspend fun saveImportedPlaylist(
        name: String,
        description: String?,
        artworkUrl: String?,
        tracks: List<Track>,
        source: PlaylistSource?,
    ): Playlist =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val existing = source?.let { grooveDao.getPlaylistBySource(it.provider, it.id) }
            val id = existing?.id ?: UUID.randomUUID().toString()
            val existingTracks = existing?.let { observePlaylistWithTracks(it.id).first()?.tracks }.orEmpty()
            val existingRefs = existing?.let { grooveDao.getPlaylistRefs(it.id) }.orEmpty().associateBy { it.trackId }
            val lastSync = existing?.lastSyncedAt ?: 0L
            val removedMap = preferencesDataStore.getRemovedPlaylistTrackTombstones()
            val newIds = tracks.mapTo(HashSet()) { it.id }
            // Updating from the source mirrors it: songs removed there go away here too, and a song
            // that now matches a different upload doesn't leave a duplicate behind. Songs the user
            // added in Groove after the last update (added later than lastSyncedAt) are kept.
            val preservedOld = existingTracks.filter { old ->
                val addedAt = existingRefs[old.id]?.addedAt ?: 0L
                old.id !in newIds && addedAt > lastSync && (removedMap["${id}::${old.id}"] ?: 0L) == 0L
            }
            val preservedIds = preservedOld.mapTo(HashSet()) { it.id }
            val cleanTracks = (tracks + preservedOld).distinctBy { it.id }
            if (existing != null) {
                val keptIds = cleanTracks.mapTo(HashSet()) { it.id }
                // Record what the update removed so cloud sync (which merges playlists) doesn't
                // bring those songs back, and un-remove songs that are back in the source.
                preferencesDataStore.applyPlaylistTrackChanges(
                    playlistId = id,
                    removedTrackIds = existingTracks.map { it.id }.filter { it !in keptIds },
                    restoredTrackIds = newIds.filter { (removedMap["${id}::$it"] ?: 0L) > 0L },
                    at = now,
                )
            }
            val collages = cleanTracks.mapNotNull { it.artworkUrl }.distinct().take(4)
            val resolvedArt = artworkUrl?.takeIf { it.isNotBlank() } ?: collages.firstOrNull()
            val entity = PlaylistEntity(
                id = id,
                name = existing?.name ?: name.trim().ifBlank { "Imported Playlist" },
                description = description?.trim()?.takeIf { it.isNotBlank() } ?: existing?.description,
                artworkUrl = resolvedArt ?: existing?.artworkUrl,
                isLocal = true,
                isEditable = true,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
                sourceProvider = source?.provider,
                sourceId = source?.id,
                sourceUrl = source?.url,
                lastSyncedAt = if (source != null) now else 0L,
            )
            grooveDao.insertPlaylist(entity)
            if (cleanTracks.isNotEmpty()) upsertTracks(cleanTracks)
            grooveDao.replacePlaylistContents(
                id,
                cleanTracks.mapIndexed { idx, track ->
                    // User-added songs must stay "newer than the last update" so the next update keeps them too.
                    val addedAt = if (track.id in preservedIds) now + 1 else now
                    PlaylistTrackCrossRef(playlistId = id, trackId = track.id, position = idx, addedAt = addedAt)
                },
            )
            Playlist(
                id = entity.id,
                name = entity.name,
                description = entity.description,
                artworkUrl = entity.artworkUrl,
                collageArtworkUrls = collages,
                isLocal = true,
                isEditable = true,
                trackCount = cleanTracks.size,
                tracks = cleanTracks,
                createdAt = entity.createdAt,
                updatedAt = now,
                source = entity.toSource(),
                lastSyncedAt = entity.lastSyncedAt,
            )
        }

    override suspend fun setPlaylistSource(playlistId: String, source: PlaylistSource?) = withContext(Dispatchers.IO) {
        grooveDao.updatePlaylistSource(
            playlistId = playlistId,
            provider = source?.provider,
            sourceId = source?.id,
            sourceUrl = source?.url,
            syncedAt = if (source != null) System.currentTimeMillis() else 0L,
        )
    }

    override suspend fun findPlaylistBySource(provider: String, sourceId: String): Playlist? =
        withContext(Dispatchers.IO) {
            val entity = grooveDao.getPlaylistBySource(provider, sourceId) ?: return@withContext null
            observePlaylistWithTracks(entity.id).first()
        }

    override suspend fun upsertPlaylistFromCloud(
        id: String,
        name: String,
        description: String?,
        artworkUrl: String?,
        tracks: List<Track>,
        createdAt: Long,
        updatedAt: Long,
        source: PlaylistSource?,
        lastSyncedAt: Long,
    ): Playlist = withContext(Dispatchers.IO) {
        val existingLocal = observePlaylistWithTracks(id).first()
        val removedMap = preferencesDataStore.getRemovedPlaylistTrackTombstones()
        val localUpdated = existingLocal?.updatedAt ?: 0L
        val incomingPrimary = existingLocal == null || updatedAt > localUpdated ||
            (updatedAt == localUpdated && tracks.size >= existingLocal.tracks.size)
        val primaryList = if (incomingPrimary) tracks else existingLocal.tracks
        val secondaryList = if (incomingPrimary) existingLocal?.tracks.orEmpty() else tracks
        val primaryIds = primaryList.mapTo(HashSet()) { it.id }
        val survived = secondaryList.filter { tr ->
            tr.id !in primaryIds && (removedMap["${id}::${tr.id}"] ?: 0L) == 0L
        }
        val cleanTracks = (primaryList + survived).distinctBy { it.id }
        val collages = cleanTracks.mapNotNull { it.artworkUrl }.distinct().take(4)
        val localEntity = grooveDao.getPlaylistById(id)
        // Whoever changed it last named it and chose its cover.
        val useTheirs = existingLocal == null || updatedAt >= localUpdated
        val resolvedArt = (if (useTheirs) artworkUrl else localEntity?.artworkUrl)?.takeIf { it.isNotBlank() }
            ?: localEntity?.artworkUrl?.takeIf { it.isNotBlank() }
            ?: artworkUrl?.takeIf { it.isNotBlank() }
            ?: collages.firstOrNull()
        val since = grooveDao.getPlaylistRefs(id).associate { it.trackId to it.addedAt }
        val resolvedSource = source ?: localEntity?.toSource()
        val effectiveUpdated = maxOf(updatedAt, localUpdated).takeIf { it > 0L } ?: System.currentTimeMillis()
        val entity = PlaylistEntity(
            id = id,
            name = (if (useTheirs) name else existingLocal.name).trim().ifBlank { existingLocal?.name ?: "Synced Playlist" },
            description = if (useTheirs) description?.trim()?.takeIf { it.isNotBlank() } ?: existingLocal?.description else existingLocal.description,
            artworkUrl = resolvedArt,
            isLocal = true,
            isEditable = true,
            createdAt = listOfNotNull(createdAt.takeIf { it > 0L }, existingLocal?.createdAt?.takeIf { it > 0L })
                .minOrNull() ?: System.currentTimeMillis(),
            updatedAt = effectiveUpdated,
            sourceProvider = resolvedSource?.provider,
            sourceId = resolvedSource?.id,
            sourceUrl = resolvedSource?.url,
            lastSyncedAt = maxOf(localEntity?.lastSyncedAt ?: 0L, lastSyncedAt),
        )
        val had = known(cleanTracks.map { it.id })
        grooveDao.savePlaylist(
            entity,
            cleanTracks.map { mergeWithExisting(it, had[it.id]) }.filter { it != had[it.id] },
            cleanTracks.mapIndexed { idx, track -> PlaylistTrackCrossRef(playlistId = id, trackId = track.id, position = idx, addedAt = since[track.id] ?: track.addedAt.takeIf { it > 0L } ?: entity.updatedAt) },
        )
        Playlist(
            id = entity.id,
            name = entity.name,
            description = entity.description,
            artworkUrl = entity.artworkUrl,
            collageArtworkUrls = collages,
            isLocal = true,
            isEditable = true,
            trackCount = cleanTracks.size,
            tracks = cleanTracks,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
            source = resolvedSource,
            lastSyncedAt = entity.lastSyncedAt,
        )
    }

    override suspend fun removeDuplicateTracksFromPlaylist(playlistId: String): Int =
        withContext(Dispatchers.IO) {
            val current = observePlaylistWithTracks(playlistId).first() ?: return@withContext 0
            val seenIds = HashSet<String>()
            val seenSignatures = HashSet<String>()
            val kept = ArrayList<Track>(current.tracks.size)
            val removed = ArrayList<Track>()
            for (tr in current.tracks) {
                val sig = "${tr.title.trim().lowercase()}::${tr.artist.trim().lowercase()}"
                if (seenIds.add(tr.id) && seenSignatures.add(sig)) {
                    kept.add(tr)
                } else {
                    removed.add(tr)
                }
            }
            if (removed.isEmpty()) return@withContext 0
            val now = System.currentTimeMillis()
            grooveDao.replacePlaylistContents(
                playlistId,
                kept.mapIndexed { idx, track ->
                    PlaylistTrackCrossRef(playlistId = playlistId, trackId = track.id, position = idx, addedAt = now)
                },
            )
            removed.forEach { dup ->
                if (dup.id !in seenIds) {
                    preferencesDataStore.recordRemovedPlaylistTrack(playlistId, dup.id, now)
                }
            }
            grooveDao.touchPlaylistUpdatedAt(playlistId, now)
            removed.size
        }

    override suspend fun renamePlaylist(playlistId: String, newName: String, newDescription: String?) =
        withContext(Dispatchers.IO) {
            val cleanName = newName.trim().ifBlank { return@withContext }
            grooveDao.updatePlaylistInfo(
                playlistId = playlistId,
                name = cleanName,
                description = newDescription?.trim()?.takeIf { it.isNotBlank() },
                updatedAt = System.currentTimeMillis(),
            )
        }

    override suspend fun setPlaylistCover(playlistId: String, artworkUrl: String?) = withContext(Dispatchers.IO) {
        grooveDao.updatePlaylistArtwork(playlistId, artworkUrl, System.currentTimeMillis())
    }

    override suspend fun deletePlaylist(playlistId: String) = withContext(Dispatchers.IO) {
        preferencesDataStore.recordDeletedPlaylistId(playlistId)
        grooveDao.deletePlaylist(playlistId)
    }

    override suspend fun dropPlaylist(playlistId: String) = withContext(Dispatchers.IO) {
        grooveDao.deletePlaylist(playlistId)
    }

    override suspend fun addTrackToPlaylist(playlistId: String, track: Track) = withContext(Dispatchers.IO) {
        preferencesDataStore.clearRemovedPlaylistTrack(playlistId, track.id)
        upsertTrack(track)
        if (grooveDao.getPlaylistRefs(playlistId).any { it.trackId == track.id }) return@withContext
        val nextPos = grooveDao.getNextPlaylistPosition(playlistId)
        val now = System.currentTimeMillis()
        grooveDao.insertPlaylistTrackRef(
            PlaylistTrackCrossRef(
                playlistId = playlistId,
                trackId = track.id,
                position = nextPos,
                addedAt = now,
            )
        )
        if (nextPos == 0 && !track.artworkUrl.isNullOrBlank()) {
            grooveDao.updatePlaylistArtwork(playlistId, track.artworkUrl, now)
        } else {
            grooveDao.touchPlaylistUpdatedAt(playlistId, now)
        }
    }

    override suspend fun addTracksToPlaylist(playlistId: String, tracks: List<Track>): Int = withContext(Dispatchers.IO) {
        val refs = grooveDao.getPlaylistRefs(playlistId)
        val have = refs.mapTo(HashSet()) { it.trackId }
        val fresh = tracks.distinctBy { it.id }.filter { it.id !in have }
        if (fresh.isEmpty()) return@withContext 0
        val now = System.currentTimeMillis()
        saveTracks(fresh)
        preferencesDataStore.applyPlaylistTrackChanges(playlistId, emptyList(), fresh.map { it.id }, now)
        var at = grooveDao.getNextPlaylistPosition(playlistId)
        grooveDao.insertPlaylistTrackRefs(fresh.map { PlaylistTrackCrossRef(playlistId = playlistId, trackId = it.id, position = at++, addedAt = now) })
        val pl = grooveDao.getPlaylistById(playlistId)
        if (pl != null && pl.artworkUrl.isNullOrBlank()) grooveDao.updatePlaylistArtwork(playlistId, fresh.firstNotNullOfOrNull { it.artworkUrl }, now) else grooveDao.touchPlaylistUpdatedAt(playlistId, now)
        fresh.size
    }

    override suspend fun setPlaylistTracks(playlistId: String, tracks: List<Track>) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val clean = tracks.distinctBy { it.id }
        val keep = clean.mapTo(HashSet()) { it.id }
        val had = grooveDao.getPlaylistRefs(playlistId)
        val since = had.associate { it.trackId to it.addedAt }
        saveTracks(clean)
        preferencesDataStore.applyPlaylistTrackChanges(playlistId, had.map { it.trackId }.filter { it !in keep }, keep.filter { it !in since }, now)
        grooveDao.replacePlaylistContents(playlistId, clean.mapIndexed { i, t -> PlaylistTrackCrossRef(playlistId = playlistId, trackId = t.id, position = i, addedAt = since[t.id] ?: now) })
        val source = grooveDao.getPlaylistById(playlistId)?.toSource()
        if (source != null) grooveDao.updatePlaylistSource(playlistId, source.provider, source.id, source.url, now)
        grooveDao.touchPlaylistUpdatedAt(playlistId, now)
    }

    override suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String) =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            preferencesDataStore.recordRemovedPlaylistTrack(playlistId, trackId, now)
            grooveDao.removeTrackFromPlaylist(playlistId, trackId)
            grooveDao.touchPlaylistUpdatedAt(playlistId, now)
        }

    override suspend fun reorderPlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) =
        withContext(Dispatchers.IO) {
            val refs = grooveDao.getPlaylistRefs(playlistId).toMutableList()
            if (fromIndex !in refs.indices || toIndex !in refs.indices || fromIndex == toIndex) return@withContext
            val moved = refs.removeAt(fromIndex)
            refs.add(toIndex, moved)
            val reindexed = refs.mapIndexed { idx, ref -> ref.copy(position = idx) }
            grooveDao.updatePlaylistRefs(reindexed)
            grooveDao.touchPlaylistUpdatedAt(playlistId, System.currentTimeMillis())
        }

    override suspend fun replacePlaylistTracks(playlistId: String, tracks: List<Track>, updatedAt: Long) =
        withContext(Dispatchers.IO) {
            val clean = tracks.distinctBy { it.id }
            if (clean.isNotEmpty()) upsertTracks(clean)
            grooveDao.replacePlaylistContents(
                playlistId,
                clean.mapIndexed { idx, track ->
                    PlaylistTrackCrossRef(playlistId = playlistId, trackId = track.id, position = idx, addedAt = updatedAt)
                },
            )
            grooveDao.touchPlaylistUpdatedAt(playlistId, updatedAt)
        }

    override suspend fun scanLocalAudio(): Int = withContext(Dispatchers.IO) {
        // Groove's own downloads live in the same folder but are already listed under Downloads.
        val downloads = grooveDao.observeDownloadedTracks().first()
            .filter { it.sourceType != AudioSourceType.LOCAL.name }
            .mapNotNull { it.localUri?.let(android.net.Uri::parse) }
        val skipIds = downloads.filter { it.scheme == "content" }.mapNotNullTo(HashSet()) { it.lastPathSegment?.toLongOrNull() }
        val skipPaths = downloads.filter { it.scheme == "file" }.mapNotNullTo(HashSet()) { it.path }
        val localTracks = localAudioScanner.scanDeviceAudio(skipIds, skipPaths) ?: return@withContext 0
        if (localTracks.isNotEmpty()) upsertTracks(localTracks)
        // Forget songs that aren't in the folder any more (earlier versions listed the whole phone).
        // Liked songs and songs in playlists are kept.
        val activeIds = localTracks.mapTo(HashSet()) { it.id }
        val staleIds = grooveDao.getLocalTrackIdsOnce().filter { it !in activeIds }
        staleIds.chunked(200).forEach { batch ->
            grooveDao.deleteRemovedLocalTracksBatch(batch)
        }
        localTracks.size
    }

    override suspend fun getTrackById(trackId: String): Track? = withContext(Dispatchers.IO) {
        grooveDao.getTrackById(trackId)?.toDomain()
    }

    override suspend fun getTracks(ids: List<String>): Map<String, Track> = withContext(Dispatchers.IO) { known(ids).mapValues { it.value.toDomain() } }

    override suspend fun markTrackDownloaded(track: Track, downloaded: Boolean, exportedUri: String?) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val existing = grooveDao.getTrackById(track.id)
        if (existing == null) {
            grooveDao.upsertTrack(
                TrackEntity.fromDomain(
                    track = track.copy(localUri = exportedUri ?: track.localUri),
                    preserveDownloaded = downloaded,
                    downloadedAt = if (downloaded) now else 0L,
                )
            )
        } else if (!downloaded && existing.sourceType == com.groove.music.domain.model.AudioSourceType.STREAM.name) {
            grooveDao.clearStreamDownload(track.id)
        } else {
            grooveDao.setTrackDownloaded(track.id, downloaded, if (downloaded) now else 0L, exportedUri)
        }
    }

    override suspend fun getTrackMemory(trackId: String): TrackMemory? = withContext(Dispatchers.IO) {
        grooveDao.getTrackMemory(trackId)?.toDomain()
    }

    override suspend fun getAllTrackMemories(): List<TrackMemory> = withContext(Dispatchers.IO) {
        grooveDao.getAllTrackMemoriesOnce().map { it.toDomain() }
    }

    override suspend fun saveTrackMemory(memory: TrackMemory) = withContext(Dispatchers.IO) {
        grooveDao.saveTrackMemory(
            TrackMemoryEntity(
                trackId = memory.trackId,
                speed = memory.speed,
                pitch = memory.pitch,
                eqPresetName = memory.eqPresetName,
                updatedAt = if (memory.updatedAt > 0L) memory.updatedAt else System.currentTimeMillis(),
            )
        )
    }

    override suspend fun getLyricsOffset(trackId: String): Pair<Long, Long>? = withContext(Dispatchers.IO) {
        grooveDao.getLyricsOffset(trackId)?.let { it.offsetMs to it.updatedAt }
    }

    override suspend fun getAllLyricsOffsets(): Map<String, Pair<Long, Long>> = withContext(Dispatchers.IO) {
        grooveDao.getAllLyricsOffsets().associate { it.trackId to (it.offsetMs to it.updatedAt) }
    }

    override suspend fun saveLyricsOffset(trackId: String, offsetMs: Long?, updatedAt: Long) = withContext(Dispatchers.IO) {
        if (offsetMs == null) {
            grooveDao.deleteLyricsOffset(trackId)
        } else {
            grooveDao.saveLyricsOffset(
                com.groove.music.data.local.db.LyricsOffsetEntity(
                    trackId = trackId,
                    offsetMs = offsetMs,
                    updatedAt = if (updatedAt > 0L) updatedAt else System.currentTimeMillis(),
                )
            )
        }
    }

    override suspend fun deleteTrackMemory(trackId: String) = withContext(Dispatchers.IO) {
        preferencesDataStore.forgetMemory(trackId)
        grooveDao.deleteTrackMemory(trackId)
    }

    override suspend fun enqueuePendingCloudEvent(eventId: String, kind: String, payloadJson: String) =
        withContext(Dispatchers.IO) {
            grooveDao.insertPendingCloudEvent(
                PendingCloudEventEntity(
                    eventId = eventId,
                    kind = kind,
                    payloadJson = payloadJson,
                    createdAt = System.currentTimeMillis(),
                )
            )
        }

    override suspend fun getPendingCloudEvents(limit: Int): List<PendingCloudEventRecord> =
        withContext(Dispatchers.IO) {
            grooveDao.getPendingCloudEvents(limit).map {
                PendingCloudEventRecord(
                    eventId = it.eventId,
                    kind = it.kind,
                    payloadJson = it.payloadJson,
                    createdAt = it.createdAt,
                )
            }
        }

    override suspend fun deletePendingCloudEvents(eventIds: List<String>) = withContext(Dispatchers.IO) {
        if (eventIds.isNotEmpty()) {
            eventIds.chunked(200).forEach { batch ->
                grooveDao.deletePendingCloudEvents(batch)
            }
        }
    }
}

private fun PlaylistEntity.toSource(): PlaylistSource? {
    val provider = sourceProvider ?: return null
    val id = sourceId ?: return null
    return PlaylistSource(provider = provider, id = id, url = sourceUrl)
}
