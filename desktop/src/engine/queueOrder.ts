/*
 * The rules for a queue's order, in one place and free of the player so they can be tested.
 * Shuffle really shuffles what's coming: Up next shows the true order, nothing repeats until everything
 * has played, and Previous goes back to what you actually heard.
 */
interface Item {
  id: string;
}
export interface Order<T> {
  queue: T[];
  index: number;
}

/** Keeps what was already heard and the current song in place, and shuffles everything else after them. */
export function shuffled<T extends Item>(queue: T[], index: number, heard: ReadonlySet<string>, random: () => number = Math.random): Order<T> {
  if (index < 0 || index >= queue.length) return { queue, index };
  const before = queue.filter((t, i) => i < index && heard.has(t.id));
  const rest = queue.filter((t, i) => i !== index && !(i < index && heard.has(t.id)));
  for (let i = rest.length - 1; i > 0; i--) {
    const j = Math.floor(random() * (i + 1));
    [rest[i], rest[j]] = [rest[j], rest[i]];
  }
  return { queue: [...before, queue[index], ...rest], index: before.length };
}

/**
 * Back to the list's own order, without losing what you did meanwhile: songs you removed stay out, and
 * songs you added come right after the current one.
 */
export function unshuffled<T extends Item>(queue: T[], index: number, original: T[]): Order<T> {
  const current = queue[index];
  if (!current) return { queue, index };
  const left = new Map<string, T[]>();
  for (const t of queue) left.set(t.id, [...(left.get(t.id) || []), t]);
  const out: T[] = [];
  for (const t of original) {
    const copies = left.get(t.id);
    if (copies?.length) out.push(copies.shift()!);
  }
  const extra = queue.filter((t) => {
    const copies = left.get(t.id);
    const k = copies ? copies.indexOf(t) : -1;
    if (k < 0) return false;
    copies!.splice(k, 1);
    return true;
  });
  let at = out.indexOf(current);
  if (at < 0) at = out.findIndex((t) => t.id === current.id);
  if (at < 0) {
    // The current song is itself an addition: carry on from it, then the list.
    return { queue: [current, ...extra.filter((t) => t !== current), ...out], index: 0 };
  }
  return { queue: [...out.slice(0, at + 1), ...extra, ...out.slice(at + 1)], index: at };
}

/** The part of a long queue worth remembering: a little of what's behind you and plenty of what's ahead. */
export function around<T>(queue: T[], index: number, size = 60, behind = 10): Order<T> {
  if (queue.length <= size) return { queue, index };
  const from = Math.max(0, Math.min(index - behind, queue.length - size));
  return { queue: queue.slice(from, from + size), index: index - from };
}
