import { useSyncExternalStore } from 'react';
import type { Track } from '../electron/types';
import type { SnippetState } from '../src/engine/snippet';
import { ask, hear } from './native';

/* Parts of songs on a phone: the app's own second player does the work (same calls as engine/snippet.ts). */
export type { SnippetState };
let state: SnippetState = { key: null, track: null, startMs: 0, endMs: 0, positionMs: 0, playing: false, loading: false, finishedKey: null };
const listeners = new Set<() => void>();
const set = (patch: Partial<SnippetState>) => {
  state = { ...state, ...patch };
  listeners.forEach((l) => l());
};
let onEnd: (() => void) | null = null;
let ended = '';
let wrong: ((e: Error) => void) | null = null;
hear('snippet', (s) => {
  if (s.key !== state.key) return;
  set({ startMs: s.startMs || state.startMs, endMs: s.endMs || state.endMs, positionMs: s.positionMs, playing: s.playing, loading: s.loading, finishedKey: s.finishedKey });
  if (s.error) wrong?.(new Error('This part won’t play right now.'));
  if (s.finishedKey && s.finishedKey === s.key && ended !== s.key) {
    ended = s.key;
    onEnd?.();
  } else if (s.playing) ended = '';
});
export const useSnippet = () => useSyncExternalStore((l) => (listeners.add(l), () => listeners.delete(l)), () => state);
export const snippetState = () => state;
export function registerMainPause() {}
export async function prepareSnippet(key: string, t: Track, startMs: number, endMs: number): Promise<boolean> {
  await ask('partReady', key, t, startMs, endMs).catch(() => {});
  return true;
}
export function preloadSnippet(t: Track, startMs: number) {
  void ask('partWarm', t, startMs + 40_000).catch(() => {});
}
export async function playSnippet(key: string, track: Track, startMs: number, endMs: number, opts: { loop?: boolean; onEnd?: () => void } = {}) {
  onEnd = opts.loop ? () => void ask('partAgain') : opts.onEnd || null;
  ended = '';
  set({ key, track, startMs, endMs, positionMs: startMs, playing: false, loading: true, finishedKey: null });
  await new Promise<void>((ok, no) => {
    wrong = no;
    ask('part', key, track, startMs, endMs).then(() => ok(), no);
  });
}
export const pauseSnippet = () => void ask('partPause');
export const resumeSnippet = () => ask('partResume');
export const replaySnippet = () => void ask('partAgain');
export function stopSnippet() {
  onEnd = null;
  set({ key: null, playing: false, loading: false });
  void ask('partStop');
}
