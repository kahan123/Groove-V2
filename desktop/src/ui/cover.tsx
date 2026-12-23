import React, { useMemo } from 'react';

const cx = (...c: (string | false | null | undefined)[]) => c.filter(Boolean).join(' ');

/*
 * Porcelain playlist covers. A cover is a tiny recipe, "groove-cover:<motif>:<tone>:<seed>", saved
 * as the playlist's artwork and drawn the same way on Windows and Android: a glazed ground with a
 * motif painted in one tone, like hand-painted porcelain.
 */

export const isGrooveCover = (url?: string | null): url is string => !!url && url.startsWith('groove-cover:');

export const COVER_TONES: Record<string, { ground: string; paint: string; wash: string }> = {
  rose: { ground: '#F6EFEA', paint: '#B4232C', wash: '#EBC3BE' },
  ember: { ground: '#F6ECE3', paint: '#C2410C', wash: '#F0C9A6' },
  gold: { ground: '#F6F0E2', paint: '#9A5B07', wash: '#E8D29A' },
  sage: { ground: '#EEF1EA', paint: '#3F6045', wash: '#BFD0B6' },
  sea: { ground: '#ECF1F3', paint: '#1F4E6B', wash: '#AFC9D8' },
  dusk: { ground: '#F0ECF2', paint: '#57367A', wash: '#D0BEDF' },
  ink: { ground: '#F3F1EE', paint: '#1F1D1B', wash: '#C4BEB6' },
};

export function parseCover(recipe: string) {
  const [, motif = 'rings', tone = 'rose', seedRaw = '1'] = recipe.split(':');
  return { motif, tone: COVER_TONES[tone] ? tone : 'rose', seed: Number.parseInt(seedRaw, 10) || 1 };
}

