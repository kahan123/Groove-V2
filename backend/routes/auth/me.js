import { getDb } from '../../lib/db.js';
import { currentUser } from '../../lib/auth.js';
import { cleanUsername, deleteAccountData, usernameTaken } from '../../lib/account.js';
import { bumpSync, friendIds } from '../../lib/social.js';
import {
  detectClientPlatform,
  enforceMinClientVersion,
  fetchActiveBroadcastMessages,
  handleCorsAndMethod,
  readJsonBody,
  serializeUser,
  touchUserPresence,
} from '../../lib/http.js';

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'PUT', 'DELETE'])) return;
  if (enforceMinClientVersion(req, res)) return;

  try {
    const db = await getDb();
    const users = db.collection('users');
    const userDoc = await currentUser(db, req, res);
    if (!userDoc) return;
    const claims = { sub: userDoc.id };

    if (req.method === 'GET') {
      await touchUserPresence(db, claims.sub, req);
      const [vault, historyCount, activeMessages] = await Promise.all([
        db.collection('cloud_vaults').findOne({ userId: claims.sub }),
        db.collection('play_history').countDocuments({ userId: claims.sub }),
        fetchActiveBroadcastMessages(db, {
          userId: claims.sub,
          actorId: claims.sub,
          platform: detectClientPlatform(req),
        }),
      ]);
      return res.status(200).json({
        user: serializeUser(userDoc),
        summary: {
          playlistsCount: vault?.playlists?.length ?? 0,
          likedCount: vault?.likedTracks?.length ?? 0,
          dislikedCount: vault?.dislikedTracks?.length ?? 0,
          tracksCount: vault?.tracks?.length ?? 0,
          historyCount,
          vaultUpdatedAt: vault?.updatedAt ?? 0,
        },
        activeMessages,
      });
    }

    if (req.method === 'PUT') {
      const body = await readJsonBody(req);
      const now = Date.now();
      const patch = { updatedAt: now };
      const cleanName = cleanUsername(body.username);
      if (cleanName && cleanName !== userDoc.username) {
        if (cleanName.length < 2) return res.status(400).json({ error: 'Use at least 2 letters.' });
        if (await usernameTaken(db, cleanName, claims.sub)) return res.status(409).json({ error: 'Someone already has that name. Try another.' });
        patch.username = cleanName;
        patch.usernameLower = cleanName.toLowerCase();
      }
      if (Number.isFinite(body.avatarIndex)) {
        patch.avatarIndex = Number(body.avatarIndex);
      }
      if (Number.isFinite(body.avatarColorArgb)) {
        patch.avatarColorArgb = Number(body.avatarColorArgb);
      }
      await users.updateOne({ id: claims.sub }, { $set: patch });
      const updated = await users.findOne({ id: claims.sub });
      // Everywhere the old name or picture was written down follows.
      await db.collection('cloud_vaults').updateOne(
        { userId: claims.sub },
        { $set: { profile: { username: updated.username, avatarIndex: updated.avatarIndex ?? 0, avatarColorArgb: updated.avatarColorArgb ?? 0xFF10B981 }, profileUpdatedAt: now } }
      );
      if (patch.username) await db.collection('public_playlists').updateMany({ ownerId: claims.sub }, { $set: { ownerName: patch.username } });
      await bumpSync(db, await friendIds(db, claims.sub), 'friends', now);
      return res.status(200).json({ user: serializeUser(updated) });
    }

    if (req.method === 'DELETE') {
      await deleteAccountData(db, userDoc);
      return res.status(200).json({ deleted: true });
    }
  } catch (err) {
    const status = err?.status === 400 ? 400 : 500;
    return res.status(status).json({ error: status === 400 ? err.message : 'Account operation failed.' });
  }
}
