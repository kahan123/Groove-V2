/*
 * Pictures to share: your year, your music personality. Drawn at phone-story size (1080 x 1920) in the
 * colours of a cover, with the same water standing in them as the app has.
 */
import { paletteFor } from '../engine/palette';
import { bridge } from '../engine/useEngine';

export const WIDE = 1080;
export const TALL = 1920;
type Rgb = [number, number, number];
const css = (c: Rgb, a = 1) => `rgba(${c.map((v) => Math.round(v)).join(',')},${a})`;
const mix = (a: Rgb, b: Rgb, k: number): Rgb => [0, 1, 2].map((i) => a[i] + (b[i] - a[i]) * k) as Rgb;

/** A picture the canvas may read back (covers come through the app, not straight from the web). */
export async function loadArt(url?: string | null): Promise<HTMLImageElement | null> {
  if (!url || url.startsWith('groove-cover:')) return null;
  try {
    const src = /^https:/.test(url) ? await bridge().music.fetchArtworkDataUrl(url) : url;
    if (!src) return null;
    const img = new Image();
    img.crossOrigin = 'anonymous';
    img.src = src;
    await img.decode();
    return img;
  } catch {
    return null;
  }
}

/** The main colour of a cover, bright enough to see on black. */
async function colourOf(url?: string | null): Promise<Rgb> {
  const fallback: Rgb = [92, 150, 232];
  if (!url || url.startsWith('groove-cover:')) return fallback;
  const p = await paletteFor(url).catch(() => null);
  const m = p?.accent?.match(/^#(..)(..)(..)$/);
  return m && (p?.chroma || 0) > 0.05 ? ([1, 2, 3].map((i) => parseInt(m[i], 16)) as Rgb) : fallback;
}

export class Sheet {
  readonly canvas = document.createElement('canvas');
  readonly g: CanvasRenderingContext2D;
  readonly font: string;
  constructor(readonly tone: Rgb) {
    this.canvas.width = WIDE;
    this.canvas.height = TALL;
    this.g = this.canvas.getContext('2d')!;
    this.font = getComputedStyle(document.body).fontFamily || 'sans-serif';
  }
  static async in(cover?: string | null): Promise<Sheet> {
    await document.fonts?.ready;
    return new Sheet(await colourOf(cover));
  }
  /** Black above, water below, standing at `level` (0 to 1 of the height). */
  water(level: number, seed = 1) {
    const { g, tone } = this;
    g.fillStyle = '#050607';
    g.fillRect(0, 0, WIDE, TALL);
    const glow = g.createRadialGradient(WIDE * 0.75, TALL * 0.1, 0, WIDE * 0.75, TALL * 0.1, TALL * 0.75);
    glow.addColorStop(0, css(tone, 0.26));
    glow.addColorStop(1, css(tone, 0));
    g.fillStyle = glow;
    g.fillRect(0, 0, WIDE, TALL);
    const top = TALL * (1 - level);
    const wave = (lift: number, amp: number, long: number, phase: number) => {
      g.beginPath();
      g.moveTo(0, TALL);
      for (let x = 0; x <= WIDE; x += 12) g.lineTo(x, top + lift + Math.sin(x / long + phase) * amp + Math.sin(x / (long * 0.43) + phase * 2.3) * amp * 0.35);
      g.lineTo(WIDE, TALL);
      g.closePath();
    };
    const deep = mix(tone, [4, 6, 10], 0.72);
    for (const [lift, amp, long, a] of [[-46, 30, 210, 0.35], [-14, 24, 270, 0.6], [22, 18, 330, 1]] as const) {
      wave(lift, amp, long, seed + lift);
      const f = g.createLinearGradient(0, top - 60, 0, TALL);
      f.addColorStop(0, css(mix(tone, [255, 255, 255], 0.12), a));
      f.addColorStop(0.35, css(mix(tone, deep, 0.45), a));
      f.addColorStop(1, css(deep, a));
      g.fillStyle = f;
      g.fill();
    }
    wave(22, 18, 330, seed + 22);
    g.strokeStyle = 'rgba(255,255,255,.55)';
    g.lineWidth = 3;
    g.save();
    g.beginPath();
    for (let x = 0; x <= WIDE; x += 12) g.lineTo(x, top + 22 + Math.sin(x / 330 + seed + 22) * 18 + Math.sin(x / (330 * 0.43) + (seed + 22) * 2.3) * 18 * 0.35);
    g.stroke();
    g.restore();
  }
  /** Text that never runs off the side: it shrinks, then wraps. Returns where the next line may start. */
  text(s: string, x: number, y: number, size: number, o: { weight?: number; alpha?: number; max?: number; lines?: number; lead?: number } = {}): number {
    const { g } = this;
    const max = o.max ?? WIDE - x - 90;
    const lines = o.lines ?? 2;
    g.fillStyle = `rgba(255,255,255,${o.alpha ?? 1})`;
    g.textBaseline = 'alphabetic';
    let px = size;
    let rows: string[] = [];
    for (; px > size * 0.5; px -= 4) {
      g.font = `${o.weight ?? 700} ${px}px ${this.font}`;
      rows = [];
      let row = '';
      for (const w of s.split(/\s+/)) {
        const next = row ? `${row} ${w}` : w;
        if (g.measureText(next).width <= max || !row) row = next;
        else rows.push(row), (row = w);
      }
      if (row) rows.push(row);
      if (rows.length <= lines && rows.every((r) => g.measureText(r).width <= max)) break;
    }
    if (rows.length > lines) rows = [...rows.slice(0, lines - 1), `${rows.slice(lines - 1).join(' ')}…`];
    const lead = px * (o.lead ?? 1.12);
    rows.forEach((r, i) => g.fillText(r, x, y + px + i * lead, max));
    return y + px + (rows.length - 1) * lead + px * 0.32;
  }
  art(img: HTMLImageElement | null, x: number, y: number, size: number, radius = 28) {
    const { g } = this;
    g.save();
    g.beginPath();
    g.roundRect(x, y, size, size, radius);
    if (!img) {
      g.fillStyle = css(mix(this.tone, [0, 0, 0], 0.35));
      g.fill();
    } else {
      g.shadowColor = 'rgba(0,0,0,.5)';
      g.shadowBlur = 50;
      g.shadowOffsetY = 22;
      g.fill();
      g.shadowColor = 'transparent';
      g.clip();
      const k = Math.max(size / img.width, size / img.height);
      g.drawImage(img, x + (size - img.width * k) / 2, y + (size - img.height * k) / 2, img.width * k, img.height * k);
    }
    g.restore();
  }
  sign(note: string) {
    this.text('Groove', 90, TALL - 170, 46, { weight: 800 });
    this.text(note, 90, TALL - 112, 32, { weight: 500, alpha: 0.72, lines: 1 });
  }
  url = () => this.canvas.toDataURL('image/png');
}

/** Saves a picture (a file on the PC, the gallery on a phone). */
export const keepPicture = (sheet: Sheet, name: string) => bridge().music.savePosterPng(sheet.url(), name);
