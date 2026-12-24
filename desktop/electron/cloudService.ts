import crypto from 'node:crypto';
import fs from 'fs';
import { VaultStore } from './store';
import {
  AdminBroadcastMessage,
  AdminOverviewResponse,
  AdminUserDetailResponse,
  AppUpdateInfo,
  CloudUser,
  PublicPlaylist,
  PublicPlaylistSummary,
  PendingActivityEvent,
  PlayHistoryRecord,
  Playlist,
  SavedCloudAccount,
  SharedPlaylistData,
  Track,
  TrackMemory,
  VaultState,
  WrappedStats,
} from './types';

/*
 * Where Groove's server is. The built-in address can be overridden by a small config file on the
 * website ({"api": "https://…"}), so the server can move without an app update; the last good
 * address is remembered.
 */
export const DEFAULT_API_BASE = 'https://groove-core-api.vercel.app';
export const SERVER_CONFIG_URLS = ['https://groove-studio-app.vercel.app/groove-config.json'];
export const WEBSITE_URL = 'https://groove-studio-app.vercel.app';
/** What the server gives everybody who has not picked a colour: their name decides it instead. */
const UNCHOSEN_COLOUR = 0xff10b981;
let apiBase = DEFAULT_API_BASE;
export const currentApiBase = () => apiBase;
const CLIENT_VERSION_CODE = '22';
const CLIENT_VERSION_NAME = '6.2.0-win';

/** Covers that mean something on another device: pictures on the web, and Groove's own drawn covers. */
const sharedArt = (url?: string | null) => (url && (/^https?:\/\/(?!127\.0\.0\.1|localhost)/i.test(url) || url.startsWith('groove-cover:')) ? url : null);

type Tomb = { id: string; deletedAt: number };
const tombs = (list: any): Map<string, number> => new Map((Array.isArray(list) ? list : []).filter((t: any) => t?.id).map((t: any) => [String(t.id), Number(t.deletedAt || 0)]));
const joinTombs = (a: any, b: any): Map<string, number> => {
  const out = tombs(a);
  for (const [id, at] of tombs(b)) out.set(id, Math.max(out.get(id) || 0, at));
  return out;
};
const tombList = (map: Map<string, number>, max = 500): Tomb[] => Array.from(map, ([id, deletedAt]) => ({ id, deletedAt })).sort((a, b) => b.deletedAt - a.deletedAt).slice(0, max);

/** Two copies of a list of things with an id: the newer one of each wins, and what was removed stays removed. */
function joinById<T extends { id: string; updatedAt?: number; addedAt?: number }>(a: T[] | undefined, b: T[] | undefined, gone: Map<string, number>): T[] {
  const at = (x: T) => Number(x.updatedAt || x.addedAt || 0);
  const out = new Map<string, T>();
  for (const x of [...(a || []), ...(b || [])]) {
    if (!x?.id || (gone.get(x.id) || 0) >= Math.max(1, at(x))) continue;
    const had = out.get(x.id);
    if (!had || at(x) >= at(had)) out.set(x.id, x);
  }
  return Array.from(out.values());
}

function toCloudTrack(t: Track) {
  return {
    id: t.id,
    title: t.title,
    artist: t.artist,
    artistId: t.artistId ?? null,
    album: t.album ?? null,
    albumId: t.albumId ?? null,
    durationMs: t.durationMs || 0,
    artworkUrl: sharedArt(t.artworkUrl),
    sourceType: t.sourceType,
    codec: t.streamQuality?.codec || 'OPUS',
    bitrateKbps: t.streamQuality?.bitrateKbps || 160,
    isLossless: Boolean(t.streamQuality?.isLossless),
    isLiked: Boolean(t.isLiked),
    isDisliked: Boolean(t.isDisliked),
    dislikedAt: Number(t.dislikedAt || 0),
    addedAt: t.addedAt || Date.now(),
  };
}

function fromCloudTrack(dto: any): Track {
  return {
    id: String(dto?.id || dto?.trackId || ''),
    title: String(dto?.title || 'Untitled Track'),
    artist: String(dto?.artist || 'Unknown Artist'),
    artistId: dto?.artistId || null,
    album: dto?.album || null,
    albumId: dto?.albumId || null,
    durationMs: Number(dto?.durationMs || 0),
    artworkUrl: dto?.artworkUrl || null,
    sourceType: dto?.sourceType === 'LOCAL' ? 'LOCAL' : 'STREAM',
    localPath: dto?.localUri || null,
    streamQuality: {
      codec: String(dto?.codec || 'OPUS'),
      bitrateKbps: Number(dto?.bitrateKbps || 160),
      isLossless: Boolean(dto?.isLossless),
    },
    isLiked: Boolean(dto?.isLiked),
    isDisliked: Boolean(dto?.isDisliked),
    dislikedAt: Number(dto?.dislikedAt || 0),
    addedAt: Number(dto?.addedAt || Date.now()),
  };
}

function fromCloudPlaylist(dto: any): Playlist {
  const tracks: Track[] = Array.isArray(dto?.tracks) ? dto.tracks.map(fromCloudTrack) : [];
  const artList = tracks.map((t) => t.artworkUrl).filter((x): x is string => Boolean(x));
  const removedTrackIds = Array.isArray(dto?.removedTrackIds)
    ? dto.removedTrackIds
        .filter((t: any) => t && t.id)
        .map((t: any) => ({ id: String(t.id), deletedAt: Number(t.deletedAt || 0) }))
    : [];
  const sp = dto?.sourceProvider;
  const sourceProvider = ['spotify', 'youtube', 'link', 'blend', 'shared'].includes(sp) ? sp : null;
  return {
    id: String(dto.id),
    name: String(dto.name || 'Untitled Playlist'),
    description: dto.description || null,
    artworkUrl: dto.artworkUrl || artList[0] || null,
    collageArtworkUrls: Array.from(new Set(artList)).slice(0, 4),
    isLocal: true,
    isEditable: true,
    tracks,
    createdAt: Number(dto.createdAt || Date.now()),
    updatedAt: Number(dto.updatedAt || Date.now()),
    sourceProvider,
    sourceId: dto?.sourceId ? String(dto.sourceId) : null,
    sourceUrl: dto?.sourceUrl ? String(dto.sourceUrl) : null,
    lastSyncedAt: Number(dto?.lastSyncedAt || 0),
    removedTrackIds,
  };
}

function mergePlaylistPairDesktop(a: Playlist, b: Playlist): Playlist {
  const aTs = Number(a.updatedAt || 0);
  const bTs = Number(b.updatedAt || 0);
  const aTracks = Array.isArray(a.tracks) ? a.tracks : [];
  const bTracks = Array.isArray(b.tracks) ? b.tracks : [];
  const bWins = bTs > aTs || (bTs === aTs && bTracks.length >= aTracks.length);
  const primary = bWins ? b : a;
  const secondary = bWins ? a : b;

  const tombMap = new Map<string, number>();
  for (const t of [...(a.removedTrackIds || []), ...(b.removedTrackIds || [])]) {
    if (t?.id) tombMap.set(t.id, Math.max(tombMap.get(t.id) || 0, Number(t.deletedAt || 0)));
  }

  const primaryIds = new Set(primary.tracks.map((t) => t.id));
  const preserved = secondary.tracks.filter(
    // Removed and then added again later counts as added.
    (t) => !primaryIds.has(t.id) && (tombMap.get(t.id) || 0) < Math.max(1, t.addedAt || 0)
  );
  const mergedTracks = [...primary.tracks, ...preserved];
  const artList = Array.from(
    new Set(mergedTracks.map((t) => t.artworkUrl).filter((x): x is string => Boolean(x)))
  ).slice(0, 4);

  return {
    ...secondary,
    ...primary,
    name: primary.name || secondary.name || 'Playlist',
    description: primary.description ?? secondary.description ?? null,
    artworkUrl: primary.artworkUrl || secondary.artworkUrl || artList[0] || null,
    collageArtworkUrls: artList,
    sourceProvider: primary.sourceProvider || secondary.sourceProvider || null,
    sourceId: primary.sourceId || secondary.sourceId || null,
    sourceUrl: primary.sourceUrl || secondary.sourceUrl || null,
    lastSyncedAt: Math.max(Number(primary.lastSyncedAt || 0), Number(secondary.lastSyncedAt || 0)),
    createdAt: Math.min(Number(a.createdAt || Date.now()), Number(b.createdAt || Date.now())),
    updatedAt: Math.max(aTs, bTs),
    removedTrackIds: Array.from(tombMap.entries()).map(([id, deletedAt]) => ({ id, deletedAt })),
    tracks: mergedTracks,
  };
}

function safeReverb(raw: any) {
  const s = String(raw || 'NONE').toUpperCase();
  if (s === 'SMALL_ROOM' || s === 'MEDIUM_HALL' || s === 'LARGE_HALL' || s === 'PLATE') return s;
  return 'NONE';
}

function safeSoundscape(raw: any) {
  const s = String(raw || 'OFF').toUpperCase();
  if (s === 'VINYL' || s === 'VINYL_CRACKLE') return 'VINYL_CRACKLE';
  if (s === 'RAIN' || s === 'MIDNIGHT_RAIN') return 'MIDNIGHT_RAIN';
  if (s === 'TAPE_HISS') return 'TAPE_HISS';
  if (s === 'BROWN_NOISE') return 'BROWN_NOISE';
  return 'OFF';
}

