import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';

process.env.JWT_SECRET = 'test-secret-key-at-least-32-chars-long';

import { bumpSync, cleanPrivacy, discoverable, liveNowPlaying, pairKey, previewOf, privacyOf, publicUser } from '../lib/social.js';
import { cleanMessage, quoteOf, serialize } from '../api/messages.js';
import { _resetPushCache, pushConfigured, sendPush, serviceAccountJwt } from '../lib/push.js';
import { notify } from '../lib/notify.js';

test('a pair of people has one key, whichever way round', () => {
  assert.equal(pairKey('b', 'a'), 'a|b');
  assert.equal(pairKey('a', 'b'), pairKey('b', 'a'));
});

test('privacy: defaults, only known settings kept', () => {
  assert.deepEqual(privacyOf({}), { discoverable: 'everyone', showNowPlaying: true, showListening: true, messageRequests: true });
  assert.deepEqual(cleanPrivacy({ discoverable: 'nobody', showNowPlaying: false, admin: true, showListening: 'yes' }), {
    discoverable: 'nobody',
    showNowPlaying: false,
    showListening: true,
    messageRequests: true,
  });
  assert.equal(discoverable({ privacy: { discoverable: 'friends_of_friends' } }, false), false);
  assert.equal(discoverable({ privacy: { discoverable: 'friends_of_friends' } }, true), true);
  assert.equal(discoverable({ privacy: { discoverable: 'nobody' } }, true), false);
});

test('public cards never carry email or other private fields', () => {
  const card = publicUser({ id: 'u1', username: 'kahan', email: 'x@y.z', passwordHash: 'h', avatarIndex: 2 });
  assert.deepEqual(Object.keys(card).sort(), ['avatarColorArgb', 'avatarIndex', 'id', 'username']);
});

test('now playing only counts while fresh', () => {
  const now = Date.now();
  assert.equal(liveNowPlaying({ nowPlaying: { title: 'A', artist: 'B', updatedAt: now - 10 * 60_000 } }, now), null);
  assert.equal(liveNowPlaying({ nowPlaying: { title: 'A', artist: 'B', updatedAt: now - 30_000 } }, now).title, 'A');
});

test('messages: each kind is checked and trimmed', () => {
  assert.deepEqual(cleanMessage({ kind: 'text', text: '  hey  ' }), { kind: 'text', text: 'hey' });
  assert.throws(() => cleanMessage({ kind: 'text', text: '   ' }), /Write something/);
  assert.throws(() => cleanMessage({ kind: 'video' }), /isn’t supported/);
  const song = cleanMessage({ kind: 'song', note: 'for you', track: { id: 'v1', title: 'Kesariya', artist: 'Arijit Singh', artworkUrl: 'javascript:x' } });
  // Phones up to 6.3.0 can't read a length with a fraction.
  assert.equal(cleanMessage({ kind: 'song', track: { id: 'v1', title: 'Kesariya', durationMs: 209370.61 } }).track.durationMs, 209371);
  assert.equal(song.track.artworkUrl, null);
  assert.equal(song.note, 'for you');
  assert.throws(() => cleanMessage({ kind: 'song', track: { id: 'f', title: 'Voice note', sourceType: 'LOCAL' } }), /stay there/);
  const pl = cleanMessage({ kind: 'playlist', playlist: { name: 'Gym', artworkUrl: 'groove-cover:flame:ember:3', tracks: [{ id: 'a', title: 'A' }, { id: 'b', title: 'B', sourceType: 'LOCAL' }] } });
  assert.equal(pl.playlist.tracks.length, 1);
  assert.equal(pl.playlist.artworkUrl, 'groove-cover:flame:ember:3');
  assert.deepEqual(cleanMessage({ kind: 'blend_request' }).blend, { status: 'pending' });
});

test('previews read naturally in lists and notifications', () => {
  assert.equal(previewOf({ kind: 'song', track: { title: 'Kesariya', artist: 'Arijit Singh' } }), '🎵 Kesariya — Arijit Singh');
  assert.equal(previewOf({ kind: 'playlist', playlist: { name: 'Gym' } }), '💿 Gym');
  assert.equal(previewOf({ kind: 'blend_request' }), 'wants to Blend with you');
  assert.equal(serialize({ id: 'm', kind: 'text', text: 'hi', createdAt: 1 }).reactions && true, true);
});

