'use client';

import React, { useEffect, useRef, useState } from 'react';
import { gsap } from 'gsap';
import { ScrollTrigger } from 'gsap/ScrollTrigger';
import { SONGS } from '../lib/band';
import { Card } from './card';
import { band, ripple, useTick } from './water';

const still = () => matchMedia('(prefers-reduced-motion: reduce)').matches;

/* ------------------------------------------------------------------ words with the singer */
/** Two bars a line. When the band plays it's that song's words, in time; otherwise they run by themselves. */
export function Words() {
  const [at, setAt] = useState({ song: 2, line: 0 });
  const live = useRef({ beat: 0, base: 0, seen: false, word: -1 });
  const box = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const io = new IntersectionObserver(([e]) => void (live.current.seen = e.isIntersecting));
    io.observe(box.current!);
    return () => io.disconnect();
  }, []);
  useTick((dt) => {
    const l = live.current;
    if (!l.seen) return;
    const b = band();
    const song = b.mixing?.to ?? b.index;
    if (b.playing) l.beat = b.beat + l.base;
    else l.beat += (dt / 60_000) * SONGS[song].bpm;
    const line = Math.floor(l.beat / 8) % 4;
    if (song !== at.song || line !== at.line) {
      l.word = -1;
      setAt({ song, line });
      return;
    }
    const spans = box.current!.querySelectorAll<HTMLElement>('.now i');
    const word = Math.floor(((l.beat % 8) / 6.4) * (spans.length / 2));
    if (word === l.word) return;
    l.word = word;
    spans.forEach((s, i) => s.classList.toggle('lit', i % (spans.length / 2) <= word));
  });
  const words = SONGS[at.song].words;
  const line = (k: number) => words[(k + 4) % 4];
  const go = (k: number) => {
    const l = live.current;
    const want = ((k + 4) % 4) * 8;
    if (band().playing) l.base += want - (l.beat % 32);
    else l.beat = want;
  };
  const now = line(at.line).split(' ');
  const lit = (
    <>
      {now.map((w, i) => (
        <React.Fragment key={i}>
          <i>{w}</i>{' '}
        </React.Fragment>
      ))}
    </>
  );
  return (
    <section ref={box} className="words mx-auto flex min-h-[92svh] max-w-[1280px] flex-col items-center justify-center px-[clamp(20px,5vw,80px)] py-16 text-center">
      <button type="button" onClick={() => go(at.line - 1)} className="side hk">
        {line(at.line - 1)}
      </button>
      <div className="now hk" key={`${at.song}-${at.line}`}>
        <p>{lit}</p>
        <p className="under" aria-hidden>
          {lit}
        </p>
      </div>
      <button type="button" onClick={() => go(at.line + 1)} className="side hk next">
        {line(at.line + 1)}
      </button>
      <h2 className="hk m-0 mt-14 text-[clamp(28px,3vw,44px)]">Words that keep up with the singer</h2>
      <p className="m-0 mt-3 max-w-[52ch] text-[clamp(17px,1.5vw,20px)] ink2">Tap a line to go there, translate it, ask what it means, or send it to someone. If a line is early or late, move it once and it stays right.</p>
    </section>
  );
}

