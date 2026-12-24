'use client';

import Link from 'next/link';
import React, { useEffect, useRef, useState } from 'react';
import { SONGS } from '../lib/band';
import { coverUrl } from '../lib/covers';
import { Card } from './card';
import { Qr } from './Qr';
import { Carry, Jam, Words } from './scenes';
import { band, mirror, pulse, ripple, Spring, useDrop, usePool, Water } from './water';

export interface Release {
  version: string;
  android: { url: string; file: string; sizeMb: number; sha256: string };
  windows: { url: string | null; file: string; sizeMb: number; sha256: string };
  certDigest: string;
}
const SITE = 'https://groove-studio-app.vercel.app';

/** What the band is doing, for the parts that show it. */
export function useBand() {
  const [, turn] = useState(0);
  useEffect(() => band().on(() => turn((n) => n + 1)), []);
  const b = typeof window === 'undefined' ? null : band();
  return { index: b ? b.mixing?.to ?? b.index : 2, playing: !!b?.playing, speed: b?.speed ?? 1 };
}

/* ------------------------------------------------------------------ buttons made of water */
const Mark = ({ d, size = 24 }: { d: string; size?: number }) => (
  <svg viewBox="0 0 24 24" width={size} height={size} fill="currentColor" aria-hidden>
    <path d={d} />
  </svg>
);
const PLAY = 'M8.2 5.300c0-1 1.1-1.6 2-1.100l9.6 6.700c.8.6.8 1.7 0 2.200l-9.6 6.700c-.9.5-2-.1-2-1.100z';
const PAUSE = 'M7 4.500h2.600c.5 0 .9.4.9.900v13.200c0 .5-.4.9-.9.900H7a.9.9 0 0 1-.9-.9V5.400c0-.5.4-.9.9-.9zm7.4 0H17c.5 0 .9.4.9.900v13.200c0 .5-.4.9-.9.900h-2.600a.9.9 0 0 1-.9-.9V5.400c0-.5.4-.9.9-.9z';
const NEXT = 'M5 5.300c0-1 1.1-1.5 1.9-1l8.6 6.700c.7.5.7 1.5 0 2l-8.6 6.700c-.8.5-1.9 0-1.9-1zM17.5 4.500h1.400c.4 0 .7.3.7.700v13.600c0 .4-.3.7-.7.700h-1.400a.7.7 0 0 1-.7-.7V5.200c0-.4.3-.7.7-.7z';

export function Pill({ main, children, className = '', href, onClick, label, pressed }: { main?: boolean; children: React.ReactNode; className?: string; href?: string; onClick?: (e: React.MouseEvent) => void; label?: string; pressed?: boolean }) {
  const { ref, press } = useDrop<HTMLElement>(!!main);
  const El = (href ? 'a' : 'button') as React.ElementType;
  return (
    <El ref={ref} {...press} href={href} type={href ? undefined : 'button'} onClick={onClick} aria-label={label} aria-pressed={pressed} className={`pill ${main ? 'main' : ''} ${className}`}>
      {children}
    </El>
  );
}
function Downloads({ r }: { r: Release }) {
  const [phone, setPhone] = useState(false);
  useEffect(() => setPhone(/Android/i.test(navigator.userAgent)), []);
  const one = (name: string, f: { url: string | null; sizeMb: number }, main: boolean) =>
    f.url && (
      <Pill key={name} href={f.url} main={main} className="get">
        <b>{name}</b>
        <span className="tnum">
          {r.version}, {f.sizeMb} MB
        </span>
      </Pill>
    );
  const both = [one('Android', r.android, phone), one('Windows', r.windows, !phone)];
  return <div className="flex flex-wrap gap-3 sm:gap-4">{phone ? both : both.reverse()}</div>;
}

