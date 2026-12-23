import { useEffect, useState } from 'react';
import type { Track } from '../../electron/types';
import { SR, type SongAnalysis } from '../audio/analysis';
import AnalysisWorker from '../audio/analysis.worker?worker&inline';

/*
 * Analyses songs in the background, one at a time, and remembers the result on this PC. The audio is
 * the copy Groove already keeps in its song cache; nothing is uploaded.
 */
const mem = new Map<string, SongAnalysis>();
const jobs = new Map<string, Promise<SongAnalysis | null>>();
const subs = new Set<(id: string) => void>();

let dbP: Promise<IDBDatabase | null> | null = null;
const db = () =>
  (dbP ??= new Promise((res) => {
    const r = indexedDB.open('groove-song-maps', 2);
    r.onupgradeneeded = () => {
      if (!r.result.objectStoreNames.contains('maps')) r.result.createObjectStore('maps');
    };
    r.onsuccess = () => res(r.result);
    r.onerror = () => res(null);
  }));
async function load(id: string): Promise<SongAnalysis | null> {
  const d = await db();
  if (!d) return null;
  return new Promise((res) => {
    const q = d.transaction('maps').objectStore('maps').get(id);
    q.onsuccess = () => res(q.result?.v === 2 ? q.result : null);
    q.onerror = () => res(null);
  });
}
async function save(id: string, a: SongAnalysis) {
  const d = await db();
  d?.transaction('maps', 'readwrite').objectStore('maps').put(a, id);
}

let worker: Worker | null = null;
interface Heard {
  id: string;
  a?: SongAnalysis;
  words?: number[][];
}
const waiting = new Map<string, (a: Heard | null) => void>();
function work(id: string, pcm: Float32Array, lines?: { timeMs: number; text: string }[]): Promise<Heard | null> {
  if (!worker) {
    worker = new AnalysisWorker();
    worker.onmessage = (ev: MessageEvent<Heard>) => {
      waiting.get(ev.data.id)?.(ev.data);
      waiting.delete(ev.data.id);
    };
    // It stopped altogether: let everyone waiting go, and start a new one next time.
    worker.onerror = () => {
      worker?.terminate();
      worker = null;
      for (const f of waiting.values()) f(null);
      waiting.clear();
    };
  }
  return new Promise((res) => {
    waiting.set(id, res);
    worker!.postMessage({ id, pcm, lines }, [pcm.buffer as ArrayBuffer]);
  });
}

/** A song's sound as one channel at 22 kHz, or null when it's too long to be a song. */
async function pcmOf(t: Track): Promise<Float32Array | null> {
  const m = window.grooveDesktop.music;
  if (t.sourceType === 'STREAM') await m.warm(t);
  const buf = await (await fetch(await m.getPlaybackUrl(t))).arrayBuffer();
  // Decoding straight to mono-ready 22 kHz keeps a song around 20 MB instead of 100.
  const audio = await new OfflineAudioContext(1, 1, SR).decodeAudioData(buf);
  if (audio.duration * 1000 > MAX_MS) return null;
  const pcm = new Float32Array(audio.length);
  for (let c = 0; c < audio.numberOfChannels; c++) {
    const ch = audio.getChannelData(c);
    for (let i = 0; i < pcm.length; i++) pcm[i] += ch[i] / audio.numberOfChannels;
  }
  return pcm;
}

/** Listens to a song for when each word is sung (behind any song being analysed). */
export function listenForWords(t: Track, lines: { timeMs: number; text: string }[]): Promise<number[][] | null> {
  if (t.durationMs > MAX_MS) return Promise.resolve(null);
  const turn = chain.then(async () => {
    const pcm = await pcmOf(t);
    return pcm ? (await work(`words:${t.id}`, pcm, lines))?.words || null : null;
  });
  chain = turn.catch(() => {});
  return turn;
}

let chain: Promise<unknown> = Promise.resolve();
const MAX_MS = 15 * 60_000; // hour-long mixes stay unanalysed

/** The song's map, from memory, disk, or by analysing it now (queued behind any running one). */
export function mapSong(t: Track): Promise<SongAnalysis | null> {
  const known = mem.get(t.id);
  if (known) return Promise.resolve(known);
  const running = jobs.get(t.id);
  if (running) return running;
  const job = (async () => {
    const saved = await load(t.id);
    if (saved) return saved;
    if (t.durationMs > MAX_MS) return null;
    const turn = chain.then(async () => {
      const pcm = await pcmOf(t);
      return pcm ? (await work(t.id, pcm))?.a || null : null;
    });
    chain = turn.catch(() => {});
    const a = await turn;
    if (a) void save(t.id, a);
    return a;
  })()
    .then((a) => {
      if (a) {
        mem.set(t.id, a);
        subs.forEach((s) => s(t.id));
      }
      return a;
    })
    .catch(() => null)
    .finally(() => jobs.delete(t.id));
  jobs.set(t.id, job);
  return job;
}

export const songMapNow = (id?: string | null) => (id ? mem.get(id) || null : null);

/** The current map of a song (null until it's known). Asks for it when `want` is set. */
export function useSongMap(t: Track | null | undefined, want = true): SongAnalysis | null {
  const [, bump] = useState(0);
  const id = t?.id;
  useEffect(() => {
    if (!t) return;
    const s = (x: string) => x === t.id && bump((n) => n + 1);
    subs.add(s);
    // Let playback start first: the song matters more than its picture.
    const timer = want && !mem.has(t.id) ? window.setTimeout(() => void mapSong(t), 1200) : 0;
    return () => {
      subs.delete(s);
      clearTimeout(timer);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id, want]);
  return songMapNow(id);
}
