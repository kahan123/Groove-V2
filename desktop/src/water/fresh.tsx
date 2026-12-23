import React, { useEffect, useState } from 'react';
import type { HomeShelfItem } from '../../electron/types';
import { findReleases, read, weeklyNotice, type Release } from '../engine/releases';
import { useFollowedArtistsCache } from '../engine/social';
import { useEng } from '../engine/useEngine';
import { splitTitle } from '../ui/kit';
import { useNav } from '../ui/nav';
import { Card } from './card';
import { Btn, IconBtn } from './parts';
import { Stream } from './rows';
import { bridge } from '../engine/useEngine';

let looking: Promise<Release[]> | null = null;
/** New music from the artists you follow (looked for once a day, in the background). */
export function useReleases(): Release[] {
  const e = useEng();
  const who = e.vault?.account.user?.id || '';
  const artists = useFollowedArtistsCache();
  const [list, setList] = useState<Release[]>(() => (who ? read(who).found : []));
  const mark = artists?.map((a) => a.id).join(',') || '';
  useEffect(() => {
    if (!who || !artists?.length) return;
    let live = true;
    const id = setTimeout(() => {
      looking ||= findReleases(who, artists).finally(() => (looking = null));
      void looking.then((r) => {
        if (!live) return;
        setList(r);
        const n = weeklyNotice(who);
        if (n) e.notify(`${n.title}: ${n.body}`);
      });
    }, 8000);
    return () => {
      live = false;
      clearTimeout(id);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [who, mark]);
  return artists?.length ? list : [];
}
const card = (r: Release): HomeShelfItem => ({ kind: 'album', id: r.id, browseId: r.id, title: r.title, subtitle: `${r.artist}, ${r.kind.toLowerCase()}`, artworkUrl: r.artworkUrl });
export function NewMusic() {
  const list = useReleases();
  return list.length ? <Stream title="New from artists you follow" items={list.slice(0, 20).map(card)} /> : null;
}

/** Above the player: a word from the Groove team, or the song you left on your other device. One at a time. */
export function Notes() {
  const e = useEng();
  const nav = useNav();
  const [gone, setGone] = useState<Set<string>>(new Set());
  const v = e.vault;
  const word = (v?.activeMessages || []).find((m) => m.active !== false && !gone.has(m.id) && !(v?.dismissedMessageIds || []).includes(m.id));
  const c = e.carryOn;
  if (nav.playerOpen || nav.route.name === 'hooks') return null;
  if (word)
    return (
      <aside role="status" aria-label="From Groove" className="notes fade-in fixed inset-x-0 z-[55] mx-auto w-[min(560px,calc(100vw-28px))]" style={{ bottom: 'calc(var(--dock) + 12px)' }}>
        <Card level="62%" tone={word.severity === 'urgent' || word.severity === 'warning' ? '236 120 70' : undefined} className="solid flex items-start gap-3 p-4">
          <span className="min-w-0 flex-1">
            <b className="block text-[16.5px] font-semibold">{word.title}</b>
            <span className="scroll mt-0.5 block max-h-[24vh] whitespace-pre-line text-[15px] leading-[1.45]">{word.body}</span>
          </span>
          {word.dismissible !== false && (
            <IconBtn
              icon="close"
              label="Close this message"
              size={36}
              iconSize={16}
              onClick={() => {
                setGone((s) => new Set(s).add(word.id));
                void bridge().cloud.dismissMessage(word.id).then(e.setVault).catch(() => {});
              }}
            />
          )}
        </Card>
      </aside>
    );
  if (c && !e.isPlaying && c.track.id !== e.currentTrack?.id) {
    const at = `${Math.floor(c.positionMs / 60000)}:${String(Math.floor(c.positionMs / 1000) % 60).padStart(2, '0')}`;
    return (
      <aside role="status" aria-label="Carry on" className="notes fade-in fixed inset-x-0 z-[55] mx-auto w-[min(520px,calc(100vw-28px))]" style={{ bottom: 'calc(var(--dock) + 12px)' }}>
        <Card level="58%" from={c.track.artworkUrl} className="solid flex items-center gap-3 p-3">
          {c.track.artworkUrl && <img src={c.track.artworkUrl} alt="" className="h-[50px] w-[50px] flex-none rounded-[11px] object-cover" />}
          <span className="min-w-0 flex-1">
            <b className="block truncate1 text-[16px] font-semibold">{splitTitle(c.track.title)[0]}</b>
            <span className="block truncate1 text-[14px] ink2">
              On your {c.platform === 'android' ? 'phone' : 'PC'}, at {at}
            </span>
          </span>
          <Btn size="sm" onClick={() => void e.takeOver()}>
            Carry on
          </Btn>
          <IconBtn icon="close" label="Not now" size={36} iconSize={16} onClick={e.notNow} />
        </Card>
      </aside>
    );
  }
  return null;
}
