import { useSyncExternalStore } from 'react';
import { matchSong } from './matchSong';
import type { Track } from '../../electron/types';

const bridge = () => window.grooveDesktop;

/*
 * Groove AI (Gemma on Groove's server). The keys never reach the app; it sends song details and
 * lyrics only.
 */

export interface AiSong {
  title: string;
  artist: string;
  energy?: number;
}
export interface DescribeResult {
  title: string;
  description: string;
  songs: AiSong[];
}
export interface TuneResult {
  keep: number[];
  add: AiSong[];
  note: string;
}
export interface MeaningAbout {
  about: string;
  mood: string;
  themes: string[];
  cached?: boolean;
}
export interface MeaningLine {
  meaning: string;
  words: { word: string; meaning: string }[];
}
export interface TranslateResult {
  translations: (string | null)[];
  romanized: (string | null)[] | null;
}
export interface DiaryResult {
  headline: string;
  days: { day: string; line: string }[];
  closing: string;
}
export interface BlendStory {
  why: string;
  name: string;
  description: string;
}
export interface PlaylistIdea {
  name: string;
  description: string;
  cover: string;
}
export interface QuizQuestion {
  song: number;
  title: string;
  artist: string;
  start: string;
  options: string[];
  answer: number;
}

/** Only what a song is — no account details. */
export const songInfo = (t: Track) => ({ id: t.id, title: t.title, artist: t.artist, album: t.album ?? null });

// ------------------------------------------------------------------ AI credits (daily quota)
export interface AiQuota {
  used: number;
  limit: number;
  remaining: number | null;
  unlimited: boolean;
  resetsAt: number;
}
let quota: AiQuota | null = null;
const quotaListeners = new Set<() => void>();
export function setAiQuota(q: AiQuota | null) {
  quota = q;
  quotaListeners.forEach((l) => l());
}
/** Today's AI credits; updated by every AI answer. */
export function useAiQuota(): AiQuota | null {
  return useSyncExternalStore(
    (l) => {
      quotaListeners.add(l);
      return () => quotaListeners.delete(l);
    },
    () => quota
  );
}
export async function refreshAiQuota() {
  try {
    const r = await bridge().cloud.ai<{ quota?: AiQuota }>('status', {});
    if (r?.quota) setAiQuota(r.quota);
  } catch {
    /* offline or signed out */
  }
}

async function call<T>(task: string, input: Record<string, unknown>): Promise<T> {
  try {
    const res = await bridge().cloud.ai<T & { quota?: AiQuota }>(task, input);
    if (res && typeof res === 'object' && 'quota' in res && res.quota) setAiQuota(res.quota);
    return res;
  } catch (err) {
    const msg = aiError(err);
    // The allowance ran out: refresh the ring so it shows zero.
    if (/allowance/i.test(msg)) void refreshAiQuota();
    throw new Error(msg);
  }
}

/** A readable message from an AI failure (strips Electron's "Error invoking remote method…"). */
export function aiError(err: unknown): string {
  const raw = err instanceof Error ? err.message : String(err || '');
  const msg = raw.replace(/^Error invoking remote method '[^']+': (Error: )?/, '').trim();
  if (/fetch failed|failed to connect|unable to resolve|no address|network|ENOTFOUND|ECONN/i.test(msg)) return 'This needs an internet connection.';
  return msg || 'Groove AI hit a problem. Try again.';
}

// ------------------------------------------------------------------ AI chat
export interface ChatSong {
  title: string;
  artist: string;
  why?: string;
}
export interface ChatTrack {
  id: string;
  title: string;
  artist: string;
  album?: string | null;
  artworkUrl?: string | null;
  durationMs?: number;
}
export interface ChatMessage {
  id: string;
  role: 'user' | 'assistant';
  text: string;
  songs: ChatSong[];
  tracks: ChatTrack[];
  playlist: { name: string; description: string; cover: string; songs: ChatSong[]; save: boolean; savedPlaylistId?: string } | null;
  followups: string[];
  createdAt: number;
  pending?: boolean;
}

/** A playable Track from what the chat stored. */
export function chatTrack(t: ChatTrack): Track {
  return {
    id: t.id,
    title: t.title,
    artist: t.artist,
    album: t.album ?? null,
    artworkUrl: t.artworkUrl ?? null,
    durationMs: t.durationMs || 0,
    sourceType: 'STREAM',
    streamQuality: { codec: 'OPUS', bitrateKbps: 160, isLossless: false },
    addedAt: Date.now(),
  };
}
export const toChatTrack = (t: Track): ChatTrack => ({ id: t.id, title: t.title, artist: t.artist, album: t.album ?? null, artworkUrl: t.artworkUrl ?? null, durationMs: t.durationMs });

