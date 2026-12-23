import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { SearchResultBundle, Track } from '../../electron/types';
import { ai, aiError, resolveSongs } from '../engine/ai';
import { parseCommand, soundsLikeAVibe, type Action, type Page } from '../engine/command';
import { frame } from '../engine/frame';
import { mapSong, songMapNow } from '../engine/songMap';
import { bridge, useEng } from '../engine/useEngine';
import { mixOrder } from '../audio/mixPlan';
import { ACOUSTIC_MACROS } from '../../electron/headphoneCurves';
import { Icon, type IconName } from './icons';
import { Art, cx, Spinner } from './kit';
import { useNav, type Route } from './nav';
import { PlaylistThumb } from './tracks';

/*
 * Ask: one box for everything (Ctrl K). It shows what it understood before you press Enter, runs several
 * requests in order, and is a plain search when that's what you typed.
 */
const PAGE: Record<Page, Route> = {
  home: { name: 'home' },
  explore: { name: 'explore' },
  hooks: { name: 'hooks' },
  library: { name: 'library' },
  liked: { name: 'library', filter: 'liked' },
  downloads: { name: 'library', filter: 'downloads' },
  local: { name: 'library', filter: 'local' },
  sound: { name: 'sound' },
  settings: { name: 'settings' },
  stats: { name: 'stats' },
  messages: { name: 'messages' },
  friends: { name: 'friends' },
  community: { name: 'community' },
  chat: { name: 'chat' },
  jam: { name: 'together', tab: 'jam' },
  blend: { name: 'together', tab: 'blend' },
  import: { name: 'import' },
};
const time = (ms: number) => `${Math.floor(ms / 60000)}:${String(Math.floor((ms % 60000) / 1000)).padStart(2, '0')}`;
const cap = (s: string) => s.replace(/(^|\s)\S/g, (c) => c.toUpperCase());

/** A request in plain words, shown before it runs. */
export function say(a: Action): string {
  switch (a.do) {
    case 'play':
      if (!a.q) return 'Play more like this';
      return a.how === 'now' ? `Play “${a.q}”` : a.how === 'next' ? `Play “${a.q}” next` : a.how === 'queue' ? `Add “${a.q}” to the queue` : `Start “${a.q}” radio`;
    case 'seek':
      return a.to !== undefined ? `Go to ${time(a.to)}` : `${a.by! < 0 ? 'Back' : 'Forward'} ${Math.abs(a.by!) / 1000} s`;
    case 'volume':
      return a.to !== undefined ? (a.to < 0 ? 'Turn the sound back on' : a.to === 0 ? 'Mute' : `Volume ${Math.round(a.to * 100)}%`) : a.by! > 0 ? 'Louder' : 'Quieter';
    case 'speed':
      return `Play at ${a.rate}×`;
    case 'mood':
      return a.id === 'slowed' ? 'Slowed + reverb' : a.id === 'nightcore' ? 'Nightcore' : 'Back to normal';
    case 'sleep':
      return a.off ? 'Turn the sleep timer off' : a.end ? 'Stop after this song' : `Stop in ${a.min} min`;
    case 'fx':
      return { loudness: 'Even loudness', vocal: a.on ? 'Take the vocals down' : 'Bring the vocals back', orbit: 'Spatial orbit', bass: a.on ? 'More bass' : 'Less bass' }[a.key] + (a.key === 'vocal' || a.key === 'bass' ? '' : a.on ? ' on' : ' off');
    case 'shuffle':
    case 'automix':
      return `${cap(a.do)} ${a.on ? 'on' : 'off'}`;
    case 'repeat':
      return a.on ? (a.one ? 'Repeat this song' : 'Repeat the queue') : 'Repeat off';
    case 'playlist':
      return `New playlist “${cap(a.name)}”${a.withCurrent ? ' with this song' : ''}`;
    case 'addTo':
      return `Add this song to “${a.name}”`;
    case 'open':
      return `Open ${a.page === 'chat' ? 'Groove AI' : a.page === 'liked' ? 'Liked songs' : cap(a.page)}`;
    case 'theme':
      return a.to === 'dark' ? 'Dark' : 'Light';
    case 'vibe':
      return `Make a mix: ${a.prompt}`;
    default:
      return { pause: 'Pause', resume: 'Play', next: 'Next song', prev: 'Previous song', restart: 'From the start', hook: 'Jump to the best part', like: 'Like this song', dislike: 'Never play this again', download: 'Download this song', lyrics: 'Show the lyrics', queue: 'Show what’s next', video: 'Play the video', poster: 'Make a lyric poster', meaning: 'What this song means', mixOrder: 'Order the queue so it mixes' }[a.do];
  }
}

