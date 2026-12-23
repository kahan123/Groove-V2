'use client';

import Link from 'next/link';
import React, { useEffect, useRef, useState } from 'react';
import { mirror, pulse, ripple, Spring, useDrop, usePool, Water } from './water';

export interface Release {
  version: string;
  android: { url: string; file: string; sizeMb: number; sha256: string };
  windows: { url: string | null; file: string; sizeMb: number; sha256: string };
  certDigest: string;
}

function Get({ href, main, name, note }: { href: string; main: boolean; name: string; note: string }) {
  const { ref, press } = useDrop<HTMLAnchorElement>(main);
  return (
    <a ref={ref} {...press} href={href} data-float="0.7" className="relative inline-flex h-[72px] flex-col items-start justify-center rounded-full px-9" style={{ color: main ? 'var(--on-milk)' : 'var(--ink)' }}>
      <b className="text-[20px] font-semibold leading-tight">{name}</b>
      <span className="text-[15px] opacity-70">{note}</span>
    </a>
  );
}
function Downloads({ r }: { r: Release }) {
  const [phone, setPhone] = useState(false);
  useEffect(() => setPhone(/Android/i.test(navigator.userAgent)), []);
  const both = [
    <Get key="a" href={r.android.url} main={phone} name="Get it for Android" note={`${r.version}, ${r.android.sizeMb} MB`} />,
    r.windows.url && <Get key="w" href={r.windows.url} main={!phone} name="Get it for Windows" note={`${r.version}, ${r.windows.sizeMb} MB`} />,
  ];
  return <div className="flex flex-wrap gap-4">{phone ? both : both.reverse()}</div>;
}
function Choice({ label, on, onClick }: { label: string; on: boolean; onClick: () => void }) {
  const { ref, press } = useDrop<HTMLButtonElement>(on);
  return (
    <button ref={ref} {...press} aria-pressed={on} onClick={onClick} data-float="0.7" className="relative h-[54px] rounded-full px-7 text-[18px] font-semibold" style={{ color: on ? 'var(--on-milk)' : 'var(--ink)' }}>
      {label}
    </button>
  );
}

/** The dish from the app's Sound page. */
function Dish({ mood }: { mood: 'as' | 'slow' | 'fast' }) {
  const s = useRef({ thick: new Spring(0, 26, 9), fizz: new Spring(0, 26, 9), k: 0, wait: 0, now: [3, 5], next: [4, 8] });
  s.current.thick.to = mood === 'slow' ? 1 : 0;
  s.current.fizz.to = mood === 'fast' ? 1 : 0;
  const ref = usePool<HTMLDivElement>({ kind: 'shake', a: [3, 5, 0.6, 0], b: [4, 8, 0, 0] }, (p, _, dt) => {
    const c = s.current;
    c.wait += dt;
    if (c.k === 0 && c.wait > (mood === 'fast' ? 1500 : mood === 'slow' ? 3600 : 2600)) {
      c.next = [2 + ((c.now[0] + 1) % 5), 3 + ((c.now[1] + 3) % 8)];
      c.k = 0.001;
      c.wait = 0;
    }
    if (c.k > 0 && (c.k += dt / 620) >= 1) {
      c.now = c.next;
      c.k = 0;
    }
    p.a = [c.now[0], c.now[1], 0.5 + pulse.hit * 0.6, c.thick.step(dt)];
    p.b = [c.next[0], c.next[1], c.k * c.k * (3 - 2 * c.k), c.fizz.step(dt)];
  });
  return <div ref={ref} className="mx-auto aspect-square w-full max-w-[520px]" aria-hidden />;
}
/** Two people's music, as two liquids. Drag across to mix them. */
function Globe() {
  const mix = useRef(new Spring(0.06, 16, 5));
  const ref = usePool<HTMLDivElement>({ kind: 'mix', a: [0.5, 0.06, 0, 0], b: [0.98, 0.55, 0.16, 0] }, (p, _, dt) => {
    p.a[1] = mix.current.step(dt);
    p.a[2] = Math.min(1.4, Math.abs(mix.current.v) * 1.6);
  });
  return (
    <div
      ref={ref}
      className="mx-auto aspect-square w-full max-w-[520px] cursor-grab touch-pan-y"
      role="img"
      aria-label="Two coloured liquids in a glass globe. Moving across it mixes them."
      onPointerMove={(e) => {
        const r = e.currentTarget.getBoundingClientRect();
        mix.current.to = 0.04 + Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)) * 0.96;
      }}
    />
  );
}
function Part({ title, body, children, flip, extra }: { title: string; body: string; children: React.ReactNode; flip?: boolean; extra?: React.ReactNode }) {
  return (
    <section className="mx-auto grid min-h-[92svh] max-w-[1280px] items-center gap-12 px-[clamp(22px,5vw,80px)] py-16 lg:grid-cols-2">
      <div className={flip ? 'lg:order-2' : ''} data-float="0.5">
        <h2 className="hk m-0 max-w-[13ch] text-[clamp(46px,6.4vw,104px)]" style={{ textWrap: 'balance' }}>
          {title}
        </h2>
        <p className="m-0 mt-5 max-w-[42ch] text-[clamp(18px,1.6vw,22px)] ink2">{body}</p>
        {extra && <div className="mt-7 flex flex-wrap gap-3">{extra}</div>}
      </div>
      {children}
    </section>
  );
}
/** The app itself, on sample songs. On a phone it opens full size. */
function TryIt() {
  const [on, setOn] = useState(false);
  const box = useRef<HTMLDivElement>(null);
  const { ref, press } = useDrop<HTMLButtonElement>(true);
  return (
    <div ref={box} className="mx-auto w-full max-w-[400px]">
      <div className="phone relative aspect-[412/872] w-full overflow-hidden rounded-[56px]">
        {on ? (
          <iframe src="/app/index.html" title="Groove, with sample songs" className="absolute inset-0 h-full w-full border-0" allow="autoplay" />
        ) : (
          <span className="absolute inset-0 grid place-items-center">
            <button
              ref={ref}
              {...press}
              className="relative h-[64px] rounded-full px-9 text-[20px] font-semibold"
              style={{ color: 'var(--on-milk)' }}
              onClick={(e) => {
                ripple(e.clientX, e.clientY, 2);
                if (innerWidth < 700) location.href = '/app/index.html';
                else setOn(true);
              }}
            >
              Open the app
            </button>
          </span>
        )}
      </div>
    </div>
  );
}

