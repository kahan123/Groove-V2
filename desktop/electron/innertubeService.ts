import vm from 'node:vm';
import { currentApiBase } from './cloudService';
import { isAppleMusic, isJioSaavn, readAppleMusic, readJioSaavn, readList } from './importers';
import { bestMatch, CONFIDENT_SCORE, scoreMatch, type SongStub } from './trackMatcher';
import {
  ArtistDetail,
  AudioQualityPreference,
  BrowseCategory,
  CategoryDetail,
  HomeShelf,
  HomeShelfItem,
  ImportedPlaylist,
  Playlist,
  SearchFilter,
  SearchResultBundle,
  Track,
} from './types';
import { looksLikeVideoArtwork, pickAlbumVersion, pickMusicVideo } from './albumAudio';
import { hookFromHeatmap, parseHeatmap, type Hook } from './hooks';
import { StreamSession } from './streamSession';

export interface ResolvedVideoStream {
  url: string;
  mimeType: string;
  height: number;
  /** Bytes in the file (0 when YouTube didn't say). */
  contentLength: number;
  /** Which streaming session made the link. */
  session?: number;
  expiresAt: number;
}

export interface ResolvedAudioStream {
  url: string;
  mimeType: string;
  codec: string;
  bitrateKbps: number;
  /** Which streaming session made the link. */
  session?: number;
  expiresAt: number;
}

const dynamicImportYt = () =>
  new Function('return import("youtubei.js")')() as Promise<typeof import('youtubei.js')>;

const BROWSER_UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36';

const MOOD_PALETTE = ['#10B981', '#8B5CF6', '#EC4899', '#38BDF8', '#F97316', '#2FC2B4', '#F2AE3D', '#F0674A'];

function upscaleThumb(raw: string | undefined | null): string | null {
  if (!raw) return null;
  if (raw.includes('googleusercontent.com') || raw.includes('ggpht.com')) {
    return raw
      .replace(/=w\d+-h\d+[^&\s]*/i, '=w544-h544-l90-rj')
      .replace(/=s\d+([^&\s]*)$/i, '=s576$1');
  }
  return raw;
}

function pickThumb(node: any): string | null {
  const list = Array.isArray(node?.thumbnail)
    ? node.thumbnail
    : node?.thumbnail?.contents ||
      node?.thumbnails ||
      node?.thumbnail?.thumbnails ||
      node?.thumbnail_renderer?.thumbnail?.contents ||
      node?.thumbnailRenderer?.musicThumbnailRenderer?.thumbnail?.thumbnails ||
      [];
  if (!Array.isArray(list) || !list.length) return null;
  const bestItem = [...list].sort((a: any, b: any) => Number(b?.width || 0) - Number(a?.width || 0))[0];
  return upscaleThumb(bestItem?.url || list[0]?.url);
}

