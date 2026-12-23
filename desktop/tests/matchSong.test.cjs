const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const fs = require('node:fs');
const os = require('node:os');
const { buildSync } = require('esbuild');
const out = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'groove-match-')), 'm.cjs');
buildSync({ entryPoints: [path.join(__dirname, '../src/engine/matchSong.ts')], bundle: true, format: 'cjs', outfile: out, platform: 'node' });
const { matchSong } = require(out);
const s = (title, artist) => ({ title, artist });
const pick = (want, list) => matchSong(want, list)?.title ?? null;

test('a song that does not exist finds nothing, not the first result', () => {
  assert.equal(pick(s('Moonlight Over Surat', 'Arijit Singh'), [s('Kesariya', 'Arijit Singh'), s('Tum Hi Ho', 'Arijit Singh')]), null);
});
test('the original wins over lofi, slowed and live versions', () => {
  assert.equal(pick(s('Kesariya', 'Arijit Singh'), [s('Kesariya (Lofi Mix)', 'Arijit Singh'), s('Kesariya (From "Brahmastra")', 'Pritam, Arijit Singh'), s('Kesariya - Slowed + Reverb', 'Arijit Singh')]), 'Kesariya (From "Brahmastra")');
});
test('asking for a version gets that version', () => {
  assert.equal(pick(s('Kesariya Lofi', 'Arijit Singh'), [s('Kesariya', 'Arijit Singh'), s('Kesariya Lofi', 'Arijit Singh')]), 'Kesariya Lofi');
});
test('the right artist wins over a cover with the same name', () => {
  assert.equal(matchSong(s('Tum Hi Ho', 'Arijit Singh'), [s('Tum Hi Ho', 'Some Cover Band'), s('Tum Hi Ho', 'Mithoon, Arijit Singh')]).artist, 'Mithoon, Arijit Singh');
});
test('spacing, case, accents and Hindi script do not matter', () => {
  assert.equal(pick(s('Tumhiho', 'arijit singh'), [s('Tum Hi Ho', 'Arijit Singh')]), 'Tum Hi Ho');
  assert.equal(pick(s('Déjà Vu', 'Beyonce'), [s('Deja Vu', 'Beyoncé')]), 'Deja Vu');
  assert.equal(pick(s('केसरिया', 'अरिजीत सिंह'), [s('कलंक', 'अरिजीत सिंह'), s('केसरिया', 'अरिजीत सिंह')]), 'केसरिया');
});
test('a similar title by the same artist is not close enough', () => {
  assert.equal(pick(s('Channa Mereya', 'Arijit Singh'), [s('Mereya', 'Arijit Singh'), s('Channa Ve', 'Akhil Sachdeva')]), null);
});
