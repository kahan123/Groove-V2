package com.groove.music.data.local.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.groove.music.data.remote.accounts.SecureStore
import com.groove.music.domain.model.AppIconStyle
import com.groove.music.domain.model.AudioFxSettings
import com.groove.music.domain.model.AudioQualityPreference
import com.groove.music.domain.model.CloudAccountState
import com.groove.music.domain.model.EqualizerPreset
import com.groove.music.domain.model.ReverbPreset
import com.groove.music.domain.model.SavedCloudAccount
import com.groove.music.domain.model.StudioThemePack
import com.groove.music.domain.model.UserProfile
import com.groove.music.domain.model.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

@Singleton
class UserPreferencesDataStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val secureStore: SecureStore,
    private val json: Json,
) {
    @Serializable
    private data class SavedAccountRecord(
        val userId: String,
        val email: String,
        val username: String,
        val avatarIndex: Int = 0,
        val avatarColorArgb: Long = 0xFF10B981L,
        val isAdmin: Boolean = false,
        val lastUsedAtMs: Long = 0L,
    ) {
        fun toDomain() = SavedCloudAccount(
            userId = userId,
            email = email,
            username = username,
            avatarIndex = avatarIndex,
            avatarColorArgb = avatarColorArgb,
            isAdmin = isAdmin,
            lastUsedAtMs = lastUsedAtMs,
        )
    }
    private object Keys {
        val PROFILE_ID = stringPreferencesKey("profile_id")
        val USERNAME = stringPreferencesKey("username")
        val AVATAR_INDEX = intPreferencesKey("avatar_index")
        val AVATAR_COLOR = longPreferencesKey("avatar_color")
        val PROFILE_CREATED_AT = longPreferencesKey("profile_created_at")

        val CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
        val QUALITY_PREFERENCE = stringPreferencesKey("quality_preference")
        val AUTO_RADIO_ENABLED = booleanPreferencesKey("auto_radio_enabled")
        val SMART_QUEUE_ENABLED = booleanPreferencesKey("smart_queue_enabled")
        val SPONSOR_BLOCK_ENABLED = booleanPreferencesKey("sponsor_block_enabled")
        val PREFER_ALBUM_AUDIO = booleanPreferencesKey("prefer_album_audio")
        val AI_ENABLED = booleanPreferencesKey("ai_enabled")
        val AI_DJ_ENABLED = booleanPreferencesKey("ai_dj_enabled")
        val SKIP_SILENCE_ENABLED = booleanPreferencesKey("skip_silence_enabled")
        val AUTO_CACHE_LIKED_WIFI = booleanPreferencesKey("auto_cache_liked_wifi")
        val AUTO_CACHE_REPEAT_WIFI = booleanPreferencesKey("auto_cache_repeat_wifi")
        val LIVE_VISUALIZER_ENABLED = booleanPreferencesKey("live_visualizer_enabled")
        val GAPLESS_ENABLED = booleanPreferencesKey("gapless_enabled")
        val VINYL_MODE_PREFERRED = booleanPreferencesKey("vinyl_mode_preferred")
        val INCOGNITO_MODE = booleanPreferencesKey("incognito_mode")
        val PER_TRACK_MEMORY = booleanPreferencesKey("per_track_memory")
        val SLEEP_FADE_SECONDS = intPreferencesKey("sleep_fade_seconds")
        val THEME_PACK = stringPreferencesKey("theme_pack")
        val THEME_USER_CHOSEN = booleanPreferencesKey("theme_user_chosen")
        val DARK_MODE_DEFAULT_V1 = booleanPreferencesKey("dark_mode_default_v1")
        val APP_ICON_STYLE = stringPreferencesKey("app_icon_style")
        val DEVICE_EQ_PROFILES = stringPreferencesKey("device_eq_profiles")

        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val EQ_PRESET = stringPreferencesKey("eq_preset")
        val EQ_BANDS_CSV = stringPreferencesKey("eq_bands_csv")
        val TEN_BAND_EQ_CSV = stringPreferencesKey("ten_band_eq_csv")
        val BASS_BOOST_STRENGTH = intPreferencesKey("bass_boost_strength")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val PLAYBACK_PITCH = floatPreferencesKey("playback_pitch")
        val REVERB_PRESET = stringPreferencesKey("reverb_preset")
        val LOUDNESS_NORMALIZE = booleanPreferencesKey("loudness_normalize")
        val VOCAL_REDUCE = booleanPreferencesKey("vocal_reduce")
        val SPATIAL_ORBIT = booleanPreferencesKey("spatial_orbit")
        val SPATIAL_ORBIT_RATE = floatPreferencesKey("spatial_orbit_rate")
        val STEREO_WIDTH = floatPreferencesKey("stereo_width")
        val HEADPHONE_CURVE_NAME = stringPreferencesKey("headphone_curve_name")

        val CLOUD_TOKEN = stringPreferencesKey("cloud_token")
        val SERVER_URL = stringPreferencesKey("server_url")
        val CLOUD_USER_ID = stringPreferencesKey("cloud_user_id")
        val CLOUD_EMAIL = stringPreferencesKey("cloud_email")
        val CLOUD_USERNAME = stringPreferencesKey("cloud_username")
        val CLOUD_AVATAR_INDEX = intPreferencesKey("cloud_avatar_index")
        val CLOUD_AVATAR_COLOR = longPreferencesKey("cloud_avatar_color")
        val CLOUD_IS_ADMIN = androidx.datastore.preferences.core.booleanPreferencesKey("cloud_is_admin")
        val CLOUD_LAST_SYNC_AT = longPreferencesKey("cloud_last_sync_at")
        val CLOUD_SESSION_REV = longPreferencesKey("cloud_session_rev")
        val LAST_LIBRARY_OWNER_ID = stringPreferencesKey("last_library_owner_id")
        val SAVED_ACCOUNTS_JSON = stringPreferencesKey("saved_accounts_json")
        val DISMISSED_MESSAGE_IDS = stringPreferencesKey("dismissed_message_ids")

        val DELETED_PLAYLIST_TOMBSTONES = stringPreferencesKey("deleted_playlist_tombstones")
        val UNLIKED_TRACK_TOMBSTONES = stringPreferencesKey("unliked_track_tombstones")
        val UNDISLIKED_TRACK_TOMBSTONES = stringPreferencesKey("undisliked_track_tombstones")
        val REMOVED_PLAYLIST_TRACK_TOMBSTONES = stringPreferencesKey("removed_playlist_track_tombstones")
        val PLAYBACK_SNAPSHOT_JSON = stringPreferencesKey("playback_snapshot_json")
        val REGION = stringPreferencesKey("region")
        val DJ_MIX = booleanPreferencesKey("dj_mix")
        val SETTINGS_UPDATED_AT = longPreferencesKey("settings_updated_at")
        val PROFILE_UPDATED_AT = longPreferencesKey("profile_updated_at")
        val SEARCHES_CLEARED_AT = longPreferencesKey("searches_cleared_at")
        val REMOVED_SEARCHES = stringPreferencesKey("removed_searches")
        val FORGOTTEN_MEMORIES = stringPreferencesKey("forgotten_memories")
        val SAVED_ALBUMS = stringPreferencesKey("saved_albums")
        val UNSAVED_ALBUMS = stringPreferencesKey("unsaved_albums")
        val FOLDERS = stringPreferencesKey("library_folders")
        val DELETED_FOLDERS = stringPreferencesKey("deleted_folders")
        val SYNC_MARK = stringPreferencesKey("sync_mark")
        val SIGNED_OUT_WHY = stringPreferencesKey("signed_out_why")
        val CLOUD_EMAIL_VERIFIED = booleanPreferencesKey("cloud_email_verified")
        val CLOUD_ADMIN_PENDING = booleanPreferencesKey("cloud_admin_pending")
        val CUSTOM_SPOTIFY_CLIENT_ID = stringPreferencesKey("custom_spotify_client_id")
    }

    private companion object {
        const val SECURE_ACTIVE_TOKEN_KEY = "cloud_token_active"
        const val SECURE_ACCOUNT_TOKEN_PREFIX = "cloud_token_uid_"
    }

    private val defaultAvatarColors = listOf(
        0xFF10B981L,
        0xFF8B5CF6L,
        0xFFF43F5EL,
        0xFF06B6D4L,
        0xFFF59E0BL,
        0xFF3B82F6L,
    )

    private val adjectives = listOf("Midnight", "Velvet", "Neon", "Sonic", "Cosmic", "Analog", "Lunar", "Prism")
    private val nouns = listOf("Listener", "Vibe", "Audiophile", "Groover", "Drifter", "Pulse", "Echo", "Wave")

    val userProfile: Flow<UserProfile> = dataStore.data.map { prefs ->
        UserProfile(
            id = prefs[Keys.PROFILE_ID] ?: "pending",
            username = prefs[Keys.USERNAME] ?: "Midnight Listener",
            avatarIndex = prefs[Keys.AVATAR_INDEX] ?: 0,
            avatarColorArgb = prefs[Keys.AVATAR_COLOR] ?: 0xFF10B981L,
            createdAt = prefs[Keys.PROFILE_CREATED_AT] ?: System.currentTimeMillis(),
        )
    }

    val cloudAccount: Flow<CloudAccountState> = dataStore.data.map { prefs ->
        prefs[Keys.CLOUD_SESSION_REV] // Observe session rev so Keystore token updates emit reliably.
        val userId = prefs[Keys.CLOUD_USER_ID]
        val legacyToken = prefs[Keys.CLOUD_TOKEN]?.takeIf { it.isNotBlank() }
        val token = secureStore.getString(SECURE_ACTIVE_TOKEN_KEY)?.takeIf { it.isNotBlank() }
            ?: legacyToken
        CloudAccountState(
            isSignedIn = !token.isNullOrBlank(),
            isSessionLoaded = true,
            userId = userId,
            email = prefs[Keys.CLOUD_EMAIL],
            username = prefs[Keys.CLOUD_USERNAME],
            avatarIndex = prefs[Keys.CLOUD_AVATAR_INDEX] ?: 0,
            avatarColorArgb = prefs[Keys.CLOUD_AVATAR_COLOR] ?: 0xFF10B981L,
            isAdmin = prefs[Keys.CLOUD_IS_ADMIN] ?: false,
            emailVerified = prefs[Keys.CLOUD_EMAIL_VERIFIED] ?: true,
            adminPending = prefs[Keys.CLOUD_ADMIN_PENDING] ?: false,
            signedOutBecause = prefs[Keys.SIGNED_OUT_WHY]?.takeIf { it.isNotBlank() },
            token = token,
            lastSyncAtMs = prefs[Keys.CLOUD_LAST_SYNC_AT] ?: 0L,
        )
    }

    val savedAccounts: Flow<List<SavedCloudAccount>> = dataStore.data.map { prefs ->
        parseSavedAccounts(prefs[Keys.SAVED_ACCOUNTS_JSON])
            .sortedByDescending { it.lastUsedAtMs }
            .map { it.toDomain() }
    }

    val dismissedMessageIds: Flow<Set<String>> = dataStore.data.map { prefs ->
        prefs[Keys.DISMISSED_MESSAGE_IDS]
            ?.split("|")
            ?.filter { it.isNotBlank() }
            ?.toSet()
            ?: emptySet()
    }

    val userSettings: Flow<UserSettings> = dataStore.data.map { prefs ->
        val qualityPref = prefs[Keys.QUALITY_PREFERENCE]?.let {
            runCatching { AudioQualityPreference.valueOf(it) }.getOrNull()
        } ?: AudioQualityPreference.HIGHEST_OPUS

        val eqPreset = prefs[Keys.EQ_PRESET]?.let {
            runCatching { EqualizerPreset.valueOf(it) }.getOrNull()
        } ?: EqualizerPreset.FLAT

        val reverb = prefs[Keys.REVERB_PRESET]?.let {
            runCatching { ReverbPreset.valueOf(it) }.getOrNull()
        } ?: ReverbPreset.NONE

        val parsedBands = prefs[Keys.EQ_BANDS_CSV]
            ?.split(",")
            ?.mapNotNull { it.toFloatOrNull() }
            ?.takeIf { it.size == 5 }
            ?: eqPreset.bandsDb

        val parsedTenBands = prefs[Keys.TEN_BAND_EQ_CSV]
            ?.split(",")
            ?.mapNotNull { it.toFloatOrNull() }
            ?.takeIf { it.size == 10 }
            ?: List(10) { 0f }


        val themePack = prefs[Keys.THEME_PACK]?.let {
            runCatching { StudioThemePack.valueOf(it) }.getOrNull()
        } ?: StudioThemePack.MONOCHROME_INK

        val iconStyle = prefs[Keys.APP_ICON_STYLE]?.let {
            runCatching { AppIconStyle.valueOf(it) }.getOrNull()
        } ?: AppIconStyle.EMERALD

        val deviceMap = parseDeviceEqMap(prefs[Keys.DEVICE_EQ_PROFILES])

        UserSettings(
            crossfadeSeconds = prefs[Keys.CROSSFADE_SECONDS] ?: 4,
            qualityPreference = qualityPref,
            autoRadioEnabled = prefs[Keys.AUTO_RADIO_ENABLED] ?: true,
            smartQueueEnabled = prefs[Keys.SMART_QUEUE_ENABLED] ?: true,
            sponsorBlockEnabled = prefs[Keys.SPONSOR_BLOCK_ENABLED] ?: true,
            preferAlbumAudio = prefs[Keys.PREFER_ALBUM_AUDIO] ?: true,
            aiEnabled = prefs[Keys.AI_ENABLED] ?: true,
            aiDjEnabled = prefs[Keys.AI_DJ_ENABLED] ?: false,
            skipSilenceEnabled = prefs[Keys.SKIP_SILENCE_ENABLED] ?: false,
            autoCacheLikedWifi = prefs[Keys.AUTO_CACHE_LIKED_WIFI] ?: false,
            autoCacheRepeatWifi = prefs[Keys.AUTO_CACHE_REPEAT_WIFI] ?: false,
            liveVisualizerEnabled = prefs[Keys.LIVE_VISUALIZER_ENABLED] ?: true,
            gaplessEnabled = prefs[Keys.GAPLESS_ENABLED] ?: true,
            vinylModePreferred = prefs[Keys.VINYL_MODE_PREFERRED] ?: false,
            incognitoModeEnabled = prefs[Keys.INCOGNITO_MODE] ?: false,
            perTrackMemoryEnabled = prefs[Keys.PER_TRACK_MEMORY] ?: true,
            sleepFadeSeconds = prefs[Keys.SLEEP_FADE_SECONDS] ?: 30,
            themePack = themePack,
            appIconStyle = iconStyle,
            deviceEqProfiles = deviceMap,
            audioFx = AudioFxSettings(
                enabled = prefs[Keys.EQ_ENABLED] ?: true,
                preset = eqPreset,
                bandLevelsDb = parsedBands,
                tenBandLevelsDb = parsedTenBands,
                bassBoostStrength = prefs[Keys.BASS_BOOST_STRENGTH] ?: eqPreset.defaultBassBoost,
                playbackSpeed = prefs[Keys.PLAYBACK_SPEED] ?: 1.0f,
                playbackPitch = prefs[Keys.PLAYBACK_PITCH] ?: 1.0f,
                reverbPreset = reverb,
                loudnessNormalize = prefs[Keys.LOUDNESS_NORMALIZE] ?: false,
                vocalReduceEnabled = prefs[Keys.VOCAL_REDUCE] ?: false,
                spatialOrbitEnabled = prefs[Keys.SPATIAL_ORBIT] ?: false,
                spatialOrbitRateHz = prefs[Keys.SPATIAL_ORBIT_RATE] ?: 0.16f,
                stereoWidth = prefs[Keys.STEREO_WIDTH] ?: 1.0f,
                matchedHeadphoneName = prefs[Keys.HEADPHONE_CURVE_NAME],
            ),
            region = prefs[Keys.REGION].orEmpty(),
            djMix = prefs[Keys.DJ_MIX] ?: true,
        )
    }.distinctUntilChanged()

    suspend fun ensureProfileInitialized(): UserProfile {
        val current = dataStore.data.first()
        val existingId = current[Keys.PROFILE_ID]
        if (!existingId.isNullOrBlank()) {
            return UserProfile(
                id = existingId,
                username = current[Keys.USERNAME] ?: "Midnight Listener",
                avatarIndex = current[Keys.AVATAR_INDEX] ?: 0,
                avatarColorArgb = current[Keys.AVATAR_COLOR] ?: 0xFF10B981L,
                createdAt = current[Keys.PROFILE_CREATED_AT] ?: System.currentTimeMillis(),
            )
        }

        val generatedId = UUID.randomUUID().toString()
        val generatedName = "${adjectives.random()} ${nouns.random()}"
        val avatarIndex = Random.nextInt(0, 6)
        val avatarColor = defaultAvatarColors[avatarIndex]
        val createdAt = System.currentTimeMillis()

        dataStore.edit { prefs ->
            prefs[Keys.PROFILE_ID] = generatedId
            prefs[Keys.USERNAME] = generatedName
            prefs[Keys.AVATAR_INDEX] = avatarIndex
            prefs[Keys.AVATAR_COLOR] = avatarColor
            prefs[Keys.PROFILE_CREATED_AT] = createdAt
        }

        return UserProfile(
            id = generatedId,
            username = generatedName,
            avatarIndex = avatarIndex,
            avatarColorArgb = avatarColor,
            createdAt = createdAt,
        )
    }

    suspend fun migrateLegacyCloudTokenIfNeeded() {
        val current = dataStore.data.first()
        if (current[Keys.DARK_MODE_DEFAULT_V1] != true) {
            dataStore.edit { prefs ->
                prefs[Keys.DARK_MODE_DEFAULT_V1] = true
                if (prefs[Keys.THEME_USER_CHOSEN] != true &&
                    (prefs[Keys.THEME_PACK].isNullOrBlank() || prefs[Keys.THEME_PACK] == StudioThemePack.DYNAMIC_ALBUM.name)
                ) {
                    prefs[Keys.THEME_PACK] = StudioThemePack.MONOCHROME_INK.name
                }
            }
        }
        val legacyToken = current[Keys.CLOUD_TOKEN]?.takeIf { it.isNotBlank() } ?: return
        val uid = current[Keys.CLOUD_USER_ID]?.takeIf { it.isNotBlank() }
        secureStore.putString(SECURE_ACTIVE_TOKEN_KEY, legacyToken)
        if (uid != null) {
            secureStore.putString("$SECURE_ACCOUNT_TOKEN_PREFIX$uid", legacyToken)
        }
        dataStore.edit { prefs ->
            prefs.remove(Keys.CLOUD_TOKEN)
            if (uid != null) {
                val accounts = parseSavedAccounts(prefs[Keys.SAVED_ACCOUNTS_JSON]).toMutableList()
                if (accounts.none { it.userId == uid }) {
                    accounts.add(
                        SavedAccountRecord(
                            userId = uid,
                            email = prefs[Keys.CLOUD_EMAIL].orEmpty(),
                            username = prefs[Keys.CLOUD_USERNAME] ?: "Groove Listener",
                            avatarIndex = prefs[Keys.CLOUD_AVATAR_INDEX] ?: 0,
                            avatarColorArgb = prefs[Keys.CLOUD_AVATAR_COLOR] ?: 0xFF10B981L,
                            isAdmin = prefs[Keys.CLOUD_IS_ADMIN] ?: false,
                            lastUsedAtMs = System.currentTimeMillis(),
                        )
                    )
                    prefs[Keys.SAVED_ACCOUNTS_JSON] = encodeSavedAccounts(accounts)
                }
            }
            prefs[Keys.CLOUD_SESSION_REV] = System.currentTimeMillis()
        }
    }

    suspend fun saveCloudSession(
        token: String,
        userId: String,
        email: String,
        username: String,
        avatarIndex: Int,
        avatarColorArgb: Long,
        isAdmin: Boolean = false,
        emailVerified: Boolean = true,
        adminPending: Boolean = false,
    ) {
        val now = System.currentTimeMillis()
        secureStore.putString(SECURE_ACTIVE_TOKEN_KEY, token)
        if (userId.isNotBlank()) {
            secureStore.putString("$SECURE_ACCOUNT_TOKEN_PREFIX$userId", token)
        }
        dataStore.edit { prefs ->
            prefs.remove(Keys.CLOUD_TOKEN)
            prefs[Keys.CLOUD_USER_ID] = userId
            prefs[Keys.CLOUD_EMAIL] = email
            prefs[Keys.CLOUD_USERNAME] = username
            prefs[Keys.CLOUD_AVATAR_INDEX] = avatarIndex
            prefs[Keys.CLOUD_AVATAR_COLOR] = avatarColorArgb
            prefs[Keys.CLOUD_IS_ADMIN] = isAdmin
            prefs[Keys.CLOUD_EMAIL_VERIFIED] = emailVerified
            prefs[Keys.CLOUD_ADMIN_PENDING] = adminPending
            prefs.remove(Keys.SIGNED_OUT_WHY)
            if (userId.isNotBlank()) {
                prefs[Keys.LAST_LIBRARY_OWNER_ID] = userId
                val updated = parseSavedAccounts(prefs[Keys.SAVED_ACCOUNTS_JSON])
                    .filterNot { it.userId == userId }
                    .toMutableList()
                updated.add(
                    0,
                    SavedAccountRecord(
                        userId = userId,
                        email = email,
                        username = username,
                        avatarIndex = avatarIndex,
                        avatarColorArgb = avatarColorArgb,
                        isAdmin = isAdmin,
                        lastUsedAtMs = now,
                    )
                )
                prefs[Keys.SAVED_ACCOUNTS_JSON] = encodeSavedAccounts(updated)
            }
            prefs[Keys.CLOUD_SESSION_REV] = now
            prefs[Keys.USERNAME] = username
            prefs[Keys.AVATAR_INDEX] = avatarIndex
            prefs[Keys.AVATAR_COLOR] = avatarColorArgb
        }
    }

    suspend fun getSavedAccountToken(userId: String): String? =
        secureStore.getString("$SECURE_ACCOUNT_TOKEN_PREFIX$userId")?.takeIf { it.isNotBlank() }

    suspend fun removeSavedAccount(userId: String) {
        secureStore.remove("$SECURE_ACCOUNT_TOKEN_PREFIX$userId")
        dataStore.edit { prefs ->
            val filtered = parseSavedAccounts(prefs[Keys.SAVED_ACCOUNTS_JSON]).filterNot { it.userId == userId }
            prefs[Keys.SAVED_ACCOUNTS_JSON] = encodeSavedAccounts(filtered)
        }
    }

    suspend fun getLastLibraryOwnerId(): String? =
        dataStore.data.first()[Keys.LAST_LIBRARY_OWNER_ID]?.takeIf { it.isNotBlank() }

    suspend fun updateCloudSyncTimestamp(timestampMs: Long) {
        dataStore.edit { prefs ->
            prefs[Keys.CLOUD_LAST_SYNC_AT] = timestampMs
        }
    }

    /** The server handed out a fresh sign-in for the account that is in use. */
    suspend fun renewToken(old: String, fresh: String) {
        val uid = dataStore.data.first()[Keys.CLOUD_USER_ID]
        if (secureStore.getString(SECURE_ACTIVE_TOKEN_KEY) != old) return
        secureStore.putString(SECURE_ACTIVE_TOKEN_KEY, fresh)
        if (!uid.isNullOrBlank()) secureStore.putString("$SECURE_ACCOUNT_TOKEN_PREFIX$uid", fresh)
        dataStore.edit { it[Keys.CLOUD_SESSION_REV] = System.currentTimeMillis() }
    }

    /** [because]: the sign-in was refused by the server. The library stays; the sign-in screen says why. */
    suspend fun clearCloudSession(forgetSavedAccount: Boolean = false, because: String? = null) {
        val activeUid = dataStore.data.first()[Keys.CLOUD_USER_ID]
        secureStore.remove(SECURE_ACTIVE_TOKEN_KEY)
        if ((forgetSavedAccount || because != null) && !activeUid.isNullOrBlank()) {
            secureStore.remove("$SECURE_ACCOUNT_TOKEN_PREFIX$activeUid")
        }
        dataStore.edit { prefs ->
            prefs.remove(Keys.CLOUD_TOKEN)
            prefs.remove(Keys.CLOUD_USER_ID)
            prefs.remove(Keys.CLOUD_EMAIL)
            prefs.remove(Keys.CLOUD_USERNAME)
            prefs.remove(Keys.CLOUD_IS_ADMIN)
            prefs.remove(Keys.CLOUD_EMAIL_VERIFIED)
            prefs.remove(Keys.CLOUD_ADMIN_PENDING)
            prefs.remove(Keys.CLOUD_LAST_SYNC_AT)
            if (because != null) prefs[Keys.SIGNED_OUT_WHY] = because else prefs.remove(Keys.SIGNED_OUT_WHY)
            if (forgetSavedAccount && !activeUid.isNullOrBlank()) {
                val filtered = parseSavedAccounts(prefs[Keys.SAVED_ACCOUNTS_JSON]).filterNot { it.userId == activeUid }
                prefs[Keys.SAVED_ACCOUNTS_JSON] = encodeSavedAccounts(filtered)
                if (prefs[Keys.LAST_LIBRARY_OWNER_ID] == activeUid) {
                    prefs.remove(Keys.LAST_LIBRARY_OWNER_ID)
                }
            }
            prefs[Keys.CLOUD_SESSION_REV] = System.currentTimeMillis()
        }
    }

    suspend fun resetUserScopedPrefsForAccountSwitch() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.PLAYBACK_SNAPSHOT_JSON)
            prefs.remove(Keys.DELETED_PLAYLIST_TOMBSTONES)
            prefs.remove(Keys.UNLIKED_TRACK_TOMBSTONES)
            prefs.remove(Keys.UNDISLIKED_TRACK_TOMBSTONES)
            prefs.remove(Keys.REMOVED_PLAYLIST_TRACK_TOMBSTONES)
            prefs.remove(Keys.DISMISSED_MESSAGE_IDS)
            prefs.remove(Keys.CLOUD_LAST_SYNC_AT)
            prefs.remove(Keys.SAVED_ALBUMS)
            prefs.remove(Keys.UNSAVED_ALBUMS)
            prefs.remove(Keys.FOLDERS)
            prefs.remove(Keys.DELETED_FOLDERS)
            prefs.remove(Keys.SEARCHES_CLEARED_AT)
            prefs.remove(Keys.REMOVED_SEARCHES)
            prefs.remove(Keys.FORGOTTEN_MEMORIES)
            prefs.remove(Keys.SETTINGS_UPDATED_AT)
            prefs.remove(Keys.PROFILE_UPDATED_AT)
            prefs.remove(Keys.SYNC_MARK)
        }
    }

    // ---------------------------------------------------------------- what sync needs to know
    private suspend fun changeSetting(change: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        dataStore.edit { change(it); it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis() }
    }

    suspend fun updateRegion(code: String) = changeSetting { it[Keys.REGION] = code.trim().uppercase().take(2) }

    /** Mixing is about this phone's battery, so it stays on this phone. */
    suspend fun updateDjMix(on: Boolean) {
        dataStore.edit { it[Keys.DJ_MIX] = on }
    }

    suspend fun settingsUpdatedAt(): Long = dataStore.data.first()[Keys.SETTINGS_UPDATED_AT] ?: 0L
    suspend fun profileUpdatedAt(): Long = dataStore.data.first()[Keys.PROFILE_UPDATED_AT] ?: 0L

    /** Another device's settings, all at once. Speed, pitch and a private session belong to each device. */
    suspend fun applyCloudSettings(cs: com.groove.music.data.remote.dto.CloudSettingsDto, at: Long) {
        dataStore.edit { prefs ->
            prefs[Keys.CROSSFADE_SECONDS] = cs.crossfadeSeconds.coerceIn(0, 12)
            runCatching { AudioQualityPreference.valueOf(cs.qualityPreference) }.getOrNull()?.let { prefs[Keys.QUALITY_PREFERENCE] = it.name }
            prefs[Keys.AUTO_RADIO_ENABLED] = cs.autoRadioEnabled
            prefs[Keys.SMART_QUEUE_ENABLED] = cs.smartQueueEnabled
            prefs[Keys.SPONSOR_BLOCK_ENABLED] = cs.sponsorBlockEnabled
            prefs[Keys.SKIP_SILENCE_ENABLED] = cs.skipSilenceEnabled
            prefs[Keys.AUTO_CACHE_LIKED_WIFI] = cs.autoCacheLikedWifi
            prefs[Keys.AUTO_CACHE_REPEAT_WIFI] = cs.autoCacheRepeatWifi
            prefs[Keys.PER_TRACK_MEMORY] = cs.perTrackMemoryEnabled
            prefs[Keys.SLEEP_FADE_SECONDS] = cs.sleepFadeSeconds.coerceIn(0, 60)
            prefs[Keys.PREFER_ALBUM_AUDIO] = cs.preferAlbumAudio
            prefs[Keys.AI_ENABLED] = cs.aiEnabled
            cs.region?.let { prefs[Keys.REGION] = it }
            runCatching { StudioThemePack.valueOf(cs.themePack) }.getOrNull()?.let {
                if (prefs[Keys.THEME_USER_CHOSEN] == true || it == StudioThemePack.MONOCHROME_INK) prefs[Keys.THEME_PACK] = it.name
            }
            prefs[Keys.LOUDNESS_NORMALIZE] = cs.loudnessNormalize
            prefs[Keys.VOCAL_REDUCE] = cs.vocalReduceEnabled
            prefs[Keys.SPATIAL_ORBIT] = cs.spatialOrbitEnabled
            prefs[Keys.SPATIAL_ORBIT_RATE] = cs.spatialOrbitRateHz.coerceIn(0.05f, 0.6f)
            prefs[Keys.STEREO_WIDTH] = cs.stereoWidth.coerceIn(0.5f, 1.8f)
            prefs[Keys.SETTINGS_UPDATED_AT] = at
        }
    }

    suspend fun applyCloudProfile(username: String, avatarIndex: Int, avatarColorArgb: Long, at: Long) {
        updateProfile(username, avatarIndex, avatarColorArgb)
        dataStore.edit { it[Keys.PROFILE_UPDATED_AT] = at }
    }

    /** What the server and this phone last agreed on, so a start doesn't fetch the whole library again. */
    data class SyncMark(val userId: String, val updatedAt: Long, val hash: String)

    suspend fun syncMark(userId: String): SyncMark {
        val parts = dataStore.data.first()[Keys.SYNC_MARK]?.split("|")
        return if (parts?.size == 3 && parts[0] == userId) SyncMark(userId, parts[1].toLongOrNull() ?: 0L, parts[2]) else SyncMark(userId, 0L, "")
    }

    suspend fun saveSyncMark(mark: SyncMark) {
        dataStore.edit { it[Keys.SYNC_MARK] = "${mark.userId}|${mark.updatedAt}|${mark.hash}" }
    }

    // ---------------------------------------------------------------- saved albums and folders
    private inline fun <reified T> readList(raw: String?): List<T> = raw?.let { runCatching { json.decodeFromString<List<T>>(it) }.getOrNull() }.orEmpty()

    val savedAlbums: Flow<List<com.groove.music.domain.model.SavedAlbum>> = dataStore.data.map { readList(it[Keys.SAVED_ALBUMS]) }
    val folders: Flow<List<com.groove.music.domain.model.LibraryFolder>> = dataStore.data.map { readList(it[Keys.FOLDERS]) }

    suspend fun saveAlbum(album: com.groove.music.domain.model.SavedAlbum, keep: Boolean) {
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            val others = readList<com.groove.music.domain.model.SavedAlbum>(prefs[Keys.SAVED_ALBUMS]).filter { it.id != album.id }
            val gone = parseTombstones(prefs[Keys.UNSAVED_ALBUMS]).toMutableMap()
            if (keep) gone.remove(album.id) else gone[album.id] = now
            prefs[Keys.SAVED_ALBUMS] = json.encodeToString(if (keep) listOf(album.copy(addedAt = now)) + others else others)
            prefs[Keys.UNSAVED_ALBUMS] = encodeTombstones(gone, 300)
        }
    }

    /** A playlist sits in one folder at a time. */
    suspend fun saveFolder(folder: com.groove.music.domain.model.LibraryFolder) {
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            val mine = folder.playlistIds.toSet()
            val others = readList<com.groove.music.domain.model.LibraryFolder>(prefs[Keys.FOLDERS]).filter { it.id != folder.id }
                .map { f -> if (f.playlistIds.any { it in mine }) f.copy(playlistIds = f.playlistIds.filter { it !in mine }, updatedAt = now) else f }
            prefs[Keys.FOLDERS] = json.encodeToString((others + folder.copy(name = folder.name.trim().take(60).ifBlank { "Folder" }, playlistIds = folder.playlistIds.distinct(), updatedAt = now)).sortedBy { it.name.lowercase() })
            prefs[Keys.DELETED_FOLDERS] = encodeTombstones(parseTombstones(prefs[Keys.DELETED_FOLDERS]) - folder.id, 100)
        }
    }

    suspend fun deleteFolder(id: String) {
        dataStore.edit { prefs ->
            prefs[Keys.FOLDERS] = json.encodeToString(readList<com.groove.music.domain.model.LibraryFolder>(prefs[Keys.FOLDERS]).filter { it.id != id })
            prefs[Keys.DELETED_FOLDERS] = encodeTombstones(parseTombstones(prefs[Keys.DELETED_FOLDERS]) + (id to System.currentTimeMillis()), 100)
        }
    }

    // ---------------------------------------------------------------- searches and speeds to forget
    // Searches can hold any letter, so these are kept as JSON.
    private fun readMarks(raw: String?): Map<String, Long> = raw?.let { runCatching { json.decodeFromString<Map<String, Long>>(it) }.getOrNull() }.orEmpty()
    private fun writeMarks(map: Map<String, Long>) = json.encodeToString(map.entries.sortedByDescending { it.value }.take(200).associate { it.key to it.value })

    suspend fun forgetSearch(query: String) {
        dataStore.edit { it[Keys.REMOVED_SEARCHES] = writeMarks(readMarks(it[Keys.REMOVED_SEARCHES]) + (query.trim() to System.currentTimeMillis())) }
    }

    suspend fun forgetAllSearches() {
        dataStore.edit { it[Keys.SEARCHES_CLEARED_AT] = System.currentTimeMillis(); it.remove(Keys.REMOVED_SEARCHES) }
    }

    suspend fun forgetMemory(trackId: String) {
        dataStore.edit { it[Keys.FORGOTTEN_MEMORIES] = writeMarks(readMarks(it[Keys.FORGOTTEN_MEMORIES]) + (trackId to System.currentTimeMillis())) }
    }

    /** Everything above, for an upload. */
    data class LibraryMarks(
        val searchesClearedAt: Long,
        val removedSearches: Map<String, Long>,
        val forgottenMemories: Map<String, Long>,
        val savedAlbums: List<com.groove.music.domain.model.SavedAlbum>,
        val unsavedAlbums: Map<String, Long>,
        val folders: List<com.groove.music.domain.model.LibraryFolder>,
        val deletedFolders: Map<String, Long>,
    )

    suspend fun libraryMarks(): LibraryMarks = dataStore.data.first().let {
        LibraryMarks(
            it[Keys.SEARCHES_CLEARED_AT] ?: 0L, readMarks(it[Keys.REMOVED_SEARCHES]), readMarks(it[Keys.FORGOTTEN_MEMORIES]),
            readList(it[Keys.SAVED_ALBUMS]), parseTombstones(it[Keys.UNSAVED_ALBUMS]), readList(it[Keys.FOLDERS]), parseTombstones(it[Keys.DELETED_FOLDERS]),
        )
    }

    /** Joins what another device saved, kept and forgot with what this one did. Returns the result. */
    suspend fun mergeLibraryMarks(cloud: LibraryMarks): LibraryMarks {
        fun newer(a: Map<String, Long>, b: Map<String, Long>) = (a.keys + b.keys).associateWith { maxOf(a[it] ?: 0L, b[it] ?: 0L) }
        dataStore.edit { prefs ->
            val gone = newer(parseTombstones(prefs[Keys.UNSAVED_ALBUMS]), cloud.unsavedAlbums)
            val dead = newer(parseTombstones(prefs[Keys.DELETED_FOLDERS]), cloud.deletedFolders)
            val albums = (readList<com.groove.music.domain.model.SavedAlbum>(prefs[Keys.SAVED_ALBUMS]) + cloud.savedAlbums)
                .groupBy { it.id }.values.map { l -> l.maxBy { it.addedAt } }.filter { (gone[it.id] ?: 0L) < maxOf(1L, it.addedAt) }.sortedByDescending { it.addedAt }
            val folders = (readList<com.groove.music.domain.model.LibraryFolder>(prefs[Keys.FOLDERS]) + cloud.folders)
                .groupBy { it.id }.values.map { l -> l.maxBy { it.updatedAt } }.filter { (dead[it.id] ?: 0L) < maxOf(1L, it.updatedAt) }.sortedBy { it.name.lowercase() }
            prefs[Keys.SAVED_ALBUMS] = json.encodeToString(albums)
            prefs[Keys.FOLDERS] = json.encodeToString(folders)
            prefs[Keys.UNSAVED_ALBUMS] = encodeTombstones(gone, 300)
            prefs[Keys.DELETED_FOLDERS] = encodeTombstones(dead, 100)
            prefs[Keys.SEARCHES_CLEARED_AT] = maxOf(prefs[Keys.SEARCHES_CLEARED_AT] ?: 0L, cloud.searchesClearedAt)
            prefs[Keys.REMOVED_SEARCHES] = writeMarks(newer(readMarks(prefs[Keys.REMOVED_SEARCHES]), cloud.removedSearches))
            prefs[Keys.FORGOTTEN_MEMORIES] = writeMarks(newer(readMarks(prefs[Keys.FORGOTTEN_MEMORIES]), cloud.forgottenMemories))
        }
        return libraryMarks()
    }

    suspend fun dismissBroadcastMessage(messageId: String) {
        val clean = messageId.trim()
        if (clean.isBlank()) return
        dataStore.edit { prefs ->
            val current = prefs[Keys.DISMISSED_MESSAGE_IDS]
                ?.split("|")
                ?.filter { it.isNotBlank() }
                ?.toMutableList()
                ?: mutableListOf()
            if (clean !in current) {
                current.add(0, clean)
            }
            prefs[Keys.DISMISSED_MESSAGE_IDS] = current.take(100).joinToString("|")
        }
    }

    suspend fun updateProfile(username: String, avatarIndex: Int, avatarColorArgb: Long) {
        val cleanName = username.trim().take(32).ifBlank { "Groove Listener" }
        val activeTokenPresent = !secureStore.getString(SECURE_ACTIVE_TOKEN_KEY).isNullOrBlank()
        dataStore.edit { prefs ->
            prefs[Keys.USERNAME] = cleanName
            prefs[Keys.AVATAR_INDEX] = avatarIndex.coerceIn(0, 5)
            prefs[Keys.AVATAR_COLOR] = avatarColorArgb
            if (activeTokenPresent || !prefs[Keys.CLOUD_TOKEN].isNullOrBlank()) {
                prefs[Keys.CLOUD_USERNAME] = cleanName
                prefs[Keys.CLOUD_AVATAR_INDEX] = avatarIndex.coerceIn(0, 5)
                prefs[Keys.CLOUD_AVATAR_COLOR] = avatarColorArgb
                val uid = prefs[Keys.CLOUD_USER_ID]
                if (!uid.isNullOrBlank()) {
                    val list = parseSavedAccounts(prefs[Keys.SAVED_ACCOUNTS_JSON]).map {
                        if (it.userId == uid) it.copy(username = cleanName, avatarIndex = avatarIndex.coerceIn(0, 5), avatarColorArgb = avatarColorArgb)
                        else it
                    }
                    prefs[Keys.SAVED_ACCOUNTS_JSON] = encodeSavedAccounts(list)
                }
            }
            prefs[Keys.PROFILE_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun updateCrossfadeSeconds(seconds: Int) {
        changeSetting { it[Keys.CROSSFADE_SECONDS] = seconds.coerceIn(0, 12) }
    }

    suspend fun updateQualityPreference(preference: AudioQualityPreference) {
        changeSetting { it[Keys.QUALITY_PREFERENCE] = preference.name }
    }

    suspend fun updateAutoRadioEnabled(enabled: Boolean) {
        changeSetting { it[Keys.AUTO_RADIO_ENABLED] = enabled }
    }

    suspend fun updateSmartQueueEnabled(enabled: Boolean) {
        changeSetting { it[Keys.SMART_QUEUE_ENABLED] = enabled }
    }

    suspend fun updateSponsorBlockEnabled(enabled: Boolean) {
        changeSetting { it[Keys.SPONSOR_BLOCK_ENABLED] = enabled }
    }

    /** The server address last read from the website's config file. */
    suspend fun savedServerUrl(): String? = dataStore.data.first()[Keys.SERVER_URL]
    suspend fun saveServerUrl(url: String) {
        dataStore.edit { it[Keys.SERVER_URL] = url }
    }

    suspend fun updatePreferAlbumAudio(enabled: Boolean) {
        changeSetting { it[Keys.PREFER_ALBUM_AUDIO] = enabled }
    }

    suspend fun updateAiEnabled(enabled: Boolean) {
        changeSetting { it[Keys.AI_ENABLED] = enabled }
    }

    suspend fun updateAiDjEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.AI_DJ_ENABLED] = enabled }
    }

    suspend fun updateSkipSilenceEnabled(enabled: Boolean) {
        changeSetting { it[Keys.SKIP_SILENCE_ENABLED] = enabled }
    }

    suspend fun updateAutoCacheLikedWifi(enabled: Boolean) {
        changeSetting { it[Keys.AUTO_CACHE_LIKED_WIFI] = enabled }
    }

    suspend fun updateAutoCacheRepeatWifi(enabled: Boolean) {
        changeSetting { it[Keys.AUTO_CACHE_REPEAT_WIFI] = enabled }
    }

    suspend fun updateLiveVisualizerEnabled(enabled: Boolean) {
        changeSetting { it[Keys.LIVE_VISUALIZER_ENABLED] = enabled }
    }

    suspend fun updateGaplessEnabled(enabled: Boolean) {
        changeSetting { it[Keys.GAPLESS_ENABLED] = enabled }
    }

    suspend fun updateVinylModePreferred(enabled: Boolean) {
        changeSetting { it[Keys.VINYL_MODE_PREFERRED] = enabled }
    }

    suspend fun updateIncognitoMode(enabled: Boolean) {
        dataStore.edit { it[Keys.INCOGNITO_MODE] = enabled }
    }

    suspend fun updatePerTrackMemoryEnabled(enabled: Boolean) {
        changeSetting { it[Keys.PER_TRACK_MEMORY] = enabled }
    }

    suspend fun updateSleepFadeSeconds(seconds: Int) {
        changeSetting { it[Keys.SLEEP_FADE_SECONDS] = seconds.coerceIn(0, 60) }
    }

    suspend fun isThemeUserChosen(): Boolean =
        dataStore.data.first()[Keys.THEME_USER_CHOSEN] == true

    suspend fun updateThemePack(pack: StudioThemePack, userChosen: Boolean = true) {
        dataStore.edit {
            it[Keys.THEME_PACK] = pack.name
            it[Keys.DARK_MODE_DEFAULT_V1] = true
            if (userChosen) {
                it[Keys.THEME_USER_CHOSEN] = true
                it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
            }
        }
    }

    suspend fun updateAppIconStyle(style: AppIconStyle) {
        dataStore.edit { it[Keys.APP_ICON_STYLE] = style.name }
    }

    suspend fun saveDeviceEqProfile(deviceKey: String, preset: EqualizerPreset?) {
        val cleanKey = deviceKey.replace("|", "").replace(":", "").trim()
        if (cleanKey.isBlank()) return
        dataStore.edit { prefs ->
            val map = parseDeviceEqMap(prefs[Keys.DEVICE_EQ_PROFILES]).toMutableMap()
            if (preset == null) {
                map.remove(cleanKey)
            } else {
                map[cleanKey] = preset
            }
            prefs[Keys.DEVICE_EQ_PROFILES] = map.entries.joinToString("|") { "${it.key}:${it.value.name}" }
        }
    }

    suspend fun updateAudioFx(settings: AudioFxSettings) {
        dataStore.edit { prefs ->
            // The parts every device shares. Speed and pitch change with each song, so they don't count.
            if ((prefs[Keys.LOUDNESS_NORMALIZE] ?: false) != settings.loudnessNormalize || (prefs[Keys.VOCAL_REDUCE] ?: false) != settings.vocalReduceEnabled ||
                (prefs[Keys.SPATIAL_ORBIT] ?: false) != settings.spatialOrbitEnabled || (prefs[Keys.STEREO_WIDTH] ?: 1f) != settings.stereoWidth
            ) prefs[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
            prefs[Keys.EQ_ENABLED] = settings.enabled
            prefs[Keys.EQ_PRESET] = settings.preset.name
            prefs[Keys.EQ_BANDS_CSV] = settings.bandLevelsDb
                .take(5)
                .joinToString(",") { "%.2f".format(it.coerceIn(-12f, 12f)) }
            prefs[Keys.TEN_BAND_EQ_CSV] = settings.tenBandLevelsDb
                .take(10)
                .joinToString(",") { "%.2f".format(it.coerceIn(-12f, 12f)) }
            prefs[Keys.BASS_BOOST_STRENGTH] = settings.bassBoostStrength.coerceIn(0, 1000)
            prefs[Keys.PLAYBACK_SPEED] = settings.playbackSpeed.coerceIn(0.5f, 2.0f)
            prefs[Keys.PLAYBACK_PITCH] = settings.playbackPitch.coerceIn(0.75f, 1.5f)
            prefs[Keys.REVERB_PRESET] = settings.reverbPreset.name
            prefs[Keys.LOUDNESS_NORMALIZE] = settings.loudnessNormalize
            prefs[Keys.VOCAL_REDUCE] = settings.vocalReduceEnabled
            prefs[Keys.SPATIAL_ORBIT] = settings.spatialOrbitEnabled
            prefs[Keys.SPATIAL_ORBIT_RATE] = settings.spatialOrbitRateHz.coerceIn(0.05f, 0.6f)
            prefs[Keys.STEREO_WIDTH] = settings.stereoWidth.coerceIn(0.5f, 1.8f)
            if (settings.matchedHeadphoneName.isNullOrBlank()) {
                prefs.remove(Keys.HEADPHONE_CURVE_NAME)
            } else {
                prefs[Keys.HEADPHONE_CURVE_NAME] = settings.matchedHeadphoneName
            }
        }
    }

    private fun parseDeviceEqMap(raw: String?): Map<String, EqualizerPreset> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split("|")
            .mapNotNull { entry ->
                val parts = entry.split(":")
                if (parts.size != 2) return@mapNotNull null
                val preset = runCatching { EqualizerPreset.valueOf(parts[1]) }.getOrNull() ?: return@mapNotNull null
                parts[0] to preset
            }
            .toMap()
    }

    suspend fun getOrCreateDeviceId(): String = ensureProfileInitialized().id

    suspend fun savePlaybackSnapshotJson(rawJson: String) {
        dataStore.edit { prefs ->
            prefs[Keys.PLAYBACK_SNAPSHOT_JSON] = rawJson
        }
    }

    suspend fun getPlaybackSnapshotJson(): String? = dataStore.data.first()[Keys.PLAYBACK_SNAPSHOT_JSON]

    suspend fun recordDeletedPlaylistId(playlistId: String, deletedAt: Long = System.currentTimeMillis()) {
        dataStore.edit { prefs ->
            val map = parseTombstones(prefs[Keys.DELETED_PLAYLIST_TOMBSTONES]).toMutableMap()
            map[playlistId] = maxOf(map[playlistId] ?: 0L, deletedAt)
            prefs[Keys.DELETED_PLAYLIST_TOMBSTONES] = encodeTombstones(map, maxEntries = 300)
        }
    }

    suspend fun getDeletedPlaylistTombstones(): Map<String, Long> =
        parseTombstones(dataStore.data.first()[Keys.DELETED_PLAYLIST_TOMBSTONES])

    suspend fun mergeDeletedPlaylistTombstones(cloudTombstones: Map<String, Long>) {
        if (cloudTombstones.isEmpty()) return
        dataStore.edit { prefs ->
            val map = parseTombstones(prefs[Keys.DELETED_PLAYLIST_TOMBSTONES]).toMutableMap()
            cloudTombstones.forEach { (id, ts) ->
                map[id] = maxOf(map[id] ?: 0L, ts)
            }
            prefs[Keys.DELETED_PLAYLIST_TOMBSTONES] = encodeTombstones(map, maxEntries = 300)
        }
    }

    suspend fun recordUnlikedTrackId(trackId: String, unlikedAt: Long = System.currentTimeMillis()) {
        dataStore.edit { prefs ->
            val map = parseTombstones(prefs[Keys.UNLIKED_TRACK_TOMBSTONES]).toMutableMap()
            map[trackId] = maxOf(map[trackId] ?: 0L, unlikedAt)
            prefs[Keys.UNLIKED_TRACK_TOMBSTONES] = encodeTombstones(map, maxEntries = 500)
        }
    }

    suspend fun clearUnlikedTrackId(trackId: String) {
        dataStore.edit { prefs ->
            val map = parseTombstones(prefs[Keys.UNLIKED_TRACK_TOMBSTONES]).toMutableMap()
            if (map.remove(trackId) != null) {
                prefs[Keys.UNLIKED_TRACK_TOMBSTONES] = encodeTombstones(map, maxEntries = 500)
            }
        }
    }

    suspend fun getUnlikedTrackTombstones(): Map<String, Long> =
        parseTombstones(dataStore.data.first()[Keys.UNLIKED_TRACK_TOMBSTONES])

    suspend fun mergeUnlikedTrackTombstones(cloudTombstones: Map<String, Long>) {
        if (cloudTombstones.isEmpty()) return
        dataStore.edit { prefs ->
            val map = parseTombstones(prefs[Keys.UNLIKED_TRACK_TOMBSTONES]).toMutableMap()
            cloudTombstones.forEach { (id, ts) ->
                map[id] = maxOf(map[id] ?: 0L, ts)
            }
            prefs[Keys.UNLIKED_TRACK_TOMBSTONES] = encodeTombstones(map, maxEntries = 500)
        }
    }

    suspend fun recordUndislikedTrackId(trackId: String, undislikedAt: Long = System.currentTimeMillis()) {
        dataStore.edit { prefs ->
            val map = parseTombstones(prefs[Keys.UNDISLIKED_TRACK_TOMBSTONES]).toMutableMap()
            map[trackId] = maxOf(map[trackId] ?: 0L, undislikedAt)
            prefs[Keys.UNDISLIKED_TRACK_TOMBSTONES] = encodeTombstones(map, maxEntries = 500)
        }
    }

    suspend fun clearUndislikedTrackId(trackId: String) {
        dataStore.edit { prefs ->
            val map = parseTombstones(prefs[Keys.UNDISLIKED_TRACK_TOMBSTONES]).toMutableMap()
            if (map.remove(trackId) != null) {
                prefs[Keys.UNDISLIKED_TRACK_TOMBSTONES] = encodeTombstones(map, maxEntries = 500)
            }
        }
    }

    suspend fun getUndislikedTrackTombstones(): Map<String, Long> =
        parseTombstones(dataStore.data.first()[Keys.UNDISLIKED_TRACK_TOMBSTONES])

    suspend fun mergeUndislikedTrackTombstones(cloudTombstones: Map<String, Long>) {
        if (cloudTombstones.isEmpty()) return
        dataStore.edit { prefs ->
            val map = parseTombstones(prefs[Keys.UNDISLIKED_TRACK_TOMBSTONES]).toMutableMap()
            cloudTombstones.forEach { (id, ts) ->
                map[id] = maxOf(map[id] ?: 0L, ts)
            }
            prefs[Keys.UNDISLIKED_TRACK_TOMBSTONES] = encodeTombstones(map, maxEntries = 500)
        }
    }

    val customSpotifyClientId: Flow<String?> = dataStore.data.map { prefs ->
        prefs[Keys.CUSTOM_SPOTIFY_CLIENT_ID]?.trim()?.takeIf { it.isNotBlank() }
    }

    suspend fun getCustomSpotifyClientId(): String? =
        dataStore.data.first()[Keys.CUSTOM_SPOTIFY_CLIENT_ID]?.trim()?.takeIf { it.isNotBlank() }

    suspend fun updateCustomSpotifyClientId(clientId: String?) {
        val cleaned = clientId?.trim()?.takeIf { it.isNotBlank() }
        dataStore.edit { prefs ->
            if (cleaned == null) {
                prefs.remove(Keys.CUSTOM_SPOTIFY_CLIENT_ID)
            } else {
                prefs[Keys.CUSTOM_SPOTIFY_CLIENT_ID] = cleaned
            }
        }
    }

    suspend fun recordRemovedPlaylistTrack(
        playlistId: String,
        trackId: String,
        removedAt: Long = System.currentTimeMillis(),
    ) {
        val composite = "${playlistId}::${trackId}"
        dataStore.edit { prefs ->
            val map = parseTombstones(prefs[Keys.REMOVED_PLAYLIST_TRACK_TOMBSTONES]).toMutableMap()
            map[composite] = maxOf(map[composite] ?: 0L, removedAt)
            prefs[Keys.REMOVED_PLAYLIST_TRACK_TOMBSTONES] = encodeTombstones(map, maxEntries = 2000)
        }
    }

    suspend fun clearRemovedPlaylistTrack(playlistId: String, trackId: String) {
        val composite = "${playlistId}::${trackId}"
        dataStore.edit { prefs ->
            val map = parseTombstones(prefs[Keys.REMOVED_PLAYLIST_TRACK_TOMBSTONES]).toMutableMap()
            if (map.remove(composite) != null) {
                prefs[Keys.REMOVED_PLAYLIST_TRACK_TOMBSTONES] = encodeTombstones(map, maxEntries = 2000)
            }
        }
    }

    /**
     * One edit for a playlist update from its source: songs that left the playlist are recorded as
     * removed (so sync doesn't bring them back) and songs that are in it again are un-removed.
     */
    suspend fun applyPlaylistTrackChanges(
        playlistId: String,
        removedTrackIds: Collection<String>,
        restoredTrackIds: Collection<String>,
        at: Long = System.currentTimeMillis(),
    ) {
        if (removedTrackIds.isEmpty() && restoredTrackIds.isEmpty()) return
        dataStore.edit { prefs ->
            val map = parseTombstones(prefs[Keys.REMOVED_PLAYLIST_TRACK_TOMBSTONES]).toMutableMap()
            restoredTrackIds.forEach { map.remove("${playlistId}::$it") }
            removedTrackIds.forEach { id ->
                val key = "${playlistId}::$id"
                map[key] = maxOf(map[key] ?: 0L, at)
            }
            prefs[Keys.REMOVED_PLAYLIST_TRACK_TOMBSTONES] = encodeTombstones(map, maxEntries = 2000)
        }
    }

    suspend fun getRemovedPlaylistTrackTombstones(): Map<String, Long> =
        parseTombstones(dataStore.data.first()[Keys.REMOVED_PLAYLIST_TRACK_TOMBSTONES])

    suspend fun mergeRemovedPlaylistTrackTombstones(cloudTombstones: Map<String, Long>) {
        if (cloudTombstones.isEmpty()) return
        dataStore.edit { prefs ->
            val map = parseTombstones(prefs[Keys.REMOVED_PLAYLIST_TRACK_TOMBSTONES]).toMutableMap()
            cloudTombstones.forEach { (id, ts) ->
                map[id] = maxOf(map[id] ?: 0L, ts)
            }
            prefs[Keys.REMOVED_PLAYLIST_TRACK_TOMBSTONES] = encodeTombstones(map, maxEntries = 2000)
        }
    }

    private fun parseTombstones(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split("|")
            .mapNotNull { entry ->
                val idx = entry.lastIndexOf(':')
                if (idx <= 0) return@mapNotNull null
                val id = entry.substring(0, idx)
                val ts = entry.substring(idx + 1).toLongOrNull() ?: return@mapNotNull null
                id to ts
            }
            .toMap()
    }

    private fun parseSavedAccounts(raw: String?): List<SavedAccountRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<SavedAccountRecord>>(raw) }.getOrDefault(emptyList())
    }

    private fun encodeSavedAccounts(records: List<SavedAccountRecord>): String =
        runCatching {
            json.encodeToString(records.sortedByDescending { it.lastUsedAtMs }.take(10))
        }.getOrDefault("[]")

    private fun encodeTombstones(map: Map<String, Long>, maxEntries: Int): String =
        map.entries
            .sortedByDescending { it.value }
            .take(maxEntries)
            .joinToString("|") { "${it.key}:${it.value}" }
}
