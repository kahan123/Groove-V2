import { STUDIO_THEME_PACKS } from '../../electron/headphoneCurves';
import type {
  AmbientSoundscape,
  AudioFxSettings,
  ReverbPreset,
  StudioThemePack,
} from '../../electron/types';

export const TEN_BAND_FREQS = [31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000];

export interface AlbumDye {
  hue: number;
  sat: string;
  accent: string;
  ink: string;
  secondary: string;
}

const DEFAULT_DYE: AlbumDye = {
  hue: 32,
  sat: '32%',
  accent: '#B9835A',
  ink: '#8E6040',
  secondary: '#5C4332',
};

function rgbToHsl(r: number, g: number, b: number): [number, number, number] {
  const rn = r / 255;
  const gn = g / 255;
  const bn = b / 255;
  const max = Math.max(rn, gn, bn);
  const min = Math.min(rn, gn, bn);
  const l = (max + min) / 2;
  let h = 0;
  let s = 0;
  if (max !== min) {
    const d = max - min;
    s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
    switch (max) {
      case rn:
        h = (gn - bn) / d + (gn < bn ? 6 : 0);
        break;
      case gn:
        h = (bn - rn) / d + 2;
        break;
      default:
        h = (rn - gn) / d + 4;
        break;
    }
    h *= 60;
  }
  return [h, s, l];
}

function hslToHex(h: number, s: number, l: number): string {
  const c = (1 - Math.abs(2 * l - 1)) * s;
  const x = c * (1 - Math.abs(((h / 60) % 2) - 1));
  const m = l - c / 2;
  let rn = 0;
  let gn = 0;
  let bn = 0;
  if (h < 60) [rn, gn, bn] = [c, x, 0];
  else if (h < 120) [rn, gn, bn] = [x, c, 0];
  else if (h < 180) [rn, gn, bn] = [0, c, x];
  else if (h < 240) [rn, gn, bn] = [0, x, c];
  else if (h < 300) [rn, gn, bn] = [x, 0, c];
  else [rn, gn, bn] = [c, 0, x];
  const hex = (v: number) =>
    Math.round((v + m) * 255)
      .toString(16)
      .padStart(2, '0');
  return `#${hex(rn)}${hex(gn)}${hex(bn)}`;
}

export function resolveEffectiveDye(
  albumDye: AlbumDye,
  themePack: StudioThemePack = 'DYNAMIC_ALBUM'
): AlbumDye {
  if (themePack === 'DYNAMIC_ALBUM') {
    return {
      hue: albumDye.hue,
      sat: albumDye.sat,
      accent: '#B9835A',
      ink: '#8E6040',
      secondary: albumDye.secondary,
    };
  }
  const pack = STUDIO_THEME_PACKS.find((p) => p.id === themePack);
  if (!pack || pack.hue == null || !pack.sat || !pack.accent || !pack.ink) {
    return albumDye;
  }
  return {
    hue: pack.hue,
    sat: pack.sat,
    accent: pack.accent,
    ink: pack.ink,
    secondary: albumDye.secondary,
  };
}

export function applyCeramicRootDye(
  dye: AlbumDye,
  themePack: StudioThemePack = 'DYNAMIC_ALBUM'
): AlbumDye {
  const effective = resolveEffectiveDye(dye, themePack);
  const root = document.documentElement;
  const mode =
    themePack === 'MONOCHROME_INK'
      ? 'mocha-night'
      : themePack === 'ANALOG_GOLD'
      ? 'sandstone'
      : 'off-white';
  root.setAttribute('data-theme', mode);
  root.style.setProperty('--clay-hue', String(Math.round(effective.hue)));
  root.style.setProperty('--clay-sat', effective.sat);
  root.style.setProperty('--clay-accent', effective.accent);
  root.style.setProperty('--clay-accent-ink', effective.ink);
  return effective;
}

