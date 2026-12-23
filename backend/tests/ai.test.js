import test from 'node:test';
import assert from 'node:assert/strict';

process.env.JWT_SECRET = 'test-secret-key-at-least-32-chars-long';

import { _resetGemmaState, AiUnavailableError, extractJson, generateJson, loadKeys } from '../lib/gemma.js';
import { checkQuiz, coverRecipe, localQuiz, normLine, TASKS } from '../lib/aiTasks.js';
import { runAiTask } from '../api/ai.js';

const env = { GEMINI_API_KEYS: 'key-aaaaaaaaaaaaaaaaaaaaaaaa, key-bbbbbbbbbbbbbbbbbbbbbbbb\nkey-cccccccccccccccccccccccc' };

function reply(status, body) {
  return { status, json: async () => body };
}
const answer = (obj, thought = true) =>
  reply(200, { candidates: [{ content: { parts: [...(thought ? [{ text: 'thinking…', thought: true }] : []), { text: '```json\n' + JSON.stringify(obj) + '\n```' }] } }] });

test('keys come only from the environment, de-duplicated', () => {
  assert.deepEqual(loadKeys({ GEMINI_API_KEYS: 'key-aaaaaaaaaaaaaaaaaaaaaaaa,key-aaaaaaaaaaaaaaaaaaaaaaaa short' }), ['key-aaaaaaaaaaaaaaaaaaaaaaaa']);
  assert.deepEqual(loadKeys({}), []);
});

test('replies are read past code fences and thinking', () => {
  assert.deepEqual(extractJson('Sure! ```json\n{"a": [1, 2]}\n``` hope that helps'), { a: [1, 2] });
  assert.throws(() => extractJson('no json here'));
});

test('a rate-limited key rests and the next key answers', async () => {
  _resetGemmaState();
  const used = [];
  const fetchImpl = async (url, init) => {
    used.push(init.headers['x-goog-api-key']);
    if (used.length === 1) return reply(429, { error: { status: 'RESOURCE_EXHAUSTED', details: [{ retryDelay: '30s' }] } });
    return answer({ ok: true });
  };
  const r = await generateJson({ prompt: 'x', env, fetchImpl });
  assert.deepEqual(r, { ok: true });
  assert.equal(used.length, 2);
  assert.notEqual(used[0], used[1]);
  // The resting key is skipped next time.
  const again = [];
  await generateJson({ prompt: 'x', env, fetchImpl: async (u, i) => (again.push(i.headers['x-goog-api-key']), answer({ ok: 1 })) });
  for (let i = 0; i < 3; i++) await generateJson({ prompt: 'x', env, fetchImpl: async (u, init) => (again.push(init.headers['x-goog-api-key']), answer({ ok: 1 })) });
  assert.ok(!again.includes(used[0]));
});

test('an overloaded model hands over to the next model', async () => {
  _resetGemmaState();
  const models = [];
  const fetchImpl = async (url, init) => {
    const model = url.split('/models/')[1].split(':')[0];
    models.push(model);
    const body = JSON.parse(init.body);
    assert.deepEqual(body.generationConfig.thinkingConfig, { thinkingLevel: 'minimal' });
    return model === 'gemini-flash-lite-latest' ? reply(503, { error: { status: 'UNAVAILABLE' } }) : answer({ fine: true });
  };
  const r = await generateJson({ prompt: 'x', env, fetchImpl });
  assert.deepEqual(r, { fine: true });
  assert.deepEqual(models, ['gemini-flash-lite-latest', 'gemma-4-26b-a4b-it']);
});

test('no keys, or nothing answering, is reported as busy', async () => {
  _resetGemmaState();
  await assert.rejects(generateJson({ prompt: 'x', env: {} }), AiUnavailableError);
  _resetGemmaState();
  let t = 0;
  // A fake clock so the retry rounds don't really wait.
  await assert.rejects(generateJson({ prompt: 'x', env, deadlineMs: 9_000, now: () => (t += 1_000), fetchImpl: async () => reply(503, {}) }), AiUnavailableError);
});

