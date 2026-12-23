import { getDb } from '../lib/db.js';
import { enforceMinClientVersion, expiresIn, handleCorsAndMethod, readJsonBody } from '../lib/http.js';
import { checkRateLimit } from '../lib/rateLimit.js';
import { artistAffinity, cleanHook, HOOK_RANK, SIGNAL_KINDS } from '../lib/community.js';
import { authUser, bumpSync } from '../lib/social.js';

/*
 * Hooks: the best part of each song, and what each listener likes in the Hooks feed.
 *   GET ?ids=a,b,c             known hook times for these songs (shared by everyone)
 *   GET ?taste=1               your artist scores, songs you've seen, songs you kept
 *   POST { action: 'hook', trackId, startMs, endMs, source }   share a song's hook time
 *   POST { action: 'signals', items: [{ trackId, artist, kind }] }   skip/full/replay/keep/send
 */

let ready = null;
const ensureIndexes = (db) =>
  (ready ||= Promise.all([
    db.collection('hooks').createIndex({ trackId: 1 }, { unique: true }),
    db.collection('hook_signals').createIndex({ userId: 1, at: -1 }),
  ]).catch(() => {}));

const TRACK_ID = /^[A-Za-z0-9_-]{6,32}$/;

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'POST'])) return;
  if (enforceMinClientVersion(req, res)) return;
  if (checkRateLimit(req, res, 'hooks_api', 240, 60 * 1000)) return;
  try {
    const db = await getDb();
    void ensureIndexes(db);
    const me = await authUser(db, req, res);
    if (!me) return;
    res.setHeader('Cache-Control', 'no-store');
    const hooks = db.collection('hooks');
    const signals = db.collection('hook_signals');

    if (req.method === 'GET') {
      if (req.query?.ids) {
        const ids = String(req.query.ids).split(',').map((s) => s.trim()).filter((s) => TRACK_ID.test(s)).slice(0, 60);
        const docs = ids.length ? await hooks.find({ trackId: { $in: ids } }, { projection: { _id: 0 } }).toArray() : [];
        return res.status(200).json({ hooks: Object.fromEntries(docs.map((d) => [d.trackId, { startMs: d.startMs, endMs: d.endMs, source: d.source }])) });
      }
      const since = Number(req.query?.since) || 0;
      const wm = Number(me.sync?.hooks || 0);
      if (since > 0 && wm > 0 && wm <= since) {
        return res.status(200).json({ unchanged: true, syncTime: wm });
      }
      const recent = await signals.find({ userId: me.id }, { projection: { _id: 0, trackId: 1, artist: 1, kind: 1, at: 1 } }).sort({ at: -1 }).limit(1500).toArray();
      return res.status(200).json({
        artists: artistAffinity(recent),
        seen: Array.from(new Set(recent.map((s) => s.trackId))).slice(0, 500),
        kept: Array.from(new Set(recent.filter((s) => s.kind === 'keep').map((s) => s.trackId))).slice(0, 300),
        syncTime: wm || Date.now(),
      });
    }

    const body = await readJsonBody(req);
    if (body.action === 'hook') {
      const trackId = String(body.trackId || '');
      const h = cleanHook(body);
      if (!TRACK_ID.test(trackId) || !h) return res.status(400).json({ error: 'Invalid hook.' });
      const existing = await hooks.findOne({ trackId }, { projection: { _id: 0, source: 1 } });
      if (!existing || HOOK_RANK[h.source] > HOOK_RANK[existing.source]) {
        await hooks.updateOne({ trackId }, { $set: { trackId, ...h, updatedAt: Date.now() } }, { upsert: true });
      }
      return res.status(200).json({ ok: true });
    }
    if (body.action === 'signals') {
      const now = Date.now();
      const items = (Array.isArray(body.items) ? body.items : [])
        .slice(0, 50)
        .map((s) => ({ userId: me.id, trackId: String(s?.trackId || '').slice(0, 40), artist: String(s?.artist || '').slice(0, 120), kind: String(s?.kind || ''), at: now, expireAt: expiresIn(180) }))
        .filter((s) => TRACK_ID.test(s.trackId) && SIGNAL_KINDS.has(s.kind));
      if (items.length) {
        await signals.insertMany(items, { ordered: false });
        await bumpSync(db, me.id, 'hooks', now);
      }
      return res.status(200).json({ saved: items.length, syncTime: now });
    }
    return res.status(400).json({ error: 'Unknown action.' });
  } catch {
    return res.status(500).json({ error: 'Hooks are unavailable right now.' });
  }
}
