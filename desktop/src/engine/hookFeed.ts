import { useCallback, useEffect, useSyncExternalStore } from 'react';
import type { Track, VaultState } from '../../electron/types';
import { artistKey, defaultHook, hookFromLyrics, rankFeed, SIGNAL_WEIGHTS, tasteProfile, weightedPick, type FeedContext } from '../../electron/hooks';
import { getFollowedArtistsCached, getHookTasteCached, hooksApi, social, type HookSignal, type HookTime } from './social';
import { prepareSnippet, preloadSnippet } from './snippet';
import { useEng } from './useEngine';

/*
 * App-scoped Hooks store: persists the queued feed, hook timings, taste scores, and last viewed
 * index per account so reopening Hooks is instant, and startup preloads the first 2–3 hooks on
 * any network (Wi-Fi, Ethernet, or mobile data).
 */

export interface HookItem {
  track: Track;
  play: Track | null;
  video: boolean;
  reason: string;
  hook: HookTime | null;
}

interface PersistedHooks {
  schemaVersion: number;
  items: HookItem[];
  hookTimes: Record<string, HookTime>;
  lastIndex: number;
  savedAt: number;
}

interface HookStoreSnapshot {
  items: HookItem[];
  loading: boolean;
  ready: boolean;
  needsArtists: boolean;
  lastIndex: number;
}

const SCHEMA_VERSION = 1;
const MAX_ITEMS = 40;
const MAX_TIMES = 400;
const SEEDS_KEY = 'groove.hooks.artists';
export const POPULAR_ARTISTS = ['Arijit Singh', 'Taylor Swift', 'The Weeknd', 'AP Dhillon', 'Billie Eilish', 'Drake', 'Diljit Dosanjh', 'Dua Lipa', 'BTS', 'Bad Bunny', 'Ed Sheeran', 'Shreya Ghoshal', 'Kendrick Lamar', 'Karan Aujla', 'Olivia Rodrigo', 'Anirudh Ravichander'];

const bridge = () => window.grooveDesktop;
const shuffle = <T,>(a: T[]) => a.map((x) => [Math.random(), x] as const).sort((p, q) => p[0] - q[0]).map((p) => p[1]);
const safeKey = (raw: string) => raw.replace(/[^a-zA-Z0-9_-]/g, '_').slice(0, 48) || 'anon';
const storeKey = (uid: string) => `groove.sc.${safeKey(uid)}.hooks`;

let activeUser: string | null = null;
let warmedForUser: string | null = null;
let snap: HookStoreSnapshot = { items: [], loading: false, ready: false, needsArtists: false, lastIndex: 0 };
const listeners = new Set<() => void>();
const ctx: FeedContext = { affinity: {}, seen: new Set(), disliked: new Set(), inLibrary: new Set(), recentArtists: [] };
let hookAff: Record<string, number> = {};
let kept: Track[] = [];
let pending: { trackId: string; artist: string; kind: HookSignal }[] = [];
let homeTracks: Track[] | null = null;
let hookTimesCache: Record<string, HookTime> = {};
let busy = false;
const inFlight = new Map<string, Promise<HookItem | null>>();

function emit() {
  listeners.forEach((l) => l());
}
function setSnap(patch: Partial<HookStoreSnapshot>) {
  snap = { ...snap, ...patch };
  emit();
}
function seeds(): string[] {
  try {
    return JSON.parse(localStorage.getItem(SEEDS_KEY) || '[]');
  } catch {
    return [];
  }
}

function persist() {
  if (!activeUser) return;
  const entries = Object.entries(hookTimesCache);
  const trimmedTimes = entries.length > MAX_TIMES ? Object.fromEntries(entries.slice(-MAX_TIMES)) : hookTimesCache;
  const data: PersistedHooks = {
    schemaVersion: SCHEMA_VERSION,
    items: snap.items.slice(0, MAX_ITEMS),
    hookTimes: trimmedTimes,
    lastIndex: snap.lastIndex,
    savedAt: Date.now(),
  };
  try {
    localStorage.setItem(storeKey(activeUser), JSON.stringify(data));
  } catch {
    /* ignore quota errors */
  }
}

