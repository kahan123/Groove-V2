import React, { useEffect, useRef, useState } from 'react';
import type { Track } from '../../electron/types';
import { PEAKS } from '../audio/analysis';
import { frame, onFrame } from '../engine/frame';
import { useSongMap } from '../engine/songMap';
import { PlayDrop } from '../water/parts';
import { Icon } from './icons';
import { Art, cx, fmtTime } from './kit';

export function MorphPlay({ playing, onClick, size = 64, kind, label, buffering }: { playing: boolean; onClick: () => void; size?: number; kind?: 'bronze' | 'mocha' | 'cream'; label?: string; buffering?: boolean; pulse?: boolean }) {
  return <PlayDrop playing={playing} onClick={onClick} size={size} label={label} buffering={buffering} clear={kind === 'cream'} />;
}

/** Heart that pops and throws a ring of particles when liked. */
export function HeartBtn({ liked, onToggle, size = 40, iconSize = 21 }: { liked: boolean; onToggle: () => void; size?: number; iconSize?: number }) {
  const [burst, setBurst] = useState(0);
  return (
    <button
      aria-label={liked ? 'Unlike' : 'Like'}
      aria-pressed={liked}
      onClick={(e) => {
        e.stopPropagation();
        if (!liked) setBurst((b) => b + 1);
        onToggle();
      }}
      className="press no-drag relative grid flex-none place-items-center rounded-full hover-row"
      style={{ width: size, height: size, color: liked ? 'var(--bronze-ink)' : 'var(--ink)' }}
    >
      <span key={burst} className={burst ? 'heart-pop' : ''}>
        <svg width={iconSize} height={iconSize} viewBox="0 0 24 24" className="i" style={{ fill: liked ? 'currentColor' : 'none' }}>
          <path d="M12 20.5 4.6 13.2A5 5 0 0 1 12 6.6a5 5 0 0 1 7.4 6.6z" />
        </svg>
      </span>
      {burst > 0 &&
        Array.from({ length: 8 }).map((_, i) => {
          const a = (i / 8) * Math.PI * 2;
          return (
            <span
              key={`${burst}-${i}`}
              className="burst-dot"
              style={{ background: i % 2 ? 'var(--bronze-ink)' : 'var(--mocha)', ['--dx' as any]: `${Math.cos(a) * 22}px`, ['--dy' as any]: `${Math.sin(a) * 22}px` }}
            />
          );
        })}
    </button>
  );
}

export function DislikeBtn({ disliked, onToggle, size = 40 }: { disliked: boolean; onToggle: () => void; size?: number }) {
  const [n, setN] = useState(0);
  return (
    <button
      aria-label={disliked ? 'Undo dislike' : 'Dislike'}
      aria-pressed={disliked}
      onClick={(e) => {
        e.stopPropagation();
        setN((x) => x + 1);
        onToggle();
      }}
      className={cx('press no-drag grid flex-none place-items-center rounded-full', disliked ? 'mocha' : 'hover-row ink')}
      style={{ width: size, height: size }}
    >
      <span key={n} className={n ? 'crumple' : ''}>
        <Icon name="thumbDown" size={19} />
      </span>
    </button>
  );
}

/** Three slow blurred blobs in the song's colours that swell with the music (driven straight from the sound). */
export function KilnGlow({ colors, lively = 1 }: { colors: string[]; lively?: number }) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    let s = 1;
    return onFrame((f) => {
      if (document.hidden || !ref.current) return;
      const want = 1 + Math.min(0.32, (f.bass * 0.42 + f.hit * 0.16) * lively) * f.life;
      const next = s + (want - s) * 0.16;
      if (Math.abs(next - s) < 0.0004) return;
      s = next;
      ref.current.style.transform = `scale(${s.toFixed(4)})`;
    });
  }, [lively]);
  return (
    <div ref={ref} className="kiln" aria-hidden>
      {colors.slice(0, 3).map((c, i) => (
        <i key={i} style={{ background: c }} />
      ))}
    </div>
  );
}

