import { getDb } from '../lib/db.js';
import { enforceMinClientVersion, handleCorsAndMethod, readJsonBody } from '../lib/http.js';
import { checkRateLimit } from '../lib/rateLimit.js';
import { cleanArtwork } from '../lib/publicPlaylists.js';
import { authUser, bumpSync, privacyOf, relation } from '../lib/social.js';

/*
 * Following artists.
 *   GET                       the artists you follow (newest first)
 *   GET ?artistId=…           whether you follow them, and how many Groove listeners do
 *   GET ?userId=…             artists someone follows (yours, or a friend's if they share listening)
 *   POST { action: 'follow' | 'unfollow', artist: { id, name, artworkUrl } }
 */

let ready = null;
const ensureIndexes = (db) =>
  (ready ||= Promise.all([
    db.collection('artist_follows').createIndex({ userId: 1, artistId: 1 }, { unique: true }),
    db.collection('artist_follows').createIndex({ userId: 1, followedAt: -1 }),
    db.collection('artist_follows').createIndex({ artistId: 1 }),
  ]).catch(() => {}));

export function cleanArtist(a) {
  const id = String(a?.id || '').trim().slice(0, 80);
  const name = String(a?.name || '').replace(/\s+/g, ' ').trim().slice(0, 120);
  if (!/^[A-Za-z0-9_-]{6,80}$/.test(id) || !name) return null;
  return { id, name, artworkUrl: cleanArtwork(a?.artworkUrl) };
}

const view = (f) => ({ id: f.artistId, name: f.name, artworkUrl: f.artworkUrl || null, followedAt: f.followedAt });

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'POST'])) return;
  if (enforceMinClientVersion(req, res)) return;
  if (checkRateLimit(req, res, 'artists_api', 120, 60 * 1000)) return;
  try {
    const db = await getDb();
    void ensureIndexes(db);
    const me = await authUser(db, req, res);
    if (!me) return;
    res.setHeader('Cache-Control', 'no-store');
    const col = db.collection('artist_follows');

    if (req.method === 'GET') {
      if (req.query?.artistId) {
        const artistId = String(req.query.artistId).slice(0, 80);
        const [mine, followers] = await Promise.all([col.findOne({ userId: me.id, artistId }, { projection: { _id: 1 } }), col.countDocuments({ artistId })]);
        return res.status(200).json({ following: !!mine, followers });
      }
      let userId = me.id;
      if (req.query?.userId && String(req.query.userId) !== me.id) {
        const other = await db.collection('users').findOne({ id: String(req.query.userId) }, { projection: { _id: 0, id: 1, privacy: 1 } });
        const rel = other ? await relation(db, me.id, other.id) : 'none';
        if (!other || rel !== 'friends' || !privacyOf(other).showListening) return res.status(200).json({ artists: [], hidden: true });
        userId = other.id;
      }
      if (userId === me.id) {
        const since = Number(req.query?.since) || 0;
        const wm = Number(me.sync?.artists || 0);
        if (since > 0 && wm > 0 && wm <= since) {
          return res.status(200).json({ unchanged: true, syncTime: wm });
        }
      }
      const docs = await col.find({ userId }, { projection: { _id: 0 } }).sort({ followedAt: -1 }).limit(200).toArray();
      return res.status(200).json({ artists: docs.map(view), syncTime: userId === me.id ? Number(me.sync?.artists || Date.now()) : undefined });
    }

    const body = await readJsonBody(req);
    const artist = cleanArtist(body.artist);
    if (!artist) return res.status(400).json({ error: 'Which artist?' });
    const now = Date.now();
    if (body.action === 'unfollow') {
      await col.deleteOne({ userId: me.id, artistId: artist.id });
    } else {
      if ((await col.countDocuments({ userId: me.id })) >= 500) return res.status(400).json({ error: 'You follow 500 artists already.' });
      await col.updateOne(
        { userId: me.id, artistId: artist.id },
        { $set: { name: artist.name, artworkUrl: artist.artworkUrl }, $setOnInsert: { userId: me.id, artistId: artist.id, followedAt: now } },
        { upsert: true }
      );
    }
    await bumpSync(db, me.id, 'artists', now);
    return res.status(200).json({ following: body.action !== 'unfollow', followers: await col.countDocuments({ artistId: artist.id }), syncTime: now });
  } catch {
    return res.status(500).json({ error: 'Following is unavailable right now.' });
  }
}
