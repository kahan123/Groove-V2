const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const fs = require('node:fs');
const os = require('node:os');
const { buildSync } = require('esbuild');
const out = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'groove-queue-')), 'q.cjs');
buildSync({ entryPoints: [path.join(__dirname, '../src/engine/queueOrder.ts')], bundle: true, format: 'cjs', outfile: out, platform: 'node' });
const { shuffled, unshuffled, around } = require(out);
const list = (n) => Array.from({ length: n }, (_, i) => ({ id: `s${i}` }));
const ids = (q) => q.map((t) => t.id);
const seeded = (s) => () => ((s = (s * 16807) % 2147483647) / 2147483647);

test('shuffle plays every song once before anything repeats', () => {
  const q = list(40);
  const r = shuffled(q, 12, new Set(), seeded(3));
  assert.equal(r.index, 0);
  assert.equal(r.queue[0].id, 's12');
  assert.deepEqual([...ids(r.queue)].sort(), [...ids(q)].sort());
  assert.notDeepEqual(ids(r.queue), ids(q));
});
test('songs you already heard stay behind you, so Previous is what you heard', () => {
  const r = shuffled(list(10), 4, new Set(['s2', 's3']), seeded(5));
  assert.deepEqual(ids(r.queue).slice(0, 3), ['s2', 's3', 's4']);
  assert.equal(r.index, 2);
  assert.equal(r.queue.length, 10);
});
test('turning shuffle off puts the list back, still on the same song', () => {
  const q = list(20);
  const s = shuffled(q, 7, new Set(), seeded(9));
  const back = unshuffled(s.queue, s.index + 3, q);
  assert.deepEqual(ids(back.queue), ids(q));
  assert.equal(back.queue[back.index].id, s.queue[s.index + 3].id);
});
test('what you removed stays out, what you added comes next', () => {
  const q = list(6);
  const s = shuffled(q, 0, new Set(), seeded(2));
  const edited = [...s.queue.filter((t) => t.id !== 's4'), { id: 'new' }];
  const back = unshuffled(edited, 0, q);
  assert.deepEqual(ids(back.queue), ['s0', 'new', 's1', 's2', 's3', 's5']);
});
test('the same song twice keeps both copies', () => {
  const a = { id: 'a' };
  const q = [a, { id: 'b' }, { id: 'a' }, { id: 'c' }];
  const s = shuffled(q, 1, new Set(['a']), seeded(4));
  assert.equal(s.queue.filter((t) => t.id === 'a').length, 2);
  assert.equal(unshuffled(s.queue, s.index, q).queue.length, 4);
});
test('current song that was added while shuffled carries on into the list', () => {
  const q = list(3);
  const back = unshuffled([{ id: 'x' }, ...q], 0, q);
  assert.deepEqual(ids(back.queue), ['x', 's0', 's1', 's2']);
  assert.equal(back.index, 0);
});
test('a long queue is remembered around where you are', () => {
  const r = around(list(300), 175);
  assert.equal(r.queue.length, 60);
  assert.equal(r.queue[r.index].id, 's175');
  const end = around(list(300), 299);
  assert.equal(end.queue[end.index].id, 's299');
  const start = around(list(300), 2);
  assert.equal(start.queue[start.index].id, 's2');
  assert.equal(around(list(5), 4).index, 4);
});
