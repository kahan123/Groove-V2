package com.groove.music.hooks

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Finding a song's hook: the part people come back to. Pure functions, unit-tested.
 *   1. YouTube's "most replayed" heatmap, where a bump stands out from the song's overall fade.
 *   2. The chorus: the lyric line that repeats most, at its return.
 *   3. A sensible guess a third of the way in.
 * The same rules as the Windows app (desktop/electron/hooks.ts).
 */
object HookFinder {
    data class Hook(val startMs: Long, val endMs: Long, val source: String)
    data class Marker(val startMs: Long, val durationMs: Long, val intensity: Double)
    data class Line(val timeMs: Long, val text: String)

    const val HOOK_MS = 25_000L

    private fun clamp(startMs: Long, durationMs: Long, source: String): Hook {
        val len = min(HOOK_MS, max(10_000L, durationMs - 2_000))
        val start = max(0L, min(startMs, max(0L, durationMs - len)))
        return Hook(start, start + len, source)
    }

    fun fromHeatmap(markers: List<Marker>, durationMs: Long): Hook? {
        if (markers.isEmpty() || durationMs < 30_000) return null
        val m = markers.sortedBy { it.startMs }
        val smooth = m.indices.map { i -> m.subList(max(0, i - 1), min(m.size, i + 2)).map { it.intensity }.average() }
        val from = m.indexOfFirst { it.startMs >= max(10_000L, (durationMs * 0.12).toLong()) }
        val toRaw = m.indexOfFirst { it.startMs >= durationMs * 0.9 }
        val to = if (toRaw < 0) m.size else toRaw
        if (from < 0 || to - from < 6) return null
        val idx = (from until to).toList()
        val xs = idx.map { m[it].startMs.toDouble() }
        val ys = idx.map { smooth[it] }
        val mx = xs.average()
        val my = ys.average()
        val vx = xs.sumOf { (it - mx).pow(2) }.takeIf { it > 0 } ?: 1.0
        val slope = xs.indices.sumOf { (xs[it] - mx) * (ys[it] - my) } / vx
        var best = -1
        var lift = 0.0
        for (i in idx) {
            val r = smooth[i] - (my + slope * (m[i].startMs - mx))
            if (r > lift) {
                lift = r
                best = i
            }
        }
        if (best < 0 || lift < 0.06) return null
        return clamp(m[best].startMs - 3_000, durationMs, "heatmap")
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]+"), "").replace(Regex("\\s+"), " ").trim()

    fun fromLyrics(lines: List<Line>, durationMs: Long): Hook? {
        if (lines.isEmpty() || durationMs < 30_000) return null
        val times = LinkedHashMap<String, MutableList<Long>>()
        for (l in lines) {
            val k = norm(l.text)
            if (k.length < 6) continue
            times.getOrPut(k) { mutableListOf() }.add(l.timeMs)
        }
        val best = times.values.filter { it.size >= 3 }.maxByOrNull { it.size } ?: return null
        val start = best.firstOrNull { it >= durationMs * 0.15 } ?: best.first()
        return clamp(start - 1_500, durationMs, "chorus")
    }

    fun default(durationMs: Long): Hook {
        val d = if (durationMs > 0) durationMs else 200_000L
        return clamp((d * 0.33).toLong(), d, "default")
    }

    private val MARKER = Regex("\"startMillis\":\"(\\d+)\",\"durationMillis\":\"(\\d+)\",\"intensityScoreNormalized\":([\\d.eE-]+)")

    fun parseHeatmap(text: String): List<Marker> =
        MARKER.findAll(text).map { Marker(it.groupValues[1].toLong(), it.groupValues[2].toLong(), it.groupValues[3].toDouble()) }.toList()

    // ---------------------------------------------------------------- the feed
    /** The main artist of "A, B & C feat. D", lower-case. */
    fun artistKey(artist: String): String =
        artist.split(Regex(",|&|\\bfeat\\.?|\\bft\\.?|\\bx\\b|·", RegexOption.IGNORE_CASE)).first().trim().lowercase().take(80)

    val SIGNAL_WEIGHTS = mapOf("keep" to 4.0, "send" to 3.0, "replay" to 2.0, "full" to 1.0, "watched" to 0.5, "skip" to -2.0, "dislike" to -5.0)

    data class Context(
        val affinity: Map<String, Double>,
        val seen: Set<String>,
        val disliked: Set<String>,
        val inLibrary: Set<String>,
        val recentArtists: List<String>,
    )

    /**
     * Picks the next hooks: artists you like rise, artists you keep skipping drop out, saved songs
     * are rarer, some randomness keeps it fresh, and the same artist never comes back within four
     * hooks (nor more than twice a batch).
     */
    fun <T> rank(cands: List<T>, id: (T) -> String, artist: (T) -> String, ctx: Context, n: Int = 12, rand: () -> Double = { Math.random() }): List<T> {
        val uniq = LinkedHashMap<String, T>()
        for (c in cands) {
            val k = id(c)
            if (k.isNotBlank() && k !in uniq && k !in ctx.seen && k !in ctx.disliked) uniq[k] = c
        }
        data class Scored(val c: T, val a: String, val score: Double)
        val scored = uniq.values.mapNotNull { c ->
            val a = artistKey(artist(c))
            val aff = ctx.affinity[a] ?: 0.0
            if (aff <= -4) null
            else Scored(c, a, 1 + aff.coerceIn(-3.0, 6.0) * 0.45 - (if (id(c) in ctx.inLibrary) 1.2 else 0.0) + rand() * 1.3)
        }.sortedByDescending { it.score }
        val out = mutableListOf<T>()
        val recent = ctx.recentArtists.map(::artistKey).toMutableList()
        val perArtist = HashMap<String, Int>()
        for (gap in listOf(4, 2, 0)) {
            for (s in scored) {
                if (out.size >= n) break
                if (out.contains(s.c)) continue
                if (gap > 0 && recent.takeLast(gap).contains(s.a)) continue
                if (gap > 0 && (perArtist[s.a] ?: 0) >= 2) continue
                out.add(s.c)
                recent.add(s.a)
                perArtist[s.a] = (perArtist[s.a] ?: 0) + 1
            }
        }
        return out
    }
}
