package com.groove.music.data.remote.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForeignPlaylistsTest {
    @Test
    fun csvWithHeaderAndQuotedComma() {
        val songs = ForeignPlaylists.readList("Track name,Artist name,Duration (ms)\n\"Hello, Goodbye\",The Beatles,209000")
        assertEquals(listOf(SpotifyTrackStub("Hello, Goodbye", "The Beatles", 209_000L)), songs)
    }

    @Test
    fun pastedListKeepsNamesWithDashes() {
        val songs = ForeignPlaylists.readList("1. 99 Problems - Jay-Z\nKesariya")
        assertEquals(listOf(SpotifyTrackStub("99 Problems", "Jay-Z", 0L), SpotifyTrackStub("Kesariya", "", 0L)), songs)
    }

    @Test
    fun appleMusicPage() {
        val html = """<meta property="og:title" content="Chill Mix by Sam on Apple Music"><script type="application/json" id="serialized-server-data">[{"items":[{"title":"Yellow","artistName":"Coldplay","duration":266000}]}]</script>"""
        val p = ForeignPlaylists.readAppleMusic(html)!!
        assertEquals("Chill Mix", p.title)
        assertEquals(SpotifyTrackStub("Yellow", "Coldplay", 266_000L), p.tracks.single())
        assertNull(ForeignPlaylists.readAppleMusic("<html></html>"))
    }

    @Test
    fun jioSaavnAnswer() {
        val p = ForeignPlaylists.readJioSaavn("https://www.jiosaavn.com/featured/lofi/xyz") {
            """{"title":"Lofi","list_count":"1","list":[{"title":"Tum Hi Ho","more_info":{"duration":"262","artistMap":{"primary_artists":[{"name":"Arijit Singh"}]}}}]}"""
        }!!
        assertEquals("Lofi", p.title)
        assertEquals(SpotifyTrackStub("Tum Hi Ho", "Arijit Singh", 262_000L), p.tracks.single())
    }

    @Test
    fun linksAreRecognised() {
        assertTrue(ForeignPlaylists.isAppleMusic("https://music.apple.com/in/playlist/chill/pl.abc"))
        assertTrue(ForeignPlaylists.isJioSaavn("https://www.jiosaavn.com/featured/lofi/xyz"))
    }
}
