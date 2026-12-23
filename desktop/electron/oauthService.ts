import crypto from 'crypto';
import http from 'http';
import { BrowserWindow, session, shell } from 'electron';
import { Innertube, UniversalCache } from 'youtubei.js';
import { VaultStore } from './store';
import { CloudService } from './cloudService';
import { InnerTubeService } from './innertubeService';
import {
  AccountImportProgress,
  AccountImportResult,
  ConnectedAccountsStatus,
  ImportableAccountPlaylist,
  MusicServiceKind,
  Playlist,
  Track,
} from './types';

const SPOTIFY_AUTH_URL = 'https://accounts.spotify.com/authorize';
const SPOTIFY_TOKEN_URL = 'https://accounts.spotify.com/api/token';
const SPOTIFY_SCOPES =
  'playlist-read-private playlist-read-collaborative user-library-read user-read-email user-read-private';
const GOOGLE_AUTH_URL = 'https://accounts.google.com/o/oauth2/v2/auth';
const GOOGLE_SCOPES =
  'openid email profile https://www.googleapis.com/auth/youtube.readonly';

const LOOPBACK_PORT = 43821;
const SPOTIFY_REDIRECT_URI = `http://127.0.0.1:${LOOPBACK_PORT}/oauth/spotify`;
const GOOGLE_REDIRECT_URI = `http://127.0.0.1:${LOOPBACK_PORT}/oauth/google`;

function randomBase64Url(bytes: number): string {
  return crypto.randomBytes(bytes).toString('base64url');
}

function sha256Base64Url(input: string): string {
  return crypto.createHash('sha256').update(input, 'ascii').digest('base64url');
}

