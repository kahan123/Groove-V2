import fs from 'fs';
import path from 'path';
import crypto from 'crypto';
import { app, BrowserWindow, dialog, globalShortcut, ipcMain, Menu, shell, Tray } from 'electron';
import { VaultStore } from './store';
import { InnerTubeService } from './innertubeService';
import { LocalMediaServer } from './mediaServer';
import { CloudService, WEBSITE_URL } from './cloudService';
import { OAuthService } from './oauthService';
import { enrichCoverArtFromItunes, scanAudioFolders } from './localAudio';
import { LyricsAndSponsorService } from './lyricsAndSponsor';
import { createVaultActions, type VaultActions } from './vaultActions';
import { DiscordPresence } from './discord';
import {
  PendingActivityEvent,
  PlaybackSnapshot,
  ImportedPlaylist,
  Playlist,
  SearchFilter,
  Track,
  TrackMemory,
  UserSettings,
  VaultState,
} from './types';

// Testing a second copy beside the installed app: give it its own data folder (and so its own
// single-instance lock).
if (process.env.GROOVE_USER_DATA) app.setPath('userData', process.env.GROOVE_USER_DATA);

let mainWindow: BrowserWindow | null = null;
let tray: Tray | null = null;
let isQuitting = false;
let pendingDeepLink: string | null = null;

let store: VaultStore;
let innertube: InnerTubeService;
let mediaServer: LocalMediaServer;
let cloud: CloudService;
let oauth: OAuthService;
let lyricsAndSponsor: LyricsAndSponsorService;
let actions: VaultActions;
const discord = new DiscordPresence();

function extractDeepLinkArg(argv: string[]): string | null {
  for (const arg of argv.slice(1)) {
    if (!arg || arg.startsWith('-')) continue;
    if (/^(groove:\/\/|https?:\/\/(?:open\.spotify\.com|spotify\.link|spoti\.fi|music\.youtube\.com|www\.youtube\.com|youtu\.be|groove-core-api\.vercel\.app|groove-studio-app\.vercel\.app|groove-v3-api\.vercel\.app|groove-music-studio\.vercel\.app))/i.test(arg)) {
      return arg;
    }
    if (/\.(mp3|flac|wav|m4a|aac|ogg|opus|webm)$/i.test(arg) && fs.existsSync(arg)) {
      return arg;
    }
  }
  return null;
}

pendingDeepLink = extractDeepLinkArg(process.argv);

function queueActivity(
  type: string,
  targetId?: string | null,
  targetTitle?: string | null,
  targetSubtitle?: string | null,
  numericValue = 0,
  metadata: Record<string, string> = {}
) {
  const evt: PendingActivityEvent = {
    eventId: `win_${crypto.randomUUID()}`,
    type,
    targetId: targetId || null,
    targetTitle: targetTitle || null,
    targetSubtitle: targetSubtitle || null,
    numericValue,
    metadata: { ...metadata, platform: 'windows' },
    timestamp: Date.now(),
  };
  store.update((draft) => {
    draft.pendingOutbox = [...draft.pendingOutbox, evt].slice(-200);
  });
}

function getAssetPath(filename: string): string {
  const unpacked = path.join(app.getAppPath().replace('app.asar', 'app.asar.unpacked'), 'assets', filename);
  if (fs.existsSync(unpacked)) return unpacked;
  const packaged = path.join(app.getAppPath(), 'assets', filename);
  if (fs.existsSync(packaged)) return packaged;
  return path.join(__dirname, '..', 'assets', filename);
}

function writeCrashLog(kind: string, detail: unknown) {
  try {
    const dir = path.join(app.getPath('userData'), 'logs');
    fs.mkdirSync(dir, { recursive: true });
    const msg = detail instanceof Error ? `${detail.stack || detail.message}` : String(detail);
    fs.appendFileSync(
      path.join(dir, 'crash.log'),
      `[${new Date().toISOString()}] [${kind}] ${msg}\n`,
      'utf8'
    );
  } catch {
    // Ignore logging errors
  }
}

process.on('uncaughtException', (err) => writeCrashLog('main:uncaughtException', err));
process.on('unhandledRejection', (reason) => writeCrashLog('main:unhandledRejection', reason));

function isPrivateOrLocalHostname(hostname: string): boolean {
  const h = hostname.toLowerCase().replace(/^\[|\]$/g, '');
  if (!h || h === 'localhost' || h === '::' || h === '::1' || h.endsWith('.local')) return true;
  if (h.startsWith('::ffff:')) {
    return isPrivateOrLocalHostname(h.slice(7));
  }
  if (/^(127\.|10\.|0\.|169\.254\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.|100\.(6[4-9]|[7-9]\d|1[01]\d|12[0-7])\.)/.test(h)) return true;
  if (/^(fc|fd|fe80:)/i.test(h)) return true;
  return false;
}

function isTrustedSender(event: Electron.IpcMainInvokeEvent): boolean {
  const url = String(event.senderFrame?.url || '');
  if (!url) return false;
  if (url.startsWith('file://')) return true;
  const devUrl = process.env.VITE_DEV_SERVER_URL;
  if (devUrl) {
    try {
      return new URL(url).origin === new URL(devUrl).origin;
    } catch {
      return false;
    }
  }
  return false;
}

const isSmokeTest = process.argv.includes('--smoke-test') || process.argv.includes('--smoke-test-audio');
const isAudioSmoke = process.argv.includes('--smoke-test-audio');

