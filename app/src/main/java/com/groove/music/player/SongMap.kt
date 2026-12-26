package com.groove.music.player

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** What a song is, for mixing: its beats, tempo and key, and where the music really starts and stops. */
class SongAnalysis(
    val durationMs: Double,
    val bpm: Double,
    /** 0..1: how sure the beats are. Below about 0.35 songs aren't matched on them. */
    val beatConfidence: Double,
    val beatsMs: FloatArray,
    /** Which beat of four is "one". */
    val downbeat: Int,
    /** 0..11 = C..B major, 12..23 = minor. */
    val key: Int,
    val soundStartMs: Double,
    val soundEndMs: Double,
    /** The last "one" where the song is still in full swing. */
    val bodyEndMs: Double,
)

/** Listens to a song the way the Windows app does (desktop/src/audio/analysis.ts): mono, 22.05 kHz, 20 ms steps. */
object SongEar {
    const val SR = 22050
    private const val HOP = 441
    private const val N = 1024
    private const val KEY_N = 4096
    private const val KEY_STEP = 16_384
    private const val FPS = SR.toDouble() / HOP
    private val MAJOR = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val MINOR = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.6, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

    private class Fft(val n: Int) {
        private val c = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
        private val s = FloatArray(n / 2) { sin(2 * PI * it / n).toFloat() }
        private val rev = IntArray(n).also { r ->
            val bits = 31 - Integer.numberOfLeadingZeros(n)
            for (i in 0 until n) r[i] = Integer.reverse(i) ushr (32 - bits)
        }
        fun run(re: FloatArray, im: FloatArray) {
            for (i in 0 until n) {
                val j = rev[i]
                if (j > i) {
                    val a = re[i]; re[i] = re[j]; re[j] = a
                    val b = im[i]; im[i] = im[j]; im[j] = b
                }
            }
            var size = 2
            while (size <= n) {
                val half = size shr 1
                val step = n / size
                var i = 0
                while (i < n) {
                    var t = 0
                    for (k in 0 until half) {
                        val a = i + k
                        val b = a + half
                        val tr = re[b] * c[t] + im[b] * s[t]
                        val ti = im[b] * c[t] - re[b] * s[t]
                        re[b] = re[a] - tr
                        im[b] = im[a] - ti
                        re[a] += tr
                        im[a] += ti
                        t += step
                    }
                    i += size
                }
                size = size shl 1
            }
        }
    }

    private fun hann(n: Int) = FloatArray(n) { (0.5 - 0.5 * cos(2 * PI * it / n)).toFloat() }

    fun analyze(x: FloatArray): SongAnalysis? = Listener().run {
        for (v in x) hear(v)
        done()
    }

    /** A list of numbers that grows. */
    private class Numbers {
        var a = FloatArray(16_384)
        var n = 0
        fun add(v: Float) {
            if (n == a.size) a = a.copyOf(n * 2)
            a[n++] = v
        }
    }

    /**
     * Hears a song as it goes by, one sample at a time, and keeps only what it needs to know. Holding on to the
     * whole song took up to 70 MB, more than some phones give an app.
     */
    class Listener {
        private val fft = Fft(N)
        private val win = hann(N)
        private val re = FloatArray(N)
        private val im = FloatArray(N)
        private val edges = IntArray(25) { b -> max(b + 1, (40 * (10000.0 / 40).pow(b / 24.0) * N / SR).roundToInt()) }
        private val prev = FloatArray(24)
        private val onset = Numbers()
        private val lowOnset = Numbers()
        private val low = Numbers()
        private val mid = Numbers()
        private val rms = Numbers()
        private val ring = FloatArray(8192)
        private var heard = 0
        private var due = N

        private val keyFft = Fft(KEY_N)
        private val keyWin = hann(KEY_N)
        private val kr = FloatArray(KEY_N)
        private val ki = FloatArray(KEY_N)
        private val firstBin = ceil(65.0 * KEY_N / SR).toInt()
        private val lastBin = (2100.0 * KEY_N / SR).toInt()
        private val note = IntArray(lastBin + 1)
        private val weight = FloatArray(lastBin + 1)
        /** Which notes sounded, every three quarters of a second. */
        private val chords = ArrayList<FloatArray>()

