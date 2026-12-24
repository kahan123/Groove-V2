import crypto from 'node:crypto';
import { getDb } from '../lib/db.js';
import { currentUser } from '../lib/auth.js';
import { deleteAccountData } from '../lib/account.js';
import {
  enforceMinClientVersion,
  handleCorsAndMethod,
  isAdminUser,
  readJsonBody,
  sanitizeFiniteInt,
} from '../lib/http.js';
import { checkRateLimit } from '../lib/rateLimit.js';
import { sendPush } from '../lib/push.js';
import { previewOf } from '../lib/social.js';

const ONLINE_WINDOW_MS = 3 * 60 * 1000;
const VALID_SEVERITIES = new Set(['info', 'feature', 'warning', 'urgent']);
const SEVERITY_ALIASES = { alert: 'urgent', update: 'feature' };
const VALID_PLATFORMS = new Set(['all', 'android', 'windows']);

function normalizeSeverity(raw) {
  const lower = String(raw || '').trim().toLowerCase();
  const mapped = SEVERITY_ALIASES[lower] || lower;
  return VALID_SEVERITIES.has(mapped) ? mapped : 'info';
}

function serializeAdminMessage(m, dismissCount = 0) {
  const severity = normalizeSeverity(m?.severity || m?.type);
  const type = severity === 'urgent' ? 'alert' : severity === 'feature' ? 'update' : severity;
  return {
    ...m,
    severity,
    type,
    targetUserId: m?.targetUserId || null,
    targetEmail: m?.targetEmail || null,
    targetLabel: m?.targetLabel || (m?.targetUserId ? 'Selected User' : 'All Users'),
    isDirect: Boolean(m?.targetUserId),
    dismissCount,
  };
}

function sanitizeTrack(t) {
  if (!t || typeof t !== 'object') return null;
  return {
    id: String(t.id || ''),
    title: String(t.title || 'Untitled Track').slice(0, 180),
    artist: String(t.artist || 'Unknown Artist').slice(0, 140),
    album: t.album ? String(t.album).slice(0, 160) : null,
    artworkUrl: typeof t.artworkUrl === 'string' && /^https?:\/\//i.test(t.artworkUrl) ? t.artworkUrl.slice(0, 500) : null,
    durationMs: sanitizeFiniteInt(t.durationMs, 0, 0, 86_400_000),
  };
}

function isUserOnline(userDoc, now) {
  const lastSeen = Number(userDoc?.lastSeenAt || userDoc?.lastLoginAt || 0);
  return lastSeen > 0 && now - lastSeen <= ONLINE_WINDOW_MS;
}