function fakeDb(tokens = []) {
  const store = { push_tokens: [...tokens], notifications: [] };
  return {
    store,
    collection(name) {
      const rows = (store[name] ||= []);
      return {
        find: (q) => ({
          limit: () => ({ toArray: async () => rows.filter((r) => !q.userId || r.userId === q.userId) }),
          sort: () => ({ skip: () => ({ project: () => ({ toArray: async () => [] }) }) }),
        }),
        insertOne: async (doc) => rows.push(doc),
        deleteOne: async (q) => {
          const i = rows.findIndex((r) => r.token === q.token);
          if (i >= 0) rows.splice(i, 1);
        },
        deleteMany: async () => {},
      };
    },
  };
}

test('push stays off until Firebase is set up', async () => {
  assert.equal(pushConfigured({}), false);
  assert.equal(await sendPush(fakeDb([{ userId: 'u', token: 't'.repeat(30) }]), 'u', { title: 'x' }, { env: {} }), 0);
});

test('push: signs in with the service account, sends, and forgets dead tokens', async () => {
  _resetPushCache();
  const { privateKey, publicKey } = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
  const sa = { client_email: 'svc@groove.iam.gserviceaccount.com', project_id: 'groove-test', private_key: privateKey.export({ type: 'pkcs8', format: 'pem' }) };
  // The JWT really is signed by that key.
  const jwt = serviceAccountJwt(sa, 1000);
  const [h, c, sig] = jwt.split('.');
  assert.ok(crypto.verify('RSA-SHA256', Buffer.from(`${h}.${c}`), publicKey, Buffer.from(sig.replace(/-/g, '+').replace(/_/g, '/'), 'base64')));
  assert.equal(JSON.parse(Buffer.from(c, 'base64url').toString()).scope, 'https://www.googleapis.com/auth/firebase.messaging');

  const db = fakeDb([
    { userId: 'u1', token: 'good-token-aaaaaaaaaaaaaaaaaaaa' },
    { userId: 'u1', token: 'dead-token-bbbbbbbbbbbbbbbbbbbb' },
  ]);
  const sent = [];
  const fetchImpl = async (url, init) => {
    if (url.includes('oauth2')) return { json: async () => ({ access_token: 'at', expires_in: 3600 }) };
    const body = JSON.parse(init.body);
    sent.push(body.message);
    if (body.message.token.startsWith('dead')) return { ok: false, status: 404, json: async () => ({ error: { status: 'NOT_FOUND', details: [{ errorCode: 'UNREGISTERED' }] } }) };
    return { ok: true, status: 200, json: async () => ({}) };
  };
  const n = await sendPush(db, 'u1', { title: 'Kahan', body: '🎵 Kesariya', data: { type: 'message', with: 'u2' }, tag: 'chat_x' }, { env: { FIREBASE_SERVICE_ACCOUNT: JSON.stringify(sa) }, fetchImpl });
  assert.equal(n, 1);
  assert.equal(sent[0].data.type, 'message');
  assert.equal(sent[0].android.priority, 'high');
  assert.deepEqual(db.store.push_tokens.map((t) => t.token), ['good-token-aaaaaaaaaaaaaaaaaaaa']);
});

test('serialize exposes updatedAt and clientId for delta sync and idempotency', () => {
  const s = serialize({ id: 'm1', convId: 'a|b', from: 'a', to: 'b', kind: 'text', text: 'yo', createdAt: 100, updatedAt: 250, clientId: 'local_1_100' });
  assert.equal(s.createdAt, 100);
  assert.equal(s.updatedAt, 250);
  assert.equal(s.clientId, 'local_1_100');
  const legacy = serialize({ id: 'm2', convId: 'a|b', from: 'a', to: 'b', kind: 'text', text: 'old', createdAt: 99 });
  assert.equal(legacy.updatedAt, 99);
  assert.equal(legacy.clientId, null);
});

test('bumpSync safely updates watermarks with $max and tolerates minimal db fakes', async () => {
  const calls = [];
  const db = {
    collection: (name) => ({
      updateMany: async (filter, update) => calls.push({ name, filter, update }),
    }),
  };
  await bumpSync(db, ['u1', 'u1', 'u2', ''], 'friends', 5000);
  assert.equal(calls.length, 1);
  assert.equal(calls[0].name, 'users');
  assert.deepEqual(calls[0].filter, { id: { $in: ['u1', 'u2'] } });
  assert.deepEqual(calls[0].update, { $max: { 'sync.friends': 5000 } });
  await bumpSync(fakeDb(), ['u1'], 'notices', 6000);
});