function createWindow() {
  mainWindow = new BrowserWindow({
    width: 1280,
    height: 820,
    minWidth: 420,
    minHeight: 640,
    frame: false,
    backgroundColor: '#000000',
    show: false,
    // Testing: keep the window off the desktop.
    ...(process.env.GROOVE_TEST_OFFSCREEN ? { x: -6000, y: 0, skipTaskbar: true, focusable: false } : {}),
    icon: getAssetPath('icon.ico'),
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      webSecurity: true,
    },
  });

  mainWindow.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  mainWindow.webContents.on('will-navigate', (event, targetUrl) => {
    const devUrl = process.env.VITE_DEV_SERVER_URL;
    const allowed =
      targetUrl.startsWith('file://') ||
      (devUrl && targetUrl.startsWith(devUrl));
    if (!allowed) {
      event.preventDefault();
    }
  });

  mainWindow.once('ready-to-show', () => {
    if (!isSmokeTest) mainWindow?.show();
  });

  if (isSmokeTest) {
    mainWindow.webContents.once('did-finish-load', async () => {
      try {
        await new Promise((r) => setTimeout(r, 900));
        const check = await mainWindow!.webContents.executeJavaScript(`
          (() => ({
            hasBridge: typeof window.grooveDesktop === 'object' && typeof window.grooveDesktop.vault?.getState === 'function',
            titleText: document.body.innerText.slice(0, 120),
            rootChildren: document.getElementById('root')?.childElementCount || 0
          }))()
        `);
        if (isAudioSmoke) {
          await new Promise((r) => setTimeout(r, 2600));
          await mainWindow!.webContents.executeJavaScript(`(() => {
            const btn = document.querySelector('[aria-label^="Play "]');
            if (btn) btn.click();
          })()`);
          await new Promise((r) => setTimeout(r, 2800));
          const shotPathArg = process.argv.find((a) => a.startsWith('--shot='))?.slice(7);
          if (shotPathArg) {
            const img = await mainWindow!.webContents.capturePage();
            fs.writeFileSync(shotPathArg, img.toPNG());
          }
          const audioPlayCheck = await mainWindow!.webContents.executeJavaScript(`(async () => {
            try {
              const uiAudio = document.querySelector('audio');
              const url = await window.grooveDesktop.music.getPlaybackUrl({
                id: '3i9nF-tUk_w',
                title: 'Midnight City',
                artist: 'M83',
                durationMs: 217000,
                sourceType: 'STREAM',
                streamQuality: { codec: 'OPUS', bitrateKbps: 160, isLossless: false },
                addedAt: Date.now()
              });
              const a = new Audio();
              a.crossOrigin = 'anonymous';
              a.volume = 0.01;
              a.src = url;
              a.load();
              await a.play();
              await new Promise(r => setTimeout(r, 1500));
              const t1 = a.currentTime;
              a.currentTime = 95;
              await new Promise(r => setTimeout(r, 1200));
              const t2 = a.currentTime;
              a.pause();
              return { ok: !a.error && t1 > 0.3 && t2 >= 95, uiHasAudioSrc: Boolean(uiAudio?.src), duration: a.duration, t1, t2 };
            } catch (e) {
              return { ok: false, err: e?.message || String(e) };
            }
          })()`);
          console.log('GROOVE_AUDIO_SMOKE_OK', JSON.stringify(audioPlayCheck));
          isQuitting = true;
          app.exit(check.hasBridge && check.rootChildren > 0 && audioPlayCheck.ok ? 0 : 1);
          return;
        }
        console.log('GROOVE_DESKTOP_SMOKE_OK', JSON.stringify(check));
        isQuitting = true;
        app.exit(check.hasBridge && check.rootChildren > 0 ? 0 : 1);
      } catch (err) {
        console.error('GROOVE_DESKTOP_SMOKE_FAIL', err);
        isQuitting = true;
        app.exit(1);
      }
    });
  }

  mainWindow.on('maximize', () => {
    mainWindow?.webContents.send('win:maximized-state', true);
  });
  mainWindow.on('unmaximize', () => {
    mainWindow?.webContents.send('win:maximized-state', false);
  });

  mainWindow.on('close', (e) => {
    if (!isQuitting && store.getState().settings.minimizeToTray) {
      e.preventDefault();
      mainWindow?.hide();
    }
  });
  // Library changes upload in batches; leaving the window sends what's waiting, coming back fetches.
  mainWindow.on('minimize', () => void cloud?.flushNow());
  mainWindow.on('hide', () => void cloud?.flushNow());
  mainWindow.on('focus', () => cloud?.pullIfStale());

  const devUrl = process.env.VITE_DEV_SERVER_URL;
  const load = (again = false, plain = false) => {
    if (devUrl) return void mainWindow?.loadURL(devUrl);
    void mainWindow?.loadFile(path.join(__dirname, '..', 'dist', 'index.html'), { ...(again ? { hash: 'back' } : {}), ...(plain ? { query: { plain: '1' } } : {}) });
  };
  load();

  // The page fell over (most often the graphics driver): instead of a black window it opens again where it was,
  // the second time without moving water. After that it's left alone, so it can't go round in circles.
  let falls: number[] = [];
  mainWindow.webContents.on('render-process-gone', (_e, d) => {
    if (d.reason === 'clean-exit' || isQuitting || isSmokeTest) return;
    writeCrashLog(`window:${d.reason}`, `exit code ${d.exitCode}`);
    falls = [...falls.filter((t) => Date.now() - t < 5 * 60_000), Date.now()];
    if (falls.length <= 3) setTimeout(() => load(true, falls.length > 1), 600);
  });
}