/* ------------------------------------------------------------------ the first screen */
/** The covers on the water are the band's songs: the one in front is the one that plays. */
function Shelf({ r }: { r: Release }) {
  const now = useBand();
  const song = SONGS[now.index];
  const hand = useRef<{ x: number; p: number; moved: boolean } | null>(null);
  const n = SONGS.length;
  // Whatever changes the song (a button, a mix, the end of one) brings its cover to the front.
  useEffect(() => {
    const m = mirror();
    if (!m || hand.current) return;
    const at = Math.round(m.pos.to);
    let d = (((now.index - at) % n) + n) % n;
    if (d > n / 2) d -= n;
    m.pos.to = at + d;
  }, [now.index, n]);
  // Until somebody plays something, the covers drift by themselves.
  useEffect(() => {
    const id = setInterval(() => !band().playing && !hand.current && scrollY < innerHeight * 0.5 && !document.hidden && band().next(), 3800);
    return () => clearInterval(id);
  }, []);
  return (
    <section
      className="shelf relative flex min-h-[100svh] cursor-grab touch-pan-y select-none flex-col justify-between px-[clamp(20px,5vw,80px)] pb-[clamp(28px,5vh,52px)] pt-[clamp(70px,9vh,84px)] active:cursor-grabbing lg:pt-8"
      onPointerDown={(e) => {
        if ((e.target as HTMLElement).closest('a,button')) return;
        hand.current = { x: e.clientX, p: mirror()?.pos.x || 0, moved: false };
      }}
      onPointerMove={(e) => {
        const m = mirror();
        const h = hand.current;
        if (!h || !m) return;
        if (Math.abs(e.clientX - h.x) > 6) h.moved = true;
        if (h.moved) m.pos.to = h.p - ((e.clientX - h.x) / innerHeight) * 2.2;
      }}
      onPointerUp={() => {
        const m = mirror();
        const h = hand.current;
        hand.current = null;
        if (!m || !h?.moved) return;
        m.pos.to = Math.round(m.pos.to);
        band().go((((m.pos.to % n) + n) % n) as number);
      }}
      onPointerCancel={() => void (hand.current = null)}
      onPointerLeave={() => void (hand.current = null)}
    >
      <h1 className="hk m-0 text-[clamp(92px,21vw,330px)] !leading-[.8]">Groove</h1>
      <div className="flex flex-col gap-7 lg:flex-row lg:items-end lg:justify-between">
        <div className="order-2 lg:order-1">
          <p className="m-0 mb-5 max-w-[24ch] text-[clamp(21px,2.6vw,38px)] font-medium leading-[1.15]">A free music app where everything is water.</p>
          <Downloads r={r} />
        </div>
        <div className="order-1 flex items-center justify-between gap-6 lg:order-2 lg:justify-end">
          <div className="min-w-0 lg:text-right" aria-live="polite">
            <b className="hk block text-[clamp(26px,2.5vw,38px)]">{song.title}</b>
            <span className="text-[17px] ink2">{song.artist}</span>
          </div>
          <div className="flex flex-none items-center gap-1">
            <button type="button" className="icon max-sm:hidden" aria-label="Previous song" onClick={() => band().previous()}>
              <span style={{ transform: 'scaleX(-1)' }}>
                <Mark d={NEXT} />
              </span>
            </button>
            <Pill
              main
              className="round"
              label={now.playing ? 'Pause' : 'Play'}
              onClick={(e) => {
                ripple(e.clientX || innerWidth * 0.7, e.clientY || innerHeight * 0.6, 2.4);
                void band().toggle();
              }}
            >
              <Mark d={now.playing ? PAUSE : PLAY} size={30} />
            </Pill>
            <button type="button" className="icon" aria-label="Next song" onClick={() => band().next()}>
              <Mark d={NEXT} />
            </button>
          </div>
        </div>
      </div>
    </section>
  );
}

