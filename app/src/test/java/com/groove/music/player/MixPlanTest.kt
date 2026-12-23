package com.groove.music.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

class MixPlanTest {
    /** A drum hit on every beat, with a deeper one on the first of four. */
    private fun beat(bpm: Double, seconds: Int): FloatArray {
        val x = FloatArray(SongEar.SR * seconds)
        val gap = 60.0 / bpm
        var n = 0
        while (n * gap < seconds - 0.3) {
            val at = (n * gap * SongEar.SR).toInt()
            val deep = n % 4 == 0
            for (i in 0 until SongEar.SR / 5) {
                val t = i.toDouble() / SongEar.SR
                x[at + i] += ((if (deep) 0.7 else 0.35) * sin(2 * PI * (if (deep) 60 else 110) * t) * exp(-t * 18)).toFloat()
            }
            n++
        }
        return x
    }

    @Test
    fun hearsTheTempo() {
        val a = SongEar.analyze(beat(120.0, 60))!!
        assertEquals(120.0, a.bpm, 1.0)
        assertTrue(a.beatsMs.size > 80)
    }

    @Test
    fun closeTemposMixOnTheBeat() {
        val out = SongEar.analyze(beat(120.0, 90))!!
        val inc = SongEar.analyze(beat(124.0, 90))!!
        val plan = MixPlan.between(out, inc)
        assertEquals(MixPlan.Kind.BEAT, plan.kind)
        assertTrue(abs(plan.rate - 1) < 0.07)
        assertTrue(plan.startMs + plan.lengthMs <= out.durationMs)
    }

    @Test
    fun farTemposDoNot() {
        assertEquals(MixPlan.Kind.WASH, MixPlan.between(SongEar.analyze(beat(90.0, 90))!!, SongEar.analyze(beat(120.0, 90))!!).kind)
    }

    @Test
    fun oneBasslineAtATime() {
        val plan = MixPlan(MixPlan.Kind.BEAT, 0.0, 8000.0, 0.0, 1.0, 16)
        val (o1, i1) = plan.at(0.2)
        val (o2, i2) = plan.at(0.8)
        assertTrue(o1.bassCut < 0.01f && i1.bassCut > 0.99f)
        assertTrue(o2.bassCut > 0.99f && i2.bassCut < 0.01f)
        assertEquals(1f, plan.at(0.0).first.gain, 0.01f)
        assertEquals(1f, plan.at(1.0).second.gain, 0.01f)
    }
}
