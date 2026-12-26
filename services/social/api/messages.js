import { getDb } from '../lib/db.js';
import { BadRequestError, enforceMinClientVersion, handleCorsAndMethod, readJsonBody } from '../lib/http.js';
import { checkRateLimit } from '../lib/rateLimit.js';
import { cleanArtwork } from '../lib/publicPlaylists.js';
import { computeBlend } from '../lib/blendCore.js';
import { notify } from '../lib/notify.js';
import { sendPush } from '../lib/push.js';
import {
  authUser,
  bumpSync,
  ensureSocialIndexes,
  isOnline,
  loadBadges,
  loadConversations,
  newId,
  pairKey,
  previewOf,
  privacyOf,
  publicUser,
  relation,
  requestState,
} from '../lib/social.js';

/*
 * Messages between friends.
 *   GET [?since=ts]                                 your conversations (newest first) with unread counts
 *   GET ?unread=1                                   unread messages + unread notifications, for the badges
 *   GET ?with=userId[&before=ts]                    full page + songBox (skips writes when nothing is unread)
 *   GET ?with=userId&after=ts[&updatedAfter=ts]     delta poll: only new or edited messages (no songBox)
 *   POST { action: 'send', to, kind, clientId?, replyTo?, ... }     replyTo: the message this one answers
 *   POST { action: 'delete', messageId }                            takes back one of your own, for both of you
 *   POST { action: 'blend_accept' | 'blend_decline', messageId }
 *   POST { action: 'read', with } · { action: 'react', messageId, emoji } · { action: 'mute', with, muted }
 *   POST { action: 'request_accept' | 'request_decline', with }   answer someone who isn't a friend yet
 *   POST { action: 'report', userId, messageId?, reason }
 *
 * Friends can always write. Anyone else may send a short first message (if you allow it); it waits
 * under Requests until you answer, and they can't write more than twice before that.
 */

export const KINDS = new Set(['text', 'song', 'playlist', 'blend_request', 'clip', 'jam_invite', 'groove_pick']);

export function cleanTrack(t) {
  if (!t || !t.id || !t.title || t.sourceType === 'LOCAL') return null;
  return {
    id: String(t.id).slice(0, 120),
    title: String(t.title).slice(0, 180),
    artist: String(t.artist || 'Unknown artist').slice(0, 140),
    album: t.album ? String(t.album).slice(0, 160) : null,
    artworkUrl: typeof t.artworkUrl === 'string' && /^https?:\/\//i.test(t.artworkUrl) ? t.artworkUrl.slice(0, 500) : null,
    durationMs: Math.round(Math.max(0, Math.min(86_400_000, Number(t.durationMs) || 0))),
  };
}

