import React, { createContext, useContext, useEffect, useLayoutEffect, useRef, useState } from 'react';
import type { Track } from '../../electron/types';
import { awake, isAwake, linger } from '../engine/clock';
import { bridge, useEng } from '../engine/useEngine';
import { frame, onFrame, type Frame } from '../engine/frame';
import { paletteFor } from '../engine/palette';
import { Sea, type Pool } from './liquid';
import { inkOf, Mirror, type Pose, Spring, type Standing } from './mirror';

export { Spring };
export const still = () => matchMedia('(prefers-reduced-motion: reduce)').matches;
const phone = 'GrooveNative' in window;

/*
 * The water every screen stands over. Home and the open player look across it, at covers standing on it;
 * lists and forms look down at it, lying quietly under their cards. Screens say where the camera should
 * be; they don't draw it. When nothing is moving the water comes to rest, and nothing is drawn at all.
 */
export interface Scene {
  pose: Pose;
  items: Standing[];
  /** Which of the items the camera is at. */
  at: number;
  shift?: { x: number; y: number };
  away?: number;
  /** Something opaque hides the water: don't draw it. */
  covered?: boolean;
  /** Leave out the line standing on the water. */
  hush?: boolean;
}
class Stage {
  mirror: Mirror | null = null;
  sea: Sea | null = null;
  /** Newest last; the last one decides. */
  readonly scenes: { id: number; s: Scene }[] = [];
  private ids = 0;
  add(s: Scene) {
    const e = { id: ++this.ids, s };
    this.scenes.push(e);
    awake(1200);
    return { set: (n: Scene) => void (e.s = n), off: () => (awake(1200), void this.scenes.splice(this.scenes.indexOf(e), 1)) };
  }
  get now(): Scene | null {
    return this.scenes[this.scenes.length - 1]?.s || null;
  }
}
export const stage = new Stage();
(window as unknown as { grooveWater: Stage }).grooveWater = stage;
const SeaCtx = createContext<Sea | null>(null);
/** Inside Home, the open player and the tab bar, buttons are drops of liquid. Everywhere else they're buttons. */
export const Wet = createContext(false);

export const standing = (t: Pick<Track, 'id' | 'artworkUrl'>): Standing => ({ id: t.id, url: bigger(t.artworkUrl) });
/** YouTube Music covers come small; ask for one that's sharp when it fills the window. */
export const bigger = (u?: string | null, px = 544) => (u ? u.replace(/=w\d+-h\d+[^&]*$/, `=w${px}-h${px}-l90-rj`) : null);

const resting = (t: Track | null): Mirror['sunk'] => (t ? { item: standing(t), x: 0.5, y: 0.5, size: 1.05, show: 0.1, blur: 4.8 } : null);

