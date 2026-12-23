import { keyDistance, type SongAnalysis } from './analysis';

/*
 * How one song hands over to the next. Beat-matched when both songs have a steady beat and their
 * tempos are close enough to meet without sounding stretched; otherwise a short filtered hand-over
 * that still lands on the beat.
 */
export interface MixPlan {
  kind: 'beat' | 'wash';
  /** When the hand-over starts in the outgoing song, and how long it lasts there. */
  startMs: number;
  lengthMs: number;
  /** Where the incoming song is at that moment, and how fast it runs until it's on its own. */
  inMs: number;
  rate: number;
  beats: number;
  outBeatMs: number;
  harmonic: boolean;
  reason: string;
}

const MAX_STRETCH = 0.07;
const MIN_CONFIDENCE = 0.35;

const beatGap = (a: SongAnalysis) => 60000 / a.bpm;

/** Beats near `ms`, on the "one" when possible. */
function downbeatNear(a: SongAnalysis, ms: number, dir: -1 | 1): number | null {
  const idx = Array.from(a.beatsMs.keys()).filter((i) => i % 4 === a.downbeat % 4);
  const list = dir < 0 ? idx.reverse() : idx;
  for (const i of list) if (dir < 0 ? a.beatsMs[i] <= ms : a.beatsMs[i] >= ms) return a.beatsMs[i];
  return null;
}

export function planMix(out: SongAnalysis, inc: SongAnalysis, opts: { maxMs?: number } = {}): MixPlan {
  const maxMs = opts.maxMs ?? 16000;
  const end = Math.min(out.soundEndMs, out.durationMs - 250);
  const gapOut = beatGap(out);
  const gapIn = beatGap(inc);
  const harmonic = keyDistance(out.key, inc.key) <= 1;
  const steady = out.beatConfidence >= MIN_CONFIDENCE && inc.beatConfidence >= MIN_CONFIDENCE;
  // The incoming beat may run at half or double time against the outgoing one.
  const rate = [1, 2, 0.5].map((m) => (gapIn * m) / gapOut).sort((a, b) => Math.abs(Math.log(a)) - Math.abs(Math.log(b)))[0];
  const inAt = downbeatNear(inc, Math.max(0, inc.soundStartMs - 60), 1) ?? inc.soundStartMs;
  // Don't jump deep into a song that opens without a beat.
  const inMs = inAt - inc.soundStartMs > gapIn * 5 ? inc.soundStartMs : inAt;

  if (steady && Math.abs(rate - 1) <= MAX_STRETCH) {
    // Clashing keys get half the overlap.
    const want = harmonic ? 16 : 8;
    let beats = want;
    while (beats > 4 && beats * gapOut > maxMs) beats -= 4;
    const last = Math.min(end, out.bodyEndMs + beats * gapOut * 0.75);
    const startMs = downbeatNear(out, last - beats * gapOut, -1);
    if (startMs !== null && startMs > out.durationMs * 0.5) {
      return { kind: 'beat', startMs, lengthMs: beats * gapOut, inMs, rate, beats, outBeatMs: gapOut, harmonic, reason: `${Math.round(out.bpm)} into ${Math.round(inc.bpm)} BPM${harmonic ? ', in key' : ''}` };
    }
  }
  const lengthMs = Math.min(maxMs, Math.max(2200, Math.min(4200, gapOut * 6)));
  const near = steady || out.beatConfidence >= MIN_CONFIDENCE ? downbeatNear(out, end - lengthMs, -1) : null;
  const startMs = near !== null && near > end - lengthMs - gapOut * 5 ? near : Math.max(0, end - lengthMs);
  return { kind: 'wash', startMs, lengthMs, inMs: inc.soundStartMs, rate: 1, beats: 0, outBeatMs: gapOut, harmonic, reason: steady ? 'Tempos too far apart to lock' : 'No steady beat to lock to' };
}

export interface DeckMix {
  gain: number;
  /** Bass shelf in dB (0 = full bass). */
  bass: number;
  /** High-pass corner in Hz (20 = open). */
  cut: number;
}

const ease = (t: number) => t * t * (3 - 2 * t);
const ramp = (x: number, a: number, b: number) => Math.max(0, Math.min(1, (x - a) / (b - a)));

/**
 * Both decks at a point 0..1 through the hand-over. Beat mixes trade the bass on the middle "one":
 * two basslines at once is what makes a mix sound like mud.
 */
export function deckMixAt(plan: Pick<MixPlan, 'kind' | 'beats'>, t: number): { out: DeckMix; inc: DeckMix } {
  if (plan.kind === 'beat') {
    const oneBeat = 1 / Math.max(4, plan.beats);
    const swap = ease(ramp(t, 0.5 - oneBeat / 2, 0.5 + oneBeat / 2));
    return {
      out: { gain: Math.cos((ramp(t, 0.5, 1) * Math.PI) / 2), bass: -26 * swap, cut: 20 },
      inc: { gain: Math.sin((ramp(t, 0, 0.5) * Math.PI) / 2), bass: -26 * (1 - swap), cut: 20 },
    };
  }
  const k = ease(t);
  return {
    out: { gain: Math.cos((ramp(t, 0.15, 1) * Math.PI) / 2), bass: 0, cut: 20 * Math.pow(70, k) },
    inc: { gain: Math.sin((ramp(t, 0.1, 0.8) * Math.PI) / 2), bass: 0, cut: 20 },
  };
}

/** Orders songs so each hands over well to the next: close in tempo, key and energy. */
export function mixOrder<T>(items: T[], info: (x: T) => SongAnalysis | null | undefined, start?: SongAnalysis | null): T[] {
  const known = items.filter((x) => info(x));
  const rest = items.filter((x) => !info(x));
  if (known.length < 3) return items;
  const cost = (a: SongAnalysis, b: SongAnalysis) => {
    const r = Math.min(...[1, 2, 0.5].map((m) => Math.abs(Math.log2((b.bpm * m) / a.bpm))));
    return r * 14 + keyDistance(a.key, b.key) * 0.35 + Math.abs(a.energy - b.energy) * 1.6;
  };
  const left = [...known];
  let cur = start || null;
  const outList: T[] = [];
  while (left.length) {
    let bi = 0;
    if (cur) {
      let best = Infinity;
      left.forEach((x, i) => {
        const c = cost(cur!, info(x)!);
        if (c < best) {
          best = c;
          bi = i;
        }
      });
    }
    const [x] = left.splice(bi, 1);
    outList.push(x);
    cur = info(x)!;
  }
  return [...outList, ...rest];
}

/**
 * Holds the incoming song's beat on the outgoing one's. The browser reports playback positions in
 * uneven steps (often 10-20 ms off), so it follows the average error, not each reading: small, slow
 * speed changes you can't hear, and none at all once the beats sit together.
 */
export class BeatLock {
  private avg: number | null = null;
  private holding = false;

  /** errMs: how far ahead the new song is. dt: ms since the last call. Returns the speed factor to use. */
  step(errMs: number, dt: number): number {
    this.avg = this.avg === null ? errMs : this.avg + (errMs - this.avg) * (1 - Math.exp(-dt / 180));
    const off = Math.abs(this.avg);
    // Let go when it's within 6 ms; take hold again only past 14.
    if (this.holding && off < 6) this.holding = false;
    else if (!this.holding && off > 14) this.holding = true;
    return this.holding ? 1 - Math.max(-0.025, Math.min(0.025, this.avg / 1100)) : 1;
  }

  /** After a jump, old readings say nothing. */
  reset() {
    this.avg = null;
    this.holding = false;
  }
}
