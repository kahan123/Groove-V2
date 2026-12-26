import React, { useCallback, useEffect, useRef, useState } from 'react';
import { awake } from '../engine/clock';
import { Icon } from '../ui/icons';
import { cx, IconBtn } from '../ui/kit';

/*
 * What both chats share, the one with a friend and the one with Groove AI: a top that stays, a page that keeps
 * to its newest line, and a place to write that grows with what you write.
 */

/** Who or what you're talking to. It stays while the conversation runs under it. */
export function ChatTop({ children, right }: { children: React.ReactNode; right?: React.ReactNode }) {
  return (
    <header className="chat-top">
      <div className="flex min-w-0 flex-1 items-center gap-3">{children}</div>
      {right}
    </header>
  );
}

/**
 * Keeps a conversation at its newest line: when one arrives, when the keyboard comes up, when a picture loads.
 * Not while you're reading further up; then `away` says so, and `toEnd` brings you back.
 */
export function useAtEnd(on: boolean) {
  const box = useRef<HTMLDivElement>(null);
  const near = useRef(true);
  const [away, setAway] = useState(false);
  const scroller = () => box.current?.closest<HTMLElement>('.scroll') || null;
  const toEnd = useCallback((smooth = true) => {
    const s = scroller();
    if (!s) return;
    near.current = true;
    awake(900);
    s.scrollTo({ top: s.scrollHeight, behavior: smooth ? 'smooth' : 'auto' });
  }, []);
  useEffect(() => {
    const s = scroller();
    const b = box.current;
    if (!on || !s || !b) return;
    let top = s.scrollTop;
    let tall = 0;
    const far = () => s.scrollHeight - s.clientHeight - s.scrollTop;
    const moved = () => {
      const f = far();
      if (f < 90) near.current = true;
      else if (s.scrollTop < top - 2) near.current = false;
      top = s.scrollTop;
      setAway(!near.current && f > 380);
    };
    const ro = new ResizeObserver(() => {
      const more = b.offsetHeight - tall;
      const first = !tall;
      tall = b.offsetHeight;
      if (!near.current) return;
      // A new message glides in; a page that opens, a keyboard, or words still being written don't.
      s.scrollTo({ top: s.scrollHeight, behavior: !first && more > 44 && more < 700 ? 'smooth' : 'auto' });
      top = s.scrollTop;
    });
    ro.observe(b);
    ro.observe(s);
    s.addEventListener('scroll', moved, { passive: true });
    return () => {
      ro.disconnect();
      s.removeEventListener('scroll', moved);
    };
  }, [on]);
  return { box, away, toEnd, scroller };
}

/** Back to the newest line, with how many came in meanwhile. */
export function ToEnd({ show, count = 0, onClick }: { show: boolean; count?: number; onClick: () => void }) {
  if (!show) return null;
  return (
    <button type="button" className="to-end pop-in" onClick={onClick} aria-label={count ? `${count} new, go to the newest` : 'Go to the newest message'}>
      {count > 0 && <b className="tnum">{count}</b>}
      <Icon name="chevronDown" size={22} />
    </button>
  );
}

/** Where you write. It grows with your words; Enter sends, Shift and Enter starts a new line. */
export function Writer({ value, onChange, onSend, placeholder, label, before, after, top, off, input, tour }: { value: string; onChange: (v: string) => void; onSend: () => void; placeholder: string; label: string; before?: React.ReactNode; after?: React.ReactNode; top?: React.ReactNode; off?: boolean; input?: React.RefObject<HTMLTextAreaElement | null>; tour?: string }) {
  const own = useRef<HTMLTextAreaElement>(null);
  const area = input || own;
  useEffect(() => {
    const a = area.current;
    if (!a) return;
    a.style.height = 'auto';
    a.style.height = `${Math.min(150, a.scrollHeight)}px`;
  }, [value, area]);
  const ready = !!value.trim() && !off;
  return (
    <div className="composer" data-tour={tour}>
      {top}
      <div className="flex items-end gap-0.5 p-1.5">
        {before}
        <textarea
          ref={area}
          rows={1}
          value={value}
          enterKeyHint="send"
          placeholder={placeholder}
          aria-label={label}
          onChange={(e) => onChange(e.target.value)}
          onKeyDown={(e) => {
            if (e.key !== 'Enter' || e.shiftKey || e.nativeEvent.isComposing) return;
            e.preventDefault();
            if (ready) onSend();
          }}
          className={cx('min-h-[44px] min-w-0 flex-1 resize-none bg-transparent py-[11px] text-[16.5px] leading-[1.35] outline-none', before ? 'px-2' : 'pl-3 pr-2')}
        />
        {after}
        {/* The keyboard stays up when you press this: a chat is rarely one message. */}
        <button type="button" aria-label="Send" disabled={!ready} onPointerDown={(e) => e.preventDefault()} onClick={onSend} className={cx('press grid h-[44px] w-[44px] flex-none place-items-center rounded-[13px]', ready ? 'btn-main' : 'ink3')}>
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden>
            <path d="M12 20V5M5.5 11 12 4.5 18.5 11" />
          </svg>
        </button>
      </div>
    </div>
  );
}

/** Speak instead of typing, where the device can listen. */
export function Dictate({ onText }: { onText: (t: string) => void }) {
  const [on, setOn] = useState(false);
  const Rec = (window as unknown as { SpeechRecognition?: new () => { lang?: string; onresult: ((e: any) => void) | null; onerror: (() => void) | null; onend?: (() => void) | null; start(): void } }).SpeechRecognition;
  if (!Rec || !('GrooveNative' in window)) return null;
  return (
    <IconBtn
      icon="mic"
      label="Speak"
      size={44}
      className={on ? 'listening' : ''}
      onClick={() => {
        const r = new Rec();
        setOn(true);
        r.onresult = (e) => (setOn(false), onText(String(e.results[0][0].transcript || '')));
        r.onerror = () => setOn(false);
        r.start();
      }}
    />
  );
}

/** "Today", "Yesterday", "Monday", "12 December". */
export function dayName(ts: number): string {
  const start = (d: Date) => new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
  const days = Math.round((start(new Date()) - start(new Date(ts))) / 86_400_000);
  if (days <= 0) return 'Today';
  if (days === 1) return 'Yesterday';
  if (days < 7) return new Date(ts).toLocaleDateString(undefined, { weekday: 'long' });
  return new Date(ts).toLocaleDateString(undefined, { day: 'numeric', month: 'long', ...(new Date(ts).getFullYear() === new Date().getFullYear() ? {} : { year: 'numeric' }) });
}
export const clockOf = (ts: number) => new Date(ts).toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' });

/** Words with their links working. */
export function Words({ text, onLink }: { text: string; onLink: (url: string) => void }) {
  return (
    <>
      {text.split(/((?:https?:\/\/|groove:\/\/)[^\s<>"']+[^\s<>"'.,!?;:)])/g).map((part, i) =>
        i % 2 ? (
          <button key={i} type="button" className="break-all text-left underline underline-offset-2" onClick={(e) => (e.stopPropagation(), onLink(part))}>
            {part.replace(/^https?:\/\/(www\.)?/, '')}
          </button>
        ) : (
          part
        )
      )}
    </>
  );
}
