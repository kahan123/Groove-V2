package com.groove.music.water

import com.groove.music.domain.model.*
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class WaterTest {
    private val song = Track(id = "abc", title = "Kesariya \"live\"", artist = "Arijit", artistId = "UC1", album = null, durationMs = 268_000, artworkUrl = "https://x/y.jpg", addedAt = 5, musicVideoOf = "vid")

    @Test fun `a song survives the trip to the page and back`() {
        val back = JSONObject(song.json().toString()).track()
        assertEquals(song.copy(streamQuality = back.streamQuality), back)
        assertNull(back.album)
    }

    @Test fun `covers kept on the phone are served to the page and found again`() {
        val local = song.copy(artworkUrl = "content://media/external/audio/albumart/12")
        val j = local.json()
        assertTrue(j.getString("artworkUrl").startsWith(WATER_HOME + "art?u="))
        assertEquals(local.artworkUrl, j.track().artworkUrl)
    }

    @Test fun `sound settings survive the trip`() {
        val fx = AudioFxSettings(bassBoostStrength = 440, playbackSpeed = 0.84f, playbackPitch = 0.86f, reverbPreset = ReverbPreset.LARGE_HALL, stereoWidth = 1.3f, vocalReduceEnabled = true)
        val back = AudioFxSettings().with(JSONObject(fx.json().toString()))
        assertEquals(440, back.bassBoostStrength)
        assertEquals(0.84f, back.playbackSpeed, 0.001f)
        assertEquals(ReverbPreset.LARGE_HALL, back.reverbPreset)
        assertTrue(back.vocalReduceEnabled)
    }

    @Test fun `every kind of cover on Home says what it is`() {
        val items = listOf(BrowseItem.TrackItem(song), BrowseItem.AlbumItem(Album("a", "MPRE1", "Album", "Artist", year = "2024")), BrowseItem.ArtistItem(Artist("b", "UC2", "Name")), BrowseItem.PlaylistItem(Playlist("p", "List", browseId = "VL1")))
        assertEquals(listOf("track", "album", "artist", "playlist"), items.map { it.json().getString("kind") })
        assertEquals("Artist, 2024", items[1].json().getString("subtitle"))
        assertNotNull(items[0].json().getJSONObject("track"))
    }

    private fun SoundEar.tone(hz: Double, seconds: Double) {
        val n = (44100 * seconds).toInt()
        val b = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until n) {
            val s = (sin(2 * PI * hz * i / 44100) * 20000).toInt().toShort()
            b.putShort(s).putShort(s)
        }
        b.flip()
        feed(b, 44100)
        assertEquals("the sound itself must not be used up", n * 4, b.remaining())
    }
    private fun top(b: FloatArray?) = b!!.copyOf().let { x -> x.indices.maxByOrNull { x[it] }!! }

    @Test fun `the meter hears low sounds low and high sounds high, at the right moment`() {
        SoundMeter.listening = true
        SoundMeter.ears.clear()
        val ear = SoundEar()
        ear.flush()
        ear.tone(60.0, 0.3)
        SoundMeter.read(60_000) // the player starts a minute into the song
        ear.tone(60.0, 0.7)
        ear.tone(6000.0, 0.6)
        Thread.sleep(500)
        val low = top(SoundMeter.read(60_500))
        assertTrue("60 Hz landed in band $low", low < 5)
        ear.tone(6000.0, 0.6)
        Thread.sleep(700)
        val high = top(SoundMeter.read(61_200))
        assertTrue("6 kHz landed in band $high", high in 36..41)
        // The next song follows without a break: its clock starts again, what's heard doesn't.
        Thread.sleep(200)
        assertTrue(top(SoundMeter.read(0)) in 36..41)
        // Another player fades in over the first: the new one is the one to watch.
        val second = SoundEar()
        second.flush()
        second.tone(200.0, 0.5)
        ear.tone(6000.0, 0.2)
        val mid = top(SoundMeter.read(100))
        assertTrue("200 Hz landed in band $mid", mid in 10..14)
        SoundMeter.listening = false
    }
}
