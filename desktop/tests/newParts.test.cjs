const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const fs = require('node:fs');
const os = require('node:os');
const { buildSync } = require('esbuild');
const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'groove-new-'));
const load = (file, name) => {
  const outfile = path.join(dir, name + '.cjs');
  buildSync({ entryPoints: [path.join(__dirname, '..', file)], bundle: true, format: 'cjs', outfile, platform: 'node', define: { 'import.meta.url': '""' } });
  return require(outfile);
};
const imp = load('electron/importers.ts', 'importers');
const jam = load('src/engine/jam.ts', 'jam');
const sing = load('src/engine/sing.ts', 'sing');

test('lists: a CSV with a header, and a pasted list', () => {
  assert.deepEqual(imp.readList('Track name,Artist name,Duration (ms)\n"Hello, Goodbye",The Beatles,209000'), [{ title: 'Hello, Goodbye', artist: 'The Beatles', durationMs: 209000 }]);
  assert.deepEqual(imp.readList('1. 99 Problems - Jay-Z\nKesariya'), [{ title: '99 Problems', artist: 'Jay-Z' }, { title: 'Kesariya', artist: '' }]);
});
test('links from other services are recognised', () => {
  assert.ok(imp.isAppleMusic('https://music.apple.com/in/playlist/chill/pl.abc'));
  assert.ok(imp.isJioSaavn('https://www.jiosaavn.com/featured/lofi/xyz'));
  assert.ok(!imp.isAppleMusic('https://open.spotify.com/playlist/1'));
});
test('Jam: far off jumps, a little off nudges, close enough stays', () => {
  assert.equal(jam.correction(2000).jump, true);
  assert.deepEqual(jam.correction(20), { jump: false, rate: 1 });
  assert.ok(jam.correction(200).rate < 1 && jam.correction(-200).rate > 1);
});
test('Jam: a code is read from a link, a QR code or typing', () => {
  assert.equal(jam.jamCodeIn('https://groove-studio-app.vercel.app/open/?jam=ab12cd'), 'AB12CD');
  assert.equal(jam.jamCodeIn('groove://jam/AB12CD'), 'AB12CD');
  assert.equal(jam.jamCodeIn('ab12cd'), 'AB12CD');
  assert.equal(jam.jamCodeIn('hello there'), null);
});
test('Sing along: words on time score, silence does not', () => {
  const starts = [0, 500, 1000, 1500];
  const voice = (on) => Array.from({ length: 100 }, (_, i) => ({ at: i * 20, on: on(i * 20) }));
  assert.ok(sing.scoreLine(starts, voice((t) => starts.some((s) => t >= s && t < s + 250)), 0, 2000) > 0.9);
  assert.equal(sing.scoreLine(starts, voice(() => false), 0, 2000), 0);
});
