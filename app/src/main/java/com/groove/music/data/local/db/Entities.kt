package com.groove.music.data.local.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.groove.music.domain.model.AudioQualityInfo
import com.groove.music.domain.model.AudioSourceType
import com.groove.music.domain.model.Track

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val durationMs: Long,
    val artworkUrl: String? = null,
    val sourceType: String = AudioSourceType.STREAM.name,
    val localUri: String? = null,
    val codec: String = "OPUS",
    val bitrateKbps: Int = 160,
    val isLossless: Boolean = false,
    val sourceLabel: String = "",
    val isLiked: Boolean = false,
    val likedAt: Long = 0L,
    val isDisliked: Boolean = false,
    val dislikedAt: Long = 0L,
    val isDownloaded: Boolean = false,
    val downloadedAt: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
) {
    fun toDomain(): Track = Track(
        id = id,
        title = title,
        artist = artist,
        artistId = artistId,
        album = album,
        albumId = albumId,
        durationMs = durationMs,
        artworkUrl = artworkUrl,
        sourceType = runCatching { AudioSourceType.valueOf(sourceType) }.getOrDefault(AudioSourceType.STREAM),
        localUri = localUri,
        streamQuality = AudioQualityInfo(
            codec = codec,
            bitrateKbps = bitrateKbps,
            isLossless = isLossless,
            sourceLabel = sourceLabel,
        ),
        isLiked = isLiked,
        isDisliked = isDisliked,
        isDownloaded = isDownloaded,
        addedAt = addedAt,
    )

    companion object {
        fun fromDomain(
            track: Track,
            preserveLiked: Boolean? = null,
            preserveDisliked: Boolean? = null,
            preserveDownloaded: Boolean? = null,
            likedAt: Long = 0L,
            dislikedAt: Long = 0L,
            downloadedAt: Long = 0L,
        ): TrackEntity {
            val resolvedLiked = preserveLiked ?: track.isLiked
            val resolvedDisliked = if (resolvedLiked) false else (preserveDisliked ?: track.isDisliked)
            return TrackEntity(
                id = track.id,
                title = track.title,
                artist = track.artist,
                artistId = track.artistId,
                album = track.album,
                albumId = track.albumId,
                durationMs = track.durationMs,
                artworkUrl = track.artworkUrl,
                sourceType = track.sourceType.name,
                localUri = track.localUri,
                codec = track.streamQuality.codec,
                bitrateKbps = track.streamQuality.bitrateKbps,
                isLossless = track.streamQuality.isLossless,
                sourceLabel = track.streamQuality.sourceLabel,
                isLiked = resolvedLiked,
                likedAt = if (resolvedLiked) likedAt else 0L,
                isDisliked = resolvedDisliked,
                dislikedAt = if (resolvedDisliked) dislikedAt else 0L,
                isDownloaded = preserveDownloaded ?: track.isDownloaded,
                downloadedAt = downloadedAt,
                addedAt = if (track.addedAt > 0L) track.addedAt else System.currentTimeMillis(),
            )
        }
    }
}

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String? = null,
    val artworkUrl: String? = null,
    val isLocal: Boolean = true,
    val isEditable: Boolean = true,
    val browseId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val sourceProvider: String? = null,
    val sourceId: String? = null,
    val sourceUrl: String? = null,
    @ColumnInfo(defaultValue = "0") val lastSyncedAt: Long = 0L,
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("playlistId"), Index("trackId")],
)
data class PlaylistTrackCrossRef(
    val playlistId: String,
    val trackId: String,
    val position: Int,
    val addedAt: Long = System.currentTimeMillis(),
)

data class PlaylistWithTracks(
    @Embedded val playlist: PlaylistEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = PlaylistTrackCrossRef::class,
            parentColumn = "playlistId",
            entityColumn = "trackId",
        ),
    )
    val tracks: List<TrackEntity>,
)

@Entity(
    tableName = "listening_history",
    indices = [Index("trackId"), Index("playedAt")],
)
data class ListeningHistoryEntity(
    @PrimaryKey(autoGenerate = true) val historyId: Long = 0L,
    val trackId: String,
    val playedAt: Long = System.currentTimeMillis(),
    val durationPlayedMs: Long = 0L,
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val searchedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "cached_lyrics")
data class CachedLyricsEntity(
    @PrimaryKey val trackId: String,
    val syncedLrc: String? = null,
    val plainLyrics: String? = null,
    val isInstrumental: Boolean = false,
    val source: String = "LRCLIB",
    val cachedAt: Long = System.currentTimeMillis(),
    /** Length of the recording the lyrics were timed to (LRCLIB's duration), for spotting video intros. */
    val sourceDurationMs: Long? = null,
)

/** Your lyrics timing fix for a song, in ms (positive = lyrics later). Synced through track memories. */
@Entity(tableName = "lyrics_offsets")
data class LyricsOffsetEntity(
    @PrimaryKey val trackId: String,
    val offsetMs: Long,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "track_memories")
data class TrackMemoryEntity(
    @PrimaryKey val trackId: String,
    val speed: Float = 1.0f,
    val pitch: Float = 1.0f,
    val eqPresetName: String? = null,
    val loopStartMs: Long? = null,
    val loopEndMs: Long? = null,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    fun toDomain() = com.groove.music.domain.model.TrackMemory(
        trackId = trackId,
        speed = speed,
        pitch = pitch,
        eqPresetName = eqPresetName,
        updatedAt = updatedAt,
    )
}

@Entity(
    tableName = "pending_cloud_events",
    indices = [Index("createdAt")],
)
data class PendingCloudEventEntity(
    @PrimaryKey val eventId: String,
    val kind: String, // "ACTIVITY" or "PLAY"
    val payloadJson: String,
    val createdAt: Long = System.currentTimeMillis(),
)
