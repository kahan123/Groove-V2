import React, { useEffect, useMemo, useRef, useState } from 'react';
import type { Track } from '../../electron/types';
import { soon } from '../engine/soon';
import { bridge, useEng } from '../engine/useEngine';
import { Empty, splitTitle, songCount } from '../ui/kit';
import { useNav } from '../ui/nav';
import { PlaylistThumb, useSongMenu } from '../ui/tracks';
import { Btn, PlayDrop, Segmented, Spinner } from './parts';
import { Stream } from './rows';
import { NewMusic } from './fresh';
import { useRefresh } from './flow';
import { buzz } from './touch';
import { awake } from '../engine/clock';
import { type Scene, stage, standing, useScene, Wet } from './world';

const MOODS = [
  { id: 'you', label: 'For you', query: '' },
  { id: 'chill', label: 'Chill', query: 'chill acoustic lofi hindi' },
  { id: 'up', label: 'Lift', query: 'upbeat energetic bollywood hits' },
  { id: 'focus', label: 'Focus', query: 'instrumental deep focus' },
  { id: 'party', label: 'Party', query: 'party dance punjabi' },
];
const hello = () => {
  const h = new Date().getHours();
  return h >= 5 && h < 12 ? 'Morning' : h >= 12 && h < 17 ? 'Afternoon' : h >= 17 && h < 22 ? 'Evening' : 'Late night';
};

/** The mood you were in, for when you come back to Home. */
let lastMood = 'you';

