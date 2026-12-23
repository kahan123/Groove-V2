// COPIED from backend/lib/notify.js by backend/scripts/sync-services.mjs. Edit the original.
/*
 * The notifications bell: friend and Blend requests, steals of your playlists, snatches, and
 * accepted Blends. Each one is stored for the bell and, when it matters, pushed to Android.
 */
import { sendPush } from './push.js';
import { expiresIn } from './http.js';
import { bumpSync, newId } from './social.js';

export async function notify(db, userId, { type, from = null, title, body = '', data = {}, push = true }) {
  const now = Date.now();
  const doc = {
    id: newId(),
    userId,
    type,
    fromUserId: from?.id || null,
    fromName: from?.username || null,
    title: String(title || '').slice(0, 140),
    body: String(body || '').slice(0, 240),
    data,
    createdAt: now,
    readAt: null,
    expireAt: expiresIn(120),
  };
  await db.collection('notifications').insertOne(doc);
  await bumpSync(db, userId, 'notices', now);
  // Keep the newest 200 per person.
  const old = Math.random() > 0.1 ? [] : await db.collection('notifications').find({ userId }).sort({ createdAt: -1 }).skip(200).project({ _id: 1 }).toArray();
  if (old.length) await db.collection('notifications').deleteMany({ _id: { $in: old.map((o) => o._id) } });
  if (push) await sendPush(db, userId, { title: doc.title, body: doc.body, data: { type, ...data }, tag: type });
  return doc;
}
