import React, { useEffect, useMemo, useRef, useState } from 'react';
import type { Track } from '../../electron/types';
import { useEng } from '../engine/useEngine';
import { Icon } from '../ui/icons';
import { Art, cx, songCount, splitTitle, useCompact } from '../ui/kit';
import { useNav } from '../ui/nav';
import { Card } from './card';
import { Btn, Field, IconBtn } from './parts';
import { Rows } from './pages';

const fold = (s: string) => s.normalize('NFKD').replace(/[\u0300-\u036f]/g, '').toLowerCase();
export const matches = (t: Track, q: string) => {
  const hay = fold(`${t.title} ${t.artist} ${t.album || ''}`);
  return fold(q).split(/\s+/).every((w) => hay.includes(w));
};

/**
 * A long list you own: find a song in it, pick several at once, or change the order. The ordinary rows
 * stay as they are; picking and moving each take the list over until you're done.
 */
export function SongList({ list, from, onRemove, onRemoveMany, onMove }: { list: Track[]; from?: string; onRemove?: (t: Track) => void; onRemoveMany?: (t: Track[]) => void | Promise<void>; onMove?: (a: number, b: number) => void | Promise<void> }) {
  const [q, setQ] = useState('');
  const [mode, setMode] = useState<'' | 'pick' | 'move'>('');
  const compact = useCompact();
  const search = list.length > (compact ? 20 : 8) && mode !== 'move';
  const shown = useMemo(() => (q.trim() ? list.filter((t) => matches(t, q)) : list), [list, q]);
  if (list.length < 2) return <Rows list={list} from={from} onRemove={onRemove} />;
  return (
    <div>
      <div className={cx('mb-3 flex items-center gap-2.5', !(compact && search) && 'flex-wrap')}>
        {search && <Field value={q} onChange={setQ} placeholder={`Find one of these ${list.length} songs`} icon="search" className={cx('!h-[44px] flex-1', compact ? 'min-w-0' : 'min-w-[200px] max-w-[380px]')} trailing={q ? <IconBtn icon="close" label="Clear" size={30} iconSize={14} onClick={() => setQ('')} /> : undefined} />}
        {!(compact && search) && <span className="flex-1" />}
        {!mode && compact && search && (
          <>
            {onMove && !q && <IconBtn icon="drag" label="Change the order" size={44} iconSize={19} className="btn-soft !rounded-[13px]" onClick={() => setMode('move')} />}
            <IconBtn icon="check" label="Pick several" size={44} iconSize={19} className="btn-soft !rounded-[13px]" onClick={() => setMode('pick')} />
          </>
        )}
        {!mode && !(compact && search) && (
          <>
            {onMove && !q && (
              <Btn kind="ghost" size="sm" icon="drag" onClick={() => setMode('move')}>
                Change the order
              </Btn>
            )}
            <Btn kind="ghost" size="sm" icon="check" onClick={() => setMode('pick')}>
              Pick several
            </Btn>
          </>
        )}
      </div>
      {mode === 'pick' ? (
        <Pick list={shown} onDone={() => setMode('')} onRemoveMany={onRemoveMany} />
      ) : mode === 'move' && onMove ? (
        <Reorder list={list} onMove={onMove} onDone={() => setMode('')} />
      ) : shown.length ? (
        <Rows list={shown} from={from} onRemove={onRemove} />
      ) : (
        <p className="m-0 py-6 text-[15.5px] ink2">No song in here matches “{q}”.</p>
      )}
    </div>
  );
}

function Line({ t, children, className, style, ...rest }: { t: Track; children?: React.ReactNode } & React.HTMLAttributes<HTMLDivElement>) {
  return (
    <div {...rest} className={cx('card row flex h-[62px] items-center gap-3.5 px-2', className)} style={style}>
      <Art url={t.artworkUrl} seed={t.id} radius={11} className="h-[46px] w-[46px]" />
      <span className="min-w-0 flex-1">
        <span className="block truncate1 text-[16px] font-semibold">{splitTitle(t.title)[0]}</span>
        <span className="block truncate1 text-[14px] ink2">{t.artist}</span>
      </span>
      {children}
    </div>
  );
}

