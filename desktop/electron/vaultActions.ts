/*
 * Library actions (likes, playlists, settings, history…) for the Windows app, kept free of
 * Node and Electron imports so the logic stays in one testable place.
 */
import type {
  PendingActivityEvent,
  PlayHistoryRecord,
  PlaybackSnapshot,
  LibraryFolder,
  Playlist,
  SavedAlbum,
  Track,
  TrackMemory,
  UserSettings,
  VaultState,
} from './types';
import { dedupePlaylist } from './vaultModel';

export interface VaultStoreLike {
  getState(): VaultState;
  update(mutator: (draft: VaultState) => void): VaultState;
}

export interface VaultCloudLike {
  syncBidirectional(): Promise<VaultState>;
  scheduleSync(delayMs?: number): void;
  recordPlayEvent(record: PlayHistoryRecord, completed: boolean, sourceContext?: string, track?: Track): Promise<void>;
  flushActivityOutbox(): Promise<void>;
}

export interface VaultActionDeps {
  store: VaultStoreLike;
  cloud: VaultCloudLike;
  /** Stamped on activity events and play-session ids ('windows'). */
  platform: string;
  onSettingsPatched?: (patch: Partial<UserSettings>) => void;
}

/** Settings that belong to this device only; changing one doesn't make its settings the newest. */
const DEVICE_ONLY = new Set(['serverUrl', 'scannedFolders', 'dismissedAuthPrompt', 'minimizeToTray', 'volume', 'smartOfflineMb', 'discordPresence', 'videoWifiOnly', 'incognitoModeEnabled']);
/** A play is reported once it has really started, and once more when it's over. */
const PLAY_STARTED_MS = 30_000;
const PLAY_OVER_AFTER_MS = 40_000;

