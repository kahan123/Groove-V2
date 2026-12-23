'use client';

import Link from 'next/link';
import React, { useEffect, useState } from 'react';
import release from '@/release.json';
import { Footer, Logo } from './Site';

/*
 * Where links from the app land: a playlist someone shared, a Jam room, or a friend. On a phone with
 * Groove the app opens by itself; these pages are for everyone else, and for PCs.
 */
interface Shared {
  name: string;
  description?: string | null;
  ownerName?: string;
  artworkUrl?: string | null;
  collaborative?: boolean;
  tracks: { id: string; title: string; artist: string; artworkUrl?: string | null }[];
}
const FALLBACK_API = 'https://groove-core-api.vercel.app';

/** The server's address, from the same file the apps read. */
async function api(): Promise<string> {
  try {
    const c = await (await fetch('/groove-config.json', { cache: 'no-store' })).json();
    return /^https:\/\/[^\s/]+/.test(c.api) ? String(c.api).replace(/\/+$/, '') : FALLBACK_API;
  } catch {
    return FALLBACK_API;
  }
}
const cover = (u?: string | null) => (u && /^https:\/\//.test(u) ? u : null);

function Page({ title, body, art, open, children }: { title: string; body: string; art?: string | null; open?: string; children?: React.ReactNode }) {
  const [phone, setPhone] = useState(false);
  const [tried, setTried] = useState(false);
  useEffect(() => setPhone(/Android/i.test(navigator.userAgent)), []);
  const file = phone ? release.android : release.windows;
  return (
    <>
      <header className="mx-auto flex max-w-[760px] items-center px-5 pt-6">
        <Link href="/" className="flex items-center gap-2 text-[17px] font-bold">
          <Logo size={24} /> Groove
        </Link>
      </header>
      <main className="relative z-[1] mx-auto min-h-[70svh] max-w-[760px] px-5 pb-12 pt-10">
        {art && <img src={art} alt="" width={176} height={176} className="mb-7 h-[176px] w-[176px] rounded-[18px] object-cover" />}
        <h1 className="hk m-0 text-[clamp(38px,7vw,68px)] !leading-[1]" style={{ textWrap: 'balance' }}>
          {title}
        </h1>
        <p className="m-0 mt-4 max-w-[48ch] text-[19px] ink2">{body}</p>
        {open && (
          <div className="mt-8 flex flex-wrap items-center gap-3">
            <a href={open} onClick={() => setTimeout(() => setTried(true), 1500)} className="inline-flex h-[58px] items-center rounded-full px-8 text-[19px] font-semibold" style={{ background: 'var(--ink)', color: 'var(--ground, #05060a)' }}>
              Open in Groove
            </a>
            {file.url && (
              <a href={file.url} className="inline-flex h-[58px] items-center rounded-full px-7 text-[18px] font-semibold" style={{ border: '1.5px solid currentColor' }}>
                Get Groove for {phone ? 'Android' : 'Windows'}
              </a>
            )}
          </div>
        )}
        {tried && <p className="m-0 mt-4 text-[17px] ink2">Nothing happened? Then Groove isn’t on this device yet. Get it, sign in, and open this link again.</p>}
        {children}
      </main>
      <Footer version={release.version} />
    </>
  );
}

export function SharedPlaylist() {
  const [code, setCode] = useState('');
  const [list, setList] = useState<Shared | null>(null);
  const [error, setError] = useState('');
  useEffect(() => {
    const c = (new URLSearchParams(location.search).get('code') || '').trim();
    if (!/^[a-fA-F0-9]{6,16}$/.test(c)) return setError('That link isn’t complete. Ask for it again.');
    setCode(c);
    let live = true;
    void (async () => {
      try {
        const r = await fetch(`${await api()}/api/share/playlist?code=${encodeURIComponent(c)}`);
        const d = await r.json();
        if (!live) return;
        if (!r.ok) setError(r.status === 404 ? 'This playlist isn’t shared any more.' : 'The playlist can’t be read right now. Try again in a minute.');
        else setList({ ...d, tracks: Array.isArray(d.tracks) ? d.tracks : [] });
      } catch {
        if (live) setError('The playlist can’t be read right now. Try again in a minute.');
      }
    })();
    return () => {
      live = false;
    };
  }, []);
  if (error) return <Page title="No playlist here" body={error} />;
  if (!list) return <Page title="Getting the playlist" body="One moment." />;
  const n = list.tracks.length;
  return (
    <Page title={list.name || 'A shared playlist'} art={cover(list.artworkUrl) || cover(list.tracks[0]?.artworkUrl)} open={`groove://share/${code}`} body={`${n} ${n === 1 ? 'song' : 'songs'}${list.ownerName ? ` from ${list.ownerName}` : ''}.${list.collaborative !== false ? ' Open it in Groove and you can add your own.' : ''}`}>
      <ol className="m-0 mt-10 list-none p-0">
        {list.tracks.slice(0, 200).map((t, i) => (
          <li key={`${t.id}${i}`} className="flex items-center gap-4 py-2.5">
            {cover(t.artworkUrl) ? <img src={cover(t.artworkUrl)!} alt="" loading="lazy" width={48} height={48} className="h-12 w-12 rounded-[8px] object-cover" /> : <span className="h-12 w-12" />}
            <span className="min-w-0 flex-1">
              <b className="block truncate text-[17.5px] font-semibold">{t.title}</b>
              <span className="block truncate text-[15.5px] ink2">{t.artist}</span>
            </span>
          </li>
        ))}
      </ol>
      {n > 200 && <p className="m-0 mt-3 text-[16px] ink2">And {n - 200} more in Groove.</p>}
    </Page>
  );
}

export function OpenInApp() {
  const [what, setWhat] = useState<{ jam?: string; friend?: string } | null>(null);
  useEffect(() => {
    const q = new URLSearchParams(location.search);
    const jam = (q.get('jam') || '').toUpperCase();
    const friend = q.get('friend') || '';
    setWhat({ jam: /^[A-Z0-9]{4,12}$/.test(jam) ? jam : undefined, friend: /^[A-Za-z0-9-]{8,60}$/.test(friend) ? friend : undefined });
  }, []);
  if (!what) return <Page title="One moment" body="Reading the link." />;
  if (what.jam) return <Page title={`Join the Jam ${what.jam}`} body="One room, one song, the same second for everyone. Open it in Groove, or type the code there under Listen together." open={`groove://jam/${what.jam}`} />;
  if (what.friend) return <Page title="Add a friend on Groove" body="Open their profile in Groove and send a request." open={`groove://friend/${what.friend}`} />;
  return <Page title="Nothing to open" body="That link isn’t complete. Ask for it again." />;
}