function Pick({ list, onDone, onRemoveMany }: { list: Track[]; onDone: () => void; onRemoveMany?: (t: Track[]) => void | Promise<void> }) {
  const e = useEng();
  const nav = useNav();
  const [on, setOn] = useState<Set<string>>(new Set());
  const [n, setN] = useState(120);
  const last = useRef(-1);
  const picked = list.filter((t) => on.has(t.id));
  const flip = (i: number, range: boolean) =>
    setOn((s) => {
      const next = new Set(s);
      const add = !s.has(list[i].id);
      const a = range && last.current >= 0 ? Math.min(last.current, i) : i;
      const b = range && last.current >= 0 ? Math.max(last.current, i) : i;
      for (let k = a; k <= b; k++) add ? next.add(list[k].id) : next.delete(list[k].id);
      last.current = i;
      return next;
    });
  const run = (f: () => unknown) => () => (void f(), onDone());
  return (
    <div>
      <div className="rows">
        {list.slice(0, n).map((t, i) => {
          const is = on.has(t.id);
          return (
            <Line key={t.id + i} t={t} role="checkbox" aria-checked={is} tabIndex={0} className={cx('cursor-pointer select-none', is && 'chosen')} onClick={(ev) => flip(i, ev.shiftKey)} onKeyDown={(ev) => (ev.key === ' ' || ev.key === 'Enter') && (ev.preventDefault(), flip(i, ev.shiftKey))}>
              <span className={cx('mr-2 grid h-[26px] w-[26px] place-items-center rounded-full', is ? 'btn-main' : 'btn-soft')}>{is && <Icon name="check" size={15} />}</span>
            </Line>
          );
        })}
      </div>
      {n < list.length && (
        <Btn kind="ghost" className="mt-3" onClick={() => setN((x) => x + 200)}>
          Show more
        </Btn>
      )}
      <Card level="60px" className="sticky z-[5] mt-4 flex flex-wrap items-center gap-2 p-3" style={{ bottom: 'calc(var(--dock) + 12px)' }}>
        <b className="px-2 text-[15.5px] font-semibold tnum">{picked.length ? `${picked.length} picked` : 'Tap songs to pick them'}</b>
        <span className="flex-1" />
        <Btn size="sm" kind="ghost" onClick={() => setOn(picked.length === list.length ? new Set() : new Set(list.map((t) => t.id)))}>
          {picked.length === list.length ? 'None' : 'All'}
        </Btn>
        {picked.length > 0 && (
          <>
            <Btn size="sm" icon="add" onClick={run(() => nav.addToPlaylist(picked))}>
              Add to a playlist
            </Btn>
            <Btn size="sm" kind="cream" icon="queue" onClick={run(() => (picked.forEach((t) => e.addToQueue(t, true)), e.notify(`${songCount(picked.length)} added to your queue`)))}>
              Queue
            </Btn>
            <Btn size="sm" kind="cream" icon="download" onClick={run(() => e.bulkDownload(picked))}>
              Save offline
            </Btn>
            {onRemoveMany && (
              <Btn size="sm" kind="cream" icon="trash" onClick={run(() => onRemoveMany(picked))}>
                Take out
              </Btn>
            )}
          </>
        )}
        <Btn size="sm" kind="ghost" onClick={onDone}>
          Done
        </Btn>
      </Card>
    </div>
  );
}

