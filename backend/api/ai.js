import { getDb } from '../lib/db.js';
import { resolveActor } from '../lib/auth.js';
import { enforceMinClientVersion, expiresIn, handleCorsAndMethod, isAdminUser, readJsonBody } from '../lib/http.js';
import { checkRateLimit } from '../lib/rateLimit.js';
import { AiUnavailableError, aiConfigured, generateJson, streamText } from '../lib/gemma.js';
import { buildChat, buildChatStream, buildDuo, buildPersonality, chatInput, chatStreamer, finishPersonality, hash, summarizeAi, TASKS } from '../lib/aiTasks.js';
import { pairKey, privacyOf } from '../lib/social.js';
import { ensureAiIndexes } from '../lib/publicPlaylists.js';
import crypto from 'node:crypto';

/*
 * Groove AI and shared lyrics timing (one function: the Hobby plan allows 12).
 *
 *   POST /api/ai { task, ...input }        → the task's reply (see lib/aiTasks.js)
 *   GET  /api/lyrics?videoId=…             → { offsetMs, votes }   (rewritten to ?task=lyrics_offset)
 *   POST /api/lyrics { videoId, offsetMs } → { saved }
 *   GET  /api/lyrics?videoId=…&words=<key>  → { lines } when each word of each line is sung
 *   POST /api/lyrics { videoId, words: { textKey, lines } } → { saved }
 *
 * AI needs a signed-in account. Each account gets AI_DAILY_LIMIT fresh answers a day (cached
 * answers are free), and Gemma keys come only from the GEMINI_API_KEYS environment variable.
 */

export const config = { maxDuration: 60, supportsResponseStreaming: true };

const DAILY_LIMIT = Number(process.env.AI_DAILY_LIMIT || 150);

// ------------------------------------------------------------------ lyrics timing
const VIDEO_ID = /^[A-Za-z0-9_-]{6,32}$/;
const MIN_OFFSET = -30_000;
const MAX_OFFSET = 60_000;
export const AGREE_WINDOW_MS = 1_000;
export const MIN_VOTES = 2;

/** Median of the submitted offsets, if enough of them agree with it; otherwise null. */
export function agreedOffset(values) {
  const list = (Array.isArray(values) ? values : [])
    .filter((v) => v !== null && v !== undefined && v !== '')
    .map(Number)
    .filter((v) => Number.isFinite(v))
    .sort((a, b) => a - b);
  if (list.length < MIN_VOTES) return { offsetMs: null, votes: list.length };
  const mid = Math.floor(list.length / 2);
  const median = list.length % 2 ? list[mid] : Math.round((list[mid - 1] + list[mid]) / 2);
  const agreeing = list.filter((v) => Math.abs(v - median) <= AGREE_WINDOW_MS).length;
  if (agreeing < MIN_VOTES) return { offsetMs: null, votes: list.length };
  return { offsetMs: Math.round(median / 50) * 50, votes: agreeing };
}

/*
 * Lyrics timing fixes shared between listeners: once at least two agree (within a second of the
 * median), everyone gets that timing for the song.
 */
