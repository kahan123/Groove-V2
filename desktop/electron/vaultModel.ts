/*
 * Vault defaults, upgrades and pure helpers (no Node or Electron imports, so they're easy to test).
 */
import type { AmbientSoundscape, EqPresetId, LyricsData, UserSettings, VaultState } from './types';

export function migrateEqPreset(raw: any): EqPresetId {
  switch (String(raw || 'STUDIO').toUpperCase()) {
    case 'FLAT':
      return 'FLAT';
    case 'BASS_BOOST':
      return 'BASS_BOOST';
    case 'VOCAL':
    case 'VOCAL_CLARITY':
      return 'VOCAL_CLARITY';
    case 'ELECTRONIC':
      return 'ELECTRONIC';
    case 'ROCK':
      return 'ROCK';
    case 'LATE_NIGHT':
      return 'LATE_NIGHT';
    case 'STUDIO':
      return 'STUDIO';
    case 'CUSTOM':
    case 'SLOWED_REVERB':
    case 'NIGHTCORE':
      return 'CUSTOM';
    default:
      return 'STUDIO';
  }
}

export function migrateSoundscape(raw: any): AmbientSoundscape {
  switch (String(raw || 'OFF').toUpperCase()) {
    case 'VINYL':
    case 'VINYL_CRACKLE':
      return 'VINYL_CRACKLE';
    case 'RAIN':
    case 'MIDNIGHT_RAIN':
      return 'MIDNIGHT_RAIN';
    case 'TAPE_HISS':
      return 'TAPE_HISS';
    case 'BROWN_NOISE':
      return 'BROWN_NOISE';
    default:
      return 'OFF';
  }
}

export function getDefaultSettings(defaultMusicDir = ''): UserSettings {
  return {
    sponsorBlockEnabled: true,
    autoRadioEnabled: true,
    smartQueueEnabled: true,
    skipSilenceEnabled: false,
    gaplessEnabled: true,
    liveVisualizerEnabled: true,
    perTrackMemoryEnabled: true,
    preferAlbumAudio: true,
    aiEnabled: true,
    aiDjEnabled: false,
    incognitoModeEnabled: false,
    vinylModePreferred: false,
    autoCacheLikedWifi: false,
    autoCacheRepeatWifi: false,
    qualityPreference: 'HIGHEST_OPUS',
    crossfadeSeconds: 2,
    sleepFadeSeconds: 30,
    themePack: 'MONOCHROME_INK',
    deviceEqProfiles: {},
    scannedFolders: defaultMusicDir ? [defaultMusicDir] : [],
    minimizeToTray: false,
    dismissedAuthPrompt: false,
    audioFx: {
      eqEnabled: true,
      fiveBandMode: false,
      eqPreset: 'FLAT',
      tenBandEq: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
      bassBoostPercent: 0,
      playbackSpeed: 1.0,
      playbackPitch: 1.0,
      reverbPreset: 'NONE',
      loudnessNormalize: false,
      vocalReduceEnabled: false,
      spatialOrbitEnabled: false,
      spatialOrbitRateHz: 0.16,
      stereoWidth: 1.0,
      ambientSoundscape: 'OFF',
      ambientVolume: 0.28,
      matchedHeadphoneName: null,
    },
  };
}

export function createEmptyVault(devicePrefix = 'win', defaultMusicDir = ''): VaultState {
  return {
    account: {
      token: null,
      user: null,
      lastSyncedAt: 0,
      deviceId: `${devicePrefix}-${globalThis.crypto.randomUUID()}`,
    },
    savedAccounts: [],
    lastLibraryOwnerId: null,
    playlists: [],
    deletedPlaylistIds: [],
    likedTracks: [],
    unlikedTrackIds: [],
    dislikedTracks: [],
    undislikedTrackIds: [],
    downloadedTracks: [],
    downloadedFiles: {},
    localTracks: [],
    recentSearches: [],
    listeningHistory: [],
    trackMemories: {},
    playbackSnapshot: null,
    lyricsCache: {},
    settings: getDefaultSettings(defaultMusicDir),
    pendingOutbox: [],
    activeMessages: [],
    dismissedMessageIds: [],
    accounts: {
      spotify: null,
      customSpotifyClientId: null,
      youtube: null,
    },
    vaultUpdatedAt: Date.now(),
  };
}

