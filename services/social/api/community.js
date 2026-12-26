import { getDb } from '../lib/db.js';
import { enforceMinClientVersion, handleCorsAndMethod, readJsonBody } from '../lib/http.js';
import { checkRateLimit } from '../lib/rateLimit.js';
import { summary as publicSummary } from '../lib/publicPlaylists.js';
import { BATTLE_MS, BOUNTY_POINTS, battleWinner, curatorBadge, sharedArtists, tasteMatch } from '../lib/community.js';
import { notify } from '../lib/notify.js';
import { authUser, ensureSocialIndexes, friendIds, newId, privacyOf, publicUser } from '../lib/social.js';

/*
 * Community.
 *   GET ?charts=1      this week's most-stolen curators and playlists
 *   GET ?twins=1       listeners whose taste is closest to yours (only people who chose to be found)
 *   GET ?battles=1     running and recent playlist battles · GET ?battle=id
 *   GET ?bounties=1    open "looking for songs like…" posts · GET ?bounty=id (with answers)
 *   POST battle_start { a, b, theme } · battle_vote { battleId, side }
 *   POST bounty_post { text } · bounty_answer { bountyId, track, note } · bounty_pick { answerId } · bounty_close { bountyId }
 */

const cleanTrack = (t) =>
  t && t.id && t.title && t.sourceType !== 'LOCAL'
    ? {
        id: String(t.id).slice(0, 120),
        title: String(t.title).slice(0, 180),
        artist: String(t.artist || 'Unknown artist').slice(0, 140),
        album: t.album ? String(t.album).slice(0, 160) : null,
        artworkUrl: typeof t.artworkUrl === 'string' && /^https?:\/\//i.test(t.artworkUrl) ? t.artworkUrl.slice(0, 500) : null,
        durationMs: Math.round(Math.max(0, Math.min(86_400_000, Number(t.durationMs) || 0))),
      }
    : null;

let ready = null;
const ensureIndexes = (db) =>
  (ready ||= Promise.all([
    db.collection('battles').createIndex({ id: 1 }, { unique: true }),
    db.collection('battles').createIndex({ endsAt: -1 }),
    db.collection('battle_votes').createIndex({ battleId: 1, userId: 1 }, { unique: true }),
    db.collection('bounties').createIndex({ id: 1 }, { unique: true }),
    db.collection('bounties').createIndex({ status: 1, createdAt: -1 }),
    db.collection('bounty_answers').createIndex({ bountyId: 1, createdAt: 1 }),
    db.collection('bounty_answers').createIndex({ id: 1 }, { unique: true }),
  ]).catch(() => {}));

/** Plays per artist over someone's latest 600 plays. */
async function artistCounts(db, userId) {
  const rows = await db
    .collection('play_history')
    .aggregate([{ $match: { userId } }, { $sort: { playedAt: -1 } }, { $limit: 600 }, { $group: { _id: '$artist', n: { $sum: 1 } } }])
    .toArray();
  return Object.fromEntries(rows.filter((r) => r._id).map((r) => [String(r._id).toLowerCase(), r.n]));
}

/** The same for many people at once, over their last three months. */
async function artistCountsOf(db, userIds, now) {
  const rows = userIds.length
    ? await db
        .collection('play_history')
        .aggregate([{ $match: { userId: { $in: userIds }, playedAt: { $gte: now - 90 * 86_400_000 } } }, { $group: { _id: { u: '$userId', a: '$artist' }, n: { $sum: 1 } } }])
        .toArray()
    : [];
  const out = new Map();
  for (const r of rows) {
    if (!r._id?.a) continue;
    if (!out.has(r._id.u)) out.set(r._id.u, {});
    out.get(r._id.u)[String(r._id.a).toLowerCase()] = r.n;
  }
  return out;
}

