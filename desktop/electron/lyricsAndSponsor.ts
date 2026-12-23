import { LyricLine, LyricsData, SponsorSegment, TranslateResult } from './types';
import type { VaultStore } from './store';

function sanitizeTitle(raw: string): string {
  return raw
    .replace(/\([^)]*(official|audio|video|lyric|visualizer|hd|4k|hq|mv|explicit)[^)]*\)/gi, '')
    .replace(/\[[^\]]*(official|audio|video|lyric|visualizer|hd|4k|hq|mv)[^\]]*\]/gi, '')
    .replace(/\s+/g, ' ')
    .trim();
}

function sanitizeArtist(raw: string): string {
  return raw.split(/,|&|\bfeat\.?\b|\bft\.?\b/i)[0]?.trim() || raw.trim();
}

export function parseLrc(lrc: string | null | undefined): LyricLine[] {
  if (!lrc) return [];
  const lines: LyricLine[] = [];
  const regex = /\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?\]/g;
  for (const rawLine of lrc.split(/\r?\n/)) {
    regex.lastIndex = 0;
    const matches: RegExpExecArray[] = [];
    let m: RegExpExecArray | null;
    while ((m = regex.exec(rawLine)) !== null) matches.push(m);
    if (!matches.length) continue;
    const stripped = rawLine.replace(/\[\d{1,3}:\d{2}(?:\.\d{1,3})?\]/g, '').trim();
    if (!stripped) continue;
    for (const ts of matches) {
      const min = parseInt(ts[1], 10);
      const sec = parseInt(ts[2], 10);
      const msRaw = (ts[3] || '0').padEnd(3, '0').slice(0, 3);
      const ms = parseInt(msRaw, 10);
      lines.push({ timeMs: (min * 60 + sec) * 1000 + ms, text: stripped });
    }
  }
  return lines.sort((a, b) => a.timeMs - b.timeMs);
}

export class LyricsAndSponsorService {
  private readonly sponsorCache = new Map<string, SponsorSegment[]>();
  private readonly lyricsCache = new Map<string, LyricsData>();
  private readonly translateCache = new Map<string, TranslateResult>();

  constructor(private readonly store?: VaultStore) {}

  async getLyrics(
    trackId: string,
    title: string,
    artist: string,
    album?: string | null,
    durationMs = 0
  ): Promise<LyricsData> {
    if (this.lyricsCache.has(trackId)) {
      return this.lyricsCache.get(trackId)!;
    }
    const persisted = this.store?.getState().lyricsCache?.[trackId];
    if (persisted && (persisted.syncedLines?.length || persisted.plainText || persisted.isInstrumental)) {
      this.lyricsCache.set(trackId, persisted);
      return persisted;
    }

    const cleanTitle = sanitizeTitle(title);
    const cleanArtist = sanitizeArtist(artist);
    const durationSec = durationMs > 0 ? Math.round(durationMs / 1000) : undefined;

    try {
      let chosen: any = null;

      // 1. Exact lookup
      const params = new URLSearchParams({ track_name: cleanTitle, artist_name: cleanArtist });
      if (album) params.set('album_name', album);
      if (durationSec) params.set('duration', String(durationSec));
      const exactRes = await fetch(`https://lrclib.net/api/get?${params.toString()}`, {
        headers: { 'User-Agent': 'GrooveMusic' },
        signal: AbortSignal.timeout(12_000),
      });
      if (exactRes.ok) {
        chosen = await exactRes.json();
      }

      // 2. Duration-scored search fallback matching LrcLibClient.kt
      if (!chosen) {
        const sp = new URLSearchParams({ track_name: cleanTitle, artist_name: cleanArtist });
        const searchRes = await fetch(`https://lrclib.net/api/search?${sp.toString()}`, {
          headers: { 'User-Agent': 'GrooveMusic' },
        signal: AbortSignal.timeout(12_000),
        });
        if (searchRes.ok) {
          const list = (await searchRes.json()) as any[];
          if (Array.isArray(list) && list.length > 0) {
            const scored = [...list].sort((a, b) => {
              const aSynced = a?.syncedLyrics ? 0 : a?.plainLyrics ? 1 : 2;
              const bSynced = b?.syncedLyrics ? 0 : b?.plainLyrics ? 1 : 2;
              if (aSynced !== bSynced) return aSynced - bSynced;
              if (durationSec) {
                const aDiff = Math.abs(Number(a?.duration || durationSec) - durationSec);
                const bDiff = Math.abs(Number(b?.duration || durationSec) - durationSec);
                return aDiff - bDiff;
              }
              return 0;
            });
            chosen = scored[0];
          }
        }
      }

      const data: LyricsData = chosen
        ? {
            trackId,
            syncedLines: parseLrc(chosen.syncedLyrics),
            plainText: chosen.plainLyrics || null,
            isInstrumental: Boolean(chosen.instrumental),
            source: 'LRCLIB',
            sourceDurationMs: Number(chosen.duration) > 0 ? Math.round(Number(chosen.duration) * 1000) : null,
          }
        : { trackId, syncedLines: [], plainText: null, isInstrumental: false, source: null };

      this.lyricsCache.set(trackId, data);
      if (this.store && (data.syncedLines.length > 0 || data.plainText || data.isInstrumental)) {
        this.store.update((draft) => {
          const entries = Object.entries(draft.lyricsCache || {});
          if (entries.length >= 150) {
            draft.lyricsCache = Object.fromEntries(entries.slice(-120));
          }
          draft.lyricsCache[trackId] = data;
        });
      }
      return data;
    } catch {
      return { trackId, syncedLines: [], plainText: null, isInstrumental: false, source: null };
    }
  }