const MORE: [string, string][] = [
  ['Bring your playlists', 'Paste a link from Spotify, YouTube, Apple Music or JioSaavn and Groove finds the songs.'],
  ['Words you can use', 'They light up with the singer. Tap a line to go there, translate it, ask what it means, or sing along for points.'],
  ['Hooks', 'The best part of song after song, pulled up like waves.'],
  ['Jam', 'Join with a QR code, add songs and vote. Everyone hears the same second.'],
  ['Groove AI', 'Describe an evening, or draw its mood, and get the playlist for it.'],
  ['One song into the next', 'Songs mix on the beat like a DJ set. Albums stay as they were made.'],
  ['Carry on anywhere', 'Leave a song on your phone and pick it up on your PC at the same second.'],
  ['Blend', 'One playlist from what you and your friends love, new every week.'],
  ['Your year', 'Your top songs, artists and minutes, as pictures you can send.'],
  ['Without internet', 'Save songs and playlists to the device, or let Groove keep the ones you play most.'],
];
export function Site({ release: r }: { release: Release }) {
  const [mood, setMood] = useState<'as' | 'slow' | 'fast'>('as');
  // The covers drift by themselves until you take hold of them.
  const hand = useRef<{ x: number; p: number } | null>(null);
  useEffect(() => {
    const id = setInterval(() => {
      const m = mirror();
      if (m && !hand.current && scrollY < innerHeight * 0.5 && !document.hidden) m.pos.to = Math.round(m.pos.to) + 1;
    }, 3400);
    return () => clearInterval(id);
  }, []);
  return (
    <Water>
      <section
        className="relative flex min-h-[100svh] cursor-grab touch-pan-y select-none flex-col justify-between px-[clamp(22px,5vw,80px)] pb-12 pt-8 active:cursor-grabbing"
        onPointerDown={(e) => {
          if ((e.target as HTMLElement).closest('a')) return;
          hand.current = { x: e.clientX, p: mirror()?.pos.x || 0 };
        }}
        onPointerMove={(e) => {
          const m = mirror();
          if (hand.current && m) m.pos.to = hand.current.p - ((e.clientX - hand.current.x) / innerHeight) * 2.2;
        }}
        onPointerUp={() => {
          const m = mirror();
          if (m) m.pos.to = Math.round(m.pos.to);
          hand.current = null;
        }}
        onPointerLeave={() => void (hand.current = null)}
      >
        <h1 className="hk m-0 text-[clamp(96px,21vw,340px)] !leading-[.8]" data-float="0.6">
          Groove
        </h1>
        <div data-float="0.5">
          <p className="m-0 mb-6 max-w-[24ch] text-[clamp(24px,2.6vw,38px)] font-medium leading-[1.15]">A free music app where everything is water.</p>
          <Downloads r={r} />
        </div>
      </section>

      <Part title="This is the app. Touch it." body="Every screen works here, with sample songs. Drag the covers along, open a playlist and put your hand in the water.">
        <TryIt />
      </Part>
      <Part
        flip
        title={mood === 'slow' ? 'Slowed, it turns to honey' : mood === 'fast' ? 'Faster, it fizzes' : 'Your song shakes the liquid'}
        body="The Sound page is a dish of water standing on the speaker. Slow a song down, speed it up, add bass, or push the singer back and sing it yourself."
        extra={
          <>
            <Choice label="As it was made" on={mood === 'as'} onClick={() => setMood('as')} />
            <Choice label="Slowed" on={mood === 'slow'} onClick={() => setMood('slow')} />
            <Choice label="Nightcore" on={mood === 'fast'} onClick={() => setMood('fast')} />
          </>
        }
      >
        <Dish mood={mood} />
      </Part>
      <Part title="You and a friend, mixed" body="Blend pours what you both love into one playlist and tells you how alike you are. Move across the globe to stir it.">
        <Globe />
      </Part>

      <section className="mx-auto max-w-[1280px] px-[clamp(22px,5vw,80px)] py-20">
        <div className="grid gap-x-20 gap-y-12 md:grid-cols-2">
          {MORE.map(([a, b]) => (
            <div key={a} data-float="0.7">
              <h3 className="hk m-0 text-[clamp(32px,3.6vw,54px)]">{a}</h3>
              <p className="m-0 mt-1.5 max-w-[40ch] text-[19px] ink2">{b}</p>
            </div>
          ))}
        </div>
      </section>
      <section className="mx-auto flex min-h-[70svh] max-w-[1280px] flex-col justify-center px-[clamp(22px,5vw,80px)] py-20">
        <h2 className="hk m-0 mb-9 text-[clamp(60px,10vw,170px)]" data-float="0.5">
          Dive in
        </h2>
        <Downloads r={r} />
        <details className="mt-8 max-w-[760px] text-[16px] ink2">
          <summary className="cursor-pointer">Check your download</summary>
          <p className="break-all">Android: {r.android.sha256}</p>
          <p className="break-all">Windows: {r.windows.sha256}</p>
        </details>
      </section>
      <Footer version={r.version} />
    </Water>
  );
}

