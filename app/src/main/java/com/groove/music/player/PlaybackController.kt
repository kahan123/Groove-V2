package com.groove.music.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.groove.music.data.local.prefs.UserPreferencesDataStore
import com.groove.music.data.remote.cloud.CloudSyncRepository
import com.groove.music.data.remote.dto.CloudTrackDto
import com.groove.music.data.remote.sponsorblock.SponsorBlockClient
import com.groove.music.data.remote.sponsorblock.SponsorSegment
import com.groove.music.data.remote.innertube.AlbumAudioFinder
import com.groove.music.domain.model.LeadingSegment
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.groove.music.domain.model.AudioFxSettings
import com.groove.music.domain.model.AudioSourceType
import com.groove.music.domain.model.EqualizerPreset
import com.groove.music.domain.model.ReverbPreset
import com.groove.music.domain.model.JamRoomState
import com.groove.music.domain.model.PlayerState
import com.groove.music.domain.model.RepeatMode
import com.groove.music.domain.model.Track
import com.groove.music.domain.model.TrackMemory
import com.groove.music.domain.repository.LibraryRepository
import com.groove.music.domain.repository.MusicRepository
import com.groove.music.domain.repository.StreamResolver
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(UnstableApi::class)
@Singleton
class PlaybackController @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val libraryRepository: LibraryRepository,
    private val streamResolver: StreamResolver,
    private val ambientPaletteExtractor: AmbientPaletteExtractor,
    private val preferencesDataStore: UserPreferencesDataStore,
    private val audioFxEngine: AudioFxEngine,
    private val audioDeviceMonitor: AudioDeviceMonitor,
    private val sponsorBlockClient: SponsorBlockClient,
    private val cloudSyncRepository: CloudSyncRepository,
    private val albumAudioFinder: AlbumAudioFinder,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + com.groove.music.Guard.handler)
    private val historyIo = Dispatchers.IO.limitedParallelism(1)

    private val _playerState = MutableStateFlow(PlayerState())
    val playerState: StateFlow<PlayerState> = _playerState.asStateFlow()

    private var mediaController: MediaController? = null
    private val controllerMutex = Mutex()
    private var preMemoryFx: AudioFxSettings? = null
    private var positionTickerJob: Job? = null

    // Order of the queue before shuffle was turned on, so turning it off restores it.
    private var unshuffledOrder: List<Track>? = null

    /** Songs of the current list you've heard, so shuffling later leaves them behind you. */
    private val heardIds = HashSet<String>()

    /** The newest "play this" wins: a slower one that was overtaken is dropped. */
    private var playJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var radioFetchJob: Job? = null
    private var paletteJob: Job? = null
    private var sponsorJob: Job? = null

    private val sessionRowIds = ConcurrentHashMap<String, Long>()
    private var activePlaySessionId: String? = null
    private var activePlayTrack: Track? = null
    private var activePlayDurationMs: Long = 0L
    private var activePlayStartedAtMs: Long = 0L
    private var lastWallTickMs: Long = 0L
    private var lastCloudDurationFlushMs: Long = 0L
    private var lastSavedDurationMs: Long = 0L
    private var activeSourceContext: String = "queue"
    private var lastRecordedPlayStartSessionId: String? = null

    private var lastPaletteArtworkUrl: String? = null
    private var autoRadioEnabled: Boolean = true
    private var smartQueueEnabled: Boolean = true
    private var sponsorBlockEnabled: Boolean = true
    private var preferAlbumAudio: Boolean = true
    private var incognitoEnabled: Boolean = false
    private var perTrackMemoryEnabled: Boolean = true
    private var sleepFadeSeconds: Int = 30
    private var sleepAtEnd = false
    private var devicePresetProfiles: Map<String, EqualizerPreset> = emptyMap()
    private var lastAppliedDeviceKey: String? = null

    private var currentSponsorSegments: List<SponsorSegment> = emptyList()
    private var lastSkippedSegmentEndMs: Long = -1L

    // ------------------------------------------------------------------ Jam
    /** Lines the AI DJ says in the room you're listening in. */
    private val _roomLines = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)
    val roomLines: kotlinx.coroutines.flow.SharedFlow<String> = _roomLines

    private val deck = object : JamKeeper.Deck {
        override val now get() = _playerState.value
        override val position get() = mediaController?.takeIf { it.mediaItemCount > 0 }?.currentPosition?.coerceAtLeast(0L) ?: _playerState.value.positionMs
        override val wantsToPlay get() = mediaController?.playWhenReady == true
        override val ready get() = mediaController?.playbackState == Player.STATE_READY
        override val speed get() = _playerState.value.audioFx.playbackSpeed
        override suspend fun start(songs: List<Track>, index: Int, positionMs: Long, play: Boolean, from: String) = startRoomSong(songs, index, positionMs, play)
        override fun reorder(songs: List<Track>, index: Int) = rebuildAround(songs, index, userAdded = songs.mapTo(HashSet()) { it.id })
        override fun setPlaying(on: Boolean) {
            val c = mediaController ?: return
            if (on && !loaded(c)) return
            if (on && c.playbackState == Player.STATE_IDLE) c.prepare()
            if (on) c.play() else c.pause()
        }
        override fun jump(ms: Long) { mediaController?.seekTo(ms.coerceAtLeast(0L)) }
        override fun follow(rate: Float, pitch: Float) { mediaController?.playbackParameters = androidx.media3.common.PlaybackParameters(rate.coerceIn(0.5f, 2f), pitch) }
        override fun letGo() {
            val fx = _playerState.value.audioFx
            mediaController?.playbackParameters = androidx.media3.common.PlaybackParameters(fx.playbackSpeed.coerceIn(0.5f, 2f), fx.playbackPitch.coerceIn(0.75f, 1.5f))
        }
        override fun say(line: String) { _roomLines.tryEmit(line) }
        override fun tell(notice: String) { _playerState.update { it.copy(errorMessage = notice) } }
    }
    val jam = JamKeeper(scope, cloudSyncRepository, _playerState, deck)

    /** In someone else's room the host picks what plays. */
    private fun hostDecides(): Boolean {
        if (!jam.isGuest) return false
        deck.tell("The host picks what plays. Add a song, or vote for one that’s coming up.")
        return true
    }

    /** The screens send songs without where their file is; the library knows, so saved songs play from the phone. */
    private suspend fun asKept(tracks: List<Track>): List<Track> {
        val known = libraryRepository.getTracks(tracks.map { it.id })
        return tracks.map { t ->
            val k = known[t.id] ?: return@map t
            t.copy(isLiked = k.isLiked, isDisliked = k.isDisliked, isDownloaded = k.isDownloaded, localUri = k.localUri ?: t.localUri)
        }
    }

    private suspend fun startRoomSong(songs: List<Track>, index: Int, positionMs: Long, play: Boolean) {
        val song = songs.getOrNull(index) ?: return
        playJob?.cancel()
        radioFetchJob?.cancel()
        val controller = ensureController()
        cancelCrossfadeOnService(controller)
        accumulateWallDeltaNow()
        flushActivePlaySession(completed = false, over = true)
        startNewPlaySession(song, "jam")
        currentSponsorSegments = emptyList()
        unshuffledOrder = null
        _playerState.update {
            it.copy(queue = songs, currentIndex = index, userAddedTrackIds = songs.mapTo(HashSet()) { t -> t.id }, smartQueueActive = false, isBuffering = play, shuffleEnabled = false, activeQualityBadge = song.streamQuality.badgeText, errorMessage = null)
        }
        extractAmbientPalette(song.artworkUrl)
        controller.setMediaItems(songs.map(::toMediaItem), index, positionMs.coerceAtLeast(0L))
        controller.prepare()
        if (play) controller.play() else controller.pause()
    }

    // ------------------------------------------------------------------ what was playing, for next time
    @kotlinx.serialization.Serializable
    private data class LeftPlaying(val songs: List<CloudTrackDto>, val index: Int, val positionMs: Long, val shuffle: Boolean = false, val mine: List<String> = emptyList(), val smart: Boolean = false)

    private val leftFile = PlayButtonReceiver.leftFile(context)
    private val leftJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private var leaveJob: Job? = null
    private var leftAt = 0L
    private val restored = kotlinx.coroutines.CompletableDeferred<Unit>()

    private fun rememberPlaying(soon: Boolean = false) {
        leaveJob?.cancel()
        leaveJob = scope.launch {
            if (!soon) delay(700L)
            val s = _playerState.value
            if (s.queue.isEmpty() || s.currentIndex !in s.queue.indices) return@launch
            leftAt = SystemClock.elapsedRealtime()
            val from = (s.currentIndex - 30).coerceAtLeast(0)
            val songs = s.queue.subList(from, (s.currentIndex + 220).coerceAtMost(s.queue.size))
            val left = LeftPlaying(songs.map { CloudTrackDto.fromDomain(it) }, s.currentIndex - from, mediaController?.takeIf { it.mediaItemCount > 0 }?.currentPosition ?: s.positionMs, s.shuffleEnabled, songs.map { it.id }.filter { it in s.userAddedTrackIds }, s.smartQueueActive)
            withContext(historyIo) {
                runCatching {
                    val fresh = java.io.File(leftFile.path + ".new")
                    fresh.writeText(leftJson.encodeToString(LeftPlaying.serializer(), left))
                    fresh.renameTo(leftFile)
                }
            }
        }
    }

    /** Groove was closed: the queue is back where it was, waiting for play. */
    private suspend fun restorePlaying(controller: MediaController) {
        try {
            if (controller.mediaItemCount > 0 || _playerState.value.queue.isNotEmpty()) return
            val left = withContext(Dispatchers.IO) { runCatching { leftJson.decodeFromString(LeftPlaying.serializer(), leftFile.readText()) }.getOrNull() } ?: return
            // The library knows where files are, and what's saved or liked by now.
            val known = libraryRepository.getTracks(left.songs.map { it.id })
            val current = left.songs.getOrNull(left.index)?.id
            val songs = left.songs.mapNotNull { d -> known[d.id] ?: d.toDomain().takeUnless { it.isLocal } }
            val index = songs.indexOfFirst { it.id == current }
            if (index < 0 || controller.mediaItemCount > 0 || _playerState.value.queue.isNotEmpty()) return
            _playerState.update {
                it.copy(queue = songs, currentIndex = index, positionMs = left.positionMs, durationMs = songs[index].durationMs, shuffleEnabled = left.shuffle, userAddedTrackIds = left.mine.toSet(), smartQueueActive = left.smart, activeQualityBadge = songs[index].streamQuality.badgeText)
            }
            controller.setMediaItems(songs.map(::toMediaItem), index, left.positionMs)
            extractAmbientPalette(songs[index].artworkUrl)
            updateHomeWidget()
        } finally {
            restored.complete(Unit)
        }
    }

    /** For the widget, headphones and the system's own player: what to carry on with when nothing is loaded. */
    suspend fun leftPlaying(): Triple<List<MediaItem>, Int, Long>? {
        withTimeoutOrNull(5_000L) { restored.await() }
        val s = _playerState.value
        return if (s.currentIndex in s.queue.indices) Triple(s.queue.map(::toMediaItem), s.currentIndex, s.positionMs) else null
    }

    private fun observeSettingsAndStreams() {
        scope.launch {
            preferencesDataStore.userSettings.collect { settings ->
                flattenLegacyEqOnce(settings.audioFx)
                autoRadioEnabled = settings.autoRadioEnabled
                smartQueueEnabled = settings.smartQueueEnabled
                sponsorBlockEnabled = settings.sponsorBlockEnabled
                preferAlbumAudio = settings.preferAlbumAudio
                incognitoEnabled = settings.incognitoModeEnabled
                perTrackMemoryEnabled = settings.perTrackMemoryEnabled
                sleepFadeSeconds = settings.sleepFadeSeconds
                com.groove.music.data.remote.innertube.Region.chosen = settings.region
                devicePresetProfiles = settings.deviceEqProfiles
                _playerState.update {
                    it.copy(
                        crossfadeSeconds = settings.crossfadeSeconds,
                        audioFx = settings.audioFx,
                        incognitoMode = settings.incognitoModeEnabled,
                    )
                }
            }
        }
        scope.launch {
            streamResolver.lastResolvedStream.collect { resolved ->
                if (resolved != null) {
                    val current = _playerState.value.currentTrack
                    if (current != null && current.id == resolved.trackId) {
                        _playerState.update {
                            it.copy(activeQualityBadge = resolved.quality.badgeText)
                        }
                    }
                }
            }
        }
    }

    /**
     * Likes a song, or takes the like back: the same from the app, the notification and the lock screen. Tells which
     * song it was about, and whether it's liked now.
     */
    suspend fun toggleLike(played: Track): Pair<Track, Boolean> {
        // An album version playing in place of a liked music video: the like belongs to the video.
        val track = played.albumAudioOf
            ?.takeIf { it in libraryRepository.observeLikedTrackIds().first() }
            ?.let { libraryRepository.getTrackById(it) }
            ?: played
        val likedNow = libraryRepository.toggleLike(track)
        if (likedNow) {
            preferencesDataStore.clearUnlikedTrackId(track.id)
            preferencesDataStore.recordUndislikedTrackId(track.id)
        } else {
            preferencesDataStore.recordUnlikedTrackId(track.id)
        }
        cloudSyncRepository.trackAction(
            type = if (likedNow) "track_like" else "track_unlike",
            targetId = track.id,
            targetTitle = track.title,
            targetSubtitle = track.artist,
            triggerVaultSync = true,
        )
        return track to likedNow
    }

    private fun observeLikedUpdates() {
        scope.launch {
            kotlinx.coroutines.flow.combine(
                libraryRepository.observeLikedTrackIds(),
                libraryRepository.observeDislikedTrackIds(),
                libraryRepository.observeDownloadedTracks(),
            ) { likedIds, dislikedIds, downloadedTracks ->
                Triple(likedIds, dislikedIds, downloadedTracks.map { it.id }.toHashSet())
            }.collect { (likedIds, dislikedIds, downloadedIds) ->
                _playerState.update { state ->
                    if (state.queue.isEmpty()) state
                    else {
                        val updatedQueue = state.queue.map { track ->
                            track.copy(
                                isLiked = track.id in likedIds,
                                isDisliked = track.id in dislikedIds,
                                isDownloaded = track.isLocal || (track.id in downloadedIds),
                            )
                        }
                        state.copy(queue = updatedQueue)
                    }
                }
            }
        }
    }

    private fun observeVisualizerAndDevices() {
        scope.launch {
            audioFxEngine.fftBands.collect { bands ->
                _playerState.update { it.copy(fftBands = bands) }
            }
        }
        scope.launch {
            audioDeviceMonitor.currentDevice.collect { device ->
                val matchedCurve = HeadphoneCurveCatalog.matchDevice(device.name)
                _playerState.update {
                    it.copy(
                        activeOutputDeviceName = device.name,
                        activeOutputDeviceKey = device.key,
                        activeHeadphoneCurveName = matchedCurve?.modelName,
                    )
                }
                // The equaliser and headphone targets were removed: the output is only shown now.
                lastAppliedDeviceKey = device.key
            }
        }
    }

    private fun observeJamRoomState() {
        scope.launch {
            cloudSyncRepository.jamRoom.collect { room ->
                val was = _playerState.value.jamRoom
                _playerState.update { it.copy(jamRoom = room) }
                if ((was == null) != (room == null)) tellServiceRules()
            }
        }
    }

    /** Songs don't run into each other in a room (everyone changes at the same moment), nor when it's bedtime. */
    private fun tellServiceRules() {
        val controller = mediaController ?: return
        runCatching {
            controller.sendCustomCommand(
                SessionCommand(PlaybackService.CMD_RULES, Bundle.EMPTY),
                Bundle().apply {
                    putBoolean("together", _playerState.value.jamRoom != null)
                    putBoolean("stopAtEnd", sleepAtEnd)
                },
            )
        }
    }

    fun refreshVisualizerBinding() {
        val controller = mediaController ?: return
        runCatching {
            controller.sendCustomCommand(
                SessionCommand(PlaybackService.CMD_REFRESH_VISUALIZER, Bundle.EMPTY),
                Bundle.EMPTY,
            )
        }
    }

    private fun connectController() {
        if (mediaController != null) return
        scope.launch {
            runCatching {
                val controller = ensureController()
                syncFromController(controller)
                restorePlaying(controller)
            }.onFailure { restored.complete(Unit) }
        }
    }

    private suspend fun ensureController(): MediaController {
        mediaController?.takeIf { it.isConnected }?.let { return it }
        return controllerMutex.withLock {
            mediaController?.takeIf { it.isConnected }?.let { return@withLock it }
            // Android closed the player while Groove slept: the old line to it is dead, so a new one is made.
            mediaController?.let { old -> com.groove.music.Guard.quietly { old.removeListener(playerListener); old.release() } }
            mediaController = null
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val controller = MediaController.Builder(context, token)
                .setListener(object : MediaController.Listener {
                    override fun onDisconnected(controller: MediaController) {
                        if (mediaController !== controller) return
                        mediaController = null
                        positionTickerJob?.cancel()
                        _playerState.update { it.copy(isPlaying = false, isBuffering = false) }
                    }
                })
                .buildAsync().await()
            mediaController = controller
            controller.addListener(playerListener)
            controller
        }
    }

    /**
     * Groove was swiped away while it was quiet, and the player let go of its songs. They're still here, so they go
     * back in, at the same second. False when there is nothing to play.
     */
    private fun loaded(controller: MediaController): Boolean {
        if (controller.mediaItemCount > 0) return true
        val s = _playerState.value
        if (s.currentIndex !in s.queue.indices) return false
        controller.setMediaItems(s.queue.map(::toMediaItem), s.currentIndex, s.positionMs)
        return true
    }

    private suspend fun readyController(): MediaController = ensureController().also { loaded(it) }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _playerState.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                lastWallTickMs = SystemClock.elapsedRealtime()
                if (activePlayDurationMs == 0L) activePlayStartedAtMs = System.currentTimeMillis()
                startPositionTicker()
                _playerState.value.let { if (it.currentTrack != null && resolvedAfter != it.currentTrack?.id) preResolveUpcomingAndRadio(it.currentIndex) }
                _playerState.value.currentTrack?.let { cur ->
                    cloudSyncRepository.trackAction(
                        type = "track_resume",
                        targetId = cur.id,
                        targetTitle = cur.title,
                        targetSubtitle = cur.artist,
                        numericValue = _playerState.value.positionMs,
                    )
                }
            } else {
                accumulateWallDeltaNow()
                flushActivePlaySession(completed = false)
                positionTickerJob?.cancel()
                rememberPlaying(soon = true)
                _playerState.value.currentTrack?.let { cur ->
                    cloudSyncRepository.trackAction(
                        type = "track_pause",
                        targetId = cur.id,
                        targetTitle = cur.title,
                        targetSubtitle = cur.artist,
                        numericValue = _playerState.value.positionMs,
                    )
                }
            }
            updateHomeWidget()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && sleepAtEnd) setSleepTimerMillis(null)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val controller = mediaController ?: return
            if (controller.mediaItemCount == 0) {
                // Swiped away. The song, the queue and the second it was at stay, for when you press play.
                _playerState.update { it.copy(isPlaying = false, isBuffering = false) }
                return
            }
            _playerState.update {
                it.copy(
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    durationMs = controller.duration.takeIf { d -> d > 0 } ?: it.currentTrack?.durationMs ?: 0L,
                    positionMs = controller.currentPosition.coerceAtLeast(0L),
                    bufferedPositionMs = controller.bufferedPosition.coerceAtLeast(0L),
                )
            }
            if (playbackState == Player.STATE_ENDED) {
                accumulateWallDeltaNow()
                flushActivePlaySession(completed = true, over = true)
                if (sleepAtEnd) setSleepTimerMillis(null)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val controller = mediaController ?: return
            // Ended by itself, or ran into the next song: either way it was heard.
            val length = activePlayTrack?.durationMs ?: 0L
            accumulateWallDeltaNow()
            val heardOut = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || (length > 0L && activePlayDurationMs >= length * 0.8)
            flushActivePlaySession(completed = heardOut, over = true)
            if (controller.mediaItemCount > 0) syncCurrentTrack(controller, mediaItem)
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            // Groove shuffles the queue itself so the Up Next list always matches what plays.
            // If something else (notification, car, watch) turns on the player's shuffle, convert it.
            val controller = mediaController ?: return
            if (shuffleModeEnabled) {
                controller.shuffleModeEnabled = false
                if (!_playerState.value.shuffleEnabled) applyShuffle(controller, enable = true)
            }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            _playerState.update { it.copy(repeatMode = mapRepeatMode(repeatMode)) }
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            val cur = _playerState.value.currentTrack
            cloudSyncRepository.trackAction(
                type = "error_playback",
                targetId = cur?.id,
                targetTitle = cur?.title,
                targetSubtitle = whyNot(error.errorCodeName, error.cause?.message ?: error.localizedMessage),
            )
            _playerState.update {
                it.copy(
                    isBuffering = false,
                    errorMessage = streamResolver.resting() ?: when (error.errorCode) {
                        androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                        androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "No connection. The song carries on when you’re back online."
                        else -> "This song isn’t loading. Trying again."
                    },
                )
            }
        }
    }

    private fun accumulateWallDeltaNow() {
        val controller = mediaController ?: return
        val nowElapsed = SystemClock.elapsedRealtime()
        if (controller.isPlaying && controller.playbackState == Player.STATE_READY && lastWallTickMs > 0L) {
            val delta = (nowElapsed - lastWallTickMs).coerceIn(0L, 1_500L)
            activePlayDurationMs += delta
        }
        lastWallTickMs = if (controller.isPlaying && controller.playbackState == Player.STATE_READY) nowElapsed else 0L
    }

    private fun startNewPlaySession(track: Track, contextLabel: String) {
        heardIds.add(track.id)
        activePlaySessionId = UUID.randomUUID().toString()
        activePlayTrack = track
        activePlayDurationMs = 0L
        activePlayStartedAtMs = System.currentTimeMillis()
        lastCloudDurationFlushMs = 0L
        lastSavedDurationMs = 0L
        lastRecordedPlayStartSessionId = null
        activeSourceContext = contextLabel
        lastWallTickMs = if (mediaController?.isPlaying == true) SystemClock.elapsedRealtime() else 0L
    }

    private fun flushActivePlaySession(completed: Boolean, over: Boolean = false) {
        val sessionId = activePlaySessionId ?: return
        val track = activePlayTrack ?: return
        val playedMs = activePlayDurationMs
        val startedAt = activePlayStartedAtMs
        val ctx = activeSourceContext
        if (incognitoEnabled || playedMs < 5_000L) return

        lastRecordedPlayStartSessionId = sessionId
        lastSavedDurationMs = playedMs

        scope.launch(historyIo) {
            val existingRowId = sessionRowIds[sessionId]
            if (existingRowId == null) {
                val insertedId = libraryRepository.recordPlaySession(track, playedMs, startedAt)
                if (insertedId > 0L) {
                    sessionRowIds[sessionId] = insertedId
                }
            } else {
                libraryRepository.updatePlayDuration(existingRowId, playedMs)
            }
        }
        val firstWord = lastCloudDurationFlushMs == 0L && playedMs >= 30_000L
        if (!firstWord && !(over && playedMs > lastCloudDurationFlushMs)) return
        lastCloudDurationFlushMs = playedMs
        cloudSyncRepository.logPlayInCloudBackground(
            track = track,
            playedMs = playedMs,
            playSessionId = sessionId,
            completed = completed,
            sourceContext = ctx,
            playedAt = startedAt,
        )
    }

    fun flushPlaybackTelemetry() {
        accumulateWallDeltaNow()
        // Leaving the app isn't the end of the song, but this may be the last anyone hears of it.
        flushActivePlaySession(completed = false, over = activePlayDurationMs - lastCloudDurationFlushMs > 45_000L)
        rememberPlaying(soon = true)
    }

    private fun startPositionTicker() {
        if (positionTickerJob?.isActive == true) return
        positionTickerJob = scope.launch {
            while (isActive) {
                val controller = mediaController
                if (controller != null) {
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    val dur = controller.duration.takeIf { it > 0L }
                        ?: _playerState.value.currentTrack?.durationMs ?: 0L
                    val buf = controller.bufferedPosition.coerceAtLeast(0L)

                    if (sleepAtEnd) {
                        val left = ((dur - pos) / _playerState.value.audioFx.playbackSpeed.coerceAtLeast(0.5f)).toLong().coerceAtLeast(0L)
                        if (left / 1000 != (_playerState.value.sleepTimerRemainingMs ?: 0L) / 1000) _playerState.update { it.copy(sleepTimerRemainingMs = left) }
                        val fadeMs = (sleepFadeSeconds * 1000L).coerceAtMost(12_000L)
                        if (dur > 0L && fadeMs > 0L && left < fadeMs) setServiceVolume((left.toFloat() / fadeMs).let { it * it }.coerceIn(0.02f, 1f))
                    }
                    if (SystemClock.elapsedRealtime() - leftAt > 15_000L) {
                        leftAt = SystemClock.elapsedRealtime()
                        rememberPlaying(soon = true)
                    }

                    // In a room everyone hears the same second, so only the host's phone may skip.
                    if (sponsorBlockEnabled && !jam.isGuest && currentSponsorSegments.isNotEmpty()) {
                        val hit = currentSponsorSegments.firstOrNull { pos in it.startMs until (it.endMs - 400L) }
                        if (hit != null && lastSkippedSegmentEndMs != hit.endMs) {
                            lastSkippedSegmentEndMs = hit.endMs
                            controller.seekTo(hit.endMs)
                            _playerState.update { it.copy(skippedSponsorNotice = "Skipped ${hit.category.replace('_', ' ')}") }
                            cloudSyncRepository.trackAction(
                                type = "sponsorblock_skip",
                                targetId = _playerState.value.currentTrack?.id,
                                targetTitle = _playerState.value.currentTrack?.title,
                                targetSubtitle = hit.category,
                                numericValue = hit.endMs - hit.startMs,
                            )
                        }
                    }

                    val prev = _playerState.value
                    if (prev.positionMs != pos || prev.durationMs != dur || prev.bufferedPositionMs != buf) {
                        _playerState.update {
                            it.copy(
                                positionMs = pos,
                                durationMs = dur,
                                bufferedPositionMs = buf,
                            )
                        }
                    }

                    val current = _playerState.value.currentTrack
                    if (current != null) {
                        if (activePlayTrack?.id != current.id || activePlaySessionId == null) {
                            startNewPlaySession(current, activeSourceContext)
                        }
                        accumulateWallDeltaNow()

                        // Detect Repeat-ONE or full replay back to beginning after meaningful listening
                        if (pos < 3_000L && activePlayDurationMs >= 20_000L) {
                            flushActivePlaySession(completed = true, over = true)
                            startNewPlaySession(current, "repeat")
                        }

                        if (!incognitoEnabled) {
                            val needInitialRecord = lastRecordedPlayStartSessionId != activePlaySessionId && activePlayDurationMs >= 5_000L
                            val needPeriodicFlush = lastRecordedPlayStartSessionId == activePlaySessionId &&
                                (activePlayDurationMs - lastSavedDurationMs >= 15_000L)
                            if (needInitialRecord || needPeriodicFlush) {
                                flushActivePlaySession(completed = dur > 0L && pos >= (dur * 0.85f).toLong())
                            }
                        }
                    }
                }
                delay(150L)
            }
        }
    }

    private fun syncFromController(controller: MediaController) {
        val currentIdx = resolveQueueIndex(controller, controller.currentMediaItem)
        _playerState.update {
            it.copy(
                currentIndex = currentIdx,
                isPlaying = controller.isPlaying,
                isBuffering = controller.playbackState == Player.STATE_BUFFERING,
                positionMs = controller.currentPosition.coerceAtLeast(0L),
                durationMs = controller.duration.takeIf { d -> d > 0 } ?: 0L,
                bufferedPositionMs = controller.bufferedPosition.coerceAtLeast(0L),
                repeatMode = mapRepeatMode(controller.repeatMode),
            )
        }
        if (controller.shuffleModeEnabled) {
            controller.shuffleModeEnabled = false
        }
        if (controller.isPlaying) startPositionTicker()
    }

    private fun syncCurrentTrack(controller: MediaController, mediaItem: MediaItem?) {
        val idx = resolveQueueIndex(controller, mediaItem)
        val track = _playerState.value.queue.getOrNull(idx)
        val badge = track?.streamQuality?.badgeText.orEmpty()
        currentSponsorSegments = emptyList()
        lastSkippedSegmentEndMs = -1L
        _playerState.update {
            it.copy(
                currentIndex = idx,
                durationMs = controller.duration.takeIf { d -> d > 0 } ?: track?.durationMs ?: 0L,
                positionMs = controller.currentPosition.coerceAtLeast(0L),
                skippedSponsorNotice = null,
                activeQualityBadge = badge,
                errorMessage = null,
            )
        }
        if (track != null) {
            startNewPlaySession(track, activeSourceContext)
            extractAmbientPalette(track.artworkUrl)
            loadSponsorSegments(track)
            restoreTrackMemoryIfPresent(track)
            // A queue that only came back after a restart waits for play before it uses any data.
            if (controller.playWhenReady) preResolveUpcomingAndRadio(idx)
            updateHomeWidget()
            rememberPlaying()
        }
    }

    private fun restoreTrackMemoryIfPresent(track: Track) {
        if (jam.isGuest) return // the room sets the speed
        if (!perTrackMemoryEnabled) {
            _playerState.update { it.copy(hasTrackMemoryLoaded = false) }
            return
        }
        val wasMemoryActive = _playerState.value.hasTrackMemoryLoaded
        scope.launch {
            val memory = libraryRepository.getTrackMemory(track.id)
            if (memory != null) {
                if (!wasMemoryActive) {
                    preMemoryFx = _playerState.value.audioFx
                }
                val restoredPreset = memory.eqPresetName?.let { name ->
                    EqualizerPreset.entries.firstOrNull { it.name == name }
                }
                updateAudioFx { current ->
                    current.copy(
                        enabled = true,
                        playbackSpeed = memory.speed.coerceIn(0.5f, 2.0f),
                        playbackPitch = memory.pitch.coerceIn(0.75f, 1.5f),
                        preset = restoredPreset ?: current.preset,
                        bandLevelsDb = restoredPreset?.bandsDb ?: current.bandLevelsDb,
                    )
                }
                _playerState.update {
                    it.copy(hasTrackMemoryLoaded = true)
                }
            } else {
                if (wasMemoryActive) {
                    val savedGlobal = preMemoryFx
                    preMemoryFx = null
                    updateAudioFx { current ->
                        if (savedGlobal != null) {
                            current.copy(
                                playbackSpeed = savedGlobal.playbackSpeed,
                                playbackPitch = savedGlobal.playbackPitch,
                                preset = savedGlobal.preset,
                                bandLevelsDb = savedGlobal.bandLevelsDb,
                                bassBoostStrength = savedGlobal.bassBoostStrength,
                            )
                        } else {
                            current.copy(playbackSpeed = 1.0f, playbackPitch = 1.0f)
                        }
                    }
                }
                _playerState.update { it.copy(hasTrackMemoryLoaded = false) }
            }
        }
    }

    fun toggleTrackMemoryForCurrentTrack() {
        val track = _playerState.value.currentTrack ?: return
        val currentlyLocked = _playerState.value.hasTrackMemoryLoaded
        scope.launch {
            if (currentlyLocked) {
                libraryRepository.deleteTrackMemory(track.id)
                _playerState.update { it.copy(hasTrackMemoryLoaded = false) }
                cloudSyncRepository.trackAction("track_memory_clear", targetId = track.id, targetTitle = track.title, triggerVaultSync = true)
            } else {
                val fx = _playerState.value.audioFx
                libraryRepository.saveTrackMemory(
                    TrackMemory(
                        trackId = track.id,
                        speed = fx.playbackSpeed,
                        pitch = fx.playbackPitch,
                        eqPresetName = fx.preset.name,
                    )
                )
                _playerState.update { it.copy(hasTrackMemoryLoaded = true) }
                cloudSyncRepository.trackAction(
                    type = "track_memory_lock",
                    targetId = track.id,
                    targetTitle = track.title,
                    metadata = mapOf("speed" to "%.2f".format(fx.playbackSpeed), "pitch" to "%.2f".format(fx.playbackPitch)),
                    triggerVaultSync = true,
                )
            }
        }
    }

    private fun autoPersistMemoryIfSignificant() {
        if (!perTrackMemoryEnabled) return
        val state = _playerState.value
        val track = state.currentTrack ?: return
        val fx = state.audioFx
        val significant = state.hasTrackMemoryLoaded ||
            kotlin.math.abs(fx.playbackSpeed - 1.0f) > 0.03f ||
            kotlin.math.abs(fx.playbackPitch - 1.0f) > 0.03f
        if (!significant) return
        scope.launch {
            libraryRepository.saveTrackMemory(
                TrackMemory(
                    trackId = track.id,
                    speed = fx.playbackSpeed,
                    pitch = fx.playbackPitch,
                    eqPresetName = fx.preset.name,
                )
            )
            _playerState.update { it.copy(hasTrackMemoryLoaded = true) }
        }
    }

    private fun loadSponsorSegments(track: Track) {
        sponsorJob?.cancel()
        _playerState.update { it.copy(leadingSegment = null) }
        // Fetched even with skipping off: a video's non-music opening tells the lyrics how far to
        // shift. Skipping itself still follows the setting (see the position ticker).
        if (track.isLocal) return
        sponsorJob = scope.launch {
            val segments = sponsorBlockClient.getSkipSegments(track.id)
            currentSponsorSegments = segments
            val opening = segments
                .filter { it.startMs <= 3_000L && (it.category == "music_offtopic" || it.category == "intro") }
                .minByOrNull { it.startMs }
            if (_playerState.value.currentTrack?.id == track.id) {
                _playerState.update {
                    it.copy(leadingSegment = opening?.let { o -> LeadingSegment(o.endMs, o.category == "music_offtopic") })
                }
            }
        }
    }

    /**
     * Music videos often have intros and skits that the album audio doesn't, which throws lyrics
     * off. When YouTube Music has the same song as album audio, play that instead (Settings can
     * turn it off). Likes follow the original: a liked video's album version shows as liked.
     */
    // ---------------------------------------------------------------- music video mode
    // The Song/Video switch: while it's on, each song plays as its music video (its own sound and
    // picture, so they stay in step). Off again, the song comes back at the same spot.
    private val _videoMode = MutableStateFlow(false)
    val videoMode: StateFlow<Boolean> = _videoMode.asStateFlow()
    private val songForVideo = java.util.concurrent.ConcurrentHashMap<String, Track>()

    private suspend fun videoVersionFor(track: Track): Track? {
        if (track.sourceType != AudioSourceType.STREAM) return null
        if (track.musicVideoOf != null) return track
        val vid = withTimeoutOrNull(6_000L) { albumAudioFinder.musicVideo(track) } ?: return null
        if (vid.id != track.id) songForVideo[vid.id] = track
        return vid.copy(isLiked = track.isLiked, isDisliked = track.isDisliked)
    }

    private fun songFor(track: Track): Track =
        songForVideo[track.id] ?: track.copy(id = track.musicVideoOf ?: track.id, musicVideoOf = null)

    /** Turns video mode on or off for what's playing (and what comes next). Returns a message to show, if any. */
    suspend fun setVideoMode(on: Boolean): String? {
        if (_videoMode.value == on) return null
        _videoMode.value = on
        val st = _playerState.value
        val cur = st.currentTrack ?: return null
        if (cur.sourceType != AudioSourceType.STREAM) return null
        val replacement = if (on) {
            val vid = videoVersionFor(cur)
            if (vid == null) {
                _videoMode.value = false
                return "No music video for this song"
            }
            if (vid.id == cur.id) return null
            vid
        } else {
            if (cur.musicVideoOf == null || cur.musicVideoOf == cur.id) return null
            val likedIds = libraryRepository.observeLikedTrackIds().first()
            albumVersionFor(songFor(cur), likedIds)
        }
        val controller = mediaController ?: return null
        val index = st.currentIndex
        if (index !in st.queue.indices || index >= controller.mediaItemCount) return null
        val position = controller.currentPosition
        val wasPlaying = controller.isPlaying
        controller.replaceMediaItem(index, toMediaItem(replacement))
        controller.seekTo(index, position)
        if (wasPlaying) controller.play()
        _playerState.update { s -> s.copy(queue = s.queue.toMutableList().also { if (index in it.indices) it[index] = replacement }) }
        return null
    }

    private suspend fun albumVersionFor(track0: Track, likedIds: Set<String>): Track {
        var track = track0
        if (track.sourceType == AudioSourceType.STREAM) {
            if (_videoMode.value) {
                videoVersionFor(track)?.let { return it.copy(isLiked = track.isLiked || it.id in likedIds) }
            } else if (track.musicVideoOf != null) {
                track = songFor(track) // video mode is off: back to the song (album audio rules apply as usual)
            }
        }
        // In a room everyone plays the very same recording.
        if (_playerState.value.jamRoom != null) return track0
        if (!preferAlbumAudio || track.sourceType != AudioSourceType.STREAM || track.albumAudioOf != null || track.isDownloaded) {
            return track
        }
        val alt = withTimeoutOrNull(2_500L) { albumAudioFinder.albumVersion(track) } ?: return track
        return alt.copy(isLiked = track.isLiked || alt.id in likedIds, isDisliked = track.isDisliked)
    }

    /** Replaces an upcoming queue entry (not the one playing) with its album version. */
    private fun swapUpcomingItem(index: Int, expectedId: String, ready: Track) {
        val controller = mediaController ?: return
        val queue = _playerState.value.queue
        if (queue.getOrNull(index)?.id != expectedId) return
        if (index == controller.currentMediaItemIndex || index >= controller.mediaItemCount) return
        controller.replaceMediaItem(index, toMediaItem(ready))
        _playerState.update { st ->
            if (st.queue.getOrNull(index)?.id != expectedId) st
            else st.copy(
                queue = st.queue.toMutableList().also { it[index] = ready },
                userAddedTrackIds = if (expectedId in st.userAddedTrackIds) st.userAddedTrackIds + ready.id else st.userAddedTrackIds,
            )
        }
    }

    private fun resolveQueueIndex(controller: MediaController, mediaItem: MediaItem?): Int {
        val queue = _playerState.value.queue
        val mediaId = mediaItem?.mediaId
        val ctrlIndex = controller.currentMediaItemIndex
        if (ctrlIndex in queue.indices && (mediaId.isNullOrBlank() || queue[ctrlIndex].id == mediaId)) {
            return ctrlIndex
        }
        if (!mediaId.isNullOrBlank()) {
            val found = queue.indexOfFirst { it.id == mediaId }
            if (found >= 0) return found
        }
        return if (ctrlIndex in queue.indices) ctrlIndex else -1
    }

    /**
     * Plays a song. Tapped in a list, the list plays from there (and similar songs follow when it ends);
     * on its own, similar songs follow straight away.
     */
    fun playTrack(track: Track, fallbackQueue: List<Track> = listOf(track), startMs: Long = 0L) {
        val index = fallbackQueue.indexOfFirst { it.id == track.id }
        if (fallbackQueue.size > 1 && index >= 0) playQueue(fallbackQueue, startIndex = index, startMs = startMs)
        else if (track.sourceType == AudioSourceType.STREAM && startMs == 0L) playTrackSmart(track)
        else playQueue(listOf(track), startMs = startMs)
    }

    fun playTrackSmart(track: Track, similar: Boolean = autoRadioEnabled) {
        if (hostDecides()) return
        playJob?.cancel()
        playJob = scope.launch {
            val likedIds = libraryRepository.observeLikedTrackIds().first()
            val normalized = albumVersionFor(asKept(listOf(track)).first(), likedIds)
            val controller = ensureController()
            cancelCrossfadeOnService(controller)

            accumulateWallDeltaNow()
            flushActivePlaySession(completed = false, over = true)
            heardIds.clear()
            startNewPlaySession(normalized, "smart_radio")
            currentSponsorSegments = emptyList()
            lastSkippedSegmentEndMs = -1L
            cloudSyncRepository.trackAction(
                type = "track_select_play",
                targetId = normalized.id,
                targetTitle = normalized.title,
                targetSubtitle = normalized.artist,
                metadata = mapOf("mode" to "smart_radio"),
            )

            _playerState.update {
                it.copy(
                    queue = listOf(normalized),
                    currentIndex = 0,
                    userAddedTrackIds = setOf(normalized.id),
                    smartQueueActive = true,
                    isBuffering = true,
                    shuffleEnabled = false,
                    skippedSponsorNotice = null,
                    activeQualityBadge = normalized.streamQuality.badgeText,
                    errorMessage = null,
                )
            }
            extractAmbientPalette(normalized.artworkUrl)
            loadSponsorSegments(normalized)

            unshuffledOrder = null
            controller.shuffleModeEnabled = false
            controller.setMediaItems(listOf(toMediaItem(normalized)), 0, 0L)
            controller.prepare()
            controller.play()
            updateHomeWidget()

            if (similar && normalized.sourceType == AudioSourceType.STREAM) {
                fetchAndAppendRadio(normalized, playImmediately = false, seedTracks = listOf(normalized))
            }
        }
    }

    /** Plays what a voice request asked for ("Hey Google, play X on Groove"). Returns a message to show, if any. */
    fun playVoicePlan(plan: VoicePlan): String? = when (plan) {
        VoicePlan.Resume -> {
            if (!_playerState.value.isPlaying) togglePlayPause()
            null
        }
        is VoicePlan.Song -> { playTrackSmart(plan.track); null }
        is VoicePlan.Queue -> { playQueue(plan.tracks, 0, plan.shuffle); null }
        is VoicePlan.Nothing -> plan.message
    }

    /**
     * A voice request that came in through the media session: the session plays the returned items
     * itself, and Groove takes on the queue so the app, lyrics and history follow it.
     */
    suspend fun adoptVoiceQueue(tracks: List<Track>, shuffle: Boolean): List<MediaItem> {
        if (tracks.isEmpty()) return emptyList()
        // Make sure Groove is listening to the player, so radio and lyrics follow what plays.
        runCatching { ensureController() }
        val likedIds = libraryRepository.observeLikedTrackIds().first()
        val inOrder = asKept(tracks)
        val ordered = if (shuffle) inOrder.shuffled() else inOrder
        val start = albumVersionFor(ordered.first(), likedIds)
        val playable = listOf(start) + ordered.drop(1)
        val single = playable.size == 1

        accumulateWallDeltaNow()
        flushActivePlaySession(completed = false, over = true)
        startNewPlaySession(start, "voice")
        currentSponsorSegments = emptyList()
        lastSkippedSegmentEndMs = -1L
        unshuffledOrder = if (shuffle) inOrder else null
        cloudSyncRepository.trackAction(
            type = "voice_play",
            targetId = start.id,
            targetTitle = start.title,
            targetSubtitle = start.artist,
            numericValue = playable.size.toLong(),
        )
        _playerState.update {
            it.copy(
                queue = playable,
                currentIndex = 0,
                userAddedTrackIds = playable.map { t -> t.id }.toSet(),
                smartQueueActive = single,
                isBuffering = true,
                shuffleEnabled = shuffle,
                skippedSponsorNotice = null,
                activeQualityBadge = start.streamQuality.badgeText,
                errorMessage = null,
            )
        }
        extractAmbientPalette(start.artworkUrl)
        loadSponsorSegments(start)
        updateHomeWidget()
        if (single && start.sourceType == AudioSourceType.STREAM) {
            scope.launch {
                delay(1_500L)
                fetchAndAppendRadio(start, playImmediately = false, seedTracks = listOf(start))
            }
        }
        return playable.map(::toMediaItem)
    }

    /**
     * Explicit Album / Playlist sequence playback; switches into Smart Radio continuation once complete.
     */
    fun playQueue(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean = false, startMs: Long = 0L) {
        if (tracks.isEmpty() || hostDecides()) return
        val requestedIndex = startIndex.coerceIn(0, tracks.lastIndex)
        playJob?.cancel()
        playJob = scope.launch {
            val likedIds = libraryRepository.observeLikedTrackIds().first()
            val inOrder = asKept(tracks)
            val normalizedTracks = if (shuffle) {
                if (requestedIndex == 0) {
                    inOrder.shuffled()
                } else {
                    val first = inOrder[requestedIndex]
                    listOf(first) + inOrder.filterIndexed { i, _ -> i != requestedIndex }.shuffled()
                }
            } else {
                inOrder
            }
            unshuffledOrder = if (shuffle) inOrder else null
            val safeIndex = if (shuffle) 0 else requestedIndex
            val startTrack = albumVersionFor(normalizedTracks[safeIndex], likedIds)
            val playable = normalizedTracks.toMutableList().also { it[safeIndex] = startTrack }.toList()
            val controller = ensureController()
            cancelCrossfadeOnService(controller)

            accumulateWallDeltaNow()
            flushActivePlaySession(completed = false, over = true)
            heardIds.clear()
            startNewPlaySession(playable[safeIndex], "queue")
            currentSponsorSegments = emptyList()
            lastSkippedSegmentEndMs = -1L
            cloudSyncRepository.trackAction(
                type = "queue_play",
                targetId = playable[safeIndex].id,
                targetTitle = playable[safeIndex].title,
                targetSubtitle = playable[safeIndex].artist,
                numericValue = playable.size.toLong(),
                metadata = mapOf("shuffle" to shuffle.toString(), "startIndex" to safeIndex.toString()),
            )

            _playerState.update {
                it.copy(
                    queue = playable,
                    currentIndex = safeIndex,
                    userAddedTrackIds = playable.map { t -> t.id }.toSet(),
                    smartQueueActive = false,
                    isBuffering = true,
                    shuffleEnabled = shuffle,
                    skippedSponsorNotice = null,
                    activeQualityBadge = playable[safeIndex].streamQuality.badgeText,
                    errorMessage = null,
                )
            }
            extractAmbientPalette(playable[safeIndex].artworkUrl)
            loadSponsorSegments(playable[safeIndex])

            val mediaItems = playable.map(::toMediaItem)
            controller.shuffleModeEnabled = false
            controller.setMediaItems(mediaItems, safeIndex, startMs)
            controller.prepare()
            controller.play()
            updateHomeWidget()

            preResolveUpcomingAndRadio(safeIndex)
        }
    }

    fun playNext(asked: Track) {
        if (jam.isGuest) return addToRoom(asked)
        scope.launch {
            val track = asKept(listOf(asked)).first()
            val currentState = _playerState.value
            if (currentState.queue.isEmpty()) {
                playTrackSmart(track)
                return@launch
            }
            val controller = readyController()
            if (currentState.currentTrack?.id == track.id) return@launch
            val insertIdx = (currentState.currentIndex + 1).coerceIn(0, currentState.queue.size)
            val existingIdx = currentState.queue.withIndex()
                .firstOrNull { (i, t) -> i > currentState.currentIndex && t.id == track.id }?.index
            val updatedManualIds = currentState.userAddedTrackIds + track.id
            if (existingIdx != null) {
                if (existingIdx != insertIdx) {
                    val updatedQueue = currentState.queue.toMutableList().apply { add(insertIdx, removeAt(existingIdx)) }
                    _playerState.update { it.copy(queue = updatedQueue, userAddedTrackIds = updatedManualIds) }
                    controller.moveMediaItem(existingIdx, insertIdx)
                }
            } else {
                val updatedQueue = currentState.queue.toMutableList().apply { add(insertIdx, track) }
                _playerState.update {
                    it.copy(
                        queue = updatedQueue,
                        userAddedTrackIds = updatedManualIds,
                    )
                }
                controller.addMediaItem(insertIdx, toMediaItem(track))
            }
            cloudSyncRepository.trackAction("queue_play_next", targetId = track.id, targetTitle = track.title, targetSubtitle = track.artist)
            rememberPlaying()
            // A list you chose stays as it is; only the songs Groove added itself are looked for again.
            if (smartQueueEnabled && currentState.smartQueueActive && track.sourceType == AudioSourceType.STREAM) {
                rebuildSmartRadioTail()
            }
        }
    }

    private fun addToRoom(track: Track) {
        scope.launch { deck.tell(jam.add(track).fold({ "Added to the room: ${track.title}" }, { it.message ?: "That didn’t reach the room. Try again." })) }
    }

    fun addToQueue(asked: Track) {
        if (jam.isGuest) return addToRoom(asked)
        scope.launch {
            val track = asKept(listOf(asked)).first()
            val currentState = _playerState.value
            if (currentState.queue.isEmpty()) {
                playTrackSmart(track)
                return@launch
            }
            val controller = readyController()

            // Insert after all user-added items, before auto-generated Smart Radio suggestions
            val currentIdx = currentState.currentIndex.coerceAtLeast(0)
            var insertIdx = currentIdx + 1
            while (insertIdx < currentState.queue.size &&
                currentState.queue[insertIdx].id in currentState.userAddedTrackIds
            ) {
                insertIdx++
            }

            val updatedQueue = currentState.queue.toMutableList().apply { add(insertIdx, track) }
            val updatedManualIds = currentState.userAddedTrackIds + track.id
            _playerState.update {
                it.copy(
                    queue = updatedQueue,
                    userAddedTrackIds = updatedManualIds,
                )
            }
            controller.addMediaItem(insertIdx, toMediaItem(track))
            cloudSyncRepository.trackAction("queue_add", targetId = track.id, targetTitle = track.title, targetSubtitle = track.artist)
            rememberPlaying()

            // A list you chose stays as it is; only the songs Groove added itself are looked for again.
            if (smartQueueEnabled && currentState.smartQueueActive && track.sourceType == AudioSourceType.STREAM) {
                rebuildSmartRadioTail()
            }
        }
    }

    /**
     * Re-seeds upcoming Smart Radio tracks dynamically around what's currently playing + any manually added songs.
     */
    fun rebuildSmartRadioTail() {
        if (_playerState.value.jamRoom != null) return
        val state = _playerState.value
        val currentIdx = state.currentIndex
        if (currentIdx !in state.queue.indices) return

        var keepEndIndex = currentIdx
        for (i in (currentIdx + 1) until state.queue.size) {
            if (state.queue[i].id in state.userAddedTrackIds) {
                keepEndIndex = i
            } else {
                break
            }
        }

        val keptPrefix = state.queue.subList(0, keepEndIndex + 1).toList()
        val seedCandidates = keptPrefix.subList(currentIdx, keptPrefix.size)
            .filter { it.sourceType == AudioSourceType.STREAM }

        if (seedCandidates.isEmpty()) return

        radioFetchJob?.cancel()
        radioFetchJob = scope.launch {
            val controller = mediaController ?: return@launch
            if (controller.mediaItemCount > keepEndIndex + 1) {
                controller.removeMediaItems(keepEndIndex + 1, controller.mediaItemCount)
            }
            _playerState.update {
                it.copy(
                    queue = keptPrefix,
                    smartQueueActive = true,
                )
            }

            val dislikedIds = libraryRepository.observeDislikedTrackIds().first()
            val excludeIds = (keptPrefix.map { it.id } + dislikedIds).toMutableSet()
            val primarySeed = seedCandidates.last()
            val secondarySeed = seedCandidates.firstOrNull()?.takeIf { it.id != primarySeed.id }

            val primaryList = musicRepository.getUpNextRadio(primarySeed.id, excludeIds)
                .getOrDefault(emptyList())
                .filterNot { it.id in dislikedIds }
                .take(12)
            primaryList.forEach { excludeIds.add(it.id) }

            val blended = if (secondarySeed != null) {
                val secondaryList = musicRepository.getUpNextRadio(secondarySeed.id, excludeIds)
                    .getOrDefault(emptyList())
                    .filterNot { it.id in dislikedIds }
                    .take(8)
                interleaveLists(primaryList, secondaryList).take(16)
            } else {
                primaryList
            }

            if (blended.isNotEmpty()) {
                _playerState.update { latest ->
                    latest.copy(
                        queue = latest.queue + blended,
                        smartQueueActive = true,
                    )
                }
                controller.addMediaItems(blended.map(::toMediaItem))
            }
        }
    }

    private fun interleaveLists(a: List<Track>, b: List<Track>): List<Track> {
        val out = mutableListOf<Track>()
        val max = maxOf(a.size, b.size)
        for (i in 0 until max) {
            if (i < a.size) out.add(a[i])
            if (i < b.size) out.add(b[i])
        }
        return out.distinctBy { it.id }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (hostDecides()) return
        val currentState = _playerState.value
        val queue = currentState.queue.toMutableList()
        if (fromIndex !in queue.indices || toIndex !in queue.indices || fromIndex == toIndex) return

        val moved = queue.removeAt(fromIndex)
        queue.add(toIndex, moved)

        val currentId = currentState.currentTrack?.id
        // The same song can be in the queue twice, so its place is worked out, not looked up.
        val was = currentState.currentIndex
        val newCurrentIdx = when {
            currentId == null -> was
            fromIndex == was -> toIndex
            fromIndex < was && toIndex >= was -> was - 1
            fromIndex > was && toIndex <= was -> was + 1
            else -> was
        }

        _playerState.update {
            it.copy(
                queue = queue,
                currentIndex = newCurrentIdx,
            )
        }
        mediaController?.takeIf { it.mediaItemCount > 0 }?.moveMediaItem(fromIndex, toIndex)
        cloudSyncRepository.trackAction(
            type = "queue_move",
            targetId = moved.id,
            targetTitle = moved.title,
            metadata = mapOf("fromIndex" to fromIndex.toString(), "toIndex" to toIndex.toString()),
        )
        rememberPlaying()
    }

    fun removeQueueItem(index: Int) {
        val currentState = _playerState.value
        val queue = currentState.queue.toMutableList()
        if (index !in queue.indices || index == currentState.currentIndex || hostDecides()) return
        val removed = queue.removeAt(index)
        val newCurrentIdx = if (index < currentState.currentIndex) {
            currentState.currentIndex - 1
        } else {
            currentState.currentIndex
        }
        _playerState.update {
            it.copy(
                queue = queue,
                currentIndex = newCurrentIdx,
                userAddedTrackIds = it.userAddedTrackIds - removed.id,
            )
        }
        mediaController?.takeIf { it.mediaItemCount > 0 }?.removeMediaItem(index)
        cloudSyncRepository.trackAction("queue_remove", targetId = removed.id, targetTitle = removed.title)
        rememberPlaying()
    }

    fun jumpToQueueIndex(index: Int) {
        val queue = _playerState.value.queue
        if (index !in queue.indices || hostDecides()) return
        val target = queue[index]
        cloudSyncRepository.trackAction(
            type = "queue_jump",
            targetId = target.id,
            targetTitle = target.title,
            numericValue = index.toLong(),
        )
        scope.launch {
            val controller = readyController()
            cancelCrossfadeOnService(controller)
            controller.seekToDefaultPosition(index)
            if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
            controller.play()
        }
    }

    fun pause() {
        mediaController?.let {
            cancelCrossfadeOnService(it)
            it.pause()
        }
    }

    fun togglePlayPause() {
        scope.launch {
            val controller = ensureController()
            // Still loading counts as playing: then the button means "never mind".
            if (controller.isPlaying || (controller.playWhenReady && controller.playbackState == Player.STATE_BUFFERING)) {
                controller.pause()
                return@launch
            }
            if (!loaded(controller)) return@launch
            when (controller.playbackState) {
                Player.STATE_IDLE -> controller.prepare()
                // The last song is over: from its beginning again.
                Player.STATE_ENDED -> controller.seekTo(controller.currentMediaItemIndex, 0L)
                else -> Unit
            }
            controller.play()
        }
    }

    fun skipToNext() {
        val controller = mediaController ?: return
        if (hostDecides() || !loaded(controller)) return
        val cur = _playerState.value.currentTrack
        cloudSyncRepository.trackAction(
            type = "track_skip_next",
            targetId = cur?.id,
            targetTitle = cur?.title,
            numericValue = _playerState.value.positionMs,
        )
        cancelCrossfadeOnService(controller)
        if (controller.hasNextMediaItem()) {
            controller.seekToNextMediaItem()
            if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
            controller.play()
        } else {
            val current = _playerState.value.currentTrack
            if (current != null && current.sourceType == AudioSourceType.STREAM) {
                fetchAndAppendRadio(current, playImmediately = true)
            }
        }
    }

    fun skipToPrevious() {
        val controller = mediaController ?: return
        if (hostDecides() || !loaded(controller)) return
        val cur = _playerState.value.currentTrack
        cloudSyncRepository.trackAction(
            type = "track_skip_prev",
            targetId = cur?.id,
            targetTitle = cur?.title,
            numericValue = _playerState.value.positionMs,
        )
        cancelCrossfadeOnService(controller)
        if (controller.currentPosition > 3_500L) {
            controller.seekTo(0L)
        } else if (controller.hasPreviousMediaItem()) {
            controller.seekToPreviousMediaItem()
            if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
            controller.play()
        } else {
            controller.seekTo(0L)
        }
    }

    fun seekTo(positionMs: Long) {
        val controller = mediaController ?: return
        if (hostDecides() || !loaded(controller)) return
        cancelCrossfadeOnService(controller)
        val prevPos = _playerState.value.positionMs
        val clamped = positionMs.coerceAtLeast(0L)
        controller.seekTo(clamped)
        _playerState.update { it.copy(positionMs = clamped) }
        val cur = _playerState.value.currentTrack
        cloudSyncRepository.trackAction(
            type = "track_seek",
            targetId = cur?.id,
            targetTitle = cur?.title,
            numericValue = clamped,
            metadata = mapOf("fromMs" to prevPos.toString(), "toMs" to clamped.toString()),
        )
    }

    fun dismissSponsorNotice() {
        _playerState.update { it.copy(skippedSponsorNotice = null) }
    }

    fun removeDislikedFromUpcomingQueue(trackId: String) {
        val state = _playerState.value
        val curIdx = state.currentIndex
        val indicesToRemove = state.queue.withIndex()
            .filter { (idx, tr) -> idx > curIdx && tr.id == trackId && tr.id !in state.userAddedTrackIds }
            .map { it.index }
            .sortedDescending()
        if (indicesToRemove.isEmpty()) return
        val mutable = state.queue.toMutableList()
        indicesToRemove.forEach { i ->
            mutable.removeAt(i)
            mediaController?.takeIf { it.mediaItemCount > 0 }?.removeMediaItem(i)
        }
        _playerState.update { it.copy(queue = mutable) }
    }

    fun clearForAccountSwitch() {
        jam.forget()
        leaveJob?.cancel()
        leftFile.delete()
        radioFetchJob?.cancel()
        sponsorJob?.cancel()
        positionTickerJob?.cancel()
        currentSponsorSegments = emptyList()
        activePlayTrack = null
        activePlaySessionId = null
        activePlayDurationMs = 0L
        unshuffledOrder = null
        preMemoryFx = null
        mediaController?.let { controller ->
            cancelCrossfadeOnService(controller)
            controller.pause()
            controller.clearMediaItems()
        }
        _playerState.value = PlayerState()
    }

    fun toggleShuffle() {
        if (hostDecides()) return
        val next = !_playerState.value.shuffleEnabled
        scope.launch {
            val controller = readyController()
            applyShuffle(controller, next)
            cloudSyncRepository.trackAction("shuffle_toggle", targetTitle = next.toString())
            rememberPlaying()
        }
    }

    /**
     * Shuffles (or un-shuffles) only the songs after the current one, and mirrors the new order
     * into the player so Up Next always shows exactly what will play.
     */
    private fun applyShuffle(controller: MediaController, enable: Boolean) {
        if (controller.shuffleModeEnabled) controller.shuffleModeEnabled = false
        val state = _playerState.value
        val cur = state.currentIndex
        if (cur !in state.queue.indices) {
            _playerState.update { it.copy(shuffleEnabled = enable) }
            return
        }
        val r = if (enable) {
            unshuffledOrder = state.queue
            QueueOrder.shuffled(state.queue, cur, heardIds) { it.id }
        } else {
            val original = unshuffledOrder
            unshuffledOrder = null
            if (original == null) QueueOrder.Order(state.queue, cur) else QueueOrder.unshuffled(state.queue, cur, original) { it.id }
        }
        _playerState.update { it.copy(shuffleEnabled = enable) }
        rebuildAround(r.queue, r.index)
        preResolveUpcomingAndRadio(r.index)
    }

    /** Changes everything around the song that's playing, so it never stops. */
    private fun rebuildAround(queue: List<Track>, index: Int, userAdded: Set<String>? = null) {
        _playerState.update { it.copy(queue = queue, currentIndex = index, userAddedTrackIds = userAdded ?: it.userAddedTrackIds) }
        val controller = mediaController?.takeIf { it.mediaItemCount > 0 } ?: return rememberPlaying()
        val at = controller.currentMediaItemIndex
        if (controller.mediaItemCount > at + 1) controller.removeMediaItems(at + 1, controller.mediaItemCount)
        if (at > 0) controller.removeMediaItems(0, at)
        val before = queue.take(index)
        val after = queue.drop(index + 1)
        if (before.isNotEmpty()) controller.addMediaItems(0, before.map(::toMediaItem))
        if (after.isNotEmpty()) controller.addMediaItems(after.map(::toMediaItem))
        rememberPlaying()
    }

    fun cycleRepeatMode() {
        val controller = mediaController ?: return
        val next = when (controller.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        controller.repeatMode = next
        cloudSyncRepository.trackAction("repeat_mode_change", targetTitle = mapRepeatMode(next).name)
        rememberPlaying()
    }

    fun setSleepTimer(minutes: Int?) = setSleepTimerMillis(minutes?.let { it * 60_000L })

    /** Stops when this song ends, however long that takes: paused, slowed or skipped about in. */
    fun setSleepAtSongEnd() {
        setSleepTimerMillis(null)
        sleepAtEnd = true
        val s = _playerState.value
        _playerState.update { it.copy(sleepTimerRemainingMs = (s.durationMs - s.positionMs).coerceAtLeast(1_000L)) }
        tellServiceRules()
    }

    /** Stops playback after [millis] (null or <= 0 cancels). */
    fun setSleepTimerMillis(millis: Long?) {
        sleepTimerJob?.cancel()
        if (sleepAtEnd) {
            sleepAtEnd = false
            tellServiceRules()
        }
        cloudSyncRepository.trackAction("sleep_timer_set", numericValue = ((millis ?: 0L) / 60_000L))
        if (millis == null || millis <= 0L) {
            setServiceVolume(1f)
            _playerState.update { it.copy(sleepTimerRemainingMs = null) }
            return
        }
        val totalMs = millis
        setServiceVolume(1f)
        _playerState.update { it.copy(sleepTimerRemainingMs = totalMs) }
        sleepTimerJob = scope.launch {
            var remaining = totalMs
            while (remaining > 0L && isActive) {
                delay(1_000L)
                remaining -= 1_000L
                val fadeMs = (sleepFadeSeconds * 1000L).coerceAtLeast(0L)
                if (fadeMs > 0L && remaining in 1L..fadeMs) {
                    val ratio = (remaining.toFloat() / fadeMs.toFloat()).coerceIn(0f, 1f)
                    setServiceVolume((ratio * ratio).coerceIn(0.02f, 1f))
                }
                _playerState.update { it.copy(sleepTimerRemainingMs = remaining.coerceAtLeast(0L)) }
            }
            if (remaining <= 0L) {
                mediaController?.pause()
                setServiceVolume(1f)
                _playerState.update { it.copy(sleepTimerRemainingMs = null) }
            }
        }
    }

    private fun setServiceVolume(vol: Float) {
        val controller = mediaController ?: return
        runCatching {
            val args = Bundle().apply { putFloat("vol", vol.coerceIn(0f, 1f)) }
            controller.sendCustomCommand(
                SessionCommand(PlaybackService.CMD_SET_VOLUME, Bundle.EMPTY),
                args,
            )
        }
    }

    fun dismissError() {
        _playerState.update { it.copy(errorMessage = null) }
    }

    fun startTrackRadio(track: Track) {
        playTrackSmart(track, similar = true)
    }

    /** Replaces everything after the current song (Groove AI's "tune the queue"). */
    fun replaceUpcoming(tracks: List<Track>) {
        if (hostDecides()) return
        val currentState = _playerState.value
        val currentIdx = currentState.currentIndex
        if (currentIdx !in currentState.queue.indices) return
        val head = currentState.queue.subList(0, currentIdx + 1)
        val fresh = tracks.filter { t -> head.none { it.id == t.id } }
        _playerState.update {
            it.copy(
                queue = head + fresh,
                userAddedTrackIds = (head + fresh).map { t -> t.id }.toSet(),
                smartQueueActive = false,
            )
        }
        val controller = mediaController?.takeIf { it.mediaItemCount > 0 } ?: return rememberPlaying()
        if (controller.mediaItemCount > currentIdx + 1) controller.removeMediaItems(currentIdx + 1, controller.mediaItemCount)
        controller.addMediaItems(fresh.map(::toMediaItem))
        cloudSyncRepository.trackAction("queue_ai_tune", numericValue = fresh.size.toLong())
        rememberPlaying()
        preResolveUpcomingAndRadio(currentIdx)
    }

    /** Lowers the music while the AI DJ talks. */
    fun duck(on: Boolean) {
        setServiceVolume(if (on) 0.25f else 1f)
    }

    fun clearUpcomingQueue() {
        if (hostDecides()) return
        val currentState = _playerState.value
        val currentIdx = currentState.currentIndex
        if (currentIdx !in currentState.queue.indices || currentIdx >= currentState.queue.lastIndex) return
        val kept = currentState.queue.subList(0, currentIdx + 1)
        _playerState.update {
            it.copy(
                queue = kept,
                userAddedTrackIds = kept.map { t -> t.id }.toSet(),
                smartQueueActive = false,
            )
        }
        val controller = mediaController ?: return
        val removeCount = controller.mediaItemCount - (currentIdx + 1)
        if (removeCount > 0) {
            controller.removeMediaItems(currentIdx + 1, controller.mediaItemCount)
        }
        cloudSyncRepository.trackAction("queue_clear", numericValue = removeCount.toLong())
        rememberPlaying()
    }

    private var legacyEqChecked = false

    /**
     * The equaliser, presets, headphone targets and reverb picker were removed. An old setting
     * from them would keep shaping the sound with no way to change it, so clear it once — unless
     * Slowed + Reverb or Nightcore is on (they set their own sound).
     */
    private fun flattenLegacyEqOnce(fx: AudioFxSettings) {
        if (legacyEqChecked) return
        legacyEqChecked = true
        val mood = (fx.playbackSpeed < 0.95f && fx.reverbPreset != ReverbPreset.NONE) || fx.playbackSpeed > 1.1f
        if (mood) return
        val legacy = fx.preset != EqualizerPreset.FLAT || fx.bandLevelsDb.any { it != 0f } || fx.tenBandLevelsDb.any { it != 0f } || fx.matchedHeadphoneName != null || fx.reverbPreset != ReverbPreset.NONE
        if (legacy) {
            updateAudioFx { it.copy(preset = EqualizerPreset.FLAT, bandLevelsDb = EqualizerPreset.FLAT.bandsDb, tenBandLevelsDb = List(10) { 0f }, matchedHeadphoneName = null, reverbPreset = ReverbPreset.NONE) }
        }
    }

    fun updateAudioFx(transform: (AudioFxSettings) -> AudioFxSettings) {
        val next = transform(_playerState.value.audioFx)
        _playerState.update { it.copy(audioFx = next) }
        scope.launch {
            preferencesDataStore.updateAudioFx(next)
        }
    }

    fun selectEqualizerPreset(preset: EqualizerPreset, saveForCurrentDevice: Boolean = true) {
        updateAudioFx { current ->
            current.copy(
                enabled = true,
                preset = preset,
                bandLevelsDb = preset.bandsDb,
                bassBoostStrength = preset.defaultBassBoost,
            )
        }
        if (saveForCurrentDevice) {
            val deviceKey = _playerState.value.activeOutputDeviceKey
            scope.launch {
                preferencesDataStore.saveDeviceEqProfile(deviceKey, preset)
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        updateAudioFx { it.copy(playbackSpeed = speed.coerceIn(0.5f, 2.0f)) }
        autoPersistMemoryIfSignificant()
    }

    fun setPlaybackPitch(pitch: Float) {
        updateAudioFx { it.copy(playbackPitch = pitch.coerceIn(0.75f, 1.5f)) }
        autoPersistMemoryIfSignificant()
    }

    fun updateTenBandEq(bandIndex: Int, gainDb: Float) {
        updateAudioFx { current ->
            val base = if (current.tenBandLevelsDb.size == 10) {
                current.tenBandLevelsDb.toMutableList()
            } else {
                MutableList(10) { 0f }
            }
            if (bandIndex in base.indices) {
                base[bandIndex] = gainDb.coerceIn(-12f, 12f)
            }
            val foldedFive = listOf(
                (base[0] + base[1]) / 2f,
                (base[2] + base[3]) / 2f,
                (base[4] + base[5]) / 2f,
                (base[6] + base[7]) / 2f,
                (base[8] + base[9]) / 2f,
            )
            current.copy(
                enabled = true,
                preset = EqualizerPreset.CUSTOM,
                tenBandLevelsDb = base,
                bandLevelsDb = foldedFive,
                matchedHeadphoneName = null,
            )
        }
    }

    fun applyHeadphoneCurve(curve: HeadphoneTargetCurve) {
        val ten = curve.tenBandDb
        val foldedFive = listOf(
            (ten[0] + ten[1]) / 2f,
            (ten[2] + ten[3]) / 2f,
            (ten[4] + ten[5]) / 2f,
            (ten[6] + ten[7]) / 2f,
            (ten[8] + ten[9]) / 2f,
        )
        updateAudioFx { current ->
            current.copy(
                enabled = true,
                preset = EqualizerPreset.CUSTOM,
                tenBandLevelsDb = ten,
                bandLevelsDb = foldedFive,
                matchedHeadphoneName = curve.modelName,
            )
        }
    }

    suspend fun createJamRoom(isPublic: Boolean = false, title: String? = null): Result<JamRoomState> = jam.open(isPublic, title)

    suspend fun joinJamRoom(code: String): Result<JamRoomState> = jam.join(code)

    fun leaveJamRoom() = jam.leave()

    suspend fun sendJamPulse(emoji: String) {
        jam.act("react", mapOf("emoji" to kotlinx.serialization.json.JsonPrimitive(emoji)))
    }

    suspend fun addTrackToJamRoom(track: Track): Result<JamRoomState> = jam.add(track)

    // ------------------------------------------------------------------ songs that repair themselves
    private val repairs = HashMap<String, Track?>()

    /**
     * YouTube has taken this song down. Finds the same recording from someone else, checks that it plays,
     * and puts it in its place here and in every playlist. False when there is nothing good enough.
     */
    suspend fun repair(goneId: String): Boolean {
        if (_playerState.value.jamRoom != null) return false
        val old = _playerState.value.queue.firstOrNull { it.id == goneId } ?: libraryRepository.getTrackById(goneId) ?: return false
        val fresh = if (goneId in repairs) repairs[goneId] else {
            val found = musicRepository.search("${old.title} ${old.artist}", com.groove.music.domain.model.SearchFilter.SONGS).getOrNull()?.tracks.orEmpty().filter { it.id != goneId }.take(8)
            val best = com.groove.music.data.remote.importer.TrackMatcher.best(old.title, old.artist, old.durationMs, found)
                ?.takeIf { it.second >= com.groove.music.data.remote.importer.TrackMatcher.CONFIDENT_SCORE }?.first
            best?.takeIf { withContext(Dispatchers.IO) { streamResolver.resolveStream(it.id).isSuccess } }.also { repairs[goneId] = it }
        } ?: return false
        libraryRepository.replaceEverywhere(goneId, fresh)
        cloudSyncRepository.scheduleVaultSync()
        val controller = mediaController ?: return false
        val s = _playerState.value
        val queue = s.queue.map { if (it.id == goneId) fresh.copy(isLiked = it.isLiked) else it }
        _playerState.update { it.copy(queue = queue, userAddedTrackIds = if (goneId in it.userAddedTrackIds) it.userAddedTrackIds + fresh.id else it.userAddedTrackIds) }
        for (i in s.queue.indices) if (s.queue[i].id == goneId && i < controller.mediaItemCount) controller.replaceMediaItem(i, toMediaItem(queue[i]))
        deck.tell("${old.title} was taken down, so Groove found it again")
        return true
    }

    fun setMixNote(note: String?) = _playerState.update { it.copy(mixNote = note) }

    private fun extractAmbientPalette(artworkUrl: String?) {
        if (artworkUrl == lastPaletteArtworkUrl) return
        lastPaletteArtworkUrl = artworkUrl
        paletteJob?.cancel()
        paletteJob = scope.launch {
            val palette = ambientPaletteExtractor.extractFromUrl(artworkUrl)
            _playerState.update { it.copy(ambientPalette = palette) }
        }
    }

    /** The song whose next one was made ready. */
    private var resolvedAfter: String? = null

    private fun preResolveUpcomingAndRadio(currentIdx: Int) {
        val queue = _playerState.value.queue
        resolvedAfter = queue.getOrNull(currentIdx)?.id
        val nextTrack = queue.getOrNull(currentIdx + 1)
        if (nextTrack != null && nextTrack.sourceType == AudioSourceType.STREAM) {
            scope.launch {
                val likedIds = libraryRepository.observeLikedTrackIds().first()
                val ready = albumVersionFor(nextTrack, likedIds)
                if (ready.id != nextTrack.id) swapUpcomingItem(currentIdx + 1, nextTrack.id, ready)
                withContext(Dispatchers.IO) { streamResolver.resolveStream(ready.id) }
            }
        }

        val currentTrack = queue.getOrNull(currentIdx) ?: return
        if (autoRadioEnabled && !jam.isGuest &&
            currentTrack.sourceType == AudioSourceType.STREAM &&
            currentIdx >= queue.lastIndex - (if (_playerState.value.jamRoom != null) 0 else 1)
        ) {
            fetchAndAppendRadio(currentTrack, playImmediately = false)
        }
    }

    private fun fetchAndAppendRadio(
        seedTrack: Track,
        playImmediately: Boolean,
        seedTracks: List<Track> = listOf(seedTrack),
    ) {
        if (radioFetchJob?.isActive == true || jam.isGuest) return
        val together = _playerState.value.jamRoom != null
        radioFetchJob = scope.launch {
            val dislikedIds = libraryRepository.observeDislikedTrackIds().first()
            val existingIds = _playerState.value.queue.map { it.id }.toSet() + dislikedIds
            val primarySeed = seedTracks.lastOrNull() ?: seedTrack
            val radioTracks = musicRepository.getUpNextRadio(primarySeed.id, existingIds)
                .getOrDefault(emptyList())
                .filterNot { it.id in dislikedIds }
                // In a room only two at a time, so anyone's own song still comes soon.
                .take(if (together) 2 else 15)

            // Someone may have opened, joined or left a room while this was being looked up.
            if (radioTracks.isNotEmpty() && !jam.isGuest) {
                val controller = readyController()
                val startAppendIdx = _playerState.value.queue.size
                _playerState.update {
                    it.copy(
                        queue = it.queue + radioTracks,
                        smartQueueActive = true,
                    )
                }
                controller.addMediaItems(radioTracks.map(::toMediaItem))
                if (playImmediately && startAppendIdx < _playerState.value.queue.size) {
                    controller.seekToDefaultPosition(startAppendIdx)
                    if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
                    controller.play()
                }
            }
        }
    }

    private fun updateHomeWidget() {
        val state = _playerState.value
        val track = state.currentTrack ?: return
        GrooveWidgetProvider.updateFromPlayback(
            context = context,
            title = track.title,
            artist = track.artist,
            artworkUrl = track.artworkUrl,
            isPlaying = state.isPlaying,
        )
    }

    private fun cancelCrossfadeOnService(controller: MediaController) {
        runCatching {
            controller.sendCustomCommand(
                SessionCommand(PlaybackService.CMD_CANCEL_CROSSFADE, Bundle.EMPTY),
                Bundle.EMPTY,
            )
        }
    }

    private fun toMediaItem(track: Track): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setArtworkUri(track.artworkUrl?.takeUnless { it.startsWith("groove-cover:") }?.let(Uri::parse))
            .build()

        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(track.playbackUri)
            .setCustomCacheKey(track.cacheKey)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun mapRepeatMode(media3Repeat: Int): RepeatMode = when (media3Repeat) {
        Player.REPEAT_MODE_ALL -> RepeatMode.ALL
        Player.REPEAT_MODE_ONE -> RepeatMode.ONE
        else -> RepeatMode.OFF
    }

    // Last on purpose: what starts here may answer at once and use anything above.
    init {
        connectController()
        observeSettingsAndStreams()
        observeLikedUpdates()
        observeVisualizerAndDevices()
        observeJamRoomState()
    }
}
