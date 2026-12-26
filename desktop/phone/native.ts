/*
 * The Water screens inside the Android app. The app plays, stores and downloads; this turns its bridge
 * (water/WaterBridge.kt) into the same `grooveDesktop` the screens already know, and keeps what the app
 * says about itself in one place for the engine (usePhoneEngine.ts).
 */
import type { LyricsData, Playlist, Track, UserSettings, VaultState } from '../electron/types';
import { createEmptyVault } from '../electron/vaultModel';
import { reportCrash } from '../src/engine/crash';
import { nameOf, syncNow } from '../src/engine/social';

interface Native {
  call(id: number, name: string, args: string): void;
  next(): string | null;
  frame(): string;
  tick(strong: boolean): void;
}
const N = () => (window as unknown as { GrooveNative: Native }).GrooveNative;

let ids = 0;
const waiting = new Map<number, { ok: (v: any) => void; no: (e: Error) => void }>();
/** Asks the app for something. */
export function ask<T = any>(name: string, ...args: unknown[]): Promise<T> {
  return new Promise((ok, no) => {
    const id = ++ids;
    waiting.set(id, { ok, no });
    N().call(id, name, JSON.stringify(args.map((a) => (a === undefined ? null : a))));
  });
}
export const tick = (strong = false) => N().tick(strong);
export const readFrame = () => N().frame();

// ------------------------------------------------------------------ what the app last said
export interface PlayerSays {
  i: number;
  playing: boolean;
  waiting: boolean;
  length: number;
  shuffle: boolean;
  repeat: 'OFF' | 'ALL' | 'ONE';
  sleepMs: number | null;
  device: string;
  mine: string[];
  /** Two songs being mixed right now. */
  mix?: string | null;
}
export interface LyricsSays {
  loading: boolean;
  offsetMs: number;
  source: 'you' | 'community' | 'auto' | null;
  translating: boolean;
  lyrics: LyricsData | null;
  said: Record<string, string> | null;
  letters: Record<string, string> | null;
}
export const vault: VaultState = createEmptyVault('and');
export const says = {
  ready: false,
  queue: [] as Track[],
  player: { i: -1, playing: false, waiting: false, length: 0, shuffle: false, repeat: 'OFF', sleepMs: null, device: '', mine: [] } as PlayerSays,
  lyrics: { loading: false, offsetMs: 0, source: null, translating: false, lyrics: null, said: null, letters: null } as LyricsSays,
  jam: null as any,
  video: false,
  saving: null as { done: number; total: number; title?: string } | null,
};
type Topic = 'importStep' | 'vault' | 'queue' | 'player' | 'lyrics' | 'jam' | 'video' | 'saving' | 'notice' | 'import' | 'route' | 'newAccount' | 'update' | 'accounts' | 'importing' | 'snippet' | 'chat' | 'oops' | 'news';
const ears = new Map<Topic, Set<(v: any) => void>>();
export function hear(topic: Topic, f: (v: any) => void): () => void {
  let s = ears.get(topic);
  if (!s) ears.set(topic, (s = new Set()));
  s.add(f);
  return () => void s!.delete(f);
}
const tell = (topic: Topic, v: any) => ears.get(topic)?.forEach((f) => f(v));