async function finishBattles(db) {
  const now = Date.now();
  const due = await db.collection('battles').find({ status: 'active', endsAt: { $lte: now } }).toArray();
  for (const b of due) {
    const winner = battleWinner(b, now);
    // Two people can open the page as a battle ends; only the one that closes it hands out the trophy.
    const closed = await db.collection('battles').updateOne({ id: b.id, status: 'active' }, { $set: { status: 'finished', winner } });
    if (!closed.modifiedCount) continue;
    const pubs = await db.collection('public_playlists').find({ publicId: { $in: [b.a, b.b] } }, { projection: { _id: 0, publicId: 1, name: 1, ownerId: 1 } }).toArray();
    if (winner === 'a' || winner === 'b') await db.collection('public_playlists').updateOne({ publicId: b[winner] }, { $inc: { trophies: 1 } });
    for (const p of pubs) {
      const won = (winner === 'a' || winner === 'b') && b[winner] === p.publicId;
      await notify(db, p.ownerId, {
        type: 'battle_result',
        title: winner === 'tie' ? `“${p.name}” drew its battle` : won ? `“${p.name}” won its battle` : `“${p.name}” lost its battle`,
        body: `${b.theme}: ${b.votes?.a || 0} to ${b.votes?.b || 0}`,
        data: { battleId: b.id },
        push: won,
      }).catch(() => {});
    }
  }
}

