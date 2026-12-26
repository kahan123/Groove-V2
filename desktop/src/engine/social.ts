import { useEffect, useSyncExternalStore } from 'react';
import type { Playlist, Track } from '../../electron/types';
import { aiError, chatTrack, toChatTrack, type ChatTrack } from './ai';
import { keepFor, nearest, read, write } from './keep';

/*
 * Friends, profiles, messages, community and notifications on Windows.
 * Cache-first + stale-while-revalidate + watermark delta sync + durable offline outbox.
 * Stored in per-user localStorage namespaces (completely separate from `audio-cache` so
 * "Clear cache" only removes cached songs).
 */

const bridge = () => window.grooveDesktop;
const get = <T,>(path: string) => bridge().cloud.social<T>('GET', path);
const post = <T,>(path: string, body: unknown) => bridge().cloud.social<T>('POST', path, body);
export const socialError = aiError;

export interface Person {
  id: string;
  username: string;
  avatarIndex: number;
  avatarColorArgb: number;
}
export interface NowPlaying {
  trackId: string | null;
  title: string;
  artist: string;
  artworkUrl?: string | null;
  durationMs: number;
  isPlaying: boolean;
  updatedAt: number;
}
export interface Presence {
  id: string;
  online: boolean;
  nowPlaying: NowPlaying | null;
}
export type Relation = 'self' | 'friends' | 'outgoing' | 'incoming' | 'blocked' | 'blocked_by' | 'none';
export interface Friend extends Person {
  since: number;
  online: boolean;
  nowPlaying: NowPlaying | null;
}
export interface FriendsOverview {
  friends: Friend[];
  incoming: (Person & { at: number })[];
  outgoing: (Person & { at: number })[];
  blocked: (Person & { at: number })[];
}
export interface Suggestion extends Person {
  online: boolean;
  mutualFriends: number;
  match: number;
  reason: string;
}
export interface FeedItem {
  friend: Person;
  track: ChatTrack;
  at: number;
  live: boolean;
}
export interface Privacy {
  discoverable: 'everyone' | 'friends_of_friends' | 'nobody';
  showNowPlaying: boolean;
  showListening: boolean;
  /** People who aren't friends may send a first message, which waits under Requests. */
  messageRequests?: boolean;
}
export interface Anthem {
  track: ChatTrack;
  startMs: number;
}
export interface Profile {
  anthem?: Anthem | null;
  canMessage?: boolean;
  user: Person & { bio: string; joinedAt: number };
  relation: Relation;
  friendCount: number;
  mutualFriends: { count: number; names: string[] };
  nowPlaying: NowPlaying | null;
  listening: { totalMs: number; totalPlays: number; weekMs: number; weekPlays: number; topArtists: { artist: string; plays: number }[] } | null;
  publicPlaylists: { publicId: string; name: string; trackCount: number; steals: number; artworkUrl: string | null; previewArt: string[]; ownerName: string; description: string | null; playlistId: string; updatedAt: number }[];
  blend: { id: string; matchPercent: number; createdAt: number } | null;
  followedArtists?: FollowedArtist[];
  privacy?: Privacy;
  curator?: { steals: number; badge: string | null; bountyPoints: number };
}
export interface FollowedArtist {
  id: string;
  name: string;
  artworkUrl: string | null;
  followedAt?: number;
}
export interface Message {
  id: string;
  convId: string;
  from: string;
  to: string;
  kind: 'text' | 'song' | 'playlist' | 'blend_request' | 'blend_ready' | 'clip' | 'jam_invite' | 'groove_pick';
  text: string;
  note: string;
  track: ChatTrack | null;
  playlist: { name: string; description: string | null; artworkUrl: string | null; tracks: ChatTrack[] } | null;
  blend: { status: string; blendId?: string; name?: string; matchPercent?: number; sharedArtists?: string[]; tracks?: ChatTrack[] } | null;
  clip?: Clip | null;
  jam?: { roomCode: string; title: string } | null;
  groove?: { tracks: ChatTrack[] } | null;
  /** The message this one answers. */
  reply?: Quote | null;
  /** Taken back by whoever wrote it. */
  deletedAt?: number | null;
  reactions: Record<string, string>;
  createdAt: number;
  updatedAt?: number;
  readAt: number | null;
  pending?: boolean;
  failed?: boolean;
  /** Not sent for lack of internet: it goes out by itself. */
  waiting?: boolean;
  clientId?: string | null;
}
export interface Quote {
  id: string;
  from: string;
  kind: string;
  preview: string;
  artworkUrl?: string | null;
}
export interface Clip {
  startMs: number;
  endMs: number;
  lines: string[];
  times?: number[];
}
export interface Conversation {
  convId: string;
  with: Person & { online: boolean; relation?: Relation };
  /** From someone who isn't a friend: waiting for your answer, or for theirs. */
  request?: 'incoming' | 'outgoing' | null;
  last: { from: string; kind: string; preview: string } | null;
  lastAt: number;
  unread: number;
  muted: boolean;
}
export interface Thread {
  with: Person & { relation: Relation; online: boolean };
  request?: 'incoming' | 'outgoing' | null;
  muted: boolean;
  messages: Message[];
  songBox?: Message[];
  hasMore: boolean;
  delta?: boolean;
  serverTime?: number;
}
export interface Notice {
  id: string;
  type: string;
  fromUserId: string | null;
  fromName: string | null;
  title: string;
  body: string;
  data: Record<string, string>;
  createdAt: number;
  readAt: number | null;
}

export interface SyncMarks {
  friends: number;
  artists: number;
  inbox: number;
  notices: number;
  hooks: number;
}

export type HookSource = 'heatmap' | 'chorus' | 'default';
export interface HookTime {
  startMs: number;
  endMs: number;
  source: HookSource;
}
export type HookSignal = 'skip' | 'watched' | 'full' | 'replay' | 'keep' | 'send' | 'dislike';
export interface HookTaste {
  artists: Record<string, number>;
  seen: string[];
  kept: string[];
  unchanged?: boolean;
  syncTime?: number;
}

