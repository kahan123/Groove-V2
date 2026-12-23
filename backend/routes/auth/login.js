import { getDb } from '../../lib/db.js';
import { claimDeviceTelemetryToUser, signAuthToken, verifyPassword } from '../../lib/auth.js';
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

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['POST'])) return;
  if (enforceMinClientVersion(req, res)) return;
  if (checkRateLimit(req, res, 'auth_login_ip', 20, 15 * 60 * 1000)) return;

  try {
    const body = await readJsonBody(req);
    const email = String(body.email || '').trim().toLowerCase();
    const password = String(body.password || '');
    const deviceId = readDeviceId(req, body);

    if (!email || !password || password.length > 128) {
      return res.status(400).json({ error: 'Valid email and password (max 128 chars) are required.' });
    }
    if (checkRateLimit(req, res, 'auth_login_email', 10, 15 * 60 * 1000, email)) return;

    const db = await getDb();
    const users = db.collection('users');
    const userDoc = await users.findOne({ emailLower: email });
    if (!userDoc || !verifyPassword(password, userDoc.passwordHash)) {
      return res.status(401).json({ error: 'Invalid email or password.' });
    }

    if (userDoc.banned) return res.status(403).json({ error: 'This account has been suspended.', reason: 'banned' });

    const now = Date.now();
    const patch = {
      lastLoginAt: now,
      lastSeenAt: now,
      lastPlatform: detectClientPlatform(req),
    };
    if (!userDoc.usernameLower && userDoc.username) {
      patch.usernameLower = String(userDoc.username).toLowerCase();
    }
    const userUpdate = { $set: patch };
    if (deviceId) {
      userUpdate.$addToSet = { deviceIds: deviceId };
    }
    await users.updateOne({ id: userDoc.id }, userUpdate);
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

    const token = signAuthToken(userDoc);
    return res.status(200).json({
      token,
      user: serializeUser(userDoc),
      vaultUpdatedAt: vault?.updatedAt ?? 0,
      activeMessages,
    });
  } catch (err) {
    const status = err?.status === 400 ? 400 : 500;
    return res.status(status).json({ error: status === 400 ? err.message : 'Login failed.' });
  }
}