export async function extractAlbumDye(artworkUrl?: string | null): Promise<AlbumDye> {
  if (!artworkUrl) return DEFAULT_DYE;
  try {
    let loadSrc = artworkUrl;
    if (artworkUrl.startsWith('https://') && window.grooveDesktop?.music?.fetchArtworkDataUrl) {
      const proxied = await window.grooveDesktop.music.fetchArtworkDataUrl(artworkUrl);
      if (!proxied) return DEFAULT_DYE;
      loadSrc = proxied;
    }
    const img = await new Promise<HTMLImageElement>((resolve, reject) => {
      const i = new Image();
      if (!loadSrc.startsWith('data:')) i.crossOrigin = 'anonymous';
      i.onload = () => resolve(i);
      i.onerror = reject;
      i.src = loadSrc;
    });
    const canvas = document.createElement('canvas');
    canvas.width = 24;
    canvas.height = 24;
    const ctx = canvas.getContext('2d');
    if (!ctx) return DEFAULT_DYE;
    ctx.drawImage(img, 0, 0, 24, 24);
    const { data } = ctx.getImageData(0, 0, 24, 24);

    let bestScore = -1;
    let bestHsl: [number, number, number] = [246, 0.55, 0.6];

    for (let idx = 0; idx < data.length; idx += 4) {
      const r = data[idx];
      const g = data[idx + 1];
      const b = data[idx + 2];
      const a = data[idx + 3];
      if (a < 180) continue;
      const [h, s, l] = rgbToHsl(r, g, b);
      const lumaScore = 1 - Math.abs(l - 0.54) * 1.4;
      const score = s * 1.6 + Math.max(0, lumaScore);
      if (s > 0.16 && score > bestScore) {
        bestScore = score;
        bestHsl = [h, s, l];
      }
    }

    if (bestScore < 0) return DEFAULT_DYE;
    const hue = Math.round(bestHsl[0]);
    const ceramicSat = Math.round(12 + Math.min(1, bestHsl[1]) * 16);
    const accent = hslToHex(hue, Math.min(0.84, Math.max(0.56, bestHsl[1])), 0.61);
    const ink = hslToHex(hue, Math.min(0.9, Math.max(0.62, bestHsl[1])), 0.72);
    const secondary = hslToHex((hue + 48) % 360, 0.72, 0.64);
    return { hue, sat: `${ceramicSat}%`, accent, ink, secondary };
  } catch {
    return DEFAULT_DYE;
  }
}

// Inline AudioWorklet dual-grain Hann-window pitch shifter (bypassed cleanly at pitch ~ 1.0)
const PITCH_WORKLET_CODE = `
class GroovePitchShifterProcessor extends AudioWorkletProcessor {
  static get parameterDescriptors() {
    return [{ name: 'pitch', defaultValue: 1.0, minValue: 0.5, maxValue: 2.0, automationRate: 'k-rate' }];
  }
  constructor() {
    super();
    this.bufSize = 16384;
    this.ringL = new Float32Array(this.bufSize);
    this.ringR = new Float32Array(this.bufSize);
    this.writeIdx = 0;
    this.phase = 0;
    this.grain = 2048;
  }
  readInterp(ring, pos) {
    const p = ((pos % this.bufSize) + this.bufSize) % this.bufSize;
    const i0 = Math.floor(p);
    const i1 = (i0 + 1) % this.bufSize;
    const f = p - i0;
    return ring[i0] * (1 - f) + ring[i1] * f;
  }
  process(inputs, outputs, parameters) {
    const input = inputs[0];
    const output = outputs[0];
    if (!input || !input.length || !output || !output.length) return true;
    const inL = input[0];
    const inR = input[1] || inL;
    const outL = output[0];
    const outR = output[1] || outL;
    const pitch = parameters.pitch[0] || 1.0;

    if (Math.abs(pitch - 1.0) < 0.015) {
      for (let i = 0; i < outL.length; i++) {
        this.ringL[this.writeIdx] = inL[i] || 0;
        this.ringR[this.writeIdx] = inR[i] || 0;
        this.writeIdx = (this.writeIdx + 1) % this.bufSize;
        outL[i] = inL[i] || 0;
        outR[i] = inR[i] || 0;
      }
      return true;
    }

    const rateDelta = (1.0 - pitch) / this.grain;
    for (let i = 0; i < outL.length; i++) {
      this.ringL[this.writeIdx] = inL[i] || 0;
      this.ringR[this.writeIdx] = inR[i] || 0;

      const pA = this.phase;
      const pB = (this.phase + 0.5) % 1.0;
      const wA = 0.5 - 0.5 * Math.cos(2 * Math.PI * pA);
      const wB = 0.5 - 0.5 * Math.cos(2 * Math.PI * pB);

      const dA = this.writeIdx - pA * this.grain;
      const dB = this.writeIdx - pB * this.grain;

      outL[i] = this.readInterp(this.ringL, dA) * wA + this.readInterp(this.ringL, dB) * wB;
      outR[i] = this.readInterp(this.ringR, dA) * wA + this.readInterp(this.ringR, dB) * wB;

      this.writeIdx = (this.writeIdx + 1) % this.bufSize;
      this.phase = ((this.phase + rateDelta) % 1.0 + 1.0) % 1.0;
    }
    return true;
  }
}
registerProcessor('groove-pitch-shifter', GroovePitchShifterProcessor);
`;

