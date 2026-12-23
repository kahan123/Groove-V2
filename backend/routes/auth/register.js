import crypto from 'node:crypto';
import { getDb } from '../../lib/db.js';
import { claimDeviceTelemetryToUser, hashPassword, signAuthToken } from '../../lib/auth.js';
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
import { cleanUsername, usernameTaken } from '../../lib/account.js';

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['POST'])) return;
  if (enforceMinClientVersion(req, res)) return;
  if (checkRateLimit(req, res, 'auth_register', 8, 60 * 60 * 1000)) return;

  try {
    const body = await readJsonBody(req);
    const email = String(body.email || '').trim().toLowerCase();
    const password = String(body.password || '');
    const username = String(body.username || '').trim() || email.split('@')[0] || 'Groove Listener';
    const avatarIndex = Number.isFinite(body.avatarIndex) ? Number(body.avatarIndex) : 0;
    const avatarColorArgb = Number.isFinite(body.avatarColorArgb) ? Number(body.avatarColorArgb) : 0xFF10B981;
    const deviceId = readDeviceId(req, body);

    if (!EMAIL_PATTERN.test(email) || email.length > 160) {
      return res.status(400).json({ error: 'Enter a valid email address.' });
    }
    if (password.length < 6 || password.length > 128) {
      return res.status(400).json({ error: 'Password must be 6 to 128 characters.' });
    }

    const db = await getDb();
    const users = db.collection('users');
    const existing = await users.findOne({ emailLower: email }, { projection: { id: 1 } });
    if (existing) {
      return res.status(409).json({ error: 'An account with this email already exists.' });
    }

    const now = Date.now();
    const name = cleanUsername(username) || 'Groove listener';
    if (await usernameTaken(db, name)) {
      return res.status(409).json({ error: 'Someone already has that name. Try another.' });
    }
    const userDoc = {
      id: crypto.randomUUID(),
      email,
      emailLower: email,
      emailVerified: false,
      username: name,
      usernameLower: name.toLowerCase(),
      passwordHash: hashPassword(password),
      tokenVersion: 1,
      avatarIndex,
      avatarColorArgb,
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
        return res.status(409).json({ error: 'An account with this email already exists.' });
      }
      throw insertErr;
    }

    await claimDeviceTelemetryToUser(db, deviceId, userDoc.id);
    await db.collection('cloud_vaults').updateOne(
      { userId: userDoc.id },
      {
        $setOnInsert: {
          userId: userDoc.id,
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
          profile: {
            username: userDoc.username,
            avatarIndex,
            avatarColorArgb,
          },
          settings: null,
          updatedAt: now,
        },
      },
      { upsert: true }
    );

    const activeMessages = await fetchActiveBroadcastMessages(db, {
      userId: userDoc.id,
      actorId: userDoc.id,
      platform: detectClientPlatform(req),
    });

    const token = signAuthToken(userDoc);
    return res.status(201).json({
      token,
      user: serializeUser(userDoc),
      activeMessages,
    });
  } catch (err) {
    const status = err?.status === 400 ? 400 : 500;
    return res.status(status).json({ error: status === 400 ? err.message : 'Registration failed.' });
  }
}
