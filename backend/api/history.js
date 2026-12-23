import { getDb } from '../lib/db.js';
import { resolveActor } from '../lib/auth.js';
import { enforceMinClientVersion, handleCorsAndMethod, readJsonBody, sanitizeFiniteInt, touchUserPresence } from '../lib/http.js';
import { checkRateLimit } from '../lib/rateLimit.js';

/*
 * What a listener has played.
 *   POST { trackId, title, …, playSessionId, durationPlayedMs }   one play; the apps send it when a
 *        song is properly started and once more when it ends (same playSessionId: same record)
 *   POST { plays: [...] }                                          several at once (after being offline)
 *   GET                                                            everything so far
 *   GET ?year=2026&tz=330                                          that year only, with months, hours
 *        and days in the listener's own time (tz: minutes ahead of UTC)
 */

/** Playing time that is safe to add up. */
const MS = { $cond: [{ $and: [{ $isNumber: '$durationPlayedMs' }, { $gte: ['$durationPlayedMs', 0] }] }, '$durationPlayedMs', 0] };

function cleanPlay(raw, actor, now) {
  const trackId = String(raw?.trackId || '').trim().slice(0, 120);
  const title = String(raw?.title || '').trim();
  if (!trackId || !title) return null;
  const text = (v, max) => (typeof v === 'string' && v.trim() ? v.trim().slice(0, max) : null);
  return {
    playSessionId: text(raw.playSessionId, 80),
    durationPlayedMs: sanitizeFiniteInt(raw.durationPlayedMs, 0, 0, 86_400_000),
    fields: {
      userId: actor.actorId,
      trackId,
      title: title.slice(0, 180),
      artist: text(raw.artist, 140) || 'Unknown Artist',
      album: text(raw.album, 160),
      durationMs: sanitizeFiniteInt(raw.durationMs, 0, 0, 86_400_000),
      artworkUrl: typeof raw.artworkUrl === 'string' && /^https?:\/\//i.test(raw.artworkUrl) ? raw.artworkUrl.slice(0, 500) : null,
      sourceType: text(raw.sourceType, 24) || 'STREAM',
      completed: Boolean(raw.completed),
      playedAt: sanitizeFiniteInt(raw.playedAt, now, 1_000_000_000_000, now + 60_000),
      updatedAt: now,
    },
  };
}

/** Longest run of days in a row, from a sorted list of day numbers. */
export function longestRun(days) {
  let best = 0;
  let run = 0;
  let prev = null;
  for (const d of days) {
    run = prev !== null && d === prev + 1 ? run + 1 : 1;
    best = Math.max(best, run);
    prev = d;
  }
  return best;
}