/**
 * Dual-Deck Web Audio API 10-Band Parametric Mastering Engine:
 * - Equal-power Deck A / Deck B summing (crossfade + gapless)
 * - Independent Granular Pitch Shifter AudioWorklet
 * - M/S Karaoke w/ <165Hz Sub-Bass Preservation + Stereo Width (0.5..1.8x)
 * - 5 Reverbs incl. MEDIUM_HALL ("Studio"), Compressor, Delta-Time 8D Orbit, 5 Soundscapes & Time/Freq Analyser
 */
export class GrooveAudioDspEngine {
  private ctx: AudioContext | null = null;
  private sourceA: MediaElementAudioSourceNode | null = null;
  private sourceB: MediaElementAudioSourceNode | null = null;
  private deckGainA: GainNode | null = null;
  private deckGainB: GainNode | null = null;
  private preFxBus: GainNode | null = null;
  /** Per deck, for DJ hand-overs: a bass shelf to trade basslines and a high-pass to wash a song out. */
  private deckBass: Record<'A' | 'B', BiquadFilterNode | null> = { A: null, B: null };
  private deckCut: Record<'A' | 'B', BiquadFilterNode | null> = { A: null, B: null };
  /** Quick fades on play and pause, so stopping never clicks. */
  private transport: GainNode | null = null;

  private bassFilter: BiquadFilterNode | null = null;
  private bands: BiquadFilterNode[] = [];
  private pitchWorklet: AudioWorkletNode | null = null;

  // M/S Stereo Width + Karaoke (<165Hz center bass preservation matching GroovePcmAudioProcessor)
  private msSplitter: ChannelSplitterNode | null = null;
  private midSumGainL: GainNode | null = null;
  private midSumGainR: GainNode | null = null;
  private sideSumGainL: GainNode | null = null;
  private sideSumGainR: GainNode | null = null;
  private midDirectGain: GainNode | null = null;
  /** Lifts the level back up after loudness normalize compresses it. */
  private makeupGain: GainNode | null = null;
  /** Spatial orbit: a slow sine wave on the audio thread swings the sound around (keeps going when the window is hidden). */
  private orbitLfo: OscillatorNode | null = null;
  private orbitDepth: GainNode | null = null;
  private midBassFilter: BiquadFilterNode | null = null;
  private midBassGain: GainNode | null = null;
  private sideLevelGain: GainNode | null = null;
  private sideInvertGain: GainNode | null = null;
  private msMerger: ChannelMergerNode | null = null;

  private dryGain: GainNode | null = null;
  private wetGain: GainNode | null = null;
  private convolver: ConvolverNode | null = null;
  private compressor: DynamicsCompressorNode | null = null;
  private panner: StereoPannerNode | null = null;
  private analyser: AnalyserNode | null = null;
  private masterGain: GainNode | null = null;

  private ambientSource: AudioBufferSourceNode | null = null;
  private ambientGain: GainNode | null = null;
  private ambientFilter: BiquadFilterNode | null = null;
  private activeSoundscape: AmbientSoundscape = 'OFF';

  private orbitRateHz = 0.16;
  private currentReverb: ReverbPreset = 'NONE';
  private fftArray = new Uint8Array(128);
  private timeArray = new Uint8Array(256);

  private userVolume = 0.85;
  private sleepFadeMult = 1.0;

