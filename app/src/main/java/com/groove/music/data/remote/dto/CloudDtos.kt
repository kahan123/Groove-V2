package com.groove.music.data.remote.dto

import com.groove.music.domain.model.AudioQualityInfo
import com.groove.music.domain.model.AudioSourceType
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.Track
import kotlinx.serialization.Serializable

@Serializable
data class ApiErrorDto(
    val error: String = "Server error",
    /** Why a sign-in was refused: missing, invalid, ended or banned. */
    val reason: String? = null,
)

@Serializable
data class CloudUserDto(
    val id: String = "",
    val email: String = "",
    val username: String = "Groove Listener",
    val avatarIndex: Count = 0,
    val avatarColorArgb: Whole = 0xFF10B981L,
    val isAdmin: Boolean = false,
    val emailVerified: Boolean = true,
    val adminPending: Boolean = false,
    val createdAt: Whole = 0L,
    val updatedAt: Whole = 0L,
)

@Serializable
data class RegisterRequestDto(
    val email: String,
    val password: String,
    val username: String,
    val avatarIndex: Count,
    val avatarColorArgb: Whole,
    val deviceId: String? = null,
)

@Serializable
data class LoginRequestDto(
    val email: String,
    val password: String,
    val deviceId: String? = null,
)

@Serializable
data class AuthResponseDto(
    val token: String = "",
    val user: CloudUserDto = CloudUserDto(),
    val vaultUpdatedAt: Whole = 0L,
    val activeMessages: List<AdminBroadcastMessageDto>? = null,
)

@Serializable
data class PasswordResetRequestDto(
    val action: String,
    val email: String,
    val code: String? = null,
    val newPassword: String? = null,
)

@Serializable
data class PasswordResetResponseDto(
    val sent: Boolean = false,
    val reset: Boolean = false,
    val message: String = "",
)

@Serializable
data class OAuthSignInRequestDto(
    val provider: String,
    val code: String? = null,
    val codeVerifier: String? = null,
    val redirectUri: String? = null,
    val accessToken: String? = null,
    val deviceId: String? = null,
)

@Serializable
data class ProviderTokensDto(
    val accessToken: String = "",
    val refreshToken: String? = null,
    val expiresIn: Whole = 3600L,
    val scope: String = "",
)

@Serializable
data class OAuthSignInResponseDto(
    val token: String = "",
    val user: CloudUserDto = CloudUserDto(),
    val vaultUpdatedAt: Whole = 0L,
    val provider: String = "",
    val providerTokens: ProviderTokensDto? = null,
    val activeMessages: List<AdminBroadcastMessageDto>? = null,
)

@Serializable
data class UpdateAccountRequestDto(
    val username: String? = null,
    val avatarIndex: Count? = null,
    val avatarColorArgb: Whole? = null,
)

@Serializable
data class MeResponseDto(
    val user: CloudUserDto = CloudUserDto(),
    val summary: CloudSummaryDto = CloudSummaryDto(),
    val activeMessages: List<AdminBroadcastMessageDto> = emptyList(),
)

@Serializable
data class CloudSummaryDto(
    val playlistsCount: Count = 0,
    val likedCount: Count = 0,
    val tracksCount: Count = 0,
    val historyCount: Count = 0,
    val vaultUpdatedAt: Whole = 0L,
)

@Serializable
data class CloudTrackDto(
    val id: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val durationMs: Whole = 0L,
    val artworkUrl: String? = null,
    val sourceType: String = AudioSourceType.STREAM.name,
    val localUri: String? = null,
    val codec: String = "OPUS",
    val bitrateKbps: Count = 160,
    val isLossless: Boolean = false,
    val isLiked: Boolean = false,
    val isDisliked: Boolean = false,
    val dislikedAt: Whole = 0L,
    val addedAt: Whole = 0L,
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
        localUri = null,
        streamQuality = AudioQualityInfo(codec = codec, bitrateKbps = bitrateKbps, isLossless = isLossless),
        isLiked = isLiked,
        isDisliked = isDisliked,
        addedAt = addedAt,
    )

    companion object {
        fun fromDomain(track: Track): CloudTrackDto = CloudTrackDto(
            id = track.id,
            title = track.title,
            artist = track.artist,
            artistId = track.artistId,
            album = track.album,
            albumId = track.albumId,
            durationMs = track.durationMs,
            artworkUrl = track.artworkUrl,
            sourceType = track.sourceType.name,
            localUri = null,
            codec = track.streamQuality.codec,
            bitrateKbps = track.streamQuality.bitrateKbps,
            isLossless = track.streamQuality.isLossless,
            isLiked = track.isLiked,
            isDisliked = track.isDisliked,
            addedAt = track.addedAt,
        )
    }
}

