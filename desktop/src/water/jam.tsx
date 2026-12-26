import React, { useEffect, useRef, useState } from 'react';
import type { JamTrack, PublicJamRoom } from '../../electron/types';
import { ai, aiError } from '../engine/ai';
import { freshPulses, jamCodeIn, jamLink, jamRooms } from '../engine/jam';
import { useEng } from '../engine/useEngine';
import { lyricLinesFor } from '../ui/ai';
import { Icon } from '../ui/icons';
import { Art, Avatar, cx, splitTitle, useMenu } from '../ui/kit';
import { useNav } from '../ui/nav';
import { Card } from './card';
import { Btn, Field, IconBtn, Modal, PlayDrop, Spinner, Switch, Waterline } from './parts';
import { H, Title } from './pages';
import { Qr } from './qr';

const REACT: [string, string][] = [['🔥', 'fire'], ['💜', 'a heart'], ['⚡', 'lightning'], ['🎧', 'headphones']];

export function JamPage() {
  const e = useEng();
  return e.jamRoom ? <Room /> : <Lobby />;
}

// ------------------------------------------------------------------ before you're in a room
function Lobby() {
  const e = useEng();
  const nav = useNav();
  const [code, setCode] = useState('');
  const [busy, setBusy] = useState('');
  const [open, setOpen] = useState(false);
  const [title, setTitle] = useState('');
  const [rooms, setRooms] = useState<PublicJamRoom[]>([]);
  useEffect(() => {
    const load = () => void jamRooms().then(setRooms).catch(() => {});
    load();
    const id = setInterval(load, 20_000);
    return () => clearInterval(id);
  }, []);
  const join = async (c: string) => {
    setBusy(c);
    // A code that didn't work makes room for the next one.
    await e.joinJam(c).catch((err) => (e.notify(err?.message || 'There’s no room with that code'), setCode('')));
    setBusy('');
  };
  const start = async () => {
    setBusy('start');
    await e.createJam({ isPublic: open, title: open ? title : undefined }).catch((err) => e.notify(err?.message || 'Couldn’t start a room. Check your connection.'));
    setBusy('');
  };
  return (
    <div className="mx-auto max-w-[680px]">
      <Title note="Everyone hears the same second of the same song, and anyone can add songs and vote on what plays next.">Jam</Title>
      <Card level="52%" className="mb-3 p-5">
        <div className="flex flex-wrap items-center gap-4">
          <span className="min-w-[200px] flex-1">
            <b className="block text-[18px] font-semibold">Start a room</b>
            <span className="text-[15px] ink2">{e.queue.length ? 'It starts with the songs in your queue.' : 'Start it empty and add songs together.'}</span>
          </span>
          <Btn loading={busy === 'start'} onClick={() => void start()}>
            Start
          </Btn>
        </div>
        <label className="mt-4 flex items-center gap-3 text-[15.5px]">
          <span className="flex-1">Let anyone on Groove find it and join</span>
          <Switch checked={open} onChange={setOpen} label="Public room" />
        </label>
        {open && <Field value={title} onChange={setTitle} placeholder={`${e.vault?.account.user?.username || 'My'}'s room`} className="fade-in mt-3" />}
      </Card>
      <Card level={`${14 + (code.length / 6) * 78}%`} className="p-5">
        <b className="block text-[18px] font-semibold">Join with a code</b>
        <label className="mt-3 flex items-center gap-3">
          <input
            value={code}
            onChange={(ev) => {
              const found = jamCodeIn(ev.target.value);
              const c = found || ev.target.value.toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 6);
              setCode(c);
              if (c.length === 6) void join(c);
            }}
            placeholder="ABC123"
            aria-label="Six-letter room code, or a Jam link"
            className="field h-[58px] w-full min-w-0 max-w-[260px] px-4 text-[26px] font-bold !tracking-[.14em] outline-none"
            autoCapitalize="characters"
            spellCheck={false}
          />
          {busy === code && code.length === 6 && <Spinner size={26} />}
        </label>
      </Card>
      {rooms.length > 0 && (
        <>
          <H>Open to everyone right now</H>
          <div className="grid gap-2">
            {rooms.map((r) => (
              <Card key={r.roomCode} as="button" level="40%" from={r.nowPlaying?.artworkUrl} onClick={() => void join(r.roomCode)} className="flex w-full items-center gap-3.5 p-3 text-left">
                <Art url={r.nowPlaying?.artworkUrl} seed={r.roomCode} radius={11} className="h-[52px] w-[52px]" />
                <span className="min-w-0 flex-1">
                  <b className="block truncate1 text-[16.5px] font-semibold">{r.title}</b>
                  <span className="block truncate1 text-[14px] ink2">{r.nowPlaying ? `${r.nowPlaying.title}, ${r.nowPlaying.artist}` : 'Nothing playing yet'}</span>
                </span>
                {busy === r.roomCode ? <Spinner size={22} /> : <span className="text-[14px] ink2">{r.listeners} {r.listeners === 1 ? 'person' : 'people'}</span>}
              </Card>
            ))}
          </div>
        </>
      )}
      <p className="m-0 mt-6 text-[15px] ink2">
        Want to do this with someone in particular?{' '}
        <button className="font-semibold text-[var(--ink)] underline underline-offset-4" onClick={() => nav.go({ name: 'friends' })}>
          Invite a friend from their profile
        </button>
      </p>
      <p className="m-0 mt-2.5 text-[15px] ink2">
        Or see who has their door open:{' '}
        <button className="font-semibold text-[var(--ink)] underline underline-offset-4" onClick={() => nav.go({ name: 'community', tab: 'rooms' })}>
          Open rooms
        </button>
      </p>
    </div>
  );
}