export interface PublicSummary {
  publicId: string;
  playlistId: string;
  name: string;
  description: string | null;
  ownerName: string;
  artworkUrl: string | null;
  previewArt: string[];
  trackCount: number;
  steals: number;
  trophies?: number;
  remixes?: number;
  remixOf?: { publicId: string; name: string; ownerName: string } | null;
  updatedAt: number;
}
export interface Curator {
  user: Person;
  stealsThisWeek: number;
  stealsTotal: number;
  badge: string | null;
}
export interface Twin extends Person {
  match: number;
  sharedArtists: string[];
  isFriend: boolean;
}
export interface Battle {
  id: string;
  theme: string;
  a: PublicSummary | null;
  b: PublicSummary | null;
  votes: { a: number; b: number };
  endsAt: number;
  status: 'active' | 'finished';
  winner: 'a' | 'b' | 'tie' | null;
  myVote: 'a' | 'b' | null;
  startedBy: string;
}
export interface Bounty {
  id: string;
  userId: string;
  username: string;
  text: string;
  status: 'open' | 'closed';
  answers: number;
  createdAt: number;
}
export interface BountyAnswer {
  id: string;
  bountyId: string;
  userId: string;
  username: string;
  track: ChatTrack;
  note: string;
  picked: boolean;
  createdAt: number;
}

interface ChartsData {
  curators: Curator[];
  playlists: (PublicSummary & { stealsThisWeek: number })[];
}
interface BattlesData {
  active: Battle[];
  recent: Battle[];
}
interface BountiesData {
  bounties: Bounty[];
  leaders: (Person & { points: number })[];
}
interface TwinsData {
  twins: Twin[];
  needMore?: boolean;
}
interface Badges {
  messages: number;
  notifications: number;
}
interface CachedState {
  schemaVersion: number;
  bootstrapped: boolean;
  sync: SyncMarks;
  badges: Badges;
  friends: FriendsOverview | null;
  conversations: Conversation[] | null;
  notifications: Notice[] | null;
  followedArtists: FollowedArtist[] | null;
  suggestions: Suggestion[] | null;
  feed: FeedItem[] | null;
  myProfile: Profile | null;
  hookTaste: HookTaste | null;
  charts: ChartsData | null;
  battles: BattlesData | null;
  bounties: BountiesData | null;
  twins: TwinsData | null;
  friendsAt: number;
  artistsAt: number;
  inboxAt: number;
  noticesAt: number;
  suggestionsAt: number;
  feedAt: number;
  myProfileAt: number;
  hooksTasteAt: number;
  communityAt: number;
}
interface CachedThread {
  schemaVersion: number;
  thread: Thread;
  lastCreatedAt: number;
  lastUpdatedAt: number;
  savedAt: number;
}
interface OutboxOp {
  id: string;
  kind: 'msg_send' | 'hook_signals' | 'read_notices';
  targetId?: string;
  body?: unknown;
  createdAt: number;
}

const SCHEMA_VERSION = 1;
const MAX_MESSAGES_PER_THREAD = 200;
const MAX_SONGBOX_ITEMS = 60;
const MAX_CACHED_THREADS = 40;
const MAX_OUTBOX = 100;
const SONGBOX_KINDS = new Set(['song', 'playlist', 'blend_ready', 'clip', 'groove_pick']);

const emptyState = (): CachedState => ({
  schemaVersion: SCHEMA_VERSION,
  bootstrapped: false,
  sync: { friends: 0, artists: 0, inbox: 0, notices: 0, hooks: 0 },
  badges: { messages: 0, notifications: 0 },
  friends: null,
  conversations: null,
  notifications: null,
  followedArtists: null,
  suggestions: null,
  feed: null,
  myProfile: null,
  hookTaste: null,
  charts: null,
  battles: null,
  bounties: null,
  twins: null,
  friendsAt: 0,
  artistsAt: 0,
  inboxAt: 0,
  noticesAt: 0,
  suggestionsAt: 0,
  feedAt: 0,
  myProfileAt: 0,
  hooksTasteAt: 0,
  communityAt: 0,
});

const safeKey = (raw: string) => raw.replace(/[^a-zA-Z0-9_-]/g, '_').slice(0, 48) || 'anon';
const ns = (uid: string) => `groove.sc.${safeKey(uid)}`;
const stateKey = (uid: string) => `${ns(uid)}.state`;
const threadKey = (uid: string, peerId: string) => `${ns(uid)}.t.${safeKey(peerId)}`;
const threadIndexKey = (uid: string) => `${ns(uid)}.tidx`;
const outboxKey = (uid: string) => `${ns(uid)}.outbox`;

function readLS<T>(key: string): T | null {
  try {
    const raw = localStorage.getItem(key);
    return raw ? (JSON.parse(raw) as T) : null;
  } catch {
    return null;
  }
}
function writeLS(key: string, value: unknown) {
  try {
    localStorage.setItem(key, JSON.stringify(value));
  } catch {
    /* ignore storage quota failures */
  }
}

let activeUserId: string | null = null;
let state: CachedState = emptyState();
let outbox: OutboxOp[] = [];
const profileMem = new Map<string, { data: Profile; at: number }>();
const artistStatusMem = new Map<string, { data: { following: boolean; followers: number }; at: number }>();
const threadMem = new Map<string, CachedThread>();
const inFlight = new Map<string, Promise<unknown>>();
const listeners = new Set<() => void>();
const threadListeners = new Map<string, Set<() => void>>();

function emit() {
  listeners.forEach((l) => l());
}
function emitThread(peerId: string) {
  threadListeners.get(peerId)?.forEach((l) => l());
}

function subscribe(l: () => void) {
  listeners.add(l);
  return () => listeners.delete(l);
}
function subscribeThread(peerId: string, l: () => void) {
  let set = threadListeners.get(peerId);
  if (!set) threadListeners.set(peerId, (set = new Set()));
  set.add(l);
  return () => {
    set?.delete(l);
  };
}

function updateState(fn: (cur: CachedState) => CachedState) {
  state = fn(state);
  if (activeUserId) writeLS(stateKey(activeUserId), state);
  emit();
}

function dedupe<T>(key: string, fn: () => Promise<T>): Promise<T> {
  const existing = inFlight.get(key) as Promise<T> | undefined;
  if (existing) return existing;
  const p = fn().finally(() => {
    if (inFlight.get(key) === p) inFlight.delete(key);
  });
  inFlight.set(key, p);
  return p;
}

export const isNetworkErr = (err: unknown) => {
  const msg = String((err as { message?: string })?.message || err || '').toLowerCase();
  return msg.includes('network') || msg.includes('fetch') || msg.includes('offline') || msg.includes('timeout') || msg.includes('econn') || msg.includes('failed to connect') || msg.includes('unable to resolve') || msg.includes('internet connection') || msg.includes('enotfound');
};