/* ------------------------------------------------------------------ parts */
function Part({ title, body, children, flip, extra, id }: { title: string; body: string; children: React.ReactNode; flip?: boolean; extra?: React.ReactNode; id?: string }) {
  return (
    <section id={id} className="mx-auto grid min-h-[92svh] max-w-[1280px] items-center gap-12 px-[clamp(20px,5vw,80px)] py-16 lg:grid-cols-2">
      <div className={flip ? 'lg:order-2' : ''}>
        <h2 className="hk m-0 max-w-[13ch] text-[clamp(44px,6.4vw,100px)]" style={{ textWrap: 'balance' }}>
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
  const frame = useRef<HTMLDivElement>(null);
  const [k, setK] = useState(1);
  useEffect(() => {
    const o = new ResizeObserver(([e]) => setK(e.contentRect.width / 412));
    o.observe(frame.current!);
    return () => o.disconnect();
  }, []);
  return (
    <div ref={frame} className="phone relative mx-auto aspect-[412/872] w-[min(400px,86vw,calc(84svh*412/872))] overflow-hidden rounded-[clamp(38px,5vw,54px)]">
      {on ? (
        <iframe src="/app/index.html" title="Groove, with sample songs" className="absolute left-0 top-0 h-[872px] w-[412px] origin-top-left border-0" style={{ transform: `scale(${k})` }} allow="autoplay" />
      ) : (
        <>
          <img src="/img/phone-home.webp" alt="Groove's Home: covers standing on dark water, with Paper Lanterns in front" className="absolute inset-0 h-full w-full object-cover" loading="lazy" />
          <button
            type="button"
            className="open"
            onClick={(e) => {
              ripple(e.clientX, e.clientY, 2);
              if (band().playing) void band().toggle();
              if (innerWidth < 700) location.href = '/app/index.html';
              else setOn(true);
            }}
          >
            <span>Open the app</span>
          </button>
        </>
      )}
    </div>
  );
}
/** The dish from the app's Sound page, shaken by what the band plays. */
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
  return <div ref={ref} className="dish mx-auto aspect-square w-full max-w-[520px]" aria-hidden />;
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
      className="dish mx-auto aspect-square w-full max-w-[520px] cursor-grab touch-pan-y"
      role="img"
      aria-label="Two coloured liquids in a glass globe. Moving across it mixes them."
      onPointerMove={(e) => {
        const r = e.currentTarget.getBoundingClientRect();
        mix.current.to = 0.04 + Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)) * 0.96;
      }}
    />
  );
}

const MORE: [string, string, string, string][] = [
  ['Bring your playlists', 'Paste a link from Spotify, YouTube, Apple Music or JioSaavn and Groove finds the songs.', '72 205 146', '58%'],
  ['Hooks', 'The best part of song after song. Pull up and the next one washes in.', '240 110 172', '44%'],
  ['Groove AI', 'Describe an evening, or draw its mood, and get the playlist for it.', '164 118 244', '66%'],
  ['One song into the next', 'Songs mix on the beat like a DJ set. Albums stay as they were made.', '240 176 66', '38%'],
  ['Sing along', 'The voice steps back, the words light up, and you get points for being on time.', '232 92 84', '52%'],
  ['Friends and messages', 'See what they’re hearing right now, and send a song or just its best lines.', '74 160 240', '61%'],
  ['Your year', 'Your top songs, artists and minutes, as pictures you can send.', '70 200 214', '47%'],
  ['Without internet', 'Save songs to the device. Everything you opened before is still there too.', '176 196 76', '55%'],
];