function updateTrayMenu() {
  if (!tray) return;
  const menu = Menu.buildFromTemplate([
    { label: 'Show Groove', click: () => mainWindow?.show() },
    { type: 'separator' },
    { label: 'Play or pause', click: () => mainWindow?.webContents.send('media-key', 'toggle') },
    { label: 'Next song', click: () => mainWindow?.webContents.send('media-key', 'next') },
    { label: 'Previous song', click: () => mainWindow?.webContents.send('media-key', 'prev') },
    { type: 'separator' },
    {
      label: 'Quit Groove',
      click: () => {
        isQuitting = true;
        app.quit();
      },
    },
  ]);
  tray.setContextMenu(menu);
}

function createTray() {
  try {
    tray = new Tray(getAssetPath('tray.png'));
    tray.setToolTip('Groove');
    updateTrayMenu();
    tray.on('click', () => {
      if (mainWindow?.isVisible()) mainWindow.focus();
      else mainWindow?.show();
    });
  } catch {
    // Non-fatal if system tray unavailable
  }
}

function registerShortcuts() {
  try {
    if (globalShortcut.isRegistered('MediaPlayPause')) return;
    globalShortcut.register('MediaPlayPause', () => mainWindow?.webContents.send('media-key', 'toggle'));
    globalShortcut.register('MediaNextTrack', () => mainWindow?.webContents.send('media-key', 'next'));
    globalShortcut.register('MediaPreviousTrack', () => mainWindow?.webContents.send('media-key', 'prev'));
    globalShortcut.register('MediaStop', () => mainWindow?.webContents.send('media-key', 'stop'));
  } catch {
    // Ignore conflicts with browsers
  }
}

/**
 * What the page gets to see of the library file: never the sign-in itself, the YouTube cookie or other
 * keys (it only needs to know they exist), nor the lyrics cache, which it has no use for.
 */
function forPage<T>(value: T): T {
  if (!value || typeof value !== 'object') return value;
  const v = value as unknown as Partial<VaultState> & { vault?: VaultState };
  if (v.vault) return { ...(value as object), vault: forPage(v.vault) } as T;
  if (!v.account || !v.playlists) return value;
  const here = (x: unknown) => (x ? 'here' : null);
  const yt = v.accounts?.youtube;
  return {
    ...v,
    account: { ...v.account, token: here(v.account.token) },
    savedAccounts: (v.savedAccounts || []).map((a) => ({ ...a, token: here(a.token) })),
    accounts: { spotify: null, youtube: yt ? { displayName: yt.displayName, authMethod: yt.authMethod } : null },
    lyricsCache: {},
    pendingOutbox: [],
  } as unknown as T;
}

const answer = (channel: string, fn: (event: Electron.IpcMainInvokeEvent, ...args: any[]) => unknown) =>
  ipcMain.handle(channel, async (event, ...args) => {
    if (!isTrustedSender(event)) throw new Error('Untrusted caller.');
    return forPage(await fn(event, ...args));
  });

/** Tells the page the library changed without it having asked (a sync, or being signed out). */
const pushVault = () => mainWindow && !mainWindow.isDestroyed() && mainWindow.webContents.send('vault:changed', forPage(store.getState()));

const scanFolders = async () => {
  const tracks = await scanAudioFolders(store.getState().settings.scannedFolders, { dir: store.getArtworkCacheDir(), baseUrl: `http://127.0.0.1:${mediaServer.getPort()}` }, store.getState().localTracks);
  return store.update((draft) => {
    draft.localTracks = tracks;
  });
};

