package com.groove.music.domain.usecase

import com.groove.music.domain.model.AudioFxSettings
import com.groove.music.domain.model.AudioQualityInfo
import com.groove.music.domain.model.AudioSourceType
import com.groove.music.domain.model.EqualizerPreset
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainUseCasesTest {

    @Test
    fun `DurationParser parses mm_ss and hh_mm_ss and formats consistently`() {
        assertEquals(225_000L, DurationParser.parseToMs("3:45"))
        assertEquals(3_723_000L, DurationParser.parseToMs("1:02:03"))
        assertEquals(0L, DurationParser.parseToMs("invalid"))
        assertEquals("3:45", DurationParser.formatMs(225_000L))
        assertEquals("1:02:03", DurationParser.formatMs(3_723_000L))
    }

    @Test
    fun `AudioQualityFormatter detects lossless FLAC and lossy formats`() {
        val flac = AudioQualityFormatter.fromLocalMimeAndBitrate("audio/flac", 980_000, "track.flac")
        assertEquals("FLAC", flac.codec)
        assertEquals(980, flac.bitrateKbps)
        assertTrue(flac.isLossless)
        assertEquals("FLAC 980kbps Local", flac.badgeText)

        val mp3 = AudioQualityFormatter.fromLocalMimeAndBitrate("audio/mpeg", 320_000, "song.mp3")
        assertEquals("MP3", mp3.codec)
        assertFalse(mp3.isLossless)
        assertEquals("MP3 320kbps Local", mp3.badgeText)
    }

    @Test
    fun `Track playbackUri and cacheKey distinguish stream vs local`() {
        val streamTrack = Track(
            id = "4NRXx6U8ABQ",
            title = "Blinding Lights",
            artist = "The Weeknd",
            durationMs = 200_000L,
            sourceType = AudioSourceType.STREAM,
            streamQuality = AudioQualityInfo("OPUS", 160),
        )
        assertEquals("groove://track/4NRXx6U8ABQ", streamTrack.playbackUri)
        assertEquals("track_4NRXx6U8ABQ", streamTrack.cacheKey)

        val localTrack = Track(
            id = "local_42",
            title = "Demo",
            artist = "Artist",
            durationMs = 180_000L,
            sourceType = AudioSourceType.LOCAL,
            localUri = "content://media/external/audio/media/42",
        )
        assertEquals("content://media/external/audio/media/42", localTrack.playbackUri)
    }

    @Test
    fun `HomeFeedRanker prioritizes recent artists and deduplicates tracks`() {
        val t1 = Track("1", "A", "Daft Punk, Pharrell", durationMs = 1000)
        val t2 = Track("2", "B", "The Weeknd", durationMs = 1000)
        val t3 = Track("3", "C", "The Weeknd", durationMs = 1000)
        val seeds = HomeFeedRanker.buildRecommendationSeeds(
            recentHistory = listOf(t2, t3, t1),
            likedTracks = listOf(t1),
            limit = 2,
        )
        assertEquals(listOf("The Weeknd", "Daft Punk"), seeds)
        assertEquals(2, HomeFeedRanker.deduplicateTracks(listOf(t1, t2, t1)).size)
    }

    @Test
    fun `EqualizerPreset bands and AudioFxSettings defaults stay within safe bounds`() {
        EqualizerPreset.entries.forEach { preset ->
            assertEquals(5, preset.bandsDb.size)
            assertTrue(preset.bandsDb.all { it in -12f..12f })
            assertTrue(preset.defaultBassBoost in 0..1000)
        }
        val defaults = AudioFxSettings()
        assertEquals(1.0f, defaults.playbackSpeed)
        assertEquals(1.0f, defaults.playbackPitch)
        assertEquals(5, defaults.bandLevelsDb.size)
    }

    @Test
    fun `Playlist totalDurationMs and DurationParser formatPlaylistDuration handle minutes and hours`() {
        assertEquals("", DurationParser.formatPlaylistDuration(0L))
        assertEquals("45 sec", DurationParser.formatPlaylistDuration(45_000L))
        assertEquals("42 min", DurationParser.formatPlaylistDuration(42L * 60_000L))
        assertEquals("1 hr", DurationParser.formatPlaylistDuration(3_600_000L))
        assertEquals("1 hr 24 min", DurationParser.formatPlaylistDuration(5_040_000L))
        assertEquals("1h 24m", DurationParser.formatPlaylistDuration(5_040_000L, compact = true))

        val pl = Playlist(
            id = "pl_1",
            name = "Late Night",
            trackCount = 2,
            tracks = listOf(
                Track("t1", "A", "Artist", durationMs = 210_000L),
                Track("t2", "B", "Artist", durationMs = 3_630_000L),
            ),
        )
        assertEquals(3_840_000L, pl.totalDurationMs)
        assertEquals("2 tracks • 1 hr 4 min", DurationParser.formatCollectionSummary(pl.trackCount, pl.totalDurationMs))
        assertEquals("5 tracks", DurationParser.formatCollectionSummary(5, 0L))
    }
}
