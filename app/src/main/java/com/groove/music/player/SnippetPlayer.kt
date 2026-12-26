package com.groove.music.player

import android.content.Context
import android.net.Uri
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.groove.music.data.remote.stream.NewPipeStreamResolver
import com.groove.music.domain.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/** About fifteen seconds of a song: enough to start on while the rest arrives. */
private const val FIRST_BYTES = 280_000L

/**
 * A second, small player for parts of songs: lyric clips in chats and the Hooks feed. It never
 * touches the queue; the main player is paused while a part plays, and starting the main player
 * stops the part. Hooks can play a music video's picture with its sound.
 *
 * It keeps two players: the one you hear, and a standby that already holds the next hook, buffered
 * at its start with the first video frame drawn, so swiping to it starts at once.
 */
@OptIn(UnstableApi::class)
@Singleton
class SnippetPlayer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cacheManager: PlayerCacheManager,
    private val resolver: NewPipeStreamResolver,
    private val playback: PlaybackController,
) {
    data class State(
        val key: String? = null,
        val trackId: String? = null,
        val startMs: Long = 0,
        val endMs: Long = 0,
        val positionMs: Long = 0,
        val playing: Boolean = false,
        val loading: Boolean = false,
        val hasVideo: Boolean = false,
        /** Set when the part played to its end (not stopped). */
        val finishedKey: String? = null,
        val error: String? = null,
    )

    private data class Request(val key: String, val track: Track, val startMs: Long, val endMs: Long, val videoHeight: Int?)

    private inner class Slot {
        var player: ExoPlayer? = null
        var request: Request? = null
        var ready = false
        var hasVideo = false
        var retried = false
        var job: Job? = null
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Hooks whose video has drawn its first frame (so the picture can replace the artwork). */
    private val _framed = MutableStateFlow<Set<String>>(emptySet())
    val framed: StateFlow<Set<String>> = _framed.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + com.groove.music.Guard.handler)
    private val slots = arrayOf(Slot(), Slot())
    private var active = slots[0]
    private fun standby() = if (active === slots[0]) slots[1] else slots[0]
    private var onEnd: (() -> Unit)? = null
    private var tickJob: Job? = null
    private val views = HashMap<String, TextureView>()
    private val videoUrls = HashMap<String, Pair<String, Long>>()

    init {
        // Starting the main player stops a part.
        scope.launch {
            playback.playerState.map { it.isPlaying }.distinctUntilChanged().collect { mainPlaying ->
                if (mainPlaying && _state.value.playing) stop()
            }
        }
    }

    private fun exo(slot: Slot): ExoPlayer = slot.player ?: ExoPlayer.Builder(context)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false)
        // Start as soon as a little is buffered: a hook is short, and the next one is already waiting.
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(8_000, 30_000, 700, 1_500).build())
        .build()
        .also { p ->
            p.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) {
                        slot.ready = true
                        if (slot === active && slot.request?.key == _state.value.key) {
                            _state.update { it.copy(loading = false) }
                        }
                    }
                    if (slot !== active) return
                    val minPos = (slot.request?.startMs ?: 0L) - 2_000L
                    if (state == Player.STATE_ENDED && slot.ready && p.currentPosition >= minPos) finish()
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (slot === active && slot.request?.key == _state.value.key) {
                        _state.update { it.copy(playing = isPlaying, loading = if (isPlaying) false else it.loading) }
                    }
                }

                override fun onRenderedFirstFrame() {
                    slot.request?.key?.let { k -> _framed.update { it + k } }
                }

                override fun onPlayerError(error: PlaybackException) {
                    val r = slot.request ?: return
                    // Video streams fail range seeks or expire more often than audio: drop video first and play the hook cleanly.
                    if (slot.hasVideo && r.videoHeight != null) {
                        resolver.invalidateVideo(r.track.id)
                        val audioOnly = r.copy(videoHeight = null)
                        slot.hasVideo = false
                        slot.ready = false
                        slot.request = audioOnly
                        if (slot === active) _state.update { it.copy(loading = true, hasVideo = false, error = null) }
                        slot.job = scope.launch {
                            warm(audioOnly.track, audioOnly.endMs)
                            if (slot.request == audioOnly) load(slot, audioOnly, autoplay = slot === active)
                        }
                        return
                    }
                    if (!slot.retried) {
                        slot.retried = true
                        slot.ready = false
                        resolver.invalidate(r.track.id)
                        if (slot === active) _state.update { it.copy(loading = true, error = null) }
                        slot.job = scope.launch {
                            warm(r.track, r.endMs)
                            if (slot.request == r) load(slot, r, autoplay = slot === active)
                        }
                    } else if (slot === active) {
                        // Never auto-skip away from a hook on error: show Retry cleanly in UI.
                        _state.update { it.copy(loading = false, playing = false, error = "Couldn’t load this part") }
                    } else {
                        clear(slot)
                    }
                }
            })
            slot.player = p
        }

    /** Cached Chrome-UA video player for MusicVideoStage on PlayerScreen. */
    fun createVideoPlayer(): ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(cacheManager.createVideoCacheDataSourceFactory()))
        .build()

    /** A music video's picture stream (no sound), remembered for a few hours. */
    suspend fun videoOnlyUrl(videoId: String, maxHeight: Int = 360): String? {
        val k = "$videoId@$maxHeight"
        videoUrls[k]?.let { (url, at) -> if (System.currentTimeMillis() - at < 3 * 3600_000L) return url }
        val url = resolver.resolveVideoOnly(videoId, maxHeight).getOrNull() ?: return null
        videoUrls[k] = url to System.currentTimeMillis()
        return url
    }

    /** Draw this hook's video on [view] (whichever player holds it, now or later). */
    fun bindVideo(key: String, view: TextureView) {
        views[key] = view
        slots.firstOrNull { it.request?.key == key }?.player?.setVideoTextureView(view)
    }

    fun unbindVideo(key: String, view: TextureView) {
        if (views[key] === view) views.remove(key)
        slots.forEach { it.player?.clearVideoTextureView(view) }
        _framed.update { it - key }
    }

    fun play(key: String, track: Track, startMs: Long, endMs: Long, videoHeight: Int? = null, onEnd: (() -> Unit)? = null) {
        tickJob?.cancel()
        this.onEnd = onEnd
        playback.pause()
        val r = Request(key, track, startMs, endMs, videoHeight)
        val waiting = slots.firstOrNull { it.request?.key == key }
        if (waiting != null) {
            // Already buffered by preload (or still getting ready): switch to it.
            if (waiting !== active) {
                clear(active)
                active = waiting
            }
            _state.value = State(key = key, trackId = track.id, startMs = startMs, endMs = endMs, positionMs = startMs, loading = !waiting.ready || waiting.player?.playbackState != Player.STATE_READY, hasVideo = waiting.hasVideo)
            if (waiting.ready) begin(waiting, waiting.request ?: r)
            return
        }
        clear(active)
        val slot = active
        slot.request = r
        _state.value = State(key = key, trackId = track.id, startMs = startMs, endMs = endMs, positionMs = startMs, loading = true)
        slot.job = scope.launch { load(slot, r, autoplay = true) }
    }

    /** Gets the next hook ready on the standby player: buffered at its start, video frame drawn. */
    fun preload(key: String, track: Track, startMs: Long, endMs: Long, videoHeight: Int? = null) {
        if (slots.any { it.request?.key == key }) return
        val slot = standby()
        clear(slot)
        val r = Request(key, track, startMs, endMs, videoHeight)
        slot.request = r
        slot.job = scope.launch { load(slot, r, autoplay = false) }
    }

    /** For hooks further ahead (and startup preload): resolve streams and read bounded prefix bytes into cache without touching the player. */
    fun prefetch(track: Track, videoHeight: Int?, endMs: Long = 90_000L, warmVideoPrefix: Boolean = false) {
        scope.launch {
            val (_, resolvedVideoUrl) = if (videoHeight != null) {
                runCatching { resolver.resolveAudioAndVideo(track.id, videoHeight) }.getOrElse { null to null }
            } else {
                runCatching { resolver.resolveStream(track.id) }
                null to null
            }
            warm(track, endMs)
            if (warmVideoPrefix && resolvedVideoUrl != null && videoHeight != null) {
                val videoKey = "vid_${track.id}_$videoHeight"
                val vidBytes = ((endMs + 10_000L).coerceAtLeast(30_000L) * 90L).coerceIn(1_500_000L, 4_500_000L)
                warmVideo(resolvedVideoUrl, videoKey, vidBytes)
            }
        }
    }

    /** A song you'll probably press next: its address and first seconds, so it starts at once. */
    suspend fun begin(trackId: String) {
        resolver.resolveStream(trackId).getOrThrow()
        read(trackId, FIRST_BYTES)
    }

    private suspend fun load(slot: Slot, r: Request, autoplay: Boolean) {
        // Resolve audio + video in one YouTube fetch whenever video is requested.
        val (_, resolvedVideoUrl) = if (r.videoHeight != null) {
            runCatching { resolver.resolveAudioAndVideo(r.track.id, r.videoHeight) }.getOrElse { null to null }
        } else {
            runCatching { resolver.resolveStream(r.track.id) }
            null to null
        }
        if (slot.request != r) return

        // YouTube requires sequential reads from byte 0 before seeking into the middle of a stream.
        if (r.startMs > 4_000L) {
            warm(r.track, r.endMs)
        }
        if (slot.request != r) return

        val audio = ProgressiveMediaSource.Factory(cacheManager.createCacheDataSourceFactory())
            .createMediaSource(MediaItem.fromUri("groove://track/${r.track.id}"))
        var source: MediaSource = audio
        var hasVideo = false
        val videoUrl = resolvedVideoUrl ?: if (r.videoHeight != null) runCatching { videoOnlyUrl(r.track.id, r.videoHeight) }.getOrNull() else null
        if (videoUrl != null) {
            val videoKey = "vid_${r.track.id}_${r.videoHeight ?: 360}"
            if (r.startMs > 4_000L) {
                val vidBytes = ((r.endMs + 10_000L).coerceAtLeast(30_000L) * 90L).coerceIn(1_500_000L, 6_000_000L)
                // Bound wait when playing live so video latency never stalls audio start.
                if (autoplay) withTimeoutOrNull(2_500L) { warmVideo(videoUrl, videoKey, vidBytes) }
                else warmVideo(videoUrl, videoKey, vidBytes)
            }
            if (slot.request != r) return
            val videoItem = MediaItem.Builder().setUri(Uri.parse(videoUrl)).setCustomCacheKey(videoKey).build()
            val video = ProgressiveMediaSource.Factory(cacheManager.createVideoCacheDataSourceFactory())
                .createMediaSource(videoItem)
            source = MergingMediaSource(true, audio, video)
            hasVideo = true
        }
        if (slot.request != r) return
        val p = exo(slot)
        views[r.key]?.let { p.setVideoTextureView(it) } ?: p.clearVideoSurface()
        p.volume = 0f
        p.playWhenReady = autoplay
        p.setMediaSource(source)
        p.prepare()
        p.seekTo(r.startMs)
        slot.hasVideo = hasVideo
        if (slot === active && _state.value.key == r.key) {
            _state.update { it.copy(hasVideo = hasVideo) }
            if (autoplay) tick(slot, r)
        }
    }

    private fun begin(slot: Slot, r: Request) {
        val p = exo(slot)
        if (abs(p.currentPosition - r.startMs) > 1_500 || p.playbackState == Player.STATE_ENDED) p.seekTo(r.startMs)
        p.volume = 0f
        p.playWhenReady = true
        tick(slot, r)
    }

    private fun tick(slot: Slot, r: Request) {
        tickJob?.cancel()
        tickJob = scope.launch {
            val fade = 600f
            while (isActive) {
                if (slot !== active) break
                val p = slot.player ?: break
                if (p.playbackState == Player.STATE_READY && p.isPlaying) {
                    val pos = p.currentPosition
                    val fromStart = (pos - r.startMs) / fade
                    val toEnd = (r.endMs - pos) / fade
                    p.volume = minOf(1f, maxOf(0f, minOf(fromStart + 0.15f, toEnd)))
                    if (pos >= r.endMs) {
                        finish()
                        break
                    }
                    _state.update { it.copy(positionMs = pos, loading = false) }
                }
                delay(80)
            }
        }
    }

    private fun finish() {
        val key = _state.value.key ?: return
        tickJob?.cancel()
        active.player?.pause()
        _state.update { it.copy(playing = false, positionMs = it.endMs, finishedKey = key) }
        val cb = onEnd
        onEnd = null
        cb?.invoke()
    }

    fun pause() {
        active.player?.pause()
    }

    fun resume() {
        val r = active.request ?: return
        val p = active.player ?: return
        playback.pause()
        if (p.currentPosition >= r.endMs - 200) p.seekTo(r.startMs)
        _state.update { it.copy(finishedKey = null) }
        p.play()
        tick(active, r)
    }

    fun replay() {
        val r = active.request ?: return
        active.player?.seekTo(r.startMs)
        resume()
    }

    fun retry() {
        val r = active.request ?: return
        active.job?.cancel()
        active.retried = false
        active.ready = false
        _state.update { it.copy(loading = true, error = null) }
        active.job = scope.launch { load(active, r, autoplay = true) }
    }

    fun stop() {
        tickJob?.cancel()
        onEnd = null
        slots.forEach { clear(it) }
        _state.value = State()
        _framed.value = emptySet()
    }

    private fun clear(slot: Slot) {
        slot.job?.cancel()
        slot.request?.key?.let { k -> _framed.update { it - k } }
        slot.request = null
        slot.ready = false
        slot.hasVideo = false
        slot.retried = false
        slot.player?.let { p ->
            p.playWhenReady = false
            p.stop()
            p.clearMediaItems()
        }
    }

    /**
     * Reads only the leading audio bytes needed to cover [endMs] (1.2–4.2 MB) into cache from byte 0
     * so seeking to a hook's startMs works locally instead of hitting YouTube's range block or
     * waiting to download the whole song.
     */
    suspend fun warm(track: Track, endMs: Long = 90_000L) = withContext(Dispatchers.IO) {
        val maxBytes = ((endMs + 10_000L).coerceAtLeast(30_000L) * 28L).coerceIn(1_200_000L, 4_200_000L)
        read(track.id, maxBytes)
    }

    /** Reads the start of a song into the cache. */
    private suspend fun read(trackId: String, bytes: Long) = withContext(Dispatchers.IO) {
        runCatching {
            val ds = cacheManager.createCacheDataSourceFactory().createDataSource() as CacheDataSource
            val spec = DataSpec.Builder()
                .setUri(Uri.parse("groove://track/$trackId"))
                .setPosition(0L)
                .setLength(bytes)
                .setKey("track_$trackId")
                .build()
            CacheWriter(ds, spec, null, null).cache()
        }
        Unit
    }

    private suspend fun warmVideo(url: String, cacheKey: String, maxBytes: Long) = withContext(Dispatchers.IO) {
        runCatching {
            val ds = cacheManager.createVideoCacheDataSourceFactory().createDataSource() as CacheDataSource
            val spec = DataSpec.Builder()
                .setUri(Uri.parse(url))
                .setPosition(0L)
                .setLength(maxBytes)
                .setKey(cacheKey)
                .build()
            CacheWriter(ds, spec, null, null).cache()
        }
        Unit
    }
}
