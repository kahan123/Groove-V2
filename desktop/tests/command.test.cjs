const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const fs = require('node:fs');
const os = require('node:os');
const { buildSync } = require('esbuild');
const out = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'groove-cmd-')), 'c.cjs');
buildSync({ entryPoints: [path.join(__dirname, '../src/engine/command.ts')], bundle: true, format: 'cjs', outfile: out, platform: 'node' });
const { parseCommand, soundsLikeAVibe } = require(out);

const cases = {
  'pause': [{ do: 'pause' }],
  'play kesariya': [{ do: 'play', q: 'kesariya', how: 'now' }],
  'Play Kesariya by Arijit Singh and slow it down': [{ do: 'play', q: 'kesariya by arijit singh', how: 'now' }, { do: 'mood', id: 'slowed' }],
  'play rock and roll': [{ do: 'play', q: 'rock and roll', how: 'now' }],
  'play rock and roll and sleep in 20 minutes': [{ do: 'play', q: 'rock and roll', how: 'now' }, { do: 'sleep', min: 20 }],
  'sleep in half an hour': [{ do: 'sleep', min: 30 }],
  'stop after this song': [{ do: 'sleep', end: true }],
  'cancel the sleep timer': [{ do: 'sleep', off: true }],
  'skip to the best part': [{ do: 'hook' }],
  'chorus': [{ do: 'hook' }],
  'skip 30 seconds': [{ do: 'seek', by: 30000 }],
  'go to 1:45': [{ do: 'seek', to: 105000 }],
  'rewind 10s': [{ do: 'seek', by: -10000 }],
  'volume 40%': [{ do: 'volume', to: 0.4 }],
  'louder': [{ do: 'volume', by: 0.15 }],
  'unmute': [{ do: 'volume', to: -1 }],
  // Songs with a feeling in their name are still songs.
  'play party rock anthem': [{ do: 'play', q: 'party rock anthem', how: 'now' }],
  "play don't worry be happy": [{ do: 'play', q: "don't worry be happy", how: 'now' }],
  'play something just like this': [{ do: 'play', q: 'something just like this', how: 'now' }],
  '1.25x': [{ do: 'speed', rate: 1.25 }],
  'karaoke': [{ do: 'fx', key: 'vocal', on: true }],
  '8d and more bass': [{ do: 'fx', key: 'orbit', on: true }, { do: 'fx', key: 'bass', on: true }],
  'agla gaana': [{ do: 'next' }],
  'tum hi ho bajao': [{ do: 'play', q: 'tum hi ho', how: 'now' }],
  'bajao tum hi ho yaar': [{ do: 'play', q: 'tum hi ho', how: 'now' }],
  '10 minute mein band karo': [{ do: 'sleep', min: 10 }],
  'queue excuses': [{ do: 'play', q: 'excuses', how: 'queue' }],
  'play excuses next': [{ do: 'play', q: 'excuses', how: 'next' }],
  'ap dhillon radio': [{ do: 'play', q: 'ap dhillon', how: 'radio' }],
  'more like this': [{ do: 'play', q: '', how: 'radio' }],
  'i love this song': [{ do: 'like' }],
  "what's this song about": [{ do: 'meaning' }],
  'make a playlist called Night Drive with this': [{ do: 'playlist', name: 'night drive', withCurrent: true }],
  'add this to gym playlist': [{ do: 'addTo', name: 'gym' }],
  'open my library': [{ do: 'open', page: 'library' }],
  'light mode': [{ do: 'theme', to: 'light' }],
  'loop this': [{ do: 'repeat', on: true, one: true }],
  'play something for a rainy evening': [{ do: 'vibe', prompt: 'something for a rainy evening' }],
  'automix off': [{ do: 'automix', on: false }],
};
for (const [text, want] of Object.entries(cases)) test(`"${text}"`, () => assert.deepEqual(parseCommand(text), want));

test('plain searches stay searches', () => {
  for (const s of ['arijit singh', 'kesariya', 'simon and garfunkel', 'closer', 'stop crying your heart out', 'radio ga ga', 'video games lana', 'go down deh', 'love story', 'next to me', 'open your eyes'])
    assert.deepEqual(parseCommand(s), [], s);
});
test('feelings are told from titles', () => {
  assert.ok(soundsLikeAVibe('sad songs for late night'));
  assert.ok(!soundsLikeAVibe('arijit singh'));
});