function escapeHtml(raw: string): string {
  return String(raw || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function renderCallbackHtml(title: string, detail: string, ok: boolean): string {
  const accent = ok ? '#5FDDAA' : '#FF8DAE';
  const safeTitle = escapeHtml(title);
  const safeDetail = escapeHtml(detail);
  return `<!doctype html>
<html><head><meta charset="utf-8"><title>${safeTitle}</title>
<style>
  body { background:#0C0C11; color:#F5F1EA; font-family: system-ui, -apple-system, sans-serif; display:flex; align-items:center; justify-content:center; height:100vh; margin:0; }
  .card { background:#17171F; border:1px solid rgba(255,255,255,0.12); border-radius:24px; padding:32px 36px; max-width:420px; text-align:center; box-shadow:0 24px 60px rgba(0,0,0,0.6); }
  .dot { width:14px; height:14px; border-radius:999px; background:${accent}; display:inline-block; margin-bottom:12px; }
  h1 { margin:0 0 10px; font-size:20px; }
  p { margin:0; color:rgba(245,241,234,0.72); font-size:14px; line-height:1.5; }
</style></head>
<body><div class="card"><span class="dot"></span><h1>${safeTitle}</h1><p>${safeDetail}</p></div></body></html>`;
}

export class OAuthService {
  private serverSpotifyClientId: string | null = null;
  private serverGoogleDesktopClientId: string | null = null;
  private configLoaded = false;
  private activeCallbackServer: http.Server | null = null;
  private importCancelled = false;
  private isImportingNow = false;
  private authedYtClient: Innertube | null = null;
  private authedYtCookieKey: string | null = null;

  constructor(
    private readonly store: VaultStore,
    private readonly cloud: CloudService,
    private readonly innertube: InnerTubeService
  ) {}

  private async ensureServerConfig(): Promise<void> {
    if (this.configLoaded) return;
    this.configLoaded = true;
    const cfg = await this.cloud.fetchOAuthConfig();
    if (cfg?.spotify?.clientId) this.serverSpotifyClientId = cfg.spotify.clientId;
    if (cfg?.google?.desktopClientId) {
      this.serverGoogleDesktopClientId = cfg.google.desktopClientId;
    }
  }

  private getEffectiveSpotifyClientId(): string {
    const acc = this.store.getState().accounts;
    return (
      acc?.customSpotifyClientId?.trim() ||
      process.env.SPOTIFY_CLIENT_ID?.trim() ||
      this.serverSpotifyClientId ||
      ''
    );
  }

  private isUsingCustomSpotifyClientId(): boolean {
    return Boolean(this.store.getState().accounts?.customSpotifyClientId?.trim());
  }

  private getEffectiveGoogleClientId(): string {
    return (
      process.env.GOOGLE_DESKTOP_CLIENT_ID?.trim() ||
      this.serverGoogleDesktopClientId ||
      ''
    );
  }

  async getAccountsStatus(): Promise<ConnectedAccountsStatus> {
    await this.ensureServerConfig();
    const state = this.store.getState();
    const acc = state.accounts || {};
    const hasYtSession = Boolean(acc.youtube?.cookie || acc.youtube?.accessToken);
    return {
      spotify: {
        service: 'spotify',
        isConnected: false,
        accountName: null,
        isAvailable: false,
        hasCustomClientId: false,
        authMethod: null,
      },
      youtube: {
        service: 'youtube',
        isConnected: hasYtSession,
        accountName: acc.youtube?.displayName || null,
        isAvailable: true,
        authMethod: acc.youtube?.authMethod || (acc.youtube?.cookie ? 'browser' : null),
      },
    };
  }

  async setCustomSpotifyClientId(clientId?: string | null): Promise<ConnectedAccountsStatus> {
    const cleaned = clientId?.trim() || null;
    this.store.update((draft) => {
      draft.accounts = {
        ...(draft.accounts || {}),
        customSpotifyClientId: cleaned,
      };
    });
    return this.getAccountsStatus();
  }

  getSpotifyRedirectUri(): string {
    return SPOTIFY_REDIRECT_URI;
  }

  disconnect(service: MusicServiceKind): Promise<ConnectedAccountsStatus> {
    this.store.update((draft) => {
      const acc = (draft.accounts ||= {});
      if (service === 'spotify') {
        acc.spotify = null;
      } else {
        acc.youtube = null;
        this.authedYtClient = null;
        this.authedYtCookieKey = null;
      }
    });
    if (service === 'youtube') {
      void session.fromPartition('persist:ytmusic').clearStorageData().catch(() => {});
    }
    return this.getAccountsStatus();
  }

  private closeActiveCallbackServer(): void {
    if (this.activeCallbackServer) {
      try {
        this.activeCallbackServer.close();
      } catch {
        // Ignore
      }
      this.activeCallbackServer = null;
    }
  }

  private waitForLoopbackCallback(
    expectedPath: string,
    expectedState: string,
    timeoutMs = 150_000,
    port = LOOPBACK_PORT
  ): { promise: Promise<{ code: string }>; portPromise: Promise<number> } {
    this.closeActiveCallbackServer();
    let resolvePort!: (p: number) => void;
    const portPromise = new Promise<number>((r) => {
      resolvePort = r;
    });

    const promise = new Promise<{ code: string }>((resolve, reject) => {
      let finished = false;
      const cleanup = () => {
        clearTimeout(timer);
        this.closeActiveCallbackServer();
      };
      const server = http.createServer((req, res) => {
        try {
          const url = new URL(req.url || '/', `http://127.0.0.1:${port || LOOPBACK_PORT}`);
          if (url.pathname !== expectedPath) {
            res.writeHead(404);
            res.end('Not Found');
            return;
          }
          const err = url.searchParams.get('error');
          const code = url.searchParams.get('code');
          const state = url.searchParams.get('state');
          if (state !== expectedState) {
            res.writeHead(400, { 'Content-Type': 'text/html; charset=utf-8' });
            res.end(renderCallbackHtml('Invalid sign-in link', 'State mismatch. Return to Groove and retry.', false));
            return;
          }
          if (err) {
            res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
            res.end(renderCallbackHtml('Sign-in cancelled', `Provider returned: ${err}. You can close this window.`, false));
            if (!finished) {
              finished = true;
              cleanup();
              reject(new Error(err === 'access_denied' ? 'Sign-in was cancelled.' : `Sign-in failed (${err}).`));
            }
            return;
          }
          if (!code) {
            res.writeHead(400, { 'Content-Type': 'text/html; charset=utf-8' });
            res.end(renderCallbackHtml('Invalid sign-in link', 'Missing authorization code. Return to Groove and retry.', false));
            return;
          }
          res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
          res.end(renderCallbackHtml('Connected to Groove', 'You are signed in! You can close this tab and return to Groove Desktop.', true));
          if (!finished) {
            finished = true;
            cleanup();
            resolve({ code });
          }
        } catch (e: any) {
          if (!finished) {
            finished = true;
            cleanup();
            reject(e);
          }
        }
      });

      this.activeCallbackServer = server;
      const timer = setTimeout(() => {
        if (!finished) {
          finished = true;
          cleanup();
          reject(new Error('Sign-in timed out after waiting for browser authorization.'));
        }
      }, timeoutMs);

      server.on('error', (err: any) => {
        if (!finished) {
          finished = true;
          cleanup();
          reject(
            new Error(
              err?.code === 'EADDRINUSE'
                ? `Callback port ${port} is busy. Close other sign-in tabs and try again.`
                : err?.message || 'Unable to start sign-in listener.'
            )
          );
        }
      });

      server.listen(port, '127.0.0.1', () => {
        const addr = server.address();
        resolvePort(typeof addr === 'object' && addr ? addr.port : port || LOOPBACK_PORT);
      });
    });

    return { promise, portPromise };
  }

  // ------------------------------------------------------------------ Spotify OAuth PKCE

  async connectSpotify(): Promise<never> {
    throw new Error(
      'Spotify account login was removed. Sign in with Google, or use Import Link to paste any Spotify playlist URL.'
    );
  }

  private async getValidSpotifyToken(): Promise<string> {
    await this.ensureServerConfig();
    const sp = this.store.getState().accounts?.spotify;
    if (!sp?.accessToken && !sp?.refreshToken) {
      throw new Error('Connect your Spotify account first.');
    }
    if (sp.accessToken && sp.expiresAt > Date.now() + 60_000) {
      return sp.accessToken;
    }
    if (!sp.refreshToken) {
      throw new Error('Spotify session expired. Please reconnect Spotify.');
    }
    const clientId = sp.clientId || this.getEffectiveSpotifyClientId();
    if (!clientId) throw new Error('Spotify Client ID missing.');
    const form = new URLSearchParams({
      grant_type: 'refresh_token',
      refresh_token: sp.refreshToken,
      client_id: clientId,
    });
    const res = await fetch(SPOTIFY_TOKEN_URL, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: form.toString(),
    });
    const data: any = await res.json().catch(() => ({}));
    if (!res.ok || !data?.access_token) {
      if (data?.error === 'invalid_grant') {
        await this.disconnect('spotify');
      }
      throw new Error('Spotify session expired. Please reconnect Spotify.');
    }
    const newToken = String(data.access_token);
    const expiresIn = Number(data.expires_in || 3600);
    this.store.update((draft) => {
      draft.accounts = {
        ...(draft.accounts || {}),
        spotify: {
          accessToken: newToken,
          refreshToken: data.refresh_token ? String(data.refresh_token) : sp.refreshToken,
          expiresAt: Date.now() + expiresIn * 1000,
          clientId,
          displayName: sp.displayName,
        },
      };
    });
    return newToken;
  }

  private async spotifyApiGet<T>(urlOrPath: string): Promise<T> {
    const token = await this.getValidSpotifyToken();
    const url = urlOrPath.startsWith('http') ? urlOrPath : `https://api.spotify.com/v1${urlOrPath}`;
    const res = await fetch(url, {
      headers: { Authorization: `Bearer ${token}` },
    });
    if (res.status === 401) {
      await this.disconnect('spotify');
      throw new Error('Spotify authorization expired. Please reconnect.');
    }
    if (res.status === 403) {
      throw new Error('Spotify denied read access (check account allowlist in Spotify Dashboard).');
    }
    if (!res.ok) {
      throw new Error(`Spotify API error (${res.status}).`);
    }
    return (await res.json()) as T;
  }

  private async getValidGoogleToken(): Promise<string> {
    await this.ensureServerConfig();
    const yt = this.store.getState().accounts?.youtube;
    if (!yt?.accessToken && !yt?.refreshToken) {
      throw new Error('Connect YouTube Music first.');
    }
    if (yt.accessToken && (!yt.expiresAt || yt.expiresAt > Date.now() + 60_000)) {
      return yt.accessToken;
    }
    if (!yt.refreshToken) {
      await this.disconnect('youtube');
      throw new Error('YouTube Music sign-in expired. Please reconnect.');
    }
    try {
      const clientId = this.getEffectiveGoogleClientId() || undefined;
      const refreshed = await this.cloud.refreshGoogleOAuthToken(yt.refreshToken, clientId);
      this.store.update((draft) => {
        if (draft.accounts?.youtube) {
          draft.accounts.youtube.accessToken = refreshed.accessToken;
          draft.accounts.youtube.expiresAt = Date.now() + Number(refreshed.expiresIn || 3600) * 1000;
        }
      });
      return refreshed.accessToken;
    } catch (err: any) {
      await this.disconnect('youtube');
      throw new Error(err?.message || 'YouTube Music sign-in expired. Please reconnect.');
    }
  }

  // ------------------------------------------------------------------ YouTube Music Sign-In

  /**
   * Standard user-interactive sign-in inside an isolated Chromium window so users can
   * access their full private YouTube Music library & Liked Music without Google Cloud verification limits.
   */
  async connectYouTubeBrowser(parentWindow?: BrowserWindow | null): Promise<{
    accounts: ConnectedAccountsStatus;
    vault: ReturnType<VaultStore['getState']>;
  }> {
    const part = session.fromPartition('persist:ytmusic');

    return new Promise((resolve, reject) => {
      let settled = false;
      const win = new BrowserWindow({
        width: 500,
        height: 700,
        parent: parentWindow || undefined,
        modal: Boolean(parentWindow),
        title: 'Sign in to YouTube Music — Groove',
        backgroundColor: '#0C0C11',
        autoHideMenuBar: true,
        webPreferences: {
          partition: 'persist:ytmusic',
          nodeIntegration: false,
          contextIsolation: true,
          sandbox: true,
        },
      });

      const tryHarvestSession = async () => {
        if (settled) return;
        const currentUrl = win.webContents.getURL();
        let host = '';
        try {
          host = new URL(currentUrl).hostname.toLowerCase();
        } catch {
          return;
        }
        if (host !== 'music.youtube.com') return;
        try {
          const allCookies = await part.cookies.get({});
          const ytCookies = allCookies.filter(
            (c) =>
              (c.domain || '').endsWith('youtube.com') ||
              (c.domain || '').endsWith('google.com')
          );
          const hasAuth = ytCookies.some(
            (c) =>
              c.name === 'SAPISID' ||
              c.name === '__Secure-3PAPISID' ||
              c.name === '__Secure-1PAPISID'
          );
          if (!hasAuth) return;

          const deduped = new Map<string, string>();
          for (const c of ytCookies) {
            if (!deduped.has(c.name) || (c.domain || '').includes('youtube.com')) {
              deduped.set(c.name, `${c.name}=${c.value}`);
            }
          }
          const cookieHeader = Array.from(deduped.values()).join('; ');
          if (!cookieHeader) return;

          settled = true;
          this.authedYtClient = null;
          this.authedYtCookieKey = null;

          let displayName = 'YouTube Music';
          try {
            const yt = await this.getAuthenticatedYtClient(cookieHeader);
            const lib = await yt.music.getLibrary();
            const greeting = (lib as any)?.header?.title?.toString?.();
            if (greeting && greeting.length < 48) displayName = greeting;
          } catch {
            // Keep default label
          }

          this.store.update((draft) => {
            draft.accounts = {
              ...(draft.accounts || {}),
              youtube: {
                cookie: cookieHeader,
                displayName,
                authMethod: 'browser',
              },
            };
          });
          if (!win.isDestroyed()) win.close();
          resolve({
            accounts: await this.getAccountsStatus(),
            vault: this.store.getState(),
          });
        } catch {
          // Wait until user finishes login
        }
      };

      win.webContents.on('did-finish-load', () => void tryHarvestSession());
      win.webContents.on('did-navigate', () => void tryHarvestSession());
      win.on('closed', () => {
        if (!settled) {
          settled = true;
          reject(new Error('YouTube Music sign-in was closed before completion.'));
        }
      });

      void win.loadURL('https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com');
    });
  }

  async connectGoogleOAuth(signInToGroove = false): Promise<{
    accounts: ConnectedAccountsStatus;
    vault: ReturnType<VaultStore['getState']>;
  }> {
    await this.ensureServerConfig();
    const clientId = this.getEffectiveGoogleClientId();
    if (!clientId) {
      // Fallback gracefully when Google Desktop OAuth client isn't provisioned
      throw new Error('Google Desktop OAuth client is not configured; use YouTube Music Sign-In instead.');
    }
    const verifier = randomBase64Url(64);
    const challenge = sha256Base64Url(verifier);
    const state = randomBase64Url(16);

    const { promise: callbackPromise, portPromise } = this.waitForLoopbackCallback('/oauth/google', state, 150_000, 0);
    const boundPort = await portPromise;
    const dynamicRedirectUri = `http://127.0.0.1:${boundPort}/oauth/google`;
    const params = new URLSearchParams({
      client_id: clientId,
      redirect_uri: dynamicRedirectUri,
      response_type: 'code',
      scope: GOOGLE_SCOPES,
      code_challenge: challenge,
      code_challenge_method: 'S256',
      access_type: 'offline',
      prompt: 'consent',
      state,
    });
    await shell.openExternal(`${GOOGLE_AUTH_URL}?${params.toString()}`);
    const { code } = await callbackPromise;

    const authRes = await this.cloud.signInWithOAuth(
      {
        provider: 'google',
        code,
        codeVerifier: verifier,
        redirectUri: dynamicRedirectUri,
        clientId,
      },
      !signInToGroove && Boolean(this.store.getState().account.token)
    );
    const tokens = authRes?.providerTokens;
    if (!tokens?.accessToken) {
      throw new Error('Google sign-in did not return an access token.');
    }
    this.store.update((draft) => {
      draft.accounts = {
        ...(draft.accounts || {}),
        youtube: {
          accessToken: tokens.accessToken,
          refreshToken: tokens.refreshToken ?? null,
          expiresAt: Date.now() + Number(tokens.expiresIn || 3600) * 1000,
          displayName: authRes.user?.username || 'YouTube Listener',
          authMethod: 'oauth',
        },
      };
    });

    return {
      accounts: await this.getAccountsStatus(),
      vault: this.store.getState(),
    };
  }

  private async getAuthenticatedYtClient(overrideCookie?: string): Promise<Innertube> {
    const cookie = overrideCookie || this.store.getState().accounts?.youtube?.cookie;
    if (!cookie) throw new Error('YouTube Music browser session is not connected.');
    if (this.authedYtClient && this.authedYtCookieKey === cookie) {
      return this.authedYtClient;
    }
    const yt = await Innertube.create({
      cookie,
      cache: new UniversalCache(false),
      generate_session_locally: true,
    });
    this.authedYtClient = yt;
    this.authedYtCookieKey = cookie;
    return yt;
  }

  // ------------------------------------------------------------------ Browse Account Playlists

  async listPlaylists(service: MusicServiceKind): Promise<ImportableAccountPlaylist[]> {
    const existingPlaylists = this.store.getState().playlists;
    const isAlreadyImported = (id: string) =>
      existingPlaylists.some(
        (p) => p.sourceProvider === service && p.sourceId === id
      );

    if (service === 'spotify') {
      return [];
    }

    // YouTube Music
    const ytAcc = this.store.getState().accounts?.youtube;
    if (ytAcc?.cookie) {
      const yt = await this.getAuthenticatedYtClient();
      const map = new Map<string, ImportableAccountPlaylist>();
      map.set('LM', {
        service: 'youtube',
        id: 'LM',
        name: 'Liked Music',
        trackCount: 0,
        artworkUrl: null,
        owner: ytAcc.displayName || 'You',
        isLikedSongs: true,
        alreadyImported: isAlreadyImported('LM'),
      });

      const collectFromShelf = (shelf: any) => {
        const items = shelf?.items || shelf?.contents || [];
        for (const item of items) {
          const id =
            item?.id ||
            item?.playlist_id ||
            item?.endpoint?.payload?.browseId;
          const cleanId = id ? String(id).replace(/^VL/, '') : '';
          const title = item?.title?.text || item?.title?.toString?.() || item?.name;
          if (!cleanId || !title || cleanId === 'LM' || cleanId === 'SE') continue;
          const thumbs = item?.thumbnail?.contents || item?.thumbnails || [];
          const art = thumbs[thumbs.length - 1]?.url || thumbs[0]?.url || null;
          const subtitle = item?.subtitle?.text || item?.author?.name || null;
          const countMatch = String(subtitle || '').match(/(\d+)\s+song/i);
          if (!map.has(cleanId)) {
            map.set(cleanId, {
              service: 'youtube',
              id: cleanId,
              name: String(title),
              trackCount: countMatch ? Number(countMatch[1]) : 0,
              artworkUrl: art,
              owner: subtitle,
              isLikedSongs: false,
              alreadyImported: isAlreadyImported(cleanId),
            });
          }
        }
      };

      try {
        const lib = await yt.music.getLibrary();
        for (const shelf of lib?.contents || []) {
          collectFromShelf(shelf);
        }
        try {
          const filtered = await lib.applyFilter('Playlists');
          for (const shelf of filtered?.contents || []) {
            collectFromShelf(shelf);
          }
        } catch {
          // Optional filter
        }
      } catch {
        // Continue to yt.getPlaylists fallback
      }

      try {
        const ytPls: any = await yt.getPlaylists();
        collectFromShelf(ytPls);
      } catch {
        // Ignore
      }

      return Array.from(map.values());
    }

    if (ytAcc?.accessToken) {
      let token = await this.getValidGoogleToken();
      const out: ImportableAccountPlaylist[] = [
        {
          service: 'youtube',
          id: 'LM',
          name: 'Liked Music',
          trackCount: 0,
          artworkUrl: null,
          owner: ytAcc.displayName || 'You',
          isLikedSongs: true,
          alreadyImported: isAlreadyImported('LM'),
        },
      ];
      let pageToken = '';
      let safety = 0;
      let retriedAuth = false;
      do {
        safety++;
        const url = `https://www.googleapis.com/youtube/v3/playlists?part=snippet,contentDetails&mine=true&maxResults=50${pageToken ? `&pageToken=${encodeURIComponent(pageToken)}` : ''}`;
        const res = await fetch(url, {
          headers: { Authorization: `Bearer ${token}` },
        });
        if (res.status === 401 && !retriedAuth) {
          retriedAuth = true;
          this.store.update((draft) => {
            if (draft.accounts?.youtube) draft.accounts.youtube.expiresAt = 0;
          });
          token = await this.getValidGoogleToken();
          safety--;
          continue;
        }
        if (res.status === 401) {
          await this.disconnect('youtube');
          throw new Error('Google sign-in expired. Please reconnect YouTube Music.');
        }
        if (!res.ok) {
          throw new Error(`YouTube Data API error (${res.status}).`);
        }
        const data: any = await res.json();
        for (const item of data?.items || []) {
          if (!item?.id) continue;
          const sn = item.snippet || {};
          const thumbs = sn.thumbnails || {};
          const art = thumbs.high?.url || thumbs.medium?.url || thumbs.default?.url || null;
          out.push({
            service: 'youtube',
            id: String(item.id),
            name: String(sn.title || 'YouTube Playlist'),
            trackCount: Number(item?.contentDetails?.itemCount || 0),
            artworkUrl: art,
            owner: sn.channelTitle || null,
            isLikedSongs: false,
            alreadyImported: isAlreadyImported(String(item.id)),
          });
        }
        pageToken = data?.nextPageToken || '';
      } while (pageToken && safety < 25);
      return out;
    }

    throw new Error('Sign in to YouTube Music first.');
  }

  // ------------------------------------------------------------------ Fetch + Import

  async fetchSpotifyStubs(
    playlistId: string,
    isLikedSongs: boolean
  ): Promise<{ title: string; artist: string; durationMs?: number }[]> {
    const stubs: { title: string; artist: string; durationMs?: number }[] = [];
    let nextUrl: string | null = isLikedSongs
      ? '/me/tracks?limit=50&offset=0'
      : `/playlists/${encodeURIComponent(playlistId)}/tracks?limit=100&offset=0`;
    let safety = 0;
    while (nextUrl && safety < 100 && !this.importCancelled) {
      safety++;
      const page: any = await this.spotifyApiGet(nextUrl);
      const items = Array.isArray(page?.items) ? page.items : [];
      for (const item of items) {
        const track = item?.track || item;
        if (!track || !track.name || track.is_local) continue;
        const artists = Array.isArray(track.artists)
          ? track.artists.map((a: any) => a?.name).filter(Boolean).join(', ')
          : '';
        stubs.push({
          title: String(track.name),
          artist: artists,
          durationMs: Number(track.duration_ms || 0),
        });
      }
      nextUrl = page?.next || null;
    }
    return stubs;
  }

  private async fetchYouTubePlaylistTracks(playlistId: string): Promise<Track[]> {
    const ytAcc = this.store.getState().accounts?.youtube;
    if (ytAcc?.cookie) {
      const yt = await this.getAuthenticatedYtClient();
      const tracks: Track[] = [];
      const seen = new Set<string>();
      const pushItems = (items: any[]) => {
        for (const item of items || []) {
          const id = item?.id;
          const title = item?.title?.text || item?.title?.toString?.();
          if (!id || !title || seen.has(String(id))) continue;
          seen.add(String(id));
          const thumbs = item?.thumbnail?.contents || item?.thumbnails || [];
          const art = thumbs[thumbs.length - 1]?.url || thumbs[0]?.url || null;
          const artist =
            item?.artists?.map((a: any) => a?.name).filter(Boolean).join(', ') ||
            item?.author?.name ||
            'YouTube Music';
          tracks.push({
            id: String(id),
            title: String(title),
            artist,
            album: item?.album?.name || null,
            durationMs: Number(item?.duration?.seconds || 0) * 1000,
            artworkUrl: art,
            sourceType: 'STREAM',
            streamQuality: { codec: 'OPUS', bitrateKbps: 160, isLossless: false },
            addedAt: Date.now(),
          });
        }
      };

      let page = await yt.music.getPlaylist(playlistId);
      pushItems(page?.items || page?.contents || []);
      let safety = 0;
      while (page?.has_continuation && safety < 50 && !this.importCancelled) {
        safety++;
        page = await page.getContinuation();
        pushItems(page?.items || page?.contents || []);
      }
      return tracks;
    }

    // Public Innertube fallback
    const fetched = await this.innertube.getBrowseCollection(playlistId);
    return fetched.tracks;
  }

  private async importSinglePlaylist(
    service: MusicServiceKind,
    item: ImportableAccountPlaylist,
    onSongProgress: (done: number, total: number) => void
  ): Promise<AccountImportResult> {
    if (service === 'spotify') {
      const stubs = await this.fetchSpotifyStubs(item.id, item.isLikedSongs);
      if (!stubs.length) {
        throw new Error(`"${item.name}" has no readable songs on Spotify.`);
      }
      onSongProgress(0, stubs.length);
      const { matched, unmatched } = await this.innertube.matchStubsDetailed(
        stubs,
        onSongProgress,
        () => this.importCancelled
      );
      if (!matched.length) {
        throw new Error(`Could not match songs from "${item.name}" on YouTube Music.`);
      }
      const artList = matched.map((t) => t.artworkUrl).filter((x): x is string => Boolean(x));
      const saved = this.store.upsertImportedPlaylist({
        id: `pl_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
        name: item.name,
        description: `Synced from Spotify (${matched.length}/${stubs.length} matched)`,
        artworkUrl: item.artworkUrl || artList[0] || null,
        collageArtworkUrls: Array.from(new Set(artList)).slice(0, 4),
        isLocal: true,
        isEditable: true,
        tracks: matched,
        createdAt: Date.now(),
        updatedAt: Date.now(),
        sourceProvider: 'spotify',
        sourceId: item.id,
        sourceUrl: item.isLikedSongs ? null : `https://open.spotify.com/playlist/${item.id}`,
        lastSyncedAt: Date.now(),
      });
      return {
        name: saved.name,
        playlistId: saved.id,
        matched: matched.length,
        total: stubs.length,
        unmatched,
      };
    }

    const tracks = await this.fetchYouTubePlaylistTracks(item.id);
    if (!tracks.length) {
      throw new Error(`"${item.name}" has no playable tracks on YouTube Music.`);
    }
    onSongProgress(tracks.length, tracks.length);
    const artList = tracks.map((t) => t.artworkUrl).filter((x): x is string => Boolean(x));
    const saved = this.store.upsertImportedPlaylist({
      id: `pl_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
      name: item.name,
      description: 'Synced from YouTube Music',
      artworkUrl: item.artworkUrl || artList[0] || null,
      collageArtworkUrls: Array.from(new Set(artList)).slice(0, 4),
      isLocal: true,
      isEditable: true,
      tracks,
      createdAt: Date.now(),
      updatedAt: Date.now(),
      sourceProvider: 'youtube',
      sourceId: item.id,
      sourceUrl: item.isLikedSongs ? null : `https://music.youtube.com/playlist?list=${item.id}`,
      lastSyncedAt: Date.now(),
    });
    return {
      name: saved.name,
      playlistId: saved.id,
      matched: tracks.length,
      total: tracks.length,
      unmatched: [],
    };
  }

  async importPlaylists(
    service: MusicServiceKind,
    selection: ImportableAccountPlaylist[],
    onProgress: (p: AccountImportProgress) => void
  ): Promise<{ results: AccountImportResult[]; vault: ReturnType<VaultStore['getState']> }> {
    if (this.isImportingNow) {
      throw new Error('An account import is already in progress.');
    }
    this.isImportingNow = true;
    this.importCancelled = false;
    const results: AccountImportResult[] = [];
    try {
      for (let idx = 0; idx < selection.length; idx++) {
        if (this.importCancelled) break;
        const item = selection[idx];
        onProgress({
          service,
          playlistIndex: idx + 1,
          playlistCount: selection.length,
          currentName: item.name,
          songsDone: 0,
          songsTotal: Math.max(1, item.trackCount),
        });
        try {
          const outcome = await this.importSinglePlaylist(service, item, (done, total) => {
            onProgress({
              service,
              playlistIndex: idx + 1,
              playlistCount: selection.length,
              currentName: item.name,
              songsDone: done,
              songsTotal: total,
            });
          });
          results.push(outcome);
        } catch (err: any) {
          results.push({
            name: item.name,
            playlistId: null,
            matched: 0,
            total: item.trackCount,
            unmatched: [],
            error: err?.message || 'Import failed',
          });
        }
      }
      this.cloud.scheduleSync(800);
      return { results, vault: this.store.getState() };
    } finally {
      this.isImportingNow = false;
    }
  }

  cancelImport(): void {
    this.importCancelled = true;
  }

  async refreshPlaylistFromSource(
    playlistId: string
  ): Promise<{ result: AccountImportResult; vault: ReturnType<VaultStore['getState']> }> {
    const pl: Playlist | undefined = this.store
      .getState()
      .playlists.find((p) => p.id === playlistId);
    if (!pl) throw new Error('Playlist not found.');
    if (!pl.sourceProvider || !pl.sourceId) {
      throw new Error('This playlist was created manually and has no linked Spotify/YouTube source.');
    }

    if (pl.sourceProvider === 'spotify') {
      if (pl.sourceUrl) {
        const imported = await this.innertube.importFromInput(pl.sourceUrl, pl.name);
        const saved = this.store.upsertImportedPlaylist({
          ...imported,
          id: pl.id,
          sourceProvider: 'spotify',
          sourceId: pl.sourceId,
          sourceUrl: pl.sourceUrl,
        });
        this.cloud.scheduleSync(800);
        return {
          result: {
            name: saved.name,
            playlistId: saved.id,
            matched: saved.tracks.length,
            total: saved.tracks.length,
            unmatched: [],
          },
          vault: this.store.getState(),
        };
      }
      throw new Error('Paste the Spotify playlist URL in Import Link to refresh this playlist.');
    }

    // YouTube or Link
    const result = await this.importSinglePlaylist(
      'youtube',
      {
        service: 'youtube',
        id: pl.sourceId,
        name: pl.name,
        trackCount: pl.tracks.length,
        artworkUrl: pl.artworkUrl || null,
        isLikedSongs: pl.sourceId === 'LM' || pl.sourceId === 'liked',
        alreadyImported: true,
      },
      () => {}
    );
    this.cloud.scheduleSync(800);
    return { result, vault: this.store.getState() };
  }
}
