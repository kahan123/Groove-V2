import { isGrooveCover, PorcelainCover } from './cover';
import React, { createContext, useCallback, useContext, useEffect, useLayoutEffect, useRef, useState, type CSSProperties, type ReactNode } from 'react';
import { onFrame } from '../engine/frame';
import { Icon, type IconName } from './icons';
import { Btn, Chip, Field, IconBtn, Modal, Progress, Segmented, Slider, Spinner, Switch } from '../water/parts';
import { Avatar, Confirm, Empty, Label, MenuHost, Mono, SectionHead, SwitchRow, Tag, TextArea, useMenu } from '../water/bits';
export { Avatar, Confirm, Empty, Label, MenuHost, Mono, SectionHead, SwitchRow, Tag, TextArea, useMenu };
export { Btn, Chip, Field, IconBtn, Modal, Progress, Segmented, Slider, Spinner, Switch };

// ------------------------------------------------------------------ helpers
export function fmtTime(ms: number): string {
  if (!Number.isFinite(ms) || ms < 0) ms = 0;
  const s = Math.floor(ms / 1000);
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const ss = String(s % 60).padStart(2, '0');
  return h > 0 ? `${h}:${String(m).padStart(2, '0')}:${ss}` : `${m}:${ss}`;
}
export const songCount = (n: number) => (n === 1 ? '1 song' : `${n} songs`);
export function fmtLong(ms: number): string {
  const m = Math.round(ms / 60000);
  return m >= 60 ? `${Math.floor(m / 60)} h ${String(m % 60).padStart(2, '0')} min` : `${m} min`;
}
export function relTime(ts: number): string {
  if (!ts) return '';
  const d = Date.now() - ts;
  if (d < 60_000) return 'just now';
  const m = Math.floor(d / 60_000);
  if (m < 60) return `${m} min ago`;
  const h = Math.floor(m / 60);
  if (h < 24) return `${h} h ago`;
  const days = Math.floor(h / 24);
  return days < 30 ? `${days} d ago` : new Date(ts).toLocaleDateString();
}
export function fmtBytes(b: number): string {
  if (b < 1024) return `${b} B`;
  if (b < 1024 ** 2) return `${(b / 1024).toFixed(0)} KB`;
  if (b < 1024 ** 3) return `${(b / 1024 ** 2).toFixed(0)} MB`;
  return `${(b / 1024 ** 3).toFixed(1)} GB`;
}
/**
 * A long title in two parts: the song itself, and the small print (film, version, guests).
 * "Tera Mera Rishta - New Version (From \"Awarapan 2\")" → ["Tera Mera Rishta", "New Version · From “Awarapan 2”"]
 */
export function splitTitle(title: string): [string, string] {
  const extra: string[] = [];
  const pipe = title.split(/\s+[|｜]\s+/);
  if (pipe.length > 1 && pipe[0].length > 1) extra.push(...pipe.slice(1).filter((x) => !/^(song|audio|video|lyrics?|full song|official.*)$/i.test(x.trim())));
  let main = (pipe[0].length > 1 ? pipe[0] : title).replace(/\s*[([]([^()[\]]*)[)\]]/g, (whole, inner: string) => {
    if (!/^(from|movie|film|feat|ft|with|prod|lofi|lo-fi|remix|acoustic|live|official|lyric|video|audio|slowed|reprise|unplugged|version|remaster|original|title|theme|ost|music|[a-z]+ (version|mix|remix|edit))\b/i.test(inner.trim())) return whole;
    extra.push(inner.trim());
    return '';
  });
  const cut = main.match(/^(.{2,}?)\s+[-–|]\s+(.{2,})$/);
  if (cut && /version|remix|remaster|lofi|lo-fi|live|edit|mix|acoustic|unplugged|reprise|from|single|slowed|reverb/i.test(cut[2])) {
    main = cut[1];
    extra.unshift(cut[2]);
  }
  main = main.trim();
  return main ? [main, extra.join(' · ').replace(/"([^"]*)"/g, '“$1”')] : [title, ''];
}
export const cx = (...c: (string | false | null | undefined)[]) => c.filter(Boolean).join(' ');

// ------------------------------------------------------------------ buttons













