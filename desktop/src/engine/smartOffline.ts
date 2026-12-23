/*
 * Smart offline: keeps the songs you play most on the device, up to a size you choose, and lets go of
 * the ones you've moved on from. Songs you saved yourself are never touched.
 */
import type { Track, VaultState } from '../../electron/types';
import { finish } from './forYou';

const KEY = 'groove.smartOffline';
const DAY = 86_400_000;
export const smartIds = (): string[] => {
  try {
    return JSON.parse(localStorage.getItem(KEY) || '[]');
  } catch {
    return [];
  }
};
const keep = (ids: string[]) => localStorage.setItem(KEY, JSON.stringify(ids));

/** About how much one song takes, in megabytes (160 kbps). */
export const sizeOf = (t: Track) => ((t.durationMs || 210_000) / 60_000) * 1.2;

/** The songs worth having without internet, best first, within the size. Pure. */
export function pickOffline(v: Pick<VaultState, 'listeningHistory' | 'likedTracks' | 'dislikedTracks' | 'playlists'>, maxMb: number, now: number): Track[] {
  const score = new Map<string, number>();
  const songs = new Map<string, Track>();
  const never = new Set((v.dislikedTracks || []).map((t) => t.id));
  for (const t of [...v.playlists.flatMap((p) => p.tracks), ...v.likedTracks]) if (t.sourceType === 'STREAM') songs.set(t.id, t);
  for (const h of v.listeningHistory) {
    if (h.sourceType !== 'STREAM') continue;
    if (!songs.has(h.trackId)) songs.set(h.trackId, { id: h.trackId, title: h.title, artist: h.artist, album: h.album ?? null, artworkUrl: h.artworkUrl ?? null, durationMs: h.durationMs, sourceType: 'STREAM', streamQuality: { codec: 'OPUS', bitrateKbps: 160, isLossless: false }, addedAt: h.playedAt });
    score.set(h.trackId, (score.get(h.trackId) || 0) + finish(h) * Math.exp(-(now - h.playedAt) / (30 * DAY)));
  }
  v.likedTracks.slice(0, 300).forEach((t, i) => t.sourceType === 'STREAM' && score.set(t.id, (score.get(t.id) || 0) + 0.8 * Math.exp(-i / 60)));
  let left = maxMb;
  const out: Track[] = [];
  for (const [id, s] of [...score].sort((a, b) => b[1] - a[1])) {
    const t = songs.get(id);
    if (!t || s <= 0.05 || never.has(id)) continue;
    const mb = sizeOf(t);
    if (mb > left) break;
    left -= mb;
    out.push(t);
  }
  return out;
}

let running = false;
/**
 * Brings the device in line with the list, one song at a time, while `ok()` says it may (Wi-Fi, still
 * switched on). Returns the newest library, or null when nothing changed.
 */
export async function runSmartOffline(v: VaultState, ok: () => boolean): Promise<VaultState | null> {
  const max = v.settings.smartOfflineMb || 0;
  if (running) return null;
  running = true;
  let next: VaultState | null = null;
  try {
    const mine = new Set(smartIds());
    const saved = new Set(v.downloadedTracks.map((t) => t.id));
    const want = max > 0 ? pickOffline(v, max, Date.now()) : [];
    const wanted = new Set(want.map((t) => t.id));
    const toggle = (t: Track) => window.grooveDesktop.music.toggleOfflineDownload(t, true);
    for (const t of v.downloadedTracks) {
      if (!mine.has(t.id) || wanted.has(t.id)) continue;
      next = await toggle(t).catch(() => next);
      mine.delete(t.id);
      keep([...mine]);
    }
    for (const t of want) {
      if (!ok()) break;
      if (saved.has(t.id)) continue;
      try {
        next = await toggle(t);
        mine.add(t.id);
        keep([...mine]);
      } catch {
        /* This one won't come: the next. */
      }
    }
  } finally {
    running = false;
  }
  return next;
}
/** Saved by hand after all: from now on it's yours to keep. */
export const nowMine = (id: string) => keep(smartIds().filter((x) => x !== id));
