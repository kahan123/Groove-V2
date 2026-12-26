import React, { useEffect, useMemo, useRef, useState } from 'react';
import type { SearchResultBundle, Track } from '../../electron/types';
import { ai, aiError, resolveSongs, type MeaningAbout, type MeaningLine } from '../engine/ai';
import { frame, onFrame } from '../engine/frame';
import { parseCommand, soundsLikeAVibe } from '../engine/command';
import { playSnippet, stopSnippet, useSnippet } from '../engine/snippet';
import { bridge, useEng } from '../engine/useEngine';
import { sung, useWordTimes } from '../engine/words';
import { clipSeconds } from './dialogs';
import { interleave } from '../ui/ai';
import { say, useRunner } from '../ui/ask';
import { Icon } from '../ui/icons';
import { Art, cx, Empty, fmtLong, fmtTime, splitTitle, songCount } from '../ui/kit';
import { useNav } from '../ui/nav';
import { PlaylistThumb } from '../ui/tracks';
import { Btn, Chip, Field, IconBtn, Slider, Spinner } from './parts';
import { justHeld, Pull } from './touch';
import { useSongMenu } from '../ui/tracks';
import { Card, Glass } from './card';

// ------------------------------------------------------------------ what's next
const ROW = 68;
/** The rest of the queue. Drag a song by its handle, swipe-free; anything you change can be undone. */
export function QueueSheet() {
  const e = useEng();
  const songMenu = useSongMenu();
  const [drag, setDrag] = useState<{ i: number; dy: number } | null>(null);
  const from = useRef(0);
  const [wish, setWish] = useState('');
  const [busy, setBusy] = useState(false);
  const [shown, setShown] = useState(60);
  const up = e.queue.map((t, i) => ({ t, i })).slice(e.currentIndex + 1);
  const total = up.reduce((s, x) => s + (x.t.durationMs || 0), 0) + Math.max(0, (e.durationMs || 0) - e.positionMs);
  const over = new Date(Date.now() + total).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
  const undoable = (what: string) => {
    const before = e.queue.slice(e.currentIndex + 1);
    e.notify(what, 'Undo', () => e.replaceUpcoming(before));
  };
  const target = drag ? Math.max(0, Math.min(up.length - 1, drag.i + Math.round(drag.dy / ROW))) : -1;
  const tune = async (s = wish) => {
    if (s.trim().length < 2 || busy || !up.length) return;
    setBusy(true);
    try {
      const songs = up.map((x) => x.t);
      const r = await ai.tune(s.trim(), e.currentTrack, songs);
      const kept = r.keep.map((i) => songs[i]).filter(Boolean);
      const ids = new Set(kept.map((t) => t.id));
      const added = (await resolveSongs(r.add)).filter((t) => !ids.has(t.id) && t.id !== e.currentTrack?.id);
      e.replaceUpcoming(interleave(kept, added));
      e.notify(r.note, 'Undo', () => e.replaceUpcoming(songs));
      setWish('');
    } catch (err) {
      e.notify(aiError(err));
    } finally {
      setBusy(false);
    }
  };
  return (
    <div>
      <p className="m-0 mb-4 text-[15px] ink2">
        {up.length ? `${songCount(up.length)}, ${fmtLong(total)}. The last one ends around ${over}.` : 'Nothing after this one yet.'}
      </p>
      {e.aiOn && up.length > 0 && (
        <div className="mb-4 flex items-center gap-2.5">
          <Field value={wish} onChange={setWish} placeholder="Change it: fewer sad songs, more Punjabi" className="flex-1" onEnter={() => void tune()} />
          <Btn kind={wish.trim().length > 1 ? 'bronze' : 'cream'} loading={busy} disabled={wish.trim().length < 2} onClick={() => void tune()}>
            Change it
          </Btn>
        </div>
      )}
      <div className="-mx-2 select-none">
        {up.slice(0, shown).map(({ t, i }, n) => {
          const me = drag?.i === n;
          const shift = !drag ? 0 : me ? drag.dy : n > drag.i && n <= target ? -ROW : n < drag.i && n >= target ? ROW : 0;
          return (
            <div key={t.id + i} className="relative flex items-center gap-2 rounded-[14px] px-2" style={{ height: ROW, transform: `translateY(${shift}px) scale(${me ? 1.03 : 1})`, transition: me ? 'none' : drag ? 'transform .42s cubic-bezier(.2,1.2,.3,1)' : undefined, zIndex: me ? 3 : 0, background: me ? 'var(--lift)' : undefined, boxShadow: me ? '0 12px 30px -10px rgba(0,0,0,.6)' : undefined }}>
              <span
                role="button"
                aria-label={`Move ${t.title}`}
                className="grid h-11 w-8 flex-none cursor-grab touch-none place-items-center ink3"
                onPointerDown={(ev) => {
                  ev.currentTarget.setPointerCapture(ev.pointerId);
                  from.current = ev.clientY;
                  setDrag({ i: n, dy: 0 });
                }}
                onPointerMove={(ev) => drag && setDrag({ ...drag, dy: ev.clientY - from.current })}
                onPointerUp={() => {
                  if (!drag) return;
                  if (target !== drag.i) e.moveInQueue(e.currentIndex + 1 + drag.i, e.currentIndex + 1 + target);
                  setDrag(null);
                }}
                onPointerCancel={() => setDrag(null)}
              >
                <Icon name="drag" size={20} />
              </span>
              <Pull
                className="min-w-0 flex-1"
                left={{ icon: 'trash', label: 'Take it out', run: () => (undoable(`${splitTitle(t.title)[0]} is out`), e.removeFromQueue(i)) }}
                hold={(at) => songMenu(at, t)}
              >
              <button className="flex w-full min-w-0 items-center gap-4 text-left" onClick={() => e.jumpTo(i)} onContextMenu={(ev) => (ev.preventDefault(), justHeld() || songMenu(ev, t))} aria-label={`Play ${t.title} now`}>
                <Art url={t.artworkUrl} seed={t.id} className="h-[48px] w-[48px]" radius={12} />
                <span className="min-w-0 flex-1">
                  <b className="block truncate1 text-[16.5px] font-semibold">{splitTitle(t.title)[0]}</b>
                  <span className="block truncate1 text-[14px] ink2">{t.artist}</span>
                </span>
              </button>
              </Pull>
              <IconBtn
                icon="close"
                label={`Take out ${t.title}`}
                size={42}
                iconSize={17}
                onClick={() => {
                  undoable(`${splitTitle(t.title)[0]} is out`);
                  e.removeFromQueue(i);
                }}
              />
            </div>
          );
        })}
      </div>
      {up.length > shown && (
        <Btn kind="ghost" className="mt-2" onClick={() => setShown((n) => n + 100)}>
          Show the other {up.length - shown}
        </Btn>
      )}
      <div className="mt-6 flex flex-wrap gap-3">
        <Btn kind="cream" icon="refresh" onClick={() => (undoable('New songs coming up'), void e.refreshSmartQueue())}>
          Pick different songs
        </Btn>
        {up.length > 0 && (
          <>
            <Btn kind="cream" onClick={() => void e.saveQueue(`${splitTitle(e.currentTrack?.title || 'My')[0]} and more`)}>
              Save as a playlist
            </Btn>
            <Btn kind="ghost" onClick={() => (undoable('Queue emptied'), e.clearUpcoming())}>
              Empty it
            </Btn>
          </>
        )}
      </div>
    </div>
  );
}