export function activateHooksUser(userId: string | null | undefined) {
  const clean = userId?.trim() || null;
  if (clean === activeUser) return;
  flushHooks();
  activeUser = clean;
  warmedForUser = null;
  inFlight.clear();
  hookAff = {};
  kept = [];
  pending = [];
  homeTracks = null;
  hookTimesCache = {};
  ctx.affinity = {};
  ctx.seen = new Set();
  ctx.disliked = new Set();
  ctx.inLibrary = new Set();
  ctx.recentArtists = [];
  if (!clean) {
    setSnap({ items: [], loading: false, ready: false, needsArtists: false, lastIndex: 0 });
    return;
  }
  try {
    const raw = localStorage.getItem(storeKey(clean));
    const saved = raw ? (JSON.parse(raw) as PersistedHooks) : null;
    if (saved && saved.schemaVersion === SCHEMA_VERSION && Array.isArray(saved.items) && saved.items.length) {
      hookTimesCache = saved.hookTimes || {};
      const lastIndex = Math.max(0, Math.min(saved.items.length - 1, saved.lastIndex || 0));
      setSnap({ items: saved.items, ready: true, needsArtists: false, loading: false, lastIndex });
    } else {
      setSnap({ items: [], loading: false, ready: false, needsArtists: false, lastIndex: 0 });
    }
  } catch {
    setSnap({ items: [], loading: false, ready: false, needsArtists: false, lastIndex: 0 });
  }
  const t = getHookTasteCached();
  if (t) {
    hookAff = { ...t.artists };
    ctx.seen = new Set(t.seen);
  }
}

export function setHooksIndex(index: number) {
  if (index < 0 || index === snap.lastIndex) return;
  setSnap({ lastIndex: index });
  persist();
}

export function flushHooks() {
  const batch = pending.splice(0);
  if (batch.length) void hooksApi.signals(batch).catch(() => {});
}

export function signalHook(track: Track, kind: HookSignal) {
  const a = artistKey(track.artist);
  hookAff[a] = (hookAff[a] || 0) + (SIGNAL_WEIGHTS[kind] || 0);
  ctx.affinity[a] = (ctx.affinity[a] || 0) + (SIGNAL_WEIGHTS[kind] || 0);
  if ((kind === 'keep' || kind === 'send' || kind === 'replay') && !kept.some((k) => k.id === track.id)) kept.unshift(track);
  pending.push({ trackId: track.id, artist: a, kind });
  if (pending.length >= 8) flushHooks();
}

