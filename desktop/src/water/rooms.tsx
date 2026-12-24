import React, { useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import type { AudioFxSettings, Track, WrappedStats } from '../../electron/types';
import { ACOUSTIC_MACROS } from '../../electron/headphoneCurves';
import { ai, aiError, chat, chatTrack, resolveSongs, useAiQuota, type ChatMessage, type DiaryResult } from '../engine/ai';
import { paletteFor } from '../engine/palette';
import { bridge, useEng } from '../engine/useEngine';
import { coverFor, lyricLinesFor, saveAiPlaylist } from '../ui/ai';
import { CountUp } from '../ui/effects';
import { Icon } from '../ui/icons';
import { Art, Avatar, Confirm, cx, Empty, fmtTime, IconBtn, splitTitle, SwitchRow } from '../ui/kit';
import { useNav } from '../ui/nav';
import { Card, Glass } from './card';
import { Btn, Field, PlayDrop, Segmented, Slider, Spinner, Waterline } from './parts';
import { H, Rows, Title, TONES } from './pages';
import { Row } from './rows';
import { BlendPage } from './blend';
import { JamPage } from './jam';
import { MoodMix } from './mood';

// ------------------------------------------------------------------ sound
const FLAT = new Array(10).fill(0);
const activeMacro = (fx: AudioFxSettings) => ACOUSTIC_MACROS.find((m) => Math.abs(fx.playbackSpeed - m.speed) < 0.01 && fx.reverbPreset === m.reverb) || null;

/** One of the two sounds you can put a song in: a card that fills up when it's on. */
function Mode({ title, note, on, onClick, tone }: { title: string; note: string; on: boolean; onClick: () => void; tone: string }) {
  return (
    <Card as="button" aria-pressed={on} onClick={onClick} tone={tone} level={on ? '88%' : '26%'} className={cx('flex min-h-[124px] flex-1 basis-[200px] flex-col p-4 text-left', on && 'chosen')}>
      <span className="flex items-center gap-2 text-[18px] font-semibold">
        <span className="flex-1">{title}</span>
        {on && <Icon name="check" size={20} />}
      </span>
      <span className="mt-auto pt-3 text-[14.5px] leading-[1.35] ink2">{note}</span>
    </Card>
  );
}
/** A glass of it. Pull the level up or down. */
function Level({ label, show, value, rest, onChange }: { label: string; show: string; value: number; rest: number; onChange: (v: number) => void }) {
  const ref = useRef<HTMLDivElement>(null);
  const [local, setLocal] = useState<number | null>(null);
  const v = Math.max(0, Math.min(1, local ?? value));
  const at = (y: number) => {
    const b = ref.current!.getBoundingClientRect();
    const k = Math.max(0, Math.min(1, 1 - (y - b.top - b.height * 0.04) / (b.height * 0.92)));
    // It rests where the song sounds as it was made.
    return Math.abs(k - rest) < 0.035 ? rest : k;
  };
  return (
    <div className="flex min-w-0 flex-1 flex-col items-center">
      <div
        ref={ref}
        role="slider"
        tabIndex={0}
        aria-label={label}
        aria-valuetext={show}
        aria-valuenow={Math.round(v * 100)}
        className="w-full max-w-[84px] cursor-ns-resize touch-none rounded-[16px]"
        onPointerDown={(ev) => (ev.currentTarget.setPointerCapture(ev.pointerId), setLocal(at(ev.clientY)))}
        onPointerMove={(ev) => local !== null && setLocal(at(ev.clientY))}
        onPointerUp={() => local !== null && (onChange(local), setLocal(null))}
        onPointerCancel={() => setLocal(null)}
        onDoubleClick={() => onChange(rest)}
        onKeyDown={(ev) => {
          const d = ev.key === 'ArrowUp' || ev.key === 'ArrowRight' ? 0.05 : ev.key === 'ArrowDown' || ev.key === 'ArrowLeft' ? -0.05 : 0;
          if (d) ev.preventDefault(), onChange(Math.max(0, Math.min(1, v + d)));
        }}
      >
        <Glass k={v} className={cx('h-[clamp(140px,22vh,200px)]', local !== null && 'held')} />
      </div>
      <b className="mt-2.5 text-[18px] font-semibold tnum">{show}</b>
      <span className="text-[14px] ink2">{label}</span>
    </div>
  );
}

export function SoundPage() {
  const e = useEng();
  const fx = e.vault!.settings.audioFx;
  const set = (patch: Partial<AudioFxSettings>) => e.updateFx({ ...fx, ...patch });
  const t = e.currentTrack;
  const mem = t ? e.vault!.trackMemories?.[t.id] : undefined;
  const on = fx.eqEnabled ? activeMacro(fx) : null;
  // Left over from versions that had an equaliser: put them back to flat.
  useEffect(() => {
    if (activeMacro(fx)) return;
    if (fx.tenBandEq.some((b) => b !== 0) || fx.matchedHeadphoneName || fx.reverbPreset !== 'NONE' || (fx.eqPreset !== 'FLAT' && fx.eqPreset !== 'CUSTOM')) set({ tenBandEq: [...FLAT], eqPreset: 'FLAT', matchedHeadphoneName: null, reverbPreset: 'NONE' });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  const turn = (patch: Partial<AudioFxSettings>) => set({ ...patch, ...(Object.values(patch).some((v) => v === true) ? { eqEnabled: true } : {}) });
  const pitch = 12 * Math.log2(fx.playbackPitch ?? 1);
  const plain = { playbackSpeed: 1, playbackPitch: 1, reverbPreset: 'NONE' as const, tenBandEq: [...FLAT], eqPreset: 'FLAT' as const };
  /** Off means as the song was made, speed included. On brings back what you had. */
  const effects = (v: boolean) => {
    if (!v) {
      localStorage.setItem('groove.tempo', JSON.stringify([fx.playbackSpeed, fx.playbackPitch ?? 1]));
      return set({ eqEnabled: false, playbackSpeed: 1, playbackPitch: 1 });
    }
    const [speed, tone] = (() => {
      try {
        return (JSON.parse(localStorage.getItem('groove.tempo') || '') as number[]) || [1, 1];
      } catch {
        return [1, 1];
      }
    })();
    set({ eqEnabled: true, playbackSpeed: speed || 1, playbackPitch: tone || 1 });
  };
  return (
    <div>
      <Title note={on ? undefined : t ? `${splitTitle(t.title)[0]}, as it was made` : undefined}>Sound</Title>
      <Card level="50%" className="mb-3 px-4 py-1">
        <SwitchRow title="Effects" note="Turn everything on this page on or off" checked={fx.eqEnabled} onChange={effects} />
      </Card>
      <div className="grid gap-3 lg:grid-cols-2">
        <div className="flex flex-col gap-3">
          <div className="flex flex-wrap gap-3">
            {ACOUSTIC_MACROS.map((m) => {
              const is = on?.id === m.id;
              const slow = m.speed < 1;
              return <Mode key={m.id} on={is} tone={slow ? '236 158 62' : '116 146 246'} title={slow ? 'Slowed and reverb' : 'Nightcore'} note={slow ? 'Thick as honey, in a big hall' : 'Faster, higher and brighter'} onClick={() => (is ? set(plain) : set({ eqEnabled: true, playbackSpeed: m.speed, playbackPitch: m.pitch, reverbPreset: m.reverb, bassBoostPercent: m.bass, tenBandEq: [...m.bands], eqPreset: 'CUSTOM', matchedHeadphoneName: null }))} />;
            })}
          </div>
          <Card dry className="flex flex-1 items-center gap-3 px-4 py-5">
            <Level label="Bass" show={`${Math.round(fx.bassBoostPercent)}%`} value={fx.bassBoostPercent / 100} rest={0} onChange={(v) => set({ eqEnabled: true, bassBoostPercent: Math.round(v * 100) })} />
            <Level label="Width" show={`${Math.round(fx.stereoWidth * 100)}%`} value={(fx.stereoWidth - 0.5) / 1.3} rest={0.5 / 1.3} onChange={(v) => set({ eqEnabled: true, stereoWidth: Math.round((0.5 + v * 1.3) * 100) / 100 })} />
            <Level label="Speed" show={`${fx.playbackSpeed.toFixed(2)}×`} value={(fx.playbackSpeed - 0.5) / 1.5} rest={0.5 / 1.5} onChange={(v) => set({ eqEnabled: true, playbackSpeed: Math.round((0.5 + v * 1.5) * 20) / 20 })} />
            <Level label="Pitch" show={`${pitch > 0.4 ? '+' : ''}${pitch.toFixed(0)}`} value={((fx.playbackPitch ?? 1) - 0.75) / 0.75} rest={0.25 / 0.75} onChange={(v) => set({ eqEnabled: true, playbackPitch: Math.round((0.75 + v * 0.75) * 100) / 100 })} />
          </Card>
        </div>
        <div>
          <Card level="58px" className="group px-4 py-1">
            <SwitchRow title="Same loudness for every song" checked={fx.eqEnabled && fx.loudnessNormalize} onChange={(v) => turn({ loudnessNormalize: v })} />
            <SwitchRow title="Quieter singer" note="Pulls the voice back so you can sing" checked={fx.eqEnabled && fx.vocalReduceEnabled} onChange={(v) => turn({ vocalReduceEnabled: v })} />
            <SwitchRow title="Sound that circles you" note="Best with headphones" checked={fx.eqEnabled && fx.spatialOrbitEnabled} onChange={(v) => turn({ spatialOrbitEnabled: v })} />
            {fx.eqEnabled && fx.spatialOrbitEnabled && (
              <div className="fade-in flex items-center gap-4 pb-3">
                <span className="text-[14.5px] ink2">Slow</span>
                <Slider value={fx.spatialOrbitRateHz} min={0.05} max={0.6} onChange={(v) => set({ spatialOrbitRateHz: v })} label="How fast it circles" className="flex-1" />
                <span className="text-[14.5px] ink2">Fast</span>
              </div>
            )}
          </Card>
          {t && (
            <p className="m-0 mt-3 px-1 text-[15px] ink2">
              {mem ? `${splitTitle(t.title)[0]} always plays with its own sound. ` : `Want ${splitTitle(t.title)[0]} to always sound like this? `}
              <button
                className="font-semibold text-[var(--ink)] underline underline-offset-4"
                onClick={async () => {
                  if (mem) e.setVault(await bridge().vault.deleteTrackMemory(t.id)), e.notify('This song goes back to normal next time');
                  else e.setVault(await bridge().vault.saveTrackMemory({ trackId: t.id, speed: fx.playbackSpeed, pitch: fx.playbackPitch ?? 1, eqPresetName: fx.eqPreset, updatedAt: Date.now() })), e.notify('Saved for this song');
                }}
              >
                {mem ? 'Forget it' : 'Save it'}
              </button>
            </p>
          )}
        </div>
      </div>
    </div>
  );
}

// ------------------------------------------------------------------ your week
const DAYS = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];
const LONG: Record<string, string> = { Sun: 'Sunday', Mon: 'Monday', Tue: 'Tuesday', Wed: 'Wednesday', Thu: 'Thursday', Fri: 'Friday', Sat: 'Saturday' };
/** Your week, written by Groove AI. */
export function Diary() {
  const e = useEng();
  const key = `groove.diary.${Math.floor(Date.now() / (7 * 86_400_000))}`;
  const [diary, setDiary] = useState<DiaryResult | null>(() => {
    try {
      return JSON.parse(localStorage.getItem(key) || 'null');
    } catch {
      return null;
    }
  });
  const [busy, setBusy] = useState(false);
  if (!e.aiOn) return null;
  const week = e.vault!.listeningHistory.filter((p) => p.playedAt >= Date.now() - 7 * 86_400_000);
  if (!week.length) return null;
  const write = async () => {
    const by = new Map<string, Map<string, { id: string; title: string; artist: string; album: string | null; plays: number }>>();
    for (const p of week) {
      const day = DAYS[new Date(p.playedAt).getDay()];
      const m = by.get(day) || new Map();
      const c = m.get(p.trackId) || { id: p.trackId, title: p.title, artist: p.artist, album: p.album ?? null, plays: 0 };
      c.plays++;
      m.set(p.trackId, c);
      by.set(day, m);
    }
    const days = Array.from({ length: 7 }, (_, i) => DAYS[new Date(Date.now() - (6 - i) * 86_400_000).getDay()])
      .filter((d) => by.has(d))
      .map((d) => ({ day: d, songs: [...by.get(d)!.values()].sort((a, b) => b.plays - a.plays).slice(0, 12) }));
    setBusy(true);
    try {
      const r = await ai.diary(days);
      setDiary(r);
      localStorage.setItem(key, JSON.stringify(r));
    } catch (err) {
      e.notify(aiError(err));
    } finally {
      setBusy(false);
    }
  };
  return (
    <section>
      <H
        right={
          <Btn kind="cream" loading={busy} onClick={() => void write()}>
            {diary ? 'Write it again' : 'Write my week'}
          </Btn>
        }
      >
        {diary?.headline || 'Your week, written by Groove AI'}
      </H>
      <Card level="54px" className="p-5">
      {diary ? (
        <div className="max-w-[70ch] text-[16.5px] leading-[1.5]">
          {diary.days.map((d, i) => (
            <p key={d.day} className="surface m-0 mb-2" style={{ ['--i' as string]: i }}>
              <b>{LONG[d.day] || d.day}.</b> {d.line}
            </p>
          ))}
          {diary.closing && <p className="mb-0 mt-4 ink2">{diary.closing}</p>}
        </div>
      ) : (
        <p className="m-0 text-[16px] ink2">{week.length} plays this week, told as a short diary.</p>
      )}
      </Card>
    </section>
  );
}

export function TogetherPage({ tab = 'jam' }: { tab?: 'jam' | 'blend' }) {
  return tab === 'blend' ? <BlendPage /> : <JamPage />;
}

// ------------------------------------------------------------------ groove ai
const STARTERS = ['Something calm to study to tonight', 'Make me a gym playlist and save it', 'Songs like what I played this week', 'What does Kesariya mean?'];
export function ChatPage() {
  const e = useEng();
  const nav = useNav();
  const quota = useAiQuota();
  const [msgs, setMsgs] = useState<ChatMessage[]>([]);
  const [loading, setLoading] = useState(true);
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const [clearing, setClearing] = useState(false);
  const [live, setLive] = useState<{ shown: string; cards: 'songs' | 'playlist' | null } | null>(null);
  const [finding, setFinding] = useState<Set<string>>(() => new Set());
  const end = useRef<HTMLDivElement>(null);
  const area = useRef<HTMLTextAreaElement>(null);
  const aiOn = e.aiOn;
  useEffect(() => {
    if (!aiOn) return void setLoading(false);
    let on = true;
    chat.history().then((m) => on && setMsgs(m)).catch((err) => on && e.notify(aiError(err))).finally(() => on && setLoading(false));
    return () => {
      on = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [aiOn]);
  const first = useRef(true);
  const chunk = live ? Math.floor(live.shown.length / 50) : -1;
  useEffect(() => {
    if (loading) return;
    end.current?.scrollIntoView({ block: 'end', behavior: first.current ? 'auto' : 'smooth' });
    if (msgs.length) first.current = false;
  }, [msgs.length, busy, loading, chunk, live?.cards]);
  useLayoutEffect(() => {
    const a = area.current;
    if (!a) return;
    a.style.height = 'auto';
    a.style.height = `${Math.min(150, a.scrollHeight)}px`;
  }, [text]);

  const patch = (id: string, fn: (m: ChatMessage) => ChatMessage) => setMsgs((l) => l.map((m) => (m.id === id ? fn(m) : m)));
  const slim = (l: Track[]) => l.map((t) => ({ id: t.id, title: t.title, artist: t.artist, album: t.album, artworkUrl: t.artworkUrl, durationMs: t.durationMs }));
  /** Finds the real songs for a reply, saves its playlist if asked, and remembers both with the message. */
  const settle = async (m: ChatMessage) => {
    let tracks: Track[] = [];
    if (m.songs.length) {
      tracks = await resolveSongs(m.songs);
      patch(m.id, (x) => ({ ...x, tracks: slim(tracks) }));
    }
    let saved: string | undefined;
    if (m.playlist?.songs.length) {
      const own = await resolveSongs(m.playlist.songs);
      if (m.playlist.save && own.length) {
        const pl = await saveAiPlaylist(e, m.playlist.name, m.playlist.description, own, m.playlist.cover);
        saved = pl?.id;
        if (saved) e.notify(`${m.playlist.name} is in your library`);
      }
      if (!m.songs.length) tracks = own;
      patch(m.id, (x) => ({ ...x, tracks: x.tracks.length ? x.tracks : slim(own), playlist: x.playlist ? { ...x.playlist, savedPlaylistId: saved } : null }));
    }
    if (tracks.length || saved) void chat.attach(m.id, tracks, saved).catch(() => {});
  };
  const send = async (message = text) => {
    const clean = message.trim();
    if (!clean || busy) return;
    setText('');
    const local: ChatMessage = { id: `local_${Date.now()}`, role: 'user', text: clean, songs: [], tracks: [], playlist: null, followups: [], createdAt: Date.now(), pending: true };
    setMsgs((l) => [...l, local]);
    setBusy(true);
    setLive({ shown: '', cards: null });
    let target = '';
    let shown = '';
    let alive = true;
    // Words arrive in bursts; they surface at a steady pace. A timer, since frames pause in the background.
    const pour = window.setInterval(() => {
      const left = target.length - shown.length;
      if (!alive || left <= 0) return;
      shown = target.slice(0, shown.length + Math.min(left, Math.max(2, Math.floor(left / 20))));
      setLive((s) => s && { ...s, shown });
    }, 16);
    try {
      const r = await chat.stream(clean, {
        onText: (t) => (target += t),
        onCards: (kind) => setLive((s) => s && { ...s, cards: kind }),
        onReset: () => {
          target = shown = '';
          setLive({ shown: '', cards: null });
        },
      });
      if (!target) target = r.message.text;
      const until = Date.now() + 2500;
      while (shown.length < target.length && Date.now() < until) await new Promise((res) => setTimeout(res, 16));
      setMsgs((l) => [...l.filter((m) => m.id !== local.id), r.userMessage, r.message]);
      if (r.message.songs.length || r.message.playlist?.songs.length) {
        const id = r.message.id;
        setFinding((f) => new Set(f).add(id));
        void settle(r.message).catch(() => {}).finally(() => setFinding((f) => new Set([...f].filter((x) => x !== id))));
      }
    } catch (err) {
      setMsgs((l) => l.filter((m) => m.id !== local.id));
      setText(clean);
      e.notify(aiError(err));
    } finally {
      alive = false;
      clearInterval(pour);
      setLive(null);
      setBusy(false);
    }
  };
  if (!aiOn) return <Empty icon="sparkle" title="Groove AI is switched off" body="Turn it back on in Settings, under Playback." action="Open settings" onAction={() => nav.go({ name: 'settings' })} />;
  const last = [...msgs].reverse().find((m) => m.role === 'assistant');
  const left = quota && !quota.unlimited ? `${quota.remaining ?? 0} of ${quota.limit} questions left today` : null;
  const empty = !loading && !msgs.length && !busy;
  return (
    <div className="mx-auto flex min-h-[calc(100vh-268px)] max-w-[860px] flex-col">
      {empty ? (
        <div className="flex flex-1 flex-col justify-center">
          <h1 className="hk surface m-0 mb-5 text-[clamp(32px,4.6vw,48px)] !leading-[1.05]">What do you feel like hearing?</h1>
          <div className="grid gap-3 min-[560px]:grid-cols-2">
            {STARTERS.map((s, i) => (
              <Card as="button" key={s} tone={TONES[(i * 3 + 1) % TONES.length]} level={`${36 + (i % 3) * 10}%`} className="surface min-h-[84px] p-4 text-left text-[16.5px] font-semibold" style={{ ['--i' as string]: i + 1 }} onClick={() => void send(s)}>
                {s}
              </Card>
            ))}
          </div>
          <MoodMix />
        </div>
      ) : (
        <div className="flex-1">
          {loading && (
            <div className="grid min-h-[40vh] place-items-center">
              <Spinner size={56} />
            </div>
          )}
          {msgs.map((m) => (
            <Said key={m.id} m={m} finding={finding.has(m.id)} />
          ))}
          {live && (live.shown.trim() ? <p className="m-0 mt-4 whitespace-pre-line text-[17px] leading-[1.5]">{live.shown.trimStart()}<i className="wet" aria-hidden /></p> : <Card level="72%" className="listening mt-4 w-fit px-5 py-3.5 text-[16px] font-semibold" aria-live="polite">Listening</Card>)}
          {live?.cards && <Coming n={live.cards === 'playlist' ? 3 : 4} />}
        </div>
      )}
      <div className="above-dock pt-8">
        {last && !busy && last.followups.length > 0 && !text && (
          <div className="mb-3 flex flex-wrap gap-2">
            {last.followups.map((f, i) => (
              <button key={f} className="surface btn-soft solid min-h-[36px] rounded-[11px] px-3.5 py-2 text-left text-[14.5px] font-medium" style={{ ['--i' as string]: i }} onClick={() => void send(f)}>
                {f}
              </button>
            ))}
          </div>
        )}
        <div data-tour="ai_composer" className="composer flex items-end gap-2 py-1.5 pl-4 pr-1.5">
          <textarea
            ref={area}
            value={text}
            rows={1}
            onChange={(ev) => setText(ev.target.value)}
            onKeyDown={(ev) => {
              if (ev.key === 'Enter' && !ev.shiftKey) {
                ev.preventDefault();
                void send();
              }
            }}
            placeholder="Rainy evening, old Bollywood"
            aria-label="Ask Groove AI"
            className="min-h-[44px] flex-1 resize-none bg-transparent py-[11px] text-[16.5px] leading-[1.35] outline-none"
          />
          <Send onClick={() => void send()} off={!text.trim() || busy} />
        </div>
        <p className="m-0 mt-2 flex justify-between px-2 text-[13.5px] ink3">
          <span className="flex items-center gap-2">
            {left && quota?.limit ? (
              <svg width="18" height="18" viewBox="0 0 18 18" aria-hidden style={{ transform: 'rotate(-90deg)' }}>
                <circle cx="9" cy="9" r="7" fill="none" stroke="currentColor" strokeWidth="2.6" opacity=".25" />
                <circle cx="9" cy="9" r="7" fill="none" stroke="var(--ink)" strokeWidth="2.6" strokeLinecap="round" strokeDasharray={44} strokeDashoffset={44 * (1 - Math.max(0, Math.min(1, (quota.remaining ?? 0) / quota.limit)))} style={{ transition: 'stroke-dashoffset .6s' }} />
              </svg>
            ) : null}
            {left || 'Knows your likes and what you’ve played'}
          </span>
          {msgs.length > 0 && (
            <button className="underline underline-offset-4" onClick={() => setClearing(true)}>
              Clear the chat
            </button>
          )}
        </p>
      </div>
      <div ref={end} style={{ scrollMarginBottom: 'calc(var(--dock) + 24px)' }} />
      <Confirm
        open={clearing}
        danger
        title="Clear this chat?"
        body="It goes from all your devices. Playlists it saved stay in your library."
        confirm="Clear it"
        onClose={() => setClearing(false)}
        onConfirm={async () => {
          await chat.clear().then(() => setMsgs([])).catch((err) => e.notify(aiError(err)));
        }}
      />
    </div>
  );
}
export function Send({ onClick, off }: { onClick: () => void; off: boolean }) {
  return (
    <button aria-label="Send" disabled={off} onClick={onClick} className={cx('press grid h-[44px] w-[44px] flex-none place-items-center rounded-[13px]', off ? 'ink3' : 'btn-main')}>
      <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden>
        <path d="M12 20V5M5.5 11 12 4.5 18.5 11" />
      </svg>
    </button>
  );
}
/** Songs on their way up. Shown only when the answer has songs in it. */
function Coming({ n }: { n: number }) {
  return (
    <div className="rows mt-3">
      {Array.from({ length: n }, (_, i) => (
        <div key={i} className="card row flex h-[66px] items-center gap-3.5 px-2">
          <span className="skeleton h-[50px] w-[50px] rounded-[12px]" />
          <span className="skeleton h-[14px] rounded-full" style={{ width: `${[44, 34, 50, 38][i % 4]}%` }} />
        </div>
      ))}
    </div>
  );
}
function Said({ m, finding }: { m: ChatMessage; finding: boolean }) {
  const e = useEng();
  const nav = useNav();
  const tracks = useMemo(() => m.tracks.map(chatTrack), [m.tracks]);
  if (m.role === 'user')
    return (
      <p className="bubble-mine surface m-0 ml-auto mt-6 w-fit max-w-[82%] whitespace-pre-line px-4 py-2.5 text-[16.5px] leading-[1.4]" style={{ opacity: m.pending ? 0.75 : 1 }}>
        {m.text}
      </p>
    );
  return (
    <div className="mt-4">
      <p className="m-0 whitespace-pre-line text-[17px] leading-[1.5]">{m.text}</p>
      {m.playlist && (
        <Card level="48%" from={tracks[0]?.artworkUrl} className="mt-4 flex flex-wrap items-center gap-3.5 p-4">
          {tracks.length > 0 && <PlayDrop playing={e.playingFrom === m.playlist.name && e.isPlaying} onClick={() => (e.playingFrom === m.playlist!.name ? void e.togglePlay() : e.playAll(tracks, false, m.playlist!.name))} size={64} label={`Play ${m.playlist.name}`} />}
          <span className="min-w-0 flex-1">
            <b className="block text-[19px] font-semibold">{m.playlist.name}</b>
            <span className="text-[15px] ink2">{m.playlist.description}</span>
          </span>
          {m.playlist.savedPlaylistId && (
            <Btn kind="cream" onClick={() => nav.go({ name: 'detail', view: { kind: 'playlist', id: m.playlist!.savedPlaylistId! } })}>
              Open it
            </Btn>
          )}
        </Card>
      )}
      {tracks.length > 0 ? (
        <div className="rows mt-3">
          {tracks.slice(0, 10).map((t, i) => (
            <Row key={t.id + i} t={t} list={tracks} from={m.playlist?.name || 'Groove AI'} style={{ ['--i' as string]: i }} />
          ))}
        </div>
      ) : (
        finding && <Coming n={m.songs.length ? Math.min(4, Math.max(2, m.songs.length)) : 4} />
      )}
    </div>
  );
}
