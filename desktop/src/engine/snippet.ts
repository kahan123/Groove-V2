import { useSyncExternalStore } from 'react';
import type { Track } from '../../electron/types';

/*
 * A second, small player for parts of songs: lyric clips in chats and the Hooks feed. It never
 * touches the queue. The main player is paused while a part plays.
 */

export interface SnippetState {
  key: string | null;
  track: Track | null;
  startMs: number;
  endMs: number;
  positionMs: number;
  playing: boolean;
  loading: boolean;
  /** Set when the part played to its end (not stopped). */
  finishedKey: string | null;
}

let state: SnippetState = { key: null, track: null, startMs: 0, endMs: 0, positionMs: 0, playing: false, loading: false, finishedKey: null };
const listeners = new Set<() => void>();
const set = (patch: Partial<SnippetState>) => {
  state = { ...state, ...patch };
  listeners.forEach((l) => l());
};
export const useSnippet = () =>
  useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => state
  );
export const snippetState = () => state;

const FADE_MS = 600;
let audio: HTMLAudioElement | null = null;
let raf = 0;
let pauseMain: (() => void) | null = null;
let loopIt = false;
let onEnd: (() => void) | null = null;

/** The engine registers how to pause the main player. */
export function registerMainPause(fn: () => void) {
  pauseMain = fn;
}

function tick() {
  if (!audio) return;
  const pos = audio.currentTime * 1000;
  const { startMs, endMs } = state;
  // Fade in at the start, out at the end.
  const fromStart = pos - startMs;
  const toEnd = endMs - pos;
  audio.volume = Math.max(0, Math.min(1, Math.min(fromStart / FADE_MS + 0.15, toEnd / FADE_MS)));
  if (pos >= endMs) {
    const key = state.key;
    if (loopIt) {
      audio.currentTime = startMs / 1000;
    } else {
      audio.pause();
      set({ playing: false, positionMs: endMs, finishedKey: key });
      onEnd?.();
      return;
    }
  }
  if (Math.abs(pos - state.positionMs) > 80) set({ positionMs: pos });
  raf = requestAnimationFrame(tick);
}

let request = 0;

function makeAudio(): HTMLAudioElement {
  const el = new Audio();
  el.preload = 'auto';
  // Reaching the end of the recording counts as reaching the end of the part.
  el.addEventListener('ended', () => {
    if (el !== audio || !state.key || !state.playing) return;
    cancelAnimationFrame(raf);
    const k = state.key;
    set({ playing: false, positionMs: state.endMs, finishedKey: k });
    onEnd?.();
  });
  return el;
}

function release(el: HTMLAudioElement | null) {
  if (!el) return;
  el.pause();
  el.removeAttribute('src');
  el.load();
}

/** Loads a part into an element, parked at its start. Null when it was overtaken or failed. */
async function loadInto(el: HTMLAudioElement, track: Track, startMs0: number, endMs0: number, alive: () => boolean): Promise<{ startMs: number; endMs: number } | null> {
  // YouTube only streams from the start, so a part in the middle needs the song read in first.
  if (startMs0 > 1000 && track.sourceType === 'STREAM') await window.grooveDesktop.music.warm(track).catch(() => false);
  if (!alive()) return null;
  const url = await window.grooveDesktop.music.getPlaybackUrl(track);
  if (!alive()) return null;
  el.src = url;
  el.volume = 0;
  await new Promise<void>((resolve, reject) => {
    const ok = () => (cleanup(), resolve());
    const bad = () => (cleanup(), reject(new Error('load')));
    const cleanup = () => {
      el.removeEventListener('loadedmetadata', ok);
      el.removeEventListener('error', bad);
    };
    el.addEventListener('loadedmetadata', ok);
    el.addEventListener('error', bad);
  });
  if (!alive()) return null;
  // Keep the part inside the recording (a guessed length can put it past the end).
  let startMs = startMs0;
  let endMs = endMs0;
  const realMs = Number.isFinite(el.duration) ? el.duration * 1000 : 0;
  if (realMs > 0 && endMs > realMs) {
    const len = endMs - startMs;
    endMs = Math.max(2_000, realMs - 250);
    startMs = Math.max(0, endMs - len);
  }
  el.currentTime = startMs / 1000;
  return { startMs, endMs };
}