/** Start and end of a year in the listener's own time, as UTC milliseconds. */
export function yearRange(year, tzMinutes) {
  const shift = tzMinutes * 60_000;
  return { from: Date.UTC(year, 0, 1) - shift, to: Date.UTC(year + 1, 0, 1) - shift };
}

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'POST'])) return;
  if (enforceMinClientVersion(req, res)) return;
  if (checkRateLimit(req, res, 'history_api', 120, 60 * 1000)) return;

  try {
    const db = await getDb();
    const history = db.collection('play_history');

    if (req.method === 'POST') {
      const body = await readJsonBody(req);
      const actor = await resolveActor(db, req, res, body);
      if (!actor) return;
      const now = Date.now();
      const plays = (Array.isArray(body.plays) ? body.plays.slice(0, 100) : [body]).map((p) => cleanPlay(p, actor, now)).filter(Boolean);
      if (!plays.length) return res.status(400).json({ error: 'trackId and title are required.' });

      await history.bulkWrite(
        plays.map(({ playSessionId, durationPlayedMs, fields }) =>
          playSessionId
            ? {
                updateOne: {
                  filter: { userId: actor.actorId, playSessionId },
                  update: { $set: { ...fields, playSessionId }, $max: { durationPlayedMs }, $setOnInsert: { createdAt: now } },
                  upsert: true,
                },
              }
            : { insertOne: { document: { ...fields, durationPlayedMs, createdAt: now } } }
        ),
        { ordered: false }
      );

      const last = plays[plays.length - 1];
      if (!Array.isArray(body.plays)) {
        await touchUserPresence(db, actor.userId, req, { nowPlaying: { ...last.fields, isPlaying: !last.fields.completed } });
      }
      return res.status(201).json({ recorded: true, count: plays.length, playSessionId: last.playSessionId, durationPlayedMs: last.durationPlayedMs });
    }

    const actor = await resolveActor(db, req, res);
    if (!actor) return;
    const year = sanitizeFiniteInt(req.query?.year, 0, 0, 9999);
    const tz = sanitizeFiniteInt(req.query?.tz, 0, -840, 840);
    const range = year >= 2020 ? yearRange(year, tz) : null;
    const match = { userId: actor.actorId, ...(range ? { playedAt: { $gte: range.from, $lt: range.to } } : {}) };
    const local = { $toDate: { $add: ['$playedAt', tz * 60_000] } };
    const sum = { plays: { $sum: 1 }, listeningMs: { $sum: MS } };

    const [totals, topArtists, topTracks, recent, months, hours, days] = await Promise.all([
      history.aggregate([{ $match: match }, { $group: { _id: null, ...sum, artists: { $addToSet: '$artist' }, first: { $min: '$playedAt' } } }]).toArray(),
      history.aggregate([{ $match: match }, { $group: { _id: '$artist', ...sum } }, { $sort: { listeningMs: -1, plays: -1 } }, { $limit: 10 }]).toArray(),
      history
        .aggregate([
          { $match: match },
          { $sort: { playedAt: -1 } },
          { $group: { _id: '$trackId', title: { $first: '$title' }, artist: { $first: '$artist' }, artworkUrl: { $first: '$artworkUrl' }, durationMs: { $first: '$durationMs' }, ...sum } },
          { $sort: { plays: -1, listeningMs: -1 } },
          { $limit: 20 },
        ])
        .toArray(),
      range ? [] : history.find(match).sort({ playedAt: -1 }).limit(100).project({ _id: 0 }).toArray(),
      range ? history.aggregate([{ $match: match }, { $group: { _id: { $month: local }, ...sum } }]).toArray() : [],
      range ? history.aggregate([{ $match: match }, { $group: { _id: { $hour: local }, ...sum } }]).toArray() : [],
      range ? history.aggregate([{ $match: match }, { $group: { _id: { $floor: { $divide: [{ $add: ['$playedAt', tz * 60_000] }, 86_400_000] } }, ...sum } }, { $sort: { _id: 1 } }]).toArray() : [],
    ]);

    const totalListeningMs = Number(totals[0]?.listeningMs || 0);
    const slots = (rows, count, offset) => {
      const out = new Array(count).fill(0);
      for (const r of rows) if (r._id - offset >= 0 && r._id - offset < count) out[r._id - offset] = Number(r.listeningMs || 0);
      return out;
    };
    const bestDay = days.reduce((m, d) => (d.listeningMs > (m?.listeningMs || 0) ? d : m), null);

    return res.status(200).json({
      totalPlays: Number(totals[0]?.plays || 0),
      totalListeningMs,
      totalListeningMinutes: Math.round(totalListeningMs / 60000),
      topArtists: topArtists.map((a) => ({ artist: a._id, plays: a.plays, listeningMs: Number(a.listeningMs || 0) })),
      topTracks: topTracks.map((t) => ({ trackId: t._id, title: t.title, artist: t.artist, artworkUrl: t.artworkUrl, durationMs: t.durationMs || 0, plays: t.plays, listeningMs: Number(t.listeningMs || 0) })),
      recentPlays: recent,
      ...(range
        ? {
            year,
            artistCount: (totals[0]?.artists || []).length,
            firstPlayAt: Number(totals[0]?.first || 0),
            byMonth: slots(months, 12, 1),
            byHour: slots(hours, 24, 0),
            daysListened: days.length,
            longestStreak: longestRun(days.map((d) => d._id)),
            bestDay: bestDay ? { day: bestDay._id * 86_400_000, listeningMs: Number(bestDay.listeningMs || 0) } : null,
          }
        : {}),
    });
  } catch (err) {
    const status = err?.status === 400 ? 400 : 500;
    return res.status(status).json({ error: status === 400 ? err.message : 'Play history endpoint failed.' });
  }
}