const kept = new Map<string, Playlist>();
/** Only the phone's own page remembers this; the app has no such setting. */
const own = { videoQuality: Number(localStorage.getItem('groove.videoQuality')) || 360, smartOfflineMb: Number(localStorage.getItem('groove.smartOfflineMb')) || 0, videoWifiOnly: localStorage.getItem('groove.videoWifiOnly') === '1' };
/** A copy the screens can hold on to: each change makes a new one, sharing what didn't change. */
export const snapshot = (): VaultState => ({ ...vault });
function vaultSays(t: string, v: any): boolean {
  switch (t) {
    case 'account':
      vault.account = { ...vault.account, token: v.signedIn ? 'phone' : null, user: v.user, lastSyncedAt: v.lastSyncedAt, signedOutBecause: v.why || null };
      vault.savedAccounts = v.saved;
      says.ready = v.loaded;
      break;
    case 'liked': vault.likedTracks = v; break;
    case 'disliked': vault.dislikedTracks = v; break;
    case 'downloads':
      vault.downloadedTracks = v;
      vault.downloadedFiles = Object.fromEntries((v as Track[]).map((x) => [x.id, 'yes']));
      break;
    case 'local': vault.localTracks = v; break;
    case 'searches': vault.recentSearches = v; break;
    case 'history': vault.listeningHistory = v; break;
    case 'memories': vault.trackMemories = v; break;
    case 'albums': vault.savedAlbums = v; break;
    case 'folders': vault.folders = v; break;
    case 'messages': vault.activeMessages = v; break;
    case 'settings': vault.settings = { ...v, ...own }; break;
    case 'playlists':
      for (const p of v.changed as Playlist[]) kept.set(p.id, p);
      vault.playlists = (v.order as string[]).map((id) => kept.get(id)).filter(Boolean) as Playlist[];
      break;
    default: return false;
  }
  vault.vaultUpdatedAt = Date.now();
  return true;
}
let telling = 0;
/** Empties the line of things the app has to say. */
export function drain() {
  for (let m = N().next(); m; m = N().next()) {
    const { t, v, id, error } = JSON.parse(m);
    if (t === 'reply') {
      const w = waiting.get(id);
      waiting.delete(id);
      if (error !== undefined) w?.no(new Error(error));
      else w?.ok(v);
    } else if (vaultSays(t, v)) {
      // Several parts often change together; the screens hear about them once.
      if (!telling) telling = window.setTimeout(() => ((telling = 0), tell('vault', null)), 0);
    } else if (t === 'queue') {
      says.queue = v.songs;
      says.player = { ...says.player, i: v.i };
      tell('queue', v);
    } else if (t === 'chat') tell('chat', { id, v });
    else if (t === 'route') dispatchEvent(new CustomEvent('groove:route', { detail: v }));
    else {
      if (t in says) (says as any)[t] = v;
      tell(t as Topic, v);
    }
  }
}
Object.assign(window, { grooveWake: drain });