export function activateSocialUser(userId: string) {
  const clean = userId.trim();
  if (!clean || activeUserId === clean) return;
  activeUserId = clean;
  inFlight.clear();
  profileMem.clear();
  artistStatusMem.clear();
  threadMem.clear();
  const saved = readLS<CachedState>(stateKey(clean));
  state = saved && saved.schemaVersion === SCHEMA_VERSION ? { ...emptyState(), ...saved } : emptyState();
  outbox = readLS<OutboxOp[]>(outboxKey(clean)) || [];
  emit();
}

export function clearActiveSocialUser(deleteDiskForUserId?: string) {
  activeUserId = null;
  state = emptyState();
  outbox = [];
  inFlight.clear();
  profileMem.clear();
  artistStatusMem.clear();
  threadMem.clear();
  if (deleteDiskForUserId) {
    const prefix = `${ns(deleteDiskForUserId)}.`;
    try {
      const drop: string[] = [];
      for (let i = 0; i < localStorage.length; i++) {
        const k = localStorage.key(i);
        if (k && k.startsWith(prefix)) drop.push(k);
      }
      drop.forEach((k) => localStorage.removeItem(k));
    } catch {
      /* ignore */
    }
  }
  emit();
}

function getCachedThread(peerId: string): CachedThread | null {
  const mem = threadMem.get(peerId);
  if (mem) return mem;
  if (!activeUserId) return null;
  const saved = readLS<CachedThread>(threadKey(activeUserId, peerId));
  if (saved && saved.schemaVersion === SCHEMA_VERSION) {
    threadMem.set(peerId, saved);
    return saved;
  }
  return null;
}

function persistThread(peerId: string, thread: Thread) {
  const msgs = [...thread.messages].sort((a, b) => a.createdAt - b.createdAt).slice(-MAX_MESSAGES_PER_THREAD);
  const box = thread.songBox?.slice(0, MAX_SONGBOX_ITEMS);
  const lastCreatedAt = msgs.reduce((m, x) => Math.max(m, x.createdAt || 0), 0);
  const lastUpdatedAt = msgs.reduce((m, x) => Math.max(m, x.updatedAt || x.createdAt || 0), lastCreatedAt);
  const entry: CachedThread = {
    schemaVersion: SCHEMA_VERSION,
    thread: { ...thread, messages: msgs, songBox: box },
    lastCreatedAt,
    lastUpdatedAt,
    savedAt: Date.now(),
  };
  threadMem.set(peerId, entry);
  if (activeUserId) {
    writeLS(threadKey(activeUserId, peerId), entry);
    const idx = (readLS<string[]>(threadIndexKey(activeUserId)) || []).filter((p) => p !== peerId);
    idx.unshift(peerId);
    if (idx.length > MAX_CACHED_THREADS) {
      const removed = idx.splice(MAX_CACHED_THREADS);
      for (const r of removed) {
        threadMem.delete(r);
        try {
          localStorage.removeItem(threadKey(activeUserId, r));
        } catch {
          /* ignore */
        }
      }
    }
    writeLS(threadIndexKey(activeUserId), idx);
  }
  emitThread(peerId);
}

export function mergeConfirmedMessage(peerId: string, confirmed: Message) {
  const cur = getCachedThread(peerId);
  if (!cur) return;
  const msgs = [...cur.thread.messages.filter((x) => x.id !== confirmed.id && (!confirmed.clientId || x.clientId !== confirmed.clientId)), confirmed];
  const isBox = SONGBOX_KINDS.has(confirmed.kind);
  const rest = cur.thread.songBox?.filter((x) => x.id !== confirmed.id);
  const box = isBox && rest ? [confirmed, ...rest].slice(0, MAX_SONGBOX_ITEMS) : confirmed.deletedAt ? rest : cur.thread.songBox;
  persistThread(peerId, { ...cur.thread, messages: msgs, songBox: box });
}

function enqueueOutbox(op: OutboxOp) {
  outbox = [...outbox.filter((x) => x.id !== op.id), op].slice(-MAX_OUTBOX);
  if (activeUserId) writeLS(outboxKey(activeUserId), outbox);
}
function removeOutbox(id: string) {
  outbox = outbox.filter((x) => x.id !== id);
  if (activeUserId) writeLS(outboxKey(activeUserId), outbox);
}

export async function flushOutbox() {
  if (!activeUserId || !outbox.length) return;
  for (const op of [...outbox]) {
    try {
      if (op.kind === 'msg_send') {
        const res = await post<{ message?: Message }>('/api/messages', op.body);
        if (res.message && op.targetId) mergeConfirmedMessage(op.targetId, res.message);
      } else if (op.kind === 'hook_signals') {
        await post('/api/hooks', op.body);
      } else if (op.kind === 'read_notices') {
        await post('/api/notifications', { action: 'read' });
      }
      removeOutbox(op.id);
    } catch (err) {
      // No internet: everything waits its turn. Anything else was refused for good, so it steps aside
      // instead of holding up what was written after it.
      if (isNetworkErr(err)) break;
      removeOutbox(op.id);
    }
  }
}

function applyPresence(presence: Presence[]) {
  if (!presence.length) return;
  const map = new Map(presence.map((p) => [p.id, p]));
  updateState((cur) => ({
    ...cur,
    friends: cur.friends
      ? {
          ...cur.friends,
          friends: [...cur.friends.friends]
            .map((f) => {
              const pr = map.get(f.id);
              return pr ? { ...f, online: pr.online, nowPlaying: pr.nowPlaying } : f;
            })
            .sort((a, b) => Number(!!b.nowPlaying) - Number(!!a.nowPlaying) || Number(b.online) - Number(a.online) || a.username.localeCompare(b.username)),
        }
      : null,
    conversations: cur.conversations
      ? cur.conversations.map((c) => {
          const pr = map.get(c.with.id);
          return pr ? { ...c, with: { ...c.with, online: pr.online } } : c;
        })
      : null,
  }));
}

interface SyncEnvelope {
  serverTime: number;
  sync: SyncMarks;
  badges: Badges;
  friends?: FriendsOverview;
  conversations?: Conversation[];
  notifications?: Notice[];
  followedArtists?: FollowedArtist[];
  hookTaste?: HookTaste;
  presence?: Presence[];
  me?: { user: Person & { bio: string; joinedAt: number }; privacy: Privacy };
}

