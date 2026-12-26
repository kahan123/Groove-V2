package com.groove.music.data.remote.cloud

import kotlinx.coroutines.flow.emitAll
import com.groove.music.data.local.prefs.UserPreferencesDataStore
import com.groove.music.data.remote.dto.AdminBroadcastMessageDto
import com.groove.music.data.remote.dto.AdminOverviewResponseDto
import com.groove.music.data.remote.dto.AdminUserDetailResponseDto
import com.groove.music.data.remote.dto.CloudActivityEventDto
import com.groove.music.data.remote.dto.CloudHistoryStatsDto
import com.groove.music.data.remote.dto.CloudListeningHistoryItemDto
import com.groove.music.data.remote.dto.CloudPlayEventDto
import com.groove.music.data.remote.dto.CloudPlaylistDto
import com.groove.music.data.remote.dto.CloudProfileSummaryDto
import com.groove.music.data.remote.dto.CloudSearchEntryDto
import com.groove.music.data.remote.dto.CloudSettingsDto
import com.groove.music.data.remote.dto.CloudStatsSummaryDto
import com.groove.music.data.remote.dto.CloudTombstoneDto
import com.groove.music.data.remote.dto.CloudTrackDto
import com.groove.music.data.remote.dto.CloudTrackMemoryDto
import com.groove.music.data.remote.dto.CloudVaultDto
import com.groove.music.data.remote.dto.JamRoomActionDto
import com.groove.music.data.remote.dto.JamRoomDto
import com.groove.music.data.remote.dto.OAuthSignInRequestDto
import com.groove.music.data.remote.dto.OAuthSignInResponseDto
import com.groove.music.domain.model.AdminBroadcastMessage
import com.groove.music.domain.model.AppUpdateInfo
import com.groove.music.domain.model.CloudAccountState
import com.groove.music.domain.model.JamRoomParticipant
import com.groove.music.domain.model.JamRoomState
import com.groove.music.domain.model.PlayHistoryRecord
import com.groove.music.domain.model.Playlist
import com.groove.music.domain.model.SavedCloudAccount
import com.groove.music.domain.model.SearchHistoryRecord
import com.groove.music.domain.model.SonicBlendResult
import com.groove.music.domain.model.Track
import com.groove.music.domain.model.TrackMemory
import com.groove.music.domain.repository.LibraryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CloudSyncRepository @Inject constructor(
    private val cloudClient: GrooveCloudClient,
    private val libraryRepository: LibraryRepository,
    private val preferencesDataStore: UserPreferencesDataStore,
    private val json: Json,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.groove.music.Guard.handler)
    private val syncMutex = Mutex()
    private val outboxMutex = Mutex()

    private val _accountState = MutableStateFlow(CloudAccountState())
    val accountState: StateFlow<CloudAccountState> = _accountState.asStateFlow()

    /** Lyrics timing other listeners agreed on for this song, or null. */
    suspend fun fetchCommunityLyricsOffset(videoId: String): Long? {
        val token = preferencesDataStore.cloudAccount.first().token ?: return null
        return cloudClient.getLyricsOffset(token, videoId, preferencesDataStore.getOrCreateDeviceId()).getOrNull()?.offsetMs
    }

    /** Shares your timing fix (null withdraws it). Private (incognito) listening shares nothing. */
    suspend fun shareLyricsOffset(videoId: String, offsetMs: Long?) {
        val token = preferencesDataStore.cloudAccount.first().token ?: return
        if (preferencesDataStore.userSettings.first().incognitoModeEnabled) return
        cloudClient.submitLyricsOffset(token, videoId, offsetMs, preferencesDataStore.getOrCreateDeviceId())
    }

    private val _wrappedStats = MutableStateFlow<CloudHistoryStatsDto?>(null)
    val wrappedStats: StateFlow<CloudHistoryStatsDto?> = _wrappedStats.asStateFlow()

    private val _jamRoom = MutableStateFlow<JamRoomState?>(null)
    val jamRoom: StateFlow<JamRoomState?> = _jamRoom.asStateFlow()

    private val _rawActiveMessages = MutableStateFlow<List<AdminBroadcastMessage>>(emptyList())
    val activeMessages: StateFlow<List<AdminBroadcastMessage>> = combine(
        _rawActiveMessages,
        preferencesDataStore.dismissedMessageIds,
    ) { msgs, dismissed ->
        msgs.filter { it.active && it.id !in dismissed }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val savedAccounts: StateFlow<List<SavedCloudAccount>> = preferencesDataStore.savedAccounts
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private var activityFlushJob: Job? = null
    private var vaultSyncJob: Job? = null

    init {
        SessionWatch.onRenewed = { old, fresh -> scope.launch { preferencesDataStore.renewToken(old, fresh) } }
        SessionWatch.onEnded = { used, why ->
            scope.launch {
                // Only the account in use: looking in on a saved one mustn't sign this one out.
                if (preferencesDataStore.cloudAccount.first().token == used) {
                    vaultSyncJob?.cancel()
                    _jamRoom.value = null
                    preferencesDataStore.clearCloudSession(because = why)
                }
            }
        }
        scope.launch {
            preferencesDataStore.migrateLegacyCloudTokenIfNeeded()
            // Where the server is: the remembered address, then the website's config file.
            preferencesDataStore.savedServerUrl()?.let { ServerConfig.apiBase = it }
            cloudClient.fetchServerConfig()?.let { api ->
                ServerConfig.apiBase = api
                preferencesDataStore.saveServerUrl(api)
            }
            preferencesDataStore.cloudAccount.collect { saved ->
                _accountState.update { current ->
                    saved.copy(
                        isSyncing = current.isSyncing,
                        statusMessage = current.statusMessage,
                        errorMessage = current.errorMessage,
                    )
                }
            }
        }
        scope.launch {
            delay(1_500L)
            preferencesDataStore.migrateLegacyCloudTokenIfNeeded()
            // An account is required to use Groove; nothing is uploaded while signed out.
            val token = preferencesDataStore.cloudAccount.first().token
            if (!token.isNullOrBlank()) {
                refreshSession()
                flushPendingCloudEvents()
                syncBidirectional()
            }
        }
    }

    private fun applyIncomingBroadcastMessages(dtos: List<AdminBroadcastMessageDto>?) {
        if (dtos == null) return
        _rawActiveMessages.value = dtos.filter { it.active }.map { it.toDomain() }
    }

    private suspend fun isolateLibraryIfAccountChanged(nextUserId: String) {
        val prevOwner = preferencesDataStore.getLastLibraryOwnerId()
        if (prevOwner != null && prevOwner != nextUserId) {
            vaultSyncJob?.cancel()
            val prevToken = preferencesDataStore.cloudAccount.first().token
            if (vaultDirty && !prevToken.isNullOrBlank()) {
                pushLocalVaultLocked(token = prevToken, silent = true)
            }
            flushPendingCloudEvents()
            lastUploadAt = 0L
            lastPullAt = 0L
            vaultDirty = false
            libraryRepository.clearUserLibraryForAccountSwitch()
            preferencesDataStore.resetUserScopedPrefsForAccountSwitch()
            _wrappedStats.value = null
            _rawActiveMessages.value = emptyList()
        }
    }

    suspend fun register(email: String, password: String, username: String): Result<Unit> = syncMutex.withLock {
        _accountState.update { it.copy(isSyncing = true, errorMessage = null, statusMessage = "Creating account...") }
        val profile = preferencesDataStore.userProfile.first()
        val deviceId = preferencesDataStore.getOrCreateDeviceId()
        flushPendingCloudEvents()
        val result = cloudClient.register(
            email = email.trim(),
            password = password,
            username = username.trim().ifBlank { profile.username },
            avatarIndex = profile.avatarIndex,
            avatarColorArgb = profile.avatarColorArgb,
            deviceId = deviceId,
        )
        val auth = result.getOrElse { err ->
            _accountState.update { it.copy(isSyncing = false, errorMessage = err.message ?: "Registration failed", statusMessage = null) }
            return@withLock Result.failure(err)
        }
        applyIncomingBroadcastMessages(auth.activeMessages)
        isolateLibraryIfAccountChanged(auth.user.id)
        preferencesDataStore.saveCloudSession(
            token = auth.token,
            userId = auth.user.id,
            email = auth.user.email,
            username = auth.user.username,
            avatarIndex = auth.user.avatarIndex,
            avatarColorArgb = auth.user.avatarColorArgb,
            isAdmin = auth.user.isAdmin,
            emailVerified = auth.user.emailVerified,
            adminPending = auth.user.adminPending,
        )
        _newAccount.value = auth.user.id
        trackAction("auth_register", targetId = auth.user.id, targetTitle = auth.user.username)
        pushLocalVaultLocked(auth.token, silent = true)
            .onFailure { scheduleVaultSync(delayMs = 2_000L) }
        _accountState.update { it.copy(isSyncing = false, errorMessage = null, statusMessage = null) }
        return@withLock Result.success(Unit)
    }

    suspend fun login(email: String, password: String): Result<Unit> = syncMutex.withLock {
        _accountState.update { it.copy(isSyncing = true, errorMessage = null, statusMessage = "Signing in...") }
        val deviceId = preferencesDataStore.getOrCreateDeviceId()
        flushPendingCloudEvents()
        val result = cloudClient.login(email.trim(), password, deviceId = deviceId)
        val auth = result.getOrElse { err ->
            _accountState.update { it.copy(isSyncing = false, errorMessage = err.message ?: "Sign in failed", statusMessage = null) }
            return@withLock Result.failure(err)
        }
        applyIncomingBroadcastMessages(auth.activeMessages)
        isolateLibraryIfAccountChanged(auth.user.id)
        preferencesDataStore.saveCloudSession(
            token = auth.token,
            userId = auth.user.id,
            email = auth.user.email,
            username = auth.user.username,
            avatarIndex = auth.user.avatarIndex,
            avatarColorArgb = auth.user.avatarColorArgb,
            isAdmin = auth.user.isAdmin,
            emailVerified = auth.user.emailVerified,
            adminPending = auth.user.adminPending,
        )
        trackAction("auth_login", targetId = auth.user.id, targetTitle = auth.user.username)
        return@withLock syncBidirectionalLocked()
    }

    /**
     * Sign in to Groove with Google (and YouTube Music). When already signed in, links Google to
     * the active Groove account.
     */
    suspend fun signInWithProvider(request: OAuthSignInRequestDto, linkToCurrent: Boolean): Result<OAuthSignInResponseDto> =
        syncMutex.withLock {
            val deviceId = preferencesDataStore.getOrCreateDeviceId()
            val session = if (linkToCurrent) preferencesDataStore.cloudAccount.first().token else null
            if (!linkToCurrent) {
                _accountState.update { it.copy(isSyncing = true, errorMessage = null, statusMessage = "Signing in...") }
            }
            val result = cloudClient.oauthSignIn(request.copy(deviceId = deviceId), sessionToken = session)
            val auth = result.getOrElse { err ->
                if (!linkToCurrent) {
                    _accountState.update { it.copy(isSyncing = false, errorMessage = err.message ?: "Sign in failed", statusMessage = null) }
                }
                return@withLock Result.failure(err)
            }
            if (linkToCurrent) return@withLock Result.success(auth)
            // An account Google sign-in just created gets the welcome tour.
            if (auth.user.createdAt > 0 && System.currentTimeMillis() - auth.user.createdAt < 10 * 60_000L) _newAccount.value = auth.user.id
            applyIncomingBroadcastMessages(auth.activeMessages)
            isolateLibraryIfAccountChanged(auth.user.id)
            preferencesDataStore.saveCloudSession(
                token = auth.token,
                userId = auth.user.id,
                email = auth.user.email,
                username = auth.user.username,
                avatarIndex = auth.user.avatarIndex,
                avatarColorArgb = auth.user.avatarColorArgb,
                isAdmin = auth.user.isAdmin,
                emailVerified = auth.user.emailVerified,
                adminPending = auth.user.adminPending,
            )
            trackAction("auth_login", targetId = auth.user.id, targetTitle = request.provider)
            syncBidirectionalLocked()
            return@withLock Result.success(auth)
        }

    suspend fun switchSavedAccount(targetUserId: String): Result<Unit> = syncMutex.withLock {
        val currentAcc = preferencesDataStore.cloudAccount.first()
        if (currentAcc.userId == targetUserId && currentAcc.isSignedIn) {
            return@withLock Result.success(Unit)
        }
        val candidateToken = preferencesDataStore.getSavedAccountToken(targetUserId)
            ?: return@withLock Result.failure(IllegalStateException("Saved credentials expired — please sign in again."))
        val deviceId = preferencesDataStore.getOrCreateDeviceId()
        _accountState.update { it.copy(isSyncing = true, errorMessage = null, statusMessage = "Switching account...") }
        val me = cloudClient.getMe(token = candidateToken, deviceId = deviceId).getOrElse { err ->
            _accountState.update { it.copy(isSyncing = false, errorMessage = err.message ?: "Session expired", statusMessage = null) }
            if ((err as? CloudHttpException)?.status == 401) {
                preferencesDataStore.removeSavedAccount(targetUserId)
            }
            return@withLock Result.failure(err)
        }
        applyIncomingBroadcastMessages(me.activeMessages)
        isolateLibraryIfAccountChanged(me.user.id.ifBlank { targetUserId })
        preferencesDataStore.saveCloudSession(
            token = candidateToken,
            userId = me.user.id.ifBlank { targetUserId },
            email = me.user.email,
            username = me.user.username,
            avatarIndex = me.user.avatarIndex,
            avatarColorArgb = me.user.avatarColorArgb,
            isAdmin = me.user.isAdmin,
            emailVerified = me.user.emailVerified,
            adminPending = me.user.adminPending,
        )
        trackAction("auth_switch_account", targetId = me.user.id, targetTitle = me.user.username)
        return@withLock syncBidirectionalLocked()
    }

    suspend fun removeSavedAccount(targetUserId: String) {
        val activeUid = preferencesDataStore.cloudAccount.first().userId
        if (activeUid == targetUserId) {
            signOut(forgetSavedAccount = true)
        } else {
            preferencesDataStore.removeSavedAccount(targetUserId)
        }
    }

    suspend fun requestPasswordReset(email: String): Result<String> =
        cloudClient.passwordReset(com.groove.music.data.remote.dto.PasswordResetRequestDto("request", email.trim()))
            .map { it.message.ifBlank { "If an account matches that email, a 6-digit code was sent." } }

    suspend fun confirmPasswordReset(email: String, code: String, newPassword: String): Result<String> =
        cloudClient.passwordReset(
            com.groove.music.data.remote.dto.PasswordResetRequestDto("confirm", email.trim(), code.trim(), newPassword),
        ).map { it.message.ifBlank { "Password updated. You can now sign in." } }

    suspend fun syncBidirectional(): Result<Unit> = syncMutex.withLock {
        syncBidirectionalLocked()
    }

    private suspend fun syncBidirectionalLocked(): Result<Unit> {
        lastPullAt = System.currentTimeMillis()
        val token = preferencesDataStore.cloudAccount.first().token
        val deviceId = preferencesDataStore.getOrCreateDeviceId()
        if (token.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Sign in to sync your library."))
        }

        _accountState.update { it.copy(isSyncing = true, errorMessage = null, statusMessage = "Syncing your library…") }
        flushPendingCloudEvents()
        val userId = preferencesDataStore.cloudAccount.first().userId.orEmpty()
        val mark = preferencesDataStore.syncMark(userId)
        val pullResult = cloudClient.pullVault(token, deviceId = deviceId, since = mark.updatedAt)
        if (pullResult.isFailure) {
            val err = pullResult.exceptionOrNull()
            _accountState.update { it.copy(isSyncing = false, errorMessage = err?.message ?: "Pull failed", statusMessage = null) }
            return Result.failure(err ?: IllegalStateException("Sync failed"))
        }

        val cloudVault = pullResult.getOrThrow()
        if (cloudVault.unchanged) {
            applyIncomingBroadcastMessages(cloudVault.activeMessages)
        } else {
            mergeCloudIntoLocal(cloudVault, first = mark.updatedAt == 0L)
            preferencesDataStore.saveSyncMark(mark.copy(updatedAt = cloudVault.updatedAt))
        }

        val pushRes = pushLocalVaultLocked(token)
        return pushRes
    }

    // Sync traffic: the server answers "unchanged" when nothing changed since our last sync, and an
    // upload identical to the last one is skipped. Changes are saved on the phone straight away and
    // uploaded in batches: soon after the first change, then at most once every 15 minutes while
    // the app is open, and whenever you leave the app (so your other devices are up to date).
    /** Set right after an account is created, so the app can welcome it and show the tour. */
    private val _newAccount = MutableStateFlow<String?>(null)
    val newAccount: StateFlow<String?> = _newAccount.asStateFlow()
    fun consumeNewAccount() { _newAccount.value = null }

    @Volatile private var lastUploadAt = 0L
    @Volatile private var lastPullAt = 0L
    @Volatile private var vaultDirty = false

    fun scheduleVaultSync(delayMs: Long = 12_000L) {
        vaultDirty = true
        if (vaultSyncJob?.isActive == true) return
        val now = System.currentTimeMillis()
        val wait = maxOf(delayMs.coerceAtLeast(250L), lastUploadAt + UPLOAD_GAP_MS - now)
        vaultSyncJob = scope.launch {
            delay(wait)
            uploadVaultIfChanged()
        }
    }

    private suspend fun uploadVaultIfChanged() {
        if (!vaultDirty) return
        val token = preferencesDataStore.cloudAccount.first().token
        if (token.isNullOrBlank()) return
        syncMutex.withLock {
            vaultDirty = false
            lastUploadAt = System.currentTimeMillis()
            pushLocalVaultLocked(token = token, silent = true).onFailure { vaultDirty = true }
        }
    }

    /** Back in the app after a while: fetch what your other devices changed (tiny when nothing did). */
    fun pullIfStale() {
        if (System.currentTimeMillis() - lastPullAt < UPLOAD_GAP_MS) return
        scope.launch {
            if (preferencesDataStore.cloudAccount.first().token.isNullOrBlank()) return@launch
            syncBidirectional()
        }
    }

    fun flushEverythingNow() {
        scope.launch {
            val token = preferencesDataStore.cloudAccount.first().token
            if (token.isNullOrBlank()) return@launch
            flushPendingCloudEvents()
            vaultSyncJob?.cancel()
            syncMutex.withLock {
                vaultDirty = false
                lastUploadAt = System.currentTimeMillis()
                pushLocalVaultLocked(token = token, silent = true).onFailure { vaultDirty = true }
            }
        }
    }

    private suspend fun buildLocalVaultSnapshot(): CloudVaultDto {
        val playlists = libraryRepository.observePlaylists().first()
        val liked = libraryRepository.observeLikedTracks().first()
        val disliked = libraryRepository.observeDislikedTracks().first()
        val downloaded = libraryRepository.observeDownloadedTracks().first()
        val local = libraryRepository.observeLocalTracks().first()
        val recentPlays = libraryRepository.getRecentPlayRecords(100)
        val recentSearches = libraryRepository.getSearchHistoryRecords(60)
        val memories = libraryRepository.getAllTrackMemories()
        val stats = libraryRepository.observeListeningStats().first()
        val profile = preferencesDataStore.userProfile.first()
        val settings = preferencesDataStore.userSettings.first()
        val deletedPlaylists = preferencesDataStore.getDeletedPlaylistTombstones()
            .map { CloudTombstoneDto(it.key, it.value) }
        val unlikedTracks = preferencesDataStore.getUnlikedTrackTombstones()
            .map { CloudTombstoneDto(it.key, it.value) }
        val undislikedTracks = preferencesDataStore.getUndislikedTrackTombstones()
            .map { CloudTombstoneDto(it.key, it.value) }
        val removedPlaylistTracks = preferencesDataStore.getRemovedPlaylistTrackTombstones()
        val marks = preferencesDataStore.libraryMarks()
        val likedAt = libraryRepository.likedTimes()
        val dislikedAt = libraryRepository.dislikedTimes()
        fun Map<String, Long>.stones() = map { CloudTombstoneDto(it.key, it.value) }

        return CloudVaultDto(
            playlists = playlists.map { pl ->
                val removedForPl = removedPlaylistTracks.entries
                    .filter { it.key.startsWith("${pl.id}::") }
                    .map { CloudTombstoneDto(it.key.substringAfter("::"), it.value) }
                CloudPlaylistDto.fromDomain(pl, removedForPl)
            },
            deletedPlaylistIds = deletedPlaylists,
            // When it was liked, not when the song was first seen: that decides which device is right.
            likedTracks = liked.map { CloudTrackDto.fromDomain(it).copy(addedAt = likedAt[it.id]?.takeIf { t -> t > 0L } ?: it.addedAt) },
            unlikedTrackIds = unlikedTracks,
            dislikedTracks = disliked.map { CloudTrackDto.fromDomain(it).copy(dislikedAt = dislikedAt[it.id] ?: it.addedAt) },
            undislikedTrackIds = undislikedTracks,
            // Per-device lists and the flat catalog stay on the phone (nothing reads them back).
            downloadedTracks = emptyList(),
            localTracks = emptyList(),
            tracks = emptyList(),
            recentSearches = recentSearches.map { CloudSearchEntryDto(it.query, it.searchedAt) },
            listeningHistory = recentPlays.map { rec ->
                CloudListeningHistoryItemDto(
                    trackId = rec.track.id,
                    title = rec.track.title,
                    artist = rec.track.artist,
                    album = rec.track.album,
                    artworkUrl = rec.track.artworkUrl,
                    durationMs = rec.track.durationMs,
                    sourceType = rec.track.sourceType.name,
                    playedAt = rec.playedAt,
                    durationPlayedMs = rec.durationPlayedMs,
                )
            },
            trackMemories = run {
                // Real change times, so a fix made on another device isn't overwritten by this one.
                val offsets = libraryRepository.getAllLyricsOffsets()
                val withMemory = memories.map { mem ->
                    val off = offsets[mem.trackId]
                    CloudTrackMemoryDto(
                        trackId = mem.trackId,
                        speed = mem.speed,
                        pitch = mem.pitch,
                        eqPresetName = mem.eqPresetName,
                        lyricsOffsetMs = off?.first,
                        updatedAt = maxOf(mem.updatedAt, off?.second ?: 0L),
                    )
                }
                val memoryIds = memories.map { it.trackId }.toSet()
                withMemory + offsets.filterKeys { it !in memoryIds }.map { (id, off) ->
                    CloudTrackMemoryDto(trackId = id, lyricsOffsetMs = off.first, updatedAt = off.second)
                }
            },
            listeningStatsSummary = CloudStatsSummaryDto(
                totalPlays = stats.totalPlays,
                totalListeningMs = stats.totalListeningMs,
                likedCount = stats.likedCount,
                playlistCount = stats.playlistCount,
                localTrackCount = stats.localTrackCount,
                downloadedCount = stats.downloadedCount,
            ),
            profile = CloudProfileSummaryDto(
                username = profile.username,
                avatarIndex = profile.avatarIndex,
                avatarColorArgb = profile.avatarColorArgb,
            ),
            settings = CloudSettingsDto(
                crossfadeSeconds = settings.crossfadeSeconds,
                qualityPreference = settings.qualityPreference.name,
                autoRadioEnabled = settings.autoRadioEnabled,
                smartQueueEnabled = settings.smartQueueEnabled,
                sponsorBlockEnabled = settings.sponsorBlockEnabled,
                skipSilenceEnabled = settings.skipSilenceEnabled,
                autoCacheLikedWifi = settings.autoCacheLikedWifi,
                autoCacheRepeatWifi = settings.autoCacheRepeatWifi,
                liveVisualizerEnabled = settings.liveVisualizerEnabled,
                gaplessEnabled = settings.gaplessEnabled,
                vinylModePreferred = settings.vinylModePreferred,
                region = settings.region,
                preferAlbumAudio = settings.preferAlbumAudio,
                aiEnabled = settings.aiEnabled,
                perTrackMemoryEnabled = settings.perTrackMemoryEnabled,
                sleepFadeSeconds = settings.sleepFadeSeconds,
                themePack = settings.themePack.name,
                appIconStyle = settings.appIconStyle.name,
                deviceEqProfiles = settings.deviceEqProfiles.mapValues { it.value.name },
                eqEnabled = settings.audioFx.enabled,
                eqPreset = settings.audioFx.preset.name,
                eqBands = settings.audioFx.bandLevelsDb,
                tenBandEq = settings.audioFx.tenBandLevelsDb,
                bassBoostStrength = settings.audioFx.bassBoostStrength,
                reverbPreset = settings.audioFx.reverbPreset.name,
                loudnessNormalize = settings.audioFx.loudnessNormalize,
                vocalReduceEnabled = settings.audioFx.vocalReduceEnabled,
                spatialOrbitEnabled = settings.audioFx.spatialOrbitEnabled,
                spatialOrbitRateHz = settings.audioFx.spatialOrbitRateHz,
                stereoWidth = settings.audioFx.stereoWidth,
                matchedHeadphoneName = settings.audioFx.matchedHeadphoneName,
            ),
            updatedAt = System.currentTimeMillis(),
            settingsUpdatedAt = preferencesDataStore.settingsUpdatedAt(),
            profileUpdatedAt = preferencesDataStore.profileUpdatedAt(),
            searchesClearedAt = marks.searchesClearedAt,
            removedSearches = marks.removedSearches.stones(),
            forgottenMemories = marks.forgottenMemories.stones(),
            savedAlbums = marks.savedAlbums,
            unsavedAlbumIds = marks.unsavedAlbums.stones(),
            folders = marks.folders,
            deletedFolderIds = marks.deletedFolders.stones(),
        )
    }

    /** Values that equal the usual default are left out of what's sent, except where "back to normal" is news. */
    private val whole = Json(from = json) { encodeDefaults = true }
    private fun written(vault: CloudVaultDto): String {
        val o = json.encodeToJsonElement(CloudVaultDto.serializer(), vault) as kotlinx.serialization.json.JsonObject
        return kotlinx.serialization.json.JsonObject(
            o + buildMap {
                vault.settings?.let { put("settings", kotlinx.serialization.json.JsonObject((whole.encodeToJsonElement(CloudSettingsDto.serializer(), it) as kotlinx.serialization.json.JsonObject) - setOf("playbackSpeed", "playbackPitch", "incognitoModeEnabled", "morningAlarm", "ambientSoundscape", "ambientVolume"))) }
                vault.profile?.let { put("profile", whole.encodeToJsonElement(CloudProfileSummaryDto.serializer(), it)) }
                put("trackMemories", whole.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(CloudTrackMemoryDto.serializer()), vault.trackMemories))
                put("folders", whole.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(com.groove.music.domain.model.LibraryFolder.serializer()), vault.folders))
            }
        ).toString()
    }

    private suspend fun pushLocalVaultLocked(token: String?, silent: Boolean = false): Result<Unit> {
        val deviceId = preferencesDataStore.getOrCreateDeviceId()
        val vault = buildLocalVaultSnapshot()
        // Two uploads are the same when the library is: times and play counts move on by themselves.
        val hash = java.security.MessageDigest.getInstance("SHA-1")
            .digest(written(vault.copy(updatedAt = 0L, listeningHistory = emptyList(), listeningStatsSummary = null)).toByteArray())
            .joinToString("") { "%02x".format(it) }
        val mark = preferencesDataStore.syncMark(preferencesDataStore.cloudAccount.first().userId.orEmpty())
        if (hash == mark.hash) {
            if (!silent) _accountState.update { it.copy(isSyncing = false, statusMessage = "Your library is up to date", errorMessage = null) }
            return Result.success(Unit)
        }
        val pushResult = cloudClient.pushVault(token, written(vault), deviceId = deviceId)
        return pushResult.map { resp ->
            preferencesDataStore.saveSyncMark(mark.copy(updatedAt = if (resp.updatedAt > 0) resp.updatedAt else mark.updatedAt, hash = hash))
            if (!token.isNullOrBlank()) {
                preferencesDataStore.updateCloudSyncTimestamp(resp.updatedAt)
            }
            if (!silent) {
                _accountState.update {
                    it.copy(
                        isSyncing = false,
                        lastSyncAtMs = resp.updatedAt,
                        statusMessage = "Synced ${resp.playlistsCount} playlists, ${resp.likedCount} liked & ${resp.searchesCount} searches",
                        errorMessage = null,
                    )
                }
            }
        }.onFailure { err ->
            if (!silent) {
                _accountState.update {
                    it.copy(
                        isSyncing = false,
                        errorMessage = err.message ?: "Push failed",
                        statusMessage = null,
                    )
                }
            }
        }
    }

    /** Joins another device's library with this one's. Whatever changed last wins; each list is written once. */
    private suspend fun mergeCloudIntoLocal(vault: CloudVaultDto, first: Boolean) {
        applyIncomingBroadcastMessages(vault.activeMessages)
        fun List<CloudTombstoneDto>.marks() = associate { it.id to it.deletedAt }

        preferencesDataStore.mergeDeletedPlaylistTombstones(vault.deletedPlaylistIds.marks())
        preferencesDataStore.mergeUnlikedTrackTombstones(vault.unlikedTrackIds.marks())
        preferencesDataStore.mergeUndislikedTrackTombstones(vault.undislikedTrackIds.marks())
        val deletedPlaylists = preferencesDataStore.getDeletedPlaylistTombstones()

        libraryRepository.restoreTaste(
            liked = vault.likedTracks.map { it.toDomain().copy(isLiked = true, isDisliked = false) to maxOf(1L, it.addedAt) },
            disliked = vault.dislikedTracks.map { it.toDomain().copy(isDisliked = true, isLiked = false) to maxOf(1L, it.dislikedAt.takeIf { t -> t > 0L } ?: it.addedAt) },
            unliked = preferencesDataStore.getUnlikedTrackTombstones(),
            undisliked = preferencesDataStore.getUndislikedTrackTombstones(),
        )

        val removed = vault.playlists.flatMap { pl -> pl.removedTrackIds.map { "${pl.id}::${it.id}" to it.deletedAt } }.groupBy({ it.first }, { it.second }).mapValues { it.value.max() }
        preferencesDataStore.mergeRemovedPlaylistTrackTombstones(removed)
        val localById = libraryRepository.observePlaylists().first().associateBy { it.id }
        for ((id, at) in deletedPlaylists) localById[id]?.let { if (at >= it.updatedAt) libraryRepository.dropPlaylist(id) }
        for (dto in vault.playlists) {
            val pl = dto.toDomain()
            if ((deletedPlaylists[pl.id] ?: 0L) >= maxOf(1L, pl.updatedAt)) continue
            // Match by id only: two different playlists may share a name.
            val mine = localById[pl.id]
            val same = mine != null && mine.updatedAt >= pl.updatedAt && mine.lastSyncedAt >= pl.lastSyncedAt &&
                (mine.source != null || pl.source == null) && mine.tracks.mapTo(HashSet()) { it.id }.containsAll(pl.tracks.map { it.id })
            if (same) continue
            libraryRepository.upsertPlaylistFromCloud(
                id = pl.id,
                name = pl.name,
                description = pl.description,
                artworkUrl = pl.artworkUrl,
                tracks = pl.tracks,
                createdAt = pl.createdAt,
                updatedAt = pl.updatedAt,
                source = pl.source,
                lastSyncedAt = pl.lastSyncedAt,
            )
        }

        val marks = preferencesDataStore.mergeLibraryMarks(
            UserPreferencesDataStore.LibraryMarks(
                vault.searchesClearedAt, vault.removedSearches.marks(), vault.forgottenMemories.marks(),
                vault.savedAlbums, vault.unsavedAlbumIds.marks(), vault.folders, vault.deletedFolderIds.marks(),
            )
        )
        libraryRepository.forgetSearchesUntil(marks.searchesClearedAt, marks.removedSearches)
        libraryRepository.restoreSearchQueries(
            vault.recentSearches.filter { it.searchedAt > marks.searchesClearedAt && (marks.removedSearches[it.query] ?: 0L) < it.searchedAt }
                .map { SearchHistoryRecord(it.query, it.searchedAt) }
        )

        libraryRepository.restorePlayHistory(
            vault.listeningHistory.map { PlayHistoryRecord(track = it.toTrackDomain(), playedAt = it.playedAt, durationPlayedMs = it.durationPlayedMs) }
        )

        val offsets = libraryRepository.getAllLyricsOffsets()
        val speeds = libraryRepository.getAllTrackMemories().associateBy { it.trackId }
        for (mem in vault.trackMemories) {
            if ((marks.forgottenMemories[mem.trackId] ?: 0L) >= maxOf(1L, mem.updatedAt)) continue
            val offset = offsets[mem.trackId]
            if (mem.updatedAt > (offset?.second ?: 0L) && mem.lyricsOffsetMs != offset?.first) {
                libraryRepository.saveLyricsOffset(mem.trackId, mem.lyricsOffsetMs, mem.updatedAt)
            }
            // A timing-only entry from another device is not a speed memory.
            val speed = kotlin.math.abs(mem.speed - 1f) > 0.01f || kotlin.math.abs(mem.pitch - 1f) > 0.01f
            if (mem.updatedAt > (speeds[mem.trackId]?.updatedAt ?: 0L) && (speed || mem.trackId in speeds)) {
                libraryRepository.saveTrackMemory(TrackMemory(trackId = mem.trackId, speed = mem.speed, pitch = mem.pitch, eqPresetName = null, updatedAt = mem.updatedAt))
            }
        }
        for ((id, at) in marks.forgottenMemories) if ((speeds[id]?.updatedAt ?: Long.MAX_VALUE) <= at) libraryRepository.deleteTrackMemory(id)

        val settingsAt = preferencesDataStore.settingsUpdatedAt()
        vault.settings?.let { if (vault.settingsUpdatedAt > settingsAt || (first && settingsAt == 0L)) preferencesDataStore.applyCloudSettings(it, vault.settingsUpdatedAt) }
        vault.profile?.let { if (vault.profileUpdatedAt > preferencesDataStore.profileUpdatedAt()) preferencesDataStore.applyCloudProfile(it.username, it.avatarIndex, it.avatarColorArgb, vault.profileUpdatedAt) }
    }

    suspend fun syncProfileMetadata(username: String, avatarIndex: Int, avatarColorArgb: Long): Result<Unit> {
        val token = preferencesDataStore.cloudAccount.first().token ?: return Result.failure(IllegalStateException("Sign in first."))
        // The server says no when someone else has the name; then nothing changes here either.
        val saved = cloudClient.updateAccount(token, username, avatarIndex, avatarColorArgb, deviceId = preferencesDataStore.getOrCreateDeviceId())
            .getOrElse { return Result.failure(it) }
        preferencesDataStore.updateProfile(saved.user.username.ifBlank { username }, avatarIndex, avatarColorArgb)
        trackAction(
            type = "profile_update",
            targetTitle = username,
            metadata = mapOf("avatarIndex" to avatarIndex.toString()),
            triggerVaultSync = true,
        )
        return Result.success(Unit)
    }

    fun trackAction(
        type: String,
        targetId: String? = null,
        targetTitle: String? = null,
        targetSubtitle: String? = null,
        numericValue: Long = 0L,
        metadata: Map<String, String> = emptyMap(),
        triggerVaultSync: Boolean = false,
    ) {
        if (type in NOISY_EVENT_TYPES) {
            if (triggerVaultSync) scheduleVaultSync()
            return
        }
        scope.launch {
            if (preferencesDataStore.cloudAccount.first().token.isNullOrBlank()) return@launch
            if (type !in ALWAYS_LOGGED_TYPES && preferencesDataStore.userSettings.first().incognitoModeEnabled) {
                if (triggerVaultSync) scheduleVaultSync()
                return@launch
            }
            val event = CloudActivityEventDto(
                eventId = UUID.randomUUID().toString(),
                type = type,
                targetId = targetId,
                targetTitle = targetTitle,
                targetSubtitle = targetSubtitle,
                numericValue = numericValue,
                metadata = metadata,
                timestamp = System.currentTimeMillis(),
            )
            runCatching {
                libraryRepository.enqueuePendingCloudEvent(
                    eventId = event.eventId,
                    kind = KIND_ACTIVITY,
                    payloadJson = json.encodeToString(event),
                )
            }
            scheduleActivityFlush()
            if (triggerVaultSync) {
                scheduleVaultSync()
            }
        }
    }

    fun logPlayInCloudBackground(
        track: Track,
        playedMs: Long,
        playSessionId: String = UUID.randomUUID().toString(),
        completed: Boolean = false,
        sourceContext: String? = null,
        playedAt: Long = System.currentTimeMillis(),
    ) {
        scope.launch {
            val token = preferencesDataStore.cloudAccount.first().token
            if (token.isNullOrBlank()) return@launch
            val deviceId = preferencesDataStore.getOrCreateDeviceId()
            val event = CloudPlayEventDto(
                playSessionId = playSessionId,
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                artistId = track.artistId,
                album = track.album,
                albumId = track.albumId,
                durationMs = track.durationMs,
                artworkUrl = track.artworkUrl,
                sourceType = track.sourceType.name,
                codec = track.streamQuality.codec,
                bitrateKbps = track.streamQuality.bitrateKbps,
                isLossless = track.streamQuality.isLossless,
                completed = completed,
                sourceContext = sourceContext,
                durationPlayedMs = playedMs.coerceAtLeast(0L),
                playedAt = playedAt,
            )
            val sent = cloudClient.logPlayEvent(token = token, event = event, deviceId = deviceId)
            if (sent.isFailure) {
                runCatching {
                    libraryRepository.enqueuePendingCloudEvent(
                        eventId = "play_$playSessionId",
                        kind = KIND_PLAY,
                        payloadJson = json.encodeToString(event),
                    )
                }
            }
        }
    }

    private fun scheduleActivityFlush() {
        activityFlushJob?.cancel()
        activityFlushJob = scope.launch {
            delay(1_100L)
            flushPendingCloudEvents()
        }
    }

    suspend fun flushPendingCloudEvents() {
        outboxMutex.withLock {
            val pending = runCatching { libraryRepository.getPendingCloudEvents(80) }.getOrDefault(emptyList())
            if (pending.isEmpty()) return

            val token = preferencesDataStore.cloudAccount.first().token
            if (token.isNullOrBlank()) {
                // Signed out: keep nothing queued for upload.
                libraryRepository.deletePendingCloudEvents(pending.map { it.eventId })
                return
            }
            val deviceId = preferencesDataStore.getOrCreateDeviceId()

            val activityRecords = pending.filter { it.kind == KIND_ACTIVITY }
            if (activityRecords.isNotEmpty()) {
                val decoded = activityRecords.mapNotNull { rec ->
                    runCatching { json.decodeFromString<CloudActivityEventDto>(rec.payloadJson) }.getOrNull()
                }
                if (decoded.isNotEmpty()) {
                    cloudClient.sendActivityBatch(token = token, deviceId = deviceId, events = decoded)
                        .onSuccess { resp ->
                            applyIncomingBroadcastMessages(resp.activeMessages)
                            val acked = resp.acknowledgedIds.ifEmpty { decoded.map { it.eventId } }
                            libraryRepository.deletePendingCloudEvents(acked)
                        }
                } else {
                    libraryRepository.deletePendingCloudEvents(activityRecords.map { it.eventId })
                }
            }

            val playRecords = pending.filter { it.kind == KIND_PLAY }
            if (playRecords.isNotEmpty()) {
                val ackedPlays = mutableListOf<String>()
                for (rec in playRecords) {
                    val dto = runCatching { json.decodeFromString<CloudPlayEventDto>(rec.payloadJson) }.getOrNull()
                    if (dto == null) {
                        ackedPlays.add(rec.eventId)
                        continue
                    }
                    if (cloudClient.logPlayEvent(token = token, event = dto, deviceId = deviceId).isSuccess) {
                        ackedPlays.add(rec.eventId)
                    }
                }
                if (ackedPlays.isNotEmpty()) {
                    libraryRepository.deletePendingCloudEvents(ackedPlays)
                }
            }
        }
    }

    /** Makes a link; whoever opens it can add songs. */
    suspend fun sharePlaylistPublic(playlist: Playlist): Result<com.groove.music.data.remote.dto.SharePlaylistResponseDto> {
        val account = preferencesDataStore.cloudAccount.first()
        val profile = preferencesDataStore.userProfile.first()
        val deviceId = preferencesDataStore.getOrCreateDeviceId()
        return cloudClient.createShareLink(
            token = account.token,
            playlist = playlist,
            ownerName = account.username ?: profile.username,
            deviceId = deviceId,
        ).map {
            trackAction("playlist_share", targetId = playlist.id, targetTitle = playlist.name, numericValue = playlist.trackCount.toLong())
            it
        }
    }

    suspend fun importFromShareCode(codeOrUrl: String): Result<Playlist> {
        val code = codeOrUrl.substringAfter("code=").substringAfter("groove://share/").substringBefore("&").trim()
        return cloudClient.fetchSharedPlaylist(code).map { doc ->
            val domainTracks = doc.tracks.map { it.toDomain() }
            libraryRepository.saveImportedPlaylist(
                name = doc.name,
                description = doc.description ?: "Shared by ${doc.ownerName}",
                artworkUrl = doc.artworkUrl,
                tracks = domainTracks,
                // Tied to the link, so what others add keeps arriving.
                source = if (doc.collaborative) com.groove.music.domain.model.PlaylistSource("shared", code, null) else null,
            ).also { imported ->
                trackAction(
                    type = "playlist_import_shared",
                    targetId = imported.id,
                    targetTitle = imported.name,
                    targetSubtitle = code,
                    numericValue = imported.trackCount.toLong(),
                    triggerVaultSync = true,
                )
            }
        }
    }

    suspend fun refreshCloudWrapped() {
        val token = preferencesDataStore.cloudAccount.first().token
        val deviceId = preferencesDataStore.getOrCreateDeviceId()
        cloudClient.fetchWrappedStats(token, deviceId = deviceId).onSuccess { _wrappedStats.value = it }
    }

    suspend fun signOut(forgetSavedAccount: Boolean = false) = syncMutex.withLock {
        vaultSyncJob?.cancel()
        preferencesDataStore.cloudAccount.first().token?.let { pushLocalVaultLocked(it, silent = true) }
        _jamRoom.value = null
        flushPendingCloudEvents()
        trackAction("auth_sign_out")
        flushPendingCloudEvents()
        lastUploadAt = 0L
        lastPullAt = 0L
        vaultDirty = false
        preferencesDataStore.clearCloudSession(forgetSavedAccount = forgetSavedAccount)
        _wrappedStats.value = null
        _rawActiveMessages.value = emptyList()
        _accountState.update {
            CloudAccountState(
                isSignedIn = false,
                isSessionLoaded = true,
                statusMessage = "Signed out cleanly",
            )
        }
    }

    suspend fun deleteAccount(): Result<Unit> = syncMutex.withLock {
        val token = preferencesDataStore.cloudAccount.first().token
            ?: return@withLock Result.failure(IllegalStateException("Not signed in"))
        val deviceId = preferencesDataStore.getOrCreateDeviceId()
        return@withLock cloudClient.deleteAccount(token, deviceId = deviceId).onSuccess {
            vaultSyncJob?.cancel()
            lastUploadAt = 0L
            lastPullAt = 0L
            vaultDirty = false
            preferencesDataStore.clearCloudSession(forgetSavedAccount = true)
            libraryRepository.clearUserLibraryForAccountSwitch()
            preferencesDataStore.resetUserScopedPrefsForAccountSwitch()
            _wrappedStats.value = null
            _rawActiveMessages.value = emptyList()
        }
    }

    suspend fun dismissBroadcastMessage(messageId: String) {
        preferencesDataStore.dismissBroadcastMessage(messageId)
        trackAction("admin_message_dismiss", targetId = messageId)
    }

    fun clearStatusMessages() {
        _accountState.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    suspend fun refreshSession(): Result<Unit> {
        val acc = preferencesDataStore.cloudAccount.first()
        val token = acc.token ?: return Result.failure(IllegalStateException("Not signed in"))
        val deviceId = preferencesDataStore.getOrCreateDeviceId()
        return cloudClient.getMe(token = token, deviceId = deviceId).map { me ->
            applyIncomingBroadcastMessages(me.activeMessages)
            preferencesDataStore.saveCloudSession(
                token = preferencesDataStore.cloudAccount.first().token ?: return@map,
                userId = me.user.id.ifBlank { acc.userId.orEmpty() },
                email = me.user.email.ifBlank { acc.email.orEmpty() },
                username = me.user.username.ifBlank { acc.username ?: "Groove Listener" },
                avatarIndex = me.user.avatarIndex,
                avatarColorArgb = me.user.avatarColorArgb,
                isAdmin = me.user.isAdmin,
                emailVerified = me.user.emailVerified,
                adminPending = me.user.adminPending,
            )
        }
    }

    /**
     * "I'm here", with what's playing for friends (unless it's private), and a note of where you are in
     * it, so another device can offer to carry on.
     */
    suspend fun sendPresenceHeartbeat(track: Track?, isPlaying: Boolean, queue: List<Track> = emptyList(), positionMs: Long = 0L) {
        val body = kotlinx.serialization.json.buildJsonObject {
            put("events", kotlinx.serialization.json.JsonArray(listOf(json.encodeToJsonElement(CloudActivityEventDto.serializer(), CloudActivityEventDto(
                eventId = UUID.randomUUID().toString(),
                type = "playback_heartbeat",
                targetId = track?.id,
                targetTitle = track?.title,
                targetSubtitle = track?.artist,
                numericValue = track?.durationMs ?: 0L,
                metadata = mapOf("isPlaying" to isPlaying.toString()),
                timestamp = System.currentTimeMillis(),
            )))))
            if (track != null && track.sourceType == com.groove.music.domain.model.AudioSourceType.STREAM) {
                put("handoff", kotlinx.serialization.json.buildJsonObject {
                    fun slim(t: Track) = json.encodeToJsonElement(CloudTrackDto.serializer(), CloudTrackDto.fromDomain(t))
                    put("track", slim(track))
                    put("queue", kotlinx.serialization.json.JsonArray(queue.map(::slim)))
                    put("positionMs", kotlinx.serialization.json.JsonPrimitive(positionMs))
                })
            }
        }
        social("POST", "/api/activity", body = body).onSuccess { r ->
            runCatching { r["activeMessages"]?.let { json.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(AdminBroadcastMessageDto.serializer()), it) } }.getOrNull()?.let(::applyIncomingBroadcastMessages)
        }
    }

    suspend fun fetchAdminOverview(): Result<AdminOverviewResponseDto> {
        val token = preferencesDataStore.cloudAccount.first().token
            ?: return Result.failure(IllegalStateException("Sign in required."))
        val deviceId = preferencesDataStore.getOrCreateDeviceId()
        return cloudClient.fetchAdminOverview(token = token, deviceId = deviceId)
    }

    suspend fun fetchAdminUserDetail(userId: String): Result<AdminUserDetailResponseDto> {
        val token = preferencesDataStore.cloudAccount.first().token
            ?: return Result.failure(IllegalStateException("Sign in required."))
        val deviceId = preferencesDataStore.getOrCreateDeviceId()
        return cloudClient.fetchAdminUserDetail(token = token, targetUserId = userId, deviceId = deviceId)
    }

    suspend fun adminCreateMessage(
        title: String,
        body: String,
        type: String = "info",
        targetUserId: String? = null,
        targetEmail: String? = null,
        targetHandle: String? = null,
        dismissible: Boolean = true,
    ): Result<List<AdminBroadcastMessage>> {
        val acc = preferencesDataStore.cloudAccount.first()
        val token = acc.token
            ?: return Result.failure(IllegalStateException("Sign in required."))
        val deviceId = preferencesDataStore.getOrCreateDeviceId()
        return cloudClient.createAdminMessage(
            token = token,
            title = title,
            body = body,
            type = type,
            dismissible = dismissible,
            targetUserId = targetUserId,
            targetEmail = targetEmail,
            targetHandle = targetHandle,
            deviceId = deviceId,
        ).map { list ->
            refreshSession()
            list.map { it.toDomain() }
        }
    }

    suspend fun adminToggleMessage(messageId: String, active: Boolean): Result<List<AdminBroadcastMessage>> {
        val acc = preferencesDataStore.cloudAccount.first()
        val token = acc.token
            ?: return Result.failure(IllegalStateException("Sign in required."))
        val deviceId = preferencesDataStore.getOrCreateDeviceId()
        return cloudClient.toggleAdminMessage(
            token = token,
            messageId = messageId,
            active = active,
            deviceId = deviceId,
        ).map { list ->
            refreshSession()
            list.map { it.toDomain() }
        }
    }

    suspend fun adminDeleteMessage(messageId: String): Result<List<AdminBroadcastMessage>> {
        val acc = preferencesDataStore.cloudAccount.first()
        val token = acc.token
            ?: return Result.failure(IllegalStateException("Sign in required."))
        val deviceId = preferencesDataStore.getOrCreateDeviceId()
        return cloudClient.deleteAdminMessage(
            token = token,
            messageId = messageId,
            deviceId = deviceId,
        ).map { list ->
            refreshSession()
            list.map { it.toDomain() }
        }
    }

    // ------------------------------------------------------------------ Jam (player/JamKeeper.kt keeps the room going)
    suspend fun publicJamRooms(): Result<List<com.groove.music.data.remote.dto.PublicJamRoomDto>> =
        social("GET", "/api/jam", mapOf("public" to "1")).mapCatching { json.decodeFromJsonElement(com.groove.music.data.remote.dto.PublicJamListDto.serializer(), it).rooms }

    fun setJamRoom(room: JamRoomState?) {
        _jamRoom.value = room
    }

    /** The server's room as the app and the screens use it. [had] fills in a queue the server left out. */
    fun jamRoomFrom(o: kotlinx.serialization.json.JsonObject, had: JamRoomState?): JamRoomState {
        val dto = json.decodeFromJsonElement(JamRoomDto.serializer(), o)
        val kept = had?.takeIf { dto.queueSame && it.roomCode == dto.roomCode }
        val raw = o["queue"] as? kotlinx.serialization.json.JsonArray
        val songs = kept?.queue ?: dto.queue.mapIndexed { i, t ->
            val key = ((raw?.getOrNull(i) as? kotlinx.serialization.json.JsonObject)?.get("key") as? kotlinx.serialization.json.JsonPrimitive)?.content
            t.toDomain().copy(jamKey = key)
        }
        // The clock moves on every answer; without it an unchanged room stays the same object to everyone watching.
        val shown = o.filterKeys { it !in setOf("serverNow", "effectivePositionMs", "updatedAt", "queueSame", "answerResult") }.toMutableMap()
        if (kept != null) kept.json?.let { (json.parseToJsonElement(it) as? kotlinx.serialization.json.JsonObject)?.get("queue")?.let { q -> shown["queue"] = q } }
        return JamRoomState(
            roomCode = dto.roomCode,
            hostName = dto.hostName,
            isHost = dto.isHost,
            currentIndex = dto.currentIndex,
            isPlaying = dto.isPlaying,
            queue = songs,
            participants = dto.participants.map { JamRoomParticipant(it.userId, it.name) },
            latestPulseEmoji = dto.latestPulse?.emoji,
            latestPulseFrom = dto.latestPulse?.from,
            game = dto.game?.let { g ->
                com.groove.music.domain.model.JamGame(
                    id = g.id,
                    questions = g.questions.map { com.groove.music.domain.model.JamQuizQuestion(it.title, it.artist, it.start, it.options) },
                    scores = g.scores.values.sortedByDescending { it.points }.map { it.name to it.points },
                )
            },
            positionMs = dto.positionMs,
            stateAt = dto.stateAt,
            rate = dto.rate.takeIf { it > 0f } ?: 1f,
            queueRev = dto.queueRev,
            title = dto.title,
            json = kotlinx.serialization.json.JsonObject(shown).toString(),
        )
    }

    suspend fun generateSonicBlend(friendIdentifier: String): Result<SonicBlendResult> {
        val token = preferencesDataStore.cloudAccount.first().token
            ?: return Result.failure(IllegalStateException("Sign in to make a blend."))
        val deviceId = preferencesDataStore.getOrCreateDeviceId()
        return cloudClient.generateSonicBlend(token, friendIdentifier, deviceId = deviceId).map { dto ->
            val domainTracks = dto.tracks.map { it.toDomain() }
            val saved = libraryRepository.saveImportedPlaylist(
                name = dto.blendName,
                description = "Blend • ${dto.matchPercent}% taste match",
                artworkUrl = domainTracks.firstOrNull()?.artworkUrl,
                tracks = domainTracks,
            )
            trackAction(
                type = "sonic_blend_generate",
                targetId = saved.id,
                targetTitle = dto.blendName,
                targetSubtitle = friendIdentifier,
                numericValue = dto.matchPercent.toLong(),
                triggerVaultSync = true,
            )
            SonicBlendResult(
                blendName = dto.blendName,
                friendUsername = dto.friendUsername,
                matchPercent = dto.matchPercent,
                sharedArtists = dto.sharedArtists,
                tracks = domainTracks,
                savedPlaylistId = saved.id,
            )
        }
    }

    suspend fun checkForUpdate(installedVersionCode: Int): Result<AppUpdateInfo?> {
        val acc = preferencesDataStore.cloudAccount.first()
        val deviceId = preferencesDataStore.getOrCreateDeviceId()
        return cloudClient.fetchLatestAppVersion(token = acc.token, deviceId = deviceId).map { dto ->
            applyIncomingBroadcastMessages(dto.activeMessages)
            if (dto.latestVersionCode > installedVersionCode) {
                AppUpdateInfo(
                    latestVersionCode = dto.latestVersionCode,
                    latestVersionName = dto.latestVersionName,
                    websiteUrl = dto.websiteUrl,
                    directApkUrl = dto.directApkUrl,
                    releaseNotes = dto.releaseNotes,
                    mandatory = if (dto.minSupportedVersionCode > 0) {
                        installedVersionCode < dto.minSupportedVersionCode
                    } else {
                        dto.mandatory
                    },
                )
            } else {
                null
            }
        }
    }

    /** Groove AI: runs [task] on the server. Needs a signed-in account. */
    /** Groove AI chat, streamed as it's written (see GrooveCloudClient.aiChatStream). */
    fun aiChatStream(message: String): kotlinx.coroutines.flow.Flow<kotlinx.serialization.json.JsonObject> = kotlinx.coroutines.flow.flow {
        val token = preferencesDataStore.cloudAccount.first().token ?: error("Sign in to use Groove AI.")
        emitAll(cloudClient.aiChatStream(token, message, preferencesDataStore.getOrCreateDeviceId()))
    }

    suspend fun aiRequest(task: String, input: kotlinx.serialization.json.JsonObject): Result<kotlinx.serialization.json.JsonObject> {
        val token = preferencesDataStore.cloudAccount.first().token
            ?: return Result.failure(IllegalStateException("Sign in to use Groove AI."))
        val body = kotlinx.serialization.json.JsonObject(input + ("task" to kotlinx.serialization.json.JsonPrimitive(task)))
        return cloudClient.ai(token, body, preferencesDataStore.getOrCreateDeviceId())
    }

    suspend fun social(
        method: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        body: kotlinx.serialization.json.JsonObject? = null,
    ): Result<kotlinx.serialization.json.JsonObject> {
        val token = preferencesDataStore.cloudAccount.first().token
            ?: return Result.failure(IllegalStateException("Sign in first."))
        return cloudClient.social(token, method, path, params, body, preferencesDataStore.getOrCreateDeviceId())
    }

    suspend fun aiGet(task: String): Result<kotlinx.serialization.json.JsonObject> {
        val token = preferencesDataStore.cloudAccount.first().token
            ?: return Result.failure(IllegalStateException("Sign in to use Groove AI."))
        return cloudClient.aiGet(token, task, preferencesDataStore.getOrCreateDeviceId())
    }

    // ---------------------------------------------------------------- public playlists and steals
    suspend fun publicPlaylists(q: String, sort: String = "steals") =
        cloudClient.publicPlaylists(preferencesDataStore.cloudAccount.first().token, q, sort).map { it.playlists }

    suspend fun publicPlaylist(publicId: String) =
        cloudClient.publicPlaylist(preferencesDataStore.cloudAccount.first().token, publicId)

    suspend fun myPublicPlaylists(): Result<List<com.groove.music.data.remote.dto.PublicPlaylistDto>> {
        val token = preferencesDataStore.cloudAccount.first().token ?: return Result.success(emptyList())
        return cloudClient.myPublicPlaylists(token).map { it.playlists }
    }

    /** Makes one of your playlists public (its public copy then follows your library on every sync). */
    suspend fun publishPlaylist(playlistId: String): Result<com.groove.music.data.remote.dto.PublicPlaylistDto> {
        val token = preferencesDataStore.cloudAccount.first().token
            ?: return Result.failure(IllegalStateException("Sign in first."))
        val pl = libraryRepository.observePlaylistWithTracks(playlistId).first()
            ?: return Result.failure(IllegalStateException("Playlist not found"))
        val body = kotlinx.serialization.json.buildJsonObject {
            put("action", kotlinx.serialization.json.JsonPrimitive("publish"))
            put("playlist", kotlinx.serialization.json.buildJsonObject {
                put("id", kotlinx.serialization.json.JsonPrimitive(pl.id))
                put("name", kotlinx.serialization.json.JsonPrimitive(pl.name))
                pl.description?.let { put("description", kotlinx.serialization.json.JsonPrimitive(it)) }
                pl.artworkUrl?.let { put("artworkUrl", kotlinx.serialization.json.JsonPrimitive(it)) }
                put("tracks", kotlinx.serialization.json.JsonArray(pl.tracks.map { t ->
                    kotlinx.serialization.json.Json.encodeToJsonElement(CloudTrackDto.serializer(), CloudTrackDto.fromDomain(t))
                }))
            })
        }
        return cloudClient.publicAction(token, body).onSuccess { trackAction("playlist_publish", targetId = playlistId, targetTitle = pl.name) }
    }

    suspend fun unpublishPlaylist(playlistId: String): Result<Unit> {
        val token = preferencesDataStore.cloudAccount.first().token
            ?: return Result.failure(IllegalStateException("Sign in first."))
        val body = kotlinx.serialization.json.buildJsonObject {
            put("action", kotlinx.serialization.json.JsonPrimitive("unpublish"))
            put("playlistId", kotlinx.serialization.json.JsonPrimitive(playlistId))
        }
        return cloudClient.publicAction(token, body).map { }
    }

    /** Saves a public playlist into your library. Returns (new playlist id, steal count). */
    suspend fun stealPlaylist(publicId: String): Result<Pair<String, Int>> {
        val token = preferencesDataStore.cloudAccount.first().token
            ?: return Result.failure(IllegalStateException("Sign in first."))
        val body = kotlinx.serialization.json.buildJsonObject {
            put("action", kotlinx.serialization.json.JsonPrimitive("steal"))
            put("publicId", kotlinx.serialization.json.JsonPrimitive(publicId))
        }
        return cloudClient.publicAction(token, body).mapCatching { dto ->
            val tracks = dto.tracks.map { it.toDomain() }
            val pl = libraryRepository.saveQueueAsPlaylist(dto.name.ifBlank { "Stolen playlist" }, tracks)
            libraryRepository.renamePlaylist(pl.id, pl.name, "Stolen from ${dto.ownerName}" + (dto.description?.let { " · $it" } ?: ""))
            dto.artworkUrl?.takeIf { it.startsWith("groove-cover:") }?.let { libraryRepository.setPlaylistCover(pl.id, it) }
            trackAction("playlist_steal", targetId = publicId, targetTitle = dto.name, targetSubtitle = dto.ownerName, triggerVaultSync = true)
            pl.id to dto.steals
        }
    }

    private suspend fun jamQuiz(body: kotlinx.serialization.json.JsonObject) =
        social("PUT", "/api/jam", body = body).map { o -> jamRoomFrom(o, _jamRoom.value).also { _jamRoom.value = it } to o }

    suspend fun startJamQuiz(code: String, questions: List<com.groove.music.data.remote.dto.JamQuizQuestionDto>): Result<JamRoomState> =
        jamQuiz(json.encodeToJsonElement(JamRoomActionDto.serializer(), JamRoomActionDto(roomCode = code, action = "game_start", questions = questions)) as kotlinx.serialization.json.JsonObject).map { it.first }

    suspend fun endJamQuiz(code: String): Result<JamRoomState> =
        jamQuiz(json.encodeToJsonElement(JamRoomActionDto.serializer(), JamRoomActionDto(roomCode = code, action = "game_end")) as kotlinx.serialization.json.JsonObject).map { it.first }

    /** Answers a quiz question; returns (correct, index of the right option). */
    suspend fun answerJamQuiz(code: String, gameId: String, questionIndex: Int, choice: Int, isHost: Boolean): Result<Pair<Boolean, Int>> =
        jamQuiz(json.encodeToJsonElement(JamRoomActionDto.serializer(), JamRoomActionDto(roomCode = code, action = "game_answer", gameId = gameId, questionIndex = questionIndex, choice = choice)) as kotlinx.serialization.json.JsonObject)
            .map { (_, o) -> json.decodeFromJsonElement(JamRoomDto.serializer(), o).answerResult.let { (it?.correct == true) to (it?.answer ?: -1) } }

    private companion object {
        /**
         * High-frequency UI events that were uploaded on every tap. They add nothing the app uses
         * (plays, likes and library changes are synced separately), so they stay on the device.
         */
        val NOISY_EVENT_TYPES = setOf(
            "track_seek", "track_pause", "track_resume", "app_foreground", "app_background",
            "queue_move", "queue_jump", "lyrics_load", "mood_chip_select", "fx_slider",
            "stereo_width_change", "eq_band_change", "ten_band_change", "bass_boost_change",
            "speed_change", "pitch_change", "ab_loop_set_a", "ab_loop_set_b", "ab_loop_clear",
            "sponsorblock_skip",
        )
        /** Still recorded during a private session: account and settings changes, not listening. */
        val ALWAYS_LOGGED_TYPES = setOf("setting_change", "app_open")
        const val KIND_ACTIVITY = "ACTIVITY"
        const val KIND_PLAY = "PLAY"
        /** At most one library upload per this long while the app is open. */
        const val UPLOAD_GAP_MS = 15 * 60_000L
    }
}
