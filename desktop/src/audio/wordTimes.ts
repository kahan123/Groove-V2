/*
 * When each word of a line is sung. The lyrics only say when a line starts, so this listens: it follows
 * how the voice's part of the sound rises, and lays the line's words over those rises, longer words
 * taking longer. Not a transcription (a held note or a crowd can fool it by a word), but it moves with
 * the singer instead of sliding along evenly. Pure; runs in the analysis worker on mono 22.05 kHz audio.
 */
import { Fft, SR } from './analysis';

const HOP = 441; // 20 ms
const MS = 20;

/** How long a word takes to sing, roughly in syllables. Works for Latin and Indian scripts. */
export function syllables(word: string): number {
  const w = word.toLowerCase().normalize('NFKD').replace(/[\u0300-\u036f]/g, '');
  if (/[\u0900-\u0dff]/.test(w)) {
    // One per consonant or vowel letter, less the ones a virama joins to the next.
    const letters = (w.match(/[\u0904-\u0939\u0958-\u0961\u0a05-\u0a39\u0a85-\u0ab9\u0b05-\u0d39]/g) || []).length;
    const joins = (w.match(/[\u094d\u0a4d\u0acd\u0b4d\u0bcd\u0c4d\u0ccd\u0d4d]/g) || []).length;
    return Math.max(1, letters - joins * 1.2);
  }
  return Math.max(1, (w.replace(/[^a-z]/g, '').replace(/e$/, '').match(/[aeiouy]+/g) || []).length);
}

interface Voice {
  energy: Float32Array;
  rise: Float32Array;
}
/** Loudness of the band voices live in (250-3500 Hz) every 20 ms, and how sharply it rises. */
function voiceOf(x: Float32Array): Voice {
  const N = 1024;
  const fft = new Fft(N);
  const frames = Math.max(1, Math.floor((x.length - N) / HOP));
  const energy = new Float32Array(frames);
  const rise = new Float32Array(frames);
  const re = new Float32Array(N);
  const im = new Float32Array(N);
  const from = Math.round((250 * N) / SR);
  const to = Math.round((3500 * N) / SR);
  const prev = new Float32Array(to - from);
  for (let f = 0; f < frames; f++) {
    for (let i = 0; i < N; i++) {
      re[i] = x[f * HOP + i] * (0.5 - 0.5 * Math.cos((2 * Math.PI * i) / N));
      im[i] = 0;
    }
    fft.run(re, im);
    let e = 0;
    let r = 0;
    for (let k = from; k < to; k++) {
      const m = Math.log1p(60 * Math.sqrt(re[k] * re[k] + im[k] * im[k]));
      e += m;
      const d = m - prev[k - from];
      if (f && d > 0) r += d;
      prev[k - from] = m;
    }
    energy[f] = e / (to - from);
    rise[f] = r / (to - from);
  }
  return { energy, rise };
}

/** Starts of each word of one line, in frames, between two frames. */
export function placeWords(words: string[], v: Voice, from: number, to: number): number[] {
  const n = words.length;
  const weight = words.map(syllables);
  const total = weight.reduce((a, b) => a + b, 0);
  // The voice usually stops before the next line begins: find where.
  const slice = Array.from(v.energy.slice(from, to)).sort((a, b) => a - b);
  const loud = slice[Math.floor(slice.length * 0.8)] || 0;
  let end = to;
  while (end > from + n * 4 && v.energy[end - 1] < loud * 0.55) end--;
  // Nobody sings much slower than this; a long gap after a short line isn't part of it.
  end = Math.min(end, from + Math.round((total * 520 + 400) / MS));
  const len = Math.max(n * 4, end - from);
  if (n === 1) return [from];
  let mean = 1e-6;
  for (let f = from; f < end; f++) mean += v.rise[f] / Math.max(1, end - from);
  const ideal: number[] = [];
  let sum = 0;
  for (const w of weight) ideal.push(from + (sum / total) * len), (sum += w);
  const slack = Math.max(6, len / (n + 1));
  // Best place for each word after the one before it (dynamic programming over 20 ms steps).
  const width = end - from + 1;
  let best = new Float32Array(width).fill(-1e9);
  best[0] = 0; // the first word starts the line
  const back: Int32Array[] = [];
  for (let k = 1; k < n; k++) {
    const gap = Math.max(3, Math.round((weight[k - 1] * 70) / MS));
    const now = new Float32Array(width).fill(-1e9);
    const from_ = new Int32Array(width).fill(-1);
    let top = -1e9;
    let at = -1;
    for (let i = gap; i < width; i++) {
      if (best[i - gap] > top) (top = best[i - gap]), (at = i - gap);
      if (at < 0) continue;
      const f = from + i;
      const off = (f - ideal[k]) / slack;
      const hit = Math.min(4, Math.max(v.rise[f] || 0, 0.7 * (v.rise[f + 1] || 0)) / mean);
      now[i] = top + hit - 2.2 * off * off;
      from_[i] = at;
    }
    back.push(from_);
    best = now;
  }
  let i = 0;
  for (let j = 1; j < width; j++) if (best[j] > best[i]) i = j;
  const out = new Array<number>(n);
  for (let k = n - 1; k > 0; k--) (out[k] = from + i), (i = back[k - 1][i]);
  out[0] = from;
  // No way through (a very short line): fall back to even steps by weight.
  return out.some((f, k) => !Number.isFinite(f) || f < from || (k > 0 && f <= out[k - 1])) ? ideal.map(Math.round) : out;
}

export const wordsOf = (line: string) => line.split(/\s+/).filter(Boolean);

/** For each line, the time of each word and then of the line's end, in ms. Lines of one word get two times. */
export function wordTimes(x: Float32Array, lines: { timeMs: number; text: string }[]): number[][] {
  const v = voiceOf(x);
  const last = v.energy.length - 1;
  return lines.map((l, i) => {
    const words = wordsOf(l.text);
    const from = Math.round(l.timeMs / MS);
    const next = lines[i + 1] ? Math.round(lines[i + 1].timeMs / MS) : last;
    if (!words.length || from >= last || next - from < words.length * 3) return [];
    const starts = placeWords(words, v, from, Math.min(next, last));
    const tail = Math.min(next, starts[starts.length - 1] + Math.round((syllables(words[words.length - 1]) * 300 + 120) / MS));
    return [...starts, tail].map((f) => f * MS);
  });
}