// ------------------------------------------------------------------ sleep
/** The night, as a glass of water that drains until the music stops. */
export function SleepSheet() {
  const e = useEng();
  const [fade, setFade] = useState(e.vault?.settings.sleepFadeSeconds ?? 30);
  const left = e.sleepRemainingMs;
  const whole = typeof e.sleepChoice === 'number' ? e.sleepChoice * 60_000 : 0;
  return (
    <div className="flex gap-6">
      <Glass k={left === null ? 0.02 : whole ? Math.min(1, left / whole) : 0.5} className="h-[260px] w-[84px] flex-none" />
      <div className="min-w-0 flex-1">
        <p className="hk m-0 text-[42px] tnum">{left !== null ? fmtTime(left) : 'Off'}</p>
        <p className="m-0 mb-4 mt-1 text-[15px] ink2">{e.sleepChoice === 'end' ? 'Stops after this song' : left !== null ? 'until the music fades away' : 'Stop the music after'}</p>
        <div className="flex flex-wrap gap-2.5">
          {[15, 30, 45, 60].map((m) => (
            <Chip key={m} label={`${m} min`} selected={e.sleepChoice === m} onClick={() => e.setSleep(m)} />
          ))}
          <Chip label="This song" selected={e.sleepChoice === 'end'} onClick={() => e.setSleep('end')} />
          {e.sleepChoice !== null && (
            <Btn kind="ghost" size="sm" onClick={() => e.setSleep(null)}>
              Turn it off
            </Btn>
          )}
        </div>
        <p className="m-0 mb-1.5 mt-6 flex text-[15.5px]">
          <span className="flex-1 font-semibold">Fade out over</span>
          <span className="tnum ink2">{Math.round(fade)} seconds</span>
        </p>
        <Slider value={fade} min={0} max={60} step={1} onChange={setFade} onCommit={(v) => void e.updateSettings({ sleepFadeSeconds: Math.round(v) })} label="How long the fade is" />
      </div>
    </div>
  );
}

