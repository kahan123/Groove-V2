import { PorcelainCover } from './cover';
import React, { useState } from 'react';
import type { HomeShelfItem, Playlist, Track } from '../../electron/types';
import { bridge, useEng } from '../engine/useEngine';
import { HeartBtn } from './effects';
import { Icon } from './icons';
import { Art, Btn, cx, EqBars, Field, fmtTime, IconBtn, Label, Modal, Mosaic, splitTitle, type MenuEntry, useMenu } from './kit';
import { onFrame } from '../engine/frame';
import { useNav } from './nav';
import { Row, Tile } from '../water/rows';

export function useTrackMenu() {
  const e = useEng();
  const nav = useNav();
  return (t: Track, opts: { playlistId?: string; onRemove?: () => void } = {}): MenuEntry[] => {
    const liked = e.likedSet.has(t.id);
    const disliked = e.dislikedSet.has(t.id);
    const offline = e.dlSet.has(t.id);
    const list: MenuEntry[] = [
      { label: 'Play next', icon: 'next', onClick: () => e.playNext(t) },
      { label: 'Add to queue', icon: 'queue', onClick: () => e.addToQueue(t) },
      { label: 'Start radio', icon: 'radio', onClick: () => void e.radio(t) },
      { label: 'Add to playlist', icon: 'add', onClick: () => nav.addToPlaylist(t) },
      ...(e.jamRoom && t.sourceType === 'STREAM' ? [{ label: 'Add to the room', icon: 'users' as const, onClick: () => void e.addToJam(t) }] : []),
      ...(t.sourceType === 'STREAM' && e.vault?.account.token ? [{ label: 'Send to a friend', icon: 'share' as const, onClick: () => nav.sendToFriend({ kind: 'song', track: t }) }] : []),
      { label: liked ? 'Remove from Liked' : 'Like', icon: 'heart', onClick: () => void e.like(t) },
    ];
    if (t.sourceType === 'STREAM') list.push({ label: offline ? 'Remove offline copy' : 'Download', icon: 'download', onClick: () => void e.download(t) });
    if (t.sourceType === 'STREAM' && !('GrooveNative' in window)) {
      list.push({ label: 'Save the song as a file', icon: 'download', onClick: () => void e.saveFile(t) });
      list.push({ label: 'Save as an MP3', icon: 'download', onClick: () => void e.saveFile(t, true) });
    }
    if (t.artistId) list.push({ label: 'Go to artist', icon: 'user', onClick: () => nav.go({ name: 'detail', view: { kind: 'artist', browseId: t.artistId!, title: t.artist } }) });
    if (t.albumId) list.push({ label: 'Go to album', icon: 'vinyl', onClick: () => nav.go({ name: 'detail', view: { kind: 'collection', browseId: t.albumId!, title: t.album || undefined } }) });
    if (t.sourceType === 'LOCAL') list.push({ label: 'Edit details', icon: 'edit', onClick: () => nav.editTrack(t) });
    if (opts.onRemove) list.push({ label: 'Remove from this playlist', icon: 'trash', onClick: opts.onRemove, danger: true });
    list.push({ label: disliked ? 'Undo dislike' : 'Dislike', icon: 'thumbDown', onClick: () => void e.dislike(t), danger: !disliked });
    return list;
  };
}

export const TrackRow = Row;

export const MediaCard = Tile;

export function openShelfItem(item: HomeShelfItem, nav: ReturnType<typeof useNav>, e: ReturnType<typeof useEng>, siblings?: Track[]) {
  if (item.track) return void e.play(item.track, siblings?.length ? siblings : [item.track], 'USER', item.title);
  if (!item.browseId) return;
  if (item.kind === 'artist') return nav.go({ name: 'detail', view: { kind: 'artist', browseId: item.browseId, title: item.title, artworkUrl: item.artworkUrl } }, item.browseId);
  if (item.kind === 'category') return nav.go({ name: 'detail', view: { kind: 'category', browseId: item.browseId, params: item.params, title: item.title } });
  nav.go({ name: 'detail', view: { kind: 'collection', browseId: item.browseId, title: item.title, artworkUrl: item.artworkUrl } }, item.browseId);
}

export function PlaylistThumb({ p, className = '', radius = 14, cover, hero, tilt }: { p: Playlist; className?: string; radius?: number; cover?: string; hero?: boolean; tilt?: number }) {
  const urls = p.collageArtworkUrls?.length ? p.collageArtworkUrls : p.tracks.map((t) => t.artworkUrl).filter(Boolean);
  return p.artworkUrl && (!urls.length || p.artworkUrl.startsWith('groove-cover:')) ? <Art url={p.artworkUrl} seed={p.id} className={className} radius={radius} cover={cover} hero={hero} tilt={tilt} /> : <Mosaic urls={Array.from(new Set(urls)).slice(0, 4)} seed={p.id} className={className} radius={radius} cover={cover} hero={hero} tilt={tilt} />;
}

export function sourceLabel(p: Playlist): string {
  if (p.sourceProvider === 'youtube') return 'YouTube';
  if (p.sourceProvider === 'spotify') return 'Spotify';
  if (p.sourceProvider === 'link') return 'Link';
  if (p.sourceProvider === 'blend') return 'Blend';
  if (p.sourceProvider === 'shared') return 'Edited together';
  return p.tracks.length && p.tracks.every((t) => t.sourceType === 'LOCAL') ? 'Local' : 'Groove';
}

