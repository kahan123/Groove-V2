import type { AdminBroadcastMessage, AdminOverviewResponse, AdminUserDetailResponse } from '../../electron/types';

/*
 * The admin pages show other people's records, some made by versions of Groove from long ago. Whatever is
 * missing in one is filled in here, so a single odd record can never break the page.
 */
const text = (v: unknown, or = '') => (typeof v === 'string' && v.trim() ? v : or);
const num = (v: unknown) => (Number.isFinite(Number(v)) ? Number(v) : 0);
const list = <T>(v: unknown): T[] => (Array.isArray(v) ? v.filter((x) => x && typeof x === 'object') : []);
type Row = Record<string, any>;

const NO_NAME = 'No name';
const person = (u: Row): Row => ({
  ...u,
  id: text(u?.id),
  username: text(u?.username, NO_NAME),
  email: text(u?.email),
  authProvider: text(u?.authProvider, 'email'),
  isOnline: !!u?.isOnline,
  nowPlaying: text(u?.nowPlaying?.title) ? { ...u.nowPlaying, artist: text(u.nowPlaying.artist) } : null,
  lastSeenAt: num(u?.lastSeenAt),
  createdAt: num(u?.createdAt),
  deviceCount: num(u?.deviceCount),
  totalPlays: num(u?.totalPlays),
  totalListeningMs: num(u?.totalListeningMs),
  playlistCount: num(u?.playlistCount),
  aiToday: num(u?.aiToday),
});
const song = (t: Row): Row => ({ ...t, title: text(t.title, 'Untitled'), artist: text(t.artist) });
export const cleanMessages = (v: unknown) => list<Row>(v).map((m) => ({ ...m, id: text(m.id), title: text(m.title), body: text(m.body), severity: text(m.severity, 'info'), createdAt: num(m.createdAt) })) as unknown as AdminBroadcastMessage[];

export function cleanOverview(r: unknown): AdminOverviewResponse {
  const o = (r || {}) as Row;
  const s = (o.summary || {}) as Row;
  return {
    ...o,
    summary: { ...s, totalUsers: num(s.totalUsers), onlineNowCount: num(s.onlineNowCount), totalPlays: num(s.totalPlays), totalListeningMs: num(s.totalListeningMs) },
    users: list<Row>(o.users).map(person).filter((u) => u.id),
    messages: cleanMessages(o.messages),
  } as unknown as AdminOverviewResponse;
}

export function cleanDetail(r: unknown): AdminUserDetailResponse {
  const d = (r || {}) as Row;
  if (!d.user) throw new Error('The server didn’t send this listener.');
  const s = (d.stats || {}) as Row;
  const ai = (d.ai || {}) as Row;
  return {
    ...d,
    user: person(d.user),
    stats: { ...s, totalPlays: num(s.totalPlays), totalListeningMs: num(s.totalListeningMs), likedCount: num(s.likedCount), playlistCount: num(s.playlistCount), searchCount: num(s.searchCount), eventCount: num(s.eventCount) },
    playHistory: list<Row>(d.playHistory).map(song),
    topArtists: list<Row>(d.topArtists).map((a) => ({ ...a, artist: text(a.artist, 'Unknown artist'), plays: num(a.plays) })),
    searches: list<Row>(d.searches).map((x) => ({ query: text(x.query), searchedAt: num(x.searchedAt) })).filter((x) => x.query),
    playlists: list<Row>(d.playlists).map((p) => ({ ...p, id: text(p.id), name: text(p.name, 'Untitled playlist'), trackCount: num(p.trackCount), tracks: list<Row>(p.tracks).map(song) })),
    recentActivity: list<Row>(d.recentActivity).map((a) => ({ ...a, type: text(a.type, 'activity'), timestamp: num(a.timestamp) })),
    ai: { ...ai, today: num(ai.today), total: num(ai.total), dailyLimit: num(ai.dailyLimit) || 150, byDay: list<Row>(ai.byDay).map((b) => ({ day: text(b.day), count: num(b.count) })) },
    aiLog: list<Row>(d.aiLog).map((a) => ({ ...a, task: text(a.task, 'question'), summary: text(a.summary), at: num(a.at) })),
    aiChat: list<Row>(d.aiChat).map((m) => ({ ...m, role: text(m.role, 'user'), text: text(m.text), songs: list<Row>(m.songs).map(song), playlist: m.playlist ? { name: text(m.playlist.name, 'Playlist'), songCount: num(m.playlist.songCount) } : null, createdAt: num(m.createdAt) })),
    friends: list<Row>(d.friends).map((f) => ({ ...f, id: text(f.id), username: text(f.username, NO_NAME) })),
    conversations: list<Row>(d.conversations).map((c) => ({ with: { id: text(c.with?.id), username: text(c.with?.username, NO_NAME) }, messages: list<Row>(c.messages).map((m) => ({ ...m, text: text(m.text), createdAt: num(m.createdAt) })) })),
    publicPlaylists: list(d.publicPlaylists),
    stolenPlaylists: list<Row>(d.stolenPlaylists).map((p) => ({ ...p, name: text(p.name, 'Playlist') })),
    reports: { against: list(d.reports?.against), filed: list(d.reports?.filed) },
  } as unknown as AdminUserDetailResponse;
}