export async function bootstrapIfNeeded(): Promise<boolean> {
  if (!activeUserId) return false;
  if (state.bootstrapped && state.friends && state.conversations) return true;
  return dedupe(`bootstrap:${activeUserId}`, async () => {
    const env = await get<SyncEnvelope>('/api/profile?bootstrap=1');
    const now = Date.now();
    updateState((cur) => ({
      ...cur,
      bootstrapped: true,
      sync: env.sync,
      badges: env.badges || cur.badges,
      friends: env.friends ?? cur.friends,
      conversations: env.conversations ?? cur.conversations,
      notifications: env.notifications ?? cur.notifications,
      followedArtists: env.followedArtists ?? cur.followedArtists,
      hookTaste: env.hookTaste ?? cur.hookTaste,
      myProfile: env.me ? { ...(cur.myProfile || ({} as Profile)), user: env.me.user, privacy: env.me.privacy } : cur.myProfile,
      friendsAt: env.friends ? now : cur.friendsAt,
      inboxAt: env.conversations ? now : cur.inboxAt,
      noticesAt: env.notifications ? now : cur.noticesAt,
      artistsAt: env.followedArtists ? now : cur.artistsAt,
      hooksTasteAt: env.hookTaste ? now : cur.hooksTasteAt,
    }));
    return true;
  }).catch(() => false);
}

/** Where a notice leads, in the words of App's 'groove:route'. */
export function noticeRoute(n: Pick<Notice, 'type' | 'data' | 'fromUserId'>): string {
  if (n.type === 'steal' && n.data?.publicId) return `public/${n.data.publicId}`;
  if (n.type.startsWith('bounty')) return 'community?tab=bounties';
  if (n.type.startsWith('battle')) return 'community?tab=battles';
  if (n.type === 'blend_group' || n.type === 'blend_joined') return 'blend';
  if ((n.type === 'blend_request' || n.type === 'blend_accepted') && n.fromUserId) return `chat/${n.fromUserId}`;
  if (n.type === 'friend_request') return 'friends?tab=requests';
  return n.fromUserId ? `profile/${n.fromUserId}` : 'friends';
}

/** Something that just came in: a message, a request. The screens show it where you are (see NewsBanner). */
export interface News {
  id: string;
  name: string;
  argb?: number;
  title: string;
  text: string;
  route: string;
  at: number;
}
/** The chat you're looking at: its messages are no news. */
let openChat = '';
if (typeof window !== 'undefined') addEventListener('groove:chat', (e) => (openChat = (e as CustomEvent<string>).detail || ''));
const phone = typeof window !== 'undefined' && 'GrooveNative' in window;

function announce(before: CachedState, after: CachedState) {
  const news: News[] = [];
  // Nothing is news the first time Groove looks.
  if (before.conversations)
    for (const c of after.conversations || []) {
      const old = before.conversations.find((x) => x.convId === c.convId);
      if (c.muted || !c.last || c.last.from === activeUserId || c.with.id === openChat || c.unread <= (old?.unread || 0) || c.lastAt <= (old?.lastAt || 0)) continue;
      const more = c.unread - (old?.unread || 0);
      news.push({ id: `${c.convId}${c.lastAt}`, name: c.with.username, argb: c.with.avatarColorArgb, title: c.with.username, text: c.request === 'incoming' ? 'wants to send you a message' : more > 1 ? `${more} new messages. ${c.last.preview}` : lastLine(c, activeUserId || ''), route: `chat/${c.with.id}`, at: c.lastAt });
    }
  if (before.notifications)
    for (const n of after.notifications || [])
      if (!n.readAt && !before.notifications.some((x) => x.id === n.id)) news.push({ id: n.id, name: n.fromName || 'Groove', title: n.title, text: n.body, route: noticeRoute(n), at: n.createdAt });
  if (!news.length) return;
  news.sort((a, b) => a.at - b.at);
  if (phone || document.hasFocus()) return void dispatchEvent(new CustomEvent('groove:news', { detail: news }));
  if (!('Notification' in window) || Notification.permission === 'denied') return;
  for (const n of news.slice(-3)) {
    const note = new Notification(n.title, { body: n.text, tag: n.route });
    note.onclick = () => {
      (bridge().window as { show?: () => void }).show?.();
      dispatchEvent(new CustomEvent('groove:route', { detail: n.route }));
    };
  }
}

export async function syncNow(includePresence = true): Promise<Badges | null> {
  if (!activeUserId) return null;
  void flushOutbox();
  if (!state.bootstrapped) {
    if (await bootstrapIfNeeded()) return state.badges;
  }
  return dedupe(`sync:${activeUserId}`, async () => {
    const prev = state;
    const s = state.sync;
    const q = new URLSearchParams({
      sync: '1',
      friendsSince: String(s.friends || 0),
      artistsSince: String(s.artists || 0),
      inboxSince: String(s.inbox || 0),
      noticesSince: String(s.notices || 0),
      hooksSince: String(s.hooks || 0),
      ...(includePresence ? { includePresence: '1' } : {}),
    });
    const env = await get<SyncEnvelope>(`/api/profile?${q.toString()}`);
    const now = Date.now();
    const nextBadges = env.badges || state.badges;
    updateState((cur) => ({
      ...cur,
      bootstrapped: true,
      sync: {
        friends: Math.max(cur.sync.friends, env.sync?.friends || 0),
        artists: Math.max(cur.sync.artists, env.sync?.artists || 0),
        inbox: Math.max(cur.sync.inbox, env.sync?.inbox || 0),
        notices: Math.max(cur.sync.notices, env.sync?.notices || 0),
        hooks: Math.max(cur.sync.hooks, env.sync?.hooks || 0),
      },
      badges: nextBadges,
      friends: env.friends ?? cur.friends,
      conversations: env.conversations ?? cur.conversations,
      notifications: env.notifications ?? cur.notifications,
      followedArtists: env.followedArtists ?? cur.followedArtists,
      hookTaste: env.hookTaste ?? cur.hookTaste,
      friendsAt: env.friends ? now : cur.friendsAt,
      inboxAt: env.conversations ? now : cur.inboxAt,
      noticesAt: env.notifications ? now : cur.noticesAt,
      artistsAt: env.followedArtists ? now : cur.artistsAt,
      hooksTasteAt: env.hookTaste ? now : cur.hooksTasteAt,
    }));
    if (env.presence) applyPresence(env.presence);
    announce(prev, state);
    return nextBadges;
  }).catch(() => null);
}

export const asTrack = (t: ChatTrack): Track => chatTrack(t);
export const asChatTrack = (t: Track): ChatTrack => toChatTrack(t);

export const cachedProfile = (userId: string): Profile | null => profileMem.get(userId)?.data || nearest<Profile>(`me:profile:${userId}`);
/** The profile as it was last seen on this device, also from days ago. */
export const keptProfile = (userId: string) => read<Profile>(`me:profile:${userId}`).then((k) => k?.v || null);
export const getHookTasteCached = (): HookTaste | null => state.hookTaste;
export const getFollowedArtistsCached = (): FollowedArtist[] | null => state.followedArtists;

