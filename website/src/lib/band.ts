/*
 * The demo is real music, made here in the browser: five short pieces written as patterns and played
 * with the Web Audio API. Going from one to the next is a proper mix: tempos meet, the bass swaps
 * half-way, then the new song settles into its own speed.
 */
export interface Song {
  title: string;
  artist: string;
  bpm: number;
  key: string;
  chords: number[][];
  bass: string;
  kick: string;
  clap: string;
  hat: string;
  lead: (number | null)[];
  wave: OscillatorType;
  cut: number;
  words: string[];
}

export const SONGS: Song[] = [
  {
    title: 'Low Tide', artist: 'Hollis Grey', bpm: 84, key: 'A minor',
    chords: [[57, 60, 64, 67], [53, 57, 60, 64], [48, 55, 60, 64], [55, 59, 62, 66]],
    bass: 'x.....x.x.....x.', kick: 'x.......x.x.....', clap: '....x.......x...', hat: '..x...x...x...xx',
    lead: [76, null, null, 74, null, 72, null, null, 71, null, 72, null, null, null, 67, null], wave: 'triangle', cut: 900,
    words: ['The water keeps the evening', 'and gives it back in blue', 'I count the lights along the bay', 'and every one is you'],
  },
  {
    title: 'Paper Lanterns', artist: 'Moonwell', bpm: 92, key: 'F major',
    chords: [[53, 57, 60, 64], [50, 57, 60, 65], [58, 62, 65, 69], [48, 55, 58, 64]],
    bass: 'x..x..x.x..x..x.', kick: 'x...x...x...x...', clap: '....x.......x..x', hat: 'x.x.x.x.x.x.x.xx',
    lead: [77, null, 76, null, 72, null, null, 69, null, 72, null, 74, null, null, 72, null], wave: 'sine', cut: 1300,
    words: ['Paper lanterns over the river', 'carry a wish for a while', 'nobody asks where they’re going', 'we only watch them and smile'],
  },
  {
    title: 'Night Drive', artist: 'Lune Atlas', bpm: 100, key: 'D minor',
    chords: [[50, 57, 62, 65], [46, 53, 58, 62], [53, 57, 60, 65], [48, 55, 60, 64]],
    bass: 'x.xxx.xxx.xxx.xx', kick: 'x...x...x...x...', clap: '....x.......x...', hat: '..x...x...x...x.',
    lead: [74, null, null, 77, null, null, 81, null, 79, null, 77, null, null, 74, null, null], wave: 'sawtooth', cut: 1500,
    words: ['Headlights on the water', 'the radio low and gold', 'we drive until the morning', 'finds the road we know'],
  },
  {
    title: 'Glasshouse', artist: 'Mira Kade', bpm: 96, key: 'E minor',
    chords: [[52, 59, 64, 67], [48, 55, 60, 67], [55, 59, 62, 67], [50, 57, 62, 66]],
    bass: 'x...x.x.x...x.x.', kick: 'x..x..x.x..x..x.', clap: '....x.......x...', hat: 'x.xxx.x.x.xxx.x.',
    lead: [79, 76, null, 74, null, 71, null, null, 74, null, 76, null, 79, null, null, null], wave: 'triangle', cut: 1800,
    words: ['Green light through the ceiling', 'slow rain on the pane', 'everything we planted', 'leaning out again'],
  },
  {
    title: 'Cinder', artist: 'Arden Vale', bpm: 104, key: 'C minor',
    chords: [[48, 55, 60, 63], [44, 51, 56, 60], [51, 55, 58, 63], [46, 53, 58, 62]],
    bass: 'x.x.x.xxx.x.x.x.', kick: 'x...x...x..xx...', clap: '....x.......x.x.', hat: '..xx..xx..xx..xx',
    lead: [75, null, 74, null, 72, null, 67, null, null, 70, null, 72, null, null, 75, null], wave: 'square', cut: 1100,
    words: ['Keep a little fire', 'burning in the dark', 'it only takes a cinder', 'it only takes a spark'],
  },
];

const BARS = 16;
/** How full each bar is: a quiet start, the drop at bar 5, a breath at 9, everything after. */
const SHAPE = [0.25, 0.32, 0.45, 0.55, 0.95, 1, 0.92, 1, 0.38, 0.5, 0.95, 1, 1, 0.96, 0.7, 0.4];
const hz = (m: number) => 440 * Math.pow(2, (m - 69) / 12);

/** The piece's outline, drawn from what it will actually play. */
export function outline(i: number, n: number): number[] {
  const s = SONGS[i];
  return Array.from({ length: n }, (_, k) => {
    const step = (k / n) * BARS * 16;
    const bar = Math.floor(step / 16);
    const at = Math.floor(step) % 16;
    const hit = (s.kick[at] === 'x' ? 0.4 : 0) + (s.clap[at] === 'x' ? 0.28 : 0) + (s.bass[at] === 'x' ? 0.16 : 0) + (s.lead[at] ? 0.12 : 0);
    return Math.min(1, 0.12 + SHAPE[bar] * (0.34 + hit * 0.72));
  });
}

export interface Level {
  bass: number;
  hit: number;
  level: number;
  life: number;
}