function registerIpc() {
  // Window & Platform
  answer('win:minimize', () => mainWindow?.minimize());
  answer('win:maximizeToggle', () => {
    if (!mainWindow) return false;
    if (mainWindow.isMaximized()) {
      mainWindow.unmaximize();
      return false;
    }
    mainWindow.maximize();
    return true;
  });
  answer('win:close', () => {
    if (store.getState().settings.minimizeToTray && !isQuitting) {
      mainWindow?.hide();
    } else {
      isQuitting = true;
      app.quit();
    }
  });
  answer('win:show', () => {
    if (!mainWindow) return;
    if (mainWindow.isMinimized()) mainWindow.restore();
    mainWindow.show();
    mainWindow.focus();
  });
  answer('win:isMaximized', () => mainWindow?.isMaximized() ?? false);
  answer('win:openExternal', async (event, rawUrl: string) => {
    if (!isTrustedSender(event)) return;
    try {
      const parsed = new URL(String(rawUrl || ''));
      if (parsed.protocol === 'https:' && !isPrivateOrLocalHostname(parsed.hostname)) {
        await shell.openExternal(parsed.toString());
      }
    } catch {
      // Ignore invalid external URLs
    }
  });
  answer('app:getPendingDeepLink', () => {
    const d = pendingDeepLink;
    pendingDeepLink = null;
    return d;
  });

  // Vault
  answer('vault:getState', () => store.getState());

  // Library actions (likes, playlists, settings, history) live in vaultActions.ts.
  const va = createVaultActions({
    store,
    cloud,
    platform: 'windows',
    onSettingsPatched: (patch) => {
      if ('region' in patch) innertube.setRegion(patch.region);
      if (patch.discordPresence === false) discord.show(null, false, 0);
    },
  });
  actions = va;
  answer('vault:saveAlbum', (_, album, saved: boolean) => va.saveAlbum(album, saved));
  answer('vault:saveFolder', (_, folder) => va.saveFolder(folder));
  answer('vault:deleteFolder', (_, id: string) => va.deleteFolder(id));
  answer('vault:addTracksToPlaylist', (_, id: string, tracks: Track[]) => va.addTracksToPlaylist(id, tracks));
  answer('vault:linkPlaylist', (_, id: string, provider: 'blend' | 'shared', sourceId: string) => va.linkPlaylist(id, provider, sourceId));
  answer('vault:setPlaylistTracks', (_, id: string, tracks: Track[]) => va.setPlaylistTracks(id, tracks));
  answer('music:repair', async (_, track: Track) => {
    // The song is gone from YouTube: the same recording under another id takes its place everywhere.
    const found = await innertube.findReplacement(track);
    if (found) va.replaceTrack(track.id, found);
    return found ? { track: found, vault: store.getState() } : null;
  });
  answer('music:exportOriginal', (_, track: Track) => mediaServer.exportOriginal(track));
  answer('music:pickList', async () => {
    const res = await dialog.showOpenDialog(mainWindow!, { properties: ['openFile'], title: 'Open a list of songs', filters: [{ name: 'Song lists', extensions: ['csv', 'txt'] }] });
    if (res.canceled || !res.filePaths[0]) return null;
    const text = await fs.promises.readFile(res.filePaths[0], 'utf8');
    return { name: path.basename(res.filePaths[0]).replace(/\.(csv|txt)$/i, '').replace(/_/g, ' '), text: text.slice(0, 2_000_000) };
  });
  // Media keys are Groove's only while it has something to play; otherwise other apps get them.
  answer('media:active', (_, on: boolean) => (on ? registerShortcuts() : globalShortcut.unregisterAll()));
  answer('discord:available', () => discord.available);
  answer('discord:show', (_, track: Track | null, playing: boolean, positionMs: number) => {
    if (store.getState().settings.discordPresence && !store.getState().settings.incognitoModeEnabled) discord.show(track, playing, positionMs);
  });
  answer('vault:toggleLike', (_, track: Track) => va.toggleLike(track));
  answer('vault:toggleDislike', (_, track: Track) => va.toggleDislike(track));
  answer('vault:createPlaylist', (_, name: string, description?: string) => va.createPlaylist(name, description));
  answer('vault:setPlaylistCover', (_, playlistId: string, artworkUrl: string | null) => va.setPlaylistCover(playlistId, artworkUrl));
  answer('vault:renamePlaylist', (_, playlistId: string, name: string, description?: string | null) =>
    va.renamePlaylist(playlistId, name, description)
  );
  answer('vault:deletePlaylist', (_, playlistId: string) => va.deletePlaylist(playlistId));
  answer('vault:addTrackToPlaylist', (_, playlistId: string, track: Track) => va.addTrackToPlaylist(playlistId, track));
  answer('vault:removeTrackFromPlaylist', (_, playlistId: string, trackId: string) =>
    va.removeTrackFromPlaylist(playlistId, trackId)
  );
  answer('vault:removeDuplicatesFromPlaylist', (_, playlistId: string) => va.removeDuplicatesFromPlaylist(playlistId));
  answer('vault:reorderPlaylistTrack', (_, playlistId: string, fromIdx: number, toIdx: number) =>
    va.reorderPlaylistTrack(playlistId, fromIdx, toIdx)
  );
  answer('vault:saveQueueAsPlaylist', (_, name: string, tracks: Track[]) => va.saveQueueAsPlaylist(name, tracks));
  answer('vault:updateSettings', (_, patch: Partial<UserSettings>) => va.updateSettings(patch));
  answer('vault:recordSearch', (_, query: string) => va.recordSearch(query));
  answer('vault:removeRecentSearch', (_, query: string) => va.removeRecentSearch(query));
  answer('vault:clearRecentSearches', () => va.clearRecentSearches());
  answer(
    'vault:recordPlay',
    (_, track: Track, durationPlayedMs: number, completed: boolean, context?: string, playSessionId?: string) =>
      va.recordPlay(track, durationPlayedMs, completed, context, playSessionId)
  );
  answer('vault:saveTrackMemory', (_, mem: TrackMemory) => va.saveTrackMemory(mem));
  answer('vault:deleteTrackMemory', (_, trackId: string) => va.deleteTrackMemory(trackId));
  answer(
    'vault:updateTrackMetadata',
    (_, trackId: string, patch: { title: string; artist: string; album?: string | null; artworkUrl?: string | null }) =>
      va.updateTrackMetadata(trackId, patch)
  );
  answer('vault:savePlaybackSnapshot', (_, snap: PlaybackSnapshot | null) => va.savePlaybackSnapshot(snap));

  // Local Folders & Metadata Enricher
  answer('local:pickFolder', async () => {
    const picked = await dialog.showOpenDialog(mainWindow!, {
      properties: ['openDirectory'],
      title: 'Select Windows Music Folder (FLAC, MP3, WAV, M4A, OGG)',
    });
    if (picked.canceled || !picked.filePaths.length) return store.getState();
    const chosen = picked.filePaths[0];
    store.update((draft) => {
      if (!draft.settings.scannedFolders.includes(chosen)) {
        draft.settings.scannedFolders.push(chosen);
      }
    });
    return scanFolders();
  });

  answer('local:scanAll', async () => {
    return scanFolders();
  });

  answer('local:removeFolder', async (_, folder: string) => {
    store.update((draft) => {
      draft.settings.scannedFolders = draft.settings.scannedFolders.filter((f) => f !== folder);
    });
    return scanFolders();
  });

  answer('local:enrichMetadata', (_, title: string, artist: string) =>
    enrichCoverArtFromItunes(title, artist)
  );

  // Music / Streaming / Lyrics / Importer / Cache
  answer('music:fetchArtworkDataUrl', async (event, rawUrl: string) => {
    if (!isTrustedSender(event)) return null;
    try {
      const parsed = new URL(String(rawUrl || ''));
      if (parsed.protocol !== 'https:' || isPrivateOrLocalHostname(parsed.hostname)) {
        return null;
      }
      const res = await fetch(parsed.toString(), {
        redirect: 'manual',
        signal: AbortSignal.timeout(8000),
      });
      if (!res.ok) return null;
      const mime = String(res.headers.get('content-type') || 'image/jpeg').split(';')[0].trim().toLowerCase();
      if (!mime.startsWith('image/')) return null;
      const ab = await res.arrayBuffer();
      if (ab.byteLength === 0 || ab.byteLength > 5 * 1024 * 1024) return null;
      return `data:${mime};base64,${Buffer.from(ab).toString('base64')}`;
    } catch {
      return null;
    }
  });
  answer('music:home', () => innertube.getHomeFeed());
  answer('music:moodCategories', () => innertube.getMoodCategories());
  answer('music:artistDetail', (_, browseId: string) => innertube.getArtistDetail(browseId));
  answer('music:categoryDetail', (_, browseId: string, params?: string | null, title?: string) =>
    innertube.getCategoryContent(browseId, params, title)
  );
  answer('music:search', (_, query: string, filter: SearchFilter) => innertube.searchAll(query, filter));
  answer('music:suggestions', (_, query: string) => innertube.searchSuggestions(query));
  answer('music:browseCollection', (_, browseId: string) => innertube.getBrowseCollection(browseId));
  answer('music:radioNext', async (_, videoId: string) => {
    const tracks = await innertube.getNextRadio(videoId);
    const disliked = new Set((store.getState().dislikedTracks || []).map((t) => t.id));
    return tracks.filter((t) => !disliked.has(t.id));
  });
  answer('music:smartRadio', async (_, videoId: string, seedArtist?: string) => {
    const tracks = await innertube.getSmartMixRadio(videoId, seedArtist);
    const disliked = new Set((store.getState().dislikedTracks || []).map((t) => t.id));
    return tracks.filter((t) => !disliked.has(t.id));
  });
  answer('music:getPlaybackUrl', (_, track: Track) => mediaServer.getStreamUrl(track));
  answer('music:albumAudio', (_, track: Track) => innertube.findAlbumAudio(track));
  answer('music:musicVideo', (_, track: Track) => innertube.findMusicVideo(track));
  answer('music:heatmapHook', (_, videoId: string, durationMs: number) => innertube.heatmapHook(String(videoId), Number(durationMs) || 0));
  answer('music:warm', async (_, track: Track, videoHeight?: number) => {
    if (track?.sourceType !== 'STREAM' || !track.id) return false;
    await mediaServer.warmAudio(track.id, track.title, track.artist).catch(() => null);
    if (videoHeight) await mediaServer.warmVideo(track.id, Number(videoHeight)).catch(() => null);
    return true;
  });
  answer('music:soon', async (_, track: Track) => {
    if (track?.sourceType !== 'STREAM' || !track.id) return false;
    await innertube.resolveAudioStream(track.id, false, track.title, track.artist, store.getState().settings.qualityPreference || 'HIGHEST_OPUS');
    return true;
  });
  answer('music:videoUrl', (_, videoId: string, maxHeight: number) => mediaServer.getVideoUrl(String(videoId), Number(maxHeight) || 360));

  answer('music:toggleDownload', async (_, track: Track) => {
    if (track.sourceType === 'LOCAL') return store.getState();
    const state = store.getState();
    const existing = state.downloadedFiles[track.id];
    if (existing) {
      try {
        const downloadsRoot = path.resolve(store.getDownloadsDir()) + path.sep;
        const resolvedExisting = path.resolve(existing);
        if (resolvedExisting.startsWith(downloadsRoot) && fs.existsSync(resolvedExisting)) {
          fs.unlinkSync(resolvedExisting);
        }
      } catch {
        // ignore
      }
      return store.update((draft) => {
        delete draft.downloadedFiles[track.id];
        draft.downloadedTracks = draft.downloadedTracks.filter((t) => t.id !== track.id);
      });
    }
    const savedPath = await mediaServer.downloadTrackOffline(track);
    const next = store.update((draft) => {
      draft.downloadedFiles[track.id] = savedPath;
      draft.downloadedTracks = [
        { ...track, isDownloaded: true, addedAt: Date.now() },
        ...draft.downloadedTracks.filter((t) => t.id !== track.id),
      ];
    });
    queueActivity('DOWNLOAD_OFFLINE', track.id, track.title, track.artist);
    return next;
  });

  answer('music:readDownloadedBytes', async (_, trackId: string) => {
    const state = store.getState();
    const filePath = state.downloadedFiles[trackId];
    if (!filePath || !fs.existsSync(filePath)) return null;
    return mediaServer.readDownloadedBytes(filePath);
  });

  answer('music:saveExportedMp3', async (_, track: Track, mp3Bytes: Uint8Array) =>
    mediaServer.saveExportedMp3(track, mp3Bytes)
  );

  answer('cache:getStats', () => mediaServer.getCacheStats());
  answer('cache:clear', async () => {
    await mediaServer.clearAudioCache();
    return mediaServer.getCacheStats();
  });

  answer('music:importPlaylist', async (_, rawInput: string, customName?: string) => {
    // If Spotify is connected and user pasted a Spotify playlist link, use full paginated Spotify API (not 100-track embed)!
    const importStep = (done: number, total: number) => mainWindow && !mainWindow.isDestroyed() && mainWindow.webContents.send('music:importStep', done, total);
    const trimmed = rawInput.trim();
    const spMatch = trimmed.match(/open\.spotify\.com\/(?:intl-[a-z-]+\/)?playlist\/([A-Za-z0-9]+)/i) ||
      trimmed.match(/^spotify:playlist:([A-Za-z0-9]+)/i);
    const hasSp = Boolean(store.getState().accounts?.spotify?.accessToken || store.getState().accounts?.spotify?.refreshToken);
    let pl: ImportedPlaylist;
    if (spMatch && hasSp) {
      const spId = spMatch[1];
      const stubs = await oauth.fetchSpotifyStubs(spId, false);
      if (!stubs.length) throw new Error('Could not read tracks from this Spotify playlist.');
      const { matched, unmatched } = await innertube.matchStubsDetailed(stubs, importStep);
      if (!matched.length) throw new Error('Could not match Spotify tracks on YouTube Music.');
      const artList = matched.map((t) => t.artworkUrl).filter((x): x is string => Boolean(x));
      pl = {
        id: `pl_${Date.now()}`,
        name: customName?.trim() || 'Spotify Playlist',
        description: `Synced from Spotify (${matched.length}/${stubs.length} matched)`,
        artworkUrl: artList[0] || null,
        collageArtworkUrls: Array.from(new Set(artList)).slice(0, 4),
        isLocal: true,
        isEditable: true,
        tracks: matched,
        createdAt: Date.now(),
        updatedAt: Date.now(),
        sourceProvider: 'spotify',
        sourceId: spId,
        sourceUrl: `https://open.spotify.com/playlist/${spId}`,
        lastSyncedAt: Date.now(),
        unmatched,
        total: stubs.length,
      };
    } else {
      pl = await innertube.importFromInput(rawInput, customName, importStep);
    }
    const { unmatched = [], total = pl.tracks.length, note, ...clean } = pl;
    const saved = store.upsertImportedPlaylist(clean);
    const vault = store.getState();
    queueActivity('PLAYLIST_IMPORT', saved.id, saved.name, `${saved.tracks.length} tracks`);
    cloud.scheduleSync();
    return { playlist: saved, vault, unmatched, total, note: note || null };
  });

  answer('music:lyrics', (_, track: Track) =>
    lyricsAndSponsor.getLyrics(track.id, track.title, track.artist, track.album, track.durationMs)
  );
  answer('music:translateLyrics', (_, lines: string[], targetLang = 'en') =>
    lyricsAndSponsor.translateLines(lines, targetLang)
  );
  answer('music:sponsorSegments', (_, videoId: string) =>
    lyricsAndSponsor.getSponsorSegments(videoId)
  );
  answer('music:savePoster', async (_, dataUrl: string, defaultFilename: string) => {
    const res = await dialog.showSaveDialog(mainWindow!, {
      defaultPath: defaultFilename,
      filters: [{ name: 'PNG Image', extensions: ['png'] }],
    });
    if (res.canceled || !res.filePath) return null;
    const base64 = dataUrl.replace(/^data:image\/png;base64,/, '');
    await fs.promises.writeFile(res.filePath, Buffer.from(base64, 'base64'));
    return res.filePath;
  });

  // Backup Export / Import
  answer('backup:export', async () => {
    const res = await dialog.showSaveDialog(mainWindow!, {
      defaultPath: `groove-library-backup-${new Date().toISOString().slice(0, 10)}.json`,
      filters: [{ name: 'Groove Backup JSON', extensions: ['json'] }],
    });
    if (res.canceled || !res.filePath) return null;
    cloud.exportBackupToFile(res.filePath);
    return res.filePath;
  });

  answer('backup:import', async () => {
    const res = await dialog.showOpenDialog(mainWindow!, {
      properties: ['openFile'],
      filters: [{ name: 'Groove Backup JSON', extensions: ['json'] }],
    });
    if (res.canceled || !res.filePaths.length) return null;
    const result = cloud.importBackupFromFile(res.filePaths[0]);
    cloud.scheduleSync();
    return result;
  });

  // Cloud Sync / Jam / Blend / Wrapped / Updates / Shared Playlists
  answer('app:reportError', (_, kind: string, detail: string) => {
    writeCrashLog(String(kind || 'renderer'), String(detail || '').slice(0, 4000));
  });
  answer('cloud:register', async (_, email: string, pw: string, name: string) => {
    const res = await cloud.register(email, pw, name);
    return res;
  });
  answer('cloud:login', async (_, email: string, pw: string) => {
    const res = await cloud.login(email, pw);
    return res;
  });
  answer('cloud:requestPasswordReset', (_, email: string) => cloud.requestPasswordReset(email));
  answer('cloud:confirmPasswordReset', (_, email: string, code: string, pw: string) =>
    cloud.confirmPasswordReset(email, code, pw)
  );
  answer('cloud:downloadAndRunUpdate', async (event, installerUrl?: string) => {
    if (!isTrustedSender(event)) throw new Error('Untrusted caller.');
    const serverInfo = await cloud.checkForAppUpdates();
    const targetUrl = String(serverInfo.directInstallerUrl || installerUrl || '').trim();
    const expectedSha = String(serverInfo.sha256 || '').trim();
    const parsed = new URL(targetUrl);
    const host = parsed.hostname.toLowerCase();
    const trustedHost =
      host === 'groove-studio-app.vercel.app' ||
      host === 'groove-core-api.vercel.app' ||
      host === 'groove-music-studio.vercel.app' ||
      host === 'groove-apk.vercel.app' ||
      host === 'groove-v3-api.vercel.app' ||
      host.endsWith('.onrender.com') ||
      host === 'github.com' ||
      host === 'objects.githubusercontent.com' ||
      host === 'release-assets.githubusercontent.com';
    if (parsed.protocol !== 'https:' || !trustedHost || isPrivateOrLocalHostname(host)) {
      throw new Error('Untrusted update URL.');
    }
    if (!/^[a-f0-9]{64}$/i.test(expectedSha)) {
      // Refuse unsigned installer download/execution; fall back to opening official release page in browser.
      await shell.openExternal(serverInfo.websiteUrl || `${WEBSITE_URL}/#download`);
      throw new Error('Opened Groove website because installer checksum is unavailable.');
    }
    // As long as it keeps coming it may take as long as it needs; a minute of silence ends it.
    const stop = new AbortController();
    let quiet = setTimeout(() => stop.abort(), 60_000);
    const res = await fetch(parsed.toString(), { signal: stop.signal });
    if (!res.ok || !res.body) throw new Error(`The download failed (${res.status}). Try again.`);
    const size = Number(res.headers.get('content-length')) || 0;
    const parts: Buffer[] = [];
    let got = 0;
    try {
      for await (const piece of res.body as unknown as AsyncIterable<Uint8Array>) {
        clearTimeout(quiet);
        quiet = setTimeout(() => stop.abort(), 60_000);
        parts.push(Buffer.from(piece));
        got += piece.length;
        event.sender.send('cloud:updateProgress', got, size);
      }
    } catch {
      throw new Error('The connection dropped while downloading. Try again.');
    } finally {
      clearTimeout(quiet);
    }
    const buf = Buffer.concat(parts);
    const digest = crypto.createHash('sha256').update(buf).digest('hex');
    if (digest.toLowerCase() !== expectedSha.toLowerCase()) {
      throw new Error('Downloaded installer failed SHA-256 verification.');
    }
    const filename = path.basename(parsed.pathname).replace(/[^A-Za-z0-9._-]/g, '_') || 'Groove-Setup-Update.exe';
    const dest = path.join(app.getPath('downloads'), filename);
    await fs.promises.writeFile(dest, buf);
    if (dest.toLowerCase().endsWith('.exe')) {
      const errMsg = await shell.openPath(dest);
      if (errMsg) throw new Error(errMsg);
    } else {
      shell.showItemInFolder(dest);
    }
    return dest;
  });
  answer('cloud:logout', async () => {
    const res = await cloud.logout();
    return res;
  });
  answer('cloud:deleteAccount', async () => {
    const res = await cloud.deleteAccount();
    return res;
  });
  answer('cloud:switchAccount', async (_, userId: string) => {
    const res = await cloud.switchAccount(userId);
    return res;
  });
  answer('cloud:removeSavedAccount', (_, userId: string) => cloud.removeSavedAccount(userId));
  answer('cloud:dismissMessage', (_, messageId: string) => cloud.dismissMessage(messageId));
  answer('cloud:updateProfile', (_, patch: { username?: string; avatarIndex?: number; avatarColorArgb?: number }) =>
    cloud.updateProfile(patch)
  );
  answer('cloud:syncNow', () => cloud.syncBidirectional());
  answer('cloud:ai', (_, task: string, input: Record<string, unknown>) => cloud.ai(task, input));
  // The chat reply streams back to the page as it's written.
  answer('cloud:aiChatStream', (event, requestId: string, message: string) =>
    cloud.aiChatStream(String(message || ''), (evt) => {
      if (!event.sender.isDestroyed()) event.sender.send('cloud:aiChatEvent', requestId, evt);
    })
  );
  answer('cloud:social', (_, method: 'GET' | 'POST' | 'PUT', path: string, body?: unknown) => cloud.social(method, path, body));
  answer('cloud:publicPlaylists', (_, q: string, sort: 'steals' | 'new') => cloud.publicPlaylists(q, sort));
  answer('cloud:publicPlaylist', (_, id: string) => cloud.publicPlaylist(id));
  answer('cloud:myPublicPlaylists', () => cloud.myPublicPlaylists());
  answer('cloud:publishPlaylist', (_, id: string) => cloud.publishPlaylist(id));
  answer('cloud:unpublishPlaylist', (_, id: string) => cloud.unpublishPlaylist(id));
  answer('cloud:stealPlaylist', (_, id: string) => cloud.stealPlaylist(id));
  answer('cloud:lyricsOffset', (_, videoId: string) => cloud.getLyricsOffset(videoId));
  answer('cloud:submitLyricsOffset', (_, videoId: string, offsetMs: number | null) =>
    cloud.submitLyricsOffset(videoId, offsetMs)
  );
  answer('cloud:refreshSession', () => cloud.refreshSession());
  answer('cloud:presence', (_, track: Track | null, playing: boolean, left?: { positionMs: number; queue: Track[] }) =>
    cloud.sendPresence(track, playing, left)
  );
  answer('cloud:adminOverview', () => cloud.fetchAdminOverview());
  answer('cloud:adminUserDetail', (_, userId: string) => cloud.fetchAdminUserDetail(userId));
  answer('cloud:adminCreateMessage', (_, payloadOrTitle: any, body?: string, type?: string) =>
    cloud.adminCreateMessage(payloadOrTitle, body, type)
  );
  answer('cloud:adminToggleMessage', (_, id: string, active: boolean) =>
    cloud.adminToggleMessage(id, active)
  );
  answer('cloud:adminDeleteMessage', (_, id: string) =>
    cloud.adminDeleteMessage(id)
  );
  answer('cloud:checkVersion', () => cloud.checkForAppUpdates());
  answer('cloud:wrapped', (_, year?: number) => cloud.fetchWrappedStats(year));
  answer('cloud:sharePlaylist', (_, pl: Playlist, owner: string) => cloud.createSharePlaylist(pl, owner));
  answer('cloud:getSharedPlaylist', (_, code: string) => cloud.getSharedPlaylist(code));
  answer('cloud:contributeSharedPlaylist', (_, code: string, tr: Track, by: string) =>
    cloud.contributeToSharedPlaylist(code, tr, by)
  );

  // Connected Accounts (Google / YouTube Music Sign-In + Multi-Playlist Import)
  answer('accounts:status', () => oauth.getAccountsStatus());
  answer('accounts:connectYouTubeBrowser', () =>
    oauth.connectYouTubeBrowser(mainWindow)
  );
  answer('accounts:connectGoogleOAuth', async (_, signInToGroove?: boolean) => {
    const res = await oauth.connectGoogleOAuth(Boolean(signInToGroove));
    return res;
  });
  answer('accounts:disconnect', (_, service: 'spotify' | 'youtube') =>
    oauth.disconnect(service)
  );
  answer('accounts:listPlaylists', (_, service: 'spotify' | 'youtube') =>
    oauth.listPlaylists(service)
  );
  answer('accounts:importPlaylists', (_, service: 'spotify' | 'youtube', selection: any[]) =>
    oauth.importPlaylists(service, selection, (progress) => {
      if (mainWindow && !mainWindow.isDestroyed()) {
        mainWindow.webContents.send('accounts:importProgress', progress);
      }
    })
  );
  answer('accounts:cancelImport', () => oauth.cancelImport());
  answer('accounts:refreshPlaylist', (_, playlistId: string) =>
    oauth.refreshPlaylistFromSource(playlistId)
  );
}