export const chat = {
  history: () => call<{ messages: ChatMessage[] }>('chat_history', {}).then((r) => r.messages || []),
  send: (message: string) => call<{ userMessage: ChatMessage; message: ChatMessage }>('chat', { message }),
  /**
   * Sends a message and streams the reply: `onText` gets new words, `onCards` says songs or a
   * playlist are coming. Resolves with the finished messages.
   */
  stream: async (message: string, on: { onText: (text: string) => void; onCards: (kind: 'songs' | 'playlist') => void; onReset: () => void }) => {
    let done: { userMessage: ChatMessage; message: ChatMessage } | null = null;
    let failed: string | null = null;
    try {
      await bridge().cloud.aiChatStream(message, (evt) => {
        if (evt.t === 'delta') on.onText(String(evt.text || ''));
        else if (evt.t === 'cards') on.onCards(evt.kind === 'playlist' ? 'playlist' : 'songs');
        else if (evt.t === 'reset') on.onReset();
        else if (evt.t === 'done') {
          done = evt as unknown as { userMessage: ChatMessage; message: ChatMessage };
          const q = (evt as { quota?: AiQuota }).quota;
          if (q) setAiQuota(q);
        } else if (evt.t === 'error') failed = String(evt.error || 'Groove AI hit a problem. Try again.');
      });
    } catch (err) {
      failed = aiError(err);
    }
    if (failed) {
      if (/allowance/i.test(failed)) void refreshAiQuota();
      throw new Error(failed);
    }
    if (!done) throw new Error('Groove AI didn’t finish. Try again.');
    return done as { userMessage: ChatMessage; message: ChatMessage };
  },
  clear: () => call<{ cleared: boolean }>('chat_clear', {}),
  attach: (messageId: string, tracks: Track[], savedPlaylistId?: string) =>
    call<{ saved: boolean }>('chat_tracks', { messageId, tracks: tracks.map(toChatTrack), ...(savedPlaylistId ? { savedPlaylistId } : {}) }),
};

export const ai = {
  describe: (prompt: string, curve?: number[] | null, count = 20) => call<DescribeResult>('describe', { prompt, curve: curve ?? undefined, count }),
  tune: (instruction: string, current: Track | null, upcoming: Track[]) =>
    call<TuneResult>('tune', { instruction, current: current ? songInfo(current) : null, upcoming: upcoming.slice(0, 40).map(songInfo) }),
  dj: (next: Track, prev: Track | null) => call<{ line: string }>('dj', { next: songInfo(next), prev: prev ? songInfo(prev) : null }),
  findLyric: (snippet: string) => call<{ matches: (AiSong & { confidence: number })[] }>('find_lyric', { snippet }),
  about: (track: Track, lines: string[]) => call<MeaningAbout>('meaning', { mode: 'about', track: songInfo(track), lines }),
  lineMeaning: (track: Track, lines: string[], lineIndex: number) => call<MeaningLine>('meaning', { mode: 'line', track: songInfo(track), lines, lineIndex }),
  translate: (track: Track, lines: string[], romanize = true) => call<TranslateResult>('translate', { track: songInfo(track), lines, romanize }),
  diary: (days: { day: string; songs: (ReturnType<typeof songInfo> & { plays: number })[] }[]) => call<DiaryResult>('diary', { days }),
  blend: (matchPercent: number, sharedArtists: string[], tracks: Track[], people = 2) =>
    call<BlendStory>('blend', { people, matchPercent, sharedArtists, tracks: tracks.slice(0, 25).map(songInfo) }),
  playlist: (tracks: Track[]) => call<PlaylistIdea>('playlist', { tracks: tracks.slice(0, 40).map(songInfo) }),
  quiz: (tracks: { track: Track; lines: string[] }[], count = 8) =>
    call<{ questions: QuizQuestion[]; madeWithoutAi?: boolean }>('quiz', { count, tracks: tracks.map(({ track, lines }) => ({ ...songInfo(track), lines })) }),
};

/** The real YouTube Music song for a suggestion, or null when there isn't one (AI can misremember). */
export async function findSong(s: AiSong): Promise<Track | null> {
  try {
    const res = await bridge().music.search(`${s.title} ${s.artist}`, 'SONGS');
    return matchSong(s, res.songs || []);
  } catch {
    return null;
  }
}

/** Real songs for a list of suggestions, in order, skipping any that can't be found. */
export async function resolveSongs(list: AiSong[], concurrency = 4): Promise<Track[]> {
  const out: (Track | null)[] = new Array(list.length).fill(null);
  let next = 0;
  await Promise.all(
    Array.from({ length: Math.min(concurrency, list.length) }, async () => {
      while (next < list.length) {
        const i = next++;
        out[i] = await findSong(list[i]);
      }
    })
  );
  const seen = new Set<string>();
  return out.filter((t): t is Track => !!t && !seen.has(t.id) && !!seen.add(t.id));
}

// ------------------------------------------------------------------ personality card and @Groove
export interface Personality {
  title: string;
  tagline: string;
  traits: string[];
  cover: string;
}
export const personality = (userId?: string) => call<Personality>('personality', userId ? { userId } : {});
export const duoPicks = (friendId: string, prompt = '') => call<{ reply: string; songs: AiSong[] }>('duo', { friendId, prompt });
