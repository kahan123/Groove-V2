package com.groove.music.data.repository

import com.groove.music.data.local.prefs.UserPreferencesDataStore
import com.groove.music.domain.model.AppIconStyle
import com.groove.music.domain.model.AudioFxSettings
import com.groove.music.domain.model.AudioQualityPreference
import com.groove.music.domain.model.EqualizerPreset
import com.groove.music.domain.model.StudioThemePack
import com.groove.music.domain.model.UserProfile
import com.groove.music.domain.model.UserSettings
import com.groove.music.domain.repository.ProfileRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProfileRepositoryImpl @Inject constructor(
    private val dataStore: UserPreferencesDataStore,
) : ProfileRepository {

    override val userProfile: Flow<UserProfile> = dataStore.userProfile
    override val userSettings: Flow<UserSettings> = dataStore.userSettings

    override suspend fun ensureProfileInitialized(): UserProfile =
        dataStore.ensureProfileInitialized()

    override suspend fun updateProfile(username: String, avatarIndex: Int, avatarColorArgb: Long) =
        dataStore.updateProfile(username, avatarIndex, avatarColorArgb)

    override suspend fun updateCrossfadeSeconds(seconds: Int) =
        dataStore.updateCrossfadeSeconds(seconds)

    override suspend fun updateQualityPreference(preference: AudioQualityPreference) =
        dataStore.updateQualityPreference(preference)

    override suspend fun updateAutoRadioEnabled(enabled: Boolean) =
        dataStore.updateAutoRadioEnabled(enabled)

    override suspend fun updateSmartQueueEnabled(enabled: Boolean) =
        dataStore.updateSmartQueueEnabled(enabled)

    override suspend fun updateSponsorBlockEnabled(enabled: Boolean) =
        dataStore.updateSponsorBlockEnabled(enabled)

    override suspend fun updatePreferAlbumAudio(enabled: Boolean) =
        dataStore.updatePreferAlbumAudio(enabled)

    override suspend fun updateAiEnabled(enabled: Boolean) = dataStore.updateAiEnabled(enabled)

    override suspend fun updateAiDjEnabled(enabled: Boolean) = dataStore.updateAiDjEnabled(enabled)

    override suspend fun updateSkipSilenceEnabled(enabled: Boolean) =
        dataStore.updateSkipSilenceEnabled(enabled)

    override suspend fun updateAutoCacheLikedWifi(enabled: Boolean) =
        dataStore.updateAutoCacheLikedWifi(enabled)

    override suspend fun updateAutoCacheRepeatWifi(enabled: Boolean) =
        dataStore.updateAutoCacheRepeatWifi(enabled)

    override suspend fun updateLiveVisualizerEnabled(enabled: Boolean) =
        dataStore.updateLiveVisualizerEnabled(enabled)

    override suspend fun updateGaplessEnabled(enabled: Boolean) =
        dataStore.updateGaplessEnabled(enabled)

    override suspend fun updateVinylModePreferred(enabled: Boolean) =
        dataStore.updateVinylModePreferred(enabled)

    override suspend fun updateIncognitoMode(enabled: Boolean) =
        dataStore.updateIncognitoMode(enabled)

    override suspend fun updatePerTrackMemoryEnabled(enabled: Boolean) =
        dataStore.updatePerTrackMemoryEnabled(enabled)

    override suspend fun updateSleepFadeSeconds(seconds: Int) =
        dataStore.updateSleepFadeSeconds(seconds)



    override suspend fun updateThemePack(pack: StudioThemePack) =
        dataStore.updateThemePack(pack)

    override suspend fun updateAppIconStyle(style: AppIconStyle) =
        dataStore.updateAppIconStyle(style)


    override suspend fun saveDeviceEqProfile(deviceKey: String, preset: EqualizerPreset?) =
        dataStore.saveDeviceEqProfile(deviceKey, preset)

    override suspend fun updateAudioFx(settings: AudioFxSettings) =
        dataStore.updateAudioFx(settings)



}
