package com.groove.music.hooks

import com.groove.music.domain.model.AlbumAudioMatcher
import com.groove.music.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HookFinderTest {
    @Test
    fun heatmapFindsTheBumpNotTheIntro() {
        val markers = (0 until 100).map { i -> HookFinder.Marker(i * 2000L, 2000, if (i < 3) 1.0 else 0.7 - i * 0.004 + if (i in 50 until 56) 0.25 else 0.0) }
        val h = HookFinder.fromHeatmap(markers, 200_000)!!
        assertEquals("heatmap", h.source)
        assertTrue(h.startMs in 96_000..102_000)
        assertEquals(25_000, h.endMs - h.startMs)
        val flat = markers.mapIndexed { i, m -> m.copy(intensity = if (i < 3) 1.0 else 0.7 - i * 0.004) }
        assertNull(HookFinder.fromHeatmap(flat, 200_000))
    }

    @Test
    fun chorusIsTheMostRepeatedLine() {
        val lines = listOf(
            HookFinder.Line(10_000, "Verse one goes here"),
            HookFinder.Line(30_000, "Kesariya tera ishq hai piya"),
            HookFinder.Line(60_000, "Verse two goes here"),
            HookFinder.Line(80_000, "Kesariya tera ishq hai piya!"),
            HookFinder.Line(150_000, "kesariya tera ishq hai piya"),
        )
        val h = HookFinder.fromLyrics(lines, 240_000)!!
        assertEquals("chorus", h.source)
        assertEquals(78_500, h.startMs)
        assertNull(HookFinder.fromLyrics(lines.take(3), 240_000))
    }

    @Test
    fun defaultAndParsing() {
        assertEquals(HookFinder.Hook(59_400, 84_400, "default"), HookFinder.default(180_000))
        val m = HookFinder.parseHeatmap("{\"startMillis\":\"0\",\"durationMillis\":\"2000\",\"intensityScoreNormalized\":1},{\"startMillis\":\"2000\",\"durationMillis\":\"2000\",\"intensityScoreNormalized\":0.25}")
        assertEquals(2, m.size)
        assertEquals(0.25, m[1].intensity, 0.0001)
    }

    @Test
    fun feedSpacesArtistsAndDropsSkippedOnes() {
        assertEquals("pritam", HookFinder.artistKey("Pritam, Arijit Singh"))
        data class C(val id: String, val artist: String)
        val cands = listOf(C("a1", "A"), C("a2", "A"), C("a3", "A"), C("b1", "B"), C("c1", "C"), C("d1", "D"), C("e1", "E"), C("x1", "Skipped"), C("s1", "Seen"))
        val ctx = HookFinder.Context(mapOf("a" to 6.0, "skipped" to -5.0), setOf("s1"), emptySet(), emptySet(), emptyList())
        val out = HookFinder.rank(cands, { it.id }, { it.artist }, ctx, 8) { 0.5 }
        assertEquals("a1", out.first().id)
        assertFalse(out.any { it.id == "x1" || it.id == "s1" })
        assertEquals(1, out.take(5).count { it.id.startsWith("a") })
        assertEquals(7, out.size)
    }

    @Test
    fun findsTheMusicVideoStrictly() {
        val song = Track(id = "song1", title = "Kesariya", artist = "Pritam, Arijit Singh", durationMs = 268_000, addedAt = 5)
        val vids = listOf(
            Track(id = "v0", title = "Kesariya (Lofi Remix)", artist = "DJ Someone", durationMs = 200_000),
            Track(id = "v1", title = "Kesariya - Brahmāstra | Ranbir Kapoor | Pritam | Arijit Singh", artist = "Sony Music India", durationMs = 170_000),
            Track(id = "v2", title = "Kesariya - Brahmāstra | Official Video | Arijit Singh", artist = "Sony Music India", durationMs = 285_000),
        )
        val v = AlbumAudioMatcher.pickMusicVideo(song, vids)!!
        assertEquals("v2", v.id)
        assertEquals("song1", v.musicVideoOf)
        assertNull(AlbumAudioMatcher.pickMusicVideo(song, listOf(Track(id = "x", title = "Tum Hi Ho", artist = "Arijit Singh", durationMs = 260_000))))
    }
}