async function lyricsOffset(req, res, body) {
  if (checkRateLimit(req, res, 'lyrics_api', 90, 60 * 1000)) return;
  const db = await getDb();
  const col = db.collection('lyrics_offsets');

  if (req.method === 'GET') {
    const videoId = String(req.query?.videoId || '').trim();
    if (!VIDEO_ID.test(videoId)) return res.status(400).json({ error: 'A valid videoId is required.' });
    if (req.query?.words) {
      const doc = await db.collection('word_times').findOne({ videoId, textKey: String(req.query.words).slice(0, 40) }, { projection: { _id: 0, lines: 1 } });
      return res.status(200).json({ videoId, lines: doc?.lines || null });
    }
    const docs = await col.find({ videoId }, { projection: { _id: 0, offsetMs: 1 } }).limit(200).toArray();
    res.setHeader('Cache-Control', 'no-store');
    return res.status(200).json({ videoId, ...agreedOffset(docs.map((d) => d.offsetMs)) });
  }

  const actor = await resolveActor(db, req, res, body);
  if (!actor) return;
  if (!actor.isAuthenticated) return res.status(401).json({ error: 'Sign in to share lyrics timing.' });
  if (checkRateLimit(req, res, `lyrics_vote:${actor.userId}`, 30, 60 * 1000)) return;

  const videoId = String(body?.videoId || '').trim();
  if (!VIDEO_ID.test(videoId)) return res.status(400).json({ error: 'A valid videoId is required.' });

  if (body?.words) {
    // When each word is sung, worked out by one listener's PC and kept for everyone.
    const textKey = String(body.words.textKey || '').replace(/[^A-Za-z0-9_-]/g, '').slice(0, 40);
    const lines = (Array.isArray(body.words.lines) ? body.words.lines : []).slice(0, 400).map((l) => (Array.isArray(l) ? l.slice(0, 60).map((n) => Math.max(0, Math.min(3_600_000, Math.round(Number(n) || 0)))) : []));
    if (!textKey || !lines.length) return res.status(400).json({ error: 'Nothing to save.' });
    await db.collection('word_times').updateOne({ videoId, textKey }, { $setOnInsert: { videoId, textKey, lines, userId: actor.userId, createdAt: Date.now() } }, { upsert: true });
    return res.status(200).json({ saved: true });
  }

  if (body?.offsetMs === null || body?.offsetMs === undefined) {
    await col.deleteOne({ videoId, userId: actor.userId });
    return res.status(200).json({ saved: false });
  }
  const offsetMs = Number(body.offsetMs);
  if (!Number.isFinite(offsetMs) || offsetMs < MIN_OFFSET || offsetMs > MAX_OFFSET) {
    return res.status(400).json({ error: 'offsetMs is out of range.' });
  }
  await col.updateOne(
    { videoId, userId: actor.userId },
    { $set: { videoId, userId: actor.userId, offsetMs: Math.round(offsetMs), updatedAt: Date.now() } },
    { upsert: true }
  );
  return res.status(200).json({ saved: true });
}

// ------------------------------------------------------------------ AI
const todayKey = () => new Date().toISOString().slice(0, 10);
const nextResetAt = () => {
  const d = new Date();
  d.setUTCHours(24, 0, 0, 0);
  return d.getTime();
};

/** What the app shows in its AI credits ring. Admins have no daily cap. */
export function quotaView(used, admin, limit = DAILY_LIMIT) {
  return {
    used,
    limit,
    remaining: admin ? null : Math.max(0, limit - used),
    unlimited: !!admin,
    resetsAt: nextResetAt(),
  };
}

async function usedToday(db, userId) {
  const doc = await db.collection('ai_usage').findOne({ userId, day: todayKey() }, { projection: { count: 1 } });
  return Number(doc?.count || 0);
}

/** Counts one fresh answer; false when today's allowance is used up (admins are never capped). */
async function takeDailyAllowance(db, userId, admin = false) {
  const day = todayKey();
  const r = await db.collection('ai_usage').findOneAndUpdate(
    { userId, day },
    { $inc: { count: 1 }, $setOnInsert: { userId, day, createdAt: Date.now() } },
    { upsert: true, returnDocument: 'after' }
  );
  const doc = r && 'value' in r && !('count' in r) ? r.value : r;
  const used = Number(doc?.count || 0);
  return { allowed: admin || used <= DAILY_LIMIT, used: Math.min(used, admin ? used : DAILY_LIMIT) };
}

/** Gives back an answer that never came: an outage shouldn't use up anyone's day. */
async function refundAllowance(db, userId) {
  await db.collection('ai_usage').updateOne({ userId, day: todayKey(), count: { $gt: 0 } }, { $inc: { count: -1 } }).catch(() => {});
}