export function Logo({ size = 28 }: { size?: number }) {
  return (
    <svg viewBox="0 0 40 40" width={size} height={size} aria-hidden fill="none" stroke="currentColor" strokeWidth="2.4">
      <ellipse cx="20" cy="24" rx="17" ry="8" opacity=".45" />
      <ellipse cx="20" cy="24" rx="10" ry="4.7" opacity=".75" />
      <path d="M20 5c3.6 5 5.4 7.8 5.4 10.5a5.4 5.4 0 0 1-10.8 0C14.600 12.800 16.400 10 20 5Z" fill="currentColor" stroke="none" />
    </svg>
  );
}
export function Footer({ version }: { version: string }) {
  const day = () => {
    const t = document.documentElement.dataset.theme === 'light' ? 'dark' : 'light';
    document.documentElement.dataset.theme = t;
    try {
      localStorage.setItem('groove-theme', t);
    } catch {
      /* Private window. */
    }
  };
  return (
    <footer className="relative mx-auto flex max-w-[1280px] flex-wrap items-center gap-x-7 gap-y-2 px-[clamp(22px,5vw,80px)] pb-10 pt-6 text-[16.5px]">
      <b className="hk text-[24px]">Groove</b>
      <span className="ink2 tnum">{version}</span>
      <span className="flex-1" />
      <button className="ink2 underline underline-offset-4" onClick={day}>
        Night or daylight
      </button>
      <Link href="/privacy" className="ink2 underline underline-offset-4">
        Privacy
      </Link>
      <Link href="/terms" className="ink2 underline underline-offset-4">
        Terms
      </Link>
    </footer>
  );
}
