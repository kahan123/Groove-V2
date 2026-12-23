/*
 * What a song actually is: its waveform in three bands, tempo and beat grid, key, and where the
 * music really starts and stops. Pure functions (no DOM), run in a worker on mono 22.05 kHz audio.
 */
export const SR = 22050;
const HOP = 441; // 20 ms
const FPS = SR / HOP; // 50
export const PEAKS = 1600;

export interface SongAnalysis {
  v: 2;
  durationMs: number;
  /** PEAKS × 3 (low, mid, high), 0..255, scaled to the song's own loudest moment. */
  peaks: Uint8Array;
  bpm: number;
  /** 0..1: how sure the beat grid is. Below ~0.35 Groove won't beat-match. */
  beatConfidence: number;
  beatsMs: Float32Array;
  /** Which beat of four is "one". */
  downbeat: number;
  /** 0..11 = C..B major, 12..23 = minor. */
  key: number;
  keyConfidence: number;
  /** First and last moments with real sound. */
  soundStartMs: number;
  soundEndMs: number;
  /** Last downbeat where the song is still in full swing. */
  bodyEndMs: number;
  /** 0..1 overall energy: loudness, brightness and pace together. */
  energy: number;
}

// ---------------------------------------------------------------- FFT (radix-2, in place)
export class Fft {
  private cos: Float32Array;
  private sin: Float32Array;
  private rev: Uint32Array;
  constructor(public n: number) {
    this.cos = new Float32Array(n / 2);
    this.sin = new Float32Array(n / 2);
    for (let i = 0; i < n / 2; i++) {
      this.cos[i] = Math.cos((2 * Math.PI * i) / n);
      this.sin[i] = Math.sin((2 * Math.PI * i) / n);
    }
    this.rev = new Uint32Array(n);
    const bits = Math.log2(n);
    for (let i = 0; i < n; i++) {
      let r = 0;
      for (let b = 0; b < bits; b++) r = (r << 1) | ((i >> b) & 1);
      this.rev[i] = r;
    }
  }
  run(re: Float32Array, im: Float32Array) {
    const { n, rev, cos, sin } = this;
    for (let i = 0; i < n; i++) {
      const j = rev[i];
      if (j > i) {
        const a = re[i];
        re[i] = re[j];
        re[j] = a;
        const b = im[i];
        im[i] = im[j];
        im[j] = b;
      }
    }
    for (let size = 2; size <= n; size <<= 1) {
      const half = size >> 1;
      const step = n / size;
      for (let i = 0; i < n; i += size) {
        for (let k = 0, t = 0; k < half; k++, t += step) {
          const a = i + k;
          const b = a + half;
          const tr = re[b] * cos[t] + im[b] * sin[t];
          const ti = im[b] * cos[t] - re[b] * sin[t];
          re[b] = re[a] - tr;
          im[b] = im[a] - ti;
          re[a] += tr;
          im[a] += ti;
        }
      }
    }
  }
}

const hann = (n: number) => Float32Array.from({ length: n }, (_, i) => 0.5 - 0.5 * Math.cos((2 * Math.PI * i) / n));

const MAJOR = [6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88];
const MINOR = [6.33, 2.68, 3.52, 5.38, 2.6, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17];

