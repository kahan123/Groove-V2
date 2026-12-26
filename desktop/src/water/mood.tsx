import React, { useEffect, useRef, useState } from 'react';
import type { Track } from '../../electron/types';
import { ai, aiError, resolveSongs } from '../engine/ai';
import { useEng } from '../engine/useEngine';
import { coverFor, saveAiPlaylist } from '../ui/ai';
import { cx } from '../ui/kit';
import { Card } from './card';
import { Btn, Field, PlayDrop } from './parts';
import { Rows } from './pages';

const SHAPES: [string, number[]][] = [
  ['Slow build', [0.15, 0.3, 0.5, 0.75, 0.95]],
  ['Up and back down', [0.25, 0.6, 0.95, 0.6, 0.25]],
  ['Wind down', [0.8, 0.65, 0.45, 0.3, 0.12]],
  ['Two peaks', [0.4, 0.9, 0.45, 0.95, 0.4]],
];

/**
 * How the evening should go, drawn as the surface of the water: pull it up where the music should lift,
 * push it down where it should rest. The songs follow the line.
 */
function Curve({ value, onChange }: { value: number[]; onChange: (v: number[]) => void }) {
  const ref = useRef<HTMLDivElement>(null);
  const [held, setHeld] = useState<number | null>(null);
  const [w, setW] = useState(600);
  useEffect(() => {
    const ro = new ResizeObserver(() => setW(ref.current?.clientWidth || 600));
    ro.observe(ref.current!);
    return () => ro.disconnect();
  }, []);
  const H = 150;
  const x = (i: number) => ((i + 0.5) / value.length) * w;
  const y = (v: number) => 16 + (1 - v) * (H - 44);
  const pts = [[0, y(value[0])], ...value.map((v, i) => [x(i), y(v)]), [w, y(value[value.length - 1])]];
  const line = pts.reduce((d, [a, b], i) => (i ? `${d} C${(pts[i - 1][0] + a) / 2} ${pts[i - 1][1]} ${(pts[i - 1][0] + a) / 2} ${b} ${a} ${b}` : `M${a} ${b}`), '');
  const set = (i: number, clientY: number) => {
    const r = ref.current!.getBoundingClientRect();
    const v = Math.max(0, Math.min(1, 1 - (clientY - r.top - 16) / (H - 44)));
    onChange(value.map((old, j) => (j === i ? Math.round(v * 20) / 20 : old)));
  };
  const near = (clientX: number) => {
    const r = ref.current!.getBoundingClientRect();
    return Math.max(0, Math.min(value.length - 1, Math.floor(((clientX - r.left) / r.width) * value.length)));
  };
  return (
    <div
      ref={ref}
      className="relative touch-none select-none overflow-hidden rounded-[14px]"
      style={{ height: H, background: 'var(--well)' }}
      onPointerDown={(ev) => {
        ev.currentTarget.setPointerCapture(ev.pointerId);
        const i = near(ev.clientX);
        setHeld(i);
        set(i, ev.clientY);
      }}
      onPointerMove={(ev) => held !== null && set(held, ev.clientY)}
      onPointerUp={() => setHeld(null)}
      onPointerCancel={() => setHeld(null)}
    >
      <svg width={w} height={H} className="absolute inset-0" aria-hidden>
        <path d={`${line} V${H} H0Z`} fill="currentColor" opacity=".2" />
        <path d={line} fill="none" stroke="currentColor" strokeWidth="2.5" />
      </svg>
      {value.map((v, i) => (
        <span
          key={i}
          role="slider"
          tabIndex={0}
          aria-label={['The start', 'Then', 'The middle', 'After that', 'The end'][i]}
          aria-valuemin={0}
          aria-valuemax={100}
          aria-valuenow={Math.round(v * 100)}
          className={cx('absolute h-[22px] w-[22px] -translate-x-1/2 -translate-y-1/2 rounded-full', held === i && 'scale-125')}
          style={{ left: x(i), top: y(v), background: 'var(--ink)', transition: 'scale .2s' }}
          onKeyDown={(ev) => {
            const d = ev.key === 'ArrowUp' ? 0.1 : ev.key === 'ArrowDown' ? -0.1 : 0;
            if (d) ev.preventDefault(), onChange(value.map((o, j) => (j === i ? Math.max(0, Math.min(1, o + d)) : o)));
          }}
        />
      ))}
      <span className="pointer-events-none absolute left-3 top-2 text-[13px] ink2">Lively</span>
      <span className="pointer-events-none absolute bottom-2 left-3 text-[13px] ink2">Calm</span>
      <span className="pointer-events-none absolute bottom-2 right-3 text-[13px] ink2">The end</span>
    </div>
  );
}

