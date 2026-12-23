/* The five covers, painted in code: a bay at night, lanterns, a road, a greenhouse and an ember. */
const S = 640;
type G = CanvasRenderingContext2D;
const rnd = (seed: number) => () => ((seed = (seed * 16807) % 2147483647) / 2147483647);

function fill(g: G, stops: [number, string][], x0 = 0, y0 = 0, x1 = 0, y1 = S) {
  const l = g.createLinearGradient(x0, y0, x1, y1);
  stops.forEach(([k, c]) => l.addColorStop(k, c));
  g.fillStyle = l;
  g.fillRect(0, 0, S, S);
}
function glow(g: G, x: number, y: number, r: number, c: string, a = 1) {
  const l = g.createRadialGradient(x, y, 0, x, y, r);
  l.addColorStop(0, c);
  l.addColorStop(1, 'transparent');
  g.globalAlpha = a;
  g.fillStyle = l;
  g.fillRect(x - r, y - r, r * 2, r * 2);
  g.globalAlpha = 1;
}

const PAINT: ((g: G) => void)[] = [
  (g) => {
    fill(g, [[0, '#08123a'], [0.38, '#1c4d8f'], [0.52, '#6fc3cf'], [0.53, '#123b66'], [1, '#03101f']]);
    glow(g, 430, 190, 330, '#bfeef0', 0.55);
    g.fillStyle = '#f3fbf4';
    g.beginPath();
    g.arc(430, 190, 64, 0, 7);
    g.fill();
    const r = rnd(9);
    for (let i = 0; i < 60; i++) {
      const y = 342 + Math.pow(i / 60, 1.5) * 290;
      const w = (30 + r() * 130) * (0.4 + i / 34);
      g.fillStyle = `rgba(214,247,240,${0.5 * (1 - i / 74)})`;
      g.beginPath();
      g.ellipse(430 + (r() - 0.5) * (30 + i * 3.4), y, w / 2, 1.2 + i * 0.07, 0, 0, 7);
      g.fill();
    }
  },
  (g) => {
    fill(g, [[0, '#2a0a3c'], [0.55, '#7a1650'], [1, '#e0662f']]);
    const r = rnd(4);
    for (let i = 0; i < 26; i++) {
      const k = i / 26;
      const x = r() * S;
      const y = S * (0.95 - k * 0.85 + (r() - 0.5) * 0.14);
      const z = 14 + (1 - k) * 74;
      glow(g, x, y, z * 2.4, '#ffb35c', 0.5);
      const l = g.createLinearGradient(x, y - z, x, y + z);
      l.addColorStop(0, '#ff8f4a');
      l.addColorStop(0.6, '#ffd48a');
      l.addColorStop(1, '#fff1c9');
      g.fillStyle = l;
      g.beginPath();
      g.moveTo(x - z * 0.52, y - z * 0.6);
      g.quadraticCurveTo(x, y - z * 1.02, x + z * 0.52, y - z * 0.6);
      g.lineTo(x + z * 0.38, y + z * 0.6);
      g.quadraticCurveTo(x, y + z * 0.74, x - z * 0.38, y + z * 0.6);
      g.fill();
    }
  },
  (g) => {
    fill(g, [[0, '#0a0620'], [0.46, '#3b0f6b'], [0.5, '#ff3d6e'], [0.51, '#1a0730'], [1, '#05020c']]);
    glow(g, 320, 322, 300, '#ff5a7d', 0.75);
    g.lineCap = 'round';
    for (let i = -9; i <= 9; i++) {
      g.strokeStyle = i % 2 ? 'rgba(92,214,255,.75)' : 'rgba(255,72,110,.85)';
      g.lineWidth = 1.5;
      g.beginPath();
      g.moveTo(320, 324);
      g.lineTo(320 + i * 130, S + 20);
      g.stroke();
    }
    for (let k = 0; k < 11; k++) {
      const y = 326 + Math.pow(k / 10, 2.3) * 320;
      g.strokeStyle = `rgba(255,96,140,${0.15 + k * 0.06})`;
      g.lineWidth = 1 + k * 0.16;
      g.beginPath();
      g.moveTo(0, y);
      g.lineTo(S, y);
      g.stroke();
    }
    const sun = g.createLinearGradient(0, 130, 0, 322);
    sun.addColorStop(0, '#ffe08a');
    sun.addColorStop(1, '#ff3d6e');
    g.save();
    g.beginPath();
    g.rect(0, 0, S, 322);
    g.clip();
    g.fillStyle = sun;
    g.beginPath();
    g.arc(320, 268, 128, 0, 7);
    g.fill();
    g.fillStyle = '#2b0b52';
    for (let k = 0; k < 6; k++) g.fillRect(180, 236 + k * 15, 280, 1.5 + k * 1.6);
    g.restore();
  },
  (g) => {
    fill(g, [[0, '#d9f2c8'], [0.5, '#3f9a68'], [1, '#062b22']], 0, 0, S, S);
    const r = rnd(12);
    for (let i = 0; i < 30; i++) {
      const x = r() * S;
      const y = S * (0.32 + r() * 0.75);
      const a = -Math.PI / 2 + (r() - 0.5) * 1.8;
      const l = 120 + r() * 210;
      g.save();
      g.translate(x, y);
      g.rotate(a);
      g.fillStyle = ['rgba(9,64,46,.72)', 'rgba(38,128,82,.62)', 'rgba(150,214,122,.5)'][i % 3];
      g.beginPath();
      g.moveTo(0, 0);
      g.quadraticCurveTo(l * 0.5, -l * 0.24, l, 0);
      g.quadraticCurveTo(l * 0.5, l * 0.24, 0, 0);
      g.fill();
      g.restore();
    }
    g.strokeStyle = 'rgba(240,255,236,.62)';
    g.lineWidth = 7;
    for (const x of [128, 256, 384, 512]) {
      g.beginPath();
      g.moveTo(x, 0);
      g.lineTo(x, S);
      g.stroke();
    }
    g.beginPath();
    g.moveTo(0, 214);
    g.lineTo(S, 214);
    g.moveTo(0, 428);
    g.lineTo(S, 428);
    g.stroke();
    for (let i = 0; i < 5; i++) {
      g.fillStyle = `rgba(255,255,255,${0.05 + (i % 3) * 0.05})`;
      g.fillRect(i * 128 + 4, (i % 3) * 214 + 4, 120, 206);
    }
  },
  (g) => {
    g.fillStyle = '#080303';
    g.fillRect(0, 0, S, S);
    glow(g, 330, 420, 420, '#7e1208', 0.9);
    const r = rnd(21);
    g.globalCompositeOperation = 'lighter';
    for (let i = 0; i < 240; i++) {
      const k = i / 240;
      g.strokeStyle = `rgba(${200 + r() * 55},${50 + k * 110},${20 + r() * 26},.11)`;
      g.lineWidth = 1 + r() * 5;
      g.beginPath();
      g.moveTo(330 + (r() - 0.5) * 190, 640);
      g.bezierCurveTo(330 + (r() - 0.5) * 460, 470, 230 + r() * 260, 330, 330 + Math.sin(k * 9) * 130, 90 + r() * 180);
      g.stroke();
    }
    g.globalCompositeOperation = 'source-over';
    for (let i = 0; i < 90; i++) {
      g.fillStyle = `rgba(255,${150 + r() * 90},${70 + r() * 60},${0.25 + r() * 0.7})`;
      g.beginPath();
      g.arc(120 + r() * 420, r() * 560, 0.8 + r() * 2.6, 0, 7);
      g.fill();
    }
  },
];

const done: HTMLCanvasElement[] = [];
export function cover(i: number): HTMLCanvasElement {
  if (done[i]) return done[i];
  const c = document.createElement('canvas');
  c.width = c.height = S;
  PAINT[i](c.getContext('2d')!);
  return (done[i] = c);
}
const urls: string[] = [];
export const coverUrl = (i: number) => (urls[i] ||= cover(i).toDataURL('image/jpeg', 0.9));
