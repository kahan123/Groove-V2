/*
 * One clock for everything that moves. It runs as fast as it has to and no faster:
 *   something is being touched or is on its way somewhere   60 pictures a second
 *   music is playing, or water is settling                   30
 *   nothing is happening                                     a look around four times a second, nothing drawn
 */
let quick = 0;
let gentle = 0;
const pokes = new Set<() => void>();
const now = () => performance.now();
function raise(ms: number, fast: boolean) {
  const t = now() + ms;
  const slept = now() >= Math.max(quick, gentle) || (fast && now() >= quick);
  if (fast) quick = Math.max(quick, t);
  else gentle = Math.max(gentle, t);
  if (slept) pokes.forEach((f) => f());
}
/** Something needs smooth movement for this long. */
export const awake = (ms = 500) => raise(ms, true);
/** Something is still settling; half the pictures are enough. */
export const linger = (ms = 300) => raise(ms, false);
export const isAwake = () => now() < quick;

if (typeof window !== 'undefined') {
  const on = (names: string[], f: (e: Event) => void) => names.forEach((n) => addEventListener(n, f, { passive: true, capture: true }));
  on(['pointerdown', 'pointerup', 'wheel', 'keydown', 'resize', 'focus'], () => awake(900));
  on(['scroll'], () => awake(260));
  on(['pointermove'], (e) => ((e as PointerEvent).buttons || (e as PointerEvent).pointerType === 'touch') && awake(500));
}

/** Calls `step` at the pace the moment asks for. `urgent` is for work that can't wait, such as holding two songs in time. */
export function runClock(step: (t: number, dt: number) => void, is: { playing: () => boolean; urgent?: () => boolean }): () => void {
  let raf = 0;
  let timer = 0;
  let last = 0;
  let on = true;
  const pace = () => (is.urgent?.() ? 0 : isAwake() ? 13 : is.playing() || now() < gentle ? 30 : 250);
  const next = () => {
    if (!on) return;
    const p = pace();
    // A hidden window gets no pictures, but the music still has to be looked after.
    if (p > 60 || document.hidden) timer = window.setTimeout(() => turn(now()), document.hidden ? Math.max(40, p) : p);
    else raf = requestAnimationFrame(turn);
  };
  const turn = (t: number) => {
    raf = timer = 0;
    if (!on) return;
    const gap = t - last;
    if (gap >= pace() - 1.5 || document.hidden) {
      last = t;
      step(t, Math.min(80, Math.max(1, gap)));
    }
    next();
  };
  const poke = () => {
    if (!timer) return;
    clearTimeout(timer);
    timer = 0;
    next();
  };
  pokes.add(poke);
  document.addEventListener('visibilitychange', poke);
  next();
  return () => {
    on = false;
    pokes.delete(poke);
    document.removeEventListener('visibilitychange', poke);
    clearTimeout(timer);
    cancelAnimationFrame(raf);
  };
}
