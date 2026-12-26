package com.groove.music.domain.model

import com.groove.music.data.remote.dto.Whole

enum class EqualizerPreset(
    val label: String,
    val bandsDb: List<Float>, // 60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz
    val defaultBassBoost: Int,
) {
    FLAT("Flat", listOf(0f, 0f, 0f, 0f, 0f), 0),
    BASS_BOOST("Deep Bass", listOf(7.5f, 5f, 0.5f, 1.5f, 2f), 680),
    VOCAL_CLARITY("Vocal", listOf(-2f, 0.5f, 4.5f, 5.5f, 3f), 150),
    ELECTRONIC("Electronic", listOf(6f, 3.5f, -1f, 4f, 6.5f), 520),
    ROCK("Rock", listOf(5f, 2.5f, -1.5f, 3.5f, 5.5f), 400),
    LATE_NIGHT("Late Night", listOf(4f, 2f, 1f, 2.5f, -1.5f), 320),
    STUDIO("Hi-Fi", listOf(2.5f, 1f, 0.5f, 3f, 4.5f), 220),
    CUSTOM("Custom", listOf(0f, 0f, 0f, 0f, 0f), 0),
}

enum class ReverbPreset(val label: String, val presetCode: Short) {
    NONE("Off", 0),
    SMALL_ROOM("Room", 1),
    MEDIUM_HALL("Medium", 3),
    LARGE_HALL("Hall", 4),
    PLATE("Plate", 6),
}

enum class StudioThemePack(val label: String, val accentHex: Long?) {
    DYNAMIC_ALBUM("Light", 0xFFF2584CL),
    OBSIDIAN_EMERALD("Dark", 0xFF931910L),
    ANALOG_GOLD("Light", 0xFFF2584CL),
    CYBER_VIOLET("Dark", 0xFF931910L),
    MONOCHROME_INK("Dark", 0xFF931910L),
}

enum class AppIconStyle(val label: String, val accentHex: Long) {
    EMERALD("Porcelain", 0xFF000000L),
    GOLD("Oxblood", 0xFF931910L),
    VIOLET("Graphite", 0xFF292929L),
    MONOCHROME("Paper", 0xFFF5F5F3L),
}

data class TrackMemory(
    val trackId: String,
    val speed: Float = 1.0f,
    val pitch: Float = 1.0f,
    val eqPresetName: String? = null,
    /** When it last changed (0 = now, when saving a local edit). */
    val updatedAt: Long = 0L,
)

data class JamRoomParticipant(
    val userId: String,
    val name: String,
)

data class JamRoomState(
    val roomCode: String,
    val hostName: String,
    val isHost: Boolean,
    val currentIndex: Int = 0,
    val effectivePositionMs: Long = 0L,
    val isPlaying: Boolean = false,
    val queue: List<Track> = emptyList(),
    val participants: List<JamRoomParticipant> = emptyList(),
    val latestPulseEmoji: String? = null,
    val latestPulseFrom: String? = null,
    /** A "finish the line" quiz running in the room. */
    val game: JamGame? = null,
    /** The room's song was at [positionMs] when the server's clock said [stateAt], running at [rate]. */
    val positionMs: Long = 0L,
    val stateAt: Long = 0L,
    val rate: Float = 1f,
    val queueRev: Long = -1L,
    val title: String? = null,
    /** The room exactly as the server describes it, for the screens. */
    val json: String? = null,
)

data class JamQuizQuestion(val title: String, val artist: String, val start: String, val options: List<String>)

data class JamGame(
    val id: String,
    val questions: List<JamQuizQuestion>,
    /** name to points, best first */
    val scores: List<Pair<String, Int>>,
)

data class SonicBlendResult(
    val blendName: String,
    val friendUsername: String,
    val matchPercent: Int,
    val sharedArtists: List<String>,
    val tracks: List<Track>,
    val savedPlaylistId: String,
)

data class AppUpdateInfo(
    val latestVersionCode: Int,
    val latestVersionName: String,
    val websiteUrl: String,
    val directApkUrl: String,
    val releaseNotes: String,
    val mandatory: Boolean = false,
)

object AppUpdateHelper {
    fun isUpdateAvailable(latestVersionCode: Int, installedVersionCode: Int): Boolean =
        latestVersionCode > installedVersionCode
}

data class AudioFxSettings(
    val enabled: Boolean = true,
    val preset: EqualizerPreset = EqualizerPreset.FLAT,
    val bandLevelsDb: List<Float> = EqualizerPreset.FLAT.bandsDb,
    val tenBandLevelsDb: List<Float> = List(10) { 0f },
    val bassBoostStrength: Int = 0, // 0..1000
    val playbackSpeed: Float = 1.0f,
    val playbackPitch: Float = 1.0f,
    val reverbPreset: ReverbPreset = ReverbPreset.NONE,
    val loudnessNormalize: Boolean = false,
    val vocalReduceEnabled: Boolean = false,
    val spatialOrbitEnabled: Boolean = false,
    val spatialOrbitRateHz: Float = 0.16f,
    val stereoWidth: Float = 1.0f,
    val matchedHeadphoneName: String? = null,
)

