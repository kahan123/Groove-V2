import crypto from 'node:crypto';
import { getDb } from '../lib/db.js';
import { resolveActor } from '../lib/auth.js';
import {
  detectClientPlatform,
  enforceMinClientVersion,
  expiresIn,
  fetchActiveBroadcastMessages,
  handleCorsAndMethod,
  readJsonBody,
  sanitizeFiniteInt,
  touchUserPresence,
} from '../lib/http.js';
import { checkRateLimit } from '../lib/rateLimit.js';

const NOT_KEPT = new Set(['playback_heartbeat', 'admin_message_dismiss', 'PLAY', 'play', 'track_play']);
const HANDOFF_MS = 24 * 3_600_000;

/** Where someone is in what they're playing, so another device can carry on from there. */
function cleanHandoff(raw, deviceId, platform, now) {
  const song = (t) =>
    t?.id && t?.title && t.sourceType !== 'LOCAL'
      ? {
          id: String(t.id).slice(0, 120),
          title: String(t.title).slice(0, 180),
          artist: String(t.artist || 'Unknown Artist').slice(0, 140),
          album: t.album ? String(t.album).slice(0, 160) : null,
          artworkUrl: typeof t.artworkUrl === 'string' && /^https?:\/\//i.test(t.artworkUrl) ? t.artworkUrl.slice(0, 500) : null,
          durationMs: sanitizeFiniteInt(t.durationMs, 0, 0, 86_400_000),
        }
      : null;
  const queue = (Array.isArray(raw?.queue) ? raw.queue : []).slice(0, 60).map(song).filter(Boolean);
  const track = song(raw?.track);
  if (!track) return null;
  return { track, queue, positionMs: sanitizeFiniteInt(raw.positionMs, 0, 0, 86_400_000), deviceId, platform, at: now };
}

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'POST'])) return;
  if (enforceMinClientVersion(req, res)) return;
  if (checkRateLimit(req, res, 'activity_api', 120, 60 * 1000)) return;

  try {
    const db = await getDb();
    const eventsCol = db.collection('user_activity_events');
    const searchesCol = db.collection('search_history');

    if (req.method === 'POST') {
      const body = await readJsonBody(req);
      const actor = await resolveActor(db, req, res, body);
      if (!actor) return;

      if (body.handoff && actor.isAuthenticated) {
        const handoff = cleanHandoff(body.handoff, actor.deviceId, detectClientPlatform(req), Date.now());
        if (handoff) await db.collection('users').updateOne({ id: actor.userId }, { $set: { handoff } });
        if (!body.events && !body.type && !body.event) return res.status(200).json({ saved: !!handoff });
      }

      // Something in the app broke. Only what broke and where is kept, for 30 days.
      if (body.crash) {
        const c = body.crash;
        const line = (v, n) => String(v || '').slice(0, n);
        await db.collection('app_crashes').insertOne({
          userId: actor.actorId,
          message: line(c.message, 300) || 'Unknown',
          page: line(c.where, 60),
          stack: line(c.stack, 4000),
          platform: detectClientPlatform(req),
          version: line(req.headers['x-groove-version-name'], 30),
          at: Date.now(),
          expireAt: expiresIn(30),
        });
        return res.status(200).json({ ok: true });
      }

      const rawList = Array.isArray(body.events)
        ? body.events
        : body.type
          ? [body]
          : body.event
            ? [body.event]
            : [];

      if (rawList.length === 0) {
        return res.status(400).json({ error: 'events array or event object required.' });
      }

      const now = Date.now();
      const cleanedEvents = rawList.slice(0, 100).map((item) => {
        const type = String(item?.type || 'unknown').trim().slice(0, 64);
        const eventId = String(item?.eventId || crypto.randomUUID()).trim().slice(0, 96);
        const ts = sanitizeFiniteInt(item?.timestamp, now, 1_000_000_000_000, now + 60_000);
        const meta =
          item?.metadata && typeof item.metadata === 'object' && !Array.isArray(item.metadata)
            ? Object.fromEntries(
                Object.entries(item.metadata)
                  .slice(0, 20)
                  .map(([k, v]) => [String(k).slice(0, 48), String(v ?? '').slice(0, 200)])
              )
            : {};

        return {
          eventId,
          userId: actor.actorId,
          deviceId: actor.deviceId,
          type,
          targetId: item?.targetId != null ? String(item.targetId).slice(0, 160) : null,
          targetTitle: item?.targetTitle != null ? String(item.targetTitle).slice(0, 200) : null,
          targetSubtitle: item?.targetSubtitle != null ? String(item.targetSubtitle).slice(0, 200) : null,
          numericValue: sanitizeFiniteInt(item?.numericValue, 0, -1_000_000_000, 1_000_000_000),
          metadata: meta,
          timestamp: ts,
          recordedAt: now,
          expireAt: expiresIn(60),
        };
      });

      // Plays live in play_history. Older apps also sent one of these every 15 seconds of a song.
      const persistentEvents = cleanedEvents.filter((ev) => !NOT_KEPT.has(ev.type));
      if (persistentEvents.length > 0) {
        const bulkOps = persistentEvents.map((ev) => ({
          updateOne: {
            filter: { userId: actor.actorId, eventId: ev.eventId },
            update: { $setOnInsert: ev },
            upsert: true,
          },
        }));
        await eventsCol.bulkWrite(bulkOps, { ordered: false }).catch((err) => {
          if (err?.code !== 11000 && !err?.writeErrors) throw err;
        });
      }

      // Handle admin message dismissals atomically
      const dismissIds = cleanedEvents
        .filter((ev) => ev.type === 'admin_message_dismiss' && ev.targetId)
        .map((ev) => ev.targetId.trim());
      if (dismissIds.length > 0) {
        const dismissOps = dismissIds.map((messageId) => ({
          updateOne: {
            filter: { userId: actor.actorId, messageId },
            update: { $setOnInsert: { userId: actor.actorId, messageId, dismissedAt: now } },
            upsert: true,
          },
        }));
        await db.collection('broadcast_dismissals').bulkWrite(dismissOps, { ordered: false }).catch(() => {});
      }

      let latestHeartbeat = null;
      const searchOps = [];
      for (const ev of cleanedEvents) {
        if (ev.type === 'playback_heartbeat') {
          latestHeartbeat = ev;
        } else if (ev.type === 'search_submit' && ev.targetTitle) {
          const query = ev.targetTitle.trim().slice(0, 160);
          if (query) {
            searchOps.push({
              updateOne: {
                filter: { userId: actor.actorId, query },
                update: {
                  $set: { searchedAt: ev.timestamp, deviceId: actor.deviceId, updatedAt: now },
                  $setOnInsert: { userId: actor.actorId, query },
                },
                upsert: true,
              },
            });
          }
        } else if (ev.type === 'search_history_remove' && ev.targetTitle) {
          searchOps.push({
            deleteOne: { filter: { userId: actor.actorId, query: ev.targetTitle.trim().slice(0, 160) } },
          });
        } else if (ev.type === 'search_history_clear') {
          searchOps.push({
            deleteMany: { filter: { userId: actor.actorId } },
          });
          // The library keeps its own copy of recent searches: forget those too, on every device.
          await db.collection('cloud_vaults').updateOne({ userId: actor.actorId }, { $set: { recentSearches: [], searchesClearedAt: ev.timestamp } });
        }
      }

      if (searchOps.length > 0) {
        await searchesCol.bulkWrite(searchOps, { ordered: false }).catch(() => {});
      }

      if (latestHeartbeat) {
        if (latestHeartbeat.targetTitle && latestHeartbeat.metadata?.isPlaying !== 'clear') {
          await touchUserPresence(db, actor.userId, req, {
            nowPlaying: {
              trackId: latestHeartbeat.targetId || '',
              title: latestHeartbeat.targetTitle,
              artist: latestHeartbeat.targetSubtitle || 'Unknown Artist',
              durationMs: latestHeartbeat.numericValue || 0,
              isPlaying: latestHeartbeat.metadata?.isPlaying !== 'false',
            },
          });
        } else {
          await touchUserPresence(db, actor.userId, req, { nowPlaying: null });
        }
      } else {
        await touchUserPresence(db, actor.userId, req);
      }

      const activeMessages = await fetchActiveBroadcastMessages(db, {
        userId: actor.userId,
        actorId: actor.actorId,
        platform: detectClientPlatform(req),
      });

      return res.status(201).json({
        recordedCount: cleanedEvents.length,
        acknowledgedIds: cleanedEvents.map((e) => e.eventId),
        activeMessages,
      });
    }

    const actor = await resolveActor(db, req, res);
    if (!actor) return;
    if (req.query?.handoff) {
      // Only something left on another device, and only if it's recent.
      const h = actor.user?.handoff;
      const elsewhere = h && h.deviceId !== actor.deviceId && Date.now() - Number(h.at || 0) < HANDOFF_MS;
      res.setHeader('Cache-Control', 'no-store');
      return res.status(200).json({ handoff: elsewhere ? { track: h.track, queue: h.queue || [], positionMs: h.positionMs, platform: h.platform, at: h.at } : null });
    }

    const [totalEvents, recentEvents, breakdown, recentSearches] = await Promise.all([
      eventsCol.countDocuments({ userId: actor.actorId }),
      eventsCol
        .find({ userId: actor.actorId })
        .sort({ timestamp: -1 })
        .limit(100)
        .project({ _id: 0 })
        .toArray(),
      eventsCol
        .aggregate([
          { $match: { userId: actor.actorId } },
          { $group: { _id: '$type', count: { $sum: 1 }, lastAt: { $max: '$timestamp' } } },
          { $sort: { count: -1 } },
          { $limit: 40 },
        ])
        .toArray(),
      searchesCol
        .find({ userId: actor.actorId })
        .sort({ searchedAt: -1 })
        .limit(50)
        .project({ _id: 0, query: 1, searchedAt: 1 })
        .toArray(),
    ]);

    return res.status(200).json({
      totalEvents,
      eventBreakdown: breakdown.map((b) => ({ type: b._id, count: b.count, lastAt: b.lastAt })),
      recentEvents,
      recentSearches,
    });
  } catch (err) {
    const status = err?.status === 400 ? 400 : 500;
    return res.status(status).json({ error: status === 400 ? err.message : 'Activity telemetry endpoint failed.' });
  }
}
