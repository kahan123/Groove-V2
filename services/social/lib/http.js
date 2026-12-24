// COPIED from backend/lib/http.js by backend/scripts/sync-services.mjs. Edit the original.
import { newerSetting, RELEASE } from './release.js';
// Oldest app build allowed to sign in and sync. v4.4.0 = versionCode 16.
export const MIN_CLIENT_VERSION_CODE = Number(process.env.MIN_CLIENT_VERSION_CODE || 16);
export const LATEST_VERSION_NAME = newerSetting(process.env.LATEST_VERSION_CODE, process.env.LATEST_VERSION_NAME) || RELEASE.name;
/** Where Groove's website lives. Set SITE_URL if it ever moves; share links follow it. */
export const SITE_URL = String(process.env.SITE_URL || 'https://groove-studio-app.vercel.app').replace(/\/+$/, '');
export const LATEST_WEBSITE_URL = `${SITE_URL}/#download`;
export const LATEST_ANDROID_WEBSITE_URL = LATEST_WEBSITE_URL;

const DAY_MS = 86_400_000;
/** A date for the database to delete a record on (collections with an `expireAt` index). */
export const expiresIn = (days) => new Date(Date.now() + days * DAY_MS);

export function getAdminEmails() {
  return String(process.env.ADMIN_EMAILS || '')
    .split(',')
    .map((s) => s.trim().toLowerCase())
    .filter(Boolean);
}

export function isAdminEmail(email) {
  const normalized = String(email || '').trim().toLowerCase();
  if (!normalized) return false;
  return getAdminEmails().includes(normalized);
}

/**
 * Admins are the addresses in ADMIN_EMAILS, and only once the address is confirmed: by Google
 * sign-in, a password reset, or the code from "Confirm your email". Otherwise anyone could register
 * an admin's address before they do.
 */
export function isAdminUser(user) {
  return isAdminEmail(user?.email) && user?.emailVerified === true;
}

export function isAllowedOrigin(origin) {
  if (!origin || typeof origin !== 'string') return false;
  try {
    const url = new URL(origin);
    const host = url.hostname.toLowerCase();
    if (
      host === 'groove-studio-app.vercel.app' ||
      host === 'groove-core-api.vercel.app' ||
      host === 'groove-music-studio.vercel.app' ||
      host === 'groove-v3-api.vercel.app' ||
      host === 'groove-apk.vercel.app'
    ) {
      return url.protocol === 'https:';
    }
    if (host === 'localhost' || host === '127.0.0.1') {
      const port = url.port ? Number(url.port) : (url.protocol === 'https:' ? 443 : 80);
      const validPort = Number.isInteger(port) && port >= 1 && port <= 65535;
      return validPort && (url.protocol === 'http:' || url.protocol === 'https:');
    }
  } catch {
    return false;
  }
  const extra = String(process.env.ALLOWED_ORIGINS || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);
  return extra.includes(origin);
}

export function handleCorsAndMethod(req, res, allowedMethods) {
  const origin = req.headers?.origin;
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('Referrer-Policy', 'no-referrer');
  res.setHeader('X-Frame-Options', 'DENY');
  res.setHeader('Vary', 'Origin');

  if (origin) {
    if (!isAllowedOrigin(origin)) {
      if (req.method === 'OPTIONS') {
        res.status(403).end();
        return true;
      }
      res.status(403).json({ error: 'Origin not allowed.' });
      return true;
    }
    res.setHeader('Access-Control-Allow-Origin', origin);
    res.setHeader('Access-Control-Allow-Methods', `${allowedMethods.join(',')},OPTIONS`);
    res.setHeader(
      'Access-Control-Allow-Headers',
      'Content-Type, Authorization, X-Groove-Version-Code, X-Groove-Version-Name, X-Groove-Device-Id, X-Groove-Platform, X-Jam-Host-Key'
    );
  }

  if (req.method === 'OPTIONS') {
    res.status(204).end();
    return true;
  }
  if (!allowedMethods.includes(req.method)) {
    res.status(405).json({ error: `Method ${req.method} not allowed` });
    return true;
  }
  return false;
}

export function detectClientPlatform(req) {
  const q = String(req.query?.platform || req.headers?.['x-groove-platform'] || '').trim().toLowerCase();
  if (q === 'windows' || q === 'win' || q === 'desktop') return 'windows';
  if (q === 'android') return 'android';
  const vName = String(req.headers?.['x-groove-version-name'] || '').toLowerCase();
  if (vName.includes('-win')) return 'windows';
  return 'android';
}

