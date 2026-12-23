import { getDb } from '../lib/db.js';
import { enforceMinClientVersion, handleCorsAndMethod, readJsonBody } from '../lib/http.js';
import { checkRateLimit } from '../lib/rateLimit.js';
import { cleanPublicTrack, summary as publicSummary } from '../lib/publicPlaylists.js';
import { artistAffinity, curatorBadge } from '../lib/community.js';
import {
  authUser,
  cleanPrivacy,
  ensureSocialIndexes,
  friendIds,
  liveNowPlaying,
  loadBadges,
  loadConversations,
  loadFriendsOverview,
  loadFriendsPresence,
  pairKey,
  privacyOf,
  publicUser,
  relation,
} from '../lib/social.js';

/*
 * Profiles, bootstrap & consolidated delta sync (keeps Vercel function count unchanged).
 *   GET ?bootstrap=1                                             initial full social snapshot + watermarks
 *   GET ?sync=1&friendsSince=&artistsSince=&inboxSince=&noticesSince=&hooksSince=&includePresence=1
 *   GET ?userId=… | ?username=… | ?me=1
 *   POST { bio?, privacy?, anthem? }                                      edit your own profile and privacy settings
 */

async function loadHookTaste(db, userId) {
  const recent = await db
    .collection('hook_signals')
    .find({ userId }, { projection: { _id: 0, trackId: 1, artist: 1, kind: 1, at: 1 } })
    .sort({ at: -1 })
    .limit(1500)
    .toArray();
  return {
    artists: artistAffinity(recent),
    seen: Array.from(new Set(recent.map((s) => s.trackId))).slice(0, 500),
    kept: Array.from(new Set(recent.filter((s) => s.kind === 'keep').map((s) => s.trackId))).slice(0, 300),
  };
}

async function loadArtists(db, userId) {
  const docs = await db.collection('artist_follows').find({ userId }, { projection: { _id: 0 } }).sort({ followedAt: -1 }).limit(200).toArray();
  return docs.map((f) => ({ id: f.artistId, name: f.name, artworkUrl: f.artworkUrl || null, followedAt: f.followedAt }));
}

async function loadNotices(db, userId) {
  return db.collection('notifications').find({ userId }, { projection: { _id: 0, userId: 0 } }).sort({ createdAt: -1 }).limit(50).toArray();
}

function syncWatermarks(me, serverTime) {
  const s = me?.sync || {};
  return {
    friends: Number(s.friends || serverTime),
    artists: Number(s.artists || serverTime),
    inbox: Number(s.inbox || serverTime),
    notices: Number(s.notices || serverTime),
    hooks: Number(s.hooks || serverTime),
  };
}

/** The song that plays on someone's profile, and the part of it (30 seconds). */
function cleanAnthem(a) {
  const t = cleanPublicTrack(a?.track);
  if (!t) return null;
  const startMs = Math.max(0, Math.min(Math.max(0, (t.durationMs || 3_600_000) - 5_000), Math.round(Number(a?.startMs) || 0)));
  return { track: t, startMs };
}

const PLAY_MS = { $ifNull: ['$durationPlayedMs', 0] };