async function loadMoreFromVault(v: VaultState | null) {
  if (busy) return;
  busy = true;
  setSnap({ loading: true });
  try {
    const followed = getFollowedArtistsCached() || (await social.followedArtists().catch(() => []));
    const liked = (v?.likedTracks || []).filter((t) => t.sourceType === 'STREAM');
    const history = (v?.listeningHistory || []).filter((h) => h.sourceType === 'STREAM');
    const taste = tasteProfile(history, liked, followed.map((f) => f.name));
    const merged: Record<string, number> = { ...taste.affinity };
    for (const [a, w] of Object.entries(hookAff)) merged[a] = (merged[a] || 0) + w;
    ctx.affinity = merged;
    ctx.inLibrary = new Set([...liked, ...(v?.playlists || []).flatMap((p) => p.tracks)].map((t) => t.id).concat([...taste.heard]));
    ctx.disliked = new Set((v?.dislikedTracks || []).map((t) => t.id));
    for (const it of snap.items) ctx.seen.add(it.track.id);
    ctx.recentArtists = snap.items.slice(-4).map((it) => it.track.artist);

    const jobs: Promise<{ tracks: Track[]; reason: string }>[] = [];
    const radio = (id: string, artist: string, reason: string, n = 20) =>
      jobs.push(
        bridge()
          .music.getSmartRadio(id, artist)
          .then((tracks) => ({ tracks: tracks.slice(0, n), reason }))
      );
    for (const k of kept.slice(0, 3)) radio(k.id, k.artist, `Because you liked ${k.title}`);
    for (const t of weightedPick(taste.topTracks, kept.length ? 1 : 2)) radio(t.id, t.artist, `Because you play ${t.title}`);
    const artistIds = new Map(liked.filter((t) => t.artistId).map((t) => [artistKey(t.artist), t.artistId as string]));
    const topArtist = shuffle(taste.topArtists.slice(0, 6).filter((a) => artistIds.has(a)))[0];
    if (topArtist) {
      const name = liked.find((t) => artistKey(t.artist) === topArtist)?.artist.split(/,|&/)[0].trim() || topArtist;
      jobs.push(bridge().music.getArtistDetail(artistIds.get(topArtist)!).then((d) => ({ tracks: d.topTracks.slice(0, 10), reason: `More from ${name}` })));
    }
    const artist = shuffle(followed)[0];
    if (artist) jobs.push(bridge().music.getArtistDetail(artist.id).then((d) => ({ tracks: d.topTracks.slice(0, 10), reason: `${artist.name}, who you follow` })));
    const likedSeed = shuffle(liked)[0];
    if (likedSeed) radio(likedSeed.id, likedSeed.artist, `Because you liked ${likedSeed.title}`, 12);
    const known = taste.topTracks.length + liked.length;
    for (const name of shuffle(seeds()).slice(0, known ? 1 : 3)) {
      jobs.push(bridge().music.search(name, 'SONGS').then((r) => ({ tracks: r.songs.slice(0, 10), reason: `Because you picked ${name}` })));
    }
    if (homeTracks === null) {
      homeTracks = await bridge()
        .music.getHomeFeed()
        .then((shelves) => shelves.flatMap((s) => s.items.map((i) => i.track).filter((t): t is Track => !!t && t.sourceType === 'STREAM')))
        .catch(() => []);
    }
    jobs.push(Promise.resolve({ tracks: shuffle(homeTracks).slice(0, 8), reason: 'New for you' }));

    const settled = await Promise.allSettled(jobs);
    const reasonOf = new Map<string, string>();
    const cands: Track[] = [];
    for (const r of settled) {
      if (r.status !== 'fulfilled') continue;
      for (const t of r.value.tracks) {
        if (!t?.id || t.sourceType !== 'STREAM' || (t.durationMs && t.durationMs < 40_000)) continue;
        if (!reasonOf.has(t.id)) reasonOf.set(t.id, r.value.reason);
        cands.push(t);
      }
    }
    const picked = rankFeed(cands, ctx, 12);
    if (picked.length) {
      setSnap({ items: [...snap.items, ...picked.map((t) => ({ track: t, play: null, video: false, reason: reasonOf.get(t.id) || 'New for you', hook: null }))] });
      persist();
      // Batch-prefetch hook timings for the new tracks instead of 1-by-1 requests.
      const missing = picked.map((t) => t.id).filter((id) => !hookTimesCache[id]);
      if (missing.length) {
        void hooksApi
          .times(missing)
          .then((map) => {
            hookTimesCache = { ...hookTimesCache, ...map };
            persist();
          })
          .catch(() => {});
      }
    }
  } finally {
    busy = false;
    setSnap({ loading: false });
  }
}

async function findHook(index: number, it: HookItem): Promise<HookItem | null> {
  const vid = await Promise.race([bridge().music.musicVideo(it.track).catch(() => null), new Promise<null>((r) => setTimeout(() => r(null), 3_500))]);
  const play = vid || it.track;
  const dur = play.durationMs || it.track.durationMs || 200_000;
  let hook: HookTime | null = hookTimesCache[play.id] || null;
  if (!hook) {
    const known = (await hooksApi.times([play.id]).catch(() => ({}) as Record<string, HookTime>))[play.id];
    if (known) {
      hook = known;
      hookTimesCache[play.id] = known;
    }
  }
  if (!hook) {
    const heat = await bridge().music.heatmapHook(play.id, dur).catch(() => null);
    const chorus = heat || vid ? null : hookFromLyrics((await bridge().music.getLyrics(it.track).catch(() => null))?.syncedLines || [], dur);
    const found = heat || chorus;
    hook = found || defaultHook(dur);
    hookTimesCache[play.id] = hook;
    if (found) void hooksApi.save(play.id, found).catch(() => {});
  }
  const next: HookItem = { ...it, play, video: !!vid, hook };
  setSnap({ items: snap.items.map((x, i) => (i === index && x.track.id === it.track.id ? next : x)) });
  persist();
  return next;
}

export function ensureHookAt(index: number): Promise<HookItem | null> {
  const it = snap.items[index];
  if (!it) return Promise.resolve(null);
  if (it.hook && it.play) return Promise.resolve(it);
  const k = `${it.track.id}:${index}`;
  const running = inFlight.get(k);
  if (running) return running;
  const job = findHook(index, it).finally(() => inFlight.delete(k));
  inFlight.set(k, job);
  return job;
}