  attachDecks(
    deckA: HTMLAudioElement,
    deckB: HTMLAudioElement | null,
    fx: AudioFxSettings
  ): void {
    if (this.ctx) return;
    const AudioCtx = window.AudioContext || (window as any).webkitAudioContext;
    const ctx = new AudioCtx();
    this.ctx = ctx;

    // Keep element volumes at unity so masterGain handles linear volume + sleep fade without v^2 squaring!
    deckA.volume = 1.0;
    if (deckB) deckB.volume = 1.0;

    this.deckGainA = ctx.createGain();
    this.deckGainA.gain.value = 1.0;
    this.deckGainB = ctx.createGain();
    this.deckGainB.gain.value = 0.0;
    this.preFxBus = ctx.createGain();

    this.sourceA = ctx.createMediaElementSource(deckA);
    const deckChain = (id: 'A' | 'B', src: AudioNode, out: AudioNode) => {
      const bass = ctx.createBiquadFilter();
      bass.type = 'lowshelf';
      bass.frequency.value = 190;
      const cut = ctx.createBiquadFilter();
      cut.type = 'highpass';
      cut.frequency.value = 10;
      cut.Q.value = 0.5;
      src.connect(bass);
      bass.connect(cut);
      cut.connect(out);
      this.deckBass[id] = bass;
      this.deckCut[id] = cut;
    };
    deckChain('A', this.sourceA, this.deckGainA);
    this.deckGainA.connect(this.preFxBus);

    if (deckB) {
      this.sourceB = ctx.createMediaElementSource(deckB);
      deckChain('B', this.sourceB, this.deckGainB);
      this.deckGainB.connect(this.preFxBus);
    }

    this.bassFilter = ctx.createBiquadFilter();
    this.bassFilter.type = 'lowshelf';
    this.bassFilter.frequency.value = 80;

    this.bands = TEN_BAND_FREQS.map((freq, idx) => {
      const f = ctx.createBiquadFilter();
      f.type = idx === 0 ? 'lowshelf' : idx === TEN_BAND_FREQS.length - 1 ? 'highshelf' : 'peaking';
      f.frequency.value = freq;
      f.Q.value = 1.41;
      f.gain.value = 0;
      return f;
    });

    // M/S Stereo Width & Karaoke Sub-Bass Matrix
    this.msSplitter = ctx.createChannelSplitter(2);
    this.midSumGainL = ctx.createGain();
    this.midSumGainL.gain.value = 0.5;
    this.midSumGainR = ctx.createGain();
    this.midSumGainR.gain.value = 0.5;
    this.sideSumGainL = ctx.createGain();
    this.sideSumGainL.gain.value = 0.5;
    this.sideSumGainR = ctx.createGain();
    this.sideSumGainR.gain.value = -0.5;

    this.midDirectGain = ctx.createGain();
    this.midBassFilter = ctx.createBiquadFilter();
    this.midBassFilter.type = 'lowpass';
    this.midBassFilter.frequency.value = 165;
    this.midBassFilter.Q.value = 0.707;
    this.midBassGain = ctx.createGain();
    this.midBassGain.gain.value = 0;

    this.sideLevelGain = ctx.createGain();
    this.sideLevelGain.gain.value = 1.0;
    this.sideInvertGain = ctx.createGain();
    this.sideInvertGain.gain.value = -1.0;

    this.msMerger = ctx.createChannelMerger(2);

    this.dryGain = ctx.createGain();
    this.wetGain = ctx.createGain();
    this.convolver = ctx.createConvolver();

    this.compressor = ctx.createDynamicsCompressor();
    this.compressor.threshold.value = -14;
    this.compressor.knee.value = 18;
    this.compressor.ratio.value = 4;
    this.compressor.attack.value = 0.005;
    this.compressor.release.value = 0.2;

    this.panner = ctx.createStereoPanner();
    this.analyser = ctx.createAnalyser();
    this.analyser.fftSize = 2048;
    this.analyser.smoothingTimeConstant = 0.55;
    // Loud masters live near full scale: leave them room to move.
    this.analyser.minDecibels = -78;
    this.analyser.maxDecibels = -8;
    this.fftArray = new Uint8Array(this.analyser.frequencyBinCount);
    this.timeArray = new Uint8Array(this.analyser.fftSize);

    this.masterGain = ctx.createGain();
    this.masterGain.gain.value = this.userVolume * this.sleepFadeMult;

    // Chain: preFxBus -> bass -> 10-band EQ -> M/S matrix -> Reverb -> Compressor -> Panner -> Analyser -> Master -> Dest
    let head: AudioNode = this.preFxBus;
    head.connect(this.bassFilter);
    head = this.bassFilter;
    for (const band of this.bands) {
      head.connect(band);
      head = band;
    }

    const connectTail = (eqOut: AudioNode, msIn: AudioNode) => {
      eqOut.connect(msIn);
    };
    connectTail(head, this.msSplitter);

    // Load AudioWorklet Pitch Shifter asynchronously without interrupting audio startup
    const preMsNode = head;
    if (ctx.audioWorklet) {
      const blobUrl = URL.createObjectURL(new Blob([PITCH_WORKLET_CODE], { type: 'application/javascript' }));
      ctx.audioWorklet
        .addModule(blobUrl)
        .then(() => {
          URL.revokeObjectURL(blobUrl);
          if (!this.ctx || !this.msSplitter) return;
          const worklet = new AudioWorkletNode(this.ctx, 'groove-pitch-shifter', {
            numberOfInputs: 1,
            numberOfOutputs: 1,
            outputChannelCount: [2],
          });
          this.pitchWorklet = worklet;
          const pParam = (worklet.parameters as any).get('pitch');
          if (pParam) pParam.value = fx.eqEnabled ? fx.playbackPitch || 1.0 : 1.0;
          try {
            preMsNode.disconnect(this.msSplitter);
            preMsNode.connect(worklet);
            worklet.connect(this.msSplitter);
          } catch {
            // Retain direct route if disconnect fails
          }
        })
        .catch(() => URL.revokeObjectURL(blobUrl));
    }

    // M/S decomposition
    this.msSplitter.connect(this.midSumGainL, 0);
    this.msSplitter.connect(this.midSumGainR, 1);
    this.msSplitter.connect(this.sideSumGainL, 0);
    this.msSplitter.connect(this.sideSumGainR, 1);

    // Mid path -> direct OR 165Hz low-pass for Karaoke
    this.midSumGainL.connect(this.midDirectGain);
    this.midSumGainR.connect(this.midDirectGain);
    this.midSumGainL.connect(this.midBassFilter);
    this.midSumGainR.connect(this.midBassFilter);
    this.midBassFilter.connect(this.midBassGain);

    // Side path -> width scaled -> split to +S (L) and -S (R)
    this.sideSumGainL.connect(this.sideLevelGain);
    this.sideSumGainR.connect(this.sideLevelGain);
    this.sideLevelGain.connect(this.sideInvertGain);

    // Reconstruct Stereo L = M + S, R = M - S
    this.midDirectGain.connect(this.msMerger, 0, 0);
    this.midDirectGain.connect(this.msMerger, 0, 1);
    this.midBassGain.connect(this.msMerger, 0, 0);
    this.midBassGain.connect(this.msMerger, 0, 1);
    this.sideLevelGain.connect(this.msMerger, 0, 0);
    this.sideInvertGain.connect(this.msMerger, 0, 1);

    this.msMerger.connect(this.dryGain);
    this.msMerger.connect(this.convolver);
    this.convolver.connect(this.wetGain);
    this.dryGain.connect(this.compressor);
    this.wetGain.connect(this.compressor);
    this.makeupGain = ctx.createGain();
    this.makeupGain.gain.value = 1;
    this.compressor.connect(this.makeupGain);
    this.makeupGain.connect(this.panner);
    this.panner.connect(this.analyser);
    this.analyser.connect(this.masterGain);
    this.transport = ctx.createGain();
    this.masterGain.connect(this.transport);
    this.transport.connect(ctx.destination);

    // Ambient Noise channel
    this.ambientFilter = ctx.createBiquadFilter();
    this.ambientGain = ctx.createGain();
    this.ambientGain.gain.value = 0;
    this.ambientFilter.connect(this.ambientGain);
    this.ambientGain.connect(this.masterGain);

    this.applySettings(fx, deckA, deckB);
  }