        init {
            for (k in firstBin..lastBin) {
                val exact = 69 + 12 * log2(k.toDouble() * SR / KEY_N / 440)
                val near = exact.roundToInt()
                note[k] = Math.floorMod(near, 12)
                weight[k] = max(0.0, 1 - abs(exact - near) * 2.2).toFloat()
            }
        }

        fun hear(v: Float) {
            ring[heard and 8191] = v
            heard++
            if (heard == due) {
                due += HOP
                frame()
            }
            if (heard % KEY_STEP == 0) chord()
        }

        private fun frame() {
            var e = 0f
            for (i in 0 until N) {
                val s = ring[(heard - N + i) and 8191]
                e += s * s
                re[i] = s * win[i]
                im[i] = 0f
            }
            rms.add(sqrt(e / N))
            fft.run(re, im)
            var l = 0f
            var m = 0f
            var flux = 0f
            var lf = 0f
            for (b in 0 until 24) {
                val from = edges[b]
                val to = max(from + 1, edges[b + 1])
                var p = 0f
                for (k in from until to) p += re[k] * re[k] + im[k] * im[k]
                val mag = sqrt(p / (to - from))
                if (b < 7) l += mag else if (b < 16) m += mag
                val lg = ln(1f + 80f * mag)
                val d = lg - prev[b]
                if (rms.n > 1 && d > 0) {
                    flux += d
                    if (b < 6) lf += d
                }
                prev[b] = lg
            }
            low.add(l / 7)
            mid.add(m / 9)
            onset.add(flux)
            lowOnset.add(lf)
        }

        private fun chord() {
            for (i in 0 until KEY_N) {
                kr[i] = ring[(heard - KEY_N + i) and 8191] * keyWin[i]
                ki[i] = 0f
            }
            keyFft.run(kr, ki)
            val c = FloatArray(12)
            var sum = 0f
            for (k in firstBin..lastBin) {
                val p = sqrt(kr[k] * kr[k] + ki[k] * ki[k]) * weight[k]
                c[note[k]] += p
                sum += p
            }
            if (sum > 0f) for (i in 0 until 12) c[i] /= sum
            chords.add(c)
        }

        /** The song is over: what was it? Null when it was too short to say. */
        fun done(): SongAnalysis? = conclude(rms.n - 1, heard, onset.a, lowOnset.a, low.a, mid.a, rms.a.copyOf(max(1, rms.n - 1)), chords)
    }

