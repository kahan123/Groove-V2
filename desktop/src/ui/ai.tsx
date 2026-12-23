/*
 * Small helpers around Groove AI that several screens share.
 */
import { COVER_TONES, PorcelainCover } from './cover';
import type { Track } from '../../electron/types';
import { bridge, type useEng } from '../engine/useEngine';

const MOTIFS = ['waves', 'sun', 'moon', 'rain', 'stars', 'petals', 'rings', 'hills', 'grid', 'flame'];
export function coverFor(text: string): string {
  let h = 2166136261;
  for (const ch of text) h = Math.imul(h ^ ch.charCodeAt(0), 16777619) >>> 0;
  const tones = Object.keys(COVER_TONES);
  return `groove-cover:${MOTIFS[h % MOTIFS.length]}:${tones[(h >>> 8) % tones.length]}:${1 + (h % 9999)}`;
}

/** Saves songs as a new playlist with a name, description and cover. */
export async function saveAiPlaylist(e: ReturnType<typeof useEng>, name: string, description: string, tracks: Track[], cover: string | null) {
  let v = await bridge().vault.saveQueueAsPlaylist(name, tracks);
  const pl = [...v.playlists].sort((a, b) => b.createdAt - a.createdAt).find((p) => p.name === name.trim());
  if (pl) {
    v = await bridge().vault.renamePlaylist(pl.id, name, description || null);
    if (cover) v = await bridge().vault.setPlaylistCover(pl.id, cover);
  }
  e.setVault(v);
  return pl;
}

/** Mixes added songs evenly through the kept ones. */
export function interleave(kept: Track[], added: Track[]): Track[] {
  if (!kept.length) return added;
  const out: Track[] = [];
  const every = Math.max(1, Math.round(kept.length / Math.max(1, added.length)));
  let a = 0;
  kept.forEach((t, i) => {
    out.push(t);
    if ((i + 1) % every === 0 && a < added.length) out.push(added[a++]);
  });
  return out.concat(added.slice(a));
}

// ------------------------------------------------------------------ Jam: finish the line
export async function lyricLinesFor(track: Track): Promise<string[]> {
  try {
    const l = await bridge().music.getLyrics(track);
    const lines = l.syncedLines?.length ? l.syncedLines.map((x) => x.text) : (l.plainText || '').split('\n');
    return Array.from(new Set(lines.map((x) => x.trim()).filter((x) => x && x !== '♪'))).slice(0, 40);
  } catch {
    return [];
  }
}