export function createVaultActions({ store, cloud, platform, onSettingsPatched }: VaultActionDeps) {
  const plays = new Map<string, { record: PlayHistoryRecord; completed: boolean; context?: string; track: Track; sentMs: number; timer: ReturnType<typeof setTimeout> | null }>();
  const reportPlay = (id: string) => {
    const p = plays.get(id);
    if (!p) return Promise.resolve();
    if (p.record.durationPlayedMs === p.sentMs && !p.completed) return Promise.resolve();
    p.sentMs = p.record.durationPlayedMs;
    return cloud.recordPlayEvent({ ...p.record }, p.completed, p.context, p.track).catch(() => {});
  };
  const endPlay = (id: string) => {
    const p = plays.get(id);
    if (p?.timer) clearTimeout(p.timer);
    const done = reportPlay(id);
    plays.delete(id);
    return done;
  };
  const forget = (list: { id: string; deletedAt: number }[] | undefined, id: string, now: number) => [{ id, deletedAt: now }, ...(list || []).filter((x) => x.id !== id)].slice(0, 500);

  const idPrefix = platform === 'windows' ? 'win' : platform;

  function queueActivity(
    type: string,
    targetId?: string | null,
    targetTitle?: string | null,
    targetSubtitle?: string | null,
    numericValue = 0,
    metadata: Record<string, string> = {}
  ) {
    const evt: PendingActivityEvent = {
      eventId: `${idPrefix}_${globalThis.crypto.randomUUID()}`,
      type,
      targetId: targetId || null,
      targetTitle: targetTitle || null,
      targetSubtitle: targetSubtitle || null,
      numericValue,
      metadata: { ...metadata, platform },
      timestamp: Date.now(),
    };
    store.update((draft) => {
      draft.pendingOutbox = [...draft.pendingOutbox, evt].slice(-200);
    });
  }

  const refreshCollage = (pl: Playlist, keepCover: boolean) => {
    const arts = pl.tracks.map((t) => t.artworkUrl).filter((x): x is string => Boolean(x));
    pl.artworkUrl = keepCover ? pl.artworkUrl || arts[0] || null : arts[0] || null;
    pl.collageArtworkUrls = Array.from(new Set(arts)).slice(0, 4);
  };

  return {
    queueActivity,

    getState: () => store.getState(),

    toggleLike(track: Track): VaultState {
      const now = Date.now();
      let likedNow = false;
      const next = store.update((draft) => {
        const idx = draft.likedTracks.findIndex((t) => t.id === track.id);
        if (idx >= 0) {
          draft.likedTracks.splice(idx, 1);
          draft.unlikedTrackIds = [...draft.unlikedTrackIds.filter((u) => u.id !== track.id), { id: track.id, deletedAt: now }];
          likedNow = false;
        } else {
          draft.likedTracks.unshift({ ...track, isLiked: true, isDisliked: false, addedAt: now });
          draft.unlikedTrackIds = draft.unlikedTrackIds.filter((u) => u.id !== track.id);
          if ((draft.dislikedTracks || []).some((d) => d.id === track.id)) {
            draft.dislikedTracks = draft.dislikedTracks.filter((d) => d.id !== track.id);
            draft.undislikedTrackIds = [
              ...(draft.undislikedTrackIds || []).filter((u) => u.id !== track.id),
              { id: track.id, deletedAt: now },
            ];
          }
          likedNow = true;
        }
      });
      queueActivity(likedNow ? 'TRACK_LIKE' : 'TRACK_UNLIKE', track.id, track.title, track.artist);
      cloud.scheduleSync();
      return next;
    },

    toggleDislike(track: Track): VaultState {
      const now = Date.now();
      let dislikedNow = false;
      const next = store.update((draft) => {
        draft.dislikedTracks = draft.dislikedTracks || [];
        draft.undislikedTrackIds = draft.undislikedTrackIds || [];
        const idx = draft.dislikedTracks.findIndex((t) => t.id === track.id);
        if (idx >= 0) {
          draft.dislikedTracks.splice(idx, 1);
          draft.undislikedTrackIds = [...draft.undislikedTrackIds.filter((u) => u.id !== track.id), { id: track.id, deletedAt: now }];
          dislikedNow = false;
        } else {
          draft.dislikedTracks.unshift({ ...track, isDisliked: true, isLiked: false, dislikedAt: now, addedAt: track.addedAt || now });
          draft.undislikedTrackIds = draft.undislikedTrackIds.filter((u) => u.id !== track.id);
          if (draft.likedTracks.some((l) => l.id === track.id)) {
            draft.likedTracks = draft.likedTracks.filter((l) => l.id !== track.id);
            draft.unlikedTrackIds = [...draft.unlikedTrackIds.filter((u) => u.id !== track.id), { id: track.id, deletedAt: now }];
          }
          dislikedNow = true;
        }
      });
      queueActivity(dislikedNow ? 'TRACK_DISLIKE' : 'TRACK_UNDISLIKE', track.id, track.title, track.artist);
      cloud.scheduleSync();
      return next;
    },

    createPlaylist(name: string, description?: string): VaultState {
      const clean = name.trim();
      if (!clean) return store.getState();
      const now = Date.now();
      const pl: Playlist = {
        id: `pl_${now}`,
        name: clean,
        description: description?.trim() || null,
        artworkUrl: null,
        collageArtworkUrls: [],
        isLocal: true,
        isEditable: true,
        tracks: [],
        createdAt: now,
        updatedAt: now,
      };
      const next = store.update((draft) => {
        draft.playlists.unshift(pl);
      });
      queueActivity('PLAYLIST_CREATE', pl.id, pl.name);
      cloud.scheduleSync();
      return next;
    },

    /** Sets a playlist's own cover (a Porcelain recipe or an image URL); null goes back to the collage. */
    setPlaylistCover(playlistId: string, artworkUrl: string | null): VaultState {
      const now = Date.now();
      const next = store.update((draft) => {
        const pl = draft.playlists.find((p) => p.id === playlistId);
        if (!pl) return;
        pl.artworkUrl = artworkUrl;
        pl.updatedAt = now;
      });
      cloud.scheduleSync();
      return next;
    },

    renamePlaylist(playlistId: string, name: string, description?: string | null): VaultState {
      const clean = name.trim();
      if (!clean) return store.getState();
      const now = Date.now();
      const next = store.update((draft) => {
        const pl = draft.playlists.find((p) => p.id === playlistId);
        if (!pl) return;
        pl.name = clean;
        if (description !== undefined) pl.description = description?.trim() || null;
        pl.updatedAt = now;
      });
      queueActivity('PLAYLIST_RENAME', playlistId, clean);
      cloud.scheduleSync();
      return next;
    },

    deletePlaylist(playlistId: string): VaultState {
      const now = Date.now();
      const next = store.update((draft) => {
        draft.playlists = draft.playlists.filter((p) => p.id !== playlistId);
        draft.deletedPlaylistIds = [...draft.deletedPlaylistIds.filter((d) => d.id !== playlistId), { id: playlistId, deletedAt: now }];
      });
      queueActivity('PLAYLIST_DELETE', playlistId);
      cloud.scheduleSync();
      return next;
    },

    addTrackToPlaylist(playlistId: string, track: Track): VaultState {
      const now = Date.now();
      const next = store.update((draft) => {
        const pl = draft.playlists.find((p) => p.id === playlistId);
        if (!pl) return;
        if (!pl.tracks.some((t) => t.id === track.id)) pl.tracks.push({ ...track, addedAt: now });
        if (pl.removedTrackIds?.length) pl.removedTrackIds = pl.removedTrackIds.filter((t) => t.id !== track.id);
        refreshCollage(pl, true);
        pl.updatedAt = now;
      });
      queueActivity('PLAYLIST_ADD_TRACK', playlistId, track.title, track.artist);
      cloud.scheduleSync();
      return next;
    },

    removeTrackFromPlaylist(playlistId: string, trackId: string): VaultState {
      const now = Date.now();
      const next = store.update((draft) => {
        const pl = draft.playlists.find((p) => p.id === playlistId);
        if (!pl) return;
        pl.tracks = pl.tracks.filter((t) => t.id !== trackId);
        pl.removedTrackIds = [...(pl.removedTrackIds || []).filter((t) => t.id !== trackId), { id: trackId, deletedAt: now }].slice(-500);
        refreshCollage(pl, false);
        pl.updatedAt = now;
      });
      cloud.scheduleSync();
      return next;
    },

    removeDuplicatesFromPlaylist(playlistId: string): { removedCount: number; vault: VaultState } {
      let removedCount = 0;
      const vault = store.update((draft) => {
        removedCount = dedupePlaylist(draft, playlistId);
      });
      if (removedCount > 0) cloud.scheduleSync();
      return { removedCount, vault };
    },

    reorderPlaylistTrack(playlistId: string, fromIdx: number, toIdx: number): VaultState {
      const next = store.update((draft) => {
        const pl = draft.playlists.find((p) => p.id === playlistId);
        if (!pl || fromIdx < 0 || toIdx < 0 || fromIdx >= pl.tracks.length || toIdx >= pl.tracks.length) return;
        const [item] = pl.tracks.splice(fromIdx, 1);
        pl.tracks.splice(toIdx, 0, item);
        pl.updatedAt = Date.now();
      });
      cloud.scheduleSync();
      return next;
    },

    saveQueueAsPlaylist(name: string, tracks: Track[]): VaultState {
      const now = Date.now();
      const arts = tracks.map((t) => t.artworkUrl).filter((x): x is string => Boolean(x));
      const pl: Playlist = {
        id: `pl_${now}`,
        name: name.trim() || 'Queue Session',
        description: `Saved queue (${tracks.length} tracks)`,
        artworkUrl: arts[0] || null,
        collageArtworkUrls: Array.from(new Set(arts)).slice(0, 4),
        isLocal: true,
        isEditable: true,
        tracks,
        createdAt: now,
        updatedAt: now,
      };
      const next = store.update((draft) => {
        draft.playlists.unshift(pl);
      });
      queueActivity('PLAYLIST_CREATE', pl.id, pl.name, `${tracks.length} tracks`);
      cloud.scheduleSync();
      return next;
    },

    updateSettings(patch: Partial<UserSettings>): VaultState {
      const next = store.update((draft) => {
        if (patch.themePack) {
          draft.themeUserChosen = true;
          draft.migratedDarkDefaultV1 = true;
        }
        if (Object.keys(patch).some((k) => !DEVICE_ONLY.has(k))) draft.settingsUpdatedAt = Date.now();
        draft.settings = {
          ...draft.settings,
          ...patch,
          deviceEqProfiles: { ...draft.settings.deviceEqProfiles, ...(patch.deviceEqProfiles || {}) },
          audioFx: { ...draft.settings.audioFx, ...(patch.audioFx || {}) },
        };
      });
      cloud.scheduleSync(1500);
      onSettingsPatched?.(patch);
      return next;
    },

    recordSearch(query: string): VaultState {
      const clean = query.trim();
      if (!clean) return store.getState();
      const now = Date.now();
      const next = store.update((draft) => {
        if (draft.settings.incognitoModeEnabled) return;
        draft.recentSearches = [
          { query: clean, searchedAt: now },
          ...draft.recentSearches.filter((s) => s.query.toLowerCase() !== clean.toLowerCase()),
        ].slice(0, 60);
      });
      if (!store.getState().settings.incognitoModeEnabled) {
        queueActivity('SEARCH', null, clean);
        cloud.scheduleSync();
      }
      return next;
    },

    removeRecentSearch(query: string): VaultState {
      const now = Date.now();
      const next = store.update((draft) => {
        const gone = draft.recentSearches.filter((s) => s.query.toLowerCase() === query.trim().toLowerCase());
        for (const s of gone) draft.removedSearches = forget(draft.removedSearches, s.query, now);
        draft.recentSearches = draft.recentSearches.filter((s) => !gone.includes(s));
      });
      queueActivity('search_history_remove', null, query.trim());
      cloud.scheduleSync();
      return next;
    },

    clearRecentSearches(): VaultState {
      const next = store.update((draft) => {
        draft.recentSearches = [];
        draft.searchesClearedAt = Date.now();
      });
      queueActivity('search_history_clear');
      cloud.scheduleSync();
      return next;
    },

    async recordPlay(track: Track, durationPlayedMs: number, completed: boolean, context?: string, playSessionId?: string): Promise<VaultState> {
      if (store.getState().settings.incognitoModeEnabled) return store.getState();
      const psid = playSessionId || `${idPrefix}_ps_${globalThis.crypto.randomUUID()}`;
      const record: PlayHistoryRecord = {
        playSessionId: psid,
        trackId: track.id,
        title: track.title,
        artist: track.artist,
        album: track.album || null,
        artworkUrl: track.artworkUrl || null,
        durationMs: track.durationMs || 0,
        sourceType: track.sourceType,
        playedAt: Date.now(),
        durationPlayedMs: Math.max(0, Math.round(durationPlayedMs)),
      };
      const next = store.update((draft) => {
        const idx = draft.listeningHistory.findIndex((h) => h.playSessionId === psid);
        if (idx >= 0) {
          draft.listeningHistory[idx] = {
            ...draft.listeningHistory[idx],
            durationPlayedMs: Math.max(draft.listeningHistory[idx].durationPlayedMs, record.durationPlayedMs),
          };
        } else {
          draft.listeningHistory = [record, ...draft.listeningHistory].slice(0, 250);
        }
      });
      if (durationPlayedMs >= 5000) {
        const had = plays.get(psid);
        if (had?.timer) clearTimeout(had.timer);
        const kept = had ? { ...had.record, durationPlayedMs: Math.max(had.record.durationPlayedMs, record.durationPlayedMs) } : record;
        const p = { record: kept, completed: completed || !!had?.completed, context, track, sentMs: had?.sentMs || 0, timer: null as ReturnType<typeof setTimeout> | null };
        plays.set(psid, p);
        if (p.completed) void endPlay(psid);
        else {
          if (!p.sentMs && kept.durationPlayedMs >= PLAY_STARTED_MS) void reportPlay(psid);
          // No news for a while: the song was skipped or stopped, so this is how far it got.
          p.timer = setTimeout(() => void endPlay(psid), PLAY_OVER_AFTER_MS);
        }
      }
      return next;
    },

    /** Reports plays still under way (Groove is closing). */
    async flushPlays(): Promise<void> {
      await Promise.all([...plays.keys()].map(endPlay));
    },

    saveTrackMemory(mem: TrackMemory): VaultState {
      const next = store.update((draft) => {
        draft.trackMemories[mem.trackId] = { ...mem, updatedAt: Date.now() };
        draft.forgottenMemories = (draft.forgottenMemories || []).filter((x) => x.id !== mem.trackId);
      });
      cloud.scheduleSync();
      return next;
    },

    deleteTrackMemory(trackId: string): VaultState {
      const next = store.update((draft) => {
        delete draft.trackMemories[trackId];
        draft.forgottenMemories = forget(draft.forgottenMemories, trackId, Date.now());
      });
      cloud.scheduleSync();
      return next;
    },

    updateTrackMetadata(
      trackId: string,
      patch: { title: string; artist: string; album?: string | null; artworkUrl?: string | null }
    ): VaultState {
      const next = store.update((draft) => {
        const apply = (t: Track) =>
          t.id === trackId
            ? {
                ...t,
                title: patch.title.trim() || t.title,
                artist: patch.artist.trim() || t.artist,
                album: patch.album !== undefined ? patch.album : t.album,
                artworkUrl: patch.artworkUrl !== undefined ? patch.artworkUrl : t.artworkUrl,
                ...(t.sourceType === 'LOCAL' ? { edited: true } : {}),
              }
            : t;
        draft.localTracks = draft.localTracks.map(apply);
        draft.likedTracks = draft.likedTracks.map(apply);
        draft.downloadedTracks = draft.downloadedTracks.map(apply);
        draft.playlists = draft.playlists.map((pl) => ({ ...pl, tracks: pl.tracks.map(apply) }));
      });
      cloud.scheduleSync();
      return next;
    },

    // ---------------------------------------------------------------- albums and folders
    saveAlbum(album: Omit<SavedAlbum, 'addedAt'>, saved: boolean): VaultState {
      const now = Date.now();
      const next = store.update((draft) => {
        draft.savedAlbums = (draft.savedAlbums || []).filter((a) => a.id !== album.id);
        if (saved) {
          draft.savedAlbums.unshift({ ...album, addedAt: now });
          draft.unsavedAlbumIds = (draft.unsavedAlbumIds || []).filter((x) => x.id !== album.id);
        } else draft.unsavedAlbumIds = forget(draft.unsavedAlbumIds, album.id, now);
      });
      cloud.scheduleSync();
      return next;
    },

    /** Creates or changes a folder. */
    saveFolder(folder: Omit<LibraryFolder, 'updatedAt'>): VaultState {
      const next = store.update((draft) => {
        const f = { ...folder, name: folder.name.trim() || 'Folder', playlistIds: Array.from(new Set(folder.playlistIds)), updatedAt: Date.now() };
        // A playlist lives in one folder at a time.
        const others = (draft.folders || []).filter((x) => x.id !== f.id).map((x) => (x.playlistIds.some((id) => f.playlistIds.includes(id)) ? { ...x, playlistIds: x.playlistIds.filter((id) => !f.playlistIds.includes(id)), updatedAt: f.updatedAt } : x));
        draft.folders = [f, ...others].sort((a, b) => a.name.localeCompare(b.name));
      });
      cloud.scheduleSync();
      return next;
    },

    /** Takes a folder away; the playlists in it stay. */
    deleteFolder(id: string): VaultState {
      const next = store.update((draft) => {
        draft.folders = (draft.folders || []).filter((x) => x.id !== id);
        draft.deletedFolderIds = forget(draft.deletedFolderIds, id, Date.now());
      });
      cloud.scheduleSync();
      return next;
    },

    /** Adds many songs to a playlist in one go. */
    addTracksToPlaylist(playlistId: string, tracks: Track[]): VaultState {
      const now = Date.now();
      const next = store.update((draft) => {
        const pl = draft.playlists.find((p) => p.id === playlistId);
        if (!pl) return;
        const have = new Set(pl.tracks.map((t) => t.id));
        const fresh = tracks.filter((t) => !have.has(t.id) && have.add(t.id));
        pl.tracks.push(...fresh.map((t) => ({ ...t, addedAt: now })));
        const ids = new Set(fresh.map((t) => t.id));
        if (pl.removedTrackIds?.length) pl.removedTrackIds = pl.removedTrackIds.filter((t) => !ids.has(t.id));
        refreshCollage(pl, true);
        pl.updatedAt = now;
      });
      cloud.scheduleSync();
      return next;
    },

    /** Ties a playlist to the Blend, or the playlist edited together, that it follows. */
    linkPlaylist(playlistId: string, provider: 'blend' | 'shared', sourceId: string): VaultState {
      const next = store.update((draft) => {
        const pl = draft.playlists.find((p) => p.id === playlistId);
        if (!pl) return;
        pl.sourceProvider = provider;
        pl.sourceId = sourceId;
        pl.lastSyncedAt = pl.updatedAt = Date.now();
      });
      cloud.scheduleSync();
      return next;
    },

    /** Replaces a playlist's songs (a weekly Blend, or a playlist edited together). */
    setPlaylistTracks(playlistId: string, tracks: Track[]): VaultState {
      const now = Date.now();
      const next = store.update((draft) => {
        const pl = draft.playlists.find((p) => p.id === playlistId);
        if (!pl) return;
        const keep = new Set(tracks.map((t) => t.id));
        const had = new Map(pl.tracks.map((t) => [t.id, t]));
        const gone = pl.tracks.filter((t) => !keep.has(t.id));
        pl.removedTrackIds = [...(pl.removedTrackIds || []).filter((x) => !keep.has(x.id) && !gone.some((g) => g.id === x.id)), ...gone.map((g) => ({ id: g.id, deletedAt: now }))].slice(-500);
        pl.tracks = tracks.map((t) => had.get(t.id) || { ...t, addedAt: now });
        refreshCollage(pl, false);
        pl.updatedAt = now;
        pl.lastSyncedAt = now;
      });
      cloud.scheduleSync();
      return next;
    },

    /** A song that is gone from YouTube, swapped for the same recording everywhere in the library. */
    replaceTrack(oldId: string, track: Track): VaultState {
      const now = Date.now();
      const next = store.update((draft) => {
        for (const pl of draft.playlists) {
          const i = pl.tracks.findIndex((t) => t.id === oldId);
          if (i < 0) continue;
          if (pl.tracks.some((t) => t.id === track.id)) pl.tracks.splice(i, 1);
          else pl.tracks[i] = { ...track, addedAt: now };
          pl.removedTrackIds = [...(pl.removedTrackIds || []).filter((x) => x.id !== oldId && x.id !== track.id), { id: oldId, deletedAt: now }].slice(-500);
          refreshCollage(pl, true);
          pl.updatedAt = now;
        }
        const liked = draft.likedTracks.findIndex((t) => t.id === oldId);
        if (liked >= 0) {
          const was = draft.likedTracks[liked];
          draft.likedTracks.splice(liked, 1);
          if (!draft.likedTracks.some((t) => t.id === track.id)) draft.likedTracks.splice(liked, 0, { ...track, isLiked: true, addedAt: was.addedAt });
          draft.unlikedTrackIds = forget(draft.unlikedTrackIds, oldId, now);
          draft.unlikedTrackIds = draft.unlikedTrackIds.filter((x) => x.id !== track.id);
        }
      });
      cloud.scheduleSync();
      return next;
    },

    savePlaybackSnapshot(snap: PlaybackSnapshot | null): VaultState {
      return store.update((draft) => {
        draft.playbackSnapshot = snap;
      });
    },
  };
}

export type VaultActions = ReturnType<typeof createVaultActions>;
