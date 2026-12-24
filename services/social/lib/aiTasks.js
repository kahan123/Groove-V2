// COPIED from backend/lib/aiTasks.js by backend/scripts/sync-services.mjs. Edit the original.
/*
 * Groove's AI features: what each one asks Gemma, how the answer is checked, and what is cached.
 *
 * Only song details, lyrics and listening counts are sent — never names, emails or account data,
 * because free tiers may learn from what they receive.
 */
import crypto from 'node:crypto';
import { BadRequestError } from './http.js';
import { extractJson, FAST_MODELS, QUALITY_MODELS } from './gemma.js';

const SYSTEM = 'You are the music brain inside Groove, a music app. You know songs from every country, language and era, and you only name songs that really exist. You always reply with valid JSON and nothing else.';

const DAY = 24 * 60 * 60_000;

// ------------------------------------------------------------------ input helpers
const str = (v, max) => String(v ?? '').replace(/\s+/g, ' ').trim().slice(0, max);

function requireText(v, min, max, what) {
  const s = str(v, max);
  if (s.length < min) throw new BadRequestError(`${what} is required.`);
  return s;
}

function song(raw) {
  if (!raw || typeof raw !== 'object') return null;
  const title = str(raw.title, 140);
  if (!title) return null;
  return {
    id: str(raw.id, 120) || null,
    title,
    artist: str(raw.artist, 120) || 'Unknown artist',
    album: str(raw.album, 120) || null,
    year: Number.isInteger(raw.year) && raw.year > 1900 && raw.year < 2100 ? raw.year : null,
  };
}

const songs = (list, max) => (Array.isArray(list) ? list : []).map(song).filter(Boolean).slice(0, max);

function lyricLines(list, max) {
  return (Array.isArray(list) ? list : []).map((l) => str(l, 200)).filter(Boolean).slice(0, max);
}

const songLine = (s, i) => `${i}. ${s.title} — ${s.artist}`;

export function hash(value) {
  return crypto.createHash('sha256').update(JSON.stringify(value)).digest('hex').slice(0, 32);
}

