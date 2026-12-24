import React, { useEffect, useState } from 'react';
import type { Track } from '../../electron/types';
import { ai } from '../engine/ai';
import { blends, type BlendInfo } from '../engine/follow';
import { read, useKept, write } from '../engine/keep';
import { social, useFriendsCache, type Friend } from '../engine/social';
import { bridge, useEng } from '../engine/useEngine';
import { coverFor } from '../ui/ai';
import { CountUp } from '../ui/effects';
import { Avatar, cx, Empty, relTime, SkRows } from '../ui/kit';
import { useNav } from '../ui/nav';
import { Card } from './card';
import { Btn, Field, Modal, PlayDrop, Spinner } from './parts';
import { H, Rows, Title, TONES } from './pages';

type Open = { id?: string; name: string; people: string[]; matchPercent: number; sharedArtists: string[]; tracks: Track[]; info?: BlendInfo };

export function BlendPage() {
  const e = useEng();
  const kept = useKept<BlendInfo[]>('me:blends', blends.list, 0);
  const list = kept.data ?? (kept.error ? [] : null);
  const friends: Friend[] = useFriendsCache()?.friends || [];
  const [open, setOpen] = useState<Open | null>(null);
  const [busy, setBusy] = useState('');
  const [making, setMaking] = useState(false);
  const load = async () => kept.reload();
  useEffect(() => {
    void social.friends().catch(() => {});
  }, []);
  const see = async (b: BlendInfo) => {
    setBusy(b.id);
    try {
      const mix = `me:blend:${b.id}`;
      const r = await blends.open(b.id).then((x) => (write(mix, x), x)).catch(async (err) => {
        const old = await read<Awaited<ReturnType<typeof blends.open>>>(mix);
        if (old) return old.v;
        throw err;
      });
      setOpen({ id: b.id, name: r.name, people: r.people.map((p) => p.username), matchPercent: r.matchPercent, sharedArtists: r.sharedArtists, tracks: r.tracks, info: r });
    } catch (err: any) {
      e.notify(err?.message || 'That Blend didn’t open. Try again.');
    } finally {
      setBusy('');
    }
  };
  const quick = async (f: Friend) => {
    setBusy(f.id);
    try {
      const r = await e.blendWith(f.id);
      setOpen({ name: r.blendName, people: ['you', r.friendUsername], matchPercent: r.matchPercent, sharedArtists: r.sharedArtists, tracks: r.tracks });
    } catch (err: any) {
      e.notify(err?.message || 'Couldn’t mix you two right now.');
    } finally {
      setBusy('');
    }
  };
  const answer = async (b: BlendInfo, join: boolean) => {
    setBusy(b.id);
    try {
      await blends.answer(b.id, join);
      await load();
      if (join) await see(b);
    } catch (err: any) {
      e.notify(err?.message || 'That didn’t work. Try again.');
    } finally {
      setBusy('');
    }
  };
  if (open) return <Mix blend={open} onBack={() => (setOpen(null), void load())} onLeave={open.info ? () => void answer(open.info!, false).then(() => setOpen(null)) : undefined} />;
  const asked = (list || []).filter((b) => !b.joined);
  const mine = (list || []).filter((b) => b.joined);
  return (
    <div className="mx-auto max-w-[860px]">
      <Title note="Mixes what you and your friends love into one playlist, and changes it every week." right={friends.length > 1 && <Btn icon="users" onClick={() => setMaking(true)}>Blend a group</Btn>}>
        Blend
      </Title>
      {asked.map((b) => (
        <Card key={b.id} level="62%" className="mb-3 flex flex-wrap items-center gap-4 p-5">
          <span className="min-w-[200px] flex-1">
            <b className="block text-[18px] font-semibold">{b.name}</b>
            <span className="text-[15px] ink2">{b.people.map((p) => p.username).join(', ')} asked you to join. Your songs are only used if you do.</span>
          </span>
          <Btn loading={busy === b.id} onClick={() => void answer(b, true)}>
            Join
          </Btn>
          <Btn kind="ghost" onClick={() => void answer(b, false)}>
            No thanks
          </Btn>
        </Card>
      ))}
      {!list && <SkRows count={3} />}
      {mine.length > 0 && (
        <div className="grid gap-3 sm:grid-cols-2">
          {mine.map((b, i) => (
            <Card key={b.id} as="button" tone={TONES[i % TONES.length]} level={`${Math.max(8, b.matchPercent)}%`} onClick={() => void see(b)} className="surface flex min-h-[150px] w-full flex-col p-4 text-left" style={{ ['--i' as string]: i }}>
              <span className="flex items-center">
                {b.people.slice(0, 5).map((p, j) => (
                  <span key={p.id} className={cx(j > 0 && '-ml-2.5')}>
                    <Avatar name={p.username} argb={p.avatarColorArgb} size={34} />
                  </span>
                ))}
                {busy === b.id && <Spinner size={20} className="ml-auto" />}
              </span>
              <span className="mt-auto pt-4">
                <b className="block truncate1 text-[18px] font-semibold">{b.name}</b>
                <span className="block text-[14px] ink2">
                  {b.trackCount ? `${b.matchPercent}% alike, mixed ${relTime(b.refreshedAt)}` : b.waiting.length ? `Waiting for ${b.waiting.map((p) => p.username).join(', ')}` : 'No songs yet'}
                </span>
              </span>
            </Card>
          ))}
        </div>
      )}
      {friends.length > 0 ? (
        <>
          <H>With a friend</H>
          <div className="flex flex-wrap gap-x-4 gap-y-4">
            {friends.map((f, i) => (
              <button key={f.id} className="surface flex w-[84px] flex-col items-center text-center" style={{ ['--i' as string]: Math.min(i, 14) }} onClick={() => void quick(f)} disabled={!!busy}>
                {busy === f.id ? <span className="grid h-[60px] w-[60px] place-items-center"><Spinner size={30} /></span> : <Avatar name={f.username} argb={f.avatarColorArgb} size={60} online={f.online} />}
                <b className="mt-2 max-w-full truncate1 text-[14.5px] font-semibold">{f.username}</b>
              </button>
            ))}
          </div>
        </>
      ) : (
        list && !list.length && <Empty icon="users" title="Blend starts with a friend" body="Add someone on Friends, then mix your music here." />
      )}
      <GroupDialog open={making} friends={friends} onClose={() => setMaking(false)} onMade={(b) => (setMaking(false), kept.put([b, ...(list || [])]), e.notify('Everyone’s been asked. It fills up as they join.'))} />
    </div>
  );
}