export function useRunner() {
  const e = useEng();
  const nav = useNav();
  const ref = useRef({ e, nav });
  ref.current = { e, nav };
  return useCallback(async (list: Action[]) => {
    const wait = (ms = 60) => new Promise((r) => setTimeout(r, ms));
    for (const a of list) {
      const { e, nav } = ref.current;
      const t = e.currentTrack;
      const fx = e.vault!.settings.audioFx;
      switch (a.do) {
        case 'play': {
          if (!a.q) {
            if (t) await e.radio(t);
            break;
          }
          const q = a.q.toLowerCase();
          const pl = a.how === 'now' && e.vault!.playlists.find((p) => p.name.toLowerCase() === q.replace(/^my /, '').replace(/ playlist$/, ''));
          if (pl && pl.tracks.length) {
            e.playAll(pl.tracks, false, pl.name);
            await wait(400);
            break;
          }
          const r = await bridge().music.search(a.q, 'SONGS');
          const hit = r.songs[0];
          if (!hit) {
            e.notify(`Couldn’t find “${a.q}”`);
            break;
          }
          if (a.how === 'now') await e.play(hit, [hit], 'USER', 'You asked');
          else if (a.how === 'next') e.playNext(hit);
          else if (a.how === 'queue') e.addToQueue(hit);
          else await e.radio(hit);
          await wait();
          break;
        }
        case 'pause':
          if (e.isPlaying) await e.togglePlay();
          break;
        case 'resume':
          if (!e.isPlaying) await e.togglePlay();
          break;
        case 'next':
          e.next();
          break;
        case 'prev':
          e.prev();
          break;
        case 'restart':
          e.seek(0);
          break;
        case 'seek':
          e.seek(Math.max(0, Math.min((e.durationMs || 1) - 500, a.to ?? frame.positionMs + a.by!)));
          break;
        case 'hook': {
          if (!t) break;
          const h = await bridge().music.heatmapHook(t.id, e.durationMs || t.durationMs).catch(() => null);
          e.seek(h?.startMs ?? (e.durationMs || t.durationMs) * 0.33);
          if (!e.isPlaying) await e.togglePlay();
          break;
        }
        case 'volume':
          e.setVolume(a.to ?? Math.max(0, e.volume + a.by!));
          break;
        case 'speed':
          e.updateFx({ ...fx, eqEnabled: true, playbackSpeed: a.rate });
          break;
        case 'mood': {
          const m = ACOUSTIC_MACROS.find((x) => (a.id === 'slowed' ? x.speed < 1 : x.speed > 1));
          if (a.id === 'normal' || !m) e.updateFx({ ...fx, playbackSpeed: 1, playbackPitch: 1, reverbPreset: 'NONE', tenBandEq: new Array(10).fill(0), eqPreset: 'FLAT', spatialOrbitEnabled: false, vocalReduceEnabled: false });
          else e.updateFx({ ...fx, eqEnabled: true, playbackSpeed: m.speed, playbackPitch: m.pitch, reverbPreset: m.reverb, bassBoostPercent: m.bass, tenBandEq: [...m.bands], eqPreset: 'CUSTOM', matchedHeadphoneName: null });
          break;
        }
        case 'fx':
          e.updateFx({
            ...fx,
            ...(a.on ? { eqEnabled: true } : {}),
            ...(a.key === 'loudness' ? { loudnessNormalize: a.on } : a.key === 'vocal' ? { vocalReduceEnabled: a.on } : a.key === 'orbit' ? { spatialOrbitEnabled: a.on } : { bassBoostPercent: a.on ? Math.min(100, fx.bassBoostPercent + 30) : Math.max(0, fx.bassBoostPercent - 30) }),
          });
          break;
        case 'sleep':
          e.setSleep(a.off ? null : a.end ? 'end' : a.min!);
          break;
        case 'shuffle':
          if (e.shuffleEnabled !== a.on) e.toggleShuffle();
          break;
        case 'repeat': {
          const want = !a.on ? 'OFF' : a.one ? 'ONE' : 'ALL';
          const order = ['OFF', 'ALL', 'ONE'];
          for (let i = order.indexOf(e.repeatMode); order[i % 3] !== want; i++) e.cycleRepeat();
          break;
        }
        case 'automix':
          e.setAutomix(a.on);
          e.notify(a.on ? 'Automix on: songs hand over on the beat' : 'Automix off');
          break;
        case 'mixOrder': {
          const up = e.queue.slice(e.currentIndex + 1);
          if (up.length < 3) {
            e.notify('Queue a few more songs first');
            break;
          }
          e.notify(`Listening to ${Math.min(30, up.length)} songs…`);
          await Promise.all(up.slice(0, 30).map((x) => mapSong(x)));
          ref.current.e.replaceUpcoming(mixOrder(up, (x) => songMapNow(x.id), t ? songMapNow(t.id) : null));
          ref.current.e.notify('Queue ordered by tempo and key');
          break;
        }
        case 'like':
          if (t && !e.likedSet.has(t.id)) await e.like(t);
          break;
        case 'dislike':
          if (t) await e.dislike(t);
          break;
        case 'download':
          if (t && !e.dlSet.has(t.id)) await e.download(t);
          break;
        case 'lyrics':
        case 'meaning':
          nav.openPlayer('lyrics');
          break;
        case 'queue':
          nav.openPlayer('queue');
          break;
        case 'video':
          nav.openPlayer();
          await e.setVideoMode(true);
          break;
        case 'poster':
          nav.openPoster();
          break;
        case 'playlist':
          await e.createPlaylist(cap(a.name), undefined, a.withCurrent && t ? t : undefined);
          e.notify(`Created “${cap(a.name)}”`);
          break;
        case 'addTo': {
          const n = a.name.toLowerCase();
          const p = e.vault!.playlists.find((x) => x.isEditable && x.name.toLowerCase() === n) || e.vault!.playlists.find((x) => x.isEditable && x.name.toLowerCase().includes(n));
          if (!t) e.notify('Play a song first');
          else if (!p) e.notify(`No playlist called “${a.name}”`);
          else await e.addToPlaylist(p.id, t);
          break;
        }
        case 'open':
          nav.go(PAGE[a.page]);
          break;
        case 'theme':
          e.setVault(await bridge().vault.updateSettings({ themePack: a.to === 'dark' ? 'MONOCHROME_INK' : 'DYNAMIC_ALBUM' }));
          break;
        case 'vibe': {
          const r = await ai.describe(a.prompt, null, 20);
          const tracks = await resolveSongs(r.songs);
          if (!tracks.length) throw new Error('Couldn’t find songs for that. Try other words.');
          e.playAll(tracks, false, r.title);
          await wait(400);
          break;
        }
      }
      await wait();
    }
  }, []);
}

