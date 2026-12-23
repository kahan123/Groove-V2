package com.groove.music.data.local.backup

import android.content.Context
import android.net.Uri
import com.groove.music.data.local.prefs.UserPreferencesDataStore
import com.groove.music.data.remote.dto.CloudPlaylistDto
import com.groove.music.data.remote.dto.CloudSettingsDto
import com.groove.music.data.remote.dto.CloudTrackDto
import com.groove.music.data.remote.dto.CloudVaultDto
import com.groove.music.domain.repository.LibraryRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryBackupManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val json: Json,
    private val libraryRepository: LibraryRepository,
    private val preferencesDataStore: UserPreferencesDataStore,
) {
    suspend fun exportToUri(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val playlists = libraryRepository.observePlaylists().first()
            val liked = libraryRepository.observeLikedTracks().first()
            val disliked = libraryRepository.observeDislikedTracks().first()
            val settings = preferencesDataStore.userSettings.first()
            val searches = libraryRepository.getSearchHistoryRecords(60)
            val history = libraryRepository.getRecentPlayRecords(20_000)
            val memories = libraryRepository.getAllTrackMemories()
            val likedAt = libraryRepository.likedTimes()
            val dislikedAt = libraryRepository.dislikedTimes()
            val marks = preferencesDataStore.libraryMarks()

            val payload = CloudVaultDto(
                playlists = playlists.map { CloudPlaylistDto.fromDomain(it) },
                likedTracks = liked.map { CloudTrackDto.fromDomain(it).copy(addedAt = likedAt[it.id] ?: it.addedAt) },
                dislikedTracks = disliked.map { CloudTrackDto.fromDomain(it).copy(dislikedAt = dislikedAt[it.id] ?: 0L) },
                savedAlbums = marks.savedAlbums,
                folders = marks.folders,
                tracks = (liked + playlists.flatMap { it.tracks }).distinctBy { it.id }
                    .map { CloudTrackDto.fromDomain(it) },
                recentSearches = searches.map {
                    com.groove.music.data.remote.dto.CloudSearchEntryDto(it.query, it.searchedAt)
                },
                listeningHistory = history.map { rec ->
                    com.groove.music.data.remote.dto.CloudListeningHistoryItemDto(
                        trackId = rec.track.id,
                        title = rec.track.title,
                        artist = rec.track.artist,
                        album = rec.track.album,
                        artworkUrl = rec.track.artworkUrl,
                        durationMs = rec.track.durationMs,
                        sourceType = rec.track.sourceType.name,
                        playedAt = rec.playedAt,
                        durationPlayedMs = rec.durationPlayedMs,
                    )
                },
                trackMemories = memories.map { mem ->
                    com.groove.music.data.remote.dto.CloudTrackMemoryDto(
                        trackId = mem.trackId,
                        speed = mem.speed,
                        pitch = mem.pitch,
                        eqPresetName = mem.eqPresetName,
                        updatedAt = mem.updatedAt,
                    )
                },
                settings = CloudSettingsDto(
                    crossfadeSeconds = settings.crossfadeSeconds,
                    qualityPreference = settings.qualityPreference.name,
                    autoRadioEnabled = settings.autoRadioEnabled,
                    smartQueueEnabled = settings.smartQueueEnabled,
                    sponsorBlockEnabled = settings.sponsorBlockEnabled,
                    skipSilenceEnabled = settings.skipSilenceEnabled,
                    eqEnabled = settings.audioFx.enabled,
                    eqPreset = settings.audioFx.preset.name,
                    eqBands = settings.audioFx.bandLevelsDb,
                    tenBandEq = settings.audioFx.tenBandLevelsDb,
                    bassBoostStrength = settings.audioFx.bassBoostStrength,
                    playbackSpeed = settings.audioFx.playbackSpeed,
                    playbackPitch = settings.audioFx.playbackPitch,
                    reverbPreset = settings.audioFx.reverbPreset.name,
                    loudnessNormalize = settings.audioFx.loudnessNormalize,
                    vocalReduceEnabled = settings.audioFx.vocalReduceEnabled,
                    spatialOrbitEnabled = settings.audioFx.spatialOrbitEnabled,
                    stereoWidth = settings.audioFx.stereoWidth,
                    autoCacheLikedWifi = settings.autoCacheLikedWifi,
                    perTrackMemoryEnabled = settings.perTrackMemoryEnabled,
                    sleepFadeSeconds = settings.sleepFadeSeconds,
                    themePack = settings.themePack.name,
                    preferAlbumAudio = settings.preferAlbumAudio,
                    aiEnabled = settings.aiEnabled,
                    region = settings.region,
                ),
                updatedAt = System.currentTimeMillis(),
            )

            // Everything is written out, so a setting at its usual value comes back too.
            val encoded = Json(from = json) { encodeDefaults = true }.encodeToString(payload)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(encoded.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("Unable to open output stream")

            "Saved ${playlists.size} playlists, ${liked.size} liked songs and ${history.size} plays"
        }
    }

    suspend fun importFromUri(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: error("Unable to read backup file")
            val vault = json.decodeFromString<CloudVaultDto>(raw)

            val now = System.currentTimeMillis()
            // What you ask back comes back, also when it was taken out since.
            libraryRepository.restoreTaste(
                liked = vault.likedTracks.map { it.toDomain().copy(isLiked = true, isDisliked = false) to now },
                disliked = vault.dislikedTracks.map { it.toDomain().copy(isDisliked = true, isLiked = false) to maxOf(1L, it.dislikedAt) },
                unliked = emptyMap(),
                undisliked = emptyMap(),
            )

            val here = libraryRepository.observePlaylists().first()
            val byId = here.associateBy { it.id }
            var lists = 0
            for (dto in vault.playlists) {
                val pl = dto.toDomain()
                if (pl.tracks.isEmpty() && byId[pl.id] != null) continue
                val same = byId[pl.id]
                if (same != null) {
                    // Still here: only what's missing from it is added.
                    if (libraryRepository.addTracksToPlaylist(same.id, pl.tracks) > 0) lists++
                    continue
                }
                // An exact copy under another id (a backup from another phone) isn't added twice.
                val ids = pl.tracks.mapTo(HashSet()) { it.id }
                if (here.any { it.name.equals(pl.name, ignoreCase = true) && it.tracks.mapTo(HashSet()) { t -> t.id } == ids }) continue
                libraryRepository.upsertPlaylistFromCloud(
                    id = pl.id, name = pl.name, description = pl.description, artworkUrl = pl.artworkUrl, tracks = pl.tracks,
                    createdAt = pl.createdAt, updatedAt = now, source = pl.source, lastSyncedAt = pl.lastSyncedAt,
                )
                lists++
            }

            val plays = vault.listeningHistory.filter { it.playedAt > 0L }
            libraryRepository.restorePlayHistory(plays.map { com.groove.music.domain.model.PlayHistoryRecord(it.toTrackDomain(), it.playedAt, it.durationPlayedMs) })
            libraryRepository.restoreSearchQueries(vault.recentSearches.map { com.groove.music.domain.model.SearchHistoryRecord(it.query, it.searchedAt) })
            vault.trackMemories.filter { kotlin.math.abs(it.speed - 1f) > 0.01f || kotlin.math.abs(it.pitch - 1f) > 0.01f }.forEach {
                libraryRepository.saveTrackMemory(com.groove.music.domain.model.TrackMemory(it.trackId, it.speed, it.pitch, null, now))
            }
            preferencesDataStore.mergeLibraryMarks(UserPreferencesDataStore.LibraryMarks(0L, emptyMap(), emptyMap(), vault.savedAlbums.map { it.copy(addedAt = now) }, emptyMap(), vault.folders.map { it.copy(updatedAt = now) }, emptyMap()))
            vault.settings?.let { preferencesDataStore.applyCloudSettings(it, now) }

            "Brought back $lists playlists, ${vault.likedTracks.size} liked songs and ${plays.size} plays"
        }
    }
}