export class Band {
  index = 2;
  playing = false;
  /** 0.84 when slowed down. */
  speed = 1;
  mixing: { to: number; from: number; k: number } | null = null;
  readonly now: Level = { bass: 0, hit: 0, level: 0, life: 0 };
  private ctx: AudioContext | null = null;
  private out!: GainNode;
  private an!: AnalyserNode;
  private room!: ConvolverNode;
  private noise!: AudioBuffer;
  private buses: { gain: GainNode; low: BiquadFilterNode }[] = [];
  private step = 0; // position in the current song, in sixteenths
  private mixAt = 0; // sixteenths since the mix began
  private when = 0;
  private timer = 0;
  private bins = new Uint8Array(512);
  private slow = 0;
  private listeners = new Set<() => void>();

  on(f: () => void) {
    this.listeners.add(f);
    return () => void this.listeners.delete(f);
  }
  private tell() {
    this.listeners.forEach((f) => f());
  }

  get progress() {
    return Math.min(1, this.step / (BARS * 16));
  }
  get seconds() {
    return (this.step / 4) * (60 / SONGS[this.index].bpm);
  }
  /** Quarter notes since the song began. */
  get beat() {
    return this.step / 4;
  }
  /** 1 is as it was made. */
  pace(x: number) {
    this.speed = x;
    this.tell();
  }
  get length() {
    return (BARS * 4 * 60) / SONGS[this.index].bpm;
  }
  get bpm() {
    const a = SONGS[this.index].bpm;
    const base = this.mixing ? a + (SONGS[this.mixing.to].bpm - a) * this.mixing.k : a;
    return base * this.speed;
  }

  private start() {
    if (this.ctx) return;
    const ctx = (this.ctx = new AudioContext());
    this.an = ctx.createAnalyser();
    this.an.fftSize = 1024;
    this.an.smoothingTimeConstant = 0.55;
    const squash = ctx.createDynamicsCompressor();
    squash.threshold.value = -16;
    squash.ratio.value = 5;
    this.out = ctx.createGain();
    this.out.gain.value = 0;
    this.out.connect(squash).connect(this.an).connect(ctx.destination);
    this.room = ctx.createConvolver();
    const ir = ctx.createBuffer(2, ctx.sampleRate * 2.2, ctx.sampleRate);
    for (let c = 0; c < 2; c++) {
      const d = ir.getChannelData(c);
      for (let i = 0; i < d.length; i++) d[i] = (Math.random() * 2 - 1) * Math.pow(1 - i / d.length, 2.8);
    }
    this.room.buffer = ir;
    const wet = ctx.createGain();
    wet.gain.value = 0.2;
    this.room.connect(wet).connect(this.out);
    this.noise = ctx.createBuffer(1, ctx.sampleRate * 0.4, ctx.sampleRate);
    const n = this.noise.getChannelData(0);
    for (let i = 0; i < n.length; i++) n[i] = Math.random() * 2 - 1;
    for (let k = 0; k < 2; k++) {
      const low = ctx.createBiquadFilter();
      low.type = 'lowshelf';
      low.frequency.value = 180;
      const gain = ctx.createGain();
      low.connect(gain);
      gain.connect(this.out);
      gain.connect(this.room);
      this.buses.push({ gain, low });
    }
  }

  async toggle() {
    this.start();
    const ctx = this.ctx!;
    this.playing = !this.playing;
    this.out.gain.cancelScheduledValues(ctx.currentTime);
    this.out.gain.setTargetAtTime(this.playing ? 0.8 : 0, ctx.currentTime, this.playing ? 0.03 : 0.09);
    if (this.playing) {
      await ctx.resume();
      this.when = ctx.currentTime + 0.06;
      this.timer = window.setInterval(() => this.ahead(), 40);
    } else clearInterval(this.timer);
    this.tell();
  }

  seek(k: number) {
    this.step = Math.floor(Math.max(0, Math.min(0.999, k)) * BARS) * 16;
    this.tell();
  }
  /** To the drop. */
  best() {
    this.seek(4 / BARS);
  }
  slowDown(on = this.speed === 1) {
    this.speed = on ? 0.84 : 1;
    this.tell();
  }

  /** Mixes into another song over two bars; if nothing's playing it just changes over. */
  go(to: number) {
    const n = (to + SONGS.length) % SONGS.length;
    if (n === this.index && !this.mixing) return;
    if (!this.playing) {
      this.index = n;
      this.step = 0;
      this.mixing = null;
    } else {
      if (this.mixing) this.land();
      if (n === this.index) return;
      this.mixAt = 0;
      this.mixing = { from: this.index, to: n, k: 0 };
    }
    this.tell();
  }
  next() {
    this.go((this.mixing?.to ?? this.index) + 1);
  }
  previous() {
    this.go((this.mixing?.to ?? this.index) - 1);
  }

  private land() {
    if (!this.mixing) return;
    this.index = this.mixing.to;
    this.step = 64 + (this.mixAt % 16);
    this.mixing = null;
    this.buses.reverse();
  }

