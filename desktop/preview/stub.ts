/*
 * The real screens, without the app around them: a stand-in for the desktop bridge that serves sample
 * songs, sample friends and music made on the spot. Used for the preview link and for checking screens
 * that normally need a server.
 */
// A shared page can have browser storage switched off: use memory storage then.
try {
  window.localStorage.getItem('x');
} catch {
  const m = new Map<string, string>();
  Object.defineProperty(window, 'localStorage', { value: { getItem: (k: string) => m.get(k) ?? null, setItem: (k: string, v: string) => void m.set(k, String(v)), removeItem: (k: string) => void m.delete(k), clear: () => m.clear(), key: () => null, length: 0 } });
}
import { createEmptyVault, dedupePlaylist } from '../electron/vaultModel';
import type { HomeShelf, HomeShelfItem, JamRoomState, LyricsData, Playlist, PlayHistoryRecord, PublicPlaylistSummary, Track, VaultState } from '../electron/types';
import { Band, SONGS } from './band';
import { cover } from './covers';

const wait = (ms: number) => new Promise((r) => setTimeout(r, ms));
const DAY = 86_400_000;
const BASE = SONGS.length;
const NAMES: [string, string][] = [
  ...SONGS.map((s) => [s.title, s.artist] as [string, string]),
  ['Monsoon Letters', 'Hollis Grey'], ['Tin Roof', 'Moonwell'], ['Marine Drive', 'Lune Atlas'], ['Saltwater', 'Mira Kade'], ['Half a Moon', 'Ivo Sen'], ['Kite String', 'Tara Vale'],
  ['Slow Trains', 'Hollis Grey'], ['Orchid', 'Moonwell'], ['Chalk Hills', 'Lune Atlas'], ['Undertow', 'Mira Kade'], ['Golden Hour', 'Ivo Sen'], ['First Rain', 'Tara Vale'],
  ['Blue Hours', 'Hollis Grey'], ['Fireflies', 'Moonwell'], ['Long Way Down', 'Lune Atlas'], ['Petrichor', 'Mira Kade'], ['Harbour', 'Ivo Sen'], ['Room 12', 'Tara Vale'],
];
const arts: string[] = [];
function art(i: number): string {
  if (arts[i]) return arts[i];
  const c = document.createElement('canvas');
  c.width = c.height = 512;
  const g = c.getContext('2d')!;
  const turn = Math.floor(i / BASE);
  if (turn) g.filter = `hue-rotate(${turn * 82}deg) saturate(1.1)`;
  const flip = turn % 2;
  if (flip) {
    g.translate(512, 0);
    g.scale(-1, 1);
  }
  g.drawImage(cover(i % BASE), 0, 0, 512, 512);
  g.setTransform(1, 0, 0, 1, 0, 0);
  g.filter = 'none';
  return (arts[i] = c.toDataURL('image/jpeg', 0.88));
}
const lengthOf = (i: number) => Math.round((64 * 60_000) / SONGS[i % BASE].bpm);
const track = (i: number): Track => ({ id: `demo${i}`, title: NAMES[i][0], artist: NAMES[i][1], artistId: `ar${i % BASE}`, album: null, artworkUrl: art(i), durationMs: lengthOf(i), sourceType: 'STREAM', streamQuality: { codec: 'OPUS', bitrateKbps: 160, isLossless: false }, addedAt: Date.now() - i * DAY } as unknown as Track);
const T = NAMES.map((_, i) => track(i));
const slim = (t: Track) => ({ id: t.id, title: t.title, artist: t.artist, album: null, artworkUrl: t.artworkUrl, durationMs: t.durationMs });

