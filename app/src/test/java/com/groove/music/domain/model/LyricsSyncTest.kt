package com.groove.music.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Album-version matching and lyrics timing (same cases as the Windows app's tests). */
class LyricsSyncTest {
    private fun track(id: String, title: String, artist: String, secs: Long, art: String? = null) =
        Track(id = id, title = title, artist = artist, durationMs = secs * 1000, artworkUrl = art, addedAt = 1)

    @Test
    fun `titles lose video noise brackets and featured artists`() {
        assertEquals("ed sheeran shape of you", AlbumAudioMatcher.normalizeTitle("Ed Sheeran - Shape of You (Official Music Video)"))
        assertEquals("kesariya", AlbumAudioMatcher.normalizeTitle("Kesariya (From \"Brahmastra\")"))
        assertEquals("believer", AlbumAudioMatcher.normalizeTitle("Believer [Official Video] ft. Someone"))
        assertEquals(setOf("ed sheeran shape of you", "ed sheeran", "shape of you"), AlbumAudioMatcher.titleParts("Ed Sheeran - Shape of You (Official Music Video)"))
    }

    @Test
    fun `artwork tells album audio from videos`() {
        assertEquals(true, AlbumAudioMatcher.looksLikeVideoArtwork("https://i.ytimg.com/vi/abc/hqdefault.jpg"))
        assertEquals(false, AlbumAudioMatcher.looksLikeVideoArtwork("https://lh3.googleusercontent.com/xyz=w544-h544"))
        assertNull(AlbumAudioMatcher.looksLikeVideoArtwork(null))
    }

    @Test
    fun `picks the album version of an official video`() {
        val video = track("JGwWNGJdvx8", "Ed Sheeran - Shape of You (Official Music Video)", "Ed Sheeran", 264)
        val pick = AlbumAudioMatcher.pickAlbumVersion(video, listOf(track("cover", "Shape of You", "Some Cover Band", 230), track("atv", "Shape of You", "Ed Sheeran", 234)))
        assertEquals("atv", pick?.id)
        assertEquals("JGwWNGJdvx8", pick?.albumAudioOf)
    }

    @Test
    fun `bollywood videos and shorter edits still match`() {
        val video = track("v", "Kesariya - Brahmastra | Ranbir Kapoor | Alia Bhatt | Pritam | Arijit Singh", "T-Series", 251)
        assertEquals("atv", AlbumAudioMatcher.pickAlbumVersion(video, listOf(track("atv", "Kesariya (From \"Brahmastra\")", "Pritam, Arijit Singh", 268)))?.id)
        val edit = track("e", "Apna Bana Le - Bhediya | Varun Dhawan | Sachin-Jigar, Arijit Singh", "Romance Rewind", 205)
        assertEquals("a2", AlbumAudioMatcher.pickAlbumVersion(edit, listOf(track("a2", "Apna Bana Le (From \"Bhediya\")", "Sachin-Jigar, Arijit Singh", 261)))?.id)
    }

    @Test
    fun `refuses look-alikes`() {
        val video = track("v", "Arijit Singh - Tum Hi Ho (Official Video)", "Arijit Singh", 262)
        listOf(
            track("a", "Tum Hi Ho Bandhu", "Arijit Singh", 262), // a different song
            track("b", "Tum Hi Ho", "Arijit Singh", 600), // far longer
            track("c", "Tum Hi Ho", "Arijit Singh", 60), // a teaser
            track("d", "Tum Hi Ho", "Unrelated Artist", 262), // someone else
            track("e", "Tum Hi Ho (Lofi Mix)", "Arijit Singh", 262), // another recording
        ).forEach { assertNull(it.title, AlbumAudioMatcher.pickAlbumVersion(video, listOf(it))) }
    }

    @Test
    fun `timing prefers your fix then the community then the video intro`() {
        val intro = LeadingSegment(endMs = 21_800, nonMusic = true)
        fun resolve(mine: Long? = null, community: Long? = null, album: Boolean = false, audio: Long = 281_000, lyrics: Long? = 229_000, leading: LeadingSegment? = intro) =
            LyricsTiming.resolve(true, mine, community, album, audio, lyrics, leading)
        assertEquals(LyricsTiming(1_500, LyricsTimingSource.YOU), resolve(mine = 1_500, community = 4_000))
        assertEquals(LyricsTiming(4_000, LyricsTimingSource.COMMUNITY), resolve(community = 4_000))
        assertEquals(LyricsTiming(21_800, LyricsTimingSource.AUTO), resolve())
        assertEquals(LyricsTiming(), resolve(album = true)) // album audio needs no shift
        assertEquals(LyricsTiming(), resolve(audio = 229_500)) // same length as the lyrics: no intro to skip
        // a plain "intro" segment only counts when the lengths agree
        assertEquals(LyricsTiming(), resolve(leading = LeadingSegment(30_000, nonMusic = false), audio = 240_000, lyrics = 229_000))
        assertEquals(LyricsTiming(8_000, LyricsTimingSource.AUTO), resolve(leading = LeadingSegment(8_000, nonMusic = false), audio = 238_000, lyrics = 229_000))
        assertEquals(LyricsTiming(), LyricsTiming.resolve(false, 1_500, null, false, 0, null, null)) // no synced lyrics
    }
}