@Serializable
data class CloudPlaylistDto(
    val id: String,
    val name: String,
    val description: String? = null,
    val artworkUrl: String? = null,
    val tracks: List<CloudTrackDto> = emptyList(),
    val createdAt: Whole = 0L,
    val updatedAt: Whole = 0L,
    val sourceProvider: String? = null,
    val sourceId: String? = null,
    val sourceUrl: String? = null,
    val lastSyncedAt: Whole = 0L,
    val removedTrackIds: List<CloudTombstoneDto> = emptyList(),
) {
    fun toDomain(): Playlist = Playlist(
        id = id,
        name = name,
        description = description,
        artworkUrl = artworkUrl ?: tracks.firstOrNull()?.artworkUrl,
        collageArtworkUrls = tracks.mapNotNull { it.artworkUrl }.distinct().take(4),
        isLocal = true,
        isEditable = true,
        trackCount = tracks.size,
        tracks = tracks.map { it.toDomain() },
        createdAt = createdAt,
        updatedAt = updatedAt,
        source = if (sourceProvider != null && sourceId != null) {
            com.groove.music.domain.model.PlaylistSource(sourceProvider, sourceId, sourceUrl)
        } else {
            null
        },
        lastSyncedAt = lastSyncedAt,
    )

    companion object {
        fun fromDomain(
            playlist: Playlist,
            removedTrackIds: List<CloudTombstoneDto> = emptyList(),
        ): CloudPlaylistDto = CloudPlaylistDto(
            id = playlist.id,
            name = playlist.name,
            description = playlist.description,
            artworkUrl = playlist.artworkUrl,
            tracks = playlist.tracks.map { CloudTrackDto.fromDomain(it) },
            createdAt = playlist.createdAt,
            updatedAt = playlist.updatedAt,
            sourceProvider = playlist.source?.provider,
            sourceId = playlist.source?.id,
            sourceUrl = playlist.source?.url,
            lastSyncedAt = playlist.lastSyncedAt,
            removedTrackIds = removedTrackIds,
        )
    }
}

@Serializable
data class CloudMorningAlarmDto(
    val enabled: Boolean = false,
    val hour: Count = 7,
    val minute: Count = 30,
)

@Serializable
data class CloudSettingsDto(
    val crossfadeSeconds: Count = 4,
    val qualityPreference: String = "HIGHEST_OPUS",
    val autoRadioEnabled: Boolean = true,
    val smartQueueEnabled: Boolean = true,
    val sponsorBlockEnabled: Boolean = true,
    val skipSilenceEnabled: Boolean = false,
    val autoCacheLikedWifi: Boolean = false,
    val autoCacheRepeatWifi: Boolean = false,
    val liveVisualizerEnabled: Boolean = true,
    val gaplessEnabled: Boolean = true,
    val vinylModePreferred: Boolean = false,
    val incognitoModeEnabled: Boolean = false,
    val perTrackMemoryEnabled: Boolean = true,
    val sleepFadeSeconds: Count = 30,
    val ambientSoundscape: String = "OFF",
    val ambientVolume: Float = 0.28f,
    val themePack: String = "DYNAMIC_ALBUM",
    val appIconStyle: String = "EMERALD",
    val morningAlarm: CloudMorningAlarmDto = CloudMorningAlarmDto(),
    val deviceEqProfiles: Map<String, String> = emptyMap(),
    val eqEnabled: Boolean = true,
    val eqPreset: String = "STUDIO",
    val eqBands: List<Float> = listOf(2.5f, 1f, 0.5f, 3f, 4.5f),
    val tenBandEq: List<Float> = listOf(2f, 2f, 1f, 0.5f, 0f, 1f, 2f, 3f, 4f, 4f),
    val bassBoostStrength: Count = 220,
    val playbackSpeed: Float = 1.0f,
    val playbackPitch: Float = 1.0f,
    val reverbPreset: String = "NONE",
    val loudnessNormalize: Boolean = false,
    val vocalReduceEnabled: Boolean = false,
    val spatialOrbitEnabled: Boolean = false,
    val spatialOrbitRateHz: Float = 0.16f,
    val stereoWidth: Float = 1.0f,
    val matchedHeadphoneName: String? = null,
    val region: String? = null,
    val preferAlbumAudio: Boolean = true,
    val aiEnabled: Boolean = true,
)

