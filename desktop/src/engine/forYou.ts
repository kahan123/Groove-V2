import type { PlayHistoryRecord, Track } from '../../electron/types';

/*
 * What you'd like to hear now, worked out on your own device. It looks at what you play to the end,
 * what you skip, what you've liked, how long ago, and what time of day you play it; picks a few songs
 * to start from; asks for music near each of them; then sorts what comes back. Pure, so it's tested.
 */
export interface Seed {
  id: string;
  title: string;
  artist: string;
  weight: number;
}
export interface Suggestion {
  track: Track;
  /** The song of yours that led here. */
  because: string;
}

const DAY = 86_400_000;
export const mainArtist = (a: string) => a.split(/,|&|\bfeat\.?|\bft\.?/i)[0].trim();
const nobody = (a: string) => !a || /^(unknown artist|local audio|various artists)$/i.test(a);

/** 1 for a song heard to the end, below zero for one that was skipped. */
export function finish(h: { durationPlayedMs: number; durationMs?: number | null }): number {
  if (!h.durationMs) return h.durationPlayedMs > 90_000 ? 0.8 : 0.3;
  const k = h.durationPlayedMs / h.durationMs;
  return k < 0.2 ? -0.7 : Math.min(1, 0.15 + k);
}

/** How close two hours are on the clock: 1 for the same hour, 0 from five hours apart. */
const near = (a: number, b: number) => {
  const d = Math.abs(a - b);
  return Math.max(0, 1 - Math.min(d, 24 - d) / 5);
};

/** How much each artist means to you right now. */
export function taste(history: PlayHistoryRecord[], likes: Track[], now: number): Map<string, number> {
  const hour = new Date(now).getHours();
  const out = new Map<string, number>();
  const add = (artist: string, v: number) => {
    const a = mainArtist(artist);
    if (!nobody(a)) out.set(a, (out.get(a) || 0) + v);
  };
  for (const h of history) add(h.artist, finish(h) * Math.exp(-(now - h.playedAt) / (24 * DAY)) * (1 + 0.9 * near(hour, new Date(h.playedAt).getHours())));
  likes.slice(0, 200).forEach((t, i) => add(t.artist, 0.9 * Math.exp(-i / 60)));
  return out;
}

/** A few songs to start from: loved, fitting the hour, and each by someone different. */
export function seeds(history: PlayHistoryRecord[], likes: Track[], disliked: ReadonlySet<string>, now: number, count = 4, random: () => number = Math.random): Seed[] {
  const hour = new Date(now).getHours();
  const pool = new Map<string, Seed>();
  const add = (id: string, title: string, artist: string, v: number) => {
    if (disliked.has(id) || nobody(mainArtist(artist))) return;
    const s = pool.get(id);
    if (s) s.weight += v;
    else pool.set(id, { id, title, artist, weight: v });
  };
  for (const h of history) if (h.sourceType === 'STREAM') add(h.trackId, h.title, h.artist, finish(h) * Math.exp(-(now - h.playedAt) / (14 * DAY)) * (1 + 1.2 * near(hour, new Date(h.playedAt).getHours())));
  likes.slice(0, 120).forEach((t, i) => t.sourceType === 'STREAM' && add(t.id, t.title, t.artist, 0.7 * Math.exp(-i / 50)));
  const left = [...pool.values()].filter((s) => s.weight > 0.05);
  const out: Seed[] = [];
  while (out.length < count && left.length) {
    // Mostly the strongest, with room for chance, so tomorrow isn't a copy of today.
    let r = random() * left.reduce((n, s) => n + s.weight ** 1.6, 0);
    let i = left.findIndex((s) => (r -= s.weight ** 1.6) <= 0);
    if (i < 0) i = left.length - 1;
    const [s] = left.splice(i, 1);
    out.push(s);
    const a = mainArtist(s.artist);
    for (let k = left.length - 1; k >= 0; k--) if (mainArtist(left[k].artist) === a) left.splice(k, 1);
  }
  return out;
}

/** Sorts what came back near each seed: closest first, nothing you've just heard, two songs an artist at most. */
export function choose(found: { seed: Seed; tracks: Track[] }[], history: PlayHistoryRecord[], likes: Track[], disliked: Track[], now: number, count = 20): Suggestion[] {
  const love = taste(history, likes, now);
  const top = Math.max(0.5, ...love.values());
  const fresh = new Set(history.filter((h) => now - h.playedAt < 3 * DAY).map((h) => h.trackId));
  const never = new Set(disliked.map((t) => t.id));
  const cold = new Map<string, number>();
  for (const t of disliked) cold.set(mainArtist(t.artist), (cold.get(mainArtist(t.artist)) || 0) + 1);
  const best = new Map<string, Suggestion & { score: number }>();
  for (const { seed, tracks } of found)
    tracks.forEach((track, i) => {
      if (track.id === seed.id || never.has(track.id) || fresh.has(track.id)) return;
      const had = best.get(track.id);
      // Found from two of your songs: a good sign.
      if (had) return void (had.score += 0.3);
      const a = mainArtist(track.artist);
      const score = Math.exp(-i / 14) * (0.6 + 0.4 * Math.min(1, seed.weight)) + 0.45 * Math.max(-1, (love.get(a) || 0) / top) - 0.35 * Math.min(3, cold.get(a) || 0);
      best.set(track.id, { track, because: seed.title, score });
    });
  const seen = new Set<string>();
  const each = new Map<string, number>();
  const out: Suggestion[] = [];
  for (const p of [...best.values()].sort((x, y) => y.score - x.score)) {
    const a = mainArtist(p.track.artist);
    const name = `${a}|${p.track.title.replace(/\s*[([].*/, '').toLowerCase()}`;
    if (seen.has(name) || (each.get(a) || 0) >= 2) continue;
    seen.add(name);
    each.set(a, (each.get(a) || 0) + 1);
    out.push({ track: p.track, because: p.because });
    if (out.length >= count) break;
  }
  return out;
}

/** The part of the day suggestions belong to; a new part gets new ones. After midnight is still last night. */
export function partOf(now: number): string {
  const h = new Date(now).getHours();
  const part = h >= 5 && h < 12 ? 'morning' : h >= 12 && h < 17 ? 'afternoon' : h >= 17 && h < 22 ? 'evening' : 'night';
  return `${new Date(now - (h < 5 ? DAY : 0)).toDateString()} ${part}`;
}
