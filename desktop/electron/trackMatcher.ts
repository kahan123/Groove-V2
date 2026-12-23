/*
 * Is this search result really the song that was asked for? The same rules as the Android app
 * (TrackMatcher.kt): title, artist and length each count, a live, cover or sped-up version counts as a
 * different song, and when nothing is close enough the song is reported as not found. Pure.
 */
import type { Track } from './types';

export interface SongStub {
  title: string;
  artist: string;
  durationMs?: number;
}

/** Below this a match is more likely wrong than right. */
export const MIN_SCORE = 0.55;
/** At or above this, a songs-only search needs no second look. */
export const CONFIDENT_SCORE = 0.8;

const VARIANTS = ['live', 'remix', 'cover', 'karaoke', 'instrumental', 'acoustic', 'sped up', 'speed up', 'slowed', 'nightcore', '8d', 'reverb', 'demo', 'lofi', 'lo fi', 'mashup', 'bass boosted'];

/** Lower case, no accents or punctuation. Vowel signs in Hindi, Punjabi and others are kept: they are letters there. */
export const normalize = (text: string) =>
  text
    .normalize('NFKD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/[^\p{L}\p{M}\p{N}]+/gu, ' ')
    .trim();

/** The title without "(feat. X)", "[Remastered 2011]" or " - Radio Edit". */
export function coreTitle(title: string): string {
  const bare = title
    .replace(/\s*[([][^)\]]*[)\]]/g, '')
    .replace(/\s+[-–—]\s+.*$/, '')
    .replace(/\s+(feat\.?|ft\.?|featuring)\s+.*$/i, '');
  return normalize(bare) || normalize(title);
}

export const splitArtists = (artist: string) =>
  Array.from(new Set(artist.split(/\s*(?:,|&|\band\b|\bx\b|\bfeat\.?|\bft\.?|\bfeaturing\b|\bwith\b|;|\/)\s*/i).map(normalize).filter(Boolean)));

const words = (s: string) => new Set(s.split(' ').filter(Boolean));

export function scoreMatch(want: SongStub, got: Pick<Track, 'title' | 'artist' | 'durationMs'>): number {
  const a = coreTitle(want.title);
  const b = coreTitle(got.title);
  let title = 0;
  if (a && b) {
    if (a === b) title = 1;
    else if (Math.min(a.length, b.length) >= 4 && (a.includes(b) || b.includes(a))) title = 0.85;
    else {
      const wa = words(a);
      const wb = words(b);
      title = [...wa].filter((w) => wb.has(w)).length / Math.max(wa.size, wb.size);
    }
  }
  const wanted = splitArtists(want.artist);
  const who = ` ${normalize(got.artist)} `;
  const named = ` ${normalize(got.title)} `;
  const there = (x: string) => who.includes(` ${x} `) || named.includes(` ${x} `) || who.replace(/ /g, '').includes(x.replace(/ /g, ''));
  const artist = !wanted.length ? 0.5 : there(wanted[0]) ? 0.75 + 0.25 * (wanted.slice(1).filter(there).length / Math.max(1, wanted.length - 1)) : 0.5 * (wanted.filter(there).length / wanted.length);
  let length = 0.5;
  if (want.durationMs && got.durationMs) {
    const off = Math.abs(want.durationMs - got.durationMs);
    length = off <= 3000 ? 1 : off <= 8000 ? 0.75 : off <= 20000 ? 0.35 : 0;
  }
  const rawWant = ` ${normalize(want.title)} `;
  const extra = VARIANTS.filter((v) => named.includes(` ${v} `) && !rawWant.includes(` ${v} `)).length * 0.25;
  const missing = VARIANTS.filter((v) => rawWant.includes(` ${v} `) && !named.includes(` ${v} `)).length * 0.15;
  return title * 0.5 + artist * 0.3 + length * 0.2 - extra - missing;
}

/** The best of the candidates with its score, or null when none is close enough. */
export function bestMatch(want: SongStub, candidates: Track[]): { track: Track; score: number } | null {
  let best: { track: Track; score: number } | null = null;
  for (const track of candidates) {
    const score = scoreMatch(want, track);
    if (!best || score > best.score) best = { track, score };
  }
  return best && best.score >= MIN_SCORE ? best : null;
}