/** Preloads the first 2–3 hooks on startup (runs on any network, avoids stalling active playback). */
export function warmHooksOnStartup(vault: VaultState | null, userId: string, isPlayingActive: () => boolean) {
  activateHooksUser(userId);
  if (warmedForUser === userId) return;
  warmedForUser = userId;
  window.setTimeout(() => {
    void (async () => {
      if (activeUser !== userId) return;
      const taste = await hooksApi.taste().catch(() => null);
      if (taste && activeUser === userId) {
        hookAff = { ...taste.artists };
        ctx.seen = new Set(taste.seen);
      }
      if (snap.items.length < 3) {
        const nothing = !(vault?.likedTracks || []).length && !(vault?.listeningHistory || []).length && !Object.keys(hookAff).length && !seeds().length;
        setSnap({ ready: true });
        if (nothing) {
          setSnap({ needsArtists: true });
          return;
        }
        await loadMoreFromVault(vault);
      }
      const base = Math.max(0, Math.min(snap.items.length - 1, snap.lastIndex));
      const quality = vault?.settings.videoQuality === 720 ? 720 : 360;
      for (let off = 0; off < 3; off++) {
        if (activeUser !== userId) return;
        const idx = base + off;
        const it = await ensureHookAt(idx);
        if (!it?.hook || !it.play) continue;
        if (!isPlayingActive()) {
          if (off === 0) await prepareSnippet(`hook:${it.track.id}:${idx}`, it.play, it.hook.startMs, it.hook.endMs);
          preloadSnippet(it.play, it.hook.startMs, it.video ? quality : undefined);
        }
      }
    })();
  }, 2_200);
}

export function useHookFeed() {
  const e = useEng();
  const s = useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => snap
  );

  const loadMore = useCallback(() => loadMoreFromVault(e.vault), [e.vault]);
  const ensureHook = useCallback((index: number) => ensureHookAt(index), []);
  const boost = useCallback(async (track: Track, atIndex: number) => {
    const tracks = await bridge()
      .music.getSmartRadio(track.id, track.artist)
      .catch(() => [] as Track[]);
    for (const it of snap.items) ctx.seen.add(it.track.id);
    ctx.recentArtists = snap.items.slice(Math.max(0, atIndex - 2), atIndex + 2).map((it) => it.track.artist);
    const picked = rankFeed(tracks.filter((t) => t.sourceType === 'STREAM'), ctx, 3);
    if (!picked.length) return;
    const add = picked.map((t) => ({ track: t, play: null, video: false, reason: `Because you liked ${track.title}`, hook: null }) as HookItem);
    setSnap({ items: [...snap.items.slice(0, atIndex + 2), ...add, ...snap.items.slice(atIndex + 2)] });
    persist();
  }, []);

  const chooseArtists = useCallback(
    (names: string[]) => {
      localStorage.setItem(SEEDS_KEY, JSON.stringify(names.slice(0, 6)));
      setSnap({ needsArtists: false });
      void loadMoreFromVault(e.vault);
    },
    [e.vault]
  );

  useEffect(() => {
    const uid = e.vault?.account.user?.id;
    if (uid) activateHooksUser(uid);
    void (async () => {
      const taste = await hooksApi.taste().catch(() => null);
      if (taste) {
        hookAff = { ...taste.artists };
        ctx.seen = new Set(taste.seen);
      }
      if (snap.items.length > 0) {
        setSnap({ ready: true, needsArtists: false });
        if (snap.items.length - snap.lastIndex < 6) void loadMoreFromVault(e.vault);
        return;
      }
      const v = e.vault;
      const nothing = !(v?.likedTracks || []).length && !(v?.listeningHistory || []).length && !Object.keys(hookAff).length && !seeds().length;
      setSnap({ ready: true });
      if (nothing) setSnap({ needsArtists: true });
      else void loadMoreFromVault(v);
    })();
    return () => flushHooks();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  return {
    items: s.items,
    loading: s.loading,
    ready: s.ready,
    needsArtists: s.needsArtists,
    lastIndex: s.lastIndex,
    setLastIndex: setHooksIndex,
    setNeedsArtists: (v: boolean) => setSnap({ needsArtists: v }),
    chooseArtists,
    loadMore,
    ensureHook,
    signal: signalHook,
    flush: flushHooks,
    boost,
  };
}