// ------------------------------------------------------------------ the bridge the screens know
const after = async (p: Promise<unknown>) => (await p, snapshot());
const song = (t: Track) => t;
const never = () => () => {};
const art = (u: string) => (u.startsWith('http') && !u.startsWith(location.origin) ? `${location.origin}/art?u=${encodeURIComponent(u)}` : u);
let chats = 0;
const bridge: Record<string, Record<string, (...a: any[]) => any>> = {
  window: { getPendingDeepLink: async () => null, onDeepLink: never, onMediaKey: never, onWindowState: never, isMaximized: async () => false, openExternal: (u: string) => ask('openLink', u), close: async () => {}, reportError: async () => {}, drawing: (safe: boolean) => void ask('drawing', safe).catch(() => {}), plain: (on: boolean) => ask('plain', on), alerts: () => ask('alerts'), allowAlerts: () => ask('allowAlerts'), keys: () => void ask('keys').catch(() => {}) },
  vault: {
    getState: async () => snapshot(),
    toggleLike: (t: Track) => after(ask('like', song(t))),
    toggleDislike: (t: Track) => after(ask('dislike', song(t))),
    createPlaylist: (n: string, d?: string) => after(ask('createPlaylist', n, d || '')),
    renamePlaylist: (id: string, n: string, d?: string | null) => after(ask('renamePlaylist', id, n, d || '')),
    setPlaylistCover: (id: string, u: string | null) => after(ask('coverPlaylist', id, u || '')),
    deletePlaylist: (id: string) => after(ask('deletePlaylist', id)),
    addTrackToPlaylist: (id: string, t: Track) => after(ask('addToPlaylist', id, song(t))),
    removeTrackFromPlaylist: (id: string, tid: string) => after(ask('takeFromPlaylist', id, tid)),
    removeDuplicatesFromPlaylist: async (id: string) => ({ removedCount: await ask('tidyPlaylist', id), vault: snapshot() }),
    reorderPlaylistTrack: (id: string, a: number, b: number) => after(ask('movePlaylist', id, a, b)),
    saveQueueAsPlaylist: (n: string, l: Track[]) => after(ask('savePlaylist', n, l)),
    updateSettings: async (p: Partial<UserSettings>) => {
      if (p.videoQuality) localStorage.setItem('groove.videoQuality', String((own.videoQuality = p.videoQuality)));
      if (p.smartOfflineMb !== undefined) localStorage.setItem('groove.smartOfflineMb', String((own.smartOfflineMb = p.smartOfflineMb)));
      if (p.videoWifiOnly !== undefined) localStorage.setItem('groove.videoWifiOnly', (own.videoWifiOnly = p.videoWifiOnly) ? '1' : '0');
      vault.settings = { ...vault.settings, ...p };
      await ask('settings', p);
      return snapshot();
    },
    recordSearch: (q: string) => after(ask('searched', q)),
    removeRecentSearch: (q: string) => after(ask('forgetSearch', q)),
    clearRecentSearches: () => after(ask('forgetSearches')),
    saveTrackMemory: (m: unknown) => after(ask('remember', m)),
    deleteTrackMemory: (id: string) => after(ask('forget', id)),
    updateTrackMetadata: (id: string, p: unknown) => after(ask('editSong', id, p)),
    saveAlbum: (a: unknown, on: boolean) => after(ask('saveAlbum', a, on)),
    saveFolder: (f: unknown) => after(ask('saveFolder', f)),
    deleteFolder: (id: string) => after(ask('deleteFolder', id)),
    addTracksToPlaylist: (id: string, l: Track[]) => after(ask('addAllToPlaylist', id, l)),
    setPlaylistTracks: (id: string, l: Track[]) => after(ask('setPlaylistSongs', id, l)),
    linkPlaylist: (id: string, p: string, s: string) => after(ask('linkPlaylist', id, p, s)),
    onChanged: (f: (v: VaultState) => void) => hear('vault', () => says.ready && f(snapshot())),
    recordPlay: async () => snapshot(),
    savePlaybackSnapshot: async () => snapshot(),
  },
  discord: { available: async () => false, show: async () => {} },
  local: { pickAndAddFolder: () => after(ask('addFiles')), scanAllFolders: () => after(ask('scan')), removeFolder: async () => snapshot(), enrichMetadata: (t: string, a: string) => ask('lookUpSong', t, a) },
  music: {
    getHomeFeed: () => ask('home'),
    getMoodCategories: () => ask('moods'),
    getArtistDetail: (id: string) => ask('artist', id),
    getCategoryDetail: (id: string, p?: string | null, t?: string) => ask('mood', id, p || '', t || ''),
    getBrowseCollection: (id: string) => ask('collection', id),
    search: (q: string, f: string) => ask('search', q, f),
    getSuggestions: (q: string) => ask('suggest', q),
    getRadioNext: (id: string) => ask('similar', id),
    getSmartRadio: (id: string) => ask('similar', id),
    musicVideo: (t: Track) => ask('musicVideo', song(t)),
    findAlbumAudio: async () => null,
    heatmapHook: (id: string, ms: number) => ask('bestPart', id, ms),
    videoUrl: (id: string, h: number) => ask('videoUrl', id, h),
    warm: async (t: Track) => (await ask('partWarm', song(t)), true),
    soon: (t: Track) => ask('soon', t.id),
    getPlaybackUrl: async () => '',
    toggleOfflineDownload: (t: Track, wifi = false) => after(ask('download', song(t), wifi)),
    getLyrics: (t: Track) => ask('words', song(t)),
    getSponsorSegments: async () => [],
    getCacheStats: () => ask('cache'),
    clearCache: () => ask('clearCache'),
    importPlaylist: async (raw: string, n?: string) => ({ unmatched: [], total: 0, note: null, ...(await ask('bringIn', raw, n || '')), vault: snapshot() }),
    onImportStep: (f: (done: number, total: number) => void) => hear('importStep', (v) => f(v.done, v.total)),
    onRepaired: never,
    pickList: () => ask('pickList'),
    repair: async () => null,
    exportOriginal: async () => '',
    mediaActive: async () => {},
    savePosterPng: (d: string, n: string) => ask('savePicture', d, n),
    fetchArtworkDataUrl: async (u: string) => art(u),
  },
  backup: { exportJson: () => ask('exportBackup'), importJson: async () => (await ask('importBackup'), null) },
  cloud: {
    register: (e: string, p: string, n: string) => after(ask('register', e, p, n)),
    login: (e: string, p: string) => after(ask('login', e, p)),
    logout: () => after(ask('logout')),
    deleteAccount: () => after(ask('deleteAccount')),
    switchAccount: (id: string) => after(ask('switchAccount', id)),
    removeSavedAccount: (id: string) => after(ask('removeAccount', id)),
    requestPasswordReset: (e: string) => ask('resetPassword', e),
    confirmPasswordReset: (e: string, c: string, p: string) => ask('newPassword', e, c, p),
    syncNow: () => after(ask('sync')),
    refreshSession: () => after(ask('refreshSession')),
    sendPresence: async () => snapshot(),
    ai: (task: string, input: unknown) => ask('ai', task, input),
    aiChatStream: async (message: string, on: (e: any) => void) => {
      const id = `c${++chats}`;
      const off = hear('chat', (m) => m.id === id && on(m.v));
      try {
        await ask('chat', id, message);
      } finally {
        off();
      }
    },
    social: (m: string, path: string, body?: unknown) => ask('social', m, path, body ?? null),
    publicPlaylists: (q: string, s = 'steals') => ask('publicPlaylists', q, s),
    publicPlaylist: (id: string) => ask('publicPlaylist', id),
    myPublicPlaylists: () => ask('myPublic'),
    publishPlaylist: (id: string) => ask('publish', id),
    unpublishPlaylist: (id: string) => ask('unpublish', id),
    stealPlaylist: async (id: string) => ({ ...(await ask('steal', id)), vault: snapshot() }),
    sharePlaylist: (p: Playlist) => ask('share', p.id),
    getSharedPlaylist: async (code: string) => {
      const d = await ask<any>('social', 'GET', `/api/share/playlist?code=${encodeURIComponent(code)}`, null);
      return { ...d, contributors: d.contributors || [], collaborative: d.collaborative !== false, tracks: (d.tracks || []).map((t: Track) => ({ ...t, streamQuality: { codec: 'OPUS', bitrateKbps: 160, isLossless: false }, addedAt: Date.now(), sourceType: 'STREAM' })) };
    },
    contributeSharedPlaylist: (code: string, t: Track) => ask('social', 'PUT', '/api/share/playlist', { code, track: song(t) }),
    getWrappedStats: (year?: number) => ask('social', 'GET', year ? `/api/history?year=${year}&tz=${-new Date().getTimezoneOffset()}` : '/api/history', null),
    updateProfile: (p: unknown) => after(ask('profile', p)),
    dismissMessage: (id: string) => after(ask('dismissMessage', id)),
    adminCreateMessage: (m: { title: string; body: string; severity?: string; targetUserId?: string | null; targetHandle?: string | null; dismissible?: boolean }) => ask<any>('social', 'POST', '/api/admin', { ...m, action: 'create', targetPlatform: 'all' }).then((r) => r.messages || []),
    adminToggleMessage: (id: string, active: boolean) => ask<any>('social', 'POST', '/api/admin', { action: 'toggle', messageId: id, active }).then((r) => r.messages || []),
    adminDeleteMessage: (id: string) => ask<any>('social', 'DELETE', `/api/admin?messageId=${encodeURIComponent(id)}`, null).then((r) => r.messages || []),
    onUpdateProgress: never,
    checkVersion: () => ask('version'),
    onUpdateRequired: (f: (v: unknown) => void) => hear('update', (u) => u && f(u)),
    downloadAndRunUpdate: async (u: string) => (await ask('openLink', u), ''),
    getLyricsOffset: async () => null,
    submitLyricsOffset: async () => {},
    adminOverview: () => ask('social', 'GET', '/api/admin', null),
    adminUserDetail: (id: string) => ask('social', 'GET', `/api/admin?userId=${encodeURIComponent(id)}`, null),
  },
  accounts: {
    getStatus: () => ask('connections'),
    connectGoogleOAuth: async (into = false) => ({ accounts: await ask('google', into), vault: snapshot() }),
    connectYouTubeBrowser: async () => ({ accounts: await ask('google', false), vault: snapshot() }),
    disconnect: () => ask('disconnect'),
    listPlaylists: () => ask('theirPlaylists'),
    importPlaylists: async (_s: string, l: unknown[]) => ({ results: await ask('importTheirs', l), vault: snapshot() }),
    cancelImport: () => ask('stopImport'),
    refreshPlaylist: async (id: string) => ({ result: await ask('refreshTheirs', id), vault: snapshot() }),
    onImportProgress: (f: (v: unknown) => void) => hear('importing', f),
  },
};
(window as any).grooveDesktop = Object.fromEntries(
  Object.entries(bridge).map(([area, fns]) => [area, new Proxy(fns, { get: (o, k: string) => o[k] || (k.startsWith('on') ? never : async () => { throw new Error('That isn’t on the phone yet'); }) })])
);