@Serializable
data class CloudSearchEntryDto(
    val query: String,
    val searchedAt: Whole = System.currentTimeMillis(),
)

@Serializable
data class CloudListeningHistoryItemDto(
    val playSessionId: String? = null,
    val trackId: String,
    val title: String,
    val artist: String = "Unknown Artist",
    val album: String? = null,
    val artworkUrl: String? = null,
    val durationMs: Whole = 0L,
    val sourceType: String = AudioSourceType.STREAM.name,
    val playedAt: Whole = 0L,
    val durationPlayedMs: Whole = 0L,
) {
    fun toTrackDomain(): Track = Track(
        id = trackId,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        artworkUrl = artworkUrl,
        sourceType = runCatching { AudioSourceType.valueOf(sourceType) }.getOrDefault(AudioSourceType.STREAM),
    )
}

@Serializable
data class CloudTrackMemoryDto(
    val trackId: String,
    val speed: Float = 1.0f,
    val pitch: Float = 1.0f,
    val eqPresetName: String? = null,
    val loopStartMs: Whole? = null,
    val loopEndMs: Whole? = null,
    /** Lyrics timing fix in ms (positive = lyrics later); shared with the Windows app. */
    val lyricsOffsetMs: Whole? = null,
    val updatedAt: Whole = 0L,
)

@Serializable
data class LyricsOffsetResponseDto(
    val videoId: String = "",
    val offsetMs: Whole? = null,
    val votes: Count = 0,
)

@Serializable
data class LyricsOffsetRequestDto(
    val videoId: String,
    val offsetMs: Whole? = null,
)

@Serializable
data class CloudTombstoneDto(
    val id: String,
    val deletedAt: Whole = 0L,
)

@Serializable
data class CloudPlaybackSnapshotDto(
    val currentTrack: CloudTrackDto? = null,
    val currentIndex: Count = -1,
    val queue: List<CloudTrackDto> = emptyList(),
    val positionMs: Whole = 0L,
    val isPlaying: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatMode: String = "OFF",
    val updatedAt: Whole = 0L,
)

@Serializable
data class CloudStatsSummaryDto(
    val totalPlays: Count = 0,
    val totalListeningMs: Whole = 0L,
    val likedCount: Count = 0,
    val playlistCount: Count = 0,
    val localTrackCount: Count = 0,
    val downloadedCount: Count = 0,
    val updatedAt: Whole = 0L,
)

@Serializable
data class CloudProfileSummaryDto(
    val username: String = "Groove Listener",
    val avatarIndex: Count = 0,
    val avatarColorArgb: Whole = 0xFF10B981L,
)