app.setAsDefaultProtocolClient('groove');

if (!isSmokeTest) {
  const gotLock = app.requestSingleInstanceLock();
  if (!gotLock) {
    app.quit();
  } else {
    app.on('second-instance', (_, argv) => {
      const link = extractDeepLinkArg(argv);
      if (link) {
        if (mainWindow && !mainWindow.isDestroyed()) {
          mainWindow.webContents.send('app:deepLink', link);
        } else {
          pendingDeepLink = link;
        }
      }
      if (mainWindow) {
        if (mainWindow.isMinimized()) mainWindow.restore();
        mainWindow.show();
        mainWindow.focus();
      }
    });
  }
}

app.whenReady().then(async () => {
  store = new VaultStore();
  innertube = new InnerTubeService();
  innertube.primeStreams();
  mediaServer = new LocalMediaServer(store, innertube);
  cloud = new CloudService(store);
  // The last known address works at once; a newer one is looked up while the window opens.
  const address = cloud.loadServerConfig();
  innertube.setRegion(store.getState().settings.region);
  oauth = new OAuthService(store, cloud, innertube);
  lyricsAndSponsor = new LyricsAndSponsorService(store);
  cloud.setUpdateRequiredListener((info) => {
    mainWindow?.webContents.send('cloud:updateRequired', info);
  });

  cloud.setSignedOutListener(() => pushVault());
  innertube.onReplaced = (gone, track) => {
    actions?.replaceTrack(gone.id, track);
    pushVault();
    mainWindow?.webContents.send('music:repaired', gone, track);
  };

  await mediaServer.start();
  mediaServer.relinkArtwork();
  registerIpc();
  createWindow();
  createTray();

  void (async () => {
    await address;
    await cloud.syncBidirectional();
    pushVault();
    await scanFolders();
    pushVault();
  })();

  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow();
    else mainWindow?.show();
  });
});

let flushedBeforeQuit = false;
app.on('before-quit', (e) => {
  isQuitting = true;
  // Send library changes still waiting for their batch (a few seconds at most).
  store?.flush();
  if (!flushedBeforeQuit && cloud && store.getState().account.token) {
    flushedBeforeQuit = true;
    e.preventDefault();
    const last = Promise.all([actions?.flushPlays(), cloud.flushNow()]);
    void Promise.race([last, new Promise((r) => setTimeout(r, 4000))]).finally(() => app.quit());
    return;
  }
  store?.flush();
  discord.stop();
  globalShortcut.unregisterAll();
  mediaServer?.stop();
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin' && !store?.getState().settings.minimizeToTray) {
    app.quit();
  }
});
