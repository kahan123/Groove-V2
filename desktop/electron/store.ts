import fs from 'fs';
import path from 'path';
import { app } from 'electron';
import { decryptVaultSecretsFromDisk, encryptVaultSecretsForDisk } from './secretVault';
import { Playlist, VaultState } from './types';
import {
  createEmptyVault as createEmptyVaultModel,
  dedupePlaylist,
  getDefaultSettings as getDefaultSettingsModel,
  needsDarkDefaultMigration,
  normalizeVault,
} from './vaultModel';

function defaultMusicDir(): string {
  try {
    return app.getPath('music');
  } catch {
    return '';
  }
}

export function getDefaultSettings() {
  return getDefaultSettingsModel(defaultMusicDir());
}

export function createEmptyVault(): VaultState {
  return createEmptyVaultModel('win', defaultMusicDir());
}


export class VaultStore {
  private readonly dirPath: string;
  private readonly filePath: string;
  private readonly lyricsPath: string;
  private lyricsSaved = '';
  private saveTimer: NodeJS.Timeout | null = null;
  private readonly downloadsDir: string;
  private readonly audioCacheDir: string;
  private readonly artworkCacheDir: string;
  private state: VaultState;

  constructor() {
    const userData = app.getPath('userData');
    this.dirPath = userData;
    this.filePath = path.join(userData, 'groove-vault.json');
    this.lyricsPath = path.join(userData, 'groove-lyrics.json');
    this.downloadsDir = path.join(userData, 'downloads');
    this.audioCacheDir = path.join(userData, 'audio-cache');
    this.artworkCacheDir = path.join(userData, 'local-artwork');
    fs.mkdirSync(this.dirPath, { recursive: true });
    fs.mkdirSync(this.downloadsDir, { recursive: true });
    fs.mkdirSync(this.audioCacheDir, { recursive: true });
    fs.mkdirSync(this.artworkCacheDir, { recursive: true });
    this.state = this.loadFromDisk();
  }

  getArtworkCacheDir(): string {
    return this.artworkCacheDir;
  }

  getDownloadsDir(): string {
    return this.downloadsDir;
  }

  getAudioCacheDir(): string {
    return this.audioCacheDir;
  }

  getPublicMp3ExportsDir(): string {
    let dlDir = '';
    try {
      dlDir = path.join(app.getPath('downloads'), 'Groove Music');
    } catch {
      dlDir = path.join(this.dirPath, 'exports');
    }
    fs.mkdirSync(dlDir, { recursive: true });
    return dlDir;
  }

  private loadFromDisk(): VaultState {
    const fallback = createEmptyVault();
    try {
      if (!fs.existsSync(this.filePath)) {
        this.saveSync(fallback);
        return fallback;
      }
      const raw = fs.readFileSync(this.filePath, 'utf8');
      const parsed = JSON.parse(raw) as Partial<VaultState>;
      const shouldMigrateToDarkDefault = needsDarkDefaultMigration(parsed);
      const restored = normalizeVault(parsed, fallback);
      const clean = decryptVaultSecretsFromDisk(restored);
      try {
        if (fs.existsSync(this.lyricsPath)) clean.lyricsCache = { ...(JSON.parse(fs.readFileSync(this.lyricsPath, 'utf8')) || {}), ...clean.lyricsCache };
      } catch {
        // Lyrics are only a cache: they can be fetched again.
      }
      if (shouldMigrateToDarkDefault) {
        this.saveSync(clean);
      }
      return clean;
    } catch {
      try {
        if (fs.existsSync(this.filePath)) {
          fs.copyFileSync(this.filePath, `${this.filePath}.corrupt.${Date.now()}.bak`);
        }
      } catch {
        // Ignore backup failure
      }
      return fallback;
    }
  }

  private write(file: string, text: string): void {
    const tmp = `${file}.tmp`;
    fs.writeFileSync(tmp, text, 'utf8');
    fs.renameSync(tmp, file);
  }