// ------------------------------------------------------------------ in a room
function Room() {
  const e = useEng();
  const nav = useNav();
  const menu = useMenu();
  const r = e.jamRoom!;
  const me = e.vault?.account.user?.id;
  const stage = useRef<HTMLDivElement>(null);
  const seen = useRef(new Set((r.pulses || []).map((p) => p.id)));
  const [invite, setInvite] = useState(false);
  const [said, setSaid] = useState<string | null>(null);
  const toss = (emoji: string) => {
    if (!stage.current) return;
    const b = stage.current.getBoundingClientRect();
    const s = document.createElement('span');
    s.className = 'plop';
    s.textContent = emoji;
    s.style.cssText = `left:${b.left + b.width * (0.2 + Math.random() * 0.6)}px;top:${b.top + b.height * (0.35 + Math.random() * 0.4)}px`;
    document.body.append(s);
    setTimeout(() => s.remove(), 1700);
  };
  useEffect(() => {
    for (const p of freshPulses(r, seen.current)) {
      if (p.userId !== me || p.text) toss(p.emoji);
      if (p.text) setSaid(p.dj ? `DJ: ${p.text}` : p.text);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [r.pulses]);
  useEffect(() => {
    if (!said) return;
    const id = setTimeout(() => setSaid(null), 9000);
    return () => clearTimeout(id);
  }, [said]);
  const t = r.queue[r.currentIndex] || e.currentTrack;
  const people = [...r.participants].sort((a, b) => Number(!!b.isHost) - Number(!!a.isHost));
  const next = r.queue.slice(r.currentIndex + 1);
  const about = (p: (typeof people)[number], at: DOMRect) =>
    menu(at, [
      ...(p.userId !== me ? [{ label: 'See their profile', icon: 'user' as const, onClick: () => nav.go({ name: 'profile', id: p.userId }) }] : []),
      ...(r.isHost && p.userId !== me
        ? [
            { label: `Make ${p.name} the host`, icon: 'star' as const, onClick: () => void e.jamAct('handover', { userId: p.userId }) },
            { label: 'Remove from the room', icon: 'close' as const, danger: true, onClick: () => void e.jamAct('kick', { userId: p.userId }) },
          ]
        : []),
    ]);
  return (
    <div className="grid items-start gap-3 lg:grid-cols-2">
      <div className="flex flex-col gap-3">
        <Card level="50%" className="flex flex-wrap items-center gap-4 p-5">
          <button className="min-w-[180px] flex-1 text-left" title="Copy the code" onClick={() => void navigator.clipboard.writeText(r.roomCode).then(() => e.notify('Code copied')).catch(() => e.notify(r.roomCode))}>
            {r.title && <b className="mb-1 block truncate1 text-[17px] font-semibold">{r.title}</b>}
            <span className="hk block text-[clamp(38px,6vw,58px)] !tracking-[.08em]">{r.roomCode}</span>
            <span className="mt-1 block text-[15px] ink2">
              {r.isHost ? 'You’re the host' : `${r.hostName} is the host`}, {people.length} {people.length === 1 ? 'person' : 'people'} listening
            </span>
          </button>
          <Btn icon="share" onClick={() => setInvite(true)}>
            Invite
          </Btn>
        </Card>
        <div ref={stage}>
          <Card level="60px" className="px-4 pb-4 pt-6">
            <div className="flex flex-wrap justify-center gap-x-5 gap-y-4">
              {people.slice(0, 24).map((p, i) => (
                <button key={p.userId} disabled={p.userId === me} className="surface flex w-[76px] flex-col items-center text-center" style={{ ['--i' as string]: i }} onClick={(ev) => about(p, (ev.currentTarget as HTMLElement).getBoundingClientRect())}>
                  <Avatar name={p.name} size={p.isHost ? 66 : 56} />
                  <b className="mt-2 max-w-full truncate1 text-[14px] font-semibold">{p.userId === me ? 'You' : p.name}</b>
                  {p.isHost && <span className="text-[13px] ink2">Host</span>}
                </button>
              ))}
            </div>
            {said && <p className="fade-in m-0 mt-4 text-center text-[15.5px] leading-[1.4]">{said}</p>}
            <div className="mt-4 flex justify-center gap-1">
              {REACT.map(([em, name]) => (
                <button key={name} aria-label={`Send ${name}`} className="press grid h-[52px] w-[52px] place-items-center text-[27px]" onClick={() => (void e.pulse(em), toss(em))}>
                  {em}
                </button>
              ))}
            </div>
          </Card>
        </div>
        <Quiz />
      </div>
      <div className="min-w-0">
        {t && (
          <Card level="34%" from={t.artworkUrl} className="mb-3 p-4">
            <div className="mb-3 flex items-center gap-3.5">
              <Art url={t.artworkUrl} seed={t.id} radius={13} className="h-[64px] w-[64px]" />
              <div className="min-w-0 flex-1">
                <h2 className="m-0 truncate1 text-[19px] font-semibold">{splitTitle(t.title)[0]}</h2>
                <p className="m-0 truncate1 text-[15px] ink2">{[t.artist, (t as JamTrack).addedBy && `added by ${(t as JamTrack).addedBy}`].filter(Boolean).join(', ')}</p>
              </div>
              {r.isHost && <PlayDrop playing={e.isPlaying} buffering={e.isBuffering} onClick={() => void e.togglePlay()} size={56} />}
              {r.isHost && next.length > 0 && <IconBtn icon="next" label="Next song" size={44} onClick={e.next} />}
            </div>
            <Waterline track={t} onSeek={(ms) => (r.isHost ? e.seek(ms) : e.notify('Only the host can move the song'))} height={42} />
          </Card>
        )}
        <div className="flex flex-wrap gap-2.5">
          <Btn icon="search" onClick={() => nav.go({ name: 'explore' })}>
            Find a song to add
          </Btn>
          <Btn kind="ghost" onClick={e.leaveJam}>
            Leave
          </Btn>
        </div>
        <p className="m-0 mt-3 text-[14.5px] leading-[1.4] ink2">Any song’s menu has “Add to the room” while you’re here.</p>
        {next.length > 0 && (
          <>
            <H>Next in the room</H>
            <div className="rows">
              {next.map((s, i) => (
                <NextSong key={s.key} s={s} i={i} host={r.isHost} />
              ))}
            </div>
          </>
        )}
      </div>
      <Modal open={invite} onClose={() => setInvite(false)} title="Invite people" width={400}>
        <div className="flex flex-col items-center gap-4 pb-2 text-center">
          <Qr text={jamLink(r.roomCode)} size={220} label={`Code to join room ${r.roomCode}`} />
          <p className="m-0 max-w-[34ch] text-[15.5px] leading-[1.45] ink2">Someone next to you can point their camera at this. For anyone else, send the link.</p>
          <Btn icon="copy" onClick={() => void navigator.clipboard.writeText(jamLink(r.roomCode)).then(() => e.notify('Link copied'))}>
            Copy the link
          </Btn>
        </div>
      </Modal>
    </div>
  );
}

/** A song waiting its turn. Anyone can vote for it; the most wanted moves up. */
function NextSong({ s, i, host }: { s: JamTrack; i: number; host: boolean }) {
  const e = useEng();
  const [mine, setMine] = useState<boolean | null>(null);
  const voted = mine ?? s.voted;
  useEffect(() => setMine(null), [s.voted, s.votes]);
  const count = s.votes + (mine === null ? 0 : Number(mine) - Number(s.voted));
  return (
    <div className="card row surface flex h-[66px] items-center gap-3.5 pl-2 pr-1.5" style={{ ['--i' as string]: Math.min(i, 12) }}>
      <Art url={s.artworkUrl} seed={s.id} radius={12} className="h-[50px] w-[50px]" />
      <span className="min-w-0 flex-1">
        <span className="block truncate1 text-[16.5px] font-semibold">{splitTitle(s.title)[0]}</span>
        <span className="block truncate1 text-[14px] ink2">{[s.artist, s.addedBy && `added by ${s.mine ? 'you' : s.addedBy}`].filter(Boolean).join(', ')}</span>
      </span>
      <button
        aria-pressed={voted}
        aria-label={voted ? `Take back your vote for ${s.title}` : `Vote for ${s.title}`}
        className={cx('btn flex h-[38px] min-w-[52px] items-center justify-center gap-1.5 rounded-[11px] px-3 text-[14.5px] font-semibold tnum', voted ? 'btn-main' : 'btn-soft')}
        onClick={() => {
          setMine(!voted);
          void e.jamAct('vote', { key: s.key });
        }}
      >
        <Icon name="chevronUp" size={15} />
        {count > 0 && count}
      </button>
      {(host || s.mine) && <IconBtn icon="close" label={`Take ${s.title} out`} size={38} iconSize={16} onClick={() => void e.jamAct('remove_track', { key: s.key })} />}
    </div>
  );
}

// ------------------------------------------------------------------ finish the line
function Quiz() {
  const e = useEng();
  const room = e.jamRoom;
  const [busy, setBusy] = useState('');
  const [mine, setMine] = useState<Record<number, { choice: number; correct: boolean; answer: number }>>({});
  const game = room?.game || null;
  useEffect(() => setMine({}), [game?.id]);
  if (!room || (!e.aiOn && !game)) return null;
  const start = async () => {
    setBusy('Reading the lyrics');
    try {
      const at = Math.max(0, room.currentIndex);
      const w = (await Promise.all(room.queue.slice(at, at + 10).map(async (track) => ({ track, lines: await lyricLinesFor(track) })))).filter((x) => x.lines.length >= 3).slice(0, 8);
      if (!w.length) throw new Error('None of the songs in this room have lyrics yet. Add a few more.');
      setBusy('Writing questions');
      const r = await ai.quiz(w, 8);
      await e.jamAct('game_start', { questions: r.questions });
    } catch (err) {
      e.notify(aiError(err));
    } finally {
      setBusy('');
    }
  };
  if (!game)
    return e.isJamHost && room.queue.length ? (
      <p className="m-0 px-1 text-[15.5px] ink2">
        Play “finish the line” with the songs in this room.{' '}
        <button className="font-semibold text-[var(--ink)] underline underline-offset-4" disabled={!!busy} onClick={() => void start()}>
          {busy || 'Start a round'}
        </button>
      </p>
    ) : null;
  const qi = game.questions.findIndex((_, i) => !mine[i]);
  const q = qi >= 0 ? game.questions[qi] : null;
  const last = Object.entries(mine).sort((a, b) => Number(b[0]) - Number(a[0]))[0];
  const scores = Object.values(game.scores || {}).sort((a, b) => b.points - a.points);
  const answer = async (choice: number) => {
    const r = (await e.jamAct('game_answer', { gameId: game.id, questionIndex: qi, choice })) as (typeof room & { answerResult?: { correct: boolean; answer: number } }) | null;
    if (r?.answerResult) setMine((m) => ({ ...m, [qi]: { choice, correct: r.answerResult!.correct, answer: r.answerResult!.answer } }));
  };
  return (
    <Card level="60px" className="p-5 [&>div:first-of-type]:mt-0">
      <H right={e.isJamHost && <Btn kind="ghost" size="sm" onClick={() => void e.jamAct('game_end')}>End it</Btn>}>Finish the line</H>
      {last && <p className="m-0 mb-3 text-[15.5px]" style={{ color: last[1].correct ? 'var(--sage)' : 'var(--ink-2)' }}>{last[1].correct ? 'Right, 100 points' : `It was “${game.questions[Number(last[0])].options[last[1].answer]}”`}</p>}
      {q ? (
        <>
          <p className="hk m-0 text-[24px] !leading-[1.15]">{q.start}…</p>
          <p className="m-0 mb-4 mt-1 text-[14.5px] ink2">
            {q.title}, {q.artist}. Question {qi + 1} of {game.questions.length}
          </p>
          <div className="flex flex-wrap gap-3">
            {q.options.map((o, i) => (
              <Btn key={i} kind="cream" className="!h-auto min-h-[48px] !whitespace-normal py-3 text-left" onClick={() => void answer(i)}>
                {o}
              </Btn>
            ))}
          </div>
        </>
      ) : (
        <p className="m-0 text-[15.5px] ink2">That’s all of them. Scores move as the others finish.</p>
      )}
      {scores.map((s, i) => (
        <p key={s.name + i} className="m-0 mt-2 flex max-w-[420px] justify-between text-[16.5px]">
          <span className={i ? '' : 'font-semibold'}>{s.name}</span>
          <b className="tnum">{s.points}</b>
        </p>
      ))}
    </Card>
  );
}