export class CloudService {
  private onSignedOutCb: ((message: string) => void) | null = null;
  private onUpdateRequiredCb: ((info: AppUpdateInfo) => void) | null = null;
  private syncTimer: NodeJS.Timeout | null = null;
  // Changes are saved on this PC at once and uploaded in batches: soon after the first change,
  // then at most once every 15 minutes, and whenever the window is minimised, hidden or closed.
  private syncDirty = false;
  private lastUploadAt = 0;
  private lastPullAt = 0;
  static readonly UPLOAD_GAP_MS = 15 * 60_000;
  private syncInFlight: Promise<VaultState> | null = null;

  constructor(private readonly store: VaultStore) {}

  private applyIncomingMessages(list: any): void {
    if (!Array.isArray(list)) return;
    this.store.update((draft) => {
      const curUid = draft.account.user?.id || null;
      draft.activeMessages = list
        .filter(
          (m: any) =>
            m &&
            m.id &&
            m.active !== false &&
            (!m.targetUserId || (curUid && m.targetUserId === curUid))
        )
        .map((m: any) => ({
          ...m,
          severity: String(m.severity || m.type || 'info').toLowerCase(),
          isDirect: Boolean(m.isDirect ?? m.targetUserId),
        }));
    });
  }

  private async isolateIfAccountChanged(nextUserId: string): Promise<void> {
    const state = this.store.getState();
    const prevOwner = state.lastLibraryOwnerId || state.account.user?.id || null;
    if (prevOwner && prevOwner !== nextUserId) {
      if (this.hasPendingChanges()) {
        await this.flushNow();
      } else if (this.syncTimer) {
        clearTimeout(this.syncTimer);
        this.syncTimer = null;
      }
      this.lastUploadAt = 0;
      this.lastPullAt = 0;
      this.syncDirty = false;
      this.store.update((draft) => {
        draft.syncMark = null;
        draft.settingsUpdatedAt = 0;
        draft.searchesClearedAt = 0;
        draft.removedSearches = [];
        draft.forgottenMemories = [];
        draft.savedAlbums = [];
        draft.unsavedAlbumIds = [];
        draft.folders = [];
        draft.deletedFolderIds = [];
        draft.playlists = [];
        draft.deletedPlaylistIds = [];
        draft.likedTracks = [];
        draft.unlikedTrackIds = [];
        draft.dislikedTracks = [];
        draft.undislikedTrackIds = [];
        draft.downloadedTracks = [];
        draft.recentSearches = [];
        draft.listeningHistory = [];
        draft.trackMemories = {};
        draft.playbackSnapshot = null;
        draft.pendingOutbox = [];
        draft.activeMessages = [];
        draft.dismissedMessageIds = [];
      });
    }
  }

  private upsertSavedAccount(token: string, user: CloudUser): void {
    const now = Date.now();
    this.store.update((draft) => {
      draft.account.token = token;
      draft.account.user = user;
      draft.account.signedOutBecause = null;
      draft.lastLibraryOwnerId = user.id;
      const entry: SavedCloudAccount = {
        id: user.id,
        email: user.email,
        username: user.username,
        avatarIndex: user.avatarIndex ?? 0,
        avatarColorArgb: user.avatarColorArgb ?? UNCHOSEN_COLOUR,
        isAdmin: Boolean(user.isAdmin),
        lastUsedAt: now,
        token,
      };
      const others = (draft.savedAccounts || []).filter((a) => a.id !== user.id);
      draft.savedAccounts = [entry, ...others].slice(0, 10);
    });
  }

  scheduleSync(delayMs = 2000): void {
    if (!this.store.getState().account.token) return;
    this.syncDirty = true;
    if (this.syncTimer) return;
    const wait = Math.max(300, delayMs, this.lastUploadAt + CloudService.UPLOAD_GAP_MS - Date.now());
    this.syncTimer = setTimeout(() => {
      this.syncTimer = null;
      void this.syncBidirectional().catch(() => {});
    }, wait);
  }

  hasPendingChanges(): boolean {
    return this.syncDirty && Boolean(this.store.getState().account.token);
  }

  /** Leaving the app: upload what changed now, so your other devices are up to date. */
  async flushNow(): Promise<void> {
    if (!this.hasPendingChanges()) return;
    if (this.syncTimer) clearTimeout(this.syncTimer);
    this.syncTimer = null;
    await this.syncBidirectional().catch(() => {});
  }

  /** Back in the app after a while: fetch what your other devices changed (tiny when nothing did). */
  pullIfStale(): void {
    if (!this.store.getState().account.token) return;
    if (Date.now() - this.lastPullAt < CloudService.UPLOAD_GAP_MS) return;
    void this.syncBidirectional().catch(() => {});
  }

  async fetchOAuthConfig(): Promise<{
    spotify: { configured: boolean; clientId: string | null };
    google: { configured: boolean; desktopClientId: string | null };
  }> {
    try {
      return await this.requestJson('/api/auth/oauth', { method: 'GET' }, false);
    } catch {
      return {
        spotify: { configured: false, clientId: null },
        google: { configured: false, desktopClientId: null },
      };
    }
  }

  async signInWithOAuth(
    body: {
      provider: 'spotify' | 'google';
      code?: string;
      codeVerifier?: string;
      redirectUri?: string;
      accessToken?: string;
      clientId?: string;
      linkUserId?: string;
    },
    linkToCurrent = false
  ): Promise<{
    token: string;
    user: CloudUser;
    providerTokens?: { accessToken: string; refreshToken?: string | null; expiresIn?: number; scope?: string } | null;
  }> {
    const state = this.store.getState();
    const res = await this.requestJson<any>(
      '/api/auth/oauth',
      {
        method: 'POST',
        body: JSON.stringify({
          ...body,
          deviceId: state.account.deviceId,
          linkUserId: linkToCurrent ? state.account.user?.id : undefined,
        }),
      },
      linkToCurrent && Boolean(state.account.token)
    );
    if (res?.token && res?.user) {
      if (!linkToCurrent) {
        await this.isolateIfAccountChanged(res.user.id);
      }
      this.upsertSavedAccount(res.token, res.user);
      this.applyIncomingMessages(res?.activeMessages);
      void this.syncBidirectional().catch(() => {});
    }
    return res;
  }

