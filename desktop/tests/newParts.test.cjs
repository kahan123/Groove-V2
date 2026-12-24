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
const social = load('src/engine/social.ts', 'social');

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
  assert.equal(jam.correction(-400, true).jump, true, 'a song that just started lines up at once');
  assert.equal(jam.correction(-400).jump, false, 'later on it only nudges');
});
test('Jam: jumps learn how long jumping takes on this device', () => {
  const aim = new jam.JumpAim();
  assert.equal(aim.settling('a', -600, 0), false, 'the song has a moment to start');
  assert.equal(aim.settling('a', -600, 1300), true);
  aim.jumped(1300);
  assert.equal(aim.settling('a', -480, 1600), false, 'the jump lands first');
  assert.equal(aim.lead, 120);
  assert.equal(aim.settling('a', -480, 2600), true);
  assert.equal(aim.lead, 600, 'it landed 480 ms late, so the next aims 480 ms further');
  aim.jumped(2600);
  aim.settling('a', 10, 3900);
  aim.jumped(3900);
  assert.equal(aim.settling('a', -500, 5200), false, 'three jumps a song at most');
  assert.equal(aim.settling('b', 0, 5300), false);
  assert.equal(aim.settling('b', 0, 6600), true, 'a new song starts over');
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
test('messages: only what could still work offers another try', () => {
  assert.ok(social.couldRetry(new Error('fetch failed')) && social.isNetworkErr(new Error('fetch failed')));
  assert.ok(social.couldRetry(new Error('Messages are unavailable right now.')));
  assert.ok(!social.couldRetry(new Error('Wait for Ravi to answer first.')));
  assert.ok(!social.couldRetry(new Error('You can’t message this person.')));
});
test('messages: the last line of a chat is told from your side', () => {
  const chat = (from, kind, preview) => ({ last: { from, kind, preview } });
  assert.equal(social.lastLine(chat('me', 'blend_request', 'wants to Blend with you'), 'me'), 'You asked to blend');
  assert.equal(social.lastLine(chat('ravi', 'blend_request', 'wants to Blend with you'), 'me'), 'Wants to blend with you');
  assert.equal(social.lastLine(chat('me', 'text', 'Hi'), 'me'), 'You: Hi');
  assert.equal(social.lastLine(chat('ravi', 'text', 'Hi'), 'me'), 'Hi');
  assert.equal(social.lastLine({ last: null }, 'me'), 'Say hello');
  assert.equal(social.agoText(Date.now()), 'now');
  assert.equal(social.agoText(Date.now() - 300_000), '5m ago');
});
