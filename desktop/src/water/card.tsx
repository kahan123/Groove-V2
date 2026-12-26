import React, { useEffect, useRef } from 'react';
import { onFrame } from '../engine/frame';
import { inkOf } from './mirror';
import { still, waterOf } from './world';

/*
 * A card with water in it. The water is two waves made of ordinary page parts, so it moves with the page
 * exactly and the browser animates it by itself. It rises when the card arrives, sloshes when you touch the
 * card or scroll past it, and then lies still, costing nothing.
 */
const cx = (...c: (string | false | null | undefined)[]) => c.filter(Boolean).join(' ');
const PERIOD = 180;
const inView = new Set<HTMLElement>();
const rest = new WeakMap<HTMLElement, { x: number[]; until: number }>();
const art = new WeakMap<HTMLElement, string>();

const EASE = 'cubic-bezier(.12,.7,.25,1)';
/** Tips the water one way and lets it swing back. amp: 1 for a touch, less for a nudge. */
export function slosh(w: HTMLElement, amp = 1, dir = 1) {
  const now = performance.now();
  const r = rest.get(w) || { x: [0, 60], until: 0 };
  if (still() || now < r.until || !w.isConnected) return;
  r.until = now + 520;
  const ms = 1500 + 700 * amp;
  const tilt = (k: number) => `${(k * amp * dir).toFixed(2)}deg`;
  const lift = (k: number) => `0 ${(k * amp).toFixed(1)}px`;
  w.animate(
    [
      { rotate: '0deg', translate: '0 0' },
      { rotate: tilt(3.4), translate: lift(-7), offset: 0.13 },
      { rotate: tilt(-2.5), translate: lift(4), offset: 0.33 },
      { rotate: tilt(1.5), translate: lift(-2.5), offset: 0.55 },
      { rotate: tilt(-0.7), translate: lift(1), offset: 0.77 },
      { rotate: '0deg', translate: '0 0' },
    ],
    { duration: ms, easing: 'ease-in-out' }
  );
  [...w.children].forEach((c, i) => {
    const from = r.x[i];
    const to = from + dir * (i ? 1 : -0.8) * PERIOD * (0.45 + 0.55 * amp);
    r.x[i] = ((to % PERIOD) + PERIOD) % PERIOD;
    (c as HTMLElement).style.transform = `translateX(${r.x[i].toFixed(1)}px)`;
    // It ends where it rests: one wave further along looks the same.
    const turns = to - r.x[i];
    c.animate([{ transform: `translateX(${(from - turns).toFixed(1)}px)` }, { transform: `translateX(${r.x[i].toFixed(1)}px)` }], { duration: ms * 1.15, easing: EASE });
  });
  rest.set(w, r);
}
const io =
  typeof IntersectionObserver === 'undefined'
    ? null
    : new IntersectionObserver(
        (es) =>
          es.forEach((e) => {
            // The card is what's watched: its water starts out of sight below it.
            const w = e.target.querySelector<HTMLElement>(':scope > .wtr');
            if (!w) return;
            if (!e.isIntersecting) return void inView.delete(w);
            inView.add(w);
            const url = art.get(w);
            if (url) art.delete(w), void waterOf(url).then((c) => w.parentElement?.style.setProperty('--wa', inkOf(c)));
            if (!w.classList.contains('up')) requestAnimationFrame(() => (w.classList.add('up'), slosh(w, 0.7, Math.random() < 0.5 ? 1 : -1)));
          }),
        { rootMargin: '30px' }
      );