  /** Loads the remembered server address, then checks the website's config file for a newer one. */
  async loadServerConfig(): Promise<void> {
    // Testing against a server on this PC (for example a local copy of the API).
    if (process.env.GROOVE_API_BASE) {
      apiBase = process.env.GROOVE_API_BASE.replace(/\/$/, '');
      return;
    }
    const saved = this.store.getState().settings.serverUrl;
    if (saved && /^https:\/\//.test(saved)) apiBase = saved.replace(/\/$/, '');
    for (const url of SERVER_CONFIG_URLS) {
      try {
        const res = await fetch(url, { signal: AbortSignal.timeout(6000), cache: 'no-store' });
        if (!res.ok) continue;
        const cfg = (await res.json()) as { api?: string };
        if (cfg?.api && /^https:\/\/[^\s/]+/.test(cfg.api)) {
          apiBase = cfg.api.replace(/\/$/, '');
          if (this.store.getState().settings.serverUrl !== apiBase) {
            this.store.update((draft) => {
              draft.settings.serverUrl = apiBase;
            });
          }
          return;
        }
      } catch {
        // offline: keep the remembered or built-in address
      }
    }
  }

  setSignedOutListener(cb: (message: string) => void): void {
    this.onSignedOutCb = cb;
  }

  /** The server hands out a fresh sign-in now and then, so nobody is signed out by the clock. */
  private takeRenewedToken(res: Response, used: string | null): void {
    const fresh = res.headers.get('x-groove-token');
    if (!fresh || !used || this.store.getState().account.token !== used) return;
    this.store.update((draft) => {
      draft.account.token = fresh;
      draft.savedAccounts = (draft.savedAccounts || []).map((a) => (a.token === used ? { ...a, token: fresh } : a));
    });
  }

  /** The server no longer accepts this sign-in. The library stays on this PC and syncs once they're back. */
  private signInEnded(used: string | null, message: string): void {
    const cur = this.store.getState().account;
    if (!used || cur.token !== used) return;
    if (this.syncTimer) clearTimeout(this.syncTimer);
    this.syncTimer = null;
    this.store.update((draft) => {
      draft.account.token = null;
      draft.account.user = null;
      draft.account.signedOutBecause = message;
      draft.savedAccounts = (draft.savedAccounts || []).map((a) => (a.token === used ? { ...a, token: null } : a));
    });
    this.store.flush();
    this.onSignedOutCb?.(message);
  }

  setUpdateRequiredListener(cb: (info: AppUpdateInfo) => void): void {
    this.onUpdateRequiredCb = cb;
  }

  private buildHeaders(withAuth = true): Record<string, string> {
    const state = this.store.getState();
    const headers: Record<string, string> = {
      'Content-Type': 'application/json',
      'X-Groove-Version-Code': CLIENT_VERSION_CODE,
      'X-Groove-Version-Name': CLIENT_VERSION_NAME,
      'X-Groove-Platform': 'windows',
      'X-Groove-Device-Id': state.account.deviceId,
    };
    if (withAuth && state.account.token) {
      headers.Authorization = `Bearer ${state.account.token}`;
    }
    return headers;
  }

  private async requestJson<T>(
    pathUrl: string,
    init: RequestInit = {},
    withAuth = true
  ): Promise<T> {
    const used = withAuth ? this.store.getState().account.token : null;
    const res = await fetch(`${apiBase}${pathUrl}`, {
      signal: init.signal || AbortSignal.timeout(45_000),
      ...init,
      headers: {
        ...this.buildHeaders(withAuth),
        ...(init.headers as Record<string, string> | undefined),
      },
    });
    const text = await res.text();
    let parsed: any = {};
    try {
      parsed = text ? JSON.parse(text) : {};
    } catch {
      parsed = { error: text || `HTTP ${res.status}` };
    }

    if (res.status === 426) {
      const info: AppUpdateInfo = {
        platform: 'windows',
        latestVersionCode: Number(parsed?.latestVersionCode || 15),
        latestVersionName: String(parsed?.latestVersionName || 'Next Release'),
        websiteUrl: String(parsed?.websiteUrl || `${WEBSITE_URL}/#download`),
        directApkUrl: String(parsed?.directInstallerUrl || parsed?.directApkUrl || ''),
        directInstallerUrl: String(parsed?.directInstallerUrl || parsed?.directApkUrl || ''),
        portableUrl: parsed?.portableUrl || null,
        sha256: String(parsed?.sha256 || ''),
        releaseNotes: String(parsed?.releaseNotes || parsed?.error || 'Update required'),
        mandatory: true,
        updateRequired: true,
        installedVersionCode: Number(CLIENT_VERSION_CODE),
      };
      this.onUpdateRequiredCb?.(info);
      throw new Error(parsed?.error || 'Mandatory Groove update required');
    }

    if (used) this.takeRenewedToken(res, used);
    if (!res.ok) {
      if (used && (res.status === 401 || parsed?.reason === 'banned')) this.signInEnded(used, parsed?.reason === 'banned' ? parsed.error : 'Your sign-in ended. Sign in again to carry on; your library is still here.');
      throw new Error(parsed?.error || `Cloud request failed (${res.status})`);
    }
    return parsed as T;
  }

  async checkForAppUpdates(): Promise<AppUpdateInfo> {
    const hasToken = Boolean(this.store.getState().account.token);
    const info = await this.requestJson<any>('/api/version?platform=windows', { method: 'GET', cache: 'no-store' }, hasToken);
    const out: AppUpdateInfo = {
      platform: 'windows',
      latestVersionCode: Number(info?.latestVersionCode || CLIENT_VERSION_CODE),
      latestVersionName: String(info?.latestVersionName || CLIENT_VERSION_NAME.replace('-win', '')),
      websiteUrl: String(info?.websiteUrl || `${WEBSITE_URL}/#download`),
      directApkUrl: String(info?.directInstallerUrl || info?.directApkUrl || ''),
      directInstallerUrl: String(info?.directInstallerUrl || info?.directApkUrl || ''),
      portableUrl: info?.portableUrl || null,
      sha256: String(info?.sha256 || ''),
      releaseNotes: String(info?.releaseNotes || ''),
      mandatory: Boolean(info?.mandatory),
      updateRequired: Number(info?.latestVersionCode || CLIENT_VERSION_CODE) > Number(CLIENT_VERSION_CODE),
      installedVersionCode: Number(CLIENT_VERSION_CODE),
    };
    this.applyIncomingMessages(info?.activeMessages);
    if (out.updateRequired && out.mandatory) {
      this.onUpdateRequiredCb?.(out);
    }
    return out;
  }

  /** Lyrics timing other listeners agreed on for this song (null when there's no agreement yet). */
  /** Runs a Groove AI task on the server (Gemma); throws with a readable message. */
  async ai<T = unknown>(task: string, input: Record<string, unknown>): Promise<T> {
    if (!this.store.getState().account.token) throw new Error('Sign in to use Groove AI.');
    if (task === 'status' || task === 'chat_history') {
      return this.requestJson<T>(`/api/ai?task=${task}`, { method: 'GET', cache: 'no-store' });
    }
    return this.requestJson<T>('/api/ai', { method: 'POST', body: JSON.stringify({ ...input, task }) });
  }

  /**
   * Groove AI chat, streamed: `onEvent` gets each event as the reply is written ({t:'delta', text},
   * {t:'cards', kind}, {t:'done', ...}, {t:'error', error}). A server without streaming answers with
   * one JSON reply, passed on as a single 'done'.
   */
  async aiChatStream(message: string, onEvent: (evt: Record<string, unknown>) => void, signal?: AbortSignal): Promise<void> {
    if (!this.store.getState().account.token) throw new Error('Sign in to use Groove AI.');
    const res = await fetch(`${apiBase}/api/ai?task=chat&stream=1`, {
      method: 'POST',
      headers: { ...this.buildHeaders(true), Accept: 'application/x-ndjson' },
      body: JSON.stringify({ task: 'chat', message, stream: true }),
      signal: signal || AbortSignal.timeout(90_000),
    });
    const type = res.headers.get('content-type') || '';
    if (!res.ok || !type.includes('ndjson') || !res.body) {
      const text = await res.text();
      let parsed: any = {};
      try {
        parsed = text ? JSON.parse(text) : {};
      } catch {
        parsed = { error: text || `HTTP ${res.status}` };
      }
      if (!res.ok) throw new Error(parsed?.error || `Cloud request failed (${res.status})`);
      onEvent({ ...parsed, t: 'done' });
      return;
    }
    const reader = res.body.getReader();
    const decoder = new TextDecoder();
    let buf = '';
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      buf += decoder.decode(value, { stream: true });
      let nl;
      while ((nl = buf.indexOf('\n')) >= 0) {
        const line = buf.slice(0, nl).trim();
        buf = buf.slice(nl + 1);
        if (!line) continue;
        try {
          onEvent(JSON.parse(line));
        } catch {
          // A broken line: skip it.
        }
      }
    }
  }

  /** Everything the shared screens ask the server for themselves: friends, messages, Jam, Blend, your year… */
  async social<T = unknown>(method: 'GET' | 'POST' | 'PUT', path: string, body?: unknown): Promise<T> {
    if (!this.store.getState().account.token) throw new Error('Sign in first.');
    if (!/^\/api\/(friends|profile|messages|notifications|artists|hooks|community|blend|jam|history|lyrics|activity|admin|share\/playlist|auth\/reset)(\?|$)/.test(path)) throw new Error('Unknown social request');
    return this.requestJson<T>(path, method === 'GET' ? { method, cache: 'no-store' } : { method, body: JSON.stringify(body ?? {}) });
  }

  // ------------------------------------------------------------------ public playlists and steals
  async publicPlaylists(q: string, sort: 'steals' | 'new' = 'steals'): Promise<PublicPlaylistSummary[]> {
    const res = await this.requestJson<{ playlists: PublicPlaylistSummary[] }>(
      `/api/share/playlist?public=1&sort=${sort}&q=${encodeURIComponent(q.trim())}`,
      { method: 'GET', cache: 'no-store' }
    );
    return res.playlists || [];
  }

  async publicPlaylist(publicId: string): Promise<PublicPlaylist> {
    const dto = await this.requestJson<any>(`/api/share/playlist?publicId=${encodeURIComponent(publicId)}`, { method: 'GET', cache: 'no-store' });
    return { ...dto, tracks: (dto.tracks || []).map(fromCloudTrack) };
  }

  async myPublicPlaylists(): Promise<PublicPlaylistSummary[]> {
    if (!this.store.getState().account.token) return [];
    const res = await this.requestJson<{ playlists: PublicPlaylistSummary[] }>('/api/share/playlist?mine=1', { method: 'GET', cache: 'no-store' });
    return res.playlists || [];
  }

  async publishPlaylist(playlistId: string): Promise<PublicPlaylistSummary> {
    const pl = this.store.getState().playlists.find((p) => p.id === playlistId);
    if (!pl) throw new Error('Playlist not found');
    return this.requestJson<PublicPlaylistSummary>('/api/share/playlist', {
      method: 'POST',
      body: JSON.stringify({
        action: 'publish',
        playlist: { id: pl.id, name: pl.name, description: pl.description, artworkUrl: pl.artworkUrl, tracks: pl.tracks.map(toCloudTrack) },
      }),
    });
  }

  async unpublishPlaylist(playlistId: string): Promise<void> {
    await this.requestJson('/api/share/playlist', { method: 'POST', body: JSON.stringify({ action: 'unpublish', playlistId }) });
  }

  /** Saves a public playlist to your library; returns the new playlist's id and the steal count. */
  async stealPlaylist(publicId: string): Promise<{ vault: VaultState; playlistId: string; steals: number; counted: boolean }> {
    const dto = await this.requestJson<any>('/api/share/playlist', { method: 'POST', body: JSON.stringify({ action: 'steal', publicId }) });
    const tracks: Track[] = (dto.tracks || []).map(fromCloudTrack);
    const now = Date.now();
    const playlistId = `pl_steal_${now}`;
    const arts = Array.from(new Set(tracks.map((t) => t.artworkUrl).filter((x): x is string => Boolean(x))));
    this.store.update((draft) => {
      draft.playlists.unshift({
        id: playlistId,
        name: String(dto.name || 'Stolen playlist'),
        description: `Stolen from ${dto.ownerName || 'a Groove listener'}${dto.description ? ` · ${dto.description}` : ''}`,
        artworkUrl: dto.artworkUrl || arts[0] || null,
        collageArtworkUrls: arts.slice(0, 4),
        isLocal: true,
        isEditable: true,
        tracks,
        createdAt: now,
        updatedAt: now,
        sourceProvider: 'link',
        sourceId: `public:${publicId}`,
      });
    });
    this.scheduleSync();
    return { vault: this.store.getState(), playlistId, steals: Number(dto.steals || 0), counted: Boolean(dto.counted) };
  }

