package com.groove.music.domain.model

enum class RepeatMode {
    OFF,
    ALL,
    ONE,
}

data class AmbientPalette(
    val dominantArgb: Long,
    val vibrantArgb: Long,
    val mutedArgb: Long,
    val darkVibrantArgb: Long,
) {
    companion object {
        val Default = AmbientPalette(
            dominantArgb = 0xFF172B22,
            vibrantArgb = 0xFF10B981,
            mutedArgb = 0xFF141B26,
            darkVibrantArgb = 0xFF0C1514,
        )
    }
}

data class PlayerState(
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val userAddedTrackIds: Set<String> = emptySet(),
    val smartQueueActive: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val crossfadeSeconds: Int = 4,
    val activeQualityBadge: String = "",
    val activeOutputDeviceName: String = "Phone Speaker",
    val activeOutputDeviceKey: String = "speaker",
    val sleepTimerRemainingMs: Long? = null,
    val fftBands: List<Float> = emptyList(),
    val skippedSponsorNotice: String? = null,
    val incognitoMode: Boolean = false,
    val activeHeadphoneCurveName: String? = null,
    val hasTrackMemoryLoaded: Boolean = false,
    val jamRoom: JamRoomState? = null,
    /** Two songs being mixed on the beat right now, e.g. "118 into 120 BPM, in key". */
    val mixNote: String? = null,
    val ambientPalette: AmbientPalette = AmbientPalette.Default,
    val audioFx: AudioFxSettings = AudioFxSettings(),
    val errorMessage: String? = null,
    /** A non-music opening at the very start of this video (from SponsorBlock), for lyrics timing. */
    val leadingSegment: LeadingSegment? = null,
) {
    val currentTrack: Track?
        get() = queue.getOrNull(currentIndex)
}

/** Where a video's non-music opening ends; [nonMusic] is SponsorBlock's "music_offtopic" (vs plain "intro"). */
data class LeadingSegment(val endMs: Long, val nonMusic: Boolean)
