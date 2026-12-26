package com.groove.music.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** What Groove writes down when a song doesn't load: the reason, and never an address. */
class WhyNotTest {
    @Test
    fun `says what happened`() {
        assertEquals("io bad http status: Response code: 403", whyNot("ERROR_CODE_IO_BAD_HTTP_STATUS", "Response code: 403"))
        assertEquals("io unspecified: No address for this song. The page needs to be reloaded.", whyNot("ERROR_CODE_IO_UNSPECIFIED", "No address for this song. The page needs to be reloaded."))
        assertEquals("decoding failed", whyNot("ERROR_CODE_DECODING_FAILED", null))
    }

    @Test
    fun `never says where you are`() {
        val said = whyNot(
            "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED",
            "failed to connect to rr3---sn-gwpa-qxay.googlevideo.com/172.217.24.206 (port 443) from /2401:4900:1c5b:9d2a:0:51:7ab3:1c01 (port 40122): https://rr3---sn-gwpa-qxay.googlevideo.com/videoplayback?ip=49.36.1.2",
        )
        for (part in listOf("49.36", "172.217", "2401", "gwpa", "googlevideo", "videoplayback")) assertFalse(said, part in said)
    }
}
