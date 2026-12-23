import crypto from 'node:crypto';
import { getDb } from '../../lib/db.js';
import { bearerToken, currentUser, verifyAuthToken } from '../../lib/auth.js';
import { SITE_URL, enforceMinClientVersion, handleCorsAndMethod, readJsonBody, sanitizeFiniteInt } from '../../lib/http.js';
import { checkRateLimit } from '../../lib/rateLimit.js';
import { contentKeyOf, ensureAiIndexes, escapeRegex, newPublicId, publicCopy, summary } from '../../lib/publicPlaylists.js';
import { notify } from '../../lib/notify.js';
import { detectRemix } from '../../lib/community.js';

/*
 * Shared playlist links (?code=) and public playlists:
 *   GET  ?public=1&q=&sort=steals|new   search public playlists
 *   GET  ?publicId=…                    one public playlist with its songs
 *   GET  ?mine=1                        which of my playlists are public (signed in)
 *   POST { action: 'publish', playlist }     make a playlist public (or refresh it)
 *   POST { action: 'unpublish', playlistId } make it private again
 *   POST { action: 'steal', publicId }       save it to your library; first steal per listener counts
 */

function sanitizeShareTrack(raw) {
  if (!raw || typeof raw !== 'object' || !raw.id || !raw.title) return null;
  return {
    id: String(raw.id).slice(0, 120),
    title: String(raw.title).slice(0, 180),
    artist: String(raw.artist || 'Unknown Artist').slice(0, 140),
    album: raw.album ? String(raw.album).slice(0, 160) : null,
    artworkUrl: typeof raw.artworkUrl === 'string' && /^https?:\/\//i.test(raw.artworkUrl) ? raw.artworkUrl.slice(0, 500) : null,
    durationMs: sanitizeFiniteInt(raw.durationMs, 0, 0, 86_400_000),
    sourceType: raw.sourceType === 'LOCAL' ? 'LOCAL' : 'STREAM',
    addedBy: typeof raw.addedBy === 'string' ? raw.addedBy.slice(0, 40) : undefined,
  };
}

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'POST', 'PUT'])) return;
  if (req.method !== 'GET' && enforceMinClientVersion(req, res)) return;
  if (req.method === 'GET' && checkRateLimit(req, res, 'share_read', 60, 60 * 1000)) return;
  if (req.method !== 'GET' && checkRateLimit(req, res, 'share_write', 30, 60 * 1000)) return;

  try {
    const db = await getDb();
    const shares = db.collection('shared_playlists');

    void ensureAiIndexes(db);
    const publicCol = db.collection('public_playlists');
    let claims0 = verifyAuthToken(bearerToken(req));

    if (req.method === 'GET' && req.query?.public) {
      const q = String(req.query?.q || '').trim().slice(0, 80);
      const filter = q ? { $or: [{ name: { $regex: escapeRegex(q), $options: 'i' } }, { ownerName: { $regex: escapeRegex(q), $options: 'i' } }, { 'tracks.artist': { $regex: escapeRegex(q), $options: 'i' } }] } : {};
      const sort = req.query?.sort === 'new' ? { updatedAt: -1 } : { steals: -1, updatedAt: -1 };
      const docs = await publicCol.find(filter, { projection: { _id: 0, tracks: 0 } }).sort(sort).limit(40).toArray();
      res.setHeader('Cache-Control', 'no-store');
      return res.status(200).json({ playlists: docs.map(summary) });
    }
    if (req.method === 'GET' && req.query?.publicId) {
      const doc = await publicCol.findOne({ publicId: String(req.query.publicId).slice(0, 20) }, { projection: { _id: 0 } });
      if (!doc) return res.status(404).json({ error: 'This playlist is no longer public.' });
      res.setHeader('Cache-Control', 'no-store');
      const remixList = doc.remixes
        ? (await publicCol.find({ 'remixOf.publicId': doc.publicId }, { projection: { _id: 0, tracks: 0 } }).sort({ steals: -1 }).limit(30).toArray()).map(summary)
        : [];
      return res.status(200).json({ ...summary(doc), tracks: doc.tracks || [], isMine: claims0?.sub === doc.ownerId, remixList });
    }
    if (req.method === 'GET' && req.query?.mine) {
      if (!claims0?.sub) return res.status(401).json({ error: 'Sign in first.' });
      const docs = await publicCol.find({ ownerId: claims0.sub }, { projection: { _id: 0, tracks: 0 } }).toArray();
      res.setHeader('Cache-Control', 'no-store');
      return res.status(200).json({ playlists: docs.map(summary) });
    }

    if (req.method === 'GET') {
      const code = String(req.query?.code || '').trim();
      if (!/^[a-fA-F0-9]{6,16}$/.test(code)) {
        return res.status(400).json({ error: 'Invalid share code query param.' });
      }
      const doc = await shares.findOne({ shareCode: code }, { projection: { _id: 0 } });
      if (!doc) {
        return res.status(404).json({ error: 'Shared playlist not found.' });
      }
      return res.status(200).json(doc);
    }

    const body = await readJsonBody(req);
    // Changing anything needs a sign-in that still works.
    const me = await currentUser(db, req, res);
    if (!me) return;
    claims0 = { sub: me.id };
    const claims = claims0;

    if (req.method === 'POST' && ['publish', 'unpublish', 'steal'].includes(body.action)) {
      if (!claims?.sub) return res.status(401).json({ error: 'Sign in first.' });
      const userId = claims.sub;
      if (body.action === 'publish') {
        const pl = body.playlist || {};
        const playlistId = String(pl.id || '').slice(0, 80);
        if (!playlistId) return res.status(400).json({ error: 'Which playlist?' });
        const copy = publicCopy(pl);
        if (!copy.tracks.length) return res.status(400).json({ error: 'Add some songs first. Songs from files on your device can’t be shared.' });
        const owner = await db.collection('users').findOne({ id: userId }, { projection: { username: 1 } });
        const existing = await publicCol.findOne({ ownerId: userId, playlistId }, { projection: { publicId: 1, remixOf: 1 } });
        // Mostly made of a playlist they stole? Then it's a remix of it, with credit.
        let remixOf = existing?.remixOf || null;
        if (!existing) {
          const stolen = await db.collection('playlist_steals').find({ userId }, { projection: { _id: 0, publicId: 1 } }).limit(100).toArray();
          if (stolen.length) {
            const sources = await publicCol.find({ publicId: { $in: stolen.map((x) => x.publicId) }, ownerId: { $ne: userId } }, { projection: { _id: 0, publicId: 1, name: 1, ownerName: 1, 'tracks.id': 1 } }).toArray();
            const found = detectRemix(copy.tracks, sources.map((x) => ({ publicId: x.publicId, trackIds: (x.tracks || []).map((t) => t.id) })));
            const src = sources.find((x) => x.publicId === found);
            if (src) {
              remixOf = { publicId: src.publicId, name: src.name, ownerName: src.ownerName };
              await publicCol.updateOne({ publicId: src.publicId }, { $inc: { remixes: 1 } });
            }
          }
        }
        const publicId = existing?.publicId || newPublicId();
        const now = Date.now();
        await publicCol.updateOne(
          { ownerId: userId, playlistId },
          {
            $set: { ...copy, contentKey: contentKeyOf(copy), remixOf, ownerName: String(owner?.username || 'Groove listener').slice(0, 40), updatedAt: now },
            $setOnInsert: { publicId, ownerId: userId, playlistId, steals: 0, createdAt: now },
          },
          { upsert: true }
        );
        const doc = await publicCol.findOne({ publicId }, { projection: { _id: 0, tracks: 0 } });
        return res.status(200).json(summary(doc));
      }
      if (body.action === 'unpublish') {
        await publicCol.deleteOne({ ownerId: userId, playlistId: String(body.playlistId || '').slice(0, 80) });
        return res.status(200).json({ unpublished: true });
      }
      // steal
      const publicId = String(body.publicId || '').slice(0, 20);
      const doc = await publicCol.findOne({ publicId }, { projection: { _id: 0 } });
      if (!doc) return res.status(404).json({ error: 'This playlist is no longer public.' });
      let counted = false;
      if (doc.ownerId !== userId) {
        const steals = db.collection('playlist_steals');
        const already = await steals.findOne({ publicId, userId }, { projection: { _id: 1 } });
        if (!already) {
          await steals.insertOne({ publicId, userId, ownerId: doc.ownerId, name: doc.name, at: Date.now() });
          await publicCol.updateOne({ publicId }, { $inc: { steals: 1 } });
          counted = true;
          const thief = await db.collection('users').findOne({ id: userId }, { projection: { _id: 0, id: 1, username: 1 } });
          await notify(db, doc.ownerId, {
            type: 'steal',
            from: thief,
            title: `${thief?.username || 'Someone'} stole “${doc.name}”`,
            body: `Stolen ${(doc.steals || 0) + 1} ${(doc.steals || 0) + 1 === 1 ? 'time' : 'times'} so far.`,
            data: { publicId },
            push: false,
          }).catch(() => {});
        }
      }
      return res.status(200).json({ ...summary({ ...doc, steals: (doc.steals || 0) + (counted ? 1 : 0) }), tracks: doc.tracks || [], counted });
    }

    if (req.method === 'PUT') {
      const code = String(body.code || '').trim();
      const track = sanitizeShareTrack(body.track);
      const contributor = me.username || 'A friend';
      if (!code || !track) {
        return res.status(400).json({ error: 'Share code and valid track are required.' });
      }
      const existing = await shares.findOne({ shareCode: code });
      if (!existing) {
        return res.status(404).json({ error: 'Shared playlist not found.' });
      }
      if (existing.collaborative === false) {
        return res.status(403).json({ error: 'This playlist is read-only.' });
      }

      const nextTracks = Array.isArray(existing.tracks) ? [...existing.tracks] : [];
      if (!nextTracks.some((t) => t.id === track.id)) {
        nextTracks.push({ ...track, addedBy: contributor });
      }
      const contributors = Array.from(new Set([...(existing.contributors || []), contributor])).slice(0, 25);

      await shares.updateOne(
        { shareCode: code },
        { $set: { tracks: nextTracks.slice(0, 250), contributors, updatedAt: Date.now() } }
      );
      const updated = await shares.findOne({ shareCode: code }, { projection: { _id: 0 } });
      return res.status(200).json(updated);
    }

    const name = String(body.name || '').trim();
    const rawTracks = Array.isArray(body.tracks) ? body.tracks : [];
    const tracks = rawTracks.slice(0, 200).map(sanitizeShareTrack).filter(Boolean);
    if (!name || tracks.length === 0) {
      return res.status(400).json({ error: 'Playlist name and at least one track are required.' });
    }

    const shareCode = crypto.randomBytes(6).toString('hex');
    const ownerName = String(me.username || 'Groove listener').slice(0, 40);
    const artworkUrl =
      typeof body.artworkUrl === 'string' && /^https?:\/\//i.test(body.artworkUrl)
        ? body.artworkUrl.slice(0, 500)
        : null;
    const doc = {
      shareCode,
      ownerUserId: me.id,
      ownerName,
      collaborative: body.collaborative !== false,
      contributors: [ownerName],
      name: name.slice(0, 100),
      description: typeof body.description === 'string' ? body.description.slice(0, 250) : null,
      artworkUrl,
      tracks,
      createdAt: Date.now(),
      updatedAt: Date.now(),
    };

    await shares.insertOne(doc);
    return res.status(201).json({
      shareCode,
      shareUrl: `${SITE_URL}/shared/?code=${shareCode}`,
      playlist: doc,
    });
  } catch (err) {
    const status = err?.status === 400 ? 400 : 500;
    return res.status(status).json({ error: status === 400 ? err.message : 'Share playlist failed.' });
  }
}
