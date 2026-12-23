import { analyze } from './analysis';
import { wordTimes } from './wordTimes';

self.onmessage = (ev: MessageEvent<{ id: string; pcm: Float32Array; lines?: { timeMs: number; text: string }[] }>) => {
  const { id, pcm, lines } = ev.data;
  const say = (m: unknown, move: Transferable[] = []) => (self as unknown as Worker).postMessage(m, move);
  try {
    if (lines) return say({ id, words: wordTimes(pcm, lines) });
    const a = analyze(pcm);
    say({ id, a }, [a.peaks.buffer as ArrayBuffer, a.beatsMs.buffer as ArrayBuffer]);
  } catch (err) {
    say({ id, error: String(err) });
  }
};