  async getLyricsOffset(videoId: string): Promise<{ offsetMs: number; votes: number } | null> {
    if (!videoId || !this.store.getState().account.token) return null;
    try {
      const res = await this.requestJson<{ offsetMs?: number | null; votes?: number }>(
        `/api/lyrics?videoId=${encodeURIComponent(videoId)}`,
        { method: 'GET' }
      );
      return typeof res?.offsetMs === 'number' ? { offsetMs: res.offsetMs, votes: Number(res.votes || 0) } : null;
    } catch {
      return null;
    }
  }

  /** Shares your timing fix for a song (null withdraws it). Private sessions share nothing. */
  async submitLyricsOffset(videoId: string, offsetMs: number | null): Promise<void> {
    const st = this.store.getState();
    if (!videoId || !st.account.token || st.settings.incognitoModeEnabled) return;
    try {
      await this.requestJson('/api/lyrics', { method: 'POST', body: JSON.stringify({ videoId, offsetMs }) });
    } catch {
      // Best effort: your own fix is already saved and synced with your library.
    }
  }

  async refreshGoogleOAuthToken(refreshToken: string, clientId?: string): Promise<{
    accessToken: string;
    expiresIn: number;
    scope?: string;
  }> {
    return this.requestJson(
      '/api/auth/oauth',
      {
        method: 'POST',
        body: JSON.stringify({
          provider: 'google',
          action: 'refresh',
          refreshToken,
          clientId,
        }),
      },
      false
    );
  }

  async requestPasswordReset(email: string): Promise<{ sent: boolean; message: string }> {
    return this.requestJson(
      '/api/auth/reset',
      {
        method: 'POST',
        body: JSON.stringify({ action: 'request', email }),
      },
      false
    );
  }

  async confirmPasswordReset(email: string, code: string, newPassword: string): Promise<{ reset: boolean; message: string }> {
    return this.requestJson(
      '/api/auth/reset',
      {
        method: 'POST',
        body: JSON.stringify({ action: 'confirm', email, code, newPassword }),
      },
      false
    );
  }

  async register(email: string, password: string, username: string): Promise<VaultState> {
    const state = this.store.getState();
    const res = await this.requestJson<{ token: string; user: CloudUser; activeMessages?: AdminBroadcastMessage[] }>(
      '/api/auth/register',
      {
        method: 'POST',
        body: JSON.stringify({
          email,
          password,
          username,
          avatarIndex: state.account.user?.avatarIndex ?? 0,
          avatarColorArgb: state.account.user?.avatarColorArgb ?? UNCHOSEN_COLOUR,
          deviceId: state.account.deviceId,
        }),
      },
      false
    );
    await this.isolateIfAccountChanged(res.user.id);
    this.upsertSavedAccount(res.token, res.user);
    this.applyIncomingMessages(res?.activeMessages);
    return this.syncBidirectional();
  }

  async login(email: string, password: string): Promise<VaultState> {
    const state = this.store.getState();
    const res = await this.requestJson<{ token: string; user: CloudUser; activeMessages?: AdminBroadcastMessage[] }>(
      '/api/auth/login',
      {
        method: 'POST',
        body: JSON.stringify({
          email,
          password,
          deviceId: state.account.deviceId,
        }),
      },
      false
    );
    await this.isolateIfAccountChanged(res.user.id);
    this.upsertSavedAccount(res.token, res.user);
    this.applyIncomingMessages(res?.activeMessages);
    return this.syncBidirectional();
  }

  async logout(forgetSaved = false): Promise<VaultState> {
    // Anything not uploaded yet goes up first, so signing out never loses a change.
    await Promise.race([this.flushNow(), new Promise((r) => setTimeout(r, 8000))]);
    if (this.syncTimer) {
      clearTimeout(this.syncTimer);
      this.syncTimer = null;
    }
    this.lastUploadAt = 0;
    this.lastPullAt = 0;
    this.syncDirty = false;
    const curUid = this.store.getState().account.user?.id;
    return this.store.update((draft) => {
      draft.account.token = null;
      draft.account.user = null;
      draft.account.lastSyncedAt = 0;
      draft.account.signedOutBecause = null;
      draft.activeMessages = [];
      if (forgetSaved && curUid) {
        draft.savedAccounts = (draft.savedAccounts || []).filter((a) => a.id !== curUid);
        if (draft.lastLibraryOwnerId === curUid) draft.lastLibraryOwnerId = null;
      }
    });
  }

  async switchAccount(targetUserId: string): Promise<VaultState> {
    const state = this.store.getState();
    if (state.account.user?.id === targetUserId && state.account.token) {
      return state;
    }
    const saved = (state.savedAccounts || []).find((a) => a.id === targetUserId);
    if (!saved?.token) {
      throw new Error('Saved credentials expired — please sign in again.');
    }
    const me = await this.requestJson<{ user: CloudUser; activeMessages?: AdminBroadcastMessage[] }>(
      '/api/auth/me',
      {
        method: 'GET',
        headers: {
          ...this.buildHeaders(false),
          Authorization: `Bearer ${saved.token}`,
        },
      },
      false
    );
    await this.isolateIfAccountChanged(me.user.id || targetUserId);
    this.upsertSavedAccount(saved.token, me.user);
    this.applyIncomingMessages(me.activeMessages);
    return this.syncBidirectional();
  }

  async removeSavedAccount(targetUserId: string): Promise<VaultState> {
    const activeUid = this.store.getState().account.user?.id;
    if (activeUid === targetUserId) {
      return this.logout(true);
    }
    return this.store.update((draft) => {
      draft.savedAccounts = (draft.savedAccounts || []).filter((a) => a.id !== targetUserId);
    });
  }

  async dismissMessage(messageId: string): Promise<VaultState> {
    const clean = String(messageId || '').trim();
    const state = this.store.update((draft) => {
      const prev = draft.dismissedMessageIds || [];
      if (clean && !prev.includes(clean)) {
        draft.dismissedMessageIds = [clean, ...prev].slice(0, 100);
      }
    });
    if (clean && state.account.token) {
      await this.requestJson('/api/activity', {
        method: 'POST',
        body: JSON.stringify({
          deviceId: state.account.deviceId,
          events: [
            {
              eventId: `dismiss_${clean}_${Date.now()}`,
              type: 'admin_message_dismiss',
              targetId: clean,
              timestamp: Date.now(),
            },
          ],
        }),
      }).catch(() => {});
    }
    return this.store.getState();
  }

  async deleteAccount(): Promise<VaultState> {
    const curUid = this.store.getState().account.user?.id;
    await this.requestJson('/api/auth/me', { method: 'DELETE' });
    if (this.syncTimer) {
      clearTimeout(this.syncTimer);
      this.syncTimer = null;
    }
    this.lastUploadAt = 0;
    this.lastPullAt = 0;
    this.syncDirty = false;
    return this.store.update((draft) => {
      draft.account.token = null;
      draft.account.user = null;
      draft.account.lastSyncedAt = 0;
      if (curUid) {
        draft.savedAccounts = (draft.savedAccounts || []).filter((a) => a.id !== curUid);
      }
      draft.lastLibraryOwnerId = null;
      draft.syncMark = null;
      draft.savedAlbums = [];
      draft.folders = [];
      draft.pendingOutbox = [];
      draft.playbackSnapshot = null;
      draft.playlists = [];
      draft.likedTracks = [];
      draft.dislikedTracks = [];
      draft.listeningHistory = [];
      draft.recentSearches = [];
      draft.trackMemories = {};
      draft.activeMessages = [];
      draft.dismissedMessageIds = [];
    });
  }

  async updateProfile(patch: {
    username?: string;
    avatarIndex?: number;
    avatarColorArgb?: number;
  }): Promise<VaultState> {
    const cur = this.store.getState();
    if (!cur.account.token) {
      // Update offline profile representation locally
      return this.store.update((draft) => {
        draft.account.user = {
          id: draft.account.deviceId,
          email: '',
          username: patch.username?.trim() || draft.account.user?.username || 'Windows Listener',
          avatarIndex: patch.avatarIndex ?? draft.account.user?.avatarIndex ?? 0,
          avatarColorArgb: patch.avatarColorArgb ?? draft.account.user?.avatarColorArgb ?? UNCHOSEN_COLOUR,
        };
      });
    }
    const res = await this.requestJson<{ user: CloudUser }>('/api/auth/me', {
      method: 'PUT',
      body: JSON.stringify(patch),
    });
    const next = this.store.update((draft) => {
      draft.account.user = res.user;
      draft.profileUpdatedAt = Date.now();
      draft.savedAccounts = (draft.savedAccounts || []).map((a) => (a.id === res.user.id ? { ...a, username: res.user.username, avatarIndex: res.user.avatarIndex, avatarColorArgb: res.user.avatarColorArgb } : a));
    });
    return next;
  }

