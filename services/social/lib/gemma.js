// COPIED from backend/lib/gemma.js by backend/scripts/sync-services.mjs. Edit the original.
/*
 * Gemma (and Gemini as a last resort) through Google's Gemini API, for Groove's AI features.
 *
 * Keys live only on the server, in the GEMINI_API_KEYS environment variable (comma, space or
 * newline separated). Calls are spread across the keys; a key that is rate-limited rests until
 * Google says it can retry, and a rejected key rests for hours. When a model is overloaded the
 * next one is tried. Everything stays inside one deadline so the function never times out.
 */

const API = 'https://generativelanguage.googleapis.com/v1beta/models';

/** Fast and reliable: Gemini Flash-Lite first, rotating through all keys before Gemma 4 fallbacks. */
export const FAST_MODELS = ['gemini-flash-lite-latest', 'gemma-4-26b-a4b-it', 'gemma-4-31b-it'];
/** Best words (meanings, translation, poetry): Flash-Lite first, then Gemma 4 largest -> MoE. */
export const QUALITY_MODELS = ['gemini-flash-lite-latest', 'gemma-4-31b-it', 'gemma-4-26b-a4b-it'];

const modelKeyRestUntil = new Map(); // `${model}:${key}` -> timestamp (rate limit per model+key)
const invalidKeyUntil = new Map(); // key -> timestamp (rejected/invalid API key across all models)
const modelRestUntil = new Map(); // model -> timestamp (busy)
const modelGoneUntil = new Map(); // model -> timestamp (not available)
let cursor = Math.floor(Math.random() * 1000);

function isKeyResting(model, key, t) {
  return (invalidKeyUntil.get(key) || 0) > t || (modelKeyRestUntil.get(`${model}:${key}`) || 0) > t;
}

/** Records a failed API status and returns `'next_key'` when another key on `model` should be tried, else `'next_model'`. */
function recordFailure(model, key, status, payload, t) {
  if (status === 429) {
    modelKeyRestUntil.set(`${model}:${key}`, t + retryAfterMs(payload));
    return 'next_key';
  }
  if (status === 401 || status === 403 || (status === 400 && /API key/i.test(payload?.error?.message || ''))) {
    invalidKeyUntil.set(key, t + 6 * 60 * 60_000);
    return 'next_key';
  }
  if (status === 503 || status === 500 || status === 504) {
    modelRestUntil.set(model, t + 15_000);
    return 'next_model';
  }
  if (status === 404 || status === 400) {
    modelGoneUntil.set(model, t + 10 * 60_000);
    return 'next_model';
  }
  return 'next_key';
}

export function loadKeys(env = process.env) {
  const raw = String(env.GEMINI_API_KEYS || env.GEMINI_API_KEY || '');
  return Array.from(new Set(raw.split(/[\s,;]+/).map((k) => k.trim()).filter((k) => k.length >= 20)));
}

export function aiConfigured(env = process.env) {
  return env.AI_ENABLED !== 'false' && loadKeys(env).length > 0;
}

export class AiUnavailableError extends Error {
  constructor(message = 'Groove AI is busy right now. Try again in a minute.') {
    super(message);
    this.status = 503;
  }
}