/** Plays a song faster than real time into a file, so the app's own player can use it. */
const files = new Map<number, Promise<string>>();
function render(i: number): Promise<string> {
  const s = i % BASE;
  if (!files.has(s))
    files.set(
      s,
      (async () => {
        const rate = 32000;
        const len = Math.ceil((lengthOf(s) / 1000) * rate);
        const off = new OfflineAudioContext(2, len, rate);
        const b = new Band() as any;
        const Real = (window as any).AudioContext;
        (window as any).AudioContext = function () {
          return off;
        };
        try {
          b.index = s;
          b.start();
        } finally {
          (window as any).AudioContext = Real;
        }
        b.out.gain.value = 0.8;
        b.buses[0].gain.gain.value = 1;
        const step = 60 / SONGS[s].bpm / 4;
        for (let n = 0; n < 16 * 16; n++) b.play(SONGS[s], n, n * step + (n % 2 ? step * 0.12 : 0) + 0.02, step, b.buses[0].low);
        const buf = await off.startRendering();
        const L = buf.getChannelData(0);
        const R = buf.getChannelData(1);
        const out = new DataView(new ArrayBuffer(44 + len * 4));
        const w = (at: number, x: string) => [...x].forEach((ch, k) => out.setUint8(at + k, ch.charCodeAt(0)));
        w(0, 'RIFF');
        out.setUint32(4, 36 + len * 4, true);
        w(8, 'WAVEfmt ');
        out.setUint32(16, 16, true);
        out.setUint16(20, 1, true);
        out.setUint16(22, 2, true);
        out.setUint32(24, rate, true);
        out.setUint32(28, rate * 4, true);
        out.setUint16(32, 4, true);
        out.setUint16(34, 16, true);
        w(36, 'data');
        out.setUint32(40, len * 4, true);
        for (let k = 0; k < len; k++) {
          out.setInt16(44 + k * 4, Math.max(-1, Math.min(1, L[k])) * 32767, true);
          out.setInt16(46 + k * 4, Math.max(-1, Math.min(1, R[k])) * 32767, true);
        }
        return URL.createObjectURL(new Blob([out.buffer], { type: 'audio/wav' }));
      })()
    );
  return files.get(s)!;
}
const idx = (t: { id: string }) => Math.max(0, Number(t.id.replace(/\D/g, '')) || 0) % NAMES.length;
const words = (i: number): LyricsData => {
  const s = SONGS[i % BASE];
  const bar = 240_000 / s.bpm;
  const lines: { timeMs: number; text: string }[] = [];
  for (let n = 0; n < 14; n++) lines.push({ timeMs: Math.round(bar * (2 + n)), text: s.words[n % s.words.length] });
  return { trackId: `demo${i}`, syncedLines: lines, plainText: null, isInstrumental: false, source: 'demo' };
};

// ------------------------------------------------------------------ people
const P = (id: string, username: string) => ({ id, username, avatarIndex: 0, avatarColorArgb: 0, avatarColor: 0 });
const ME = P('me', 'you');
const PEOPLE = ['meera', 'kabir', 'zoya', 'dev', 'riya', 'arjun', 'noor', 'ishaan', 'tara', 'sam'].map((n, i) => P(`u${i}`, n));
const now = Date.now();
const np = (i: number) => ({ trackId: T[i].id, title: T[i].title, artist: T[i].artist, durationMs: T[i].durationMs, isPlaying: true, updatedAt: now });
const FRIENDS = PEOPLE.slice(0, 6).map((p, i) => ({ ...p, since: now - i * 40 * DAY, online: i < 4, nowPlaying: i < 2 ? np(i * 5 + 3) : null }));
const pub = (i: number, name: string, owner: string, steals: number) => ({ publicId: `pub${i}`, playlistId: `x${i}`, name, description: null, ownerName: owner, artworkUrl: null, previewArt: [0, 1, 2, 3].map((k) => art((i * 3 + k * 5) % NAMES.length)), trackCount: 14 + i * 3, steals, trophies: i === 1 ? 1 : 0, remixes: 0, remixOf: null, updatedAt: now, stealsThisWeek: Math.max(1, Math.round(steals / 3)), isMine: false }) as unknown as PublicPlaylistSummary & { stealsThisWeek: number };
const PUBLIC = [pub(0, 'Rain on the highway', 'meera', 41), pub(1, 'Sunday kitchen', 'kabir', 33), pub(2, 'Hostel nights', 'zoya', 27), pub(3, 'Exam season', 'dev', 19), pub(4, 'Wedding floor', 'riya', 12)];
let seq = 1;
type Msg = Record<string, any>;
const msg = (from: string, to: string, ago: number, m: Msg): Msg => ({ id: `m${seq++}`, convId: 'c', from, to, kind: 'text', text: '', note: '', track: null, playlist: null, blend: null, reactions: {}, createdAt: now - ago * 60_000, readAt: now, ...m });
const THREADS: Record<string, Msg[]> = {
  u0: [msg('u0', 'me', 64, { text: 'okay this one has been stuck in my head all week' }), msg('u0', 'me', 63, { kind: 'song', track: slim(T[3]) }), msg('me', 'u0', 51, { text: 'the bass on this is unreal', reactions: { u0: '🔥' } }), msg('me', 'u0', 50, { text: 'sending you one back' }), msg('me', 'u0', 49, { kind: 'song', track: slim(T[10]), note: 'headphones on' }), msg('u0', 'me', 6, { kind: 'blend_request', blend: { status: 'pending' } })],
  u1: [msg('u1', 'me', 300, { text: 'jam tonight?' }), msg('u1', 'me', 299, { kind: 'jam_invite', jam: { roomCode: 'TIDE42', title: '' } })],
  u2: [msg('me', 'u2', 2000, { text: 'made you a playlist' })],
};
// A longer past, over a few days, so scrolling back has something to find.
THREADS.u0 = [
  ...Array.from({ length: 34 }, (_, i) => msg(i % 3 ? 'u0' : 'me', i % 3 ? 'me' : 'u0', 0, { text: ['did you hear the new one', 'yes, twice already', 'the bridge is the best part', 'sending you something slower', 'ok that one hurts', 'https://groove-studio-app.vercel.app is where I got it'][i % 6], createdAt: now - (34 - i) * 2.6 * 3600_000 })),
  ...THREADS.u0,
];
const convs = () => Object.entries(THREADS).map(([id, l]) => ({ convId: `c${id}`, with: { ...PEOPLE.find((p) => p.id === id)!, online: id !== 'u2' }, last: { from: l[l.length - 1].from, kind: l[l.length - 1].kind, preview: l[l.length - 1].text || { song: 'Sent a song', blend_request: 'Wants to blend with you', jam_invite: 'Come and listen with me' }[l[l.length - 1].kind as string] || '' }, lastAt: l[l.length - 1].createdAt, unread: id === 'u0' ? 1 : 0, muted: false }));
const BATTLES = [
  { id: 'b1', theme: 'Best for a night drive', a: PUBLIC[0], b: PUBLIC[2], votes: { a: 61, b: 47 }, endsAt: now + 3 * DAY, status: 'active', winner: null, myVote: null as 'a' | 'b' | null, startedBy: 'meera' },
  { id: 'b2', theme: 'Songs to cook to', a: PUBLIC[1], b: PUBLIC[4], votes: { a: 88, b: 52 }, endsAt: now - DAY, status: 'finished', winner: 'a', myVote: 'a' as 'a' | 'b' | null, startedBy: 'kabir' },
];
const BOUNTIES = [{ id: 'q1', userId: 'u4', username: 'riya', text: 'Something that sounds like the last day of a trip', status: 'open', answers: 2, createdAt: now - 40 * 60_000 }, { id: 'q2', userId: 'u6', username: 'noor', text: 'A song with no drums at all', status: 'open', answers: 0, createdAt: now - 4 * 3600_000 }];

