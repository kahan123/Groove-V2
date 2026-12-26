package com.groove.music.data.remote.dto

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializerOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

/** What closed the app for people in a Jam: with a slowed or sped-up song the server's milliseconds have a fraction. */
class WholeTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `a slowed song in a Jam can be read`() {
        val room = json.decodeFromString(
            JamRoomDto.serializer(),
            """{"roomCode":"TIDE42","isPlaying":true,"currentIndex":1,"positionMs":476759.4,"effectivePositionMs":1700.1599999999999,"stateAt":1798200000000,"rate":0.84,"queueRev":3,"queue":[{"id":"a","title":"A","artist":"B","durationMs":209370.61}]}""",
        )
        assertEquals(476759L, room.positionMs)
        assertEquals(1700L, room.effectivePositionMs)
        assertEquals(1798200000000L, room.stateAt)
        assertEquals(209370L, room.queue.single().durationMs)
        assertEquals(1, room.currentIndex)
    }

    @Test
    fun `the answers that closed the app on 24 December can be read`() {
        for ((sent, read) in listOf("1700.1599999999999" to 1700L, "168072.16" to 168072L, "476759.4" to 476759L)) {
            assertEquals(read, json.decodeFromString(JamRoomDto.serializer(), """{"roomCode":"TIDE42","effectivePositionMs":$sent}""").effectivePositionMs)
        }
    }

    /** Looks through every kind of answer the app reads, so a new one can't bring the old crash back. */
    @OptIn(ExperimentalSerializationApi::class, kotlinx.serialization.InternalSerializationApi::class)
    @Test
    fun `no answer holds a number that refuses a fraction`() {
        val home = File(JamRoomDto::class.java.protectionDomain.codeSource.location.toURI())
        val files = if (home.isDirectory) home.walk().filter { it.isFile }.map { it.relativeTo(home).invariantSeparatorsPath }.toList() else ZipFile(home).use { z -> z.entries().asSequence().map { it.name }.toList() }
        val answers = files.filter { Regex("com/groove/music/(data/remote/dto/\\w+|social/GrooveSocial\\$\\w+|data/remote/ai/GrooveAi\\$\\w+)\\.class").matches(it) }
            .mapNotNull { runCatching { Class.forName(it.removeSuffix(".class").replace('/', '.')).kotlin.serializerOrNull()?.descriptor }.getOrNull() }
        val strict = sortedSetOf<String>()
        val seen = HashSet<String>()
        fun look(d: SerialDescriptor, at: String) {
            if (d.serialName.removeSuffix("?") in setOf("kotlin.Long", "kotlin.Int")) strict += at
            if (d.kind == StructureKind.CLASS && !seen.add(d.serialName)) return
            for (i in 0 until d.elementsCount) look(d.getElementDescriptor(i), if (d.kind == StructureKind.CLASS) "${d.serialName.substringAfterLast('.')}.${d.getElementName(i)}" else at)
        }
        answers.forEach { look(it, it.serialName) }
        assertTrue("only ${seen.size} kinds of answer were looked at", seen.size > 120)
        assertEquals(emptySet<String>(), strict)
    }

    @Test
    fun `ordinary answers still read the same`() {
        val room = json.decodeFromString(JamRoomDto.serializer(), """{"roomCode":"TIDE42","positionMs":12000,"stateAt":5,"queueRev":"7"}""")
        assertEquals(12_000L, room.positionMs)
        assertEquals(7, room.queueRev)
    }
}