  async resumeContext(): Promise<void> {
    if (this.ctx && this.ctx.state === 'suspended') {
      await this.ctx.resume();
    }
  }

  /** Nothing is playing: stop working through silence. Any deck that starts wakes it again. */
  async rest(): Promise<void> {
    if (this.ctx?.state === 'running') await this.ctx.suspend();
  }

  setVolume(vol: number): void {
    this.userVolume = Math.max(0, Math.min(1, vol));
    this.syncMasterGain();
  }

  setSleepFadeMultiplier(mult: number): void {
    this.sleepFadeMult = Math.max(0, Math.min(1, mult));
    this.syncMasterGain();
  }

  private syncMasterGain(): void {
    if (this.masterGain && this.ctx) {
      this.masterGain.gain.setTargetAtTime(
        this.userVolume * this.sleepFadeMult,
        this.ctx.currentTime,
        0.04
      );
    }
  }

  /**
   * Equal-power crossfade mix between Deck A (active=0) and Deck B (active=1), frac in 0..1 towards target.
   */
  setDeckMix(deckAGain: number, deckBGain: number): void {
    if (!this.ctx || !this.deckGainA || !this.deckGainB) return;
    const now = this.ctx.currentTime;
    this.deckGainA.gain.setTargetAtTime(Math.max(0, Math.min(1, deckAGain)), now, 0.02);
    this.deckGainB.gain.setTargetAtTime(Math.max(0, Math.min(1, deckBGain)), now, 0.02);
  }

