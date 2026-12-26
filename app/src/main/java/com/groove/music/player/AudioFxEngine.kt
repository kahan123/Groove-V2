package com.groove.music.player

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Visualizer
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.groove.music.domain.model.AudioFxSettings
import com.groove.music.domain.model.ReverbPreset
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.roundToInt

/**
 * Hardware-accelerated 5-band EQ, Bass Boost, Loudness Enhancer, Reverb, and real-time FFT Visualizer
 * attached safely to ExoPlayer's audioSessionId.
 */
@Singleton
class AudioFxEngine @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private var attachedSessionId: Int = -1
    private var dynamicsProcessing: DynamicsProcessing? = null
    private var usingTenBandDynamics: Boolean = false
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var presetReverb: PresetReverb? = null
    private var visualizer: Visualizer? = null
    private var lastSettings: AudioFxSettings = AudioFxSettings()
    private var liveVisualizerRequested: Boolean = true

    private val _fftBands = MutableStateFlow<List<Float>>(emptyList())
    val fftBands: StateFlow<List<Float>> = _fftBands.asStateFlow()

    private val uiBandCentersHz = listOf(60, 230, 910, 3600, 14000)
    private val tenBandCutoffsHz = floatArrayOf(45f, 90f, 180f, 360f, 720f, 1450f, 2900f, 5800f, 11500f, 20000f)

    fun attachToSession(
        audioSessionId: Int,
        settings: AudioFxSettings,
        visualizerEnabled: Boolean = liveVisualizerRequested,
    ) {
        lastSettings = settings
        liveVisualizerRequested = visualizerEnabled
        if (audioSessionId <= 0) return

        if (attachedSessionId == audioSessionId && (dynamicsProcessing != null || equalizer != null)) {
            applySettings(settings)
            configureVisualizer(audioSessionId, visualizerEnabled)
            return
        }

        releaseEffectsOnly()
        attachedSessionId = audioSessionId

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                initDynamicsProcessing(audioSessionId, settings)
                usingTenBandDynamics = true
            }.onFailure {
                usingTenBandDynamics = false
                runCatching { dynamicsProcessing?.release() }
                dynamicsProcessing = null
            }
        }

        if (!usingTenBandDynamics) {
            runCatching {
                equalizer = Equalizer(0, audioSessionId).apply { enabled = settings.enabled }
            }
        }
        runCatching {
            bassBoost = BassBoost(0, audioSessionId).apply { enabled = settings.enabled }
        }
        runCatching {
            loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply {
                enabled = settings.enabled && settings.loudnessNormalize
            }
        }
        runCatching {
            presetReverb = PresetReverb(0, audioSessionId).apply {
                enabled = settings.enabled && settings.reverbPreset != ReverbPreset.NONE
            }
        }

        applySettings(settings)
        configureVisualizer(audioSessionId, visualizerEnabled)
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun initDynamicsProcessing(audioSessionId: Int, settings: AudioFxSettings) {
        // Pre-EQ (moods), one compressor band (loudness normalize) and a limiter.
        val cfg = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            2,
            true,
            10,
            true,
            1,
            false,
            0,
            true,
        ).build()

        dynamicsProcessing = DynamicsProcessing(0, audioSessionId, cfg).apply {
            enabled = settings.enabled
        }
    }

    fun configureVisualizer(audioSessionId: Int, enable: Boolean) {
        liveVisualizerRequested = enable
        val hasAudioPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

        if (!enable || !hasAudioPerm || audioSessionId <= 0) {
            releaseVisualizer()
            return
        }

        if (visualizer != null && attachedSessionId == audioSessionId) {
            runCatching { visualizer?.enabled = true }
            return
        }

        releaseVisualizer()
        runCatching {
            val sizes = Visualizer.getCaptureSizeRange()
            val captureSize = sizes[1].coerceIn(128, 512)
            visualizer = Visualizer(audioSessionId).apply {
                enabled = false
                this.captureSize = captureSize
                setDataCaptureListener(
                    object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, rate: Int) = Unit
                        override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, rate: Int) {
                            if (fft == null || fft.size < 32) return
                            _fftBands.value = computeNormalizedBands(fft, bandCount = 16)
                        }
                    },
                    Visualizer.getMaxCaptureRate() / 2,
                    false,
                    true,
                )
                enabled = true
            }
        }.onFailure {
            releaseVisualizer()
        }
    }

    private fun computeNormalizedBands(fft: ByteArray, bandCount: Int): List<Float> {
        val bins = fft.size / 2
        if (bins <= 2) return List(bandCount) { 0f }
        val result = MutableList(bandCount) { 0f }
        val prev = _fftBands.value
        for (b in 0 until bandCount) {
            val startFrac = (b.toFloat() / bandCount).let { it * it }
            val endFrac = ((b + 1).toFloat() / bandCount).let { it * it }
            val startBin = (startFrac * (bins - 1)).toInt().coerceIn(1, bins - 1)
            val endBin = (endFrac * (bins - 1)).toInt().coerceIn(startBin, bins - 1)
            var maxMag = 0.0
            for (k in startBin..endBin) {
                val re = fft.getOrNull(k * 2)?.toDouble() ?: 0.0
                val im = fft.getOrNull(k * 2 + 1)?.toDouble() ?: 0.0
                val mag = hypot(re, im)
                if (mag > maxMag) maxMag = mag
            }
            val dbNorm = if (maxMag > 1.0) (log10(maxMag) / 2.25).toFloat().coerceIn(0f, 1f) else 0f
            val previousVal = prev.getOrElse(b) { 0f }
            // Fast attack, smooth decay for fluid OLED bar motion
            result[b] = if (dbNorm > previousVal) dbNorm else (previousVal * 0.72f + dbNorm * 0.28f)
        }
        return result
    }

    fun applySettings(settings: AudioFxSettings) {
        lastSettings = settings
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && usingTenBandDynamics) {
            runCatching {
                dynamicsProcessing?.let { dp ->
                    dp.enabled = settings.enabled
                    val tenBands = if (settings.tenBandLevelsDb.size == 10 && !settings.matchedHeadphoneName.isNullOrBlank()) {
                        settings.tenBandLevelsDb
                    } else if (settings.preset.name == "CUSTOM" && settings.tenBandLevelsDb.size == 10) {
                        settings.tenBandLevelsDb
                    } else {
                        expandFiveToTenBands(settings.bandLevelsDb)
                    }
                    val preEq = DynamicsProcessing.Eq(true, true, 10)
                    for (i in 0 until 10) {
                        preEq.getBand(i).apply {
                            isEnabled = true
                            cutoffFrequency = tenBandCutoffsHz[i]
                            gain = tenBands[i].coerceIn(-12f, 12f)
                        }
                    }
                    dp.setPreEqAllChannelsTo(preEq)
                    // Loudness normalize: quiet and loud songs both land near the same level —
                    // compress (from -24 dB, 4:1), then lift back up (+6 dB); the limiter stops clipping.
                    val norm = settings.enabled && settings.loudnessNormalize
                    val mbc = DynamicsProcessing.Mbc(true, norm, 1)
                    mbc.getBand(0).apply {
                        isEnabled = norm
                        cutoffFrequency = 20_000f
                        attackTime = 10f
                        releaseTime = 250f
                        ratio = 4f
                        threshold = -24f
                        kneeWidth = 8f
                        noiseGateThreshold = -90f
                        expanderRatio = 1f
                        preGain = 0f
                        postGain = if (norm) 6f else 0f
                    }
                    dp.setMbcAllChannelsTo(mbc)
                    val limiter = DynamicsProcessing.Limiter(true, true, 0, 2f, 60f, 4f, -1.5f, 0f)
                    dp.setLimiterAllChannelsTo(limiter)
                }
            }
        }
        runCatching {
            equalizer?.let { eq ->
                eq.enabled = settings.enabled && !usingTenBandDynamics
                val bands = eq.numberOfBands.toInt()
                val levelRange = eq.bandLevelRange
                val minLevel = levelRange[0].toInt()
                val maxLevel = levelRange[1].toInt()

                for (bandIdx in 0 until bands) {
                    val centerHz = eq.getCenterFreq(bandIdx.toShort()) / 1000
                    val uiDb = interpolateGainDb(centerHz, settings.bandLevelsDb)
                    val millibels = (uiDb * 100f).roundToInt().coerceIn(minLevel, maxLevel)
                    eq.setBandLevel(bandIdx.toShort(), millibels.toShort())
                }
            }
        }
        runCatching {
            bassBoost?.let { bb ->
                bb.enabled = settings.enabled && settings.bassBoostStrength > 0
                if (bb.strengthSupported) {
                    bb.setStrength(settings.bassBoostStrength.coerceIn(0, 1000).toShort())
                }
            }
        }
        runCatching {
            loudnessEnhancer?.let { le ->
                // Older phones without the compressor stage: a gentle level boost instead.
                le.enabled = settings.enabled && settings.loudnessNormalize && !usingTenBandDynamics
                le.setTargetGain(if (settings.loudnessNormalize) 480 else 0)
            }
        }
        runCatching {
            presetReverb?.let { rv ->
                val active = settings.enabled && settings.reverbPreset != ReverbPreset.NONE
                if (active) {
                    rv.preset = settings.reverbPreset.presetCode
                }
                rv.enabled = active
            }
        }
    }

    private fun interpolateGainDb(freqHz: Int, gainsDb: List<Float>): Float {
        if (gainsDb.size < 5) return 0f
        if (freqHz <= uiBandCentersHz.first()) return gainsDb.first()
        if (freqHz >= uiBandCentersHz.last()) return gainsDb.last()

        for (i in 0 until uiBandCentersHz.lastIndex) {
            val f0 = uiBandCentersHz[i]
            val f1 = uiBandCentersHz[i + 1]
            if (freqHz in f0..f1) {
                val ratio = (freqHz - f0).toFloat() / (f1 - f0).coerceAtLeast(1).toFloat()
                return gainsDb[i] + (gainsDb[i + 1] - gainsDb[i]) * ratio
            }
        }
        return uiBandCentersHz.indices.minByOrNull { abs(uiBandCentersHz[it] - freqHz) }
            ?.let { gainsDb[it] } ?: 0f
    }

    private fun expandFiveToTenBands(fiveBands: List<Float>): List<Float> {
        if (fiveBands.size < 5) return List(10) { 0f }
        return listOf(
            fiveBands[0],
            (fiveBands[0] * 0.7f + fiveBands[1] * 0.3f),
            fiveBands[1],
            (fiveBands[1] * 0.6f + fiveBands[2] * 0.4f),
            fiveBands[2],
            (fiveBands[2] * 0.6f + fiveBands[3] * 0.4f),
            fiveBands[3],
            (fiveBands[3] * 0.7f + fiveBands[4] * 0.3f),
            (fiveBands[3] * 0.3f + fiveBands[4] * 0.7f),
            fiveBands[4],
        )
    }

    private fun releaseVisualizer() {
        runCatching { visualizer?.enabled = false }
        runCatching { visualizer?.release() }
        visualizer = null
        _fftBands.value = emptyList()
    }

    private fun releaseEffectsOnly() {
        runCatching { dynamicsProcessing?.release() }
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { loudnessEnhancer?.release() }
        runCatching { presetReverb?.release() }
        dynamicsProcessing = null
        usingTenBandDynamics = false
        equalizer = null
        bassBoost = null
        loudnessEnhancer = null
        presetReverb = null
    }

    fun isOn(audioSessionId: Int) = audioSessionId > 0 && attachedSessionId == audioSessionId

    fun release() {
        releaseVisualizer()
        releaseEffectsOnly()
        attachedSessionId = -1
    }
}