/** Drag a song by its handle, with a finger or the mouse. The others make room as it passes. */
function Reorder({ list, onMove, onDone }: { list: Track[]; onMove: (a: number, b: number) => void | Promise<void>; onDone: () => void }) {
  const [now, setNow] = useState(list);
  const [held, setHeld] = useState<{ from: number; to: number; dy: number } | null>(null);
  const box = useRef<HTMLDivElement>(null);
  const start = useRef({ y: 0, scroll: 0, step: 70, id: 0, at: 0 });
  useEffect(() => setNow(list), [list]);
  const scroller = () => box.current?.closest('.scroll') as HTMLElement | null;
  const track = (y: number) => {
    const s = start.current;
    const dy = y - s.y + ((scroller()?.scrollTop || 0) - s.scroll);
    setHeld((h) => h && { ...h, dy, to: Math.max(0, Math.min(now.length - 1, h.from + Math.round(dy / s.step))) });
  };
  // Near the top or bottom edge the page follows.
  const edge = () => {
    const s = start.current;
    const sc = scroller();
    if (!s.id || !sc) return;
    const r = sc.getBoundingClientRect();
    const by = s.at < r.top + 110 ? -9 : s.at > r.bottom - 170 ? 9 : 0;
    if (by) sc.scrollTop += by, track(s.at);
    s.id = requestAnimationFrame(edge);
  };
  const drop = () => {
    cancelAnimationFrame(start.current.id);
    start.current.id = 0;
    const h = held;
    setHeld(null);
    if (!h || h.from === h.to) return;
    setNow((l) => {
      const n = [...l];
      n.splice(h.to, 0, ...n.splice(h.from, 1));
      return n;
    });
    void onMove(h.from, h.to);
  };
  const nudge = (i: number, d: number) => {
    const to = i + d;
    if (to < 0 || to >= now.length) return;
    setNow((l) => {
      const n = [...l];
      n.splice(to, 0, ...n.splice(i, 1));
      return n;
    });
    void onMove(i, to);
  };
  return (
    <div>
      <p className="m-0 mb-3 flex items-center gap-3 text-[15px] ink2">
        <span className="flex-1">Drag a song by the handle on its right.</span>
        <Btn size="sm" onClick={onDone}>
          Done
        </Btn>
      </p>
      <div ref={box} className="rows">
        {now.map((t, i) => {
          const me = held?.from === i;
          const shift = held && !me ? (i > held.from && i <= held.to ? -start.current.step : i < held.from && i >= held.to ? start.current.step : 0) : 0;
          return (
            <Line key={t.id} t={t} className={cx(me && 'chosen')} style={{ transform: `translateY(${me ? held!.dy : shift}px)`, transition: me ? 'none' : held ? 'transform .18s ease' : 'none', zIndex: me ? 3 : undefined, position: 'relative' }}>
              <button
                type="button"
                aria-label={`Move ${t.title}. Up and down arrows move it.`}
                className="grid h-[46px] w-[46px] flex-none cursor-grab touch-none place-items-center ink2"
                onKeyDown={(ev) => (ev.key === 'ArrowUp' ? (ev.preventDefault(), nudge(i, -1)) : ev.key === 'ArrowDown' && (ev.preventDefault(), nudge(i, 1)))}
                onPointerDown={(ev) => {
                  ev.currentTarget.setPointerCapture(ev.pointerId);
                  const kids = box.current!.children;
                  const step = kids.length > 1 ? (kids[1] as HTMLElement).offsetTop - (kids[0] as HTMLElement).offsetTop : 70;
                  start.current = { y: ev.clientY, at: ev.clientY, scroll: scroller()?.scrollTop || 0, step: Math.abs(step) || 70, id: requestAnimationFrame(edge) };
                  setHeld({ from: i, to: i, dy: 0 });
                }}
                onPointerMove={(ev) => me && ((start.current.at = ev.clientY), track(ev.clientY))}
                onPointerUp={drop}
                onPointerCancel={() => (cancelAnimationFrame(start.current.id), (start.current.id = 0), setHeld(null))}
              >
                <Icon name="drag" size={20} />
              </button>
            </Line>
          );
        })}
      </div>
    </div>
  );
}
