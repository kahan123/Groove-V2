import React, { useEffect, useRef, useState } from 'react';
import { Modal, Spinner } from './parts';
import { buzz, touch } from './touch';

/*
 * Moving around: pull a page down to fetch what's new, see where you are once its title has scrolled away, and a
 * list of everything your fingers or your keyboard can do.
 */

// ------------------------------------------------------------------ pull down for news
const refreshers = new Set<{ run: () => unknown }>();
/** This page can fetch itself anew. While it's open, pulling it down (or F5) does that. */
export function useRefresh(run: (() => unknown) | null | undefined) {
  const me = useRef({ run: run || (() => {}) });
  if (run) me.current.run = run;
  const on = !!run;
  useEffect(() => {
    if (!on) return;
    const r = me.current;
    refreshers.add(r);
    return () => void refreshers.delete(r);
  }, [on]);
}
export async function refreshNow() {
  await Promise.allSettled([...refreshers].map((r) => Promise.resolve(r.run())));
}
const ENOUGH = 74;
export function Refresher({ page }: { page: React.RefObject<HTMLElement | null> }) {
  const [busy, setBusy] = useState(false);
  const drop = useRef<HTMLSpanElement>(null);
  const working = useRef(false);
  useEffect(() => {
    const sc = page.current;
    if (!sc || !touch) return;
    let from: { x: number; y: number } | null = null;
    let far = 0;
    let armed = false;
    const put = (v: number, letGo: boolean) => {
      const d = drop.current;
      if (!d) return;
      d.style.transition = letGo ? 'transform .4s cubic-bezier(.2, 1.1, .3, 1), opacity .3s' : 'none';
      d.style.transform = `translate(-50%, ${v.toFixed(1)}px) scale(${Math.min(1, 0.5 + (v / ENOUGH) * 0.5).toFixed(3)})`;
      d.style.opacity = String(Math.min(1, v / 40));
    };
    const start = (e: TouchEvent) => {
      from = sc.scrollTop <= 0 && refreshers.size && !working.current && e.touches.length === 1 ? { x: e.touches[0].clientX, y: e.touches[0].clientY } : null;
      far = 0;
      armed = false;
    };
    const move = (e: TouchEvent) => {
      if (!from) return;
      const dy = e.touches[0].clientY - from.y;
      if ((!far && Math.abs(e.touches[0].clientX - from.x) > Math.max(12, dy)) || dy < -6 || sc.scrollTop > 0) {
        if (far) put(0, true);
        return void (from = null);
      }
      if (dy < 14) return;
      far = Math.min(112, (dy - 14) * 0.5);
      if (far >= ENOUGH !== armed) (armed = far >= ENOUGH) && buzz();
      put(far, false);
    };
    const end = () => {
      if (!from) return;
      from = null;
      if (!armed) return put(0, true);
      working.current = true;
      setBusy(true);
      put(ENOUGH - 10, true);
      // Long enough to be seen, even when the answer was already there.
      void Promise.all([refreshNow(), new Promise((r) => setTimeout(r, 650))]).finally(() => {
        working.current = false;
        setBusy(false);
        put(0, true);
      });
    };
    sc.addEventListener('touchstart', start, { passive: true });
    sc.addEventListener('touchmove', move, { passive: true });
    sc.addEventListener('touchend', end);
    sc.addEventListener('touchcancel', end);
    return () => {
      sc.removeEventListener('touchstart', start);
      sc.removeEventListener('touchmove', move);
      sc.removeEventListener('touchend', end);
      sc.removeEventListener('touchcancel', end);
    };
  }, [page]);
  return (
    <span ref={drop} className="refresher" role={busy ? 'status' : undefined} aria-label={busy ? 'Looking for what’s new' : undefined}>
      {busy ? <Spinner size={22} /> : <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden><path d="M12 4.5V19M5.5 13 12 19.5 18.5 13" /></svg>}
    </span>
  );
}

