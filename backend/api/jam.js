import crypto from 'node:crypto';
import { getDb } from '../lib/db.js';
import { currentUser } from '../lib/auth.js';
import { enforceMinClientVersion, expiresIn, handleCorsAndMethod, readJsonBody, sanitizeFiniteInt } from '../lib/http.js';
import { checkRateLimit } from '../lib/rateLimit.js';

/*
 * Jam: one room, one queue, everyone at the same second.
 *
 *   GET  ?public=1                    live public rooms
 *   GET  ?code=ABC123[&qrev=7]        the room; the queue is left out when the app already has it
 *   POST { queue, currentIndex, positionMs, isPlaying, isPublic?, title? }     open a room
 *   PUT  { roomCode, action, … }
 *     anyone  join · leave · add_track { track, next? } · vote { key } · remove_track { key } (your own)
 *             react { emoji } · game_answer
 *     host    state { currentIndex, positionMs, isPlaying, at } · queue { queue, known } · play { key }
 *             remove_track { key } · kick { userId } · handover { userId } · say { text } · game_start · game_end
 *
 * The queue belongs to the room, not to the host's phone. The host's app tells the room what it
 * changed and which songs it knew about; songs a guest added in the meantime are kept.
 *
 * Timing: `positionMs` was true at `stateAt` on the server's clock, and every answer carries
 * `serverNow`. An app works out its own distance from that clock and is within a fraction of a
 * second of everyone else, however slow the network is.
 */
const MAX_QUEUE = 150;
const MAX_PEOPLE = 50;
/** Someone who hasn't been heard from for this long has left. */
const AWAY_MS = 45_000;
const HOST_AWAY_MS = 75_000;

function randomRoomCode() {
  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  return Array.from(crypto.randomBytes(6), (b) => chars[b % chars.length]).join('');
}
const newKey = () => crypto.randomBytes(5).toString('hex');

function sanitizeTrack(raw) {
  // A file on someone's device can't play on anyone else's.
  if (!raw || typeof raw !== 'object' || !raw.id || !raw.title || raw.sourceType === 'LOCAL') return null;
  return {
    id: String(raw.id).slice(0, 120),
    title: String(raw.title).slice(0, 180),
    artist: String(raw.artist || 'Unknown Artist').slice(0, 140),
    album: raw.album ? String(raw.album).slice(0, 160) : null,
    artworkUrl: typeof raw.artworkUrl === 'string' && /^https?:\/\//i.test(raw.artworkUrl) ? raw.artworkUrl.slice(0, 500) : null,
    durationMs: sanitizeFiniteInt(raw.durationMs, 0, 0, 86_400_000),
    sourceType: 'STREAM',
  };
}

/** A "finish the line" quiz the host starts (questions come from /api/ai task "quiz"). */
function sanitizeQuestion(raw) {
  if (!raw || typeof raw !== 'object') return null;
  const options = (Array.isArray(raw.options) ? raw.options : []).map((o) => String(o || '').slice(0, 120)).filter(Boolean);
  const answer = Number(raw.answer);
  const start = String(raw.start || '').slice(0, 200);
  if (options.length !== 4 || !Number.isInteger(answer) || answer < 0 || answer > 3 || !start) return null;
  return { title: String(raw.title || '').slice(0, 180), artist: String(raw.artist || '').slice(0, 140), start, options, answer };
}

/** Songs still to come, most wanted first. Songs with the same votes keep their order. */
export function orderByVotes(queue, currentIndex) {
  const played = queue.slice(0, currentIndex + 1);
  const next = queue.slice(currentIndex + 1).map((t, i) => ({ t, i, v: (t.votes || []).length }));
  return [...played, ...next.sort((a, b) => b.v - a.v || a.i - b.i).map((x) => x.t)];
}

/**
 * The room's queue after the host changed theirs. `known` are the songs the host's app had seen:
 * anything else in the room was added by a guest a moment ago and stays.
 */
export function mergeHostQueue(roomQueue, hostTracks, known) {
  const seen = new Set((known || []).map(String));
  const left = [...roomQueue];
  const out = hostTracks.map((t) => {
    const i = left.findIndex((r) => (t.key ? r.key === t.key : r.id === t.id));
    if (i < 0) return { ...t, key: newKey(), votes: [] };
    const [was] = left.splice(i, 1);
    return { ...was, ...t, key: was.key, votes: was.votes || [] };
  });
  return [...out, ...left.filter((r) => !seen.has(r.key))].slice(0, MAX_QUEUE);
}

