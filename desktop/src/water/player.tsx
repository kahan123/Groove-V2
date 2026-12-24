import React, { useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { awake } from '../engine/clock';
import { onFrame } from '../engine/frame';
import { useEng } from '../engine/useEngine';
import { useSingAlong } from '../engine/sing';
import { Icon } from '../ui/icons';
import { sung, useWordTimes } from '../engine/words';
import { useRunner } from '../ui/ask';
import { DislikeBtn, HeartBtn } from '../ui/effects';
import { cx, splitTitle, useCompact, useMenu } from '../ui/kit';
import { useNav } from '../ui/nav';
import { useTrackMenu } from '../ui/tracks';
import { MusicVideo } from '../ui/video';
import { Btn, IconBtn, Modal, PlayDrop, Waterline } from './parts';
import { QueueSheet, SleepSheet, WordsSheet } from './panels';
import { stage, standing, useScene, Wet } from './world';

/** Up close. The cover stands on the water in front of you; swipe it along, swipe up for the words, down to step back. With the words up, scroll them and tap a line to go there. */
export function Player() {
  const e = useEng();
  const nav = useNav();
  const menu = useMenu();
  const entries = useTrackMenu();
  const run = useRunner();
  const compact = useCompact();
  const t = e.currentTrack!;
  const words = nav.playerPanel === 'lyrics';
  const [sheet, setSheet] = useState<'queue' | 'lyrics' | 'sleep' | null>(null);
  const [full, setFull] = useState(!!document.fullscreenElement);
  const [calm, setCalm] = useState(false);
  const [reading, setReading] = useState(false);
  const foot = useRef<HTMLDivElement>(null);
  const [room, setRoom] = useState(300);
  useLayoutEffect(() => {
    const ro = new ResizeObserver(() => foot.current && setRoom(foot.current.offsetHeight));
    ro.observe(foot.current!);
    return () => ro.disconnect();
  }, []);
  useEffect(() => {
    if (nav.playerPanel === 'queue' || nav.playerPanel === 'sleep') {
      setSheet(nav.playerPanel);
      nav.setPlayerPanel('cover' as any);
    }
  }, [nav]);
  const video = e.videoMode && !!t.musicVideoOf;
  const items = useMemo(() => e.queue.map(standing), [e.queue]);
  const h = window.innerHeight;
  useScene(video ? { pose: 'down', items: [], at: 0 } : { pose: words ? 'words' : 'near', items, at: e.currentIndex, hush: reading, shift: { x: 0, y: compact ? -h * 0.075 : -h * 0.03 } });
  const setWords = (on: boolean) => {
    awake(1200);
    setReading(false);
    nav.setPlayerPanel(on ? 'lyrics' : ('cover' as any));
  };

  // Full screen: the controls sink when you stop moving, and only the music is left.
  useEffect(() => {
    const on = () => setFull(!!document.fullscreenElement);
    document.addEventListener('fullscreenchange', on);
    return () => {
      document.removeEventListener('fullscreenchange', on);
      if (document.fullscreenElement) void document.exitFullscreen().catch(() => {});
    };
  }, []);
  const toggleFull = () => void (document.fullscreenElement ? document.exitFullscreen() : document.documentElement.requestFullscreen()).catch(() => e.notify('Full screen isn’t available here'));
  useEffect(() => {
    if (!full) return setCalm(false);
    let id = 0;
    const wake = () => {
      setCalm(false);
      clearTimeout(id);
      id = window.setTimeout(() => setCalm(true), 3000);
    };
    wake();
    addEventListener('pointermove', wake);
    addEventListener('keydown', wake);
    return () => {
      clearTimeout(id);
      removeEventListener('pointermove', wake);
      removeEventListener('keydown', wake);
    };
  }, [full]);
  useEffect(() => {
    const k = (ev: KeyboardEvent) => {
      const el = ev.target as HTMLElement | null;
      if (sheet || (el && /INPUT|TEXTAREA/.test(el.tagName))) return;
      if (ev.key === 'Escape' && !document.fullscreenElement) words ? setWords(false) : nav.closePlayer();
      else if (ev.ctrlKey || ev.altKey) return;
      else if (ev.key.toLowerCase() === 'f') toggleFull();
      else if (ev.key.toLowerCase() === 'l') setWords(!words);
    };
    addEventListener('keydown', k);
    return () => removeEventListener('keydown', k);
  });

  const hand = useRef<{ x: number; y: number; t: number; vx: number; vy: number; p: number; way: '' | 'h' | 'v' } | null>(null);
  const span = () => Math.min(window.innerWidth * 0.86, window.innerHeight * 0.62);
  const [name, small] = splitTitle(t.title);
  const lyric = (e.lyrics?.syncedLines?.length || 0) > 0;
  const fx = e.vault!.settings.audioFx;
  /** The voice steps back and the words step forward. */
  const sing = () => {
    const on = !(fx.vocalReduceEnabled && fx.eqEnabled);
    e.updateFx({ ...fx, eqEnabled: true, vocalReduceEnabled: on });
    if (on) setWords(true);
    e.notify(on ? 'The singer’s quieter. Your turn.' : 'The singer’s back');
  };
  return (
    <Wet.Provider value>
    <div
      className={cx('player fixed inset-0 z-[20] touch-none select-none overflow-hidden', calm && 'calm')}
      onPointerDown={(ev) => {
        if ((ev.target as HTMLElement).closest('button,[role=slider],a')) return;
        ev.currentTarget.setPointerCapture(ev.pointerId);
        hand.current = { x: ev.clientX, y: ev.clientY, t: ev.timeStamp, vx: 0, vy: 0, p: stage.mirror?.pos.x || 0, way: '' };
      }}
      onPointerMove={(ev) => {
        const g = hand.current;
        const m = stage.mirror;
        if (!g || !m) return;
        const dx = ev.clientX - g.x;
        const dy = ev.clientY - g.y;
        if (!g.way && Math.hypot(dx, dy) > 9) g.way = Math.abs(dx) > Math.abs(dy) ? 'h' : 'v';
        const dt = Math.max(1, ev.timeStamp - g.t);
        g.vx = g.vx * 0.6 + (ev.movementX / dt) * 0.4;
        g.vy = g.vy * 0.6 + (ev.movementY / dt) * 0.4;
        g.t = ev.timeStamp;
        if (g.way === 'h' && !words && !video) {
          const end = (dx > 0 && e.currentIndex <= 0) || (dx < 0 && e.currentIndex >= e.queue.length - 1);
          m.pos.x = m.pos.to = g.p - (dx / span()) * (end ? 0.22 : 1);
          m.pos.v = 0;
        }
      }}
      onPointerUp={(ev) => {
        const g = hand.current;
        hand.current = null;
        if (!g) return;
        const dx = ev.clientX - g.x;
        const dy = ev.clientY - g.y;
        if (g.way === 'h' && !video) {
          const land = dx / span() + g.vx * 0.28;
          if (land < -0.3) e.next();
          else if (land > 0.3 && e.currentIndex > 0) e.jumpTo(e.currentIndex - 1);
        } else if (g.way === 'v') {
          if (dy < -60 || g.vy < -0.6) setWords(true);
          else if (dy > 60 || g.vy > 0.6) words ? setWords(false) : nav.closePlayer();
        } else if (!g.way && ev.clientY < window.innerHeight * 0.62) setWords(!words);
      }}
      onPointerCancel={() => (hand.current = null)}
    >
      <div className="chrome drag-region absolute inset-x-0 top-0 flex items-center gap-1 px-6 pt-5 max-[859px]:px-4 max-[859px]:pt-[calc(10px+var(--sat))]">
        <IconBtn icon="chevronDown" label="Step back" size={48} iconSize={28} onClick={nav.closePlayer} />
        <span className="min-w-0 flex-1 truncate1 px-2 text-center text-[16.5px] ink2" style={{ visibility: words && compact ? 'hidden' : undefined }}>{e.jamRoom ? `Jam ${e.jamRoom.roomCode}` : e.mixNote ? `Mixing, ${e.mixNote}` : e.playingFrom ? `From ${splitTitle(e.playingFrom)[0]}` : ''}</span>
        <IconBtn icon="lyrics" label={words ? 'Back to the cover (L)' : 'Words (L)'} active={words} onClick={() => setWords(!words)} />
        <IconBtn icon="queue" label="What’s next" onClick={() => setSheet('queue')} />
        {!compact && <IconBtn icon={full ? 'shrink' : 'expand'} label={full ? 'Leave full screen (F)' : 'Full screen (F)'} onClick={toggleFull} />}
        <IconBtn icon="more" label="More" onClick={(ev) => menu((ev.currentTarget as HTMLElement).getBoundingClientRect(), [
          ...(t.sourceType === 'STREAM' ? [{ label: e.videoMode ? 'Back to the song' : 'Watch the video', icon: 'image' as const, onClick: () => void e.setVideoMode(!e.videoMode) }, { label: 'Skip to the best part', icon: 'bolt' as const, onClick: () => void run([{ do: 'hook' }]) }] : []),
          { label: 'All the words', icon: 'lyrics', onClick: () => setSheet('lyrics') },
          ...(lyric ? [{ label: fx.vocalReduceEnabled && fx.eqEnabled ? 'Bring the singer back' : 'Sing it yourself', icon: 'mic' as const, onClick: sing }] : []),
          { label: 'Sound', icon: 'equalizer', onClick: () => (nav.closePlayer(), nav.go({ name: 'sound' })) },
          { label: 'Sleep timer', icon: 'moon', onClick: () => setSheet('sleep') },
          { label: 'Listen together', icon: 'users', onClick: () => (nav.closePlayer(), nav.go({ name: 'together', tab: 'jam' })) },
          ...entries(t),
        ])} />
      </div>

      {video && (
        <div className="absolute inset-x-0 top-[11%] grid place-items-center">
          <MusicVideo track={t} width={Math.min(window.innerWidth - 32, 980)} height={(Math.min(window.innerWidth - 32, 980) * 9) / 16} />
        </div>
      )}
      {words && !lyric && !video && !e.lyrics?.plainText && (
        <div className="surface absolute inset-x-0 top-[44%] px-8 text-center">
          <p className="hk m-0 text-[clamp(30px,4vw,54px)]">{e.lyricsLoading ? 'Finding the words' : e.lyrics?.isInstrumental ? 'No words in this one' : 'No words for this one yet'}</p>
        </div>
      )}
      {words && !video && (lyric || !!e.lyrics?.plainText) && <Verses key={t.id} reading={reading || !lyric} setReading={setReading} bottom={room} />}

      <div ref={foot} className="absolute inset-x-0 bottom-0 mx-auto w-full max-w-[760px] px-7 pb-8 max-[859px]:pb-[calc(20px+var(--sab))]">
        <div className="mb-3 flex items-end gap-2">
          <div className="min-w-0 flex-1">
            <h1 key={t.id} className="hk surface m-0 text-[clamp(38px,5vw,66px)]" style={{ textWrap: 'balance' }} title={t.title}>
              {name}
            </h1>
            <p className="m-0 mt-1 truncate1 text-[19px] ink2">
              {t.artistId ? (
                <button className="hover:underline" onClick={() => (nav.closePlayer(), nav.go({ name: 'detail', view: { kind: 'artist', browseId: t.artistId!, title: t.artist } }))}>
                  {t.artist}
                </button>
              ) : (
                t.artist
              )}
              {small && <span className="ink3">, {small}</span>}
            </p>
          </div>
          <span className="chrome flex">
            <DislikeBtn disliked={e.dislikedSet.has(t.id)} onToggle={() => void e.dislike(t)} size={48} />
            <HeartBtn liked={e.likedSet.has(t.id)} onToggle={() => void e.like(t)} size={52} iconSize={28} />
          </span>
        </div>
        <Waterline track={t} onSeek={e.seek} height={compact ? 54 : 62} />
        <div className="chrome mt-1 flex items-center justify-between">
          <IconBtn icon="shuffle" label={e.shuffleEnabled ? 'Shuffle on' : 'Shuffle off'} active={e.shuffleEnabled} size={46} onClick={e.toggleShuffle} />
          <IconBtn icon="previous" label="Previous" size={62} iconSize={32} onClick={e.prev} />
          <PlayDrop playing={e.isPlaying} buffering={e.isBuffering} onClick={() => void e.togglePlay()} size={88} />
          <IconBtn icon="next" label="Next" size={62} iconSize={32} onClick={e.next} />
          <span className="relative">
            <IconBtn icon="repeat" label={e.repeatMode === 'OFF' ? 'Repeat off' : e.repeatMode === 'ALL' ? 'Repeat all' : 'Repeat this song'} active={e.repeatMode !== 'OFF'} size={46} onClick={e.cycleRepeat} />
            {e.repeatMode === 'ONE' && <b className="pointer-events-none absolute -right-0.5 -top-0.5 text-[15px]">1</b>}
          </span>
        </div>
      </div>
      <Modal open={sheet === 'queue'} onClose={() => setSheet(null)} title="Up next" width={640}>
        <QueueSheet />
      </Modal>
      <Modal open={sheet === 'lyrics'} onClose={() => setSheet(null)} title="The words" width={680}>
        <WordsSheet />
      </Modal>
      <Modal open={sheet === 'sleep'} onClose={() => setSheet(null)} title="Sleep" width={480}>
        <SleepSheet />
      </Modal>
    </div>
    </Wet.Provider>
  );
}

/**
 * All the words, waiting out of sight behind the line that stands on the water. Scroll and they come up, as far
 * ahead or back as you like; tap a line and the song goes there. Leave them alone and the song's own line returns.
 */
function Verses({ reading, setReading, bottom }: { reading: boolean; setReading: (on: boolean) => void; bottom: number }) {
  const e = useEng();
  const timed = e.lyrics?.syncedLines?.length ? e.lyrics.syncedLines : null;
  const lines = useMemo(() => (timed ? timed.map((x) => x.text.trim() || '♪') : (e.lyrics?.plainText || '').split('\n').map((x) => x.trim())), [timed, e.lyrics?.plainText]);
  const off = e.lyricsOffsetMs;
  const box = useRef<HTMLDivElement>(null);
  const [at, setAt] = useState(-1);
  const times = useWordTimes(e.currentTrack, e.lyrics, !!timed);
  const back = useRef(0);
  const open = useRef(reading);
  open.current = reading;
  const here = useRef(-1);
  /** Until when the list is moving by itself, so that isn't taken for a finger. */
  const self = useRef(0);
  const centre = (i: number, smooth = false) => {
    const b = box.current;
    const l = b?.querySelector<HTMLElement>(`[data-l="${Math.max(0, i)}"]`);
    self.current = performance.now() + (smooth ? 900 : 120);
    if (b && l) b.scrollTo({ top: l.offsetTop + l.offsetHeight / 2 - b.clientHeight * 0.46, behavior: smooth ? 'smooth' : 'auto' });
  };
  useEffect(() => {
    if (!timed) return;
    let line: HTMLElement | null = null;
    let lineAt = -2;
    const stop = onFrame((f) => {
      const now = f.positionMs - off + 120;
      const j = here.current;
      if (times && j >= 0 && times[j]?.length && !e.showRomanization) {
        if (lineAt !== j || !line?.isConnected) (line = box.current?.querySelector<HTMLElement>(`[data-l="${j}"] .words`) || null), (lineAt = j);
        line?.style.setProperty('--f', `${(sung(timed[j].text, times[j], now - 120) * 112 - 6).toFixed(2)}%`);
      }
      let i = here.current;
      if (i >= timed.length) i = -1;
      while (i + 1 < timed.length && timed[i + 1].timeMs <= now) i++;
      while (i >= 0 && timed[i].timeMs > now) i--;
      if (i === here.current) return;
      here.current = i;
      setAt(i);
      if (!open.current) centre(i);
    });
    return stop;
  }, [timed, off, times, e.showRomanization]);
  useLayoutEffect(() => centre(here.current), [bottom]);
  useEffect(() => () => clearTimeout(back.current), []);
  /** Comes up when you move it, and goes back to the song a while after you stop. */
  const stay = (ms = 6000) => {
    if (!timed) return;
    if (!open.current) setReading(true);
    clearTimeout(back.current);
    back.current = window.setTimeout(() => setReading(false), ms);
  };
  useEffect(() => {
    if (!reading && timed) {
      const id = setTimeout(() => centre(here.current), 380);
      return () => clearTimeout(id);
    }
  }, [reading, timed]);
  const hand = useRef({ y: 0, moved: false });
  const singing = useSingAlong(timed, times, off, e.currentTrack?.id || '');
  const [hint, setHint] = useState(() => !!timed && !localStorage.getItem('groove.wordsHint'));
  useEffect(() => {
    if (hint && reading) localStorage.setItem('groove.wordsHint', '1'), setHint(false);
  }, [hint, reading]);
  return (
    <>
      <div
        ref={box}
        className={cx('verses scroll', reading && 'on')}
        style={{ bottom }}
        aria-label="Lyrics"
        onPointerDown={(ev) => {
          ev.stopPropagation();
          hand.current = { y: ev.clientY, moved: false };
        }}
        onPointerMove={(ev) => {
          if (ev.buttons && Math.abs(ev.clientY - hand.current.y) > 6) hand.current.moved = true;
        }}
        onTouchMove={() => stay()}
        onWheel={() => stay()}
        onScroll={() => open.current && performance.now() > self.current && stay()}
      >
        <div className="mx-auto max-w-[760px] px-7">
          {!timed && <p className="m-0 mb-4 text-[15.5px] ink2">These aren’t timed to the song, so you can read them but not jump.</p>}
          {lines.map((l, i) => (
            <button
              key={i}
              data-l={i}
              disabled={!timed}
              aria-current={i === at || undefined}
              className={cx('verse hk', i === at && 'now')}
              onClick={() => {
                if (!timed) return;
                if (!open.current) return stay();
                e.seek(Math.max(0, timed[i].timeMs + off));
                here.current = i;
                setAt(i);
                centre(i, true);
                if (!e.isPlaying) void e.togglePlay();
                stay(1100);
              }}
            >
              <span className={cx('words', i === at && !!times?.[i]?.length && !e.showRomanization && 'sung')}>{(e.showRomanization && e.romanizedLines[i]) || l || '\u00a0'}</span>
              {e.showTranslation && e.translatedLines[i] && <span className="mt-1 block text-[16px] font-medium !tracking-normal ink2">{e.translatedLines[i]}</span>}
            </button>
          ))}
        </div>
      </div>
      {timed && !reading && (
        <span className="absolute inset-x-0 z-[3] flex flex-col items-center gap-2" style={{ top: 'calc(84px + var(--sat, 0px))' }}>
          <button type="button" aria-pressed={singing.on} className="btn btn-soft solid flex h-[38px] items-center gap-2 rounded-[11px] px-3.5 text-[14.5px] font-semibold" onClick={() => (singing.on ? singing.stop() : void singing.start())}>
            <Icon name="mic" size={16} />
            {!singing.on ? 'Sing along' : singing.score.lines ? `${singing.score.score} points${singing.score.line === null ? '' : singing.score.line > 0.8 ? ', spot on' : singing.score.line > 0.5 ? ', nice' : ''}` : 'Listening to you'}
          </button>
          {singing.error && <span className="btn-soft solid rounded-[11px] px-3.5 py-2 text-[14.5px]">{singing.error}</span>}
        </span>
      )}
      {hint && !reading && (
        <span className="pointer-events-none absolute inset-x-0 z-[2] flex justify-center" style={{ bottom: bottom + 8 }}>
          <span className="fade-in btn-soft solid rounded-[11px] px-3.5 py-2 text-[14.5px] font-medium">Scroll to read ahead. Tap a line to go there.</span>
        </span>
      )}
    </>
  );
}