const ART_TONES = ['#292929', '#931910', '#1A1A1A', '#5A5A58', '#3A0E0B', '#A8A8A6'];
function hash(s: string) {
  let h = 0;
  for (let i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) | 0;
  return Math.abs(h);
}
export function placeholderBg(seed: string) {
  const h = hash(seed || 'groove');
  const a = ART_TONES[h % ART_TONES.length];
  const b = ART_TONES[(h >> 3) % ART_TONES.length];
  const c = ART_TONES[(h >> 6) % ART_TONES.length];
  return `radial-gradient(circle at ${30 + (h % 40)}% ${30 + ((h >> 4) % 40)}%, ${b} 0 24%, transparent 25%), radial-gradient(circle at 80% 90%, ${c} 0 30%, transparent 31%), ${a}`;
}

/** Album art with a fallback and a faint printed-sleeve grain. */
export function Art({ url, seed, className = '', style, radius = 14, children, cover, hero, tilt }: { url?: string | null; seed: string; className?: string; style?: React.CSSProperties; radius?: number; children?: React.ReactNode; /** Leans towards the pointer, by this many degrees. */ tilt?: number; /** Lets this cover fly between pages; `hero` is the big one on a page. */ cover?: string; hero?: boolean }) {
  const [failed, setFailed] = useState(false);
  const [loaded, setLoaded] = useState<string | null>(null);
  if (isGrooveCover(url)) return <PorcelainCover recipe={url} className={className} radius={radius} />;
  return (
    <div data-cover={cover} data-hero={hero ? '' : undefined} data-tilt={tilt || undefined} className={cx('relative flex-none overflow-hidden', className)} style={{ borderRadius: radius, background: url && loaded === url ? 'transparent' : placeholderBg(seed), ...style }}>
      {url && !failed && <img src={url} alt="" loading="lazy" onLoad={() => setLoaded(url)} onError={() => setFailed(true)} className="absolute inset-0 h-full w-full object-cover" />}
      <span className="art-tex" />
      {children}
    </div>
  );
}

export function Mosaic({ urls, seed, className = '', radius = 14, cover, hero, tilt }: { urls: (string | null | undefined)[]; seed: string; className?: string; radius?: number; cover?: string; hero?: boolean; tilt?: number }) {
  const u = urls.filter(Boolean) as string[];
  if (u.length < 4) return <Art url={u[0]} seed={seed} className={className} radius={radius} cover={cover} hero={hero} tilt={tilt} />;
  return (
    <div data-cover={cover} data-hero={hero ? '' : undefined} data-tilt={tilt || undefined} className={cx('relative grid grid-cols-2 overflow-hidden flex-none', className)} style={{ borderRadius: radius }}>
      {u.slice(0, 4).map((x, i) => (
        <img key={i} src={x} alt="" loading="lazy" className="h-full w-full object-cover" />
      ))}
      <span className="art-tex" />
    </div>
  );
}

/** Three bars that are really the bass, the voice and the highs of what's playing. */
export function EqBars({ playing, color = 'var(--bronze-ink)', height = 14 }: { playing: boolean; color?: string; height?: number }) {
  const ref = useRef<HTMLSpanElement>(null);
  useEffect(() => {
    const kids = Array.from(ref.current!.children) as HTMLElement[];
    if (!playing) return kids.forEach((k, i) => (k.style.transform = `scaleY(${[0.35, 0.6, 0.28][i]})`));
    const h = [0.3, 0.3, 0.3];
    return onFrame((f) => {
      if (document.hidden) return;
      [f.bass * 0.95 + f.hit * 0.25, f.mid * 1.25, f.treble * 2.2].forEach((v, i) => {
        const want = 0.3 + 0.7 * Math.min(1, v);
        h[i] += (want - h[i]) * 0.35;
        kids[i].style.transform = `scaleY(${h[i].toFixed(3)})`;
      });
    });
  }, [playing]);
  return (
    <span ref={ref} className="eq still" style={{ color, height }}>
      <span style={{ height }} />
      <span style={{ height }} />
      <span style={{ height }} />
    </span>
  );
}



export function Ring({ value, size = 36, stroke = 3, children }: { value: number; size?: number; stroke?: number; children?: React.ReactNode }) {
  const r = (size - stroke) / 2;
  const c = 2 * Math.PI * r;
  return (
    <span className="relative grid flex-none place-items-center" style={{ width: size, height: size }}>
      <svg width={size} height={size} className="absolute inset-0 -rotate-90">
        <circle cx={size / 2} cy={size / 2} r={r} fill="none" stroke="var(--well)" strokeWidth={stroke} />
        <circle cx={size / 2} cy={size / 2} r={r} fill="none" stroke="var(--bronze-ink)" strokeWidth={stroke} strokeLinecap="round" strokeDasharray={c} strokeDashoffset={c * (1 - Math.max(0, Math.min(1, value)))} style={{ transition: 'stroke-dashoffset .5s ease' }} />
      </svg>
      {children}
    </span>
  );
}