const active = (room, now) => (room.participants || []).filter((p) => now - Number(p.seenAt || p.joinedAt || 0) < AWAY_MS);

export function view(room, me, { now = Date.now(), qrev = -1, extra = {} } = {}) {
  const queue = Array.isArray(room.queue) ? room.queue : [];
  const current = queue[room.currentIndex || 0] || null;
  const stateAt = Number(room.stateAt || room.updatedAt || now);
  const rate = Number(room.rate) || 1;
  const at = Number(room.positionMs || 0) + (room.isPlaying ? Math.max(0, now - stateAt) * rate : 0);
  const people = active(room, now);
  return {
    roomCode: room.roomCode,
    title: room.title || null,
    isPublic: !!room.isPublic,
    hostUserId: room.hostUserId,
    hostName: room.hostName,
    isHost: room.hostUserId === me,
    isPlaying: !!room.isPlaying,
    currentIndex: room.currentIndex || 0,
    currentKey: current?.key || null,
    // Whole milliseconds: at another speed the sum has a fraction, and apps up to 6.3.0 fall over that.
    positionMs: Math.round(Number(room.positionMs || 0)),
    stateAt: Math.round(stateAt),
    rate,
    serverNow: now,
    effectivePositionMs: Math.round(current?.durationMs ? Math.min(at, current.durationMs) : at),
    queueRev: room.queueRev || 0,
    ...(qrev === (room.queueRev || 0)
      ? { queueSame: true }
      : { queue: queue.map(({ votes, ...t }) => ({ ...t, votes: (votes || []).length, voted: (votes || []).includes(me), mine: t.addedById === me })) }),
    participants: people.map((p) => ({ userId: p.userId, name: p.name, joinedAt: p.joinedAt, isHost: p.userId === room.hostUserId })),
    pulses: (room.pulses || []).filter((p) => now - p.at < 20_000),
    latestPulse: room.pulses?.length ? room.pulses[room.pulses.length - 1] : null,
    // Answers stay on the server until someone answers.
    game: room.game ? { ...room.game, questions: (room.game.questions || []).map(({ answer, ...q }) => q) } : null,
    createdAt: room.createdAt,
    updatedAt: room.updatedAt,
    ...extra,
  };
}

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'POST', 'PUT'])) return;
  if (enforceMinClientVersion(req, res)) return;
  if (req.method === 'GET' && checkRateLimit(req, res, 'jam_read', 120, 60 * 1000)) return;
  if (req.method !== 'GET' && checkRateLimit(req, res, 'jam_write', 120, 60 * 1000)) return;

  try {
    const db = await getDb();
    const me = await currentUser(db, req, res);
    if (!me) return;
    res.setHeader('Cache-Control', 'no-store');
    const rooms = db.collection('jam_rooms');
    const now = Date.now();
    const alive = { expireAt: expiresIn(0.25) }; // six hours after the last sign of life

    if (req.method === 'GET' && req.query?.public) {
      const live = await rooms
        .find({ isPublic: true, updatedAt: { $gte: now - 5 * 60 * 1000 } }, { projection: { _id: 0, game: 0 } })
        .sort({ updatedAt: -1 })
        .limit(40)
        .toArray();
      return res.status(200).json({
        rooms: live
          .filter((r) => active(r, now).length && !(r.kicked || []).includes(me.id))
          .map((r) => {
            const t = r.queue?.[r.currentIndex || 0];
            return { roomCode: r.roomCode, title: r.title || `${r.hostName}'s room`, hostName: r.hostName, listeners: active(r, now).length, isPlaying: !!r.isPlaying, nowPlaying: t ? { title: t.title, artist: t.artist, artworkUrl: t.artworkUrl } : null };
          }),
      });
    }

    if (req.method === 'GET') {
      const code = String(req.query?.code || '').trim().toUpperCase();
      if (!/^[A-Z0-9]{4,12}$/.test(code)) return res.status(400).json({ error: 'That isn’t a room code.' });
      let room = await rooms.findOne({ roomCode: code });
      if (!room) return res.status(404).json({ error: 'This Jam has ended.', ended: true });
      const mine = (room.participants || []).find((p) => p.userId === me.id);
      if (mine && now - Number(mine.seenAt || 0) > 12_000) {
        await rooms.updateOne({ roomCode: code, 'participants.userId': me.id }, { $set: { 'participants.$.seenAt': now, updatedAt: now, ...alive } });
        mine.seenAt = now;
      }
      // The host's app is gone: whoever has been here longest takes over, so the music goes on.
      const host = (room.participants || []).find((p) => p.userId === room.hostUserId);
      if (mine && room.hostUserId !== me.id && (!host || now - Number(host.seenAt || host.joinedAt || 0) > HOST_AWAY_MS)) {
        const heir = active(room, now).filter((p) => p.userId !== room.hostUserId).sort((a, b) => a.joinedAt - b.joinedAt)[0];
        if (heir) {
          await rooms.updateOne({ roomCode: code, hostUserId: room.hostUserId }, { $set: { hostUserId: heir.userId, hostName: heir.name }, $pull: { participants: { userId: room.hostUserId } } });
          room = await rooms.findOne({ roomCode: code });
        }
      }
      return res.status(200).json(view(room, me.id, { now, qrev: sanitizeFiniteInt(req.query?.qrev, -1, -1) }));
    }

    const body = await readJsonBody(req);

    if (req.method === 'POST') {
      const queue = (Array.isArray(body.queue) ? body.queue : []).slice(0, MAX_QUEUE).map(sanitizeTrack).filter(Boolean).map((t) => ({ ...t, key: newKey(), votes: [] }));
      const playing = queue.findIndex((t) => t.id === String(body.currentId || ''));
      const room = {
        roomCode: randomRoomCode(),
        hostUserId: me.id,
        hostName: me.username,
        isPlaying: Boolean(body.isPlaying) && queue.length > 0,
        currentIndex: playing >= 0 ? playing : sanitizeFiniteInt(body.currentIndex, 0, 0, Math.max(0, queue.length - 1)),
        positionMs: sanitizeFiniteInt(body.positionMs, 0, 0, 86_400_000),
        stateAt: now,
        queue,
        queueRev: 1,
        participants: [{ userId: me.id, name: me.username, joinedAt: now, seenAt: now }],
        pulses: [],
        kicked: [],
        isPublic: body.isPublic === true,
        title: String(body.title || '').replace(/\s+/g, ' ').trim().slice(0, 60) || (body.isPublic === true ? `${me.username}'s room` : null),
        createdAt: now,
        updatedAt: now,
        ...alive,
      };
      await rooms.insertOne({ ...room });
      return res.status(201).json(view(room, me.id, { now }));
    }

    const code = String(body.roomCode || '').trim().toUpperCase();
    if (!code) return res.status(400).json({ error: 'Which room?' });
    const action = String(body.action || 'sync');
    let room = await rooms.findOne({ roomCode: code });
    if (!room) return res.status(404).json({ error: 'This Jam has ended.', ended: true });
    const isHost = room.hostUserId === me.id;
    const inRoom = (room.participants || []).some((p) => p.userId === me.id);
    const answer = async (extra) => res.status(200).json(view(await rooms.findOne({ roomCode: code }), me.id, { extra }));
    const hostOnly = () => {
      if (isHost) return false;
      res.status(403).json({ error: 'Only the host can do that.' });
      return true;
    };
    /** Changes the queue without losing someone else's change made at the same moment. */
    const changeQueue = async (change) => {
      for (let attempt = 0; attempt < 6; attempt++) {
        const r = attempt ? await rooms.findOne({ roomCode: code }) : room;
        if (!r) return false;
        const next = change(r);
        if (!next) return false;
        const done = await rooms.updateOne(
          { roomCode: code, queueRev: r.queueRev ?? { $exists: false } },
          { $set: { ...next, queueRev: (r.queueRev || 0) + 1, queueBy: me.id, updatedAt: now, ...alive } }
        );
        if (done.modifiedCount) return true;
      }
      return false;
    };
    const pulse = (p) => rooms.updateOne({ roomCode: code }, { $push: { pulses: { $each: [{ id: newKey(), from: me.username, userId: me.id, at: now, ...p }], $slice: -20 } }, $set: { updatedAt: now, ...alive } });

    if (action === 'join') {
      if ((room.kicked || []).includes(me.id)) return res.status(403).json({ error: 'The host has removed you from this room.' });
      if (!inRoom && active(room, now).length >= MAX_PEOPLE) return res.status(400).json({ error: 'This room is full.' });
      const others = active(room, now).filter((p) => p.userId !== me.id);
      const before = (room.participants || []).find((p) => p.userId === me.id);
      await rooms.updateOne({ roomCode: code }, { $set: { participants: [...others, { userId: me.id, name: me.username, joinedAt: before?.joinedAt || now, seenAt: now }], updatedAt: now, ...alive } });
      if (!before) await pulse({ emoji: '👋' });
      return answer();
    }
    if (!inRoom && action !== 'leave') return res.status(403).json({ error: 'Join the room first.' });

    switch (action) {
      case 'leave': {
        const others = active(room, now).filter((p) => p.userId !== me.id).sort((a, b) => a.joinedAt - b.joinedAt);
        if (!others.length) await rooms.deleteOne({ roomCode: code });
        else await rooms.updateOne({ roomCode: code }, { $set: { participants: others, updatedAt: now, ...(isHost ? { hostUserId: others[0].userId, hostName: others[0].name } : {}) } });
        return res.status(200).json({ left: true });
      }
      case 'add_track': {
        const track = sanitizeTrack(body.track);
        if (!track) return res.status(400).json({ error: 'Songs from files on your device can’t play in a Jam.' });
        if ((room.queue || []).length >= MAX_QUEUE) return res.status(400).json({ error: 'The queue is full.' });
        if ((room.queue || []).slice(room.currentIndex || 0).some((t) => t.id === track.id)) return res.status(400).json({ error: 'That song is already coming up.' });
        await changeQueue((r) => {
          const queue = [...(r.queue || [])];
          const song = { ...track, key: newKey(), votes: [], addedBy: me.username, addedById: me.id };
          if (body.next === true && isHost) queue.splice((r.currentIndex || 0) + 1, 0, song);
          else queue.push(song);
          return { queue };
        });
        return answer();
      }
      case 'vote':
        await changeQueue((r) => {
          const i = (r.queue || []).findIndex((t) => t.key === body.key);
          if (i <= (r.currentIndex || 0)) return null;
          const t = r.queue[i];
          const votes = (t.votes || []).includes(me.id) ? t.votes.filter((v) => v !== me.id) : [...(t.votes || []), me.id];
          return { queue: orderByVotes(r.queue.map((x, j) => (j === i ? { ...x, votes } : x)), r.currentIndex || 0) };
        });
        return answer();
      case 'remove_track':
        await changeQueue((r) => {
          const i = (r.queue || []).findIndex((t) => t.key === body.key);
          if (i < 0 || i === (r.currentIndex || 0) || (!isHost && r.queue[i].addedById !== me.id)) return null;
          return { queue: r.queue.filter((_, j) => j !== i), currentIndex: i < (r.currentIndex || 0) ? r.currentIndex - 1 : r.currentIndex || 0 };
        });
        return answer();
      case 'react':
        await pulse({ emoji: String(body.emoji || '🔥').slice(0, 8) });
        return answer();
      case 'game_answer': {
        const game = room.game;
        const qi = Number(body.questionIndex);
        const choice = Number(body.choice);
        if (!game || game.id !== body.gameId || !Number.isInteger(qi) || !game.questions?.[qi]) return res.status(400).json({ error: 'That quiz has ended.' });
        const correct = game.questions[qi].answer === choice;
        const path = `game.scores.${String(me.id).replace(/[^A-Za-z0-9_-]/g, '')}`;
        const already = game.scores?.[String(me.id).replace(/[^A-Za-z0-9_-]/g, '')]?.answered || [];
        if (!already.includes(qi)) {
          await rooms.updateOne(
            { roomCode: code, 'game.id': game.id, [`${path}.answered`]: { $ne: qi } },
            { $set: { [`${path}.name`]: me.username }, $addToSet: { [`${path}.answered`]: qi }, $inc: { [`${path}.points`]: correct ? 100 : 0 } }
          );
        }
        return answer({ answerResult: { questionIndex: qi, correct, answer: game.questions[qi].answer } });
      }

      // ---------------------------------------------------------------- the host's part
      case 'state':
      case 'sync': {
        if (hostOnly()) return;
        // When this was true: the app's idea of the server's clock, if it is believable.
        const at = Number(body.at);
        const set = { updatedAt: now, stateAt: Number.isFinite(at) && at > now - 8_000 && at <= now + 500 ? Math.min(at, now) : now, ...alive };
        if (typeof body.isPlaying === 'boolean') set.isPlaying = body.isPlaying;
        // Slowed or sped up: everyone hears it at the host's speed.
        if (Number(body.rate) > 0) set.rate = Math.max(0.5, Math.min(2, Number(body.rate)));
        if (Number.isFinite(Number(body.positionMs))) set.positionMs = sanitizeFiniteInt(body.positionMs, 0, 0, 86_400_000);
        const byKey = body.currentKey ? (room.queue || []).findIndex((t) => t.key === body.currentKey) : -1;
        if (byKey >= 0) set.currentIndex = byKey;
        else if (Number.isFinite(Number(body.currentIndex))) set.currentIndex = sanitizeFiniteInt(body.currentIndex, 0, 0, Math.max(0, (Array.isArray(body.queue) ? body.queue : room.queue || []).length - 1));
        if (Array.isArray(body.queue)) {
          // Older apps send their whole queue every time and know nothing of keys.
          const tracks = body.queue.map(sanitizeTrack).filter(Boolean);
          await changeQueue((r) => ({ queue: mergeHostQueue(r.queue || [], tracks, []) }));
        }
        await rooms.updateOne({ roomCode: code, hostUserId: me.id }, { $set: set });
        return answer();
      }
      case 'queue': {
        if (hostOnly()) return;
        const tracks = (Array.isArray(body.queue) ? body.queue : [])
          .map((raw) => {
            const t = sanitizeTrack(raw);
            return t ? { ...t, ...(raw.key ? { key: String(raw.key).slice(0, 20) } : {}) } : null;
          })
          .filter(Boolean);
        await changeQueue((r) => {
          const queue = mergeHostQueue(r.queue || [], tracks, Array.isArray(body.known) ? body.known : []);
          const current = queue.findIndex((t) => (body.currentKey ? t.key === body.currentKey : t.id === String(body.currentId || '')));
          return { queue, currentIndex: current >= 0 ? current : Math.min(r.currentIndex || 0, Math.max(0, queue.length - 1)) };
        });
        return answer();
      }
      case 'kick': {
        if (hostOnly()) return;
        const id = String(body.userId || '');
        if (id && id !== me.id) await rooms.updateOne({ roomCode: code }, { $pull: { participants: { userId: id } }, $addToSet: { kicked: id } });
        return answer();
      }
      case 'handover': {
        if (hostOnly()) return;
        const to = active(room, now).find((p) => p.userId === String(body.userId || ''));
        if (!to) return res.status(400).json({ error: 'They’ve left the room.' });
        await rooms.updateOne({ roomCode: code }, { $set: { hostUserId: to.userId, hostName: to.name, updatedAt: now } });
        await pulse({ emoji: '🎧', text: `${to.name} is the host now` });
        return answer();
      }
      case 'say': {
        // The AI DJ's line, heard by the whole room.
        if (hostOnly()) return;
        const text = String(body.text || '').replace(/\s+/g, ' ').trim().slice(0, 300);
        if (text) await pulse({ emoji: '🎙️', text, dj: true });
        return answer();
      }
      case 'game_start': {
        if (hostOnly()) return;
        const questions = (Array.isArray(body.questions) ? body.questions : []).slice(0, 12).map(sanitizeQuestion).filter(Boolean);
        if (questions.length < 3) return res.status(400).json({ error: 'A quiz needs at least 3 questions.' });
        await rooms.updateOne({ roomCode: code }, { $set: { game: { id: newKey(), kind: 'finish_the_line', questions, startedAt: now, scores: {} }, updatedAt: now } });
        return answer();
      }
      case 'game_end':
        if (hostOnly()) return;
        await rooms.updateOne({ roomCode: code }, { $unset: { game: '' } });
        return answer();
      default:
        return res.status(400).json({ error: 'Unknown action.' });
    }
  } catch (err) {
    const status = err?.status === 400 ? 400 : 500;
    return res.status(status).json({ error: status === 400 ? err.message : 'Jam isn’t working right now.' });
  }
}