const SAFE_NUM_PLAY_MS = {
  $cond: [
    { $and: [{ $isNumber: '$durationPlayedMs' }, { $gte: ['$durationPlayedMs', 0] }] },
    '$durationPlayedMs',
    0,
  ],
};

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'POST', 'DELETE'])) return;
  if (enforceMinClientVersion(req, res)) return;
  if (checkRateLimit(req, res, 'admin_api', 60, 60 * 1000)) return;

  // nobody without a sign-in token gets as far as the database
  if (!/^Bearer\s+\S+/i.test(String(req.headers?.authorization || ''))) return res.status(401).json({ error: 'Please sign in again.', reason: 'missing' });

  try {
    const db = await getDb();
    const usersCol = db.collection('users');
    const requester = await currentUser(db, req, res);
    if (!requester) return;
    // The address must be in ADMIN_EMAILS and confirmed (see isAdminUser).
    if (!isAdminUser(requester)) {
      return res.status(403).json({ error: 'Forbidden. Admin privileges required.' });
    }

    res.setHeader('Cache-Control', 'no-store, no-cache, must-revalidate, max-age=0');
    const now = Date.now();
    const messagesCol = db.collection('broadcast_messages');

    // POST: create or toggle admin broadcast messages displayed to users
    if (req.method === 'POST') {
      const body = await readJsonBody(req);
      const action = String(body.action || 'create').toLowerCase();

      if (action === 'toggle' || action === 'toggle_message') {
        const messageId = String(body.messageId || body.id || '').trim();
        if (!messageId) return res.status(400).json({ error: 'messageId required.' });
        const active = Boolean(body.active);
        await messagesCol.updateOne({ id: messageId }, { $set: { active, updatedAt: now } });
        const updated = await messagesCol.findOne({ id: messageId }, { projection: { _id: 0 } });
        if (!updated) return res.status(404).json({ error: 'Broadcast message not found.' });
        const allRows = await messagesCol.find({}, { projection: { _id: 0 } }).sort({ createdAt: -1 }).limit(50).toArray();
        return res.status(200).json({
          ok: true,
          message: serializeAdminMessage(updated, 0),
          messages: allRows.map((m) => serializeAdminMessage(m, 0)),
        });
      }

      if (action === 'report_close' || action === 'report_open') {
        await db.collection('reports').updateOne({ id: String(body.reportId || '') }, { $set: { status: action === 'report_close' ? 'closed' : 'open', closedBy: requester.id, closedAt: now } });
        return res.status(200).json({ ok: true });
      }
      if (action === 'ban' || action === 'unban' || action === 'delete_user') {
        const target = await usersCol.findOne({ id: String(body.userId || '') }, { projection: { _id: 0, passwordHash: 0 } });
        if (!target) return res.status(404).json({ error: 'User not found.' });
        if (isAdminUser(target)) return res.status(400).json({ error: 'That’s an admin account.' });
        if (action === 'delete_user') {
          await deleteAccountData(db, target);
          return res.status(200).json({ ok: true, deleted: true });
        }
        const banned = action === 'ban';
        // A new token version signs them out everywhere at once.
        await usersCol.updateOne({ id: target.id }, { $set: { banned, bannedReason: banned ? String(body.reason || '').slice(0, 300) : null }, ...(banned ? { $inc: { tokenVersion: 1 } } : {}) });
        if (banned) {
          await Promise.all([db.collection('public_playlists').deleteMany({ ownerId: target.id }), db.collection('bounties').updateMany({ userId: target.id }, { $set: { status: 'closed' } }), db.collection('jam_rooms').deleteMany({ hostUserId: target.id })]);
        }
        return res.status(200).json({ ok: true, banned });
      }
      if (action === 'crashes_clear') {
        await db.collection('app_crashes').deleteMany({});
        return res.status(200).json({ ok: true });
      }
      if (action === 'remove_post') {
        // Something reported in Community.
        const id = String(body.id || '');
        if (body.kind === 'bounty') await db.collection('bounties').updateOne({ id }, { $set: { status: 'closed', closedAt: now } });
        if (body.kind === 'answer') await db.collection('bounty_answers').deleteOne({ id });
        if (body.kind === 'playlist') await db.collection('public_playlists').deleteOne({ publicId: id });
        return res.status(200).json({ ok: true });
      }

      const title = String(body.title || '').trim().slice(0, 120);
      const text = String(body.body || '').trim().slice(0, 1000);
      if (!title || !text) {
        return res.status(400).json({ error: 'Message title and body are required.' });
      }

      const severity = normalizeSeverity(body.severity || body.type);
      const type = severity === 'urgent' ? 'alert' : severity === 'feature' ? 'update' : severity;
      const targetPlatform = VALID_PLATFORMS.has(String(body.targetPlatform || '').toLowerCase())
        ? String(body.targetPlatform).toLowerCase()
        : 'all';

      let targetUserId = body.targetUserId ? String(body.targetUserId).trim() : null;
      let targetEmail = null;
      let targetLabel = targetUserId ? 'Selected User' : 'All Users';
      const rawHandle = String(body.targetHandle || body.targetEmail || '').trim().replace(/^@+/, '');
      if (targetUserId) {
        const found = await usersCol.findOne(
          { id: targetUserId },
          { projection: { id: 1, username: 1, email: 1 } }
        );
        if (!found) return res.status(404).json({ error: 'Target user not found.' });
        targetEmail = found.email || null;
        targetLabel = `${found.username}${found.email ? ` (${found.email})` : ''}`;
      } else if (rawHandle) {
        const lower = rawHandle.toLowerCase();
        const escaped = rawHandle.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
        const found = await usersCol.findOne(
          {
            $or: [
              { emailLower: lower },
              { usernameLower: lower },
              { username: { $regex: `^${escaped}$`, $options: 'i' } },
            ],
          },
          { projection: { id: 1, username: 1, email: 1 } }
        );
        if (!found) {
          return res.status(404).json({ error: `No user found matching "${rawHandle}".` });
        }
        targetUserId = found.id;
        targetEmail = found.email || null;
        targetLabel = `${found.username}${found.email ? ` (${found.email})` : ''}`;
      }

      const expiresInHours = sanitizeFiniteInt(body.expiresInHours, 0, 0, 8760);
      const doc = {
        id: crypto.randomUUID(),
        title,
        body: text,
        severity,
        type,
        targetPlatform,
        targetUserId,
        targetEmail,
        targetLabel,
        isDirect: Boolean(targetUserId),
        dismissible: body.dismissible !== false,
        active: body.active !== false,
        createdBy: requester.email,
        createdByEmail: requester.email,
        createdAt: now,
        updatedAt: now,
        expiresAt: expiresInHours > 0 ? now + expiresInHours * 3_600_000 : null,
      };
      await messagesCol.insertOne(doc);
      if (targetUserId && doc.active) {
        await sendPush(db, targetUserId, { title, body: text, data: { type: 'admin_notice', id: doc.id }, tag: 'admin_dm' });
      }
      const { _id, ...safeDoc } = doc;
      const allRows = await messagesCol.find({}, { projection: { _id: 0 } }).sort({ createdAt: -1 }).limit(50).toArray();
      return res.status(201).json({
        ok: true,
        message: serializeAdminMessage(safeDoc, 0),
        messages: allRows.map((m) => serializeAdminMessage(m, 0)),
      });
    }

    // DELETE: delete broadcast message by ?messageId=... (or legacy ?id=...)
    if (req.method === 'DELETE') {
      const messageId = String(req.query?.messageId || req.query?.id || '').trim();
      if (!messageId) return res.status(400).json({ error: 'messageId query parameter required.' });
      await Promise.all([
        messagesCol.deleteOne({ id: messageId }),
        db.collection('broadcast_dismissals').deleteMany({ messageId }),
      ]);
      const allRows = await messagesCol.find({}, { projection: { _id: 0 } }).sort({ createdAt: -1 }).limit(50).toArray();
      return res.status(200).json({
        ok: true,
        deleted: true,
        messageId,
        messages: allRows.map((m) => serializeAdminMessage(m, 0)),
      });
    }

    // GET ?reports=1: everything reported, open ones first
    if (req.query?.reports) {
      const rows = await db.collection('reports').find({}, { projection: { _id: 0 } }).sort({ createdAt: -1 }).limit(200).toArray();
      const names = await usersCol.find({ id: { $in: Array.from(new Set(rows.flatMap((r) => [r.reporterId, r.targetUserId]))) } }, { projection: { _id: 0, id: 1, username: 1, banned: 1 } }).toArray();
      const by = new Map(names.map((u) => [u.id, u]));
      return res.status(200).json({
        reports: rows
          .map((r) => ({ id: r.id, reason: r.reason, status: r.status || 'open', kind: r.kind || 'person', quote: r.quote || null, contentId: r.contentId || null, createdAt: r.createdAt, reporterId: r.reporterId, reporter: by.get(r.reporterId)?.username || 'Someone', targetUserId: r.targetUserId, target: by.get(r.targetUserId)?.username || 'Someone', targetBanned: !!by.get(r.targetUserId)?.banned }))
          .sort((a, b) => Number(a.status !== 'open') - Number(b.status !== 'open') || b.createdAt - a.createdAt),
      });
    }

    // GET ?crashes=1: what broke in people's apps, the most common first
    if (req.query?.crashes) {
      const rows = await db
        .collection('app_crashes')
        .aggregate([
          { $sort: { at: -1 } },
          { $group: { _id: { message: '$message', page: '$page', version: '$version', platform: '$platform' }, count: { $sum: 1 }, people: { $addToSet: '$userId' }, lastAt: { $max: '$at' }, stack: { $first: '$stack' } } },
          { $sort: { count: -1, lastAt: -1 } },
          { $limit: 40 },
        ])
        .toArray();
      return res.status(200).json({ crashes: rows.map((r) => ({ ...r._id, count: r.count, people: r.people.length, lastAt: r.lastAt, stack: r.stack || '' })) });
    }

    // GET ?userId=<id>: Full user inspector detail
    const targetUserId = String(req.query?.userId || '').trim();
    if (targetUserId) {
      const targetUser = await usersCol.findOne(
        { id: targetUserId },
        { projection: { _id: 0, passwordHash: 0 } }
      );
      if (!targetUser) {
        return res.status(404).json({ error: 'User not found.' });
      }

      const [
        vault,
        playTotals,
        topArtists,
        recentPlays,
        searchDocs,
        totalSearchDocs,
        recentEvents,
        totalEventCount,
        eventBreakdown,
        aiUsageDocs,
        aiLog,
        aiChat,
        publicPlaylists,
        stolen,
        friendships,
        userMessages,
        reportsAgainst,
        reportsFiled,
      ] = await Promise.all([
        db.collection('cloud_vaults').findOne({ userId: targetUserId }, { projection: { _id: 0 } }),
        db
          .collection('play_history')
          .aggregate([
            { $match: { userId: targetUserId } },
            {
              $group: {
                _id: null,
                totalPlays: { $sum: 1 },
                totalListeningMs: { $sum: SAFE_NUM_PLAY_MS },
              },
            },
          ])
          .toArray(),
        db
          .collection('play_history')
          .aggregate([
            { $match: { userId: targetUserId } },
            {
              $group: {
                _id: '$artist',
                plays: { $sum: 1 },
                listeningMs: { $sum: SAFE_NUM_PLAY_MS },
              },
            },
            { $sort: { plays: -1, listeningMs: -1 } },
            { $limit: 15 },
          ])
          .toArray(),
        db
          .collection('play_history')
          .find({ userId: targetUserId })
          .sort({ playedAt: -1 })
          .limit(100)
          .project({
            _id: 0,
            trackId: 1,
            title: 1,
            artist: 1,
            album: 1,
            durationPlayedMs: 1,
            durationMs: 1,
            sourceType: 1,
            playedAt: 1,
          })
          .toArray(),
        db
          .collection('search_history')
          .find({ userId: targetUserId })
          .sort({ searchedAt: -1 })
          .limit(100)
          .project({ _id: 0, query: 1, searchedAt: 1 })
          .toArray(),
        db.collection('search_history').countDocuments({ userId: targetUserId }),
        db
          .collection('user_activity_events')
          .find({ userId: targetUserId })
          .sort({ timestamp: -1 })
          .limit(120)
          .project({
            _id: 0,
            type: 1,
            targetTitle: 1,
            targetSubtitle: 1,
            numericValue: 1,
            timestamp: 1,
          })
          .toArray(),
        db.collection('user_activity_events').countDocuments({ userId: targetUserId }),
        db
          .collection('user_activity_events')
          .aggregate([
            { $match: { userId: targetUserId } },
            { $group: { _id: '$type', count: { $sum: 1 }, lastAt: { $max: '$timestamp' } } },
            { $sort: { count: -1 } },
            { $limit: 30 },
          ])
          .toArray(),
        db.collection('ai_usage').find({ userId: targetUserId }, { projection: { _id: 0, day: 1, count: 1 } }).sort({ day: -1 }).limit(60).toArray(),
        db.collection('ai_log').find({ userId: targetUserId }, { projection: { _id: 0, task: 1, summary: 1, cached: 1, ok: 1, error: 1, at: 1 } }).sort({ at: -1 }).limit(150).toArray(),
        db.collection('ai_chat').find({ userId: targetUserId }, { projection: { _id: 0, role: 1, text: 1, songs: 1, playlist: 1, createdAt: 1 } }).sort({ createdAt: -1 }).limit(60).toArray(),
        db.collection('public_playlists').find({ ownerId: targetUserId }, { projection: { _id: 0, tracks: 0 } }).toArray(),
        db.collection('playlist_steals').find({ userId: targetUserId }, { projection: { _id: 0, publicId: 1, name: 1, at: 1 } }).sort({ at: -1 }).limit(60).toArray(),
        db.collection('friendships').find({ $or: [{ a: targetUserId }, { b: targetUserId }] }, { projection: { _id: 0 } }).toArray(),
        db
          .collection('messages')
          .find({ $or: [{ from: targetUserId }, { to: targetUserId }] }, { projection: { _id: 0 } })
          .sort({ createdAt: -1 })
          .limit(400)
          .toArray(),
        db.collection('reports').find({ targetUserId }, { projection: { _id: 0 } }).sort({ createdAt: -1 }).limit(50).toArray(),
        db.collection('reports').find({ reporterId: targetUserId }, { projection: { _id: 0 } }).sort({ createdAt: -1 }).limit(50).toArray(),
      ]);
      // Names for everyone they're connected to or talking with.
      const otherIds = new Set();
      for (const f of friendships) otherIds.add(f.a === targetUserId ? f.b : f.a);
      for (const m of userMessages) otherIds.add(m.from === targetUserId ? m.to : m.from);
      for (const r of [...reportsAgainst, ...reportsFiled]) otherIds.add(r.reporterId === targetUserId ? r.targetUserId : r.reporterId);
      const nameDocs = otherIds.size
        ? await usersCol.find({ id: { $in: [...otherIds] } }, { projection: { _id: 0, id: 1, username: 1 } }).toArray()
        : [];
      const nameOf = new Map(nameDocs.map((u) => [u.id, u.username]));
      const convMap = new Map();
      for (const m of userMessages) {
        const other = m.from === targetUserId ? m.to : m.from;
        const c = convMap.get(other) || { with: { id: other, username: nameOf.get(other) || 'Unknown' }, messages: [] };
        c.messages.push({
          mine: m.from === targetUserId,
          kind: m.kind,
          text: m.kind === 'text' ? String(m.text || '').slice(0, 2000) : m.kind === 'song' ? `🎵 ${m.track?.title} — ${m.track?.artist}${m.note ? ` · “${m.note}”` : ''}` : m.kind === 'playlist' ? `💿 ${m.playlist?.name} (${m.playlist?.tracks?.length || 0} songs)${m.note ? ` · “${m.note}”` : ''}` : m.kind === 'blend_request' ? `Blend request (${m.blend?.status || 'pending'})` : m.kind === 'blend_ready' ? `Blend ready · ${m.blend?.matchPercent || 0}% match` : previewOf(m),
          createdAt: m.createdAt,
        });
        convMap.set(other, c);
      }
      const conversations = [...convMap.values()].map((c) => ({ ...c, messages: c.messages.reverse() }));
      const reportView = (r) => ({ id: r.id, reporter: nameOf.get(r.reporterId) || r.reporterId, target: nameOf.get(r.targetUserId) || r.targetUserId, reason: r.reason, status: r.status, createdAt: r.createdAt });
      const today = new Date().toISOString().slice(0, 10);

      const searchMap = new Map();
      for (const s of vault?.recentSearches || []) {
        const q = String(s?.query || '').trim();
        if (q) searchMap.set(q.toLowerCase(), { query: q, searchedAt: Number(s?.searchedAt || 0) });
      }
      for (const s of searchDocs) {
        const q = String(s?.query || '').trim();
        if (!q) continue;
        const key = q.toLowerCase();
        const prev = searchMap.get(key);
        const ts = Number(s?.searchedAt || 0);
        if (!prev || ts > prev.searchedAt) searchMap.set(key, { query: q, searchedAt: ts });
      }
      const searches = Array.from(searchMap.values())
        .sort((a, b) => b.searchedAt - a.searchedAt)
        .slice(0, 100);

      const playlists = (vault?.playlists || []).map((pl) => {
        const rawTracks = Array.isArray(pl?.tracks) ? pl.tracks : [];
        return {
          id: String(pl?.id || ''),
          name: String(pl?.name || 'Untitled Playlist').slice(0, 140),
          trackCount: rawTracks.length,
          updatedAt: Number(pl?.updatedAt || 0),
          tracks: rawTracks.slice(0, 500).map(sanitizeTrack).filter(Boolean),
        };
      });

      const likedTracks = (vault?.likedTracks || [])
        .slice(0, 100)
        .map(sanitizeTrack)
        .filter(Boolean);

      const dislikedTracks = (vault?.dislikedTracks || [])
        .slice(0, 100)
        .map(sanitizeTrack)
        .filter(Boolean);

      const totals = playTotals[0] || { totalPlays: 0, totalListeningMs: 0 };
      const online = isUserOnline(targetUser, now);
      const lastSeenAt = Number(targetUser.lastSeenAt || targetUser.lastLoginAt || 0);
      const np =
        targetUser.nowPlaying && now - Number(targetUser.nowPlaying.updatedAt || 0) <= ONLINE_WINDOW_MS
          ? targetUser.nowPlaying
          : null;

      return res.status(200).json({
        generatedAt: now,
        user: {
          id: targetUser.id,
          email: targetUser.email || '',
          username: targetUser.username || 'Groove Listener',
          avatarIndex: targetUser.avatarIndex ?? 0,
          avatarColorArgb: targetUser.avatarColorArgb ?? 0xFF10B981,
          authProvider: targetUser.googleId ? 'google' : 'email',
          isAdmin: isAdminUser(targetUser),
          banned: !!targetUser.banned,
          emailVerified: targetUser.emailVerified === true,
          createdAt: targetUser.createdAt ?? 0,
          lastLoginAt: targetUser.lastLoginAt ?? 0,
          lastSeenAt,
          isOnline: online,
          lastPlatform: targetUser.lastPlatform || null,
          lastVersionName: targetUser.lastVersionName || null,
          nowPlaying: np,
          deviceCount: Array.isArray(targetUser.deviceIds) ? targetUser.deviceIds.length : 0,
          dislikedCount: Array.isArray(vault?.dislikedTracks) ? vault.dislikedTracks.length : 0,
        },
        stats: {
          playlistCount: playlists.length,
          likedCount: Array.isArray(vault?.likedTracks) ? vault.likedTracks.length : 0,
          dislikedCount: Array.isArray(vault?.dislikedTracks) ? vault.dislikedTracks.length : 0,
          totalPlays: Number(totals.totalPlays || 0),
          totalListeningMs: Number(totals.totalListeningMs || 0),
          searchCount: Math.max(totalSearchDocs, searches.length),
          eventCount: totalEventCount,
        },
        playlists,
        likedTracks,
        dislikedTracks,
        searches,
        playHistory: recentPlays,
        topArtists: topArtists.map((a) => ({
          artist: String(a._id || 'Unknown Artist'),
          plays: Number(a.plays || 0),
          listeningMs: Number(a.listeningMs || 0),
        })),
        recentActivity: recentEvents,
        ai: {
          today: Number(aiUsageDocs.find((d) => d.day === today)?.count || 0),
          total: aiUsageDocs.reduce((sum, d) => sum + Number(d.count || 0), 0),
          dailyLimit: Number(process.env.AI_DAILY_LIMIT || 150),
          unlimited: isAdminUser(targetUser),
          byDay: aiUsageDocs.slice(0, 14),
        },
        aiLog,
        aiChat: aiChat.reverse().map((m) => ({
          role: m.role,
          text: String(m.text || '').slice(0, 1200),
          songs: (m.songs || []).slice(0, 8).map((x) => ({ title: x.title, artist: x.artist })),
          playlist: m.playlist ? { name: m.playlist.name, songCount: (m.playlist.songs || []).length } : null,
          createdAt: m.createdAt,
        })),
        publicPlaylists: publicPlaylists.map((p) => ({ publicId: p.publicId, playlistId: p.playlistId, name: p.name, trackCount: p.trackCount || 0, steals: p.steals || 0 })),
        stolenPlaylists: stolen,
        friends: friendships
          .filter((f) => f.status === 'accepted')
          .map((f) => {
            const id = f.a === targetUserId ? f.b : f.a;
            return { id, username: nameOf.get(id) || 'Unknown', since: f.acceptedAt || f.createdAt };
          }),
        pendingFriendRequests: friendships.filter((f) => f.status !== 'accepted').length,
        conversations,
        reports: { against: reportsAgainst.map(reportView), filed: reportsFiled.map(reportView) },
        eventBreakdown: eventBreakdown.map((b) => ({
          type: String(b._id || 'unknown'),
          count: Number(b.count || 0),
          lastAt: Number(b.lastAt || 0),
        })),
      });
    }

    // Overview: lightweight aggregations (never transfers full track lists across all users into RAM)
    const [allUsers, vaultSummaries, playByUser, searchByUser, eventByUser, rawMessages, aiByUser, dismissAgg] =
      await Promise.all([
        usersCol
          .find({}, { projection: { _id: 0, passwordHash: 0 } })
          .sort({ lastSeenAt: -1, lastLoginAt: -1, createdAt: -1 })
          .toArray(),
        db
          .collection('cloud_vaults')
          .aggregate([
            {
              $project: {
                _id: 0,
                userId: 1,
                updatedAt: 1,
                playlistCount: { $size: { $ifNull: ['$playlists', []] } },
                playlistNames: {
                  $slice: [
                    {
                      $map: {
                        input: { $ifNull: ['$playlists', []] },
                        as: 'p',
                        in: { $ifNull: ['$$p.name', 'Untitled Playlist'] },
                      },
                    },
                    8,
                  ],
                },
                likedCount: { $size: { $ifNull: ['$likedTracks', []] } },
                dislikedCount: { $size: { $ifNull: ['$dislikedTracks', []] } },
                libraryTrackCount: { $size: { $ifNull: ['$tracks', []] } },
                vaultSearchCount: { $size: { $ifNull: ['$recentSearches', []] } },
              },
            },
          ])
          .toArray(),
        db
          .collection('play_history')
          .aggregate([
            {
              $group: {
                _id: '$userId',
                totalPlays: { $sum: 1 },
                totalListeningMs: { $sum: SAFE_NUM_PLAY_MS },
                lastPlayedAt: { $max: '$playedAt' },
              },
            },
          ])
          .toArray(),
        db
          .collection('search_history')
          .aggregate([
            {
              $group: {
                _id: '$userId',
                searchCount: { $sum: 1 },
                lastSearchAt: { $max: '$searchedAt' },
              },
            },
          ])
          .toArray(),
        db
          .collection('user_activity_events')
          .aggregate([
            {
              $group: {
                _id: '$userId',
                eventCount: { $sum: 1 },
                lastEventAt: { $max: '$timestamp' },
              },
            },
          ])
          .toArray(),
        messagesCol.find({}, { projection: { _id: 0 } }).sort({ createdAt: -1 }).limit(50).toArray(),
        db
          .collection('ai_usage')
          .aggregate([
            {
              $group: {
                _id: '$userId',
                total: { $sum: '$count' },
                today: { $sum: { $cond: [{ $eq: ['$day', new Date().toISOString().slice(0, 10)] }, '$count', 0] } },
              },
            },
          ])
          .toArray(),
        db
          .collection('broadcast_dismissals')
          .aggregate([{ $group: { _id: '$messageId', count: { $sum: 1 } } }])
          .toArray(),
      ]);

    const vaultMap = new Map(vaultSummaries.map((v) => [v.userId, v]));
    const playMap = new Map(playByUser.map((p) => [p._id, p]));
    const searchMap = new Map(searchByUser.map((s) => [s._id, s]));
    const eventMap = new Map(eventByUser.map((e) => [e._id, e]));
    const dismissMap = new Map(dismissAgg.map((d) => [d._id, Number(d.count || 0)]));
    const aiMap = new Map(aiByUser.map((a) => [a._id, a]));
    let totalAiToday = 0;

    let onlineNowCount = 0;
    let totalPlaylists = 0;
    let totalLikedTracks = 0;
    let totalPlays = 0;
    let totalListeningMs = 0;
    let totalSearches = 0;
    let totalEvents = 0;

    const users = allUsers.map((u) => {
      const vault = vaultMap.get(u.id);
      const playAgg = playMap.get(u.id);
      const searchAgg = searchMap.get(u.id);
      const evAgg = eventMap.get(u.id);

      const online = isUserOnline(u, now);
      if (online) onlineNowCount += 1;

      const plCount = Number(vault?.playlistCount || 0);
      const likedCount = Number(vault?.likedCount || 0);
      const userPlays = Number(playAgg?.totalPlays || 0);
      const userMs = Number(playAgg?.totalListeningMs || 0);
      const userSearches = Math.max(Number(searchAgg?.searchCount || 0), Number(vault?.vaultSearchCount || 0));
      const userEvents = Number(evAgg?.eventCount || 0);

      totalPlaylists += plCount;
      totalLikedTracks += likedCount;
      totalPlays += userPlays;
      totalListeningMs += userMs;
      totalSearches += userSearches;
      totalEvents += userEvents;

      const lastSeenAt = Number(u.lastSeenAt || u.lastLoginAt || 0);
      const np =
        u.nowPlaying && now - Number(u.nowPlaying.updatedAt || 0) <= ONLINE_WINDOW_MS
          ? u.nowPlaying
          : null;

      return {
        id: u.id,
        email: u.email || '',
        username: u.username || 'Groove Listener',
        avatarIndex: u.avatarIndex ?? 0,
        avatarColorArgb: u.avatarColorArgb ?? 0xFF10B981,
        authProvider: u.googleId ? 'google' : 'email',
        isAdmin: isAdminUser(u),
        banned: !!u.banned,
        createdAt: u.createdAt ?? 0,
        lastLoginAt: u.lastLoginAt ?? 0,
        lastSeenAt,
        isOnline: online,
        lastPlatform: u.lastPlatform || null,
        lastVersionName: u.lastVersionName || null,
        nowPlaying: np,
        playlistCount: plCount,
        playlistNames: Array.isArray(vault?.playlistNames) ? vault.playlistNames.map((n) => String(n)) : [],
        likedCount,
        dislikedCount: Number(vault?.dislikedCount || 0),
        libraryTrackCount: Number(vault?.libraryTrackCount || 0),
        totalPlays: userPlays,
        totalListeningMs: userMs,
        lastPlayedAt: Number(playAgg?.lastPlayedAt || 0),
        searchCount: userSearches,
        eventCount: userEvents,
        lastEventAt: Number(evAgg?.lastEventAt || 0),
        deviceCount: Array.isArray(u.deviceIds) ? u.deviceIds.length : 0,
        vaultUpdatedAt: Number(vault?.updatedAt || 0),
        aiToday: Number(aiMap.get(u.id)?.today || 0),
        aiTotal: Number(aiMap.get(u.id)?.total || 0),
      };
    });
    for (const u of users) totalAiToday += u.aiToday;

    const messages = rawMessages.map((m) => serializeAdminMessage(m, dismissMap.get(m.id) || 0));

    return res.status(200).json({
      summary: {
        totalUsers: users.length,
        onlineNowCount,
        totalPlaylists,
        totalLikedTracks,
        totalPlays,
        totalListeningMs,
        totalSearches,
        totalEvents,
        totalAiToday,
        openReports: await db.collection('reports').countDocuments({ status: 'open' }).catch(() => 0),
        generatedAt: now,
      },
      users,
      messages,
    });
  } catch (err) {
    const status = err?.status === 400 ? 400 : 500;
    return res.status(status).json({ error: status === 400 ? err.message : 'Admin query failed.' });
  }
}
