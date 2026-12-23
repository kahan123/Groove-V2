package com.groove.music.water

import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What the song is doing right now, for everything on screen that moves with it. It listens inside the
 * player, so it needs no microphone permission. The player works about half a second ahead of your ears;
 * each slice is kept with its place in the song and read back when that place is heard.
 *
 * Two players take turns when songs fade into each other, so each has its own [SoundEar]; the meter reads
 * the one that started last of those making sound.
 */
object SoundMeter {
    /** Off while the app isn't on screen, so it costs nothing then. */
    @Volatile var listening = false
    internal val ears = java.util.concurrent.CopyOnWriteArrayList<SoundEar>()

    fun read(positionMs: Long): FloatArray? {
        val now = System.nanoTime() / 1_000_000
        return ears.filter { now - it.fedAt < 1500 }.maxByOrNull { it.beganAt }?.read(positionMs)
    }
}

class SoundEar {
    companion object {
        const val BANDS = 46
        private const val SIZE = 2048
        private const val HOP = 1024
        private const val KEEP = 192
        /** About how far ahead of your ears the player works. */
        private const val AHEAD = 450L
    }
    @Volatile internal var fedAt = 0L
    @Volatile internal var beganAt = 0L
    init { SoundMeter.ears.add(this) }

    private val window = FloatArray(SIZE) { (0.5 - 0.5 * cos(2 * PI * it / (SIZE - 1))).toFloat() }
    private val ring = FloatArray(SIZE)
    private var at = 0
    private var sinceHop = 0
    private var frames = 0L
    private var rate = 44100
    private val re = FloatArray(SIZE)
    private val im = FloatArray(SIZE)

    private val slices = Array(KEEP) { FloatArray(BANDS) }
    private val times = LongArray(KEEP) { -1L }
    private var head = 0
    private var flushed = true

    /** 16-bit stereo sound on its way to the speaker. Leaves the buffer as it found it. */
    fun feed(pcm: ByteBuffer, sampleRate: Int) {
        fedAt = System.nanoTime() / 1_000_000
        if (beganAt == 0L) beganAt = fedAt
        if (!SoundMeter.listening) {
            frames += pcm.remaining() / 4
            return
        }
        rate = sampleRate
        val b = pcm.duplicate().order(pcm.order())
        while (b.remaining() >= 4) {
            ring[at] = (b.short + b.short) / 65536f
            at = (at + 1) % SIZE
            frames++
            if (++sinceHop >= HOP) {
                sinceHop = 0
                slice()
            }
        }
    }

    /** The player jumped: what was measured before belongs to another place. */
    @Synchronized
    fun flush() {
        times.fill(-1L)
        frames = 0
        flushed = true
        beganAt = 0L
    }

    private fun slice() {
        for (i in 0 until SIZE) {
            re[i] = ring[(at + i) % SIZE] * window[i]
            im[i] = 0f
        }
        fft()
        val out = slices[head]
        val low = 42.0
        val high = 15000.0
        for (k in 0 until BANDS) {
            val f0 = low * (high / low).pow(k.toDouble() / BANDS)
            val f1 = low * (high / low).pow((k + 1.0) / BANDS)
            val i0 = (f0 * SIZE / rate).toInt().coerceIn(1, SIZE / 2 - 1)
            val i1 = (f1 * SIZE / rate).toInt().coerceIn(i0, SIZE / 2 - 1)
            var top = 0f
            for (i in i0..i1) top = maxOf(top, re[i] * re[i] + im[i] * im[i])
            val db = 20.0 * log10(sqrt(top.toDouble()) * 2 / (SIZE * 0.5) + 1e-9)
            out[k] = ((db + 72) / 62).coerceIn(0.0, 1.0).toFloat()
        }
        synchronized(this) {
            times[head] = frames * 1000 / rate
            head = (head + 1) % KEEP
        }
    }

    private fun fft() {
        var j = 0
        for (i in 1 until SIZE) {
            var bit = SIZE shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                val r = re[i]; re[i] = re[j]; re[j] = r
            }
        }
        var len = 2
        while (len <= SIZE) {
            val a = -2 * PI / len
            val wr = cos(a).toFloat()
            val wi = sin(a).toFloat()
            var i = 0
            while (i < SIZE) {
                var cr = 1f
                var ci = 0f
                for (k in 0 until len / 2) {
                    val p = i + k
                    val q = p + len / 2
                    val tr = re[q] * cr - im[q] * ci
                    val ti = re[q] * ci + im[q] * cr
                    re[q] = re[p] - tr
                    im[q] = im[p] - ti
                    re[p] += tr
                    im[p] += ti
                    val n = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = n
                }
                i += len
            }
            len = len shl 1
        }
    }

    // How far the player's own count is from the song's clock, worked out as we go.
    private var shift = 0L
    private var lastPos = 0L
    private var lastAsk = 0L

    /** The slice being heard at [positionMs], or null when nothing fits. */
    @Synchronized
    fun read(positionMs: Long): FloatArray? {
        val now = System.nanoTime() / 1_000_000
        val expected = lastPos + (now - lastAsk)
        val made = frames * 1000 / rate
        if (flushed || now - lastAsk > 1500) {
            // Just started, or nobody has asked for a while: what's heard is a little behind what's made.
            shift = (made - AHEAD).coerceAtLeast(0) - positionMs
            flushed = false
        } else if (abs(positionMs - expected) > 700) {
            // The next song followed on without a break: its clock restarted, the player's didn't.
            shift += expected - positionMs
        }
        lastPos = positionMs
        lastAsk = now
        val want = positionMs + shift
        var best = -1
        var gap = 90L
        for (i in 0 until KEEP) {
            if (times[i] < 0) continue
            val g = abs(times[i] - want)
            if (g < gap) {
                gap = g
                best = i
            }
        }
        return if (best >= 0) slices[best] else null
    }
}
