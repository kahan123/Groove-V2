import http from 'http';
import fs from 'fs';
import path from 'path';
import crypto from 'crypto';
import os from 'os';
import { VaultStore } from './store';
import { InnerTubeService, ResolvedAudioStream } from './innertubeService';
import { AudioQualityPreference, Track } from './types';

const CHUNK_SIZE = 512 * 1024; // 512 KB bounded chunks required by YouTube CDN
const VIDEO_CHUNK = 2 * 1024 * 1024; // pictures are bigger; still bounded
/** A piece of a song that hasn't arrived after this long won't: ask again rather than hang in silence. */
const STALL_MS = 25_000;
const STREAM_UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36';
const MAX_AUDIO_CACHE_BYTES = 512 * 1024 * 1024; // 512 MB cap matching PlayerCacheManager.kt

function mimeForExt(filePath: string): string {
  const ext = path.extname(filePath).toLowerCase();
  switch (ext) {
    case '.mp3':
      return 'audio/mpeg';
    case '.flac':
      return 'audio/flac';
    case '.wav':
      return 'audio/wav';
    case '.m4a':
    case '.aac':
      return 'audio/mp4';
    case '.ogg':
      return 'audio/ogg';
    case '.opus':
    case '.webm':
      return 'audio/webm';
    default:
      return 'application/octet-stream';
  }
}

function parseTotalFromContentRange(cr: string | null): number {
  if (!cr) return 0;
  const m = /\/(\d+)$/.exec(cr);
  return m ? parseInt(m[1], 10) : 0;
}