    private fun conclude(frames: Int, length: Int, onset: FloatArray, lowOnset: FloatArray, low: FloatArray, mid: FloatArray, rms: FloatArray, chords: List<FloatArray>): SongAnalysis? {
        if (frames < 500) return null // under ten seconds
        val n = N
        // Where the sound is.
        val sorted = rms.copyOf().also { it.sort() }
        val body = max(1e-6f, sorted[(frames * 0.75).toInt()])
        val quiet = max(0.0012f, body * 0.05f)
        var s0 = 0
        while (s0 < frames - 1 && rms[s0] < quiet) s0++
        var s1 = frames - 1
        while (s1 > s0 && rms[s1] < quiet) s1--

        // Hits, with the local average taken away.
        val env = FloatArray(frames)
        val w = 25
        var acc = 0f
        for (f in 0 until min(w, frames)) acc += onset[f]
        for (f in 0 until frames) {
            if (f + w < frames) acc += onset[f + w]
            if (f - w - 1 >= 0) acc -= onset[f - w - 1]
            val count = min(frames - 1, f + w) - max(0, f - w) + 1
            env[f] = max(0f, onset[f] - acc / count)
        }
        var sum = 0.0
        for (v in env) sum += v * v
        val sd = sqrt(sum / frames).toFloat().takeIf { it > 0f } ?: 1f
        for (f in 0 until frames) env[f] /= sd

        // Tempo: how well the hits repeat, leaning towards the speeds people tap to.
        val minLag = floor(60.0 / 190 * FPS)
        val maxLag = ceil(60.0 / 55 * FPS)
        val ac = FloatArray(maxLag.toInt() * 4 + 2)
        for (lag in 1 until ac.size) {
            var a = 0f
            val end = frames - lag
            for (f in 0 until end) a += env[f] * env[f + lag]
            ac[lag] = if (end > 0) a / end else 0f
        }
        fun ac(lag: Double): Double {
            val i = lag.toInt()
            val t = lag - i
            return if (i + 1 < ac.size) ac[i] * (1 - t) + ac[i + 1] * t else 0.0
        }
        var period = minLag
        var best = -1.0
        var total = 0.0
        var tried = 0
        var lag = minLag
        while (lag <= maxLag) {
            val prior = exp(-0.5 * (log2(60 * FPS / lag / 112) / 0.75).pow(2))
            val score = (ac(lag) + 0.6 * ac(lag * 2) + 0.35 * ac(lag * 4) + 0.25 * ac(lag * 3)) * prior
            total += max(0.0, score)
            tried++
            if (score > best) {
                best = score
                period = lag
            }
            lag += 0.1
        }

        // The beats themselves: the path through the hits that keeps the steadiest time.
        fun track(p: Double): List<Int> {
            val score = FloatArray(frames)
            val back = IntArray(frames) { -1 }
            val from = (p * 0.5).roundToInt()
            val to = (p * 2).roundToInt()
            val cost = FloatArray(to + 1) { d -> if (d < from || d == 0) 0f else (90 * ln(d / p).pow(2)).toFloat() }
            for (f in 0 until frames) {
                var b = 0f
                var bi = -1
                for (d in from..min(to, f)) {
                    val s = score[f - d] - cost[d]
                    if (bi < 0 || s > b) {
                        b = s
                        bi = f - d
                    }
                }
                if (bi >= 0 && b > 0) {
                    score[f] = env[f] + b
                    back[f] = bi
                } else score[f] = env[f]
            }
            var end = frames - 1
            var top = -1f
            for (f in max(0, (frames - 2 * p).toInt()) until frames) if (score[f] > top) {
                top = score[f]
                end = f
            }
            val out = ArrayList<Int>()
            var f = end
            while (f >= 0) {
                out.add(f)
                f = back[f]
            }
            return out.asReversed()
        }
        var beats = track(period)
        if (beats.size > 12) {
            val gaps = beats.zipWithNext { a, b -> b - a }
            val med = gaps.sorted()[gaps.size / 2]
            if (gaps.count { abs(it - med) <= 1.5 } > beats.size * 0.5) {
                // One tempo through the whole song, then the beats again with it.
                val m = beats.size
                var sx = 0.0; var sy = 0.0; var sxx = 0.0; var sxy = 0.0
                beats.forEachIndexed { i, v -> sx += i; sy += v; sxx += i.toDouble() * i; sxy += i.toDouble() * v }
                val slope = (m * sxy - sx * sy) / (m * sxx - sx * sx)
                if (abs(slope - med) < 1.2) {
                    period = slope
                    beats = track(period)
                }
            }
        }
        fun at(a: FloatArray, i: Int) = if (i in 0 until frames) a[i] else 0f
        fun hit(f: Int): Float {
            var v = 0f
            for (d in -2..2) v = max(v, at(low, f + d + 2) * 1.6f + at(mid, f + d + 2) * 0.8f - at(low, f + d - 3) * 1.6f - at(mid, f + d - 3) * 0.8f)
            return v
        }
        fun mean(l: List<Int>) = if (l.isEmpty()) 0.0 else l.sumOf { hit(it).toDouble() } / l.size
        if (beats.size > 16 && 60 * FPS / period > 118) {
            // Counting double: every other "beat" is only a hi-hat.
            val even = mean(beats.filterIndexed { i, _ -> i % 2 == 0 })
            val odd = mean(beats.filterIndexed { i, _ -> i % 2 == 1 })
            if (min(even, odd) < 0.3 * max(even, odd)) {
                beats = beats.filterIndexed { i, _ -> i % 2 == if (even >= odd) 0 else 1 }
                period *= 2
            }
        }
        if (beats.size > 8) {
            // Locked onto the off-beat.
            val half = (period / 2).roundToInt()
            if (mean(beats.map { it + half }) > mean(beats) * 1.8) beats = beats.map { f ->
                var b = f + half
                for (d in -2..2) if (at(env, f + half + d) > at(env, b)) b = f + half + d
                b
            }.filter { it < frames }
        }
        val beatsMs = FloatArray(beats.size) { i ->
            val f = beats[i]
            val a = at(env, f - 1); val b = at(env, f); val c = at(env, f + 1)
            val den = a - 2 * b + c
            val off = if (den < 0) (0.5f * (a - c) / den).coerceIn(-0.5f, 0.5f) else 0f
            (((f + off) * HOP + n / 2) * (1000f / SR))
        }
        val hits = beats.sumOf { f -> max(at(env, f - 1), max(at(env, f), at(env, f + 1))).toDouble() } / max(1, beats.size)
        var even = 0
        for (i in 2 until beats.size) if (abs(beats[i] - 2 * beats[i - 1] + beats[i - 2]) < 2) even++
        val steady = if (beats.size > 3) even.toDouble() / (beats.size - 2) else 0.0
        val confidence = ((min(1.0, hits / 2.6) * 0.55 + min(1.0, best / (total / max(1, tried) * 4).let { if (it > 0) it else 1.0 }) * 0.45) * steady.pow(1.5)).coerceIn(0.0, 1.0)

        val phase = DoubleArray(4)
        beats.forEachIndexed { i, f ->
            var v = 0f
            for (d in -1..1) v = max(v, at(lowOnset, f + d))
            phase[i % 4] += v + 0.4 * at(low, f + 2) / body
        }
        val downbeat = phase.indices.maxBy { phase[it] }

        fun smooth(f: Int): Double {
            var a = 0.0
            var c = 0
            var k = f
            while (k < min(frames, f + (period * 4).roundToInt())) {
                a += rms[k]
                c++
                k += 2
            }
            return if (c > 0) a / c else 0.0
        }
        var bodyEnd = s1
        for (i in beats.indices.reversed()) {
            if (i % 4 != downbeat) continue
            if (smooth(beats[i]) >= body * 0.55) {
                bodyEnd = min(s1, beats[i] + (period * 4).roundToInt())
                break
            }
        }

        return SongAnalysis(
            durationMs = length * 1000.0 / SR,
            bpm = 60 * FPS / period,
            beatConfidence = confidence,
            beatsMs = beatsMs,
            downbeat = downbeat,
            key = key(chords.filterIndexed { i, _ -> (i + 1) * KEY_STEP - KEY_N in s0 * HOP..max(s0 * HOP + 1, s1 * HOP) }),
            soundStartMs = s0 * HOP * 1000.0 / SR,
            soundEndMs = (s1 * HOP + n) * 1000.0 / SR,
            bodyEndMs = bodyEnd * HOP * 1000.0 / SR,
        )
    }