function logAi(db, entry) {
  if (!db) return;
  db.collection('ai_log')
    .insertOne({ ...entry, at: Date.now(), expireAt: expiresIn(90) })
    .catch(() => {});
}

export async function runAiTask(def, input, actor, { db, generate = generateJson, admin = false, task = '' } = {}) {
  const key = def.cacheKey?.(input, actor) || null;
  const summary = summarizeAi(task, input);
  if (key && db) {
    const hit = await db.collection('ai_cache').findOne({ key }, { projection: { _id: 0, value: 1, createdAt: 1 } });
    if (hit && Date.now() - (hit.createdAt || 0) < (def.maxAge || 0)) {
      logAi(db, { userId: actor.userId, task, summary, cached: true, ok: true });
      return { ...hit.value, cached: true };
    }
  }
  if (db) {
    const { allowed } = await takeDailyAllowance(db, actor.userId, admin);
    if (!allowed) {
      const err = new Error("You've used today's AI allowance. It resets at midnight (UTC).");
      err.status = 429;
      throw err;
    }
  }
  let answer;
  try {
    answer = await generate(def.build(input));
  } catch (err) {
    logAi(db, { userId: actor.userId, task, summary, cached: false, ok: false, error: String(err?.message || '').slice(0, 120) });
    if (db) await refundAllowance(db, actor.userId);
    if (err instanceof AiUnavailableError && def.fallback) return def.fallback(input);
    throw err;
  }
  const value = def.finish ? def.finish(answer, input) : answer;
  logAi(db, { userId: actor.userId, task, summary, cached: false, ok: true });
  if (key && db) {
    await db.collection('ai_cache').updateOne({ key }, { $set: { key, value, createdAt: Date.now(), expireAt: expiresIn(60) } }, { upsert: true }).catch(() => {});
  }
  return value;
}

// ------------------------------------------------------------------ AI chat
const CHAT_KEEP = 200; // messages kept per listener

function serializeChat(m) {
  return {
    id: m.id,
    role: m.role,
    text: m.text,
    songs: m.songs || [],
    tracks: m.tracks || [],
    playlist: m.playlist || null,
    followups: m.followups || [],
    createdAt: m.createdAt,
  };
}

const cleanTrack = (t) =>
  t && typeof t === 'object' && t.id && t.title
    ? {
        id: String(t.id).slice(0, 120),
        title: String(t.title).slice(0, 180),
        artist: String(t.artist || 'Unknown artist').slice(0, 140),
        album: t.album ? String(t.album).slice(0, 160) : null,
        artworkUrl: typeof t.artworkUrl === 'string' && /^https?:\/\//i.test(t.artworkUrl) ? t.artworkUrl.slice(0, 500) : null,
        durationMs: Math.round(Math.max(0, Math.min(86_400_000, Number(t.durationMs) || 0))),
      }
    : null;

/** The listener's plays, top artists, likes and playlists, for the chat's context. */
async function listenerContext(db, userId) {
  const [recentDocs, artistAgg, vault, follows] = await Promise.all([
    db.collection('play_history').find({ userId }).sort({ playedAt: -1 }).limit(80).project({ _id: 0, title: 1, artist: 1 }).toArray(),
    db
      .collection('play_history')
      .aggregate([{ $match: { userId } }, { $sort: { playedAt: -1 } }, { $limit: 600 }, { $group: { _id: '$artist', n: { $sum: 1 } } }, { $sort: { n: -1 } }, { $limit: 12 }])
      .toArray(),
    db.collection('cloud_vaults').findOne({ userId }, { projection: { _id: 0, likedTracks: 1, playlists: 1 } }),
    db.collection('artist_follows').find({ userId }, { projection: { _id: 0, name: 1 } }).sort({ followedAt: -1 }).limit(20).toArray(),
  ]);
  const seen = new Set();
  const recent = recentDocs.filter((d) => d.title && !seen.has(`${d.title}|${d.artist}`) && seen.add(`${d.title}|${d.artist}`)).slice(0, 30);
  return {
    recent,
    topArtists: artistAgg.map((a) => a._id).filter(Boolean),
    following: follows.map((f) => f.name).filter(Boolean),
    // The newest likes say most about someone now.
    liked: [...(vault?.likedTracks || [])].sort((a, b) => Number(b?.addedAt || 0) - Number(a?.addedAt || 0)).slice(0, 20),
    playlists: (vault?.playlists || []).slice(0, 20).map((p) => ({
      name: p?.name || 'Untitled',
      trackCount: Array.isArray(p?.tracks) ? p.tracks.length : 0,
      sample: (p?.tracks || []).slice(0, 4),
    })),
  };
}