test('describe: songs are cleaned, de-duplicated and capped', () => {
  const input = TASKS.describe.input({ prompt: 'rainy evening drive, old Bollywood', curve: [0.2, 0.9, 0.3], count: 10 });
  const spec = TASKS.describe.build(input);
  assert.match(spec.prompt, /energy must follow this curve/);
  const out = spec.validate({
    title: 'Rainy Retro',
    songs: [
      { title: 'Lag Jaa Gale', artist: 'Lata Mangeshkar', energy: 0.2 },
      { title: 'lag jaa gale', artist: 'Lata Mangeshkar' },
      { title: 'Rimjhim Gire Saawan', artist: 'Kishore Kumar', energy: 3 },
      { title: '', artist: 'Nobody' },
      { title: 'Pal Pal Dil Ke Paas', artist: 'Kishore Kumar' },
    ],
  });
  assert.equal(out.songs.length, 3);
  assert.equal(out.songs[1].energy, 1);
  assert.throws(() => TASKS.describe.input({ prompt: '' }), /required/);
});

test('tune: only real queue positions are kept', () => {
  const input = TASKS.tune.input({ instruction: 'fewer sad songs', upcoming: [{ title: 'A', artist: 'x' }, { title: 'B', artist: 'y' }] });
  const out = TASKS.tune.build(input).validate({ keep: [1, 1, 7, -1, 0], add: [{ title: 'C', artist: 'z' }], note: 'Lighter now.' });
  assert.deepEqual(out.keep, [1, 0]);
  assert.equal(out.add.length, 1);
});

test('translate: repeated chorus lines are sent once and mapped back', () => {
  const lines = ['तेरे बिना', 'दिल ना लगे', 'तेरे बिना'];
  const spec = TASKS.translate.build(TASKS.translate.input({ track: { id: 'v1', title: 'Song', artist: 'A' }, lines }));
  assert.match(spec.prompt, /1\. तेरे बिना\n2\. दिल ना लगे\nReply/);
  const out = spec.validate({ lines: [{ n: 1, t: 'Without you', r: 'tere bina' }, { n: 2, t: "My heart won't settle", r: 'dil na lage' }] });
  assert.deepEqual(out.translations, ['Without you', "My heart won't settle", 'Without you']);
  assert.deepEqual(out.romanized, ['tere bina', 'dil na lage', 'tere bina']);
});

const quizTracks = [
  { title: 'Kesariya', artist: 'Arijit Singh', lines: ['Kesariya tera ishq hai piya', 'Rang jaaun jo main haath lagaaun', 'Din beete saara teri fikr mein'] },
  { title: 'Tum Hi Ho', artist: 'Arijit Singh', lines: ['Hum tere bin ab reh nahi sakte', 'Tere bina kya wajood mera', 'Tum hi ho tum hi ho'] },
];

test('quiz: invented lyrics are thrown out, real ones kept with the answer hidden in the options', () => {
  const out = checkQuiz(
    {
      questions: [
        { song: 0, start: 'Kesariya tera', answer: 'ishq hai piya', options: ['dil hai piya', 'rang hai piya', 'naam hai piya'] },
        { song: 1, start: 'Tere bina kya', answer: 'wajood mera', options: ['zindagi meri', 'haal mera', 'naam mera'] },
        { song: 1, start: 'This line was', answer: 'never sung', options: ['a', 'b', 'c'] },
        { song: 5, start: 'Kesariya tera', answer: 'ishq hai piya', options: ['a', 'b', 'c'] },
      ],
    },
    quizTracks,
    8
  );
  assert.equal(out.length, 2);
  for (const q of out) {
    assert.equal(q.options.length, 4);
    assert.ok(q.answer >= 0 && q.answer < 4);
  }
  assert.equal(out[0].options[out[0].answer], 'ishq hai piya');
  assert.equal(normLine('Ishq, hai — PIYA!'), 'ishq hai piya');
});

