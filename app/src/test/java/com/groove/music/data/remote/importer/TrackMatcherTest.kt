package com.groove.music.data.remote.importer

import com.groove.music.data.remote.accounts.YouTubeAccountManager
import com.groove.music.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackMatcherTest {

    private fun track(id: String, title: String, artist: String, durationMs: Long = 0L) =
        Track(id = id, title = title, artist = artist, durationMs = durationMs)

    @Test
    fun `prefers the studio recording over live, cover and sped up versions`() {
        val candidates = listOf(
            track("live", "Blinding Lights (Live)", "The Weeknd", 215_000),
            track("cover", "Blinding Lights", "Some Cover Band", 200_000),
            track("fast", "Blinding Lights (Sped Up)", "The Weeknd", 160_000),
            track("real", "Blinding Lights", "The Weeknd", 200_040),
        )
        val best = TrackMatcher.best("Blinding Lights", "The Weeknd", 200_000, candidates)
        assertEquals("real", best?.first?.id)
    }

    @Test
    fun `ignores feat and remaster decorations when comparing titles`() {
        val candidates = listOf(track("a", "Get Lucky", "Daft Punk, Pharrell Williams", 248_000))
        val best = TrackMatcher.best("Get Lucky (feat. Pharrell Williams) - Radio Edit", "Daft Punk", 248_000, candidates)
        assertEquals("a", best?.first?.id)
        assertEquals("get lucky", TrackMatcher.coreTitle("Get Lucky - 2013 Remaster"))
    }

    @Test
    fun `rejects a different song that only shares a word`() {
        val candidates = listOf(track("x", "Home Again", "Michael Kiwanuka", 300_000))
        assertNull(TrackMatcher.best("Home", "Edward Sharpe", 245_000, candidates))
    }

    @Test
    fun `asks for a variant only when the source is that variant`() {
        val candidates = listOf(
            track("orig", "Clocks", "Coldplay", 307_000),
            track("live", "Clocks (Live)", "Coldplay", 310_000),
        )
        assertEquals("live", TrackMatcher.best("Clocks (Live)", "Coldplay", 310_000, candidates)?.first?.id)
    }

    @Test
    fun `cleans YouTube titles into song and artist`() {
        assertEquals(
            "Shape of You" to "Ed Sheeran",
            YouTubeAccountManager.cleanTitleAndArtist("Ed Sheeran - Shape of You (Official Music Video)", "Ed Sheeran"),
        )
        assertEquals(
            "Levitating" to "Dua Lipa",
            YouTubeAccountManager.cleanTitleAndArtist("Levitating", "Dua Lipa - Topic"),
        )
        assertEquals(3_723_000L, YouTubeAccountManager.parseIsoDuration("PT1H2M3S"))
        assertEquals(245_000L, YouTubeAccountManager.parseIsoDuration("PT4M5S"))
        assertTrue(YouTubeAccountManager.parseIsoDuration("P0D") == 0L)
    }
}
