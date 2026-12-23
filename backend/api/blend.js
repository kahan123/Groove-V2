import { getDb } from '../lib/db.js';
import { currentUser } from '../lib/auth.js';
import { enforceMinClientVersion, handleCorsAndMethod, readJsonBody } from '../lib/http.js';
import { checkRateLimit } from '../lib/rateLimit.js';
import { computeBlend, computeGroupBlend, freshBlend } from '../lib/blendCore.js';
import { notify } from '../lib/notify.js';
import { friendIds, newId, privacyOf, publicUser, relation, usersById } from '../lib/social.js';

/*
 * Blend: a playlist from more than one person's taste. Nobody's songs are used without their yes.
 *   GET  ?list=1                              your Blends, for two and for groups
 *   GET  ?id=…                                one Blend with its songs (mixed again every week)
 *   POST { friendIdentifier }                 a quick Blend with a friend who shares their listening
 *   POST { action: 'group', name, userIds }   start a group Blend; everyone is asked first
 *   POST { action: 'join' | 'leave', id }     answer a group Blend, or leave any Blend
 */
const MAX_GROUP = 8;

const view = (b, people, me) => ({
  id: b.id,
  name: b.name,
  isGroup: !!b.group,
  matchPercent: b.matchPercent || 0,
  sharedArtists: b.sharedArtists || [],
  trackCount: (b.tracks || []).length,
  previewArt: Array.from(new Set((b.tracks || []).map((t) => t.artworkUrl).filter(Boolean))).slice(0, 4),
  people: (b.members || b.users).map((id) => people.get(id)).filter(Boolean).map(publicUser),
  waiting: (b.invited || []).map((id) => people.get(id)).filter(Boolean).map(publicUser),
  joined: (b.members || b.users).includes(me),
  refreshedAt: b.refreshedAt || b.createdAt,
  createdAt: b.createdAt,
});

async function remix(db, blend, now) {
  const docs = [...(await usersById(db, blend.members)).values()];
  const r = docs.length > 1 ? await computeGroupBlend(db, docs) : { matchPercent: 0, sharedArtists: [], tracks: [] };
  const patch = { matchPercent: r.matchPercent, sharedArtists: r.sharedArtists, tracks: r.tracks, refreshedAt: now };
  await db.collection('blends').updateOne({ id: blend.id }, { $set: patch });
  return { ...blend, ...patch };
}

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'POST'])) return;
  if (enforceMinClientVersion(req, res)) return;
  if (checkRateLimit(req, res, 'blend_api', 40, 60 * 1000)) return;

  try {
    const db = await getDb();
    const me = await currentUser(db, req, res);
    if (!me) return;
    res.setHeader('Cache-Control', 'no-store');
    const blends = db.collection('blends');
    const now = Date.now();

    if (req.method === 'GET') {
      if (req.query?.id) {
        const b = await blends.findOne({ id: String(req.query.id), users: me.id }, { projection: { _id: 0 } });
        if (!b) return res.status(404).json({ error: 'That Blend is gone.' });
        const joined = (b.members || b.users).includes(me.id);
        const fresh = joined ? await freshBlend(db, b, now) : b;
        return res.status(200).json({ ...view(fresh, await usersById(db, b.users), me.id), tracks: joined ? fresh.tracks || [] : [] });
      }
      const docs = await blends.find({ users: me.id }, { projection: { _id: 0 } }).sort({ createdAt: -1 }).limit(60).toArray();
      // One per pair: the newest.
      const seen = new Set();
      const list = docs.filter((b) => b.group || (!seen.has(b.pair) && seen.add(b.pair)));
      const people = await usersById(db, list.flatMap((b) => b.users));
      return res.status(200).json({ blends: list.map((b) => view(b, people, me.id)) });
    }

    const body = await readJsonBody(req);
    if (body.action === 'group') {
      const friends = new Set(await friendIds(db, me.id));
      const ids = Array.from(new Set((Array.isArray(body.userIds) ? body.userIds : []).map(String))).filter((id) => friends.has(id)).slice(0, MAX_GROUP - 1);
      if (ids.length < 2) return res.status(400).json({ error: 'Pick at least two friends.' });
      const name = String(body.name || '').replace(/\s+/g, ' ').trim().slice(0, 60) || `${me.username} and friends`;
      const blend = { id: newId(), group: true, name, requester: me.id, users: [me.id, ...ids], members: [me.id], invited: ids, matchPercent: 0, sharedArtists: [], tracks: [], createdAt: now, refreshedAt: now };
      await blends.insertOne({ ...blend });
      for (const id of ids) {
        await notify(db, id, { type: 'blend_group', from: me, title: `${me.username} wants you in a Blend`, body: `“${name}”. Join to add your songs.`, data: { blendId: blend.id, userId: me.id } });
      }
      return res.status(200).json({ ...view(blend, await usersById(db, blend.users), me.id), tracks: [] });
    }
    if (body.action === 'join' || body.action === 'leave') {
      const b = await blends.findOne({ id: String(body.id || ''), users: me.id }, { projection: { _id: 0 } });
      if (!b) return res.status(404).json({ error: 'That Blend is gone.' });
      if (body.action === 'leave') {
        const users = b.users.filter((u) => u !== me.id);
        if (!b.group || users.length < 2) {
          await blends.deleteMany(b.group ? { id: b.id } : { pair: b.pair });
          return res.status(200).json({ left: true });
        }
        const next = { ...b, users, members: b.members.filter((u) => u !== me.id), invited: b.invited.filter((u) => u !== me.id) };
        await blends.updateOne({ id: b.id }, { $set: { users: next.users, members: next.members, invited: next.invited } });
        await remix(db, next, now);
        return res.status(200).json({ left: true });
      }
      if (!b.group || b.members.includes(me.id)) return res.status(200).json(view(b, await usersById(db, b.users), me.id));
      const next = { ...b, members: [...b.members, me.id], invited: b.invited.filter((u) => u !== me.id) };
      await blends.updateOne({ id: b.id }, { $addToSet: { members: me.id }, $pull: { invited: me.id } });
      const mixed = await remix(db, next, now);
      if (b.requester !== me.id) await notify(db, b.requester, { type: 'blend_joined', from: me, title: `${me.username} joined “${b.name}”`, data: { blendId: b.id, userId: me.id }, push: false });
      return res.status(200).json({ ...view(mixed, await usersById(db, b.users), me.id), tracks: mixed.tracks });
    }

    // A quick Blend with one friend.
    const q = String(body.friendIdentifier || body.userId || '').trim().replace(/^@/, '');
    if (!q || q.length > 160) return res.status(400).json({ error: 'Which friend?' });
    const lower = q.toLowerCase();
    const found = await db.collection('users').find({ id: { $ne: me.id }, $or: [{ id: q }, { emailLower: lower }, { usernameLower: lower }] }, { projection: { _id: 0, id: 1, username: 1, privacy: 1 } }).limit(20).toArray();
    let friend = null;
    for (const u of found) if ((await relation(db, me.id, u.id)) === 'friends') friend = u;
    // The same answer whether they're on Groove or not, so this can't be used to look people up.
    if (!friend) return res.status(404).json({ error: 'You can Blend with friends. Add them as a friend first.' });
    if (!privacyOf(friend).showListening) return res.status(403).json({ error: `${friend.username} keeps their listening private. Send them a Blend request instead.` });
    return res.status(200).json(await computeBlend(db, me, friend));
  } catch (err) {
    const status = err?.status === 400 ? 400 : 500;
    return res.status(status).json({ error: status === 400 ? err.message : 'Blend isn’t working right now.' });
  }
}
