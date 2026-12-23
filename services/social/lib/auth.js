// COPIED from backend/lib/auth.js by backend/scripts/sync-services.mjs. Edit the original.
import crypto from 'node:crypto';
import { readDeviceId } from './http.js';
import { mergeVaultDocuments } from './vaultMerge.js';

/*
 * A sign-in lasts 180 days from its last renewal, and the server hands out a fresh one while the app
 * is in use (see currentUser), so nobody who uses Groove is ever signed out by the clock. Sign-ins
 * made before this said 30 days; they are honoured for the full time too.
 */
const TOKEN_TTL_SEC = 60 * 60 * 24 * 180;
const RENEW_AFTER_SEC = 60 * 60 * 24 * 3;

export function getJwtSecret() {
  const secret = process.env.JWT_SECRET;
  if (!secret || secret.length < 16) {
    throw new Error('JWT_SECRET environment variable is not configured.');
  }
  return secret;
}

export function hashPassword(password) {
  const salt = crypto.randomBytes(16).toString('hex');
  const derived = crypto.scryptSync(password, salt, 64).toString('hex');
  return `${salt}:${derived}`;
}

export function verifyPassword(password, storedHash) {
  if (!password || typeof password !== 'string' || password.length > 128) return false;
  if (!storedHash || !storedHash.includes(':')) return false;
  const [salt, keyHex] = storedHash.split(':');
  if (!salt || !keyHex) return false;
  const derived = crypto.scryptSync(password, salt, 64);
  const expected = Buffer.from(keyHex, 'hex');
  if (derived.length !== expected.length) return false;
  return crypto.timingSafeEqual(derived, expected);
}