  async flushActivityOutbox(): Promise<void> {
    const state = this.store.getState();
    if (!state.account.token) {
      if (state.pendingOutbox.length) {
        this.store.update((draft) => {
          draft.pendingOutbox = [];
        });
      }
      return;
    }
    if (!state.pendingOutbox.length) return;

    // Replay any queued failed /api/history plays first
    const playRetries = state.pendingOutbox.filter((e) => e.type === 'RETRY_PLAY');
    const activityEvents = state.pendingOutbox.filter((e) => e.type !== 'RETRY_PLAY');
    const ackedIds = new Set<string>();

    if (playRetries.length) {
      const batch = playRetries.slice(0, 100);
      const plays = batch.map((p) => {
        try {
          return JSON.parse(p.metadata?.payloadJson || 'null');
        } catch {
          return null;
        }
      }).filter(Boolean);
      try {
        if (plays.length) await this.requestJson('/api/history', { method: 'POST', body: JSON.stringify({ plays }) });
        batch.forEach((p) => ackedIds.add(p.eventId));
      } catch {
        // Offline: they wait for the next time.
      }
    }

    if (activityEvents.length > 0) {
      const batch = activityEvents.slice(0, 40);
      try {
        const resp = await this.requestJson<{
          acknowledgedIds?: string[];
          activeMessages?: AdminBroadcastMessage[];
        }>('/api/activity', {
          method: 'POST',
          body: JSON.stringify({
            events: batch,
            deviceId: state.account.deviceId,
          }),
        });
        if (Array.isArray(resp?.activeMessages)) {
          this.applyIncomingMessages(resp.activeMessages);
        }
        for (const id of resp.acknowledgedIds || batch.map((e) => e.eventId)) {
          ackedIds.add(id);
        }
      } catch {
        // Keep in outbox
      }
    }

    if (ackedIds.size > 0) {
      this.store.update((draft) => {
        draft.pendingOutbox = draft.pendingOutbox.filter((e) => !ackedIds.has(e.eventId));
      });
    }
  }

  async recordPlayEvent(
    record: PlayHistoryRecord,
    completed: boolean,
    _context?: string,
    _track?: Track
  ): Promise<void> {
    if (!this.store.getState().account.token) return;
    const payload = JSON.stringify({
      playSessionId: record.playSessionId,
      trackId: record.trackId,
      title: record.title,
      artist: record.artist,
      album: record.album || null,
      durationMs: record.durationMs || 0,
      artworkUrl: record.artworkUrl && record.artworkUrl.startsWith('http') ? record.artworkUrl : null,
      sourceType: record.sourceType,
      completed,
      durationPlayedMs: record.durationPlayedMs,
      playedAt: record.playedAt,
    });

    try {
      await this.requestJson('/api/history', {
        method: 'POST',
        body: payload,
      });
    } catch {
      // Queue into persistent outbox for retry when connection returns
      const retryEvt: PendingActivityEvent = {
        eventId: `play_retry_${record.playSessionId}`,
        type: 'RETRY_PLAY',
        targetId: record.trackId,
        targetTitle: record.title,
        targetSubtitle: record.artist,
        numericValue: record.durationPlayedMs,
        metadata: { payloadJson: payload },
        timestamp: Date.now(),
      };
      this.store.update((draft) => {
        draft.pendingOutbox = [
          ...draft.pendingOutbox.filter((e) => e.eventId !== retryEvt.eventId),
          retryEvt,
        ].slice(-200);
      });
    }
  }

  // Sync traffic: the server says "unchanged" when nothing changed since our last sync, and an upload
  // is sent only when the library itself changed (store.syncMark remembers both between starts).
  async syncBidirectional(): Promise<VaultState> {
    if (!this.store.getState().account.token) return this.store.getState();
    if (this.syncInFlight) return this.syncInFlight;
    this.syncInFlight = this.runSyncBidirectional().finally(() => {
      this.syncInFlight = null;
    });
    return this.syncInFlight;
  }

