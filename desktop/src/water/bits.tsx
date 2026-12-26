import React, { useCallback, useContext, createContext, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { Icon, type IconName } from '../ui/icons';
import { Card } from './card';
import { Btn, Modal, Switch } from './parts';

const cx = (...c: (string | false | null | undefined)[]) => c.filter(Boolean).join(' ');

export function SwitchRow({ title, note, checked, onChange }: { title: string; note?: string; checked: boolean; onChange: (v: boolean) => void; icon?: IconName }) {
  return (
    <div className="line flex cursor-pointer items-center gap-5 py-3" onClick={() => onChange(!checked)}>
      <div className="min-w-0 flex-1">
        <div className="text-[16.5px] font-semibold">{title}</div>
        {note && <div className="mt-0.5 text-[14.5px] leading-[1.35] ink2">{note}</div>}
      </div>
      <div onClick={(e) => e.stopPropagation()}>
        <Switch checked={checked} onChange={onChange} label={title} />
      </div>
    </div>
  );
}
export function TextArea({ value, onChange, placeholder, rows = 4, className = '' }: { value: string; onChange: (v: string) => void; placeholder?: string; rows?: number; className?: string }) {
  return <textarea value={value} rows={rows} placeholder={placeholder} onChange={(e) => onChange(e.target.value)} className={cx('field no-drag w-full resize-none px-4 py-3 text-[16.5px] leading-[1.4] outline-none', className)} />;
}
export function Label({ children, right }: { children: React.ReactNode; right?: React.ReactNode }) {
  return (
    <div className="mb-2 flex items-center text-[15.5px] font-semibold">
      <span className="flex-1">{children}</span>
      {right}
    </div>
  );
}
/** Small notes and numbers. */
export function Mono({ children, className = '' }: { children: React.ReactNode; className?: string }) {
  return <span className={cx('text-[14.5px] tnum ink2', className)}>{children}</span>;
}
const hue = (s: string) => {
  let h = 0;
  for (const c of s) h = (h * 31 + c.charCodeAt(0)) >>> 0;
  return h % 360;
};
/** A person, in their own colour. A green dot means they're here now. */
/** The hue of a chosen colour, or null for the one everybody starts with (then the name decides). */
function chosenHue(argb?: number): number | null {
  if (!argb || argb >>> 0 === 0xff10b981) return null;
  const [r, g, b] = [(argb >>> 16) & 255, (argb >>> 8) & 255, argb & 255].map((v) => v / 255);
  const max = Math.max(r, g, b);
  const d = max - Math.min(r, g, b);
  if (d < 0.02) return null;
  return Math.round(60 * (max === r ? ((g - b) / d + 6) % 6 : max === g ? (b - r) / d + 2 : (r - g) / d + 4));
}
export function Avatar({ name, size = 36, online, argb, className = '' }: { name?: string | null; size?: number; online?: boolean; /** The colour they picked for themselves. */ argb?: number; tone?: 'bronze' | 'cream' | 'mocha'; className?: string }) {
  // Old accounts can lack a name; a picture must never break the page it is on.
  const who = String(name || '').trim();
  const h = chosenHue(argb) ?? hue(who.toLowerCase() || 'g');
  return (
    <span className={cx('blob hk relative grid flex-none place-items-center rounded-full text-white', className)} style={{ width: size, height: size, fontSize: size * 0.46, ['--h' as string]: h }}>
      {online && <i className="here-dot" aria-hidden />}
      <span className="relative" style={{ translate: '0 .05em' }}>{(who[0] || 'G').toUpperCase()}</span>
    </span>
  );
}
export function Tag({ children, tone = 'well', className = '' }: { children: React.ReactNode; tone?: 'well' | 'mist' | 'live' | 'ink' | 'alert'; className?: string }) {
  return (
    <span className={cx('inline-flex items-center gap-1 text-[14.5px] font-medium', className)} style={{ color: tone === 'live' ? 'var(--sage)' : tone === 'alert' ? 'var(--alert)' : 'var(--ink-2)' }}>
      {children}
    </span>
  );
}
export function Empty({ icon, title, body, action, onAction }: { icon?: IconName; title: string; body?: string; action?: string; onAction?: () => void }) {
  return (
    <Card level="42%" className="surface mx-auto my-6 flex max-w-[560px] flex-col items-center px-7 py-12 text-center">
      {icon && <Icon name={icon} size={34} className="mb-4" />}
      <p className="hk m-0 text-[26px] !leading-[1.15]" style={{ textWrap: 'balance' }}>
        {title}
      </p>
      {body && <p className="m-0 mt-2 max-w-[42ch] text-[15.5px] leading-[1.45] ink2">{body}</p>}
      {action && onAction && (
        <Btn className="mt-6" onClick={onAction}>
          {action}
        </Btn>
      )}
    </Card>
  );
}
export function SectionHead({ title, action, onAction, className = '' }: { title: string; action?: string; onAction?: () => void; className?: string }) {
  return (
    <div className={cx('mb-4 flex items-baseline gap-4', className)}>
      <h2 className="hk m-0 flex-1 text-[22px]">{title}</h2>
      {action && onAction && (
        <button type="button" onClick={onAction} className="press text-[14.5px] font-semibold ink2">
          {action}
        </button>
      )}
    </div>
  );
}

export interface MenuEntry {
  label: string;
  icon: IconName;
  onClick: () => void;
  danger?: boolean;
}
type At = { clientX: number; clientY: number } | DOMRect;
type Head = React.ReactNode | ((close: () => void) => React.ReactNode);
const MenuCtx = createContext<(e: At, entries: MenuEntry[], head?: Head) => void>(() => {});
export const useMenu = () => useContext(MenuCtx);
/** A menu grows out of what you tapped. On a phone it comes up from the bottom. */
export function MenuHost({ children }: { children: React.ReactNode }) {
  const [m, setM] = useState<{ x: number; y: number; entries: MenuEntry[]; head?: Head } | null>(null);
  const box = useRef<HTMLDivElement>(null);
  const [pos, setPos] = useState<{ x: number; y: number; ox: string } | null>(null);
  const open = useCallback((e: At, entries: MenuEntry[], head?: Head) => setM({ head, x: 'clientX' in e ? e.clientX : e.right, y: 'clientY' in e ? e.clientY : e.bottom + 4, entries }), []);
  const sheet = window.innerWidth < 860;
  useLayoutEffect(() => {
    if (!m || !box.current) return setPos(null);
    const w = box.current.offsetWidth;
    const h = box.current.offsetHeight;
    const flipX = m.x + w > innerWidth - 10;
    const y = Math.max(12, Math.min(m.y, innerHeight - h - 12));
    setPos({ x: Math.max(10, flipX ? m.x - w : m.x), y, ox: `${flipX ? '100%' : '0%'} ${Math.round(Math.max(0, Math.min(1, (m.y - y) / h)) * 100)}%` });
  }, [m]);
  useEffect(() => {
    if (!m) return;
    const close = () => setM(null);
    const key = (e: KeyboardEvent) => {
      if (e.key === 'Escape') close();
      const all = [...(box.current?.querySelectorAll('button') || [])];
      const at = all.indexOf(document.activeElement as HTMLButtonElement);
      if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
        e.preventDefault();
        all[(at + (e.key === 'ArrowDown' ? 1 : -1) + all.length) % all.length]?.focus();
      }
    };
    addEventListener('keydown', key);
    addEventListener('resize', close);
    return () => {
      removeEventListener('keydown', key);
      removeEventListener('resize', close);
    };
  }, [m]);
  const items = m?.entries.map((e, i) => (
    <button
      type="button"
      key={i}
      role="menuitem"
      className="press surface flex min-h-[46px] w-full items-center gap-4 rounded-[12px] px-3.5 text-left text-[16px] font-medium hover:bg-[var(--hush)] focus-visible:bg-[var(--hush)]"
      style={{ ['--i' as string]: i * 0.7, color: e.danger ? 'var(--alert)' : undefined }}
      onClick={() => {
        setM(null);
        e.onClick();
      }}
    >
      <Icon name={e.icon} size={20} className={e.danger ? '' : 'ink2'} />
      {e.label}
    </button>
  ));
  const head = m && (typeof m.head === 'function' ? m.head(() => setM(null)) : m.head);
  return (
    <MenuCtx.Provider value={open}>
      {children}
      {m && sheet && (
        <Modal open onClose={() => setM(null)} title="" head={head}>
          <div role="menu" className={head ? '-mx-2' : '-mx-2 -mt-4'}>{items}</div>
        </Modal>
      )}
      {m && !sheet && (
        <div className="fixed inset-0 z-[80]" onMouseDown={() => setM(null)} onContextMenu={(e) => (e.preventDefault(), setM(null))}>
          <div ref={box} role="menu" onMouseDown={(e) => e.stopPropagation()} className="menu-box scroll absolute max-h-[calc(100vh-24px)] min-w-[244px] rounded-[18px] p-1.5" style={{ left: pos?.x ?? m.x, top: pos?.y ?? m.y, visibility: pos ? 'visible' : 'hidden', transformOrigin: pos?.ox }}>
            {head && <div className="max-w-[300px] px-2 pb-1.5 pt-1.5">{head}</div>}
            {items}
          </div>
        </div>
      )}
    </MenuCtx.Provider>
  );
}
export function Confirm({ open, title, body, confirm, danger, onConfirm, onClose }: { open: boolean; title: string; body: string; confirm: string; danger?: boolean; onConfirm: () => void; onClose: () => void }) {
  return (
    <Modal open={open} onClose={onClose} title={title} width={480}>
      <p className="m-0 mb-6 text-[16px] leading-[1.45] ink2">{body}</p>
      <div className="flex gap-3">
        <Btn
          size="lg"
          className="flex-1"
          onClick={() => {
            onConfirm();
            onClose();
          }}
        >
          <span style={danger ? { color: '#a3130c' } : undefined}>{confirm}</span>
        </Btn>
        <Btn size="lg" kind="cream" className="flex-1" onClick={onClose}>
          Keep it
        </Btn>
      </div>
    </Modal>
  );
}