export function Skeleton({ w = '100%', h = 16, r = 12, className = '' }: { w?: number | string; h?: number | string; r?: number; className?: string }) {
  return <div className={cx('skeleton', className)} style={{ width: w, height: h, borderRadius: r }} />;
}

// ---- Placeholder layouts shaped like the content that's coming (see .skeleton in index.css).
const SK_W = [72, 48, 86, 60, 78, 42, 66, 90, 54, 70];
const skw = (i: number) => SK_W[((i % SK_W.length) + SK_W.length) % SK_W.length];
const PILL = 999;

export function SkGroup({ children, className = '', dark = false, style }: { children: ReactNode; className?: string; dark?: boolean; style?: CSSProperties }) {
  return (
    <div className={cx('sk-group', dark && 'sk-dark', className)} style={style} aria-busy="true" aria-label="Loading">
      {children}
    </div>
  );
}

/** Song rows: artwork, title, artist, a trailing dot. */
export function SkRows({ count = 7, art = 48 }: { count?: number; art?: number }) {
  return (
    <SkGroup className="flex flex-col gap-4 py-2">
      {Array.from({ length: count }, (_, i) => (
        <div key={i} className="flex items-center gap-4">
          <Skeleton w={art} h={art} r={12} />
          <div className="flex min-w-0 flex-1 flex-col gap-2">
            <Skeleton w={`${skw(i) * 0.7}%`} h={13} r={PILL} />
            <Skeleton w={`${skw(i + 3) * 0.4}%`} h={10} r={PILL} />
          </div>
          <Skeleton w={44} h={10} r={PILL} />
        </div>
      ))}
    </SkGroup>
  );
}

/** A row of covers with titles. */
export function SkRail({ count = 5, size = 160, round = false, title = true }: { count?: number; size?: number; round?: boolean; title?: boolean }) {
  return (
    <SkGroup>
      {title && <Skeleton w={190} h={18} r={PILL} className="mb-4" />}
      <div className="flex gap-4 overflow-hidden">
        {Array.from({ length: count }, (_, i) => (
          <div key={i} className={cx('flex flex-none flex-col', round && 'items-center')} style={{ width: size }}>
            <Skeleton w={size} h={size} r={round ? size / 2 : 18} />
            <Skeleton w={`${skw(i) * 0.95}%`} h={13} r={PILL} className="mt-3" />
            <Skeleton w={`${skw(i + 4) * 0.6}%`} h={10} r={PILL} className="mt-2" />
          </div>
        ))}
      </div>
    </SkGroup>
  );
}

/** People: avatar, name, a line, a button. */
export function SkPeople({ count = 5, button = true }: { count?: number; button?: boolean }) {
  return (
    <SkGroup className="flex flex-col gap-4 py-2">
      {Array.from({ length: count }, (_, i) => (
        <div key={i} className="flex items-center gap-4">
          <Skeleton w={44} h={44} r={22} />
          <div className="flex min-w-0 flex-1 flex-col gap-2">
            <Skeleton w={`${skw(i + 2) * 0.45}%`} h={13} r={PILL} />
            <Skeleton w={`${skw(i + 6) * 0.65}%`} h={10} r={PILL} />
          </div>
          {button && <Skeleton w={84} h={34} r={PILL} />}
        </div>
      ))}
    </SkGroup>
  );
}

/** Suggested-people cards in a row. */
export function SkPeopleCards({ count = 4 }: { count?: number }) {
  return (
    <SkGroup className="flex gap-3">
      {Array.from({ length: count }, (_, i) => (
        <div key={i} className="satin flex w-[190px] flex-none flex-col items-center rounded-[22px] p-4">
          <Skeleton w={72} h={72} r={36} />
          <Skeleton w={90 + (i % 3) * 14} h={13} r={PILL} className="mt-3" />
          <Skeleton w={120} h={10} r={PILL} className="mt-2" />
          <Skeleton w={110} h={32} r={PILL} className="mt-4" />
        </div>
      ))}
    </SkGroup>
  );
}

/** A conversation: bubbles on both sides, one song card. */
export function SkChat({ count = 7 }: { count?: number }) {
  return (
    <SkGroup className="flex flex-col gap-3 p-3">
      {Array.from({ length: count }, (_, i) => {
        const mine = i % 3 === 1 || i % 5 === 4;
        return (
          <div key={i} className={cx('flex items-end gap-2', mine && 'justify-end')}>
            {!mine && <Skeleton w={28} h={28} r={14} />}
            {i === 2 ? <Skeleton w={280} h={78} r={18} /> : <Skeleton w={`${skw(i) * 0.5}%`} h={i % 4 === 0 ? 56 : 40} r={18} />}
          </div>
        );
      })}
    </SkGroup>
  );
}

