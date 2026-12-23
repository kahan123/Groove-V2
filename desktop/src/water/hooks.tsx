import React, { useCallback, useEffect, useRef, useState } from 'react';
import { onFrame } from '../engine/frame';
import { POPULAR_ARTISTS, useHookFeed, type HookItem } from '../engine/hookFeed';
import { pauseSnippet, playSnippet, preloadSnippet, prepareSnippet, replaySnippet, resumeSnippet, snippetState, stopSnippet, useSnippet } from '../engine/snippet';
import { bridge, useEng } from '../engine/useEngine';
import { videoAllowed } from '../ui/video';
import { Icon, type IconName } from '../ui/icons';
import { Chip, cx, Empty, splitTitle } from '../ui/kit';
import { useNav } from '../ui/nav';
import { Btn, Spinner } from './parts';
import { bigger, Spring, stage, still, useScene, useTintWhile } from './world';

/*
 * Hooks: the best part of song after song. Each new one comes in as a wave: pull it up with your finger,
 * a scroll or the arrow keys, and it washes the last one away.
 */
interface Tide {
  under: number | null;
  top: number;
  dir: 1 | -1;
}
export function HooksPage() {
  const e = useEng();
  const nav = useNav();
  const feed = useHookFeed();
  const s = useSnippet();
  const [index, setIndex] = useState(feed.lastIndex);
  const [tide, setTide] = useState<Tide>({ under: null, top: feed.lastIndex, dir: 1 });
  const wave = useRef(new Spring(1, 60, 13));
  const settled = useRef(true);
  const box = useRef<HTMLDivElement>(null);
  const topEl = useRef<HTMLDivElement>(null);
  const underEl = useRef<HTMLDivElement>(null);
  const foam = useRef<SVGPathElement>(null);
  const foam2 = useRef<SVGPathElement>(null);
  const crest = useRef({ x: 0.5, bend: 0 });
  const now = useRef({ index, tide });
  now.current = { index, tide };
  useEffect(() => {
    feed.setLastIndex(index);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [index]);
  const item = feed.items[index] as HookItem | undefined;
  const key = item ? `hook:${item.track.id}:${index}` : '';
  const done = useRef<Set<string>>(new Set());
  const quality = e.vault?.settings.videoQuality === 720 ? 720 : 360;
  const [err, setErr] = useState(false);
  const [again, setAgain] = useState(0);
  const [heart, setHeart] = useState<{ id: number; x: number; y: number } | null>(null);
  useScene({ pose: 'down', items: [], at: 0, covered: !!item });
  useTintWhile(item?.track.artworkUrl);

  // The edge of the wave, drawn every frame while one is coming in.
  useEffect(
    () =>
      onFrame((_, dt) => {
        const t = now.current.tide;
        const el = topEl.current;
        const b = box.current;
        if (!el || !b) return;
        if (t.under === null) {
          if (!settled.current) {
            settled.current = true;
            el.style.clipPath = '';
            foam.current?.setAttribute('d', '');
            foam2.current?.setAttribute('d', '');
          }
          return;
        }
        settled.current = false;
        const w = wave.current;
        if (!hand.current?.way) w.step(dt);
        const k = Math.max(0, Math.min(1.12, w.x));
        const W = b.clientWidth;
        const H = b.clientHeight;
        const time = performance.now() / 1000;
        const amp = H * 0.05 * Math.sin(Math.min(1, Math.max(0, k)) * Math.PI) + Math.min(40, Math.abs(w.v) * 9);
        const bend = crest.current.bend * H * 0.16 * (1 - k);
        const at = (x: number, extra = 0) => {
          const u = x / W;
          const y = (1 - k) * (H + amp * 2.2) - amp * 1.1 + amp * (0.62 * Math.sin(u * 6.6 + time * 3.1) + 0.38 * Math.sin(u * 13.4 - time * 4.3 + extra)) - bend * Math.exp(-((u - crest.current.x) ** 2) * 14);
          return t.dir > 0 ? y : H - y;
        };
        let line = '';
        let line2 = '';
        for (let i = 0; i <= 28; i++) {
          const x = (i / 28) * W;
          line += `${i ? 'L' : 'M'}${x.toFixed(1)} ${at(x).toFixed(1)}`;
          line2 += `${i ? 'L' : 'M'}${x.toFixed(1)} ${(at(x, 1.4) + t.dir * 11).toFixed(1)}`;
        }
        el.style.clipPath = `path("${line}L${W} ${t.dir > 0 ? H + 2 : -2}L0 ${t.dir > 0 ? H + 2 : -2}Z")`;
        foam.current?.setAttribute('d', line);
        foam2.current?.setAttribute('d', line2);
        if (underEl.current) underEl.current.style.transform = `translateY(${(-k * 9 * t.dir).toFixed(2)}%) scale(${(1 + k * 0.05).toFixed(3)})`;
        if (w.to >= 1 && k >= 0.995) setTide({ under: null, top: t.top, dir: t.dir });
        if (w.to <= 0 && k <= 0.005 && !hand.current?.way) setTide({ under: null, top: now.current.index, dir: t.dir });
      }),
    []
  );

  const leave = useCallback(() => {
    const cur = feed.items[now.current.index];
    const k = cur ? `hook:${cur.track.id}:${now.current.index}` : '';
    if (!cur?.hook || done.current.has(k)) return;
    const st = snippetState();
    const heard = st.key === k ? (st.positionMs - cur.hook.startMs) / Math.max(1, cur.hook.endMs - cur.hook.startMs) : 0;
    feed.signal(cur.track, heard < 0.25 ? 'skip' : 'watched');
  }, [feed]);
  /** Brings the next (or last) one in. `from` is how far the wave had already been pulled. */
  const go = useCallback(
    (d: 1 | -1, from = 0) => {
      const n = now.current;
      const to = n.index + d;
      if (to < 0 || to >= feed.items.length || (n.tide.under !== null && !from)) return;
      leave();
      if (still()) {
        setIndex(to);
        return setTide({ under: null, top: to, dir: d });
      }
      wave.current.x = from;
      wave.current.v = from ? 1.6 : 0.6;
      wave.current.to = 1.02;
      if (!from) crest.current = { x: 0.3 + Math.random() * 0.4, bend: 0.5 };
      setTide({ under: n.index, top: to, dir: d });
      setIndex(to);
    },
    [feed.items.length, leave]
  );

  useEffect(() => {
    if (!item) return;
    let live = true;
    void (async () => {
      const next = feed.ensureHook(index + 1);
      const after = feed.ensureHook(index + 2);
      const it = await feed.ensureHook(index);
      if (!live || !it?.hook || !it.play) return;
      setErr(false);
      void playSnippet(key, it.play, it.hook.startMs, it.hook.endMs, {
        onEnd: () => {
          done.current.add(key);
          feed.signal(it.track, 'full');
          setTimeout(() => live && go(1), 500);
        },
      }).catch(() => live && setErr(true));
      // In order of need, one at a time: the next one's sound, its picture, then the one after's.
      const nx = await next;
      if (live && nx?.hook && nx.play) {
        if (nx.video) void videoUrlFor(nx.play.id, quality);
        await prepareSnippet(`hook:${nx.track.id}:${index + 1}`, nx.play, nx.hook.startMs, nx.hook.endMs);
        if (live && nx.video) preloadSnippet(nx.play, nx.hook.startMs, quality);
      }
      const af = await after;
      if (live && af?.hook && af.play) {
        if (af.video) void videoUrlFor(af.play.id, quality);
        preloadSnippet(af.play, af.hook.startMs, af.video ? quality : undefined);
      }
      void feed.ensureHook(index + 3);
    })();
    if (feed.items.length - index < 6) void feed.loadMore();
    return () => {
      live = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [index, item?.track.id, again]);
  useEffect(() => () => stopSnippet(), []);

  const keep = (x = innerWidth / 2, y = innerHeight / 2) => {
    if (!item) return;
    setHeart({ id: Date.now(), x, y });
    if (e.likedSet.has(item.track.id)) return;
    void e.like(item.track);
    feed.signal(item.track, 'keep');
    void feed.boost(item.track, index);
  };
  useEffect(() => {
    const k = (ev: KeyboardEvent) => {
      if (/INPUT|TEXTAREA/.test((ev.target as HTMLElement)?.tagName) || nav.playerOpen) return;
      if (ev.key === 'ArrowDown' || ev.key === 'j') ev.preventDefault(), go(1);
      if (ev.key === 'ArrowUp' || ev.key === 'k') ev.preventDefault(), go(-1);
      if (ev.key === ' ') ev.preventDefault(), s.playing ? pauseSnippet() : void resumeSnippet();
      if (ev.key.toLowerCase() === 'l') keep();
    };
    addEventListener('keydown', k);
    return () => removeEventListener('keydown', k);
  });
  const wheel = useRef(0);
  const hand = useRef<{ x: number; y: number; way: '' | 'v'; dir: 1 | -1; vy: number; t: number } | null>(null);
  const tap = useRef<{ id: number; at: number }>({ id: 0, at: 0 });

  if (!e.vault?.account.token) return <Empty icon="music" title="Sign in to use Hooks" body="Hooks learns what you like as you go." />;
  if (feed.needsArtists) return <PickArtists onDone={feed.chooseArtists} />;
  if (!item)
    return (
      <div className="grid h-full place-items-center px-8 text-center">
        {feed.loading || !feed.ready ? (
          <div>
            <Spinner size={44} />
            <p className="m-0 mt-5 text-[18px] font-semibold">Finding the best parts of songs for you</p>
          </div>
        ) : (
          <Empty icon="music" title="No hooks came in" body="Check your connection and try again." action="Try again" onAction={() => void feed.loadMore()} />
        )}
      </div>
    );
  const t = item.track;
  const h = item.hook;
  const mine = s.key === key;
  const liked = e.likedSet.has(t.id);
  const why = [item.reason, h?.source === 'heatmap' ? 'the part people replay most' : h?.source === 'chorus' ? 'the chorus' : ''].filter(Boolean).join(', ');
  const layers = tide.under === null ? [tide.top] : [tide.under, tide.top];
  return (
    <div
      ref={box}
      className="hooks relative h-full touch-none select-none overflow-hidden"
      onWheel={(ev) => {
        if (Math.abs(ev.deltaY) < 25 || Date.now() - wheel.current < 700) return;
        wheel.current = Date.now();
        crest.current.x = ev.clientX / innerWidth;
        go(ev.deltaY > 0 ? 1 : -1);
      }}
      onPointerDown={(ev) => {
        if ((ev.target as HTMLElement).closest('button')) return;
        ev.currentTarget.setPointerCapture(ev.pointerId);
        hand.current = { x: ev.clientX, y: ev.clientY, way: '', dir: 1, vy: 0, t: ev.timeStamp };
      }}
      onPointerMove={(ev) => {
        const g = hand.current;
        if (!g) return;
        const dy = ev.clientY - g.y;
        g.vy = g.vy * 0.6 + (ev.movementY / Math.max(1, ev.timeStamp - g.t)) * 0.4;
        g.t = ev.timeStamp;
        const d: 1 | -1 = dy < 0 ? 1 : -1;
        if (!g.way) {
          const to = index + d;
          if (Math.abs(dy) < 12 || tide.under !== null || to < 0 || to >= feed.items.length) return;
          g.way = 'v';
          g.dir = d;
          void feed.ensureHook(to);
          wave.current.x = 0;
          wave.current.v = 0;
          wave.current.to = 0;
          setTide({ under: index, top: to, dir: d });
        }
        crest.current = { x: ev.clientX / innerWidth, bend: Math.min(1, Math.abs(dy) / 180) };
        wave.current.x = Math.max(0, Math.min(1, (g.dir > 0 ? -dy : dy) / (ev.currentTarget.clientHeight * 0.8)));
      }}
      onPointerUp={(ev) => {
        const g = hand.current;
        hand.current = null;
        if (!g) return;
        if (g.way) {
          const push = g.dir > 0 ? -g.vy : g.vy;
          if (wave.current.x > 0.26 || push > 0.45) go(g.dir, Math.max(0.02, wave.current.x));
          else wave.current.to = 0;
          return;
        }
        if (Math.hypot(ev.clientX - g.x, ev.clientY - g.y) > 10) return;
        // One tap pauses, two like it.
        if (Date.now() - tap.current.at < 300) {
          clearTimeout(tap.current.id);
          tap.current.at = 0;
          return keep(ev.clientX, ev.clientY);
        }
        tap.current = { at: Date.now(), id: window.setTimeout(() => (snippetState().playing ? pauseSnippet() : void resumeSnippet()), 260) };
      }}
      onPointerCancel={() => {
        hand.current = null;
        wave.current.to = 0;
      }}
    >
      {layers.map((i) => {
        const it = feed.items[i];
        return (
          it && (
            <div key={i} ref={i === tide.top ? topEl : underEl} className="absolute inset-0 overflow-hidden bg-black" style={{ zIndex: i === tide.top ? 2 : 1 }}>
              <Picture it={it} active={i === index && mine} playing={i === index && mine && s.playing} positionMs={i === index && mine ? s.positionMs : it.hook?.startMs || 0} quality={quality} />
            </div>
          )
        );
      })}
      <svg className="pointer-events-none absolute inset-0 z-[3] h-full w-full overflow-visible" aria-hidden>
        <path ref={foam2} fill="none" stroke="rgba(255,255,255,.35)" strokeWidth="22" style={{ filter: 'blur(9px)' }} />
        <path ref={foam} fill="none" stroke="rgba(255,255,255,.9)" strokeWidth="3.5" strokeLinejoin="round" />
      </svg>
      <div className="pointer-events-none absolute inset-0 z-[4]" style={{ background: 'linear-gradient(0deg, rgba(0,0,0,.82), rgba(0,0,0,.42) 24%, transparent 48%, transparent 84%, rgba(0,0,0,.4))' }} />

      <div key={t.id} className="pointer-events-none absolute bottom-[116px] left-[clamp(18px,4.6vw,84px)] right-[110px] z-[5] text-white max-[859px]:bottom-[158px]">
        {(!h || (mine && s.loading)) && !err && (
          <span className="surface mb-3 flex items-center gap-3 text-[17px]">
            <Spinner size={26} /> {h ? 'Coming in' : 'Finding the best part'}
          </span>
        )}
        {err && (
          <span className="pointer-events-auto mb-3 block">
            <Btn kind="cream" icon="refresh" onClick={() => setAgain((n) => n + 1)}>
              This one didn’t load. Try again
            </Btn>
          </span>
        )}
        <h1 className="hk surface m-0 text-[clamp(30px,4.4vw,60px)]" style={{ textWrap: 'balance' }}>
          {splitTitle(t.title)[0]}
        </h1>
        <p className="surface m-0 mt-2 text-[19px]" style={{ ['--i' as string]: 2 }}>
          {t.artist}
        </p>
        <p className="surface m-0 mt-0.5 text-[16px] opacity-70" style={{ ['--i' as string]: 3 }}>
          {why}
        </p>
      </div>
      <Level k={mine && h ? (s.positionMs - h.startMs) / Math.max(1, h.endMs - h.startMs) : 0} />
      <div className="absolute bottom-[112px] right-[clamp(10px,2.4vw,36px)] z-[5] flex flex-col items-center gap-1 text-white max-[859px]:bottom-[154px]">
        <Side icon="heart" label={liked ? 'Liked' : 'Like'} on={liked} onClick={(ev) => keep(ev.clientX || innerWidth - 60, ev.clientY || innerHeight / 2)} />
        <Side
          icon="thumbDown"
          label="Not for me"
          onClick={() => {
            if (!e.dislikedSet.has(t.id)) void e.dislike(t);
            feed.signal(t, 'dislike');
            done.current.add(key);
            go(1);
          }}
        />
        <Side
          icon="share"
          label="Send"
          onClick={() => {
            if (!h) return;
            feed.signal(t, 'send');
            void feed.boost(t, index);
            nav.sendToFriend({ kind: 'clip', track: item.play || t, label: 'The hook of', clip: { startMs: h.startMs, endMs: h.endMs, lines: [] } });
          }}
        />
        <Side icon="add" label="Add to a playlist" onClick={() => nav.addToPlaylist(t)} />
        <Side
          icon="repeat"
          label="Again"
          onClick={() => {
            feed.signal(t, 'replay');
            void feed.boost(t, index);
            done.current.delete(key);
            replaySnippet();
          }}
        />
        <Side
          icon="play"
          label="Play the whole song"
          onClick={() => {
            feed.signal(t, 'keep');
            stopSnippet();
            // A video's timeline isn't the song's, so then the song starts from the top.
            void e.play(t, [t], 'USER', 'Hooks').then(() => h && !item.video && e.seek(h.startMs));
          }}
        />
      </div>
      {mine && !s.playing && !s.loading && h && !err && (
        <span className="surface pointer-events-none absolute inset-0 z-[5] grid place-items-center text-white">
          <Icon name="play" size={76} />
        </span>
      )}
      {heart && (
        <span key={heart.id} className="heart-drop pointer-events-none fixed z-[6] text-white" style={{ left: heart.x, top: heart.y }} onAnimationEnd={() => setHeart(null)}>
          <svg width="150" height="150" viewBox="0 0 24 24" fill="currentColor" aria-hidden>
            <path d="M12 20.6 4.2 13a5 5 0 0 1 7-7.1l.8.8.8-.8a5 5 0 0 1 7 7.1Z" />
          </svg>
        </span>
      )}
    </div>
  );
}
/** How far through the hook you are: a waterline along the bottom. */
function Level({ k }: { k: number }) {
  return (
    <span className="pointer-events-none absolute inset-x-0 bottom-0 z-[5] h-[5px] bg-white/15">
      <span className="block h-full origin-left bg-white" style={{ transform: `scaleX(${Math.max(0, Math.min(1, k))})`, transition: 'transform .16s linear' }} />
    </span>
  );
}
function Side({ icon, label, on, onClick }: { icon: IconName; label: string; on?: boolean; onClick: (ev: React.MouseEvent) => void }) {
  return (
    <button aria-label={label} title={label} aria-pressed={on} onClick={onClick} className="press grid h-[58px] w-[58px] place-items-center rounded-full [filter:drop-shadow(0_2px_10px_rgba(0,0,0,.5))]">
      <Icon name={icon} size={30} style={on ? { fill: '#fff' } : undefined} />
    </button>
  );
}

const urls = new Map<string, Promise<string | null>>();
function videoUrlFor(id: string, quality: number): Promise<string | null> {
  if (!videoAllowed()) return Promise.resolve(null);
  const k = `${id}@${quality}`;
  let p = urls.get(k);
  if (!p) {
    p = bridge().music.videoUrl(id, quality as 360 | 720).catch(() => null);
    p.then((u) => !u && urls.delete(k));
    urls.set(k, p);
  }
  return p;
}
/** The song's video, filling the window. The hook player has the sound; this follows its clock. */
function Picture({ it, active, playing, positionMs, quality }: { it: HookItem; active: boolean; playing: boolean; positionMs: number; quality: number }) {
  const ref = useRef<HTMLVideoElement>(null);
  const [src, setSrc] = useState<string | null>(null);
  const [ready, setReady] = useState(false);
  const id = it.video && it.play && it.hook ? it.play.id : null;
  useEffect(() => {
    if (!id) return;
    let live = true;
    void videoUrlFor(id, quality).then((u) => live && setSrc(u));
    return () => {
      live = false;
    };
  }, [id, quality]);
  useEffect(() => {
    const v = ref.current;
    if (!v || !ready) return;
    if (Math.abs(v.currentTime * 1000 - positionMs) > 350) v.currentTime = positionMs / 1000;
    if (playing && v.paused) void v.play().catch(() => {});
    if (!playing && !v.paused) v.pause();
  }, [positionMs, playing, ready]);
  const art = bigger(it.track.artworkUrl);
  return (
    <>
      {art && <img src={art} alt="" className="absolute inset-0 h-full w-full scale-125 object-cover opacity-70 blur-[40px]" />}
      {art && (!src || !ready) && <img src={art} alt="" className={cx('hook-art absolute left-1/2 top-[42%] max-h-[56vh] max-w-[82vw] rounded-[30px]', active && playing && 'on')} />}
      {src && <video ref={ref} src={src} muted playsInline preload="auto" className={cx('absolute inset-0 h-full w-full object-cover transition-opacity duration-500', ready ? 'opacity-100' : 'opacity-0')} onLoadedData={() => setReady(true)} onError={() => setSrc(null)} />}
    </>
  );
}

function PickArtists({ onDone }: { onDone: (names: string[]) => void }) {
  const e = useEng();
  const [picked, setPicked] = useState<string[]>([]);
  const mine = Array.from(new Set([...(e.vault?.likedTracks || []), ...(e.vault?.playlists || []).flatMap((p) => p.tracks)].map((t) => t.artist.split(/,|&/)[0].trim()))).slice(0, 12);
  const names = Array.from(new Set([...mine, ...POPULAR_ARTISTS])).slice(0, 24);
  return (
    <div className="scroll mx-auto flex h-full max-w-[860px] flex-col justify-center px-6 pb-[150px] pt-20">
      <h1 className="hk surface m-0 text-[clamp(32px,4.4vw,52px)]">Pick three artists you love</h1>
      <p className="m-0 mt-3 max-w-[46ch] text-[18px] ink2">Hooks plays the best part of song after song. It starts here, then learns from what you like and skip.</p>
      <div className="mt-7 flex flex-wrap gap-2.5">
        {names.map((n) => (
          <Chip key={n} label={n} selected={picked.includes(n)} onClick={() => setPicked((p) => (p.includes(n) ? p.filter((x) => x !== n) : [...p, n]))} />
        ))}
      </div>
      <Btn size="lg" className="mt-8 self-start" disabled={picked.length < 3} onClick={() => onDone(picked)}>
        {picked.length < 3 ? `${3 - picked.length} more` : 'Start'}
      </Btn>
    </div>
  );
}
export { stage };
