// COPIED from backend/lib/social.js by backend/scripts/sync-services.mjs. Edit the original.
/*
 * Groove's social layer: friendships, blocks, privacy and the small helpers every social endpoint
 * shares. Lives in the main API's lib and is copied into the social service when it deploys.
 */
import crypto from 'node:crypto';
import { isTokenVersionValid, renewIfOld, verifyAuthToken } from './auth.js';

export const ONLINE_WINDOW_MS = 3 * 60 * 1000;

/** Both orders of a pair map to one key: "a|b" with ids sorted. */
export const pairKey = (a, b) => [String(a), String(b)].sort().join('|');

export const newId = (bytes = 8) => crypto.randomBytes(bytes).toString('hex');

export const DEFAULT_PRIVACY = { discoverable: 'everyone', showNowPlaying: true, showListening: true, messageRequests: true };
const DISCOVERABLE = new Set(['everyone', 'friends_of_friends', 'nobody']);

export function privacyOf(user) {
  return { ...DEFAULT_PRIVACY, ...(user?.privacy && typeof user.privacy === 'object' ? user.privacy : {}) };
}

/** Only known settings, with the right types. */
export function cleanPrivacy(raw, current = DEFAULT_PRIVACY) {
  const out = { ...DEFAULT_PRIVACY, ...current };
  if (raw && typeof raw === 'object') {
    if (DISCOVERABLE.has(raw.discoverable)) out.discoverable = raw.discoverable;
    if (typeof raw.showNowPlaying === 'boolean') out.showNowPlaying = raw.showNowPlaying;
    if (typeof raw.showListening === 'boolean') out.showListening = raw.showListening;
    if (typeof raw.messageRequests === 'boolean') out.messageRequests = raw.messageRequests;
  }
  return out;
}

/** What anyone may see about a person: name and avatar, nothing else. */
export function publicUser(u) {
  return {
    id: u?.id || '',
    username: u?.username || 'Groove listener',
    avatarIndex: u?.avatarIndex ?? 0,
    avatarColorArgb: u?.avatarColorArgb ?? 0xff10b981,
  };
}

export function liveNowPlaying(u, now = Date.now()) {
  const np = u?.nowPlaying;
  if (!np || !np.title || now - Number(np.updatedAt || 0) > ONLINE_WINDOW_MS) return null;
  return { trackId: np.trackId || null, title: np.title, artist: np.artist, artworkUrl: np.artworkUrl || null, durationMs: np.durationMs || 0, isPlaying: np.isPlaying !== false, updatedAt: np.updatedAt };
}

export const isOnline = (u, now = Date.now()) => now - Number(u?.lastSeenAt || 0) <= ONLINE_WINDOW_MS;

/** The signed-in user's record, or null after answering 401. */
// ---------------------------------------------------------------- who is signed in
/*
 * The main API (groove-v3-api) signs every sign-in. A service that has the same JWT_SECRET checks
 * it itself; one without it (the social service: Vercel won't reveal a Secret-type variable to copy)
 * asks the main API who the token belongs to, and remembers the answer for a minute.
 */
const AUTH_URL = process.env.GROOVE_AUTH_URL || 'https://groove-core-api.vercel.app/api/auth/me';
const remembered = new Map(); // sha256(token) -> { claims, until }

async function claimsFromMainApi(req, token) {
  const key = crypto.createHash('sha256').update(token).digest('base64url');
  const hit = remembered.get(key);
  if (hit && hit.until > Date.now()) return hit.claims;
  const pass = (h) => (req.headers?.[h] ? { [h]: String(req.headers[h]) } : {});
  const r = await fetch(AUTH_URL, {
    headers: { authorization: `Bearer ${token}`, ...pass('x-groove-version-code'), ...pass('x-groove-version-name'), ...pass('x-groove-platform'), ...pass('x-groove-device-id') },
  });
  if (!r.ok) return null;
  const id = (await r.json().catch(() => null))?.user?.id;
  if (!id) return null;
  const claims = { sub: String(id) }; // the main API already checked expiry and sign-out
  if (remembered.size > 1000) remembered.clear();
  remembered.set(key, { claims, until: Date.now() + 60 * 1000 });
  return claims;
}

export async function authUser(db, req, res) {
  const header = String(req.headers?.authorization || '');
  const token = header.startsWith('Bearer ') ? header.slice(7).trim() : '';
  let claims = token ? verifyAuthToken(token) : null;
  if (!claims?.sub && token) claims = await claimsFromMainApi(req, token).catch(() => null);
  if (!claims?.sub) {
    res.status(401).json({ error: 'Please sign in again.', reason: token ? 'invalid' : 'missing' });
    return null;
  }
  const me = await db.collection('users').findOne({ id: claims.sub }, { projection: { _id: 0, passwordHash: 0 } });
  if (!me || !isTokenVersionValid(me, claims)) {
    res.status(401).json({ error: 'Your sign-in has ended. Please sign in again.', reason: 'ended' });
    return null;
  }
  if (me.banned) {
    res.status(403).json({ error: 'This account has been suspended.', reason: 'banned' });
    return null;
  }
  renewIfOld(res, me, claims);
  return me;
}