/* ------------------------------------------------------------------ from the phone to the PC */
export function Carry({ cover }: { cover: (i: number) => string }) {
  const root = useRef<HTMLElement>(null);
  const [art, setArt] = useState('');
  useEffect(() => setArt(cover(1)), [cover]);
  useEffect(() => {
    gsap.registerPlugin(ScrollTrigger);
    const q = gsap.utils.selector(root);
    const mm = gsap.matchMedia();
    mm.add('(prefers-reduced-motion: no-preference)', () => {
      const song = q('.song')[0];
      const mid = (el: Element) => {
        const a = el.getBoundingClientRect();
        const b = q('.stage')[0].getBoundingClientRect();
        return { x: a.left - b.left + a.width / 2, y: a.top - b.top + a.height / 2 };
      };
      const from = () => mid(q('.dev-phone')[0]);
      const to = () => mid(q('.dev-pc')[0]);
      let landed = false;
      const tl = gsap.timeline({
        defaults: { ease: 'none' },
        scrollTrigger: {
          trigger: root.current,
          start: 'top top',
          end: 'bottom bottom',
          scrub: 0.5,
          invalidateOnRefresh: true,
          onUpdate: (s) => {
            const now = s.progress > 0.66;
            if (now === landed) return;
            landed = now;
            const r = q(now ? '.dev-pc' : '.dev-phone')[0].getBoundingClientRect();
            ripple(r.left + r.width / 2, r.top + r.height / 2, 2);
          },
        },
      });
      gsap.set(song, { xPercent: -50, yPercent: -50 });
      tl.fromTo(song, { x: () => from().x, y: () => from().y, scale: 0.7, autoAlpha: 0 }, { scale: 1, autoAlpha: 1, duration: 0.14 }, 0.14)
        .to(q('.dev-phone img'), { filter: 'brightness(.42) saturate(.6)', duration: 0.16 }, 0.2)
        .to(song, { x: () => to().x, duration: 0.42, ease: 'sine.inOut' }, 0.28)
        .to(song, { y: () => Math.min(from().y, to().y) - 150, duration: 0.21, ease: 'sine.out' }, 0.28)
        .to(song, { y: () => to().y, duration: 0.21, ease: 'sine.in' }, 0.49)
        .to(song, { rotation: 18, duration: 0.21 }, 0.28)
        .to(song, { rotation: 0, duration: 0.21 }, 0.49)
        .to(song, { scale: 1.7, autoAlpha: 0, duration: 0.1 }, 0.7)
        .fromTo(q('.dev-pc .lit'), { opacity: 0 }, { opacity: 1, duration: 0.14 }, 0.68)
        .fromTo(q('.said'), { autoAlpha: 0, y: 16 }, { autoAlpha: 1, y: 0, duration: 0.1 }, 0.76)
        .to({}, { duration: 0.12 });
    });
    return () => mm.revert();
  }, []);
  return (
    <section ref={root} className="carry relative">
      <div className="stage sticky top-0 mx-auto flex h-[100svh] max-w-[1360px] flex-col justify-center gap-[clamp(20px,4vh,44px)] overflow-hidden px-[clamp(20px,5vw,80px)]">
        <div>
          <h2 className="hk m-0 max-w-[15ch] text-[clamp(38px,5.4vw,84px)]">Leave it on your phone, pick it up on your PC</h2>
          <p className="m-0 mt-3 max-w-[46ch] text-[clamp(17px,1.5vw,21px)] ink2">Likes, playlists and history follow you. So does the song you’re in, at the same second.</p>
        </div>
        <div className="devices">
          <div className="dev-phone phone">
            <img src="/img/phone-player.webp" alt="Paper Lanterns playing on a phone" loading="lazy" />
          </div>
          <div className="dev-pc phone">
            <img src="/img/pc-home.webp" alt="Groove on Windows" loading="lazy" />
            <img src="/img/pc-player.webp" alt="The same song, now playing on Windows" className="lit" loading="lazy" />
          </div>
          <p className="said">Carrying on from your phone, 0:04</p>
        </div>
        <img src={art || undefined} alt="" className="song" />
      </div>
    </section>
  );
}

