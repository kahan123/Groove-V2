const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const fs = require('node:fs');
const os = require('node:os');
const { buildSync } = require('esbuild');
const out = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'groove-foryou-')), 'f.cjs');
buildSync({ entryPoints: [path.join(__dirname, '../src/engine/forYou.ts')], bundle: true, format: 'cjs', outfile: out, platform: 'node' });
const { finish, seeds, choose, taste, partOf } = require(out);
const now = new Date(2026, 11, 22, 21, 0).getTime();
const H = 3_600_000;
const play = (id, artist, hoursAgo, share = 1) => ({ playSessionId: id + hoursAgo, trackId: id, title: `T ${id}`, artist, durationMs: 200_000, durationPlayedMs: 200_000 * share, playedAt: now - hoursAgo * H, sourceType: 'STREAM' });
const song = (id, artist, title = `T ${id}`) => ({ id, title, artist, sourceType: 'STREAM', durationMs: 200_000 });
const seeded = (s) => () => ((s = (s * 16807) % 2147483647) / 2147483647);

test('a skipped song counts against, a finished one for', () => {
  assert.ok(finish({ durationMs: 200_000, durationPlayedMs: 12_000 }) < 0);
  assert.ok(finish({ durationMs: 200_000, durationPlayedMs: 195_000 }) > 0.9);
});
test('songs you keep skipping are never used to start from', () => {
  const h = [...Array(6)].map((_, i) => play('skip', 'Bored', 30 + i, 0.05)).concat(play('love', 'Asha', 26));
  assert.deepEqual(seeds(h, [], new Set(), now, 4, seeded(1)).map((s) => s.id), ['love']);
});
test('what you play at this hour counts more', () => {
  const evening = [1, 2, 3].map((d) => play('eve', 'Night Owl', d * 24));
  const morning = [1, 2, 3].map((d) => play('morn', 'Early Bird', d * 24 + 13));
  const t = taste([...evening, ...morning], [], now);
  assert.ok(t.get('Night Owl') > t.get('Early Bird') * 1.4);
});
test('starts from different artists', () => {
  const h = [...Array(8)].map((_, i) => play(`a${i}`, 'Arijit Singh, Someone', i + 80)).concat(play('b', 'Shreya', 90), play('c', 'KK', 95));
  const s = seeds(h, [], new Set(), now, 3, seeded(4));
  assert.equal(new Set(s.map((x) => x.artist.split(',')[0])).size, 3);
});
test('leaves out dislikes and the last three days, two songs an artist at most', () => {
  const seed = { id: 's', title: 'Seed', artist: 'Asha', weight: 1 };
  const tracks = [song('s', 'Asha'), song('heard', 'X'), song('no', 'Y'), ...[1, 2, 3, 4].map((i) => song(`z${i}`, 'Zed')), song('ok', 'Omar')];
  const p = choose([{ seed, tracks }], [play('heard', 'X', 20)], [], [song('no', 'Y')], now);
  assert.deepEqual(p.map((x) => x.track.id).sort(), ['ok', 'z1', 'z2']);
  assert.ok(p.every((x) => x.because === 'Seed'));
});
test('the same song under two names is offered once', () => {
  const seed = { id: 's', title: 'Seed', artist: 'A', weight: 1 };
  assert.equal(choose([{ seed, tracks: [song('1', 'KK', 'Alvida'), song('2', 'KK', 'Alvida (Remastered)')] }], [], [], [], now).length, 1);
});
test('a song near two of yours beats one near only one', () => {
  const a = { id: 'a', title: 'A', artist: 'P', weight: 0.8 };
  const b = { id: 'b', title: 'B', artist: 'Q', weight: 0.8 };
  const p = choose([{ seed: a, tracks: [song('one', 'M'), song('both', 'N')] }, { seed: b, tracks: [song('both', 'N')] }], [], [], [], now);
  assert.equal(p[0].track.id, 'both');
});
test('after midnight is still last night', () => {
  assert.equal(partOf(new Date(2026, 11, 22, 23, 30).getTime()), partOf(new Date(2026, 11, 23, 2, 0).getTime()));
  assert.notEqual(partOf(new Date(2026, 11, 22, 9).getTime()), partOf(new Date(2026, 11, 22, 14).getTime()));
});
