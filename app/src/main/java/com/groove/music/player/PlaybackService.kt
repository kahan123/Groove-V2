package com.groove.music.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.groove.music.MainActivity
import com.groove.music.R
import com.groove.music.data.local.prefs.UserPreferencesDataStore
import com.groove.music.domain.model.AudioFxSettings
import com.groove.music.domain.model.Track
import com.groove.music.domain.usecase.DurationParser
import com.groove.music.domain.repository.LibraryRepository
import com.groove.music.domain.repository.StreamResolver
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(UnstableApi::class)
@AndroidEntryPoint
class PlaybackService : MediaLibraryService() {

    @Inject lateinit var cacheManager: PlayerCacheManager
    @Inject lateinit var streamResolver: StreamResolver
    @Inject lateinit var preferencesDataStore: UserPreferencesDataStore
    @Inject lateinit var audioFxEngine: AudioFxEngine
    @Inject lateinit var libraryRepository: LibraryRepository
    @Inject lateinit var voicePlayResolver: VoicePlayResolver
    @Inject lateinit var playbackController: PlaybackController
    @Inject lateinit var songMaps: SongMaps
    @Inject lateinit var downloads: DownloadQueue

    private val pcmProcessorA = GroovePcmAudioProcessor()
    private val pcmProcessorB = GroovePcmAudioProcessor()

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + com.groove.music.Guard.handler)

    private lateinit var playerA: ExoPlayer
    private lateinit var playerB: ExoPlayer
    private lateinit var activePlayer: ExoPlayer
    private lateinit var standbyPlayer: ExoPlayer

    private var mediaLibrarySession: MediaLibrarySession? = null
    private var currentAudioFx = AudioFxSettings()
    private var visualizerEnabled: Boolean = true
    private var crossfadeSeconds: Int = 4
    private var saveLiked = false
    private var crossfadeMonitorJob: Job? = null
    private var djMix = true

    /** Listening in a room, and stopping when this song ends: no running into the next one. */
    private var together = false
    private var stopAtEnd = false

    /** The sleep timer's fade, on top of whatever a mix is doing. */
    private var master = 1f
    private var glideJob: Job? = null

    /** The next song, being made ready while this one plays. */
    private class Ahead(val key: String) {
        var asked = false
        var job: Job? = null
        var answered = false
        var plan: MixPlan? = null
        var loaded = false
    }
    private var ahead: Ahead? = null

    /** Two songs playing at once, one on its way out. */
    private class HandOver(val plan: MixPlan, val nextId: String, val out: ExoPlayer, val inc: ExoPlayer) {
        var promoted = false
        var since = 0L
        val offs = ArrayList<Double>()
        var rounds = 0
        var nudgedUntil = 0L
    }
    private var handOver: HandOver? = null
    private fun ears(p: ExoPlayer) = if (p === playerA) pcmProcessorA else pcmProcessorB
    private var retriedTrackId: String? = null
    private var retries = 0

    /** Songs in a row that couldn't be played. */
    private var fails = 0

    /** The connection dropped mid-song; it carries on from the same second when it's back. */
    private var waitingForNetwork = false
    private val networkBack = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) {
            serviceScope.launch {
                if (!waitingForNetwork) return@launch
                waitingForNetwork = false
                activePlayer.prepare()
                activePlayer.play()
            }
        }
    }

    private fun isOnline(): Boolean {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private val activePlayerListener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            audioFxEngine.attachToSession(audioSessionId, currentAudioFx, visualizerEnabled)
        }

        override fun onPlayerError(error: PlaybackException) {
            val currentItem = activePlayer.currentMediaItem ?: return
            val trackId = currentItem.mediaId
            val cause = error.cause
            val isHttpExpired = cause is HttpDataSource.InvalidResponseCodeException &&
                (cause.responseCode == 403 || cause.responseCode == 410)

            val local = trackId.startsWith("local_")
            val resumePosition = activePlayer.currentPosition.coerceAtLeast(0L)
            if (resumePosition > 10_000L) fails = 0
            if (!local && !isOnline()) {
                waitingForNetwork = true
                return
            }
            // Neither this song nor the next one would work now, so the queue stays where it is.
            if (!local && streamResolver.resting() != null) return
            if (retriedTrackId != trackId) {
                retriedTrackId = trackId
                retries = 0
            }
            // YouTube sometimes hands out a link that stops part-way; a fresh one nearly always works.
            // But a song that's refused every time must not be tried for ever.
            if (!local && ++retries <= (if (isHttpExpired) 6 else 2)) {
                streamResolver.invalidate(trackId)
                serviceScope.launch {
                    if (retries > 1) kotlinx.coroutines.delay(400L * (retries - 1))
                    streamResolver.resolveStream(trackId, forceRefresh = true)
                    // You may have moved on while it was being fetched.
                    if (activePlayer.currentMediaItem?.mediaId != trackId) return@launch
                    val idx = activePlayer.currentMediaItemIndex
                    val scheme = currentItem.localConfiguration?.uri?.scheme
                    if (scheme != "groove" && idx >= 0) {
                        val fallbackItem = currentItem.buildUpon()
                            .setUri("groove://track/$trackId")
                            .build()
                        activePlayer.replaceMediaItem(idx, fallbackItem)
                    }
                    activePlayer.seekTo(idx.coerceAtLeast(0), resumePosition)
                    activePlayer.prepare()
                    activePlayer.play()
                }
            } else if (!local && streamResolver.isGone(trackId) && repairing != trackId) {
                repairing = trackId
                serviceScope.launch {
                    val found = runCatching { playbackController.repair(trackId) }.getOrDefault(false)
                    if (found) {
                        activePlayer.prepare()
                        activePlayer.play()
                    } else if (activePlayer.currentMediaItem?.mediaId == trackId) nextAfterFailure()
                }
            } else nextAfterFailure()
        }

        private var repairing: String? = null

        private fun nextAfterFailure() {
            if (++fails < 3 && activePlayer.hasNextMediaItem()) {
                activePlayer.seekToNextMediaItem()
                activePlayer.prepare()
                activePlayer.play()
            } else {
                // Three in a row isn't the songs: stop instead of running through the whole queue.
                fails = 0
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            retriedTrackId = null
            publishWidgetUpdate()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                // After being swiped away the effects were let go; the same player comes back without them.
                if (!audioFxEngine.isOn(activePlayer.audioSessionId)) audioFxEngine.attachToSession(activePlayer.audioSessionId, currentAudioFx, visualizerEnabled)
                startCrossfadeMonitor()
            } else if (handOver == null) {
                crossfadeMonitorJob?.cancel()
            } // otherwise the monitor sees why, and lets go of the other song
            publishWidgetUpdate()
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        runCatching { getSystemService(android.net.ConnectivityManager::class.java)?.registerDefaultNetworkCallback(networkBack) }

        val dataSourceFactory = cacheManager.createCacheDataSourceFactory()
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

        playerA = buildExoPlayer(mediaSourceFactory, handleFocus = true, pcmProcessor = pcmProcessorA)
        playerB = buildExoPlayer(mediaSourceFactory, handleFocus = false, pcmProcessor = pcmProcessorB)

        activePlayer = playerA
        standbyPlayer = playerB
        activePlayer.addListener(activePlayerListener)

        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        mediaLibrarySession = MediaLibrarySession.Builder(this, activePlayer, LibrarySessionCallback())
            .setSessionActivity(sessionActivityPendingIntent)
            .build()

        // A heart beside the play button, in the notification and on the lock screen.
        serviceScope.launch {
            playbackController.playerState.map { s -> s.currentTrack?.let { it.id to it.isLiked } }.distinctUntilChanged().collect { now ->
                mediaLibrarySession?.setMediaButtonPreferences(if (now == null) emptyList() else listOf(heart(now.second)))
            }
        }
        serviceScope.launch {
            var speedWas: Pair<Float, Float>? = null
            preferencesDataStore.userSettings.collect { settings ->
                djMix = settings.djMix
                saveLiked = settings.autoCacheLikedWifi
                crossfadeSeconds = settings.crossfadeSeconds
                currentAudioFx = settings.audioFx
                visualizerEnabled = settings.liveVisualizerEnabled
                listOf(pcmProcessorA, pcmProcessorB).forEach { proc ->
                    val on = settings.audioFx.enabled
                    proc.vocalReduceEnabled = on && settings.audioFx.vocalReduceEnabled
                    proc.spatialOrbitEnabled = on && settings.audioFx.spatialOrbitEnabled
                    proc.spatialOrbitRateHz = settings.audioFx.spatialOrbitRateHz
                    proc.stereoWidth = if (on) settings.audioFx.stereoWidth else 1f
                }
                val params = PlaybackParameters(
                    settings.audioFx.playbackSpeed.coerceIn(0.5f, 2.0f),
                    settings.audioFx.playbackPitch.coerceIn(0.75f, 1.5f),
                )
                // Only when you changed it: a room or a mix may be holding its own speed.
                if (speedWas != params.speed to params.pitch) {
                    speedWas = params.speed to params.pitch
                    glideJob?.cancel()
                    activePlayer.playbackParameters = params
                    standbyPlayer.playbackParameters = params
                }
                activePlayer.skipSilenceEnabled = settings.skipSilenceEnabled
                standbyPlayer.skipSilenceEnabled = settings.skipSilenceEnabled
                audioFxEngine.attachToSession(activePlayer.audioSessionId, settings.audioFx, visualizerEnabled)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_WIDGET_NEXT -> playbackController.skipToNext()
            ACTION_WIDGET_PREV -> playbackController.skipToPrevious()
            Intent.ACTION_MEDIA_BUTTON -> keepPromise()
        }
        return super.onStartCommand(intent, flags, startId)
    }

    /**
     * Woken by a play button, Groove has a few seconds to start playing or Android closes it. In the middle of a call,
     * or with a song that can't be fetched, it won't start; then the promise is kept with a notification that goes again.
     */
    private fun keepPromise() {
        if (isPlaybackOngoing()) return
        serviceScope.launch {
            delay(3_500L)
            if (isPlaybackOngoing()) return@launch
            com.groove.music.Guard.quietly {
                val note = androidx.core.app.NotificationCompat.Builder(this@PlaybackService, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_groove_notification).setContentTitle("Getting your song").setSilent(true).build()
                androidx.core.app.ServiceCompat.startForeground(this@PlaybackService, 4409, note, if (Build.VERSION.SDK_INT >= 29) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0)
            }
            delay(8_000L)
            if (!isPlaybackOngoing()) androidx.core.app.ServiceCompat.stopForeground(this@PlaybackService, androidx.core.app.ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
    }

    private fun heart(liked: Boolean): CommandButton =
        CommandButton.Builder(if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
            .setDisplayName(if (liked) "Liked" else "Like")
            .setSessionCommand(SessionCommand(CMD_LIKE, Bundle.EMPTY))
            .build()

    private fun publishWidgetUpdate() {
        hasSongs = activePlayer.mediaItemCount > 0
        val meta = activePlayer.currentMediaItem?.mediaMetadata
        val title = meta?.title?.toString()?.takeIf { it.isNotBlank() } ?: "Groove"
        val artist = meta?.artist?.toString()?.takeIf { it.isNotBlank() } ?: "Tap to pick a song"
        val artwork = meta?.artworkUri?.toString()
        GrooveWidgetProvider.updateFromPlayback(
            context = this,
            title = title,
            artist = artist,
            artworkUrl = artwork,
            isPlaying = activePlayer.isPlaying,
        )
    }

    private fun buildExoPlayer(
        mediaSourceFactory: DefaultMediaSourceFactory,
        handleFocus: Boolean,
        pcmProcessor: GroovePcmAudioProcessor,
    ): ExoPlayer {
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(pcmProcessor))
                    .build()
            }
        }

        return ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, handleFocus)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }

    private fun startCrossfadeMonitor() {
        if (crossfadeMonitorJob?.isActive == true) return
        crossfadeMonitorJob = serviceScope.launch {
            while (isActive) {
                val live = handOver
                if (live != null) {
                    delay(30L)
                    if (handOver === live) mixOn(live)
                } else {
                    delay(120L)
                    if (!activePlayer.isPlaying) break
                    lookAhead()
                }
            }
        }
    }

    private fun MediaItem.sameAlbumAs(other: MediaItem): Boolean {
        val a = mediaMetadata.albumTitle?.toString()?.trim().orEmpty()
        return a.isNotEmpty() && a.equals(other.mediaMetadata.albumTitle?.toString()?.trim(), ignoreCase = true) && mediaMetadata.artist?.toString() == other.mediaMetadata.artist?.toString()
    }

    /** While a song plays: works out how it will hand over to the next, loads that one, and starts it on time. */
    private fun lookAhead() {
        val p = activePlayer
        val next = p.nextMediaItemIndex
        val length = p.duration
        val here = p.currentMediaItem
        if (!p.isPlaying || together || stopAtEnd || p.repeatMode == Player.REPEAT_MODE_ONE || next == C.INDEX_UNSET || length == C.TIME_UNSET || length < 20_000L || here == null) return
        val item = p.getMediaItemAt(next)
        val fadeMs = crossfadeSeconds * 1000L
        // Albums run on as they were made; and music videos keep their own endings.
        if ((!djMix && fadeMs <= 0L) || here.sameAlbumAs(item) || playbackController.videoMode.value || item.mediaId == here.mediaId) return
        val key = "${here.mediaId}>${item.mediaId}"
        val a = ahead?.takeIf { it.key == key } ?: Ahead(key).also {
            ahead?.job?.cancel()
            ahead = it
            standbyPlayer.stop()
            standbyPlayer.clearMediaItems()
        }
        val pos = p.currentPosition
        val left = length - pos
        if (djMix && !a.asked && (pos > 9_000L || left < 25_000L)) {
            a.asked = true
            a.job = serviceScope.launch {
                val out = songMaps.of(here)
                val inc = if (out != null) songMaps.of(item) else null
                // A song that turned out shorter or longer than it says isn't one to plan with.
                if (out != null && inc != null && kotlin.math.abs(out.durationMs - length) < 1_500) a.plan = MixPlan.between(out, inc)
                a.answered = true
            }
        }
        val plan = a.plan ?: if (fadeMs > 0L && (!djMix || a.answered || left < fadeMs + 3_000L)) MixPlan.fade(length, fadeMs) else return
        val toStart = plan.startMs - pos
        if (!a.loaded && toStart < 20_000) {
            a.loaded = true
            standbyPlayer.volume = 0f
            standbyPlayer.playWhenReady = false
            standbyPlayer.setMediaItem(item, plan.inMs.toLong())
            standbyPlayer.prepare()
        }
        if (!a.loaded || standbyPlayer.playbackState != Player.STATE_READY) return
        val base = currentAudioFx.playbackSpeed.coerceIn(0.5f, 2f)
        // Starts a moment early and silent, so it's on the beat by the time it's heard.
        if (toStart > 1_100 * base || -toStart > plan.lengthMs * 0.4) return
        val want = plan.inMs + (pos + 90 * base - plan.startMs) * plan.rate
        if (want < 0) return
        ears(standbyPlayer).apply { bassCut = 0f; lowCutHz = 0f }
        standbyPlayer.playbackParameters = PlaybackParameters((base * plan.rate).toFloat().coerceIn(0.4f, 2.2f), currentAudioFx.playbackPitch.coerceIn(0.75f, 1.5f))
        standbyPlayer.seekTo(want.toLong())
        standbyPlayer.play()
        // If the timing is ever off, this song stops at its end instead of starting the next one twice.
        p.pauseAtEndOfMediaItems = true
        handOver = HandOver(plan, item.mediaId, p, standbyPlayer)
        if (plan.kind == MixPlan.Kind.BEAT) playbackController.setMixNote(plan.note)
    }

    private fun mixOn(live: HandOver) {
        val (plan, out, inc) = Triple(live.plan, live.out, live.inc)
        val ended = out.playbackState == Player.STATE_ENDED || (out.duration > 0 && out.currentPosition >= out.duration - 30)
        if (!live.promoted) {
            val next = out.nextMediaItemIndex
            // Paused, or something else comes next now: as if it never happened.
            if ((!out.playWhenReady && !ended) || next == C.INDEX_UNSET || out.getMediaItemAt(next).mediaId != live.nextId || inc.playerError != null) return dropHandOver()
        } else if (!inc.playWhenReady) return finishHandOver(live)
        val pos = out.currentPosition.toDouble()
        val k = if (ended) 1.0 else (pos - plan.startMs) / plan.lengthMs
        val base = currentAudioFx.playbackSpeed.coerceIn(0.5f, 2f)

        if (plan.kind == MixPlan.Kind.BEAT && inc.isPlaying && !ended && live.rounds < 4) {
            // Holds the new beat on the old one: listens for a moment, then runs a little faster or slower.
            val now = android.os.SystemClock.elapsedRealtime()
            if (live.since == 0L) live.since = now
            if (now >= live.nudgedUntil && now - live.since > 220L) {
                if (live.nudgedUntil > 0L) {
                    inc.playbackParameters = PlaybackParameters((base * plan.rate).toFloat(), inc.playbackParameters.pitch)
                    live.nudgedUntil = 0L
                    live.since = now
                    live.offs.clear()
                } else {
                    live.offs.add(inc.currentPosition - (plan.inMs + (pos - plan.startMs) * plan.rate))
                    if (live.offs.size >= 6) {
                        val off = live.offs.average()
                        live.offs.clear()
                        live.rounds++
                        if (kotlin.math.abs(off) > 14) {
                            val most = if (k < 0.03) 0.15 else 0.03
                            val by = (-off / 600).coerceIn(-most, most)
                            inc.playbackParameters = PlaybackParameters((base * plan.rate * (1 + by)).toFloat().coerceIn(0.4f, 2.2f), inc.playbackParameters.pitch)
                            live.nudgedUntil = now + (kotlin.math.abs(off / by) / base).toLong().coerceIn(120L, 2_500L)
                        }
                    }
                }
            }
        }

        val (o, i) = plan.at(k)
        out.volume = (o.gain * master).coerceIn(0f, 1f)
        inc.volume = (i.gain * master).coerceIn(0f, 1f)
        // The tone is set on sound that's heard a moment later, so it goes in a moment later too.
        val (ot, it2) = plan.at(k - 350.0 / plan.lengthMs)
        ears(out).apply { bassCut = ot.bassCut; lowCutHz = ot.lowCutHz }
        ears(inc).apply { bassCut = it2.bassCut; lowCutHz = it2.lowCutHz }

        if (!live.promoted && (k >= 0.5 || ended)) promote(live)
        if (k >= 1.0) finishHandOver(live)
    }

    /** Halfway through, the new song becomes the one you see and control. */
    private fun promote(live: HandOver) {
        live.promoted = true
        val (out, inc) = live.out to live.inc
        val next = out.nextMediaItemIndex
        val items = (0 until out.mediaItemCount).map { out.getMediaItemAt(it) }
        out.removeListener(activePlayerListener)
        if (next > 0) inc.addMediaItems(0, items.subList(0, next))
        if (next + 1 < items.size) inc.addMediaItems(items.subList(next + 1, items.size))
        inc.repeatMode = out.repeatMode
        inc.shuffleModeEnabled = out.shuffleModeEnabled
        inc.pauseAtEndOfMediaItems = stopAtEnd
        val music = AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build()
        // The old one lets go first: asking for the sound while it still holds it would pause it.
        out.setAudioAttributes(music, false)
        inc.setAudioAttributes(music, true)
        activePlayer = inc
        standbyPlayer = out
        inc.addListener(activePlayerListener)
        audioFxEngine.attachToSession(inc.audioSessionId, currentAudioFx, visualizerEnabled)
        mediaLibrarySession?.player = inc
        publishWidgetUpdate()
    }

    private fun finishHandOver(live: HandOver) {
        if (!live.promoted) promote(live)
        handOver = null
        ahead = null
        live.out.stop()
        live.out.clearMediaItems()
        settle(live.out)
        live.inc.volume = master
        ears(live.inc).apply { bassCut = 0f; lowCutHz = 0f }
        playbackController.setMixNote(null)
        // Back to its own speed, so slowly that nobody notices.
        val rate = live.plan.rate
        if (rate != 1.0) {
            glideJob?.cancel()
            glideJob = serviceScope.launch {
                for (step in 1..20) {
                    delay(500L)
                    if (activePlayer !== live.inc || together) return@launch
                    val base = currentAudioFx.playbackSpeed.coerceIn(0.5f, 2f)
                    activePlayer.playbackParameters = PlaybackParameters((base * (rate + (1 - rate) * step / 20)).toFloat(), currentAudioFx.playbackPitch.coerceIn(0.75f, 1.5f))
                }
            }
        }
    }

    private fun settle(p: ExoPlayer) {
        p.pauseAtEndOfMediaItems = p === activePlayer && stopAtEnd
        p.volume = if (p === activePlayer) master else 0f
        ears(p).apply { bassCut = 0f; lowCutHz = 0f }
    }

    /** You skipped, paused or picked something else: the song that was coming in goes, and this one is itself again. */
    private fun dropHandOver() {
        handOver = null
        ahead?.job?.cancel()
        ahead = null
        glideJob?.cancel()
        standbyPlayer.stop()
        standbyPlayer.clearMediaItems()
        settle(standbyPlayer)
        settle(activePlayer)
        activePlayer.volume = master
        if (!together) activePlayer.playbackParameters = PlaybackParameters(currentAudioFx.playbackSpeed.coerceIn(0.5f, 2f), currentAudioFx.playbackPitch.coerceIn(0.75f, 1.5f))
        playbackController.setMixNote(null)
    }

    /**
     * Android Auto & External MediaBrowser tree exposing Liked, On Repeat, Local, and Playlists.
     */
    private inner class LibrarySessionCallback : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val isSelf = controller.packageName == packageName
            val isTrustedSystem = controller.packageName in setOf(
                "com.android.systemui",
                "com.google.android.projection.gearhead",
                "com.google.android.autosdk",
                "com.android.bluetooth",
                "com.google.android.googlequicksearchbox",
            )
            if (!isSelf && !isTrustedSystem && controller.uid != android.os.Process.SYSTEM_UID) {
                return MediaSession.ConnectionResult.reject()
            }
            val commandsBuilder = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(SessionCommand(CMD_LIKE, Bundle.EMPTY))
            if (isSelf) {
                commandsBuilder
                    .add(SessionCommand(CMD_CANCEL_CROSSFADE, Bundle.EMPTY))
                    .add(SessionCommand(CMD_REFRESH_VISUALIZER, Bundle.EMPTY))
                    .add(SessionCommand(CMD_SET_VOLUME, Bundle.EMPTY))
                    .add(SessionCommand(CMD_RULES, Bundle.EMPTY))
            }
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commandsBuilder.build())
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                CMD_LIKE -> playbackController.playerState.value.currentTrack?.let { t ->
                    serviceScope.launch {
                        val (song, liked) = playbackController.toggleLike(t)
                        if (liked && saveLiked && !song.isLocal && libraryRepository.getTrackById(song.id)?.isDownloaded != true) downloads.add(listOf(song), wifi = true, quiet = true)
                    }
                }
                CMD_CANCEL_CROSSFADE -> {
                    dropHandOver()
                }
                CMD_REFRESH_VISUALIZER -> {
                    audioFxEngine.configureVisualizer(activePlayer.audioSessionId, visualizerEnabled)
                }
                CMD_SET_VOLUME -> {
                    master = args.getFloat("vol", 1f).coerceIn(0f, 1f)
                    if (handOver == null) activePlayer.volume = master
                }
                CMD_RULES -> {
                    together = args.getBoolean("together")
                    stopAtEnd = args.getBoolean("stopAtEnd")
                    if ((together || stopAtEnd) && handOver?.promoted != true) dropHandOver() else activePlayer.pauseAtEndOfMediaItems = stopAtEnd
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = MediaItem.Builder()
                .setMediaId(AUTO_ROOT)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("Groove")
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                        .build()
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch(Dispatchers.IO) {
                val items = when (parentId) {
                    AUTO_ROOT -> listOf(
                        browsableFolder(AUTO_LIKED, "Liked Songs"),
                        browsableFolder(AUTO_REPEAT, "On Repeat"),
                        browsableFolder(AUTO_PLAYLISTS, "Playlists"),
                        browsableFolder(AUTO_LOCAL, "Local Audio"),
                    )
                    AUTO_LIKED -> libraryRepository.observeLikedTracks().first().map(::trackToAutoItem)
                    AUTO_REPEAT -> libraryRepository.observeMostPlayedTracks(25).first().map(::trackToAutoItem)
                    AUTO_LOCAL -> libraryRepository.observeLocalTracks().first().map(::trackToAutoItem)
                    AUTO_PLAYLISTS -> libraryRepository.observePlaylists().first().map { pl ->
                        MediaItem.Builder()
                            .setMediaId("pl:${pl.id}")
                            .setMediaMetadata(
                                MediaMetadata.Builder()
                                    .setTitle(pl.name)
                                    .setSubtitle(DurationParser.formatCollectionSummary(pl.trackCount, pl.totalDurationMs))
                                    .setArtworkUri(pl.artworkUrl?.let(Uri::parse))
                                    .setIsBrowsable(true)
                                    .setIsPlayable(false)
                                    .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                                    .build()
                            )
                            .build()
                    }
                    else -> if (parentId.startsWith("pl:")) {
                        val plId = parentId.removePrefix("pl:")
                        libraryRepository.observePlaylistWithTracks(plId).first()?.tracks.orEmpty().map(::trackToAutoItem)
                    } else {
                        emptyList()
                    }
                }
                future.set(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
            }
            return future
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val future = SettableFuture.create<LibraryResult<MediaItem>>()
            serviceScope.launch(Dispatchers.IO) {
                val allKnown = (
                    libraryRepository.observeLikedTracks().first() +
                        libraryRepository.observeLocalTracks().first() +
                        libraryRepository.observeRecentHistory(30).first()
                    ).distinctBy { it.id }
                val match = allKnown.firstOrNull { it.id == mediaId }
                if (match != null) {
                    future.set(LibraryResult.ofItem(trackToAutoItem(match), null))
                } else {
                    future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
                }
            }
            return future
        }

        /**
         * "Hey Google, play X on Groove" through the media session (Assistant, Android Auto, watches):
         * a search request instead of a song. Groove finds what to play and takes on the queue.
         */
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val request = mediaItems.singleOrNull()
            val search = request?.requestMetadata?.searchQuery
            if (request == null || search == null || request.localConfiguration != null) {
                return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
            }
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            serviceScope.launch {
                val player = mediaSession.player
                val plan = runCatching {
                    voicePlayResolver.resolve(VoiceRequest.from(search, request.requestMetadata.extras), somethingLoaded = player.mediaItemCount > 0)
                }.getOrElse { VoicePlan.Nothing(it.message ?: "Couldn't find that") }
                when (plan) {
                    VoicePlan.Resume -> {
                        // Keep what's loaded; just carry on.
                        player.play()
                        future.setException(IllegalStateException("Resumed the current queue"))
                    }
                    is VoicePlan.Song -> future.set(MediaSession.MediaItemsWithStartPosition(playbackController.adoptVoiceQueue(listOf(plan.track), false), 0, 0L))
                    is VoicePlan.Queue -> future.set(MediaSession.MediaItemsWithStartPosition(playbackController.adoptVoiceQueue(plan.tracks, plan.shuffle), 0, 0L))
                    is VoicePlan.Nothing -> future.setException(IllegalArgumentException(plan.message))
                }
            }
            return future
        }

        /** Play pressed on the widget, the headphones or the lock screen while Groove was closed. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            serviceScope.launch {
                val left = runCatching { playbackController.leftPlaying() }.getOrNull()
                if (left == null) future.setException(IllegalStateException("Nothing was playing"))
                else future.set(MediaSession.MediaItemsWithStartPosition(left.first, left.second, left.third))
            }
            return future
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val updated = mediaItems.map { item ->
                if (item.localConfiguration != null) {
                    item
                } else {
                    item.buildUpon().setUri("groove://track/${item.mediaId}").build()
                }
            }.toMutableList()
            return Futures.immediateFuture(updated)
        }
    }

    private fun browsableFolder(id: String, title: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .build()
            )
            .build()

    private fun trackToAutoItem(track: Track): MediaItem =
        MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(track.playbackUri)
            .setCustomCacheKey(track.cacheKey)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album)
                    .setArtworkUri(track.artworkUrl?.let(Uri::parse))
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build()
            )
            .build()

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaLibrarySession

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping Groove away from recents should not stop music that is playing.
        if (activePlayer.playWhenReady && activePlayer.mediaItemCount > 0 && activePlayer.playbackState != Player.STATE_ENDED) {
            super.onTaskRemoved(rootIntent)
            return
        }
        crossfadeMonitorJob?.cancel()
        dropHandOver()
        audioFxEngine.release()
        runCatching {
            playerA.playWhenReady = false
            playerA.stop()
            playerA.clearMediaItems()
            playerB.playWhenReady = false
            playerB.stop()
            playerB.clearMediaItems()
        }
        hasSongs = false
        @Suppress("DEPRECATION")
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        hasSongs = false
        runCatching { getSystemService(android.net.ConnectivityManager::class.java)?.unregisterNetworkCallback(networkBack) }
        crossfadeMonitorJob?.cancel()
        ahead?.job?.cancel()
        handOver = null
        serviceScope.cancel()
        audioFxEngine.release()
        mediaLibrarySession?.run {
            playerA.release()
            playerB.release()
            release()
            mediaLibrarySession = null
        }
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.playback_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.playback_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "groove_playback_channel"
        private const val CMD_LIKE = "com.groove.music.LIKE"

        /** Something is loaded, so a play button has something to press. */
        @Volatile var hasSongs = false
            private set
        const val CMD_CANCEL_CROSSFADE = "com.groove.music.CMD_CANCEL_CROSSFADE"
        const val CMD_REFRESH_VISUALIZER = "com.groove.music.CMD_REFRESH_VISUALIZER"
        const val CMD_SET_VOLUME = "com.groove.music.CMD_SET_VOLUME"
        /** Bundle: "together" (in a Jam) and "stopAtEnd" (bedtime). */
        const val CMD_RULES = "com.groove.music.CMD_RULES"
        const val ACTION_WIDGET_NEXT = "com.groove.music.WIDGET_NEXT"
        const val ACTION_WIDGET_PREV = "com.groove.music.WIDGET_PREV"
        private const val AUTO_ROOT = "groove_root"
        private const val AUTO_LIKED = "groove_liked"
        private const val AUTO_REPEAT = "groove_repeat"
        private const val AUTO_PLAYLISTS = "groove_playlists"
        private const val AUTO_LOCAL = "groove_local"
    }
}