async function sendWithOutbox(to: string, body: Record<string, unknown>, clientId?: string): Promise<Message> {
  const payload = { action: 'send', to, ...body, ...(clientId ? { clientId } : {}) };
  try {
    const r = await post<{ message: Message }>('/api/messages', payload);
    if (r.message) mergeConfirmedMessage(to, r.message);
    if (clientId) removeOutbox(clientId);
    return r.message;
  } catch (err) {
    if (clientId && isNetworkErr(err)) enqueueOutbox({ id: clientId, kind: 'msg_send', targetId: to, body: payload, createdAt: Date.now() });
    throw err;
  }
}

/** The newest message of a chat the list was already refreshed for. */
const listedFor = new Map<string, string>();

export const social = {
  friends: (force = false) => {
    const cached = state.friends;
    if (!force && cached && Date.now() - state.friendsAt < 25_000) return Promise.resolve(cached);
    return dedupe('friends', async () => {
      const qs = !force && state.sync.friends > 0 ? `?since=${state.sync.friends}` : '';
      const r = await get<FriendsOverview & { unchanged?: boolean; syncTime?: number; presence?: Presence[] }>(`/api/friends${qs}`);
      if (r.unchanged && cached) {
        if (r.presence) applyPresence(r.presence);
        updateState((cur) => ({ ...cur, friendsAt: Date.now() }));
        return state.friends || cached;
      }
      const ov: FriendsOverview = { friends: r.friends, incoming: r.incoming, outgoing: r.outgoing, blocked: r.blocked };
      updateState((cur) => ({
        ...cur,
        friends: ov,
        sync: { ...cur.sync, friends: Math.max(cur.sync.friends, r.syncTime || 0) },
        friendsAt: Date.now(),
      }));
      return ov;
    });
  },
  search: (q: string) => get<{ people: (Person & { relation: Relation; mutualFriends: number })[] }>(`/api/friends?q=${encodeURIComponent(q)}`).then((r) => r.people),
  feed: (force = false) => {
    const cached = state.feed;
    if (!force && cached && Date.now() - state.feedAt < 25_000) return Promise.resolve(cached);
    return dedupe('feed', async () => {
      const r = await get<{ items: FeedItem[] }>('/api/friends?feed=1');
      updateState((cur) => ({ ...cur, feed: r.items, feedAt: Date.now() }));
      return r.items;
    });
  },
  suggestions: (force = false) => {
    const cached = state.suggestions;
    if (!force && cached && Date.now() - state.suggestionsAt < 5 * 60_000) return Promise.resolve(cached);
    return dedupe('suggestions', async () => {
      const r = await get<{ people: Suggestion[] }>('/api/friends?suggest=1');
      updateState((cur) => ({ ...cur, suggestions: r.people, suggestionsAt: Date.now() }));
      return r.people;
    });
  },
  friendAction: async (action: string, userId: string, extra: Record<string, unknown> = {}) => {
    const r = await post<{ ok: boolean; relation: Relation; user?: Person }>('/api/friends', { action, userId, ...extra });
    profileMem.delete(userId);
    updateState((cur) => {
      if (!cur.friends) return cur;
      const f = cur.friends;
      let next = f;
      const who = r.user || f.incoming.find((x) => x.id === userId);
      if (action === 'request' && who) {
        if (r.relation === 'outgoing' && !f.outgoing.some((x) => x.id === userId)) next = { ...f, outgoing: [{ ...who, at: Date.now() }, ...f.outgoing] };
        else if (r.relation === 'friends') next = { ...f, incoming: f.incoming.filter((x) => x.id !== userId), friends: f.friends.some((x) => x.id === userId) ? f.friends : [...f.friends, { ...who, since: Date.now(), online: false, nowPlaying: null }] };
      } else if (action === 'accept') {
        const inc = f.incoming.find((x) => x.id === userId);
        next = {
          ...f,
          incoming: f.incoming.filter((x) => x.id !== userId),
          friends: inc && !f.friends.some((x) => x.id === userId) ? [...f.friends, { ...inc, since: Date.now(), online: false, nowPlaying: null }] : f.friends,
        };
      } else if (action === 'decline') next = { ...f, incoming: f.incoming.filter((x) => x.id !== userId) };
      else if (action === 'cancel') next = { ...f, outgoing: f.outgoing.filter((x) => x.id !== userId) };
      else if (action === 'remove') next = { ...f, friends: f.friends.filter((x) => x.id !== userId) };
      else if (action === 'unblock') next = { ...f, blocked: f.blocked.filter((x) => x.id !== userId) };
      else if (action === 'block') {
        next = {
          ...f,
          friends: f.friends.filter((x) => x.id !== userId),
          incoming: f.incoming.filter((x) => x.id !== userId),
          outgoing: f.outgoing.filter((x) => x.id !== userId),
        };
      }
      return { ...cur, friends: next, suggestions: cur.suggestions?.filter((x) => x.id !== userId || action === 'snatch') || null };
    });
    return r;
  },
  profile: (userId: string, force = false) => {
    const hit = profileMem.get(userId);
    if (!force && hit && Date.now() - hit.at < 60_000) return Promise.resolve(hit.data);
    return dedupe(`profile:${userId}`, async () => {
      const r = await get<Profile>(`/api/profile?userId=${encodeURIComponent(userId)}`);
      profileMem.set(userId, { data: r, at: Date.now() });
      write(`me:profile:${userId}`, r);
      if (r.relation === 'self') updateState((cur) => ({ ...cur, myProfile: r, myProfileAt: Date.now() }));
      return r;
    });
  },
  myProfile: (force = false) => {
    const cached = state.myProfile;
    if (!force && cached?.privacy && Date.now() - state.myProfileAt < 2 * 60_000) return Promise.resolve(cached);
    return dedupe('profile:me', async () => {
      const r = await get<Profile>('/api/profile?me=1');
      updateState((cur) => ({ ...cur, myProfile: r, myProfileAt: Date.now() }));
      return r;
    });
  },
  saveProfile: async (patch: { bio?: string; privacy?: Partial<Privacy>; anthem?: Anthem | null }) => {
    const r = await post<{ ok: boolean; bio: string; privacy: Privacy; anthem?: Anthem | null }>('/api/profile', patch);
    updateState((cur) => ({
      ...cur,
      myProfile: cur.myProfile ? { ...cur.myProfile, user: { ...cur.myProfile.user, bio: r.bio }, privacy: r.privacy, anthem: r.anthem } : cur.myProfile,
    }));
    return r;
  },
  conversations: (force = false) => {
    const cached = state.conversations;
    if (!force && cached && Date.now() - state.inboxAt < 12_000) return Promise.resolve(cached);
    return dedupe('conversations', async () => {
      const qs = !force && state.sync.inbox > 0 ? `?since=${state.sync.inbox}` : '';
      const r = await get<{ conversations: Conversation[]; unchanged?: boolean; syncTime?: number }>(`/api/messages${qs}`);
      if (r.unchanged && cached) {
        updateState((cur) => ({ ...cur, inboxAt: Date.now() }));
        return cached;
      }
      updateState((cur) => ({
        ...cur,
        conversations: r.conversations,
        sync: { ...cur.sync, inbox: Math.max(cur.sync.inbox, r.syncTime || 0) },
        inboxAt: Date.now(),
      }));
      return r.conversations;
    });
  },
  thread: async (withId: string, before?: number): Promise<Thread> => {
    const cached = getCachedThread(withId);
    const useDelta = !before && !!cached && (cached.lastCreatedAt > 0 || cached.lastUpdatedAt > 0);
    const url = before
      ? `/api/messages?with=${encodeURIComponent(withId)}&before=${before}`
      : useDelta
        ? `/api/messages?with=${encodeURIComponent(withId)}&after=${cached!.lastCreatedAt}&updatedAfter=${cached!.lastUpdatedAt}`
        : `/api/messages?with=${encodeURIComponent(withId)}`;
    const r = await get<Thread>(url);
    if (before) return r;
    let merged: Thread;
    if (r.delta && cached) {
      const map = new Map<string, Message>();
      for (const m of cached.thread.messages) map.set(m.id, m);
      for (const m of r.messages) map.set(m.id, m);
      const msgs = [...map.values()].sort((a, b) => a.createdAt - b.createdAt);
      const newBox = r.messages.filter((m) => SONGBOX_KINDS.has(m.kind));
      let box = cached.thread.songBox;
      if (box && newBox.length) {
        const bm = new Map<string, Message>();
        for (const m of newBox) bm.set(m.id, m);
        for (const m of box) if (!bm.has(m.id)) bm.set(m.id, m);
        box = [...bm.values()].sort((a, b) => b.createdAt - a.createdAt).slice(0, MAX_SONGBOX_ITEMS);
      }
      merged = { ...r, messages: msgs, songBox: box, hasMore: cached.thread.hasMore };
    } else {
      merged = { ...r, songBox: r.songBox || cached?.thread.songBox };
    }
    persistThread(withId, merged);
    // The list beside the chat shows the newest message too, not the one from its last look.
    const newest = merged.messages[merged.messages.length - 1];
    const listed = state.conversations?.find((c) => c.with.id === withId);
    if (newest && state.conversations && listedFor.get(withId) !== newest.id && (!listed || listed.lastAt < newest.createdAt)) {
      listedFor.set(withId, newest.id);
      void social.conversations(true).catch(() => {});
    }
    // Immediately clear local unread for this thread.
    updateState((cur) => {
      const oldUnread = cur.conversations?.find((c) => c.with.id === withId)?.unread || 0;
      if (!oldUnread) return cur;
      return {
        ...cur,
        conversations: cur.conversations?.map((c) => (c.with.id === withId ? { ...c, unread: 0 } : c)) || null,
        badges: { ...cur.badges, messages: Math.max(0, cur.badges.messages - oldUnread) },
      };
    });
    return merged;
  },
  send: (
    to: string,
    content: { kind: Message['kind']; text?: string; note?: string; replyTo?: string; track?: ChatTrack; playlist?: { name: string; description?: string | null; artworkUrl?: string | null; tracks: ChatTrack[] } },
    clientId?: string
  ) => sendWithOutbox(to, content, clientId),
  sendClip: (to: string, t: Track, clip: Clip, note = '', clientId?: string) => sendWithOutbox(to, { kind: 'clip', track: asChatTrack(t), clip, note }, clientId),
  sendJamInvite: (to: string, roomCode: string, title = '', clientId?: string) => sendWithOutbox(to, { kind: 'jam_invite', jam: { roomCode, title } }, clientId),
  sendGroovePick: (to: string, text: string, tracks: ChatTrack[], clientId?: string) => sendWithOutbox(to, { kind: 'groove_pick', text, tracks }, clientId),
  sendSong: (to: string, t: Track, note = '', clientId?: string, replyTo?: string) => social.send(to, { kind: 'song', track: asChatTrack(t), note, ...(replyTo ? { replyTo } : {}) }, clientId),
  sendPlaylist: (to: string, p: Playlist, note = '', clientId?: string) =>
    social.send(to, { kind: 'playlist', note, playlist: { name: p.name, description: p.description, artworkUrl: p.artworkUrl, tracks: p.tracks.filter((t) => t.sourceType === 'STREAM').map(asChatTrack) } }, clientId),
  blendAnswer: (messageId: string, accept: boolean) => post<{ message?: Message }>('/api/messages', { action: accept ? 'blend_accept' : 'blend_decline', messageId }),
  markRead: (withId: string) => post('/api/messages', { action: 'read', with: withId }),
  react: (messageId: string, emoji: string) => post('/api/messages', { action: 'react', messageId, emoji }),
  /** Takes back one of your own, for both of you. */
  unsend: async (withId: string, messageId: string) => {
    const r = await post<{ message: Message }>('/api/messages', { action: 'delete', messageId });
    if (r.message) mergeConfirmedMessage(withId, r.message);
    return r.message;
  },
  mute: async (withId: string, muted: boolean) => {
    const r = await post('/api/messages', { action: 'mute', with: withId, muted });
    updateState((cur) => ({ ...cur, conversations: cur.conversations?.map((c) => (c.with.id === withId ? { ...c, muted } : c)) || null }));
    return r;
  },
  answerRequest: async (withId: string, accept: boolean) => {
    const r = await post('/api/messages', { action: accept ? 'request_accept' : 'request_decline', with: withId });
    updateState((cur) => ({ ...cur, conversations: (accept ? cur.conversations?.map((c) => (c.with.id === withId ? { ...c, request: null } : c)) : cur.conversations?.filter((c) => c.with.id !== withId)) || null }));
    return r;
  },
  report: (userId: string, reason: string, messageId?: string) => post('/api/messages', { action: 'report', userId, reason, messageId }),
  followedArtists: (force = false) => {
    const cached = state.followedArtists;
    if (!force && cached && Date.now() - state.artistsAt < 5 * 60_000) return Promise.resolve(cached);
    return dedupe('artists', async () => {
      const qs = !force && state.sync.artists > 0 ? `?since=${state.sync.artists}` : '';
      const r = await get<{ artists: FollowedArtist[]; unchanged?: boolean; syncTime?: number }>(`/api/artists${qs}`);
      if (r.unchanged && cached) {
        updateState((cur) => ({ ...cur, artistsAt: Date.now() }));
        return cached;
      }
      updateState((cur) => ({
        ...cur,
        followedArtists: r.artists,
        sync: { ...cur.sync, artists: Math.max(cur.sync.artists, r.syncTime || 0) },
        artistsAt: Date.now(),
      }));
      return r.artists;
    });
  },
  artistStatus: (artistId: string, force = false) => {
    const hit = artistStatusMem.get(artistId);
    if (!force && hit && Date.now() - hit.at < 2 * 60_000) return Promise.resolve(hit.data);
    return dedupe(`artistStatus:${artistId}`, async () => {
      const r = await get<{ following: boolean; followers: number }>(`/api/artists?artistId=${encodeURIComponent(artistId)}`);
      artistStatusMem.set(artistId, { data: r, at: Date.now() });
      return r;
    });
  },
  follow: async (artist: FollowedArtist, follow: boolean) => {
    const r = await post<{ following: boolean; followers: number; syncTime?: number }>('/api/artists', { action: follow ? 'follow' : 'unfollow', artist });
    artistStatusMem.set(artist.id, { data: { following: r.following, followers: r.followers }, at: Date.now() });
    updateState((cur) => {
      const old = cur.followedArtists || [];
      const next = r.following ? (old.some((a) => a.id === artist.id) ? old : [{ ...artist, followedAt: Date.now() }, ...old]) : old.filter((a) => a.id !== artist.id);
      return { ...cur, followedArtists: next, sync: { ...cur.sync, artists: Math.max(cur.sync.artists, r.syncTime || 0) }, artistsAt: Date.now() };
    });
    return r;
  },
  notifications: (force = false) => {
    const cached = state.notifications;
    if (!force && cached && Date.now() - state.noticesAt < 20_000) {
      return Promise.resolve({ items: cached, unread: state.badges.notifications, messagesUnread: state.badges.messages });
    }
    return dedupe('notifications', async () => {
      const qs = !force && state.sync.notices > 0 ? `?since=${state.sync.notices}` : '';
      const r = await get<{ items: Notice[]; unread: number; messagesUnread: number; unchanged?: boolean; syncTime?: number }>(`/api/notifications${qs}`);
      if (r.unchanged && cached) {
        updateState((cur) => ({ ...cur, badges: { messages: r.messagesUnread, notifications: r.unread }, noticesAt: Date.now() }));
        return { items: cached, unread: r.unread, messagesUnread: r.messagesUnread };
      }
      updateState((cur) => ({
        ...cur,
        notifications: r.items,
        badges: { messages: r.messagesUnread, notifications: r.unread },
        sync: { ...cur.sync, notices: Math.max(cur.sync.notices, r.syncTime || 0) },
        noticesAt: Date.now(),
      }));
      return r;
    });
  },
  readNotifications: async () => {
    const now = Date.now();
    updateState((cur) => ({
      ...cur,
      notifications: cur.notifications?.map((n) => (n.readAt ? n : { ...n, readAt: now })) || null,
      badges: { ...cur.badges, notifications: 0 },
    }));
    try {
      await post('/api/notifications', { action: 'read' });
    } catch (err) {
      if (isNetworkErr(err)) enqueueOutbox({ id: 'read_notices', kind: 'read_notices', createdAt: now });
    }
  },
};

