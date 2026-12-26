import { getDb } from '../lib/db.js';
import { BadRequestError, enforceMinClientVersion, expiresIn, handleCorsAndMethod, readJsonBody } from '../lib/http.js';
import { checkRateLimit } from '../lib/rateLimit.js';
import { escapeRegex } from '../lib/publicPlaylists.js';
import { notify } from '../lib/notify.js';
import { suggestionReason, suggestionScore, tasteMatch } from '../lib/community.js';
import {
  authUser,
  blockedEither,
  bumpSync,
  discoverable,
  ensureSocialIndexes,
  friendIds,
  isOnline,
  liveNowPlaying,
  loadFriendsOverview,
  loadFriendsPresence,
  pairKey,
  privacyOf,
  publicUser,
  relation,
  usersById,
} from '../lib/social.js';

/*
 * Friends.
 *   GET                 your friends, incoming and outgoing requests, people you blocked
 *   GET ?since=ts       unchanged notice + live presence when your friends graph hasn't changed
 *   GET ?presence=1     tiny live online + nowPlaying slice for accepted friends
 *   GET ?q=name         find people by @username (respects their privacy)
 *   GET ?feed=1         what your friends are playing now and lately
 *   POST { action, userId | username }
 *        request · accept · decline · cancel · remove · block · unblock
 *        snatch { track }   (you took a song from a friend's activity)
 */

const cleanTrack = (t) =>
  t && t.id && t.title
    ? {
        id: String(t.id).slice(0, 120),
        title: String(t.title).slice(0, 180),
        artist: String(t.artist || 'Unknown artist').slice(0, 140),
        album: t.album ? String(t.album).slice(0, 160) : null,
        artworkUrl: typeof t.artworkUrl === 'string' && /^https?:\/\//i.test(t.artworkUrl) ? t.artworkUrl.slice(0, 500) : null,
        durationMs: Math.round(Math.max(0, Math.min(86_400_000, Number(t.durationMs) || 0))),
      }
    : null;

const overview = loadFriendsOverview;

async function search(db, me, q) {
  const clean = String(q || '').trim().replace(/^@/, '').toLowerCase().slice(0, 40);
  if (clean.length < 2) return [];
  const docs = await db
    .collection('users')
    .find({ id: { $ne: me.id }, usernameLower: { $regex: `^${escapeRegex(clean)}` } }, { projection: { _id: 0, passwordHash: 0 } })
    .limit(30)
    .toArray();
  const mine = new Set(await friendIds(db, me.id));
  const out = [];
  for (const u of docs) {
    const rel = await relation(db, me.id, u.id);
    if (rel === 'blocked_by') continue;
    const theirs = await friendIds(db, u.id);
    const mutual = theirs.filter((id) => mine.has(id)).length;
    if (rel === 'none' && !discoverable(u, mutual > 0)) continue;
    out.push({ ...publicUser(u), relation: rel, mutualFriends: mutual });
    if (out.length >= 20) break;
  }
  return out;
}

/** Plays per artist over someone's latest 400 plays. */
async function artistCounts(db, userId) {
  const rows = await db
    .collection('play_history')
    .aggregate([{ $match: { userId } }, { $sort: { playedAt: -1 } }, { $limit: 400 }, { $group: { _id: '$artist', n: { $sum: 1 } } }])
    .toArray();
  return Object.fromEntries(rows.filter((r) => r._id).map((r) => [String(r._id).toLowerCase(), r.n]));
}

/**
 * People you may know: friends of your friends, listeners with taste like yours, and people who
 * follow the same artists. Only people whose privacy lets you find them, never anyone blocked,
 * already a friend, already asked, or dismissed.
 */