/** `bare`: already opened, inside a sheet that has the title. */
export function MoodMix({ bare }: { bare?: boolean }) {
  const e = useEng();
  const [open, setOpen] = useState(!!bare);
  const [text, setText] = useState('');
  const [curve, setCurve] = useState(SHAPES[1][1]);
  const [busy, setBusy] = useState('');
  const [made, setMade] = useState<{ title: string; description: string; tracks: Track[] } | null>(null);
  const [kept, setKept] = useState(false);
  if (!e.aiOn) return null;
  const go = async () => {
    setBusy('Picking songs');
    setMade(null);
    setKept(false);
    try {
      const r = await ai.describe(text.trim() || 'Songs I would like, following the mood curve', curve, 24);
      setBusy('Finding them');
      const tracks = await resolveSongs(r.songs);
      if (!tracks.length) throw new Error('Groove AI couldn’t find those songs just now. Try again.');
      setMade({ title: r.title, description: r.description, tracks });
      e.playAll(tracks, false, r.title);
    } catch (err) {
      e.notify(aiError(err));
    } finally {
      setBusy('');
    }
  };
  if (!open)
    return (
      <Card as="button" level="52%" className="surface mt-3 w-full p-4 text-left" onClick={() => setOpen(true)}>
        <b className="block text-[16.5px] font-semibold">Draw a mood</b>
        <span className="text-[14.5px] ink2">Calm to start, a lift in the middle, slow at the end. The songs follow your line.</span>
      </Card>
    );
  return (
    <div className={bare ? '' : 'mt-3'}>
      <Card level="44%" dry={bare} className={bare ? '!bg-transparent !shadow-none' : 'p-4'}>
        {bare ? <p className="m-0 mb-3 text-[15.5px] ink2">Pull the line up where the music should lift. The songs follow it.</p> : <p className="m-0 mb-3 text-[18px] font-semibold">Draw a mood</p>}
        <Curve value={curve} onChange={setCurve} />
        <div className="mt-3 flex flex-wrap gap-2">
          {SHAPES.map(([label, v]) => (
            <Btn key={label} kind={v.every((x, i) => x === curve[i]) ? 'mocha' : 'cream'} size="sm" onClick={() => setCurve(v)}>
              {label}
            </Btn>
          ))}
        </div>
        <div className="mt-3 flex flex-wrap items-center gap-2.5">
          <Field value={text} onChange={setText} placeholder="For what? Like a rainy drive, old Bollywood" className="min-w-[220px] flex-1" onEnter={() => void go()} />
          <Btn loading={!!busy} onClick={() => void go()}>
            {busy || 'Play it'}
          </Btn>
        </div>
      </Card>
      {made && (
        <div className="mt-5">
          <div className="mb-3 flex flex-wrap items-center gap-3">
            <PlayDrop playing={e.playingFrom === made.title && e.isPlaying} onClick={() => (e.playingFrom === made.title ? void e.togglePlay() : e.playAll(made.tracks, false, made.title))} size={62} label={`Play ${made.title}`} />
            <span className="min-w-0 flex-1 basis-[200px]">
              <b className="hk block text-[22px]">{made.title}</b>
              <span className="text-[14.5px] ink2">{made.description}</span>
            </span>
            <Btn kind="cream" icon={kept ? 'check' : 'add'} disabled={kept} onClick={() => void saveAiPlaylist(e, made.title, made.description, made.tracks, coverFor(made.title)).then(() => (setKept(true), e.notify(`${made.title} is in your library`)))}>
              {kept ? 'In your library' : 'Keep it'}
            </Btn>
          </div>
          <Rows list={made.tracks} from={made.title} />
        </div>
      )}
    </div>
  );
}