/** Fills in anything a saved vault is missing and applies upgrades (same rules on every platform). */
export function normalizeVault(parsed: Partial<VaultState>, fallback: VaultState): VaultState {
  const rawFx: any = parsed.settings?.audioFx || {};
  const shouldMigrateToDarkDefault =
    !parsed.migratedDarkDefaultV1 &&
    !parsed.themeUserChosen &&
    (!parsed.settings?.themePack || parsed.settings.themePack === 'DYNAMIC_ALBUM');
  const mergedSettings: UserSettings = {
    ...fallback.settings,
    ...(parsed.settings || {}),
    themePack: shouldMigrateToDarkDefault ? 'MONOCHROME_INK' : parsed.settings?.themePack || 'MONOCHROME_INK',
    deviceEqProfiles: {
      ...fallback.settings.deviceEqProfiles,
      ...(parsed.settings?.deviceEqProfiles || {}),
    },
    audioFx: {
      ...fallback.settings.audioFx,
      ...rawFx,
      eqPreset: migrateEqPreset(rawFx.eqPreset),
      // Groove used to add a little bass to everything. If that was never touched, songs now play as made.
      ...(!parsed.migratedFlatSoundV1 && rawFx.bassBoostPercent === 22 ? { bassBoostPercent: 0 } : {}),
      ambientSoundscape: migrateSoundscape(rawFx.ambientSoundscape),
    },
  };
  return {
    ...fallback,
    ...parsed,
    migratedDarkDefaultV1: true,
    migratedFlatSoundV1: true,
    themeUserChosen: Boolean(parsed.themeUserChosen),
    savedAccounts: Array.isArray(parsed.savedAccounts) ? parsed.savedAccounts : [],
    dislikedTracks: Array.isArray(parsed.dislikedTracks) ? parsed.dislikedTracks : [],
    undislikedTrackIds: Array.isArray(parsed.undislikedTrackIds) ? parsed.undislikedTrackIds : [],
    activeMessages: Array.isArray(parsed.activeMessages) ? parsed.activeMessages : [],
    dismissedMessageIds: Array.isArray(parsed.dismissedMessageIds) ? parsed.dismissedMessageIds : [],
    account: {
      ...fallback.account,
      ...(parsed.account || {}),
      deviceId: parsed.account?.deviceId || fallback.account.deviceId,
    },
    lyricsCache: (parsed.lyricsCache as Record<string, LyricsData>) || {},
    playbackSnapshot: parsed.playbackSnapshot || null,
    settings: mergedSettings,
  };
}

/** True when a saved vault still needs the one-time switch to the dark default. */
export function needsDarkDefaultMigration(parsed: Partial<VaultState>): boolean {
  return (
    !parsed.migratedDarkDefaultV1 &&
    !parsed.themeUserChosen &&
    (!parsed.settings?.themePack || parsed.settings.themePack === 'DYNAMIC_ALBUM')
  );
}

/** Removes repeated songs (same id, or same title and artist) from a playlist. Returns how many went. */
export function dedupePlaylist(draft: VaultState, playlistId: string): number {
  let removedCount = 0;
  const idx = draft.playlists.findIndex((p) => p.id === playlistId);
  if (idx === -1) return 0;
  const pl = draft.playlists[idx];
  const seenIds = new Set<string>();
  const seenSigs = new Set<string>();
  const kept: typeof pl.tracks = [];
  const removedIds: { id: string; deletedAt: number }[] = [...(pl.removedTrackIds || [])];
  const now = Date.now();
  for (const tr of pl.tracks) {
    const sig = `${tr.title.trim().toLowerCase()}::${tr.artist.trim().toLowerCase()}`;
    if (!seenIds.has(tr.id) && !seenSigs.has(sig)) {
      seenIds.add(tr.id);
      seenSigs.add(sig);
      kept.push(tr);
    } else {
      removedCount++;
      if (!seenIds.has(tr.id)) removedIds.push({ id: tr.id, deletedAt: now });
    }
  }
  if (removedCount > 0) {
    const artList = Array.from(new Set(kept.map((t) => t.artworkUrl).filter((x): x is string => Boolean(x)))).slice(0, 4);
    draft.playlists[idx] = {
      ...pl,
      tracks: kept,
      collageArtworkUrls: artList,
      removedTrackIds: removedIds.slice(-500),
      updatedAt: now,
    };
  }
  return removedCount;
}