/* ------------------------------------------------------------------ Jam */
const PEOPLE: [string, string][] = [
  ['You', '152 62%'],
  ['Asha', '18 70%'],
  ['Ravi', '205 72%'],
  ['Meera', '286 56%'],
  ['Zoya', '340 66%'],
];
const FEEL = ['🔥', '💜', '⚡', '🎧'];
export function Jam() {
  const root = useRef<HTMLElement>(null);
  const [here, setHere] = useState(1);
  const [votes, setVotes] = useState([3, 2, 1]);
  const [mine, setMine] = useState(-1);
  useEffect(() => {
    let id = 0;
    const io = new IntersectionObserver(([e]) => {
      clearInterval(id);
      if (e.isIntersecting) id = window.setInterval(() => setHere((n) => (n < PEOPLE.length ? n + 1 : n)), still() ? 1 : 850);
    }, { threshold: 0.35 });
    io.observe(root.current!);
    return () => (clearInterval(id), io.disconnect());
  }, []);
  const feel = (e: React.MouseEvent, emoji: string) => {
    ripple(e.clientX, e.clientY, 1.6);
    if (still()) return;
    const s = document.createElement('span');
    s.className = 'plop';
    s.textContent = emoji;
    document.body.append(s);
    gsap.set(s, { left: e.clientX, top: e.clientY, xPercent: -50, yPercent: -50 });
    gsap
      .timeline({ onComplete: () => s.remove() })
      .fromTo(s, { scale: 0.4 }, { scale: 1.5, y: -150 - Math.random() * 90, x: (Math.random() - 0.5) * 120, rotation: (Math.random() - 0.5) * 60, duration: 0.7, ease: 'power2.out' })
      .to(s, { y: 30, scale: 0.7, opacity: 0, duration: 0.6, ease: 'power2.in' });
  };
  const order = [1, 0, 4].map((i, k) => ({ song: SONGS[i], k, v: votes[k] })).sort((a, b) => b.v - a.v);
  return (
    <section ref={root} className="mx-auto grid min-h-[92svh] max-w-[1280px] items-center gap-12 px-[clamp(20px,5vw,80px)] py-16 lg:grid-cols-2">
      <div className="lg:order-2">
        <h2 className="hk m-0 max-w-[12ch] text-[clamp(44px,6.4vw,100px)]">Everyone hears the same second</h2>
        <p className="m-0 mt-5 max-w-[42ch] text-[clamp(18px,1.6vw,22px)] ink2">Start a Jam and let people in with a code. They add songs and vote on what’s next, from wherever they are.</p>
      </div>
      <Card level="34%" className="jam">
        <div className="flex items-baseline justify-between gap-4">
          <b className="hk text-[clamp(30px,3vw,42px)] tracking-[.06em]">K7Q2DX</b>
          <span className="ink2" aria-live="polite">
            {here === 1 ? 'Just you so far' : `${here} people listening`}
          </span>
        </div>
        <div className="people">
          {PEOPLE.slice(0, here).map(([name, h]) => (
            <span key={name}>
              <i style={{ background: `linear-gradient(145deg, hsl(${h} 60%), hsl(${h} 38%))` }}>{name[0]}</i>
              {name}
            </span>
          ))}
        </div>
        <div className="flex justify-center gap-2">
          {FEEL.map((x) => (
            <button key={x} type="button" className="feel" aria-label={`React with ${x}`} onClick={(e) => feel(e, x)}>
              {x}
            </button>
          ))}
        </div>
        <p className="m-0 mt-2 text-[15.5px] ink2">Next, by votes</p>
        <ul>
          {order.map(({ song, k, v }) => (
            <li key={song.title}>
              <span className="min-w-0 flex-1">
                <b>{song.title}</b>
                <span className="ink2">{song.artist}</span>
              </span>
              <button
                type="button"
                className={mine === k ? 'vote on' : 'vote'}
                aria-pressed={mine === k}
                aria-label={`Vote for ${song.title}, ${v} votes`}
                onClick={() => {
                  setVotes((o) => o.map((n, i) => n + (i === k ? (mine === k ? -1 : 1) : i === mine ? -1 : 0)));
                  setMine(mine === k ? -1 : k);
                }}
              >
                ▲ <span className="tnum">{v}</span>
              </button>
            </li>
          ))}
        </ul>
      </Card>
    </section>
  );
}
