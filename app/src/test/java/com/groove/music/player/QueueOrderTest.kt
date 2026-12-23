package com.groove.music.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import kotlin.random.Random

class QueueOrderTest {
    private val list = { n: Int -> List(n) { "s$it" } }
    private val same = { s: String -> s }

    @Test
    fun `shuffle plays every song once, starting from this one`() {
        val r = QueueOrder.shuffled(list(40), 12, emptySet(), Random(3), same)
        assertEquals(0, r.index)
        assertEquals("s12", r.queue[0])
        assertEquals(list(40).sorted(), r.queue.sorted())
        assertNotEquals(list(40), r.queue)
    }

    @Test
    fun `songs already heard stay behind you`() {
        val r = QueueOrder.shuffled(list(10), 4, setOf("s2", "s3"), Random(5), same)
        assertEquals(listOf("s2", "s3", "s4"), r.queue.take(3))
        assertEquals(2, r.index)
        assertEquals(10, r.queue.size)
    }

    @Test
    fun `off again, the list is back and what follows is the next song in it`() {
        val s = QueueOrder.shuffled(list(20), 7, emptySet(), Random(9), same)
        val back = QueueOrder.unshuffled(s.queue, 5, list(20), same)
        assertEquals(list(20), back.queue)
        assertEquals(s.queue[5], back.queue[back.index])
    }

    @Test
    fun `removed songs stay out and added ones come next`() {
        val s = QueueOrder.shuffled(list(6), 0, emptySet(), Random(2), same)
        val back = QueueOrder.unshuffled(s.queue.filter { it != "s4" } + "new", 0, list(6), same)
        assertEquals(listOf("s0", "new", "s1", "s2", "s3", "s5"), back.queue)
    }

    @Test
    fun `the same song twice keeps both copies and stays on the one playing`() {
        val q = listOf("a", "b", "a", "c")
        val back = QueueOrder.unshuffled(listOf("b", "a", "c", "a"), 3, q, same)
        assertEquals(4, back.queue.size)
        assertEquals("a", back.queue[back.index])
    }

    @Test
    fun `a song added while shuffled carries on into the list`() {
        val back = QueueOrder.unshuffled(listOf("x") + list(3), 0, list(3), same)
        assertEquals(listOf("x", "s0", "s1", "s2"), back.queue)
        assertEquals(0, back.index)
    }
}