  /** One deck's place in a hand-over: level, bass shelf (dB) and high-pass corner (Hz). */
  setDeck(id: 'A' | 'B', m: { gain: number; bass: number; cut: number }): void {
    if (!this.ctx) return;
    const now = this.ctx.currentTime;
    (id === 'A' ? this.deckGainA : this.deckGainB)?.gain.setTargetAtTime(Math.max(0, Math.min(1, m.gain)), now, 0.012);
    this.deckBass[id]?.gain.setTargetAtTime(m.bass, now, 0.02);
    this.deckCut[id]?.frequency.setTargetAtTime(Math.max(10, m.cut), now, 0.03);
  }

  /** Fades the whole output in or out over `ms` (play and pause). */
  fadeTransport(to: 0 | 1, ms: number): void {
    if (!this.ctx || !this.transport) return;
    const g = this.transport.gain;
    const now = this.ctx.currentTime;
    g.cancelScheduledValues(now);
    g.setValueAtTime(g.value, now);
    g.linearRampToValueAtTime(to, now + ms / 1000);
  }

  applySettings(
    fx: AudioFxSettings,
    deckA?: HTMLAudioElement | null,
    deckB?: HTMLAudioElement | null
  ): void {
    const rate = Math.max(0.5, Math.min(2.0, fx.playbackSpeed || 1));
    for (const el of [deckA, deckB]) {
      if (!el) continue;
      el.volume = 1.0;
      el.playbackRate = rate;
      // Preserve pitch on speed changes so pitchWorklet owns pitch independently!
      el.preservesPitch = true;
    }

    if (!this.ctx) return;
    const now = this.ctx.currentTime;
    const active = fx.eqEnabled;

    // 1. 10-band EQ + Bass Boost
    this.bands.forEach((b, i) => {
      // The equaliser is gone from Groove; only the Slowed and Nightcore moods still shape the sound.
      const mood = Math.abs((fx.playbackSpeed || 1) - 1) > 0.03 || Math.abs((fx.playbackPitch || 1) - 1) > 0.03;
      const db = active && mood ? Math.max(-12, Math.min(12, fx.tenBandEq?.[i] ?? 0)) : 0;
      b.gain.setTargetAtTime(db, now, 0.04);
    });
    if (this.bassFilter) {
      const bassDb = active ? (fx.bassBoostPercent / 100) * 10 : 0;
      this.bassFilter.gain.setTargetAtTime(bassDb, now, 0.04);
    }

    // 2. Pitch Shifter AudioWorklet
    if (this.pitchWorklet) {
      const pParam = (this.pitchWorklet.parameters as any).get('pitch');
      if (pParam) {
        pParam.value = active ? Math.max(0.75, Math.min(1.5, fx.playbackPitch || 1.0)) : 1.0;
      }
    }

    // 3. M/S Karaoke + Stereo Width (preserving <165Hz center bass when Karaoke active)
    if (this.midDirectGain && this.midBassGain && this.sideLevelGain) {
      const karaoke = active && fx.vocalReduceEnabled;
      const width = active ? Math.max(0.5, Math.min(1.8, fx.stereoWidth ?? 1.0)) : 1.0;
      this.midDirectGain.gain.setTargetAtTime(karaoke ? 0 : 1, now, 0.04);
      this.midBassGain.gain.setTargetAtTime(karaoke ? 1 : 0, now, 0.04);
      this.sideLevelGain.gain.setTargetAtTime(karaoke ? 1.18 : width, now, 0.04);
    }

    // 4. Compressor / Loudness
    if (this.compressor) {
      const norm = active && fx.loudnessNormalize;
      // With nothing switched on the song passes through untouched. Something that makes it louder (bass,
      // the vocal remover, reverb, widening) gets a soft ceiling so it can't crackle.
      const louder = active && (fx.bassBoostPercent > 0 || fx.vocalReduceEnabled || fx.reverbPreset !== 'NONE' || (fx.stereoWidth ?? 1) > 1.05);
      this.compressor.threshold.setTargetAtTime(norm ? -24 : louder ? -4 : 0, now, 0.05);
      this.compressor.ratio.setTargetAtTime(norm ? 8 : louder ? 12 : 1, now, 0.05);
      this.compressor.knee.setTargetAtTime(norm ? 12 : louder ? 5 : 0, now, 0.05);
      // Quiet and loud songs both land near the same level: compress, then lift back up (+5 dB).
      this.makeupGain?.gain.setTargetAtTime(norm ? 1.78 : 1, now, 0.08);
    }

    // 5. Reverb (incl. MEDIUM_HALL "Studio")
    const reverbTarget: ReverbPreset = active ? fx.reverbPreset : 'NONE';
    if (this.convolver && this.dryGain && this.wetGain) {
      if (reverbTarget !== this.currentReverb) {
        this.currentReverb = reverbTarget;
        if (reverbTarget !== 'NONE') {
          this.convolver.buffer = this.buildImpulseResponse(reverbTarget);
        }
      }
      const wet =
        reverbTarget === 'LARGE_HALL'
          ? 0.44
          : reverbTarget === 'PLATE'
            ? 0.34
            : reverbTarget === 'MEDIUM_HALL'
              ? 0.28
              : reverbTarget === 'SMALL_ROOM'
                ? 0.2
                : 0;
      this.dryGain.gain.setTargetAtTime(1 - wet * 0.3, now, 0.05);
      this.wetGain.gain.setTargetAtTime(wet, now, 0.05);
    }

    // 6. Delta-time 8D Spatial Orbit
    this.orbitRateHz = Math.max(0.05, Math.min(0.6, fx.spatialOrbitRateHz || 0.16));
    this.updateOrbit(active && fx.spatialOrbitEnabled);

    // 7. Ambient Soundscapes (all 5 modes)
    // Ambient sounds were removed; make sure an old saved setting can't switch them on.
    this.updateAmbient('OFF', 0);
  }