async function battleView(db, b, meId) {
  const pubs = await db.collection('public_playlists').find({ publicId: { $in: [b.a, b.b] } }, { projection: { _id: 0, tracks: 0 } }).toArray();
  const byId = new Map(pubs.map((p) => [p.publicId, publicSummary(p)]));
  const mine = meId ? await db.collection('battle_votes').findOne({ battleId: b.id, userId: meId }, { projection: { _id: 0, side: 1 } }) : null;
  return {
    id: b.id,
    theme: b.theme,
    a: byId.get(b.a) || null,
    b: byId.get(b.b) || null,
    votes: b.votes || { a: 0, b: 0 },
    endsAt: b.endsAt,
    status: b.status,
    winner: b.winner || null,
    myVote: mine?.side || null,
    startedBy: b.startedByName,
  };
}

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'POST'])) return;
  if (enforceMinClientVersion(req, res)) return;
  if (checkRateLimit(req, res, 'community_api', 180, 60 * 1000)) return;
  try {
    const db = await getDb();
    void ensureSocialIndexes(db);
    void ensureIndexes(db);
    const me = await authUser(db, req, res);
    if (!me) return;
    res.setHeader('Cache-Control', 'no-store');
    const now = Date.now();
    const q = req.query || {};

    if (req.method === 'GET') {
      if (q.charts) {
        const weekAgo = now - 7 * 86_400_000;
        const [byOwner, byPlaylist] = await Promise.all([
          db.collection('playlist_steals').aggregate([{ $match: { at: { $gte: weekAgo } } }, { $group: { _id: '$ownerId', steals: { $sum: 1 } } }, { $sort: { steals: -1 } }, { $limit: 20 }]).toArray(),
          db.collection('playlist_steals').aggregate([{ $match: { at: { $gte: weekAgo } } }, { $group: { _id: '$publicId', steals: { $sum: 1 } } }, { $sort: { steals: -1 } }, { $limit: 20 }]).toArray(),
        ]);
        const owners = await db.collection('users').find({ id: { $in: byOwner.map((o) => o._id) } }, { projection: { _id: 0, passwordHash: 0 } }).toArray();
        const ownerMap = new Map(owners.map((u) => [u.id, u]));
        const totals = await db
          .collection('public_playlists')
          .aggregate([{ $match: { ownerId: { $in: byOwner.map((o) => o._id) } } }, { $group: { _id: '$ownerId', total: { $sum: '$steals' } } }])
          .toArray();
        const totalMap = new Map(totals.map((t) => [t._id, t.total]));
        const pubs = await db.collection('public_playlists').find({ publicId: { $in: byPlaylist.map((p) => p._id) } }, { projection: { _id: 0, tracks: 0 } }).toArray();
        const pubMap = new Map(pubs.map((p) => [p.publicId, p]));
        return res.status(200).json({
          curators: byOwner
            .filter((o) => ownerMap.has(o._id))
            .map((o) => ({ user: publicUser(ownerMap.get(o._id)), stealsThisWeek: o.steals, stealsTotal: totalMap.get(o._id) || o.steals, badge: curatorBadge(totalMap.get(o._id) || o.steals) })),
          playlists: byPlaylist.filter((p) => pubMap.has(p._id)).map((p) => ({ ...publicSummary(pubMap.get(p._id)), stealsThisWeek: p.steals })),
        });
      }

      if (q.twins) {
        const mine = await artistCounts(db, me.id);
        if (Object.keys(mine).length < 3) return res.status(200).json({ twins: [], needMore: true });
        const friends = new Set(await friendIds(db, me.id));
        const candidates = await db
          .collection('users')
          .find({ id: { $ne: me.id }, lastSeenAt: { $gte: now - 60 * 86_400_000 } }, { projection: { _id: 0, passwordHash: 0 } })
          .sort({ lastSeenAt: -1 })
          .limit(300)
          .toArray();
        const scored = [];
        // Everyone's artists and all blocks in one question each, not two for every person.
        const blocks = await db.collection('blocks').find({ $or: [{ blocker: me.id }, { blocked: me.id }] }, { projection: { _id: 0, blocker: 1, blocked: 1 } }).toArray();
        const blocked = new Set(blocks.map((b) => (b.blocker === me.id ? b.blocked : b.blocker)));
        const open = candidates.filter((u) => (privacyOf(u).discoverable === 'everyone' || friends.has(u.id)) && privacyOf(u).showListening && !blocked.has(u.id));
        const counts = await artistCountsOf(db, open.map((u) => u.id), now);
        for (const u of open) {
          const theirs = counts.get(u.id) || {};
          const match = tasteMatch(mine, theirs);
          if (match >= 15) scored.push({ ...publicUser(u), match, sharedArtists: sharedArtists(mine, theirs), isFriend: friends.has(u.id) });
        }
        return res.status(200).json({ twins: scored.sort((a, b) => b.match - a.match).slice(0, 12) });
      }

      if (q.battles || q.battle) {
        await finishBattles(db);
        if (q.battle) {
          const b = await db.collection('battles').findOne({ id: String(q.battle) });
          return b ? res.status(200).json(await battleView(db, b, me.id)) : res.status(404).json({ error: 'Battle not found.' });
        }
        const [active, recent] = await Promise.all([
          db.collection('battles').find({ status: 'active' }).sort({ endsAt: 1 }).limit(20).toArray(),
          db.collection('battles').find({ status: 'finished' }).sort({ endsAt: -1 }).limit(10).toArray(),
        ]);
        return res.status(200).json({
          active: await Promise.all(active.map((b) => battleView(db, b, me.id))),
          recent: await Promise.all(recent.map((b) => battleView(db, b, me.id))),
        });
      }

      if (q.bounties) {
        const list = await db.collection('bounties').find({ status: 'open' }, { projection: { _id: 0 } }).sort({ createdAt: -1 }).limit(40).toArray();
        const leaders = await db.collection('users').find({ bountyPoints: { $gt: 0 } }, { projection: { _id: 0, id: 1, username: 1, avatarIndex: 1, avatarColorArgb: 1, bountyPoints: 1 } }).sort({ bountyPoints: -1 }).limit(10).toArray();
        return res.status(200).json({ bounties: list, leaders: leaders.map((u) => ({ ...publicUser(u), points: u.bountyPoints })) });
      }
      if (q.bounty) {
        const b = await db.collection('bounties').findOne({ id: String(q.bounty) }, { projection: { _id: 0 } });
        if (!b) return res.status(404).json({ error: 'That post is gone.' });
        const answers = await db.collection('bounty_answers').find({ bountyId: b.id }, { projection: { _id: 0 } }).sort({ picked: -1, createdAt: 1 }).limit(100).toArray();
        return res.status(200).json({ bounty: b, answers, isMine: b.userId === me.id });
      }
      return res.status(400).json({ error: 'Unknown request.' });
    }

    const body = await readJsonBody(req);
    if (checkRateLimit(req, res, `community_write:${me.id}`, 30, 60 * 1000)) return;
    switch (body.action) {
      case 'battle_start': {
        const theme = String(body.theme || '').replace(/\s+/g, ' ').trim().slice(0, 80);
        const a = String(body.a || '');
        const b = String(body.b || '');
        if (!theme || !a || !b || a === b) return res.status(400).json({ error: 'Pick two different public playlists and a theme.' });
        const pubs = await db.collection('public_playlists').find({ publicId: { $in: [a, b] } }, { projection: { _id: 0, publicId: 1, name: 1, ownerId: 1 } }).toArray();
        if (pubs.length !== 2) return res.status(404).json({ error: 'Both playlists must be public.' });
        // One of them has to be yours: nobody's playlist is entered by two strangers.
        if (!pubs.some((p) => p.ownerId === me.id)) return res.status(400).json({ error: 'One of the two has to be your own playlist.' });
        const busy = await db.collection('battles').findOne({ status: 'active', $or: [{ a }, { b: a }, { a: b }, { b }] });
        if (busy) return res.status(400).json({ error: 'One of these playlists is already in a battle.' });
        const battle = { id: newId(), theme, a, b, votes: { a: 0, b: 0 }, status: 'active', startedBy: me.id, startedByName: me.username, createdAt: now, endsAt: now + BATTLE_MS };
        await db.collection('battles').insertOne({ ...battle });
        for (const p of pubs.filter((x) => x.ownerId !== me.id)) {
          await notify(db, p.ownerId, { type: 'battle_start', from: me, title: `${me.username} challenged “${p.name}”`, body: theme, data: { battleId: battle.id }, push: false });
        }
        return res.status(200).json(await battleView(db, battle, me.id));
      }
      case 'battle_vote': {
        const side = body.side === 'b' ? 'b' : body.side === 'a' ? 'a' : null;
        const battle = await db.collection('battles').findOne({ id: String(body.battleId || '') });
        if (!battle || !side || battle.status !== 'active' || now >= battle.endsAt) return res.status(400).json({ error: 'This battle has ended.' });
        const prev = await db.collection('battle_votes').findOne({ battleId: battle.id, userId: me.id });
        if (prev?.side === side) return res.status(200).json(await battleView(db, battle, me.id));
        await db.collection('battle_votes').updateOne({ battleId: battle.id, userId: me.id }, { $set: { battleId: battle.id, userId: me.id, side, at: now } }, { upsert: true });
        await db.collection('battles').updateOne({ id: battle.id }, { $inc: { [`votes.${side}`]: 1, ...(prev ? { [`votes.${prev.side}`]: -1 } : {}) } });
        return res.status(200).json(await battleView(db, await db.collection('battles').findOne({ id: battle.id }), me.id));
      }
      case 'bounty_post': {
        const text = String(body.text || '').replace(/\s+/g, ' ').trim().slice(0, 200);
        if (text.length < 4) return res.status(400).json({ error: 'Say what you’re looking for.' });
        const open = await db.collection('bounties').countDocuments({ userId: me.id, status: 'open' });
        if (open >= 5) return res.status(400).json({ error: 'Close one of your open posts first.' });
        const b = { id: newId(), userId: me.id, username: me.username, text, status: 'open', answers: 0, createdAt: now };
        await db.collection('bounties').insertOne(b);
        const { _id, ...clean } = b;
        return res.status(200).json({ bounty: clean });
      }
      case 'bounty_answer': {
        const b = await db.collection('bounties').findOne({ id: String(body.bountyId || ''), status: 'open' });
        const track = cleanTrack(body.track);
        if (!b || !track) return res.status(400).json({ error: 'This post is closed.' });
        if (b.userId === me.id) return res.status(400).json({ error: 'You can’t answer your own post.' });
        if (await db.collection('bounty_answers').findOne({ bountyId: b.id, userId: me.id, 'track.id': track.id })) return res.status(400).json({ error: 'You already suggested that song.' });
        const answer = { id: newId(), bountyId: b.id, userId: me.id, username: me.username, track, note: String(body.note || '').slice(0, 200), picked: false, createdAt: now };
        await db.collection('bounty_answers').insertOne(answer);
        await db.collection('bounties').updateOne({ id: b.id }, { $inc: { answers: 1 } });
        await notify(db, b.userId, { type: 'bounty_answer', from: me, title: `${me.username} answered your post`, body: `${track.title} — ${track.artist}`, data: { bountyId: b.id }, push: false });
        const { _id, ...clean } = answer;
        return res.status(200).json({ answer: clean });
      }
      case 'bounty_pick': {
        const a = await db.collection('bounty_answers').findOne({ id: String(body.answerId || '') });
        const b = a ? await db.collection('bounties').findOne({ id: a.bountyId }) : null;
        if (!a || !b || b.userId !== me.id) return res.status(404).json({ error: 'Answer not found.' });
        // One pick per post, from someone who isn't trading points back and forth with you.
        if (b.pickedAnswer && b.pickedAnswer !== a.id) return res.status(400).json({ error: 'You already picked a song for this post.' });
        const first = await db.collection('bounty_answers').updateOne({ id: a.id, picked: { $ne: true } }, { $set: { picked: true } });
        if (first.modifiedCount) {
          await db.collection('bounties').updateOne({ id: b.id }, { $set: { pickedAnswer: a.id } });
          const lately = await db.collection('notifications').countDocuments({ userId: a.userId, fromUserId: me.id, type: 'bounty_pick', createdAt: { $gte: now - 7 * 86_400_000 } });
          if (lately < 3) await db.collection('users').updateOne({ id: a.userId }, { $inc: { bountyPoints: BOUNTY_POINTS } });
          await notify(db, a.userId, { type: 'bounty_pick', from: me, title: `${me.username} picked your song`, body: `+${BOUNTY_POINTS} points for ${a.track.title}`, data: { bountyId: b.id } });
        }
        return res.status(200).json({ ok: true });
      }
      case 'bounty_close': {
        await db.collection('bounties').updateOne({ id: String(body.bountyId || ''), userId: me.id }, { $set: { status: 'closed', closedAt: now } });
        return res.status(200).json({ ok: true });
      }
      case 'report': {
        // A post, an answer or a public playlist.
        const kind = ['bounty', 'answer', 'playlist'].includes(body.kind) ? body.kind : null;
        const id = String(body.id || '').slice(0, 40);
        const doc =
          kind === 'bounty' ? await db.collection('bounties').findOne({ id }) : kind === 'answer' ? await db.collection('bounty_answers').findOne({ id }) : kind === 'playlist' ? await db.collection('public_playlists').findOne({ publicId: id }, { projection: { ownerId: 1, name: 1, description: 1 } }) : null;
        if (!doc) return res.status(404).json({ error: 'That’s already gone.' });
        await db.collection('reports').insertOne({
          id: newId(),
          kind,
          contentId: id,
          quote: String(doc.text || doc.note || doc.track?.title || doc.name || '').slice(0, 300),
          reporterId: me.id,
          targetUserId: doc.userId || doc.ownerId,
          reason: String(body.reason || '').trim().slice(0, 500),
          status: 'open',
          createdAt: now,
        });
        return res.status(200).json({ ok: true });
      }
      default:
        return res.status(400).json({ error: 'Unknown action.' });
    }
  } catch {
    return res.status(500).json({ error: 'Community features are unavailable right now.' });
  }
}