// ------------------------------------------------------------------ your library
const V: VaultState = createEmptyVault('demo');
V.account = { ...V.account, token: 'demo', user: { id: 'me', email: '', username: 'you', avatarIndex: 0, avatarColorArgb: 0 } };
V.likedTracks = [3, 0, 8, 14, 5, 10, 19, 2, 7].map((i) => T[i]);
V.downloadedTracks = [3, 8, 10, 2].map((i) => T[i]);
V.settings = { ...V.settings, aiEnabled: true };
const list = (id: string, name: string, ids: number[], ago: number): Playlist => ({ id, name, description: null, artworkUrl: null, collageArtworkUrls: [], isLocal: true, isEditable: true, tracks: ids.map((i) => T[i]), createdAt: now - ago * DAY, updatedAt: now - ago * DAY });
V.playlists = [list('p1', 'Late trains home', [2, 8, 14, 20, 5, 11, 17], 1), list('p2', 'Sunday kitchen', [1, 7, 13, 19, 4], 3), list('p3', 'Before the exam', [0, 6, 12, 18, 9, 15], 6), list('p4', 'Loud, please', [3, 9, 16, 21, 22], 12)];
V.listeningHistory = Array.from({ length: 260 }, (_, n): PlayHistoryRecord => {
  const i = (n * n + n * 3) % NAMES.length;
  const d = new Date(now - n * 1.35 * DAY * (0.4 + ((n * 7) % 10) / 9));
  d.setHours([22, 23, 21, 8, 18, 0, 22, 19][n % 8]);
  return { playSessionId: `s${n}`, trackId: T[i].id, title: T[i].title, artist: T[i].artist, album: null, artworkUrl: T[i].artworkUrl, durationMs: T[i].durationMs, sourceType: 'STREAM', playedAt: d.getTime(), durationPlayedMs: T[i].durationMs * (1 + ((n * 5) % 7)) };
});
const same = async (f?: () => void) => {
  f?.();
  V.vaultUpdatedAt = Date.now();
  return structuredClone(V);
};
const toggle = (l: Track[], t: Track) => {
  const i = l.findIndex((x) => x.id === t.id);
  if (i >= 0) l.splice(i, 1);
  else l.unshift({ ...t, addedAt: Date.now() });
};
const item = (t: Track): HomeShelfItem => ({ kind: 'track', id: t.id, title: t.title, subtitle: t.artist, artworkUrl: t.artworkUrl, track: t });
const album = (i: number, name: string): HomeShelfItem => ({ kind: 'album', id: `al${i}`, title: name, subtitle: NAMES[i][1], artworkUrl: art(i), browseId: `al${i}` });
const artist = (i: number): HomeShelfItem => ({ kind: 'artist', id: `ar${i}`, title: SONGS[i].artist, subtitle: '', artworkUrl: art(i + BASE), browseId: `ar${i}` });
const shelves: HomeShelf[] = [
  { id: 's1', title: 'New this week', items: [6, 13, 20, 9, 16, 22, 11].map((i) => item(T[i])) },
  { id: 's2', title: 'Albums for tonight', items: [album(8, 'Marine Drive'), album(14, 'Chalk Hills'), album(10, 'Half a Moon'), album(17, 'First Rain'), album(19, 'Fireflies')] },
  { id: 's3', title: 'Artists you keep coming back to', items: Array.from({ length: BASE }, (_, i) => artist(i)) },
];
let room: JamRoomState | null = null;
const jam = (n: number, code = 'TIDE42') =>
  (room = { roomCode: code, hostUserId: 'me', hostName: 'you', isPlaying: true, currentIndex: 0, positionMs: 0, effectivePositionMs: 0, queue: [T[2], T[8], T[14], T[5], T[20]], participants: [ME, ...PEOPLE.slice(0, n)].map((p) => ({ userId: p.id, name: p.username, joinedAt: now })), latestPulse: null, game: null }) as JamRoomState;