export function enforceMinClientVersion(req, res) {
  const clientCode = Number(req.headers?.['x-groove-version-code'] || 0);
  if (!Number.isFinite(clientCode) || clientCode < MIN_CLIENT_VERSION_CODE) {
    const platform = detectClientPlatform(req);
    const siteUrl = platform === 'android' ? LATEST_ANDROID_WEBSITE_URL : LATEST_WEBSITE_URL;
    res.status(426).json({
      error: `Update required. Download Groove v${LATEST_VERSION_NAME} at ${siteUrl}`,
      updateRequired: true,
      mandatory: true,
      minVersionCode: MIN_CLIENT_VERSION_CODE,
      latestVersionCode: MIN_CLIENT_VERSION_CODE,
      latestVersionName: LATEST_VERSION_NAME,
      websiteUrl: siteUrl,
      platform,
    });
    return true;
  }
  return false;
}

export function sanitizeFiniteInt(value, fallback = 0, min = 0, max = Number.MAX_SAFE_INTEGER) {
  const n = Number(value);
  if (!Number.isFinite(n)) return fallback;
  return Math.min(max, Math.max(min, Math.trunc(n)));
}

export function sanitizeNoSqlKeys(value, depth = 0) {
  if (depth > 8 || value == null) return value === undefined ? null : value;
  if (Array.isArray(value)) {
    return value.map((item) => sanitizeNoSqlKeys(item, depth + 1));
  }
  if (typeof value === 'object') {
    const out = {};
    for (const [k, v] of Object.entries(value)) {
      if (!k || k.startsWith('$') || k === '__proto__' || k === 'constructor' || k === 'prototype') {
        continue;
      }
      out[k] = sanitizeNoSqlKeys(v, depth + 1);
    }
    return out;
  }
  if (typeof value === 'number' && !Number.isFinite(value)) return 0;
  return value;
}

export class BadRequestError extends Error {
  constructor(message) {
    super(message);
    this.status = 400;
  }
}

export async function readJsonBody(req) {
  let preParsed;
  try {
    preParsed = req.body;
  } catch {
    throw new BadRequestError('Invalid JSON payload.');
  }
  if (preParsed && typeof preParsed === 'object' && !Array.isArray(preParsed)) {
    return sanitizeNoSqlKeys(preParsed);
  }
  if (typeof preParsed === 'string') {
    if (!preParsed.trim()) return {};
    try {
      const parsed = JSON.parse(preParsed);
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        throw new BadRequestError('JSON object payload expected.');
      }
      return sanitizeNoSqlKeys(parsed);
    } catch (err) {
      if (err instanceof BadRequestError) throw err;
      throw new BadRequestError('Invalid JSON payload.');
    }
  }
  return new Promise((resolve, reject) => {
    let raw = '';
    let aborted = false;
    req.on('data', (chunk) => {
      if (aborted) return;
      raw += chunk;
      if (raw.length > 8_000_000) {
        aborted = true;
        req.destroy();
        reject(new BadRequestError('Payload too large.'));
      }
    });
    req.on('end', () => {
      if (aborted) return;
      if (!raw.trim()) return resolve({});
      try {
        const parsed = JSON.parse(raw);
        if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
          return reject(new BadRequestError('JSON object payload expected.'));
        }
        resolve(sanitizeNoSqlKeys(parsed));
      } catch {
        reject(new BadRequestError('Invalid JSON payload.'));
      }
    });
    req.on('error', reject);
  });
}

export function readDeviceId(req, body = null) {
  const raw = req.headers?.['x-groove-device-id'] || body?.deviceId || '';
  const cleaned = String(raw).trim().replace(/[^A-Za-z0-9_.:-]/g, '').slice(0, 96);
  return cleaned.length >= 16 ? cleaned : null;
}

export function serializeUser(doc) {
  const email = doc?.email || '';
  return {
    id: doc.id,
    email,
    username: doc.username,
    avatarIndex: doc.avatarIndex ?? 0,
    avatarColorArgb: doc.avatarColorArgb ?? 0xFF10B981,
    isAdmin: isAdminUser(doc),
    emailVerified: doc.emailVerified === true,
    // An admin address that still has to be confirmed before it can do anything.
    adminPending: isAdminEmail(email) && doc.emailVerified !== true,
    createdAt: doc.createdAt ?? Date.now(),
    updatedAt: doc.updatedAt ?? Date.now(),
  };
}