test('quiz: without AI a fair quiz is still made from the lyrics', () => {
  const qs = localQuiz(quizTracks, 4, 42);
  assert.ok(qs.length >= 3);
  for (const q of qs) {
    const t = quizTracks[q.song];
    assert.ok(t.lines.some((l) => l.startsWith(q.start) && l.endsWith(q.options[q.answer])));
  }
});

test('playlist covers are a small recipe both apps draw', () => {
  assert.equal(coverRecipe('waves', 'rose', 42), 'groove-cover:waves:rose:42');
  assert.match(coverRecipe('unicorn', 'neon', 42), /^groove-cover:[a-z]+:[a-z]+:42$/);
});

function fakeDb() {
  const store = { ai_cache: new Map(), ai_usage: new Map(), ai_log: new Map() };
  return {
    store,
    collection(name) {
      const m = (store[name] ||= new Map());
      return {
        async insertOne(doc) {
          m.set(m.size, doc);
        },
        async findOne(q) {
          return m.get(q.key) || null;
        },
        async updateOne(q, u) {
          m.set(q.key, u.$set);
        },
        async findOneAndUpdate(q, u) {
          const k = `${q.userId}|${q.day}`;
          const doc = m.get(k) || { count: 0 };
          doc.count += u.$inc.count;
          m.set(k, doc);
          return doc;
        },
      };
    },
  };
}

test('per-song answers are cached and do not use the daily allowance', async () => {
  const db = fakeDb();
  const actor = { userId: 'u1' };
  const def = TASKS.meaning;
  const input = def.input({ track: { id: 'v1', title: 'Kesariya', artist: 'Arijit Singh' }, lines: quizTracks[0].lines, mode: 'about' });
  let calls = 0;
  const generate = async (spec) => (calls++, spec.validate({ about: 'A song about love that colours everything.', mood: 'tender', themes: ['love'] }));
  const first = await runAiTask(def, input, actor, { db, generate });
  const second = await runAiTask(def, input, actor, { db, generate });
  assert.equal(calls, 1);
  assert.equal(first.about, second.about);
  assert.equal(second.cached, true);
  assert.equal(db.store.ai_usage.get(`u1|${new Date().toISOString().slice(0, 10)}`).count, 1);
});

test('the quiz falls back to a lyrics-only quiz when AI is busy', async () => {
  const input = TASKS.quiz.input({ tracks: quizTracks, count: 4 });
  const out = await runAiTask(TASKS.quiz, input, { userId: 'u1' }, { db: fakeDb(), generate: async () => { throw new AiUnavailableError(); } });
  assert.equal(out.madeWithoutAi, true);
  assert.ok(out.questions.length >= 3);
});

import { buildChat, describeListener, summarizeAi } from '../lib/aiTasks.js';
import { quotaView } from '../api/ai.js';
import { cleanArtwork, publicCopy, refreshPublicCopies } from '../lib/publicPlaylists.js';

