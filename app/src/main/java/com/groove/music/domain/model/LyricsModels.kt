package com.groove.music.domain.model

data class SyncedLyricLine(
    val timestampMs: Long,
    val text: String,
)

data class LyricsData(
    val trackId: String,
    val syncedLines: List<SyncedLyricLine> = emptyList(),
    val plainText: String? = null,
    val isInstrumental: Boolean = false,
    val source: String = "LRCLIB",
    /** Length of the recording the lyrics were timed to, for spotting video intros. */
    val sourceDurationMs: Long? = null,
) {
    val hasSyncedLyrics: Boolean
        get() = syncedLines.isNotEmpty()
}

/** Where the current lyrics timing comes from. */
enum class LyricsTimingSource { YOU, COMMUNITY, AUTO }

data class LyricsTiming(val offsetMs: Long = 0L, val source: LyricsTimingSource? = null) {
    companion object {
        /**
         * Lyrics are timed to the album recording. Your own fix wins, then what other listeners
         * agreed on, then a shift past a music video's non-music opening (from SponsorBlock).
         * A plain "intro" segment only counts when the audio is longer than the lyrics' recording.
         */
        fun resolve(
            hasSyncedLyrics: Boolean,
            mine: Long?,
            community: Long?,
            isAlbumAudio: Boolean,
            audioDurationMs: Long,
            lyricsDurationMs: Long?,
            leading: LeadingSegment?,
        ): LyricsTiming {
            if (!hasSyncedLyrics) return LyricsTiming()
            if (mine != null) return LyricsTiming(mine, LyricsTimingSource.YOU)
            if (community != null) return LyricsTiming(community, LyricsTimingSource.COMMUNITY)
            if (isAlbumAudio || leading == null) return LyricsTiming()
            val extra = if (lyricsDurationMs != null && lyricsDurationMs > 0 && audioDurationMs > 0) audioDurationMs - lyricsDurationMs else null
            val ok = if (leading.nonMusic) extra == null || extra > 2_500 else extra != null && extra >= leading.endMs - 2_500
            return if (ok) LyricsTiming(leading.endMs, LyricsTimingSource.AUTO) else LyricsTiming()
        }
    }
}