  private buildImpulseResponse(preset: ReverbPreset): AudioBuffer {
    const ctx = this.ctx!;
    const duration =
      preset === 'LARGE_HALL'
        ? 2.6
        : preset === 'PLATE'
          ? 1.5
          : preset === 'MEDIUM_HALL'
            ? 1.15
            : 0.75;
    const decay =
      preset === 'LARGE_HALL'
        ? 2.2
        : preset === 'PLATE'
          ? 3.0
          : preset === 'MEDIUM_HALL'
            ? 2.7
            : 3.6;
    const rate = ctx.sampleRate;
    const len = Math.floor(rate * duration);
    const buf = ctx.createBuffer(2, len, rate);
    for (let c = 0; c < 2; c++) {
      const ch = buf.getChannelData(c);
      for (let i = 0; i < len; i++) {
        ch[i] = (Math.random() * 2 - 1) * Math.pow(1 - i / len, decay);
      }
    }
    return buf;
  }

  private updateOrbit(enabled: boolean): void {
    if (!this.ctx || !this.panner) return;
    const now = this.ctx.currentTime;
    if (!enabled) {
      if (this.orbitLfo) {
        this.orbitDepth?.gain.setTargetAtTime(0, now, 0.08);
        const lfo = this.orbitLfo;
        const depth = this.orbitDepth;
        this.orbitLfo = null;
        this.orbitDepth = null;
        setTimeout(() => {
          try {
            lfo.stop();
            lfo.disconnect();
            depth?.disconnect();
          } catch {
            // already stopped
          }
        }, 400);
      }
      this.panner.pan.setTargetAtTime(0, now, 0.08);
      return;
    }
    if (this.orbitLfo) {
      this.orbitLfo.frequency.setTargetAtTime(this.orbitRateHz, now, 0.1);
      return;
    }
    this.panner.pan.setValueAtTime(0, now);
    const lfo = this.ctx.createOscillator();
    lfo.type = 'sine';
    lfo.frequency.value = this.orbitRateHz;
    const depth = this.ctx.createGain();
    depth.gain.value = 0;
    depth.gain.setTargetAtTime(0.85, now, 0.3);
    lfo.connect(depth);
    depth.connect(this.panner.pan);
    lfo.start();
    this.orbitLfo = lfo;
    this.orbitDepth = depth;
  }

