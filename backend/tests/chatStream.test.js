import test from 'node:test';
import assert from 'node:assert/strict';
import { buildChatStream, chatStreamer, CHAT_SPLIT } from '../lib/aiTasks.js';
import { _resetGemmaState, streamText } from '../lib/gemma.js';

test('streamed chat: reply text streams, the separator never shows, cards announced once', () => {
  const events = [];
  const on = chatStreamer((e) => events.push(e));
  let full = '';
  for (const piece of ['Here are some ', 'calm picks for studying.', '\n@', '@@\n{"songs": [{"ti', 'tle": "Weightless", "artist": "Marconi Union"}], "playlist": null}']) {
    full += piece;
    on(piece, full);
  }
  const text = events.filter((e) => e.t === 'delta').map((e) => e.text).join('');
  assert.equal(text, 'Here are some calm picks for studying.');
  assert.ok(!text.includes('@'));
  assert.deepEqual(events.filter((e) => e.t === 'cards'), [{ t: 'cards', kind: 'songs' }]);
});

test('streamed chat: no cards when there are no songs', () => {
  const events = [];
  const on = chatStreamer((e) => events.push(e));
  const full = `That line is about missing home.\n${CHAT_SPLIT}\n{"songs": [], "playlist": null, "followups": ["More like this"]}`;
  on(full, full);
  assert.equal(events.filter((e) => e.t === 'cards').length, 0);
});

test('streamed chat: a JSON answer sends no deltas but still finishes', () => {
  const events = [];
  const on = chatStreamer((e) => events.push(e));
  const full = '{"reply": "Try these.", "songs": [{"title": "Kesariya", "artist": "Arijit Singh"}]}';
  on(full, full);
  assert.equal(events.length, 0);
  const def = buildChatStream({ message: 'something romantic' }, {}, []);
  const r = def.finishText(full);
  assert.equal(r.reply, 'Try these.');
  assert.equal(r.songs.length, 1);
});

test('streamed chat: finishText splits the reply from its songs', () => {
  const def = buildChatStream({ message: 'something chill for studying' }, {}, []);
  assert.ok(def.prompt.includes(CHAT_SPLIT));
  const r = def.finishText(`Lo-fi and soft piano it is.\n${CHAT_SPLIT}\n{"songs": [{"title": "Weightless", "artist": "Marconi Union", "why": "slow and calm"}], "playlist": null, "followups": ["Make it a playlist"]}`);
  assert.equal(r.reply, 'Lo-fi and soft piano it is.');
  assert.equal(r.songs[0].title, 'Weightless');
  assert.equal(r.songs[0].why, 'slow and calm');
  assert.deepEqual(r.followups, ['Make it a playlist']);
  // Broken JSON after the separator still keeps the reply.
  assert.equal(def.finishText(`Hello there.\n${CHAT_SPLIT}\n{"songs": [`).reply, 'Hello there.');
});

test('streamText reads Gemini server-sent events and skips thoughts', async () => {
  _resetGemmaState();
  const chunks = [
    'data: {"candidates":[{"content":{"parts":[{"text":"thinking","thought":true}]}}]}\r\n\r\n',
    'data: {"candidates":[{"content":{"parts":[{"text":"Hel"}]}}]}\r\n\r\ndata: {"candidates":[{"con',
    'tent":{"parts":[{"text":"lo!"}]},"finishReason":"STOP"}]}\r\n\r\n',
  ];
  const fetchImpl = async () =>
    new Response(new ReadableStream({ start(c) { for (const x of chunks) c.enqueue(new TextEncoder().encode(x)); c.close(); } }), { status: 200 });
  const pieces = [];
  const text = await streamText({ prompt: 'hi', models: ['m1'], env: { GEMINI_API_KEYS: 'k'.repeat(30) }, fetchImpl, onText: (p) => pieces.push(p) });
  assert.equal(text, 'Hello!');
  assert.deepEqual(pieces, ['Hel', 'lo!']);
});

test('streamText moves to the next model when one is busy', async () => {
  _resetGemmaState();
  const seen = [];
  const fetchImpl = async (url) => {
    seen.push(url.includes('/m1:') ? 'm1' : 'm2');
    if (url.includes('/m1:')) return new Response(JSON.stringify({ error: { status: 'UNAVAILABLE' } }), { status: 503 });
    return new Response('data: {"candidates":[{"content":{"parts":[{"text":"ok"}]},"finishReason":"STOP"}]}\n\n', { status: 200 });
  };
  const text = await streamText({ prompt: 'hi', models: ['m1', 'm2'], env: { GEMINI_API_KEYS: 'k'.repeat(30) }, fetchImpl });
  assert.equal(text, 'ok');
  assert.deepEqual(seen, ['m1', 'm2']);
});