export function HomePage() {
  const e = useEng();
  const nav = useNav();
  const v = e.vault!;
  const [mood, setMoodNow] = useState(lastMood);
  const setMood = (m: string) => setMoodNow((lastMood = m));
  const songMenu = useSongMenu();
  useRefresh(() => (setFound({}), e.loadHome()));
  const [found, setFound] = useState<Record<string, Track[]>>({});
  useEffect(() => {
    const m = MOODS.find((x) => x.id === mood);
    if (!m?.query || found[mood]) return;
    let live = true;
    void bridge()
      .music.search(m.query, 'SONGS')
      .then((r) => live && setFound((f) => ({ ...f, [mood]: r.songs.slice(0, 20) })))
      .catch(() => live && setFound((f) => ({ ...f, [mood]: [] })));
    return () => {
      live = false;
    };
  }, [mood, found]);
  const fromFeed = useMemo(() => e.homeShelves.flatMap((s) => s.items.map((i) => i.track).filter(Boolean) as Track[]).slice(0, 20), [e.homeShelves]);
  const list = mood === 'you' ? (e.forYou.length >= 5 ? e.recommended : v.likedTracks.length >= 5 ? v.likedTracks.slice(0, 20) : fromFeed) : found[mood] || [];
  const because = mood === 'you' && e.forYou.length >= 5 ? new Map(e.forYou.map((p) => [p.track.id, p.because])) : null;
  const waiting = mood === 'you' ? e.loadingHome && !list.length : !found[mood];

  // The covers you're standing in front of. `scene` is changed directly while you drag, not through React.
  const items = useMemo(() => list.map(standing), [list]);
  const ring = items.length >= 9;
  const scene = useRef<Scene>({ pose: 'shelf', items: [], at: 0 });
  const [focus, setFocus] = useState(0);
  const at = useRef(0);
  useEffect(() => {
    const k = list.findIndex((t) => t.id === e.currentTrack?.id);
    at.current = scene.current.at = k > 0 ? k : 0;
    setFocus(at.current);
    if (stage.mirror) stage.mirror.pos.x = stage.mirror.pos.to = at.current - 1.4;
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [mood, list.length]);
  scene.current = { ...scene.current, pose: 'shelf', items, at: at.current };
  useScene(scene.current);
  const n = Math.max(1, items.length);
  const wrap = (i: number) => ((i % n) + n) % n;
  const go = (i: number) => {
    awake(1200);
    at.current = scene.current.at = ring ? i : Math.max(0, Math.min(n - 1, i));
    setFocus(wrap(at.current));
  };
  const song = list[wrap(focus)];
  useEffect(() => {
    // The cover you stop at is probably the one you'll play.
    const t = setTimeout(() => soon(song), 2500);
    return () => clearTimeout(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [song?.id]);
  const here = !!song && e.currentTrack?.id === song.id;
  const start = () => song && (here ? nav.openPlayer() : void e.play(song, list, 'USER', mood === 'you' ? 'For you' : MOODS.find((m) => m.id === mood)!.label).then(() => nav.openPlayer()));

  const hero = useRef<HTMLDivElement>(null);
  const hand = useRef<{ x: number; y: number; t: number; v: number; p: number; way: '' | 'h' | 'v' } | null>(null);
  const held = useRef(0);
  useEffect(() => () => clearTimeout(held.current), []);
  const width = () => (hero.current ? hero.current.clientHeight * 0.44 : 400);
  useEffect(() => {
    const sc = hero.current!.closest('.scroll') as HTMLElement;
    const on = () => (scene.current.away = Math.min(1, sc.scrollTop / (sc.clientHeight * 0.62)));
    on();
    sc.addEventListener('scroll', on, { passive: true });
    return () => sc.removeEventListener('scroll', on);
  }, []);
  const wheel = useRef(0);
  const name = song ? splitTitle(song.title) : null;
  const pls = [...v.playlists].sort((a, b) => b.updatedAt - a.updatedAt).slice(0, 6);
  return (
    <Wet.Provider value>
    <div>
      <div
        ref={hero}
        tabIndex={0}
        role="group"
        aria-label="Songs for you. Left and right arrows move along them, Enter plays."
        className="home-hero relative touch-pan-y select-none outline-none"
        onKeyDown={(ev) => {
          if (ev.target !== ev.currentTarget) return;
          if (ev.key === 'ArrowRight') go(at.current + 1);
          if (ev.key === 'ArrowLeft') go(at.current - 1);
          if (ev.key === 'Enter') start();
        }}
        onWheel={(ev) => {
          const d = Math.abs(ev.deltaX) > Math.abs(ev.deltaY) ? ev.deltaX : ev.shiftKey ? ev.deltaY : 0;
          if (!d || Date.now() - wheel.current < 140) return;
          wheel.current = Date.now();
          go(at.current + Math.sign(d));
        }}
        onPointerDown={(ev) => {
          if ((ev.target as HTMLElement).closest('button')) return;
          hand.current = { x: ev.clientX, y: ev.clientY, t: ev.timeStamp, v: 0, p: stage.mirror?.pos.x || 0, way: '' };
          clearTimeout(held.current);
          const at = { clientX: ev.clientX, clientY: ev.clientY };
          if (ev.pointerType !== 'mouse' && song)
            held.current = window.setTimeout(() => {
              if (!hand.current || hand.current.way) return;
              hand.current = null;
              buzz(true);
              songMenu(at, song);
            }, 460);
        }}
        onPointerMove={(ev) => {
          const h = hand.current;
          const m = stage.mirror;
          if (!h || !m) return;
          const dx = ev.clientX - h.x;
          if (!h.way && Math.hypot(dx, ev.clientY - h.y) > 8) {
            clearTimeout(held.current);
            h.way = Math.abs(dx) > Math.abs(ev.clientY - h.y) ? 'h' : 'v';
            if (h.way === 'h') ev.currentTarget.setPointerCapture(ev.pointerId);
          }
          if (h.way !== 'h') return;
          const p = h.p - dx / width();
          const dt = Math.max(1, ev.timeStamp - h.t);
          h.v = h.v * 0.6 + ((p - m.pos.x) / dt) * 0.4;
          h.t = ev.timeStamp;
          at.current = scene.current.at = m.pos.x = m.pos.to = ring ? p : Math.max(-0.4, Math.min(n - 0.6, p));
          const f = wrap(Math.round(p));
          if (f !== focus) setFocus(f);
        }}
        onPointerUp={(ev) => {
          const h = hand.current;
          hand.current = null;
          clearTimeout(held.current);
          if (!h) return;
          if (h.way === 'h') return go(Math.round((stage.mirror?.pos.x || 0) + h.v * 190));
          if (h.way) return;
          const r = ev.currentTarget.getBoundingClientRect();
          const off = Math.round((ev.clientX - r.left - r.width / 2) / (width() * 0.98));
          if (ev.clientY - r.top > r.height * 0.7) return;
          if (off) go(at.current + off);
          else start();
        }}
        onPointerCancel={() => (clearTimeout(held.current), (hand.current = null))}
        onContextMenu={(ev) => {
          ev.preventDefault();
          if (song && (ev.nativeEvent as PointerEvent).pointerType !== 'touch') songMenu(ev, song);
        }}
      >
        <header className="absolute inset-x-0 top-0 flex flex-wrap items-start justify-between gap-x-8 gap-y-3 pt-1">
          <h1 className="hk m-0 text-[clamp(58px,9vw,132px)]">
            {hello()}
          </h1>
          <Segmented value={mood} onChange={setMood} options={MOODS.map((m) => ({ value: m.id, label: m.label }))} className="mt-2 max-w-full" />
        </header>
        <div className="absolute inset-x-0 bottom-[104px] flex flex-col items-center text-center max-[859px]:bottom-[190px]">
          {waiting ? (
            <Spinner size={56} />
          ) : song && name ? (
            <>
              <h2 key={song.id} className="hk surface m-0 max-w-[16ch] text-[clamp(40px,5.4vw,78px)]" style={{ textWrap: 'balance' }}>
                {name[0]}
              </h2>
              <p className="m-0 mt-1.5 text-[19px] ink2">
                {song.artist}
                {because?.get(song.id) && <span className="block text-[16px] ink3">Because you play {splitTitle(because.get(song.id)!)[0]}</span>}
              </p>
              <div className="mt-4 flex items-center gap-4">
                <Btn kind="cream" icon="radio" onClick={() => void e.radio(song)}>
                  More like it
                </Btn>
                <PlayDrop playing={here && e.isPlaying} buffering={here && e.isBuffering} onClick={() => (here ? void e.togglePlay() : start())} size={76} label={here && e.isPlaying ? 'Pause' : `Play ${song.title}`} />
                <Btn kind="cream" icon="heart" onClick={() => void e.like(song)}>
                  {e.likedSet.has(song.id) ? 'Liked' : 'Like'}
                </Btn>
              </div>
            </>
          ) : (
            <p className="m-0 max-w-[34ch] text-[19px] ink2">{e.homeError ? 'The covers couldn’t get here. Check your connection.' : 'Play or like a few songs and they’ll gather here.'}</p>
          )}
        </div>
      </div>

      {pls.length > 0 && (
        <section>
          <h2 className="hk m-0 mb-5 text-[clamp(30px,3.4vw,46px)]">
            Your playlists
          </h2>
          <div className="grid gap-x-8 gap-y-3" style={{ gridTemplateColumns: 'repeat(auto-fill,minmax(270px,1fr))' }}>
            {pls.map((p, i) => (
              <button key={p.id} className="surface press flex items-center gap-4 text-left" style={{ ['--i' as any]: i }} onClick={() => nav.go({ name: 'detail', view: { kind: 'playlist', id: p.id } })}>
                <PlaylistThumb p={p} className="h-[76px] w-[76px]" radius={20} />
                <span className="min-w-0">
                  <b className="block truncate1 text-[20px] font-semibold">{p.name}</b>
                  <span className="text-[16px] ink2">{songCount(p.tracks.length)}</span>
                </span>
              </button>
            ))}
          </div>
        </section>
      )}
      <NewMusic />
      {e.homeError && !e.homeShelves.length && <Empty icon="wifiOff" title="Nothing has drifted in" body={e.homeError} action="Try again" onAction={() => void e.loadHome()} />}
      {e.homeShelves.map((s, i) => (
        <Stream key={s.id} title={s.title} items={s.items} size={i % 3 === 1 ? 226 : 176} />
      ))}
      {!v.playlists.length && (
        <section className="mt-20 flex flex-wrap items-center gap-6">
          <h2 className="hk m-0 max-w-[18ch] flex-1 text-[clamp(30px,3.4vw,46px)]">Bring your playlists over from Spotify, YouTube, Apple Music or JioSaavn</h2>
          <Btn size="lg" icon="download" onClick={() => nav.go({ name: 'import' })}>
            Bring them in
          </Btn>
        </section>
      )}
    </div>
    </Wet.Provider>
  );
}
