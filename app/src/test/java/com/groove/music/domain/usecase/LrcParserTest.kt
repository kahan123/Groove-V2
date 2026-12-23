package com.groove.music.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {

    @Test
    fun `parses timestamps, multi-tag lines, and sorts chronologically`() {
        val raw = """
            [00:45.20][00:12.50] Chorus line
            [00:05.5] First verse
            [00:22.123] Bridge
            [01:02] Outro line
            [ar:Artist Name]
        """.trimIndent()

        val parsed = LrcParser.parse(raw)
        assertEquals(5, parsed.size)
        assertEquals(5_500L, parsed[0].timestampMs)
        assertEquals("First verse", parsed[0].text)
        assertEquals(12_500L, parsed[1].timestampMs)
        assertEquals("Chorus line", parsed[1].text)
        assertEquals(22_123L, parsed[2].timestampMs)
        assertEquals("Bridge", parsed[2].text)
        assertEquals(45_200L, parsed[3].timestampMs)
        assertEquals(62_000L, parsed[4].timestampMs)
        assertEquals("Outro line", parsed[4].text)
    }

    @Test
    fun `findActiveLineIndex handles boundaries accurately`() {
        val lines = LrcParser.parse(
            """
            [00:10.00] Line 0
            [00:20.00] Line 1
            [00:30.00] Line 2
            """.trimIndent()
        )
        assertEquals(-1, LrcParser.findActiveLineIndex(lines, 9_999L))
        assertEquals(0, LrcParser.findActiveLineIndex(lines, 10_000L))
        assertEquals(0, LrcParser.findActiveLineIndex(lines, 19_999L))
        assertEquals(1, LrcParser.findActiveLineIndex(lines, 20_000L))
        assertEquals(2, LrcParser.findActiveLineIndex(lines, 99_000L))
        assertTrue(LrcParser.findActiveLineIndex(emptyList(), 5_000L) == -1)
    }
}
