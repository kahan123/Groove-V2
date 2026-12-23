/*
 * Finding a song's hook: the part people come back to. Pure functions, easy to test.
 *   1. YouTube's "most replayed" heatmap (skipping the intro, where every replay starts).
 *   2. The chorus: the lyric line that repeats most, at its first full return.
 *   3. A sensible guess a third of the way in.
 */

export type HookSource = 'heatmap' | 'chorus' | 'default';
export interface Hook {
  startMs: number;
  endMs: number;
  source: HookSource;
}
export interface HeatMarker {
  startMs: number;
  durationMs: number;
  intensity: number;
}

export const HOOK_MS = 25_000;

const clampHook = (startMs: number, durationMs: number, source: HookSource): Hook => {
  const len = Math.min(HOOK_MS, Math.max(10_000, durationMs - 2_000));
  const start = Math.max(0, Math.min(Math.round(startMs), Math.max(0, durationMs - len)));
  return { startMs: start, endMs: start + len, source };
};

/**
 * The replay peak that stands out from the song's overall trend. Replays fade as a song goes on,
 * so a raw maximum just finds the start; a real hook is a bump above that trend. Null when the
 * heatmap has no clear bump (the chorus finder takes over then).
 */
export function hookFromHeatmap(markers: HeatMarker[], durationMs: number): Hook | null {
  if (!markers?.length || durationMs < 30_000) return null;
  const m = [...markers].sort((a, b) => a.startMs - b.startMs);
  const smooth = m.map((_, i) => {
    const w = m.slice(Math.max(0, i - 1), i + 2);
    return w.reduce((s, x) => s + x.intensity, 0) / w.length;
  });
  const from = m.findIndex((x) => x.startMs >= Math.max(10_000, durationMs * 0.12));
  const to = m.findIndex((x) => x.startMs >= durationMs * 0.9);
  const idx = Array.from({ length: (to < 0 ? m.length : to) - Math.max(0, from) }, (_, k) => Math.max(0, from) + k);
  if (from < 0 || idx.length < 6) return null;
  // Straight-line trend over the body of the song.
  const xs = idx.map((i) => m[i].startMs);
  const ys = idx.map((i) => smooth[i]);
  const mx = xs.reduce((a, b) => a + b, 0) / xs.length;
  const my = ys.reduce((a, b) => a + b, 0) / ys.length;
  const vx = xs.reduce((a, x) => a + (x - mx) ** 2, 0) || 1;
  const slope = xs.reduce((a, x, k) => a + (x - mx) * (ys[k] - my), 0) / vx;
  let best = -1;
  let lift = 0;
  for (const i of idx) {
    const r = smooth[i] - (my + slope * (m[i].startMs - mx));
    if (r > lift) {
      lift = r;
      best = i;
    }
  }
  if (best < 0 || lift < 0.06) return null;
  // People scrub to where the part starts, so the peak marks its beginning.
  return clampHook(m[best].startMs - 3_000, durationMs, 'heatmap');
}

const norm = (s: string) =>
  s
    .toLowerCase()
    .replace(/[^\p{L}\p{N} ]+/gu, '')
    .replace(/\s+/g, ' ')
    .trim();

/** The chorus: the line sung most often (at least 3 times), from its second time round. */
export function hookFromLyrics(lines: { timeMs: number; text: string }[], durationMs: number): Hook | null {
  if (!lines?.length || durationMs < 30_000) return null;
  const counts = new Map<string, number[]>();
  for (const l of lines) {
    const k = norm(l.text || '');
    if (k.length < 6) continue;
    counts.set(k, [...(counts.get(k) || []), l.timeMs]);
  }
  let best: number[] | null = null;
  for (const times of counts.values()) if (times.length >= 3 && (!best || times.length > best.length)) best = times;
  if (!best) return null;
  // The first time through is often the verse building in; the second return is the full chorus.
  const after = best.filter((t) => t >= durationMs * 0.15);
  const start = after[0] ?? best[0];
  return clampHook(start - 1_500, durationMs, 'chorus');
}

export function defaultHook(durationMs: number): Hook {
  const d = durationMs > 0 ? durationMs : 200_000;
  return clampHook(d * 0.33, d, 'default');
}

/** Pulls YouTube's "most replayed" markers out of a /next response (text). */
export function parseHeatmap(text: string): HeatMarker[] {
  const out: HeatMarker[] = [];
  const re = /"startMillis":"(\d+)","durationMillis":"(\d+)","intensityScoreNormalized":([\d.eE-]+)/g;
  let m: RegExpExecArray | null;
  while ((m = re.exec(text))) out.push({ startMs: Number(m[1]), durationMs: Number(m[2]), intensity: Number(m[3]) });
  return out;
}

// ------------------------------------------------------------------ the Hooks feed
/** The main artist of "A, B & C feat. D", lower-case: how the feed tells artists apart. */
export const artistKey = (artist: string) =>
  String(artist || '')
    .split(/,|&|\bfeat\.?|\bft\.?|\bx\b|·/i)[0]
    .trim()
    .toLowerCase()
    .slice(0, 80);

/** Liking a hook counts most; disliking one pushes that artist far down. */
export const SIGNAL_WEIGHTS: Record<string, number> = { keep: 4, send: 3, replay: 2, full: 1, watched: 0.5, skip: -2, dislike: -5 };