  private async runSyncBidirectional(): Promise<VaultState> {
    this.lastPullAt = Date.now();
    this.lastUploadAt = Date.now();
    this.syncDirty = false;
    await this.flushActivityOutbox();
    const local = this.store.getState();
    const userId = local.account.user?.id || '';
    const mark = local.syncMark && local.syncMark.userId === userId ? local.syncMark : { userId, updatedAt: 0, hash: '' };
    try {
      const since = mark.updatedAt ? `?since=${mark.updatedAt}` : '';
      const fetched = await this.requestJson<any>(`/api/sync/state${since}`, { method: 'GET' });
      const unchanged = Boolean(fetched?.unchanged);
      // Merging with an empty library changes nothing, so "unchanged" just keeps ours.
      const remote = unchanged ? { activeMessages: fetched?.activeMessages } : fetched;
      let remoteAt = unchanged ? mark.updatedAt : Number(fetched?.updatedAt) || 0;
      this.applyIncomingMessages(remote?.activeMessages);

      const deletedPlMap = new Map<string, number>();
      for (const t of local.deletedPlaylistIds || []) deletedPlMap.set(t.id, t.deletedAt);
      for (const t of remote?.deletedPlaylistIds || []) {
        const prev = deletedPlMap.get(t.id) || 0;
        if (Number(t.deletedAt || 0) > prev) deletedPlMap.set(t.id, Number(t.deletedAt));
      }

      const unlikedMap = new Map<string, number>();
      for (const t of local.unlikedTrackIds || []) unlikedMap.set(t.id, t.deletedAt);
      for (const t of remote?.unlikedTrackIds || []) {
        const prev = unlikedMap.get(t.id) || 0;
        if (Number(t.deletedAt || 0) > prev) unlikedMap.set(t.id, Number(t.deletedAt));
      }

      const undislikedMap = new Map<string, number>();
      for (const t of local.undislikedTrackIds || []) undislikedMap.set(t.id, t.deletedAt);
      for (const t of remote?.undislikedTrackIds || []) {
        const prev = undislikedMap.get(t.id) || 0;
        if (Number(t.deletedAt || 0) > prev) undislikedMap.set(t.id, Number(t.deletedAt));
      }

      // Files on this PC are known by id; their path never leaves it, so put it back after merging.
      const paths = new Map<string, Track>();
      for (const t of [...local.localTracks, ...local.likedTracks, ...local.playlists.flatMap((p) => p.tracks)]) if (t.sourceType === 'LOCAL' && t.localPath) paths.set(t.id, t);
      const here = (t: Track): Track => (t.sourceType === 'LOCAL' && !t.localPath && paths.has(t.id) ? { ...t, localPath: paths.get(t.id)!.localPath, artworkUrl: t.artworkUrl || paths.get(t.id)!.artworkUrl } : t);

      // Merge Playlists non-destructively (never shrink unless tombstoned)
      const plMap = new Map<string, Playlist>();
      for (const rp of remote?.playlists || []) {
        const pl = fromCloudPlaylist(rp);
        if ((deletedPlMap.get(pl.id) || 0) < pl.updatedAt) plMap.set(pl.id, pl);
      }
      for (const lp of local.playlists) {
        if ((deletedPlMap.get(lp.id) || 0) >= lp.updatedAt) continue;
        const existing = plMap.get(lp.id);
        plMap.set(lp.id, existing ? mergePlaylistPairDesktop(existing, lp) : lp);
      }
      const mergedPlaylists = Array.from(plMap.values())
        .map((p) => ({ ...p, tracks: p.tracks.map(here) }))
        .sort((a, b) => b.updatedAt - a.updatedAt);

      // Merge Liked & Disliked Tracks mutually exclusively by timestamp
      const likedMap = new Map<string, Track>();
      for (const rt of remote?.likedTracks || []) {
        const tr = { ...fromCloudTrack(rt), isLiked: true, isDisliked: false };
        if (tr.id && (unlikedMap.get(tr.id) || 0) < (tr.addedAt || 0)) likedMap.set(tr.id, tr);
      }
      for (const lt of local.likedTracks) {
        if ((unlikedMap.get(lt.id) || 0) >= (lt.addedAt || 0)) continue;
        const existing = likedMap.get(lt.id);
        if (!existing || lt.addedAt >= existing.addedAt) likedMap.set(lt.id, { ...lt, isLiked: true, isDisliked: false });
      }

      const dislikedMap = new Map<string, Track>();
      for (const rt of remote?.dislikedTracks || []) {
        const tr = { ...fromCloudTrack(rt), isDisliked: true, isLiked: false };
        const ts = tr.dislikedAt || tr.addedAt || 0;
        if (tr.id && (undislikedMap.get(tr.id) || 0) < ts) dislikedMap.set(tr.id, { ...tr, dislikedAt: ts });
      }
      for (const dt of local.dislikedTracks || []) {
        const ts = dt.dislikedAt || dt.addedAt || 0;
        if ((undislikedMap.get(dt.id) || 0) >= ts) continue;
        const existing = dislikedMap.get(dt.id);
        if (!existing || ts >= (existing.dislikedAt || existing.addedAt || 0)) {
          dislikedMap.set(dt.id, { ...dt, isDisliked: true, isLiked: false, dislikedAt: ts });
        }
      }

      for (const id of new Set([...likedMap.keys(), ...dislikedMap.keys()])) {
        const l = likedMap.get(id);
        const d = dislikedMap.get(id);
        if (l && d) {
          if ((d.dislikedAt || d.addedAt || 0) >= (l.addedAt || 0)) {
            likedMap.delete(id);
          } else {
            dislikedMap.delete(id);
          }
        }
      }

      const mergedLiked = Array.from(likedMap.values()).map(here).sort((a, b) => b.addedAt - a.addedAt);
      const mergedDisliked = Array.from(dislikedMap.values()).sort(
        (a, b) => (b.dislikedAt || b.addedAt) - (a.dislikedAt || a.addedAt)
      );

      // Merge Searches
      const searchesClearedAt = Math.max(Number(local.searchesClearedAt || 0), Number(remote?.searchesClearedAt || 0));
      const removedSearches = joinTombs(local.removedSearches, remote?.removedSearches);
      const forgottenMemories = joinTombs(local.forgottenMemories, remote?.forgottenMemories);
      const unsavedAlbums = joinTombs(local.unsavedAlbumIds, remote?.unsavedAlbumIds);
      const deletedFolders = joinTombs(local.deletedFolderIds, remote?.deletedFolderIds);
      const searchMap = new Map<string, number>();
      for (const s of [...(remote?.recentSearches || []), ...local.recentSearches]) {
        const q = String(s.query || '').trim();
        const at = Number(s.searchedAt || 0);
        if (!q || at <= searchesClearedAt || (removedSearches.get(q) || 0) >= Math.max(1, at)) continue;
        searchMap.set(q, Math.max(searchMap.get(q) || 0, at));
      }
      const mergedSearches = Array.from(searchMap.entries())
        .map(([query, searchedAt]) => ({ query, searchedAt }))
        .sort((a, b) => b.searchedAt - a.searchedAt)
        .slice(0, 60);

      // Merge Play History
      const historyMap = new Map<string, PlayHistoryRecord>();
      for (const h of remote?.listeningHistory || []) {
        const key = h.playSessionId || `${h.trackId}_${h.playedAt}`;
        historyMap.set(key, {
          playSessionId: key,
          trackId: String(h.trackId),
          title: String(h.title || 'Unknown'),
          artist: String(h.artist || 'Unknown'),
          album: h.album || null,
          artworkUrl: h.artworkUrl || null,
          durationMs: Number(h.durationMs || 0),
          sourceType: h.sourceType === 'LOCAL' ? 'LOCAL' : 'STREAM',
          playedAt: Number(h.playedAt || 0),
          durationPlayedMs: Number(h.durationPlayedMs || 0),
        });
      }
      for (const lh of local.listeningHistory) {
        const existing = historyMap.get(lh.playSessionId);
        if (!existing || lh.durationPlayedMs > existing.durationPlayedMs) {
          historyMap.set(lh.playSessionId, lh);
        }
      }
      const mergedHistory = Array.from(historyMap.values())
        .sort((a, b) => b.playedAt - a.playedAt)
        .slice(0, 250);

      // Merge Track Memories by newest updatedAt timestamp
      const mergedMemories: Record<string, TrackMemory> = { ...local.trackMemories };
      for (const rm of remote?.trackMemories || []) {
        if (!rm?.trackId) continue;
        if ((forgottenMemories.get(String(rm.trackId)) || 0) >= Math.max(1, Number(rm.updatedAt || 0))) continue;
        const cur = mergedMemories[rm.trackId];
        if (!cur || Number(rm.updatedAt || 0) > Number(cur.updatedAt || 0)) {
          mergedMemories[rm.trackId] = {
            trackId: String(rm.trackId),
            speed: Number(rm.speed || 1.0),
            pitch: Number(rm.pitch || 1.0),
            eqPresetName: rm.eqPresetName || null,
            lyricsOffsetMs: Number.isFinite(rm.lyricsOffsetMs) ? Number(rm.lyricsOffsetMs) : cur?.lyricsOffsetMs ?? null,
            updatedAt: Number(rm.updatedAt || Date.now()),
          };
        }
      }

      for (const [id, at] of forgottenMemories) if (mergedMemories[id] && Number(mergedMemories[id].updatedAt || 0) <= at) delete mergedMemories[id];

      // Settings and the profile carry the time someone changed them: the newest choice wins, whichever
      // device it was made on. (Libraries from before that go by which side was saved last.)
      const newer = (theirs: unknown, mine: unknown) => (Number(theirs || 0) || Number(mine || 0) ? Number(theirs || 0) > Number(mine || 0) : Number(remote?.updatedAt || 0) > local.vaultUpdatedAt);
      const settingsNewer = !unchanged && newer(remote?.settingsUpdatedAt, local.settingsUpdatedAt);
      const profileNewer = !unchanged && newer(remote?.profileUpdatedAt, local.profileUpdatedAt);

      const mergedState = this.store.update((draft) => {
        draft.playlists = mergedPlaylists;
        draft.deletedPlaylistIds = Array.from(deletedPlMap.entries()).map(([id, deletedAt]) => ({ id, deletedAt }));
        draft.likedTracks = mergedLiked;
        draft.unlikedTrackIds = Array.from(unlikedMap.entries()).map(([id, deletedAt]) => ({ id, deletedAt }));
        draft.dislikedTracks = mergedDisliked;
        draft.undislikedTrackIds = Array.from(undislikedMap.entries()).map(([id, deletedAt]) => ({ id, deletedAt }));
        draft.recentSearches = mergedSearches;
        draft.listeningHistory = mergedHistory;
        draft.trackMemories = mergedMemories;
        draft.account.lastSyncedAt = Date.now();
        draft.searchesClearedAt = searchesClearedAt;
        draft.removedSearches = tombList(removedSearches);
        draft.forgottenMemories = tombList(forgottenMemories);
        draft.savedAlbums = joinById(remote?.savedAlbums, local.savedAlbums, unsavedAlbums).sort((a, b) => b.addedAt - a.addedAt);
        draft.unsavedAlbumIds = tombList(unsavedAlbums);
        draft.folders = joinById(remote?.folders, local.folders, deletedFolders).sort((a, b) => a.name.localeCompare(b.name));
        draft.deletedFolderIds = tombList(deletedFolders);

        if (remote?.profile && draft.account.user && profileNewer) {
          draft.profileUpdatedAt = Number(remote.profileUpdatedAt || 0);
          draft.account.user = {
            ...draft.account.user,
            username: remote.profile.username || draft.account.user.username,
            avatarIndex: Number.isFinite(remote.profile.avatarIndex)
              ? Number(remote.profile.avatarIndex)
              : draft.account.user.avatarIndex,
            avatarColorArgb: Number.isFinite(remote.profile.avatarColorArgb)
              ? Number(remote.profile.avatarColorArgb)
              : draft.account.user.avatarColorArgb,
          };
        }

        if (remote?.settings && settingsNewer) {
          const rs = remote.settings;
          draft.settingsUpdatedAt = Number(remote.settingsUpdatedAt || 0);
          draft.settings = {
            ...draft.settings,
            crossfadeSeconds: Number.isFinite(rs.crossfadeSeconds) ? Number(rs.crossfadeSeconds) : draft.settings.crossfadeSeconds,
            qualityPreference: rs.qualityPreference || draft.settings.qualityPreference,
            autoRadioEnabled: typeof rs.autoRadioEnabled === 'boolean' ? rs.autoRadioEnabled : draft.settings.autoRadioEnabled,
            smartQueueEnabled: typeof rs.smartQueueEnabled === 'boolean' ? rs.smartQueueEnabled : draft.settings.smartQueueEnabled,
            sponsorBlockEnabled: typeof rs.sponsorBlockEnabled === 'boolean' ? rs.sponsorBlockEnabled : draft.settings.sponsorBlockEnabled,
            skipSilenceEnabled: typeof rs.skipSilenceEnabled === 'boolean' ? rs.skipSilenceEnabled : draft.settings.skipSilenceEnabled,
            autoCacheLikedWifi: typeof rs.autoCacheLikedWifi === 'boolean' ? rs.autoCacheLikedWifi : draft.settings.autoCacheLikedWifi,
            autoCacheRepeatWifi: typeof rs.autoCacheRepeatWifi === 'boolean' ? rs.autoCacheRepeatWifi : draft.settings.autoCacheRepeatWifi,
            liveVisualizerEnabled: typeof rs.liveVisualizerEnabled === 'boolean' ? rs.liveVisualizerEnabled : draft.settings.liveVisualizerEnabled,
            gaplessEnabled: typeof rs.gaplessEnabled === 'boolean' ? rs.gaplessEnabled : draft.settings.gaplessEnabled,
            vinylModePreferred: typeof rs.vinylModePreferred === 'boolean' ? rs.vinylModePreferred : draft.settings.vinylModePreferred,
            region: typeof rs.region === 'string' ? rs.region : draft.settings.region,
            preferAlbumAudio: typeof rs.preferAlbumAudio === 'boolean' ? rs.preferAlbumAudio : draft.settings.preferAlbumAudio,
            aiEnabled: typeof rs.aiEnabled === 'boolean' ? rs.aiEnabled : draft.settings.aiEnabled,
            perTrackMemoryEnabled: typeof rs.perTrackMemoryEnabled === 'boolean' ? rs.perTrackMemoryEnabled : draft.settings.perTrackMemoryEnabled,
            sleepFadeSeconds: Number.isFinite(rs.sleepFadeSeconds) ? Number(rs.sleepFadeSeconds) : draft.settings.sleepFadeSeconds,
            themePack:
              draft.themeUserChosen || rs.themePack === 'MONOCHROME_INK'
                ? rs.themePack || draft.settings.themePack
                : draft.settings.themePack,
            deviceEqProfiles: rs.deviceEqProfiles || draft.settings.deviceEqProfiles,
            audioFx: {
              ...draft.settings.audioFx,
              eqEnabled: typeof rs.eqEnabled === 'boolean' ? rs.eqEnabled : draft.settings.audioFx.eqEnabled,
              eqPreset: rs.eqPreset || draft.settings.audioFx.eqPreset,
              tenBandEq: Array.isArray(rs.tenBandEq) && rs.tenBandEq.length === 10 ? rs.tenBandEq : draft.settings.audioFx.tenBandEq,
              bassBoostPercent: Number.isFinite(rs.bassBoostStrength) ? Math.round(Number(rs.bassBoostStrength) / 10) : draft.settings.audioFx.bassBoostPercent,
              reverbPreset: safeReverb(rs.reverbPreset ?? draft.settings.audioFx.reverbPreset),
              loudnessNormalize: typeof rs.loudnessNormalize === 'boolean' ? rs.loudnessNormalize : draft.settings.audioFx.loudnessNormalize,
              vocalReduceEnabled: typeof rs.vocalReduceEnabled === 'boolean' ? rs.vocalReduceEnabled : draft.settings.audioFx.vocalReduceEnabled,
              spatialOrbitEnabled: typeof rs.spatialOrbitEnabled === 'boolean' ? rs.spatialOrbitEnabled : draft.settings.audioFx.spatialOrbitEnabled,
              spatialOrbitRateHz: Number.isFinite(rs.spatialOrbitRateHz) ? Number(rs.spatialOrbitRateHz) : draft.settings.audioFx.spatialOrbitRateHz,
              stereoWidth: Number.isFinite(rs.stereoWidth) ? Number(rs.stereoWidth) : draft.settings.audioFx.stereoWidth,
              ambientSoundscape: safeSoundscape(rs.ambientSoundscape ?? draft.settings.audioFx.ambientSoundscape),
              ambientVolume: Number.isFinite(rs.ambientVolume) ? Number(rs.ambientVolume) : draft.settings.audioFx.ambientVolume,
              matchedHeadphoneName: rs.matchedHeadphoneName ?? draft.settings.audioFx.matchedHeadphoneName,
            },
          };
        }
      });


      const totalListeningMs = mergedState.listeningHistory.reduce((acc, h) => acc + (h.durationPlayedMs || 0), 0);

      const pushBody = {
          playlists: mergedState.playlists.map((pl) => ({
            id: pl.id,
            name: pl.name,
            description: pl.description ?? null,
            artworkUrl: sharedArt(pl.artworkUrl),
            tracks: pl.tracks.map(toCloudTrack),
            createdAt: pl.createdAt,
            updatedAt: pl.updatedAt,
            sourceProvider: pl.sourceProvider ?? null,
            sourceId: pl.sourceId ?? null,
            sourceUrl: pl.sourceUrl ?? null,
            lastSyncedAt: pl.lastSyncedAt ?? 0,
            removedTrackIds: pl.removedTrackIds ?? [],
          })),
          deletedPlaylistIds: mergedState.deletedPlaylistIds,
          likedTracks: mergedState.likedTracks.map(toCloudTrack),
          unlikedTrackIds: mergedState.unlikedTrackIds,
          dislikedTracks: (mergedState.dislikedTracks || []).map(toCloudTrack),
          undislikedTrackIds: mergedState.undislikedTrackIds || [],
          // Per-device lists and the flat catalog stay on this PC (nothing reads them back).
          downloadedTracks: [],
          localTracks: [],
          tracks: [],
          recentSearches: mergedState.recentSearches,
          listeningHistory: mergedState.listeningHistory,
          trackMemories: Object.values(mergedState.trackMemories),
          playbackSnapshot: null,
          listeningStatsSummary: {
            totalPlays: mergedState.listeningHistory.length,
            totalListeningMs,
            likedCount: mergedState.likedTracks.length,
            playlistCount: mergedState.playlists.length,
            localTrackCount: mergedState.localTracks.length,
            downloadedCount: mergedState.downloadedTracks.length,
          },
          searchesClearedAt: mergedState.searchesClearedAt || 0,
          removedSearches: mergedState.removedSearches || [],
          forgottenMemories: mergedState.forgottenMemories || [],
          savedAlbums: mergedState.savedAlbums || [],
          unsavedAlbumIds: mergedState.unsavedAlbumIds || [],
          folders: mergedState.folders || [],
          deletedFolderIds: mergedState.deletedFolderIds || [],
          settingsUpdatedAt: mergedState.settingsUpdatedAt || 0,
          profileUpdatedAt: mergedState.profileUpdatedAt || 0,
          profile: mergedState.account.user
            ? {
                username: mergedState.account.user.username,
                avatarIndex: mergedState.account.user.avatarIndex,
                avatarColorArgb: mergedState.account.user.avatarColorArgb,
              }
            : null,
          settings: {
            crossfadeSeconds: mergedState.settings.crossfadeSeconds,
            qualityPreference: mergedState.settings.qualityPreference,
            autoRadioEnabled: mergedState.settings.autoRadioEnabled,
            smartQueueEnabled: mergedState.settings.smartQueueEnabled,
            sponsorBlockEnabled: mergedState.settings.sponsorBlockEnabled,
            skipSilenceEnabled: mergedState.settings.skipSilenceEnabled,
            autoCacheLikedWifi: mergedState.settings.autoCacheLikedWifi,
            autoCacheRepeatWifi: mergedState.settings.autoCacheRepeatWifi,
            liveVisualizerEnabled: mergedState.settings.liveVisualizerEnabled,
            gaplessEnabled: mergedState.settings.gaplessEnabled,
            vinylModePreferred: mergedState.settings.vinylModePreferred,
            region: mergedState.settings.region || '',
            preferAlbumAudio: mergedState.settings.preferAlbumAudio !== false,
            aiEnabled: mergedState.settings.aiEnabled !== false,
            perTrackMemoryEnabled: mergedState.settings.perTrackMemoryEnabled,
            sleepFadeSeconds: mergedState.settings.sleepFadeSeconds,
            ambientSoundscape: mergedState.settings.audioFx.ambientSoundscape,
            ambientVolume: mergedState.settings.audioFx.ambientVolume,
            themePack: mergedState.settings.themePack,
            appIconStyle: 'EMERALD',
            deviceEqProfiles: mergedState.settings.deviceEqProfiles,
            eqEnabled: mergedState.settings.audioFx.eqEnabled,
            eqPreset: mergedState.settings.audioFx.eqPreset,
            tenBandEq: mergedState.settings.audioFx.tenBandEq,
            bassBoostStrength: mergedState.settings.audioFx.bassBoostPercent * 10,
            reverbPreset: mergedState.settings.audioFx.reverbPreset,
            loudnessNormalize: mergedState.settings.audioFx.loudnessNormalize,
            vocalReduceEnabled: mergedState.settings.audioFx.vocalReduceEnabled,
            spatialOrbitEnabled: mergedState.settings.audioFx.spatialOrbitEnabled,
            spatialOrbitRateHz: mergedState.settings.audioFx.spatialOrbitRateHz,
            stereoWidth: mergedState.settings.audioFx.stereoWidth,
            matchedHeadphoneName: mergedState.settings.audioFx.matchedHeadphoneName ?? null,
          },
          updatedAt: mergedState.vaultUpdatedAt,
      };
      // Two uploads are the same when the library is: times and play counts move on by themselves.
      const { updatedAt: _at, listeningHistory: _plays, listeningStatsSummary: _stats, ...library } = pushBody;
      const hash = crypto.createHash('sha1').update(JSON.stringify(library)).digest('hex');
      const settle = () =>
        this.store.update((draft) => {
          draft.syncMark = { userId, updatedAt: remoteAt, hash };
        });
      if (hash === mark.hash) return settle(); // nothing of ours is new
      const pushed = await this.requestJson<any>('/api/sync/state', { method: 'PUT', body: JSON.stringify(pushBody) });
      // Another device may have saved something between our two requests: then fetch once more next time.
      if (Number(pushed?.updatedAt)) remoteAt = Number(pushed.updatedAt);
      return settle();
    } catch {
      // Try again with the next batch.
      this.syncDirty = true;
      return this.store.getState();
    }
  }

