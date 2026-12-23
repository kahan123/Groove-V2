package com.groove.music.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicePlayResolverTest {
    @Test
    fun `spoken requests lose the app name and play words`() {
        assertEquals("Kesariya", VoicePlayResolver.cleanQuery("Kesariya on Groove"))
        assertEquals("shape of you", VoicePlayResolver.cleanQuery("Play shape of you in Groove Music"))
        assertEquals("believer", VoicePlayResolver.cleanQuery("listen to believer"))
        assertEquals("groove is in the heart", VoicePlayResolver.cleanQuery("groove is in the heart"))
        assertEquals("", VoicePlayResolver.cleanQuery("  "))
    }

    @Test
    fun `library requests are recognised`() {
        listOf("my liked songs", "liked songs", "my favourites", "favorite music", "downloads", "my downloads", "offline songs")
            .forEach { assertTrue(it, VoicePlayResolver.isLibraryRequest(it)) }
        listOf("liked by you", "savage love", "download", "kesariya")
            .forEach { assertFalse(it, VoicePlayResolver.isLibraryRequest(it)) }
    }
}