export const hooksApi = {
  times: (ids: string[]) =>
    ids.length
      ? get<{ hooks: Record<string, HookTime> }>(`/api/hooks?ids=${ids.slice(0, 60).map(encodeURIComponent).join(',')}`).then((r) => r.hooks)
      : Promise.resolve({} as Record<string, HookTime>),
  taste: (force = false) => {
    const cached = state.hookTaste;
    if (!force && cached && Date.now() - state.hooksTasteAt < 5 * 60_000) return Promise.resolve(cached);
    return dedupe('hookTaste', async () => {
      const qs = !force && state.sync.hooks > 0 ? `&since=${state.sync.hooks}` : '';
      const r = await get<HookTaste>(`/api/hooks?taste=1${qs}`);
      if (r.unchanged && cached) {
        updateState((cur) => ({ ...cur, hooksTasteAt: Date.now() }));
        return cached;
      }
      updateState((cur) => ({
        ...cur,
        hookTaste: r,
        sync: { ...cur.sync, hooks: Math.max(cur.sync.hooks, r.syncTime || 0) },
        hooksTasteAt: Date.now(),
      }));
      return r;
    });
  },
  save: (trackId: string, h: HookTime) => post('/api/hooks', { action: 'hook', trackId, ...h }),
  signals: async (items: { trackId: string; artist: string; kind: HookSignal }[]) => {
    if (!items.length) return;
    const body = { action: 'signals', items };
    try {
      await post('/api/hooks', body);
    } catch (err) {
      if (isNetworkErr(err)) enqueueOutbox({ id: `hooks_${Date.now()}`, kind: 'hook_signals', body, createdAt: Date.now() });
    }
  },
};