/** Puts the camera somewhere for as long as this screen is up. */
export function useScene(s: Scene | null) {
  const ref = useRef<ReturnType<Stage['add']> | null>(null);
  const on = !!s;
  useLayoutEffect(() => {
    if (!on) return;
    ref.current = stage.add(s!);
    return () => {
      ref.current?.off();
      ref.current = null;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [on]);
  if (s) ref.current?.set(s);
  useLayoutEffect(() => {
    if (s) ref.current?.set(s);
  });
}

/** Gives an element a liquid shape. `tick` runs with the clock and moves it by changing its numbers. */
export function usePool<E extends HTMLElement>(pool: Pool, tick?: (p: Pool, el: E, dt: number, f: Frame) => void) {
  const ref = useRef<E>(null);
  const sea = useContext(SeaCtx);
  const run = useRef(tick);
  run.current = tick;
  const live = useRef<Pool>({ ...pool, a: [...pool.a], b: [...pool.b] });
  useEffect(() => {
    const el = ref.current;
    if (!el || !sea) return;
    const off = sea.pool(el, live.current);
    awake(900);
    let sum = 0;
    const stop = onFrame((f, dt) => {
      const p = live.current;
      run.current?.(p, el, dt, f);
      // Still on its way somewhere: keep the clock running until it arrives. A touch has already asked for full speed.
      const s = p.a[0] * 1.3 + p.a[1] + p.a[2] * 1.7 + p.a[3] * 1.1 + p.b[0] * 40 + p.b[1] * 30 + p.b[3] * 50;
      if (Math.abs(s - sum) > 0.05) linger(200);
      sum = s;
    });
    return () => {
      off();
      stop();
    };
  }, [sea]);
  return ref;
}

/** A small piece of water of its own, for the tab bar, so the big one can sleep. */
export function Lagoon({ children, className = '', style, wet = true }: { children: React.ReactNode; className?: string; style?: React.CSSProperties; wet?: boolean }) {
  const cv = useRef<HTMLCanvasElement>(null);
  const [sea, setSea] = useState<Sea | null>(null);
  useEffect(() => {
    const s = new Sea(cv.current!);
    setSea(s);
    return onFrame((f, dt) => {
      if (document.hidden) return;
      s.tint = stage.sea?.tint || s.tint;
      s.day = stage.sea?.day || 0;
      s.frame(dt, { level: f.level * f.life, hit: f.hit * f.life }, stage.mirror?.flow ?? 0);
    });
  }, []);
  return (
    <div className={className} style={{ position: 'relative', ...style }}>
      <canvas ref={cv} className="liquid" style={{ position: 'absolute' }} aria-hidden />
      <SeaCtx.Provider value={sea}>
        <Wet.Provider value={wet}>{children}</Wet.Provider>
      </SeaCtx.Provider>
    </div>
  );
}

const DPR = () => window.devicePixelRatio || 1;
export function World({ children }: { children: React.ReactNode }) {
  const e = useEng();
  const mir = useRef<HTMLCanvasElement>(null);
  const under = useRef<HTMLCanvasElement>(null);
  const [ready, setReady] = useState(false);
  const lyr = useRef({ lines: [] as { timeMs: number; text: string }[], off: 0, now: null as Track | null });
  lyr.current = { lines: e.lyrics?.syncedLines || [], off: e.lyricsOffsetMs, now: e.currentTrack || null };
  const day = e.theme === 'light';
  const dayRef = useRef(day);
  dayRef.current = day;
  useEffect(() => awake(1500), [day, e.currentTrack?.id]);

  useEffect(() => {
    const m = (stage.mirror = new Mirror(mir.current!, async (u) => (u.startsWith('https://') ? (await bridge().music.fetchArtworkDataUrl(u).catch(() => null)) || u : u)));
    const s = (stage.sea = new Sea(under.current!));
    setReady(true);
    let line = -1;
    let lines = lyr.current.lines;
    let owed = 0;
    let resting_ = false;
    let last = 0;
    return onFrame((f: Frame, dt) => {
      if (document.hidden) return;
      const n = stage.now;
      if (n) {
        m.pose = n.pose;
        if (n.items.length) m.items = n.items;
        m.away += ((n.away || 0) - m.away) * (1 - Math.pow(0.78, dt / 16.7));
        const sh = n.shift || { x: 0, y: 0 };
        const k = 1 - Math.pow(0.9, dt / 16.7);
        m.shift.x += (sh.x - m.shift.x) * k;
        m.shift.y += (sh.y - m.shift.y) * k;
        m.hush.to = n.hush ? 1 : 0;
        // Round a ring of covers, go the short way.
        const c = n.items.length;
        if (c >= 9) {
          const d = ((((n.at - m.pos.to + c / 2) % c) + c) % c) - c / 2;
          if (Math.abs(d) > 0.001) m.pos.to += d;
        } else if (c) m.pos.to = n.at;
      } else {
        // A list or a form: look down over open water.
        m.pose = 'down';
        const k = Math.pow(0.9, dt / 16.7);
        m.away *= k * k;
        m.shift.x *= k;
        m.shift.y *= k;
      }
      m.sunk = resting(lyr.current.now);
      m.day = dayRef.current;
      const looking = m.pose !== 'down' && (n?.away || 0) < 0.98;

      // Does the water have a reason to move? Then let it; if not, let it come to rest and stop drawing.
      const busy = m.busy();
      if (busy) awake(160);
      const cause = busy || isAwake() || f.life > 0.01;
      m.flow += ((cause ? 1 : 0) - m.flow) * (1 - Math.exp(-dt / (cause ? 220 : 1500)));
      const go = m.flow > 0.015 && !n?.covered;
      if (go) linger(200);
      const t = m.tint;
      s.tint = [Math.min(1, t[0] * 1.55 + 0.05), Math.min(1, t[1] * 1.55 + 0.05), Math.min(1, t[2] * 1.55 + 0.07)];
      s.day += ((dayRef.current ? 1 : 0) - s.day) * (1 - Math.pow(0.92, dt / 16.7));
      if (!go) {
        if (!resting_ && !n?.covered) {
          // One last picture, as sharp as this screen can show it.
          resting_ = true;
          m.want = Math.min(2, DPR()) * (looking ? 1 : 0.6);
          m.frame(1, { level: 0, hit: 0, bass: 0, life: 0 }, lineNow(f));
        }
        return s.frame(dt, { level: 0, hit: 0 }, 0);
      }
      resting_ = false;
      owed += dt;
      // Open water under a list is soft and slow: fifteen pictures a second at low detail is plenty.
      const now = performance.now();
      if (looking || busy || now - last > 62) {
        last = now;
        m.want = looking ? Math.min(phone ? 1.75 : 1.5, DPR()) : 0.6 * Math.min(1.5, DPR());
        m.frame(Math.min(90, owed), { level: f.level, hit: f.hit, bass: f.bass, life: f.life }, lineNow(f), isAwake() && dt > 26);
        owed = 0;
      }
      s.frame(dt, { level: f.level * f.life, hit: f.hit * f.life }, m.flow);
    });
    /** The line being sung, and how far through it we are. */
    function lineNow(f: Frame): { text: string; k: number } | null {
      const L = lyr.current;
      if (L.lines !== lines) {
        lines = L.lines;
        line = -1;
      }
      if (!lines.length) return null;
      const at = f.positionMs - L.off;
      while (line + 1 < lines.length && lines[line + 1].timeMs <= at) line++;
      while (line >= 0 && lines[line].timeMs > at) line--;
      if (line < 0) return null;
      const end = Math.min(lines[line + 1]?.timeMs ?? lines[line].timeMs + 5000, lines[line].timeMs + 9000);
      return { text: lines[line].text.trim() || '♪', k: Math.min(1, (at - lines[line].timeMs) / Math.max(400, end - lines[line].timeMs)) };
    }
  }, []);

  useTint(e.currentTrack?.artworkUrl);
  return (
    <>
      <canvas ref={mir} className="liquid" style={{ zIndex: 0 }} aria-hidden />
      <canvas ref={under} className="liquid" style={{ zIndex: 1 }} aria-hidden />
      <SeaCtx.Provider value={stage.sea}>{ready && children}</SeaCtx.Provider>
    </>
  );
}

const asked: { id: number; url: string }[] = [];
let ids = 0;
let base: string | null = null;
const pour = (rgb: readonly number[]) => {
  stage.mirror?.colour(rgb);
  document.documentElement.style.setProperty('--wa', inkOf(rgb));
  awake(1500);
};
/** The strongest colour of a cover, ready to be poured. */
export const waterOf = (url: string) => paletteFor(url).then((p) => p.light[0].map((v) => Math.pow(v, 0.6)));
const repaint = () => {
  const url = asked[asked.length - 1]?.url || base;
  if (!url) return void pour([0.2, 0.55, 0.78]);
  void waterOf(url).then((c) => (asked[asked.length - 1]?.url || base) === url && pour(c));
};
/** The colour of the water: the song that's on, unless a screen asks for its own. */
export function useTint(url?: string | null) {
  useEffect(() => {
    base = url || null;
    repaint();
  }, [url]);
}
export function useTintWhile(url?: string | null) {
  useEffect(() => {
    if (!url) return;
    const me = { id: ++ids, url };
    asked.push(me);
    repaint();
    return () => {
      asked.splice(asked.indexOf(me), 1);
      repaint();
    };
  }, [url]);
}
export { frame };
