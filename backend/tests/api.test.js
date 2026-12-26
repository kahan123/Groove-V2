import test from 'node:test';
import assert from 'node:assert/strict';

process.env.JWT_SECRET = 'test-secret-key-at-least-32-chars-long';

import {
  detectClientPlatform,
  enforceMinClientVersion,
  handleCorsAndMethod,
  isAdminEmail,
  isAllowedOrigin,
  readDeviceId,
  sanitizeFiniteInt,
  sanitizeNoSqlKeys,
  serializeUser,
} from '../lib/http.js';
import oauthHandler from '../routes/auth/oauth.js';
import adminHandler from '../api/admin.js';
import versionHandler, { heardBy } from '../api/version.js';
import { RELEASE } from '../lib/release.js';
import crypto from 'node:crypto';
import { checkRateLimit, _resetRateLimits } from '../lib/rateLimit.js';
import {
  hashPassword,
  isTokenVersionValid,
  signAuthToken,
  verifyAuthToken,
  verifyPassword,
} from '../lib/auth.js';
import { mergePlaylistPair, mergeVaultDocuments } from '../lib/vaultMerge.js';

function createMockRes() {
  const headers = {};
  return {
    statusCode: 200,
    headers,
    body: null,
    ended: false,
    setHeader(k, v) {
      headers[k.toLowerCase()] = v;
    },
    status(code) {
      this.statusCode = code;
      return this;
    },
    json(payload) {
      this.body = payload;
      this.ended = true;
      return this;
    },
    end() {
      this.ended = true;
      return this;
    },
  };
}

test('CORS allows approved origins and native requests without Origin, blocks unknown browser origins', () => {
  assert.equal(isAllowedOrigin('https://groove-music-studio.vercel.app'), true);
  assert.equal(isAllowedOrigin('http://localhost:5173'), true);
  assert.equal(isAllowedOrigin('https://evil.example.com'), false);

  const blockedRes = createMockRes();
  const blocked = handleCorsAndMethod(
    { method: 'GET', headers: { origin: 'https://evil.example.com' } },
    blockedRes,
    ['GET']
  );
  assert.equal(blocked, true);
  assert.equal(blockedRes.statusCode, 403);

  const nativeRes = createMockRes();
  const nativeBlocked = handleCorsAndMethod({ method: 'GET', headers: {} }, nativeRes, ['GET']);
  assert.equal(nativeBlocked, false);
  assert.equal(nativeRes.headers['x-content-type-options'], 'nosniff');
  assert.equal(nativeRes.headers['x-frame-options'], 'DENY');
  assert.equal(nativeRes.headers['access-control-allow-origin'], undefined);

  const webRes = createMockRes();
  const webBlocked = handleCorsAndMethod(
    { method: 'GET', headers: { origin: 'https://groove-music-studio.vercel.app' } },
    webRes,
    ['GET']
  );
  assert.equal(webBlocked, false);
  assert.equal(webRes.headers['access-control-allow-origin'], 'https://groove-music-studio.vercel.app');
});

test('detectClientPlatform and enforceMinClientVersion handle Android and Windows headers', () => {
  assert.equal(detectClientPlatform({ headers: { 'x-groove-version-name': '4.3.0-win' }, query: {} }), 'windows');
  assert.equal(detectClientPlatform({ headers: {}, query: { platform: 'windows' } }), 'windows');
  assert.equal(detectClientPlatform({ headers: {}, query: {} }), 'android');

  const oldRes = createMockRes();
  // Minimum supported build is now 16 (v4.4.0); older builds including 15 (v4.3.0) must be blocked with 426.
  assert.equal(enforceMinClientVersion({ headers: { 'x-groove-version-code': '15' }, query: {} }, oldRes), true);
  assert.equal(oldRes.statusCode, 426);

  const newRes = createMockRes();
  assert.equal(enforceMinClientVersion({ headers: { 'x-groove-version-code': '16' }, query: {} }, newRes), false);
});

test('readDeviceId rejects short/trivial device identifiers', () => {
  assert.equal(readDeviceId({ headers: { 'x-groove-device-id': 'abc' } }), null);
  assert.equal(
    readDeviceId({ headers: { 'x-groove-device-id': 'win-12345678-1234-1234-1234-1234567890ab' } }),
    'win-12345678-1234-1234-1234-1234567890ab'
  );
});