const cpost = <T,>(body: unknown) => post<T>('/api/community', body);
export const community = {
  charts: (force = false) => {
    const cached = state.charts;
    if (!force && cached && Date.now() - state.communityAt < 90_000) return Promise.resolve(cached);
    return dedupe('charts', async () => {
      const r = await get<ChartsData>('/api/community?charts=1');
      updateState((cur) => ({ ...cur, charts: r, communityAt: Date.now() }));
      return r;
    });
  },
  twins: (force = false) => {
    const cached = state.twins;
    if (!force && cached && Date.now() - state.communityAt < 5 * 60_000) return Promise.resolve(cached);
    return dedupe('twins', async () => {
      const r = await get<TwinsData>('/api/community?twins=1');
      updateState((cur) => ({ ...cur, twins: r }));
      return r;
    });
  },
  battles: (force = false) => {
    const cached = state.battles;
    if (!force && cached && Date.now() - state.communityAt < 45_000) return Promise.resolve(cached);
    return dedupe('battles', async () => {
      const r = await get<BattlesData>('/api/community?battles=1');
      updateState((cur) => ({ ...cur, battles: r }));
      return r;
    });
  },
  battle: (id: string) => get<Battle>(`/api/community?battle=${encodeURIComponent(id)}`),
  startBattle: (a: string, b: string, theme: string) => cpost<Battle>({ action: 'battle_start', a, b, theme }),
  vote: (battleId: string, side: 'a' | 'b') => cpost<Battle>({ action: 'battle_vote', battleId, side }),
  bounties: (force = false) => {
    const cached = state.bounties;
    if (!force && cached && Date.now() - state.communityAt < 60_000) return Promise.resolve(cached);
    return dedupe('bounties', async () => {
      const r = await get<BountiesData>('/api/community?bounties=1');
      updateState((cur) => ({ ...cur, bounties: r }));
      return r;
    });
  },
  bounty: (id: string) => get<{ bounty: Bounty; answers: BountyAnswer[]; isMine: boolean }>(`/api/community?bounty=${encodeURIComponent(id)}`),
  postBounty: (text: string) => cpost<{ bounty: Bounty }>({ action: 'bounty_post', text }),
  answerBounty: (bountyId: string, t: Track, note = '') => cpost<{ answer: BountyAnswer }>({ action: 'bounty_answer', bountyId, track: asChatTrack(t), note }),
  pickAnswer: (answerId: string) => cpost({ action: 'bounty_pick', answerId }),
  /** Reports a post, an answer or a public playlist. */
  report: (kind: 'bounty' | 'answer' | 'playlist', id: string, reason: string) => cpost({ action: 'report', kind, id, reason }),
  closeBounty: (bountyId: string) => cpost({ action: 'bounty_close', bountyId }),
};