/** Checks and trims what a message may carry. Throws on anything invalid. */
export function cleanMessage(body) {
  const kind = String(body?.kind || 'text');
  if (!KINDS.has(kind)) throw new BadRequestError('That kind of message isn’t supported.');
  const note = typeof body?.note === 'string' ? body.note.trim().slice(0, 300) : '';
  if (kind === 'text') {
    const text = String(body?.text || '').trim().slice(0, 2000);
    if (!text) throw new BadRequestError('Write something first.');
    return { kind, text };
  }
  if (kind === 'song') {
    const track = cleanTrack(body?.track);
    if (!track) throw new BadRequestError('That song can’t be sent (songs from files on a device stay there).');
    return { kind, track, note };
  }
  if (kind === 'playlist') {
    const pl = body?.playlist || {};
    const tracks = (Array.isArray(pl.tracks) ? pl.tracks : []).map(cleanTrack).filter(Boolean).slice(0, 200);
    const name = String(pl.name || '').trim().slice(0, 100);
    if (!name || !tracks.length) throw new BadRequestError('Add some songs to the playlist first.');
    return { kind, note, playlist: { name, description: pl.description ? String(pl.description).slice(0, 250) : null, artworkUrl: cleanArtwork(pl.artworkUrl), tracks } };
  }
  if (kind === 'clip') {
    // A lyric clip (or a hook from the Hooks feed): only this part of the song plays.
    const track = cleanTrack(body?.track);
    const startMs = Math.round(Number(body?.clip?.startMs));
    const endMs = Math.round(Number(body?.clip?.endMs));
    if (!track || !Number.isFinite(startMs) || !Number.isFinite(endMs) || startMs < 0 || endMs - startMs < 2_000 || endMs - startMs > 45_000) {
      throw new BadRequestError('Clips are 2 to 45 seconds of a song.');
    }
    const lines = (Array.isArray(body?.clip?.lines) ? body.clip.lines : []).map((l) => String(l || '').slice(0, 200)).filter(Boolean).slice(0, 8);
    const clip = { startMs, endMs, lines };
    // When each line starts (from startMs), so the lines light up as they're sung.
    const times = (Array.isArray(body?.clip?.times) ? body.clip.times : []).map((n) => Math.round(Number(n))).filter((n) => Number.isFinite(n) && n >= 0 && n <= endMs - startMs);
    if (lines.length && times.length === lines.length) clip.times = times;
    return { kind, note, track, clip };
  }
  if (kind === 'jam_invite') {
    const roomCode = String(body?.jam?.roomCode || '').trim().toUpperCase();
    if (!/^[A-Z0-9]{4,12}$/.test(roomCode)) throw new BadRequestError('That Jam room code isn’t valid.');
    return { kind, note, jam: { roomCode, title: String(body?.jam?.title || '').slice(0, 60) } };
  }
  if (kind === 'groove_pick') {
    const tracks = (Array.isArray(body?.tracks) ? body.tracks : []).map(cleanTrack).filter(Boolean).slice(0, 6);
    if (!tracks.length) throw new BadRequestError('Groove AI didn’t find songs to share.');
    return { kind, text: String(body?.text || '').trim().slice(0, 600), groove: { tracks } };
  }
  return { kind, note, blend: { status: 'pending' } };
}

export function serialize(m) {
  return {
    id: m.id,
    convId: m.convId,
    from: m.from,
    to: m.to,
    kind: m.kind,
    text: m.text || '',
    note: m.note || '',
    track: m.track || null,
    playlist: m.playlist || null,
    blend: m.blend || null,
    clip: m.clip || null,
    jam: m.jam || null,
    groove: m.groove || null,
    reply: m.reply || null,
    deletedAt: m.deletedAt || null,
    reactions: m.reactions || {},
    createdAt: m.createdAt,
    updatedAt: m.updatedAt || m.createdAt,
    readAt: m.readAt || null,
    clientId: m.clientId || null,
  };
}

/** What an answer points at: enough to show it, also when the older message isn't loaded. */
export function quoteOf(m) {
  if (!m || m.deletedAt) return null;
  return { id: m.id, from: m.from, kind: m.kind, preview: previewOf(m).slice(0, 140), artworkUrl: m.track?.artworkUrl || null };
}

const CLIENT_ID_RE = /^[A-Za-z0-9_.:-]{4,80}$/;