// ------------------------------------------------------------------ all the words
type Tool = 'none' | 'timing' | 'clip' | 'meaning';
export function WordsSheet() {
  const e = useEng();
  const nav = useNav();
  const snip = useSnippet();
  const l = e.lyrics;
  const t = e.currentTrack!;
  const lines = l?.syncedLines || [];
  const timed = lines.length > 0;
  const plain = useMemo(() => (timed ? lines.map((x) => x.text) : (l?.plainText || '').split('\n')).map((x) => x.trim()), [l, lines, timed]);
  const [tool, setTool] = useState<Tool>('none');
  const [ask, setAsk] = useState<number | null>(null);
  const [sel, setSel] = useState<[number, number] | null>(null);
  const box = useRef<HTMLDivElement>(null);
  const hold = useRef(0);
  const [at, setAt] = useState(-1);
  const off = e.lyricsOffsetMs;
  const times = useWordTimes(t, l, timed);
  const pick = (x: Tool) => (setTool((o) => (o === x ? 'none' : x)), setAsk(null), setSel(null));
  useEffect(() => pick('none'), [t.id]);
  useEffect(() => {
    let cur = -2;
    let el: HTMLElement | null = null;
    return onFrame((f) => {
      if (!timed) return;
      const now = f.positionMs - off;
      let i = -1;
      for (let k = 0; k < lines.length && lines[k].timeMs <= now + 250; k++) i = k;
      if (i !== cur) {
        cur = i;
        el = null;
        setAt(i);
        const row = box.current?.querySelector<HTMLElement>(`[data-line="${i}"]`);
        const sc = box.current?.closest<HTMLElement>('.scroll');
        if (row && sc && Date.now() > hold.current) sc.scrollTo({ top: row.offsetTop + (box.current?.offsetTop || 0) - sc.clientHeight * 0.34, behavior: 'smooth' });
      }
      if (i < 0) return;
      if (!el?.isConnected) el = box.current?.querySelector<HTMLElement>(`[data-line="${i}"] .words`) || null;
      // With the singer when the words have been listened to, evenly along the line until then.
      const len = Math.max(500, Math.min(9000, (lines[i + 1]?.timeMs ?? lines[i].timeMs + 4000) - lines[i].timeMs)) * 0.92;
      const k = times?.[i]?.length && !e.showRomanization ? sung(lines[i].text, times[i], now) : Math.max(0, Math.min(1, (now - lines[i].timeMs) / len));
      el?.style.setProperty('--f', `${(k * 112 - 6).toFixed(2)}%`);
    });
  }, [lines, off, timed, times, e.showRomanization]);
  if (!l && e.lyricsLoading)
    return (
      <div className="grid h-[40vh] place-items-center">
        <Spinner size={38} />
      </div>
    );
  if (!l || (!timed && !l.plainText && !l.isInstrumental)) return <Empty title="No words for this one yet" body="They show up here as soon as someone adds them." />;
  if (l.isInstrumental) return <Empty title="No words in this one" />;
  const clip = (() => {
    if (!sel || !timed) return null;
    const [a, b] = sel;
    const startMs = Math.max(0, lines[a].timeMs + off - 300);
    return { startMs, endMs: (lines[b + 1]?.timeMs ?? lines[b].timeMs + 5000) + off + 300, lines: lines.slice(a, b + 1).map((x) => x.text.trim() || '♪'), times: lines.slice(a, b + 1).map((x) => Math.max(0, x.timeMs + off - startMs)) };
  })();
  const long = !!clip && (clip.endMs - clip.startMs > 45_000 || clip.lines.length > 8);
  const tap = (i: number) => {
    if (tool === 'clip')
      return setSel((s) => {
        if (!s) return [i, i];
        const [a, b] = s;
        if (a === b && i === a) return null;
        return i < a ? [i, b] : i > b ? [a, i] : i === a ? [a + 1, b] : [a, i];
      });
    if (tool === 'meaning') return plain[i] && setAsk(i);
    if (tool === 'timing') return void e.setLyricsOffset(Math.round(frame.positionMs) - lines[i].timeMs);
    if (timed) e.seek(lines[i].timeMs + off);
  };
  const sec = (Math.abs(off) / 1000).toFixed(1).replace(/\.0$/, '');
  return (
    <div onWheel={() => (hold.current = Date.now() + 3500)} onPointerDown={() => (hold.current = Date.now() + 3500)}>
      <div className="mb-4 flex flex-wrap gap-2.5">
        <Chip label={e.translating && e.showTranslation ? 'Translating' : 'Translate'} selected={e.showTranslation} onClick={e.toggleTranslation} />
        <Chip label="In English letters" selected={e.showRomanization} onClick={e.toggleRomanization} />
        {e.aiOn && plain.filter(Boolean).length > 2 && <Chip label="What it means" selected={tool === 'meaning'} onClick={() => pick('meaning')} />}
        {timed && t.sourceType === 'STREAM' && !!e.vault?.account.token && <Chip label="Send some lines" selected={tool === 'clip'} onClick={() => pick('clip')} />}
        {timed && <Chip label="Fix the timing" selected={tool === 'timing'} onClick={() => pick('timing')} />}
        <Chip label="Make a poster" onClick={nav.openPoster} />
      </div>
      {tool === 'timing' && (
        <div className="surface mb-5 flex items-center gap-2 text-[17px]">
          <IconBtn icon="chevronLeft" label="Half a second earlier" size={48} onClick={() => void e.setLyricsOffset(off - 500)} />
          <span className="flex-1 text-center">
            <b className="block font-semibold tnum">{Math.abs(off) < 50 ? 'On time' : `${sec} seconds ${off > 0 ? 'later' : 'earlier'}`}</b>
            <span className="ink2">{e.lyricsOffsetSource === 'community' ? 'Fixed by other listeners' : 'Tap the line you hear right now'}</span>
          </span>
          {e.lyricsOffsetSource === 'you' && (
            <Btn size="sm" kind="ghost" onClick={() => void e.setLyricsOffset(null)}>
              Undo
            </Btn>
          )}
          <IconBtn icon="chevronRight" label="Half a second later" size={48} onClick={() => void e.setLyricsOffset(off + 500)} />
        </div>
      )}
      {tool === 'clip' && (
        <div className="surface mb-5 flex min-h-[48px] flex-wrap items-center gap-3 text-[17px]">
          <span className="flex-1">{!clip ? 'Tap the first and the last line to send.' : long ? 'That’s too long. 8 lines and 45 seconds at most.' : `${clip.lines.length} ${clip.lines.length === 1 ? 'line' : 'lines'}, ${clipSeconds(clip)} seconds`}</span>
          {clip && !long && (
            <>
              <Btn size="sm" kind="cream" onClick={() => (snip.key === 'preview' && snip.playing ? stopSnippet() : void playSnippet('preview', t, clip.startMs, clip.endMs).catch((err) => e.notify(err.message)))}>
                {snip.key === 'preview' && snip.playing ? 'Stop' : 'Listen'}
              </Btn>
              <Btn size="sm" onClick={() => (stopSnippet(), nav.sendToFriend({ kind: 'clip', track: t, clip }))}>
                Send
              </Btn>
            </>
          )}
        </div>
      )}
      {tool === 'meaning' && <Meaning key={`${t.id}${ask}`} track={t} lines={plain} line={ask} back={() => setAsk(null)} />}
      <div ref={box}>
        {plain.map((s, i) => {
          const text = (e.showRomanization && e.romanizedLines[i]) || s;
          const rest = timed && (!text || /^[♪♫\s.]*$/.test(text));
          const on = timed && i === at;
          const picked = tool === 'clip' && sel && i >= sel[0] && i <= sel[1];
          return (
            <button key={i} data-line={i} onClick={() => tap(i)} className="block w-full py-1.5 text-left transition-opacity duration-300" style={{ opacity: picked || on || !timed ? 1 : tool === 'none' ? 0.42 : 0.62 }}>
              <span className={cx('words hk inline-block text-[25px] !leading-[1.16]', on && !rest && 'sung', picked && 'underline decoration-[3px] underline-offset-[6px]')}>{rest ? '♪' : text || '\u00a0'}</span>
              {e.showTranslation && e.translatedLines[i] && <span className="block text-[17px] ink2">{e.translatedLines[i]}</span>}
            </button>
          );
        })}
      </div>
    </div>
  );
}
function Meaning({ track, lines, line, back }: { track: Track; lines: string[]; line: number | null; back: () => void }) {
  const [a, setA] = useState<MeaningAbout | null>(null);
  const [b, setB] = useState<MeaningLine | null>(null);
  const [error, setError] = useState('');
  useEffect(() => {
    let live = true;
    const bad = (err: unknown) => live && setError(aiError(err));
    if (line === null) ai.about(track, lines.filter(Boolean).slice(0, 120)).then((r) => live && setA(r)).catch(bad);
    else ai.lineMeaning(track, lines.slice(0, 120), Math.min(line, 119)).then((r) => live && setB(r)).catch(bad);
    return () => {
      live = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  return (
    <div className="surface mb-5 text-[16.5px] leading-[1.45]">
      {error ? (
        <p className="m-0 ink2">{error}</p>
      ) : line === null ? (
        a ? (
          <>
            <p className="m-0">{a.about}</p>
            <p className="m-0 mt-1 text-[15px] ink2">{[a.mood, ...(a.themes || [])].filter(Boolean).join(', ')}. Tap a line to ask about it.</p>
          </>
        ) : (
          <Spinner size={26} />
        )
      ) : (
        <>
          <p className="hk m-0 mb-1 text-[21px]">{lines[line]}</p>
          {b ? (
            <>
              <p className="m-0">{b.meaning}</p>
              {(b.words || []).map((w) => (
                <p key={w.word} className="m-0 mt-1 text-[17px]">
                  <b>{w.word}</b> <span className="ink2">{w.meaning}</span>
                </p>
              ))}
            </>
          ) : (
            <Spinner size={26} />
          )}
          <button className="mt-2 text-[16.5px] ink2 underline underline-offset-4" onClick={back}>
            Back to the whole song
          </button>
        </>
      )}
    </div>
  );
}

// ------------------------------------------------------------------ ask for anything (Ctrl K)
interface Hit {
  key: string;
  title: string;
  sub?: string;
  art?: React.ReactNode;
  loud?: boolean;
  run: () => void | Promise<void>;
}
const TRY = ['play Kesariya and slow it down', 'sleep in 20 minutes', 'a mix for a rainy evening', 'open my year'];
export function AskBar({ open, onClose }: { open: boolean; onClose: () => void }) {
  const e = useEng();
  const nav = useNav();
  const run = useRunner();
  const [q, setQ] = useState('');
  const [found, setFound] = useState<SearchResultBundle | null>(null);
  const [busy, setBusy] = useState('');
  const [sel, setSel] = useState(0);
  const input = useRef<HTMLInputElement>(null);
  const text = q.trim();
  const acts = useMemo(() => parseCommand(text), [text]);
  useEffect(() => {
    if (!open) return;
    setQ('');
    setFound(null);
    setSel(0);
    setBusy('');
    requestAnimationFrame(() => input.current?.focus());
  }, [open]);
  useEffect(() => {
    setSel(0);
    if (!open || text.length < 2 || acts.length) return setFound(null);
    let live = true;
    const t = setTimeout(() => void bridge().music.search(text, 'SONGS').then((r) => live && setFound(r)).catch(() => {}), 220);
    return () => {
      live = false;
      clearTimeout(t);
    };
  }, [text, open, acts.length]);
  if (!open) return null;
  const done = async (label: string, job: () => unknown, quiet = false) => {
    setBusy(label);
    try {
      await job();
      if (!quiet) e.notify(label);
      onClose();
    } catch (err) {
      setBusy('');
      e.notify(aiError(err));
    }
  };
  const quiet = ['open', 'lyrics', 'queue', 'poster', 'meaning', 'sleep', 'automix', 'playlist', 'mixOrder', 'addTo'];
  const hits: Hit[] = [];
  if (acts.length) hits.push({ key: 'do', loud: true, title: acts.map(say).join(', then '), run: () => done(acts.map(say).join(', '), () => run(acts), acts.every((a) => quiet.includes(a.do))) });
  else if (text) {
    const vibe = soundsLikeAVibe(text);
    const mix: Hit = { key: 'mix', loud: vibe, title: `Make a mix of ${text}`, sub: 'Groove AI picks 20 songs', run: () => done('Making your mix', () => run([{ do: 'vibe', prompt: text }]), true) };
    if (vibe && e.aiOn) hits.push(mix);
    const low = text.toLowerCase();
    for (const p of (e.vault?.playlists || []).filter((x) => x.name.toLowerCase().includes(low)).slice(0, 3)) hits.push({ key: p.id, title: p.name, sub: `Your playlist, ${p.tracks.length} songs`, art: <PlaylistThumb p={p} className="h-[44px] w-[44px]" radius={11} />, run: () => (onClose(), nav.go({ name: 'detail', view: { kind: 'playlist', id: p.id } })) });
    const own = (e.vault?.likedTracks || []).filter((t) => `${t.title} ${t.artist}`.toLowerCase().includes(low)).slice(0, 2);
    const songs = [...own, ...(found?.songs || [])].filter((t, i, l) => l.findIndex((x) => x.id === t.id) === i).slice(0, 7);
    for (const t of songs) hits.push({ key: t.id, title: splitTitle(t.title)[0], sub: t.artist, art: <Art url={t.artworkUrl} seed={t.id} className="h-[44px] w-[44px]" radius={11} />, run: () => done('Playing', () => e.play(t, songs as Track[], 'USER', `Search, ${text}`), true) });
    if (!vibe && e.aiOn && text.length > 5) hits.push(mix);
    hits.push({ key: 'all', title: `See everything for ${text}`, run: () => (onClose(), nav.go({ name: 'explore', q: text, focus: Date.now() })) });
  }
  const at = Math.min(sel, Math.max(0, hits.length - 1));
  return (
    <div role="dialog" aria-label="Ask Groove" data-ask className="no-drag fixed inset-0 z-[85] overflow-hidden" style={{ background: 'var(--scrim)', animation: 'fadeIn .2s both' }} onMouseDown={(ev) => ev.target === ev.currentTarget && onClose()}>
      <Card level="40px" className="solid sheet-up mx-auto mt-[9vh] w-[calc(100%-28px)] max-w-[680px] p-4">
        <div>
          <input
            ref={input}
            value={q}
            disabled={!!busy}
            aria-label="Ask or search for anything"
            placeholder="Ask for anything"
            className="field h-[52px] w-full px-4 text-[18px] font-medium outline-none"
            autoComplete="off"
            spellCheck={false}
            onChange={(ev) => setQ(ev.target.value)}
            onKeyDown={(ev) => {
              if (ev.key === 'Escape') onClose();
              else if (ev.key === 'ArrowDown') ev.preventDefault(), setSel(Math.min(hits.length - 1, at + 1));
              else if (ev.key === 'ArrowUp') ev.preventDefault(), setSel(Math.max(0, at - 1));
              else if (ev.key === 'Enter') void hits[at]?.run();
            }}
          />
          {busy ? (
            <p className="m-0 mt-5 flex items-center gap-3 px-2 text-[17px]">
              <Spinner size={26} /> {busy}
            </p>
          ) : (
            <div className="scroll mt-2.5 max-h-[62vh]" role="listbox">
              {hits.map((h, i) => (
                <button key={h.key} role="option" aria-selected={i === at} onMouseMove={() => setSel(i)} onClick={() => void h.run()} className="surface flex w-full items-center gap-3.5 rounded-[13px] px-2.5 py-2 text-left" style={{ ['--i' as string]: Math.min(i, 8), background: i === at ? 'var(--hush)' : undefined }}>
                  {h.art}
                  <span className="min-w-0 flex-1">
                    <span className={cx('block', h.loud ? 'text-[18px] font-semibold' : 'truncate1 text-[16.5px] font-semibold')}>{h.title}</span>
                    {h.sub && <span className="block truncate1 text-[14px] ink2">{h.sub}</span>}
                  </span>
                </button>
              ))}
              {!text &&
                TRY.map((x, i) => (
                  <button key={x} className="surface press block px-2.5 py-2 text-left text-[16.5px] ink2 hover:text-[var(--ink)]" style={{ ['--i' as string]: i }} onClick={() => (setQ(x), input.current?.focus())}>
                    {x}
                  </button>
                ))}
            </div>
          )}
        </div>
      </Card>
    </div>
  );
}
