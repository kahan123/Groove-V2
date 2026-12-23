const test = require('node:test');
const assert = require('node:assert/strict');
const { hookFromHeatmap, hookFromLyrics, defaultHook, parseHeatmap } = require('../dist-electron/hooks.js');

test('heatmap: finds the replay peak and ignores the intro', () => {
  const dur = 200_000;
  // Replays fade over the song, with a bump at 100 s.
  const markers = Array.from({ length: 100 }, (_, i) => ({ startMs: i * 2000, durationMs: 2000, intensity: i < 3 ? 1 : 0.7 - i * 0.004 + (i >= 50 && i < 56 ? 0.25 : 0) }));
  const h = hookFromHeatmap(markers, dur);
  assert.equal(h.source, 'heatmap');
  assert.ok(h.startMs >= 96_000 && h.startMs <= 102_000, String(h.startMs));
  assert.equal(h.endMs - h.startMs, 25_000);
  // A steady fade with no bump says nothing.
  assert.equal(hookFromHeatmap(markers.map((m, i) => ({ ...m, intensity: i < 3 ? 1 : 0.7 - i * 0.004 })), dur), null);
  assert.equal(hookFromHeatmap([], dur), null);
});

test('chorus: the most repeated line, from its return', () => {
  const lines = [
    { timeMs: 10_000, text: 'Verse one goes here' },
    { timeMs: 30_000, text: 'Kesariya tera ishq hai piya' },
    { timeMs: 60_000, text: 'Verse two goes here' },
    { timeMs: 80_000, text: 'Kesariya tera ishq hai piya!' },
    { timeMs: 150_000, text: 'kesariya tera ishq hai piya' },
  ];
  const h = hookFromLyrics(lines, 240_000);
  assert.equal(h.source, 'chorus');
  assert.equal(h.startMs, 78_500);
  assert.equal(hookFromLyrics(lines.slice(0, 3), 240_000), null);
});

test('default hook sits a third in and fits short songs', () => {
  assert.deepEqual(defaultHook(180_000), { startMs: 59_400, endMs: 84_400, source: 'default' });
  const short = defaultHook(20_000);
  assert.ok(short.endMs <= 20_000 && short.endMs - short.startMs >= 10_000);
});

test('parses heatmap markers out of a response', () => {
  const text = '{"x":{"startMillis":"0","durationMillis":"2000","intensityScoreNormalized":1},{"startMillis":"2000","durationMillis":"2000","intensityScoreNormalized":0.25}}';
  assert.deepEqual(parseHeatmap(text), [{ startMs: 0, durationMs: 2000, intensity: 1 }, { startMs: 2000, durationMs: 2000, intensity: 0.25 }]);
});

test('feed: liked artists rise, skipped ones drop, artists are spaced out', () => {
  const { rankFeed, artistKey } = require('../dist-electron/hooks.js');
  assert.equal(artistKey('Pritam, Arijit Singh'), 'pritam');
  assert.equal(artistKey('Diljit Dosanjh feat. Sia'), 'diljit dosanjh');
  const c = (id, artist) => ({ id, artist });
  const cands = [c('a1', 'A'), c('a2', 'A'), c('a3', 'A'), c('b1', 'B'), c('c1', 'C'), c('d1', 'D'), c('e1', 'E'), c('x1', 'Skipped'), c('s1', 'Seen')];
  const ctx = { affinity: { a: 6, skipped: -5 }, seen: new Set(['s1']), disliked: new Set(), inLibrary: new Set(), recentArtists: [] };
  const out = rankFeed(cands, ctx, 8, () => 0.5);
  const ids = out.map((x) => x.id);
  assert.equal(ids[0], 'a1'); // your favourite first
  assert.ok(!ids.includes('x1') && !ids.includes('s1'));
  // A never twice within four hooks, unless the feed runs out of other artists.
  const firstFive = ids.slice(0, 5).map((id) => id[0]);
  assert.equal(firstFive.filter((x) => x === 'a').length, 1);
  assert.equal(out.length, 7);
});

test('taste: recent, full plays count most; liked and followed artists add up', () => {
  const { tasteProfile, weightedPick } = require('../dist-electron/hooks.js');
  const now = Date.now();
  const day = 86_400_000;
  const history = [
    ...Array.from({ length: 6 }, (_, i) => ({ trackId: 't1', title: 'Kesariya', artist: 'Arijit Singh, Pritam', durationPlayedMs: 200_000, playedAt: now - i * day })),
    { trackId: 't2', title: 'Old', artist: 'Old Band', durationPlayedMs: 200_000, playedAt: now - 90 * day },
    { trackId: 't3', title: 'Skipped', artist: 'Skip Artist', durationPlayedMs: 5_000, playedAt: now },
  ];
  const p = tasteProfile(history, [{ id: 'x', artist: 'Arijit Singh' }], ['AP Dhillon'], now);
  assert.ok(p.affinity['arijit singh'] > 2.5);
  assert.ok(p.affinity['old band'] < 0.1);
  assert.ok(p.affinity['skip artist'] < 0.5);
  assert.equal(p.affinity['ap dhillon'], 1.5);
  assert.equal(p.topTracks[0].id, 't1');
  assert.equal(p.topArtists[0], 'arijit singh');
  assert.ok(p.heard.has('t1') && !p.heard.has('t2'));
  const picks = weightedPick([{ id: 'a', weight: 100 }, { id: 'b', weight: 0.001 }], 1, () => 0.5);
  assert.equal(picks[0].id, 'a');
});