@Serializable
data class CloudVaultDto(
    /** The server's "nothing changed since the time you gave me" answer (no library attached). */
    val unchanged: Boolean = false,
    val playlists: List<CloudPlaylistDto> = emptyList(),
    val deletedPlaylistIds: List<CloudTombstoneDto> = emptyList(),
    val likedTracks: List<CloudTrackDto> = emptyList(),
    val unlikedTrackIds: List<CloudTombstoneDto> = emptyList(),
    val dislikedTracks: List<CloudTrackDto> = emptyList(),
    val undislikedTrackIds: List<CloudTombstoneDto> = emptyList(),
    val downloadedTracks: List<CloudTrackDto> = emptyList(),
    val localTracks: List<CloudTrackDto> = emptyList(),
    val tracks: List<CloudTrackDto> = emptyList(),
    val recentSearches: List<CloudSearchEntryDto> = emptyList(),
    val listeningHistory: List<CloudListeningHistoryItemDto> = emptyList(),
    val trackMemories: List<CloudTrackMemoryDto> = emptyList(),
    val playbackSnapshot: CloudPlaybackSnapshotDto? = null,
    val listeningStatsSummary: CloudStatsSummaryDto? = null,
    val profile: CloudProfileSummaryDto? = null,
    val settings: CloudSettingsDto? = null,
    val activeMessages: List<AdminBroadcastMessageDto> = emptyList(),
    val updatedAt: Whole = 0L,
    /** When the settings and the profile were last changed by hand, so an older copy never wins. */
    val settingsUpdatedAt: Whole = 0L,
    val profileUpdatedAt: Whole = 0L,
    val searchesClearedAt: Whole = 0L,
    val removedSearches: List<CloudTombstoneDto> = emptyList(),
    val forgottenMemories: List<CloudTombstoneDto> = emptyList(),
    val savedAlbums: List<com.groove.music.domain.model.SavedAlbum> = emptyList(),
    val unsavedAlbumIds: List<CloudTombstoneDto> = emptyList(),
    val folders: List<com.groove.music.domain.model.LibraryFolder> = emptyList(),
    val deletedFolderIds: List<CloudTombstoneDto> = emptyList(),
)

@Serializable
data class SyncPutResponseDto(
    val synced: Boolean = false,
    val playlistsCount: Count = 0,
    val likedCount: Count = 0,
    val tracksCount: Count = 0,
    val searchesCount: Count = 0,
    val updatedAt: Whole = 0L,
)

@Serializable
data class CloudPlayEventDto(
    val playSessionId: String? = null,
    val trackId: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val durationMs: Whole = 0L,
    val artworkUrl: String? = null,
    val sourceType: String = AudioSourceType.STREAM.name,
    val codec: String = "OPUS",
    val bitrateKbps: Count = 160,
    val isLossless: Boolean = false,
    val completed: Boolean = false,
    val sourceContext: String? = null,
    val durationPlayedMs: Whole,
    val playedAt: Whole = System.currentTimeMillis(),
)

@Serializable
data class CloudActivityEventDto(
    val eventId: String,
    val type: String,
    val targetId: String? = null,
    val targetTitle: String? = null,
    val targetSubtitle: String? = null,
    val numericValue: Whole = 0L,
    val metadata: Map<String, String> = emptyMap(),
    val timestamp: Whole = System.currentTimeMillis(),
)

@Serializable
data class CloudActivityBatchRequestDto(
    val events: List<CloudActivityEventDto>,
    val deviceId: String? = null,
)

@Serializable
data class CloudActivityBatchResponseDto(
    val recordedCount: Count = 0,
    val acknowledgedIds: List<String> = emptyList(),
    val activeMessages: List<AdminBroadcastMessageDto>? = null,
)

@Serializable
data class CloudArtistStatDto(
    val artist: String,
    val plays: Count,
    val listeningMs: Whole = 0L,
)

@Serializable
data class CloudTrackStatDto(
    val trackId: String,
    val title: String,
    val artist: String,
    val artworkUrl: String? = null,
    val plays: Count,
    val listeningMs: Whole = 0L,
)

@Serializable
data class CloudHistoryStatsDto(
    val totalPlays: Count = 0,
    val totalListeningMs: Whole = 0L,
    val totalListeningMinutes: Count = 0,
    val topArtists: List<CloudArtistStatDto> = emptyList(),
    val topTracks: List<CloudTrackStatDto> = emptyList(),
    val recent: List<CloudListeningHistoryItemDto> = emptyList(),
)

