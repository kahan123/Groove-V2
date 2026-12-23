/*
 * Things that move by themselves: playlists that follow a Blend or a playlist edited together, and the
 * song left playing on another device.
 */
import type { Track, VaultState } from '../../electron/types';

const B = () => window.grooveDesktop;
const WEEK = 7 * 86_400_000;

export interface BlendPerson {
  id: string;
  username: string;
  avatarIndex: number;
  avatarColorArgb: number;
}
export interface BlendInfo {
  id: string;
  name: string;
  isGroup: boolean;
  matchPercent: number;
  sharedArtists: string[];
  trackCount: number;
  previewArt: string[];
  people: BlendPerson[];
  waiting: BlendPerson[];
  joined: boolean;
  refreshedAt: number;
  createdAt: number;
}
export const asSong = (t: Partial<Track> & { id: string; title: string }): Track => ({
  artist: 'Unknown artist',
  durationMs: 0,
  ...t,
  sourceType: 'STREAM',
  streamQuality: { codec: 'OPUS', bitrateKbps: 160, isLossless: false },
  addedAt: t.addedAt || Date.now(),
});

export const blends = {
  list: () => B().cloud.social<{ blends: BlendInfo[] }>('GET', '/api/blend?list=1').then((r) => r.blends || []),
  open: (id: string) => B().cloud.social<BlendInfo & { tracks: Track[] }>('GET', `/api/blend?id=${encodeURIComponent(id)}`).then((r) => ({ ...r, tracks: (r.tracks || []).map(asSong) })),
  withFriend: (who: string) => B().cloud.social<{ blendName: string; friendUsername: string; matchPercent: number; sharedArtists: string[]; tracks: Track[] }>('POST', '/api/blend', { friendIdentifier: who }).then((r) => ({ ...r, tracks: (r.tracks || []).map(asSong) })),
  group: (name: string, userIds: string[]) => B().cloud.social<BlendInfo>('POST', '/api/blend', { action: 'group', name, userIds }),
  answer: (id: string, join: boolean) => B().cloud.social<BlendInfo & { left?: boolean }>('POST', '/api/blend', { action: join ? 'join' : 'leave', id }),
};

/** Brings every followed Blend that is a week old, and one shared playlist when asked, up to date. */
export async function refreshFollowed(vault: VaultState, only?: string): Promise<VaultState | null> {
  let next: VaultState | null = null;
  for (const p of vault.playlists) {
    if (only ? p.id !== only : p.sourceProvider !== 'blend' || Date.now() - (p.lastSyncedAt || 0) < WEEK) continue;
    if (!p.sourceId) continue;
    try {
      if (p.sourceProvider === 'blend') {
        const b = await blends.open(p.sourceId);
        if (b.tracks.length) next = await B().vault.setPlaylistTracks(p.id, b.tracks);
      } else if (p.sourceProvider === 'shared') {
        const s = await B().cloud.getSharedPlaylist(p.sourceId);
        const have = new Set(p.tracks.map((t) => t.id));
        const gone = new Set((p.removedTrackIds || []).map((x) => x.id));
        const more = s.tracks.filter((t) => !have.has(t.id) && !gone.has(t.id));
        if (more.length) next = await B().vault.addTracksToPlaylist(p.id, more);
      }
    } catch {
      /* Offline, or the Blend is gone: the songs stay as they are. */
    }
  }
  return next;
}

// ------------------------------------------------------------------ carry on where you left off
export interface CarryOn {
  track: Track;
  queue: Track[];
  positionMs: number;
  platform: 'windows' | 'android';
  at: number;
}
/** What was left playing on another device, if it's from today and worth offering. */
export async function leftElsewhere(): Promise<CarryOn | null> {
  const { handoff } = await B().cloud.social<{ handoff: CarryOn | null }>('GET', '/api/activity?handoff=1');
  if (!handoff?.track) return null;
  const len = handoff.track.durationMs || 0;
  if (len && handoff.positionMs > len - 15_000 && handoff.queue.length < 2) return null; // it was over
  if (localStorage.getItem('groove.carried') === String(handoff.at)) return null;
  return { ...handoff, track: asSong(handoff.track), queue: (handoff.queue || []).map(asSong) };
}
export const carried = (c: CarryOn) => localStorage.setItem('groove.carried', String(c.at));
/** Leaves a note of what's playing here for the next device. */
export const leaveNote = (track: Track, queue: Track[], positionMs: number) =>
  B().cloud.social('POST', '/api/activity', { handoff: { track: slim(track), queue: queue.map(slim), positionMs: Math.round(positionMs) } }).catch(() => {});
const slim = (t: Track) => ({ id: t.id, title: t.title, artist: t.artist, album: t.album ?? null, artworkUrl: t.artworkUrl?.startsWith('https://') ? t.artworkUrl : null, durationMs: t.durationMs, sourceType: t.sourceType });
