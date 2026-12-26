import { contextBridge, ipcRenderer } from 'electron';
import type {
  AccountImportProgress,
  AccountImportResult,
  AppUpdateInfo,
  ArtistDetail,
  BrowseCategory,
  CategoryDetail,
  ConnectedAccountsStatus,
  HomeShelf,
  ImportableAccountPlaylist,
  PublicPlaylist,
  PublicPlaylistSummary,
  LibraryFolder,
  LyricsData,
  MusicServiceKind,
  PlaybackSnapshot,
  Playlist,
  SavedAlbum,
  SearchFilter,
  SearchResultBundle,
  SharedPlaylistData,
  SponsorSegment,
  Track,
  TrackMemory,
  TranslateResult,
  UserSettings,
  VaultState,
  WrappedStats,
} from './types';

/** Asks the app for something. Electron puts its own words in front of an error; people only need ours. */
const invoke = (channel: string, ...args: unknown[]): Promise<any> =>
  ipcRenderer.invoke(channel, ...args).catch((err: unknown) => {
    throw new Error(String((err as Error)?.message || err).replace(/^Error invoking remote method '[^']+': (?:[A-Za-z]*Error: )?/, ''));
  });

export interface GrooveDesktopBridge {
  window: {
    minimize: () => Promise<void>;
    maximizeToggle: () => Promise<boolean>;
    close: () => Promise<void>;
    isMaximized: () => Promise<boolean>;
    openExternal: (url: string) => Promise<void>;
    /** Brings Groove to the front, also from the tray. */
    show: () => Promise<void>;
    getPendingDeepLink: () => Promise<string | null>;
    onDeepLink: (cb: (raw: string) => void) => () => void;
    onMediaKey: (cb: (action: 'toggle' | 'next' | 'prev' | 'stop') => void) => () => void;
    onWindowState: (cb: (maximized: boolean) => void) => () => void;
    reportError: (kind: string, detail: string) => Promise<void>;
  };
  vault: {
    getState: () => Promise<VaultState>;
    toggleLike: (track: Track) => Promise<VaultState>;
    toggleDislike: (track: Track) => Promise<VaultState>;
    createPlaylist: (name: string, description?: string) => Promise<VaultState>;
    renamePlaylist: (playlistId: string, name: string, description?: string | null) => Promise<VaultState>;
    setPlaylistCover: (playlistId: string, artworkUrl: string | null) => Promise<VaultState>;
    deletePlaylist: (playlistId: string) => Promise<VaultState>;
    addTrackToPlaylist: (playlistId: string, track: Track) => Promise<VaultState>;
    removeTrackFromPlaylist: (playlistId: string, trackId: string) => Promise<VaultState>;
    removeDuplicatesFromPlaylist: (playlistId: string) => Promise<{ removedCount: number; vault: VaultState }>;
    reorderPlaylistTrack: (playlistId: string, fromIdx: number, toIdx: number) => Promise<VaultState>;
    saveQueueAsPlaylist: (name: string, tracks: Track[]) => Promise<VaultState>;
    updateSettings: (patch: Partial<UserSettings>) => Promise<VaultState>;
    recordSearch: (query: string) => Promise<VaultState>;
    removeRecentSearch: (query: string) => Promise<VaultState>;
    clearRecentSearches: () => Promise<VaultState>;
    recordPlay: (
      track: Track,
      durationPlayedMs: number,
      completed: boolean,
      context?: string,
      playSessionId?: string
    ) => Promise<VaultState>;
    saveTrackMemory: (memory: TrackMemory) => Promise<VaultState>;
    deleteTrackMemory: (trackId: string) => Promise<VaultState>;
    updateTrackMetadata: (
      trackId: string,
      patch: { title: string; artist: string; album?: string | null; artworkUrl?: string | null }
    ) => Promise<VaultState>;
    savePlaybackSnapshot: (snapshot: PlaybackSnapshot | null) => Promise<VaultState>;
    saveAlbum: (album: Omit<SavedAlbum, 'addedAt'>, saved: boolean) => Promise<VaultState>;
    saveFolder: (folder: Omit<LibraryFolder, 'updatedAt'>) => Promise<VaultState>;
    deleteFolder: (id: string) => Promise<VaultState>;
    addTracksToPlaylist: (playlistId: string, tracks: Track[]) => Promise<VaultState>;
    setPlaylistTracks: (playlistId: string, tracks: Track[]) => Promise<VaultState>;
    linkPlaylist: (playlistId: string, provider: 'blend' | 'shared', sourceId: string) => Promise<VaultState>;
    /** The library changed without the page asking (a sync, a sign-out). */
    onChanged: (cb: (vault: VaultState) => void) => () => void;
  };
  local: {
    pickAndAddFolder: () => Promise<VaultState>;
    scanAllFolders: () => Promise<VaultState>;
    removeFolder: (folder: string) => Promise<VaultState>;
    enrichMetadata: (
      title: string,
      artist: string
    ) => Promise<{ title?: string; artist?: string; album?: string; artworkUrl?: string }>;
  };
  music: {
    getHomeFeed: () => Promise<HomeShelf[]>;
    getMoodCategories: () => Promise<BrowseCategory[]>;
    getArtistDetail: (browseId: string) => Promise<ArtistDetail>;
    getCategoryDetail: (browseId: string, params?: string | null, fallbackTitle?: string) => Promise<CategoryDetail>;
    search: (query: string, filter: SearchFilter) => Promise<SearchResultBundle>;
    getSuggestions: (query: string) => Promise<string[]>;
    getBrowseCollection: (browseId: string) => Promise<{
      title: string;
      subtitle: string;
      artworkUrl: string | null;
      tracks: Track[];
    }>;
    getRadioNext: (videoId: string) => Promise<Track[]>;
    getSmartRadio: (videoId: string, seedArtist?: string) => Promise<Track[]>;
    getPlaybackUrl: (track: Track) => Promise<string>;
    musicVideo: (track: Track) => Promise<Track | null>;
    heatmapHook: (videoId: string, durationMs: number) => Promise<{ startMs: number; endMs: number; source: 'heatmap' | 'chorus' | 'default' } | null>;
    videoUrl: (videoId: string, maxHeight: number) => Promise<string>;
    /** Reads a song (and its video picture, with a height) into the cache so any part starts at once. */
    warm: (track: Track, videoHeight?: number) => Promise<boolean>;
    /** Finds a song's address ahead of time, so it starts at once when you press it. */
    soon?: (track: Track) => Promise<unknown>;
    /** The album-audio version of a music video, or null. */
    findAlbumAudio: (track: Track) => Promise<Track | null>;
    /** `quiet`: Groove chose the song itself; a phone then waits for Wi-Fi. */
    toggleOfflineDownload: (track: Track, quiet?: boolean) => Promise<VaultState>;
    readDownloadedBytes: (trackId: string) => Promise<Uint8Array | null>;
    saveExportedMp3: (track: Track, mp3Bytes: Uint8Array) => Promise<string>;
    getCacheStats: () => Promise<{ cacheBytes: number; downloadsBytes: number }>;
    clearCache: () => Promise<{ cacheBytes: number; downloadsBytes: number }>;
    importPlaylist: (rawInput: string, customName?: string) => Promise<{ playlist: Playlist; vault: VaultState; unmatched: string[]; total: number; note: string | null }>;
    onImportStep: (cb: (done: number, total: number) => void) => () => void;
    /** Lets someone pick a CSV or text file with a list of songs. */
    pickList: () => Promise<{ name: string; text: string } | null>;
    /** A song gone from YouTube: finds the same recording and puts it in its place. */
    repair: (track: Track) => Promise<{ track: Track; vault: VaultState } | null>;
    /** A song was taken off YouTube and the same recording now stands in its place. */
    onRepaired: (cb: (gone: { id: string; title: string }, track: Track) => void) => () => void;
    /** Saves the song's own file, as it came, to the music folder. */
    exportOriginal: (track: Track) => Promise<string>;
    getLyrics: (track: Track) => Promise<LyricsData>;
    translateLyrics: (lines: string[], targetLang?: string) => Promise<TranslateResult>;
    getSponsorSegments: (videoId: string) => Promise<SponsorSegment[]>;
    savePosterPng: (dataUrl: string, defaultFilename: string) => Promise<string | null>;
    /** Whether Groove should have the keyboard's media keys. */
    mediaActive: (on: boolean) => Promise<void>;
    fetchArtworkDataUrl: (url: string) => Promise<string | null>;
  };
  discord: {
    available: () => Promise<boolean>;
    show: (track: Track | null, playing: boolean, positionMs: number) => Promise<void>;
  };
  backup: {
    exportJson: () => Promise<string | null>;
    importJson: () => Promise<{ restoredPlaylists: number; restoredLiked: number; vault: VaultState } | null>;
  };
  cloud: {
    register: (email: string, password: string, username: string) => Promise<VaultState>;
    login: (email: string, password: string) => Promise<VaultState>;
    requestPasswordReset: (email: string) => Promise<{ sent: boolean; message: string }>;
    confirmPasswordReset: (email: string, code: string, newPassword: string) => Promise<{ reset: boolean; message: string }>;
    downloadAndRunUpdate: (url: string, sha256?: string) => Promise<string>;
    logout: () => Promise<VaultState>;
    deleteAccount: () => Promise<VaultState>;
    switchAccount: (userId: string) => Promise<VaultState>;
    removeSavedAccount: (userId: string) => Promise<VaultState>;
    dismissMessage: (messageId: string) => Promise<VaultState>;
    updateProfile: (patch: { username?: string; avatarIndex?: number; avatarColorArgb?: number }) => Promise<VaultState>;
    syncNow: () => Promise<VaultState>;
    /** Groove AI on the server (Gemma). */
    ai: <T = unknown>(task: string, input: Record<string, unknown>) => Promise<T>;
    /** Sends a chat message; `onEvent` gets the reply as it's written. Resolves when it's finished. */
    aiChatStream: (message: string, onEvent: (evt: Record<string, unknown>) => void) => Promise<void>;
    /** Friends, profiles, messages, notifications. */
    social: <T = unknown>(method: 'GET' | 'POST' | 'PUT', path: string, body?: unknown) => Promise<T>;
    publicPlaylists: (q: string, sort?: 'steals' | 'new') => Promise<PublicPlaylistSummary[]>;
    publicPlaylist: (publicId: string) => Promise<PublicPlaylist>;
    myPublicPlaylists: () => Promise<PublicPlaylistSummary[]>;
    publishPlaylist: (playlistId: string) => Promise<PublicPlaylistSummary>;
    unpublishPlaylist: (playlistId: string) => Promise<void>;
    stealPlaylist: (publicId: string) => Promise<{ vault: VaultState; playlistId: string; steals: number; counted: boolean }>;
    getLyricsOffset: (videoId: string) => Promise<{ offsetMs: number; votes: number } | null>;
    submitLyricsOffset: (videoId: string, offsetMs: number | null) => Promise<void>;
    checkVersion: () => Promise<AppUpdateInfo>;
    onUpdateRequired: (cb: (info: AppUpdateInfo) => void) => () => void;
    /** Bytes of the update downloaded so far (total 0 when unknown). */
    onUpdateProgress: (cb: (got: number, total: number) => void) => () => void;
    getWrappedStats: (year?: number) => Promise<WrappedStats>;
    sharePlaylist: (playlist: Playlist, ownerName: string) => Promise<{ shareCode: string; shareUrl: string }>;
    getSharedPlaylist: (code: string) => Promise<SharedPlaylistData>;
    contributeSharedPlaylist: (code: string, track: Track, contributorName: string) => Promise<SharedPlaylistData>;
    refreshSession: () => Promise<VaultState>;
    sendPresence: (track: Track | null, isPlaying: boolean, left?: { positionMs: number; queue: Track[] }) => Promise<VaultState>;
    adminOverview: () => Promise<import('./types').AdminOverviewResponse>;
    adminUserDetail: (userId: string) => Promise<import('./types').AdminUserDetailResponse>;
    adminCreateMessage: (
      payloadOrTitle:
        | string
        | {
            title: string;
            body: string;
            severity?: string;
            targetUserId?: string | null;
            targetEmail?: string | null;
            targetHandle?: string | null;
            dismissible?: boolean;
          },
      body?: string,
      type?: string
    ) => Promise<import('./types').AdminBroadcastMessage[]>;
    adminToggleMessage: (id: string, active: boolean) => Promise<import('./types').AdminBroadcastMessage[]>;
    adminDeleteMessage: (id: string) => Promise<import('./types').AdminBroadcastMessage[]>;
  };
  accounts: {
    getStatus: () => Promise<ConnectedAccountsStatus>;
    connectYouTubeBrowser: () => Promise<{ accounts: ConnectedAccountsStatus; vault: VaultState }>;
    connectGoogleOAuth: (signInToGroove?: boolean) => Promise<{ accounts: ConnectedAccountsStatus; vault: VaultState }>;
    disconnect: (service: MusicServiceKind) => Promise<ConnectedAccountsStatus>;
    listPlaylists: (service: MusicServiceKind) => Promise<ImportableAccountPlaylist[]>;
    importPlaylists: (
      service: MusicServiceKind,
      selection: ImportableAccountPlaylist[]
    ) => Promise<{ results: AccountImportResult[]; vault: VaultState }>;
    cancelImport: () => Promise<void>;
    refreshPlaylist: (playlistId: string) => Promise<{ result: AccountImportResult; vault: VaultState }>;
    onImportProgress: (cb: (progress: AccountImportProgress) => void) => () => void;
  };
}

const api: GrooveDesktopBridge = {
  window: {
    minimize: () => invoke('win:minimize'),
    maximizeToggle: () => invoke('win:maximizeToggle'),
    close: () => invoke('win:close'),
    isMaximized: () => invoke('win:isMaximized'),
    openExternal: (url) => invoke('win:openExternal', url),
    show: () => invoke('win:show'),
    getPendingDeepLink: () => invoke('app:getPendingDeepLink'),
    onDeepLink: (cb) => {
      const listener = (_: any, raw: string) => cb(raw);
      ipcRenderer.on('app:deepLink', listener);
      return () => ipcRenderer.removeListener('app:deepLink', listener);
    },
    onMediaKey: (cb) => {
      const listener = (_: any, action: 'toggle' | 'next' | 'prev' | 'stop') => cb(action);
      ipcRenderer.on('media-key', listener);
      return () => ipcRenderer.removeListener('media-key', listener);
    },
    onWindowState: (cb) => {
      const listener = (_: any, maximized: boolean) => cb(maximized);
      ipcRenderer.on('win:maximized-state', listener);
      return () => ipcRenderer.removeListener('win:maximized-state', listener);
    },
    reportError: (kind, detail) => invoke('app:reportError', kind, detail),
  },
  vault: {
    getState: () => invoke('vault:getState'),
    toggleLike: (track) => invoke('vault:toggleLike', track),
    toggleDislike: (track) => invoke('vault:toggleDislike', track),
    createPlaylist: (name, description) => invoke('vault:createPlaylist', name, description),
    renamePlaylist: (id, name, desc) => invoke('vault:renamePlaylist', id, name, desc),
    setPlaylistCover: (id, url) => invoke('vault:setPlaylistCover', id, url),
    deletePlaylist: (id) => invoke('vault:deletePlaylist', id),
    addTrackToPlaylist: (pid, track) => invoke('vault:addTrackToPlaylist', pid, track),
    removeTrackFromPlaylist: (pid, tid) => invoke('vault:removeTrackFromPlaylist', pid, tid),
    removeDuplicatesFromPlaylist: (pid) => invoke('vault:removeDuplicatesFromPlaylist', pid),
    reorderPlaylistTrack: (pid, fromIdx, toIdx) =>
      invoke('vault:reorderPlaylistTrack', pid, fromIdx, toIdx),
    saveQueueAsPlaylist: (name, tracks) => invoke('vault:saveQueueAsPlaylist', name, tracks),
    updateSettings: (patch) => invoke('vault:updateSettings', patch),
    recordSearch: (query) => invoke('vault:recordSearch', query),
    removeRecentSearch: (query) => invoke('vault:removeRecentSearch', query),
    clearRecentSearches: () => invoke('vault:clearRecentSearches'),
    recordPlay: (track, durMs, completed, ctx, psid) =>
      invoke('vault:recordPlay', track, durMs, completed, ctx, psid),
    saveTrackMemory: (mem) => invoke('vault:saveTrackMemory', mem),
    deleteTrackMemory: (trackId) => invoke('vault:deleteTrackMemory', trackId),
    updateTrackMetadata: (trackId, patch) => invoke('vault:updateTrackMetadata', trackId, patch),
    savePlaybackSnapshot: (snap) => invoke('vault:savePlaybackSnapshot', snap),
    saveAlbum: (album, saved) => invoke('vault:saveAlbum', album, saved),
    saveFolder: (folder) => invoke('vault:saveFolder', folder),
    deleteFolder: (id) => invoke('vault:deleteFolder', id),
    addTracksToPlaylist: (id, tracks) => invoke('vault:addTracksToPlaylist', id, tracks),
    linkPlaylist: (id, provider, sourceId) => invoke('vault:linkPlaylist', id, provider, sourceId),
    setPlaylistTracks: (id, tracks) => invoke('vault:setPlaylistTracks', id, tracks),
    onChanged: (cb) => {
      const listener = (_: any, v: VaultState) => cb(v);
      ipcRenderer.on('vault:changed', listener);
      return () => ipcRenderer.removeListener('vault:changed', listener);
    },
  },
  local: {
    pickAndAddFolder: () => invoke('local:pickFolder'),
    scanAllFolders: () => invoke('local:scanAll'),
    removeFolder: (folder) => invoke('local:removeFolder', folder),
    enrichMetadata: (title, artist) => invoke('local:enrichMetadata', title, artist),
  },
  music: {
    getHomeFeed: () => invoke('music:home'),
    getMoodCategories: () => invoke('music:moodCategories'),
    getArtistDetail: (id) => invoke('music:artistDetail', id),
    getCategoryDetail: (id, params, title) => invoke('music:categoryDetail', id, params, title),
    search: (q, f) => invoke('music:search', q, f),
    getSuggestions: (q) => invoke('music:suggestions', q),
    getBrowseCollection: (id) => invoke('music:browseCollection', id),
    getRadioNext: (id) => invoke('music:radioNext', id),
    getSmartRadio: (id, s) => invoke('music:smartRadio', id, s),
    getPlaybackUrl: (track) => invoke('music:getPlaybackUrl', track),
    musicVideo: (track) => invoke('music:musicVideo', track),
    heatmapHook: (videoId, durationMs) => invoke('music:heatmapHook', videoId, durationMs),
    videoUrl: (videoId, maxHeight) => invoke('music:videoUrl', videoId, maxHeight),
    warm: (track, videoHeight) => invoke('music:warm', track, videoHeight),
    soon: (track) => invoke('music:soon', track),
    findAlbumAudio: (track) => invoke('music:albumAudio', track),
    toggleOfflineDownload: (track) => invoke('music:toggleDownload', track),
    readDownloadedBytes: (trackId) => invoke('music:readDownloadedBytes', trackId),
    saveExportedMp3: (track, bytes) => invoke('music:saveExportedMp3', track, bytes),
    getCacheStats: () => invoke('cache:getStats'),
    clearCache: () => invoke('cache:clear'),
    importPlaylist: (raw, name) => invoke('music:importPlaylist', raw, name),
    onImportStep: (cb) => {
      const listener = (_: any, done: number, total: number) => cb(done, total);
      ipcRenderer.on('music:importStep', listener);
      return () => ipcRenderer.removeListener('music:importStep', listener);
    },
    pickList: () => invoke('music:pickList'),
    repair: (track) => invoke('music:repair', track),
    onRepaired: (cb) => {
      const listener = (_: any, gone: { id: string; title: string }, track: Track) => cb(gone, track);
      ipcRenderer.on('music:repaired', listener);
      return () => ipcRenderer.removeListener('music:repaired', listener);
    },
    exportOriginal: (track) => invoke('music:exportOriginal', track),
    mediaActive: (on) => invoke('media:active', on),
    getLyrics: (track) => invoke('music:lyrics', track),
    translateLyrics: (lines, lang) => invoke('music:translateLyrics', lines, lang),
    getSponsorSegments: (id) => invoke('music:sponsorSegments', id),
    savePosterPng: (dataUrl, name) => invoke('music:savePoster', dataUrl, name),
    fetchArtworkDataUrl: (url) => invoke('music:fetchArtworkDataUrl', url),
  },
  discord: {
    available: () => invoke('discord:available'),
    show: (track, playing, positionMs) => invoke('discord:show', track, playing, positionMs),
  },
  backup: {
    exportJson: () => invoke('backup:export'),
    importJson: () => invoke('backup:import'),
  },
  cloud: {
    register: (e, p, u) => invoke('cloud:register', e, p, u),
    login: (e, p) => invoke('cloud:login', e, p),
    requestPasswordReset: (e) => invoke('cloud:requestPasswordReset', e),
    confirmPasswordReset: (e, c, p) => invoke('cloud:confirmPasswordReset', e, c, p),
    downloadAndRunUpdate: (url, sha256) => invoke('cloud:downloadAndRunUpdate', url, sha256),
    logout: () => invoke('cloud:logout'),
    deleteAccount: () => invoke('cloud:deleteAccount'),
    switchAccount: (uid) => invoke('cloud:switchAccount', uid),
    removeSavedAccount: (uid) => invoke('cloud:removeSavedAccount', uid),
    dismissMessage: (id) => invoke('cloud:dismissMessage', id),
    updateProfile: (patch) => invoke('cloud:updateProfile', patch),
    syncNow: () => invoke('cloud:syncNow'),
    ai: (task, input) => invoke('cloud:ai', task, input),
    aiChatStream: async (message, onEvent) => {
      const requestId = `${Date.now()}-${Math.random().toString(36).slice(2)}`;
      const listener = (_e: Electron.IpcRendererEvent, id: string, evt: Record<string, unknown>) => {
        if (id === requestId) onEvent(evt);
      };
      ipcRenderer.on('cloud:aiChatEvent', listener);
      try {
        await invoke('cloud:aiChatStream', requestId, message);
      } finally {
        ipcRenderer.removeListener('cloud:aiChatEvent', listener);
      }
    },
    social: (method, path, body) => invoke('cloud:social', method, path, body),
    publicPlaylists: (q, sort = 'steals') => invoke('cloud:publicPlaylists', q, sort),
    publicPlaylist: (id) => invoke('cloud:publicPlaylist', id),
    myPublicPlaylists: () => invoke('cloud:myPublicPlaylists'),
    publishPlaylist: (id) => invoke('cloud:publishPlaylist', id),
    unpublishPlaylist: (id) => invoke('cloud:unpublishPlaylist', id),
    stealPlaylist: (id) => invoke('cloud:stealPlaylist', id),
    getLyricsOffset: (videoId) => invoke('cloud:lyricsOffset', videoId),
    submitLyricsOffset: (videoId, offsetMs) => invoke('cloud:submitLyricsOffset', videoId, offsetMs),
    checkVersion: () => invoke('cloud:checkVersion'),
    onUpdateProgress: (cb) => {
      const listener = (_: any, got: number, total: number) => cb(got, total);
      ipcRenderer.on('cloud:updateProgress', listener);
      return () => ipcRenderer.removeListener('cloud:updateProgress', listener);
    },
    onUpdateRequired: (cb) => {
      const listener = (_: any, info: AppUpdateInfo) => cb(info);
      ipcRenderer.on('cloud:updateRequired', listener);
      return () => ipcRenderer.removeListener('cloud:updateRequired', listener);
    },
    getWrappedStats: (year) => invoke('cloud:wrapped', year),
    sharePlaylist: (pl, owner) => invoke('cloud:sharePlaylist', pl, owner),
    getSharedPlaylist: (code) => invoke('cloud:getSharedPlaylist', code),
    contributeSharedPlaylist: (code, tr, by) => invoke('cloud:contributeSharedPlaylist', code, tr, by),
    refreshSession: () => invoke('cloud:refreshSession'),
    sendPresence: (track, isPlaying, left) => invoke('cloud:presence', track, isPlaying, left),
    adminOverview: () => invoke('cloud:adminOverview'),
    adminUserDetail: (userId) => invoke('cloud:adminUserDetail', userId),
    adminCreateMessage: (payloadOrTitle, body, type) =>
      invoke('cloud:adminCreateMessage', payloadOrTitle, body, type),
    adminToggleMessage: (id, active) => invoke('cloud:adminToggleMessage', id, active),
    adminDeleteMessage: (id) => invoke('cloud:adminDeleteMessage', id),
  },
  accounts: {
    getStatus: () => invoke('accounts:status'),
    connectYouTubeBrowser: () => invoke('accounts:connectYouTubeBrowser'),
    connectGoogleOAuth: (signInToGroove) => invoke('accounts:connectGoogleOAuth', signInToGroove),
    disconnect: (service) => invoke('accounts:disconnect', service),
    listPlaylists: (service) => invoke('accounts:listPlaylists', service),
    importPlaylists: (service, selection) => invoke('accounts:importPlaylists', service, selection),
    cancelImport: () => invoke('accounts:cancelImport'),
    refreshPlaylist: (playlistId) => invoke('accounts:refreshPlaylist', playlistId),
    onImportProgress: (cb) => {
      const listener = (_: any, p: AccountImportProgress) => cb(p);
      ipcRenderer.on('accounts:importProgress', listener);
      return () => ipcRenderer.removeListener('accounts:importProgress', listener);
    },
  },
};

contextBridge.exposeInMainWorld('grooveDesktop', api);