test('streamed chat: a sloppy separator ("@@", a fence, bare JSON) still splits cleanly', () => {
  const def = buildChatStream({ message: 'chill for studying' }, {}, []);
  for (const sep of ['\n@@\n', '\n@@@@\n', '\n```json\n', '\n']) {
    const full = `Lage raho, here's some lofi.${sep}{"songs": [{"title": "Weightless", "artist": "Marconi Union"}], "playlist": null, "followups": []}${sep.includes('`') ? '\n```' : ''}`;
    const events = [];
    const on = chatStreamer((e) => events.push(e));
    let acc = '';
    for (let i = 0; i < full.length; i += 7) {
      acc = full.slice(0, i + 7);
      on('', acc);
    }
    const shown = events.filter((e) => e.t === 'delta').map((e) => e.text).join('');
    assert.equal(shown, "Lage raho, here's some lofi.", JSON.stringify(sep));
    assert.equal(events.filter((e) => e.t === 'cards').length, 1, JSON.stringify(sep));
    const r = def.finishText(full);
    assert.equal(r.reply, "Lage raho, here's some lofi.");
    assert.equal(r.songs.length, 1);
  }
});

test('streamed chat: songs with no words still make a reply', () => {
  const def = buildChatStream({ message: 'x' }, {}, []);
  const r = def.finishText('@@@\n{"songs": [{"title": "Kesariya", "artist": "Arijit Singh"}]}');
  assert.equal(r.reply, 'Here you go.');
  assert.equal(r.songs.length, 1);
});

test('streamText starts over with the next model when a stream stops part-way', async () => {
  _resetGemmaState();
  let restarts = 0;
  const fetchImpl = async (url) => {
    if (url.includes('/m1:')) return new Response('data: {"candidates":[{"content":{"parts":[{"text":"Half a sen"}]}}]}\n\ndata: {"error":{"code":503,"status":"UNAVAILABLE"}}\n\n', { status: 200 });
    return new Response('data: {"candidates":[{"content":{"parts":[{"text":"A whole reply."}]},"finishReason":"STOP"}]}\n\n', { status: 200 });
  };
  const text = await streamText({ prompt: 'hi', models: ['m1', 'm2'], env: { GEMINI_API_KEYS: 'k'.repeat(30) }, fetchImpl, onRestart: () => restarts++ });
  assert.equal(text, 'A whole reply.');
  assert.equal(restarts, 1);
});

test('streamText does not accept a stream that ends without finishing', async () => {
  _resetGemmaState();
  const fetchImpl = async () => new Response('data: {"candidates":[{"content":{"parts":[{"text":"cut o"}]}}]}\n\n', { status: 200 });
  await assert.rejects(streamText({ prompt: 'hi', models: ['m1'], env: { GEMINI_API_KEYS: 'k'.repeat(30) }, fetchImpl, deadlineMs: 9_000 }));
});

test('streamText exhausts all keys on first model on 429 before switching model', async () => {
  _resetGemmaState();
  const calls = [];
  const env3 = { GEMINI_API_KEYS: 'k1-aaaaaaaaaaaaaaaaaaaaaaa,k2-bbbbbbbbbbbbbbbbbbbbbbb,k3-ccccccccccccccccccccccc' };
  const fetchImpl = async (url, init) => {
    const model = url.split('/models/')[1].split(':')[0];
    const key = init.headers['x-goog-api-key'];
    calls.push({ model, key });
    if (model === 'gemini-flash-lite-latest') {
      return new Response(JSON.stringify({ error: { status: 'RESOURCE_EXHAUSTED', details: [{ retryDelay: '20s' }] } }), { status: 429 });
    }
    return new Response(`data: {"candidates":[{"content":{"parts":[{"text":"ok-${model}"}]},"finishReason":"STOP"}]}\n\n`, { status: 200 });
  };
  const out = await streamText({ prompt: 'hi', env: env3, fetchImpl });
  assert.equal(out, 'ok-gemma-4-26b-a4b-it');
  assert.deepEqual(
    calls.map((c) => c.model),
    ['gemini-flash-lite-latest', 'gemini-flash-lite-latest', 'gemini-flash-lite-latest', 'gemma-4-26b-a4b-it']
  );
  assert.equal(new Set(calls.slice(0, 3).map((c) => c.key)).size, 3);
});