@Serializable
data class SharePlaylistRequestDto(
    val name: String,
    val description: String? = null,
    val ownerName: String,
    val artworkUrl: String? = null,
    val collaborative: Boolean = true,
    val tracks: List<CloudTrackDto>,
)

@Serializable
data class SharedPlaylistDocDto(
    val shareCode: String = "",
    val ownerName: String = "Groove Listener",
    val collaborative: Boolean = true,
    val contributors: List<String> = emptyList(),
    val name: String = "",
    val description: String? = null,
    val artworkUrl: String? = null,
    val tracks: List<CloudTrackDto> = emptyList(),
)

@Serializable
data class SharePlaylistResponseDto(
    val shareCode: String = "",
    val shareUrl: String = "",
    val playlist: SharedPlaylistDocDto = SharedPlaylistDocDto(),
)

@Serializable
data class CollaborativeAddTrackDto(
    val code: String,
    val track: CloudTrackDto,
    val contributorName: String,
)

@Serializable
data class JamParticipantDto(
    val userId: String = "",
    val name: String = "Listener",
    val joinedAt: Whole = 0L,
)

@Serializable
data class JamPulseDto(
    val emoji: String = "",
    val from: String = "",
    val at: Whole = 0L,
)

@Serializable
data class JamRoomCreateDto(
    val hostName: String,
    val isPlaying: Boolean = true,
    val currentIndex: Count = 0,
    val positionMs: Whole = 0L,
    val queue: List<CloudTrackDto> = emptyList(),
    val isPublic: Boolean = false,
    val title: String? = null,
)

@Serializable
data class PublicJamNowPlayingDto(val title: String = "", val artist: String = "", val artworkUrl: String? = null)

@Serializable
data class PublicJamRoomDto(
    val roomCode: String = "",
    val title: String = "",
    val hostName: String = "",
    val listeners: Count = 0,
    val isPlaying: Boolean = false,
    val nowPlaying: PublicJamNowPlayingDto? = null,
)

@Serializable
data class PublicJamListDto(val rooms: List<PublicJamRoomDto> = emptyList())

@Serializable
data class JamRoomActionDto(
    val roomCode: String,
    val action: String,
    val userName: String? = null,
    val isPlaying: Boolean? = null,
    val currentIndex: Count? = null,
    val positionMs: Whole? = null,
    val queue: List<CloudTrackDto>? = null,
    val track: CloudTrackDto? = null,
    val addedBy: String? = null,
    val emoji: String? = null,
    val from: String? = null,
    // "Finish the line" quiz
    val questions: List<JamQuizQuestionDto>? = null,
    val gameId: String? = null,
    val questionIndex: Count? = null,
    val choice: Count? = null,
    val playerId: String? = null,
    val playerName: String? = null,
)

@Serializable
data class JamQuizQuestionDto(
    val title: String = "",
    val artist: String = "",
    val start: String = "",
    val options: List<String> = emptyList(),
    /** Only sent by the host when starting a quiz; the server never returns it. */
    val answer: Count? = null,
)

@Serializable
data class JamPlayerScoreDto(
    val name: String = "",
    val points: Count = 0,
    val answered: List<Count> = emptyList(),
)

@Serializable
data class JamGameDto(
    val id: String = "",
    val questions: List<JamQuizQuestionDto> = emptyList(),
    val startedAt: Whole = 0L,
    val scores: Map<String, JamPlayerScoreDto> = emptyMap(),
)

@Serializable
data class JamAnswerResultDto(
    val questionIndex: Count = 0,
    val correct: Boolean = false,
    val answer: Count = -1,
)

@Serializable
data class JamRoomDto(
    val roomCode: String = "",
    val hostUserId: String = "",
    val hostName: String = "Host",
    val isPlaying: Boolean = false,
    val currentIndex: Count = 0,
    val positionMs: Whole = 0L,
    val effectivePositionMs: Whole = 0L,
    val queue: List<CloudTrackDto> = emptyList(),
    val participants: List<JamParticipantDto> = emptyList(),
    val latestPulse: JamPulseDto? = null,
    val updatedAt: Whole = 0L,
    val game: JamGameDto? = null,
    val answerResult: JamAnswerResultDto? = null,
    val title: String? = null,
    val isHost: Boolean = false,
    val stateAt: Whole = 0L,
    val rate: Float = 1f,
    val queueRev: Whole = 0L,
    /** The queue was left out because this app already has it. */
    val queueSame: Boolean = false,
)

