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

export interface GrooveDesktopBridge {
  window: {
    minimize: () => Promise<void>;
    maximizeToggle: () => Promise<boolean>;
    close: () => Promise<void>;
    isMaximized: () => Promise<boolean>;
    openExternal: (url: string) => Promise<void>;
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
    minimize: () => ipcRenderer.invoke('win:minimize'),
    maximizeToggle: () => ipcRenderer.invoke('win:maximizeToggle'),
    close: () => ipcRenderer.invoke('win:close'),
    isMaximized: () => ipcRenderer.invoke('win:isMaximized'),
    openExternal: (url) => ipcRenderer.invoke('win:openExternal', url),
    getPendingDeepLink: () => ipcRenderer.invoke('app:getPendingDeepLink'),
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
    reportError: (kind, detail) => ipcRenderer.invoke('app:reportError', kind, detail),
  },
  vault: {
    getState: () => ipcRenderer.invoke('vault:getState'),
    toggleLike: (track) => ipcRenderer.invoke('vault:toggleLike', track),
    toggleDislike: (track) => ipcRenderer.invoke('vault:toggleDislike', track),
    createPlaylist: (name, description) => ipcRenderer.invoke('vault:createPlaylist', name, description),
    renamePlaylist: (id, name, desc) => ipcRenderer.invoke('vault:renamePlaylist', id, name, desc),
    setPlaylistCover: (id, url) => ipcRenderer.invoke('vault:setPlaylistCover', id, url),
    deletePlaylist: (id) => ipcRenderer.invoke('vault:deletePlaylist', id),
    addTrackToPlaylist: (pid, track) => ipcRenderer.invoke('vault:addTrackToPlaylist', pid, track),
    removeTrackFromPlaylist: (pid, tid) => ipcRenderer.invoke('vault:removeTrackFromPlaylist', pid, tid),
    removeDuplicatesFromPlaylist: (pid) => ipcRenderer.invoke('vault:removeDuplicatesFromPlaylist', pid),
    reorderPlaylistTrack: (pid, fromIdx, toIdx) =>
      ipcRenderer.invoke('vault:reorderPlaylistTrack', pid, fromIdx, toIdx),
    saveQueueAsPlaylist: (name, tracks) => ipcRenderer.invoke('vault:saveQueueAsPlaylist', name, tracks),
    updateSettings: (patch) => ipcRenderer.invoke('vault:updateSettings', patch),
    recordSearch: (query) => ipcRenderer.invoke('vault:recordSearch', query),
    removeRecentSearch: (query) => ipcRenderer.invoke('vault:removeRecentSearch', query),
    clearRecentSearches: () => ipcRenderer.invoke('vault:clearRecentSearches'),
    recordPlay: (track, durMs, completed, ctx, psid) =>
      ipcRenderer.invoke('vault:recordPlay', track, durMs, completed, ctx, psid),
    saveTrackMemory: (mem) => ipcRenderer.invoke('vault:saveTrackMemory', mem),
    deleteTrackMemory: (trackId) => ipcRenderer.invoke('vault:deleteTrackMemory', trackId),
    updateTrackMetadata: (trackId, patch) => ipcRenderer.invoke('vault:updateTrackMetadata', trackId, patch),
    savePlaybackSnapshot: (snap) => ipcRenderer.invoke('vault:savePlaybackSnapshot', snap),
    saveAlbum: (album, saved) => ipcRenderer.invoke('vault:saveAlbum', album, saved),
    saveFolder: (folder) => ipcRenderer.invoke('vault:saveFolder', folder),
    deleteFolder: (id) => ipcRenderer.invoke('vault:deleteFolder', id),
    addTracksToPlaylist: (id, tracks) => ipcRenderer.invoke('vault:addTracksToPlaylist', id, tracks),
    linkPlaylist: (id, provider, sourceId) => ipcRenderer.invoke('vault:linkPlaylist', id, provider, sourceId),
    setPlaylistTracks: (id, tracks) => ipcRenderer.invoke('vault:setPlaylistTracks', id, tracks),
    onChanged: (cb) => {
      const listener = (_: any, v: VaultState) => cb(v);
      ipcRenderer.on('vault:changed', listener);
      return () => ipcRenderer.removeListener('vault:changed', listener);
    },
  },
  local: {
    pickAndAddFolder: () => ipcRenderer.invoke('local:pickFolder'),
    scanAllFolders: () => ipcRenderer.invoke('local:scanAll'),
    removeFolder: (folder) => ipcRenderer.invoke('local:removeFolder', folder),
    enrichMetadata: (title, artist) => ipcRenderer.invoke('local:enrichMetadata', title, artist),
  },
  music: {
    getHomeFeed: () => ipcRenderer.invoke('music:home'),
    getMoodCategories: () => ipcRenderer.invoke('music:moodCategories'),
    getArtistDetail: (id) => ipcRenderer.invoke('music:artistDetail', id),
    getCategoryDetail: (id, params, title) => ipcRenderer.invoke('music:categoryDetail', id, params, title),
    search: (q, f) => ipcRenderer.invoke('music:search', q, f),
    getSuggestions: (q) => ipcRenderer.invoke('music:suggestions', q),
    getBrowseCollection: (id) => ipcRenderer.invoke('music:browseCollection', id),
    getRadioNext: (id) => ipcRenderer.invoke('music:radioNext', id),
    getSmartRadio: (id, s) => ipcRenderer.invoke('music:smartRadio', id, s),
    getPlaybackUrl: (track) => ipcRenderer.invoke('music:getPlaybackUrl', track),
    musicVideo: (track) => ipcRenderer.invoke('music:musicVideo', track),
    heatmapHook: (videoId, durationMs) => ipcRenderer.invoke('music:heatmapHook', videoId, durationMs),
    videoUrl: (videoId, maxHeight) => ipcRenderer.invoke('music:videoUrl', videoId, maxHeight),
    warm: (track, videoHeight) => ipcRenderer.invoke('music:warm', track, videoHeight),
    findAlbumAudio: (track) => ipcRenderer.invoke('music:albumAudio', track),
    toggleOfflineDownload: (track) => ipcRenderer.invoke('music:toggleDownload', track),
    readDownloadedBytes: (trackId) => ipcRenderer.invoke('music:readDownloadedBytes', trackId),
    saveExportedMp3: (track, bytes) => ipcRenderer.invoke('music:saveExportedMp3', track, bytes),
    getCacheStats: () => ipcRenderer.invoke('cache:getStats'),
    clearCache: () => ipcRenderer.invoke('cache:clear'),
    importPlaylist: (raw, name) => ipcRenderer.invoke('music:importPlaylist', raw, name),
    onImportStep: (cb) => {
      const listener = (_: any, done: number, total: number) => cb(done, total);
      ipcRenderer.on('music:importStep', listener);
      return () => ipcRenderer.removeListener('music:importStep', listener);
    },
    pickList: () => ipcRenderer.invoke('music:pickList'),
    repair: (track) => ipcRenderer.invoke('music:repair', track),
    onRepaired: (cb) => {
      const listener = (_: any, gone: { id: string; title: string }, track: Track) => cb(gone, track);
      ipcRenderer.on('music:repaired', listener);
      return () => ipcRenderer.removeListener('music:repaired', listener);
    },
    exportOriginal: (track) => ipcRenderer.invoke('music:exportOriginal', track),
    mediaActive: (on) => ipcRenderer.invoke('media:active', on),
    getLyrics: (track) => ipcRenderer.invoke('music:lyrics', track),
    translateLyrics: (lines, lang) => ipcRenderer.invoke('music:translateLyrics', lines, lang),
    getSponsorSegments: (id) => ipcRenderer.invoke('music:sponsorSegments', id),
    savePosterPng: (dataUrl, name) => ipcRenderer.invoke('music:savePoster', dataUrl, name),
    fetchArtworkDataUrl: (url) => ipcRenderer.invoke('music:fetchArtworkDataUrl', url),
  },
  discord: {
    available: () => ipcRenderer.invoke('discord:available'),
    show: (track, playing, positionMs) => ipcRenderer.invoke('discord:show', track, playing, positionMs),
  },
  backup: {
    exportJson: () => ipcRenderer.invoke('backup:export'),
    importJson: () => ipcRenderer.invoke('backup:import'),
  },
  cloud: {
    register: (e, p, u) => ipcRenderer.invoke('cloud:register', e, p, u),
    login: (e, p) => ipcRenderer.invoke('cloud:login', e, p),
    requestPasswordReset: (e) => ipcRenderer.invoke('cloud:requestPasswordReset', e),
    confirmPasswordReset: (e, c, p) => ipcRenderer.invoke('cloud:confirmPasswordReset', e, c, p),
    downloadAndRunUpdate: (url, sha256) => ipcRenderer.invoke('cloud:downloadAndRunUpdate', url, sha256),
    logout: () => ipcRenderer.invoke('cloud:logout'),
    deleteAccount: () => ipcRenderer.invoke('cloud:deleteAccount'),
    switchAccount: (uid) => ipcRenderer.invoke('cloud:switchAccount', uid),
    removeSavedAccount: (uid) => ipcRenderer.invoke('cloud:removeSavedAccount', uid),
    dismissMessage: (id) => ipcRenderer.invoke('cloud:dismissMessage', id),
    updateProfile: (patch) => ipcRenderer.invoke('cloud:updateProfile', patch),
    syncNow: () => ipcRenderer.invoke('cloud:syncNow'),
    ai: (task, input) => ipcRenderer.invoke('cloud:ai', task, input),
    aiChatStream: async (message, onEvent) => {
      const requestId = `${Date.now()}-${Math.random().toString(36).slice(2)}`;
      const listener = (_e: Electron.IpcRendererEvent, id: string, evt: Record<string, unknown>) => {
        if (id === requestId) onEvent(evt);
      };
      ipcRenderer.on('cloud:aiChatEvent', listener);
      try {
        await ipcRenderer.invoke('cloud:aiChatStream', requestId, message);
      } finally {
        ipcRenderer.removeListener('cloud:aiChatEvent', listener);
      }
    },
    social: (method, path, body) => ipcRenderer.invoke('cloud:social', method, path, body),
    publicPlaylists: (q, sort = 'steals') => ipcRenderer.invoke('cloud:publicPlaylists', q, sort),
    publicPlaylist: (id) => ipcRenderer.invoke('cloud:publicPlaylist', id),
    myPublicPlaylists: () => ipcRenderer.invoke('cloud:myPublicPlaylists'),
    publishPlaylist: (id) => ipcRenderer.invoke('cloud:publishPlaylist', id),
    unpublishPlaylist: (id) => ipcRenderer.invoke('cloud:unpublishPlaylist', id),
    stealPlaylist: (id) => ipcRenderer.invoke('cloud:stealPlaylist', id),
    getLyricsOffset: (videoId) => ipcRenderer.invoke('cloud:lyricsOffset', videoId),
    submitLyricsOffset: (videoId, offsetMs) => ipcRenderer.invoke('cloud:submitLyricsOffset', videoId, offsetMs),
    checkVersion: () => ipcRenderer.invoke('cloud:checkVersion'),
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
    getWrappedStats: (year) => ipcRenderer.invoke('cloud:wrapped', year),
    sharePlaylist: (pl, owner) => ipcRenderer.invoke('cloud:sharePlaylist', pl, owner),
    getSharedPlaylist: (code) => ipcRenderer.invoke('cloud:getSharedPlaylist', code),
    contributeSharedPlaylist: (code, tr, by) => ipcRenderer.invoke('cloud:contributeSharedPlaylist', code, tr, by),
    refreshSession: () => ipcRenderer.invoke('cloud:refreshSession'),
    sendPresence: (track, isPlaying, left) => ipcRenderer.invoke('cloud:presence', track, isPlaying, left),
    adminOverview: () => ipcRenderer.invoke('cloud:adminOverview'),
    adminUserDetail: (userId) => ipcRenderer.invoke('cloud:adminUserDetail', userId),
    adminCreateMessage: (payloadOrTitle, body, type) =>
      ipcRenderer.invoke('cloud:adminCreateMessage', payloadOrTitle, body, type),
    adminToggleMessage: (id, active) => ipcRenderer.invoke('cloud:adminToggleMessage', id, active),
    adminDeleteMessage: (id) => ipcRenderer.invoke('cloud:adminDeleteMessage', id),
  },
  accounts: {
    getStatus: () => ipcRenderer.invoke('accounts:status'),
    connectYouTubeBrowser: () => ipcRenderer.invoke('accounts:connectYouTubeBrowser'),
    connectGoogleOAuth: (signInToGroove) => ipcRenderer.invoke('accounts:connectGoogleOAuth', signInToGroove),
    disconnect: (service) => ipcRenderer.invoke('accounts:disconnect', service),
    listPlaylists: (service) => ipcRenderer.invoke('accounts:listPlaylists', service),
    importPlaylists: (service, selection) => ipcRenderer.invoke('accounts:importPlaylists', service, selection),
    cancelImport: () => ipcRenderer.invoke('accounts:cancelImport'),
    refreshPlaylist: (playlistId) => ipcRenderer.invoke('accounts:refreshPlaylist', playlistId),
    onImportProgress: (cb) => {
      const listener = (_: any, p: AccountImportProgress) => cb(p);
      ipcRenderer.on('accounts:importProgress', listener);
      return () => ipcRenderer.removeListener('accounts:importProgress', listener);
    },
  },
};

contextBridge.exposeInMainWorld('grooveDesktop', api);