// ------------------------------------------------------------------ where you are
/** A page's title, small, at the top, once the big one has scrolled away. Tap it to go back up. */
export function BarTitle({ page, route }: { page: React.RefObject<HTMLElement | null>; route: string }) {
  const [text, setText] = useState('');
  useEffect(() => {
    const sc = page.current;
    if (!sc) return;
    let raf = 0;
    let was = '';
    const look = () => {
      raf = 0;
      const h = sc.scrollTop > 60 ? sc.querySelector<HTMLElement>('h1') : null;
      const now = h && !h.closest('.chat-top') && h.getBoundingClientRect().bottom < 62 ? h.innerText.trim().replace(/\s+/g, ' ') : '';
      if (now !== was) setText((was = now));
    };
    const on = () => (raf ||= requestAnimationFrame(look));
    setText('');
    sc.addEventListener('scroll', on, { passive: true });
    return () => {
      sc.removeEventListener('scroll', on);
      cancelAnimationFrame(raf);
    };
  }, [page, route]);
  return (
    <button type="button" tabIndex={text ? 0 : -1} aria-label={text ? `${text}. Back to the top` : undefined} className="bar-title" data-on={text ? '' : undefined} onClick={() => page.current?.scrollTo({ top: 0, behavior: 'smooth' })}>
      <span className="truncate1">{text}</span>
    </button>
  );
}

// ------------------------------------------------------------------ everything you can do
const PHONE: [string, [string, string][]][] = [
  ['The song at the bottom', [['Swipe left or right', 'Next song, or the one before'], ['Swipe up', 'Step closer to it'], ['Hold', 'Like it, queue it, send it']]],
  ['The open player', [['Swipe sideways', 'Next song, or the one before'], ['Swipe up, or tap', 'The words'], ['Swipe down', 'Step back'], ['Tap twice at a side', '10 seconds back or ahead'], ['Tap twice in the middle', 'Like it'], ['Hold next or previous', 'Wind through the song'], ['Hold the cover', 'Everything else']]],
  ['A song in a list', [['Swipe right', 'Add it to your queue'], ['Swipe left', 'Like it'], ['Hold', 'Everything else']]],
  ['The tabs', [['Tap the one you’re on', 'Back to the top. On Search, start typing'], ['Hold', 'Shortcuts, like your liked songs or a new playlist']]],
  ['Messages', [['Swipe a message right', 'Answer it'], ['Hold a message', 'React, copy or delete it'], ['Tap twice', 'A heart']]],
  ['Anywhere', [['Pull a page down', 'Fetch what’s new'], ['Hold a cover', 'Play, queue or keep it'], ['Hold Groove’s icon', 'Search, your liked songs, the people you write to']]],
];
const KEYS: [string, [string, string][]][] = [
  ['Playing', [['Space', 'Play or pause'], ['Ctrl → and Ctrl ←', 'Next and previous song'], ['Shift → and Shift ←', '10 seconds ahead and back'], ['Ctrl ↑ and Ctrl ↓', 'Louder and quieter'], ['M', 'Mute'], ['Ctrl L', 'Like this song'], ['S', 'Shuffle'], ['R', 'Repeat']]],
  ['Getting around', [['Ctrl K', 'Ask Groove for anything'], ['Ctrl F or /', 'Search'], ['Ctrl 1 to Ctrl 5', 'Home, Search, Hooks, Library, More'], ['Alt ←', 'Back'], ['L', 'The words'], ['Q', 'What’s next'], ['F', 'Full screen, in the player'], ['F5', 'Fetch what’s new'], ['Esc', 'Close what’s on top']]],
  ['With the mouse', [['Right click', 'Everything you can do with a song, cover or message'], ['Double click a song', 'Play it'], ['Drag a song', 'Move it in a playlist'], ['Wheel over the volume', 'Louder and quieter']]],
];
export function ShortcutsSheet({ open, onClose }: { open: boolean; onClose: () => void }) {
  const phone = 'GrooveNative' in window;
  return (
    <Modal open={open} onClose={onClose} title={phone ? 'What your fingers can do' : 'Keys and shortcuts'} width={phone ? 520 : 760}>
      <div className={phone ? '' : 'gap-x-10 min-[760px]:columns-2'}>
        {(phone ? PHONE : KEYS).map(([title, list]) => (
          <section key={title} className="mb-6 break-inside-avoid">
            <h4 className="m-0 mb-1 text-[17px] font-semibold">{title}</h4>
            {list.map(([a, b]) => (
              <p key={a} className="line m-0 flex items-baseline justify-between gap-5 py-2.5 text-[15.5px]">
                <span className="flex-none font-medium">{a}</span>
                <span className="text-right leading-[1.35] ink2">{b}</span>
              </p>
            ))}
          </section>
        ))}
      </div>
    </Modal>
  );
}