async function suggestions(db, me) {
  const now = Date.now();
  const mine = await friendIds(db, me.id);
  const mineSet = new Set(mine);
  const pending = await db.collection('friendships').find({ $or: [{ a: me.id }, { b: me.id }] }, { projection: { _id: 0, a: 1, b: 1 } }).toArray();
  const dismissed = await db.collection('suggestion_dismissals').find({ userId: me.id }, { projection: { _id: 0, targetId: 1 } }).toArray();
  const skip = new Set([me.id, ...mine, ...pending.map((p) => (p.a === me.id ? p.b : p.a)), ...dismissed.map((d) => d.targetId)]);
  const cand = new Map(); // id -> { mutual: Set }
  const add = (id) => {
    if (skip.has(id)) return null;
    if (!cand.has(id)) cand.set(id, { mutual: new Set(), sharedFollows: [] });
    return cand.get(id);
  };
  // Friends of friends.
  for (const f of mine.slice(0, 60)) {
    for (const ff of await friendIds(db, f)) add(ff)?.mutual.add(f);
  }
  // People who follow the same artists.
  const myFollows = await db.collection('artist_follows').find({ userId: me.id }, { projection: { _id: 0, artistId: 1, name: 1 } }).limit(100).toArray();
  if (myFollows.length) {
    const same = await db
      .collection('artist_follows')
      .find({ artistId: { $in: myFollows.map((a) => a.artistId) }, userId: { $ne: me.id } }, { projection: { _id: 0, userId: 1, name: 1 } })
      .limit(400)
      .toArray();
    for (const s of same) add(s.userId)?.sharedFollows.push(s.name);
  }
  // Recently active listeners, for taste matches.
  const active = await db.collection('users').find({ id: { $nin: [...skip] }, lastSeenAt: { $gte: now - 30 * 86_400_000 } }, { projection: { _id: 0, id: 1 } }).sort({ lastSeenAt: -1 }).limit(80).toArray();
  for (const u of active) add(u.id);
  if (!cand.size) return [];

  const users = await usersById(db, [...cand.keys()]);
  const friendNames = await usersById(db, mine.slice(0, 60));
  const myTaste = await artistCounts(db, me.id);
  const tasteKnown = Object.keys(myTaste).length >= 3;
  const out = [];
  for (const [id, c] of cand) {
    const u = users.get(id);
    if (!u) continue;
    const mutual = c.mutual.size;
    if (!discoverable(u, mutual > 0)) continue;
    if (await blockedEither(db, me.id, id)) continue;
    const match = tasteKnown ? tasteMatch(myTaste, await artistCounts(db, id)) : 0;
    const sharedFollowNames = Array.from(new Set(c.sharedFollows));
    if (!mutual && match < 20 && !sharedFollowNames.length) continue;
    const mutualNames = [...c.mutual].map((x) => friendNames.get(x)?.username).filter(Boolean);
    out.push({
      ...publicUser(u),
      // Only friends see who is online.
      online: false,
      mutualFriends: mutual,
      match,
      reason: suggestionReason({ mutual, mutualNames, match, sharedFollowNames }),
      score: suggestionScore({ mutual, match, sharedFollows: sharedFollowNames.length }),
    });
  }
  return out.sort((a, b) => b.score - a.score).slice(0, 15);
}

async function feed(db, me) {
  const ids = await friendIds(db, me.id);
  if (!ids.length) return [];
  const users = await usersById(db, ids);
  // Two separate choices: what's playing right now, and what they've been listening to.
  const showsNow = ids.filter((id) => users.get(id) && privacyOf(users.get(id)).showNowPlaying);
  const visible = ids.filter((id) => users.get(id) && privacyOf(users.get(id)).showListening);
  const now = Date.now();
  const items = [];
  for (const id of showsNow) {
    const np = liveNowPlaying(users.get(id), now);
    if (np) items.push({ friend: publicUser(users.get(id)), track: { id: np.trackId, title: np.title, artist: np.artist, artworkUrl: np.artworkUrl || null, durationMs: np.durationMs }, at: np.updatedAt, live: true });
  }
  const plays = await db
    .collection('play_history')
    .find({ userId: { $in: visible }, playedAt: { $gte: now - 3 * 86_400_000 } })
    .sort({ playedAt: -1 })
    .limit(120)
    .toArray();
  const perFriend = new Map();
  for (const h of plays) {
    const n = perFriend.get(h.userId) || 0;
    if (n >= 4) continue;
    const t = cleanTrack(h.track || { id: h.trackId, title: h.title, artist: h.artist, album: h.album, artworkUrl: h.artworkUrl, durationMs: h.durationMs });
    if (!t || items.some((x) => x.friend.id === h.userId && x.track.id === t.id)) continue;
    perFriend.set(h.userId, n + 1);
    items.push({ friend: publicUser(users.get(h.userId)), track: t, at: h.playedAt, live: false });
  }
  return items.sort((a, b) => Number(b.live) - Number(a.live) || b.at - a.at).slice(0, 60);
}