function parseClockMs(text: string | undefined | null): number {
  if (!text) return 0;
  const parts = String(text).trim().split(':').map((n) => parseInt(n, 10));
  if (parts.some((n) => !Number.isFinite(n))) return 0;
  if (parts.length === 2) return (parts[0] * 60 + parts[1]) * 1000;
  if (parts.length === 3) return (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000;
  return 0;
}

function normalizeSongItem(item: any): Track | null {
  const id =
    item?.id ||
    item?.video_id ||
    item?.endpoint?.payload?.videoId ||
    item?.flex_columns?.[0]?.title?.runs?.[0]?.endpoint?.payload?.videoId;
  const title =
    item?.title?.text ||
    (typeof item?.title === 'string' ? item.title : null) ||
    item?.flex_columns?.[0]?.title?.text;
  if (!id || !title) return null;

  let artist = 'Unknown Artist';
  let artistId: string | null = null;
  if (Array.isArray(item?.artists) && item.artists.length > 0) {
    artist = item.artists.map((a: any) => a?.name).filter(Boolean).join(', ') || artist;
    artistId = item.artists[0]?.channel_id || item.artists[0]?.endpoint?.payload?.browseId || null;
  } else if (Array.isArray(item?.authors) && item.authors.length > 0) {
    artist = item.authors.map((a: any) => a?.name).filter(Boolean).join(', ') || artist;
  } else if (item?.author?.name || typeof item?.author === 'string') {
    artist = item?.author?.name || item.author;
  } else if (Array.isArray(item?.flex_columns) && item.flex_columns[1]) {
    const subRuns = item.flex_columns[1]?.title?.runs || [];
    const firstArtist = subRuns.find(
      (r: any) => !String(r?.text || '').includes('•') && String(r?.text || '').trim().length > 0
    );
    if (firstArtist?.text) artist = firstArtist.text;
    if (firstArtist?.endpoint?.payload?.browseId) {
      artistId = firstArtist.endpoint.payload.browseId;
    }
  }

  let album: string | null = null;
  let albumId: string | null = null;
  if (item?.album?.name) {
    album = item.album.name;
    albumId = item.album.id || null;
  }

  const secs = Number(item?.duration?.seconds || 0);
  const durationMs =
    Number.isFinite(secs) && secs > 0 ? secs * 1000 : parseClockMs(item?.duration?.text);

  return {
    id: String(id),
    title: String(title),
    artist,
    artistId,
    album,
    albumId,
    durationMs,
    artworkUrl: pickThumb(item),
    sourceType: 'STREAM',
    streamQuality: { codec: 'OPUS', bitrateKbps: 160, isLossless: false },
    addedAt: Date.now(),
  };
}

export class InnerTubeService {
  private ytPromise: Promise<any> | null = null;
  private readonly streamCache = new Map<string, ResolvedAudioStream>();
  /** video id → its album-audio version (null = none / already album audio). */
  private readonly albumAudioCache = new Map<string, Track | null>();
  private readonly musicVideoCache = new Map<string, Track | null>();
  private readonly videoStreamCache = new Map<string, ResolvedVideoStream>();

  /** YouTube Music's label for a video: MUSIC_VIDEO_TYPE_ATV (album audio), _OMV (official video), _UGC (upload)… */
  private async getMusicVideoType(videoId: string): Promise<string | null> {
    const yt = await this.getClient();
    const res = await yt.actions.execute('/next', { client: 'YTMUSIC', videoId });
    const data = res?.data || res;
    let found: string | null = null;
    let first: string | null = null;
    const walk = (o: any) => {
      if (!o || typeof o !== 'object' || found) return;
      const r = o.playlistPanelVideoRenderer;
      const t = r?.navigationEndpoint?.watchEndpoint?.watchEndpointMusicSupportedConfigs?.watchEndpointMusicConfig?.musicVideoType;
      if (r && typeof t === 'string') {
        if (r.videoId === videoId) found = t;
        else if (!first) first = t;
      }
      for (const v of Object.values(o)) walk(v);
    };
    walk(data);
    return found || first;
  }

  /**
   * When `track` is a music video and YouTube Music has the same song as album audio, returns
   * that version (marked with albumAudioOf). Lyrics are timed to album audio, so this keeps them
   * in step and drops video intros and skits. Returns null when there's nothing to swap.
   */
  /**
   * The music video for a song: the track itself when it already is a video, the original video
   * when Groove swapped it for album audio, otherwise a strict search match. Null when there's none.
   */
  async findMusicVideo(track: Track): Promise<Track | null> {
    if (!track?.id || track.sourceType !== 'STREAM') return null;
    if (track.musicVideoOf) return track;
    if (track.albumAudioOf) return { ...track, id: track.albumAudioOf, albumAudioOf: null, musicVideoOf: track.id, artworkUrl: `https://i.ytimg.com/vi/${track.albumAudioOf}/hqdefault.jpg` };
    if (this.musicVideoCache.has(track.id)) return this.musicVideoCache.get(track.id)!;
    const remember = (v: Track | null) => {
      if (this.musicVideoCache.size > 500) this.musicVideoCache.delete(this.musicVideoCache.keys().next().value as string);
      this.musicVideoCache.set(track.id, v);
      return v;
    };
    try {
      const kind = await this.getMusicVideoType(track.id).catch(() => null);
      if (kind === 'MUSIC_VIDEO_TYPE_OMV' || kind === 'MUSIC_VIDEO_TYPE_UGC') return remember({ ...track, musicVideoOf: track.id });
      const yt = await this.getClient();
      const primaryArtist = (track.artist || '').split(/,|&|\bfeat\.?|\bft\.?/i)[0].trim();
      const res = await yt.music.search(`${track.title.replace(/\(.*?\)|\[.*?\]/g, ' ')} ${primaryArtist}`.replace(/\s+/g, ' ').trim(), { type: 'video' });
      const contents = res?.videos?.contents || res?.contents?.[0]?.contents || [];
      const candidates: Track[] = [];
      for (const item of contents) {
        const tr = normalizeSongItem(item);
        if (tr) candidates.push(tr);
        if (candidates.length >= 8) break;
      }
      return remember(pickMusicVideo(track, candidates));
    } catch {
      return null;
    }
  }

  /** The most-replayed part of a video (YouTube's heatmap), or null when it has none. */
  async heatmapHook(videoId: string, durationMs: number): Promise<Hook | null> {
    try {
      const yt = await this.getClient();
      const raw = await yt.actions.execute('/next', { videoId, client: 'WEB', parse: false });
      const markers = parseHeatmap(JSON.stringify(raw?.data ?? raw));
      // The heatmap covers the whole video, so its end is the real length (feed items may not know it).
      const realMs = markers.reduce((m, x) => Math.max(m, x.startMs + x.durationMs), 0);
      return hookFromHeatmap(markers, realMs > 30_000 ? realMs : durationMs);
    } catch {
      return null;
    }
  }

  /** A video-only stream (no sound) at or below maxHeight, preferring H.264 mp4. */
  async resolveVideoStream(videoId: string, maxHeight = 360, forceRefresh = false): Promise<ResolvedVideoStream> {
    const key = `${videoId}_${maxHeight}`;
    const cached = this.videoStreamCache.get(key);
    if (!forceRefresh && cached && cached.expiresAt > Date.now()) return cached;
    const { client: yt, no: session } = await this.streams.get();
    const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36';
    // Some clients' links are refused (403) for some videos: test each one before using it.
    // Same rule as audio: VISIONOS links just need their first bytes; others must carry on past
    // the 1 MB mark (read in order), where YouTube now cuts them off.
    const works = async (url: string, client: string) => {
      try {
        const strict = client !== 'VISIONOS';
        const r = await fetch(url, { headers: { 'User-Agent': UA, Range: strict ? 'bytes=0-1048575' : 'bytes=0-1023' } });
        await r.arrayBuffer().catch(() => null);
        if (!(r.ok || r.status === 206)) return false;
        if (!strict) return true;
        const n = await fetch(url, { headers: { 'User-Agent': UA, Range: 'bytes=1048576-1049599' } });
        await n.arrayBuffer().catch(() => null);
        return n.ok || n.status === 206 || n.status === 416;
      } catch {
        return false;
      }
    };
    for (const client of ['VISIONOS', 'IOS', 'ANDROID_VR'] as const) {
      try {
        const info = await yt.getBasicInfo(videoId, { client });
        const vids = (info?.streaming_data?.adaptive_formats || []).filter((f: any) => f?.has_video && !f?.has_audio && Number(f?.height || 0) > 0);
        const fits = vids.filter((f: any) => Number(f.height) <= maxHeight);
        const pool = fits.length ? fits : vids;
        const score = (f: any) => (Number(f.height) <= maxHeight ? Number(f.height) * 10 : -Number(f.height)) + (String(f.mime_type).includes('avc1') ? 5 : String(f.mime_type).includes('mp4') ? 3 : 0);
        for (const f of [...pool].sort((a: any, b: any) => score(b) - score(a)).slice(0, 2)) {
          const url = f?.url || (await f?.decipher?.(yt.session.player));
          if (!url || !(await works(url, client))) continue;
          const resolved = { url, mimeType: String(f.mime_type || 'video/mp4').split(';')[0], height: Number(f.height), contentLength: Number(f.content_length) || 0, session, expiresAt: Date.now() + 3 * 60 * 60 * 1000 };
          if (this.videoStreamCache.size > 100) this.videoStreamCache.delete(this.videoStreamCache.keys().next().value as string);
          this.videoStreamCache.set(key, resolved);
          return resolved;
        }
      } catch {
        // next client
      }
    }
    throw new Error('No video for this song');
  }

  async findAlbumAudio(track: Track): Promise<Track | null> {
    if (!track?.id || track.sourceType !== 'STREAM' || track.albumAudioOf) return null;
    if (this.albumAudioCache.has(track.id)) return this.albumAudioCache.get(track.id)!;
    const remember = (v: Track | null) => {
      if (this.albumAudioCache.size > 500) this.albumAudioCache.delete(this.albumAudioCache.keys().next().value as string);
      this.albumAudioCache.set(track.id, v);
      return v;
    };
    try {
      const art = looksLikeVideoArtwork(track.artworkUrl);
      if (art === false) return remember(null); // square album art: already album audio
      const kind = await this.getMusicVideoType(track.id).catch(() => null);
      if (kind === 'MUSIC_VIDEO_TYPE_ATV') return remember(null);
      const primaryArtist = (track.artist || '').split(/,|&|\bfeat\.?|\bft\.?/i)[0].trim();
      const query = `${track.title.replace(/\(.*?\)|\[.*?\]/g, ' ')} ${primaryArtist}`.replace(/\s+/g, ' ').trim();
      const candidates = await this.searchSongs(query, 8);
      return remember(pickAlbumVersion(track, candidates));
    } catch {
      return null; // network trouble: just play what was asked, try again next time
    }
  }

  /** Told when a song YouTube has really taken down was found again under another id. */
  onReplaced: ((gone: { id: string; title: string }, track: Track) => void) | null = null;
  private region = '';
  /** The country Home, charts and search are for (two letters; empty lets YouTube decide). */
  setRegion(region: string | undefined): void {
    const next = /^[A-Za-z]{2}$/.test(region || '') ? region!.toUpperCase() : '';
    if (next === this.region) return;
    this.region = next;
    this.ytPromise = null;
  }

  clearStreamCache(): void {
    this.streamCache.clear();
  }

  private async createClient(): Promise<any> {
        const mod = await dynamicImportYt();
        if (mod.Platform?.shim) {
          mod.Platform.shim.eval = async (data: any, env: any) => {
            const props: string[] = [];
            if (env?.n) props.push(`n: exportedVars.nFunction(${JSON.stringify(env.n)})`);
            if (env?.sig) props.push(`sig: exportedVars.sigFunction(${JSON.stringify(env.sig)})`);
            // YouTube's own script turns a link into one that plays. It runs in an empty room: no files, no
            // network, no Groove, two seconds at most, and only text comes back out.
            const code = `JSON.stringify((function () {\n${data.output}\nreturn { ${props.join(', ')} };\n})())`;
            return JSON.parse(String(vm.runInNewContext(code, Object.create(null), { timeout: 2000 })));
          };
        }
        return mod.Innertube.create(this.region ? { location: this.region } : {});
  }

  private async getClient(): Promise<any> {
    if (!this.ytPromise) {
      this.ytPromise = this.createClient().catch((err) => {
        this.ytPromise = null;
        throw err;
      });
    }
    return this.ytPromise;
  }

  /** The session songs are streamed with, kept apart from browsing (see streamSession.ts). */
  private readonly streams = new StreamSession<any>(
    () => this.createClient(),
    async (yt) => {
      // Read a well-known song from the start past 1 MB, in order.
      const info = await yt.getBasicInfo('fsiPzT50ZiM', { client: 'VISIONOS' });
      const f = (info?.streaming_data?.adaptive_formats || []).find((x: any) => x?.has_audio && !x?.has_video && x?.url && Number(x?.content_length || 0) > 1_300_000);
      if (!f) return true;
      const headers = { 'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36' };
      const a = await fetch(f.url, { headers: { ...headers, Range: 'bytes=0-1048575' } });
      await a.arrayBuffer();
      const b = await fetch(f.url, { headers: { ...headers, Range: 'bytes=1048576-1049599' } });
      await b.arrayBuffer();
      return b.status !== 403;
    }
  );

  /** Has a checked streaming session ready before the first song is asked for. */
  primeStreams(): void {
    void this.streams.get().catch(() => {});
  }

  /** A link was cut off part-way: replace the session it came from (once) and forget its links. */
  async renewStreams(session: number): Promise<void> {
    await this.streams.retire(session).catch(() => {});
    for (const cache of [this.streamCache, this.videoStreamCache] as Map<string, { session?: number }>[]) for (const [k, v] of cache) if (v.session === session) cache.delete(k);
  }

  private parseSection(sec: any, idPrefix: string): HomeShelf | null {
    const title = sec?.header?.title?.text || '';
    if (!title || /episode|podcast/i.test(title)) return null;
    const items: HomeShelfItem[] = [];

    for (const raw of sec?.contents || []) {
      const type = raw?.type;
      if (type === 'MusicResponsiveListItem') {
        const track = normalizeSongItem(raw);
        if (track) {
          items.push({
            kind: 'track',
            id: track.id,
            title: track.title,
            subtitle: track.artist,
            artworkUrl: track.artworkUrl,
            track,
          });
        }
      } else {
        const browseId = raw?.endpoint?.payload?.browseId || raw?.id;
        const params = raw?.endpoint?.payload?.params || null;
        const cardTitle = raw?.title?.text || raw?.button_text?.text || (typeof raw?.title === 'string' ? raw.title : '');
        const videoId =
          raw?.endpoint?.payload?.videoId ||
          raw?.thumbnail_overlay?.content?.endpoint?.payload?.videoId ||
          raw?.overlay?.content?.endpoint?.payload?.videoId;
        const subtitleText =
          raw?.subtitle?.text ||
          (Array.isArray(raw?.artists) ? raw.artists.map((a: any) => a?.name).filter(Boolean).join(', ') : '') ||
          raw?.author?.name ||
          '';

        if (videoId && cardTitle) {
          const tr: Track = {
            id: String(videoId),
            title: String(cardTitle),
            artist: subtitleText || 'Groove Mix',
            durationMs: 0,
            artworkUrl: pickThumb(raw),
            sourceType: 'STREAM',
            streamQuality: { codec: 'OPUS', bitrateKbps: 160, isLossless: false },
            addedAt: Date.now(),
          };
          items.push({
            kind: 'track',
            id: tr.id,
            title: tr.title,
            subtitle: tr.artist,
            artworkUrl: tr.artworkUrl,
            track: tr,
          });
        } else if (browseId && cardTitle && !/^(MPLA|MPED)/i.test(String(browseId))) {
          const bid = String(browseId);
          const kind = bid.startsWith('UC')
            ? 'artist'
            : bid.startsWith('MPRE')
              ? 'album'
              : bid.startsWith('FEmusic_') && params
                ? 'category'
                : 'playlist';
          items.push({
            kind,
            id: bid,
            browseId: bid,
            params,
            title: String(cardTitle),
            subtitle:
              subtitleText ||
              (kind === 'artist'
                ? 'Artist'
                : kind === 'album'
                  ? 'Album'
                  : kind === 'category'
                    ? 'Mood & Genre'
                    : 'Playlist'),
            artworkUrl: pickThumb(raw),
          });
        }
      }
    }

    return items.length > 0 ? { id: idPrefix, title, items } : null;
  }

  async getHomeFeed(): Promise<HomeShelf[]> {
    const yt = await this.getClient();
    const [homeRes, exploreRes] = await Promise.allSettled([
      yt.music.getHomeFeed(),
      yt.music.getExplore(),
    ]);

    const rawSections: { sec: any; prefix: string }[] = [];
    if (exploreRes.status === 'fulfilled') {
      (exploreRes.value?.sections || []).forEach((sec: any, idx: number) =>
        rawSections.push({ sec, prefix: `explore_${idx}` })
      );
    }
    if (homeRes.status === 'fulfilled') {
      (homeRes.value?.sections || []).forEach((sec: any, idx: number) =>
        rawSections.push({ sec, prefix: `home_${idx}` })
      );
    }

    const shelves: HomeShelf[] = [];
    const seenTitles = new Set<string>();
    for (const entry of rawSections) {
      const parsed = this.parseSection(entry.sec, entry.prefix);
      if (!parsed) continue;
      const key = parsed.title.toLowerCase();
      if (seenTitles.has(key)) continue;
      seenTitles.add(key);
      shelves.push(parsed);
    }

    // Prioritize Track / Song / Trending / New Albums shelves ahead of user-generated community playlists
    shelves.sort((a, b) => {
      const rank = (s: HomeShelf) => {
        if (/trending/i.test(s.title)) return 0;
        if (/mix|quick|pick|hits/i.test(s.title)) return 1;
        if (/album|single/i.test(s.title)) return 2;
        return 3;
      };
      return rank(a) - rank(b);
    });

    if (shelves.length < 2) {
      const quick = await this.searchSongs('top hits acoustic electronic synthwave', 12);
      if (quick.length) {
        shelves.push({
          id: 'home_discovery',
          title: 'Trending Ceramic Picks',
          items: quick.map((t) => ({
            kind: 'track',
            id: t.id,
            title: t.title,
            subtitle: t.artist,
            artworkUrl: t.artworkUrl,
            track: t,
          })),
        });
      }
    }

    return shelves;
  }

  async getMoodCategories(): Promise<BrowseCategory[]> {
    try {
      const yt = await this.getClient();
      const raw = await yt.actions.execute('/browse', {
        browseId: 'FEmusic_moods_and_genres',
        client: 'YTMUSIC',
      });
      const root = raw?.data;
      const categories: BrowseCategory[] = [];
      const tabs = root?.contents?.singleColumnBrowseResultsRenderer?.tabs || [];
      const sections =
        tabs[0]?.tabRenderer?.content?.sectionListRenderer?.contents || [];

      let colorIdx = 0;
      for (const sec of sections) {
        const items =
          sec?.gridRenderer?.items ||
          sec?.musicCarouselShelfRenderer?.contents ||
          [];
        for (const entry of items) {
          const btn = entry?.musicNavigationButtonRenderer;
          if (!btn) continue;
          const title = (btn.buttonText?.runs || []).map((r: any) => r?.text || '').join('').trim();
          const ep = btn.clickCommand?.browseEndpoint;
          const browseId = ep?.browseId;
          const params = ep?.params || null;
          if (title && browseId) {
            categories.push({
              id: `${browseId}_${params || title}`,
              title,
              browseId,
              params,
              accentColor: MOOD_PALETTE[colorIdx % MOOD_PALETTE.length],
            });
            colorIdx++;
          }
        }
      }
      if (categories.length > 0) return categories.slice(0, 20);
    } catch {
      // Fallback curated categories matching InnerTube genres
    }

    return [
      { id: 'chill', title: 'Chill', browseId: 'FEmusic_moods_and_genres_category', params: 'ggMPOg1uX1JOQWZFeDByc2Jm', accentColor: MOOD_PALETTE[0] },
      { id: 'focus', title: 'Focus', browseId: 'FEmusic_moods_and_genres_category', params: 'ggMPOg1uX0UzT2ZFeDByc2Jm', accentColor: MOOD_PALETTE[1] },
      { id: 'energize', title: 'Energize', browseId: 'FEmusic_moods_and_genres_category', params: 'ggMPOg1uX1lMbVZFeDByc2Jm', accentColor: MOOD_PALETTE[2] },
      { id: 'workout', title: 'Workout', browseId: 'FEmusic_moods_and_genres_category', params: 'ggMPOg1uX2lRZUZFeDByc2Jm', accentColor: MOOD_PALETTE[3] },
      { id: 'party', title: 'Party', browseId: 'FEmusic_moods_and_genres_category', params: 'ggMPOg1uX3VHaVZFeDByc2Jm', accentColor: MOOD_PALETTE[4] },
      { id: 'sleep', title: 'Sleep', browseId: 'FEmusic_moods_and_genres_category', params: 'ggMPOg1uX1N5aVZFeDByc2Jm', accentColor: MOOD_PALETTE[5] },
    ];
  }

  async getCategoryContent(browseId: string, params?: string | null, fallbackTitle?: string): Promise<CategoryDetail> {
    const yt = await this.getClient();
    const shelves: HomeShelf[] = [];
    let pageTitle = fallbackTitle || 'Genre & Mood';

    try {
      const raw = await yt.actions.execute('/browse', {
        browseId,
        ...(params ? { params } : {}),
        client: 'YTMUSIC',
        parse: true,
      });
      const headerTitle = raw?.header?.title?.text;
      if (headerTitle) pageTitle = headerTitle;
      const sections = raw?.sections || raw?.contents?.sections || [];
      sections.forEach((sec: any, idx: number) => {
        const parsed = this.parseSection(sec, `cat_${idx}`);
        if (parsed) shelves.push(parsed);
      });
    } catch {
      // Fallback below
    }

    if (!shelves.length && fallbackTitle) {
      const tracks = await this.searchSongs(`${fallbackTitle} hits music`, 18);
      if (tracks.length) {
        shelves.push({
          id: 'cat_fallback',
          title: `${pageTitle} Mix`,
          items: tracks.map((t) => ({
            kind: 'track',
            id: t.id,
            title: t.title,
            subtitle: t.artist,
            artworkUrl: t.artworkUrl,
            track: t,
          })),
        });
      }
    }

    return { title: pageTitle, browseId, shelves };
  }

  async getArtistDetail(browseId: string): Promise<ArtistDetail> {
    const yt = await this.getClient();
    const artistData = await yt.music.getArtist(browseId);
    const header = artistData?.header;
    const name = header?.title?.text || 'Artist';
    const subscriberCount =
      header?.subscription_button?.subscribe_count?.text ||
      header?.subtitle?.text ||
      null;
    const description = header?.description?.text || null;
    const artworkUrl = pickThumb(header);

    const topTracks: Track[] = [];
    const albums: HomeShelfItem[] = [];

    for (const sec of artistData?.sections || []) {
      const titleText = String(sec?.header?.title?.text || '').toLowerCase();
      for (const raw of sec?.contents || []) {
        if (raw?.type === 'MusicResponsiveListItem') {
          const tr = normalizeSongItem(raw);
          if (tr) {
            if (tr.artist === 'Unknown Artist') tr.artist = name;
            topTracks.push(tr);
          }
        } else {
          const bid = raw?.endpoint?.payload?.browseId || raw?.id;
          const cardTitle = raw?.title?.text || raw?.title;
          if (bid && cardTitle && (String(bid).startsWith('MPRE') || /album|single|ep/i.test(titleText))) {
            albums.push({
              kind: 'album',
              id: String(bid),
              browseId: String(bid),
              title: String(cardTitle),
              subtitle: raw?.subtitle?.text || name,
              artworkUrl: pickThumb(raw),
            });
          } else {
            const vid = raw?.endpoint?.payload?.videoId || raw?.thumbnail_overlay?.content?.endpoint?.payload?.videoId;
            if (vid && cardTitle) {
              topTracks.push({
                id: String(vid),
                title: String(cardTitle),
                artist: name,
                durationMs: 0,
                artworkUrl: pickThumb(raw),
                sourceType: 'STREAM',
                streamQuality: { codec: 'OPUS', bitrateKbps: 160, isLossless: false },
                addedAt: Date.now(),
              });
            }
          }
        }
      }
    }

    return {
      id: browseId,
      browseId,
      name,
      subscriberCount,
      description,
      artworkUrl,
      topTracks: topTracks.slice(0, 25),
      albums: albums.slice(0, 18),
    };
  }

  async searchSuggestions(query: string): Promise<string[]> {
    const q = query.trim();
    if (!q) return [];
    try {
      const yt = await this.getClient();
      const res = await yt.music.getSearchSuggestions(q);
      const out: string[] = [];
      for (const sec of res || []) {
        for (const item of sec?.contents || []) {
          const text = item?.suggestion?.text || item?.title?.text || '';
          if (text && !out.includes(text)) out.push(text);
        }
      }
      return out.slice(0, 8);
    } catch {
      return [];
    }
  }

  async searchSongs(query: string, limit = 24): Promise<Track[]> {
    const yt = await this.getClient();
    const res = await yt.music.search(query, { type: 'song' });
    const list: Track[] = [];
    const contents = res?.songs?.contents || res?.contents?.[0]?.contents || [];
    for (const item of contents) {
      const tr = normalizeSongItem(item);
      if (tr) list.push(tr);
      if (list.length >= limit) break;
    }
    return list;
  }

  async searchAll(query: string, filter: SearchFilter): Promise<SearchResultBundle> {
    const yt = await this.getClient();
    const bundle: SearchResultBundle = { topResult: null, songs: [], albums: [], artists: [], playlists: [] };
    const parts: Promise<void>[] = [];
    const part = (on: boolean, run: () => Promise<void>) => void (on && parts.push(run().catch(() => {})));

    part(filter === 'ALL', async () => {
      {
        const res = await yt.music.search(query);
        const card = res?.top_shelf || res?.contents?.find((s: any) => s?.type === 'MusicCardShelf');
        if (card) {
          const vid = card?.endpoint?.payload?.videoId || card?.on_tap?.payload?.videoId;
          const bid = card?.endpoint?.payload?.browseId || card?.on_tap?.payload?.browseId;
          const cardTitle = card?.title?.text;
          const sub = card?.subtitle?.text || '';
          const art = pickThumb(card);
          if (vid && cardTitle) {
            const topTrack: Track = {
              id: String(vid),
              title: String(cardTitle),
              artist: sub.split('•').slice(1).join(' ').trim() || sub || 'Top Result',
              durationMs: 0,
              artworkUrl: art,
              sourceType: 'STREAM',
              streamQuality: { codec: 'OPUS', bitrateKbps: 160, isLossless: false },
              addedAt: Date.now(),
            };
            bundle.topResult = {
              kind: 'track',
              id: topTrack.id,
              title: topTrack.title,
              subtitle: topTrack.artist,
              artworkUrl: art,
              track: topTrack,
            };
          } else if (bid && cardTitle) {
            const b = String(bid);
            bundle.topResult = {
              kind: b.startsWith('UC') ? 'artist' : b.startsWith('MPRE') ? 'album' : 'playlist',
              id: b,
              browseId: b,
              title: String(cardTitle),
              subtitle: sub || 'Top Result',
              artworkUrl: art,
            };
          }
        }
      }
    });

    let songsFailed: unknown = null;
    part(filter === 'SONGS' || filter === 'ALL', async () => {
      try {
        bundle.songs = await this.searchSongs(query, 28);
      } catch (err) {
        songsFailed = err;
      }
    });

    part(filter === 'ARTISTS' || filter === 'ALL', async () => {
      {
        const res = await yt.music.search(query, { type: 'artist' });
        for (const item of res?.artists?.contents || []) {
          const id = item?.id || item?.endpoint?.payload?.browseId;
          const title = item?.name || item?.title?.text || item?.flex_columns?.[0]?.title?.text;
          if (!id || !title) continue;
          bundle.artists.push({
            kind: 'artist',
            id: String(id),
            browseId: String(id),
            title: String(title),
            subtitle: item?.subscribers || item?.subtitle?.text || 'Artist',
            artworkUrl: pickThumb(item),
          });
        }
      }
    });

    part(filter === 'ALBUMS' || filter === 'ALL', async () => {
      {
        const res = await yt.music.search(query, { type: 'album' });
        for (const item of res?.albums?.contents || []) {
          const id = item?.id || item?.endpoint?.payload?.browseId;
          const title = item?.title?.text || item?.title;
          if (!id || !title) continue;
          bundle.albums.push({
            kind: 'album',
            id: String(id),
            browseId: String(id),
            title: String(title),
            subtitle: item?.author?.name || item?.subtitle?.text || 'Album',
            artworkUrl: pickThumb(item),
          });
        }
      }
    });

    part(filter === 'PLAYLISTS' || filter === 'ALL', async () => {
      {
        const res = await yt.music.search(query, { type: 'playlist' });
        for (const item of res?.playlists?.contents || []) {
          const id = item?.id || item?.endpoint?.payload?.browseId;
          const title = item?.title?.text || item?.title;
          if (!id || !title) continue;
          bundle.playlists.push({
            kind: 'playlist',
            id: String(id),
            browseId: String(id),
            title: String(title),
            subtitle: item?.author?.name || item?.subtitle?.text || 'Playlist',
            artworkUrl: pickThumb(item),
          });
        }
      }
    });
    await Promise.all(parts);
    // Nothing at all came back: say so instead of "no results".
    if (songsFailed && !bundle.albums.length && !bundle.artists.length && !bundle.playlists.length && !bundle.topResult) throw songsFailed;
    if (!bundle.topResult && bundle.songs[0] && (filter === 'SONGS' || filter === 'ALL')) {
      const s = bundle.songs[0];
      bundle.topResult = { kind: 'track', id: s.id, title: s.title, subtitle: s.artist, artworkUrl: s.artworkUrl, track: s };
    }
    return bundle;
  }

  async getBrowseCollection(browseId: string): Promise<{ title: string; subtitle: string; artworkUrl: string | null; tracks: Track[] }> {
    const yt = await this.getClient();
    const cleanId = browseId.replace(/^VL/, '');
    const isAlbum = browseId.startsWith('MPRE');

    let title = 'Collection';
    let subtitle = isAlbum ? 'Album' : 'Playlist';
    let artworkUrl: string | null = null;
    const tracks: Track[] = [];

    try {
      const data: any = isAlbum ? await yt.music.getAlbum(browseId) : await yt.music.getPlaylist(cleanId);
      title = data?.header?.title?.text || title;
      subtitle = data?.header?.subtitle?.text || subtitle;
      artworkUrl = pickThumb(data?.header);
      const rawList = data?.contents?.length ? data.contents : data?.items || [];
      for (const item of rawList) {
        const tr = normalizeSongItem(item);
        if (tr) {
          if (!tr.artworkUrl && artworkUrl) tr.artworkUrl = artworkUrl;
          tracks.push(tr);
        }
      }
      // YouTube hands out 100 songs at a time.
      let page = data;
      for (let n = 0; n < 60 && !isAlbum && page?.has_continuation; n++) {
        page = await page.getContinuation().catch(() => null);
        const more: any[] = page?.contents?.length ? page.contents : page?.items || [];
        if (!more.length) break;
        for (const item of more) {
          const tr = normalizeSongItem(item);
          if (tr) tracks.push(!tr.artworkUrl && artworkUrl ? { ...tr, artworkUrl } : tr);
        }
      }
    } catch {
      // Fallback via standard YouTube playlist API when Music playlist wrapper rejects
    }

    if (tracks.length === 0 && !isAlbum) {
      try {
        const ytPl: any = await yt.getPlaylist(cleanId);
        if (ytPl?.info?.title) title = ytPl.info.title;
        if (!artworkUrl) artworkUrl = pickThumb(ytPl?.info);
        for (const v of ytPl?.videos || []) {
          const tr = normalizeSongItem(v);
          if (tr) {
            if (!tr.artworkUrl && artworkUrl) tr.artworkUrl = artworkUrl;
            tracks.push(tr);
          }
        }
        let page = ytPl;
        for (let n = 0; n < 60 && page?.has_continuation; n++) {
          page = await page.getContinuation().catch(() => null);
          const more: any[] = page?.videos || [];
          if (!more.length) break;
          for (const v of more) {
            const tr = normalizeSongItem(v);
            if (tr) tracks.push(tr);
          }
        }
      } catch {
        // Ignore if genuinely empty/private
      }
    }

    if (!artworkUrl && tracks[0]?.artworkUrl) {
      artworkUrl = tracks[0].artworkUrl;
    }

    return { title, subtitle, artworkUrl, tracks };
  }

  async getNextRadio(videoId: string): Promise<Track[]> {
    if (!videoId || videoId.startsWith('local_')) return [];
    try {
      const yt = await this.getClient();
      const panel = await yt.music.getUpNext(videoId, true);
      const tracks: Track[] = [];
      for (const item of panel?.contents || []) {
        const id = item?.video_id || item?.endpoint?.payload?.videoId;
        const title = item?.title?.text;
        if (!id || !title || id === videoId) continue;
        tracks.push({
          id: String(id),
          title: String(title),
          artist: item?.artists?.map((a: any) => a?.name).filter(Boolean).join(', ') || item?.author || 'Groove Radio',
          durationMs: Number(item?.duration?.seconds || 0) * 1000,
          artworkUrl: pickThumb(item),
          sourceType: 'STREAM',
          streamQuality: { codec: 'OPUS', bitrateKbps: 160, isLossless: false },
          addedAt: Date.now(),
        });
      }
      return tracks.slice(0, 18);
    } catch {
      return [];
    }
  }

  async getSmartMixRadio(
    videoId: string,
    seedArtist?: string
  ): Promise<Track[]> {
    const query = seedArtist ? `${seedArtist} similar songs mix` : 'music mix';
    const [upNextRes, steerRes] = await Promise.allSettled([
      this.getNextRadio(videoId),
      seedArtist ? this.searchSongs(query, 8) : Promise.resolve([] as Track[]),
    ]);
    const a = upNextRes.status === 'fulfilled' ? upNextRes.value : [];
    const b = steerRes.status === 'fulfilled' ? steerRes.value : [];
    const out: Track[] = [];
    const seen = new Set<string>([videoId]);
    const max = Math.max(a.length, b.length);
    for (let i = 0; i < max; i++) {
      if (a[i] && !seen.has(a[i].id)) {
        seen.add(a[i].id);
        out.push(a[i]);
      }
      if (b[i] && !seen.has(b[i].id)) {
        seen.add(b[i].id);
        out.push(b[i]);
      }
    }
    return out.slice(0, 20);
  }

  async resolveAudioStream(
    videoId: string,
    forceRefresh = false,
    titleHint?: string,
    artistHint?: string,
    quality: AudioQualityPreference = 'HIGHEST_OPUS'
  ): Promise<ResolvedAudioStream> {
    const cacheKey = `${videoId}_${quality}`;
    const now = Date.now();
    const cached = this.streamCache.get(cacheKey);
    if (!forceRefresh && cached && cached.expiresAt > now) {
      return cached;
    }

    const { client: yt, no: session } = await this.streams.get();

    const tryResolveId = async (targetId: string): Promise<ResolvedAudioStream | null> => {
      // YouTube (Dec 2026) refuses any jump into a file it hasn't sent yet, and links from the
      // IOS / ANDROID_VR clients are cut off after about 1 MB. So a link is checked by reading
      // from the start, in order: VISIONOS links only need their first bytes; others must also
      // carry on past the 1 MB mark, or the song would die after a second or two.
      const validatePlayableUrl = async (
        url: string,
        mime: string,
        bitrate: number,
        client: string = 'VISIONOS'
      ): Promise<ResolvedAudioStream | null> => {
        const ua =
          'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36';
        const strict = client !== 'VISIONOS';
        const rHead = await fetch(url, { headers: { 'User-Agent': ua, Range: strict ? 'bytes=0-1048575' : 'bytes=0-1023' } });
        if (!rHead.ok) return null;
        const cr = rHead.headers.get('content-range') || '';
        const totalMatch = /\/(\d+)$/.exec(cr);
        const total = totalMatch ? parseInt(totalMatch[1], 10) : 0;
        await rHead.arrayBuffer().catch(() => null);
        if (strict && total > 1_100_000) {
          const rNext = await fetch(url, { headers: { 'User-Agent': ua, Range: 'bytes=1048576-1049599' } });
          await rNext.arrayBuffer().catch(() => null);
          if (!rNext.ok) return null;
        }
        const codec = mime.includes('opus') ? 'OPUS' : mime.includes('mp4') ? 'M4A' : 'AUDIO';
        return {
          url,
          mimeType: mime.split(';')[0] || 'audio/webm',
          codec,
          bitrateKbps: Math.round((bitrate || 144000) / 1000),
          session,
          expiresAt: now + 3 * 60 * 60 * 1000,
        };
      };

      // VISIONOS first -> IOS -> ANDROID_VR (respecting WebM/Opus compatibility & quality preference)
      for (const client of ['VISIONOS', 'IOS', 'ANDROID_VR'] as const) {
        try {
          const info = await yt.getBasicInfo(targetId, { client });
          const formats = (info?.streaming_data?.adaptive_formats || []).filter(
            (f: any) => f?.has_audio && !f?.has_video
          );
          if (!formats.length) continue;

          const sorted = [...formats].sort((a: any, b: any) => {
            const aMime = String(a?.mime_type || '').toLowerCase();
            const bMime = String(b?.mime_type || '').toLowerCase();
            const aOpus = aMime.includes('webm') ? 1 : 0;
            const bOpus = bMime.includes('webm') ? 1 : 0;
            const aMp4 = aMime.includes('mp4') ? 1 : 0;
            const bMp4 = bMime.includes('mp4') ? 1 : 0;
            const aBr = Number(a?.bitrate || 0);
            const bBr = Number(b?.bitrate || 0);
            if (quality === 'DATA_SAVER') {
              if (aOpus !== bOpus) return bOpus - aOpus;
              return aBr - bBr;
            }
            if (quality === 'BALANCED_M4A') {
              if (aMp4 !== bMp4) return bMp4 - aMp4;
              const aBal = aBr > 0 && aBr <= 165000 ? 1 : 0;
              const bBal = bBr > 0 && bBr <= 165000 ? 1 : 0;
              if (aBal !== bBal) return bBal - aBal;
              return bBr - aBr;
            }
            // HIGHEST_OPUS: Strongly prefer WebM Opus at highest bitrate
            if (aOpus !== bOpus) return bOpus - aOpus;
            return bBr - aBr;
          });

          for (const fmt of sorted) {
            const url = fmt?.url || (await fmt?.decipher(yt.session.player));
            if (!url) continue;
            const valid = await validatePlayableUrl(
              url,
              String(fmt?.mime_type || 'audio/webm'),
              Number(fmt?.bitrate || 144000),
              client
            );
            if (valid) return valid;
          }
        } catch {
          // Try next client
        }
      }

      // WEB_REMIX fallback
      try {
        const info = await yt.music.getInfo(targetId);
        if (info?.streaming_data) {
          const fmt =
            quality === 'BALANCED_M4A'
              ? info.chooseFormat({ type: 'audio', quality: 'best', format: 'mp4' }) ||
                info.chooseFormat({ type: 'audio', quality: 'best' })
              : info.chooseFormat({ type: 'audio', quality: 'best', format: 'webm' }) ||
                info.chooseFormat({ type: 'audio', quality: 'best' });
          const url = fmt?.url || (await fmt?.decipher(yt.session.player));
          if (url) {
            const valid = await validatePlayableUrl(
              url,
              String(fmt?.mime_type || 'audio/webm'),
              Number(fmt?.bitrate || 144000),
              'WEB_REMIX'
            );
            if (valid) return valid;
          }
        }
      } catch {
        // Ignore
      }
      return null;
    };

    let resolved = await tryResolveId(videoId);

    if (!resolved && titleHint) {
      const candidates = await this.searchSongs(`${titleHint} ${artistHint || ''}`.trim(), 8).catch(() => [] as Track[]);
      const same = candidates.filter((c) => c.id !== videoId && scoreMatch({ title: titleHint, artist: artistHint || '' }, c) >= 0.7).slice(0, 3);
      for (const cand of same) {
        resolved = await tryResolveId(cand.id);
        if (!resolved) continue;
        // Only when YouTube says the old one is gone (not a hiccup), and only for the same recording.
        if (scoreMatch({ title: titleHint, artist: artistHint || '' }, cand) >= 0.88) {
          const status = await yt.getBasicInfo(videoId).then((i: any) => String(i?.playability_status?.status || '')).catch(() => '');
          if (status === 'ERROR' || status === 'UNPLAYABLE') this.onReplaced?.({ id: videoId, title: titleHint }, cand);
        }
        break;
      }
    }

    if (!resolved) {
      throw new Error(`Unable to resolve audio stream for track ${videoId}`);
    }

    this.streamCache.set(cacheKey, resolved);
    return resolved;
  }

  /**
   * The same recording under another id, for a song YouTube has taken down. Null when Groove isn't
   * sure: a wrong song in someone's playlist is worse than a missing one.
   */
  async findReplacement(track: Track): Promise<Track | null> {
    const stub = { title: track.title, artist: track.artist, durationMs: track.durationMs };
    const found = await this.searchSongs(`${track.title} ${track.artist}`.trim(), 10).catch(() => [] as Track[]);
    const best = bestMatch(stub, found.filter((t) => t.id !== track.id));
    if (!best || best.score < 0.82) return null;
    const plays = await this.resolveAudioStream(best.track.id).then(() => true).catch(() => false);
    return plays ? { ...best.track, artworkUrl: best.track.artworkUrl || track.artworkUrl, album: best.track.album || track.album } : null;
  }

  /** The real song for a stub, or null. Looks among songs first, then among everything. */
  private async matchOne(s: SongStub): Promise<Track | null> {
    const query = `${s.title} ${s.artist}`.trim();
    const songs = await this.searchSongs(query, 6);
    const first = bestMatch(s, songs);
    if (first && first.score >= CONFIDENT_SCORE) return first.track;
    // Older and self-released songs are often only there as videos.
    const yt = await this.getClient();
    const res = await yt.music.search(query, { type: 'video' }).catch(() => null);
    const videos: Track[] = (res?.videos?.contents || res?.contents?.[0]?.contents || []).slice(0, 6).map(normalizeSongItem).filter(Boolean);
    const second = bestMatch(s, videos);
    return (first && second ? (second.score > first.score + 0.05 ? second : first) : first || second)?.track || null;
  }

  async matchStubsDetailed(
    stubs: { title: string; artist: string; durationMs?: number }[],
    onProgress?: (done: number, total: number) => void,
    isCancelled?: () => boolean
  ): Promise<{ matched: Track[]; unmatched: string[] }> {
    const out: Track[] = [];
    const unmatched: string[] = [];
    const seenIds = new Set<string>();
    const total = stubs.length;
    const batchSize = 4;

    for (let i = 0; i < total; i += batchSize) {
      if (isCancelled?.()) break;
      const slice = stubs.slice(i, i + batchSize);
      const settled = await Promise.allSettled(slice.map(async (s) => ({ stub: s, pick: await this.matchOne(s) })));
      for (let j = 0; j < settled.length; j++) {
        const res = settled[j];
        const stub = slice[j];
        if (res.status === 'fulfilled' && res.value.pick) {
          const pick = res.value.pick;
          if (!seenIds.has(pick.id)) {
            seenIds.add(pick.id);
            out.push(pick);
          }
        } else {
          unmatched.push(stub.artist ? `${stub.title} - ${stub.artist}` : stub.title);
        }
      }
      onProgress?.(Math.min(total, i + slice.length), total);
    }
    return { matched: out, unmatched };
  }

  /** Finds a list of songs and makes a playlist of them, saying which ones couldn't be found. */
  private async playlistFrom(
    from: { name: string; description: string; artworkUrl?: string | null; sourceProvider?: Playlist['sourceProvider']; sourceId?: string | null; sourceUrl?: string | null; note?: string },
    songs: SongStub[],
    onProgress?: (done: number, total: number) => void
  ): Promise<ImportedPlaylist> {
    const { matched, unmatched } = await this.matchStubsDetailed(songs, onProgress);
    if (!matched.length) throw new Error('None of those songs could be found on YouTube Music.');
    const art = matched.map((t) => t.artworkUrl).filter((x): x is string => Boolean(x));
    const now = Date.now();
    return {
      id: `pl_${now}`,
      name: from.name,
      description: from.description,
      artworkUrl: from.artworkUrl || art[0] || null,
      collageArtworkUrls: Array.from(new Set(art)).slice(0, 4),
      isLocal: true,
      isEditable: true,
      tracks: matched,
      createdAt: now,
      updatedAt: now,
      sourceProvider: from.sourceProvider ?? null,
      sourceId: from.sourceId ?? null,
      sourceUrl: from.sourceUrl ?? null,
      lastSyncedAt: from.sourceId ? now : 0,
      unmatched,
      total: songs.length,
      note: from.note,
    };
  }

  async importFromInput(
    rawInput: string,
    customName?: string,
    onProgress?: (done: number, total: number) => void
  ): Promise<ImportedPlaylist> {
    let trimmed = rawInput.trim();
    if (!trimmed) throw new Error('Enter a playlist URL, Groove share code, or track list');

    // Expand Spotify short links (spotify.link / spoti.fi)
    const shortMatch = trimmed.match(/https?:\/\/(?:spotify\.link|spoti\.fi)\/[A-Za-z0-9]+/i);
    if (shortMatch) {
      try {
        const res = await fetch(shortMatch[0], { redirect: 'follow' });
        if (res.url) trimmed = res.url;
      } catch {
        // Continue with original input
      }
    }

    // 1. Groove Share URL or 8-hex share code (`groove://share/CODE` / `share:CODE` / `?code=CODE`)
    const shareMatch =
      trimmed.match(/[?&]code=([A-Za-z0-9]{6,16})/i) ||
      trimmed.match(/groove:\/\/share\/([A-Za-z0-9]{6,16})/i) ||
      trimmed.match(/^share:([A-Za-z0-9]{6,16})$/i);
    if (shareMatch) {
      const code = shareMatch[1];
      const res = await fetch(`${currentApiBase()}/api/share/playlist?code=${encodeURIComponent(code)}`);
      if (!res.ok) throw new Error(`Shared playlist "${code}" not found`);
      const dto = (await res.json()) as any;
      const tracks: Track[] = (dto?.tracks || []).map((t: any) => ({
        id: String(t.id),
        title: String(t.title || 'Track'),
        artist: String(t.artist || 'Unknown Artist'),
        album: t.album || null,
        durationMs: Number(t.durationMs || 0),
        artworkUrl: t.artworkUrl || null,
        sourceType: t.sourceType === 'LOCAL' ? 'LOCAL' : 'STREAM',
        streamQuality: { codec: t.codec || 'OPUS', bitrateKbps: Number(t.bitrateKbps || 160), isLossless: Boolean(t.isLossless) },
        addedAt: Date.now(),
      }));
      const artList = tracks.map((t) => t.artworkUrl).filter((x): x is string => Boolean(x));
      return {
        id: `pl_${Date.now()}`,
        name: customName?.trim() || dto.name || 'Shared Groove Mix',
        description: dto.description || `Shared by ${dto.ownerName || 'Groove Listener'}`,
        artworkUrl: dto.artworkUrl || artList[0] || null,
        collageArtworkUrls: Array.from(new Set(artList)).slice(0, 4),
        isLocal: true,
        isEditable: true,
        tracks,
        createdAt: Date.now(),
        updatedAt: Date.now(),
        sourceProvider: dto.collaborative === false ? null : 'shared',
        sourceId: dto.collaborative === false ? null : code,
      };
    }

    // Apple Music and JioSaavn, by link
    const page = async (url: string) => {
      const res = await fetch(url, { headers: { 'User-Agent': BROWSER_UA, 'Accept-Language': 'en' }, signal: AbortSignal.timeout(20_000) });
      if (!res.ok) throw new Error('That link didn’t open. Make sure it’s public.');
      return res.text();
    };
    const link = trimmed.match(/https?:\/\/\S+/)?.[0] || '';
    const foreign = isAppleMusic(link) ? await readAppleMusic(link, page) : isJioSaavn(link) ? await readJioSaavn(link, page) : null;
    if (foreign) {
      return this.playlistFrom({ name: customName?.trim() || foreign.name, description: foreign.description || 'Imported playlist', artworkUrl: foreign.artworkUrl, sourceProvider: 'link', sourceId: link, sourceUrl: link, note: foreign.note }, foreign.songs, onProgress);
    }

    // 2. YouTube / YT Music playlist ID or single watch video
    const listMatch = trimmed.match(/[?&]list=([A-Za-z0-9_-]+)/);
    if (listMatch) {
      const listId = listMatch[1];
      const fetched = await this.getBrowseCollection(listId);
      if (!fetched.tracks.length) throw new Error('No public tracks found in this YouTube playlist.');
      const artList = fetched.tracks.map((t) => t.artworkUrl).filter((x): x is string => Boolean(x));
      return {
        id: `pl_${Date.now()}`,
        name: customName?.trim() || fetched.title || 'Imported Playlist',
        description: fetched.subtitle || 'Imported from YouTube Music',
        artworkUrl: fetched.artworkUrl || artList[0] || null,
        collageArtworkUrls: Array.from(new Set(artList)).slice(0, 4),
        isLocal: true,
        isEditable: true,
        tracks: fetched.tracks,
        createdAt: Date.now(),
        updatedAt: Date.now(),
        sourceProvider: 'youtube',
        sourceId: listId,
        sourceUrl: `https://music.youtube.com/playlist?list=${listId}`,
        lastSyncedAt: Date.now(),
      };
    }

    // 3. Spotify URI or URL (playlist / album / track)
    const spUriMatch = trimmed.match(/^spotify:(playlist|album|track):([A-Za-z0-9]+)/i);
    const spWebMatch = trimmed.match(/open\.spotify\.com\/(?:intl-[a-z-]+\/)?(playlist|album|track)\/([A-Za-z0-9]+)/i);
    const spKind = (spUriMatch?.[1] || spWebMatch?.[1])?.toLowerCase();
    const spId = spUriMatch?.[2] || spWebMatch?.[2];

    if (spKind && spId) {
      const embedUrl = `https://open.spotify.com/embed/${spKind}/${spId}`;
      const res = await fetch(embedUrl, {
        signal: AbortSignal.timeout(20_000),
        headers: {
          'User-Agent':
            'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36',
        },
      });
      const html = await res.text();
      const scriptMatch = html.match(/<script[^>]*id="__NEXT_DATA__"[^>]*>([\s\S]*?)<\/script>/i);
      const parsed = scriptMatch ? JSON.parse(scriptMatch[1]) : null;
      const entity = parsed?.props?.pageProps?.state?.data?.entity;
      let rawTracks: SongStub[] = (entity?.trackList || []).map((t: any) => ({
        title: String(t?.title || ''),
        artist: String(t?.subtitle || ''),
        durationMs: Number(t?.duration) || undefined,
      }));
      if (spKind === 'track' && !rawTracks.length && entity?.name) {
        rawTracks = [
          {
            title: String(entity.name),
            artist: Array.isArray(entity.artists) ? entity.artists.map((a: any) => a?.name).join(' ') : String(entity.subtitle || ''),
          },
        ];
      }
      if (!rawTracks.length) throw new Error('Could not read Spotify tracks. Make sure the link is public.');
      const full = spKind !== 'playlist' || rawTracks.length < 100;
      return this.playlistFrom(
        {
          name: customName?.trim() || entity?.name || 'From Spotify',
          description: 'From Spotify',
          artworkUrl: entity?.coverArt?.sources?.[0]?.url || null,
          sourceProvider: 'spotify',
          sourceId: spId,
          sourceUrl: `https://open.spotify.com/${spKind}/${spId}`,
          note: full ? undefined : 'Spotify only shows the first 100 songs of a link. For the rest, export the playlist as a CSV file (exportify.app does it) and import that.',
        },
        rawTracks,
        onProgress
      );
    }

    // 4. A pasted list ("Title - Artist" per line) or the text of a CSV file
    const songs = readList(trimmed);
    if (!songs.length) throw new Error('That isn’t a link or a list of songs Groove can read.');
    return this.playlistFrom({ name: customName?.trim() || 'Imported songs', description: 'Imported list' }, songs, onProgress);
  }
}
