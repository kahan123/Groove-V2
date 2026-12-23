/*
 * Reads a playlist from somewhere else into a plain list of songs (title, artist, length); finding them
 * on YouTube Music is the matcher's job. No Node or Electron imports: `get` fetches a page as text.
 */
import type { SongStub } from './trackMatcher';

export interface ForeignPlaylist {
  name: string;
  description: string | null;
  artworkUrl: string | null;
  songs: SongStub[];
  /** Set when the other service only showed part of it. */
  note?: string;
}
export type PageGetter = (url: string) => Promise<string>;

const json = (text: string): any => {
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
};
const unescape = (s: unknown) =>
  String(s ?? '')
    .replace(/&quot;/g, '"')
    .replace(/&#0?39;|&apos;/g, "'")
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&amp;/g, '&')
    .trim();

/** Every object in a tree that passes a test, in order. Survives a page changing its nesting. */
function dig(node: any, test: (o: any) => boolean, out: any[] = [], depth = 0): any[] {
  if (!node || typeof node !== 'object' || depth > 24) return out;
  if (!Array.isArray(node) && test(node)) out.push(node);
  for (const v of Array.isArray(node) ? node : Object.values(node)) dig(v, test, out, depth + 1);
  return out;
}

// ---------------------------------------------------------------- Apple Music
export const isAppleMusic = (url: string) => /music\.apple\.com\/[a-z]{2}\/(playlist|album)\//i.test(url);

/** Apple's public page carries its song list as data inside the page. */
export async function readAppleMusic(url: string, get: PageGetter): Promise<ForeignPlaylist> {
  const html = await get(url);
  const meta = (p: string) => unescape(html.match(new RegExp(`<meta[^>]+property="${p}"[^>]+content="([^"]*)"`, 'i'))?.[1] || '');
  const blocks = [...html.matchAll(/<script[^>]*(?:id="?serialized-server-data"?|type="application\/(?:ld\+)?json")[^>]*>([\s\S]*?)<\/script>/gi)].map((m) => json(m[1])).filter(Boolean);
  const songs: SongStub[] = [];
  const seen = new Set<string>();
  const add = (title: string, artist: string, durationMs?: number) => {
    const key = `${title}|${artist}`.toLowerCase();
    if (!title || seen.has(key)) return;
    seen.add(key);
    songs.push({ title: unescape(title), artist: unescape(artist), durationMs });
  };
  for (const b of blocks) {
    // The page's own rows: a title, an artist and a length in milliseconds.
    for (const t of dig(b, (o) => typeof o.title === 'string' && (typeof o.artistName === 'string' || Array.isArray(o.subtitleLinks)) && Number(o.duration) > 1000)) {
      add(t.title, t.artistName || (t.subtitleLinks || []).map((l: any) => l?.title).filter(Boolean).join(', '), Number(t.duration));
    }
  }
  if (!songs.length) {
    // The search-engine description of the page, which has names but not always artists.
    for (const b of blocks) for (const t of dig(b, (o) => o['@type'] === 'MusicRecording' && o.name)) add(t.name, t.byArtist?.name || (Array.isArray(t.byArtist) ? t.byArtist.map((a: any) => a?.name).join(', ') : ''));
  }
  if (!songs.length) throw new Error('Couldn’t read that Apple Music page. Make sure the playlist is shared publicly.');
  const name = meta('og:title').replace(/\s+(by .+ )?on Apple\s?Music$/i, '').trim() || 'From Apple Music';
  return { name, description: 'From Apple Music', artworkUrl: meta('og:image') || null, songs };
}

// ---------------------------------------------------------------- JioSaavn
export const isJioSaavn = (url: string) => /jiosaavn\.com\/(?:s\/)?(playlist|featured|album|song)\//i.test(url);

