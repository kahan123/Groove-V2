import type { Track } from '../../electron/types';

/*
 * The song you're about to press gets its address and first seconds ahead of time, so it starts sooner: the
 * one under your finger, and now and then a guess (the top of a search, the cover you stopped at on Home).
 * Every one of these is a question to YouTube, which blocks connections that ask too much, so guesses are few.
 */
const GUESSES = 12;
const HOUR = 3_600_000;
let guessed: number[] = [];
const KEEP_MS = 3 * 3_600_000;
const asked = new Map<string, number>();
let busy = 0;
const line: Track[] = [];

function next() {
  while (busy < 2 && line.length) {
    const t = line.shift()!;
    busy++;
    void (window.grooveDesktop.music.soon?.(t) ?? Promise.resolve())
      .catch(() => asked.delete(t.id)) // A bad moment: it may be asked for again.
      .finally(() => {
        busy--;
        next();
      });
  }
}
/** `now` is for a finger already on the song: it goes before the guesses. */
export function soon(t: Track | null | undefined, now = false) {
  if (!t || t.sourceType !== 'STREAM' || !navigator.onLine) return;
  if (Date.now() - (asked.get(t.id) || 0) < KEEP_MS) return;
  if (!now) {
    guessed = guessed.filter((at) => Date.now() - at < HOUR);
    if (guessed.length >= GUESSES) return;
    guessed.push(Date.now());
  }
  asked.set(t.id, Date.now());
  if (now) line.unshift(t);
  else line.push(t);
  // Guesses pile up while you scroll; only the latest few are worth it.
  for (const old of line.splice(4)) asked.delete(old.id);
  next();
}