test('scrypt password hashing and HMAC JWT signing reject tampering', () => {
  const hash = hashPassword('correct-horse-battery');
  assert.equal(verifyPassword('correct-horse-battery', hash), true);
  assert.equal(verifyPassword('wrong-password', hash), false);

  const token = signAuthToken({ id: 'user-1', email: 'user@example.com' });
  const claims = verifyAuthToken(token);
  assert.equal(claims.sub, 'user-1');
  assert.equal(claims.email, 'user@example.com');
  assert.equal(verifyAuthToken(`${token}x`), null);
});

test('rate limiter enforces bucket thresholds with 429 and Retry-After', () => {
  _resetRateLimits();
  const req = { headers: { 'x-forwarded-for': '203.0.113.9' } };
  for (let i = 0; i < 3; i++) {
    const res = createMockRes();
    assert.equal(checkRateLimit(req, res, 'test_bucket', 3, 60_000), false);
  }
  const blockedRes = createMockRes();
  assert.equal(checkRateLimit(req, blockedRes, 'test_bucket', 3, 60_000), true);
  assert.equal(blockedRes.statusCode, 429);
  assert.ok(Number(blockedRes.headers['retry-after']) >= 1);
});

test('mergePlaylistPair preserves tracks not explicitly tombstoned across sync', () => {
  const merged = mergePlaylistPair(
    {
      id: 'pl_1',
      name: 'Gym Mix',
      updatedAt: 1000,
      tracks: [
        { id: 't1', title: 'Track One', artist: 'Artist A', addedAt: 900 },
        { id: 't2', title: 'Track Two', artist: 'Artist B', addedAt: 900 },
      ],
    },
    {
      id: 'pl_1',
      name: 'Gym Mix',
      updatedAt: 2000,
      tracks: [{ id: 't1', title: 'Track One', artist: 'Artist A', addedAt: 900 }],
      removedTrackIds: [],
    }
  );
  assert.deepEqual(
    merged.tracks.map((t) => t.id),
    ['t1', 't2']
  );

  const withTombstone = mergeVaultDocuments(
    { playlists: [merged], updatedAt: 2000 },
    {
      playlists: [
        {
          id: 'pl_1',
          name: 'Gym Mix',
          updatedAt: 3000,
          tracks: [{ id: 't1', title: 'Track One', artist: 'Artist A', addedAt: 900 }],
          removedTrackIds: [{ id: 't2', deletedAt: 2500 }],
        },
      ],
      updatedAt: 3000,
    },
    3000
  );
  assert.deepEqual(
    withTombstone.playlists[0].tracks.map((t) => t.id),
    ['t1']
  );
});

test('isAdminEmail and serializeUser expose admin flag strictly for ADMIN_EMAILS', () => {
  process.env.ADMIN_EMAILS = 'owner@example.com, team@example.com';
  assert.equal(isAdminEmail('OWNER@EXAMPLE.COM'), true);
  assert.equal(isAdminEmail('listener@example.com'), false);
  // The address alone isn't enough: it has to be confirmed first, or anyone could register it.
  const pending = serializeUser({ id: '1', email: 'owner@example.com', username: 'Owner' });
  assert.equal(pending.isAdmin, false);
  assert.equal(pending.adminPending, true);
  assert.equal(serializeUser({ id: '1', email: 'owner@example.com', username: 'Owner', emailVerified: true }).isAdmin, true);
  assert.equal(serializeUser({ id: '2', email: 'listener@example.com', username: 'User', emailVerified: true }).isAdmin, false);
});

test('oauth endpoint disables Spotify login while preserving Google config', async () => {
  process.env.SPOTIFY_CLIENT_ID = 'legacy-spotify-id';
  process.env.GOOGLE_DESKTOP_CLIENT_ID = 'desktop-google-id';

  const getRes = createMockRes();
  await oauthHandler({ method: 'GET', headers: { 'x-groove-version-code': '16' } }, getRes);
  assert.equal(getRes.statusCode, 200);
  assert.equal(getRes.body.spotify.configured, false);
  assert.equal(getRes.body.spotify.clientId, null);
  assert.equal(getRes.body.google.configured, true);

  const postRes = createMockRes();
  await oauthHandler(
    {
      method: 'POST',
      headers: { 'x-groove-version-code': '16', 'x-forwarded-for': '198.51.100.12' },
      body: { provider: 'spotify', code: 'abc' },
    },
    postRes
  );
  assert.equal(postRes.statusCode, 410);
});

test('admin endpoint enforces mandatory version check and Bearer auth', async () => {
  const blockedRes = createMockRes();
  await adminHandler({ method: 'GET', headers: { 'x-groove-version-code': '15' }, query: {} }, blockedRes);
  assert.equal(blockedRes.statusCode, 426);

  const unauthRes = createMockRes();
  await adminHandler({ method: 'GET', headers: { 'x-groove-version-code': '16' }, query: {} }, unauthRes);
  assert.equal(unauthRes.statusCode, 401);
});

