const test = require('node:test');
const assert = require('node:assert/strict');
const { StreamSession } = require('../dist-electron/streamSession.js');

/** Sessions that are good or cut off, in the order given. */
const make = (good, opts = {}) => {
  let made = 0;
  const s = new StreamSession(async () => ({ id: made, good: good[made++] ?? true }), async (c) => c.good, opts.tries ?? 6, opts.grace ?? 0);
  return { s, made: () => made };
};

test('keeps trying until a session is not cut off', async () => {
  const { s, made } = make([false, false, true]);
  assert.equal((await s.get()).client.id, 2);
  assert.equal(made(), 3);
});
test('everyone asking at once shares one session', async () => {
  const { s, made } = make([true]);
  const all = await Promise.all(Array.from({ length: 8 }, () => s.get()));
  assert.equal(made(), 1);
  assert.ok(all.every((x) => x.no === 1));
});
test('a cut link replaces the session once, however many songs notice', async () => {
  const { s, made } = make([true, true, true]);
  const { no } = await s.get();
  await Promise.all([s.retire(no), s.retire(no), s.retire(no)]);
  assert.ok((await s.get()).no > no);
  assert.ok(made() <= 3);
  await s.retire(no); // an old complaint changes nothing
  const now = made();
  await s.get();
  assert.equal(made(), now);
});
test('a session that was just checked is not blamed for one dead link', async () => {
  const { s, made } = make([true, true], { grace: 60_000 });
  const { no } = await s.get();
  await s.retire(no);
  assert.equal(made(), 1);
});
test('gives up after a few tries and still returns something', async () => {
  const { s, made } = make([false, false, false, false], { tries: 3 });
  assert.ok(await s.get());
  assert.equal(made(), 3);
});
test('a failed start is tried again next time', async () => {
  let n = 0;
  const s = new StreamSession(async () => { if (n++ === 0) throw new Error('offline'); return {}; }, async () => true);
  await assert.rejects(s.get());
  assert.ok(await s.get());
});
