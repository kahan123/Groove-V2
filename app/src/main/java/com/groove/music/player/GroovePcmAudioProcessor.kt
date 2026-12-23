package com.groove.music.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import javax.inject.Inject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Custom real-time PCM processor plugged directly into ExoPlayer's audio pipeline:
 * 1. Karaoke / Vocal Attenuator (mid-side lead vocal cancellation preserving low-passed sub-bass < 160Hz)
 * 2. 3D / 8D Spatial Orbit Panning (smooth continuous azimuthal stereo pan)
 * 3. Stereo Soundstage Width Expansion (0.5x..1.8x)
 */
@OptIn(UnstableApi::class)
class GroovePcmAudioProcessor @Inject constructor() : BaseAudioProcessor() {

    @Volatile var vocalReduceEnabled: Boolean = false
    @Volatile var spatialOrbitEnabled: Boolean = false
    @Volatile var spatialOrbitRateHz: Float = 0.16f
    @Volatile var stereoWidth: Float = 1.0f

    /** Mixing: how much of the bass steps aside (0..1), and below which pitch everything goes (0 = nothing). */
    @Volatile var bassCut: Float = 0f
    @Volatile var lowCutHz: Float = 0f
    private var bassNow = 0f
    private var bassL = 0f
    private var bassR = 0f
    private var cutL = 0f
    private var cutR = 0f

    /** What the screens move to. */
    private val ear = com.groove.music.water.SoundEar()
    private var orbitPhase = 0.0
    private var lowPassBass = 0f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount != 2) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        return inputAudioFormat
    }

    // Always in the chain for stereo 16-bit audio, so the switches take effect mid-song (Media3
    // only asks whether a processor is active when a song starts). With nothing on, audio passes
    // straight through.
    override fun isActive(): Boolean = super.isActive()

    override fun onFlush() = ear.flush()

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        ear.feed(inputBuffer, inputAudioFormat.sampleRate.coerceAtLeast(8000))
        val outputBuffer = replaceOutputBuffer(remaining)
        val sr = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        val bassAlpha = (2.0 * PI * 165.0 / sr).toFloat().coerceIn(0.005f, 0.2f)
        val phaseStep = (2.0 * PI * spatialOrbitRateHz / sr)

        val width = stereoWidth.coerceIn(0.5f, 1.8f)
        val vocalCut = vocalReduceEnabled
        val orbit = spatialOrbitEnabled
        val bassWant = bassCut.coerceIn(0f, 1f)
        val mixAlpha = (2.0 * PI * 180.0 / sr).toFloat().coerceIn(0.002f, 0.5f)
        val lowCut = lowCutHz
        val cutAlpha = (2.0 * PI * lowCut / sr).toFloat().coerceIn(0f, 0.6f)
        val mixing = bassWant > 0f || bassNow > 0.001f || lowCut > 25f

        while (inputBuffer.remaining() >= 4) {
            val lRaw = inputBuffer.short.toFloat()
            val rRaw = inputBuffer.short.toFloat()

            var l = lRaw
            var r = rRaw

            val mid = (l + r) * 0.5f
            val side = (l - r) * 0.5f

            if (vocalCut) {
                // Keep warm sub-bass centered while cancelling mid-frequency lead vocals cleanly
                lowPassBass += bassAlpha * (mid - lowPassBass)
                val instrumentalSide = side * 1.18f
                l = lowPassBass + instrumentalSide
                r = lowPassBass - instrumentalSide
            } else if (kotlin.math.abs(width - 1.0f) > 0.03f) {
                val widenedSide = side * width
                l = mid + widenedSide
                r = mid - widenedSide
            }

            if (orbit) {
                orbitPhase += phaseStep
                if (orbitPhase > 2.0 * PI) orbitPhase -= 2.0 * PI
                val pan = ((sin(orbitPhase) + 1.0) * 0.5) // 0..1
                val leftGain = (0.32f + 0.86f * cos(pan * PI * 0.5).toFloat())
                val rightGain = (0.32f + 0.86f * sin(pan * PI * 0.5).toFloat())
                l *= leftGain
                r *= rightGain
            }

            if (mixing) {
                // Eased in over a few milliseconds, so it never clicks.
                bassNow += (bassWant - bassNow) * 0.0015f
                bassL += mixAlpha * (l - bassL)
                bassR += mixAlpha * (r - bassR)
                l -= bassL * bassNow * 0.95f
                r -= bassR * bassNow * 0.95f
                if (lowCut > 25f) {
                    cutL += cutAlpha * (l - cutL)
                    cutR += cutAlpha * (r - cutR)
                    l -= cutL
                    r -= cutR
                }
            }

            outputBuffer.putShort(l.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
            outputBuffer.putShort(r.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
        }

        outputBuffer.flip()
    }
}