export async function blockedEither(db, a, b) {
  return !!(await db.collection('blocks').findOne({ $or: [{ blocker: a, blocked: b }, { blocker: b, blocked: a }] }, { projection: { _id: 1 } }));
}

/** self | friends | outgoing | incoming | blocked (you blocked them) | blocked_by | none */
export async function relation(db, me, other) {
  if (me === other) return 'self';
  const blocks = await db.collection('blocks').find({ $or: [{ blocker: me, blocked: other }, { blocker: other, blocked: me }] }).toArray();
  if (blocks.some((b) => b.blocker === me)) return 'blocked';
  if (blocks.length) return 'blocked_by';
  const f = await db.collection('friendships').findOne({ pair: pairKey(me, other) });
  if (!f) return 'none';
  if (f.status === 'accepted') return 'friends';
  return f.requester === me ? 'outgoing' : 'incoming';
}

export async function friendIds(db, userId) {
  const docs = await db
    .collection('friendships')
    .find({ status: 'accepted', $or: [{ a: userId }, { b: userId }] }, { projection: { _id: 0, a: 1, b: 1 } })
    .toArray();
  return docs.map((d) => (d.a === userId ? d.b : d.a));
}

/** May `viewer` find `target` in search? */
export function discoverable(target, viewerHasMutual) {
  const p = privacyOf(target);
  if (p.discoverable === 'everyone') return true;
  if (p.discoverable === 'friends_of_friends') return viewerHasMutual;
  return false;
}

/** What one message looks like in a conversation list or a notification. */
export function previewOf(m) {
  switch (m.kind) {
    case 'song':
      return `🎵 ${m.track?.title || 'A song'} — ${m.track?.artist || ''}`.trim();
    case 'playlist':
      return `💿 ${m.playlist?.name || 'A playlist'}`;
    case 'blend_request':
      return 'wants to Blend with you';
    case 'blend_ready':
      return 'Your Blend is ready';
    case 'clip':
      return `🎤 ${m.clip?.lines?.[0] ? `“${m.clip.lines[0]}”` : `A part of ${m.track?.title || 'a song'}`}`;
    case 'jam_invite':
      return '🎧 Join my Jam';
    case 'groove_pick':
      return `✨ Groove AI picked ${m.groove?.tracks?.length || 0} songs for you both`;
    default:
      return String(m.text || '').slice(0, 140);
  }
}

export async function bumpSync(db, userIds, field, now = Date.now()) {
  try {
    const ids = Array.from(new Set((Array.isArray(userIds) ? userIds : [userIds]).filter(Boolean).map(String)));
    if (!ids.length || !field) return now;
    const users = db.collection('users');
    if (typeof users.updateMany === 'function') {
      await users.updateMany({ id: { $in: ids } }, { $max: { [`sync.${field}`]: now } });
    }
  } catch {
    /* non-fatal: watermark bump fallback */
  }
  return now;
}

export async function usersById(db, ids) {
  const unique = Array.from(new Set((ids || []).filter(Boolean).map(String)));
  if (!unique.length) return new Map();
  const docs = await db.collection('users').find({ id: { $in: unique } }, { projection: { _id: 0, passwordHash: 0 } }).toArray();
  return new Map(docs.map((u) => [u.id, u]));
}

export async function loadFriendsOverview(db, me) {
  const docs = await db.collection('friendships').find({ $or: [{ a: me.id }, { b: me.id }] }).toArray();
  const other = (d) => (d.a === me.id ? d.b : d.a);
  const blocks = await db.collection('blocks').find({ blocker: me.id }).toArray();
  const users = await usersById(db, [...docs.map(other), ...blocks.map((b) => b.blocked)]);
  const now = Date.now();
  const card = (id, extra = {}) => {
    const u = users.get(id);
    return u ? { ...publicUser(u), ...extra } : null;
  };
  const friends = docs
    .filter((d) => d.status === 'accepted')
    .map((d) => {
      const u = users.get(other(d));
      if (!u) return null;
      const p = privacyOf(u);
      return { ...publicUser(u), since: d.acceptedAt || d.createdAt, online: p.showNowPlaying && isOnline(u, now), nowPlaying: p.showNowPlaying ? liveNowPlaying(u, now) : null };
    })
    .filter(Boolean)
    .sort((a, b) => Number(!!b.nowPlaying) - Number(!!a.nowPlaying) || Number(b.online) - Number(a.online) || a.username.localeCompare(b.username));
  return {
    friends,
    incoming: docs.filter((d) => d.status === 'pending' && d.requester !== me.id).map((d) => card(other(d), { at: d.createdAt })).filter(Boolean),
    outgoing: docs.filter((d) => d.status === 'pending' && d.requester === me.id).map((d) => card(other(d), { at: d.createdAt })).filter(Boolean),
    blocked: blocks.map((b) => card(b.blocked, { at: b.at })).filter(Boolean),
  };
}

