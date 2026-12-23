package com.groove.music

import com.groove.music.ui.design.roomColours
import com.groove.music.ui.design.splitTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StageAndTitleTest {
    @Test
    fun `long titles split into the song and its small print`() {
        assertEquals("DARKHAAST" to "feat. Sunidhi Chauhan & Arijit Singh", splitTitle("DARKHAAST (feat. Sunidhi Chauhan & Arijit Singh)"))
        assertEquals("Dhun" to "Movie: Saiyaara", splitTitle("Dhun (Movie: Saiyaara)"))
        assertEquals("Fitoor" to "Shamshera", splitTitle("Fitoor | Shamshera | Song"))
        assertEquals("Tera Mera Rishta" to "New Version", splitTitle("Tera Mera Rishta - New Version"))
    }

    @Test
    fun `titles that only look like small print are left whole`() {
        assertEquals("Tum Hi Ho" to "", splitTitle("Tum Hi Ho"))
        assertEquals("99 Luftballons (Red)" to "", splitTitle("99 Luftballons (Red)"))
        assertEquals("(From the Start)", splitTitle("(From the Start)").first)
    }

    private fun lum(px: IntArray) = px.map { 0.3 * ((it shr 16) and 255) + 0.59 * ((it shr 8) and 255) + 0.11 * (it and 255) }.average() / 255

    @Test
    fun `a dark cover is lifted until it can light the room, a bright one is left alone`() {
        val dark = IntArray(64 * 64) { 0xFF140A20.toInt() }
        val bright = IntArray(64 * 64) { 0xFFB0A090.toInt() }
        assertTrue(lum(roomColours(dark, 64)) > lum(dark) * 2)
        assertEquals(lum(bright), lum(roomColours(bright, 64)), 0.03)
    }

    @Test
    fun `room colours keep every pixel solid`() {
        assertTrue(roomColours(IntArray(64 * 64) { it * 97 or (0xFF shl 24) }, 64).all { (it ushr 24) == 255 })
    }
}
