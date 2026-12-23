import { createContext, useContext } from 'react';
import type { Playlist, Track } from '../../electron/types';

export type LibFilter = 'playlists' | 'albums' | 'liked' | 'downloads' | 'local' | 'repeat' | 'artists';

export type DetailView =
  | { kind: 'playlist'; id: string }
  | { kind: 'collection'; browseId: string; title?: string; artworkUrl?: string | null }
  | { kind: 'artist'; browseId: string; title?: string; artworkUrl?: string | null }
  | { kind: 'category'; browseId: string; params?: string | null; title?: string };

export type Route =
  | { name: 'home' }
  | { name: 'more' }
  | { name: 'explore'; focus?: number; q?: string }
  | { name: 'library'; filter?: LibFilter; folder?: string }
  | { name: 'detail'; view: DetailView }
  | { name: 'sound' }
  | { name: 'import'; tab?: 'link' | 'youtube'; prefill?: string }
  | { name: 'together'; tab?: 'jam' | 'blend' }
  | { name: 'stats' }
  | { name: 'chat' }
  | { name: 'hooks' }
  | { name: 'community'; tab?: 'charts' | 'battles' | 'bounties' | 'rooms' | 'twins' }
  | { name: 'friends'; tab?: 'friends' | 'requests' | 'find' | 'activity' }
  | { name: 'profile'; id: string }
  | { name: 'messages'; with?: string }
  | { name: 'public'; id: string }
  | { name: 'settings' }
  | { name: 'disliked' }
  | { name: 'admin' }
  | { name: 'adminUser'; id: string };

/** Something you can send a friend: a song, a playlist, or a part of a song (lyric clip or hook). */
export type SendTarget =
  | { kind: 'song'; track: Track }
  | { kind: 'playlist'; playlist: Playlist }
  | { kind: 'clip'; track: Track; clip: { startMs: number; endMs: number; lines: string[]; times?: number[] }; label?: string };

export type PlayerPanel = 'lyrics' | 'queue' | 'sleep';

export interface Nav {
  route: Route;
  /** `cover` is the id of the cover that was tapped: it flies to its place on the next page. */
  go: (r: Route, cover?: string) => void;
  back: () => void;
  /** Opens the Ask bar. */
  ask: () => void;
  canBack: boolean;
  playerOpen: boolean;
  openPlayer: (panel?: PlayerPanel) => void;
  closePlayer: () => void;
  playerPanel: PlayerPanel;
  setPlayerPanel: (p: PlayerPanel) => void;
  accountOpen: boolean;
  setAccountOpen: (v: boolean) => void;
  addToPlaylist: (t: Track | Track[]) => void;
  editTrack: (t: Track) => void;
  editPlaylist: (p: Playlist | null) => void;
  openPoster: () => void;
  addAccount: () => void;
  /** Opens the "Send to a friend" picker for a song or playlist. */
  sendToFriend: (item: SendTarget) => void;
}

export const NavContext = createContext<Nav | null>(null);
export function useNav(): Nav {
  const n = useContext(NavContext);
  if (!n) throw new Error('NavContext missing');
  return n;
}