export function CountUp({ value, duration = 1200, format = (n: number) => Math.round(n).toLocaleString() }: { value: number; duration?: number; format?: (n: number) => string }) {
  const [v, setV] = useState(0);
  useEffect(() => {
    let raf = 0;
    const start = performance.now();
    const from = 0;
    const step = (t: number) => {
      const k = Math.min(1, (t - start) / duration);
      const e = 1 - Math.pow(1 - k, 3);
      setV(from + (value - from) * e);
      if (k < 1) raf = requestAnimationFrame(step);
    };
    raf = requestAnimationFrame(step);
    return () => cancelAnimationFrame(raf);
  }, [duration, value]);
  return <>{format(v)}</>;
}

/** Behind the needle, songs that haven't been analysed yet are drawn from what was heard. */
const heard = new Map<string, Uint8Array>();
function heardFor(id: string) {
  let h = heard.get(id);
  if (!h) {
    heard.set(id, (h = new Uint8Array(PEAKS * 3)));
    if (heard.size > 40) heard.delete(heard.keys().next().value!);
  }
  return h;
}

/**
 * The song's real waveform as a seek bar: loud parts tall, quiet parts short, so you can see the drop
 * coming. Bars near the pointer lean up like iron filings to a magnet, and the ones at the needle move
 * with the sound.
 */