  private updateAmbient(mode: AmbientSoundscape, volume: number): void {
    if (!this.ctx || !this.ambientGain || !this.ambientFilter) return;
    const now = this.ctx.currentTime;
    if (mode === 'OFF') {
      this.ambientGain.gain.setTargetAtTime(0, now, 0.12);
      if (this.ambientSource) {
        try {
          this.ambientSource.stop(now + 0.18);
        } catch {
          // ignore
        }
        this.ambientSource = null;
      }
      this.activeSoundscape = 'OFF';
      return;
    }

    if (mode !== this.activeSoundscape || !this.ambientSource) {
      if (this.ambientSource) {
        try {
          this.ambientSource.stop();
        } catch {
          // ignore
        }
      }
      this.activeSoundscape = mode;
      const rate = this.ctx.sampleRate;
      const len = rate * 4;
      const buf = this.ctx.createBuffer(2, len, rate);
      for (let c = 0; c < 2; c++) {
        const ch = buf.getChannelData(c);
        let lastOut = 0;
        for (let i = 0; i < len; i++) {
          const white = Math.random() * 2 - 1;
          lastOut = (lastOut + 0.02 * white) / 1.02;
          let sample = lastOut * 2.8;
          if (mode === 'VINYL_CRACKLE' && Math.random() < 0.00075) {
            sample += (Math.random() * 2 - 1) * 0.55;
          } else if (mode === 'TAPE_HISS') {
            sample = lastOut * 1.4 + white * 0.12;
          }
          ch[i] = Math.max(-1, Math.min(1, sample));
        }
      }
      if (mode === 'BROWN_NOISE') {
        this.ambientFilter.type = 'lowpass';
        this.ambientFilter.frequency.value = 320;
      } else if (mode === 'MIDNIGHT_RAIN') {
        this.ambientFilter.type = 'bandpass';
        this.ambientFilter.frequency.value = 1400;
      } else if (mode === 'TAPE_HISS') {
        this.ambientFilter.type = 'bandpass';
        this.ambientFilter.frequency.value = 2600;
      } else {
        this.ambientFilter.type = 'highpass';
        this.ambientFilter.frequency.value = 850;
      }
      const src = this.ctx.createBufferSource();
      src.buffer = buf;
      src.loop = true;
      src.connect(this.ambientFilter);
      src.start();
      this.ambientSource = src;
    }

    this.ambientGain.gain.setTargetAtTime(Math.max(0, Math.min(0.45, volume * 0.45)), now, 0.08);
  }

  /** Spectrum 0..1 in log-spaced bands from 35 Hz to 13 kHz, so bass gets as much room as treble. */
  getFftBands(count = 46): number[] {
    if (!this.analyser || !this.ctx) return new Array(count).fill(0);
    if (this.fftArray.length !== this.analyser.frequencyBinCount) this.fftArray = new Uint8Array(this.analyser.frequencyBinCount);
    this.analyser.getByteFrequencyData(this.fftArray);
    const perBin = this.ctx.sampleRate / this.analyser.fftSize;
    const out: number[] = [];
    for (let i = 0; i < count; i++) {
      const a = Math.floor((35 * Math.pow(13000 / 35, i / count)) / perBin);
      const b = Math.max(a + 1, Math.floor((35 * Math.pow(13000 / 35, (i + 1) / count)) / perBin));
      let m = 0;
      for (let k = a; k < b; k++) m = Math.max(m, this.fftArray[k] || 0);
      // Treble is naturally quieter; lift it so the picture is even.
      out.push(Math.min(1, Math.pow(m / 255, 1.5) * (0.82 + 0.55 * (i / count))));
    }
    return out;
  }

  getTimeDomainRms(): number {
    if (!this.analyser) return 1;
    this.analyser.getByteTimeDomainData(this.timeArray);
    let sumSq = 0;
    for (let i = 0; i < this.timeArray.length; i++) {
      const centered = (this.timeArray[i] - 128) / 128;
      sumSq += centered * centered;
    }
    return Math.sqrt(sumSq / this.timeArray.length);
  }

  dispose(): void {
    try {
      this.orbitLfo?.stop();
      this.ambientSource?.stop();
      void this.ctx?.close();
    } catch {
      // ignore
    }
  }
}
