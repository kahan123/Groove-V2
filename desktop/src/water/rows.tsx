import React, { useContext, useRef, useState } from 'react';
import type { HomeShelfItem, Track } from '../../electron/types';
import { soon } from '../engine/soon';
import { useEng } from '../engine/useEngine';
import { HeartBtn } from '../ui/effects';
import { Icon } from '../ui/icons';
import { Art, cx, EqBars, fmtTime, splitTitle } from '../ui/kit';
import { useNav } from '../ui/nav';
import { openShelfItem, useItemMenu, useSongMenu } from '../ui/tracks';
import { Card, SongWater } from './card';
import { IconBtn } from './parts';
import { justHeld, Pull, useTouch } from './touch';
import { bigger, Wet } from './world';

/** A song on its own card. The one that's playing fills with water as it goes. */
export function Row({ t, list, index, from, onRemove, draggable, onDragStart, onDropOn, style }: { t: Track; list: Track[]; index?: number; from?: string; showAlbum?: boolean; onRemove?: () => void; draggable?: boolean; onDragStart?: () => void; onDropOn?: () => void; style?: React.CSSProperties }) {
  const e = useEng();
  const nav = useNav();
  const menu = useSongMenu();
  const [over, setOver] = useState(false);
  const here = e.currentTrack?.id === t.id || (!!e.currentTrack?.albumAudioOf && e.currentTrack.albumAudioOf === t.id);
  const [name, small] = splitTitle(t.title);
  const play = () => (here ? void e.togglePlay() : void e.play(t, list, 'USER', from));
  const liked = e.likedSet.has(t.id);
  const like = () => {
    void e.like(t);
    if (liked) e.notify('Out of your liked songs', 'Undo', () => void e.like(t));
    else e.notify('Liked');
  };
  return (
    <Pull right={{ icon: 'queue', label: 'Add to queue', run: () => e.addToQueue(t) }} left={{ icon: 'heart', label: liked ? 'Unlike' : 'Like', run: like }} hold={(at) => menu(at, t, { onRemove })}>
    <div
      className={cx('card row group surface flex h-[66px] items-center gap-3.5 pl-2 pr-1.5', here && 'here', over && 'over')}
      style={{ ...style, opacity: e.dislikedSet.has(t.id) ? 0.45 : undefined }}
      onPointerDown={() => soon(t, true)}
      onDoubleClick={play}
      onContextMenu={(ev) => (ev.preventDefault(), justHeld() || menu(ev, t, { onRemove }))}
      draggable={draggable}
      onDragStart={onDragStart}
      onDragOver={(ev) => onDropOn && (ev.preventDefault(), setOver(true))}
      onDragLeave={() => setOver(false)}
      onDrop={() => (setOver(false), onDropOn?.())}
    >
      {here && <SongWater />}
      <button aria-label={here && e.isPlaying ? `Pause ${t.title}` : `Play ${t.title}`} onClick={play} className="relative h-[50px] w-[50px] flex-none">
        <Art url={t.artworkUrl} seed={t.id} radius={12} className="h-full w-full" />
        <span className={cx('absolute inset-0 grid place-items-center rounded-[12px] bg-black/45 text-white transition-opacity', here ? 'opacity-100' : 'opacity-0 group-hover:opacity-100')}>{here ? <EqBars playing={e.isPlaying} color="#fff" height={18} /> : <Icon name="play" size={19} />}</span>
      </button>
      <button className="min-w-0 flex-1 text-left" onClick={play} title={t.title}>
        <span className="block truncate1 text-[16.5px] font-semibold tracking-[-.005em]">{name}</span>
        <span className="block truncate1 text-[14px] ink2">{[t.artist, small].filter(Boolean).join(', ')}</span>
      </button>
      {index !== undefined && t.artistId && <span className="sr-only">{index + 1}</span>}
      {e.dlSet.has(t.id) && <Icon name="download" size={16} className="ink3" />}
      <span className={cx('transition-opacity max-[859px]:hidden', !liked && 'opacity-0 group-hover:opacity-100 focus-within:opacity-100')}>
        <HeartBtn liked={liked} onToggle={() => void e.like(t)} size={40} iconSize={20} />
      </span>
      <span className="w-11 text-right text-[14px] tnum ink3 max-[859px]:hidden">{t.durationMs ? fmtTime(t.durationMs) : ''}</span>
      <IconBtn icon="more" label={`More for ${t.title}`} size={40} iconSize={20} onClick={(ev) => menu((ev.currentTarget as HTMLElement).getBoundingClientRect(), t, { onRemove })} />
      <span className="hidden">{nav.route.name}</span>
    </div>
    </Pull>
  );
}