async function runChat(db, actor, body, admin) {
  const chats = db.collection('ai_chat');
  const input = chatInput(body);
  const history = await chats.find({ userId: actor.userId }).sort({ createdAt: -1 }).limit(16).toArray();
  const now = Date.now();
  const userMsg = { id: crypto.randomBytes(8).toString('hex'), userId: actor.userId, role: 'user', text: input.message, createdAt: now };
  const ctx = await listenerContext(db, actor.userId);
  const def = { build: () => buildChat(input, ctx, history.reverse()) };
  const answer = await runAiTask(def, input, actor, { db, admin, task: 'chat' });
  await chats.insertOne(userMsg);
  const botMsg = {
    id: crypto.randomBytes(8).toString('hex'),
    userId: actor.userId,
    role: 'assistant',
    text: answer.reply,
    songs: answer.songs,
    playlist: answer.playlist,
    followups: answer.followups,
    createdAt: now + 1,
  };
  await chats.insertOne(botMsg);
  // Keep the newest messages only.
  const old = await chats.find({ userId: actor.userId }).sort({ createdAt: -1 }).skip(CHAT_KEEP).project({ _id: 1 }).toArray();
  if (old.length) await chats.deleteMany({ _id: { $in: old.map((o) => o._id) } });
  return { userMessage: serializeChat(userMsg), message: serializeChat(botMsg) };
}

/**
 * The chat, streamed (newer apps ask with stream=1). One JSON event per line:
 *   {t:'start'} · {t:'delta', text} as the reply is written · {t:'cards', kind:'songs'|'playlist'} once
 *   songs are coming · {t:'reset'} when another model starts over (clear what was shown) ·
 *   {t:'done', userMessage, message, quota} · or {t:'error', error}.
 */
async function runChatStream(db, actor, body, admin, res) {
  const chats = db.collection('ai_chat');
  const input = chatInput(body);
  const [{ allowed }, history, ctx] = await Promise.all([
    takeDailyAllowance(db, actor.userId, admin),
    chats.find({ userId: actor.userId }).sort({ createdAt: -1 }).limit(16).toArray(),
    listenerContext(db, actor.userId),
  ]);
  if (!allowed) return res.status(429).json({ error: "You've used today's AI allowance. It resets at midnight (UTC)." });
  const def = buildChatStream(input, ctx, history.reverse());
  const summary = summarizeAi('chat', input);

  res.statusCode = 200;
  res.setHeader('Content-Type', 'application/x-ndjson; charset=utf-8');
  res.setHeader('Cache-Control', 'no-store, no-transform');
  res.setHeader('X-Accel-Buffering', 'no');
  const send = (o) => res.write(JSON.stringify(o) + '\n');
  send({ t: 'start' });

  let streamer = chatStreamer(send);
  const onText = (piece, full) => streamer(piece, full);
  // The model stopped part-way and another one takes over: the app clears what it showed.
  const onRestart = () => {
    streamer = chatStreamer(send);
    send({ t: 'reset' });
  };

  try {
    const text = await streamText({ ...def, onText, onRestart });
    const answer = def.finishText(text);
    const now = Date.now();
    const userMsg = { id: crypto.randomBytes(8).toString('hex'), userId: actor.userId, role: 'user', text: input.message, createdAt: now };
    const botMsg = {
      id: crypto.randomBytes(8).toString('hex'),
      userId: actor.userId,
      role: 'assistant',
      text: answer.reply,
      songs: answer.songs,
      playlist: answer.playlist,
      followups: answer.followups,
      createdAt: now + 1,
    };
    await chats.insertMany([userMsg, botMsg]);
    const old = await chats.find({ userId: actor.userId }).sort({ createdAt: -1 }).skip(CHAT_KEEP).project({ _id: 1 }).toArray();
    if (old.length) await chats.deleteMany({ _id: { $in: old.map((o) => o._id) } });
    logAi(db, { userId: actor.userId, task: 'chat', summary, cached: false, ok: true });
    const quota = quotaView(Math.min(await usedToday(db, actor.userId), admin ? Infinity : DAILY_LIMIT), admin);
    send({ t: 'done', userMessage: serializeChat(userMsg), message: serializeChat(botMsg), quota });
  } catch (err) {
    logAi(db, { userId: actor.userId, task: 'chat', summary, cached: false, ok: false, error: String(err?.message || '').slice(0, 120) });
    await refundAllowance(db, actor.userId);
    send({ t: 'error', error: err instanceof AiUnavailableError || err?.status === 503 ? err.message : 'Groove AI hit a problem. Try again.' });
  }
  res.end();
}