async function deliver(db, me, to, msg, request = null) {
  await db.collection('messages').insertOne(msg);
  const conv = await db.collection('conversations').findOneAndUpdate(
    { convId: msg.convId },
    {
      $set: { lastAt: msg.createdAt, last: { from: me.id, kind: msg.kind, preview: previewOf(msg) } },
      $inc: { [`unread.${to}`]: 1 },
      $setOnInsert: { convId: msg.convId, users: [me.id, to].sort(), [`unread.${me.id}`]: 0, mutedBy: [], ...(request ? { request } : {}) },
    },
    { upsert: true, returnDocument: 'after' }
  );
  await bumpSync(db, [me.id, to], 'inbox', msg.updatedAt || msg.createdAt);
  const doc = conv && 'value' in conv && !('convId' in conv) ? conv.value : conv;
  if (!doc?.mutedBy?.includes(to)) {
    const waiting = doc?.request?.status === 'pending';
    // No tag: every message arrives, also the ones sent while the phone was off.
    await sendPush(db, to, { title: me.username, body: waiting ? 'wants to send you a message' : previewOf(msg), data: { type: 'message', with: me.id, name: me.username, messageId: msg.id, at: msg.createdAt, waiting: waiting ? '1' : '' } });
  }
}

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'POST'])) return;
  if (enforceMinClientVersion(req, res)) return;
  if (checkRateLimit(req, res, 'messages_api', 240, 60 * 1000)) return;
  try {
    const db = await getDb();
    void ensureSocialIndexes(db);
    const me = await authUser(db, req, res);
    if (!me) return;
    res.setHeader('Cache-Control', 'no-store');
    const now = Date.now();
    const users = db.collection('users');
    const messages = db.collection('messages');
    const convs = db.collection('conversations');

    if (req.method === 'GET') {
      if (req.query?.unread) {
        return res.status(200).json(await loadBadges(db, me.id));
      }
      if (req.query?.with) {
        const other = await users.findOne({ id: String(req.query.with) }, { projection: { _id: 0, passwordHash: 0 } });
        if (!other) return res.status(404).json({ error: 'No Groove listener with that name.' });
        const rel = await relation(db, me.id, other.id);
        if (rel === 'blocked_by') return res.status(404).json({ error: 'No Groove listener with that name.' });
        const convId = pairKey(me.id, other.id);
        const before = Number(req.query.before) || 0;
        const after = Number(req.query.after) || 0;
        const updatedAfter = Number(req.query.updatedAfter) || 0;
        const conv = await convs.findOne({ convId }, { projection: { _id: 0, mutedBy: 1, unread: 1, request: 1 } });
        const unreadForMe = Number(conv?.unread?.[me.id] || 0);

        if (!before && (after > 0 || updatedAfter > 0)) {
          const clauses = [];
          if (after > 0) clauses.push({ createdAt: { $gt: after } });
          if (updatedAfter > 0) clauses.push({ updatedAt: { $gt: updatedAfter } });
          const deltaDocs = await messages
            .find({ convId, $or: clauses }, { projection: { _id: 0 } })
            .sort({ createdAt: 1 })
            .limit(100)
            .toArray();
          const hasUnreadMsg = unreadForMe > 0 || deltaDocs.some((d) => d.to === me.id && !d.readAt);
          if (hasUnreadMsg) {
            await Promise.all([
              convs.updateOne({ convId }, { $set: { [`unread.${me.id}`]: 0 } }),
              messages.updateMany({ convId, to: me.id, readAt: null }, { $set: { readAt: now, updatedAt: now } }),
            ]);
            await bumpSync(db, [me.id, other.id], 'inbox', now);
            for (const d of deltaDocs) {
              if (d.to === me.id && !d.readAt) {
                d.readAt = now;
                d.updatedAt = now;
              }
            }
          }
          return res.status(200).json({
            with: { ...publicUser(other), relation: rel, online: rel === 'friends' && privacyOf(other).showNowPlaying && isOnline(other, now) },
            request: requestState(conv, me.id),
            muted: !!conv?.mutedBy?.includes(me.id),
            messages: deltaDocs.map(serialize),
            hasMore: false,
            delta: true,
            serverTime: now,
          });
        }

        const page = await messages
          .find({ convId, ...(before ? { createdAt: { $lt: before } } : {}) }, { projection: { _id: 0 } })
          .sort({ createdAt: -1 })
          .limit(50)
          .toArray();
        let songBox;
        if (!before) {
          songBox = (
            await messages.find({ convId, kind: { $in: ['song', 'playlist', 'blend_ready', 'clip', 'groove_pick'] } }, { projection: { _id: 0 } }).sort({ createdAt: -1 }).limit(60).toArray()
          ).map(serialize);
          const hasUnreadMsg = unreadForMe > 0 || page.some((d) => d.to === me.id && !d.readAt);
          if (hasUnreadMsg) {
            await Promise.all([
              convs.updateOne({ convId }, { $set: { [`unread.${me.id}`]: 0 } }),
              messages.updateMany({ convId, to: me.id, readAt: null }, { $set: { readAt: now, updatedAt: now } }),
            ]);
            await bumpSync(db, [me.id, other.id], 'inbox', now);
            for (const d of page) {
              if (d.to === me.id && !d.readAt) {
                d.readAt = now;
                d.updatedAt = now;
              }
            }
          }
        }
        return res.status(200).json({
          with: { ...publicUser(other), relation: rel, online: rel === 'friends' && privacyOf(other).showNowPlaying && isOnline(other, now) },
            request: requestState(conv, me.id),
          muted: !!conv?.mutedBy?.includes(me.id),
          messages: page.reverse().map(serialize),
          songBox,
          hasMore: page.length === 50,
          serverTime: now,
        });
      }
      const since = Number(req.query?.since) || 0;
      const wm = Number(me.sync?.inbox || 0);
      if (since > 0 && wm > 0 && wm <= since) {
        return res.status(200).json({ unchanged: true, syncTime: wm, serverTime: now });
      }
      return res.status(200).json({
        conversations: await loadConversations(db, me),
        syncTime: wm || now,
        serverTime: now,
      });
    }

    const body = await readJsonBody(req);
    const action = String(body.action || 'send');

    if (action === 'send') {
      if (checkRateLimit(req, res, `messages_send:${me.id}`, 60, 60 * 1000)) return;
      const to = await users.findOne({ id: String(body.to || '') }, { projection: { _id: 0, id: 1, username: 1, privacy: 1 } });
      if (!to || to.id === me.id) return res.status(404).json({ error: 'No Groove listener with that name.' });
      const rel = await relation(db, me.id, to.id);
      if (rel === 'blocked' || rel === 'blocked_by') return res.status(403).json({ error: 'You can’t message this person.' });
      const content = cleanMessage(body);
      const convId = pairKey(me.id, to.id);
      let request = null;
      if (rel !== 'friends') {
        const conv = await convs.findOne({ convId }, { projection: { _id: 0, request: 1 } });
        const state = requestState(conv, me.id);
        if (state === 'incoming') {
          // Writing back is a yes.
          await convs.updateOne({ convId }, { $set: { 'request.status': 'accepted' } });
        } else if (conv?.request?.status !== 'accepted') {
          if (!privacyOf(to).messageRequests) return res.status(403).json({ error: `${to.username} only gets messages from friends.` });
          if (content.kind !== 'text' && content.kind !== 'song') return res.status(403).json({ error: 'Until you’re friends, you can send words or a song.' });
          if (state === 'outgoing' && (await messages.countDocuments({ convId, from: me.id, createdAt: { $gte: Number(conv.request.at || 0) } })) >= 2) {
            return res.status(403).json({ error: `Wait for ${to.username} to answer first.` });
          }
          // Not many strangers a day.
          const today = await convs.countDocuments({ 'request.from': me.id, 'request.at': { $gte: now - 86_400_000 } });
          if (state !== 'outgoing' && today >= 10) return res.status(429).json({ error: 'That’s enough new people for today.' });
          request = { from: me.id, status: 'pending', at: now };
          // Were friends once: the old conversation starts over as a request.
          if (conv && state !== 'outgoing') await convs.updateOne({ convId }, { $set: { request } });
        }
      }
      const rawClientId = typeof body.clientId === 'string' ? body.clientId.trim() : '';
      const clientId = CLIENT_ID_RE.test(rawClientId) ? rawClientId : null;
      if (clientId) {
        const dup = await messages.findOne({ convId, from: me.id, clientId }, { projection: { _id: 0 } });
        if (dup) return res.status(200).json({ message: serialize(dup), duplicate: true });
      }
      const reply = body.replyTo ? quoteOf(await messages.findOne({ id: String(body.replyTo).slice(0, 80), convId }, { projection: { _id: 0 } })) : null;
      const msg = {
        id: newId(),
        convId,
        from: me.id,
        to: to.id,
        ...content,
        ...(reply ? { reply } : {}),
        reactions: {},
        createdAt: now,
        updatedAt: now,
        readAt: null,
        ...(clientId ? { clientId } : {}),
      };
      try {
        await deliver(db, me, to.id, msg, request);
      } catch (err) {
        if (err?.code === 11000 && clientId) {
          const dup = await messages.findOne({ convId, from: me.id, clientId }, { projection: { _id: 0 } });
          if (dup) return res.status(200).json({ message: serialize(dup), duplicate: true });
        }
        throw err;
      }
      if (content.kind === 'blend_request') {
        await notify(db, to.id, { type: 'blend_request', from: me, title: `${me.username} wants to Blend with you`, body: 'Accept to get a playlist you both love.', data: { userId: me.id, messageId: msg.id }, push: false });
      }
      return res.status(200).json({ message: serialize(msg) });
    }

    if (action === 'blend_accept' || action === 'blend_decline') {
      const req0 = await messages.findOne({ id: String(body.messageId || ''), to: me.id, kind: 'blend_request' });
      if (!req0 || req0.blend?.status !== 'pending') return res.status(400).json({ error: 'That Blend request has already been answered.' });
      if (action === 'blend_decline') {
        await messages.updateOne({ id: req0.id }, { $set: { 'blend.status': 'declined', updatedAt: now } });
        await bumpSync(db, [me.id, req0.from], 'inbox', now);
        return res.status(200).json({ ok: true });
      }
      const requester = await users.findOne({ id: req0.from }, { projection: { _id: 0, id: 1, username: 1 } });
      if (!requester) return res.status(404).json({ error: 'That listener is gone.' });
      const result = await computeBlend(db, requester, me);
      const blendId = newId();
      await db.collection('blends').insertOne({
        id: blendId,
        pair: req0.convId,
        users: [requester.id, me.id],
        requester: requester.id,
        name: result.blendName,
        matchPercent: result.matchPercent,
        sharedArtists: result.sharedArtists,
        tracks: result.tracks,
        createdAt: now,
        refreshedAt: now,
      });
      await messages.updateOne({ id: req0.id }, { $set: { 'blend.status': 'accepted', 'blend.blendId': blendId, updatedAt: now } });
      const ready = {
        id: newId(),
        convId: req0.convId,
        from: me.id,
        to: requester.id,
        kind: 'blend_ready',
        blend: { status: 'ready', blendId, name: result.blendName, matchPercent: result.matchPercent, sharedArtists: result.sharedArtists, tracks: result.tracks.slice(0, 30) },
        reactions: {},
        createdAt: now + 1,
        updatedAt: now + 1,
        readAt: null,
      };
      await deliver(db, me, requester.id, ready);
      await notify(db, requester.id, { type: 'blend_accepted', from: me, title: `${me.username} accepted your Blend`, body: `${result.matchPercent}% taste match`, data: { userId: me.id }, push: false });
      return res.status(200).json({ message: serialize(ready) });
    }

    if (action === 'read') {
      const otherId = String(body.with || '');
      const convId = pairKey(me.id, otherId);
      const [convRes, msgRes] = await Promise.all([
        convs.updateOne({ convId, users: me.id, [`unread.${me.id}`]: { $gt: 0 } }, { $set: { [`unread.${me.id}`]: 0 } }),
        messages.updateMany({ convId, to: me.id, readAt: null }, { $set: { readAt: now, updatedAt: now } }),
      ]);
      if ((convRes?.modifiedCount || 0) > 0 || (msgRes?.modifiedCount || 0) > 0) {
        await bumpSync(db, [me.id, otherId], 'inbox', now);
      }
      return res.status(200).json({ ok: true });
    }
    if (action === 'delete') {
      const m = await messages.findOne({ id: String(body.messageId || ''), from: me.id }, { projection: { _id: 0 } });
      if (!m) return res.status(404).json({ error: 'Message not found.' });
      if (m.deletedAt) return res.status(200).json({ message: serialize(m) });
      const gone = { kind: 'text', text: 'Message deleted', deletedAt: now, updatedAt: now };
      await Promise.all([
        messages.updateOne({ id: m.id }, { $set: gone, $unset: { note: '', track: '', playlist: '', clip: '', jam: '', groove: '', blend: '', reply: '', reactions: '' } }),
        // Answers that quoted it, and the list of chats, don't repeat it either.
        messages.updateMany({ convId: m.convId, 'reply.id': m.id }, { $set: { 'reply.kind': 'text', 'reply.preview': 'Message deleted', 'reply.artworkUrl': null, updatedAt: now } }),
        convs.updateOne({ convId: m.convId, lastAt: m.createdAt }, { $set: { 'last.kind': 'text', 'last.preview': 'Message deleted' } }),
      ]);
      await bumpSync(db, [m.from, m.to], 'inbox', now);
      return res.status(200).json({ message: serialize({ id: m.id, convId: m.convId, from: m.from, to: m.to, createdAt: m.createdAt, readAt: m.readAt, clientId: m.clientId, ...gone }) });
    }
    if (action === 'react') {
      const emoji = String(body.emoji || '').slice(0, 8);
      const m = await messages.findOne({ id: String(body.messageId || '') }, { projection: { _id: 0, from: 1, to: 1, deletedAt: 1 } });
      if (!m || m.deletedAt || (m.from !== me.id && m.to !== me.id)) return res.status(404).json({ error: 'Message not found.' });
      await messages.updateOne(
        { id: String(body.messageId) },
        emoji ? { $set: { [`reactions.${me.id}`]: emoji, updatedAt: now } } : { $set: { updatedAt: now }, $unset: { [`reactions.${me.id}`]: '' } }
      );
      await bumpSync(db, [m.from, m.to], 'inbox', now);
      return res.status(200).json({ ok: true });
    }
    if (action === 'mute') {
      const convId = pairKey(me.id, String(body.with || ''));
      await convs.updateOne({ convId, users: me.id }, body.muted === false ? { $pull: { mutedBy: me.id } } : { $addToSet: { mutedBy: me.id } });
      return res.status(200).json({ ok: true, muted: body.muted !== false });
    }
    if (action === 'request_accept' || action === 'request_decline') {
      const otherId = String(body.with || '');
      const convId = pairKey(me.id, otherId);
      const conv = await convs.findOne({ convId, users: me.id }, { projection: { _id: 0, request: 1 } });
      if (requestState(conv, me.id) !== 'incoming') return res.status(400).json({ error: 'That request has already been answered.' });
      if (action === 'request_accept') await convs.updateOne({ convId }, { $set: { 'request.status': 'accepted' } });
      else await Promise.all([convs.deleteOne({ convId }), messages.deleteMany({ convId })]);
      await bumpSync(db, [me.id, otherId], 'inbox', now);
      return res.status(200).json({ ok: true });
    }
    if (action === 'report') {
      const target = String(body.userId || '');
      if (!target || target === me.id) return res.status(400).json({ error: 'Who are you reporting?' });
      // What was said travels with the report, so it can be judged even if the message is deleted.
      const said = body.messageId ? await messages.findOne({ id: String(body.messageId), convId: pairKey(me.id, target) }, { projection: { _id: 0 } }) : null;
      await db.collection('reports').insertOne({
        id: newId(),
        reporterId: me.id,
        targetUserId: target,
        convId: pairKey(me.id, target),
        kind: 'person',
        messageId: said?.id || null,
        quote: said ? previewOf(said).slice(0, 300) : null,
        reason: String(body.reason || '').trim().slice(0, 500),
        status: 'open',
        createdAt: now,
      });
      return res.status(200).json({ ok: true });
    }
    return res.status(400).json({ error: 'Unknown action.' });
  } catch (err) {
    const status = err?.status === 400 ? 400 : 500;
    return res.status(status).json({ error: status === 400 ? err.message : 'Messages are unavailable right now.' });
  }
}