// ------------------------------------------------------------------ reactive cache hooks
export const useBadges = (): Badges => useSyncExternalStore(subscribe, () => state.badges);
export const useFriendsCache = (): FriendsOverview | null => useSyncExternalStore(subscribe, () => state.friends);
export const useConversationsCache = (): Conversation[] | null => useSyncExternalStore(subscribe, () => state.conversations);
export const useNotificationsCache = (): Notice[] | null => useSyncExternalStore(subscribe, () => state.notifications);
export const useFollowedArtistsCache = (): FollowedArtist[] | null => useSyncExternalStore(subscribe, () => state.followedArtists);
export const useFeedCache = (): FeedItem[] | null => useSyncExternalStore(subscribe, () => state.feed);
export const useMyProfileCache = (): Profile | null => useSyncExternalStore(subscribe, () => state.myProfile);
export const useChartsCache = (): ChartsData | null => useSyncExternalStore(subscribe, () => state.charts);
export const useBattlesCache = (): BattlesData | null => useSyncExternalStore(subscribe, () => state.battles);
export const useBountiesCache = (): BountiesData | null => useSyncExternalStore(subscribe, () => state.bounties);
export const useTwinsCache = (): TwinsData | null => useSyncExternalStore(subscribe, () => state.twins);
export const useThreadCache = (withId: string): Thread | null =>
  useSyncExternalStore(
    (l) => subscribeThread(withId, l),
    () => getCachedThread(withId)?.thread || null
  );

/** What someone is called, if this device has talked to them. */
export const nameOf = (id?: string): string => (id && (state.conversations?.find((c) => c.with.id === id)?.with.username || state.friends?.friends.find((f) => f.id === id)?.username)) || '';

export async function refreshBadges() {
  const b = await syncNow(true);
  if (b) return;
  try {
    const r = await get<{ messages: number; notifications: number }>('/api/messages?unread=1');
    const next = { messages: r.messages || 0, notifications: r.notifications || 0 };
    updateState((cur) => ({ ...cur, badges: next }));
  } catch {
    /* offline */
  }
}

/** Keeps the entire social cache & badges fresh via one consolidated foreground delta sync. */
export function useBadgePolling(signedIn: boolean, userId?: string | null) {
  useEffect(() => {
    keepFor(signedIn && userId ? userId : null);
    if (!signedIn || !userId) {
      clearActiveSocialUser();
      return;
    }
    activateSocialUser(userId);
    let stopped = false;
    let timer: number | undefined;
    const schedule = () => {
      if (stopped) return;
      // The phone gets a push for anything that matters, and an open chat looks more often by itself.
      const ms = document.hidden ? 180_000 : document.hasFocus() ? 40_000 : 90_000;
      timer = window.setTimeout(async () => {
        await syncNow(document.hasFocus());
        schedule();
      }, ms);
    };
    void (async () => {
      await bootstrapIfNeeded();
      await syncNow(true);
      schedule();
    })();
    const onFocus = () => {
      window.clearTimeout(timer);
      void syncNow(true).finally(schedule);
    };
    window.addEventListener('focus', onFocus);
    return () => {
      stopped = true;
      window.clearTimeout(timer);
      window.removeEventListener('focus', onFocus);
    };
  }, [signedIn, userId]);
}

export const ago = (ts: number) => {
  const s = Math.max(1, Math.round((Date.now() - ts) / 1000));
  if (s < 60) return 'now';
  if (s < 3600) return `${Math.round(s / 60)}m`;
  if (s < 86_400) return `${Math.round(s / 3600)}h`;
  return `${Math.round(s / 86_400)}d`;
};
/** "3m ago", or just "now". */
export const agoText = (ts: number) => (ago(ts) === 'now' ? 'now' : `${ago(ts)} ago`);
/** Whether trying the same thing again could work: no internet or a server having a bad minute, not a "no". */
export const couldRetry = (err: unknown) => isNetworkErr(err) || /unavailable right now|request failed \(5|too many/i.test(String((err as Error)?.message || err || ''));
/** One line about a chat's last message, from this person's side. */
export function lastLine(c: Conversation, me: string): string {
  if (!c.last) return 'Say hello';
  if (c.last.from !== me) return c.last.kind === 'blend_request' ? 'Wants to blend with you' : c.last.preview;
  if (c.last.kind === 'blend_request') return 'You asked to blend';
  if (c.last.kind === 'blend_ready') return c.last.preview;
  if (c.last.kind === 'jam_invite') return 'You: Join my Jam';
  return `You: ${c.last.preview}`;
}
export const hoursText = (ms: number) => {
  const h = ms / 3_600_000;
  return h >= 10 ? `${Math.round(h)} h` : h >= 1 ? `${h.toFixed(1).replace(/\.0$/, '')} h` : `${Math.round(ms / 60_000)} min`;
};