    private fun key(chords: List<FloatArray>): Int {
        val chroma = DoubleArray(12)
        for (c in chords) for (i in 0 until 12) chroma[i] += c[i].toDouble()
        val mc = chroma.average()
        fun fit(profile: DoubleArray, r: Int): Double {
            val mp = profile.average()
            var a = 0.0; var b = 0.0; var c = 0.0
            for (i in 0 until 12) {
                val p = chroma[(i + r) % 12] - mc
                val q = profile[i] - mp
                a += p * q; b += p * p; c += q * q
            }
            return a / sqrt(b * c).let { if (it > 0) it else 1.0 }
        }
        return (0 until 24).maxBy { fit(if (it < 12) MAJOR else MINOR, it % 12) }
    }

    /** Steps apart on the circle of fifths: 0 and 1 blend, more clashes. */
    fun keyDistance(a: Int, b: Int): Int {
        fun pos(k: Int) = ((if (k < 12) k else k + 3) % 12) * 7 % 12
        val d = abs(pos(a) - pos(b))
        return min(d, 12 - d)
    }
}

/** How one song hands over to the next (the same rules as desktop/src/audio/mixPlan.ts). */
data class MixPlan(
    val kind: Kind,
    /** When it starts in the outgoing song, and how long it lasts there. */
    val startMs: Double,
    val lengthMs: Double,
    /** Where the incoming song is at that moment, and how fast it runs until it's on its own. */
    val inMs: Double,
    val rate: Double,
    val beats: Int = 0,
    val note: String? = null,
) {
    enum class Kind { BEAT, WASH, FADE }

    class Side(val gain: Float, /** 0 = all the bass, 1 = none. */ val bassCut: Float, /** Everything below this many Hz goes. */ val lowCutHz: Float)

    /** Both songs at a point 0..1 of the way. Two basslines at once is what makes a mix sound like mud, so they trade. */
    fun at(t: Double): Pair<Side, Side> {
        fun ramp(a: Double, b: Double) = ((t - a) / (b - a)).coerceIn(0.0, 1.0)
        fun ease(k: Double) = k * k * (3 - 2 * k)
        fun out(k: Double) = cos(k * PI / 2).toFloat()
        fun inc(k: Double) = sin(k * PI / 2).toFloat()
        return when (kind) {
            Kind.BEAT -> {
                val beat = 1.0 / max(4, beats)
                val swap = ease(ramp(0.5 - beat / 2, 0.5 + beat / 2)).toFloat()
                Side(out(ramp(0.5, 1.0)), swap, 0f) to Side(inc(ramp(0.0, 0.5)), 1f - swap, 0f)
            }
            Kind.WASH -> Side(out(ramp(0.15, 1.0)), 0f, (20 * 70.0.pow(ease(t.coerceIn(0.0, 1.0)))).toFloat()) to Side(inc(ramp(0.1, 0.8)), 0f, 0f)
            Kind.FADE -> Side(out(t.coerceIn(0.0, 1.0)), 0f, 0f) to Side(inc(t.coerceIn(0.0, 1.0)), 0f, 0f)
        }
    }

    companion object {
        private const val MAX_STRETCH = 0.07
        private const val MIN_CONFIDENCE = 0.35

        private fun oneNear(a: SongAnalysis, ms: Double, before: Boolean): Double? {
            val ones = a.beatsMs.indices.filter { it % 4 == a.downbeat % 4 }
            return (if (before) ones.lastOrNull { a.beatsMs[it] <= ms } else ones.firstOrNull { a.beatsMs[it] >= ms })?.let { a.beatsMs[it].toDouble() }
        }

        fun between(out: SongAnalysis, inc: SongAnalysis, maxMs: Double = 16_000.0): MixPlan {
            val end = min(out.soundEndMs, out.durationMs - 250)
            val gapOut = 60_000 / out.bpm
            val gapIn = 60_000 / inc.bpm
            val inKey = SongEar.keyDistance(out.key, inc.key) <= 1
            val steady = out.beatConfidence >= MIN_CONFIDENCE && inc.beatConfidence >= MIN_CONFIDENCE
            // The next song may run at half or double time against this one.
            val rate = listOf(1.0, 2.0, 0.5).map { gapIn * it / gapOut }.minBy { abs(ln(it)) }
            val inAt = oneNear(inc, max(0.0, inc.soundStartMs - 60), before = false) ?: inc.soundStartMs
            // Don't jump deep into a song that opens without a beat.
            val inMs = if (inAt - inc.soundStartMs > gapIn * 5) inc.soundStartMs else inAt
            if (steady && abs(rate - 1) <= MAX_STRETCH) {
                var beats = if (inKey) 16 else 8
                while (beats > 4 && beats * gapOut > maxMs) beats -= 4
                val last = min(end, out.bodyEndMs + beats * gapOut * 0.75)
                val start = oneNear(out, last - beats * gapOut, before = true)
                if (start != null && start > out.durationMs * 0.5) {
                    return MixPlan(Kind.BEAT, start, beats * gapOut, inMs, rate, beats, "${out.bpm.roundToInt()} into ${inc.bpm.roundToInt()} BPM${if (inKey) ", in key" else ""}")
                }
            }
            val length = min(maxMs, max(2200.0, min(4200.0, gapOut * 6)))
            val near = if (out.beatConfidence >= MIN_CONFIDENCE) oneNear(out, end - length, before = true) else null
            val start = if (near != null && near > end - length - gapOut * 5) near else max(0.0, end - length)
            return MixPlan(Kind.WASH, start, length, inc.soundStartMs, 1.0)
        }

        fun fade(durationMs: Long, fadeMs: Long) = MixPlan(Kind.FADE, (durationMs - fadeMs).toDouble(), fadeMs - 120.0, 0.0, 1.0)
    }
}