/** Loose comparison for lyric lines: case, punctuation and spacing don't matter. */
export function normLine(s) {
  return String(s || '')
    .normalize('NFKD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .trim();
}

function shuffle(list, seed) {
  const a = [...list];
  let x = seed || 1;
  for (let i = a.length - 1; i > 0; i--) {
    x = (x * 1103515245 + 12345) & 0x7fffffff;
    const j = x % (i + 1);
    [a[i], a[j]] = [a[j], a[i]];
  }
  return a;
}

function cleanSongs(list, max) {
  const seen = new Set();
  const out = [];
  for (const s of Array.isArray(list) ? list : []) {
    const title = str(s?.title, 140);
    const artist = str(s?.artist, 120);
    if (!title || !artist) continue;
    const k = normLine(`${title} ${artist}`);
    if (seen.has(k)) continue;
    seen.add(k);
    const energy = Number(s?.energy);
    // `from` is where it stood in the AI's own list, so its reason stays with the right song when others are dropped.
    const song = { title, artist, ...(Number.isFinite(energy) ? { energy: Math.min(1, Math.max(0, energy)) } : {}) };
    Object.defineProperty(song, 'from', { value: list.indexOf(s) });
    out.push(song);
    if (out.length >= max) break;
  }
  return out;
}

// ------------------------------------------------------------------ playlist covers
export const COVER_MOTIFS = ['waves', 'sun', 'moon', 'rain', 'stars', 'petals', 'rings', 'hills', 'grid', 'flame'];
export const COVER_TONES = ['rose', 'ember', 'gold', 'sage', 'sea', 'dusk', 'ink'];

export function coverRecipe(motif, tone, seed) {
  const m = COVER_MOTIFS.includes(motif) ? motif : COVER_MOTIFS[seed % COVER_MOTIFS.length];
  const t = COVER_TONES.includes(tone) ? tone : COVER_TONES[(seed >> 3) % COVER_TONES.length];
  return `groove-cover:${m}:${t}:${seed}`;
}

// ------------------------------------------------------------------ quiz (finish the line)
const QUIZ_MIN_WORDS = 5;

/** Splits a lyric line into a start and a 2–4 word ending. */
function splitLine(line, seed) {
  const words = line.split(/\s+/).filter(Boolean);
  if (words.length < QUIZ_MIN_WORDS) return null;
  const tail = Math.min(4, Math.max(2, 2 + (seed % 3), Math.round(words.length * 0.35)));
  return { start: words.slice(0, words.length - tail).join(' '), answer: words.slice(words.length - tail).join(' ') };
}

/** Checks the model's questions against the real lyrics; drops anything invented. */
export function checkQuiz(raw, tracks, count) {
  const out = [];
  const usedLines = new Set();
  for (const q of Array.isArray(raw?.questions) ? raw.questions : []) {
    const si = Number(q?.song);
    const t = tracks[si];
    if (!Number.isInteger(si) || !t) continue;
    const start = str(q?.start, 200);
    const answer = str(q?.answer, 120);
    if (!start || !answer) continue;
    const whole = normLine(`${start} ${answer}`);
    const line = t.lines.find((l) => normLine(l) === whole || (normLine(l).startsWith(normLine(start)) && normLine(l).endsWith(normLine(answer))));
    if (!line || usedLines.has(normLine(line))) continue;
    const wrong = Array.from(new Set((Array.isArray(q?.options) ? q.options : []).map((o) => str(o, 120)).filter((o) => o && normLine(o) !== normLine(answer)))).slice(0, 3);
    if (wrong.length < 3) continue;
    usedLines.add(normLine(line));
    const seed = parseInt(hash([start, answer]).slice(0, 6), 16);
    const options = shuffle([answer, ...wrong], seed);
    out.push({ song: si, title: t.title, artist: t.artist, start, options, answer: options.indexOf(answer) });
    if (out.length >= count) break;
  }
  return out;
}

/** A quiz made without AI: real line starts, wrong endings taken from other lines. */
export function localQuiz(tracks, count, seed = Date.now()) {
  const pool = [];
  tracks.forEach((t, si) => {
    const seen = new Set();
    t.lines.forEach((l, li) => {
      const k = normLine(l);
      if (seen.has(k)) return;
      seen.add(k);
      const parts = splitLine(l, seed + li);
      if (parts) pool.push({ si, ...parts });
    });
  });
  const picked = shuffle(pool, seed % 100000).slice(0, count);
  const endings = pool.map((p) => p.answer);
  return picked
    .map((p, i) => {
      const wrong = Array.from(new Set(shuffle(endings.filter((e) => normLine(e) !== normLine(p.answer)), seed + i))).slice(0, 3);
      if (wrong.length < 3) return null;
      const options = shuffle([p.answer, ...wrong], seed + i * 7);
      return { song: p.si, title: tracks[p.si].title, artist: tracks[p.si].artist, start: p.start, options, answer: options.indexOf(p.answer) };
    })
    .filter(Boolean);
}

// ------------------------------------------------------------------ the tasks
/*
 * Each task: input(body, actor) → clean input; build(input) → model request; finish(answer, input)
 * → reply; cacheKey(input, actor) → key or null; maxAge for cached replies; fallback(input) when
 * the models are unavailable.
 */
export const TASKS = {
  /** "Rainy evening drive, old Bollywood, slowly getting happier" → songs, optionally along a drawn mood curve. */
  describe: {
    input(body) {
      const prompt = requireText(body.prompt, 3, 300, 'A description');
      const curve = (Array.isArray(body.curve) ? body.curve : []).map(Number).filter(Number.isFinite).slice(0, 12).map((v) => Math.min(1, Math.max(0, v)));
      const count = Math.min(30, Math.max(8, Number.parseInt(body.count, 10) || 20));
      return { prompt, curve: curve.length >= 2 ? curve : null, count };
    },
    build({ prompt, curve, count }) {
      let shape = 'If the request describes a change over time (for example "slowly getting happier"), order the songs so the mood follows it.';
      if (curve) {
        const at = Array.from({ length: count }, (_, i) => {
          const x = (i / Math.max(1, count - 1)) * (curve.length - 1);
          const lo = Math.floor(x);
          const hi = Math.min(curve.length - 1, lo + 1);
          return (curve[lo] + (curve[hi] - curve[lo]) * (x - lo)).toFixed(1);
        });
        shape = `The songs' energy must follow this curve, first song to last (0 = calm and quiet, 1 = peak hype): ${at.join(', ')}. Put each song where its energy fits.`;
      }
      return {
        models: FAST_MODELS,
        temperature: 0.8,
        maxOutputTokens: 3000,
        prompt: `Make a playlist of ${count} real, released songs (they must exist on YouTube Music) for this request:\n"${prompt}"\n${shape}\nMatch the language, region, era and mood asked for. No duplicates, at most 2 songs by the same artist. Prefer the original recordings over covers, remixes or live versions unless asked.\nReply with JSON only: {"title": "short playlist name, 2-5 words", "description": "one short sentence", "songs": [{"title": "song title", "artist": "main artist", "energy": 0.5}]}`,
        validate(r) {
          const list = cleanSongs(r?.songs, count);
          if (list.length < 3) throw new Error('Too few songs');
          return { title: str(r?.title, 60) || 'Your mix', description: str(r?.description, 200), songs: list };
        },
      };
    },
    cacheKey: () => null,
  },

  /** "Fewer sad songs", "more Punjabi", "faster but same vibe" applied to what's coming up. */
  tune: {
    input(body) {
      const instruction = requireText(body.instruction, 2, 200, 'What to change');
      const upcoming = songs(body.upcoming, 40);
      if (!upcoming.length) throw new BadRequestError('Nothing is coming up to change.');
      return { instruction, current: song(body.current), upcoming };
    },
    build({ instruction, current, upcoming }) {
      const maxAdd = Math.min(10, Math.max(3, Math.round(upcoming.length / 2)));
      return {
        models: FAST_MODELS,
        temperature: 0.6,
        maxOutputTokens: 1500,
        prompt: `${current ? `A listener is playing "${current.title}" by ${current.artist}. ` : ''}Their upcoming queue, numbered:\n${upcoming.map(songLine).join('\n')}\n\nThey asked: "${instruction}"\nChange the queue to do that. Choose which songs to keep (by number, in the order they should play; you may reorder) and suggest up to ${maxAdd} real songs to add that fit both the request and the queue's vibe.\nReply with JSON only: {"keep": [0, 2], "add": [{"title": "...", "artist": "..."}], "note": "one short sentence saying what you changed"}`,
        validate(r) {
          const keep = Array.from(new Set((Array.isArray(r?.keep) ? r.keep : []).map(Number).filter((n) => Number.isInteger(n) && n >= 0 && n < upcoming.length)));
          const add = cleanSongs(r?.add, maxAdd);
          if (!keep.length && !add.length) throw new Error('Empty change');
          return { keep, add, note: str(r?.note, 160) || 'Queue updated.' };
        },
      };
    },
    cacheKey: () => null,
  },

  /** What the DJ says before the next song — only from the details given. */
  dj: {
    input(body) {
      const next = song(body.next);
      if (!next) throw new BadRequestError('The next song is required.');
      return { next, prev: song(body.prev) };
    },
    build({ next, prev }) {
      const extra = [next.album ? `from the album "${next.album}"` : '', next.year ? `released in ${next.year}` : ''].filter(Boolean).join(', ');
      return {
        models: FAST_MODELS,
        temperature: 0.9,
        maxOutputTokens: 300,
        prompt: `You are a friendly radio DJ on Groove. Write what you say between two songs.\n${prev ? `The song that just ended: "${prev.title}" by ${prev.artist}.\n` : ''}Coming up next: "${next.title}" by ${next.artist}${extra ? `, ${extra}` : ''}.\nUse ONLY the details above. Do not mention anything not given: no chart positions, awards, release stories, band members or dates.\n1 or 2 short sentences, under 30 words, natural spoken English, no emojis, no hashtags.\nReply with JSON only: {"line": "..."}`,
        validate(r) {
          const line = str(r?.line, 240).replace(/^["'“]+|["'”]+$/g, '');
          if (line.length < 5) throw new Error('Empty line');
          return { line };
        },
      };
    },
    cacheKey: ({ next, prev }) => hash(['dj', next.id || next.title, prev?.id || prev?.title || '']),
    maxAge: 30 * DAY,
  },

  /** "The song that goes tere bina…" */
  find_lyric: {
    input(body) {
      return { snippet: requireText(body.snippet, 3, 200, 'Some words from the song') };
    },
    build({ snippet }) {
      return {
        models: QUALITY_MODELS,
        temperature: 0.2,
        maxOutputTokens: 800,
        prompt: `A listener remembers these words from a song: "${snippet}"\nThe words may be misspelled, half-remembered, or typed in Latin letters for Hindi, Punjabi, Urdu, Gujarati or another language.\nWhich real songs contain them? Give up to 5 guesses, most likely first. Only include songs you are fairly sure contain these words or words very close to them.\nReply with JSON only: {"matches": [{"title": "...", "artist": "...", "confidence": 0.8}]}`,
        validate(r) {
          const matches = cleanSongs(r?.matches, 5).map((m) => {
            const c = Number(r.matches[m.from]?.confidence);
            return { title: m.title, artist: m.artist, confidence: Number.isFinite(c) ? Math.min(1, Math.max(0, c)) : 0.5 };
          });
          return { matches };
        },
      };
    },
    cacheKey: ({ snippet }) => hash(['find', normLine(snippet)]),
    maxAge: 30 * DAY,
  },

  /** "What this song is about", or what one line means (idioms, Urdu/Hindi poetry). */
  meaning: {
    input(body) {
      const track = song(body.track);
      if (!track) throw new BadRequestError('The song is required.');
      const lines = lyricLines(body.lines, 120);
      if (lines.length < 2) throw new BadRequestError('Lyrics are required.');
      const mode = body.mode === 'line' ? 'line' : 'about';
      const lineIndex = Number.parseInt(body.lineIndex, 10);
      if (mode === 'line' && !(lineIndex >= 0 && lineIndex < lines.length)) throw new BadRequestError('Pick a line.');
      return { track, lines, mode, lineIndex: mode === 'line' ? lineIndex : null };
    },
    build({ track, lines, mode, lineIndex }) {
      if (mode === 'about') {
        return {
          models: QUALITY_MODELS,
          temperature: 0.4,
          maxOutputTokens: 700,
          prompt: `Song: "${track.title}" by ${track.artist}.\nLyrics:\n${lines.join('\n')}\n\nExplain what this song is about for a listener, in plain English. Base it on these lyrics, not on outside stories about the song.\nReply with JSON only: {"about": "2-3 sentences", "mood": "2-4 words", "themes": ["...", "...", "..."]}`,
          validate(r) {
            const about = str(r?.about, 600);
            if (!about) throw new Error('No answer');
            return { about, mood: str(r?.mood, 60), themes: (Array.isArray(r?.themes) ? r.themes : []).map((t) => str(t, 40)).filter(Boolean).slice(0, 4) };
          },
        };
      }
      const from = Math.max(0, lineIndex - 3);
      const around = lines.slice(from, lineIndex + 4).map((l, i) => (from + i === lineIndex ? `>> ${l}` : `   ${l}`));
      return {
        models: QUALITY_MODELS,
        temperature: 0.3,
        maxOutputTokens: 700,
        prompt: `Song: "${track.title}" by ${track.artist}.\nLyrics around the line (the line is marked with >>):\n${around.join('\n')}\n\nExplain what the marked line means, in plain English, in 1-3 sentences. If it uses an idiom, a metaphor, or Urdu, Hindi or Punjabi poetic words (like ishq, junoon, sukoon), explain those too.\nReply with JSON only: {"meaning": "...", "words": [{"word": "...", "meaning": "..."}]}`,
        validate(r) {
          const meaning = str(r?.meaning, 600);
          if (!meaning) throw new Error('No answer');
          const words = (Array.isArray(r?.words) ? r.words : [])
            .map((w) => ({ word: str(w?.word, 40), meaning: str(w?.meaning, 160) }))
            .filter((w) => w.word && w.meaning)
            .slice(0, 5);
          return { meaning, words };
        },
      };
    },
    cacheKey: ({ track, lines, mode, lineIndex }) =>
      hash(['meaning', mode, track.id || `${track.title}|${track.artist}`, mode === 'line' ? normLine(lines[lineIndex]) : hash(lines)]),
    maxAge: 90 * DAY,
  },

  /** Translation that keeps the feel, plus casual romanization (Hindi, Urdu, Punjabi, Gujarati…). */
  translate: {
    input(body) {
      const track = song(body.track);
      if (!track) throw new BadRequestError('The song is required.');
      const lines = lyricLines(body.lines, 160);
      if (!lines.length) throw new BadRequestError('Lyrics are required.');
      const target = str(body.target, 30) || 'English';
      return { track, lines, target, romanize: body.romanize !== false };
    },
    build({ track, lines, target, romanize }) {
      // Choruses repeat: send each distinct line once.
      const unique = Array.from(new Set(lines)).slice(0, 90);
      return {
        models: FAST_MODELS,
        temperature: 0.4,
        maxOutputTokens: 8000,
        deadlineMs: 55_000,
        attemptMs: 30_000,
        prompt: `Song: "${track.title}" by ${track.artist}.\nTranslate each numbered lyric line into natural ${target} that keeps the feeling, the way a good subtitler or poet would say it, not word for word. Keep each line short enough to read while the song plays. If a line is already in ${target}, repeat it unchanged.\n${romanize ? 'Also romanize each line: write it in Latin letters the way people casually type that language on their phones (Hindi/Urdu: "tere bina jiya jaaye na", Punjabi: "ki dassan", Gujarati: "tame kem cho"), not academic transliteration with accent marks. If a line is already in Latin letters, repeat it unchanged.\n' : ''}Lines:\n${unique.map((l, i) => `${i + 1}. ${l}`).join('\n')}\nReply with JSON only: {"lines": [{"n": 1, "t": "translation"${romanize ? ', "r": "romanized"' : ''}}]}`,
        validate(r) {
          const byN = new Map();
          for (const row of Array.isArray(r?.lines) ? r.lines : []) {
            const n = Number(row?.n);
            if (Number.isInteger(n) && n >= 1 && n <= unique.length) byN.set(n - 1, { t: str(row?.t, 300), r: romanize ? str(row?.r, 300) : '' });
          }
          if (byN.size < Math.ceil(unique.length * 0.6)) throw new Error('Too many lines missing');
          const map = new Map(unique.map((l, i) => [l, byN.get(i)]));
          return {
            translations: lines.map((l) => map.get(l)?.t || null),
            romanized: romanize ? lines.map((l) => map.get(l)?.r || null) : null,
          };
        },
      };
    },
    cacheKey: ({ track, lines, target, romanize }) => hash(['translate', track.id || track.title, target.toLowerCase(), romanize, hash(lines)]),
    maxAge: 90 * DAY,
  },

  /** "Monday was heartbreak, Friday was phonk." */
  diary: {
    input(body) {
      const days = (Array.isArray(body.days) ? body.days : [])
        .map((d) => ({
          day: str(d?.day, 12),
          songs: (Array.isArray(d?.songs) ? d.songs : [])
            .map((s) => ({ ...song(s), plays: Math.max(1, Math.min(99, Number.parseInt(s?.plays, 10) || 1)) }))
            .filter((s) => s.title)
            .slice(0, 12),
        }))
        .filter((d) => d.day && d.songs.length)
        .slice(0, 7);
      if (!days.length) throw new BadRequestError('Listen to a few songs first.');
      return { days };
    },
    build({ days }) {
      return {
        models: FAST_MODELS,
        temperature: 0.9,
        maxOutputTokens: 900,
        prompt: `Here is what someone listened to on each day this week (most played first):\n${days.map((d) => `${d.day}: ${d.songs.map((s) => `${s.title} — ${s.artist}${s.plays > 1 ? ` (x${s.plays})` : ''}`).join('; ')}`).join('\n')}\n\nWrite their listening diary in a playful, warm voice. One short line per day naming that day's mood or genre (like "Monday was heartbreak" or "Friday was phonk"), based only on these songs. Then one closing line about the whole week.\nReply with JSON only: {"headline": "a 3-7 word title for the week", "days": [{"day": "${days[0].day}", "line": "..."}], "closing": "..."}`,
        validate(r) {
          const lines = (Array.isArray(r?.days) ? r.days : []).map((d) => ({ day: str(d?.day, 12), line: str(d?.line, 160) })).filter((d) => d.day && d.line);
          if (!lines.length) throw new Error('No days');
          return { headline: str(r?.headline, 80) || 'Your week in music', days: lines.slice(0, 7), closing: str(r?.closing, 200) };
        },
      };
    },
    cacheKey: ({ days }, actor) => hash(['diary', actor.userId, days]),
    maxAge: 7 * DAY,
  },

  /** Why two friends' tastes click, and a name for their shared playlist. */
  blend: {
    input(body) {
      const matchPercent = Math.min(100, Math.max(0, Number.parseInt(body.matchPercent, 10) || 0));
      const sharedArtists = (Array.isArray(body.sharedArtists) ? body.sharedArtists : []).map((a) => str(a, 80)).filter(Boolean).slice(0, 10);
      const tracks = songs(body.tracks, 25);
      if (!tracks.length && !sharedArtists.length) throw new BadRequestError('Make a blend first.');
      const people = Math.min(8, Math.max(2, Number.parseInt(body.people, 10) || 2));
      return { matchPercent, sharedArtists, tracks, people };
    },
    build({ matchPercent, sharedArtists, tracks, people = 2 }) {
      const pair = people === 2;
      return {
        models: FAST_MODELS,
        temperature: 0.9,
        maxOutputTokens: 500,
        prompt: `${pair ? 'Two friends' : `A group of ${people} friends`} blended their music on Groove. Their tastes match ${matchPercent}%.\nArtists ${pair ? 'they both play' : 'more than one of them plays'}: ${sharedArtists.join(', ') || 'none yet'}.\nSongs in their blend:\n${tracks.map(songLine).join('\n')}\n\nIn a warm, fun voice, talk to them directly and explain in 2 sentences why their tastes click (based only on this${pair ? '' : `; there are ${people} of them, so never say "you two" or "both"`}), and invent a name for their shared playlist.\nReply with JSON only: {"why": "...", "name": "2-5 words", "description": "one short sentence for the playlist"}`,
        validate(r) {
          const why = str(r?.why, 400);
          if (!why) throw new Error('No answer');
          return { why, name: str(r?.name, 60) || 'Our Blend', description: str(r?.description, 200) };
        },
      };
    },
    cacheKey: (input) => hash(['blend', input]),
    maxAge: 7 * DAY,
  },

  /** A name, a description and a drawn Porcelain cover for a playlist. */
  playlist: {
    input(body) {
      const tracks = songs(body.tracks, 40);
      if (tracks.length < 2) throw new BadRequestError('Add a few songs first.');
      return { tracks };
    },
    build({ tracks }) {
      return {
        models: FAST_MODELS,
        temperature: 1,
        maxOutputTokens: 400,
        prompt: `A playlist has these songs:\n${tracks.map(songLine).join('\n')}\n\nName it: catchy and specific to the vibe, 2-5 words, no emojis, no quotes. Write a one-sentence description.\nAlso pick its cover: a motif from [${COVER_MOTIFS.join(', ')}] and a colour tone from [${COVER_TONES.join(', ')}] that suit the mood.\nReply with JSON only: {"name": "...", "description": "...", "motif": "...", "tone": "..."}`,
        validate(r) {
          const name = str(r?.name, 60).replace(/^["'“]+|["'”]+$/g, '');
          if (!name) throw new Error('No name');
          return { name, description: str(r?.description, 200), motif: str(r?.motif, 20).toLowerCase(), tone: str(r?.tone, 20).toLowerCase() };
        },
      };
    },
    finish(r) {
      const seed = 1 + crypto.randomInt(9999);
      return { name: r.name, description: r.description, cover: coverRecipe(r.motif, r.tone, seed) };
    },
    cacheKey: () => null,
  },

  /** "Finish the line" party quiz from the Jam room's queue. */
  quiz: {
    input(body) {
      const tracks = (Array.isArray(body.tracks) ? body.tracks : [])
        .map((t) => ({ ...song(t), lines: lyricLines(t?.lines, 50) }))
        .filter((t) => t.title && t.lines.length >= 3)
        .slice(0, 8);
      if (!tracks.length) throw new BadRequestError('None of these songs have lyrics for a quiz.');
      const count = Math.min(12, Math.max(3, Number.parseInt(body.count, 10) || 8));
      return { tracks, count };
    },
    build({ tracks, count }) {
      return {
        models: FAST_MODELS,
        temperature: 0.8,
        maxOutputTokens: 3000,
        prompt: `Make a "finish the line" music quiz for a party from these songs' lyrics. For each question, pick a memorable line from the lyrics given, show its start, and ask for its ending (the last 2-4 words, exactly as written). Give 3 believable wrong endings in the same style and language; don't copy other real lines.\nSongs:\n${tracks.map((t, i) => `[${i}] "${t.title}" by ${t.artist}\n${t.lines.map((l) => `- ${l}`).join('\n')}`).join('\n')}\n\nMake ${count} questions, spread across the songs.\nReply with JSON only: {"questions": [{"song": 0, "start": "start of the line", "answer": "real ending", "options": ["wrong 1", "wrong 2", "wrong 3"]}]}`,
        validate(r) {
          const questions = checkQuiz(r, tracks, count);
          if (questions.length < Math.min(3, count)) throw new Error('Too few real questions');
          return { questions };
        },
      };
    },
    fallback: ({ tracks, count }) => ({ questions: localQuiz(tracks, count), madeWithoutAi: true }),
    cacheKey: () => null,
  },
};

// ------------------------------------------------------------------ AI chat
/*
 * Groove AI chat: a conversation that knows the listener's recent plays, top artists, likes and
 * playlists (from their account), suggests real songs as playable cards, and can design and save
 * playlists. Lyrics: explain, quote at most one short line.
 */
export const CHAT_LIMITS = { history: 16, songs: 8, playlistSongs: 60 };

export function chatInput(body) {
  return { message: requireText(body.message, 1, 600, 'A message') };
}

/** Plain-text summary of the listener's account for the model (no names or emails). */
export function describeListener(ctx = {}) {
  const lines = [];
  const list = (items, n) => (items || []).slice(0, n).map((t) => `${str(t.title, 80)} — ${str(t.artist, 60)}`).join('; ');
  if (ctx.recent?.length) lines.push(`- Recently played: ${list(ctx.recent, 30)}`);
  if (ctx.topArtists?.length) lines.push(`- Most played artists: ${ctx.topArtists.slice(0, 12).map((a) => str(a, 60)).join(', ')}`);
  if (ctx.following?.length) lines.push(`- Artists they follow: ${ctx.following.slice(0, 20).map((a) => str(a, 60)).join(', ')}`);
  if (ctx.liked?.length) lines.push(`- Liked songs (some): ${list(ctx.liked, 20)}`);
  if (ctx.playlists?.length) {
    lines.push(
      `- Their playlists: ${ctx.playlists
        .slice(0, 20)
        .map((p) => `"${str(p.name, 60)}" (${p.trackCount} songs${p.sample?.length ? `: ${list(p.sample, 4)}` : ''})`)
        .join('; ')}`
    );
  }
  return lines.length ? lines.join('\n') : '- New listener: no history yet.';
}

const PLAYLIST_ASK = /\b(make|create|build|design|save|generate|put together|curate)\b[^.?!]*\bplaylists?\b|\bplaylist\b[^.?!]*\b(for|of|with)\b/i;
export const wantsPlaylist = (message) => PLAYLIST_ASK.test(String(message || ''));

/** "make me a late night drive playlist and save it" -> "Late Night Drive". */
export function playlistNameFrom(message) {
  const core = String(message || '')
    .toLowerCase()
    .replace(/\b(please|pls|can you|could you|make|create|build|design|generate|curate|put together|save|it|me|a|an|the|my|some|and|playlist|playlists|for|of|with|songs?)\b/g, ' ')
    .replace(/[^\p{L}\p{N} ]+/gu, ' ')
    .replace(/\s+/g, ' ')
    .trim()
    .split(' ')
    .slice(0, 4)
    .join(' ');
  return core ? core.replace(/\b\p{L}/gu, (c) => c.toUpperCase()) : 'My Groove AI Mix';
}

export function buildChat({ message }, ctx = {}, history = []) {
  const convo = history
    .slice(-CHAT_LIMITS.history)
    .map((m) => `${m.role === 'user' ? 'Listener' : 'Groove AI'}: ${str(m.text, 400)}${m.songs?.length ? ` [suggested: ${m.songs.map((s) => s.title).slice(0, 6).join(', ')}]` : ''}`)
    .join('\n');
  return {
    models: FAST_MODELS,
    temperature: 0.8,
    maxOutputTokens: 6000,
    deadlineMs: 50_000,
    system: SYSTEM,
    prompt: `You are Groove AI, the music companion inside the Groove app. You chat with one listener.
About this listener (from their Groove account):
${describeListener(ctx)}
${convo ? `\nConversation so far:\n${convo}\n` : ''}
Listener: ${message}

Reply as Groove AI. Be warm and brief (1-4 sentences), in the listener's language style (English or Hinglish).
- When they want music (a mood, an activity, an artist, "something like this"), put up to ${CHAT_LIMITS.songs} real songs that exist on YouTube Music in "songs", each with a short reason. Use their history to personalise.
- When they ask you to make, create, build, design or save a playlist, fill "playlist" with 12-25 real songs (or up to 50 when they explicitly ask for a larger number of songs), a catchy name (2-5 words), a one-line description, a cover motif from [${COVER_MOTIFS.join(', ')}] and a tone from [${COVER_TONES.join(', ')}], and set "save" to true. Otherwise "playlist" is null.
- For lyrics, explain meanings and quote at most one short line; never write out full lyrics.
- Never invent facts about the listener beyond what is listed above.
- "followups": up to 3 short things they might ask next.
Reply with JSON only, in this shape:
{"reply": "...", "songs": [{"title": "...", "artist": "...", "why": "..."}], "playlist": {"name": "...", "description": "...", "motif": "...", "tone": "...", "save": true, "songs": [{"title": "...", "artist": "..."}]}, "followups": ["..."]}
Use "playlist": null when they did not ask for a playlist. When they did, the songs go inside "playlist".`,
    validate(r) {
      const reply = str(r?.reply, 1200);
      if (!reply) throw new Error('Empty reply');
      const songs = cleanSongs(r?.songs, CHAT_LIMITS.songs).map((s) => ({ ...s, why: str((r.songs || [])[s.from]?.why, 160) }));
      let playlist = null;
      // They asked for a playlist but the songs came back loose: make the playlist from them.
      if (!r?.playlist && wantsPlaylist(message) && songs.length >= 3) {
        r = { ...r, playlist: { name: playlistNameFrom(message), description: str(r?.reply, 200), songs: r.songs, save: true } };
      }
      if (r?.playlist && typeof r.playlist === 'object') {
        const plSongs = cleanSongs(r.playlist.songs, CHAT_LIMITS.playlistSongs);
        const name = str(r.playlist.name, 60).replace(/^["'“]+|["'”]+$/g, '');
        if (name && plSongs.length >= 3) {
          const seed = 1 + crypto.randomInt(9999);
          playlist = {
            name,
            description: str(r.playlist.description, 200),
            cover: coverRecipe(str(r.playlist.motif, 20).toLowerCase(), str(r.playlist.tone, 20).toLowerCase(), seed),
            songs: plSongs,
            save: r.playlist.save !== false,
          };
        }
      }
      const followups = (Array.isArray(r?.followups) ? r.followups : []).map((f) => str(f, 70)).filter(Boolean).slice(0, 3);
      return { reply, songs, playlist, followups };
    },
  };
}

/** Separates a streamed chat reply (plain text the listener sees as it's written) from its songs. */
export const CHAT_SPLIT = '@@@';

/*
 * Where the reply text ends and the songs begin. Models don't always write the separator exactly:
 * "@@" or "@@@@", a ```json fence, or the JSON straight after the text all count.
 */
const SPLIT_RE = /@{2,}|```|\{\s*"(?:songs|playlist|followups|reply)"\s*:/;
export function splitChat(full) {
  const m = SPLIT_RE.exec(full);
  return m ? { reply: full.slice(0, m.index).trimEnd(), rest: full.slice(m.index) } : null;
}

/**
 * The chat, streamed: the model writes the reply as plain text first (sent to the app word by word),
 * then CHAT_SPLIT and the songs / playlist / follow-ups as JSON.
 */
export function buildChatStream(input, ctx = {}, history = []) {
  const base = buildChat(input, ctx, history);
  const shape = base.prompt.indexOf('Reply with JSON only, in this shape:');
  const prompt =
    base.prompt.slice(0, shape) +
    `Write your reply first, as plain text for the listener (no JSON, no markdown, no song list in the text). Then, on a new line, write exactly ${CHAT_SPLIT} and after it JSON only, in this shape:
{"songs": [{"title": "...", "artist": "...", "why": "..."}], "playlist": {"name": "...", "description": "...", "motif": "...", "tone": "...", "save": true, "songs": [{"title": "...", "artist": "..."}]}, "followups": ["..."]}
Use "songs": [] when you suggest no songs, and "playlist": null when they did not ask for a playlist. When they did, the songs go inside "playlist".`;
  return {
    ...base,
    prompt,
    /** The finished text → the same answer shape as the JSON chat. */
    finishText(text) {
      const full = String(text || '');
      const split = splitChat(full);
      let r;
      if (split) {
        let extra = {};
        try {
          extra = extractJson(split.rest);
        } catch {
          // The reply still counts without its songs.
        }
        r = { ...extra, reply: split.reply.trim() || str(extra.reply, 1200) };
      } else {
        r = { reply: full.trim() };
      }
      // Songs with no words: still a reply.
      if (!str(r.reply, 1200) && (Array.isArray(r.songs) && r.songs.length || r.playlist)) r.reply = 'Here you go.';
      return base.validate(r);
    },
  };
}

/**
 * Turns the growing model text into events for the app: `delta` for new reply text (the separator,
 * even half-written, is never shown) and one `cards` once songs or a playlist start to come.
 * A model that answers in JSON instead sends no deltas; the reply arrives with `done`.
 */
export function chatStreamer(send) {
  let sent = 0;
  let mode = null;
  let cards = false;
  return (_piece, full) => {
    if (mode === null) {
      const lead = full.trimStart();
      if (!lead) return;
      mode = /^[{`]/.test(lead) ? 'json' : 'text';
    }
    if (mode !== 'text') return;
    const split = splitChat(full);
    let reply = split ? split.reply : full;
    if (!split) {
      // Hold back what may be the start of the separator or the songs ("@", "`", "{" near the end)
      // and trailing spaces; they go out with the next words.
      const tail = reply.slice(-24);
      const k = Math.max(tail.lastIndexOf('@'), tail.lastIndexOf('`'), tail.lastIndexOf('{'));
      if (k >= 0) reply = reply.slice(0, reply.length - tail.length + k);
      reply = reply.replace(/\s+$/, '');
    }
    if (reply.length > sent) {
      send({ t: 'delta', text: reply.slice(sent) });
      sent = reply.length;
    }
    if (split && !cards) {
      const rest = split.rest;
      const playlist = /"playlist"\s*:\s*\{/.test(rest);
      if (playlist || /"songs"\s*:\s*\[\s*\{/.test(rest)) {
        cards = true;
        send({ t: 'cards', kind: playlist ? 'playlist' : 'songs' });
      }
    }
  };
}

/** One line about an AI request, for the admin log. */
export function summarizeAi(task, input = {}) {
  const t = (v) => str(v, 200);
  switch (task) {
    case 'describe':
      return t(input.prompt) + (input.curve ? ' (mood curve)' : '');
    case 'tune':
      return t(input.instruction);
    case 'dj':
      return t(`DJ line before ${input.next?.title} — ${input.next?.artist}`);
    case 'find_lyric':
      return t(input.snippet);
    case 'meaning':
      return t(`${input.mode === 'line' ? 'Line meaning' : 'Song meaning'}: ${input.track?.title} — ${input.track?.artist}`);
    case 'translate':
      return t(`Translate: ${input.track?.title} — ${input.track?.artist}`);
    case 'diary':
      return 'Weekly listening diary';
    case 'blend':
      return t(`Blend story (${input.matchPercent}% match)`);
    case 'playlist':
      return t(`Name a playlist (${input.tracks?.length || 0} songs)`);
    case 'quiz':
      return t(`Jam quiz from ${input.tracks?.length || 0} songs`);
    case 'chat':
      return t(input.message);
    case 'personality':
      return 'Music personality card';
    case 'duo':
      return t(`@Groove picks with a friend${input.prompt ? `: ${input.prompt}` : ''}`);
    default:
      return task;
  }
}

// ------------------------------------------------------------------ music personality card
export function buildPersonality(ctx, name = 'this listener') {
  return {
    models: QUALITY_MODELS,
    temperature: 0.9,
    maxOutputTokens: 600,
    system: SYSTEM,
    prompt: `Here is ${name}'s listening on Groove:
${describeListener(ctx)}

Give them a music personality: a title of 2-4 words that starts with "The" (like "The Midnight Romantic"), a one-sentence tagline in a warm, playful voice, and three short traits (3-6 words each). Base it only on the listening above.
Also pick a cover motif from [${COVER_MOTIFS.join(', ')}] and a tone from [${COVER_TONES.join(', ')}] that fit the mood.
Reply with JSON only: {"title": "The …", "tagline": "...", "traits": ["...", "...", "..."], "motif": "...", "tone": "..."}`,
    validate(r) {
      const title = str(r?.title, 50);
      if (!title) throw new Error('No title');
      return {
        title: /^the\s/i.test(title) ? title : `The ${title}`,
        tagline: str(r?.tagline, 200),
        traits: (Array.isArray(r?.traits) ? r.traits : []).map((t) => str(t, 60)).filter(Boolean).slice(0, 3),
        motif: str(r?.motif, 20).toLowerCase(),
        tone: str(r?.tone, 20).toLowerCase(),
      };
    },
  };
}

export function finishPersonality(r, seedText) {
  const seed = 1 + (parseInt(hash([seedText]).slice(0, 4), 16) % 9999);
  return { title: r.title, tagline: r.tagline, traits: r.traits, cover: coverRecipe(r.motif, r.tone, seed) };
}

// ------------------------------------------------------------------ @Groove in a chat: songs for two
export function buildDuo(me, friend, prompt = '') {
  return {
    models: FAST_MODELS,
    temperature: 0.8,
    maxOutputTokens: 1500,
    system: SYSTEM,
    prompt: `Two friends are chatting on Groove and want songs they'll both enjoy${prompt ? `: "${str(prompt, 200)}"` : ''}.
Listener A:
${describeListener(me)}
Listener B:
${describeListener(friend)}

Pick 6 real songs that exist on YouTube Music and suit both of them (where their tastes meet, plus one discovery for each). Give each a short reason. Then write one friendly sentence introducing the picks.
Reply with JSON only: {"reply": "...", "songs": [{"title": "...", "artist": "...", "why": "..."}]}`,
    validate(r) {
      const songs = cleanSongs(r?.songs, 6).map((x) => ({ ...x, why: str((r.songs || [])[x.from]?.why, 160) }));
      if (songs.length < 2) throw new Error('Too few songs');
      return { reply: str(r?.reply, 400) || 'Here are some songs for you both.', songs };
    },
  };
}