const sample = (q: string) => {
  const s = q.toLowerCase();
  const hit = T.filter((t) => `${t.title} ${t.artist}`.toLowerCase().includes(s));
  return [...hit, ...T.filter((t) => !hit.includes(t))].slice(0, 12);
};
async function social(method: string, path: string, body?: any): Promise<any> {
  await wait(120);
  const u = new URL(path, 'http://x');
  const at = (k: string) => u.searchParams.get(k);
  if (u.pathname === '/api/history') return api.cloud.getWrappedStats();
  if (u.pathname === '/api/admin') {
    const row = (p: (typeof PEOPLE)[number], i: number) => ({ ...p, email: `${p.username}@example.com`, isAdmin: false, isOnline: i < 3, nowPlaying: i < 2 ? np(i * 5 + 3) : null, lastSeenAt: now - i * 7 * 3600_000, lastPlatform: i % 2 ? 'windows' : 'android', lastVersionName: '6.3.0', totalPlays: 420 - i * 37, totalListeningMs: (90 - i * 7) * 3600_000, playlistCount: 9 - (i % 6), aiToday: i % 4, createdAt: now - 60 * DAY, authProvider: 'email', deviceCount: 1 });
    if (at('userId')) return { user: row(PEOPLE.find((p) => p.id === at('userId')) || PEOPLE[0], 1), stats: { totalPlays: 383, totalListeningMs: 80 * 3600_000, likedCount: 41, playlistCount: 7, searchCount: 66, eventCount: 900 }, topArtists: [], ai: { today: 1 } };
    return { summary: { totalUsers: PEOPLE.length, onlineNowCount: 3, totalPlays: 2210, totalListeningMs: 610 * 3600_000 }, users: PEOPLE.map(row), messages: [], reports: [], crashes: [] };
  }
  if (u.pathname === '/api/friends') {
    if (method === 'POST') return { ok: true, relation: body?.action === 'accept' ? 'friends' : body?.action === 'cancel' ? 'none' : 'outgoing', user: PEOPLE.find((p) => p.id === body?.userId) };
    if (at('feed')) return { items: FRIENDS.map((f, i) => ({ friend: f, track: slim(T[(i * 5 + 3) % NAMES.length]), at: now - i * 37 * 60_000, live: i < 2 })) };
    if (at('suggest')) return { people: PEOPLE.slice(6).map((p, i) => ({ ...p, online: false, mutualFriends: 2, reason: ['Friends with meera and dev', 'You both play Moonwell', 'Friends with zoya', 'You both play Lune Atlas'][i], score: 1 })) };
    if (at('q')) return { people: PEOPLE.filter((p) => p.username.includes(at('q')!.replace('@', ''))).map((p) => ({ ...p, relation: FRIENDS.some((f) => f.id === p.id) ? 'friends' : 'none', mutualFriends: 1 })) };
    return { friends: FRIENDS, incoming: [{ ...PEOPLE[8], at: now - 3600_000 }], outgoing: [], blocked: [], syncTime: now };
  }
  if (u.pathname === '/api/profile') {
    if (at('bootstrap') || at('sync') || at('since')) return { serverTime: now, sync: {}, badges: { messages: 1, notifications: 2 } };
    const id = at('me') ? 'me' : at('userId');
    const p = [ME, ...PEOPLE].find((x) => x.id === id) || PEOPLE[0];
    const f = FRIENDS.find((x) => x.id === p.id);
    return { user: { ...p, bio: id === 'me' ? '' : 'Mostly headphones, mostly after midnight.', joinedAt: now - 200 * DAY }, relation: id === 'me' ? 'self' : f ? 'friends' : 'none', friendCount: 23, mutualFriends: { count: 3, names: ['kabir', 'dev'] }, nowPlaying: f?.nowPlaying || null, listening: { totalMs: 412 * 3600_000, totalPlays: 7210, weekMs: 11.4 * 3600_000, weekPlays: 188, topArtists: SONGS.slice(0, 4).map((s, i) => ({ artist: s.artist, plays: 90 - i * 14 })) }, publicPlaylists: PUBLIC.filter((x) => x.ownerName === p.username), blend: { id: 'b', matchPercent: 82, createdAt: now }, followedArtists: SONGS.map((s, i) => ({ id: `ar${i}`, name: s.artist, artworkUrl: art(i + BASE) })).slice(0, 5), privacy: { discoverable: 'everyone', showNowPlaying: true, showListening: true }, curator: { steals: 41, badge: null, bountyPoints: 0 } };
  }
  if (u.pathname === '/api/messages') {
    if (method === 'GET') {
      if (at('unread')) return { messages: 1, notifications: 2 };
      const w = at('with') || at('userId');
      if (w) return { with: { ...(PEOPLE.find((p) => p.id === w) || PEOPLE[0]), relation: 'friends', online: true }, muted: false, messages: at('before') ? (THREADS[w] || []).filter((m) => m.createdAt < Number(at('before'))).slice(-10) : (THREADS[w] || (THREADS[w] = [])).slice(-16), songBox: (THREADS[w] || []).filter((m) => m.track), hasMore: at('before') ? (THREADS[w] || []).filter((m) => m.createdAt < Number(at('before'))).length > 10 : (THREADS[w] || []).length > 16 };
      return { conversations: convs(), syncTime: now };
    }
    const to = body?.to || body?.userId || body?.with;
    if (body?.action === 'react') {
      for (const l of Object.values(THREADS)) for (const m of l) if (m.id === (body.messageId || body.id)) m.reactions = body.emoji ? { ...m.reactions, me: body.emoji } : Object.fromEntries(Object.entries(m.reactions || {}).filter(([k]) => k !== 'me'));
      return { ok: true };
    }
    if (body?.action === 'delete') {
      for (const l of Object.values(THREADS)) for (const m of l) if (m.id === body.messageId) return { message: Object.assign(m, { kind: 'text', text: 'Message deleted', track: null, reply: null, reactions: {}, deletedAt: Date.now(), updatedAt: Date.now() }) };
      return {};
    }
    const asked = body?.replyTo && Object.values(THREADS).flat().find((x) => x.id === body.replyTo);
    const m = msg('me', to, 0, { ...body, clientId: body?.clientId, readAt: null, createdAt: Date.now(), reply: asked ? { id: asked.id, from: asked.from, kind: asked.kind, preview: asked.text || asked.track?.title || '', artworkUrl: asked.track?.artworkUrl || null } : null });
    if (to && body?.kind) {
      (THREADS[to] ||= []).push(m);
      setTimeout(() => THREADS[to].push(msg(to, 'me', 0, { text: ['haha yes', 'okay playing it now', 'this is so good', 'send more like this'][THREADS[to].length % 4], createdAt: Date.now() })), 2600);
    }
    return { message: m };
  }
  if (u.pathname === '/api/notifications') return { items: [{ id: 'n1', type: 'steal', fromUserId: 'u1', fromName: 'kabir', title: 'kabir stole Late trains home', body: 'That’s 12 steals now', data: { publicId: 'pub0' }, createdAt: now - 20 * 60_000, readAt: null }, { id: 'n2', type: 'blend_accepted', fromUserId: 'u2', fromName: 'zoya', title: 'zoya blended with you', body: 'You two are 82% alike', data: {}, createdAt: now - 5 * 3600_000, readAt: now }], unread: 1, messagesUnread: 1 };
  if (u.pathname === '/api/artists') return at('artistId') ? { following: false, followers: 128 } : method === 'POST' ? { following: body?.follow ?? true, followers: 129 } : { artists: SONGS.map((s, i) => ({ id: `ar${i}`, name: s.artist, artworkUrl: art(i + BASE) })), syncTime: now };
  if (u.pathname === '/api/hooks') return at('taste') ? { artists: Object.fromEntries(SONGS.map((s) => [s.artist, 3])), seen: [], kept: [], syncTime: now } : { hooks: Object.fromEntries((at('ids') || '').split(',').map((id) => [id, { startMs: 14_000, endMs: 34_000, source: 'chorus' }])) };
  if (u.pathname === '/api/community') {
    if (at('charts')) return { curators: PEOPLE.slice(0, 5).map((p, i) => ({ user: p, stealsThisWeek: [18, 13, 9, 6, 4][i], stealsTotal: 90 - i * 13, badge: null })), playlists: PUBLIC };
    if (at('twins')) return { twins: PEOPLE.slice(3, 9).map((p, i) => ({ ...p, match: [94, 89, 85, 81, 76, 72][i], sharedArtists: SONGS.slice(i % 3, (i % 3) + 3).map((s) => s.artist), isFriend: i < 3 })) };
    if (at('battles')) return { active: BATTLES.slice(0, 1), recent: BATTLES.slice(1) };
    if (at('bounties')) return { bounties: BOUNTIES, leaders: PEOPLE.slice(0, 5).map((p, i) => ({ ...p, points: 120 - i * 20 })) };
    if (at('bounty')) return { bounty: BOUNTIES.find((b) => b.id === at('bounty')) || BOUNTIES[0], answers: at('bounty') === 'q1' ? [{ id: 'a1', bountyId: 'q1', userId: 'u0', username: 'meera', track: slim(T[8]), note: 'the ending', picked: false, createdAt: now }] : [], isMine: false };
    if (body?.action === 'battle_vote' || body?.side) {
      const b = BATTLES[0];
      if (b.myVote) b.votes[b.myVote]--;
      b.myVote = body.side;
      b.votes[body.side as 'a' | 'b']++;
      return structuredClone(b);
    }
    return { ok: true };
  }
  return {};
}
const REPLY = 'Here are a few that move slowly and stay warm. They start quiet, and the last one opens up a little.';
async function aiTask(task: string, input: any): Promise<any> {
  await wait(1400);
  const songs = [4, 10, 15, 18].map((i) => ({ title: T[i].title, artist: T[i].artist }));
  switch (task) {
    case 'chat_history':
      return { messages: !location.search.includes('talked=1') ? [] : ['Something calm to study to', 'Make it a little warmer', 'Who sings Glasshouse?'].flatMap((q, i) => [{ id: `q${i}`, role: 'user', text: q, songs: [], tracks: [], playlist: null, followups: [], createdAt: now - (3 - i) * 9 * 3600_000 }, { id: `a${i}`, role: 'assistant', text: i === 2 ? 'Saltwater does. It is the second song on Tidal Rooms, recorded in one take with the windows open, which is why you can hear the rain near the end.' : REPLY, songs: i === 2 ? [] : songs, tracks: i === 2 ? [] : [4, 10, 15, 18].map((k) => slim(T[k])), playlist: null, followups: i === 2 ? ['Play it', 'More by Saltwater', 'What is it about?'] : [], createdAt: now - (3 - i) * 9 * 3600_000 + 4000 }]) };
    case 'personality': return { title: 'The last one awake', tagline: 'You save the loud songs for daylight. After midnight it is all bass and rain.', traits: ['Patient', 'A little nostalgic', 'Loyal to the album cut'], cover: '' };
    case 'blend': return { why: 'You both go quiet after ten at night, and you both play Moonwell more than is reasonable. Kabir brings the drums.', name: 'Two tides', description: 'Yours, theirs and where they meet' };
    case 'describe': return { title: 'Slow water', description: 'Warm and unhurried', songs };
    case 'duo': return { reply: 'You both like it slow and low. Try these.', songs };
    case 'diary': return { headline: 'A week that started slow', days: (input?.days || []).map((d: any) => ({ day: d.day, line: `${d.songs[0]?.title || 'Something quiet'} on repeat, then an early night.` })), closing: 'Next week could use a little more daylight.' };
    case 'meaning': return input?.line !== undefined || input?.lineIndex !== undefined || input?.index !== undefined ? { meaning: 'They mean the feeling, not the place.', words: [{ word: 'lanterns', meaning: 'the wishes people let go of' }] } : { about: 'Someone lets go of a wish and watches where the river takes it.', mood: 'Gentle', themes: ['Letting go', 'Summer nights'] };
    case 'quota': return { used: 6, limit: 40, remaining: 34, unlimited: false, resetsAt: now + DAY / 2 };
    default: return {};
  }
}