@Serializable
data class SonicBlendRequestDto(
    val friendIdentifier: String,
)

@Serializable
data class SonicBlendResponseDto(
    val blendName: String = "",
    val friendUsername: String = "",
    val matchPercent: Count = 75,
    val sharedArtists: List<String> = emptyList(),
    val tracks: List<CloudTrackDto> = emptyList(),
)

@Serializable
data class AppVersionInfoDto(
    val latestVersionCode: Count = 0,
    val latestVersionName: String = "",
    val websiteUrl: String = "https://groove-studio-app.vercel.app/#download",
    val directApkUrl: String = "https://groove-studio-app.vercel.app/downloads/Groove-v5.0.2-release.apk",
    val releaseNotes: String = "",
    val mandatory: Boolean = true,
    /** Builds below this can no longer stream. 0 = use [mandatory] for every older build. */
    val minSupportedVersionCode: Count = 0,
    val activeMessages: List<AdminBroadcastMessageDto> = emptyList(),
)

@Serializable
data class AdminBroadcastMessageDto(
    val id: String = "",
    val title: String = "",
    val body: String = "",
    val type: String = "info",
    val severity: String = "",
    val active: Boolean = true,
    val dismissible: Boolean = true,
    val targetUserId: String? = null,
    val targetEmail: String? = null,
    val targetLabel: String? = null,
    val isDirect: Boolean = false,
    val createdAt: Whole = 0L,
    val updatedAt: Whole = 0L,
    val createdByEmail: String = "",
    val createdBy: String = "",
) {
    fun toDomain(): com.groove.music.domain.model.AdminBroadcastMessage {
        val rawTone = severity.ifBlank { type }.lowercase()
        val normalizedType = when (rawTone) {
            "urgent", "alert" -> "alert"
            "feature", "update" -> "update"
            "warning" -> "warning"
            else -> "info"
        }
        return com.groove.music.domain.model.AdminBroadcastMessage(
            id = id,
            title = title,
            body = body,
            type = normalizedType,
            active = active,
            dismissible = dismissible,
            targetUserId = targetUserId,
            targetLabel = targetLabel,
            isDirect = isDirect || !targetUserId.isNullOrBlank(),
            createdAt = createdAt,
            updatedAt = updatedAt,
            createdByEmail = createdByEmail.ifBlank { createdBy },
        )
    }
}

@Serializable
data class AdminMessageCreateRequestDto(
    val action: String = "create",
    val title: String,
    val body: String,
    val type: String = "info",
    val severity: String = "info",
    val active: Boolean = true,
    val dismissible: Boolean = true,
    val targetUserId: String? = null,
    val targetEmail: String? = null,
    val targetHandle: String? = null,
)

@Serializable
data class AdminMessageToggleRequestDto(
    val action: String = "toggle",
    val messageId: String,
    val id: String = messageId,
    val active: Boolean,
)

@Serializable
data class AdminMessageMutationResponseDto(
    val ok: Boolean = false,
    val message: AdminBroadcastMessageDto? = null,
    val messages: List<AdminBroadcastMessageDto> = emptyList(),
)

@Serializable
data class CloudOAuthProviderInfoDto(
    val configured: Boolean = false,
    val clientId: String? = null,
    val desktopClientId: String? = null,
)

@Serializable
data class CloudOAuthConfigDto(
    val spotify: CloudOAuthProviderInfoDto = CloudOAuthProviderInfoDto(),
    val google: CloudOAuthProviderInfoDto = CloudOAuthProviderInfoDto(),
)

@Serializable
data class AdminNowPlayingDto(
    val trackId: String = "",
    val title: String = "",
    val artist: String = "",
    val durationMs: Whole = 0L,
    val isPlaying: Boolean = true,
    val updatedAt: Whole = 0L,
)