function GroupDialog({ open, friends, onClose, onMade }: { open: boolean; friends: Friend[]; onClose: () => void; onMade: (b: BlendInfo) => void }) {
  const e = useEng();
  const [name, setName] = useState('');
  const [picked, setPicked] = useState<Set<string>>(new Set());
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    if (open) setPicked(new Set()), setName('');
  }, [open]);
  return (
    <Modal
      open={open}
      onClose={onClose}
      title="Blend a group"
      width={440}
      footer={
        <Btn
          className="w-full"
          loading={busy}
          disabled={picked.size < 2}
          onClick={async () => {
            setBusy(true);
            try {
              onMade(await blends.group(name, [...picked]));
            } catch (err: any) {
              e.notify(err?.message || 'That didn’t work. Try again.');
            } finally {
              setBusy(false);
            }
          }}
        >
          {picked.size < 2 ? 'Pick at least two friends' : `Ask ${picked.size} friends`}
        </Btn>
      }
    >
      <Field value={name} onChange={setName} placeholder="Name it, like Road trip" className="mb-3" />
      {friends.map((f) => {
        const on = picked.has(f.id);
        return (
          <button key={f.id} role="checkbox" aria-checked={on} className="flex w-full items-center gap-3 py-2 text-left" onClick={() => setPicked((s) => (on ? new Set([...s].filter((x) => x !== f.id)) : s.size < 7 ? new Set(s).add(f.id) : s))}>
            <Avatar name={f.username} argb={f.avatarColorArgb} size={42} />
            <b className="min-w-0 flex-1 truncate1 text-[16px] font-semibold">{f.username}</b>
            <span className={cx('grid h-[26px] w-[26px] place-items-center rounded-full text-[14px]', on ? 'btn-main' : 'btn-soft')}>{on ? '✓' : ''}</span>
          </button>
        );
      })}
    </Modal>
  );
}