test('mergeVaultDocuments enforces playlist removal, first-sync tombstones, and dislike mutual exclusion', () => {
  // Primary playlist tombstone removal should apply on primary tracks too
  const deletedPrimary = mergePlaylistPair(
    {
      id: 'pl_del',
      name: 'Mix',
      updatedAt: 1000,
      tracks: [{ id: 't1', title: 'Song', artist: 'Artist', addedAt: 500 }],
    },
    {
      id: 'pl_del',
      name: 'Mix',
      updatedAt: 2000,
      tracks: [{ id: 't1', title: 'Song', artist: 'Artist', addedAt: 500 }],
      removedTrackIds: [{ id: 't1', deletedAt: 1500 }],
    }
  );
  assert.equal(deletedPrimary.tracks.length, 0);

  // First sync should still filter unliked / undisliked tombstones & resolve like vs dislike by timestamp
  const merged = mergeVaultDocuments(
    null,
    {
      likedTracks: [
        { id: 't_both', title: 'Both', artist: 'A', addedAt: 1000 },
        { id: 't_unliked', title: 'Unliked', artist: 'B', addedAt: 1000 },
      ],
      unlikedTrackIds: [{ id: 't_unliked', deletedAt: 2000 }],
      dislikedTracks: [{ id: 't_both', title: 'Both', artist: 'A', dislikedAt: 2500 }],
      updatedAt: 3000,
    },
    3000
  );
  assert.deepEqual(merged.likedTracks.map((t) => t.id), []);
  assert.deepEqual(merged.dislikedTracks.map((t) => t.id), ['t_both']);
});

test('sanitizeNoSqlKeys, sanitizeFiniteInt, and token validation fail safely', () => {
  const cleaned = sanitizeNoSqlKeys({
    name: 'Ok',
    $where: '1==1',
    nested: { $ne: null, safe: 42 },
  });
  assert.equal('$where' in cleaned, false);
  assert.equal('$ne' in cleaned.nested, false);
  assert.equal(cleaned.nested.safe, 42);

  assert.equal(sanitizeFiniteInt('not-a-number', 0, 0, 1000), 0);
  assert.equal(sanitizeFiniteInt(Infinity, 5, 0, 1000), 5);
  assert.equal(sanitizeFiniteInt(250, 0, 0, 1000), 250);

  assert.equal(verifyAuthToken('not.a.jwt'), null);
  const badPayload = `${Buffer.from('{"alg":"none","typ":"JWT"}').toString('base64url')}.${Buffer.from('{bad').toString('base64url')}.sig`;
  assert.equal(verifyAuthToken(badPayload), null);

  const tok = signAuthToken({ id: 'u1', email: 'u1@example.com', tokenVersion: 2 });
  const claims = verifyAuthToken(tok);
  assert.equal(isTokenVersionValid({ id: 'u1', tokenVersion: 2 }, claims), true);
  assert.equal(isTokenVersionValid({ id: 'u1', tokenVersion: 3 }, claims), false);
});


test('lyrics timing is shared only once listeners agree', async () => {
  const { agreedOffset } = await import('../api/ai.js');
  assert.deepEqual(agreedOffset([]), { offsetMs: null, votes: 0 });
  assert.deepEqual(agreedOffset([4200]), { offsetMs: null, votes: 1 }); // one person is not enough
  assert.equal(agreedOffset([4200, 4400]).offsetMs, 4300); // median, rounded to 50 ms
  assert.equal(agreedOffset([4200, 9000]).offsetMs, null); // they disagree
  const r = agreedOffset([4000, 4100, 4150, 20000]); // one odd vote can't move it
  assert.equal(r.offsetMs, 4150);
  assert.equal(r.votes, 3);
  assert.equal(agreedOffset(['x', null, 1500, 1600]).offsetMs, 1550);
});

test('versions below RELEASE.oldest must update, and nobody else', () => {
  const release = { latestVersionCode: 27, minSupportedVersionCode: 25 };
  for (const have of [0, 16, 23, 24]) assert.equal(heardBy(release, have).mandatory, true, `${have} is too old`);
  for (const have of [25, 26, 27]) assert.equal(heardBy(release, have).mandatory, false, `${have} may go on`);
  assert.equal(heardBy(release, 26, true).mandatory, true, 'an admin can insist');
  assert.ok(RELEASE.oldest <= RELEASE.code);
});
