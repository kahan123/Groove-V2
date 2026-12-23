package com.groove.music.ui.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A cover recipe must draw the same on Android as on Windows (values from desktop/src/ui/cover.tsx). */
class PorcelainCoverTest {
    @Test
    fun `random sequence matches the Windows app`() {
        val r = CoverRng(4429)
        val got = List(3) { r.next() }
        listOf(0.125852f, 0.205936f, 0.664666f).forEachIndexed { i, want -> assertEquals(want, got[i], 0.000001f) }
    }

    @Test
    fun `cover picked from a name matches the Windows app`() {
        assertEquals("groove-cover:waves:ink:3988", coverFor("Rainy Evening Melodies"))
        assertEquals("groove-cover:hills:gold:8112", coverFor("Soulful Punjabi Beats"))
    }

    @Test
    fun `only recipes are drawn as covers`() {
        assertTrue(isGrooveCover("groove-cover:moon:ink:4429"))
        assertFalse(isGrooveCover("https://lh3.googleusercontent.com/x"))
        assertFalse(isGrooveCover(null))
    }
}