function sanitizeFileSegment(raw: string): string {
  return (raw || 'Track')
    .replace(/[<>:"/\\|?*\x00-\x1F]/g, '_')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, 72);
}

export class LocalMediaServer {
  private server: http.Server | null = null;
  private port = 0;
  private readonly accessToken = crypto.randomBytes(24).toString('hex');

  constructor(
    private readonly store: VaultStore,
    private readonly innertube: InnerTubeService
  ) {}

  private async fetchChunk(
    videoId: string,
    start: number,
    end: number,
    title?: string,
    artist?: string,
    quality?: AudioQualityPreference
  ): Promise<{ resolved: ResolvedAudioStream; buf: Buffer; total: number; actualEnd: number }> {
    const q = quality || this.store.getState().settings.qualityPreference || 'HIGHEST_OPUS';
    let resolved = await this.innertube.resolveAudioStream(videoId, false, title, artist, q);
    let upstream = await fetch(resolved.url, {
      headers: {
        'User-Agent': STREAM_UA,
        Range: `bytes=${start}-${end}`,
      },
      signal: AbortSignal.timeout(STALL_MS),
    });

    if (upstream.status === 403 || upstream.status === 404) {
      // Cut off part-way: carry on from the same byte with a fresh session instead of skipping the song.
      if (upstream.status === 403) await this.innertube.renewStreams(resolved.session ?? -1);
      resolved = await this.innertube.resolveAudioStream(videoId, true, title, artist, q);
      upstream = await fetch(resolved.url, {
        headers: {
          'User-Agent': STREAM_UA,
          Range: `bytes=${start}-${end}`,
        },
        signal: AbortSignal.timeout(STALL_MS),
      });
    }

    if (!upstream.ok && upstream.status !== 206) {
      throw new Error(`Upstream stream error (${upstream.status})`);
    }

    const total = parseTotalFromContentRange(upstream.headers.get('content-range'));
    const buf = Buffer.from(await upstream.arrayBuffer());
    const actualEnd = start + buf.length - 1;
    return {
      resolved,
      buf,
      total: total || actualEnd + 1,
      actualEnd,
    };
  }

  // ---------------------------------------------------------------- whole-file warm-up
  // YouTube only serves a stream read in order from the start: a jump into the middle of a file
  // it hasn't sent yet is refused (403). So to start somewhere in the middle (a hook, a lyric clip,
  // a seek ahead), Groove first reads the whole file in order into its cache, then serves any part.
  private warming = new Map<string, Promise<string>>();
  private readonly videoCacheDir = path.join(os.tmpdir(), 'groove-video-cache');

  private warmAudioPath(videoId: string): string | null {
    const safeId = videoId.replace(/[^A-Za-z0-9_-]/g, '_');
    for (const ext of ['.webm', '.m4a']) {
      const p = path.join(this.store.getAudioCacheDir(), `${safeId}${ext}`);
      if (fs.existsSync(p)) return p;
    }
    return null;
  }

  /** Reads a song's whole audio into the cache (once), returning the file. */
  async warmAudio(videoId: string, title?: string, artist?: string, quality?: AudioQualityPreference): Promise<string> {
    const cached = this.store.getState().downloadedFiles[videoId];
    if (cached && fs.existsSync(cached)) return cached;
    const warm = this.warmAudioPath(videoId);
    if (warm) return warm;
    const key = `a:${videoId}`;
    const running = this.warming.get(key);
    if (running) return running;
    const job = (async () => {
      const first = await this.fetchChunk(videoId, 0, CHUNK_SIZE - 1, title, artist, quality);
      const chunks: Buffer[] = [first.buf];
      let cursor = first.actualEnd + 1;
      while (cursor < first.total) {
        const next = await this.fetchChunk(videoId, cursor, Math.min(cursor + 4 * CHUNK_SIZE - 1, first.total - 1), title, artist, quality);
        if (!next.buf.length) break;
        chunks.push(next.buf);
        cursor = next.actualEnd + 1;
      }
      const ext = first.resolved.codec === 'OPUS' || first.resolved.mimeType.includes('webm') ? '.webm' : '.m4a';
      const out = path.join(this.store.getAudioCacheDir(), `${videoId.replace(/[^A-Za-z0-9_-]/g, '_')}${ext}`);
      await fs.promises.writeFile(`${out}.part`, Buffer.concat(chunks));
      await fs.promises.rename(`${out}.part`, out);
      void this.enforceLruCacheCap();
      return out;
    })().finally(() => this.warming.delete(key));
    this.warming.set(key, job);
    return job;
  }

  private warmVideoPath(videoId: string, h: number): string {
    return path.join(this.videoCacheDir, `${videoId.replace(/[^A-Za-z0-9_-]/g, '_')}_${h}.bin`);
  }

  /** Reads a music video's whole picture stream into a temporary cache (once), returning the file. */
  async warmVideo(videoId: string, h: number): Promise<string> {
    const out = this.warmVideoPath(videoId, h);
    if (fs.existsSync(out)) return out;
    const key = `v:${videoId}:${h}`;
    const running = this.warming.get(key);
    if (running) return running;
    const job = (async () => {
      await fs.promises.mkdir(this.videoCacheDir, { recursive: true });
      let resolved = await this.innertube.resolveVideoStream(videoId, h);
      const chunks: Buffer[] = [];
      let cursor = 0;
      let total = resolved.contentLength || Infinity;
      while (cursor < total) {
        const end = Math.min(cursor + VIDEO_CHUNK - 1, total - 1);
        let r = await fetch(resolved.url, { headers: { 'User-Agent': STREAM_UA, Range: `bytes=${cursor}-${Number.isFinite(end) ? end : cursor + VIDEO_CHUNK - 1}` }, signal: AbortSignal.timeout(STALL_MS) });
        if ((r.status === 403 || r.status === 404) && cursor === 0) {
          resolved = await this.innertube.resolveVideoStream(videoId, h, true);
          total = resolved.contentLength || Infinity;
          r = await fetch(resolved.url, { headers: { 'User-Agent': STREAM_UA, Range: `bytes=0-${Math.min(VIDEO_CHUNK, total) - 1}` }, signal: AbortSignal.timeout(STALL_MS) });
        }
        if (!r.ok && r.status !== 206) throw new Error(`Video stream error (${r.status})`);
        const buf = Buffer.from(await r.arrayBuffer());
        if (!buf.length) break;
        if (!Number.isFinite(total)) total = parseTotalFromContentRange(r.headers.get('content-range')) || cursor + buf.length;
        chunks.push(buf);
        cursor += buf.length;
      }
      await fs.promises.writeFile(`${out}.part`, Buffer.concat(chunks));
      await fs.promises.rename(`${out}.part`, out);
      void this.trimVideoCache();
      return out;
    })().finally(() => this.warming.delete(key));
    this.warming.set(key, job);
    return job;
  }

  /** Keeps the temporary video cache under 400 MB, oldest first. */
  private async trimVideoCache(): Promise<void> {
    try {
      const names = await fs.promises.readdir(this.videoCacheDir);
      const files = await Promise.all(names.filter((n) => n.endsWith('.bin')).map(async (n) => ({ full: path.join(this.videoCacheDir, n), st: await fs.promises.stat(path.join(this.videoCacheDir, n)) })));
      let total = files.reduce((s, f) => s + f.st.size, 0);
      for (const f of files.sort((a, b) => a.st.mtimeMs - b.st.mtimeMs)) {
        if (total <= 400 * 1024 * 1024) break;
        await fs.promises.unlink(f.full).catch(() => {});
        total -= f.st.size;
      }
    } catch {
      /* ignore */
    }
  }

  private async enforceLruCacheCap(): Promise<void> {
    try {
      const dir = this.store.getAudioCacheDir();
      const entries = await fs.promises.readdir(dir);
      const stats = await Promise.all(
        entries.map(async (name) => {
          const full = path.join(dir, name);
          const st = await fs.promises.stat(full);
          return { full, size: st.size, atimeMs: st.mtimeMs };
        })
      );
      let total = stats.reduce((sum, s) => sum + s.size, 0);
      if (total <= MAX_AUDIO_CACHE_BYTES) return;
      stats.sort((a, b) => a.atimeMs - b.atimeMs);
      for (const s of stats) {
        if (total <= MAX_AUDIO_CACHE_BYTES * 0.85) break;
        await fs.promises.unlink(s.full).catch(() => {});
        total -= s.size;
      }
    } catch {
      // Ignore cache cleanup errors
    }
  }

  async getCacheStats(): Promise<{ cacheBytes: number; downloadsBytes: number }> {
    const sumDir = async (dir: string) => {
      try {
        const files = await fs.promises.readdir(dir);
        let total = 0;
        for (const f of files) {
          const st = await fs.promises.stat(path.join(dir, f)).catch(() => null);
          if (st?.isFile()) total += st.size;
        }
        return total;
      } catch {
        return 0;
      }
    };
    const [cacheBytes, downloadsBytes] = await Promise.all([
      sumDir(this.store.getAudioCacheDir()),
      sumDir(this.store.getDownloadsDir()),
    ]);
    return { cacheBytes, downloadsBytes };
  }

  async clearAudioCache(): Promise<void> {
    this.innertube.clearStreamCache();
    try {
      const dir = this.store.getAudioCacheDir();
      const files = await fs.promises.readdir(dir);
      await Promise.all(files.map((f) => fs.promises.unlink(path.join(dir, f)).catch(() => {})));
    } catch {
      // Ignore
    }
  }

  async start(): Promise<number> {
    if (this.server && this.port > 0) return this.port;

    this.server = http.createServer(async (req, res) => {
      try {
        const origin = String(req.headers.origin || '').trim();
        const isAllowedOrigin =
          !origin ||
          origin === 'null' ||
          /^https?:\/\/(?:localhost|127\.0\.0\.1)(?::\d{1,5})?$/i.test(origin);
        if (!isAllowedOrigin) {
          res.writeHead(403);
          res.end('Forbidden origin');
          return;
        }
        if (origin) {
          res.setHeader('Access-Control-Allow-Origin', origin);
          res.setHeader('Vary', 'Origin');
        }
        res.setHeader('Access-Control-Allow-Headers', 'Range, Content-Type');
        res.setHeader('Access-Control-Expose-Headers', 'Content-Range, Accept-Ranges, Content-Length');

        if (req.method === 'OPTIONS') {
          res.writeHead(204);
          res.end();
          return;
        }

        const urlObj = new URL(req.url || '/', 'http://127.0.0.1');
        const parts = urlObj.pathname.split('/').filter(Boolean);
        const tokenParam = urlObj.searchParams.get('token');
        const hasValidToken =
          Boolean(tokenParam) &&
          tokenParam!.length === this.accessToken.length &&
          crypto.timingSafeEqual(Buffer.from(tokenParam!), Buffer.from(this.accessToken));

        // /art/:file -> serves cached local album artwork from disk instead of bloating vault JSON
        if (parts[0] === 'art' && parts[1]) {
          const artName = path.basename(decodeURIComponent(parts[1]));
          const artPath = path.join(this.store.getArtworkCacheDir(), artName);
          if (!artName || !fs.existsSync(artPath)) {
            res.writeHead(404);
            res.end('Artwork not found');
            return;
          }
          const ext = path.extname(artName).toLowerCase();
          const mime = ext === '.png' ? 'image/png' : ext === '.webp' ? 'image/webp' : 'image/jpeg';
          const stat = await fs.promises.stat(artPath);
          res.writeHead(200, {
            'Content-Type': mime,
            'Content-Length': stat.size,
            'Cache-Control': 'public, max-age=604800',
          });
          fs.createReadStream(artPath).pipe(res);
          return;
        }

        // /local/:id -> serves scanned local Windows audio file with byte-range seeking
        if (parts[0] === 'local' && parts[1]) {
          if (!hasValidToken) {
            res.writeHead(403);
            res.end('Forbidden');
            return;
          }
          const trackId = decodeURIComponent(parts[1]);
          const state = this.store.getState();
          const localTrack = state.localTracks.find((t) => t.id === trackId);
          const dlPath = state.downloadedFiles[trackId];
          const filePath = localTrack?.localPath || dlPath;

          if (!filePath || !fs.existsSync(filePath)) {
            res.writeHead(404);
            res.end('Local file not found');
            return;
          }
          await this.serveDiskFile(req, res, filePath);
          return;
        }

        // /video/:id?h=360 -> music video picture (no sound), bounded range proxy
        if (parts[0] === 'video' && parts[1]) {
          if (!hasValidToken) {
            res.writeHead(403);
            res.end('Forbidden');
            return;
          }
          const videoId = decodeURIComponent(parts[1]);
          const h = Math.max(144, Math.min(1080, Number(urlObj.searchParams.get('h')) || 360));
          const warmV = this.warmVideoPath(videoId, h);
          if (fs.existsSync(warmV)) {
            await this.serveDiskFile(req, res, warmV, 'video/mp4');
            return;
          }
          const m = /bytes=(\d+)-(\d*)/.exec(String(req.headers.range || ''));
          const start = m ? parseInt(m[1], 10) : 0;
          const wantEnd = m && m[2] ? parseInt(m[2], 10) : start + VIDEO_CHUNK - 1;
          let resolved = await this.innertube.resolveVideoStream(videoId, h);
          const size = resolved.contentLength;
          if (size && start >= size) {
            res.writeHead(416, { 'Content-Range': `bytes */${size}` });
            res.end();
            return;
          }
          // YouTube refuses ranges that run past the end of small files, so stop at the last byte.
          const end = Math.min(wantEnd, start + VIDEO_CHUNK - 1, size ? size - 1 : Infinity);
          let upstream = await fetch(resolved.url, { headers: { 'User-Agent': STREAM_UA, Range: `bytes=${start}-${end}` }, signal: AbortSignal.timeout(STALL_MS) });
          if (upstream.status === 403 || upstream.status === 404) {
            if (upstream.status === 403) await this.innertube.renewStreams(resolved.session ?? -1);
            resolved = await this.innertube.resolveVideoStream(videoId, h, true);
            upstream = await fetch(resolved.url, { headers: { 'User-Agent': STREAM_UA, Range: `bytes=${start}-${end}` }, signal: AbortSignal.timeout(STALL_MS) });
          }
          if (!upstream.ok && upstream.status !== 206) {
            if (start > 0) {
              // A jump YouTube won't serve yet: read the whole video in order, then serve from disk.
              const file = await this.warmVideo(videoId, h).catch(() => null);
              if (file) {
                await this.serveDiskFile(req, res, file, resolved.mimeType);
                return;
              }
            }
            res.writeHead(502);
            res.end('Video unavailable');
            return;
          }
          const buf = Buffer.from(await upstream.arrayBuffer());
          const total = parseTotalFromContentRange(upstream.headers.get('content-range')) || size || start + buf.length;
          res.writeHead(206, {
            'Content-Type': resolved.mimeType,
            'Accept-Ranges': 'bytes',
            'Content-Length': String(buf.length),
            'Content-Range': `bytes ${start}-${start + buf.length - 1}/${total}`,
          });
          res.end(buf);
          return;
        }

        // /stream/:id -> offline file if downloaded or cached, otherwise bounded 512KB chunked proxy
        if (parts[0] === 'stream' && parts[1]) {
          if (!hasValidToken) {
            res.writeHead(403);
            res.end('Forbidden');
            return;
          }
          const videoId = decodeURIComponent(parts[1]);
          const state = this.store.getState();
          const cachedFile = state.downloadedFiles[videoId];
          if (cachedFile && fs.existsSync(cachedFile)) {
            await this.serveDiskFile(req, res, cachedFile);
            return;
          }

          // Check audio-cache directory if warm full file exists
          const safeId = videoId.replace(/[^A-Za-z0-9_-]/g, '_');
          for (const ext of ['.webm', '.m4a']) {
            const warm = path.join(this.store.getAudioCacheDir(), `${safeId}${ext}`);
            if (fs.existsSync(warm)) {
              await this.serveDiskFile(req, res, warm);
              return;
            }
          }

          const title = urlObj.searchParams.get('title') || undefined;
          const artist = urlObj.searchParams.get('artist') || undefined;
          const quality = (urlObj.searchParams.get('q') as AudioQualityPreference) || undefined;
          const rangeHeader = req.headers.range;

          if (rangeHeader) {
            const m = /bytes=(\d+)-(\d*)/.exec(String(rangeHeader));
            const start = m ? parseInt(m[1], 10) : 0;
            const requestedEnd = m && m[2] ? parseInt(m[2], 10) : start + CHUNK_SIZE - 1;
            const boundedEnd = Math.min(requestedEnd, start + CHUNK_SIZE - 1);

            let got: Awaited<ReturnType<LocalMediaServer['fetchChunk']>>;
            try {
              got = await this.fetchChunk(videoId, start, boundedEnd, title, artist, quality);
            } catch (err) {
              if (start === 0 || !/\(403\)|\(416\)/.test(String((err as Error)?.message))) throw err;
              // A jump into the song YouTube won't serve yet: read it all in order, then serve from disk.
              await this.serveDiskFile(req, res, await this.warmAudio(videoId, title, artist, quality));
              return;
            }
            const { resolved, buf, total, actualEnd } = got;

            res.writeHead(206, {
              'Content-Type': resolved.mimeType || 'audio/webm',
              'Accept-Ranges': 'bytes',
              'Content-Length': String(buf.length),
              'Content-Range': `bytes ${start}-${actualEnd}/${total}`,
            });
            res.end(buf);
            return;
          }

          // Initial or full-stream request without Range header: serve sequential bounded chunks & warm cache
          const first = await this.fetchChunk(videoId, 0, CHUNK_SIZE - 1, title, artist, quality);
          res.writeHead(200, {
            'Content-Type': first.resolved.mimeType || 'audio/webm',
            'Accept-Ranges': 'bytes',
            'Content-Length': String(first.total),
          });
          res.write(first.buf);

          const fullChunks: Buffer[] = [first.buf];
          let cursor = first.actualEnd + 1;
          let aborted = false;
          req.on('close', () => {
            aborted = true;
          });
          while (!aborted && cursor < first.total) {
            const nextEnd = Math.min(cursor + CHUNK_SIZE - 1, first.total - 1);
            const nextChunk = await this.fetchChunk(videoId, cursor, nextEnd, title, artist, quality);
            if (aborted || nextChunk.buf.length === 0) break;
            fullChunks.push(nextChunk.buf);
            res.write(nextChunk.buf);
            cursor = nextChunk.actualEnd + 1;
          }
          if (!aborted) {
            res.end();
            // Save completed stream into bounded 512MB LRU disk cache for instant replays
            if (cursor >= first.total && first.total > 0 && first.total < 40 * 1024 * 1024) {
              const cacheExt = first.resolved.codec === 'OPUS' ? '.webm' : '.m4a';
              const cachePath = path.join(this.store.getAudioCacheDir(), `${safeId}${cacheExt}`);
              void fs.promises
                .writeFile(cachePath, Buffer.concat(fullChunks))
                .then(() => this.enforceLruCacheCap())
                .catch(() => {});
            }
          }
          return;
        }

        res.writeHead(404);
        res.end('Not Found');
      } catch (err: any) {
        if (!res.headersSent) {
          res.writeHead(500, { 'Content-Type': 'text/plain' });
          res.end(err?.message || 'Media proxy error');
        }
      }
    });

    await new Promise<void>((resolve) => {
      this.server!.listen(0, '127.0.0.1', () => {
        const addr = this.server!.address();
        this.port = typeof addr === 'object' && addr ? addr.port : 49152;
        resolve();
      });
    });

    return this.port;
  }

  /**
   * Covers of songs on this PC are served from here, on a different port each start. Links saved last
   * time are pointed at this one.
   */
  relinkArtwork(): void {
    const old = /^http:\/\/127\.0\.0\.1:\d+\/art\//;
    const here = `http://127.0.0.1:${this.port}/art/`;
    const fix = (u?: string | null) => (u && old.test(u) ? u.replace(old, here) : u);
    this.store.update((draft) => {
      const all = [draft.localTracks, draft.likedTracks, draft.dislikedTracks || [], draft.downloadedTracks, ...draft.playlists.map((p) => p.tracks), draft.playbackSnapshot?.queue || [], draft.playbackSnapshot?.currentTrack ? [draft.playbackSnapshot.currentTrack] : []];
      for (const list of all) for (const t of list) t.artworkUrl = fix(t.artworkUrl);
      for (const h of draft.listeningHistory) h.artworkUrl = fix(h.artworkUrl);
      for (const p of draft.playlists) {
        p.artworkUrl = fix(p.artworkUrl);
        p.collageArtworkUrls = (p.collageArtworkUrls || []).map((u) => fix(u) as string);
      }
    });
  }

  /** The song's own file, exactly as it came, saved where the listener can find it. */
  async exportOriginal(track: Track): Promise<string> {
    const file = await this.warmAudio(track.id, track.title, track.artist);
    const out = path.join(this.store.getPublicMp3ExportsDir(), `${sanitizeFileSegment(track.artist)} - ${sanitizeFileSegment(track.title)}${path.extname(file)}`);
    await fs.promises.copyFile(file, out);
    return out;
  }

  getPort(): number {
    return this.port;
  }

  getVideoUrl(videoId: string, maxHeight: number): string {
    return `http://127.0.0.1:${this.port}/video/${encodeURIComponent(videoId)}?h=${Math.round(maxHeight)}&token=${this.accessToken}`;
  }

  getStreamUrl(track: Track): string {
    const base = `http://127.0.0.1:${this.port}`;
    if (track.sourceType === 'LOCAL') {
      return `${base}/local/${encodeURIComponent(track.id)}?token=${this.accessToken}`;
    }
    const q = this.store.getState().settings.qualityPreference || 'HIGHEST_OPUS';
    const qs = new URLSearchParams({
      title: track.title || '',
      artist: track.artist || '',
      q,
      token: this.accessToken,
    });
    return `${base}/stream/${encodeURIComponent(track.id)}?${qs.toString()}`;
  }

  async downloadTrackOffline(track: Track): Promise<string> {
    if (track.sourceType === 'LOCAL' && track.localPath) return track.localPath;
    const safeId = track.id.replace(/[^A-Za-z0-9_-]/g, '_');

    // Reuse warm LRU cache if already streamed cleanly
    for (const ext of ['.webm', '.m4a']) {
      const warm = path.join(this.store.getAudioCacheDir(), `${safeId}${ext}`);
      if (fs.existsSync(warm)) {
        const outPath = path.join(this.store.getDownloadsDir(), `${safeId}${ext}`);
        await fs.promises.copyFile(warm, outPath);
        return outPath;
      }
    }

    const first = await this.fetchChunk(track.id, 0, CHUNK_SIZE - 1, track.title, track.artist);
    const ext = first.resolved.codec === 'OPUS' ? '.webm' : '.m4a';
    const outPath = path.join(this.store.getDownloadsDir(), `${safeId}${ext}`);

    const chunks: Buffer[] = [first.buf];
    let cursor = first.actualEnd + 1;
    while (cursor < first.total) {
      const nextEnd = Math.min(cursor + CHUNK_SIZE - 1, first.total - 1);
      const next = await this.fetchChunk(track.id, cursor, nextEnd, track.title, track.artist);
      if (next.buf.length === 0) break;
      chunks.push(next.buf);
      cursor = next.actualEnd + 1;
    }
    await fs.promises.writeFile(outPath, Buffer.concat(chunks));
    return outPath;
  }

  async readDownloadedBytes(filePath: string): Promise<Uint8Array> {
    const buf = await fs.promises.readFile(filePath);
    return new Uint8Array(buf);
  }

  async saveExportedMp3(track: Track, mp3Bytes: Uint8Array): Promise<string> {
    const dir = this.store.getPublicMp3ExportsDir();
    const filename = `${sanitizeFileSegment(track.artist)} - ${sanitizeFileSegment(track.title)}.mp3`;
    const outPath = path.join(dir, filename);
    await fs.promises.writeFile(outPath, Buffer.from(mp3Bytes));
    return outPath;
  }

  private async serveDiskFile(
    req: http.IncomingMessage,
    res: http.ServerResponse,
    filePath: string,
    mimeOverride?: string
  ): Promise<void> {
    const stat = await fs.promises.stat(filePath);
    const total = stat.size;
    const mime = mimeOverride || mimeForExt(filePath);
    const range = req.headers.range;

    if (range) {
      const m = /bytes=(\d+)-(\d*)/.exec(range);
      if (m) {
        const start = parseInt(m[1], 10);
        const end = m[2] ? Math.min(parseInt(m[2], 10), total - 1) : total - 1;
        if (!Number.isFinite(start) || !Number.isFinite(end) || start < 0 || start >= total || end < start) {
          res.writeHead(416, { 'Content-Range': `bytes */${total}` });
          res.end();
          return;
        }
        res.writeHead(206, {
          'Content-Range': `bytes ${start}-${end}/${total}`,
          'Accept-Ranges': 'bytes',
          'Content-Length': String(end - start + 1),
          'Content-Type': mime,
        });
        fs.createReadStream(filePath, { start, end }).pipe(res);
        return;
      }
    }

    res.writeHead(200, {
      'Content-Length': String(total),
      'Accept-Ranges': 'bytes',
      'Content-Type': mime,
    });
    fs.createReadStream(filePath).pipe(res);
  }

  stop(): void {
    try {
      this.server?.close();
    } catch {
      // ignore
    }
  }
}
