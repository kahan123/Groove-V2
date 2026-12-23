/*
 * Word times for the song on screen: from Groove's server when someone's PC has already listened to it,
 * otherwise worked out here (Windows) and shared. Null while there are none: the lyrics then move
 * along each line evenly, as before.
 */
import { useEffect, useState } from 'react';
import type { LyricsData, Track } from '../../electron/types';
import { listenForWords } from './songMap';

const mem = new Map<string, number[][] | null>();

/** Changes when the words or their timing do, so times never land on other lyrics. */
export function textKey(l: LyricsData): string {
  let h = 2166136261;
  const s = l.syncedLines.map((x) => `${x.timeMs}:${x.text}`).join('\n');
  for (let i = 0; i < s.length; i++) h = Math.imul(h ^ s.charCodeAt(i), 16777619);
  return `${(h >>> 0).toString(36)}-${l.syncedLines.length}`;
}
const fits = (lines: unknown, l: LyricsData): lines is number[][] => Array.isArray(lines) && lines.length === l.syncedLines.length;

export function useWordTimes(track: Track | null | undefined, lyrics: LyricsData | null, on: boolean): number[][] | null {
  const [, bump] = useState(0);
  const key = track && lyrics?.syncedLines.length && lyrics.trackId === track.id ? `${track.id}|${textKey(lyrics)}` : null;
  useEffect(() => {
    if (!on || !key || !track || !lyrics || mem.has(key)) return;
    let gone = false;
    const social = window.grooveDesktop.cloud.social;
    const tag = key.slice(key.indexOf('|') + 1);
    const done = (w: number[][] | null) => {
      if (mem.size > 60) mem.delete(mem.keys().next().value as string);
      mem.set(key, w);
      if (!gone) bump((n) => n + 1);
    };
    void (async () => {
      const online = track.sourceType === 'STREAM';
      if (online) {
        const r = await social<{ lines: number[][] | null }>('GET', `/api/lyrics?videoId=${encodeURIComponent(track.id)}&words=${tag}`).catch(() => null);
        if (fits(r?.lines, lyrics)) return done(r!.lines);
      }
      if (gone) return;
      const heard = await listenForWords(track, lyrics.syncedLines).catch(() => null);
      if (!fits(heard, lyrics)) return done(null);
      done(heard);
      if (online) void social('POST', '/api/lyrics', { videoId: track.id, words: { textKey: tag, lines: heard } }).catch(() => {});
    })();
    return () => {
      gone = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key, on]);
  return key ? mem.get(key) || null : null;
}

/** How far through a line the singer is, 0..1 across its letters, for a sweep over the text. */
export function sung(line: string, times: number[], ms: number): number {
  const words = line.split(/(\s+)/);
  const letters = line.length || 1;
  let at = 0;
  let w = 0;
  for (const part of words) {
    if (!part) continue;
    if (/^\s+$/.test(part)) {
      at += part.length;
      continue;
    }
    const from = times[w];
    const to = times[w + 1] ?? from + 300;
    if (ms < from) return at / letters;
    if (ms < to) {
      // A word fills quickly and then holds, the way it is sung.
      const k = Math.min(1, (ms - from) / Math.max(90, Math.min(to - from, 420)));
      return (at + part.length * k) / letters;
    }
    at += part.length;
    w++;
  }
  return 1;
}