/** A friend whose listening may be used (friends, and they share their listening). */
async function friendForAi(db, meId, friendId) {
  const f = await db.collection('friendships').findOne({ pair: pairKey(meId, friendId), status: 'accepted' }, { projection: { _id: 1 } });
  if (!f) {
    const err = new Error('You can only do this with friends.');
    err.status = 400;
    throw err;
  }
  const friend = await db.collection('users').findOne({ id: friendId }, { projection: { _id: 0, id: 1, username: 1, privacy: 1 } });
  return { friend, shares: !!friend && privacyOf(friend).showListening };
}

/** Music personality card: yours, or a friend's who shares their listening. Cached for a week. */
async function runPersonality(db, actor, body, admin) {
  let targetId = actor.userId;
  if (body.userId && String(body.userId) !== actor.userId) {
    const { friend, shares } = await friendForAi(db, actor.userId, String(body.userId));
    if (!shares) {
      const err = new Error('They keep their listening private.');
      err.status = 400;
      throw err;
    }
    targetId = friend.id;
  }
  const ctx = await listenerContext(db, targetId);
  const week = Math.floor(Date.now() / (7 * 86_400_000));
  const def = {
    // Nobody's name goes to Google.
    build: () => buildPersonality(ctx),
    finish: (r) => finishPersonality(r, targetId),
    cacheKey: () => hash(['personality', targetId, week]),
    maxAge: 7 * 86_400_000,
  };
  return runAiTask(def, { userId: targetId }, actor, { db, admin, task: 'personality' });
}