data class UserProfile(
    val id: String,
    val username: String,
    val avatarIndex: Int,
    val avatarColorArgb: Long,
    val createdAt: Long,
)

data class CloudAccountState(
    val isSignedIn: Boolean = false,
    val isSessionLoaded: Boolean = false,
    val userId: String? = null,
    val email: String? = null,
    val username: String? = null,
    val avatarIndex: Int = 0,
    val avatarColorArgb: Long = 0xFF10B981L,
    val isAdmin: Boolean = false,
    val emailVerified: Boolean = true,
    /** The email is on the admin list but hasn't been confirmed yet. */
    val adminPending: Boolean = false,
    val token: String? = null,
    /** Why this device was signed out, when that wasn't your doing. */
    val signedOutBecause: String? = null,
    val lastSyncAtMs: Long = 0L,
    val isSyncing: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

data class SavedCloudAccount(
    val userId: String,
    val email: String,
    val username: String,
    val avatarIndex: Int = 0,
    val avatarColorArgb: Long = 0xFF10B981L,
    val isAdmin: Boolean = false,
    val lastUsedAtMs: Long = 0L,
)

data class AdminBroadcastMessage(
    val id: String,
    val title: String = "",
    val body: String = "",
    val type: String = "info",
    val active: Boolean = true,
    val dismissible: Boolean = true,
    val targetUserId: String? = null,
    val targetLabel: String? = null,
    val isDirect: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val createdByEmail: String = "",
)

enum class AudioQualityPreference(val label: String, val maxBitrateKbps: Int) {
    HIGHEST_OPUS("Ultra (Opus 160+)", 320),
    BALANCED_M4A("Balanced (M4A 128)", 160),
    DATA_SAVER("Data Saver (64kbps)", 96),
}

data class UserSettings(
    val crossfadeSeconds: Int = 4,
    val qualityPreference: AudioQualityPreference = AudioQualityPreference.HIGHEST_OPUS,
    val autoRadioEnabled: Boolean = true,
    val smartQueueEnabled: Boolean = true,
    val sponsorBlockEnabled: Boolean = true,
    /** Play a song's album audio instead of its music video when YouTube Music has it. */
    val preferAlbumAudio: Boolean = true,
    /** Groove AI features (meanings, describe-it playlists, diary…). */
    val aiEnabled: Boolean = true,
    /** The AI DJ speaks between songs. */
    val aiDjEnabled: Boolean = false,
    val skipSilenceEnabled: Boolean = false,
    val autoCacheLikedWifi: Boolean = false,
    val autoCacheRepeatWifi: Boolean = false,
    val liveVisualizerEnabled: Boolean = true,
    val gaplessEnabled: Boolean = true,
    val vinylModePreferred: Boolean = false,
    val incognitoModeEnabled: Boolean = false,
    val perTrackMemoryEnabled: Boolean = true,
    val sleepFadeSeconds: Int = 30,
    val themePack: StudioThemePack = StudioThemePack.MONOCHROME_INK,
    val appIconStyle: AppIconStyle = AppIconStyle.EMERALD,
    val deviceEqProfiles: Map<String, EqualizerPreset> = emptyMap(),
    val audioFx: AudioFxSettings = AudioFxSettings(),
    /** Two-letter country for Home and charts; empty means the phone's own. */
    val region: String = "",
    /** Songs flow into each other on the beat. */
    val djMix: Boolean = true,
)

/** An album kept in the library as an album. */
@kotlinx.serialization.Serializable
data class SavedAlbum(val id: String, val title: String, val artist: String = "", val artworkUrl: String? = null, val year: String? = null, val addedAt: Whole = 0L)

/** A folder of playlists. */
@kotlinx.serialization.Serializable
data class LibraryFolder(val id: String, val name: String, val playlistIds: List<String> = emptyList(), val updatedAt: Whole = 0L)

data class ListeningStats(
    val totalPlays: Int = 0,
    val totalListeningMs: Long = 0L,
    val likedCount: Int = 0,
    val playlistCount: Int = 0,
    val localTrackCount: Int = 0,
    val downloadedCount: Int = 0,
)

data class PlayHistoryRecord(
    val track: Track,
    val playedAt: Long,
    val durationPlayedMs: Long,
)

data class SearchHistoryRecord(
    val query: String,
    val searchedAt: Long,
)

data class PendingCloudEventRecord(
    val eventId: String,
    val kind: String,
    val payloadJson: String,
    val createdAt: Long,
)

enum class LibraryFilter(val label: String) {
    PLAYLISTS("Playlists"),
    LOCAL_FILES("Local Files"),
    LIKED_SONGS("Liked Songs"),
    DOWNLOADS("Downloads"),
    ON_REPEAT("On Repeat"),
    ARTISTS("Artists"),
}

enum class LibrarySortOrder(val label: String) {
    RECENT("Recently Added"),
    TITLE("Title A-Z"),
    ARTIST("Artist A-Z"),
    DURATION("Duration"),
}

data class ResolvedStream(
    val trackId: String,
    val url: String,
    val quality: AudioQualityInfo,
    val resolvedAtMs: Long,
    val expiresAtMs: Long,
) {
    fun isExpired(nowMs: Long): Boolean = nowMs >= expiresAtMs
}