if (typeof window !== 'undefined') {
  const find = (t: EventTarget | null) => (t as Element | null)?.closest?.('.card')?.querySelector<HTMLElement>(':scope > .wtr') || null;
  addEventListener(
    'pointerdown',
    (e) => {
      const w = find(e.target);
      if (!w) return;
      const r = w.getBoundingClientRect();
      slosh(w, Math.min(1, 320 / Math.max(320, r.width)) * 0.95 + 0.05, e.clientX < r.left + r.width / 2 ? -1 : 1);
    },
    { passive: true }
  );
  let hovered: HTMLElement | null = null;
  addEventListener(
    'pointerover',
    (e) => {
      if (e.pointerType !== 'mouse') return;
      const w = find(e.target);
      if (w && w !== hovered) slosh(w, 0.4, e.movementX < 0 ? -1 : 1);
      hovered = w;
    },
    { passive: true }
  );
  // A page that starts moving shakes the water in the cards you can see, once.
  let scrolled = 0;
  let turn = 1;
  addEventListener(
    'scroll',
    () => {
      const now = performance.now();
      if (now - scrolled > 200 && inView.size) {
        turn = -turn;
        let i = 0;
        for (const w of inView) if (i++ < 12) slosh(w, 0.5, turn * (i % 2 ? 1 : -1));
      }
      scrolled = now;
    },
    { passive: true, capture: true }
  );
}

/** The water itself. `level` is any CSS length: how high it stands. `from` colours it like that cover. */
export function Water({ level = '34%', from, className }: { level?: string; from?: string | null; className?: string }) {
  const ref = useRef<HTMLSpanElement>(null);
  useEffect(() => {
    const w = ref.current!;
    const card = w.parentElement!;
    if (from) art.set(w, from);
    io?.observe(card);
    return () => {
      io?.unobserve(card);
      inView.delete(w);
    };
  }, [from]);
  return (
    <span ref={ref} className={cx('wtr', className)} style={{ ['--lvl' as string]: level }} aria-hidden>
      <i />
      <i />
    </span>
  );
}
/** Water that rises as the song plays, and keeps moving while it does. */
export function SongWater() {
  const ref = useRef<HTMLSpanElement>(null);
  useEffect(() => {
    const w = ref.current!;
    let x = 0;
    let shown = -1;
    requestAnimationFrame(() => w.classList.add('up'));
    return onFrame((f, dt) => {
      if (document.hidden || !f.durationMs) return;
      const k = Math.round((f.positionMs / f.durationMs) * 200) / 200;
      if (k !== shown) w.style.setProperty('--lvl', `${(16 + (shown = k) * 78).toFixed(1)}%`);
      if (f.life < 0.02 || !inView.has(w)) return;
      x = (x + dt * 0.022 * f.life * (1 + f.bass)) % PERIOD;
      (w.children[0] as HTMLElement).style.transform = `translateX(${(PERIOD - x).toFixed(1)}px)`;
      (w.children[1] as HTMLElement).style.transform = `translateX(${x.toFixed(1)}px)`;
    });
  }, []);
  useEffect(() => {
    const w = ref.current!;
    const card = w.parentElement!;
    io?.observe(card);
    return () => (io?.unobserve(card), void inView.delete(w));
  }, []);
  return (
    <span ref={ref} className="wtr song" aria-hidden>
      <i />
      <i />
    </span>
  );
}

type Tag = 'div' | 'section' | 'article' | 'button';
export function Card({ as = 'div', level, from, tone, dry, className = '', style, children, ...p }: { as?: Tag; level?: string; from?: string | null; /** "r g b", when the card has its own colour. */ tone?: string; /** No water in this one. */ dry?: boolean; ref?: React.Ref<any> } & Omit<React.HTMLAttributes<HTMLElement> & React.ButtonHTMLAttributes<HTMLElement>, 'from'>) {
  const El = as as React.ElementType;
  return (
    <El {...(as === 'button' ? { type: 'button' } : {})} {...p} className={cx('card', as === 'button' && 'tap', className)} style={{ ...(tone ? { ['--wa' as string]: tone } : {}), ...style }}>
      {!dry && <Water level={level} from={from} />}
      {children}
    </El>
  );
}
/** A glass standing upright, filled to `k` (0..1). */
export function Glass({ k, className = '', style, children, tone }: { k: number; className?: string; style?: React.CSSProperties; children?: React.ReactNode; tone?: string }) {
  return (
    <Card className={cx('glass', className)} style={style} tone={tone} level={`${(3 + Math.max(0, Math.min(1, k)) * 93).toFixed(1)}%`}>
      {children}
    </Card>
  );
}