@Serializable
data class AdminSummaryDto(
    val totalUsers: Count = 0,
    val onlineNowCount: Count = 0,
    val totalPlaylists: Count = 0,
    val totalLikedTracks: Count = 0,
    val totalPlays: Count = 0,
    val totalListeningMs: Whole = 0L,
    val totalSearches: Count = 0,
    val totalEvents: Count = 0,
    val generatedAt: Whole = 0L,
)

@Serializable
data class AdminUserSummaryDto(
    val id: String = "",
    val email: String = "",
    val username: String = "Groove Listener",
    val avatarIndex: Count = 0,
    val avatarColorArgb: Whole = 0xFF10B981L,
    val authProvider: String = "email",
    val isAdmin: Boolean = false,
    val createdAt: Whole = 0L,
    val lastLoginAt: Whole = 0L,
    val lastSeenAt: Whole = 0L,
    val isOnline: Boolean = false,
    val lastPlatform: String? = null,
    val lastVersionName: String? = null,
    val nowPlaying: AdminNowPlayingDto? = null,
    val playlistCount: Count = 0,
    val playlistNames: List<String> = emptyList(),
    val likedCount: Count = 0,
    val libraryTrackCount: Count = 0,
    val totalPlays: Count = 0,
    val totalListeningMs: Whole = 0L,
    val lastPlayedAt: Whole = 0L,
    val searchCount: Count = 0,
    val eventCount: Count = 0,
    val lastEventAt: Whole = 0L,
    val deviceCount: Count = 0,
    val vaultUpdatedAt: Whole = 0L,
    val aiToday: Count = 0,
    val aiTotal: Count = 0,
)

@Serializable
data class AdminOverviewResponseDto(
    val summary: AdminSummaryDto = AdminSummaryDto(),
    val users: List<AdminUserSummaryDto> = emptyList(),
    val messages: List<AdminBroadcastMessageDto> = emptyList(),
)

@Serializable
data class AdminTrackDto(
    val id: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    val artworkUrl: String? = null,
    val durationMs: Whole = 0L,
)

@Serializable
data class AdminPlaylistDto(
    val id: String = "",
    val name: String = "Untitled Playlist",
    val trackCount: Count = 0,
    val updatedAt: Whole = 0L,
    val tracks: List<AdminTrackDto> = emptyList(),
)

@Serializable
data class AdminSearchEntryDto(
    val query: String = "",
    val searchedAt: Whole = 0L,
)

@Serializable
data class AdminPlayEntryDto(
    val trackId: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    val durationPlayedMs: Whole = 0L,
    val durationMs: Whole = 0L,
    val sourceType: String? = null,
    val playedAt: Whole = 0L,
)

@Serializable
data class AdminTopArtistDto(
    val artist: String = "",
    val plays: Count = 0,
    val listeningMs: Whole = 0L,
)

@Serializable
data class AdminActivityEntryDto(
    val type: String = "",
    val targetTitle: String? = null,
    val targetSubtitle: String? = null,
    val numericValue: Whole = 0L,
    val timestamp: Whole = 0L,
)

@Serializable
data class AdminEventBreakdownDto(
    val type: String = "",
    val count: Count = 0,
    val lastAt: Whole = 0L,
)

@Serializable
data class AdminUserStatsDto(
    val playlistCount: Count = 0,
    val likedCount: Count = 0,
    val totalPlays: Count = 0,
    val totalListeningMs: Whole = 0L,
    val searchCount: Count = 0,
    val eventCount: Count = 0,
)