function Get({ r }: { r: Release }) {
  const [phone, setPhone] = useState(true);
  useEffect(() => setPhone(/Android|iPhone|iPad/i.test(navigator.userAgent)), []);
  const android = (
    <Card key="a" level="46%" tone="72 205 146" className="get-card">
      <h3 className="hk">Android</h3>
      <p className="ink2">Android 8 or newer, phones and tablets.</p>
      <a className="btn-main" href={r.android.url}>
        Download, {r.android.sizeMb} MB
      </a>
      <ol>
        <li>Open the file when it has arrived.</li>
        <li>If your phone asks, allow your browser to install apps.</li>
        <li>Sign in with Google or an email address.</li>
      </ol>
      {!phone && (
        <div className="qr">
          <Qr text={`${SITE}/#download`} size={132} label="A code that opens this page on your phone" />
          <span className="ink2">Point your phone’s camera here to get it straight onto your phone.</span>
        </div>
      )}
    </Card>
  );
  const windows = r.windows.url && (
    <Card key="w" level="46%" tone="74 160 240" className="get-card">
      <h3 className="hk">Windows</h3>
      <p className="ink2">Windows 10 and 11, 64-bit.</p>
      <a className="btn-main" href={r.windows.url}>
        Download, {r.windows.sizeMb} MB
      </a>
      <ol>
        <li>Run the installer.</li>
        <li>Windows may say it doesn’t know the app. Choose More info, then Run anyway.</li>
        <li>Sign in with the same account as on your phone, and your library is there.</li>
      </ol>
    </Card>
  );
  return (
    <section id="download" className="mx-auto max-w-[1280px] scroll-mt-10 px-[clamp(20px,5vw,80px)] py-24">
      <h2 className="hk m-0 text-[clamp(64px,10vw,160px)]">Dive in</h2>
      <p className="m-0 mb-9 mt-4 max-w-[46ch] text-[clamp(18px,1.6vw,22px)] ink2">Version {r.version}. Songs start sooner, pages you’ve seen open at once, and there’s a new widget for your home screen.</p>
      <div className="grid gap-4 lg:grid-cols-2">{phone ? [android, windows] : [windows, android]}</div>
      <details className="mt-6 max-w-[860px] text-[15.5px] ink2">
        <summary className="cursor-pointer">Check your download (SHA-256)</summary>
        <p className="break-all">Android: {r.android.sha256}</p>
        <p className="break-all">Windows: {r.windows.sha256}</p>
      </details>
    </section>
  );
}

function Maker() {
  return (
    <section className="mx-auto max-w-[1280px] px-[clamp(20px,5vw,80px)] pb-20">
      <Card level="38%" className="flex flex-wrap items-center gap-x-8 gap-y-5 p-[clamp(20px,3vw,36px)]">
        <img src="/img/maker.webp" alt="Kahan Sanghani" width={132} height={132} className="maker" loading="lazy" />
        <div className="min-w-[240px] flex-1">
          <h2 className="hk m-0 text-[clamp(28px,3vw,42px)]">Made by Kahan Sanghani</h2>
          <p className="m-0 mt-2 max-w-[52ch] text-[18px] ink2">Full stack developer in Rajkot, India. Both apps, the server and this page.</p>
          <p className="links">
            <a href="https://kahan-sanghani.me">Portfolio</a>
            <a href="https://github.com/kahan123">GitHub</a>
            <a href="https://www.linkedin.com/in/kahan-sanghani-974388363/">LinkedIn</a>
            <a href="mailto:krishsangghani@gmail.com">Email</a>
          </p>
        </div>
      </Card>
    </section>
  );
}

export function Site({ release: r }: { release: Release }) {
  const now = useBand();
  const mood = now.speed < 0.95 ? 'slow' : now.speed > 1.05 ? 'fast' : 'as';
  const set = (pace: number) => () => {
    band().pace(pace);
    if (!band().playing) void band().toggle();
  };
  return (
    <Water>
      <nav className="top" aria-label="Main">
        <a href="#try">Try it</a>
        <a href="#download">Download</a>
        <Day />
      </nav>
      <Shelf r={r} />
      <Part id="try" title="This is the app. Touch it." body="Every screen works here, with sample songs. Drag the covers along, open a playlist and put your hand in the water.">
        <TryIt />
      </Part>
      <Words />
      <Part
        flip
        title={mood === 'slow' ? 'Slowed, it turns to honey' : mood === 'fast' ? 'Faster, it fizzes' : 'Your song shakes the liquid'}
        body="The Sound page is a dish of water standing on the speaker. Slow a song down, speed it up, add bass, or push the singer back and sing it yourself."
        extra={
          <>
            <Pill main={mood === 'as'} pressed={mood === 'as'} onClick={set(1)}>As it was made</Pill>
            <Pill main={mood === 'slow'} pressed={mood === 'slow'} onClick={set(0.84)}>Slowed</Pill>
            <Pill main={mood === 'fast'} pressed={mood === 'fast'} onClick={set(1.22)}>Nightcore</Pill>
          </>
        }
      >
        <Dish mood={mood} />
      </Part>
      <Carry cover={coverUrl} />
      <Jam />
      <Part title="You and a friend, mixed" body="Blend pours what you both love into one playlist and tells you how alike you are. Move across the globe to stir it.">
        <Globe />
      </Part>
      <section className="mx-auto max-w-[1280px] px-[clamp(20px,5vw,80px)] py-16">
        <h2 className="hk m-0 mb-9 text-[clamp(40px,5.6vw,84px)]">And in the deep end</h2>
        <div className="grid grid-cols-2 gap-2.5 sm:gap-3 lg:grid-cols-4">
          {MORE.map(([a, b, tone, level]) => (
            <Card key={a} tone={tone} level={level} className="more">
              <h3 className="hk">{a}</h3>
              <p>{b}</p>
            </Card>
          ))}
        </div>
      </section>
      <Get r={r} />
      <Maker />
      <Footer version={r.version} />
    </Water>
  );
}

