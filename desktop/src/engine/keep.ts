import { useCallback, useEffect, useRef, useState } from 'react';

/*
 * What Groove already looked up, kept on this device. A page you've opened before is there at once, also
 * without internet, and the newest version quietly takes its place when it arrives.
 * Keys that start with "me:" belong to whoever is signed in and are forgotten when they sign out.
 */
interface Kept<T = unknown> {
  at: number;
  v: T;
}
const NAME = 'groove-kept';
const MOST = 400;
const DAYS = 45;
const near = new Map<string, Kept>();
let who = '';

let opening: Promise<IDBDatabase | null> | null = null;
const db = () =>
  (opening ||= new Promise((done) => {
    try {
      const r = indexedDB.open(NAME, 1);
      r.onupgradeneeded = () => r.result.createObjectStore('kept').createIndex('at', 'at');
      r.onsuccess = () => done(r.result);
      r.onerror = () => done(null);
      r.onblocked = () => done(null);
    } catch {
      done(null); // No storage here: everything still works, it just loads each time.
    }
  }));
async function shelf<T>(mode: IDBTransactionMode, use: (s: IDBObjectStore) => IDBRequest<T>): Promise<T | undefined> {
  const d = await db();
  if (!d) return undefined;
  return new Promise((done) => {
    try {
      const r = use(d.transaction('kept', mode).objectStore('kept'));
      r.onsuccess = () => done(r.result);
      r.onerror = () => done(undefined);
    } catch {
      done(undefined);
    }
  });
}

const full = (key: string) => (key.startsWith('me:') ? `me:${who || 'nobody'}:${key.slice(3)}` : key);

/** What is kept under this name, without waiting: only what was used since Groove opened. */
export const nearest = <T,>(key: string): T | null => (near.get(full(key))?.v as T) ?? null;
export async function read<T>(key: string): Promise<Kept<T> | null> {
  const k = full(key);
  const hit = near.get(k) as Kept<T> | undefined;
  if (hit) return hit;
  const old = (await shelf('readonly', (s) => s.get(k))) as Kept<T> | undefined;
  if (old && !near.has(k)) near.set(k, old);
  return old || null;
}
export function write(key: string, v: unknown) {
  const k = full(key);
  const one = { at: Date.now(), v };
  near.set(k, one);
  void shelf('readwrite', (s) => s.put(one, k));
}

/** Whose device this is right now. Someone else's pages never show, and signing out forgets yours. */
export function keepFor(id: string | null) {
  const next = id || '';
  if (next === who) return;
  const gone = who;
  who = next;
  if (next || !gone) return;
  const mine = `me:${gone}:`;
  for (const k of [...near.keys()]) if (k.startsWith(mine)) near.delete(k);
  void shelf('readwrite', (s) => s.delete(IDBKeyRange.bound(mine, `${mine}\uffff`)));
}

/** Forgets every kept page. When one breaks, a bad copy must not break it again next time. */
export function forgetPages() {
  near.clear();
  void shelf('readwrite', (s) => s.clear());
}

/** Drops what is old, and the oldest when there is too much. Runs once, some time after Groove opens. */
export async function tidy() {
  const d = await db();
  if (!d) return;
  const s = d.transaction('kept', 'readwrite').objectStore('kept');
  s.count().onsuccess = (e) => {
    let extra = (e.target as IDBRequest<number>).result - MOST;
    const old = Date.now() - DAYS * 86_400_000;
    s.index('at').openCursor().onsuccess = (ev) => {
      const c = (ev.target as IDBRequest<IDBCursorWithValue | null>).result;
      if (!c || (extra <= 0 && (c.value as Kept).at > old)) return;
      extra--;
      c.delete();
      c.continue();
    };
  };
}

export interface KeptNow<T> {
  data: T | null;
  /** Only when there is nothing kept to show instead. */
  error: string;
  /** True until something can be shown. */
  empty: boolean;
  reload: () => void;
  put: (v: T) => void;
}
/**
 * Shows what is kept under `key` right away and gets the newest behind it, unless it is younger than `fresh`.
 * With `key` null nothing loads.
 */
export function useKept<T>(key: string | null, get: () => Promise<T>, fresh = 60_000): KeptNow<T> {
  const [now, setNow] = useState<{ key: string | null; data: T | null; error: string }>(() => ({ key, data: key ? nearest<T>(key) : null, error: '' }));
  const how = useRef(get);
  how.current = get;
  const turn = useRef(0);
  const load = useCallback(
    (force: boolean) => {
      if (!key) return;
      const me = ++turn.current;
      const mine = () => me === turn.current;
      void (async () => {
        const old = await read<T>(key);
        if (!mine()) return;
        if (old) setNow({ key, data: old.v, error: '' });
        if (old && !force && Date.now() - old.at < fresh) return;
        try {
          const v = await how.current();
          write(key, v);
          if (mine()) setNow({ key, data: v, error: '' });
        } catch (err) {
          if (mine() && !old) setNow({ key, data: null, error: (err as Error)?.message || 'This didn’t load.' });
        }
      })();
    },
    [key, fresh]
  );
  useEffect(() => {
    load(false);
    // Back online: whatever is on screen catches up.
    const back = () => load(true);
    addEventListener('online', back);
    return () => {
      turn.current++;
      removeEventListener('online', back);
    };
  }, [load]);
  // The page may already show another key while the state still holds the last one.
  const same = now.key === key;
  const data = same ? now.data : key ? nearest<T>(key) : null;
  return {
    data,
    error: same ? now.error : '',
    empty: !data && !(same && now.error),
    reload: () => (setNow({ key, data, error: '' }), load(true)),
    put: (v) => key && (write(key, v), setNow({ key, data: v, error: '' })),
  };
}