/** Listens to songs once, in the background, and remembers what it heard. */
@OptIn(UnstableApi::class)
@Singleton
class SongMaps @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val cache: PlayerCacheManager,
) {
    private val folder = File(context.cacheDir, "song_maps").apply { mkdirs() }
    private val one = Mutex()
    private val quiet = Dispatchers.Default.limitedParallelism(1)

    suspend fun of(item: MediaItem): SongAnalysis? = withContext(quiet) {
        val id = item.mediaId
        val file = File(folder, id.replace(Regex("[^A-Za-z0-9_-]"), "_"))
        read(file)?.let { return@withContext it }
        one.withLock {
            read(file)?.let { return@withLock it }
            val raw = File(context.cacheDir, "map_${file.name}.tmp")
            try {
                val uri = item.localConfiguration?.uri ?: Uri.parse("groove://track/$id")
                val ear = SongEar.Listener()
                if (uri.scheme == "content" || uri.scheme == "file") decode(ear) { it.setDataSource(context, uri, null) }
                else {
                    fetch(uri, "track_$id", raw)
                    decode(ear) { it.setDataSource(raw.absolutePath) }
                }
                ear.done()?.also { write(file, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null // Then it's an ordinary change of song.
            } finally {
                raw.delete()
            }
        }
    }

    /** Through the player's own cache, so a song is fetched once for listening and playing. */
    private suspend fun fetch(uri: Uri, key: String, to: File) = withContext(Dispatchers.IO) {
        val source = cache.createCacheDataSourceFactory().createDataSource()
        try {
            source.open(DataSpec.Builder().setUri(uri).setKey(key).build())
            to.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = source.read(buf, 0, buf.size)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
            }
        } finally {
            runCatching { source.close() }
        }
    }

    /** Plays the whole song to [ear], fast and silently, as mono at 22.05 kHz. */
    private suspend fun decode(ear: SongEar.Listener, open: (MediaExtractor) -> Unit) {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            open(ex)
            val index = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") } ?: error("No sound in it")
            val format = ex.getTrackFormat(index)
            val length = runCatching { format.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)
            if (length > 13 * 60_000_000L) error("Too long to mix")
            ex.selectTrack(index)
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            c.configure(format, null, null, 0)
            c.start()
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var float = false
            var given = 0L
            var sum = 0f
            var count = 0
            var phase = 0.0
            val info = MediaCodec.BufferInfo()
            var ended = false
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!ended) {
                    val i = c.dequeueInputBuffer(5_000L)
                    if (i >= 0) {
                        val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            c.queueInputBuffer(i, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            ended = true
                        } else {
                            c.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5_000L)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = c.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    val b = c.getOutputBuffer(o)
                    if (b != null && info.size > 0) {
                        b.position(info.offset)
                        b.limit(info.offset + info.size)
                        b.order(ByteOrder.nativeOrder())
                        val shorts = if (float) null else b.asShortBuffer()
                        val floats = if (float) b.asFloatBuffer() else null
                        val total = (shorts?.remaining() ?: floats!!.remaining()) / channels
                        val step = SongEar.SR.toDouble() / rate
                        for (k in 0 until total) {
                            var v = 0f
                            for (ch in 0 until channels) v += if (shorts != null) shorts.get(k * channels + ch) / 32768f else floats!!.get(k * channels + ch)
                            sum += v / channels
                            count++
                            phase += step
                            if (phase >= 1.0) {
                                phase -= 1.0
                                ear.hear(sum / count)
                                if (++given > 14L * 60 * SongEar.SR) error("Too long to mix")
                                sum = 0f
                                count = 0
                            }
                        }
                    }
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            ex.release()
        }
    }

    private fun read(f: File): SongAnalysis? = runCatching {
        if (!f.exists()) return null
        DataInputStream(f.inputStream().buffered()).use { d ->
            if (d.readInt() != VERSION) return null
            SongAnalysis(d.readDouble(), d.readDouble(), d.readDouble(), FloatArray(d.readInt()) { d.readFloat() }, d.readInt(), d.readInt(), d.readDouble(), d.readDouble(), d.readDouble())
        }
    }.getOrNull()

    private fun write(f: File, a: SongAnalysis) = runCatching {
        folder.listFiles()?.takeIf { it.size > 400 }?.sortedBy { it.lastModified() }?.take(100)?.forEach { it.delete() }
        DataOutputStream(f.outputStream().buffered()).use { d ->
            d.writeInt(VERSION)
            d.writeDouble(a.durationMs); d.writeDouble(a.bpm); d.writeDouble(a.beatConfidence)
            d.writeInt(a.beatsMs.size); a.beatsMs.forEach { d.writeFloat(it) }
            d.writeInt(a.downbeat); d.writeInt(a.key)
            d.writeDouble(a.soundStartMs); d.writeDouble(a.soundEndMs); d.writeDouble(a.bodyEndMs)
        }
    }

    private companion object { const val VERSION = 1 }
}
