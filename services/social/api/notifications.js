import { getDb } from '../lib/db.js';
import { enforceMinClientVersion, handleCorsAndMethod, readJsonBody } from '../lib/http.js';
import { checkRateLimit } from '../lib/rateLimit.js';
import { authUser, bumpSync, ensureSocialIndexes, loadBadges } from '../lib/social.js';

/*
 * The bell.
 *   GET                                  newest notifications + unread counts
 *   POST { action: 'read', ids? }        mark some (or all) as read
 *   POST { action: 'register', token, platform }   this device can receive instant push
 *   POST { action: 'unregister', token }
 */
export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'POST'])) return;
  if (enforceMinClientVersion(req, res)) return;
  if (checkRateLimit(req, res, 'notifications_api', 120, 60 * 1000)) return;
  try {
    const db = await getDb();
    void ensureSocialIndexes(db);
    const me = await authUser(db, req, res);
    if (!me) return;
    res.setHeader('Cache-Control', 'no-store');
    const col = db.collection('notifications');

    if (req.method === 'GET') {
      const serverTime = Date.now();
      const since = Number(req.query?.since) || 0;
      const wm = Number(me.sync?.notices || 0);
      if (since > 0 && wm > 0 && wm <= since) {
        const b = await loadBadges(db, me.id);
        return res.status(200).json({ unchanged: true, unread: b.notifications, messagesUnread: b.messages, syncTime: wm });
      }
      const [items, b] = await Promise.all([
        col.find({ userId: me.id }, { projection: { _id: 0, userId: 0 } }).sort({ createdAt: -1 }).limit(50).toArray(),
        loadBadges(db, me.id),
      ]);
      return res.status(200).json({ items, unread: b.notifications, messagesUnread: b.messages, syncTime: wm || serverTime });
    }

    const body = await readJsonBody(req);
    if (body.action === 'read') {
      const now = Date.now();
      const ids = Array.isArray(body.ids) ? body.ids.map(String).slice(0, 100) : null;
      await col.updateMany({ userId: me.id, readAt: null, ...(ids ? { id: { $in: ids } } : {}) }, { $set: { readAt: now } });
      await bumpSync(db, me.id, 'notices', now);
      return res.status(200).json({ ok: true, syncTime: now });
    }
    if (body.action === 'register') {
      const token = String(body.token || '').trim();
      if (token.length < 20 || token.length > 4096) return res.status(400).json({ error: 'Invalid push token.' });
      await db
        .collection('push_tokens')
        .updateOne({ token }, { $set: { token, userId: me.id, platform: String(body.platform || 'android').slice(0, 20), updatedAt: Date.now() } }, { upsert: true });
      return res.status(200).json({ ok: true });
    }
    if (body.action === 'unregister') {
      await db.collection('push_tokens').deleteOne({ token: String(body.token || ''), userId: me.id });
      return res.status(200).json({ ok: true });
    }
    return res.status(400).json({ error: 'Unknown action.' });
  } catch {
    return res.status(500).json({ error: 'Notifications are unavailable right now.' });
  }
}