  /** Everything so far, or one year with its months, hours and days. */
  async fetchWrappedStats(year?: number): Promise<WrappedStats> {
    try {
      return await this.requestJson<WrappedStats>(year ? `/api/history?year=${year}&tz=${-new Date().getTimezoneOffset()}` : '/api/history', { method: 'GET' });
    } catch {
      const hist = this.store.getState().listeningHistory.filter((h) => !year || new Date(h.playedAt).getFullYear() === year);
      let totalMs = 0;
      const artistMap = new Map<string, { artist: string; plays: number; listeningMs: number }>();
      const trackMap = new Map<string, any>();
      for (const h of hist) {
        totalMs += h.durationPlayedMs || 0;
        const a = artistMap.get(h.artist) || { artist: h.artist, plays: 0, listeningMs: 0 };
        a.plays += 1;
        a.listeningMs += h.durationPlayedMs || 0;
        artistMap.set(h.artist, a);

        const t = trackMap.get(h.trackId) || {
          trackId: h.trackId,
          title: h.title,
          artist: h.artist,
          artworkUrl: h.artworkUrl || null,
          plays: 0,
          listeningMs: 0,
        };
        t.plays += 1;
        t.listeningMs += h.durationPlayedMs || 0;
        trackMap.set(h.trackId, t);
      }
      return {
        totalPlays: hist.length,
        totalListeningMs: totalMs,
        totalListeningMinutes: Math.round(totalMs / 60000),
        topArtists: Array.from(artistMap.values()).sort((a, b) => b.plays - a.plays).slice(0, 8),
        topTracks: Array.from(trackMap.values()).sort((a, b) => b.plays - a.plays).slice(0, 8),
        artistCount: artistMap.size,
        byMonth: hist.reduce((m, h) => ((m[new Date(h.playedAt).getMonth()] += h.durationPlayedMs || 0), m), new Array(12).fill(0) as number[]),
        byHour: hist.reduce((m, h) => ((m[new Date(h.playedAt).getHours()] += h.durationPlayedMs || 0), m), new Array(24).fill(0) as number[]),
      };
    }
  }