test('chat: replies, song cards and a saved playlist are cleaned', () => {
  const spec = buildChat({ message: 'make me a rainy day playlist' }, { recent: [{ title: 'Kesariya', artist: 'Arijit Singh' }], topArtists: ['Arijit Singh'] }, [
    { role: 'user', text: 'hi' },
    { role: 'assistant', text: 'Hey!', songs: [{ title: 'Tum Hi Ho' }] },
  ]);
  assert.match(spec.prompt, /Recently played: Kesariya — Arijit Singh/);
  assert.match(spec.prompt, /Groove AI: Hey! \[suggested: Tum Hi Ho\]/);
  const out = spec.validate({
    reply: 'Here you go!',
    songs: [{ title: 'Rimjhim Gire Saawan', artist: 'Kishore Kumar', why: 'Rain classic' }, { title: '', artist: 'x' }],
    playlist: { name: '"Monsoon Mood"', description: 'Rainy day songs', motif: 'rain', tone: 'sea', save: true, songs: [1, 2, 3].map((i) => ({ title: `Song ${i}`, artist: 'A' })) },
    followups: ['More like this', 'Make it upbeat'],
  });
  assert.equal(out.songs.length, 1);
  assert.equal(out.songs[0].why, 'Rain classic');
  assert.equal(out.playlist.name, 'Monsoon Mood');
  assert.match(out.playlist.cover, /^groove-cover:rain:sea:\d+$/);
  assert.equal(out.playlist.save, true);
  assert.throws(() => spec.validate({ reply: '' }));
  // A playlist with too few real songs is dropped, the reply stays.
  assert.equal(spec.validate({ reply: 'ok', playlist: { name: 'X', songs: [{ title: 'a', artist: 'b' }] } }).playlist, null);
});

test('chat context lists history without names or emails', () => {
  const text = describeListener({ liked: [{ title: 'A', artist: 'B' }], playlists: [{ name: 'Gym', trackCount: 12, sample: [{ title: 'C', artist: 'D' }] }] });
  assert.match(text, /Liked songs \(some\): A — B/);
  assert.match(text, /"Gym" \(12 songs: C — D\)/);
  assert.equal(describeListener({}), '- New listener: no history yet.');
});

test('quota: admins are unlimited, everyone else counts down', () => {
  assert.deepEqual({ ...quotaView(40, false, 150), resetsAt: 0 }, { used: 40, limit: 150, remaining: 110, unlimited: false, resetsAt: 0 });
  assert.equal(quotaView(400, true, 150).remaining, null);
  assert.equal(quotaView(400, true, 150).unlimited, true);
  assert.ok(quotaView(1, false).resetsAt > Date.now());
});

test('admin log lines say what was asked', () => {
  assert.equal(summarizeAi('describe', { prompt: 'rainy drive', curve: [0.1, 0.9] }), 'rainy drive (mood curve)');
  assert.equal(summarizeAi('chat', { message: 'play something sad' }), 'play something sad');
  assert.equal(summarizeAi('meaning', { mode: 'line', track: { title: 'Kesariya', artist: 'Arijit Singh' } }), 'Line meaning: Kesariya — Arijit Singh');
});

test('public playlists: covers kept, phone-only files dropped', () => {
  assert.equal(cleanArtwork('groove-cover:rain:sea:42'), 'groove-cover:rain:sea:42');
  assert.equal(cleanArtwork('javascript:alert(1)'), null);
  const copy = publicCopy({ name: 'Mix', tracks: [{ id: 'a', title: 'A', artist: 'x', artworkUrl: 'https://i/1' }, { id: 'b', title: 'B', sourceType: 'LOCAL' }] });
  assert.equal(copy.trackCount, 1);
  assert.deepEqual(copy.previewArt, ['https://i/1']);
});

test('public copies follow the owner\'s library on sync', async () => {
  const docs = new Map([['p1', { publicId: 'p1', playlistId: 'pl_a', ownerId: 'u1', name: 'Old' }], ['p2', { publicId: 'p2', playlistId: 'pl_b', ownerId: 'u1', name: 'Gone' }]]);
  const db = {
    collection: () => ({
      find: () => ({ toArray: async () => [...docs.values()] }),
      updateOne: async (q, u) => docs.set(q.publicId, { ...docs.get(q.publicId), ...u.$set }),
      deleteOne: async (q) => docs.delete(q.publicId),
    }),
  };
  const n = await refreshPublicCopies(db, 'u1', [{ id: 'pl_a', name: 'New name', tracks: [{ id: 't', title: 'T', artist: 'A' }] }], [{ id: 'pl_b' }]);
  assert.equal(n, 2);
  assert.equal(docs.get('p1').name, 'New name');
  assert.equal(docs.get('p1').trackCount, 1);
  assert.equal(docs.has('p2'), false);
  // Never throws.
  assert.equal(await refreshPublicCopies({ collection: () => { throw new Error('db down'); } }, 'u1', []), 0);
});