export function Logo({ size = 28 }: { size?: number }) {
  return (
    <svg viewBox="0 0 40 40" width={size} height={size} aria-hidden fill="none" stroke="currentColor" strokeWidth="2.4">
      <ellipse cx="20" cy="24" rx="17" ry="8" opacity=".45" />
      <ellipse cx="20" cy="24" rx="10" ry="4.7" opacity=".75" />
      <path d="M20 5c3.6 5 5.4 7.8 5.4 10.500a5.4 5.4 0 0 1-10.8 0C14.6 12.8 16.4 10 20 5Z" fill="currentColor" stroke="none" />
    </svg>
  );
}
/** Night or daylight, the same two looks as the apps. */
function Day() {
  const [day, setDay] = useState(false);
  useEffect(() => setDay(document.documentElement.dataset.theme === 'light'), []);
  return (
    <button
      type="button"
      className="icon"
      aria-label={day ? 'Switch to night' : 'Switch to daylight'}
      onClick={() => {
        const t = day ? 'dark' : 'light';
        document.documentElement.dataset.theme = t;
        setDay(!day);
        try {
          localStorage.setItem('groove-theme', t);
        } catch {
          /* Private window. */
        }
      }}
    >
      <Mark d={day ? 'M20.4 14.200A8.6 8.6 0 0 1 9.8 3.600a.7.7 0 0 0-1-.8 9.8 9.8 0 1 0 12.4 12.4.7.7 0 0 0-.8-1z' : 'M12 7.200a4.8 4.8 0 1 0 0 9.6 4.8 4.8 0 0 0 0-9.600zM11 1.800h2v3h-2zM11 19.200h2v3h-2zM1.8 11h3v2h-3zM19.2 11h3v2h-3zM4.1 5.500l1.4-1.4 2.1 2.1-1.4 1.400zM16.4 17.800l1.4-1.4 2.1 2.1-1.4 1.400zM4.1 18.500l2.1-2.1 1.4 1.4-2.1 2.100zM16.4 6.200l2.1-2.1 1.4 1.4-2.1 2.100z'} />
    </button>
  );
}
export function Footer({ version }: { version: string }) {
  return (
    <footer className="relative mx-auto flex max-w-[1280px] flex-wrap items-center gap-x-7 gap-y-2 px-[clamp(20px,5vw,80px)] pb-10 pt-6 text-[16.5px]">
      <b className="hk text-[24px]">Groove</b>
      <span className="ink2 tnum">{version}</span>
      <span className="flex-1" />
      <a href="https://kahan-sanghani.me" className="ink2 underline underline-offset-4">
        By Kahan Sanghani
      </a>
      <Link href="/privacy" className="ink2 underline underline-offset-4">
        Privacy
      </Link>
      <Link href="/terms" className="ink2 underline underline-offset-4">
        Terms
      </Link>
    </footer>
  );
}