export function WaveSeek({ track, onSeek, height = 40, bars = 72 }: { track: Track; onSeek: (ms: number) => void; height?: number; bars?: number }) {
  const cv = useRef<HTMLCanvasElement>(null);
  const knob = useRef<HTMLSpanElement>(null);
  const map = useSongMap(track);
  const mapRef = useRef(map);
  mapRef.current = map;
  const hover = useRef<number | null>(null);
  const drag = useRef<number | null>(null);
  const [tip, setTip] = useState<number | null>(null);
  const [sec, setSec] = useState(0);
  const dur = () => frame.durationMs || track.durationMs || 0;
  useEffect(() => {
    const t = setInterval(() => setSec(Math.round(frame.positionMs / 1000)), 1000);
    return () => clearInterval(t);
  }, []);
  useEffect(() => {
    const c = cv.current!;
    const g = c.getContext('2d')!;
    const h = new Float32Array(bars).fill(0.12);
    let played = '#fff';
    let rest = '#fff';
    let colourAt = -1e9;
    let w = 0;
    let still = 0;
    const ro = new ResizeObserver(() => {
      const d = Math.min(2, devicePixelRatio || 1);
      w = c.clientWidth;
      c.width = Math.round(w * d);
      c.height = Math.round(height * d);
      g.setTransform(d, 0, 0, d, 0, 0);
      still = 0;
    });
    ro.observe(c);
    const off = onFrame((f) => {
      if (!w || document.hidden) return;
      const D = dur();
      const p = drag.current ?? (D ? Math.min(1, f.positionMs / D) : 0);
      const m = mapRef.current;
      const data = m?.peaks || heardFor(track.id);
      if (!m && f.playing && D) {
        const i = Math.min(PEAKS - 1, Math.floor((f.positionMs / D) * PEAKS)) * 3;
        [f.bass, f.mid, f.treble].forEach((v, k) => (data[i + k] = Math.max(data[i + k], Math.min(255, v * 300))));
      }
      let moved = false;
      for (let i = 0; i < bars; i++) {
        const a = Math.floor((i / bars) * PEAKS);
        const b = Math.max(a + 1, Math.floor(((i + 1) / bars) * PEAKS));
        let v = 0;
        for (let k = a; k < b; k++) v += Math.max(data[k * 3], data[k * 3 + 1] * 0.9, data[k * 3 + 2] * 0.75);
        v = v / (b - a) / 255;
        // Stretch the middle of the range: most music sits there, and that's where the shape is.
        v = Math.pow(Math.max(0, Math.min(1, (v - 0.12) / 0.8)), 1.35);
        const pos = (i + 0.5) / bars;
        const near = hover.current !== null ? Math.max(0, 1 - Math.abs(pos - hover.current) * 12) : 0;
        const live = f.playing && f.dance ? Math.max(0, 1 - Math.abs(pos - p) * 26) * (0.15 + 0.4 * f.bass) : 0;
        const want = Math.min(1, 0.12 + v * 0.8 + near * 0.22 + live);
        const d = want - h[i];
        if (Math.abs(d) > 0.003) moved = true;
        h[i] += d * (d > 0 ? 0.3 : 0.14);
      }
      if (!moved && !f.playing && drag.current === null) {
        if (++still > 3) return;
      } else still = 0;
      const now = performance.now();
      if (now - colourAt > 500) {
        colourAt = now;
        const s = getComputedStyle(c);
        played = s.getPropertyValue('--bronze-ink').trim();
        rest = s.getPropertyValue('--ink').trim();
      }
      g.clearRect(0, 0, w, height);
      const gap = bars > 100 ? 2 : 2;
      const bw = Math.max(1.5, (w - gap * (bars - 1)) / bars);
      const needle = p * w;
      for (let i = 0; i < bars; i++) {
        const x = i * (bw + gap);
        const pos = (i + 0.5) / bars;
        const near = hover.current !== null ? Math.max(0, 1 - Math.abs(pos - hover.current) * 12) : 0;
        const bh = Math.max(bw, h[i] * height);
        const y = (height - bh) / 2 - near * 3;
        g.beginPath();
        g.roundRect(x, y, bw, bh, bw / 2);
        g.globalAlpha = 0.24;
        g.fillStyle = rest;
        g.fill();
        // The bar the needle is on fills as it passes, instead of flipping.
        const k = Math.max(0, Math.min(1, (needle - x) / bw));
        if (k > 0) {
          g.save();
          g.clip();
          g.globalAlpha = 1;
          g.fillStyle = played;
          g.fillRect(x, y, bw * k, bh);
          g.restore();
        }
      }
      g.globalAlpha = 1;
      if (knob.current) knob.current.style.transform = `translate(${needle.toFixed(2)}px, 0) translate(-50%, -50%) scale(${drag.current !== null ? 1.3 : 1})`;
    });
    return () => {
      off();
      ro.disconnect();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [track.id, bars, height]);
  const frac = (ev: React.PointerEvent) => {
    const r = cv.current!.getBoundingClientRect();
    return Math.min(1, Math.max(0, (ev.clientX - r.left) / r.width));
  };
  const D = dur();
  return (
    <div
      role="slider"
      tabIndex={0}
      aria-label="Seek"
      aria-valuemin={0}
      aria-valuemax={Math.round(D / 1000)}
      aria-valuenow={sec}
      aria-valuetext={`${fmtTime(sec * 1000)} of ${fmtTime(D)}`}
      className="no-drag relative cursor-pointer touch-none"
      style={{ height }}
      onKeyDown={(ev) => {
        const by = ev.key === 'ArrowRight' ? 5000 : ev.key === 'ArrowLeft' ? -5000 : 0;
        if (!by) return;
        ev.preventDefault();
        onSeek(Math.max(0, Math.min(D, frame.positionMs + by)));
      }}
      onPointerMove={(ev) => {
        const f = frac(ev);
        hover.current = f;
        setTip(f);
        if (drag.current !== null) drag.current = f;
      }}
      onPointerLeave={() => {
        hover.current = null;
        if (drag.current === null) setTip(null);
      }}
      onPointerDown={(ev) => {
        ev.currentTarget.setPointerCapture(ev.pointerId);
        drag.current = frac(ev);
      }}
      onPointerUp={(ev) => {
        if (drag.current === null) return;
        drag.current = null;
        onSeek(frac(ev) * D);
      }}
    >
      <canvas ref={cv} className="absolute inset-0 h-full w-full" />
      <span ref={knob} className="mocha pointer-events-none absolute left-0 top-1/2 h-[14px] w-[14px] rounded-full" />
      {tip !== null && D > 0 && (
        <span className="mocha pointer-events-none absolute z-10 rounded-md px-1.5 py-0.5 text-[11.5px] font-bold tnum" style={{ left: `${tip * 100}%`, bottom: 'calc(100% + 6px)', transform: 'translateX(-50%)' }}>
          {fmtTime(tip * D)}
        </span>
      )}
    </div>
  );
}

/** The clock, painted from the sound without re-rendering anything around it. */
export function Clock({ remaining = false, className = '' }: { remaining?: boolean; className?: string }) {
  const ref = useRef<HTMLSpanElement>(null);
  useEffect(() => {
    let last = '';
    return onFrame((f) => {
      const s = remaining ? `−${fmtTime(Math.max(0, f.durationMs - f.positionMs))}` : fmtTime(f.positionMs);
      if (s !== last && ref.current) ref.current.textContent = last = s;
    });
  }, [remaining]);
  return <span ref={ref} className={cx('tnum', className)} />;
}

/** The live spectrum as bars, painted straight from the sound. */
export function Spectrum({ height = 78 }: { height?: number }) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const kids = Array.from(ref.current!.children) as HTMLElement[];
    return onFrame((f) => {
      if (document.hidden) return;
      kids.forEach((k, i) => {
        k.style.transform = `scaleY(${Math.max(0.05, f.bands[i]).toFixed(3)})`;
        k.style.opacity = String(0.25 + 0.7 * f.life);
      });
    });
  }, []);
  return (
    <div ref={ref} className="flex w-full items-end gap-[3px]" style={{ height }} aria-hidden>
      {Array.from({ length: 46 }).map((_, i) => (
        <span key={i} className="h-full flex-1 origin-bottom rounded-full" style={{ background: 'linear-gradient(180deg, var(--bronze-ink), var(--bronze))' }} />
      ))}
    </div>
  );
}