  async translateLines(lines: string[], targetLang = 'en'): Promise<TranslateResult> {
    if (!lines.length) return { translations: [], romanized: [] };
    const clipped = lines.slice(0, 80);
    const cacheKey = `${targetLang}:${clipped.join('|').slice(0, 120)}`;
    if (this.translateCache.has(cacheKey)) {
      return this.translateCache.get(cacheKey)!;
    }

    const joined = clipped.join('\n');
    try {
      let json: any[] | null = null;
      for (const client of ['dict-chrome-ex', 'gtx']) {
        const url = `https://translate.googleapis.com/translate_a/single?client=${client}&sl=auto&tl=${encodeURIComponent(
          targetLang
        )}&dt=t&dt=rm&q=${encodeURIComponent(joined)}`;
        const res = await fetch(url, { signal: AbortSignal.timeout(12_000) });
        if (res.ok) {
          json = (await res.json()) as any[];
          break;
        }
      }
      if (!json) return { translations: [], romanized: [] };
      const chunks = Array.isArray(json?.[0]) ? json[0] : [];
      let combinedTranslation = '';
      let combinedRomanized = '';

      for (const seg of chunks) {
        if (!Array.isArray(seg)) continue;
        const tPart = seg[0];
        const origPart = seg[1];
        const rmPart = seg[3] || seg[2];
        if (typeof tPart === 'string' && typeof origPart === 'string') {
          combinedTranslation += tPart;
        } else if (typeof rmPart === 'string') {
          combinedRomanized += rmPart;
        }
      }

      const rawTrans = combinedTranslation.split('\n');
      const rawRom = combinedRomanized.split('\n');
      const translations = clipped.map((orig, idx) => {
        const t = (rawTrans[idx] || '').trim();
        return t && t.toLowerCase() !== orig.trim().toLowerCase() ? t : '';
      });
      const romanized = clipped.map((orig, idx) => {
        const r = (rawRom[idx] || '').trim();
        return r && r.toLowerCase() !== orig.trim().toLowerCase() ? r : '';
      });

      const out: TranslateResult = { translations, romanized };
      if (translations.some(Boolean) || romanized.some(Boolean)) {
        this.translateCache.set(cacheKey, out);
      }
      return out;
    } catch {
      return { translations: [], romanized: [] };
    }
  }

  async getSponsorSegments(videoId: string): Promise<SponsorSegment[]> {
    if (!videoId || videoId.startsWith('local_')) return [];
    if (this.sponsorCache.has(videoId)) return this.sponsorCache.get(videoId)!;

    try {
      const cats = encodeURIComponent('["sponsor","intro","outro","music_offtopic"]');
      const res = await fetch(
        `https://sponsor.ajay.app/api/skipSegments?videoID=${encodeURIComponent(videoId)}&categories=${cats}`
      );
      if (!res.ok) {
        this.sponsorCache.set(videoId, []);
        return [];
      }
      const arr = (await res.json()) as any[];
      const segs: SponsorSegment[] = (Array.isArray(arr) ? arr : [])
        .map((row) => {
          const s = Number(row?.segment?.[0]);
          const e = Number(row?.segment?.[1]);
          const cat = String(row?.category || 'non-music');
          if (Number.isFinite(s) && Number.isFinite(e) && e > s + 1) {
            return {
              startMs: Math.round(s * 1000),
              endMs: Math.round(e * 1000),
              category: cat,
            };
          }
          return null;
        })
        .filter((x): x is SponsorSegment => x !== null);
      this.sponsorCache.set(videoId, segs);
      return segs;
    } catch {
      return [];
    }
  }
}