const noop = () => () => {};
const api: Record<string, Record<string, (...a: any[]) => any>> = {
  window: { getPendingDeepLink: async () => null, onDeepLink: noop, onMediaKey: noop, onWindowState: noop, isMaximized: async () => false },
  vault: {
    getState: () => same(),
    toggleLike: (t: Track) => same(() => (toggle(V.likedTracks, t), (V.dislikedTracks = V.dislikedTracks.filter((x) => x.id !== t.id)))),
    toggleDislike: (t: Track) => same(() => (toggle(V.dislikedTracks, t), (V.likedTracks = V.likedTracks.filter((x) => x.id !== t.id)))),
    createPlaylist: (name: string) => same(() => V.playlists.unshift({ ...list(`p${Date.now()}`, name, [], 0) })),
    renamePlaylist: (id: string, name: string, description: string) => same(() => Object.assign(V.playlists.find((p) => p.id === id) || {}, { name, description })),
    setPlaylistCover: (id: string, artworkUrl: string) => same(() => Object.assign(V.playlists.find((p) => p.id === id) || {}, { artworkUrl })),
    deletePlaylist: (id: string) => same(() => (V.playlists = V.playlists.filter((p) => p.id !== id))),
    addTrackToPlaylist: (id: string, t: Track) => same(() => V.playlists.find((p) => p.id === id)?.tracks.push(t)),
    removeTrackFromPlaylist: (id: string, tid: string) => same(() => { const p = V.playlists.find((x) => x.id === id); if (p) p.tracks = p.tracks.filter((t) => t.id !== tid); }),
    removeDuplicatesFromPlaylist: async (id: string) => ({ removedCount: dedupePlaylist(V, id), vault: await same() }),
    reorderPlaylistTrack: (id: string, a: number, b: number) => same(() => { const p = V.playlists.find((x) => x.id === id); if (p) p.tracks.splice(b, 0, ...p.tracks.splice(a, 1)); }),
    saveQueueAsPlaylist: (name: string, tracks: Track[]) => same(() => V.playlists.unshift({ ...list(`p${Date.now()}`, name, [], 0), tracks, createdAt: Date.now() })),
    updateSettings: (p: object) => same(() => Object.assign(V.settings, p)),
    recordSearch: (query: string) => same(() => (V.recentSearches = [{ query, searchedAt: Date.now() } as any, ...V.recentSearches.filter((r) => r.query !== query)])),
    removeRecentSearch: (q: string) => same(() => (V.recentSearches = V.recentSearches.filter((r) => r.query !== q))),
    clearRecentSearches: () => same(() => (V.recentSearches = [])),
    saveTrackMemory: (m: any) => same(() => (V.trackMemories[m.trackId] = m)),
    deleteTrackMemory: (id: string) => same(() => void delete V.trackMemories[id]),
  },
  local: {},
  music: {
    getHomeFeed: async () => (await wait(500), shelves),
    getMoodCategories: async () => ['Chill', 'Focus', 'Romance', 'Party', 'Rain', 'Workout', 'Sleep', 'Road trip', 'Bollywood', 'Punjabi', 'Indie', 'Lo-fi', 'Ghazals', 'Old gold', 'Electronic', 'Tamil', 'Sad', 'Morning'].map((title, i) => ({ id: `c${i}`, title, browseId: `cat${i}`, params: null, accentColor: '' })),
    getArtistDetail: async (id: string) => { const i = Number(id.slice(2)) || 0; return { id, browseId: id, name: SONGS[i].artist, subscriberCount: '1.2M', artworkUrl: art(i + BASE), topTracks: T.filter((_, k) => k % BASE === i).concat(T.slice(0, 6)), albums: [album(i, NAMES[i][0]), album(i + BASE, NAMES[i + BASE][0]), album(i + BASE * 2, NAMES[i + BASE * 2][0])] }; },
    getCategoryDetail: async (_: string, __: string, title: string) => ({ title, browseId: '', shelves: shelves.slice(0, 2) }),
    getBrowseCollection: async (id: string) => { await wait(350); const i = Number(id.slice(2)) || 0; return { title: NAMES[i][0], subtitle: NAMES[i][1], artworkUrl: art(i), tracks: Array.from({ length: 9 }, (_, k) => T[(i + k * 5) % NAMES.length]) }; },
    search: async (q: string, f: string) => { await wait(380); const s = sample(q); return { topResult: f === 'ARTISTS' ? artist(idx(s[0]) % BASE) : item(s[0]), songs: f === 'SONGS' || f === 'ALL' ? s : [], albums: f === 'ALBUMS' || f === 'ALL' ? [album(8, 'Marine Drive'), album(14, 'Chalk Hills')] : [], artists: f === 'ARTISTS' || f === 'ALL' ? Array.from({ length: BASE }, (_, i) => artist(i)) : [], playlists: [] }; },
    getSuggestions: async (q: string) => T.filter((t) => t.title.toLowerCase().includes(q.toLowerCase())).slice(0, 5).map((t) => t.title.toLowerCase()),
    getRadioNext: async (id: string) => T.filter((t) => t.id !== id).slice(0, 14),
    getSmartRadio: async (id: string) => { const i = idx({ id }); return Array.from({ length: 12 }, (_, k) => T[(i + 3 + k * 7) % NAMES.length]).filter((t) => t.id !== id); },
    // On the website the songs are ready-made files (website/public/app/songs, from the same notes).
    getPlaybackUrl: async (t: Track) => (/^\/app\//.test(location.pathname) ? `songs/${idx(t) % BASE}.m4a` : render(idx(t))),
    renderDemo: (i: number) => render(i),
    musicVideo: async () => null,
    findAlbumAudio: async () => null,
    heatmapHook: async () => ({ startMs: 14_000, endMs: 34_000, source: 'heatmap' }),
    warm: async () => true,
    getLyrics: async (t: Track) => words(idx(t)),
    translateLyrics: async (lines: string[]) => ({ lines, language: 'en' }),
    getSponsorSegments: async () => [],
    toggleOfflineDownload: (t: Track) => same(() => toggle(V.downloadedTracks, t)),
    getCacheStats: async () => ({ cacheBytes: 212_000_000, downloadsBytes: 84_000_000 }),
    fetchArtworkDataUrl: async (u: string) => u,
  },
  backup: {},
  cloud: {
    checkVersion: async () => ({ latestVersionCode: 20, latestVersionName: '6.0.0', websiteUrl: '', directApkUrl: '', releaseNotes: '', mandatory: false }),
    onUpdateRequired: noop,
    syncNow: () => same(),
    refreshSession: () => same(),
    sendPresence: () => same(),
    ai: aiTask,
    aiChatStream: async (message: string, on: (e: any) => void) => {
      await wait(2400);
      for (const w of REPLY.split(' ')) {
        on({ t: 'delta', text: `${w} ` });
        await wait(38);
      }
      on({ t: 'cards', kind: 'songs' });
      await wait(700);
      const base = { songs: [], tracks: [], playlist: null, followups: [], createdAt: Date.now() };
      on({ t: 'done', userMessage: { ...base, id: `q${Date.now()}`, role: 'user', text: message }, message: { ...base, id: `a${Date.now()}`, role: 'assistant', text: REPLY, songs: [4, 10, 15, 18].map((i) => ({ title: T[i].title, artist: T[i].artist })), followups: ['Make it slower', 'Save these as a playlist'] } });
    },
    social,
    publicPlaylists: async (q: string) => PUBLIC.filter((p) => p.name.toLowerCase().includes((q || '').toLowerCase())),
    publicPlaylist: async (id: string) => ({ ...PUBLIC.find((p) => p.publicId === id)!, tracks: Array.from({ length: 11 }, (_, k) => T[(Number(id.slice(3)) * 3 + k * 5) % NAMES.length]), isMine: false, remixList: [] }),
    myPublicPlaylists: async () => [],
    publishPlaylist: async () => PUBLIC[0],
    stealPlaylist: async (id: string) => { const p = PUBLIC.find((x) => x.publicId === id)!; const n = { ...list(`p${Date.now()}`, p.name, [1, 6, 11, 16], 0) }; V.playlists.unshift(n); return { vault: await same(), playlistId: n.id, steals: p.steals + 1, counted: true }; },
    getLyricsOffset: async () => null,
    getWrappedStats: async () => { await wait(300); const n = V.listeningHistory; const c = new Map<string, number>(); n.forEach((h) => c.set(h.artist, (c.get(h.artist) || 0) + 1)); const s = new Map<string, number>(); n.forEach((h) => s.set(h.trackId, (s.get(h.trackId) || 0) + 1)); return { totalPlays: 7210, totalListeningMs: 24_731 * 60_000, totalListeningMinutes: 24_731, topArtists: [...c].sort((a, b) => b[1] - a[1]).map(([artist, plays]) => ({ artist, plays: plays * 9, listeningMs: 0 })), topTracks: [...s].sort((a, b) => b[1] - a[1]).slice(0, 8).map(([id, plays]) => ({ trackId: id, title: T[idx({ id })].title, artist: T[idx({ id })].artist, artworkUrl: art(idx({ id })), plays: plays * 9, listeningMs: 0 })) }; },
    createJamRoom: async () => (await wait(500), jam(4)),
    joinJamRoom: async (code: string) => (await wait(500), jam(5, code)),
    fetchJamRoom: async () => room || jam(4),
    addTrackToJamRoom: async (_: string, t: Track) => (room!.queue.push(t), structuredClone(room)),
    sendJamPulse: async (_: string, emoji: string) => ({ ...room, latestPulse: { emoji, from: 'you', at: 0 } }),
    syncJamPlayback: async () => structuredClone(room),
    publicJamRooms: async () => [{ roomCode: 'RAIN77', title: 'Rainy desk', hostName: 'zoya', listeners: 14, isPlaying: true, nowPlaying: slim(T[7]) }, { roomCode: 'NIGHT1', title: 'After midnight', hostName: 'dev', listeners: 6, isPlaying: true, nowPlaying: slim(T[14]) }],
    generateSonicBlend: async (who: string) => (await wait(2600), { blendName: `You and ${who}`, friendUsername: who, matchPercent: 82, sharedArtists: SONGS.slice(0, 4).map((s) => s.artist), tracks: Array.from({ length: 12 }, (_, k) => T[(k * 7 + 2) % NAMES.length]), savedPlaylistId: 'p1' }),
  },
  accounts: { getStatus: async () => ({ youtube: { connected: false }, google: { connected: false }, spotify: { connected: false } }), listPlaylists: async () => [], onImportProgress: noop },
};
/** Anything not listed quietly does nothing, so no screen can break the preview. */
const shy = (area: string, fns: Record<string, any>) => new Proxy(fns, { get: (o, k: string) => o[k] || (k.startsWith('on') ? noop : async () => (area === 'vault' || area === 'local' || area === 'cloud' ? same() : null)) });
const known = Object.fromEntries(Object.entries(api).map(([area, fns]) => [area, shy(area, fns as Record<string, any>)]));
(window as any).grooveDesktop = new Proxy(known, { get: (o, area: string) => (o[area] ||= shy(area, {})) });
(window as any).grooveDemo = { jam, V };