export interface FeedCandidate {
  id: string;
  artist: string;
}
export interface FeedContext {
  /** artistKey → how much you like them in Hooks (keeps, sends and replays up; skips down). */
  affinity: Record<string, number>;
  seen: Set<string>;
  disliked: Set<string>;
  inLibrary: Set<string>;
  /** Artists of the last few hooks shown, oldest first. */
  recentArtists: string[];
}

/**
 * Picks the next hooks: artists you like rise, artists you keep skipping drop out, songs you've
 * already saved are rarer (it's for finding new ones), some randomness keeps it fresh, and the
 * same artist never comes back within four hooks (nor more than twice a batch).
 */
export function rankFeed<T extends FeedCandidate>(cands: T[], ctx: FeedContext, n = 12, rand: () => number = Math.random): T[] {
  const uniq = new Map<string, T>();
  for (const c of cands) if (c?.id && !uniq.has(c.id) && !ctx.seen.has(c.id) && !ctx.disliked.has(c.id)) uniq.set(c.id, c);
  const scored: { c: T; a: string; score: number }[] = [];
  for (const c of uniq.values()) {
    const a = artistKey(c.artist);
    const aff = ctx.affinity[a] ?? 0;
    if (aff <= -4) continue; // you keep skipping them
    scored.push({ c, a, score: 1 + Math.max(-3, Math.min(6, aff)) * 0.45 - (ctx.inLibrary.has(c.id) ? 1.2 : 0) + rand() * 1.3 });
  }
  scored.sort((x, y) => y.score - x.score);
  const out: T[] = [];
  const recent = ctx.recentArtists.map(artistKey);
  const perArtist = new Map<string, number>();
  for (const gap of [4, 2, 0]) {
    for (const s of scored) {
      if (out.length >= n) break;
      if (out.includes(s.c)) continue;
      if (gap && recent.slice(-gap).includes(s.a)) continue;
      if (gap && (perArtist.get(s.a) || 0) >= 2) continue;
      out.push(s.c);
      recent.push(s.a);
      perArtist.set(s.a, (perArtist.get(s.a) || 0) + 1);
    }
  }
  return out;
}

// ------------------------------------------------------------------ your taste, from what you play
export interface PlayRecord {
  trackId: string;
  title: string;
  artist: string;
  durationPlayedMs: number;
  playedAt: number;
}
export interface TasteProfile {
  /** artistKey → how much you play and like them (0 to about 7). */
  affinity: Record<string, number>;
  /** Your most played songs, most first, with a weight for picking seeds. */
  topTracks: { id: string; title: string; artist: string; weight: number }[];
  /** Your most played artists (artistKey), most first. */
  topArtists: string[];
  /** Songs you've played twice or more: you know them, so the feed shows them less. */
  heard: Set<string>;
}

/**
 * Reads your taste from listening history (recent plays count most, two-week half-life; plays
 * you skipped early count a little), liked songs and followed artists.
 */
export function tasteProfile(history: PlayRecord[], liked: { id: string; artist: string }[], followed: string[], now = Date.now()): TasteProfile {
  const artistW = new Map<string, number>();
  const trackW = new Map<string, { id: string; title: string; artist: string; weight: number; plays: number }>();
  for (const h of history || []) {
    if (!h?.trackId || !h.artist) continue;
    const decay = Math.pow(0.5, Math.max(0, now - (h.playedAt || now)) / (14 * 86_400_000));
    const w = decay * (h.durationPlayedMs >= 30_000 ? 1 : 0.25);
    const a = artistKey(h.artist);
    artistW.set(a, (artistW.get(a) || 0) + w);
    const t = trackW.get(h.trackId) || { id: h.trackId, title: h.title, artist: h.artist, weight: 0, plays: 0 };
    t.weight += w;
    t.plays += 1;
    trackW.set(h.trackId, t);
  }
  const likedCount = new Map<string, number>();
  for (const t of liked || []) likedCount.set(artistKey(t.artist), (likedCount.get(artistKey(t.artist)) || 0) + 1);
  const affinity: Record<string, number> = {};
  for (const [a, w] of artistW) affinity[a] = Math.min(4, Math.log2(1 + w));
  for (const [a, n] of likedCount) affinity[a] = (affinity[a] || 0) + Math.min(1.5, n * 0.5);
  for (const f of followed || []) {
    const a = artistKey(f);
    affinity[a] = (affinity[a] || 0) + 1.5;
  }
  for (const a of Object.keys(affinity)) affinity[a] = Math.round(affinity[a] * 100) / 100;
  const tracks = [...trackW.values()].sort((x, y) => y.weight - x.weight);
  return {
    affinity,
    topTracks: tracks.slice(0, 30).map(({ plays: _p, ...t }) => t),
    topArtists: [...artistW.entries()].sort((x, y) => y[1] - x[1]).map(([a]) => a).slice(0, 12),
    heard: new Set(tracks.filter((t) => t.plays >= 2).map((t) => t.id)),
  };
}

/** Picks n items at random, more likely the heavier ones. */
export function weightedPick<T extends { weight: number }>(list: T[], n: number, rand: () => number = Math.random): T[] {
  const pool = [...list];
  const out: T[] = [];
  while (out.length < n && pool.length) {
    const total = pool.reduce((s, x) => s + Math.max(0.01, x.weight), 0);
    let r = rand() * total;
    let i = 0;
    for (; i < pool.length - 1; i++) {
      r -= Math.max(0.01, pool[i].weight);
      if (r <= 0) break;
    }
    out.push(pool.splice(i, 1)[0]);
  }
  return out;
}
