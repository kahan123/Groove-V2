/*
 * Sing along: listens to your voice while the words go by and says how well you kept to them. It hears
 * when you sing, not how beautifully: each word is a hit when your voice starts near it, and long lines
 * count for holding on to the end. Nothing is recorded or sent anywhere.
 */
import { useCallback, useEffect, useRef, useState } from 'react';
import type { LyricLine } from '../../electron/types';
import { frame, onFrame } from './frame';

export interface SingScore {
  /** 0 to 100 so far. */
  score: number;
  /** The last line sung, 0 to 1, or null before the first. */
  line: number | null;
  lines: number;
}

/** One line: how many of its words had a voice near them. Pure. */
export function scoreLine(starts: number[], voiced: { at: number; on: boolean }[], from: number, to: number): number {
  if (!starts.length) return 0;
  const during = voiced.filter((v) => v.at >= from - 150 && v.at <= to + 150);
  if (during.length < 4) return 0;
  const hits = starts.filter((s) => during.some((v) => v.on && Math.abs(v.at - s) <= 260)).length / starts.length;
  const share = during.filter((v) => v.on).length / during.length;
  // Making a noise the whole way through isn't singing: words have edges.
  const edges = during.filter((v, i) => i && v.on !== during[i - 1].on).length;
  const steady = share > 0.96 && edges < 2 && starts.length > 4 ? 0.75 : 1;
  return Math.min(1, (hits * 0.75 + Math.min(1, share / 0.45) * 0.25) * steady);
}

export function useSingAlong(lines: LyricLine[] | null, words: number[][] | null, offsetMs: number, songId: string) {
  const [on, setOn] = useState(false);
  const [error, setError] = useState('');
  const [score, setScore] = useState<SingScore>({ score: 0, line: null, lines: 0 });
  const stopRef = useRef<() => void>(() => {});
  const start = useCallback(async () => {
    if (!lines?.length) return;
    setError('');
    let stream: MediaStream;
    // (On a phone, cancelling the echo would turn the music into a phone call. Headphones do it better.)
    try {
      stream = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: !('GrooveNative' in window), noiseSuppression: true, autoGainControl: false } });
    } catch {
      setError('Groove needs the microphone for this. Allow it and try again.');
      return;
    }
    const ctx = new AudioContext();
    const src = ctx.createMediaStreamSource(stream);
    const band = ctx.createBiquadFilter();
    band.type = 'bandpass';
    band.frequency.value = 700;
    band.Q.value = 0.5;
    const ear = ctx.createAnalyser();
    ear.fftSize = 1024;
    src.connect(band);
    band.connect(ear);
    const buf = new Float32Array(ear.fftSize);
    let floor = 0.006;
    let heard: { at: number; on: boolean }[] = [];
    let done = -1;
    let sum = 0;
    let n = 0;
    const off = onFrame((f) => {
      if (!f.playing) return;
      ear.getFloatTimeDomainData(buf);
      let e = 0;
      for (const v of buf) e += v * v;
      const rms = Math.sqrt(e / buf.length);
      // The room's own noise is learnt as it goes: quick to fall, slow to rise.
      floor = rms < floor ? floor * 0.9 + rms * 0.1 : floor * 0.9995 + rms * 0.0005;
      const now = f.positionMs - offsetMs;
      heard.push({ at: now, on: rms > Math.max(0.008, floor * 2.6) });
      if (heard.length > 1200) heard = heard.slice(-900);
      let i = -1;
      while (i + 1 < lines.length && lines[i + 1].timeMs <= now) i++;
      // A line is judged once the next has begun. Jumping about just moves the marker.
      if (i > 0 && i === done + 1 && done >= 0 && lines[done].text.trim()) {
        const from = lines[done].timeMs;
        const to = Math.min(lines[i].timeMs, from + 12_000);
        const count = lines[done].text.split(/\s+/).filter(Boolean).length;
        const starts = words?.[done]?.length ? words[done].slice(0, -1) : Array.from({ length: count }, (_, k) => from + ((to - from) * 0.85 * k) / count);
        const s = scoreLine(starts, heard, from, to);
        sum += s;
        n++;
        setScore({ score: Math.round((sum / n) * 100), line: s, lines: n });
      }
      done = i;
    });
    stopRef.current = () => {
      off();
      stream.getTracks().forEach((t) => t.stop());
      void ctx.close();
    };
    setScore({ score: 0, line: null, lines: 0 });
    setOn(true);
  }, [lines, words, offsetMs]);
  const stop = useCallback(() => {
    stopRef.current();
    stopRef.current = () => {};
    setOn(false);
  }, []);
  useEffect(() => stop, [songId, stop]);
  return { on, start, stop, score, error, atEnd: frame.durationMs > 0 && frame.positionMs > frame.durationMs - 1500 };
}