/** A cover with its name. On Home it stands on the water; everywhere else it sits on a card holding water of its own colour. */
export function Tile({ item, onOpen, siblings }: { item: HomeShelfItem; onOpen?: () => void; siblings?: Track[] }) {
  const e = useEng();
  const nav = useNav();
  const menu = useItemMenu();
  const wet = useContext(Wet);
  const round = item.kind === 'artist';
  const here = !!item.track && (e.currentTrack?.id === item.track.id || e.currentTrack?.albumAudioOf === item.track.id);
  const [name, small] = item.kind === 'track' ? splitTitle(item.title) : [item.title, ''];
  const open = onOpen || (() => (here ? nav.openPlayer() : openShelfItem(item, nav, e, siblings)));
  const more = (at: { clientX: number; clientY: number }) => menu(at, item);
  const ref = useTouch<HTMLButtonElement>({ hold: more, still: true });
  const bars = (r: number) => here && <span className="absolute inset-0 grid place-items-center text-white" style={{ background: 'rgba(0,0,0,.4)', borderRadius: r }}><EqBars playing={e.isPlaying} color="#fff" height={26} /></span>;
  if (!wet) return <CoverCard art={item.artworkUrl} seed={item.id} round={round} name={name} note={item.subtitle || small} onClick={open} onContextMenu={more} cover={<><Art url={bigger(item.artworkUrl, 360)} seed={item.id} radius={round ? 999 : 13} className="h-full w-full" />{bars(round ? 999 : 13)}</>} />;
  return (
    <button ref={ref} className="tile group block w-full text-left" onPointerDown={() => soon(item.track, true)} onClick={open} title={item.title} onContextMenu={(ev) => (ev.preventDefault(), justHeld() || more(ev))}>
      <span className={cx('tile-art relative block aspect-square w-full', round && 'round')}>
        <Art url={bigger(item.artworkUrl)} seed={item.id} radius={round ? 999 : 26} className="h-full w-full" />
        {bars(round ? 999 : 26)}
      </span>
      <span className={cx('relative mt-[26px] block truncate1 text-[18px] font-semibold tracking-[-.01em]', round && 'text-center')}>{name}</span>
      <span className={cx('relative block truncate1 text-[15.5px] ink2', round && 'text-center')}>{item.subtitle || small}</span>
    </button>
  );
}
/** A cover, a name and a line, on a card whose water takes the cover's colour. */
export function CoverCard({ art, seed, cover, name, note, round, onClick, onContextMenu, style, className = '', pressed }: { art?: string | null; seed: string; cover?: React.ReactNode; name: string; note?: React.ReactNode; round?: boolean; onClick?: () => void; onContextMenu?: (at: { clientX: number; clientY: number }) => void; style?: React.CSSProperties; className?: string; pressed?: boolean }) {
  const ref = useTouch<HTMLButtonElement>({ hold: onContextMenu || null, still: true });
  return (
    <Card as="button" ref={ref} level="46%" from={art?.startsWith('groove-cover:') ? null : art} onClick={onClick} onContextMenu={onContextMenu && ((ev: React.MouseEvent) => (ev.preventDefault(), justHeld() || onContextMenu(ev)))} title={name} aria-pressed={pressed} style={style} className={cx('cover-card w-full p-2.5 pb-3 text-left', className)}>
      <span className="relative block aspect-square w-full">{cover || <Art url={bigger(art, 360)} seed={seed} radius={round ? 999 : 13} className="h-full w-full" />}</span>
      <span className={cx('mt-2.5 block truncate1 px-1 text-[15.5px] font-semibold', round && 'text-center')}>{name}</span>
      {note && <span className={cx('block truncate1 px-1 text-[13.5px] ink2', round && 'text-center')}>{note}</span>}
    </Card>
  );
}

/** A row of covers you push sideways. */
export function Stream({ title, items, size = 176, action }: { title: string; items: HomeShelfItem[]; size?: number; action?: React.ReactNode }) {
  const ref = useRef<HTMLDivElement>(null);
  const wet = useContext(Wet);
  const songs = items.map((x) => x.track).filter(Boolean) as Track[];
  const by = (d: number) => ref.current?.scrollBy({ left: d * ref.current.clientWidth * 0.8, behavior: 'smooth' });
  return (
    <section className={cx('group/stream', wet ? 'mt-16' : 'mt-9')}>
      <div className={cx('flex items-end gap-3', wet ? 'mb-5' : 'mb-3')}>
        <h2 className={cx('hk m-0 min-w-0 flex-1', wet ? 'text-[clamp(30px,3.4vw,46px)]' : 'text-[22px]')}>{title}</h2>
        {action}
        <span className="flex opacity-0 transition-opacity group-hover/stream:opacity-100">
          <IconBtn icon="chevronLeft" label={`Back: ${title}`} onClick={() => by(-1)} />
          <IconBtn icon="chevronRight" label={`More: ${title}`} onClick={() => by(1)} />
        </span>
      </div>
      <div ref={ref} className={cx('stream', !wet && 'dry')}>
        {items.map((it, i) => (
          <div key={it.id + i} className="surface flex-none" style={{ width: wet ? size : Math.min(size, 164), ['--i' as any]: Math.min(i, 9) }}>
            <Tile item={it} siblings={songs} />
          </div>
        ))}
      </div>
    </section>
  );
}