interface Row {
  key: string;
  title: string;
  sub?: string;
  icon?: IconName;
  art?: React.ReactNode;
  run: () => void | Promise<unknown>;
  loud?: boolean;
}

const TRY = ['skip to the best part', 'slow it down and sleep in 20 minutes', 'something for a rainy evening', 'agla gaana'];

export function AskBar({ open, onClose }: { open: boolean; onClose: () => void }) {
  const e = useEng();
  const nav = useNav();
  const run = useRunner();
  const [q, setQ] = useState('');
  const [found, setFound] = useState<SearchResultBundle | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [sel, setSel] = useState(0);
  const input = useRef<HTMLInputElement>(null);
  const line = useRef<SVGPathElement>(null);
  const pluck = useRef({ y: 0, v: 0 });
  const text = q.trim();
  const acts = useMemo(() => parseCommand(text), [text]);

  useEffect(() => {
    if (!open) return;
    setQ('');
    setFound(null);
    setSel(0);
    setBusy(null);
    requestAnimationFrame(() => input.current?.focus());
  }, [open]);
  // Songs for what's typed, unless it's clearly a request.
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
  // The line under the words is a string: each key plucks it.
  useEffect(() => {
    if (!open) return;
    let raf = 0;
    const tick = () => {
      const p = pluck.current;
      p.v = (p.v - p.y * 0.22) * 0.9;
      p.y += p.v;
      line.current?.setAttribute('d', `M0 12 Q 250 ${12 + p.y} 500 12 T 1000 12`);
      raf = requestAnimationFrame(tick);
    };
    raf = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(raf);
  }, [open]);

  const done = async (label: string, job: () => void | Promise<unknown>, quiet = false) => {
    setBusy(label);
    try {
      await job();
      if (!quiet) e.notify(label);
      onClose();
    } catch (err) {
      setBusy(null);
      e.notify(aiError(err));
    }
  };

  const rows: Row[] = [];
  if (acts.length) rows.push({ key: 'cmd', title: acts.map(say).join(', then '), loud: true, icon: 'bolt', run: () => done(acts.map(say).join(' · '), () => run(acts), acts.every((a) => ['open', 'lyrics', 'queue', 'poster', 'meaning', 'sleep', 'automix', 'playlist', 'mixOrder', 'addTo'].includes(a.do))) });
  if (text && !acts.length) {
    const vibe = soundsLikeAVibe(text);
    const mix: Row = { key: 'vibe', title: `Make a mix: ${text}`, sub: 'Groove AI picks 20 songs', icon: 'sparkle', loud: vibe, run: () => done('Making your mix', () => run([{ do: 'vibe', prompt: text }]), true) };
    if (vibe && e.aiOn) rows.push(mix);
    const low = text.toLowerCase();
    for (const p of (e.vault?.playlists || []).filter((x) => x.name.toLowerCase().includes(low)).slice(0, 3))
      rows.push({ key: p.id, title: p.name, sub: `Playlist · ${p.tracks.length} songs`, art: <PlaylistThumb p={p} className="h-11 w-11" radius={11} />, run: () => (onClose(), nav.go({ name: 'detail', view: { kind: 'playlist', id: p.id } })) });
    const own = (e.vault?.likedTracks || []).filter((t) => `${t.title} ${t.artist}`.toLowerCase().includes(low)).slice(0, 2);
    const songs = [...own, ...(found?.songs || [])].filter((t, i, l) => l.findIndex((x) => x.id === t.id) === i).slice(0, 7);
    for (const t of songs)
      rows.push({ key: t.id, title: t.title, sub: t.artist, art: <Art url={t.artworkUrl} seed={t.id} className="h-11 w-11" radius={11} />, run: () => done(`Playing ${t.title}`, () => e.play(t, songs as Track[], 'USER', `“${text}”`), true) });
    if (!vibe && e.aiOn && text.length > 5) rows.push(mix);
    rows.push({ key: 'all', title: `All results for “${text}”`, icon: 'search', run: () => (onClose(), nav.go({ name: 'explore', q: text, focus: Date.now() })) });
  }
  const at = Math.min(sel, Math.max(0, rows.length - 1));

  if (!open) return null;
  return (
    <div className="no-drag fixed inset-0 z-[85] flex items-start justify-center px-6 fade-in" style={{ background: 'color-mix(in srgb, var(--ground) 62%, transparent)', backdropFilter: 'blur(16px)' }} onMouseDown={onClose} role="dialog" aria-label="Ask Groove" data-ask>
      <div className="ask-in bar-solid mt-[12vh] w-[min(720px,100%)] overflow-hidden rounded-[26px] p-3" onMouseDown={(ev) => ev.stopPropagation()}>
        <div className="well relative flex h-[68px] items-center gap-4 rounded-[18px] px-5">
          <Icon name={acts.length ? 'bolt' : 'search'} size={24} className={acts.length ? 'bronze-ink' : 'ink2'} />
          <input
            ref={input}
            value={q}
            disabled={!!busy}
            aria-label="Ask or search for anything"
            placeholder="Ask or search for anything"
            className="hk min-w-0 flex-1 bg-transparent"
            style={{ letterSpacing: '-0.025em', fontSize: q.length > 44 ? 18 : q.length > 32 ? 21 : 24, transition: 'font-size .18s' }}
            onChange={(ev) => {
              setQ(ev.target.value);
              pluck.current.v += (Math.random() > 0.5 ? 1 : -1) * 4.5;
            }}
            onKeyDown={(ev) => {
              if (ev.key === 'Escape') onClose();
              else if (ev.key === 'ArrowDown') (ev.preventDefault(), setSel(Math.min(rows.length - 1, at + 1)));
              else if (ev.key === 'ArrowUp') (ev.preventDefault(), setSel(Math.max(0, at - 1)));
              else if (ev.key === 'Enter') void rows[at]?.run();
            }}
          />
          <kbd className="mono cream rounded-md px-2 py-1 ink2">Esc</kbd>
          {/* The rim of the well is a string: every key you press plucks it. */}
          <svg viewBox="0 0 1000 24" preserveAspectRatio="none" className="pointer-events-none absolute inset-x-5 -bottom-[11px] h-6" style={{ width: 'calc(100% - 40px)' }} aria-hidden>
            <path ref={line} d="M0 12 H1000" fill="none" stroke="var(--bronze-ink)" strokeWidth="1.75" vectorEffect="non-scaling-stroke" opacity={text ? 1 : 0.35} />
          </svg>
        </div>
        {busy ? (
          <div className="flex h-[88px] items-center gap-4 px-5 text-[17px] font-bold">
            <Spinner size={24} className="bronze-ink" />
            {busy}
          </div>
        ) : rows.length ? (
          <div className="scroll mt-2 max-h-[52vh]" role="listbox">
            {rows.map((r, i) => (
              <button
                key={r.key}
                role="option"
                aria-selected={i === at}
                onMouseMove={() => setSel(i)}
                onClick={() => void r.run()}
                className={cx('flex w-full items-center gap-3.5 rounded-[16px] px-3 text-left', r.loud ? 'min-h-[66px] py-2' : 'h-[60px]', i === at && (r.loud ? 'mocha' : 'cream'))}
              >
                {r.art || (
                  <span className={cx('grid h-11 w-11 flex-none place-items-center rounded-[12px]', r.loud ? 'bronze' : 'well ink2')}>
                    <Icon name={r.icon || 'search'} size={r.loud ? 21 : 18} />
                  </span>
                )}
                <span className="min-w-0 flex-1">
                  <span className={cx('block font-bold', r.loud ? 'text-[17px] leading-tight' : 'truncate1 text-[15px]')}>{r.title}</span>
                  {r.sub && <span className="block truncate1 text-[13px]" style={{ opacity: 0.68 }}>{r.sub}</span>}
                </span>
                {i === at && <span className="mono pr-1" style={{ opacity: 0.6 }}>Enter</span>}
              </button>
            ))}
          </div>
        ) : (
          <div className="flex flex-wrap gap-2 px-2 pb-2 pt-5">
            {TRY.map((x) => (
              <button key={x} className="cream press ink h-9 rounded-full px-4 text-[13.5px] font-bold" onClick={() => (setQ(x), input.current?.focus())}>
                {x}
              </button>
            ))}
          </div>
        )}
      </div>
    </div>
  );
}