function Mix({ blend: b, onBack, onLeave }: { blend: Open; onBack: () => void; onLeave?: () => void }) {
  const e = useEng();
  const nav = useNav();
  const [story, setStory] = useState<{ why: string; name: string; description: string } | null>(null);
  const [kept, setKept] = useState(() => e.vault!.playlists.find((p) => p.sourceProvider === 'blend' && p.sourceId === b.id)?.id || null);
  useEffect(() => {
    if (!e.aiOn || !b.tracks.length) return;
    let live = true;
    ai.blend(b.matchPercent, b.sharedArtists, b.tracks, b.people.length).then((r) => live && setStory(r)).catch(() => {});
    return () => {
      live = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [b.id, b.matchPercent]);
  const playing = e.playingFrom === b.name;
  const keep = async () => {
    const name = story?.name || b.name;
    const pl = await e.keepBlend({ name, tracks: b.tracks, blendId: b.id });
    if (!pl) return;
    setKept(pl.id);
    if (story) e.setVault(await bridge().vault.setPlaylistCover(pl.id, coverFor(story.name)));
  };
  return (
    <div className="mx-auto max-w-[860px]">
      <Title>{b.name}</Title>
      <Card level={`${Math.max(6, b.matchPercent)}%`} tone={TONES[4]} className="mb-4 flex min-h-[210px] flex-col justify-end p-5">
        <span className="hk block text-[clamp(64px,13vw,120px)] !leading-[.9] tnum">
          <CountUp value={b.matchPercent} />%
        </span>
        <span className="mt-2 text-[16.5px] font-medium">{b.people.join(', ')}</span>
      </Card>
      {story && <p className="surface m-0 mb-3 max-w-[60ch] text-[16.5px] leading-[1.45]">{story.why}</p>}
      <p className="m-0 mb-4 text-[15.5px] ink2">{b.sharedArtists.length ? `${b.people.length > 2 ? 'More than one of you plays' : 'You both play'} ${b.sharedArtists.slice(0, 6).join(', ')}.` : 'No artists in common yet, so this is a bit of each of you.'}</p>
      <div className="mb-5 flex flex-wrap items-center gap-3">
        {b.tracks.length > 0 && <PlayDrop playing={playing && e.isPlaying} onClick={() => (playing ? void e.togglePlay() : e.playAll(b.tracks, false, b.name))} size={72} label="Play the Blend" />}
        {kept ? (
          <Btn kind="cream" icon="library" onClick={() => nav.go({ name: 'detail', view: { kind: 'playlist', id: kept } })}>
            Open in your library
          </Btn>
        ) : (
          b.tracks.length > 0 && (
            <Btn kind="cream" icon="add" onClick={() => void keep()}>
              Keep it in my library
            </Btn>
          )
        )}
        <Btn kind="ghost" onClick={onBack}>
          All Blends
        </Btn>
        {onLeave && (
          <Btn kind="ghost" onClick={onLeave}>
            Leave this Blend
          </Btn>
        )}
      </div>
      {b.info?.waiting.length ? <p className="m-0 mb-4 text-[15px] ink2">Still waiting for {b.info.waiting.map((p) => p.username).join(', ')}.</p> : null}
      <Rows list={b.tracks} from={b.name} />
    </div>
  );
}