export async function loadFriendsPresence(db, me) {
  const ids = await friendIds(db, me.id);
  if (!ids.length) return [];
  const docs = await db
    .collection('users')
    .find({ id: { $in: ids } }, { projection: { _id: 0, id: 1, lastSeenAt: 1, nowPlaying: 1, privacy: 1 } })
    .toArray();
  const now = Date.now();
  return docs.map((u) => {
    const p = privacyOf(u);
    return {
      id: u.id,
      online: p.showNowPlaying && isOnline(u, now),
      nowPlaying: p.showNowPlaying ? liveNowPlaying(u, now) : null,
    };
  });
}

/** A message from someone who isn't a friend yet: 'incoming' until answered, 'outgoing' for whoever wrote. */
export function requestState(conv, meId) {
  if (conv?.request?.status !== 'pending') return null;
  return conv.request.from === meId ? 'outgoing' : 'incoming';
}

export async function loadConversations(db, me) {
  const list = await db.collection('conversations').find({ users: me.id }, { projection: { _id: 0 } }).sort({ lastAt: -1 }).limit(60).toArray();
  const otherIds = list.map((c) => c.users.find((u) => u !== me.id)).filter(Boolean);
  const byId = await usersById(db, otherIds);
  const friends = new Set(await friendIds(db, me.id));
  const now = Date.now();
  return list
    .map((c) => {
      const u = byId.get(c.users.find((x) => x !== me.id));
      if (!u) return null;
      return {
        convId: c.convId,
        with: { ...publicUser(u), online: friends.has(u.id) && privacyOf(u).showNowPlaying && isOnline(u, now), relation: friends.has(u.id) ? 'friends' : 'none' },
        request: requestState(c, me.id),
        last: c.last || null,
        lastAt: c.lastAt,
        unread: Number(c.unread?.[me.id] || 0),
        muted: !!c.mutedBy?.includes(me.id),
      };
    })
    .filter(Boolean);
}

export async function loadBadges(db, userId) {
  const [list, notifications] = await Promise.all([
    db.collection('conversations').find({ users: userId }, { projection: { _id: 0, [`unread.${userId}`]: 1 } }).toArray(),
    db.collection('notifications').countDocuments({ userId, readAt: null }),
  ]);
  return { messages: list.reduce((s, c) => s + Number(c.unread?.[userId] || 0), 0), notifications };
}

let socialIndexes = null;
/** Indexes for the social collections; once per cold start, never throws. */
export function ensureSocialIndexes(db) {
  if (!socialIndexes) {
    socialIndexes = Promise.all([
      db.collection('friendships').createIndex({ pair: 1 }, { unique: true }),
      db.collection('friendships').createIndex({ a: 1, status: 1 }),
      db.collection('friendships').createIndex({ b: 1, status: 1 }),
      db.collection('blocks').createIndex({ blocker: 1, blocked: 1 }, { unique: true }),
      db.collection('blocks').createIndex({ blocked: 1 }),
      db.collection('messages').createIndex({ id: 1 }, { unique: true }),
      db.collection('messages').createIndex({ convId: 1, createdAt: -1 }),
      db.collection('messages').createIndex({ convId: 1, updatedAt: -1 }),
      db.collection('messages').createIndex({ convId: 1, from: 1, clientId: 1 }, { unique: true, partialFilterExpression: { clientId: { $type: 'string' } } }),
      db.collection('messages').createIndex({ from: 1, createdAt: -1 }),
      db.collection('messages').createIndex({ to: 1, createdAt: -1 }),
      db.collection('conversations').createIndex({ convId: 1 }, { unique: true }),
      db.collection('conversations').createIndex({ users: 1, lastAt: -1 }),
      db.collection('notifications').createIndex({ userId: 1, createdAt: -1 }),
      db.collection('notifications').createIndex({ id: 1 }, { unique: true }),
      db.collection('push_tokens').createIndex({ token: 1 }, { unique: true }),
      db.collection('push_tokens').createIndex({ userId: 1 }),
      db.collection('reports').createIndex({ createdAt: -1 }),
      db.collection('reports').createIndex({ targetUserId: 1, createdAt: -1 }),
      db.collection('snatches').createIndex({ fromUserId: 1, at: -1 }),
      db.collection('blends').createIndex({ id: 1 }, { unique: true }),
      db.collection('blends').createIndex({ pair: 1, createdAt: -1 }),
    ]).catch(() => {});
  }
  return socialIndexes;
}