  private saveSync(next: VaultState): void {
    const { lyricsCache, ...sealed } = encryptVaultSecretsForDisk(next);
    this.write(this.filePath, JSON.stringify({ ...sealed, lyricsCache: {} }));
    // Lyrics are big and rarely change, so they have a file of their own.
    const keys = Object.keys(lyricsCache || {});
    const mark = `${keys.length}:${keys[keys.length - 1] || ''}`;
    if (mark !== this.lyricsSaved) {
      this.write(this.lyricsPath, JSON.stringify(lyricsCache || {}));
      this.lyricsSaved = mark;
    }
  }

  /** Many small changes in a row become one write, at most two seconds later. */
  private scheduleSave(): void {
    if (this.saveTimer) return;
    this.saveTimer = setTimeout(() => this.flush(), 2000);
  }

  /** Writes anything not yet on disk. Called on the way out, and after signing in or out. */
  flush(): void {
    if (this.saveTimer) clearTimeout(this.saveTimer);
    this.saveTimer = null;
    try {
      this.saveSync(this.state);
    } catch {
      // The disk may be full or the file held open by a virus scanner: try again shortly.
      this.scheduleSave();
    }
  }

  getState(): VaultState {
    return this.state;
  }

  update(mutator: (draft: VaultState) => void): VaultState {
    mutator(this.state);
    this.state.vaultUpdatedAt = Date.now();
    this.scheduleSave();
    return this.state;
  }

  replaceState(next: VaultState): VaultState {
    this.state = next;
    this.flush();
    return this.state;
  }

  /**
   * Adds or updates an imported playlist safely without dropping existing tracks
   * unless explicitly tombstoned in removedTrackIds.
   */
  upsertImportedPlaylist(pl: Playlist): Playlist {
    let saved: Playlist = pl;
    this.update((draft) => {
      const idx = draft.playlists.findIndex(
        (existing) =>
          existing.id === pl.id ||
          (Boolean(pl.sourceProvider) &&
            Boolean(pl.sourceId) &&
            existing.sourceProvider === pl.sourceProvider &&
            existing.sourceId === pl.sourceId)
      );
      if (idx === -1) {
        draft.playlists.unshift(pl);
        saved = pl;
        return;
      }
      const existing = draft.playlists[idx];
      const tombMap = new Map<string, number>();
      for (const t of [...(existing.removedTrackIds || []), ...(pl.removedTrackIds || [])]) {
        tombMap.set(t.id, Math.max(tombMap.get(t.id) || 0, Number(t.deletedAt || 0)));
      }
      const seen = new Set(pl.tracks.map((t) => t.id));
      const preservedOld = existing.tracks.filter(
        (t) => !seen.has(t.id) && (tombMap.get(t.id) || 0) < Math.max(1, t.addedAt || 0)
      );
      const mergedTracks = [...pl.tracks, ...preservedOld];
      const artList = Array.from(
        new Set(mergedTracks.map((t) => t.artworkUrl).filter((x): x is string => Boolean(x)))
      ).slice(0, 4);
      const now = Date.now();
      saved = {
        ...existing,
        ...pl,
        id: existing.id,
        artworkUrl: pl.artworkUrl || existing.artworkUrl || artList[0] || null,
        collageArtworkUrls: artList,
        createdAt: Math.min(existing.createdAt || now, pl.createdAt || now),
        updatedAt: now,
        lastSyncedAt: pl.lastSyncedAt || now,
        removedTrackIds: Array.from(tombMap.entries()).map(([id, deletedAt]) => ({ id, deletedAt })),
        tracks: mergedTracks,
      };
      draft.playlists[idx] = saved;
    });
    return saved;
  }

  removeDuplicateTracksFromPlaylist(playlistId: string): { removedCount: number; state: VaultState } {
    let removedCount = 0;
    const state = this.update((draft) => {
      removedCount = dedupePlaylist(draft, playlistId);
    });
    return { removedCount, state };
  }
}
