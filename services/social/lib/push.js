// COPIED from backend/lib/push.js by backend/scripts/sync-services.mjs. Edit the original.
/*
 * Instant push to Android through Firebase Cloud Messaging (HTTP v1).
 *
 * Needs FIREBASE_SERVICE_ACCOUNT (the service account JSON from Firebase → Project settings →
 * Service accounts) as an environment variable. Without it, push quietly does nothing and the
 * apps still pick messages up when they check in.
 *
 * Messages are data-only, so the app decides how each notification looks and where a tap goes.
 */
import crypto from 'node:crypto';

let cached = { token: null, exp: 0 };

function serviceAccount(env = process.env) {
  try {
    const sa = JSON.parse(env.FIREBASE_SERVICE_ACCOUNT || '');
    return sa?.client_email && sa?.private_key && sa?.project_id ? sa : null;
  } catch {
    return null;
  }
}

export const pushConfigured = (env = process.env) => !!serviceAccount(env);

const b64url = (buf) => Buffer.from(buf).toString('base64').replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_');

/** A signed JWT exchanged for a short-lived Google access token. */
export function serviceAccountJwt(sa, nowSec = Math.floor(Date.now() / 1000)) {
  const header = b64url(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
  const claim = b64url(
    JSON.stringify({
      iss: sa.client_email,
      scope: 'https://www.googleapis.com/auth/firebase.messaging',
      aud: 'https://oauth2.googleapis.com/token',
      iat: nowSec,
      exp: nowSec + 3600,
    })
  );
  const sig = crypto.sign('RSA-SHA256', Buffer.from(`${header}.${claim}`), sa.private_key);
  return `${header}.${claim}.${b64url(sig)}`;
}

async function accessToken(sa, fetchImpl) {
  if (cached.token && cached.exp > Date.now() + 60_000) return cached.token;
  const res = await fetchImpl('https://oauth2.googleapis.com/token', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: serviceAccountJwt(sa) }),
  });
  const js = await res.json();
  if (!js.access_token) throw new Error('Firebase sign-in failed');
  cached = { token: js.access_token, exp: Date.now() + Number(js.expires_in || 3600) * 1000 };
  return cached.token;
}

/** Sends to all of a user's devices; drops tokens Firebase says are gone. Never throws. */
export async function sendPush(db, userId, { title, body, data = {}, tag = null }, { env = process.env, fetchImpl = globalThis.fetch } = {}) {
  try {
    const sa = serviceAccount(env);
    if (!sa) return 0;
    const tokens = await db.collection('push_tokens').find({ userId }, { projection: { _id: 0, token: 1 } }).limit(10).toArray();
    if (!tokens.length) return 0;
    const at = await accessToken(sa, fetchImpl);
    const payload = Object.fromEntries(Object.entries({ title, body, ...data }).map(([k, v]) => [k, String(v ?? '')]));
    let sent = 0;
    for (const { token } of tokens) {
      const res = await fetchImpl(`https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${at}`, 'Content-Type': 'application/json' },
        body: JSON.stringify({ message: { token, data: payload, android: { priority: 'high', ...(tag ? { collapse_key: String(tag).slice(0, 60) } : {}) } } }),
      });
      if (res.ok) sent++;
      else {
        const err = JSON.stringify(await res.json().catch(() => ({})));
        if (res.status === 404 || /UNREGISTERED|registration-token-not-registered/i.test(err)) {
          await db.collection('push_tokens').deleteOne({ token });
        }
      }
    }
    return sent;
  } catch {
    return 0;
  }
}

/** For tests. */
export function _resetPushCache() {
  cached = { token: null, exp: 0 };
}