async function listening(db, userId) {
  const weekAgo = Date.now() - 7 * 86_400_000;
  const [totals, week, artists] = await Promise.all([
    db.collection('play_history').aggregate([{ $match: { userId } }, { $group: { _id: null, plays: { $sum: 1 }, ms: { $sum: PLAY_MS } } }]).toArray(),
    db.collection('play_history').aggregate([{ $match: { userId, playedAt: { $gte: weekAgo } } }, { $group: { _id: null, plays: { $sum: 1 }, ms: { $sum: PLAY_MS } } }]).toArray(),
    db
      .collection('play_history')
      .aggregate([{ $match: { userId } }, { $sort: { playedAt: -1 } }, { $limit: 800 }, { $group: { _id: '$artist', plays: { $sum: 1 } } }, { $sort: { plays: -1 } }, { $limit: 8 }])
      .toArray(),
  ]);
  return {
    totalMs: Number(totals[0]?.ms || 0),
    totalPlays: Number(totals[0]?.plays || 0),
    weekMs: Number(week[0]?.ms || 0),
    weekPlays: Number(week[0]?.plays || 0),
    topArtists: artists.filter((a) => a._id).map((a) => ({ artist: a._id, plays: a.plays })),
  };
}

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'POST'])) return;
  if (enforceMinClientVersion(req, res)) return;
  if (checkRateLimit(req, res, 'profile_api', 120, 60 * 1000)) return;
  try {
    const db = await getDb();
    void ensureSocialIndexes(db);
    const me = await authUser(db, req, res);
    if (!me) return;
    res.setHeader('Cache-Control', 'no-store');

    if (req.method === 'POST') {
      const body = await readJsonBody(req);
      const set = {};
      if (typeof body.bio === 'string') set.bio = body.bio.replace(/\s+/g, ' ').trim().slice(0, 160);
      if (body.privacy) set.privacy = cleanPrivacy(body.privacy, privacyOf(me));
      if (body.anthem === null) set.anthem = null;
      else if (body.anthem) {
        const anthem = cleanAnthem(body.anthem);
        if (!anthem) return res.status(400).json({ error: 'That song can’t be your anthem.' });
        set.anthem = anthem;
      }
      if (Object.keys(set).length) await db.collection('users').updateOne({ id: me.id }, { $set: set });
      return res.status(200).json({ ok: true, bio: set.bio ?? me.bio ?? '', privacy: set.privacy ?? privacyOf(me), anthem: set.anthem === undefined ? me.anthem || null : set.anthem });
    }

    if (req.query?.bootstrap) {
      const serverTime = Date.now();
      const [badges, friends, conversations, notifications, followedArtists, hookTaste] = await Promise.all([
        loadBadges(db, me.id),
        loadFriendsOverview(db, me),
        loadConversations(db, me),
        loadNotices(db, me.id),
        loadArtists(db, me.id),
        loadHookTaste(db, me.id),
      ]);
      return res.status(200).json({
        serverTime,
        sync: syncWatermarks(me, serverTime),
        badges,
        friends,
        conversations,
        notifications,
        followedArtists,
        hookTaste,
        me: {
          user: { ...publicUser(me), bio: me.bio || '', joinedAt: me.createdAt || 0 },
          privacy: privacyOf(me),
        },
      });
    }

    if (req.query?.sync) {
      const serverTime = Date.now();
      const s = me.sync || {};
      const need = (domain, param) => {
        const since = Number(req.query?.[param]) || 0;
        if (since <= 0) return true;
        const wm = Number(s[domain] || 0);
        return wm > 0 && wm > since;
      };
      const wantFriends = need('friends', 'friendsSince');
      const wantArtists = need('artists', 'artistsSince');
      const wantInbox = need('inbox', 'inboxSince');
      const wantNotices = need('notices', 'noticesSince');
      const wantHooks = need('hooks', 'hooksSince');
      const wantPresence = req.query?.includePresence === '1' && !wantFriends;

      const [badges, friends, conversations, notifications, followedArtists, hookTaste, presence] = await Promise.all([
        loadBadges(db, me.id),
        wantFriends ? loadFriendsOverview(db, me) : null,
        wantInbox ? loadConversations(db, me) : null,
        wantNotices ? loadNotices(db, me.id) : null,
        wantArtists ? loadArtists(db, me.id) : null,
        wantHooks ? loadHookTaste(db, me.id) : null,
        wantPresence ? loadFriendsPresence(db, me) : null,
      ]);
      const out = { serverTime, sync: syncWatermarks(me, serverTime), badges };
      if (friends) out.friends = friends;
      if (conversations) out.conversations = conversations;
      if (notifications) out.notifications = notifications;
      if (followedArtists) out.followedArtists = followedArtists;
      if (hookTaste) out.hookTaste = hookTaste;
      if (presence) out.presence = presence;
      return res.status(200).json(out);
    }

    let target = me;
    if (!req.query?.me) {
      const byName = String(req.query?.username || '').trim().replace(/^@/, '').toLowerCase();
      target = req.query?.userId
        ? await db.collection('users').findOne({ id: String(req.query.userId) }, { projection: { _id: 0, passwordHash: 0 } })
        : byName
          ? await db.collection('users').findOne({ usernameLower: byName }, { projection: { _id: 0, passwordHash: 0 } })
          : null;
    }
    if (!target) return res.status(404).json({ error: 'No Groove listener with that name.' });
    const rel = await relation(db, me.id, target.id);
    if (rel === 'blocked_by') return res.status(404).json({ error: 'No Groove listener with that name.' });

    const p = privacyOf(target);
    const isMe = rel === 'self';
    const isFriend = rel === 'friends';
    const [mine, theirs, pubDocs, blend] = await Promise.all([
      friendIds(db, me.id),
      friendIds(db, target.id),
      db.collection('public_playlists').find({ ownerId: target.id }, { projection: { _id: 0, tracks: 0 } }).sort({ steals: -1 }).limit(20).toArray(),
      isMe ? null : db.collection('blends').findOne({ pair: pairKey(me.id, target.id) }, { sort: { createdAt: -1 }, projection: { _id: 0, id: 1, matchPercent: 1, createdAt: 1 } }),
    ]);
    const mineSet = new Set(mine);
    const mutualIds = theirs.filter((id) => mineSet.has(id) && id !== me.id);
    const mutualUsers = mutualIds.length
      ? await db.collection('users').find({ id: { $in: mutualIds.slice(0, 5) } }, { projection: { _id: 0, id: 1, username: 1 } }).toArray()
      : [];
    const showListening = isMe || (isFriend && p.showListening);
    const showNow = isMe || (isFriend && p.showNowPlaying);

    const followedArtists = showListening
      ? (await db.collection('artist_follows').find({ userId: target.id }, { projection: { _id: 0, artistId: 1, name: 1, artworkUrl: 1 } }).sort({ followedAt: -1 }).limit(24).toArray()).map((f) => ({
          id: f.artistId,
          name: f.name,
          artworkUrl: f.artworkUrl || null,
        }))
      : [];
    const totalSteals = pubDocs.reduce((sum, d) => sum + Number(d.steals || 0), 0);
    return res.status(200).json({
      user: { ...publicUser(target), bio: target.bio || '', joinedAt: target.createdAt || 0 },
      curator: { steals: totalSteals, badge: curatorBadge(totalSteals), bountyPoints: Number(target.bountyPoints || 0) },
      followedArtists,
      relation: rel,
      anthem: target.anthem || null,
      canMessage: isFriend || (!isMe && rel !== 'blocked' && p.messageRequests),
      friendCount: theirs.length,
      mutualFriends: { count: mutualIds.length, names: mutualUsers.map((u) => u.username) },
      nowPlaying: showNow ? liveNowPlaying(target) : null,
      listening: showListening ? await listening(db, target.id) : null,
      publicPlaylists: pubDocs.map(publicSummary),
      blend: blend || null,
      privacy: isMe ? p : undefined,
    });
  } catch (err) {
    const status = err?.status === 400 ? 400 : 500;
    return res.status(status).json({ error: status === 400 ? err.message : 'Profiles are unavailable right now.' });
  }
}