  private ahead() {
    const ctx = this.ctx!;
    while (this.when < ctx.currentTime + 0.16) {
      const len = 60 / this.bpm / 4;
      const t = this.when + (this.step % 2 ? len * 0.12 : 0); // a little swing
      const [cur, inc] = this.buses;
      if (this.mixing) {
        const k = Math.min(1, this.mixAt / 32);
        this.mixing.k = k;
        cur.gain.gain.setTargetAtTime(Math.cos((k * Math.PI) / 2), t, 0.02);
        inc.gain.gain.setTargetAtTime(Math.sin((k * Math.PI) / 2), t, 0.02);
        // One bass at a time: it swaps on the middle "one".
        cur.low.gain.setTargetAtTime(k >= 0.5 ? -26 : 0, t, 0.03);
        inc.low.gain.setTargetAtTime(k >= 0.5 ? 0 : -26, t, 0.03);
        this.play(SONGS[this.mixing.to], 64 + this.mixAt, t, len, inc.low);
      } else {
        cur.gain.gain.setTargetAtTime(1, t, 0.02);
        cur.low.gain.setTargetAtTime(0, t, 0.03);
      }
      this.play(SONGS[this.index], this.step, t, len, this.buses[0].low);
      this.when += len;
      this.step++;
      if (this.mixing && ++this.mixAt >= 32) {
        this.land();
        this.tell();
      } else if (!this.mixing && this.step >= BARS * 16 - 32) this.next();
    }
  }

  private play(s: Song, step: number, t: number, len: number, to: AudioNode) {
    const ctx = this.ctx!;
    const bar = Math.floor(step / 16) % BARS;
    const at = step % 16;
    const full = SHAPE[bar];
    const drums = full > 0.5;
    const chord = s.chords[bar % 4];
    const env = (g: GainNode, peak: number, a: number, d: number) => {
      g.gain.setValueAtTime(0.0001, t);
      g.gain.exponentialRampToValueAtTime(peak, t + a);
      g.gain.exponentialRampToValueAtTime(0.0001, t + a + d);
    };
    const tone = (type: OscillatorType, f: number, peak: number, a: number, d: number, cut: number, bend = 0) => {
      const o = ctx.createOscillator();
      const lp = ctx.createBiquadFilter();
      const g = ctx.createGain();
      o.type = type;
      o.frequency.setValueAtTime(f, t);
      if (bend) o.frequency.exponentialRampToValueAtTime(bend, t + 0.11);
      lp.type = 'lowpass';
      lp.frequency.value = cut;
      env(g, peak, a, d);
      o.connect(lp).connect(g).connect(to);
      o.start(t);
      o.stop(t + a + d + 0.05);
    };
    const hiss = (peak: number, d: number, f: number, type: BiquadFilterType) => {
      const n = ctx.createBufferSource();
      const bp = ctx.createBiquadFilter();
      const g = ctx.createGain();
      n.buffer = this.noise;
      bp.type = type;
      bp.frequency.value = f;
      env(g, peak, 0.002, d);
      n.connect(bp).connect(g).connect(to);
      n.start(t);
      n.stop(t + d + 0.05);
    };
    if (at === 0) for (const m of chord) for (const c of [-4, 4]) tone('sawtooth', hz(m) * Math.pow(2, c / 1200), 0.024 + 0.014 * full, 0.09, len * 17, 320 + s.cut * full * 0.7);
    if (s.bass[at] === 'x' && full > 0.4) tone('triangle', hz(chord[0] - 12), 0.34, 0.006, len * 1.7, 520);
    if (s.lead[at] && full > 0.3) tone(s.wave, hz(s.lead[at]!), 0.05 + 0.03 * full, 0.006, 0.42, s.cut * 1.8);
    if (!drums) return;
    if (s.kick[at] === 'x') tone('sine', 150, 0.85, 0.002, 0.26, 4000, 44);
    if (s.clap[at] === 'x') hiss(0.26, 0.15, 1700, 'bandpass');
    if (s.hat[at] === 'x') hiss(at % 4 === 2 ? 0.09 : 0.05, 0.045, 8200, 'highpass');
  }

  /** Call once a frame: how loud, how low, and whether something just hit. */
  read(dt: number): Level {
    const n = this.now;
    let b = 0;
    let all = 0;
    if (this.playing && this.an) {
      this.an.getByteFrequencyData(this.bins);
      for (let i = 1; i < 5; i++) b += this.bins[i] / 255 / 4;
      for (let i = 1; i < 120; i++) all += this.bins[i] / 255 / 119;
    }
    const v = Math.pow(b, 2.2);
    this.slow += (v - this.slow) * (1 - Math.exp(-dt / 700));
    n.hit = Math.max(n.hit * Math.exp(-dt / 190), v > this.slow * 1.16 + 0.03 ? Math.min(1, (v - this.slow) * 3.6) : 0);
    n.bass += (v - n.bass) * (1 - Math.exp(-dt / 80));
    n.level += (all - n.level) * (1 - Math.exp(-dt / 90));
    n.life += ((this.playing ? 1 : 0) - n.life) * (1 - Math.exp(-dt / (this.playing ? 500 : 900)));
    return n;
  }
}