test('the bell keeps who did what', async () => {
  const db = fakeDb();
  const doc = await notify(db, 'u1', { type: 'friend_request', from: { id: 'u2', username: 'riya', email: 'hidden@x.y' }, title: 'riya wants to be friends', push: false });
  assert.equal(db.store.notifications.length, 1);
  assert.equal(doc.fromName, 'riya');
  assert.equal(doc.readAt, null);
  assert.equal(JSON.stringify(doc).includes('hidden@'), false);
});

import { cleanArtist } from '../api/artists.js';

test('following: only real artist ids and names are kept', () => {
  assert.deepEqual(cleanArtist({ id: 'UCDxKh1gFWeYsqePvgVzmPoQ', name: ' Arijit  Singh ', artworkUrl: 'https://lh3/x' }), { id: 'UCDxKh1gFWeYsqePvgVzmPoQ', name: 'Arijit Singh', artworkUrl: 'https://lh3/x' });
  assert.equal(cleanArtist({ id: '../../etc', name: 'x' }), null);
  assert.equal(cleanArtist({ id: 'UCDxKh1gFWeYsqePvgVzmPoQ', name: '' }), null);
});

test('lyric clips, Jam invites and @Groove picks are checked', () => {
  const t = { id: 'v1', title: 'Kesariya', artist: 'Arijit Singh' };
  const clip = cleanMessage({ kind: 'clip', track: t, clip: { startMs: 61000, endMs: 75000, lines: ['Kesariya tera', ''] } });
  assert.deepEqual(clip.clip, { startMs: 61000, endMs: 75000, lines: ['Kesariya tera'] });
  assert.deepEqual(cleanMessage({ kind: 'clip', track: t, clip: { startMs: 1000, endMs: 9000, lines: ['a', 'b'], times: [0, 4000] } }).clip.times, [0, 4000]);
  assert.equal(cleanMessage({ kind: 'clip', track: t, clip: { startMs: 1000, endMs: 9000, lines: ['a', 'b'], times: [0] } }).clip.times, undefined);
  assert.throws(() => cleanMessage({ kind: 'clip', track: t, clip: { startMs: 0, endMs: 90000 } }), /2 to 45 seconds/);
  assert.throws(() => cleanMessage({ kind: 'clip', track: t, clip: { startMs: 5000, endMs: 5500 } }), /2 to 45 seconds/);
  assert.equal(cleanMessage({ kind: 'jam_invite', jam: { roomCode: 'ab12cd' } }).jam.roomCode, 'AB12CD');
  assert.throws(() => cleanMessage({ kind: 'jam_invite', jam: { roomCode: '!!' } }), /room code/);
  const pick = cleanMessage({ kind: 'groove_pick', text: 'For you both', tracks: [t, { id: 'f', title: 'x', sourceType: 'LOCAL' }] });
  assert.equal(pick.groove.tracks.length, 1);
  assert.match(previewOf({ kind: 'clip', clip: { lines: ['Kesariya tera'] } }), /Kesariya tera/);
  assert.match(previewOf({ kind: 'groove_pick', groove: { tracks: [1, 2] } }), /2 songs/);
  const s = serialize({ id: 'm', kind: 'clip', from: 'a', clip: clip.clip, track: clip.track, createdAt: 1 }, 'a');
  assert.equal(s.clip.endMs, 75000);
});

test('an answer quotes the message it answers, and a deleted one is never quoted', () => {
  const song = { id: 'm1', from: 'a', to: 'b', kind: 'song', track: { title: 'Tides', artist: 'Nova', artworkUrl: 'https://x.y/z.jpg' } };
  assert.deepEqual(quoteOf(song), { id: 'm1', from: 'a', kind: 'song', preview: '🎵 Tides — Nova', artworkUrl: 'https://x.y/z.jpg' });
  assert.equal(quoteOf({ ...song, deletedAt: 5 }), null);
  assert.equal(quoteOf(null), null);
  assert.equal(quoteOf({ id: 'm2', from: 'a', kind: 'text', text: 'x'.repeat(400) }).preview.length, 140);
  const s = serialize({ id: 'm3', convId: 'a|b', from: 'b', to: 'a', kind: 'text', text: 'yes', reply: quoteOf(song), createdAt: 1 });
  assert.equal(s.reply.id, 'm1');
  assert.equal(s.deletedAt, null);
});