/** Groove AI writing a reply. */
export function SkAiReply({ label }: { label?: string }) {
  return (
    <SkGroup className="flex items-start gap-3">
      <div className="satin flex w-[min(520px,80%)] flex-col gap-2 rounded-[20px] p-4">
        <Skeleton w="92%" h={12} r={PILL} />
        <Skeleton w="78%" h={12} r={PILL} />
        <Skeleton w="48%" h={12} r={PILL} />
        <div className="mt-1 flex gap-2">
          {[0, 1, 2].map((i) => (
            <Skeleton key={i} w={46} h={46} r={12} />
          ))}
        </div>
        {label && <span className="text-[12px] ink3">{label}</span>}
      </div>
    </SkGroup>
  );
}

/** Lines of text being written (AI answers). */
export function SkText({ lines = 3, label }: { lines?: number; label?: string }) {
  return (
    <SkGroup className="flex flex-col gap-2">
      {Array.from({ length: lines }, (_, i) => (
        <Skeleton key={i} w={`${[94, 80, 56, 70][i % 4]}%`} h={12} r={PILL} />
      ))}
      {label && <span className="text-[12px] ink3">{label}</span>}
    </SkGroup>
  );
}

/** A profile: avatar, name, numbers, buttons, then their music. */
export function SkProfile() {
  return (
    <SkGroup className="flex flex-col gap-6">
      <div className="flex items-center gap-6">
        <Skeleton w={112} h={112} r={56} />
        <div className="flex flex-1 flex-col gap-3">
          <Skeleton w="38%" h={34} r={PILL} />
          <Skeleton w="22%" h={12} r={PILL} />
          <div className="flex gap-6">
            {[0, 1, 2].map((i) => (
              <Skeleton key={i} w={70} h={30} r={10} />
            ))}
          </div>
        </div>
        <Skeleton w={130} h={42} r={PILL} />
      </div>
      <Skeleton h={130} r={24} />
      <SkRows count={4} />
    </SkGroup>
  );
}

/** Ranked rows: number, cover, two lines, a count. */
export function SkRanked({ count = 8 }: { count?: number }) {
  return (
    <SkGroup className="flex flex-col gap-4">
      {Array.from({ length: count }, (_, i) => (
        <div key={i} className="flex items-center gap-4">
          <Skeleton w={18} h={18} r={6} />
          <Skeleton w={50} h={50} r={12} />
          <div className="flex min-w-0 flex-1 flex-col gap-2">
            <Skeleton w={`${skw(i + 1) * 0.6}%`} h={13} r={PILL} />
            <Skeleton w={`${skw(i + 4) * 0.35}%`} h={10} r={PILL} />
          </div>
          <Skeleton w={52} h={26} r={PILL} />
        </div>
      ))}
    </SkGroup>
  );
}

/** Cards (battles, asks, rooms): a header, a line or two, some chips. */
export function SkCards({ count = 3, tall = false }: { count?: number; tall?: boolean }) {
  return (
    <SkGroup className={cx('grid gap-4', tall ? 'grid-cols-1 xl:grid-cols-2' : 'grid-cols-1')}>
      {Array.from({ length: count }, (_, i) => (
        <div key={i} className="satin flex flex-col gap-3 rounded-[22px] p-4">
          <div className="flex items-center gap-3">
            <Skeleton w={34} h={34} r={17} />
            <div className="flex flex-col gap-2">
              <Skeleton w={110 + (i % 3) * 30} h={13} r={PILL} />
              <Skeleton w={70} h={10} r={PILL} />
            </div>
          </div>
          <Skeleton w={`${skw(i + 2)}%`} h={16} r={PILL} />
          {tall ? (
            <div className="grid grid-cols-2 gap-3">
              <Skeleton h={150} r={18} />
              <Skeleton h={150} r={18} />
            </div>
          ) : (
            <Skeleton w={`${skw(i + 5) * 0.8}%`} h={12} r={PILL} />
          )}
          <div className="flex gap-2">
            <Skeleton w={90} h={30} r={PILL} />
            <Skeleton w={70} h={30} r={PILL} />
          </div>
        </div>
      ))}
    </SkGroup>
  );
}

