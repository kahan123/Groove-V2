'use client';

import React, { createContext, useContext, useEffect, useRef, useState } from 'react';
import { cover } from '../lib/covers';
import { Band, SONGS } from '../lib/band';
import { Sea, type Pool } from '../water/liquid';
import { Mirror, Spring } from '../water/mirror';

export { Spring };
/** What moves the water here: the band when it plays, otherwise a slow, calm pulse. */
export const pulse = { level: 0, hit: 0, bass: 0, life: 0 };
let player: Band | null = null;
/** The little band that plays on this page. */
export const band = () => (player ||= new Band());
type Tick = (dt: number) => void;
class World {
  mirror: Mirror | null = null;
  sea: Sea | null = null;
  readonly ticks = new Set<Tick>();
}
const W = new World();
const Ctx = createContext<Sea | null>(null);
export const ripple = (x: number, y: number, force = 1) => {
  W.sea?.ripple(x, y, force);
  const p = W.mirror?.under(x, y);
  if (p) W.mirror?.splash(p[0], p[1], 0.02 + force * 0.035);
};
export const mirror = () => W.mirror;
const still = () => matchMedia('(prefers-reduced-motion: reduce)').matches;

export function Water({ children }: { children: React.ReactNode }) {
  const mir = useRef<HTMLCanvasElement>(null);
  const under = useRef<HTMLCanvasElement>(null);
  const over = useRef<HTMLCanvasElement>(null);
  const [sea, setSea] = useState<Sea | null>(null);
  useEffect(() => {
    // A phone without WebGL 2, or one that runs out of memory, keeps the page: plain buttons on a quiet background.
    const page = document.documentElement;
    let m: Mirror;
    let s: Sea;
    if (!document.createElement('canvas').getContext('webgl2')) return void page.classList.add('still');
    try {
      m = W.mirror = new Mirror(mir.current!, async (u) => u);
      s = W.sea = new Sea(under.current!, over.current!);
    } catch {
      W.mirror = null;
      W.sea = null;
      return;
    }
    // Twelve covers from six paintings, the second time round in another light.
    m.items = Array.from({ length: SONGS.length * 2 }, (_, i) => {
      const c = document.createElement('canvas');
      c.width = c.height = 512;
      const g = c.getContext('2d')!;
      if (i >= SONGS.length) g.filter = 'hue-rotate(110deg)';
      g.drawImage(cover(i % SONGS.length), 0, 0, 512, 512);
      return { id: `c${i}`, url: c.toDataURL('image/jpeg', 0.88) };
    });
    m.pose = 'shelf';
    m.colour([0.2, 0.55, 0.78]);
    m.pos.x = -2;
    m.pos.to = 2;
    setSea(s);
    let raf = 0;
    let last = 0;
    let n = 0;
    const lost = () => {
      cancelAnimationFrame(raf);
      delete page.dataset.water;
    };
    const sheets = [mir.current!, under.current!, over.current!];
    sheets.forEach((c) => c.addEventListener('webglcontextlost', lost));
    const loop = (t: number) => {
      raf = requestAnimationFrame(loop);
      const dt = Math.min(60, t - (last || t - 16));
      last = t;
      if (document.hidden) return;
      const b = band();
      if (b.playing) Object.assign(pulse, b.read(dt));
      else {
        const beat = Math.pow(1 - ((t / 1400) % 1), 4);
        pulse.level = 0.25 + 0.1 * Math.sin(t / 900);
        pulse.hit = beat * 0.55;
        pulse.bass = beat * 0.4;
        pulse.life = 0.6;
      }
      const a = Math.min(1, scrollY / (innerHeight * 0.75));
      m.away += (a - m.away) * 0.2;
      m.day = document.documentElement.dataset.theme === 'light';
      m.shift.x += ((innerWidth > 1000 ? innerWidth * 0.13 : 0) - m.shift.x) * 0.1;
      W.ticks.forEach((f) => f(dt));
      // Below the covers the water is only a background: a third of the frames is plenty.
      if (a < 0.98 || n++ % 3 === 0) m.frame(a < 0.98 ? dt : dt * 3, pulse, null);
      if (!page.dataset.water) page.dataset.water = 'on';
      const c = m.tint;
      s.tint = [Math.min(1, c[0] * 1.55 + 0.05), Math.min(1, c[1] * 1.55 + 0.05), Math.min(1, c[2] * 1.55 + 0.07)];
      s.day += ((m.day ? 1 : 0) - s.day) * 0.08;
      s.frame(dt, pulse);
    };
    raf = requestAnimationFrame(loop);
    const touch = (e: PointerEvent) => !still() && ripple(e.clientX, e.clientY, 0.8);
    let at = 0;
    const move = (e: PointerEvent) => {
      if (still() || e.timeStamp - at < 130) return;
      at = e.timeStamp;
      ripple(e.clientX, e.clientY, 0.14);
    };
    addEventListener('pointerdown', touch, { passive: true });
    addEventListener('pointermove', move, { passive: true });
    return () => {
      cancelAnimationFrame(raf);
      sheets.forEach((c) => c.removeEventListener('webglcontextlost', lost));
      delete page.dataset.water;
      removeEventListener('pointerdown', touch);
      removeEventListener('pointermove', move);
    };
  }, []);
  return (
    <>
      <canvas ref={mir} className="liquid" style={{ zIndex: 0 }} aria-hidden />
      <canvas ref={under} className="liquid" style={{ zIndex: 1 }} aria-hidden />
      <Ctx.Provider value={sea}>
        <div className="relative z-[2]">{children}</div>
      </Ctx.Provider>
      <canvas ref={over} className="liquid" style={{ zIndex: 5 }} aria-hidden />
    </>
  );
}
export function useTick(f: Tick) {
  const r = useRef(f);
  r.current = f;
  useEffect(() => {
    const t: Tick = (dt) => r.current(dt);
    W.ticks.add(t);
    return () => void W.ticks.delete(t);
  }, []);
}
export function usePool<E extends HTMLElement>(pool: Pool, tick?: (p: Pool, el: E, dt: number) => void) {
  const ref = useRef<E>(null);
  const sea = useContext(Ctx);
  const live = useRef<Pool>({ ...pool, a: [...pool.a], b: [...pool.b] });
  useEffect(() => (ref.current && sea ? sea.pool(ref.current, live.current) : undefined), [sea]);
  useTick((dt) => ref.current && tick?.(live.current, ref.current, dt));
  return ref;
}
/** A drop you press. */
export function useDrop<E extends HTMLElement>(filled: boolean) {
  const squash = useRef(new Spring(0, 420, 15));
  const fill = useRef(new Spring(filled ? 2 : 0, 190, 22));
  fill.current.to = filled ? 2 : 0;
  const ref = usePool<E>({ kind: 'drop', a: [0, 0, 20, 20], b: [filled ? 2 : 0, 0, 1, 0], bleed: 14 }, (p, el, dt) => {
    p.a[2] = el.offsetWidth / 2;
    p.a[3] = el.offsetHeight / 2;
    p.b[0] = fill.current.step(dt);
    p.b[3] = squash.current.step(dt);
  });
  const press = { onPointerDown: () => void (squash.current.to = 1), onPointerUp: () => void (squash.current.to = 0), onPointerLeave: () => void (squash.current.to = 0) };
  return { ref, press };
}
