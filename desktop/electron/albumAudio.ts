/*
 * Finding the album version of a music video.
 *
 * Many YouTube ids Groove plays are music videos (intros, skits, outros). Lyrics are timed to
 * the album audio, so they drift on videos. When YouTube Music has the same song as plain album
 * audio, playing that instead fixes the timing (and the sound). These rules decide whether a
 * search result really is the same song. Pure functions: no network, easy to test.
 */
import type { Track } from './types';

const NOISE = [
  'official music video',
  'official video',
  'official audio',
  'official lyric video',
  'official lyrical video',
  'music video',
  'lyric video',
  'lyrical video',
  'video song',
  'full video song',
  'full video',
  'full song',
  'full audio',
  'audio song',
  'lyrics',
  'lyrical',
  'lyric',
  'official',
  'video',
  'audio',
  'hd',
  'hq',
  '4k',
];

/** Lower-case, no accents, no brackets, no "official video" noise, no featured artists. */
export function normalizeTitle(raw: string): string {
  let s = String(raw || '')
    .normalize('NFKD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[“”"‘’`´]/g, "'")
    .replace(/\(.*?\)|\[.*?\]|\{.*?\}/g, ' ')
    .replace(/\s(?:feat\.?|ft\.?|featuring)\s.*$/i, ' ');
  for (const n of NOISE) s = s.replace(new RegExp(`(^|[^a-z0-9])${n.replace(/ /g, '\\s+')}(?=$|[^a-z0-9])`, 'g'), ' ');
  return s
    .replace(/[^\p{L}\p{N}' ]+/gu, ' ')
    .replace(/'/g, '')
    .replace(/\s+/g, ' ')
    .trim();
}

/** "Ed Sheeran - Shape of You | Divide" → ["ed sheeran", "shape of you", "divide"], plus the whole title. */
export function titleParts(raw: string): string[] {
  const parts = String(raw || '')
    .split(/\s[-–—|:]\s|\s?\|\s?|\s[-–—]\s?/)
    .map(normalizeTitle)
    .filter((p) => p.length >= 2);
  const whole = normalizeTitle(raw);
  return Array.from(new Set([whole, ...parts]));
}

export function artistNames(raw: string): string[] {
  return String(raw || '')
    .split(/,|&|\bx\b|\band\b|\bfeat\.?|\bft\.?|·|•|\//i)
    .map((a) => normalizeTitle(a))
    .filter((a) => a.length >= 2);
}

/** Words that mark a different recording of a song. */
const VERSION_WORDS = /\b(remix|mix|extended|live|acoustic|unplugged|slowed|reverb|lo-?fi|sped up|speed up|nightcore|instrumental|karaoke|cover|mashup|reprise|8d|bass boosted|female version|male version)\b/i;

/** Album art lives on googleusercontent; video thumbnails on i.ytimg.com. */
export function looksLikeVideoArtwork(url?: string | null): boolean | null {
  if (!url) return null;
  if (/i\.ytimg\.com|img\.youtube\.com/i.test(url)) return true;
  if (/googleusercontent\.com|ggpht\.com/i.test(url)) return false;
  return null;
}

/**
 * Picks the album version of `video` from song search results, or null when none is clearly the
 * same song. Strict on purpose: playing the wrong song is worse than slightly-off lyrics.
 */
export function pickAlbumVersion(video: Track, candidates: Track[]): Track | null {
  const parts = titleParts(video.title);
  const videoArtists = artistNames(video.artist);
  const haystack = ` ${normalizeTitle(`${video.title} ${video.artist}`)} `;
  for (const c of candidates) {
    if (!c?.id || c.id === video.id) continue;
    const core = normalizeTitle(c.title);
    if (core.length < 2 || !parts.includes(core)) continue;
    // A remix, live take, lo-fi edit… is a different recording unless the video is one too.
    const cv = c.title.match(VERSION_WORDS)?.[0]?.toLowerCase();
    if (cv && !video.title.toLowerCase().includes(cv)) continue;
    const cArtists = artistNames(c.artist);
    const artistOk =
      cArtists.length > 0 &&
      cArtists.some((a) => videoArtists.includes(a) || haystack.includes(` ${a} `));
    if (!artistOk) continue;
    const v = video.durationMs || 0;
    const d = c.durationMs || 0;
    if (v > 0 && d > 0) {
      if (d > v + 60_000) continue; // videos are often edits, but not a minute shorter than the song
      if (d < v * 0.55) continue; // a short edit or a teaser, not the song
    }
    return { ...c, albumAudioOf: video.id, addedAt: video.addedAt || c.addedAt };
  }
  return null;
}

/**
 * Picks the music video of `song` from video search results, or null when none is clearly the
 * same song. The inverse of pickAlbumVersion, just as strict.
 */
export function pickMusicVideo(song: Track, candidates: Track[]): Track | null {
  const core = normalizeTitle(song.title);
  if (core.length < 2) return null;
  const songArtists = artistNames(song.artist);
  for (const c of candidates) {
    if (!c?.id || c.id === song.id) continue;
    if (!titleParts(c.title).includes(core)) continue;
    const cv = c.title.match(VERSION_WORDS)?.[0]?.toLowerCase();
    if (cv && !song.title.toLowerCase().includes(cv)) continue;
    const haystack = ` ${normalizeTitle(`${c.title} ${c.artist}`)} `;
    if (!songArtists.length || !songArtists.some((a) => haystack.includes(` ${a} `) || artistNames(c.artist).includes(a))) continue;
    const s = song.durationMs || 0;
    const d = c.durationMs || 0;
    if (s > 0 && d > 0 && (d < s * 0.8 || d > s + 240_000)) continue; // a teaser, or a short film
    return { ...c, musicVideoOf: song.id, albumAudioOf: null, addedAt: song.addedAt || c.addedAt };
  }
  return null;
}