/** Same generator as Android's PorcelainCover. */
export function rng(seed: number) {
  let a = seed >>> 0 || 1;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

function motifShapes(motif: string, r: () => number, paint: string, wash: string): React.ReactNode[] {
  const s: React.ReactNode[] = [];
  const stroke = { stroke: paint, fill: 'none', strokeLinecap: 'round' as const, strokeLinejoin: 'round' as const };
  switch (motif) {
    case 'waves': {
      // Seigaiha: rows of overlapping scallops.
      const rad = 9 + r() * 4;
      for (let row = 0; row * rad * 0.9 < 120; row++) {
        const y = 100 - row * rad * 0.9;
        const off = row % 2 ? rad : 0;
        for (let x = -rad + off; x < 112; x += rad * 2) {
          for (let k = 0; k < 3; k++) s.push(<path key={`w${row}-${x}-${k}`} d={`M ${x - rad + k * 3} ${y} A ${rad - k * 3} ${rad - k * 3} 0 0 1 ${x + rad - k * 3} ${y}`} {...stroke} strokeWidth={1.2} fill={k === 0 ? wash : 'none'} />);
        }
      }
      break;
    }
    case 'sun': {
      const cx = 50 + (r() - 0.5) * 16;
      const cy = 56 + (r() - 0.5) * 16;
      const rays = 16 + Math.floor(r() * 10);
      for (let i = 0; i < rays; i++) {
        const a = (i / rays) * Math.PI * 2;
        s.push(<line key={`r${i}`} x1={cx + Math.cos(a) * 22} y1={cy + Math.sin(a) * 22} x2={cx + Math.cos(a) * (32 + (i % 2) * 8)} y2={cy + Math.sin(a) * (32 + (i % 2) * 8)} {...stroke} strokeWidth={1.6} />);
      }
      s.push(<circle key="c" cx={cx} cy={cy} r={18} fill={wash} stroke={paint} strokeWidth={1.6} />, <circle key="c2" cx={cx} cy={cy} r={11} {...stroke} strokeWidth={1.2} />);
      break;
    }
    case 'moon': {
      const cx = 46 + r() * 12;
      s.push(<circle key="m" cx={cx} cy={44} r={22} fill={paint} />, <circle key="m2" cx={cx + 9} cy={38} r={20} fill="var(--cover-ground)" />);
      for (let i = 0; i < 14; i++) s.push(<circle key={`s${i}`} cx={r() * 100} cy={60 + r() * 38} r={0.6 + r() * 1.3} fill={paint} opacity={0.5 + r() * 0.5} />);
      for (let i = 0; i < 3; i++) s.push(<path key={`h${i}`} d={`M 0 ${82 + i * 6} Q 50 ${74 + i * 6 + r() * 6} 100 ${82 + i * 6}`} {...stroke} strokeWidth={1} opacity={0.7} />);
      break;
    }
    case 'rain': {
      const n = 46 + Math.floor(r() * 20);
      for (let i = 0; i < n; i++) {
        const x = r() * 110 - 5;
        const y = r() * 100;
        const len = 6 + r() * 10;
        s.push(<line key={`d${i}`} x1={x} y1={y} x2={x - len * 0.3} y2={y + len} {...stroke} strokeWidth={1.1} opacity={0.45 + r() * 0.55} />);
      }
      for (let i = 0; i < 4; i++) s.push(<ellipse key={`p${i}`} cx={15 + r() * 70} cy={86 + r() * 10} rx={6 + i * 3} ry={1.6 + i * 0.6} {...stroke} strokeWidth={0.9} />);
      break;
    }
    case 'stars': {
      const n = 10 + Math.floor(r() * 8);
      for (let i = 0; i < n; i++) {
        const x = 8 + r() * 84;
        const y = 8 + r() * 84;
        const k = 2.5 + r() * 6;
        s.push(<path key={`st${i}`} d={`M ${x} ${y - k} Q ${x} ${y} ${x + k} ${y} Q ${x} ${y} ${x} ${y + k} Q ${x} ${y} ${x - k} ${y} Q ${x} ${y} ${x} ${y - k} Z`} fill={i % 3 ? paint : wash} stroke={paint} strokeWidth={0.6} />);
      }
      break;
    }
    case 'petals': {
      const cx = 50;
      const cy = 52;
      const n = 6 + Math.floor(r() * 5);
      for (let ring = 0; ring < 2; ring++) {
        for (let i = 0; i < n; i++) {
          const a = (i / n) * 360 + ring * (180 / n);
          const len = ring ? 22 : 34;
          s.push(<ellipse key={`pt${ring}-${i}`} cx={cx} cy={cy - len / 2 - 4} rx={len / 4} ry={len / 2} transform={`rotate(${a} ${cx} ${cy})`} fill={ring ? paint : wash} stroke={paint} strokeWidth={1.1} opacity={ring ? 0.85 : 1} />);
        }
      }
      s.push(<circle key="ctr" cx={cx} cy={cy} r={5} fill="var(--cover-ground)" stroke={paint} strokeWidth={1.2} />);
      break;
    }
    case 'hills': {
      for (let i = 0; i < 6; i++) {
        const y = 40 + i * 11;
        const a = 8 + r() * 10;
        s.push(<path key={`hl${i}`} d={`M -5 ${y} C 25 ${y - a}, 45 ${y + a}, 70 ${y - a / 2} S 105 ${y}, 105 ${y} L 105 105 L -5 105 Z`} fill={i % 2 ? wash : 'var(--cover-ground)'} stroke={paint} strokeWidth={1.2} />);
      }
      s.push(<circle key="sun" cx={70 + r() * 15} cy={24} r={8} fill={paint} />);
      break;
    }
    case 'grid': {
      const step = 12 + Math.floor(r() * 5);
      for (let y = step / 2; y < 104; y += step) {
        for (let x = step / 2; x < 104; x += step) {
          const k = step * 0.36;
          s.push(<path key={`g${x}-${y}`} d={`M ${x} ${y - k} L ${x + k} ${y} L ${x} ${y + k} L ${x - k} ${y} Z`} fill={(x + y) % (step * 2) < step ? wash : 'none'} stroke={paint} strokeWidth={1} />);
        }
      }
      break;
    }
    case 'flame': {
      for (let i = 0; i < 5; i++) {
        const x = 18 + i * 16 + (r() - 0.5) * 6;
        const h = 30 + r() * 34;
        s.push(<path key={`f${i}`} d={`M ${x} 92 C ${x - 12} ${92 - h * 0.4}, ${x - 4} ${92 - h * 0.7}, ${x} ${92 - h} C ${x + 6} ${92 - h * 0.65}, ${x + 12} ${92 - h * 0.4}, ${x} 92 Z`} fill={i % 2 ? paint : wash} stroke={paint} strokeWidth={1.2} />);
      }
      break;
    }
    default: {
      // rings
      const cx = 35 + r() * 30;
      const cy = 35 + r() * 30;
      for (let i = 0; i < 9; i++) s.push(<circle key={`rg${i}`} cx={cx} cy={cy} r={6 + i * 7} {...stroke} strokeWidth={i % 3 === 0 ? 2.2 : 1} fill={i === 0 ? paint : 'none'} />);
    }
  }
  return s;
}

export function PorcelainCover({ recipe, className = '', radius = 14 }: { recipe: string; className?: string; radius?: number }) {
  const { motif, tone, seed } = parseCover(recipe);
  const t = COVER_TONES[tone];
  const shapes = useMemo(() => motifShapes(motif, rng(seed), t.paint, t.wash), [motif, seed, t.paint, t.wash]);
  return (
    <div className={cx('relative flex-none overflow-hidden', className)} style={{ borderRadius: radius, background: t.ground, ['--cover-ground' as string]: t.ground }}>
      <svg viewBox="0 0 100 100" preserveAspectRatio="xMidYMid slice" className="absolute inset-0 h-full w-full">
        {shapes}
        {/* Glaze: a soft highlight and a thin painted rim. */}
        <rect x="3" y="3" width="94" height="94" rx="6" fill="none" stroke={t.paint} strokeWidth="0.8" opacity="0.55" />
      </svg>
      <span className="art-tex" />
      <span className="pointer-events-none absolute inset-0" style={{ background: 'radial-gradient(120% 90% at 22% 12%, rgba(255,255,255,.55), transparent 55%)' }} />
    </div>
  );
}