  async createSharePlaylist(playlist: Playlist, ownerName: string): Promise<{ shareCode: string; shareUrl: string }> {
    const res = await this.requestJson<any>('/api/share/playlist', {
      method: 'POST',
      body: JSON.stringify({
        name: playlist.name,
        description: playlist.description || null,
        ownerName,
        artworkUrl: sharedArt(playlist.artworkUrl),
        collaborative: true,
        tracks: playlist.tracks.map(toCloudTrack),
      }),
    });
    return { shareCode: res.shareCode, shareUrl: res.shareUrl };
  }

  async getSharedPlaylist(code: string): Promise<SharedPlaylistData> {
    const dto = await this.requestJson<any>(`/api/share/playlist?code=${encodeURIComponent(code.trim())}`, { method: 'GET' }, false);
    return {
      shareCode: dto.shareCode,
      name: dto.name,
      description: dto.description || null,
      ownerName: dto.ownerName || 'Groove Listener',
      collaborative: dto.collaborative !== false,
      contributors: Array.isArray(dto.contributors) ? dto.contributors : [],
      artworkUrl: dto.artworkUrl || null,
      tracks: Array.isArray(dto.tracks) ? dto.tracks.map(fromCloudTrack) : [],
    };
  }

  async contributeToSharedPlaylist(code: string, track: Track, contributorName: string): Promise<SharedPlaylistData> {
    const dto = await this.requestJson<any>('/api/share/playlist', {
      method: 'PUT',
      body: JSON.stringify({ code: code.trim(), track: toCloudTrack(track), contributorName }),
    });
    return {
      shareCode: dto.shareCode,
      name: dto.name,
      description: dto.description || null,
      ownerName: dto.ownerName || 'Groove Listener',
      collaborative: dto.collaborative !== false,
      contributors: Array.isArray(dto.contributors) ? dto.contributors : [],
      artworkUrl: dto.artworkUrl || null,
      tracks: Array.isArray(dto.tracks) ? dto.tracks.map(fromCloudTrack) : [],
    };
  }

  async refreshSession(): Promise<VaultState> {
    const state = this.store.getState();
    if (!state.account.token) return state;
    try {
      const me = await this.requestJson<{ user: CloudUser; activeMessages?: AdminBroadcastMessage[] }>('/api/auth/me', { method: 'GET' });
      this.applyIncomingMessages(me?.activeMessages);
      return this.store.update((draft) => {
        if (me?.user) {
          draft.account.user = me.user;
          draft.savedAccounts = (draft.savedAccounts || []).map((a) =>
            a.id === me.user.id
              ? {
                  ...a,
                  email: me.user.email,
                  username: me.user.username,
                  avatarIndex: me.user.avatarIndex,
                  avatarColorArgb: me.user.avatarColorArgb,
                  isAdmin: Boolean(me.user.isAdmin),
                }
              : a
          );
        }
      });
    } catch {
      return this.store.getState();
    }
  }

  async sendPresence(track: Track | null, isPlaying: boolean, left?: { positionMs: number; queue: Track[] }): Promise<VaultState> {
    const state = this.store.getState();
    if (!state.account.token) return state;
    if (state.settings.incognitoModeEnabled) {
      const resp = await this.requestJson<{ activeMessages?: AdminBroadcastMessage[] }>('/api/activity', {
        method: 'POST',
        body: JSON.stringify({
          deviceId: state.account.deviceId,
          events: [
            {
              eventId: `hb_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`,
              type: 'playback_heartbeat',
              metadata: { isPlaying: 'false' },
              timestamp: Date.now(),
            },
          ],
        }),
      }).catch(() => null);
      if (Array.isArray(resp?.activeMessages)) {
        this.applyIncomingMessages(resp.activeMessages);
      }
      return this.store.getState();
    }
    const resp = await this.requestJson<{ activeMessages?: AdminBroadcastMessage[] }>('/api/activity', {
      method: 'POST',
      body: JSON.stringify({
        deviceId: state.account.deviceId,
        events: [
          {
            eventId: `hb_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`,
            type: 'playback_heartbeat',
            targetId: track?.id || null,
            targetTitle: track?.title || null,
            targetSubtitle: track?.artist || null,
            numericValue: track?.durationMs || 0,
            metadata: { isPlaying: isPlaying ? 'true' : 'false' },
            timestamp: Date.now(),
          },
        ],
        ...(track && left && track.sourceType === 'STREAM' ? { handoff: { track: toCloudTrack(track), positionMs: Math.round(left.positionMs), queue: left.queue.slice(0, 60).map(toCloudTrack) } } : {}),
      }),
    }).catch(() => null);
    if (Array.isArray(resp?.activeMessages)) {
      this.applyIncomingMessages(resp.activeMessages);
    }
    return this.store.getState();
  }

  async fetchAdminOverview(): Promise<AdminOverviewResponse> {
    return this.requestJson<AdminOverviewResponse>('/api/admin', {
      method: 'GET',
      cache: 'no-store',
    });
  }

  async fetchAdminUserDetail(userId: string): Promise<AdminUserDetailResponse> {
    return this.requestJson<AdminUserDetailResponse>(
      `/api/admin?userId=${encodeURIComponent(userId)}`,
      {
        method: 'GET',
        cache: 'no-store',
      }
    );
  }

  async adminCreateMessage(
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
    bodyArg?: string,
    severityArg = 'info'
  ): Promise<AdminBroadcastMessage[]> {
    const payload =
      typeof payloadOrTitle === 'object' && payloadOrTitle !== null
        ? payloadOrTitle
        : { title: payloadOrTitle, body: bodyArg || '', severity: severityArg };
    const cleanTargetId = payload.targetUserId?.trim() || null;
    const cleanTargetEmail = payload.targetEmail?.trim() || null;
    const cleanTargetHandle = payload.targetHandle?.trim() || null;
    await this.requestJson('/api/admin', {
      method: 'POST',
      body: JSON.stringify({
        action: 'create',
        title: (payload.title || '').trim() || (cleanTargetId || cleanTargetEmail || cleanTargetHandle ? 'Personal Message' : 'Groove Studio'),
        body: (payload.body || '').trim(),
        severity: String(payload.severity || 'info').toLowerCase(),
        targetPlatform: 'all',
        targetUserId: cleanTargetId,
        targetEmail: cleanTargetEmail,
        targetHandle: cleanTargetHandle,
        dismissible: payload.dismissible !== false,
      }),
    });
    const overview = await this.fetchAdminOverview();
    const list = Array.isArray(overview?.messages) ? overview.messages : [];
    await this.refreshSession().catch(() => {});
    return list;
  }

  async adminToggleMessage(messageId: string, active: boolean): Promise<AdminBroadcastMessage[]> {
    await this.requestJson('/api/admin', {
      method: 'POST',
      body: JSON.stringify({
        action: 'toggle',
        messageId: messageId.trim(),
        active: Boolean(active),
      }),
    });
    const overview = await this.fetchAdminOverview();
    const list = Array.isArray(overview?.messages) ? overview.messages : [];
    await this.refreshSession().catch(() => {});
    return list;
  }

  async adminDeleteMessage(messageId: string): Promise<AdminBroadcastMessage[]> {
    await this.requestJson(
      `/api/admin?messageId=${encodeURIComponent(messageId.trim())}`,
      { method: 'DELETE' }
    );
    const overview = await this.fetchAdminOverview();
    const list = Array.isArray(overview?.messages) ? overview.messages : [];
    await this.refreshSession().catch(() => {});
    return list;
  }

  exportBackupToFile(destPath: string): void {
    const s = this.store.getState();
    const backup = {
      format: 'groove-backup-v1',
      exportedAt: Date.now(),
      playlists: s.playlists,
      likedTracks: s.likedTracks,
      dislikedTracks: s.dislikedTracks || [],
      recentSearches: s.recentSearches,
      listeningHistory: s.listeningHistory,
      trackMemories: Object.values(s.trackMemories),
      settings: s.settings,
    };
    fs.writeFileSync(destPath, JSON.stringify(backup, null, 2), 'utf8');
  }

  importBackupFromFile(srcPath: string): { restoredPlaylists: number; restoredLiked: number; vault: VaultState } {
    const raw = fs.readFileSync(srcPath, 'utf8');
    const parsed = JSON.parse(raw) as any;
    let restoredPlaylists = 0;
    let restoredLiked = 0;
    const vault = this.store.update((draft) => {
      const plIds = new Set(draft.playlists.map((p) => p.id));
      for (const pl of parsed?.playlists || []) {
        if (pl?.id && !plIds.has(pl.id)) {
          draft.playlists.push(pl);
          plIds.add(pl.id);
          restoredPlaylists++;
        }
      }
      const likedIds = new Set(draft.likedTracks.map((t) => t.id));
      for (const tr of parsed?.likedTracks || []) {
        if (tr?.id && !likedIds.has(tr.id)) {
          draft.likedTracks.push({ ...tr, isLiked: true });
          likedIds.add(tr.id);
          restoredLiked++;
        }
      }
      if (Array.isArray(parsed?.recentSearches)) {
        const seenQ = new Set(draft.recentSearches.map((x) => x.query.toLowerCase()));
        for (const q of parsed.recentSearches) {
          if (q?.query && !seenQ.has(String(q.query).toLowerCase())) {
            draft.recentSearches.push(q);
            seenQ.add(String(q.query).toLowerCase());
          }
        }
        draft.recentSearches = draft.recentSearches.slice(0, 60);
      }
      if (Array.isArray(parsed?.trackMemories)) {
        for (const m of parsed.trackMemories) {
          if (m?.trackId && !draft.trackMemories[m.trackId]) {
            draft.trackMemories[m.trackId] = m;
          }
        }
      }
    });
    return { restoredPlaylists, restoredLiked, vault };
  }
}