/** Chats or notifications list. */
export function SkInbox({ count = 7 }: { count?: number }) {
  return (
    <SkGroup className="flex flex-col gap-4 p-2">
      {Array.from({ length: count }, (_, i) => (
        <div key={i} className="flex items-center gap-3">
          <Skeleton w={46} h={46} r={23} />
          <div className="flex min-w-0 flex-1 flex-col gap-2">
            <div className="flex items-center">
              <Skeleton w={`${skw(i) * 0.5}%`} h={13} r={PILL} />
              <div className="flex-1" />
              <Skeleton w={34} h={10} r={PILL} />
            </div>
            <Skeleton w={`${skw(i + 3) * 0.85}%`} h={10} r={PILL} />
          </div>
        </div>
      ))}
    </SkGroup>
  );
}

/** A grid of covers (playlists). */
export function SkGrid({ count = 8, min = 180 }: { count?: number; min?: number }) {
  return (
    <SkGroup className="grid gap-5" style={{ gridTemplateColumns: `repeat(auto-fill, minmax(${min}px, 1fr))` }}>
      {Array.from({ length: count }, (_, i) => (
        <div key={i} className="flex flex-col">
          <div className="skeleton" style={{ width: '100%', aspectRatio: '1 / 1', borderRadius: 18 }} />
          <Skeleton w={`${skw(i)}%`} h={13} r={PILL} className="mt-3" />
          <Skeleton w={`${skw(i + 3) * 0.6}%`} h={10} r={PILL} className="mt-2" />
        </div>
      ))}
    </SkGroup>
  );
}

/** Synced lyrics on their way. */
export function SkLyrics({ dark = false }: { dark?: boolean }) {
  return (
    <SkGroup dark={dark} className="flex flex-col gap-5 py-2">
      {Array.from({ length: 8 }, (_, i) => (
        <Skeleton key={i} w={`${skw(i + 2)}%`} h={i === 2 ? 30 : 24} r={PILL} />
      ))}
    </SkGroup>
  );
}

/** A hook loading: the video frame, side buttons and the title, over black. */
export function SkHook({ label }: { label?: string }) {
  return (
    <SkGroup dark className="relative h-full w-full overflow-hidden rounded-[28px] bg-black">
      <div className="absolute inset-x-0 top-1/2 -translate-y-1/2 px-0">
        <div className="skeleton mx-auto" style={{ width: '100%', aspectRatio: '16 / 9', borderRadius: 0 }} />
      </div>
      <div className="absolute bottom-8 right-5 flex flex-col items-center gap-4">
        {[0, 1, 2, 3, 4].map((i) => (
          <Skeleton key={i} w={46} h={46} r={23} />
        ))}
      </div>
      <div className="absolute bottom-8 left-6 flex flex-col gap-3">
        <Skeleton w={180} h={22} r={PILL} />
        <Skeleton w={260} h={28} r={PILL} />
        <Skeleton w={140} h={16} r={PILL} />
        <Skeleton w={300} h={4} r={PILL} />
      </div>
      {label && <div className="absolute inset-x-0 top-1/2 -translate-y-1/2 text-center text-[13px] text-white/80">{label}</div>}
    </SkGroup>
  );
}

/** Home: chips, quick picks, then rails. */
export function SkHome() {
  return (
    <SkGroup className="flex flex-col gap-9">
      <div className="grid grid-cols-2 gap-3 xl:grid-cols-3">
        {Array.from({ length: 6 }, (_, i) => (
          <div key={i} className="flex items-center gap-3">
            <Skeleton w={56} h={56} r={12} />
            <div className="flex flex-1 flex-col gap-2">
              <Skeleton w={`${skw(i + 1) * 0.8}%`} h={13} r={PILL} />
              <Skeleton w={`${skw(i + 5) * 0.5}%`} h={10} r={PILL} />
            </div>
          </div>
        ))}
      </div>
      <SkRail />
      <SkRail size={140} round />
    </SkGroup>
  );
}


// ------------------------------------------------------------------ menu
export interface MenuEntry {
  label: string;
  icon: IconName;
  onClick: () => void;
  danger?: boolean;
}


// ------------------------------------------------------------------ modal


/** True on narrow windows and phones: the shell swaps the sidebar for a bottom tab bar. */
export function useCompact(maxWidth = 860): boolean {
  const query = `(max-width: ${maxWidth - 1}px)`;
  const [compact, setCompact] = useState(() => typeof window !== 'undefined' && window.matchMedia(query).matches);
  useEffect(() => {
    const mq = window.matchMedia(query);
    const onChange = () => setCompact(mq.matches);
    onChange();
    mq.addEventListener('change', onChange);
    return () => mq.removeEventListener('change', onChange);
  }, [query]);
  return compact;
}