/*
 * The next hook waits on a second element, already buffered at its start, so swiping to it starts
 * at once. Only one waits at a time.
 */
interface Standby {
  key: string;
  el: HTMLAudioElement;
  alive: boolean;
  ready: Promise<{ startMs: number; endMs: number } | null>;
}
let standby: Standby | null = null;

function dropStandby() {
  if (!standby) return;
  standby.alive = false;
  release(standby.el);
  standby = null;
}

/** Gets a part ready to start instantly when it's played next. Resolves once it's ready (or not). */
export function prepareSnippet(key: string, track: Track, startMs: number, endMs: number): Promise<boolean> {
  if (state.key === key) return Promise.resolve(true);
  if (standby?.key === key) return standby.ready.then(Boolean);
  dropStandby();
  const sb: Standby = { key, el: makeAudio(), alive: true, ready: Promise.resolve(null) };
  sb.ready = loadInto(sb.el, track, startMs, endMs, () => sb.alive).catch(() => null);
  standby = sb;
  return sb.ready.then(Boolean);
}

function haltCurrent() {
  cancelAnimationFrame(raf);
  if (audio) {
    audio.pause();
    audio.removeAttribute('src');
    audio.load();
  }
  onEnd = null;
}

export async function playSnippet(key: string, track: Track, startMs0: number, endMs0: number, opts: { loop?: boolean; onEnd?: () => void } = {}) {
  haltCurrent();
  const myRequest = ++request;
  loopIt = !!opts.loop;
  onEnd = opts.onEnd || null;
  pauseMain?.();
  set({ key, track, startMs: startMs0, endMs: endMs0, positionMs: startMs0, playing: false, loading: true, finishedKey: null });
  const current = () => state.key === key && myRequest === request;
  try {
    let range: { startMs: number; endMs: number } | null = null;
    if (standby?.key === key) {
      // It's been waiting: take it over.
      const sb = standby;
      standby = null;
      range = await sb.ready;
      if (!current()) {
        sb.alive = false;
        release(sb.el);
        return;
      }
      if (range) {
        release(audio);
        audio = sb.el;
      } else {
        sb.alive = false;
        release(sb.el);
      }
    }
    if (!range) {
      if (!audio) audio = makeAudio();
      range = await loadInto(audio, track, startMs0, endMs0, current);
      if (!range) return;
    }
    const el = audio!;
    set({ startMs: range.startMs, endMs: range.endMs, positionMs: range.startMs });
    if (Math.abs(el.currentTime * 1000 - range.startMs) > 300) el.currentTime = range.startMs / 1000;
    el.volume = 0;
    try {
      await el.play();
    } catch (err) {
      if ((err as Error)?.name !== 'AbortError' || !current()) throw err;
      await el.play(); // an interrupted start: once more
    }
    if (!current()) return;
    set({ playing: true, loading: false });
    cancelAnimationFrame(raf);
    raf = requestAnimationFrame(tick);
  } catch {
    if (!current()) return; // a newer part took over: not a failure
    set({ playing: false, loading: false });
    throw new Error('This part won’t play right now.');
  }
}

export function pauseSnippet() {
  if (audio && !audio.paused) audio.pause();
  cancelAnimationFrame(raf);
  set({ playing: false });
}

export async function resumeSnippet() {
  if (!audio || !state.key) return;
  pauseMain?.();
  if (audio.currentTime * 1000 >= state.endMs - 200) audio.currentTime = state.startMs / 1000;
  await audio.play().catch(() => {});
  set({ playing: true, finishedKey: null });
  cancelAnimationFrame(raf);
  raf = requestAnimationFrame(tick);
}

export function replaySnippet() {
  if (!audio || !state.key) return;
  audio.currentTime = state.startMs / 1000;
  void resumeSnippet();
}

export function stopSnippet() {
  haltCurrent();
  dropStandby();
  if (state.key) set({ key: null, track: null, playing: false, loading: false, positionMs: 0 });
}

/** Gets the next part ready ahead of time (its song, and its video picture when asked). */
const warmed = new Set<string>();
export function preloadSnippet(track: Track, _startMs: number, videoHeight?: number) {
  const k = `${track.id}:${videoHeight || 0}`;
  if (warmed.has(k) || track.sourceType !== 'STREAM') return;
  warmed.add(k);
  void window.grooveDesktop.music.warm(track, videoHeight).catch(() => warmed.delete(k));
}
