package com.groove.music.player

import kotlin.random.Random

/**
 * The rules for a queue's order, free of the player so they can be tested (the desktop app has the same
 * ones in queueOrder.ts). Shuffle really shuffles what's coming: Up next shows the true order, nothing
 * repeats until everything has played, and Previous goes back to what you actually heard.
 */
object QueueOrder {
    data class Order<T>(val queue: List<T>, val index: Int)

    /** Keeps what was already heard and the current song in place, and shuffles everything else after them. */
    fun <T> shuffled(queue: List<T>, index: Int, heard: Set<String>, random: Random = Random.Default, id: (T) -> String): Order<T> {
        if (index !in queue.indices) return Order(queue, index)
        val before = queue.filterIndexed { i, t -> i < index && id(t) in heard }
        val rest = queue.filterIndexed { i, t -> i != index && !(i < index && id(t) in heard) }.shuffled(random)
        return Order(before + queue[index] + rest, before.size)
    }

    /**
     * Back to the list's own order, without losing what you did meanwhile: songs you removed stay out,
     * and songs you added come right after the current one.
     */
    fun <T> unshuffled(queue: List<T>, index: Int, original: List<T>, id: (T) -> String): Order<T> {
        if (index !in queue.indices) return Order(queue, index)
        val places = HashMap<String, ArrayDeque<Int>>()
        // The current copy goes first, so a song that's in there twice stays on the one that's playing.
        places.getOrPut(id(queue[index])) { ArrayDeque() }.add(index)
        queue.forEachIndexed { i, t -> if (i != index) places.getOrPut(id(t)) { ArrayDeque() }.add(i) }
        val out = original.mapNotNull { places[id(it)]?.removeFirstOrNull() }
        val used = out.toHashSet()
        val extra = queue.indices.filter { it !in used && it != index }
        val at = out.indexOf(index)
        val order = if (at < 0) listOf(index) + extra + out else out.subList(0, at + 1) + extra + out.subList(at + 1, out.size)
        return Order(order.map { queue[it] }, at.coerceAtLeast(0))
    }
}