export function analyze(x: Float32Array): SongAnalysis {
  const N = 1024;
  const fft = new Fft(N);
  const win = hann(N);
  const frames = Math.max(1, Math.floor((x.length - N) / HOP));
  const re = new Float32Array(N);
  const im = new Float32Array(N);

  // 24 log-spaced bands from 40 Hz to 10 kHz: energies for the picture, flux for the beat.
  const edges: number[] = [];
  for (let b = 0; b <= 24; b++) edges.push(Math.max(b + 1, Math.round((40 * Math.pow(10000 / 40, b / 24) * N) / SR)));
  const prev = new Float32Array(24);
  const onset = new Float32Array(frames);
  const lowOnset = new Float32Array(frames);
  const low = new Float32Array(frames);
  const mid = new Float32Array(frames);
  const high = new Float32Array(frames);
  const rms = new Float32Array(frames);
  for (let f = 0; f < frames; f++) {
    const at = f * HOP;
    let e = 0;
    for (let i = 0; i < N; i++) {
      const s = x[at + i];
      e += s * s;
      re[i] = s * win[i];
      im[i] = 0;
    }
    rms[f] = Math.sqrt(e / N);
    fft.run(re, im);
    let l = 0;
    let m = 0;
    let h = 0;
    let flux = 0;
    let lf = 0;
    for (let b = 0; b < 24; b++) {
      let p = 0;
      const from = edges[b];
      const to = Math.max(from + 1, edges[b + 1]);
      for (let k = from; k < to; k++) p += re[k] * re[k] + im[k] * im[k];
      const mag = Math.sqrt(p / (to - from));
      if (b < 7) l += mag;
      else if (b < 16) m += mag;
      else h += mag;
      const lg = Math.log1p(80 * mag);
      const d = lg - prev[b];
      if (f > 0 && d > 0) {
        flux += d;
        if (b < 6) lf += d;
      }
      prev[b] = lg;
    }
    low[f] = l / 7;
    mid[f] = m / 9;
    high[f] = h / 8;
    onset[f] = flux;
    lowOnset[f] = lf;
  }

  // ---- picture
  const peaks = new Uint8Array(PEAKS * 3);
  [low, mid, high].forEach((band, bi) => {
    const sorted = Float32Array.from(band).sort();
    const top = sorted[Math.min(frames - 1, Math.floor(frames * 0.985))] || 1e-6;
    for (let i = 0; i < PEAKS; i++) {
      const a = Math.floor((i / PEAKS) * frames);
      const b = Math.max(a + 1, Math.floor(((i + 1) / PEAKS) * frames));
      let mx = 0;
      let sum = 0;
      for (let f = a; f < b && f < frames; f++) {
        if (band[f] > mx) mx = band[f];
        sum += band[f];
      }
      const v = (0.55 * mx + 0.45 * (sum / (b - a))) / top;
      peaks[i * 3 + bi] = Math.round(255 * Math.pow(Math.min(1, v), 0.72));
    }
  });

  // ---- where the sound is
  const sortedRms = Float32Array.from(rms).sort();
  const body = sortedRms[Math.floor(frames * 0.75)] || 1e-6;
  const floor = Math.max(0.0012, body * 0.05);
  let s0 = 0;
  while (s0 < frames - 1 && rms[s0] < floor) s0++;
  let s1 = frames - 1;
  while (s1 > s0 && rms[s1] < floor) s1--;

  // ---- onset envelope: sharpened, local mean removed, unit variance
  const env = new Float32Array(frames);
  const W = 25;
  let acc = 0;
  for (let f = 0; f < Math.min(W, frames); f++) acc += onset[f];
  for (let f = 0; f < frames; f++) {
    if (f + W < frames) acc += onset[f + W];
    if (f - W - 1 >= 0) acc -= onset[f - W - 1];
    const cnt = Math.min(frames - 1, f + W) - Math.max(0, f - W) + 1;
    env[f] = Math.max(0, onset[f] - acc / cnt);
  }
  let varSum = 0;
  for (let f = 0; f < frames; f++) varSum += env[f] * env[f];
  const sd = Math.sqrt(varSum / frames) || 1;
  for (let f = 0; f < frames; f++) env[f] /= sd;

  // ---- tempo: autocorrelation with its multiples, leaning towards the 70–160 people tap to
  const minLag = Math.floor((60 / 190) * FPS);
  const maxLag = Math.ceil((60 / 55) * FPS);
  const ac = new Float32Array(maxLag * 4 + 2);
  for (let lag = 1; lag < ac.length; lag++) {
    let sum = 0;
    const end = frames - lag;
    for (let f = 0; f < end; f++) sum += env[f] * env[f + lag];
    ac[lag] = end > 0 ? sum / end : 0;
  }
  const at = (lag: number) => {
    const i = Math.floor(lag);
    const t = lag - i;
    return i + 1 < ac.length ? ac[i] * (1 - t) + ac[i + 1] * t : 0;
  };
  let bestLag = minLag;
  let best = -1;
  let total = 0;
  let count = 0;
  for (let lag = minLag; lag <= maxLag; lag += 0.1) {
    const bpm = (60 * FPS) / lag;
    const prior = Math.exp(-0.5 * Math.pow(Math.log2(bpm / 112) / 0.75, 2));
    const score = (at(lag) + 0.6 * at(lag * 2) + 0.35 * at(lag * 4) + 0.25 * at(lag * 3)) * prior;
    total += Math.max(0, score);
    count++;
    if (score > best) {
      best = score;
      bestLag = lag;
    }
  }
  let period = bestLag;

  // ---- beat grid (Ellis' dynamic programming)
  const track = (P: number) => {
    const score = new Float32Array(frames);
    const back = new Int32Array(frames).fill(-1);
    const from = Math.round(P * 0.5);
    const to = Math.round(P * 2);
    const cost = new Float32Array(to + 1);
    for (let d = from; d <= to; d++) cost[d] = 90 * Math.pow(Math.log(d / P), 2);
    for (let f = 0; f < frames; f++) {
      let b = 0;
      let bi = -1;
      for (let d = from; d <= to && f - d >= 0; d++) {
        const s = score[f - d] - cost[d];
        if (bi < 0 || s > b) {
          b = s;
          bi = f - d;
        }
      }
      if (bi >= 0 && b > 0) {
        score[f] = env[f] + b;
        back[f] = bi;
      } else score[f] = env[f];
    }
    let end = frames - 1;
    let top = -1;
    for (let f = Math.max(0, Math.floor(frames - 2 * P)); f < frames; f++)
      if (score[f] > top) {
        top = score[f];
        end = f;
      }
    const beats: number[] = [];
    for (let f = end; f >= 0; f = back[f]) {
      beats.push(f);
      if (back[f] < 0) break;
    }
    return beats.reverse();
  };
  let beats = track(period);
  // A steadier grid: fit one tempo through the middle of the song, then track again with it.
  if (beats.length > 12) {
    const gaps = beats.slice(1).map((b, i) => b - beats[i]).sort((a, b) => a - b);
    const med = gaps[gaps.length >> 1];
    const steady = beats.slice(1).filter((b, i) => Math.abs(b - beats[i] - med) <= 1.5);
    if (steady.length > beats.length * 0.5) {
      const m = beats.length;
      let sx = 0;
      let sy = 0;
      let sxx = 0;
      let sxy = 0;
      for (let i = 0; i < m; i++) {
        sx += i;
        sy += beats[i];
        sxx += i * i;
        sxy += i * beats[i];
      }
      const slope = (m * sxy - sx * sy) / (m * sxx - sx * sx);
      if (Math.abs(slope - med) < 1.2) {
        period = slope;
        beats = track(period);
      }
    }
  }
  // Weight of a hit: how much louder the moment gets, bass counting most. Tells kicks and snares from hats.
  const hit = (f: number) => {
    let v = 0;
    for (let d = -2; d <= 2; d++) v = Math.max(v, (low[f + d + 2] || 0) * 1.6 + (mid[f + d + 2] || 0) * 0.8 - (low[f + d - 3] || 0) * 1.6 - (mid[f + d - 3] || 0) * 0.8);
    return Math.max(0, v);
  };
  const mean = (list: number[]) => list.reduce((a, b) => a + b, 0) / Math.max(1, list.length);
  // Counting double: every other "beat" is only a hat. Keep the real ones.
  if (beats.length > 16 && (60 * FPS) / period > 118) {
    const even = mean(beats.filter((_, i) => i % 2 === 0).map(hit));
    const odd = mean(beats.filter((_, i) => i % 2 === 1).map(hit));
    if (Math.min(even, odd) < 0.3 * Math.max(even, odd)) {
      beats = beats.filter((_, i) => i % 2 === (even >= odd ? 0 : 1));
      period *= 2;
    }
  }
  // Locked onto the off-beat: the hits half a beat away are clearly heavier.
  if (beats.length > 8) {
    const half = Math.round(period / 2);
    const on = mean(beats.map(hit));
    const off = mean(beats.map((f) => hit(f + half)));
    if (off > on * 1.8) beats = beats.map((f) => {
      let b = f + half;
      for (let d = -2; d <= 2; d++) if ((env[f + half + d] || 0) > (env[b] || 0)) b = f + half + d;
      return b;
    }).filter((f) => f < frames);
  }
  // Refine each beat between frames (parabola through the onset peak).
  const beatsMs = Float32Array.from(beats, (f) => {
    const a = env[f - 1] || 0;
    const b = env[f];
    const c = env[f + 1] || 0;
    const den = a - 2 * b + c;
    const off = den < 0 ? Math.max(-0.5, Math.min(0.5, (0.5 * (a - c)) / den)) : 0;
    return ((f + off) * HOP + N / 2) * (1000 / SR);
  });
  const hits = beats.reduce((n, f) => n + Math.max(env[f - 1] || 0, env[f], env[f + 1] || 0), 0) / Math.max(1, beats.length);
  let even = 0;
  for (let i = 2; i < beats.length; i++) even += Math.abs(beats[i] - 2 * beats[i - 1] + beats[i - 2]) < 2 ? 1 : 0;
  const steadiness = beats.length > 3 ? even / (beats.length - 2) : 0;
  const beatConfidence = Math.max(0, Math.min(1, (Math.min(1, hits / 2.6) * 0.55 + Math.min(1, best / ((total / count) * 4 || 1)) * 0.45) * Math.pow(steadiness, 1.5)));

  // ---- "one": the beat of four the bass keeps landing on
  const phase = [0, 0, 0, 0];
  beats.forEach((f, i) => {
    let v = 0;
    for (let d = -1; d <= 1; d++) v = Math.max(v, lowOnset[f + d] || 0);
    phase[i % 4] += v + 0.4 * (low[f + 2] || 0) / (body || 1);
  });
  const downbeat = phase.indexOf(Math.max(...phase));

  // ---- last bar in full swing
  const smooth = (f: number) => {
    let sum = 0;
    let n = 0;
    for (let k = f; k < Math.min(frames, f + Math.round(period * 4)); k += 2) {
      sum += rms[k];
      n++;
    }
    return n ? sum / n : 0;
  };
  let bodyEnd = s1;
  for (let i = beats.length - 1; i >= 0; i--) {
    if (i % 4 !== downbeat % 4) continue;
    if (smooth(beats[i]) >= body * 0.55) {
      bodyEnd = Math.min(s1, beats[i] + Math.round(period * 4));
      break;
    }
  }

  // ---- key
  const K = 4096;
  const kfft = new Fft(K);
  const kwin = hann(K);
  const kr = new Float32Array(K);
  const ki = new Float32Array(K);
  const chroma = new Float64Array(12);
  const from = s0 * HOP;
  const to = Math.min(x.length - K, s1 * HOP);
  const hops = Math.min(420, Math.max(1, Math.floor((to - from) / K)));
  for (let h = 0; h < hops; h++) {
    const a = from + Math.floor(((to - from) * h) / hops);
    for (let i = 0; i < K; i++) {
      kr[i] = (x[a + i] || 0) * kwin[i];
      ki[i] = 0;
    }
    kfft.run(kr, ki);
    const c = new Float64Array(12);
    let sum = 0;
    for (let k = Math.ceil((65 * K) / SR); k < (2100 * K) / SR; k++) {
      const p = Math.sqrt(kr[k] * kr[k] + ki[k] * ki[k]);
      const note = 69 + 12 * Math.log2((k * SR) / K / 440);
      const near = Math.round(note);
      const w = p * Math.max(0, 1 - Math.abs(note - near) * 2.2);
      c[((near % 12) + 12) % 12] += w;
      sum += w;
    }
    if (sum > 0) for (let i = 0; i < 12; i++) chroma[i] += c[i] / sum;
  }
  const corr = (prof: number[], r: number) => {
    let mx = 0;
    let my = 0;
    for (let i = 0; i < 12; i++) {
      mx += chroma[i];
      my += prof[i];
    }
    mx /= 12;
    my /= 12;
    let a = 0;
    let b = 0;
    let c = 0;
    for (let i = 0; i < 12; i++) {
      const p = chroma[(i + r) % 12] - mx;
      const q = prof[i] - my;
      a += p * q;
      b += p * p;
      c += q * q;
    }
    return a / (Math.sqrt(b * c) || 1);
  };
  const keys = Array.from({ length: 24 }, (_, k) => corr(k < 12 ? MAJOR : MINOR, k % 12));
  const order = keys.map((_, i) => i).sort((a, b) => keys[b] - keys[a]);

  const bpm = (60 * FPS) / period;
  let bright = 0;
  let all = 0;
  for (let f = s0; f <= s1; f++) {
    bright += high[f] + 0.5 * mid[f];
    all += low[f] + mid[f] + high[f];
  }
  const energy = Math.max(0, Math.min(1, 0.45 * Math.min(1, body / 0.24) + 0.3 * Math.min(1, hits / 3) + 0.25 * Math.min(1, (bright / (all || 1)) * 2.4)));

  return {
    v: 2,
    durationMs: (x.length / SR) * 1000,
    peaks,
    bpm: Math.round(bpm * 10) / 10,
    beatConfidence,
    beatsMs,
    downbeat,
    key: order[0],
    keyConfidence: Math.max(0, Math.min(1, (keys[order[0]] - keys[order[1]]) * 6)),
    soundStartMs: (s0 * HOP * 1000) / SR,
    soundEndMs: ((s1 * HOP + N) * 1000) / SR,
    bodyEndMs: (bodyEnd * HOP * 1000) / SR,
    energy,
  };
}

const NAMES = ['C', 'D♭', 'D', 'E♭', 'E', 'F', 'G♭', 'G', 'A♭', 'A', 'B♭', 'B'];
export const keyName = (k: number) => `${NAMES[k % 12]} ${k < 12 ? 'major' : 'minor'}`;

/** Steps apart on the circle of fifths (0 = same or relative key): 0–1 blends, more clashes. */
export function keyDistance(a: number, b: number): number {
  const pos = (k: number) => (((k < 12 ? k : k + 3) % 12) * 7) % 12;
  const d = Math.abs(pos(a) - pos(b));
  return Math.min(d, 12 - d);
}