/**
 * Records live presence, platform, client build, and optional now-playing state for an authenticated user.
 */
export async function touchUserPresence(db, userId, req, extra = {}) {
  if (!db || !userId || String(userId).startsWith('device:')) return;
  const now = Date.now();
  const patch = {
    lastSeenAt: now,
    lastPlatform: detectClientPlatform(req),
  };
  const vName = String(req?.headers?.['x-groove-version-name'] || '').trim().slice(0, 32);
  if (vName) patch.lastVersionName = vName;
  const vCode = sanitizeFiniteInt(req?.headers?.['x-groove-version-code'], 0, 0, 1_000_000);
  if (vCode > 0) patch.lastVersionCode = vCode;

  if (Object.prototype.hasOwnProperty.call(extra, 'nowPlaying')) {
    const np = extra.nowPlaying;
    if (np && typeof np === 'object' && np.title) {
      patch.nowPlaying = {
        trackId: String(np.trackId || '').slice(0, 120),
        title: String(np.title || '').slice(0, 180),
        artist: String(np.artist || 'Unknown Artist').slice(0, 140),
        artworkUrl: typeof np.artworkUrl === 'string' && /^https?:\/\//i.test(np.artworkUrl) ? np.artworkUrl.slice(0, 500) : null,
        durationMs: sanitizeFiniteInt(np.durationMs, 0, 0, 86_400_000),
        isPlaying: np.isPlaying !== false,
        updatedAt: now,
      };
    } else if (np === null) {
      patch.nowPlaying = null;
    }
  }

  const update = { $set: patch };
  const deviceId = readDeviceId(req);
  if (deviceId) {
    update.$addToSet = { deviceIds: deviceId };
  }
  await db.collection('users').updateOne({ id: userId }, update).catch(() => {});
}

/**
 * Fetches active admin broadcast announcements matching user/platform and filters dismissed IDs.
 */
export async function fetchActiveBroadcastMessages(db, { userId = null, actorId = null, platform = 'android' } = {}) {
  if (!db) return [];
  const now = Date.now();
  try {
    const query = {
      active: true,
      $and: [
        { $or: [{ targetPlatform: { $exists: false } }, { targetPlatform: null }, { targetPlatform: 'all' }, { targetPlatform: platform }] },
        {
          $or: userId
            ? [{ targetUserId: null }, { targetUserId: { $exists: false } }, { targetUserId: userId }]
            : [{ targetUserId: null }, { targetUserId: { $exists: false } }],
        },
        { $or: [{ expiresAt: null }, { expiresAt: { $exists: false } }, { expiresAt: { $gt: now } }] },
      ],
    };

    const rows = await db
      .collection('broadcast_messages')
      .find(query, { projection: { _id: 0 } })
      .sort({ createdAt: -1 })
      .limit(12)
      .toArray();

    if (rows.length === 0) return [];

    const dismissKeys = [userId, actorId].filter(Boolean);
    let dismissedIds = new Set();
    if (dismissKeys.length > 0) {
      const dismissals = await db
        .collection('broadcast_dismissals')
        .find(
          { userId: { $in: dismissKeys }, messageId: { $in: rows.map((r) => r.id) } },
          { projection: { _id: 0, messageId: 1 } }
        )
        .toArray();
      dismissedIds = new Set(dismissals.map((d) => d.messageId));
    }

    return rows
      .filter((m) => !(m.dismissible !== false && dismissedIds.has(m.id)))
      .map((m) => {
        const sev = String(m.severity || m.type || 'info').toLowerCase();
        const type = sev === 'urgent' ? 'alert' : sev === 'feature' ? 'update' : sev;
        return {
          id: String(m.id),
          title: String(m.title || 'Groove Studio'),
          body: String(m.body || ''),
          severity: sev,
          type,
          active: m.active !== false,
          dismissible: m.dismissible !== false,
          targetUserId: m.targetUserId || null,
          targetLabel: m.targetLabel || null,
          targetPlatform: m.targetPlatform || 'all',
          isDirect: Boolean(m.targetUserId),
          createdAt: Number(m.createdAt || now),
          updatedAt: Number(m.updatedAt || m.createdAt || now),
          expiresAt: m.expiresAt ? Number(m.expiresAt) : null,
          createdByEmail: String(m.createdByEmail || m.createdBy || ''),
        };
      });
  } catch {
    return [];
  }
}
