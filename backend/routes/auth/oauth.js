import crypto from 'node:crypto';
import { getDb } from '../../lib/db.js';
import {
  claimDeviceTelemetryToUser,
  isTokenVersionValid,
  requireAuth,
  signAuthToken,
  verifyAuthToken,
} from '../../lib/auth.js';
import {
  detectClientPlatform,
  enforceMinClientVersion,
  fetchActiveBroadcastMessages,
  handleCorsAndMethod,
  readDeviceId,
  readJsonBody,
  serializeUser,
} from '../../lib/http.js';
import { checkRateLimit } from '../../lib/rateLimit.js';
import { freeUsername } from '../../lib/account.js';

class HttpError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

async function fetchJson(url, options = {}) {
  const res = await fetch(url, options);
  const text = await res.text();
  let data = null;
  try {
    data = text ? JSON.parse(text) : null;
  } catch {
    data = null;
  }
  return { ok: res.ok, status: res.status, data };
}

function isValidLoopbackRedirect(uri) {
  try {
    const u = new URL(uri);
    const port = Number(u.port);
    return (
      u.protocol === 'http:' &&
      (u.hostname === '127.0.0.1' || u.hostname === 'localhost') &&
      Number.isInteger(port) &&
      port >= 1024 &&
      port <= 65535 &&
      u.pathname === '/oauth/google'
    );
  } catch {
    return false;
  }
}

async function verifyGoogle(body) {
  const allowed = String(process.env.GOOGLE_CLIENT_IDS || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);
  if (process.env.GOOGLE_DESKTOP_CLIENT_ID) {
    allowed.push(String(process.env.GOOGLE_DESKTOP_CLIENT_ID).trim());
  }
  if (allowed.length === 0) throw new HttpError(503, 'Google sign-in is not set up on the server yet.');

  let accessToken = String(body.accessToken || '').trim();
  let refreshToken = null;
  let expiresIn = 3600;

  if (!accessToken && body.code) {
    const code = String(body.code || '').trim();
    const codeVerifier = String(body.codeVerifier || '').trim();
    const redirectUri = String(body.redirectUri || '').trim();
    const clientId = String(body.clientId || process.env.GOOGLE_DESKTOP_CLIENT_ID || '').trim();
    if (!code || !isValidLoopbackRedirect(redirectUri) || !clientId || !allowed.includes(clientId)) {
      throw new HttpError(400, 'Google sign-in request is incomplete.');
    }
    const form = new URLSearchParams({
      client_id: clientId,
      grant_type: 'authorization_code',
      code,
      redirect_uri: redirectUri,
    });
    if (codeVerifier) form.set('code_verifier', codeVerifier);
    if (process.env.GOOGLE_DESKTOP_CLIENT_SECRET) {
      form.set('client_secret', process.env.GOOGLE_DESKTOP_CLIENT_SECRET);
    }
    const tokenRes = await fetchJson('https://oauth2.googleapis.com/token', {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: form.toString(),
    });
    if (!tokenRes.ok || !tokenRes.data?.access_token) {
      throw new HttpError(401, tokenRes.data?.error_description || 'Google did not accept the sign-in. Please try again.');
    }
    accessToken = String(tokenRes.data.access_token).trim();
    refreshToken = tokenRes.data.refresh_token ? String(tokenRes.data.refresh_token) : null;
    expiresIn = Number(tokenRes.data.expires_in) || 3600;
  }

  if (!accessToken) throw new HttpError(400, 'Google sign-in request is incomplete.');

  const info = await fetchJson(
    `https://oauth2.googleapis.com/tokeninfo?access_token=${encodeURIComponent(accessToken)}`
  );
  const audience = info.data?.azp || info.data?.aud;
  if (!info.ok || !info.data?.sub || !allowed.includes(audience)) {
    throw new HttpError(401, 'Google sign-in could not be verified. Please try again.');
  }

  let displayName = null;
  const profile = await fetchJson('https://www.googleapis.com/oauth2/v3/userinfo', {
    headers: { Authorization: `Bearer ${accessToken}` },
  });
  if (profile.ok) displayName = profile.data?.name || profile.data?.given_name || null;

  const emailVerified = info.data.email_verified === 'true' || info.data.email_verified === true;
  const rawEmail = String(info.data.email || '').trim().toLowerCase();
  const email = emailVerified && rawEmail ? rawEmail : null;
  return {
    provider: 'google',
    providerUserId: String(info.data.sub),
    email,
    emailVerified,
    displayName: displayName || (email ? email.split('@')[0] : 'Groove Listener'),
    providerTokens: {
      accessToken,
      refreshToken,
      expiresIn,
      scope: String(info.data.scope || ''),
    },
  };
}

