/*
 * The frame bus: what the music is doing right now. Written once per animation frame by the player
 * and read directly by the canvases that draw it. It never goes through React state: position and
 * spectrum in state meant the whole app re-rendered 60 times a second while a song played.
 */
export interface Frame {
  positionMs: number;
  durationMs: number;
  playing: boolean;
  /** 0..1, smoothed. */
  bass: number;
  mid: number;
  treble: number;
  level: number;
  /** Jumps to 1 on a bass hit, then falls away. */
  hit: number;
  bands: Float32Array;
  /** 0 in silence, 1 while music plays; eases between them. All colour is multiplied by this. */
  life: number;
  /** The listener wants the seek bar to dance (Settings, Live waveform). */
  dance: boolean;
  /** 0..1 through a hand-over between two songs, else -1. */
  mix: number;
}

export const frame: Frame = { positionMs: 0, durationMs: 0, playing: false, bass: 0, mid: 0, treble: 0, level: 0, hit: 0, bands: new Float32Array(46), life: 0, dance: true, mix: -1 };

type Listener = (f: Frame, dt: number) => void;
const listeners = new Set<Listener>();
export const onFrame = (l: Listener) => {
  listeners.add(l);
  return () => void listeners.delete(l);
};

let slowBass = 0;
let peak = 0.6;
/** Called by the player's loop with this frame's spectrum (0..1 per band). */
export function pushFrame(bands: number[] | Float32Array | null, dt: number) {
  const f = frame;
  const k = 1 - Math.exp(-dt / 70);
  let b = 0;
  let m = 0;
  let t = 0;
  // The same rise and fall however many times a second this is called.
  const n60 = dt / 16.7;
  const up = 1 - Math.pow(0.45, n60);
  const down = 1 - Math.pow(0.84, n60);
  if (bands && f.playing) {
    const n = f.bands.length;
    // Measure against how loud this song has been lately, so quiet and loud songs both fill the picture.
    let top = 0;
    for (let i = 0; i < n; i++) top = Math.max(top, bands[i] || 0);
    peak += (top - peak) * (1 - Math.exp(-dt / (top > peak ? 60 : 5000)));
    const gain = 0.96 / Math.max(0.22, peak);
    for (let i = 0; i < n; i++) {
      const v = Math.pow(Math.min(1, (bands[i] || 0) * gain), 1.45);
      f.bands[i] += (v - f.bands[i]) * (v > f.bands[i] ? up : down);
      if (i < 7) b += v / 7;
      else if (i < 26) m += v / 19;
      else t += v / (n - 26);
    }
  } else for (let i = 0; i < f.bands.length; i++) f.bands[i] *= Math.pow(0.9, n60);
  slowBass += (b - slowBass) * (1 - Math.exp(-dt / 900));
  f.hit = Math.max(f.hit * Math.exp(-dt / 190), b > slowBass * 1.22 + 0.03 ? Math.min(1, (b - slowBass) * 3.4) : 0);
  f.bass += (b - f.bass) * k;
  f.mid += (m - f.mid) * k;
  f.treble += (t - f.treble) * k;
  f.level += ((b + m + t) / 3 - f.level) * k;
  f.life += ((f.playing ? 1 : 0) - f.life) * (1 - Math.exp(-dt / (f.playing ? 650 : 1100)));
  if (f.life < 0.002 && !f.playing) f.life = 0;
  for (const l of listeners) l(f, dt);
}