function base64UrlEncode(input) {
  return Buffer.from(input)
    .toString('base64')
    .replace(/=/g, '')
    .replace(/\+/g, '-')
    .replace(/\//g, '_');
}

function base64UrlDecode(str) {
  const pad = str.length % 4 === 0 ? '' : '='.repeat(4 - (str.length % 4));
  const b64 = str.replace(/-/g, '+').replace(/_/g, '/') + pad;
  return Buffer.from(b64, 'base64').toString('utf8');
}

export function signAuthToken(user) {
  const nowSec = Math.floor(Date.now() / 1000);
  const header = base64UrlEncode(JSON.stringify({ alg: 'HS256', typ: 'JWT' }));
  const payload = base64UrlEncode(
    JSON.stringify({
      sub: user.id,
      email: user.email,
      tv: Number(user.tokenVersion ?? 1),
      iat: nowSec,
      exp: nowSec + TOKEN_TTL_SEC,
    })
  );
  const signature = crypto
    .createHmac('sha256', getJwtSecret())
    .update(`${header}.${payload}`)
    .digest('base64url');
  return `${header}.${payload}.${signature}`;
}

export function verifyAuthToken(token) {
  if (typeof token !== 'string' || !token) return null;
  const parts = token.split('.');
  if (parts.length !== 3) return null;
  const [header, payload, signature] = parts;
  if (!header || !payload || !signature) return null;

  let headerJson;
  let decoded;
  try {
    headerJson = JSON.parse(base64UrlDecode(header));
    if (headerJson?.alg !== 'HS256') return null;

    const expected = crypto
      .createHmac('sha256', getJwtSecret())
      .update(`${header}.${payload}`)
      .digest('base64url');
    const sigBuf = Buffer.from(signature);
    const expBuf = Buffer.from(expected);
    if (sigBuf.length !== expBuf.length || !crypto.timingSafeEqual(sigBuf, expBuf)) {
      return null;
    }
    decoded = JSON.parse(base64UrlDecode(payload));
  } catch {
    return null;
  }

  const nowSec = Math.floor(Date.now() / 1000);
  if (!decoded || typeof decoded !== 'object' || !decoded.sub) return null;
  const exp = Number(decoded.exp);
  if (!Number.isFinite(exp)) return null;
  const issued = Number(decoded.iat);
  const until = Number.isFinite(issued) && issued > 0 ? Math.max(exp, issued + TOKEN_TTL_SEC) : exp;
  if (until < nowSec) return null;
  return decoded;
}

export function isTokenVersionValid(userDoc, claims) {
  if (!userDoc || !claims) return false;
  if (claims.tv == null) return true;
  return Number(userDoc.tokenVersion ?? 1) === Number(claims.tv);
}

export function bearerToken(req) {
  const header = String(req.headers?.authorization || '');
  return header.startsWith('Bearer ') ? header.slice(7).trim() : '';
}

/** Hands the app a fresh sign-in when the one it used is a few days old. */
export function renewIfOld(res, user, claims) {
  const issued = Number(claims?.iat);
  if (!Number.isFinite(issued) || Math.floor(Date.now() / 1000) - issued < RENEW_AFTER_SEC) return;
  try {
    res.setHeader('X-Groove-Token', signAuthToken(user));
  } catch {
    /* no signing secret here (the social service): the main API renews it */
  }
}

/**
 * The signed-in listener's record, checked against the database: a deleted account, a changed
 * password or a ban ends the sign-in everywhere at once. Answers 401/403 itself and returns null.
 */
export async function currentUser(db, req, res) {
  const token = bearerToken(req);
  const claims = verifyAuthToken(token);
  if (!claims?.sub) {
    res.status(401).json({ error: 'Please sign in again.', reason: token ? 'invalid' : 'missing' });
    return null;
  }
  const user = await db.collection('users').findOne({ id: claims.sub }, { projection: { _id: 0, passwordHash: 0 } });
  if (!user || !isTokenVersionValid(user, claims)) {
    res.status(401).json({ error: 'Your sign-in has ended. Please sign in again.', reason: 'ended' });
    return null;
  }
  if (user.banned) {
    res.status(403).json({ error: 'This account has been suspended.', reason: 'banned' });
    return null;
  }
  renewIfOld(res, user, claims);
  return user;
}

export function requireAuth(req, res) {
  const token = bearerToken(req) || null;
  const claims = verifyAuthToken(token);
  if (!claims || !claims.sub) {
    // reason helps tell a missing sign-in (nothing sent) from one this server can't verify.
    res.status(401).json({ error: 'Unauthorized. Valid Bearer token required.', reason: token ? 'invalid' : 'missing' });
    return null;
  }
  return claims;
}

/**
 * Resolves either an authenticated account (`userId`) or an anonymous device install
 * (`actorId = device:<deviceId>`) so pre-login device actions stay scoped safely to that device.
 * A sign-in that no longer works is answered with 401, never treated as an anonymous device: that
 * looked like a working app with an empty library.
 */
export async function resolveActor(db, req, res, body = null) {
  const deviceId = readDeviceId(req, body);
  if (bearerToken(req)) {
    const user = await currentUser(db, req, res);
    return user ? { actorId: user.id, userId: user.id, user, deviceId, isAuthenticated: true } : null;
  }
  if (deviceId) {
    return {
      actorId: `device:${deviceId}`,
      userId: null,
      deviceId,
      isAuthenticated: false,
    };
  }
  res.status(401).json({ error: 'Authentication or X-Groove-Device-Id header is required.' });
  return null;
}

/**
 * Migrates any pre-login device-scoped telemetry, searches, play history, and vault items
 * into the user's authenticated account cleanly on register or login.
 */
export async function claimDeviceTelemetryToUser(db, deviceId, userId) {
  if (!deviceId || !userId) return;
  const guestActorId = `device:${deviceId}`;

  await Promise.allSettled([
    db.collection('play_history').updateMany(
      { userId: guestActorId },
      { $set: { userId, claimedFromDeviceId: deviceId } }
    ),
    (async () => {
      const guestEvents = await db
        .collection('user_activity_events')
        .find({ userId: guestActorId })
        .toArray();
      if (guestEvents.length > 0) {
        const ops = guestEvents.map((ev) => {
          const { _id, ...cleanEv } = ev;
          return {
            updateOne: {
              filter: { userId, eventId: ev.eventId },
              update: {
                $setOnInsert: {
                  ...cleanEv,
                  userId,
                  claimedFromDeviceId: deviceId,
                },
              },
              upsert: true,
            },
          };
        });
        await db.collection('user_activity_events').bulkWrite(ops, { ordered: false }).catch((err) => {
          if (err?.code !== 11000 && !err?.writeErrors) throw err;
        });
        await db.collection('user_activity_events').deleteMany({ userId: guestActorId });
      }
    })(),
    (async () => {
      const guestSearches = await db
        .collection('search_history')
        .find({ userId: guestActorId })
        .toArray();
      if (guestSearches.length > 0) {
        const ops = guestSearches.map((s) => ({
          updateOne: {
            filter: { userId, query: s.query },
            update: { $max: { searchedAt: s.searchedAt || Date.now() }, $setOnInsert: { userId, query: s.query } },
            upsert: true,
          },
        }));
        await db.collection('search_history').bulkWrite(ops, { ordered: false }).catch((err) => {
          if (err?.code !== 11000 && !err?.writeErrors) throw err;
        });
        await db.collection('search_history').deleteMany({ userId: guestActorId });
      }
    })(),
    (async () => {
      const vaults = db.collection('cloud_vaults');
      const guestVault = await vaults.findOne({ userId: guestActorId });
      if (!guestVault) return;
      const userVault = await vaults.findOne({ userId });
      const { _id, ...cleanGuestVault } = guestVault;
      const merged = mergeVaultDocuments(
        userVault || { userId, playlists: [], likedTracks: [], dislikedTracks: [] },
        { ...cleanGuestVault, userId },
        Date.now()
      );
      delete merged._id;
      merged.userId = userId;
      await vaults.updateOne({ userId }, { $set: merged }, { upsert: true });
      await vaults.deleteOne({ userId: guestActorId });
    })(),
  ]);
}
