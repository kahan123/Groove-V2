// One odd record must never break the admin page.
const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const esbuild = require('esbuild');
const load = (file) => {
  const out = esbuild.buildSync({ entryPoints: [path.join(__dirname, '..', file)], bundle: true, write: false, format: 'cjs', platform: 'node' });
  const m = { exports: {} };
  new Function('module', 'exports', 'require', out.outputFiles[0].text)(m, m.exports, require);
  return m.exports;
};
const { cleanOverview, cleanDetail } = load('src/engine/adminData.ts');
const user = { id: 'u1', username: 'Asha', email: 'a@x.test', isOnline: true, nowPlaying: { title: 'Raabta', artist: 'Arijit Singh' }, lastSeenAt: 5, totalPlays: 3 };

test('admin: people without a name, an email or anything at all', () => {
  const r = cleanOverview({ summary: { totalUsers: 4 }, users: [user, { id: 'u2' }, null, { id: 'u3', username: null, email: undefined, nowPlaying: {} }], messages: [{ id: 'm' }] });
  assert.equal(r.users.length, 3);
  assert.equal(r.users[1].username, 'No name');
  assert.equal(r.users[1].email, '');
  assert.equal(r.users[2].nowPlaying, null);
  assert.equal(r.users[0].nowPlaying.title, 'Raabta');
  assert.equal(r.messages[0].severity, 'info');
});
test('admin: an empty or unexpected answer still makes a page', () => {
  for (const odd of [null, {}, { users: 'no' }, { users: {}, messages: 5, summary: null }]) assert.deepEqual(cleanOverview(odd).users, []);
});
test('admin: a listener with every part missing in turn', () => {
  const full = { user, stats: { totalPlays: 1 }, playHistory: [{ title: 'A', artist: 'B' }], topArtists: [{ artist: 'B', plays: 2 }], searches: [{ query: 'q', searchedAt: 1 }], playlists: [{ id: 'p', name: 'P', tracks: [{}] }], recentActivity: [{ type: 'like' }], ai: { today: 1, byDay: [{ day: 'x', count: 1 }] }, aiLog: [{ task: 'dj' }], aiChat: [{ role: 'user', text: 'hi', songs: [{}] }], friends: [{ id: 'f' }], conversations: [{ messages: [{}] }], reports: { against: [], filed: [] } };
  for (const k of Object.keys(full)) {
    if (k === 'user') continue;
    const d = cleanDetail({ ...full, [k]: undefined });
    for (const part of ['playHistory', 'topArtists', 'searches', 'playlists', 'recentActivity', 'aiLog', 'aiChat', 'friends', 'conversations']) assert.ok(Array.isArray(d[part]), `${part} without ${k}`);
    assert.equal(typeof d.stats.totalPlays, 'number');
  }
  const d = cleanDetail(full);
  assert.equal(d.friends[0].username, 'No name');
  assert.equal(d.conversations[0].with.username, 'No name');
  assert.equal(d.playlists[0].tracks[0].title, 'Untitled');
  assert.throws(() => cleanDetail({}), /didn’t send/);
});
