/* A pretend Android app, for trying the phone screens on a PC. It speaks exactly like water/WaterBridge.kt. */
import '../preview/stub';
import type { Track } from '../electron/types';
const S = window.grooveDesktop as any;
const { V } = (window as any).grooveDemo;
if (location.search.includes('admin=1')) V.account.user.isAdmin = true;
const line: string[] = [];
const push = (o: unknown) => (line.push(JSON.stringify(o)), setTimeout(() => (window as any).grooveWake?.(), 0));
let q: Track[] = [];
const st = { i: -1, playing: false, waiting: false, length: 0, shuffle: false, repeat: 'OFF', sleepMs: null as number | null, device: 'Phone', mine: [] as string[] };
let pos = 0;
let at = performance.now();
const player = () => push({ t: 'player', v: { ...st, length: q[st.i]?.durationMs || 0 } });
const words = async () => push({ t: 'lyrics', v: { loading: false, offsetMs: 0, source: null, translating: false, said: null, letters: null, lyrics: q[st.i] ? await S.music.getLyrics(q[st.i]) : null } });
const queue = () => (push({ t: 'queue', v: { songs: q, i: st.i } }), player());
const start = (l: Track[], i: number) => {
  q = l;
  st.i = i;
  st.playing = true;
  pos = 0;
  queue();
  void words();
};
const lib = () => {
  push({ t: 'account', v: { loaded: true, signedIn: true, lastSyncedAt: Date.now(), user: V.account.user, saved: [] } });
  push({ t: 'liked', v: V.likedTracks });
  push({ t: 'disliked', v: V.dislikedTracks });
  push({ t: 'downloads', v: V.downloadedTracks });
  push({ t: 'local', v: [] });
  push({ t: 'playlists', v: { order: V.playlists.map((p: any) => p.id), changed: V.playlists } });
  push({ t: 'settings', v: V.settings });
  push({ t: 'history', v: V.listeningHistory });
  push({ t: 'searches', v: V.recentSearches });
  push({ t: 'memories', v: {} });
};
const m: Record<string, (...a: any[]) => any> = {
  ready: () => (lib(), queue(), push({ t: 'jam', v: null })),
  play: (t, l) => start(l, Math.max(0, l.findIndex((x: Track) => x.id === t.id))),
  playAll: (l, i) => start(l, i),
  toggle: () => ((st.playing = !st.playing), player()),
  nextSong: () => start(q, (st.i + 1) % q.length),
  previousSong: () => start(q, Math.max(0, st.i - 1)),
  seek: (ms) => void (pos = ms),
  shuffle: () => ((st.shuffle = !st.shuffle), player()),
  repeat: () => ((st.repeat = st.repeat === 'OFF' ? 'ALL' : st.repeat === 'ALL' ? 'ONE' : 'OFF'), player()),
  takeOut: (i) => (q = q.filter((_, k) => k !== i), queue()),
  move: (a, b) => (q = [...q], q.splice(b, 0, ...q.splice(a, 1)), queue()),
  jump: (i) => start(q, i),
  clearNext: () => (q = q.slice(0, st.i + 1), queue()),
  replaceNext: (l) => (q = [...q.slice(0, st.i + 1), ...l], queue()),
  sleep: (ms) => ((st.sleepMs = ms), player()),
  fx: (fx) => (V.settings.audioFx = { ...fx }, push({ t: 'settings', v: V.settings })),
  settings: (p) => (Object.assign(V.settings, p), push({ t: 'settings', v: V.settings })),
  like: async (t) => (await S.vault.toggleLike(t), lib()),
  dislike: async (t) => (await S.vault.toggleDislike(t), lib()),
  createPlaylist: async (n) => (await S.vault.createPlaylist(n), lib(), V.playlists[0].id),
  addToPlaylist: async (id, t) => (await S.vault.addTrackToPlaylist(id, t), lib()),
  searched: async (x) => (await S.vault.recordSearch(x), lib()),
  home: () => S.music.getHomeFeed(), moods: () => S.music.getMoodCategories(), search: (a, b) => S.music.search(a, b), suggest: (a) => S.music.getSuggestions(a), similar: (a) => S.music.getSmartRadio(a),
  artist: (a) => S.music.getArtistDetail(a), collection: (a) => S.music.getBrowseCollection(a), mood: (a, b, c) => S.music.getCategoryDetail(a, b, c), bestPart: () => S.music.heatmapHook(), words: (t) => S.music.getLyrics(t),
  musicVideo: () => null, connections: () => S.accounts.getStatus(), social: (a, b, c) => S.cloud.social(a, b, c), ai: (a, b) => S.cloud.ai(a, b), stats: () => S.cloud.getWrappedStats(),
  chat: (id, text) => S.cloud.aiChatStream(text, (v: unknown) => push({ t: 'chat', id, v })),
  publicPlaylists: (a) => S.cloud.publicPlaylists(a), publicPlaylist: (a) => S.cloud.publicPlaylist(a), myPublic: () => [], jamRooms: () => S.cloud.publicJamRooms(), version: () => S.cloud.checkVersion(), cache: () => S.music.getCacheStats(),
  jamStart: async () => { const r = { ...(await S.cloud.createJamRoom()), isHost: true }; push({ t: 'jam', v: r }); return r; },
  blend: (w) => S.cloud.generateSonicBlend(w),
  part: (key, _t, a, b) => { push({ t: 'snippet', v: { key, startMs: a, endMs: b, positionMs: a, playing: true, loading: false, finishedKey: null } }); },
};
const said = new Set<string>();
(window as any).GrooveNative = {
  next: () => line.shift() ?? null,
  tick: () => {},
  frame: () => {
    const now = performance.now();
    if (st.playing) pos += now - at;
    at = now;
    const len = q[st.i]?.durationMs || 0;
    if (len && pos > len) m.nextSong();
    const beat = Math.pow(1 - ((now / 520) % 1), 3);
    return `${Math.round(pos)}|${len}|${st.playing ? 1 : 0}|${st.playing ? Array.from({ length: 46 }, (_, i) => Math.round(99 * Math.max(0, (i < 8 ? 0.35 + 0.6 * beat : 0.45 + 0.2 * Math.sin(now / 300 + i)) * (1 - i / 70)))).join(',') : ''}`;
  },
  call: (id: number, name: string, args: string) => {
    if (!m[name] && !said.has(name)) said.add(name), console.warn('sim: no', name);
    void Promise.resolve()
      .then(() => m[name]?.(...JSON.parse(args)))
      .then((v) => push({ t: 'reply', id, v: v ?? null }), (e) => push({ t: 'reply', id, error: e.message }));
  },
};
if (!location.search.includes('new=1')) void import('../package.json').then((p) => localStorage.setItem('groove.whatsNewSeen', p.version));
setTimeout(() => (window as any).grooveEdges?.(34, 20, false), 300);
void import('./main');
