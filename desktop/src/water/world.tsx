import React, { createContext, useContext, useEffect, useLayoutEffect, useRef, useState, useSyncExternalStore } from 'react';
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

/*
 * A phone whose graphics can't hold the water, or has shown it falls over drawing it, gets the same screens with
 * ordinary pictures and ordinary buttons. The app decides that before the page opens (LastCrash.kt); the page can too.
 */
const KEY = 'groove.plain';
let plain = /[?&]plain=1/.test(location.search) || localStorage.getItem(KEY) === '1';
const plainEars = new Set<() => void>();
export const isPlain = () => plain;
const turnPlain = (on: boolean) => {
  if (plain === on) return;
  plain = on;
  plainEars.forEach((f) => f());
};
const goPlain = () => turnPlain(true);
/** Your own choice, in Settings. */
export const setPlain = (on: boolean) => {
  localStorage.setItem(KEY, on ? '1' : '0');
  (bridge().window as { plain?: (on: boolean) => void }).plain?.(on);
  turnPlain(on);
};
export const usePlain = () => useSyncExternalStore((f) => (plainEars.add(f), () => void plainEars.delete(f)), isPlain);
export const useWet = () => {
  const wet = useContext(Wet);
  return !usePlain() && wet;
};

/** Phones take the graphics away from an app that isn't in front. The water is then made anew, once it can be seen. */
function useRounds(...cv: React.RefObject<HTMLCanvasElement | null>[]) {
  const [round, setRound] = useState(0);
  useEffect(() => {
    let waiting = false;
    const again = () => {
      if (!waiting || document.hidden) return;
      waiting = false;
      if (round >= 5) goPlain();
      setRound(round + 1);
    };
    const lost = (e: Event) => {
      e.preventDefault();
      waiting = true;
      setTimeout(again, 300);
    };
    const all = cv.map((c) => c.current).filter(Boolean) as HTMLCanvasElement[];
    all.forEach((c) => c.addEventListener('webglcontextlost', lost));
    document.addEventListener('visibilitychange', again);
    return () => {
      waiting = false;
      all.forEach((c) => c.removeEventListener('webglcontextlost', lost));
      document.removeEventListener('visibilitychange', again);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [round]);
  return round;
}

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
  const round = useRounds(cv);
  const dry = usePlain();
  useEffect(() => {
    if (dry) return;
    const s = new Sea(cv.current!);
    if (!s.ok) return goPlain();
    setSea(s);
    // Back from behind the keyboard: the shapes return with the words.
    const wake = () => (s.again(), awake(400));
    addEventListener('groove:keys', wake);
    const off = onFrame((f, dt) => {
      if (document.hidden) return;
      s.tint = stage.sea?.tint || s.tint;
      s.day = stage.sea?.day || 0;
      s.frame(dt, { level: f.level * f.life, hit: f.hit * f.life }, stage.mirror?.flow ?? 0);
    });
    return () => {
      off();
      removeEventListener('groove:keys', wake);
    };
  }, [round, dry]);
  return (
    <div className={className} style={{ position: 'relative', ...style }}>
      {!dry && <canvas key={round} ref={cv} className="liquid" style={{ position: 'absolute' }} aria-hidden />}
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
  const [sea, setSea] = useState<Sea | null>(null);
  const lyr = useRef({ lines: [] as { timeMs: number; text: string }[], off: 0, now: null as Track | null });
  lyr.current = { lines: e.lyrics?.syncedLines || [], off: e.lyricsOffsetMs, now: e.currentTrack || null };
  const day = e.theme === 'light';
  const dayRef = useRef(day);
  dayRef.current = day;
  useEffect(() => awake(1500), [day, e.currentTrack?.id]);
  const round = useRounds(mir, under);
  const dry = usePlain();

  useEffect(() => {
    const before = stage.mirror;
    const m = (stage.mirror = new Mirror(mir.current!, async (u) => (u.startsWith('https://') ? (await bridge().music.fetchArtworkDataUrl(u).catch(() => null)) || u : u), !dry));
    const s = (stage.sea = new Sea(under.current!, !dry));
    if (before) {
      // Made anew: the camera is where it was, and the water keeps its colour.
      m.pos.x = before.pos.x;
      m.pos.to = before.pos.to;
      m.colour(tinted);
    }
    if (!m.ok || !s.ok) goPlain();
    setSea(s);
    awake(1500);
    let line = -1;
    let lines = lyr.current.lines;
    let owed = 0;
    let resting_ = false;
    let last = 0;
    let seen = 0;
    // If the app closes while the first pictures are drawn, the next start knows about it.
    const told = dry ? undefined : (bridge().window as { drawing?: (safe: boolean) => void }).drawing;
    told?.(false);
    const fine = () => {
      if (seen >= 0) told?.(true);
      seen = -1;
    };
    document.addEventListener('visibilitychange', fine);
    const off = onFrame((f: Frame, dt) => {
      if (document.hidden) return;
      if (seen >= 0 && (seen += dt) > 9000) fine();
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
      if (!m.ok) {
        if (m.glide(dt)) awake(160);
        return;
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
    return () => {
      off();
      document.removeEventListener('visibilitychange', fine);
    };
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
  }, [round, dry]);

  useTint(e.currentTrack?.artworkUrl);
  return (
    <>
      <canvas key={`m${round}${dry}`} ref={mir} className="liquid" style={{ zIndex: 0, display: dry ? 'none' : undefined }} aria-hidden />
      <canvas key={`s${round}${dry}`} ref={under} className="liquid" style={{ zIndex: 1, display: dry ? 'none' : undefined }} aria-hidden />
      {dry && <PlainWater />}
      <SeaCtx.Provider value={sea}>{sea && children}</SeaCtx.Provider>
    </>
  );
}

/** The covers as ordinary pictures over a still colour. They follow your finger like the ones on the water. */
function PlainWater() {
  const box = useRef<HTMLDivElement>(null);
  const [view, setView] = useState<{ mid: number; items: Standing[] }>({ mid: 0, items: [] });
  useEffect(() => {
    let was = '';
    return onFrame(() => {
      const m = stage.mirror;
      const el = box.current;
      if (!m || !el || document.hidden) return;
      const n = stage.now;
      const show = !!n && !n.covered && (n.pose === 'shelf' || n.pose === 'near');
      const items = show ? n.items : [];
      const c = items.length;
      const mid = Math.round(m.pos.x);
      const key = `${mid}|${c}|${c ? items[((mid % c) + c) % c]?.id : ''}`;
      if (key !== was) (was = key), setView({ mid, items });
      const near = n?.pose === 'near';
      const side = Math.min(innerWidth * (near ? 0.78 : 0.62), innerHeight * (near ? 0.42 : 0.35));
      el.style.setProperty('--side', `${Math.round(side)}px`);
      el.style.setProperty('--at', near ? '33%' : '41%');
      el.style.opacity = String(Math.max(0, 1 - (n?.away || 0) * 1.25));
      for (const k of el.children as unknown as HTMLElement[]) {
        const d = Number(k.dataset.i) - m.pos.x;
        const far = Math.min(2, Math.abs(d));
        k.style.transform = `translate3d(${(d * side * (near ? 1.16 : 0.86)).toFixed(1)}px, 0, 0) scale(${(1 - far * 0.16).toFixed(3)})`;
        k.style.opacity = String(Math.max(0, 1 - far * (near ? 0.6 : 0.42)));
        k.style.zIndex = String(10 - Math.round(far * 4));
      }
    });
  }, []);
  const c = view.items.length;
  return (
    <div className="plain-water" aria-hidden>
      <div ref={box}>
        {[-2, -1, 0, 1, 2].map((j) => {
          const i = view.mid + j;
          if (!c || (c < 9 && (i < 0 || i >= c)) || (c < 5 && Math.abs(j) > 1)) return null;
          const s = view.items[((i % c) + c) % c];
          let h = 0;
          for (const ch of s.id) h = (h * 31 + ch.charCodeAt(0)) >>> 0;
          return (
            <span key={i} data-i={i} style={{ background: `linear-gradient(145deg, hsl(${h % 360} 62% 58%), hsl(${(h + 70) % 360} 70% 22%))` }}>
              {s.url && <img src={s.url} alt="" draggable={false} onError={(ev) => void (ev.currentTarget.style.display = 'none')} />}
            </span>
          );
        })}
      </div>
    </div>
  );
}

const asked: { id: number; url: string }[] = [];
let tinted: readonly number[] = [0.2, 0.55, 0.78];
let ids = 0;
let base: string | null = null;
const pour = (rgb: readonly number[]) => {
  tinted = rgb;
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