/** Pulls the JSON object out of a model reply (tolerates ```json fences and chatter around it). */
export function extractJson(text) {
  const s = String(text || '').replace(/```(?:json)?/gi, '').trim();
  const start = s.search(/[[{]/);
  if (start < 0) throw new Error('No JSON in reply');
  const open = s[start];
  const close = open === '{' ? '}' : ']';
  const end = s.lastIndexOf(close);
  if (end <= start) throw new Error('Unfinished JSON in reply');
  return JSON.parse(s.slice(start, end + 1));
}

function retryAfterMs(errorBody) {
  const details = errorBody?.error?.details || [];
  for (const d of details) {
    const delay = d?.retryDelay;
    if (typeof delay === 'string') {
      const secs = parseFloat(delay);
      if (Number.isFinite(secs)) return Math.min(10 * 60_000, Math.max(5_000, secs * 1000));
    }
  }
  return 60_000;
}

function generationConfig(model, { temperature, maxOutputTokens, json }) {
  const cfg = { temperature, maxOutputTokens };
  if (json) cfg.responseMimeType = 'application/json';
  // Gemma 4 (and Flash-Lite) think before answering; "minimal" keeps replies fast.
  cfg.thinkingConfig = { thinkingLevel: 'minimal' };
  return cfg;
}

/**
 * Asks the models for JSON and returns `validate(parsed)` (which should throw on a bad answer).
 * Tries models in order, rotating keys, until `deadlineMs` runs out.
 */
export async function generateJson({
  prompt,
  system = null,
  models = FAST_MODELS,
  temperature = 0.6,
  maxOutputTokens = 2048,
  validate = (x) => x,
  deadlineMs = 50_000,
  attemptMs = 20_000,
  env = process.env,
  fetchImpl = globalThis.fetch,
  now = () => Date.now(),
}) {
  const keys = loadKeys(env);
  if (!keys.length || env.AI_ENABLED === 'false') throw new AiUnavailableError('Groove AI is switched off on the server.');
  const deadline = now() + deadlineMs;
  let lastError = null;

  // Busy models usually free up within seconds: up to three rounds through the models.
  for (let round = 0; round < 3; round++) {
    if (round > 0) {
      if (deadline - now() < 10_000) break;
      await new Promise((r) => setTimeout(r, 1_500 * round));
    }
    for (const model of models) {
      if (round === 0 && (modelRestUntil.get(model) || 0) > now()) continue;
      if ((modelGoneUntil.get(model) || 0) > now()) continue;
      const outcome = await tryModel(model);
      if (outcome.done) return outcome.value;
    }
  }

  async function tryModel(model) {
    let badAnswers = 0;
    const start = cursor++;
    for (let tried = 0; tried < keys.length; tried++) {
      const remaining = deadline - now();
      if (remaining < 4_000) return { done: false };
      const key = keys[(start + tried) % keys.length];
      if (isKeyResting(model, key, now())) continue;

      const body = {
        contents: [{ role: 'user', parts: [{ text: prompt }] }],
        generationConfig: generationConfig(model, { temperature, maxOutputTokens, json: true }),
      };
      if (system) body.systemInstruction = { parts: [{ text: system }] };

      const controller = new AbortController();
      // One slow reply mustn't use up the whole budget: the next fallback model needs its turn.
      const isLast = model === models[models.length - 1];
      const timer = setTimeout(() => controller.abort(), Math.min(remaining - 1_000, isLast ? 45_000 : attemptMs));
      let res;
      let payload;
      try {
        res = await fetchImpl(`${API}/${model}:generateContent`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json', 'x-goog-api-key': key },
          body: JSON.stringify(body),
          signal: controller.signal,
        });
        payload = await res.json().catch(() => ({}));
      } catch (err) {
        // Timed out: this model is too slow right now.
        lastError = err;
        return { done: false };
      } finally {
        clearTimeout(timer);
      }

      if (res.status === 200) {
        const parts = payload?.candidates?.[0]?.content?.parts || [];
        const text = parts.filter((p) => !p.thought).map((p) => p.text || '').join('');
        try {
          return { done: true, value: validate(extractJson(text)) };
        } catch (err) {
          lastError = err;
          // A malformed answer: one retry on this model, then the next model.
          if (++badAnswers >= 2) return { done: false };
          continue;
        }
      }
      lastError = new Error(`${model} ${res.status} ${payload?.error?.status || ''}`.trim());
      if (recordFailure(model, key, res.status, payload, now()) === 'next_model') {
        return { done: false };
      }
    }
    return { done: false };
  }

  const err = new AiUnavailableError();
  err.cause = lastError;
  throw err;
}

/**
 * Asks the models for plain text and streams it: `onText(piece, fullSoFar)` runs as each piece
 * arrives, and the whole text is returned at the end. Before the first piece arrives a busy model or
 * key is skipped like in generateJson; once text has started it can't switch models, so a failure
 * mid-reply throws.
 */
export async function streamText({
  prompt,
  system = null,
  models = FAST_MODELS,
  temperature = 0.7,
  maxOutputTokens = 2048,
  deadlineMs = 55_000,
  firstChunkMs = 12_000,
  onText = () => {},
  onRestart = () => {},
  env = process.env,
  fetchImpl = globalThis.fetch,
  now = () => Date.now(),
}) {
  const keys = loadKeys(env);
  if (!keys.length || env.AI_ENABLED === 'false') throw new AiUnavailableError('Groove AI is switched off on the server.');
  const deadline = now() + deadlineMs;
  let lastError = null;

  for (let round = 0; round < 2; round++) {
    if (round > 0) {
      if (deadline - now() < 10_000) break;
      await new Promise((r) => setTimeout(r, 1_500));
    }
    for (const model of models) {
      if (round === 0 && (modelRestUntil.get(model) || 0) > now()) continue;
      if ((modelGoneUntil.get(model) || 0) > now()) continue;
      const start = cursor++;
      for (let tried = 0; tried < keys.length; tried++) {
        const remaining = deadline - now();
        if (remaining < 4_000) break;
        const key = keys[(start + tried) % keys.length];
        if (isKeyResting(model, key, now())) continue;
        const body = {
          contents: [{ role: 'user', parts: [{ text: prompt }] }],
          generationConfig: generationConfig(model, { temperature, maxOutputTokens, json: false }),
        };
        if (system) body.systemInstruction = { parts: [{ text: system }] };
        const controller = new AbortController();
        // A healthy model starts talking within seconds; a stalled one mustn't use up the backup's time.
        const isLast = model === models[models.length - 1];
        let timer = setTimeout(() => controller.abort(), Math.min(remaining - 1_000, isLast ? remaining : firstChunkMs));
        let res;
        try {
          res = await fetchImpl(`${API}/${model}:streamGenerateContent?alt=sse`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json', 'x-goog-api-key': key },
            body: JSON.stringify(body),
            signal: controller.signal,
          });
        } catch (err) {
          clearTimeout(timer);
          lastError = err;
          break; // too slow: next model
        }
        if (res.status !== 200) {
          clearTimeout(timer);
          const payload = await res.json().catch(() => ({}));
          lastError = new Error(`${model} ${res.status} ${payload?.error?.status || ''}`.trim());
          if (recordFailure(model, key, res.status, payload, now()) === 'next_key') continue;
          break;
        }
        let text = '';
        let started = false;
        // Only a reply the model says it finished counts: streams can stop part-way, sometimes with
        // an error inside the stream instead of a status code.
        let finished = null;
        let broken = null;
        let streamError = null;
        try {
          const reader = res.body.getReader();
          const decoder = new TextDecoder();
          let buf = '';
          read: for (;;) {
            const { done, value } = await reader.read();
            if (done) break;
            buf += decoder.decode(value, { stream: true });
            let nl;
            while ((nl = buf.indexOf('\n')) >= 0) {
              const line = buf.slice(0, nl).trim();
              buf = buf.slice(nl + 1);
              if (!line.startsWith('data:')) continue;
              let evt;
              try {
                evt = JSON.parse(line.slice(5).trim());
              } catch {
                continue;
              }
              if (evt?.error) {
                streamError = evt.error;
                broken = new Error(`${model} stream ${evt.error.status || evt.error.code || 'error'}`);
                controller.abort();
                break read;
              }
              const cand = evt?.candidates?.[0];
              if (cand?.finishReason) finished = cand.finishReason;
              const parts = cand?.content?.parts || [];
              const piece = parts.filter((p) => !p.thought).map((p) => p.text || '').join('');
              if (!piece) continue;
              if (!started) {
                started = true;
                clearTimeout(timer);
                timer = setTimeout(() => controller.abort(), Math.max(2_000, deadline - now() - 500));
              }
              text += piece;
              onText(piece, text);
            }
          }
        } catch (err) {
          broken = err;
        }
        clearTimeout(timer);
        if (started && finished && !broken) return text;
        lastError = broken || new Error(`${model} stopped early`);
        if (!started && (streamError?.code === 429 || streamError?.status === 'RESOURCE_EXHAUSTED')) {
          modelKeyRestUntil.set(`${model}:${key}`, now() + retryAfterMs({ error: streamError }));
          continue;
        }
        modelRestUntil.set(model, now() + 15_000);
        if (started) {
          // Words already went out: start over with the next model if there's time, else give up.
          if (deadline - now() < 8_000) {
            const e = new AiUnavailableError('Groove AI stopped in the middle of its reply. Try again.');
            e.cause = lastError;
            throw e;
          }
          onRestart();
        }
        break;
      }
    }
  }
  const err = new AiUnavailableError();
  err.cause = lastError;
  throw err;
}

/** For tests. */
export function _resetGemmaState() {
  modelKeyRestUntil.clear();
  invalidKeyUntil.clear();
  modelRestUntil.clear();
  modelGoneUntil.clear();
  cursor = 0;
}