async function findTarget(db, body) {
  if (body?.userId) return db.collection('users').findOne({ id: String(body.userId) }, { projection: { _id: 0, passwordHash: 0 } });
  const name = String(body?.username || '').trim().replace(/^@/, '').toLowerCase();
  if (!name) return null;
  // Names are unique now, but some older accounts still share one: never guess which person was meant.
  const same = await db.collection('users').find({ usernameLower: name }, { projection: { _id: 0, passwordHash: 0 } }).limit(2).toArray();
  if (same.length > 1) throw new BadRequestError('More than one person uses that name. Pick them from the search results, or scan their code.');
  return same[0] || null;
}

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'POST'])) return;
  if (enforceMinClientVersion(req, res)) return;
  if (checkRateLimit(req, res, 'friends_api', 120, 60 * 1000)) return;
  try {
    const db = await getDb();
    void ensureSocialIndexes(db);
    const me = await authUser(db, req, res);
    if (!me) return;
    res.setHeader('Cache-Control', 'no-store');

    if (req.method === 'GET') {
      const serverTime = Date.now();
      if (req.query?.q !== undefined) return res.status(200).json({ people: await search(db, me, req.query.q) });
      if (req.query?.feed) return res.status(200).json({ items: await feed(db, me), serverTime });
      if (req.query?.suggest) return res.status(200).json({ people: await suggestions(db, me), serverTime });
      if (req.query?.presence) return res.status(200).json({ serverTime, presence: await loadFriendsPresence(db, me) });
      const since = Number(req.query?.since) || 0;
      const wm = Number(me.sync?.friends || 0);
      if (since > 0 && wm > 0 && wm <= since) {
        return res.status(200).json({ unchanged: true, syncTime: wm, serverTime, presence: await loadFriendsPresence(db, me) });
      }
      return res.status(200).json({ ...(await overview(db, me)), syncTime: wm || serverTime, serverTime });
    }

    const body = await readJsonBody(req);
    if (checkRateLimit(req, res, `friends_write:${me.id}`, 40, 60 * 1000)) return;
    const target = await findTarget(db, body);
    if (!target || target.id === me.id) return res.status(404).json({ error: 'No Groove listener with that name.' });
    const col = db.collection('friendships');
    const pair = pairKey(me.id, target.id);
    const existing = await col.findOne({ pair });
    const now = Date.now();

    switch (body.action) {
      case 'dismiss_suggestion': {
        // "Not now" on a suggested person: don't suggest them again.
        await db.collection('suggestion_dismissals').updateOne({ userId: me.id, targetId: target.id }, { $set: { userId: me.id, targetId: target.id, at: now } }, { upsert: true });
        return res.status(200).json({ ok: true, relation: await relation(db, me.id, target.id) });
      }
      case 'request': {
        if (await blockedEither(db, me.id, target.id)) return res.status(403).json({ error: "You can't add this person." });
        if (existing?.status === 'accepted') break;
        if (existing?.status === 'pending' && existing.requester === target.id) {
          await col.updateOne({ pair }, { $set: { status: 'accepted', acceptedAt: now, updatedAt: now } });
          await bumpSync(db, [me.id, target.id], 'friends', now);
          await notify(db, target.id, { type: 'friend_accepted', from: me, title: `${me.username} accepted your friend request`, data: { userId: me.id } });
          break;
        }
        if (!existing) {
          const [a, b] = [me.id, target.id].sort();
          await col.insertOne({ pair, a, b, requester: me.id, status: 'pending', createdAt: now, updatedAt: now });
          await bumpSync(db, [me.id, target.id], 'friends', now);
          await notify(db, target.id, { type: 'friend_request', from: me, title: `${me.username} wants to be friends`, body: 'Tap to accept or decline.', data: { userId: me.id } });
        }
        break;
      }
      case 'accept':
        if (existing?.status === 'pending' && existing.requester === target.id) {
          await col.updateOne({ pair }, { $set: { status: 'accepted', acceptedAt: now, updatedAt: now } });
          await bumpSync(db, [me.id, target.id], 'friends', now);
          await notify(db, target.id, { type: 'friend_accepted', from: me, title: `${me.username} accepted your friend request`, data: { userId: me.id } });
        }
        break;
      case 'decline':
        if (existing?.status === 'pending' && existing.requester === target.id) {
          await col.deleteOne({ pair });
          await bumpSync(db, [me.id, target.id], 'friends', now);
        }
        break;
      case 'cancel':
        if (existing?.status === 'pending' && existing.requester === me.id) {
          await col.deleteOne({ pair });
          await bumpSync(db, [me.id, target.id], 'friends', now);
        }
        break;
      case 'remove':
        if (existing?.status === 'accepted') {
          await col.deleteOne({ pair });
          await bumpSync(db, [me.id, target.id], 'friends', now);
        }
        break;
      case 'block':
        await db.collection('blocks').updateOne({ blocker: me.id, blocked: target.id }, { $setOnInsert: { blocker: me.id, blocked: target.id, at: now } }, { upsert: true });
        await col.deleteOne({ pair });
        await bumpSync(db, [me.id, target.id], 'friends', now);
        break;
      case 'unblock':
        await db.collection('blocks').deleteOne({ blocker: me.id, blocked: target.id });
        await bumpSync(db, [me.id, target.id], 'friends', now);
        break;
      case 'snatch': {
        const track = cleanTrack(body.track);
        if (!track || existing?.status !== 'accepted') return res.status(400).json({ error: 'You can only snatch from friends.' });
        await db.collection('snatches').insertOne({ fromUserId: target.id, byUserId: me.id, track, at: now, expireAt: expiresIn(365) });
        await notify(db, target.id, { type: 'snatch', from: me, title: `${me.username} snatched ${track.title}`, body: 'From what you were playing.', data: { userId: me.id, trackId: track.id }, push: false });
        break;
      }
      default:
        return res.status(400).json({ error: 'Unknown action.' });
    }
    return res.status(200).json({ ok: true, relation: await relation(db, me.id, target.id), user: publicUser(target) });
  } catch (err) {
    const status = err?.status === 400 ? 400 : 500;
    return res.status(status).json({ error: status === 400 ? err.message : 'Friends are unavailable right now.' });
  }
}
