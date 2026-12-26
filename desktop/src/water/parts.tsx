import React, { useEffect, useLayoutEffect, useRef, useState } from 'react';
import type { Track } from '../../electron/types';
import { PEAKS } from '../audio/analysis';
import { awake, isAwake } from '../engine/clock';
import { frame, onFrame } from '../engine/frame';
import { useSongMap } from '../engine/songMap';
import { Icon, type IconName } from '../ui/icons';
import { Water } from './card';
import { Spring, usePool, useWet, Wet } from './world';

const cx = (...c: (string | false | null | undefined)[]) => c.filter(Boolean).join(' ');
const clock = (ms: number) => {
  const s = Math.max(0, Math.floor((Number.isFinite(ms) ? ms : 0) / 1000));
  const h = Math.floor(s / 3600);
  return `${h ? `${h}:${String(Math.floor((s % 3600) / 60)).padStart(2, '0')}` : Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
};

// ------------------------------------------------------------------ buttons
/** The body of a liquid button: a drop that flattens under your finger and springs back round. */
function useDrop<E extends HTMLElement>(filled: boolean) {
  const squash = useRef(new Spring(0, 420, 15));
  const fill = useRef(new Spring(filled ? 2 : 0, 190, 22));
  fill.current.to = filled ? 2 : 0;
  const ref = usePool<E>({ a: [0, 0, 20, 20], b: [filled ? 2 : 0, 0, 1, 0], bleed: 14 }, (p, el, dt) => {
    p.a[2] = el.offsetWidth / 2;
    p.a[3] = el.offsetHeight / 2;
    p.b[0] = fill.current.step(dt);
    p.b[3] = squash.current.step(dt);
  });
  const to = (v: number) => () => {
    squash.current.to = v;
    awake(600);
  };
  return { ref, press: { onPointerDown: to(1), onPointerUp: to(0), onPointerLeave: to(0), onPointerCancel: to(0) } };
}

type Kind = 'bronze' | 'cream' | 'mocha' | 'ghost';
interface BtnProps {
  children?: React.ReactNode;
  /** bronze: the main action. mocha: chosen. cream: everything else. ghost: only words. */
  kind?: Kind;
  size?: 'lg' | 'md' | 'sm';
  icon?: IconName;
  onClick?: () => void;
  disabled?: boolean;
  loading?: boolean;
  className?: string;
  title?: string;
  type?: 'button' | 'submit';
  pressed?: boolean;
}
const WET = { lg: 'h-[58px] px-7 text-[19px]', md: 'h-[48px] px-5 text-[17px]', sm: 'h-[40px] px-4 text-[15.5px]' };
const DRY = { lg: 'h-[52px] px-6 text-[16.5px] rounded-[15px]', md: 'h-[44px] px-[18px] text-[15.5px] rounded-[13px]', sm: 'h-[36px] px-3.5 text-[14.5px] rounded-[11px]' };
export function Btn({ kind = 'bronze', ...p }: BtnProps) {
  const wet = useWet();
  if (wet && kind !== 'ghost') return <DropBtn {...p} filled={kind !== 'cream'} />;
  const { size = 'md', icon, onClick, disabled, loading, className = '', title, type = 'button', children, pressed } = p;
  return (
    <button type={type} title={title} aria-pressed={pressed} disabled={disabled || loading} onClick={onClick} className={cx('btn no-drag inline-flex flex-none items-center justify-center gap-2 whitespace-nowrap font-semibold', kind === 'ghost' ? 'btn-ghost' : kind === 'cream' ? 'btn-soft' : 'btn-main', DRY[size], (disabled || loading) && 'opacity-45', className)}>
      {loading ? <Spinner size={18} /> : icon ? <Icon name={icon} size={size === 'sm' ? 15 : 18} /> : null}
      {children !== undefined && <span className="w">{children}</span>}
    </button>
  );
}
function DropBtn({ filled, size = 'md', icon, onClick, disabled, loading, className = '', title, type = 'button', children, pressed }: BtnProps & { filled: boolean }) {
  const { ref, press } = useDrop<HTMLButtonElement>(filled);
  return (
    <button ref={ref} type={type} title={title} aria-pressed={pressed} disabled={disabled || loading} onClick={onClick} {...press} className={cx('btn no-drag relative inline-flex flex-none items-center justify-center gap-2 whitespace-nowrap rounded-full font-semibold transition-[color,opacity] duration-200', WET[size], (disabled || loading) && 'opacity-45', className)} style={{ color: filled ? 'var(--on-milk)' : 'var(--ink)' }}>
      {loading ? <Spinner size={18} /> : icon ? <Icon name={icon} size={size === 'sm' ? 16 : 19} /> : null}
      {children !== undefined && <span className="w">{children}</span>}
    </button>
  );
}

export function IconBtn({ icon, label, onClick, size = 40, iconSize = 22, className = '', active, disabled, style }: { icon: IconName; label: string; onClick?: (e: React.MouseEvent) => void; size?: number; iconSize?: number; className?: string; active?: boolean; disabled?: boolean; style?: React.CSSProperties }) {
  const wet = useWet();
  const inner = <Icon name={icon} size={iconSize} />;
  const all = { 'aria-label': label, title: label, onClick, disabled, type: 'button' as const };
  if (active && wet) return <ActiveIcon {...all} className={className} style={{ width: size, height: size, ...style }}>{inner}</ActiveIcon>;
  return (
    <button {...all} aria-pressed={active || undefined} className={cx('press no-drag grid flex-none place-items-center rounded-full', active && 'btn-main', disabled && 'opacity-35', className)} style={{ width: size, height: size, ...style }}>
      {inner}
    </button>
  );
}
function ActiveIcon({ children, className, style, ...p }: React.ButtonHTMLAttributes<HTMLButtonElement>) {
  const { ref, press } = useDrop<HTMLButtonElement>(true);
  return (
    <button {...p} {...press} ref={ref} aria-pressed className={cx('no-drag grid flex-none place-items-center rounded-full', className)} style={{ ...style, color: 'var(--on-milk)' }}>
      {children}
    </button>
  );
}

export function Chip({ label, selected, onClick, icon, className = '' }: { label: React.ReactNode; selected?: boolean; onClick?: () => void; icon?: IconName; className?: string; size?: 'md' | 'sm' }) {
  return (
    <button type="button" aria-pressed={!!selected} onClick={onClick} className={cx('btn no-drag inline-flex h-[36px] flex-none items-center gap-2 whitespace-nowrap rounded-[11px] px-3.5 text-[14.5px] font-semibold', selected ? 'btn-main' : 'btn-soft', className)}>
      {icon && <Icon name={icon} size={15} />}
      <span className="w">{label}</span>
    </button>
  );
}

interface Choices<T extends string> {
  options: { value: T; label: React.ReactNode }[];
  value: T;
  onChange: (v: T) => void;
  className?: string;
  height?: number;
}
export function Segmented<T extends string>(p: Choices<T>) {
  return useWet() ? <Mercury {...p} /> : <Tabs {...p} />;
}
/** The ordinary one: a marker that slides to what you chose. */
function Tabs<T extends string>({ options, value, onChange, className = '', height = 44 }: Choices<T>) {
  const i = Math.max(0, options.findIndex((o) => o.value === value));
  const spots = useRef<(HTMLButtonElement | null)[]>([]);
  const mark = useRef<HTMLSpanElement>(null);
  const placed = useRef(false);
  const put = () => {
    const b = spots.current[i];
    const m = mark.current;
    if (!b || !m || !b.offsetWidth) return;
    if (!placed.current) m.style.transition = 'none';
    m.style.width = `${b.offsetWidth}px`;
    m.style.transform = `translateX(${b.offsetLeft}px)`;
    if (!placed.current) void m.offsetWidth, (m.style.transition = ''), (placed.current = true);
  };
  useLayoutEffect(put);
  useEffect(() => {
    const ro = new ResizeObserver(put);
    if (mark.current?.parentElement) ro.observe(mark.current.parentElement);
    return () => ro.disconnect();
  });
  useEffect(() => {
    const b = spots.current[i];
    const box = b?.parentElement?.parentElement;
    if (b && box && box.scrollWidth > box.clientWidth) box.scrollTo({ left: b.offsetLeft - (box.clientWidth - b.offsetWidth) / 2, behavior: 'smooth' });
  }, [i]);
  return (
    <div className={cx('tabs no-drag hscroll', !/w-full/.test(className) && 'w-fit max-w-full', className)}>
      <div className="relative flex min-w-full" style={{ height }} role="tablist">
        <span ref={mark} className="tab-mark" aria-hidden />
        {options.map((o, n) => (
          <button key={o.value} type="button" role="tab" aria-selected={n === i} ref={(el) => void (spots.current[n] = el)} onClick={() => onChange(o.value)} className="btn relative z-[1] flex-auto whitespace-nowrap px-4 text-[15px] font-semibold transition-colors duration-200" style={{ color: n === i ? 'var(--on-mocha)' : 'var(--ink-2)' }}>
            <span className="w inline-block">{o.label}</span>
          </button>
        ))}
      </div>
    </div>
  );
}
/** One drop that runs from choice to choice: its head goes first, its tail stretches, thins and catches up. */
function Mercury<T extends string>({ options, value, onChange, className = '', height = 46 }: Choices<T>) {
  const i = Math.max(0, options.findIndex((o) => o.value === value));
  const spots = useRef<(HTMLButtonElement | null)[]>([]);
  const at = useRef(i);
  at.current = i;
  useEffect(() => awake(900), [i]);
  const s = useRef<{ head: Spring; tail: Spring; wide: Spring } | null>(null);
  const ref = usePool<HTMLDivElement>({ a: [0, 0, 30, height / 2], b: [2, 0, 30, 0], bleed: 14 }, (p, el, dt) => {
    const b = spots.current[at.current];
    if (!b) return;
    const x = b.offsetLeft + b.offsetWidth / 2 - el.offsetWidth / 2;
    const half = b.offsetWidth / 2;
    const k = (s.current ||= { head: new Spring(x, 260, 23), tail: new Spring(x, 74, 13.5), wide: new Spring(half, 200, 22) });
    k.head.to = k.tail.to = x;
    k.wide.to = half;
    p.a[0] = k.head.step(dt);
    p.a[1] = k.tail.step(dt);
    const gap = Math.abs(p.a[0] - p.a[1]);
    p.a[2] = k.wide.step(dt) * (1 - Math.min(0.24, gap / 900));
    p.a[3] = el.offsetHeight / 2;
    p.b[1] = gap > 3 ? Math.max(0.3, 0.92 - gap / 420) : 0;
    p.b[3] = Math.max(-0.5, Math.min(0.9, Math.abs(k.head.v) / 2600));
  });
  return (
    <div ref={ref} className={cx('no-drag relative flex', !/w-full/.test(className) && 'w-fit max-w-full', className)} style={{ height }} role="tablist">
      {options.map((o, n) => (
        <button key={o.value} type="button" role="tab" aria-selected={n === i} ref={(el) => void (spots.current[n] = el)} onClick={() => onChange(o.value)} className="btn relative z-[1] flex-auto whitespace-nowrap rounded-full px-[18px] max-[859px]:px-[clamp(8px,2.6vw,16px)] text-[16.5px] font-semibold transition-colors duration-200" style={{ color: n === i ? 'var(--on-milk)' : 'var(--ink-2)' }}>
          <span className="w inline-block">{o.label}</span>
        </button>
      ))}
    </div>
  );
}

export function Switch({ checked, onChange, label }: { checked: boolean; onChange: (v: boolean) => void; label?: string }) {
  return (
    <button type="button" role="switch" aria-checked={checked} aria-label={label} onClick={() => onChange(!checked)} className="switch no-drag">
      <span />
    </button>
  );
}

export function Slider({ value, min = 0, max = 1, step = 0, onChange, onCommit, label, className = '' }: { value: number; min?: number; max?: number; step?: number; onChange: (v: number) => void; onCommit?: (v: number) => void; label?: string; className?: string }) {
  const ref = useRef<HTMLDivElement>(null);
  const [held, setHeld] = useState(false);
  const last = useRef(value);
  const k = (Math.min(max, Math.max(min, value)) - min) / (max - min || 1);
  const at = (x: number) => {
    const r = ref.current!.getBoundingClientRect();
    let v = min + Math.min(1, Math.max(0, (x - r.left) / r.width)) * (max - min);
    if (step) v = Math.round(v / step) * step;
    last.current = v;
    onChange(v);
  };
  const nudge = (d: number) => {
    const v = Math.min(max, Math.max(min, value + d * (step || (max - min) / 50)));
    onChange(v);
    onCommit?.(v);
  };
  return (
    <div
      ref={ref}
      role="slider"
      tabIndex={0}
      aria-label={label}
      aria-valuemin={min}
      aria-valuemax={max}
      aria-valuenow={value}
      className={cx('slider no-drag', held && 'held', className)}
      style={{ ['--k' as string]: k }}
      onPointerDown={(e) => {
        e.currentTarget.setPointerCapture(e.pointerId);
        setHeld(true);
        at(e.clientX);
      }}
      onPointerMove={(e) => held && at(e.clientX)}
      onPointerUp={() => held && (setHeld(false), onCommit?.(last.current))}
      onPointerCancel={() => setHeld(false)}
      onKeyDown={(e) => {
        if (e.key === 'ArrowRight' || e.key === 'ArrowUp') e.preventDefault(), nudge(1);
        if (e.key === 'ArrowLeft' || e.key === 'ArrowDown') e.preventDefault(), nudge(-1);
      }}
    >
      <i />
      <b />
    </div>
  );
}

export function Progress({ value, className = '', height = 10 }: { value: number; className?: string; height?: number }) {
  const v = Math.max(0, Math.min(1, value));
  return (
    <div role="progressbar" aria-valuenow={Math.round(v * 100)} className={cx('progress', className)} style={{ height }}>
      <i style={{ transform: `scaleX(${v})` }} />
    </div>
  );
}

export function Spinner({ size = 20, className = '' }: { size?: number; className?: string }) {
  return <span role="status" aria-label="Loading" className={cx('spin', className)} style={{ width: size, height: size, borderWidth: Math.max(2, size / 12) }} />;
}

/** Where you type. */
export function Field({ value, onChange, placeholder, icon, type = 'text', onEnter, className = '', autoFocus, inputRef, trailing, id }: { value: string; onChange: (v: string) => void; placeholder?: string; icon?: IconName; type?: string; onEnter?: () => void; className?: string; autoFocus?: boolean; inputRef?: React.Ref<HTMLInputElement>; trailing?: React.ReactNode; id?: string }) {
  return (
    <label className={cx('field no-drag flex h-[50px] items-center gap-3 px-4', className)}>
      {icon && <Icon name={icon} size={19} className="ink2 flex-none" />}
      <input id={id} ref={inputRef} autoFocus={autoFocus} type={type} value={value} placeholder={placeholder} onChange={(e) => onChange(e.target.value)} onKeyDown={(e) => e.key === 'Enter' && onEnter?.()} className="min-w-0 flex-1 bg-transparent text-[16.5px] font-medium outline-none" />
      {trailing}
    </label>
  );
}

// ------------------------------------------------------------------ sheets
/** Open sheets, lowest first. Only the top one listens to Escape. */
const sheets: symbol[] = [];
/** A card that comes up over the page: from the bottom on a phone, in the middle of a window. */
export function Modal({ open, onClose, title, head, children, width = 560, footer, dismissible = true }: { open: boolean; onClose: () => void; title?: string; /** Stands where the title would. */ head?: React.ReactNode; children: React.ReactNode; width?: number; footer?: React.ReactNode; dismissible?: boolean }) {
  const [pull, setPull] = useState(0);
  const from = useRef<number | null>(null);
  const close = useRef(onClose);
  close.current = () => dismissible && onClose();
  useEffect(() => {
    if (!open) return;
    const me = Symbol();
    sheets.push(me);
    const k = (e: KeyboardEvent) => e.key === 'Escape' && sheets[sheets.length - 1] === me && close.current();
    window.addEventListener('keydown', k);
    return () => {
      window.removeEventListener('keydown', k);
      sheets.splice(sheets.indexOf(me), 1);
    };
  }, [open]);
  if (!open) return null;
  return (
    <Wet.Provider value={false}>
      <div className="no-drag fixed inset-0 z-[70] flex flex-col justify-end min-[860px]:items-center min-[860px]:justify-center min-[860px]:p-6">
        <span className="absolute inset-0" style={{ background: 'var(--scrim)', animation: 'fadeIn .25s both' }} onMouseDown={() => dismissible && onClose()} />
        <div className="card sheet sheet-up relative flex max-h-[88vh] w-full flex-col" role="dialog" aria-label={title} style={{ ['--w' as string]: `${width + 48}px`, translate: `0 ${Math.max(0, pull)}px`, transition: from.current === null ? 'translate .4s cubic-bezier(.2,.9,.25,1)' : undefined }}>
          <Water level="38px" />
          <div
            className="flex flex-none touch-none items-center gap-3 px-5 pb-2 pt-5"
            onPointerDown={(e) => {
              if (!dismissible || (e.target as HTMLElement).closest('button')) return;
              e.currentTarget.setPointerCapture(e.pointerId);
              from.current = e.clientY;
            }}
            onPointerMove={(e) => from.current !== null && setPull(e.clientY - from.current)}
            onPointerUp={() => {
              if (from.current === null) return;
              from.current = null;
              if (pull > 90) onClose();
              setPull(0);
            }}
          >
            <i className="grip" aria-hidden />
            {head ? <div className="min-w-0 flex-1">{head}</div> : <h3 className="hk m-0 min-w-0 flex-1 text-[23px] !leading-[1.15]">{title}</h3>}
            {dismissible && <IconBtn icon="close" label="Close" size={36} iconSize={18} onClick={onClose} />}
          </div>
          <div className="scroll min-h-0 flex-auto px-5 pb-6 pt-2">{children}</div>
          {footer && <div className="flex flex-none gap-3 px-5 pb-6">{footer}</div>}
        </div>
      </div>
    </Wet.Provider>
  );
}

// ------------------------------------------------------------------ the song's shape, as a waterline
/**
 * Seek bar. The outline is how loud the song really is; what has played is full. Slide along it, and the
 * surface lifts under your finger.
 */
export function Waterline({ track, onSeek, height = 64, times = true }: { track: Track; onSeek: (ms: number) => void; height?: number; times?: boolean }) {
  const cv = useRef<HTMLCanvasElement>(null);
  const now = useRef<HTMLSpanElement>(null);
  const left = useRef<HTMLSpanElement>(null);
  const map = useRef(useSongMap(track));
  map.current = useSongMap(track);
  const hold = useRef<number | null>(null);
  const over = useRef<number | null>(null);
  const [big, setBig] = useState<string | null>(null);
  const len = () => frame.durationMs || track.durationMs || 0;
  useEffect(() => {
    const c = cv.current!;
    const g = c.getContext('2d')!;
    const N = 72;
    const h = new Float32Array(N + 1);
    let w = 0;
    let t = 0;
    const ro = new ResizeObserver(() => {
      const d = Math.min(2, devicePixelRatio || 1);
      w = c.clientWidth;
      c.width = Math.round(w * d);
      c.height = Math.round(height * d);
      g.setTransform(d, 0, 0, d, 0, 0);
    });
    ro.observe(c);
    const lift = new Spring(0, 240, 14);
    let at = 0;
    let quiet = 0;
    let ink = '#fff';
    let inkAt = 0;
    const off = onFrame((f, dt) => {
      if (!w || document.hidden) return;
      // Paused and untouched: the picture that's there is still right.
      quiet = f.playing || f.life > 0.01 || isAwake() || lift.x > 0.01 ? 0 : quiet + 1;
      if (quiet > 2) return;
      const ease = 1 - Math.pow(0.8, dt / 16.7);
      t += dt / 1000;
      const D = len();
      const p = hold.current ?? (D ? Math.min(1, f.positionMs / D) : 0);
      const m = map.current;
      lift.to = over.current !== null || hold.current !== null ? 1 : 0;
      lift.step(dt);
      at += ((hold.current ?? over.current ?? at) - at) * 0.35;
      for (let i = 0; i <= N; i++) {
        const k = i / N;
        let v = 0.16;
        if (m) {
          const a = Math.floor(k * (PEAKS - 1));
          let s = 0;
          let n = 0;
          for (let j = Math.max(0, a - 9); j <= Math.min(PEAKS - 1, a + 9); j++, n++) s += Math.max(m.peaks[j * 3], m.peaks[j * 3 + 1] * 0.9, m.peaks[j * 3 + 2] * 0.75);
          v = 0.1 + Math.pow(Math.max(0, s / n / 255 - 0.12) / 0.8, 1.35) * 0.62;
        }
        const wob = (Math.sin(t * 2.1 + i * 0.52) + 0.6 * Math.sin(t * 3.3 - i * 0.83)) * (0.012 + 0.05 * f.level * f.life);
        const near = Math.exp(-((k - p) ** 2) * 900) * f.bass * f.life * 0.3 + Math.exp(-((k - at) ** 2) * 520) * lift.x * 0.26;
        h[i] += (v + wob + near - h[i]) * ease;
      }
      if (t - inkAt > 0.5 || !inkAt) (inkAt = t), (ink = getComputedStyle(c).getPropertyValue('--ink').trim() || '#fff');
      g.clearRect(0, 0, w, height);
      const path = () => {
        g.beginPath();
        g.moveTo(0, height);
        for (let i = 0; i <= N; i++) {
          const x = (i / N) * w;
          const y = height - Math.max(3, h[i] * height);
          if (!i) g.lineTo(0, y);
          else {
            const px = ((i - 1) / N) * w;
            const py = height - Math.max(3, h[i - 1] * height);
            g.quadraticCurveTo(px, py, (px + x) / 2, (py + y) / 2);
          }
        }
        g.lineTo(w, height - Math.max(3, h[N] * height));
        g.lineTo(w, height);
        g.closePath();
      };
      g.fillStyle = ink;
      g.globalAlpha = 0.2;
      path();
      g.fill();
      g.save();
      g.beginPath();
      // The played part ends in a wave of its own.
      const e = p * w;
      g.moveTo(0, 0);
      for (let y = 0; y <= height; y += 4) g.lineTo(e + Math.sin(y * 0.16 + t * 4) * (1.4 + 3 * f.bass * f.life), y);
      g.lineTo(0, height);
      g.closePath();
      g.clip();
      g.globalAlpha = 0.95;
      path();
      g.fill();
      g.restore();
      g.globalAlpha = 1;
      if (now.current) now.current.textContent = clock(p * D);
      if (left.current) left.current.textContent = `−${clock(D - p * D)}`;
    });
    return () => {
      off();
      ro.disconnect();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [track.id, height]);
  const frac = (e: React.PointerEvent) => {
    const r = cv.current!.getBoundingClientRect();
    return Math.min(1, Math.max(0, (e.clientX - r.left) / r.width));
  };
  return (
    <div
      role="slider"
      tabIndex={0}
      aria-label="Seek"
      aria-valuemin={0}
      aria-valuemax={Math.round(len() / 1000)}
      aria-valuenow={Math.round(frame.positionMs / 1000)}
      className="no-drag relative w-full cursor-pointer touch-none"
      onKeyDown={(e) => {
        const d = e.key === 'ArrowRight' ? 5000 : e.key === 'ArrowLeft' ? -5000 : 0;
        if (!d) return;
        e.preventDefault();
        onSeek(Math.max(0, Math.min(len(), frame.positionMs + d)));
      }}
      onPointerDown={(e) => {
        e.currentTarget.setPointerCapture(e.pointerId);
        hold.current = frac(e);
        setBig(clock(hold.current * len()));
      }}
      onPointerMove={(e) => {
        over.current = frac(e);
        awake(700);
        if (hold.current !== null) {
          hold.current = over.current;
          setBig(clock(hold.current * len()));
        }
      }}
      onPointerLeave={() => (over.current = null)}
      onPointerUp={(e) => {
        if (hold.current === null) return;
        hold.current = null;
        setBig(null);
        onSeek(frac(e) * len());
      }}
    >
      {big && <span className="hk fade-in pointer-events-none absolute bottom-full left-1/2 mb-3 -translate-x-1/2 text-[76px] tnum">{big}</span>}
      <canvas ref={cv} className="block w-full" style={{ height }} />
      {times && (
        <div className="mt-1.5 flex justify-between text-[15px] tnum ink2">
          <span ref={now}>0:00</span>
          <span ref={left}>0:00</span>
        </div>
      )}
    </div>
  );
}

const PLAY = ['M7 4.5 L12.8 8 L12.8 16 L7 19.5 Z', 'M12.8 8 L19.5 12 L19.5 12 L12.8 16 Z'];
const PAUSE = ['M6 4.5 L10 4.5 L10 19.5 L6 19.5 Z', 'M14 4.5 L18 4.5 L18 19.5 L14 19.5 Z'];
interface PlayProps {
  playing: boolean;
  onClick: () => void;
  size?: number;
  label?: string;
  buffering?: boolean;
  clear?: boolean;
}
/** Play and pause are one shape that pours from one into the other. */
function PlayMark({ playing, buffering, size }: { playing: boolean; buffering?: boolean; size: number }) {
  const go = 'd .42s cubic-bezier(.3,1.45,.5,1)';
  const [a, b] = playing ? PAUSE : PLAY;
  if (buffering) return <Spinner size={size * 0.46} />;
  return (
    <svg width={size * 0.44} height={size * 0.44} viewBox="0 0 24 24" fill="currentColor" aria-hidden>
      <path style={{ d: `path("${a}")`, transition: go } as React.CSSProperties} d={a} />
      <path style={{ d: `path("${b}")`, transition: go } as React.CSSProperties} d={b} />
    </svg>
  );
}
export function PlayDrop(p: PlayProps) {
  const wet = useWet();
  if (wet) return <PlayPool {...p} />;
  const { playing, onClick, size = 64, label, buffering, clear } = p;
  const s = Math.round(size * 0.86);
  return (
    <button type="button" aria-label={label || (playing ? 'Pause' : 'Play')} onClick={onClick} className={cx('press no-drag grid flex-none place-items-center rounded-full', clear ? 'btn-soft' : 'btn-main')} style={{ width: s, height: s }}>
      <PlayMark playing={playing} buffering={buffering} size={s} />
    </button>
  );
}
/** On Home and in the open player it sits on a drop that swells with the bass. */
function PlayPool({ playing, onClick, size = 64, label, buffering, clear }: PlayProps) {
  const squash = useRef(new Spring(0, 420, 13));
  const swell = useRef(1);
  const to = (v: number) => () => {
    squash.current.to = v;
    awake(600);
  };
  const ref = usePool<HTMLButtonElement>({ a: [0, 0, size / 2, size / 2], b: [clear ? 0 : 2, 0, 1, 0], bleed: 20 }, (p, _, dt, f) => {
    swell.current += (1 + (playing ? (f.hit * 0.09 + f.bass * 0.05) * f.life : 0) - swell.current) * (1 - Math.pow(0.7, dt / 16.7));
    p.a[2] = p.a[3] = (size / 2) * swell.current;
    p.b[3] = squash.current.step(dt);
  });
  return (
    <button ref={ref} type="button" aria-label={label || (playing ? 'Pause' : 'Play')} onClick={onClick} onPointerDown={to(1)} onPointerUp={to(0)} onPointerLeave={to(0)} className="no-drag relative grid flex-none place-items-center rounded-full" style={{ width: size, height: size, color: clear ? 'var(--ink)' : 'var(--on-milk)' }}>
      <PlayMark playing={playing} buffering={buffering} size={size} />
    </button>
  );
}
