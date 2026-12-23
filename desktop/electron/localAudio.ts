import fs from 'fs';
import path from 'path';
import crypto from 'crypto';
import * as mm from 'music-metadata';
import { Track } from './types';

const AUDIO_EXTENSIONS = new Set([
  '.mp3',
  '.flac',
  '.m4a',
  '.aac',
  '.wav',
  '.ogg',
  '.opus',
  '.webm',
]);

async function walkAudioFiles(dir: string, acc: string[] = [], maxFiles = 2500): Promise<string[]> {
  if (acc.length >= maxFiles) return acc;
  let entries: fs.Dirent[];
  try {
    entries = await fs.promises.readdir(dir, { withFileTypes: true });
  } catch {
    return acc;
  }

  for (const entry of entries) {
    if (acc.length >= maxFiles) break;
    if (entry.name.startsWith('.')) continue;
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      await walkAudioFiles(full, acc, maxFiles);
    } else if (entry.isFile()) {
      const ext = path.extname(entry.name).toLowerCase();
      if (AUDIO_EXTENSIONS.has(ext)) {
        acc.push(full);
      }
    }
  }
  return acc;
}

export async function scanAudioFolders(
  folders: string[],
  artworkCache?: { dir: string; baseUrl: string },
  /** What the last scan found: files that haven't changed since aren't opened again. */
  known: Track[] = []
): Promise<Track[]> {
  const before = new Map(known.filter((t) => t.localPath).map((t) => [t.localPath!, t]));
  const uniqueFiles = new Set<string>();
  for (const folder of folders) {
    if (!folder || !fs.existsSync(folder)) continue;
    const found = await walkAudioFiles(folder);
    for (const f of found) uniqueFiles.add(f);
  }

  const tracks: Track[] = [];
  for (const filePath of uniqueFiles) {
    try {
      const stat = await fs.promises.stat(filePath);
      const had = before.get(filePath);
      if (had && had.addedAt === Math.round(stat.mtimeMs)) {
        tracks.push(had);
        continue;
      }
      const ext = path.extname(filePath).toLowerCase();
      const baseName = path.basename(filePath, ext);
      let title = baseName;
      let artist = 'Local Audio';
      let album: string | null = 'Windows Library';
      let durationMs = 0;
      let codec = ext.replace('.', '').toUpperCase() || 'AUDIO';
      let bitrateKbps = 320;
      let isLossless = ext === '.flac' || ext === '.wav';
      let artworkUrl: string | null = null;

      try {
        const meta = await mm.parseFile(filePath, { duration: true, skipCovers: false });
        if (meta.common.title?.trim()) title = meta.common.title.trim();
        if (meta.common.artist?.trim()) artist = meta.common.artist.trim();
        else if (meta.common.artists?.length) artist = meta.common.artists.join(', ');
        if (meta.common.album?.trim()) album = meta.common.album.trim();
        if (meta.format.duration) durationMs = Math.round(meta.format.duration * 1000);
        if (meta.format.codec) codec = String(meta.format.codec).toUpperCase().slice(0, 12);
        if (meta.format.bitrate) bitrateKbps = Math.round(meta.format.bitrate / 1000);
        if (meta.format.lossless) isLossless = true;
        const pic = meta.common.picture?.[0];
        const idHashPre = crypto.createHash('sha1').update(filePath.toLowerCase()).digest('hex').slice(0, 16);
        if (pic?.data && pic.data.length > 0 && pic.data.length <= 1_500_000) {
          const mime = (pic.format || 'image/jpeg').toLowerCase();
          if (artworkCache) {
            const artExt = mime.includes('png') ? 'png' : mime.includes('webp') ? 'webp' : 'jpg';
            const artFile = `${idHashPre}.${artExt}`;
            const artFull = path.join(artworkCache.dir, artFile);
            try {
              if (!fs.existsSync(artFull)) {
                await fs.promises.writeFile(artFull, Buffer.from(pic.data));
              }
              artworkUrl = `${artworkCache.baseUrl}/art/${artFile}`;
            } catch {
              // Ignore write error
            }
          } else if (pic.data.length <= 450_000) {
            const b64 = Buffer.from(pic.data).toString('base64');
            artworkUrl = `data:${mime};base64,${b64}`;
          }
        }
      } catch {
        // Fallback smoothly to filename metadata when a tag header is malformed
      }

      // Skip micro clips < 5 seconds matching Android LocalAudioScanner.kt
      if (durationMs > 0 && durationMs < 5000) continue;

      const idHash = crypto.createHash('sha1').update(filePath.toLowerCase()).digest('hex').slice(0, 16);
      tracks.push({
        id: `local_${idHash}`,
        // Titles and covers fixed by hand outlast a changed file.
        title: had?.edited ? had.title : title,
        artist: had?.edited ? had.artist : artist,
        album: had?.edited ? had.album : album,
        ...(had?.edited ? { edited: true } : {}),
        durationMs,
        artworkUrl: had?.edited && had.artworkUrl ? had.artworkUrl : artworkUrl,
        sourceType: 'LOCAL',
        localPath: filePath,
        streamQuality: {
          codec,
          bitrateKbps,
          isLossless,
        },
        addedAt: Math.round(stat.mtimeMs),
      });
    } catch {
      // Skip unreadable files
    }
  }

  return tracks.sort((a, b) => a.title.localeCompare(b.title));
}

export async function enrichCoverArtFromItunes(
  title: string,
  artist: string
): Promise<{ title?: string; artist?: string; album?: string; artworkUrl?: string }> {
  const query = `${title} ${artist === 'Local Audio' ? '' : artist}`.replace(/_/g, ' ').trim();
  if (!query) throw new Error('Enter a title or artist to search metadata.');
  const res = await fetch(
    `https://itunes.apple.com/search?term=${encodeURIComponent(query)}&entity=song&limit=3`,
    { signal: AbortSignal.timeout(12_000) }
  );
  if (!res.ok) throw new Error(`iTunes lookup failed (${res.status})`);
  const json = (await res.json()) as any;
  const first = Array.isArray(json?.results) ? json.results[0] : null;
  if (!first) throw new Error(`No metadata match found for "${query}"`);
  const art100 = typeof first.artworkUrl100 === 'string' ? first.artworkUrl100 : null;
  return {
    title: first.trackName || undefined,
    artist: first.artistName || undefined,
    album: first.collectionName || undefined,
    artworkUrl: art100 ? art100.replace('100x100bb', '600x600bb') : undefined,
  };
}
