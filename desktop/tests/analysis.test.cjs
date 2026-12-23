// Song analysis against audio whose tempo, beat positions and key are known because we made it.
const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const fs = require('node:fs');
const os = require('node:os');
const { buildSync } = require('esbuild');

const out = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'groove-an-')), 'a.cjs');
buildSync({ entryPoints: [path.join(__dirname, '../src/audio/analysis.ts')], bundle: true, format: 'cjs', outfile: out, platform: 'node' });
const { analyze, SR, keyDistance, keyName } = require(out);

let seed = 7;
const rnd = () => ((seed = (seed * 16807) % 2147483647) / 2147483647) * 2 - 1;

/** Four-on-the-floor with a heavier "one", hats on the off-beats and a chord bed. */
function song({ bpm, secs = 45, lead = 0, fade = 0, chords = [[0, 4, 7]], root = 261.63 }) {
  const x = new Float32Array(SR * secs);
  const beat = (60 / bpm) * SR;
  const start = lead * SR;
  for (let b = 0; start + b * beat < x.length; b++) {
    const at = Math.round(start + b * beat);
    const one = b % 4 === 0;
    for (let i = 0; i < SR * 0.18 && at + i < x.length; i++) {
      const t = i / SR;
      x[at + i] += (one ? 0.95 : 0.55) * Math.exp(-t * 22) * Math.sin(2 * Math.PI * (52 + 70 * Math.exp(-t * 40)) * t);
    }
    const hat = Math.round(at + beat / 2);
    for (let i = 0; i < SR * 0.03 && hat + i < x.length; i++) x[hat + i] += 0.12 * rnd() * Math.exp(-i / 180);
  }
  for (let i = Math.round(start); i < x.length; i++) {
    const c = chords[Math.floor((i - start) / (beat * 4)) % chords.length];
    for (const n of c) x[i] += 0.05 * Math.sin((2 * Math.PI * root * Math.pow(2, n / 12) * i) / SR);
  }
  if (fade) for (let i = 0; i < fade * SR; i++) x[x.length - 1 - i] *= i / (fade * SR);
  return { x, beatMs: 60000 / bpm, startMs: lead * 1000 };
}

for (const bpm of [76, 92, 104, 120, 128, 140]) {
  test(`finds ${bpm} BPM and lands on its beats`, () => {
    const s = song({ bpm });
    const a = analyze(s.x);
    assert.ok(Math.abs(a.bpm - bpm) < 0.6, `got ${a.bpm}`);
    const mid = Array.from(a.beatsMs).slice(8, -8);
    const err = mid.map((t) => {
      const r = (t - s.startMs) / s.beatMs;
      return Math.abs(r - Math.round(r)) * s.beatMs;
    });
    err.sort((p, q) => p - q);
    assert.ok(err[Math.floor(err.length * 0.9)] < 22, `beats off by ${err[Math.floor(err.length * 0.9)].toFixed(1)} ms`);
    assert.ok(a.beatConfidence > 0.5, `confidence ${a.beatConfidence}`);
  });
}

test('knows which beat is the one', () => {
  const s = song({ bpm: 120 });
  const a = analyze(s.x);
  const t = a.beatsMs[a.downbeat + 8];
  const n = Math.round((t - s.startMs) / s.beatMs);
  assert.equal(((n % 4) + 4) % 4, 0);
});

test('finds silence at the start and the end of the body before a fade', () => {
  const a = analyze(song({ bpm: 110, lead: 2.5, fade: 9 }).x);
  assert.ok(Math.abs(a.soundStartMs - 2500) < 90, `start ${a.soundStartMs}`);
  assert.ok(a.bodyEndMs > 34000 && a.bodyEndMs < 43000, `body end ${a.bodyEndMs}`);
});

test('hears the key', () => {
  const inC = analyze(song({ bpm: 100, chords: [[0, 4, 7], [5, 9, 12], [7, 11, 14], [0, 4, 7]] }).x);
  assert.equal(keyName(inC.key), 'C major');
  const inAm = analyze(song({ bpm: 100, root: 220, chords: [[0, 3, 7], [5, 8, 12], [7, 10, 14], [0, 3, 7]] }).x);
  assert.equal(keyDistance(inAm.key, 21), 0);
});

test('is not sure about noise with no beat', () => {
  const x = new Float32Array(SR * 30);
  for (let i = 0; i < x.length; i++) x[i] = 0.2 * rnd();
  assert.ok(analyze(x).beatConfidence < 0.35);
});

test('key distance: neighbours blend, opposites clash', () => {
  assert.equal(keyDistance(0, 21), 0); // C major, A minor
  assert.equal(keyDistance(0, 7), 1); // C major, G major
  assert.equal(keyDistance(0, 6), 6); // C major, G flat major
});