/** @Groove in a chat: songs for you and a friend. */
async function runDuo(db, actor, body, admin) {
  const { friend, shares } = await friendForAi(db, actor.userId, String(body.friendId || ''));
  const [mine, theirs] = await Promise.all([listenerContext(db, actor.userId), shares ? listenerContext(db, friend.id) : Promise.resolve({})]);
  const def = { build: () => buildDuo(mine, theirs, body.prompt) };
  return runAiTask(def, { friendId: friend.id, prompt: body.prompt }, actor, { db, admin, task: 'duo' });
}

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'POST'])) return;
  if (enforceMinClientVersion(req, res)) return;

  let task = String(req.query?.task || '').trim();
  try {
    if (req.method === 'GET') {
      if (task === 'lyrics_offset' || req.query?.videoId) return await lyricsOffset(req, res, null);
      if (task !== 'status' && task !== 'chat_history') return res.status(400).json({ error: 'Unknown request.' });
    }

    const body = req.method === 'POST' ? await readJsonBody(req) : {};
    task = task || String(body?.task || '').trim();
    if (task === 'lyrics_offset') return await lyricsOffset(req, res, body);

    const header = req.headers?.authorization || '';
    if (task === 'status' && !header.startsWith('Bearer ')) {
      return res.status(200).json({ enabled: aiConfigured(), dailyLimit: DAILY_LIMIT });
    }

    const isChat = task === 'chat' || task === 'chat_history' || task === 'chat_clear' || task === 'chat_tracks';
    const isContext = task === 'personality' || task === 'duo';
    const def = Object.prototype.hasOwnProperty.call(TASKS, task) ? TASKS[task] : null;
    if (!def && !isChat && !isContext && task !== 'status') return res.status(400).json({ error: 'Unknown AI task.' });
    if (checkRateLimit(req, res, 'ai_api', 60, 60 * 1000)) return;
    const db = await getDb();
    const actor = await resolveActor(db, req, res, body);
    if (!actor) return;
    if (!actor.isAuthenticated) return res.status(401).json({ error: 'Sign in to use Groove AI.' });
    void ensureAiIndexes(db);
    const admin = isAdminUser(actor.user);
    res.setHeader('Cache-Control', 'no-store');

    if (task === 'status') {
      return res.status(200).json({ enabled: aiConfigured(), dailyLimit: DAILY_LIMIT, quota: quotaView(Math.min(await usedToday(db, actor.userId), admin ? Infinity : DAILY_LIMIT), admin) });
    }
    if (task === 'chat_history') {
      const docs = await db.collection('ai_chat').find({ userId: actor.userId }).sort({ createdAt: -1 }).limit(80).toArray();
      return res.status(200).json({ messages: docs.reverse().map(serializeChat) });
    }
    if (task === 'chat_clear') {
      await db.collection('ai_chat').deleteMany({ userId: actor.userId });
      return res.status(200).json({ cleared: true });
    }
    if (task === 'chat_tracks') {
      // The app attaches the real, playable songs it found for a reply, so history shows cards.
      const id = String(body?.messageId || '').slice(0, 40);
      const tracks = (Array.isArray(body?.tracks) ? body.tracks : []).slice(0, 40).map(cleanTrack).filter(Boolean);
      const chats = db.collection('ai_chat');
      await chats.updateOne({ userId: actor.userId, id, role: 'assistant' }, { $set: { tracks } });
      if (typeof body?.savedPlaylistId === 'string') {
        await chats.updateOne(
          { userId: actor.userId, id, role: 'assistant', playlist: { $type: 'object' } },
          { $set: { 'playlist.savedPlaylistId': body.savedPlaylistId.slice(0, 80) } }
        );
      }
      return res.status(200).json({ saved: true });
    }

    if (checkRateLimit(req, res, `ai_user:${actor.userId}`, admin ? 60 : 20, 60 * 1000)) return;
    if (!aiConfigured()) return res.status(503).json({ error: 'Groove AI is switched off right now.', code: 'ai_off' });

    if (task === 'chat' && (req.query?.stream === '1' || body?.stream === true)) return await runChatStream(db, actor, body || {}, admin, res);
    const result = isChat
      ? await runChat(db, actor, body || {}, admin)
      : task === 'personality'
        ? await runPersonality(db, actor, body || {}, admin)
        : task === 'duo'
          ? await runDuo(db, actor, body || {}, admin)
          : await runAiTask(def, def.input(body || {}, actor), actor, { db, admin, task });
    const quota = quotaView(Math.min(await usedToday(db, actor.userId), admin ? Infinity : DAILY_LIMIT), admin);
    return res.status(200).json({ ...result, quota });
  } catch (err) {
    const status = [400, 429, 503].includes(err?.status) ? err.status : 500;
    const message = status === 500 ? (task === 'lyrics_offset' ? 'Lyrics timing is unavailable right now.' : 'Groove AI hit a problem. Try again.') : err.message;
    return res.status(status).json({ error: message, ...(status === 503 ? { code: 'ai_busy' } : {}) });
  }
}
