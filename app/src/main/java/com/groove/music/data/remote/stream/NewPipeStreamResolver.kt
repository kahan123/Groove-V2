package com.groove.music.data.remote.stream

import com.groove.music.data.local.prefs.UserPreferencesDataStore
import com.groove.music.domain.model.AudioQualityInfo
import com.groove.music.domain.model.AudioQualityPreference
import com.groove.music.domain.model.ResolvedStream
import com.groove.music.domain.repository.StreamResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.VideoStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NewPipeStreamResolver @Inject constructor(
    private val downloader: DownloaderImpl,
    private val preferencesDataStore: UserPreferencesDataStore,
) : StreamResolver {

    private val initialized = AtomicBoolean(false)
    private val streamCache = ConcurrentHashMap<String, ResolvedStream>()

    private val _lastResolvedStream = MutableStateFlow<ResolvedStream?>(null)
    override val lastResolvedStream: StateFlow<ResolvedStream?> = _lastResolvedStream.asStateFlow()

    private val gone = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    override fun isGone(videoId: String): Boolean = videoId in gone

    private val reasons = ConcurrentHashMap<String, String>()
    override fun whyNot(videoId: String): String? = reasons[videoId]

    /**
     * YouTube sometimes asks a connection to slow down. Asking on only makes it last longer, so Groove rests:
     * a minute the first time, longer when it happens again right after.
     */
    @Volatile private var restUntil = 0L
    @Volatile private var rests = 0
    override fun resting(): String? =
        if (System.currentTimeMillis() < restUntil) "YouTube is asking this connection to slow down. Songs you saved or played before still work. Try others in a few minutes." else null

    private fun askedToRest(e: Throwable?): Boolean =
        generateSequence(e) { it.cause }.take(5).any { it is org.schabi.newpipe.extractor.exceptions.ReCaptchaException || it.message.orEmpty().let { m -> "not a bot" in m || "LOGIN_REQUIRED" in m || "temporarily blocked" in m } }

    private fun ensureInitialized() {
        if (initialized.compareAndSet(false, true)) {
            NewPipe.init(downloader, Localization.DEFAULT, ContentCountry.DEFAULT)
        }
    }

    override suspend fun resolveStream(videoId: String, forceRefresh: Boolean): Result<ResolvedStream> {
        return withContext(Dispatchers.IO) {
            resolveInternal(videoId = videoId, forceRefresh = forceRefresh, preferM4aForExport = false)
        }
    }

    override suspend fun resolveDownloadStream(videoId: String, forceRefresh: Boolean): Result<ResolvedStream> {
        return withContext(Dispatchers.IO) {
            resolveInternal(videoId = videoId, forceRefresh = forceRefresh, preferM4aForExport = true)
        }
    }

    override fun resolveStreamBlocking(videoId: String, forceRefresh: Boolean): ResolvedStream? {
        return resolveInternal(videoId = videoId, forceRefresh = forceRefresh, preferM4aForExport = false).getOrNull()
    }

    private val videoCache = ConcurrentHashMap<String, Pair<String, Long>>()

    /**
     * A music video's picture stream (no sound) at or below [maxHeight], preferring mp4. Hooks and
     * the Song/Video switch play the sound separately, from the same video.
     */
    suspend fun resolveVideoOnly(videoId: String, maxHeight: Int = 360, forceRefresh: Boolean = false): Result<String> = withContext(Dispatchers.IO) {
        val key = "${videoId}_$maxHeight"
        val now = System.currentTimeMillis()
        if (!forceRefresh) videoCache[key]?.let { (url, until) -> if (until > now) return@withContext Result.success(url) }
        ensureInitialized()
        runCatching {
            val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
            cacheFromInfo(videoId, info, maxHeight, currentQualityPref(), now)
            videoCache[key]?.first ?: error("No video for this song")
        }
    }

    /** Resolves audio + video-only streams from one YouTube page fetch so Hooks don't scrape twice. */
    suspend fun resolveAudioAndVideo(
        videoId: String,
        maxHeight: Int = 360,
        forceRefresh: Boolean = false,
    ): Pair<ResolvedStream?, String?> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val vKey = "${videoId}_$maxHeight"
        val cachedAudio = if (!forceRefresh) streamCache[videoId]?.takeIf { !it.isExpired(now) } else null
        val cachedVideo = if (!forceRefresh) videoCache[vKey]?.takeIf { it.second > now }?.first else null
        if (cachedAudio != null && cachedVideo != null) {
            return@withContext cachedAudio to cachedVideo
        }
        ensureInitialized()
        runCatching {
            val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
            cacheFromInfo(videoId, info, maxHeight, currentQualityPref(), now)
        }
        streamCache[videoId]?.takeIf { !it.isExpired(System.currentTimeMillis()) } to
            videoCache[vKey]?.takeIf { it.second > System.currentTimeMillis() }?.first
    }

    fun invalidateVideo(videoId: String) {
        videoCache.keys.filter { it.startsWith("${videoId}_") }.forEach { videoCache.remove(it) }
    }

    override fun invalidate(videoId: String) {
        streamCache.remove(videoId)
        streamCache.remove("${videoId}_m4a")
        invalidateVideo(videoId)
    }

    private fun currentQualityPref(): AudioQualityPreference =
        runCatching { runBlocking { preferencesDataStore.userSettings.first().qualityPreference } }
            .getOrDefault(AudioQualityPreference.HIGHEST_OPUS)

    private fun pickVideoStream(streams: List<VideoStream>, maxHeight: Int): String? {
        val direct = streams.filter { it.isUrl && it.content.startsWith("http") && it.height > 0 }
        val fits = direct.filter { it.height <= maxHeight }.ifEmpty { direct }
        return fits.maxWithOrNull(
            compareBy<VideoStream>({ if (it.height <= maxHeight) it.height else -it.height })
                .thenBy { if (it.format == MediaFormat.MPEG_4) 1 else 0 }
        )?.content
    }

    private fun cacheFromInfo(
        videoId: String,
        info: StreamInfo,
        maxHeight: Int,
        qualityPref: AudioQualityPreference,
        now: Long,
    ) {
        if (streamCache[videoId]?.isExpired(now) != false) {
            pickBestAudioStream(info.audioStreams, qualityPref)?.let { selected ->
                val resolved = ResolvedStream(
                    trackId = videoId,
                    url = selected.content,
                    quality = AudioQualityInfo(
                        codec = mapCodecLabel(selected),
                        bitrateKbps = selected.averageBitrate.takeIf { it > 0 } ?: 128,
                        isLossless = false,
                    ),
                    resolvedAtMs = now,
                    expiresAtMs = now + STREAM_TTL_MS,
                )
                streamCache[videoId] = resolved
                _lastResolvedStream.value = resolved
            }
        }
        val vKey = "${videoId}_$maxHeight"
        if ((videoCache[vKey]?.second ?: 0L) <= now) {
            pickVideoStream(info.videoOnlyStreams, maxHeight)?.let { url ->
                videoCache[vKey] = url to (now + STREAM_TTL_MS)
            }
        }
    }

    /** One look-up per song at a time: whoever asks meanwhile waits for that answer instead of asking again. */
    private val turns = ConcurrentHashMap<String, Any>()

    private fun resolveInternal(
        videoId: String,
        forceRefresh: Boolean,
        preferM4aForExport: Boolean = false,
    ): Result<ResolvedStream> {
        val asked = System.currentTimeMillis()
        return synchronized(turns.getOrPut(videoId) { Any() }) { lookUp(videoId, forceRefresh, preferM4aForExport, asked) }
    }

    private fun lookUp(videoId: String, forceRefresh: Boolean, preferM4aForExport: Boolean, asked: Long): Result<ResolvedStream> {
        val now = System.currentTimeMillis()
        val cacheKey = if (preferM4aForExport) "${videoId}_m4a" else videoId
        // A fresh one that arrived while this was waiting is as good as a new one.
        if (!forceRefresh || (streamCache[cacheKey]?.resolvedAtMs ?: 0L) > asked) {
            val cached = streamCache[cacheKey]
            if (cached != null && !cached.isExpired(now)) {
                if (!preferM4aForExport) _lastResolvedStream.value = cached
                return Result.success(cached)
            }
        } else {
            streamCache.remove(cacheKey)
        }

        resting()?.let { return Result.failure(java.io.IOException(it)) }
        ensureInitialized()
        // Saved songs are kept exactly as they came, so they get the quality you chose too.
        val qualityPref = currentQualityPref()

        val candidateUrls = listOf(
            "https://music.youtube.com/watch?v=$videoId",
            "https://www.youtube.com/watch?v=$videoId",
        )

        var lastError: Throwable? = null
        for (attempt in 0..2) {
            val targetUrl = candidateUrls[attempt % candidateUrls.size]
            val result = runCatching {
                val streamInfo = StreamInfo.getInfo(ServiceList.YouTube, targetUrl)
                val selected = pickBestAudioStream(streamInfo.audioStreams, qualityPref)
                    ?: error("No playable audio-only stream found for $videoId")

                val codecName = mapCodecLabel(selected)
                val bitrateKbps = selected.averageBitrate.takeIf { it > 0 } ?: 128
                val resolved = ResolvedStream(
                    trackId = videoId,
                    url = selected.content,
                    quality = AudioQualityInfo(
                        codec = codecName,
                        bitrateKbps = bitrateKbps,
                        isLossless = false,
                    ),
                    resolvedAtMs = now,
                    expiresAtMs = now + STREAM_TTL_MS,
                )
                streamCache[cacheKey] = resolved
                if (!preferM4aForExport) {
                    _lastResolvedStream.value = resolved
                    val vKey = "${videoId}_360"
                    if ((videoCache[vKey]?.second ?: 0L) <= now) {
                        pickVideoStream(streamInfo.videoOnlyStreams, 360)?.let { vUrl ->
                            videoCache[vKey] = vUrl to (now + STREAM_TTL_MS)
                        }
                    }
                }
                resolved
            }

            if (result.isSuccess) return result.also { rests = 0; reasons.remove(videoId) }
            lastError = result.exceptionOrNull()
            lastError?.let { reasons[videoId] = it.message?.take(200) ?: it.javaClass.name }
            if (askedToRest(lastError)) {
                restUntil = System.currentTimeMillis() + 60_000L * (1 shl rests.coerceAtMost(4))
                rests++
                return Result.failure(java.io.IOException(resting() ?: "YouTube is asking this connection to slow down.", lastError))
            }
            if (attempt < 2) {
                runCatching { Thread.sleep(350L * (attempt + 1)) }
            }
        }

        if (lastError is org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException) gone.add(videoId)
        return Result.failure(lastError ?: IllegalStateException("Failed to resolve stream for $videoId"))
    }

    private fun pickBestAudioStream(
        streams: List<AudioStream>,
        preference: AudioQualityPreference,
    ): AudioStream? {
        val directStreams = streams.filter { stream ->
            stream.isUrl &&
                stream.content.startsWith("http") &&
                stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP
        }.ifEmpty {
            streams.filter { it.isUrl && it.content.startsWith("http") }
        }
        if (directStreams.isEmpty()) return null

        return when (preference) {
            AudioQualityPreference.HIGHEST_OPUS -> {
                directStreams.maxWithOrNull(
                    compareBy<AudioStream> {
                        val format = it.format
                        when {
                            format == MediaFormat.WEBMA_OPUS || it.codec?.contains("opus", true) == true -> 3
                            format == MediaFormat.M4A || it.codec?.contains("mp4a", true) == true -> 2
                            else -> 1
                        }
                    }.thenBy { it.averageBitrate }
                )
            }
            AudioQualityPreference.BALANCED_M4A -> {
                directStreams.maxWithOrNull(
                    compareBy<AudioStream> {
                        val format = it.format
                        when {
                            format == MediaFormat.M4A || it.codec?.contains("mp4a", true) == true -> 3
                            format == MediaFormat.WEBMA_OPUS -> 2
                            else -> 1
                        }
                    }.thenBy { if (it.averageBitrate <= 160) it.averageBitrate else 160 - (it.averageBitrate - 160) }
                )
            }
            AudioQualityPreference.DATA_SAVER -> {
                directStreams
                    .filter { it.averageBitrate in 1..96 }
                    .maxByOrNull { it.averageBitrate }
                    ?: directStreams.minByOrNull { it.averageBitrate.takeIf { b -> b > 0 } ?: Int.MAX_VALUE }
            }
        }
    }

    private fun mapCodecLabel(stream: AudioStream): String {
        val codec = stream.codec.orEmpty().lowercase()
        return when {
            stream.format == MediaFormat.WEBMA_OPUS || codec.contains("opus") -> "OPUS"
            stream.format == MediaFormat.M4A || codec.contains("mp4a") || codec.contains("aac") -> "M4A"
            stream.format == MediaFormat.WEBMA || codec.contains("vorbis") -> "OGG"
            else -> stream.format?.name ?: "AUDIO"
        }
    }

    companion object {
        private const val STREAM_TTL_MS = 4L * 60L * 60L * 1000L // 4 hours
    }
}