@Serializable
data class AdminUserDetailResponseDto(
    val generatedAt: Whole = 0L,
    val user: AdminUserSummaryDto = AdminUserSummaryDto(),
    val stats: AdminUserStatsDto = AdminUserStatsDto(),
    val playlists: List<AdminPlaylistDto> = emptyList(),
    val likedTracks: List<AdminTrackDto> = emptyList(),
    val searches: List<AdminSearchEntryDto> = emptyList(),
    val playHistory: List<AdminPlayEntryDto> = emptyList(),
    val topArtists: List<AdminTopArtistDto> = emptyList(),
    val recentActivity: List<AdminActivityEntryDto> = emptyList(),
    val eventBreakdown: List<AdminEventBreakdownDto> = emptyList(),
    val ai: AdminAiUsageDto? = null,
    val aiLog: List<AdminAiLogDto> = emptyList(),
    val aiChat: List<AdminAiChatDto> = emptyList(),
    val publicPlaylists: List<AdminPublicPlaylistDto> = emptyList(),
    val stolenPlaylists: List<AdminStolenDto> = emptyList(),
    val friends: List<AdminFriendDto> = emptyList(),
    val pendingFriendRequests: Count = 0,
    val conversations: List<AdminConversationDto> = emptyList(),
    val reports: AdminReportsDto? = null,
)

@Serializable
data class AdminFriendDto(val id: String = "", val username: String = "", val since: Whole = 0L)

@Serializable
data class AdminChatLineDto(val mine: Boolean = false, val kind: String = "text", val text: String = "", val createdAt: Whole = 0L)

@Serializable
data class AdminConversationDto(val with: AdminFriendDto = AdminFriendDto(), val messages: List<AdminChatLineDto> = emptyList())

@Serializable
data class AdminReportDto(val id: String = "", val reporter: String = "", val target: String = "", val reason: String = "", val status: String = "", val createdAt: Whole = 0L)

@Serializable
data class AdminReportsDto(val against: List<AdminReportDto> = emptyList(), val filed: List<AdminReportDto> = emptyList())

@Serializable
data class AdminAiDayDto(val day: String = "", val count: Count = 0)

@Serializable
data class AdminAiUsageDto(
    val today: Count = 0,
    val total: Count = 0,
    val dailyLimit: Count = 150,
    val unlimited: Boolean = false,
    val byDay: List<AdminAiDayDto> = emptyList(),
)

@Serializable
data class AdminAiLogDto(
    val task: String = "",
    val summary: String = "",
    val cached: Boolean = false,
    val ok: Boolean = true,
    val error: String? = null,
    val at: Whole = 0L,
)

@Serializable
data class AdminChatSongDto(val title: String = "", val artist: String = "")

@Serializable
data class AdminChatPlaylistDto(val name: String = "", val songCount: Count = 0)

@Serializable
data class AdminAiChatDto(
    val role: String = "",
    val text: String = "",
    val songs: List<AdminChatSongDto> = emptyList(),
    val playlist: AdminChatPlaylistDto? = null,
    val createdAt: Whole = 0L,
)

@Serializable
data class AdminPublicPlaylistDto(
    val publicId: String = "",
    val playlistId: String = "",
    val name: String = "",
    val trackCount: Count = 0,
    val steals: Count = 0,
)

@Serializable
data class AdminStolenDto(val publicId: String = "", val name: String = "", val at: Whole = 0L)

/** A public playlist (search results carry no songs). */
@Serializable
data class PublicPlaylistDto(
    val publicId: String = "",
    val playlistId: String = "",
    val name: String = "",
    val description: String? = null,
    val ownerName: String = "",
    val artworkUrl: String? = null,
    val previewArt: List<String> = emptyList(),
    val trackCount: Count = 0,
    val steals: Count = 0,
    val updatedAt: Whole = 0L,
    val tracks: List<CloudTrackDto> = emptyList(),
    val isMine: Boolean = false,
    val counted: Boolean = false,
    /** Playlist battles won. */
    val trophies: Count = 0,
    /** Public playlists built from this one, and the one this was built from (with credit). */
    val remixes: Count = 0,
    val remixOf: PublicRemixOfDto? = null,
    val remixList: List<PublicPlaylistDto> = emptyList(),
)

@Serializable
data class PublicRemixOfDto(val publicId: String = "", val name: String = "", val ownerName: String = "")

@Serializable
data class PublicPlaylistListDto(val playlists: List<PublicPlaylistDto> = emptyList())
