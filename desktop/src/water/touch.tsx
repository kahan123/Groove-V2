import React, { useEffect, useRef } from 'react';
import { awake } from '../engine/clock';
import { Icon, type IconName } from '../ui/icons';

/*
 * What a finger can do beyond tapping: pull something sideways, hold it, flick it up. Whatever is pulled follows
 * the finger, knocks once where letting go would do something, and swings back. Up and down still scroll the page.
 */
export const touch = 'GrooveNative' in window || navigator.maxTouchPoints > 0 || matchMedia('(any-pointer: coarse)').matches;
/** A small knock in the hand, on a phone. */
export const buzz = (strong = false) => (window as { GrooveNative?: { tick(strong: boolean): void } }).GrooveNative?.tick(strong);

/** Puts the cursor in a box and brings the keyboard up, also when it wasn't the box itself that was touched. */
export function typeIn(el: HTMLInputElement | HTMLTextAreaElement | null | undefined, select = false) {
  if (!el) return;
  el.focus({ preventScroll: true });
  if (select) el.select();
  const w = (window as unknown as { grooveDesktop?: { window?: { keys?: () => void } } }).grooveDesktop?.window;
  if ('GrooveNative' in window) setTimeout(() => document.activeElement === el && w?.keys?.(), 70);
}

let held = -1e9;
/** Phones send their own "context menu" at the end of a long press; it has been answered already. */
export const justHeld = () => performance.now() - held < 900;

interface Touch {
  hold?: ((at: { clientX: number; clientY: number }) => void) | null;
  left?: (() => void) | null;
  right?: (() => void) | null;
  up?: (() => void) | null;
  /** How far to pull before letting go counts. */
  at?: number;
  /** Moves something else than the element itself, or shows what will happen. */
  onPull?: (x: number, armed: boolean, let_go: boolean) => void;
  /** The element stays where it is; `onPull` does the showing. */
  still?: boolean;
  /** Follows the finger all the way instead of holding back. */
  free?: boolean;
}
export function useTouch<E extends HTMLElement>(t: Touch) {
  const ref = useRef<E>(null);
  const now = useRef(t);
  now.current = t;
  useEffect(() => {
    const el = ref.current;
    if (!el) return;
    let g: { id: number; x: number; y: number; t: number; way: '' | 'h' | 'v'; x1: number; v: number; armed: boolean } | null = null;
    let timer = 0;
    /** The tap that ends a swipe or a long press isn't a tap. */
    const swallow = () => {
      const stop = (e: Event) => (e.stopPropagation(), e.preventDefault());
      const off = () => setTimeout(() => el.removeEventListener('click', stop, true), 60);
      el.addEventListener('click', stop, true);
      addEventListener('pointerup', off, { once: true });
      addEventListener('pointercancel', off, { once: true });
    };
    const put = (x: number, armed: boolean, letGo: boolean) => {
      if (!now.current.still) {
        el.style.transition = letGo ? 'transform .46s cubic-bezier(.2, 1.15, .3, 1)' : 'none';
        el.style.transform = x ? `translate3d(${x.toFixed(1)}px, 0, 0)` : '';
      }
      now.current.onPull?.(x, armed, letGo);
    };
    const down = (e: PointerEvent) => {
      if (e.pointerType === 'mouse' || !e.isPrimary) return;
      g = { id: e.pointerId, x: e.clientX, y: e.clientY, t: e.timeStamp, way: '', x1: e.clientX, v: 0, armed: false };
      clearTimeout(timer);
      if (now.current.hold)
        timer = window.setTimeout(() => {
          if (!g || g.way) return;
          g = null;
          held = performance.now();
          swallow();
          buzz(true);
          now.current.hold?.({ clientX: e.clientX, clientY: e.clientY });
        }, 430);
    };
    const move = (e: PointerEvent) => {
      if (!g || e.pointerId !== g.id) return;
      const dx = e.clientX - g.x;
      const dy = e.clientY - g.y;
      if (!g.way) {
        if (Math.hypot(dx, dy) < 9) return;
        clearTimeout(timer);
        const { left, right, up } = now.current;
        const side = Math.abs(dx) > Math.abs(dy) * 1.25;
        if (side && (dx < 0 ? left : right)) {
          g.way = 'h';
          el.setPointerCapture(g.id);
        } else if (!side && dy < 0 && up) {
          g.way = 'v';
          el.setPointerCapture(g.id);
        } else return void (g = null);
      }
      awake(400);
      const dt = Math.max(1, e.timeStamp - g.t);
      g.v = g.v * 0.6 + ((e.clientX - g.x1) / dt) * 0.4;
      g.x1 = e.clientX;
      g.t = e.timeStamp;
      if (g.way === 'v') return;
      const at = now.current.at || 64;
      const can = dx < 0 ? now.current.left : now.current.right;
      // It follows the finger up to where it counts, then holds back.
      const far = Math.abs(dx);
      const x = Math.sign(dx) * (can ? (far < at || now.current.free ? far : at + (far - at) * 0.32) : far * 0.18);
      const armed = !!can && far >= at;
      if (armed !== g.armed) (g.armed = armed) && buzz();
      put(x, armed, false);
    };
    const end = (e: PointerEvent) => {
      clearTimeout(timer);
      if (!g || e.pointerId !== g.id) return;
      const s = g;
      g = null;
      if (!s.way) return;
      swallow();
      const dx = e.clientX - s.x;
      if (s.way === 'v') return void (e.type === 'pointerup' && s.y - e.clientY > 34 && now.current.up?.());
      const flick = Math.abs(s.v) > 0.55 && Math.sign(s.v) === Math.sign(dx) && Math.abs(dx) > 24;
      const go = e.type === 'pointerup' && (s.armed || flick);
      put(0, false, true);
      if (go) (dx < 0 ? now.current.left : now.current.right)?.();
    };
    el.addEventListener('pointerdown', down);
    el.addEventListener('pointermove', move);
    el.addEventListener('pointerup', end);
    el.addEventListener('pointercancel', end);
    return () => {
      clearTimeout(timer);
      el.removeEventListener('pointerdown', down);
      el.removeEventListener('pointermove', move);
      el.removeEventListener('pointerup', end);
      el.removeEventListener('pointercancel', end);
    };
  }, []);
  return ref;
}

export interface Side {
  icon: IconName;
  label: string;
  run: () => void;
}
/** Something you can pull sideways to do a thing. What will happen shows in the room it leaves. */
export function Pull({ left, right, hold, children, className = '' }: { left?: Side | null; right?: Side | null; hold?: Touch['hold']; children: React.ReactNode; className?: string }) {
  const box = useRef<HTMLDivElement>(null);
  const ref = useTouch<HTMLDivElement>({
    left: left?.run,
    right: right?.run,
    hold,
    onPull: (x, armed, letGo) => {
      const b = box.current;
      if (!b) return;
      b.dataset.way = letGo ? b.dataset.way : x < 0 ? 'left' : 'right';
      b.toggleAttribute('data-on', armed);
      b.style.setProperty('--pull', letGo ? '0' : String(Math.min(1, Math.abs(x) / 64)));
    },
  });
  if (!touch) return <>{children}</>;
  return (
    <div ref={box} className={`pull ${className}`}>
      {right && (
        <span className="pull-hint right" aria-hidden>
          <Icon name={right.icon} size={20} />
        </span>
      )}
      {left && (
        <span className="pull-hint left" aria-hidden>
          <Icon name={left.icon} size={20} />
        </span>
      )}
      <div ref={ref} className="pull-it">
        {children}
      </div>
    </div>
  );
}