export async function readJioSaavn(url: string, get: PageGetter): Promise<ForeignPlaylist> {
  const path = url.split(/[?#]/)[0].replace(/\/+$/, '');
  const token = path.slice(path.lastIndexOf('/') + 1);
  const type = /\/album\//i.test(path) ? 'album' : /\/song\//i.test(path) ? 'song' : 'playlist';
  const songs: SongStub[] = [];
  let name = '';
  let art: string | null = null;
  for (let page = 1; page <= 20; page++) {
    const text = await get(`https://www.jiosaavn.com/api.php?__call=webapi.get&token=${encodeURIComponent(token)}&type=${type}&p=${page}&n=50&includeMetaTags=0&ctx=web6dot0&api_version=4&_format=json&_marker=0`);
    const d = json(text.slice(Math.max(0, text.indexOf('{'))));
    const list: any[] = Array.isArray(d?.list) ? d.list : Array.isArray(d?.songs) ? d.songs : [];
    if (!name) name = unescape(d?.title || d?.name);
    if (!art && typeof d?.image === 'string') art = d.image.replace(/\b(50x50|150x150)\b/, '500x500');
    const before = songs.length;
    for (const s of list) {
      const title = unescape(s?.title || s?.song);
      const people = s?.more_info?.artistMap?.primary_artists;
      const artist = Array.isArray(people) && people.length ? people.map((a: any) => unescape(a?.name)).join(', ') : unescape(s?.more_info?.music || s?.subtitle || s?.primary_artists).split(' - ')[0];
      const duration = Number(s?.more_info?.duration || s?.duration || 0) * 1000;
      if (title && !songs.some((x) => x.title === title && x.artist === artist)) songs.push({ title, artist, durationMs: duration || undefined });
    }
    const total = Number(d?.list_count || d?.more_info?.song_count || 0);
    if (type !== 'playlist' || songs.length === before || (total && songs.length >= total)) break;
  }
  if (!songs.length) throw new Error('Couldn’t read that JioSaavn link. Make sure it’s public.');
  return { name: name || 'From JioSaavn', description: 'From JioSaavn', artworkUrl: art, songs };
}

// ---------------------------------------------------------------- a pasted list, or a CSV file
/** One line of a CSV file, with quoted commas. */
export function csvRow(line: string): string[] {
  const out: string[] = [];
  let cur = '';
  let quoted = false;
  for (let i = 0; i < line.length; i++) {
    const c = line[i];
    if (quoted) {
      if (c === '"' && line[i + 1] === '"') {
        cur += '"';
        i++;
      } else if (c === '"') quoted = false;
      else cur += c;
    } else if (c === '"') quoted = true;
    else if (c === ',') {
      out.push(cur);
      cur = '';
    } else cur += c;
  }
  out.push(cur);
  return out.map((s) => s.trim());
}

/**
 * "Title - Artist" on each line, or a CSV with a header (Exportify, TuneMyMusic, Soundiiz and others
 * all name their columns "Track name" and "Artist name"). A CSV is the way to bring a Spotify playlist
 * of more than 100 songs. Only a dash with spaces around it separates, so "Jay-Z" stays whole.
 */
export function readList(text: string): SongStub[] {
  const lines = text.replace(/^\uFEFF/, '').split(/\r?\n/).map((l) => l.trim()).filter(Boolean).slice(0, 3000);
  if (!lines.length) return [];
  const head = csvRow(lines[0]).map((h) => h.toLowerCase());
  const titleAt = head.findIndex((h) => /^(track|song)?\s*(name|title)$|^track$|^song$/.test(h));
  const artistAt = head.findIndex((h) => /^artist/.test(h));
  if (titleAt >= 0 && artistAt >= 0) {
    const lengthAt = head.findIndex((h) => /duration|length/.test(h));
    return lines.slice(1).map(csvRow).filter((r) => r[titleAt]).map((r) => {
      const n = lengthAt >= 0 ? Number(r[lengthAt]) : 0;
      return { title: r[titleAt], artist: (r[artistAt] || '').replace(/;/g, ', '), durationMs: n > 10_000 ? n : n > 10 ? n * 1000 : undefined };
    });
  }
  return lines
    .filter((l) => !/^https?:/i.test(l))
    .map((l) => {
      const clean = l.replace(/^\s*\d+[.)]\s+/, '');
      const m = clean.match(/^(.+?)\s+[-–—]\s+(.+)$/);
      return m ? { title: m[1].trim(), artist: m[2].trim() } : { title: clean, artist: '' };
    });
}