function emptyVault(userId, deviceId, profile, now) {
  return {
    userId,
    deviceId,
    playlists: [],
    deletedPlaylistIds: [],
    likedTracks: [],
    unlikedTrackIds: [],
    dislikedTracks: [],
    undislikedTrackIds: [],
    downloadedTracks: [],
    localTracks: [],
    tracks: [],
    recentSearches: [],
    listeningHistory: [],
    trackMemories: [],
    playbackSnapshot: null,
    listeningStatsSummary: null,
    profile,
    settings: null,
    updatedAt: now,
  };
}

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'POST'])) return;
  if (enforceMinClientVersion(req, res)) return;

  if (req.method === 'GET') {
    const googleDesktopClientId = String(process.env.GOOGLE_DESKTOP_CLIENT_ID || '').trim() || null;
    const googleClientIds = String(process.env.GOOGLE_CLIENT_IDS || '')
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean);
    return res.status(200).json({
      spotify: {
        configured: false,
        clientId: null,
      },
      google: {
        configured: Boolean(googleClientIds.length || googleDesktopClientId),
        desktopClientId: googleDesktopClientId,
      },
    });
  }
  if (checkRateLimit(req, res, 'auth_oauth', 30, 15 * 60 * 1000)) return;

  try {
    const body = await readJsonBody(req);
    const provider = String(body.provider || '').toLowerCase();
    const action = String(body.action || '').toLowerCase();

    if (provider === 'google' && action === 'refresh') {
      const claims = requireAuth(req, res);
      if (!claims) return;
      const refreshToken = String(body.refreshToken || '').trim();
      const clientId = String(body.clientId || process.env.GOOGLE_DESKTOP_CLIENT_ID || '').trim();
      const allowed = String(process.env.GOOGLE_CLIENT_IDS || '')
        .split(',')
        .map((s) => s.trim())
        .filter(Boolean);
      if (process.env.GOOGLE_DESKTOP_CLIENT_ID) {
        allowed.push(String(process.env.GOOGLE_DESKTOP_CLIENT_ID).trim());
      }
      if (!refreshToken || !clientId || !allowed.includes(clientId)) {
        return res.status(400).json({ error: 'Invalid Google refresh request.' });
      }
      const form = new URLSearchParams({
        client_id: clientId,
        grant_type: 'refresh_token',
        refresh_token: refreshToken,
      });
      if (process.env.GOOGLE_DESKTOP_CLIENT_SECRET) {
        form.set('client_secret', process.env.GOOGLE_DESKTOP_CLIENT_SECRET);
      }
      const tokenRes = await fetchJson('https://oauth2.googleapis.com/token', {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body: form.toString(),
      });
      if (!tokenRes.ok || !tokenRes.data?.access_token) {
        return res.status(401).json({
          error: tokenRes.data?.error_description || 'Google session expired. Please sign in again.',
        });
      }
      return res.status(200).json({
        accessToken: String(tokenRes.data.access_token),
        expiresIn: Number(tokenRes.data.expires_in) || 3600,
        scope: String(tokenRes.data.scope || ''),
      });
    }

    const deviceId = readDeviceId(req, body);

    if (provider === 'spotify') {
      return res.status(410).json({
        error: 'Spotify account sign-in was removed. Sign in with Google, or use Paste URL to import any Spotify playlist.',
      });
    }
    if (provider !== 'google') {
      return res.status(400).json({ error: 'Unknown sign-in provider.' });
    }
    const identity = await verifyGoogle(body);
    const providerField = 'googleId';

    const db = await getDb();
    const users = db.collection('users');
    const now = Date.now();

    const authHeader = req.headers.authorization || '';
    const sessionToken = authHeader.startsWith('Bearer ') ? authHeader.slice(7).trim() : '';
    const claims = sessionToken ? verifyAuthToken(sessionToken) : null;

    const linkedUser = await users.findOne({ [providerField]: identity.providerUserId });
    let userDoc;

    if (claims?.sub) {
      if (linkedUser && linkedUser.id !== claims.sub) {
        return res.status(409).json({
          error: 'This Google account is already used by another Groove account.',
        });
      }
      userDoc = await users.findOne({ id: claims.sub });
      if (!userDoc || !isTokenVersionValid(userDoc, claims)) {
        return res.status(401).json({ error: 'Your session has expired. Sign in again.' });
      }
      await users.updateOne(
        { id: userDoc.id },
        {
          $set: {
            [providerField]: identity.providerUserId,
            // Google vouches for its own address only, not for a different one on this account.
            emailVerified: Boolean(userDoc.emailVerified || (identity.emailVerified && identity.email === userDoc.emailLower)),
            updatedAt: now,
          },
        }
      );
    } else if (linkedUser) {
      userDoc = linkedUser;
    } else if (identity.email && identity.emailVerified) {
      const byEmail = await users.findOne({ emailLower: identity.email });
      if (byEmail) {
        userDoc = byEmail;
        // Neutralize unverified pre-registered password credentials so a pre-hijacker loses access cleanly
        const mergeUpdate = {
          $set: {
            [providerField]: identity.providerUserId,
            emailVerified: true,
            updatedAt: now,
          },
        };
        if (!byEmail.emailVerified && byEmail.passwordHash) {
          mergeUpdate.$unset = { passwordHash: '' };
          mergeUpdate.$inc = { tokenVersion: 1 };
        }
        await users.updateOne({ id: byEmail.id }, mergeUpdate);
        userDoc = await users.findOne({ id: byEmail.id });
      }
    }

    if (!userDoc) {
      const emailTaken = identity.email
        ? await users.findOne({ emailLower: identity.email }, { projection: { id: 1 } })
        : null;
      const email = identity.email && !emailTaken ? identity.email : '';
      const cleanName = await freeUsername(db, identity.displayName);
      userDoc = {
        id: crypto.randomUUID(),
        email,
        emailLower: email || `oauth:${provider}:${identity.providerUserId}`,
        emailVerified: Boolean(identity.emailVerified && email),
        username: cleanName,
        usernameLower: cleanName.toLowerCase(),
        tokenVersion: 1,
        avatarIndex: 0,
        avatarColorArgb: 0xFF10B981,
        [providerField]: identity.providerUserId,
        deviceIds: deviceId ? [deviceId] : [],
        createdAt: now,
        updatedAt: now,
        lastLoginAt: now,
        lastSeenAt: now,
        lastPlatform: detectClientPlatform(req),
      };
      try {
        await users.insertOne(userDoc);
      } catch (insertErr) {
        if (insertErr?.code === 11000) {
          const recovered = await users.findOne({ [providerField]: identity.providerUserId });
          if (!recovered) throw new HttpError(409, 'Account conflict. Please retry sign-in.');
          userDoc = recovered;
        } else {
          throw insertErr;
        }
      }
      await db.collection('cloud_vaults').updateOne(
        { userId: userDoc.id },
        {
          $setOnInsert: emptyVault(
            userDoc.id,
            deviceId,
            {
              username: userDoc.username,
              avatarIndex: 0,
              avatarColorArgb: 0xFF10B981,
            },
            now
          ),
        },
        { upsert: true }
      );
    }

    if (userDoc.banned) throw new HttpError(403, 'This account has been suspended.');

    const loginUpdate = {
      $set: {
        lastLoginAt: now,
        lastSeenAt: now,
        lastPlatform: detectClientPlatform(req),
      },
    };
    if (deviceId) loginUpdate.$addToSet = { deviceIds: deviceId };
    await users.updateOne({ id: userDoc.id }, loginUpdate);
    await claimDeviceTelemetryToUser(db, deviceId, userDoc.id);

    const [vault, activeMessages] = await Promise.all([
      db.collection('cloud_vaults').findOne(
        { userId: userDoc.id },
        { projection: { updatedAt: 1 } }
      ),
      fetchActiveBroadcastMessages(db, {
        userId: userDoc.id,
        actorId: userDoc.id,
        platform: detectClientPlatform(req),
      }),
    ]);

    return res.status(200).json({
      token: signAuthToken(userDoc),
      user: serializeUser(userDoc),
      vaultUpdatedAt: vault?.updatedAt ?? 0,
      provider,
      providerTokens: identity.providerTokens,
      activeMessages,
    });
  } catch (err) {
    const status = err instanceof HttpError ? err.status : err?.status === 400 ? 400 : 500;
    return res.status(status).json({
      error: status < 500 ? err?.message || 'Sign-in failed.' : 'Sign-in failed.',
    });
  }
}
