package com.groove.music.social

import org.junit.Assert.assertEquals
import org.junit.Test

/** Where a tapped notification takes you. */
class GroovePushTest {
    @Test
    fun `taps open the right screen`() {
        assertEquals("chat/u2", GroovePush.routeFor(mapOf("type" to "message", "with" to "u2")))
        assertEquals("chat/u3", GroovePush.routeFor(mapOf("type" to "blend_request", "userId" to "u3")))
        assertEquals("friends?tab=requests", GroovePush.routeFor(mapOf("type" to "friend_request", "userId" to "u4")))
        assertEquals("profile/u5", GroovePush.routeFor(mapOf("type" to "friend_accepted", "userId" to "u5")))
        assertEquals("notifications", GroovePush.routeFor(mapOf("type" to "steal")))
        assertEquals("public/p1", GroovePush.routeFor(mapOf("type" to "steal", "publicId" to "p1")))
        assertEquals("community?tab=bounties", GroovePush.routeFor(mapOf("type" to "bounty_answer")))
        assertEquals("home", GroovePush.routeFor(mapOf("type" to "admin_notice")))
    }
}
