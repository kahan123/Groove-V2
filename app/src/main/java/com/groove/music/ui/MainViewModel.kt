package com.groove.music.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.groove.music.BuildConfig
import com.groove.music.data.local.backup.LibraryBackupManager
import com.groove.music.data.local.prefs.UserPreferencesDataStore
import com.groove.music.data.remote.cloud.CloudSyncRepository
import com.groove.music.data.remote.dto.AdminBroadcastMessageDto
import com.groove.music.data.remote.dto.AdminOverviewResponseDto
import com.groove.music.data.remote.dto.AdminUserDetailResponseDto
import com.groove.music.data.remote.dto.CloudHistoryStatsDto
import com.groove.music.data.remote.enrich.CoverArtEnricher
import com.groove.music.data.remote.enrich.EnrichedTrackMetadata
import com.groove.music.data.remote.lyrics.LyricTranslator
import com.groove.music.data.remote.lyrics.TranslatedLyricsResult
import com.groove.music.domain.model.AdminBroadcastMessage
import com.groove.music.domain.model.AppIconStyle
import com.groove.music.domain.model.AppUpdateInfo
import com.groove.music.domain.model.AudioQualityInfo
import com.groove.music.domain.model.AudioQualityPreference
import com.groove.music.domain.model.AudioSourceType
import com.groove.music.domain.model.CloudAccountState
import com.groove.music.domain.model.EqualizerPreset
import com.groove.music.domain.model.JamRoomState
import com.groove.music.domain.model.ListeningStats
import com.groove.music.domain.model.LyricsData
import com.groove.music.domain.model.PlayerState
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.ReverbPreset
import com.groove.music.domain.model.SavedCloudAccount
import com.groove.music.domain.model.SearchFilter
import com.groove.music.domain.model.SonicBlendResult
import com.groove.music.domain.model.StudioThemePack
import com.groove.music.domain.model.LyricsTiming
import com.groove.music.player.VoicePlan
import com.groove.music.player.VoiceRequest
import com.groove.music.domain.model.Track
import com.groove.music.domain.model.UserProfile
import com.groove.music.domain.model.UserSettings
import com.groove.music.domain.repository.LibraryRepository
import com.groove.music.domain.repository.LyricsRepository
import com.groove.music.domain.repository.MusicRepository
import com.groove.music.domain.repository.ProfileRepository
import com.groove.music.player.AppIconManager
import com.groove.music.player.HeadphoneTargetCurve
import com.groove.music.player.PlaybackController
import com.groove.music.player.DownloadNotificationHelper
import com.groove.music.player.PlayerCacheManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    val playbackController: PlaybackController,
    private val libraryRepository: LibraryRepository,
    private val lyricsRepository: LyricsRepository,
    private val musicRepository: MusicRepository,
    private val profileRepository: ProfileRepository,
    private val cacheManager: PlayerCacheManager,
    private val cloudSyncRepository: CloudSyncRepository,
    private val backupManager: LibraryBackupManager,
    private val lyricTranslator: LyricTranslator,
    private val coverArtEnricher: CoverArtEnricher,
    private val appIconManager: AppIconManager,
    private val downloadNotificationHelper: DownloadNotificationHelper,
    private val preferencesDataStore: UserPreferencesDataStore,
    private val voicePlayResolver: com.groove.music.player.VoicePlayResolver,
    /** Groove AI (Gemma on the server). */
    val ai: com.groove.music.data.remote.ai.GrooveAi,
    private val aiDj: com.groove.music.player.AiDj,
    /** Friends, profiles, messages, notifications and followed artists. */
    val social: com.groove.music.social.GrooveSocial,
    /** Plays parts of songs (lyric clips, hooks) without touching the queue. */
    val snippet: com.groove.music.player.SnippetPlayer,
    /** App-scoped Hooks queue with startup preloading on any network. */
    val hookFeedStore: com.groove.music.ui.screens.hooks.HookFeedStore,
    val downloads: com.groove.music.player.DownloadQueue,
) : ViewModel() {

    val playerState: StateFlow<PlayerState> = playbackController.playerState

    val playlists: StateFlow<List<Playlist>> = libraryRepository.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val userProfile: StateFlow<UserProfile?> = profileRepository.userProfile
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val userSettings: StateFlow<UserSettings> = profileRepository.userSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserSettings())

    val listeningStats: StateFlow<ListeningStats> = libraryRepository.observeListeningStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ListeningStats())

    val mostPlayedTracks: StateFlow<List<Track>> = libraryRepository.observeMostPlayedTracks(12)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val likedTracks: StateFlow<List<Track>> = libraryRepository.observeLikedTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val dislikedTracks: StateFlow<List<Track>> = libraryRepository.observeDislikedTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloadedTrackIds: StateFlow<Set<String>> = libraryRepository.observeDownloadedTracks()
        .map { list -> list.map { it.id }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val downloadingTrackIds: StateFlow<Set<String>> = cacheManager.downloadingTrackIds
    val cloudAccount: StateFlow<CloudAccountState> = cloudSyncRepository.accountState
    val savedAccounts: StateFlow<List<SavedCloudAccount>> = cloudSyncRepository.savedAccounts
    val activeMessages: StateFlow<List<AdminBroadcastMessage>> = cloudSyncRepository.activeMessages
    val cloudWrappedStats: StateFlow<CloudHistoryStatsDto?> = cloudSyncRepository.wrappedStats
    val jamRoom: StateFlow<JamRoomState?> = cloudSyncRepository.jamRoom

    private val _isAddingAnotherAccount = MutableStateFlow(false)
    val isAddingAnotherAccount: StateFlow<Boolean> = _isAddingAnotherAccount.asStateFlow()

    private val _adminMessages = MutableStateFlow<List<AdminBroadcastMessage>>(emptyList())
    val adminMessages: StateFlow<List<AdminBroadcastMessage>> = _adminMessages.asStateFlow()

    private val _isAdminMessageBusy = MutableStateFlow(false)
    val isAdminMessageBusy: StateFlow<Boolean> = _isAdminMessageBusy.asStateFlow()

    private val _sonicBlendResult = MutableStateFlow<SonicBlendResult?>(null)
    val sonicBlendResult: StateFlow<SonicBlendResult?> = _sonicBlendResult.asStateFlow()

    private val _isBlending = MutableStateFlow(false)
    val isBlending: StateFlow<Boolean> = _isBlending.asStateFlow()

    private val _availableUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    val availableUpdate: StateFlow<AppUpdateInfo?> = _availableUpdate.asStateFlow()

    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate: StateFlow<Boolean> = _isCheckingUpdate.asStateFlow()

    private val _lyrics = MutableStateFlow<LyricsData?>(null)
    val lyrics: StateFlow<LyricsData?> = _lyrics.asStateFlow()

    private val _isLyricsLoading = MutableStateFlow(false)
    val isLyricsLoading: StateFlow<Boolean> = _isLyricsLoading.asStateFlow()

    private val _translatedLyrics = MutableStateFlow<TranslatedLyricsResult?>(null)
    val translatedLyrics: StateFlow<TranslatedLyricsResult?> = _translatedLyrics.asStateFlow()

    private val _isTranslatingLyrics = MutableStateFlow(false)
    val isTranslatingLyrics: StateFlow<Boolean> = _isTranslatingLyrics.asStateFlow()

    private val _showLyricTranslation = MutableStateFlow(false)
    val showLyricTranslation: StateFlow<Boolean> = _showLyricTranslation.asStateFlow()

    private val _cacheSizeBytes = MutableStateFlow(0L)
    val cacheSizeBytes: StateFlow<Long> = _cacheSizeBytes.asStateFlow()

    val bulkDownloadProgress: StateFlow<Pair<Int, Int>?> = downloads.progress.map { p -> p?.takeIf { it.total > 1 }?.let { it.done to it.total } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _pendingImportUrl = MutableStateFlow<String?>(null)
    val pendingImportUrl: StateFlow<String?> = _pendingImportUrl.asStateFlow()

    private val _transientNotice = MutableStateFlow<String?>(null)
    val transientNotice: StateFlow<String?> = _transientNotice.asStateFlow()

    /** Groove AI is on and the listener is signed in. */
    fun aiAvailable(): Boolean = userSettings.value.aiEnabled && cloudAccount.value.isSignedIn

    fun updateAiEnabled(enabled: Boolean) {
        viewModelScope.launch { profileRepository.updateAiEnabled(enabled) }
    }

    fun updateAiDjEnabled(enabled: Boolean) {
        viewModelScope.launch { profileRepository.updateAiDjEnabled(enabled) }
    }

    // ------------------------------------------------------------------ social helpers
    /** Recent plays (for the "send a song" picker). */
    val recentHistory: StateFlow<List<com.groove.music.domain.model.Track>> =
        libraryRepository.observeRecentHistory(30).stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun searchSongs(q: String): List<com.groove.music.domain.model.Track> =
        musicRepository.search(q, SearchFilter.SONGS).getOrNull()?.tracks.orEmpty().take(12)

    /** A playlist with its songs loaded (library lists can be shallow). */
    suspend fun playlistWithTracks(pl: com.groove.music.domain.model.Playlist): com.groove.music.domain.model.Playlist =
        if (pl.tracks.isNotEmpty()) pl else libraryRepository.observePlaylistWithTracks(pl.id).first() ?: pl

    /** A screen to open, set by a notification tap (e.g. "chat/<userId>"). */
    private val _pendingRoute = MutableStateFlow<String?>(null)
    val pendingRoute: StateFlow<String?> = _pendingRoute.asStateFlow()
    fun openRoute(route: String?) {
        _pendingRoute.value = route?.takeIf { it.isNotBlank() }
    }
    fun consumeRoute() {
        _pendingRoute.value = null
    }

    // ------------------------------------------------------------------ public playlists and steals
    suspend fun publicPlaylists(q: String, sort: String): List<com.groove.music.data.remote.dto.PublicPlaylistDto> =
        cloudSyncRepository.publicPlaylists(q, sort).getOrDefault(emptyList())

    suspend fun publicPlaylist(id: String) = cloudSyncRepository.publicPlaylist(id)

    suspend fun stealPlaylist(publicId: String) = cloudSyncRepository.stealPlaylist(publicId)

    suspend fun myPublicPlaylists(): List<com.groove.music.data.remote.dto.PublicPlaylistDto> =
        cloudSyncRepository.myPublicPlaylists().getOrDefault(emptyList())

    /** Makes a playlist public (returns its public copy) or private again (returns null). */
    suspend fun setPlaylistPublic(playlistId: String, public: Boolean): Result<com.groove.music.data.remote.dto.PublicPlaylistDto?> =
        if (public) cloudSyncRepository.publishPlaylist(playlistId).map { it }
        else cloudSyncRepository.unpublishPlaylist(playlistId).map { null }

    /** Admin: saves a copy of a listener's playlist into your own library. */
    fun adminCopyPlaylist(pl: com.groove.music.data.remote.dto.AdminPlaylistDto) {
        viewModelScope.launch {
            val tracks = pl.tracks.filter { it.id.isNotBlank() }.map {
                com.groove.music.domain.model.Track(id = it.id, title = it.title, artist = it.artist, album = it.album, artworkUrl = it.artworkUrl, durationMs = it.durationMs, addedAt = System.currentTimeMillis())
            }
            if (tracks.isEmpty()) return@launch
            val saved = libraryRepository.saveQueueAsPlaylist(pl.name, tracks)
            cloudSyncRepository.trackAction("admin_copy_playlist", targetId = saved.id, targetTitle = pl.name, triggerVaultSync = true)
            _transientNotice.value = "Added \"${pl.name}\" to your library"
        }
    }

    // ------------------------------------------------------------------ Groove AI actions
    /** Saves songs as a new playlist with a name, description and Porcelain cover. */
    fun saveAiPlaylist(name: String, description: String, tracks: List<com.groove.music.domain.model.Track>, cover: String?) {
        viewModelScope.launch {
            val pl = libraryRepository.saveQueueAsPlaylist(name, tracks)
            libraryRepository.renamePlaylist(pl.id, name, description)
            if (cover != null) libraryRepository.setPlaylistCover(pl.id, cover)
            cloudSyncRepository.trackAction("playlist_create_ai", targetId = pl.id, targetTitle = name, triggerVaultSync = true)
            _transientNotice.value = "Saved \"$name\""
        }
    }

    /** A name, description and cover idea for one of your playlists. */
    suspend fun suggestPlaylistIdea(playlistId: String): com.groove.music.data.remote.ai.GrooveAi.PlaylistIdea {
        val tracks = libraryRepository.observePlaylistWithTracks(playlistId).first()?.tracks.orEmpty()
        if (tracks.size < 2) throw com.groove.music.data.remote.ai.AiException("Add a few songs first.")
        return ai.playlist(tracks)
    }

    fun setPlaylistCover(playlistId: String, cover: String?) {
        viewModelScope.launch {
            libraryRepository.setPlaylistCover(playlistId, cover)
            cloudSyncRepository.trackAction("playlist_cover", targetId = playlistId, triggerVaultSync = true)
        }
    }

    fun renameBlendPlaylist(playlistId: String, name: String, description: String) {
        viewModelScope.launch {
            libraryRepository.renamePlaylist(playlistId, name, description)
            libraryRepository.setPlaylistCover(playlistId, com.groove.music.ui.design.coverFor(name))
            cloudSyncRepository.trackAction("playlist_rename", targetId = playlistId, targetTitle = name, triggerVaultSync = true)
            _transientNotice.value = "Your blend is now \"$name\""
        }
    }

    fun replaceUpcoming(tracks: List<com.groove.music.domain.model.Track>) = playbackController.replaceUpcoming(tracks)

    /** Host: a "finish the line" quiz from the room's songs. */
    suspend fun startJamQuiz() {
        val room = jamRoom.value ?: return
        val from = room.currentIndex.coerceAtLeast(0)
        val quiz = ai.quiz(room.queue.drop(from).take(10))
        cloudSyncRepository.startJamQuiz(
            room.roomCode,
            quiz.questions.map { com.groove.music.data.remote.dto.JamQuizQuestionDto(it.title, it.artist, it.start, it.options, it.answer) },
        ).getOrElse { throw com.groove.music.data.remote.ai.AiException(it.message ?: "Couldn't start the quiz") }
    }

    fun endJamQuiz() {
        val room = jamRoom.value ?: return
        viewModelScope.launch { cloudSyncRepository.endJamQuiz(room.roomCode) }
    }

    /** Returns (correct, index of the right option). */
    suspend fun answerJamQuiz(gameId: String, questionIndex: Int, choice: Int): Pair<Boolean, Int> {
        val room = jamRoom.value ?: throw com.groove.music.data.remote.ai.AiException("You've left the room.")
        return cloudSyncRepository.answerJamQuiz(room.roomCode, gameId, questionIndex, choice, room.isHost)
            .getOrElse { throw com.groove.music.data.remote.ai.AiException(it.message ?: "Couldn't send your answer") }
    }

    /** Shows a short message at the bottom of the screen. */
    fun showNotice(message: String) {
        _transientNotice.value = message
    }

    private val _adminOverview = MutableStateFlow<AdminOverviewResponseDto?>(null)
    val adminOverview: StateFlow<AdminOverviewResponseDto?> = _adminOverview.asStateFlow()

    private val _adminUserDetail = MutableStateFlow<AdminUserDetailResponseDto?>(null)
    val adminUserDetail: StateFlow<AdminUserDetailResponseDto?> = _adminUserDetail.asStateFlow()

    private val _isAdminLoading = MutableStateFlow(false)
    val isAdminLoading: StateFlow<Boolean> = _isAdminLoading.asStateFlow()

    private val _isAdminDetailLoading = MutableStateFlow(false)
    val isAdminDetailLoading: StateFlow<Boolean> = _isAdminDetailLoading.asStateFlow()

    private val _adminError = MutableStateFlow<String?>(null)
    val adminError: StateFlow<String?> = _adminError.asStateFlow()

    private var isInForeground = true

    init {
        // Signed in: this phone can be reached by push, and only checks for messages itself when it can't be.
        // (While Groove is open the screens keep up with messages; twice was once too many.)
        viewModelScope.launch {
            cloudAccount.map { if (it.isSignedIn) it.userId else null }
                .distinctUntilChanged()
                .collectLatest { user ->
                    if (user == null) {
                        social.clearActiveUser()
                        return@collectLatest
                    }
                    social.activateUser(user)
                    val token = com.groove.music.social.GroovePush.token() ?: run {
                        if (com.groove.music.social.GroovePush.configured) delay(3_000L)
                        com.groove.music.social.GroovePush.token()
                    }
                    if (token != null && runCatching { social.registerPush(token) }.isSuccess) return@collectLatest
                    var messages: Int? = null
                    var notes: Int? = null
                    val told = LinkedHashSet<String>()
                    while (true) {
                        delay(5 * 60_000L)
                        if (isInForeground) {
                            messages = null
                            notes = null
                            continue
                        }
                        val b = social.syncNow(includePresence = false) ?: continue
                        if (messages != null && b.messages > messages) {
                            social.conversationsFlow.value.orEmpty().filter { !it.muted && it.unread > 0 && told.add("m${it.convId}${it.lastAt}") }.forEach { c ->
                                com.groove.music.social.GroovePush.show(context, c.with.username.ifBlank { "Groove" }, c.last?.preview.orEmpty().ifBlank { "New message" }, mapOf("type" to "message", "with" to c.with.id))
                            }
                        }
                        if (notes != null && b.notifications > notes) {
                            social.notificationsFlow.value.orEmpty().filter { it.readAt == null && told.add("n${it.id}") }.take(3).forEach { n ->
                                com.groove.music.social.GroovePush.show(context, n.title.ifBlank { "Groove" }, n.body, buildMap { put("type", n.type); n.fromUserId?.let { put("userId", it) }; putAll(n.data) })
                            }
                        }
                        messages = b.messages
                        notes = b.notifications
                    }
                }
        }
        viewModelScope.launch { downloads.notices.collect { _transientNotice.value = it } }
        downloads.resume()
        // AI credits: load when AI is on and someone is signed in, then refresh every 10 minutes.
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(userSettings, cloudAccount) { st, acc -> if (st.aiEnabled && acc.isSignedIn) acc.userId else null }
                .distinctUntilChanged()
                .collectLatest { user ->
                    if (user == null) {
                        ai.clearQuota()
                        return@collectLatest
                    }
                    while (true) {
                        runCatching { ai.refreshQuota() }
                        delay(10 * 60_000L)
                    }
                }
        }
        // The AI DJ runs while it's switched on and the listener is signed in.
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(userSettings, cloudAccount) { st, acc -> st.aiEnabled && st.aiDjEnabled && acc.isSignedIn }
                .distinctUntilChanged()
                .collect { aiDj.setEnabled(it) }
        }
        viewModelScope.launch {
            profileRepository.ensureProfileInitialized()
            refreshCacheSize()
            checkForAppUpdates(silent = true)
        }

        // "I'm here", and what's playing, every two minutes while there's something to say.
        viewModelScope.launch {
            while (true) {
                delay(120_000L)
                if (isInForeground || playerState.value.isPlaying) tellPresence()
            }
        }

        viewModelScope.launch {
            playerState
                .map { it.currentTrack }
                .distinctUntilChanged { old, new -> old?.id == new?.id }
                .collect { track ->
                    _translatedLyrics.value = null
                    _showLyricTranslation.value = false
                    if (track == null) {
                        _lyrics.value = null
                        _isLyricsLoading.value = false
                    } else {
                        fetchLyrics(track)
                    }
                }
        }
    }

    /** For friends, and so another device can offer to carry on from here. Nothing is said in a private session. */
    private suspend fun tellPresence() {
        if (!cloudSyncRepository.accountState.value.isSignedIn) return
        val state = playerState.value
        val hidden = state.incognitoMode
        cloudSyncRepository.sendPresenceHeartbeat(
            track = if (hidden) null else state.currentTrack,
            isPlaying = !hidden && state.isPlaying,
            queue = if (hidden) emptyList() else state.queue.drop(state.currentIndex.coerceAtLeast(0)).filter { !it.isLocal }.take(40),
            positionMs = state.positionMs,
        )
    }

    private var sliderTelemetryJob: Job? = null
    private var lastForegroundLook = 0L

    fun recordAppOpened(intentAction: String?) {
        cloudSyncRepository.trackAction(
            type = "app_open",
            targetTitle = BuildConfig.VERSION_NAME,
            numericValue = BuildConfig.VERSION_CODE.toLong(),
            metadata = mapOf("intentAction" to (intentAction ?: "LAUNCHER")),
        )
    }

    /** An account created a moment ago (it gets the welcome and the tour). */
    val newAccountId: StateFlow<String?> get() = cloudSyncRepository.newAccount
    fun consumeNewAccount() = cloudSyncRepository.consumeNewAccount()

    fun onAppForeground() {
        isInForeground = true
        com.groove.music.social.GroovePush.isAppForeground = true
        cloudSyncRepository.trackAction("app_foreground")
        cloudSyncRepository.pullIfStale()
        // Coming back after a while: is the sign-in still good, and is there a word from the Groove team?
        val now = System.currentTimeMillis()
        if (now - lastForegroundLook < 10 * 60_000L) return
        lastForegroundLook = now
        viewModelScope.launch {
            if (!cloudSyncRepository.accountState.value.isSignedIn) return@launch
            cloudSyncRepository.refreshSession()
            tellPresence()
        }
    }

    fun onAppBackground() {
        isInForeground = false
        com.groove.music.social.GroovePush.isAppForeground = false
        playbackController.flushPlaybackTelemetry()
        com.groove.music.social.GroovePush.currentActiveChatUserId = null
        viewModelScope.launch { tellPresence() }
        cloudSyncRepository.flushEverythingNow()
    }

    private fun scheduleFxSliderTelemetry(type: String, metadata: Map<String, String>) {
        sliderTelemetryJob?.cancel()
        sliderTelemetryJob = viewModelScope.launch {
            delay(650L)
            cloudSyncRepository.trackAction(type = type, metadata = metadata, triggerVaultSync = true)
        }
    }

    private var lyricsJob: Job? = null
    private var translateJob: Job? = null

    // Lyrics timing: your fix (per song), the community's, and an automatic shift past video intros.
    private val myLyricsOffset = MutableStateFlow<Pair<String, Long?>?>(null)
    private val communityLyricsOffset = MutableStateFlow<Pair<String, Long>?>(null)
    private var lyricsShareJob: Job? = null

    val lyricsTiming: StateFlow<LyricsTiming> = kotlinx.coroutines.flow.combine(
        playerState.map { Triple(it.currentTrack, it.durationMs, it.leadingSegment) }.distinctUntilChanged(),
        _lyrics,
        myLyricsOffset,
        communityLyricsOffset,
    ) { (track, duration, leading), lyr, mine, community ->
        LyricsTiming.resolve(
            hasSyncedLyrics = lyr?.hasSyncedLyrics == true && lyr.trackId == track?.id,
            mine = mine?.takeIf { it.first == track?.id }?.second,
            community = community?.takeIf { it.first == track?.id }?.second,
            isAlbumAudio = track?.albumAudioOf != null,
            audioDurationMs = duration,
            lyricsDurationMs = lyr?.sourceDurationMs,
            leading = leading,
        )
    }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, LyricsTiming())

    /** Saves your timing fix for the playing song (null clears it) and shares it with other listeners. */
    fun setLyricsOffset(offsetMs: Long?) {
        val track = playerState.value.currentTrack ?: return
        val clean = offsetMs?.let { (it.coerceIn(-30_000L, 60_000L) / 50L) * 50L }
        myLyricsOffset.value = track.id to clean
        viewModelScope.launch {
            libraryRepository.saveLyricsOffset(track.id, clean)
            cloudSyncRepository.trackAction("lyrics_timing", targetId = track.id, targetTitle = track.title, triggerVaultSync = true)
        }
        lyricsShareJob?.cancel()
        lyricsShareJob = viewModelScope.launch {
            delay(2_000L)
            cloudSyncRepository.shareLyricsOffset(track.id, clean)
        }
    }

    private fun fetchLyrics(track: Track) {
        // Cancel the previous request so a slow response for an old song can't replace this song's lyrics.
        lyricsJob?.cancel()
        translateJob?.cancel()
        _isTranslatingLyrics.value = false
        _lyrics.value = null
        communityLyricsOffset.value = null
        lyricsJob = viewModelScope.launch {
            _isLyricsLoading.value = true
            myLyricsOffset.value = track.id to libraryRepository.getLyricsOffset(track.id)?.first
            if (!track.isLocal) {
                launch { cloudSyncRepository.fetchCommunityLyricsOffset(track.id)?.let { communityLyricsOffset.value = track.id to it } }
            }
            val fetched = lyricsRepository.getLyrics(track).getOrNull()
            if (playerState.value.currentTrack?.id != track.id) return@launch
            _lyrics.value = fetched
            _isLyricsLoading.value = false
            if (fetched != null) {
                cloudSyncRepository.trackAction(
                    type = "lyrics_load",
                    targetId = track.id,
                    targetTitle = track.title,
                    metadata = mapOf("synced" to fetched.hasSyncedLyrics.toString()),
                )
            }
        }
    }

    fun toggleTranslateLyrics() {
        val nextShow = !_showLyricTranslation.value
        _showLyricTranslation.value = nextShow
        if (!nextShow) return
        val currentLyrics = _lyrics.value ?: return
        val track = playerState.value.currentTrack ?: return
        cloudSyncRepository.trackAction("lyrics_translate", targetId = track.id, targetTitle = track.title)
        if (_translatedLyrics.value != null) return

        val linesToTranslate = if (currentLyrics.hasSyncedLyrics) {
            currentLyrics.syncedLines.map { it.text }
        } else {
            currentLyrics.plainText?.lines()?.filter { it.isNotBlank() }.orEmpty()
        }
        if (linesToTranslate.isEmpty()) return

        translateJob?.cancel()
        translateJob = viewModelScope.launch {
            _isTranslatingLyrics.value = true
            // Groove AI keeps the feel and romanizes the way people type; Google is the fallback.
            val translated = (if (aiAvailable()) runCatching { ai.translate(track, linesToTranslate) }.getOrNull() else null)
                ?.takeIf { it.lineTranslations.isNotEmpty() }
                ?: lyricTranslator.translateLines(track.id, linesToTranslate)
            if (playerState.value.currentTrack?.id == track.id) _translatedLyrics.value = translated
            _isTranslatingLyrics.value = false
        }
    }

    fun toggleLike(played: Track) {
        viewModelScope.launch {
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
            // Waits for Wi-Fi by itself.
            if (likedNow && !track.isLocal && userSettings.value.autoCacheLikedWifi && libraryRepository.getTrackById(track.id)?.isDownloaded != true) {
                downloads.add(listOf(track), wifi = true, quiet = true)
            }
        }
    }

    fun toggleDislike(track: Track) {
        viewModelScope.launch {
            val dislikedNow = libraryRepository.toggleDislike(track)
            if (dislikedNow) {
                preferencesDataStore.clearUndislikedTrackId(track.id)
                preferencesDataStore.recordUnlikedTrackId(track.id)
                playbackController.removeDislikedFromUpcomingQueue(track.id)
                _transientNotice.value = "Hidden \"${track.title}\" from Smart Queue"
            } else {
                preferencesDataStore.recordUndislikedTrackId(track.id)
                _transientNotice.value = "Removed dislike for \"${track.title}\""
            }
            cloudSyncRepository.trackAction(
                type = if (dislikedNow) "track_dislike" else "track_undislike",
                targetId = track.id,
                targetTitle = track.title,
                targetSubtitle = track.artist,
                triggerVaultSync = true,
            )
        }
    }

    /** Saves a song, or takes a saved one off the phone. [wifi]: Groove chose it itself, so it waits for Wi-Fi. */
    suspend fun toggleSaved(track: Track, wifi: Boolean = false) {
        val kept = libraryRepository.getTrackById(track.id)
        if (kept?.isDownloaded == true) {
            cacheManager.removeDownloadedTrack(kept)
            if (!wifi) _transientNotice.value = "${track.title} is off this phone"
        } else if (track.id in downloads.pending.value) {
            downloads.drop(track.id)
        } else {
            downloads.add(listOf(track), wifi = wifi, quiet = wifi)
            if (!wifi) _transientNotice.value = "Saving ${track.title}"
        }
        refreshCacheSize()
    }

    fun downloadToggle(track: Track) {
        viewModelScope.launch { toggleSaved(track) }
    }

    fun downloadPlaylistBulk(tracks: List<Track>) {
        viewModelScope.launch {
            val kept = libraryRepository.getTracks(tracks.map { it.id })
            val more = tracks.filter { !it.isLocal && kept[it.id]?.isDownloaded != true }
            if (more.isEmpty()) _transientNotice.value = "They’re all saved already"
            else downloads.add(more)
        }
    }

    suspend fun autoFetchTrackMetadata(track: Track): Result<EnrichedTrackMetadata> {
        cloudSyncRepository.trackAction("track_metadata_autofetch", targetId = track.id, targetTitle = track.title)
        return coverArtEnricher.lookupMetadata(track.title, track.artist)
    }

    fun saveEditedTrackMetadata(
        trackId: String,
        title: String,
        artist: String,
        album: String?,
        artworkUrl: String?,
    ) {
        viewModelScope.launch {
            libraryRepository.updateTrackMetadata(trackId, title, artist, album, artworkUrl)
            cloudSyncRepository.trackAction(
                type = "track_metadata_edit",
                targetId = trackId,
                targetTitle = title,
                targetSubtitle = artist,
                triggerVaultSync = true,
            )
            _transientNotice.value = "Saved"
        }
    }

    fun submitIncomingImportUrl(url: String) {
        _pendingImportUrl.value = url
    }

    fun consumePendingImportUrl() {
        _pendingImportUrl.value = null
    }

    fun playIncomingSharedVideoId(videoId: String) {
        viewModelScope.launch {
            _transientNotice.value = "Opening shared track in Groove..."
            val radio = musicRepository.getUpNextRadio(videoId).getOrNull().orEmpty()
            val resolvedTrack = radio.firstOrNull { it.id == videoId }
                ?: musicRepository.search(videoId, SearchFilter.SONGS).getOrNull()?.tracks?.firstOrNull()
                ?: Track(
                    id = videoId,
                    title = "Shared Track ($videoId)",
                    artist = "YouTube Music",
                    durationMs = 0L,
                    sourceType = AudioSourceType.STREAM,
                    streamQuality = AudioQualityInfo.DefaultStream,
                )
            playbackController.playTrackSmart(resolvedTrack)
        }
    }

    /** Plays the best song match for a search (used for songs an import couldn't match). */
    fun playSearchQuery(query: String) {
        if (query.isBlank()) return
        viewModelScope.launch {
            val top = musicRepository.search(query, SearchFilter.SONGS).getOrNull()?.tracks?.firstOrNull()
            if (top != null) playbackController.playTrackSmart(top) else _transientNotice.value = "No songs found for \"$query\""
        }
    }

    /** "Hey Google, play X on Groove": finds what was asked for and plays it. */
    fun playVoiceRequest(request: VoiceRequest) {
        viewModelScope.launch {
            val plan = runCatching {
                voicePlayResolver.resolve(request, somethingLoaded = playerState.value.currentTrack != null)
            }.getOrElse { VoicePlan.Nothing(it.message ?: "Couldn't find that") }
            playbackController.playVoicePlan(plan)?.let { _transientNotice.value = it }
        }
    }

    fun importSharedGroovePlaylist(url: String) {
        viewModelScope.launch {
            _transientNotice.value = "Importing shared playlist…"
            cloudSyncRepository.importFromShareCode(url)
                .onSuccess { pl ->
                    _transientNotice.value = "Imported \"${pl.name}\" (${pl.trackCount} tracks)"
                }
                .onFailure { err ->
                    _transientNotice.value = err.message ?: "Failed to open shared playlist"
                }
        }
    }

    fun sharePlaylistToCloud(playlistId: String, onLinkReady: (String) -> Unit) {
        viewModelScope.launch {
            val playlist = libraryRepository.observePlaylistWithTracks(playlistId).first()
                ?: playlists.value.firstOrNull { it.id == playlistId }
            if (playlist == null || playlist.tracks.isEmpty()) {
                _transientNotice.value = "Add at least one track before sharing"
                return@launch
            }
            cloudSyncRepository.sharePlaylistPublic(playlist)
                .onSuccess { made -> onLinkReady(made.shareUrl) }
                .onFailure { err -> _transientNotice.value = err.message ?: "Share failed" }
        }
    }

    fun exportVaultBackup(uri: Uri) {
        viewModelScope.launch {
            backupManager.exportToUri(uri)
                .onSuccess {
                    cloudSyncRepository.trackAction("backup_export", targetTitle = it)
                    _transientNotice.value = it
                }
                .onFailure { _transientNotice.value = it.message ?: "Export failed" }
        }
    }

    fun importVaultBackup(uri: Uri) {
        viewModelScope.launch {
            backupManager.importFromUri(uri)
                .onSuccess {
                    cloudSyncRepository.trackAction("backup_import", targetTitle = it, triggerVaultSync = true)
                    _transientNotice.value = it
                }
                .onFailure { _transientNotice.value = it.message ?: "Restore failed" }
        }
    }

    // Cloud Account Auth, Multi-Account Switcher & Bidirectional Sync
    fun registerCloudAccount(email: String, password: String, username: String) {
        viewModelScope.launch {
            cloudSyncRepository.register(email, password, username)
                .onSuccess {
                    playbackController.clearForAccountSwitch()
                    _isAddingAnotherAccount.value = false
                }
        }
    }

    fun loginCloudAccount(email: String, password: String) {
        viewModelScope.launch {
            cloudSyncRepository.login(email, password)
                .onSuccess {
                    playbackController.clearForAccountSwitch()
                    _isAddingAnotherAccount.value = false
                }
        }
    }

    fun clearAuthMessages() = cloudSyncRepository.clearStatusMessages()

    /** Forgot-password flow state for the sign-in screen. */
    data class ResetFlow(val step: Int = 0, val email: String = "", val busy: Boolean = false, val message: String? = null, val error: String? = null)

    private val _resetFlow = MutableStateFlow(ResetFlow())
    val resetFlow: StateFlow<ResetFlow> = _resetFlow.asStateFlow()

    fun startPasswordReset(email: String) {
        if (email.isBlank()) { _resetFlow.value = ResetFlow(step = 1, error = "Enter your email first."); return }
        _resetFlow.value = ResetFlow(step = 1, email = email.trim(), busy = true)
        viewModelScope.launch {
            cloudSyncRepository.requestPasswordReset(email)
                .onSuccess { _resetFlow.value = ResetFlow(step = 2, email = email.trim(), message = it) }
                .onFailure { _resetFlow.value = ResetFlow(step = 1, email = email.trim(), error = it.message ?: "Couldn't send the code.") }
        }
    }

    fun confirmPasswordReset(code: String, newPassword: String) {
        val email = _resetFlow.value.email
        _resetFlow.value = _resetFlow.value.copy(busy = true, error = null)
        viewModelScope.launch {
            cloudSyncRepository.confirmPasswordReset(email, code, newPassword)
                .onSuccess { _resetFlow.value = ResetFlow(step = 3, email = email, message = it) }
                .onFailure { _resetFlow.value = _resetFlow.value.copy(busy = false, error = it.message ?: "That code didn't work.") }
        }
    }

    fun showPasswordReset(show: Boolean) { _resetFlow.value = if (show) ResetFlow(step = 1) else ResetFlow() }

    fun openAddAccountScreen() {
        cloudSyncRepository.clearStatusMessages()
        _isAddingAnotherAccount.value = true
    }

    fun closeAddAccountScreen() {
        _isAddingAnotherAccount.value = false
        cloudSyncRepository.clearStatusMessages()
    }

    fun switchSavedAccount(userId: String) {
        viewModelScope.launch {
            com.groove.music.social.GroovePush.token()?.let { runCatching { social.unregisterPush(it) } }
            hookFeedStore.clearForAccountSwitch()
            social.clearActiveUser()
            playbackController.clearForAccountSwitch()
            cloudSyncRepository.switchSavedAccount(userId)
                .onSuccess {
                    _isAddingAnotherAccount.value = false
                    _transientNotice.value = "Switched account cleanly"
                }
                .onFailure { err ->
                    _transientNotice.value = err.message ?: "Unable to switch account"
                }
        }
    }

    fun removeSavedAccount(userId: String) {
        viewModelScope.launch {
            if (cloudAccount.value.userId == userId) {
                com.groove.music.social.GroovePush.token()?.let { runCatching { social.unregisterPush(it) } }
                hookFeedStore.clearForAccountSwitch()
                social.clearActiveUser(deleteDiskForUserId = userId)
                playbackController.clearForAccountSwitch()
            }
            cloudSyncRepository.removeSavedAccount(userId)
        }
    }

    fun syncCloudVaultNow() {
        viewModelScope.launch { cloudSyncRepository.syncBidirectional() }
    }

    /** Signs out properly: no more push for this account here, its queue goes, and what changed is uploaded first. */
    suspend fun leaveAccount() {
        com.groove.music.social.GroovePush.token()?.let { runCatching { social.unregisterPush(it) } }
        hookFeedStore.clearForAccountSwitch()
        social.clearActiveUser()
        playbackController.clearForAccountSwitch()
        cloudSyncRepository.signOut()
    }

    suspend fun eraseAccount(): Result<Unit> {
        val uid = cloudAccount.value.userId
        val token = com.groove.music.social.GroovePush.token()
        return cloudSyncRepository.deleteAccount().onSuccess {
            token?.let { runCatching { social.unregisterPush(it) } }
            hookFeedStore.clearForAccountSwitch()
            social.clearActiveUser(deleteDiskForUserId = uid)
            playbackController.clearForAccountSwitch()
        }
    }

    /** Signs in; someone else's queue doesn't stay behind. */
    suspend fun <T> enterAccount(signIn: suspend () -> Result<T>): Result<T> {
        val before = preferencesDataStore.getLastLibraryOwnerId()
        return signIn().onSuccess { if (before != null && before != preferencesDataStore.getLastLibraryOwnerId()) playbackController.clearForAccountSwitch() }
    }

    fun signOutCloudAccount() {
        viewModelScope.launch { leaveAccount() }
    }

    fun deleteCloudAccount() {
        viewModelScope.launch { eraseAccount() }
    }

    fun dismissBroadcastMessage(messageId: String) {
        viewModelScope.launch { cloudSyncRepository.dismissBroadcastMessage(messageId) }
    }

    fun clearCloudMessages() = cloudSyncRepository.clearStatusMessages()

    fun addTrackToPlaylist(playlistId: String, track: Track) {
        viewModelScope.launch {
            libraryRepository.addTrackToPlaylist(playlistId, track)
            cloudSyncRepository.trackAction(
                type = "playlist_add_track",
                targetId = playlistId,
                targetTitle = track.title,
                targetSubtitle = track.artist,
                metadata = mapOf("trackId" to track.id),
                triggerVaultSync = true,
            )
        }
    }

    fun createPlaylistWithTrack(name: String, track: Track) {
        viewModelScope.launch {
            val created = libraryRepository.createPlaylist(name = name, initialTrack = track)
            cloudSyncRepository.trackAction(
                type = "playlist_create",
                targetId = created.id,
                targetTitle = created.name,
                targetSubtitle = track.title,
                numericValue = 1L,
                triggerVaultSync = true,
            )
        }
    }

    fun saveQueueAsPlaylist(name: String) {
        val queue = playerState.value.queue
        if (queue.isEmpty()) return
        viewModelScope.launch {
            val saved = libraryRepository.saveQueueAsPlaylist(name, queue)
            cloudSyncRepository.trackAction(
                type = "playlist_save_queue",
                targetId = saved.id,
                targetTitle = saved.name,
                numericValue = saved.trackCount.toLong(),
                triggerVaultSync = true,
            )
        }
    }

    // Audio FX & DSP Controls
    fun selectEqualizerPreset(preset: EqualizerPreset) {
        playbackController.selectEqualizerPreset(preset, saveForCurrentDevice = true)
        cloudSyncRepository.trackAction("eq_preset_select", targetTitle = preset.name, triggerVaultSync = true)
    }

    fun toggleAudioFx(enabled: Boolean) {
        playbackController.updateAudioFx { it.copy(enabled = enabled) }
        cloudSyncRepository.trackAction("fx_toggle", targetTitle = enabled.toString(), triggerVaultSync = true)
    }

    fun updateEqualizerBand(bandIndex: Int, gainDb: Float) {
        playbackController.updateAudioFx { current ->
            val mutable = current.bandLevelsDb.toMutableList()
            if (bandIndex in mutable.indices) {
                mutable[bandIndex] = gainDb.coerceIn(-12f, 12f)
            }
            current.copy(
                enabled = true,
                preset = EqualizerPreset.CUSTOM,
                bandLevelsDb = mutable,
            )
        }
        scheduleFxSliderTelemetry("eq_band_change", mapOf("band" to bandIndex.toString(), "db" to "%.1f".format(gainDb)))
    }

    fun updateBassBoost(strength: Int) {
        playbackController.updateAudioFx {
            it.copy(enabled = true, bassBoostStrength = strength.coerceIn(0, 1000))
        }
        scheduleFxSliderTelemetry("bass_boost_change", mapOf("strength" to strength.toString()))
    }

    fun setPlaybackSpeed(speed: Float) {
        playbackController.setPlaybackSpeed(speed)
        scheduleFxSliderTelemetry("playback_speed_change", mapOf("speed" to "%.2f".format(speed)))
    }

    fun setPlaybackPitch(pitch: Float) {
        playbackController.setPlaybackPitch(pitch)
        scheduleFxSliderTelemetry("playback_pitch_change", mapOf("pitch" to "%.2f".format(pitch)))
    }

    fun selectReverbPreset(preset: ReverbPreset) {
        playbackController.updateAudioFx { it.copy(enabled = true, reverbPreset = preset) }
        cloudSyncRepository.trackAction("reverb_change", targetTitle = preset.name, triggerVaultSync = true)
    }

    fun toggleLoudnessNormalize(enabled: Boolean) {
        playbackController.updateAudioFx { it.copy(enabled = it.enabled || enabled, loudnessNormalize = enabled) }
        cloudSyncRepository.trackAction("loudness_toggle", targetTitle = enabled.toString(), triggerVaultSync = true)
    }

    fun applySlowedReverbPreset() {
        playbackController.updateAudioFx {
            it.copy(
                enabled = true,
                preset = EqualizerPreset.LATE_NIGHT,
                bandLevelsDb = EqualizerPreset.LATE_NIGHT.bandsDb,
                bassBoostStrength = 420,
                playbackSpeed = 0.84f,
                playbackPitch = 0.86f,
                reverbPreset = ReverbPreset.LARGE_HALL,
            )
        }
        cloudSyncRepository.trackAction("slowed_reverb_apply", triggerVaultSync = true)
    }

    fun applyNightcorePreset() {
        playbackController.updateAudioFx {
            it.copy(
                enabled = true,
                preset = EqualizerPreset.ELECTRONIC,
                bandLevelsDb = EqualizerPreset.ELECTRONIC.bandsDb,
                bassBoostStrength = 460,
                playbackSpeed = 1.22f,
                playbackPitch = 1.18f,
                reverbPreset = ReverbPreset.NONE,
            )
        }
        cloudSyncRepository.trackAction("nightcore_apply", triggerVaultSync = true)
    }

    fun scanLocalAudio() {
        viewModelScope.launch {
            val count = libraryRepository.scanLocalAudio()
            cloudSyncRepository.trackAction("local_scan", numericValue = count.toLong(), triggerVaultSync = true)
        }
    }

    fun updateProfile(username: String, avatarIndex: Int, avatarColorArgb: Long) {
        viewModelScope.launch {
            cloudSyncRepository.syncProfileMetadata(username, avatarIndex, avatarColorArgb).onFailure { _transientNotice.value = it.message }
        }
    }

    fun updateCrossfadeSeconds(seconds: Int) {
        viewModelScope.launch {
            profileRepository.updateCrossfadeSeconds(seconds)
            cloudSyncRepository.trackAction("setting_change", targetId = "crossfadeSeconds", numericValue = seconds.toLong(), triggerVaultSync = true)
        }
    }

    fun updateQualityPreference(preference: AudioQualityPreference) {
        viewModelScope.launch {
            profileRepository.updateQualityPreference(preference)
            cloudSyncRepository.trackAction("setting_change", targetId = "qualityPreference", targetTitle = preference.name, triggerVaultSync = true)
        }
    }

    fun updateAutoRadioEnabled(enabled: Boolean) {
        viewModelScope.launch {
            profileRepository.updateAutoRadioEnabled(enabled)
            cloudSyncRepository.trackAction("setting_change", targetId = "autoRadio", targetTitle = enabled.toString(), triggerVaultSync = true)
        }
    }

    fun updateSmartQueueEnabled(enabled: Boolean) {
        viewModelScope.launch {
            profileRepository.updateSmartQueueEnabled(enabled)
            cloudSyncRepository.trackAction("setting_change", targetId = "smartQueue", targetTitle = enabled.toString(), triggerVaultSync = true)
        }
    }

    fun updatePreferAlbumAudio(enabled: Boolean) {
        viewModelScope.launch {
            profileRepository.updatePreferAlbumAudio(enabled)
            cloudSyncRepository.trackAction("setting_change", targetId = "preferAlbumAudio", targetTitle = enabled.toString(), triggerVaultSync = true)
        }
    }

    fun updateSponsorBlockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            profileRepository.updateSponsorBlockEnabled(enabled)
            cloudSyncRepository.trackAction("setting_change", targetId = "sponsorBlock", targetTitle = enabled.toString(), triggerVaultSync = true)
        }
    }

    fun updateSkipSilenceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            profileRepository.updateSkipSilenceEnabled(enabled)
            cloudSyncRepository.trackAction("setting_change", targetId = "skipSilence", targetTitle = enabled.toString(), triggerVaultSync = true)
        }
    }

    fun updateAutoCacheLikedWifi(enabled: Boolean) {
        viewModelScope.launch {
            profileRepository.updateAutoCacheLikedWifi(enabled)
            cloudSyncRepository.trackAction("setting_change", targetId = "autoCacheLikedWifi", targetTitle = enabled.toString(), triggerVaultSync = true)
        }
    }

    fun updateLiveVisualizerEnabled(enabled: Boolean) {
        viewModelScope.launch {
            profileRepository.updateLiveVisualizerEnabled(enabled)
            playbackController.refreshVisualizerBinding()
            cloudSyncRepository.trackAction("visualizer_toggle", targetTitle = enabled.toString(), triggerVaultSync = true)
        }
    }

    // Pro Audio v4.0 DSP Controls
    fun updateTenBandEq(bandIndex: Int, gainDb: Float) {
        playbackController.updateTenBandEq(bandIndex, gainDb)
        scheduleFxSliderTelemetry("eq_ten_band_change", mapOf("band" to bandIndex.toString(), "db" to "%.1f".format(gainDb)))
    }

    /** Turns Slowed + Reverb or Nightcore off: normal speed and pitch, no reverb, a flat sound. */
    fun clearMood() {
        playbackController.updateAudioFx {
            it.copy(playbackSpeed = 1f, playbackPitch = 1f, reverbPreset = com.groove.music.domain.model.ReverbPreset.NONE, preset = EqualizerPreset.FLAT, bandLevelsDb = EqualizerPreset.FLAT.bandsDb, tenBandLevelsDb = List(10) { 0f }, matchedHeadphoneName = null)
        }
    }

    fun toggleVocalReduce(enabled: Boolean) {
        playbackController.updateAudioFx { it.copy(vocalReduceEnabled = enabled, enabled = it.enabled || enabled) }
        cloudSyncRepository.trackAction("vocal_reduce_toggle", targetTitle = enabled.toString(), triggerVaultSync = true)
    }

    fun toggleSpatialOrbit(enabled: Boolean) {
        playbackController.updateAudioFx { it.copy(spatialOrbitEnabled = enabled, enabled = it.enabled || enabled) }
        cloudSyncRepository.trackAction("spatial_orbit_toggle", targetTitle = enabled.toString(), triggerVaultSync = true)
    }

    fun updateStereoWidth(width: Float) {
        playbackController.updateAudioFx { it.copy(stereoWidth = width.coerceIn(0.5f, 1.8f)) }
        scheduleFxSliderTelemetry("stereo_width_change", mapOf("width" to "%.2f".format(width)))
    }

    fun applyHeadphoneCurve(curve: HeadphoneTargetCurve) {
        playbackController.applyHeadphoneCurve(curve)
        cloudSyncRepository.trackAction("headphone_curve_apply", targetTitle = curve.modelName, triggerVaultSync = true)
        _transientNotice.value = "Headphone EQ set for ${curve.modelName}"
    }

    fun toggleIncognitoMode(enabled: Boolean) {
        viewModelScope.launch {
            profileRepository.updateIncognitoMode(enabled)
            cloudSyncRepository.trackAction("setting_change", targetId = "incognitoMode", targetTitle = enabled.toString(), triggerVaultSync = true)
            _transientNotice.value = if (enabled) "Private session on" else "Private session off"
        }
    }

    fun updatePerTrackMemoryEnabled(enabled: Boolean) {
        viewModelScope.launch {
            profileRepository.updatePerTrackMemoryEnabled(enabled)
            cloudSyncRepository.trackAction("setting_change", targetId = "perTrackMemory", targetTitle = enabled.toString(), triggerVaultSync = true)
        }
    }

    fun updateSleepFadeSeconds(seconds: Int) {
        viewModelScope.launch {
            profileRepository.updateSleepFadeSeconds(seconds)
            cloudSyncRepository.trackAction("setting_change", targetId = "sleepFadeSeconds", numericValue = seconds.toLong(), triggerVaultSync = true)
        }
    }

    fun toggleTrackMemoryForCurrentTrack() {
        playbackController.toggleTrackMemoryForCurrentTrack()
        val lockedNow = !playerState.value.hasTrackMemoryLoaded
        _transientNotice.value = if (lockedNow) "Sound settings saved for this song" else "Saved song settings cleared"
    }


    fun setThemePack(pack: StudioThemePack) {
        viewModelScope.launch {
            profileRepository.updateThemePack(pack)
            cloudSyncRepository.trackAction("theme_pack_change", targetTitle = pack.name, triggerVaultSync = true)
        }
    }

    fun setAppIconStyle(style: AppIconStyle) {
        viewModelScope.launch {
            profileRepository.updateAppIconStyle(style)
            appIconManager.applyIconStyle(style)
            cloudSyncRepository.trackAction("app_icon_change", targetTitle = style.name, triggerVaultSync = true)
            _transientNotice.value = "Launcher icon switched to ${style.label}"
        }
    }

    // Music video mode (the Song/Video switch in the player).
    val videoMode: StateFlow<Boolean> = playbackController.videoMode
    fun setVideoMode(on: Boolean) {
        viewModelScope.launch { playbackController.setVideoMode(on)?.let { _transientNotice.value = it } }
    }

    /** Opens a Jam room (or reuses yours) and returns its code, for inviting a friend from a chat. */
    suspend fun jamCodeForInvite(): String? {
        playerState.value.jamRoom?.takeIf { it.isHost }?.let { return it.roomCode }
        return playbackController.createJamRoom().onFailure { _transientNotice.value = it.message ?: "Couldn't start a room" }.getOrNull()?.roomCode
    }

    suspend fun startPublicJam(title: String?): Boolean =
        playbackController.createJamRoom(isPublic = true, title = title?.takeIf { it.isNotBlank() })
            .onSuccess { _transientNotice.value = "Your public room ${it.roomCode} is live" }
            .onFailure { _transientNotice.value = it.message ?: "Couldn't start a room" }
            .isSuccess

    suspend fun publicJamRooms() = cloudSyncRepository.publicJamRooms().getOrDefault(emptyList())

    /** Real, playable songs for Groove AI's suggestions. */
    suspend fun resolveAiSongs(songs: List<Pair<String, String>>): List<Track> = ai.resolve(songs)

    // Social Jam & Sonic Blend
    fun createJamRoom() {
        viewModelScope.launch {
            playbackController.createJamRoom()
                .onSuccess { _transientNotice.value = "Room ${it.roomCode} started" }
                .onFailure { _transientNotice.value = it.message ?: "Couldn't start the room" }
        }
    }

    fun joinJamRoom(code: String) {
        viewModelScope.launch {
            playbackController.joinJamRoom(code)
                .onSuccess { _transientNotice.value = "Joined room ${it.roomCode}" }
                .onFailure { _transientNotice.value = it.message ?: "Room code not found" }
        }
    }

    fun leaveJamRoom() {
        playbackController.leaveJamRoom()
        _transientNotice.value = "Left the room"
    }

    fun sendJamPulse(emoji: String) {
        viewModelScope.launch { playbackController.sendJamPulse(emoji) }
    }

    fun addTrackToJamRoom(track: Track) {
        viewModelScope.launch {
            playbackController.addTrackToJamRoom(track)
                .onSuccess { _transientNotice.value = "Queued \"${track.title}\" to the room queue" }
                .onFailure { _transientNotice.value = it.message ?: "Failed to queue track" }
        }
    }

    fun generateSonicBlend(friendUsername: String) {
        viewModelScope.launch {
            _isBlending.value = true
            cloudSyncRepository.generateSonicBlend(friendUsername)
                .onSuccess { res ->
                    _sonicBlendResult.value = res
                    _transientNotice.value = "Blend saved (${res.matchPercent}% match)"
                }
                .onFailure { err ->
                    _transientNotice.value = err.message ?: "Couldn't make the blend"
                }
            _isBlending.value = false
        }
    }

    fun dismissSonicBlendResult() {
        _sonicBlendResult.value = null
    }

    private var lastAutoUpdateCheckMs: Long = 0L

    fun checkForAppUpdates(silent: Boolean = false) {
        val now = System.currentTimeMillis()
        if (silent && now - lastAutoUpdateCheckMs < 30 * 60_000L) {
            return
        }
        lastAutoUpdateCheckMs = now
        viewModelScope.launch {
            _isCheckingUpdate.value = true
            cloudSyncRepository.checkForUpdate(BuildConfig.VERSION_CODE)
                .onSuccess { update ->
                    val skipped = update != null && !update.mandatory && update.latestVersionCode == dismissedUpdateCode
                    _availableUpdate.value = update.takeUnless { skipped && silent }
                    if (update != null && update.mandatory) {
                        playbackController.pause()
                    } else if (update == null && !silent) {
                        _transientNotice.value = "You are on the latest Groove v${BuildConfig.VERSION_NAME}"
                    }
                }
                .onFailure {
                    if (!silent) {
                        _transientNotice.value = "Unable to check for updates right now"
                    }
                }
            _isCheckingUpdate.value = false
        }
    }

    private var dismissedUpdateCode = -1

    /** Optional updates can be put off until the next launch; mandatory ones (set on the server) cannot. */
    fun dismissAppUpdateDialog() {
        val update = _availableUpdate.value ?: return
        if (update.mandatory) return
        dismissedUpdateCode = update.latestVersionCode
        _availableUpdate.value = null
    }

    fun dismissTransientNotice() {
        _transientNotice.value = null
    }

    fun loadAdminOverview(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) {
                _isAdminLoading.value = true
                _adminError.value = null
            }
            cloudSyncRepository.fetchAdminOverview()
                .onSuccess { resp ->
                    _adminOverview.value = resp
                    _adminMessages.value = resp.messages.map { it.toDomain() }
                }
                .onFailure { err -> if (!silent) _adminError.value = err.message ?: "Unable to load admin console." }
            if (!silent) _isAdminLoading.value = false
        }
    }

    fun createAdminMessage(
        title: String,
        body: String,
        type: String = "info",
        targetUserId: String? = null,
        targetHandle: String? = null,
        dismissible: Boolean = true,
    ) {
        viewModelScope.launch {
            _isAdminMessageBusy.value = true
            _adminError.value = null
            val isDirect = !targetUserId.isNullOrBlank() || !targetHandle.isNullOrBlank()
            cloudSyncRepository.adminCreateMessage(
                title = title,
                body = body,
                type = type,
                targetUserId = targetUserId,
                targetHandle = targetHandle,
                dismissible = dismissible,
            )
                .onSuccess { list ->
                    _adminMessages.value = list
                    _transientNotice.value = if (isDirect) "Personal message sent" else "Broadcast sent to all users"
                }
                .onFailure { err -> _adminError.value = err.message ?: "Failed to create broadcast" }
            _isAdminMessageBusy.value = false
        }
    }

    fun toggleAdminMessage(messageId: String, active: Boolean) {
        viewModelScope.launch {
            _isAdminMessageBusy.value = true
            cloudSyncRepository.adminToggleMessage(messageId, active)
                .onSuccess { _adminMessages.value = it }
                .onFailure { err -> _adminError.value = err.message ?: "Failed to update broadcast" }
            _isAdminMessageBusy.value = false
        }
    }

    fun deleteAdminMessage(messageId: String) {
        viewModelScope.launch {
            _isAdminMessageBusy.value = true
            cloudSyncRepository.adminDeleteMessage(messageId)
                .onSuccess { _adminMessages.value = it }
                .onFailure { err -> _adminError.value = err.message ?: "Failed to delete broadcast" }
            _isAdminMessageBusy.value = false
        }
    }

    fun loadAdminUserDetail(userId: String) {
        viewModelScope.launch {
            _isAdminDetailLoading.value = true
            _adminError.value = null
            cloudSyncRepository.fetchAdminUserDetail(userId)
                .onSuccess { _adminUserDetail.value = it }
                .onFailure { err -> _adminError.value = err.message ?: "Unable to load user details." }
            _isAdminDetailLoading.value = false
        }
    }

    fun clearAdminUserDetail() {
        _adminUserDetail.value = null
        _adminError.value = null
    }

    fun refreshCacheSize() {
        _cacheSizeBytes.value = cacheManager.getCacheSizeBytes()
    }

    fun clearCache() {
        viewModelScope.launch {
            cacheManager.clearCache()
            refreshCacheSize()
            cloudSyncRepository.trackAction("cache_clear")
        }
    }

    suspend fun savedSongsBytes(): Long = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { cacheManager.getDownloadsBytes(libraryRepository.observeDownloadedTracks().first().filter { !it.isLocal }) }
}
