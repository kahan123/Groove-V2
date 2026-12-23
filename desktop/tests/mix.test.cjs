const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const fs = require('node:fs');
const os = require('node:os');
const { buildSync } = require('esbuild');
const out = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'groove-mix-')), 'm.cjs');
buildSync({ entryPoints: [path.join(__dirname, '../src/audio/mixPlan.ts')], bundle: true, format: 'cjs', outfile: out, platform: 'node' });
const { planMix, deckMixAt, mixOrder, BeatLock } = require(out);

const song = ({ bpm = 100, secs = 200, conf = 0.8, key = 0, start = 0, bodyEnd, energy = 0.5, downbeat = 0 }) => {
  const gap = 60000 / bpm;
  const beats = [];
  for (let t = start; t < secs * 1000 - 100; t += gap) beats.push(t);
  return { v: 2, durationMs: secs * 1000, peaks: new Uint8Array(3), bpm, beatConfidence: conf, beatsMs: Float32Array.from(beats), downbeat, key, keyConfidence: 1, soundStartMs: start, soundEndMs: secs * 1000 - 300, bodyEndMs: bodyEnd ?? secs * 1000 - 2000, energy };
};
const onBeat = (s, ms) => Math.min(...Array.from(s.beatsMs).map((b) => Math.abs(b - ms)));

test('close tempos lock: starts on a "one", incoming runs at the outgoing tempo', () => {
  const a = song({ bpm: 100 });
  const b = song({ bpm: 104, start: 400 });
  const p = planMix(a, b);
  assert.equal(p.kind, 'beat');
  assert.ok(onBeat(a, p.startMs) < 1);
  assert.equal(Math.round(p.startMs / 600) % 4, 0);
  assert.ok(onBeat(b, p.inMs) < 1);
  // k beats later both songs are on a beat together.
  for (const k of [4, 8, 15]) assert.ok(Math.abs(onBeat(b, p.inMs + k * p.outBeatMs * p.rate)) < 2);
  assert.ok(p.startMs + p.lengthMs <= a.soundEndMs + 1);
});

test('half-time songs still meet', () => {
  const p = planMix(song({ bpm: 140 }), song({ bpm: 71 }));
  assert.equal(p.kind, 'beat');
  assert.ok(Math.abs(p.rate - 1) < 0.03);
});

test('far tempos or no beat: a short wash instead of a stretch', () => {
  assert.equal(planMix(song({ bpm: 90 }), song({ bpm: 118 })).kind, 'wash');
  const p = planMix(song({ bpm: 90, conf: 0.1 }), song({ bpm: 90 }));
  assert.equal(p.kind, 'wash');
  assert.equal(p.rate, 1);
  assert.ok(p.lengthMs <= 4200);
});

test('clashing keys overlap for less time', () => {
  const a = song({ bpm: 120, key: 0 });
  assert.ok(planMix(a, song({ bpm: 120, key: 6 })).beats < planMix(a, song({ bpm: 120, key: 7 })).beats);
});

test('a long fade-out is not mixed over silence', () => {
  const a = song({ bpm: 120, secs: 240, bodyEnd: 205000 });
  const p = planMix(a, song({ bpm: 121 }));
  assert.ok(p.startMs < 212000 && p.startMs > 190000, `starts ${p.startMs}`);
});

test('never two basslines at once, and never a hole in the volume', () => {
  for (let t = 0; t <= 1.0001; t += 0.02) {
    const { out: o, inc: i } = deckMixAt({ kind: 'beat', beats: 16 }, t);
    assert.ok(Math.min(o.bass, i.bass) < -12, `both basses open at ${t}`);
    assert.ok(o.gain ** 2 + i.gain ** 2 > 0.9, `hole at ${t}`);
  }
  assert.ok(deckMixAt({ kind: 'beat', beats: 16 }, 0).inc.gain < 0.001);
  assert.ok(deckMixAt({ kind: 'beat', beats: 16 }, 1).out.gain < 0.001);
  assert.ok(Math.abs(deckMixAt({ kind: 'beat', beats: 16 }, 1).inc.bass) < 0.01);
});

// 74 meets 130 through double time (148), then down.
test('mix order keeps tempo neighbours together and loses nothing', () => {
  const list = [70, 128, 72, 126, 74, 130].map((bpm) => ({ bpm, a: song({ bpm }) }));
  const r = mixOrder([...list, { bpm: 0, a: null }], (x) => x.a, song({ bpm: 70 }));
  assert.equal(r.length, 7);
  assert.deepEqual(r.map((x) => x.bpm), [70, 72, 74, 130, 128, 126, 0]);
});

/** Plays the lock against a clock that reads up to 14 ms wrong either way. */
const runLock = (startErr, { jitter = 14, secs = 6 } = {}) => {
  let seed = 7;
  const rnd = () => ((seed = (seed * 16807) % 2147483647) / 2147483647) * 2 - 1;
  const lock = new BeatLock();
  let err = startErr;
  const rates = [];
  for (let t = 0; t < secs * 1000; t += 7) {
    const r = lock.step(err + rnd() * jitter, 7);
    rates.push(r);
    err += (r - 1) * 7;
  }
  return { err, rates };
};
test('beat lock: pulls a late or early song onto the beat', () => {
  for (const e of [60, -60, 25]) assert.ok(Math.abs(runLock(e).err) < 14, String(runLock(e).err));
});
test('beat lock: never changes speed enough to hear, and leaves a locked song alone', () => {
  assert.ok(Math.max(...runLock(80).rates.map((r) => Math.abs(r - 1))) <= 0.0251);
  assert.ok(runLock(0).rates.every((r) => r === 1));
  assert.ok(runLock(60).rates.slice(-150).every((r) => r === 1));
});