// ------------------------------------------------------------------ the phone around the page
// Some phones claim to have a mouse. What only a mouse can reach stays away here.
document.documentElement.classList.add('phone');
let typing = false;
Object.assign(window, {
  grooveEdges: (top: number, bottom: number, keys: boolean) => {
    const s = document.documentElement;
    s.style.setProperty('--sat', `${top}px`);
    s.style.setProperty('--sab', `${bottom}px`);
    if (keys === typing) return;
    s.classList.toggle('typing', (typing = keys));
    dispatchEvent(new CustomEvent('groove:keys', { detail: keys }));
  },
});
// If the app itself stopped last time, say so once the account is there to say it with.
const stop = hear('vault', () => {
  if (!vault.account.token) return;
  stop();
  setTimeout(() => void ask<string | null>('lastCrash').then((c) => c && reportCrash('the app itself', c.split('\n')[0], c)).catch(() => {}), 4000);
});
// Something went wrong behind the page and Groove carried on: the team still hears about it.
hear('oops', (c: string) => reportCrash('behind the page', c.split('\n')[0], c));
// Which chat is open, so its messages don't also arrive as notifications.
addEventListener('groove:chat', (e) => void ask('inChat', (e as CustomEvent<string>).detail || '', nameOf((e as CustomEvent<string>).detail)).catch(() => {}));
// A message came in while Groove is open: it's fetched at once, and the chat you're in shows it.
hear('news', () => {
  dispatchEvent(new CustomEvent('groove:arrived'));
  void syncNow(true);
});
// Copy and paste go through the app: a page may not touch the clipboard by itself here.
try {
  Object.defineProperty(navigator, 'clipboard', { value: { writeText: (t: string) => ask('copy', t), readText: async () => (await ask('paste')) || '' } });
} catch {
  /* The page's own clipboard stays. */
}
(window as any).SpeechRecognition = class {
  onresult: ((e: unknown) => void) | null = null;
  onerror: (() => void) | null = null;
  start() {
    void ask<string | null>('hear').then((s) => (s ? this.onresult?.({ results: [[{ transcript: s }]] }) : this.onerror?.()));
  }
};
// Anything you press answers in your hand.
addEventListener('click', (e) => (e.target as HTMLElement).closest?.('button,[role=button],[role=tab],[role=switch]') && tick(), { capture: true, passive: true });