/** A record with the cover as its label, slid out of the sleeve; the tonearm swings on while it plays. */
export function Vinyl({ url, seed, playing, size = 360 }: { url?: string | null; seed: string; playing: boolean; size?: number }) {
  return (
    <div className="relative flex-none" style={{ width: size * 1.18, height: size }}>
      <Art url={url} seed={seed} radius={18} className="absolute satin" style={{ width: size * 0.92, height: size * 0.92, top: size * 0.04, left: 0, transform: 'rotate(-5deg)', opacity: 0.6 }} />
      <div
        className="absolute rounded-full"
        style={{
          width: size,
          height: size,
          left: size * 0.18,
          top: 0,
          background: 'repeating-radial-gradient(circle, #0c0c0c 0 2px, #151515 2px 3.4px), #0c0c0c',
          boxShadow: '0 30px 60px -30px rgba(0,0,0,.9), inset 0 0 0 1px rgba(255,255,255,.05)',
          animation: 'vinylSpin 1.8s linear infinite',
          animationPlayState: playing ? 'running' : 'paused',
        }}
      >
        <div className="absolute inset-0 rounded-full" style={{ background: 'conic-gradient(from 30deg, transparent 0 10%, rgba(255,255,255,.08) 14%, transparent 20% 60%, rgba(255,255,255,.06) 64%, transparent 70%)' }} />
        <Art url={url} seed={seed} radius={999} className="absolute" style={{ width: size * 0.36, height: size * 0.36, left: size * 0.32, top: size * 0.32 }} />
        <span className="absolute rounded-full" style={{ width: 10, height: 10, left: size / 2 - 5, top: size / 2 - 5, background: '#000' }} />
      </div>
      <svg className="absolute" width={size * 0.5} height={size * 0.8} viewBox="0 0 100 160" style={{ right: -size * 0.04, top: -size * 0.04, transformOrigin: '80% 10%', transform: `rotate(${playing ? 18 : 0}deg)`, transition: 'transform .9s cubic-bezier(.34,1.3,.64,1)' }}>
        <circle cx="80" cy="16" r="11" fill="var(--bronze)" />
        <circle cx="80" cy="16" r="4" fill="var(--ground)" />
        <path d="M80 16 L72 118 L52 140" fill="none" stroke="var(--ink-3)" strokeWidth="4" strokeLinecap="round" />
        <rect x="40" y="134" width="20" height="12" rx="3" fill="var(--bronze-ink)" transform="rotate(-38 50 140)" />
      </svg>
    </div>
  );
}

/** Track change: the new card is dealt in from the side we're moving to. */
export function DealSwap({ k, dir, children, className = '' }: { k: string; dir: number; children: React.ReactNode; className?: string }) {
  // Only a change of song deals a card; when the page opens, the cover has just flown in.
  const first = useRef(k);
  const changed = useRef(false);
  if (first.current !== k) changed.current = true;
  return (
    <div key={k} className={cx(changed.current && 'deal-in', className)} style={{ ['--dir' as any]: dir }}>
      {children}
    </div>
  );
}

/** Title whose letters drop in one after another. */
export function Kinetic({ text, className = '' }: { text: string; className?: string }) {
  if (text.length > 40) return <span className={className}>{text}</span>;
  return (
    <span key={text} className={cx('kinetic', className)} aria-label={text}>
      {Array.from(text).map((c, i) => (
        <span key={i} aria-hidden style={{ ['--i' as any]: i }}>
          {c}
        </span>
      ))}
    </span>
  );
}