import { playlistNameFrom, wantsPlaylist } from '../lib/aiTasks.js';

test('chat: a playlist request always ends in a playlist', () => {
  assert.equal(wantsPlaylist('make me a late night drive playlist and save it'), true);
  assert.equal(wantsPlaylist('playlist for the gym'), true);
  assert.equal(wantsPlaylist('what does kesariya mean?'), false);
  assert.equal(playlistNameFrom('make me a late night drive playlist and save it'), 'Late Night Drive');
  const spec = buildChat({ message: 'make me a late night drive playlist and save it' }, {}, []);
  const out = spec.validate({ reply: 'Done!', songs: [1, 2, 3, 4].map((i) => ({ title: `S${i}`, artist: 'A' })), playlist: null });
  assert.equal(out.playlist.name, 'Late Night Drive');
  assert.equal(out.playlist.songs.length, 4);
  assert.equal(out.playlist.save, true);
});

test('429 exhausts every key on flash-lite before switching model, and keys stay fresh on fallback model', async () => {
  _resetGemmaState();
  const calls = [];
  const fetchImpl = async (url, init) => {
    const model = url.split('/models/')[1].split(':')[0];
    const key = init.headers['x-goog-api-key'];
    calls.push({ model, key });
    if (model === 'gemini-flash-lite-latest') {
      return reply(429, { error: { status: 'RESOURCE_EXHAUSTED', details: [{ retryDelay: '30s' }] } });
    }
    return answer({ modelUsed: model, keyUsed: key });
  };
  const r = await generateJson({ prompt: 'x', env, fetchImpl });
  assert.equal(r.modelUsed, 'gemma-4-26b-a4b-it');
  assert.deepEqual(
    calls.slice(0, 3).map((c) => c.model),
    ['gemini-flash-lite-latest', 'gemini-flash-lite-latest', 'gemini-flash-lite-latest']
  );
  assert.equal(new Set(calls.slice(0, 3).map((c) => c.key)).size, 3);
  assert.equal(calls.length, 4);
  assert.equal(calls[3].model, 'gemma-4-26b-a4b-it');
});

test('401/403 bad API key stays blocked across fallback models', async () => {
  _resetGemmaState();
  const calls = [];
  const fetchImpl = async (url, init) => {
    const model = url.split('/models/')[1].split(':')[0];
    const key = init.headers['x-goog-api-key'];
    calls.push({ model, key });
    if (key.startsWith('key-aaa')) return reply(401, { error: { status: 'UNAUTHENTICATED' } });
    if (model === 'gemini-flash-lite-latest') return reply(503, { error: { status: 'UNAVAILABLE' } });
    return answer({ ok: key });
  };
  const r = await generateJson({ prompt: 'x', env, fetchImpl });
  assert.ok(!r.ok.startsWith('key-aaa'));
  assert.ok(!calls.some((c) => c.model === 'gemma-4-26b-a4b-it' && c.key.startsWith('key-aaa')));
});

test('an answer that never came gives the credit back', async () => {
  const changes = [];
  const db = {
    collection: (name) => ({
      findOne: async () => null,
      insertOne: async () => ({}),
      findOneAndUpdate: async () => ({ count: 5 }),
      updateOne: async (q, u) => (changes.push([name, u.$inc?.count]), {}),
    }),
  };
  await assert.rejects(runAiTask({ build: () => ({}) }, {}, { userId: 'u1' }, { db, generate: async () => { throw new AiUnavailableError(); } }));
  assert.deepEqual(changes, [['ai_usage', -1]]);
});
