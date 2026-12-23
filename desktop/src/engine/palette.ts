import { useEffect, useState } from 'react';

/*
 * The real colours of a cover, worked out in OKLab (where equal steps look equal): five clusters,
 * weighted towards colour over grey. The light uses four of them; the interface borrows one accent.
 */
export type RGB = [number, number, number]; // linear 0..1
export interface Palette {
  light: [RGB, RGB, RGB, RGB];
  accent: string;
  onAccent: string;
  /** The same colour, dark enough to read on paper. */
  accentDay: string;
  /** 0 for a black-and-white cover, 1 for a vivid one. */
  chroma: number;
}

export const SILVER: Palette = {
  light: [
    [0.62, 0.6, 0.55],
    [0.3, 0.29, 0.27],
    [0.82, 0.8, 0.74],
    [0.12, 0.12, 0.12],
  ],
  accent: '#efeee6',
  onAccent: '#0b0b0b',
  accentDay: '#141414',
  chroma: 0,
};

const toLin = (c: number) => (c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
const toSrgb = (c: number) => (c <= 0.0031308 ? 12.92 * c : 1.055 * Math.pow(c, 1 / 2.4) - 0.055);
function lab(r: number, g: number, b: number): RGB {
  const l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b);
  const m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b);
  const s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b);
  return [0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s, 1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s, 0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s];
}
function unlab(L: number, a: number, b: number): RGB {
  const l = Math.pow(L + 0.3963377774 * a + 0.2158037573 * b, 3);
  const m = Math.pow(L - 0.1055613458 * a - 0.0638541728 * b, 3);
  const s = Math.pow(L - 0.0894841775 * a - 1.291485548 * b, 3);
  const c = (v: number) => Math.max(0, Math.min(1, v));
  return [c(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s), c(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s), c(-0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s)];
}
const hex = (c: RGB) => '#' + c.map((v) => Math.round(255 * Math.max(0, Math.min(1, toSrgb(v)))).toString(16).padStart(2, '0')).join('');
const withLC = (c: RGB, L: number, C: number): RGB => {
  const h = Math.atan2(c[2], c[1]);
  return unlab(L, Math.cos(h) * C, Math.sin(h) * C);
};

/** Pure: RGBA pixels → palette. */
export function paletteOf(px: Uint8ClampedArray): Palette {
  const pts: RGB[] = [];
  for (let i = 0; i < px.length; i += 4) if (px[i + 3] > 180) pts.push(lab(toLin(px[i] / 255), toLin(px[i + 1] / 255), toLin(px[i + 2] / 255)));
  if (pts.length < 16) return SILVER;
  const sorted = [...pts].sort((a, b) => a[0] - b[0]);
  let cs = [0.08, 0.3, 0.5, 0.72, 0.94].map((q) => [...sorted[Math.floor(q * (sorted.length - 1))]] as RGB);
  // Seed one centre on the most colourful pixel, so a small bright subject isn't averaged away.
  cs[2] = [...pts.reduce((m, c) => (Math.hypot(c[1], c[2]) > Math.hypot(m[1], m[2]) ? c : m))] as RGB;
  let n = cs.map(() => 0);
  for (let it = 0; it < 9; it++) {
    const sum = cs.map(() => [0, 0, 0, 0]);
    for (const q of pts) {
      let bi = 0;
      let bd = Infinity;
      cs.forEach((c, i) => {
        const d = 0.55 * (q[0] - c[0]) ** 2 + 2.4 * ((q[1] - c[1]) ** 2 + (q[2] - c[2]) ** 2);
        if (d < bd) {
          bd = d;
          bi = i;
        }
      });
      const z = sum[bi];
      z[0] += q[0];
      z[1] += q[1];
      z[2] += q[2];
      z[3]++;
    }
    n = sum.map((z) => z[3]);
    cs = cs.map((c, i) => (sum[i][3] ? [sum[i][0] / sum[i][3], sum[i][1] / sum[i][3], sum[i][2] / sum[i][3]] : c) as RGB);
  }
  const C = (c: RGB) => Math.hypot(c[1], c[2]);
  const score = (c: RGB, i: number) => C(c) * (0.35 + Math.sqrt(n[i] / pts.length)) * (1 - Math.abs(c[0] - 0.62) * 0.7);
  const rank = cs.map((_, i) => i).filter((i) => n[i] > pts.length * 0.004).sort((a, b) => score(cs[b], b) - score(cs[a], a));
  const main = cs[rank[0]];
  const chroma = Math.min(1, C(main) / 0.14);
  if (C(main) < 0.022) return SILVER;
  // The second light is the colour that differs most from the first, not merely the next most common.
  const second = rank.slice(1).sort((a, b) => {
    const far = (i: number) => Math.hypot(cs[i][1] - main[1], cs[i][2] - main[2]) * (0.3 + Math.sqrt(n[i] / pts.length));
    return far(b) - far(a);
  })[0];
  const alt = second === undefined ? main : cs[second];
  const vivid = (c: RGB, L: number, boost: number) => withLC(c, L, Math.min(0.21, C(c) * boost + 0.012));
  return {
    light: [vivid(main, 0.66, 1.15), vivid(alt, 0.52, 1.15), vivid(main, 0.84, 0.8), vivid(alt, 0.3, 0.9)],
    accent: hex(withLC(main, 0.8, Math.min(0.15, Math.max(0.05, C(main) * 1.05)))),
    onAccent: '#0b0b0b',
    accentDay: hex(withLC(main, 0.5, Math.min(0.17, Math.max(0.06, C(main) * 1.1)))),
    chroma,
  };
}

const cache = new Map<string, Palette>();
export async function paletteFor(url?: string | null): Promise<Palette> {
  if (!url) return SILVER;
  const hit = cache.get(url);
  if (hit) return hit;
  try {
    const src = url.startsWith('https://') ? (await window.grooveDesktop.music.fetchArtworkDataUrl(url)) || url : url;
    const img = new Image();
    if (!src.startsWith('data:')) img.crossOrigin = 'anonymous';
    img.src = src;
    await img.decode();
    const c = document.createElement('canvas');
    c.width = c.height = 48;
    const x = c.getContext('2d', { willReadFrequently: true })!;
    x.drawImage(img, 0, 0, 48, 48);
    const p = paletteOf(x.getImageData(0, 0, 48, 48).data);
    cache.set(url, p);
    return p;
  } catch {
    return SILVER;
  }
}

export function usePalette(url?: string | null): Palette {
  const [p, setP] = useState<Palette>(() => (url && cache.get(url)) || SILVER);
  useEffect(() => {
    let live = true;
    void paletteFor(url).then((x) => live && setP(x));
    return () => {
      live = false;
    };
  }, [url]);
  return p;
}
