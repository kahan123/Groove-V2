/*
 * New music from the artists someone follows. Each artist's page is looked at once a day, one at a time;
 * an album or single that wasn't there last time is new. The first look at an artist only remembers what
 * they already have, except this month's releases.
 */
import type { HomeShelfItem } from '../../electron/types';

export interface Release {
  id: string;
  title: string;
  artist: string;
  artistId: string;
  artworkUrl: string | null;
  kind: 'Album' | 'Single' | 'EP';
  /** When Groove first saw it. */
  foundAt: number;
}
interface Kept {
  checked: Record<string, number>;
  known: Record<string, string[]>;
  found: Release[];
  /** Newest release someone has been told about. */
  toldAt: number;
}
const DAY = 86_400_000;
const KEEP_MS = 45 * DAY;
const keyOf = (who: string) => `groove.releases.${who}`;

export function read(who: string): Kept {
  try {
    const k = JSON.parse(localStorage.getItem(keyOf(who)) || 'null') as Kept | null;
    if (k?.known) return k;
  } catch {
    /* Unreadable: start over. */
  }
  return { checked: {}, known: {}, found: [], toldAt: 0 };
}
function write(who: string, k: Kept) {
  try {
    localStorage.setItem(keyOf(who), JSON.stringify(k));
  } catch {
    /* Full: it looks again next time. */
  }
}

const kindOf = (sub: string): Release['kind'] => (/\bsingle\b/i.test(sub) ? 'Single' : /\bEP\b/.test(sub) ? 'EP' : 'Album');

/** What is new on an artist's page, given what was there before (null on the first look). Pure. */
export function whatsNew(artist: { id: string; name: string }, albums: HomeShelfItem[], before: string[] | null, now: number): Release[] {
  const year = String(new Date(now).getFullYear());
  const early = new Date(now).getMonth() === 0; // in January last year's date is still on new things
  return albums
    .filter((a) => a.id && (before ? !before.includes(a.id) : a.subtitle?.includes(year)))
    // Something years old that YouTube has only just listed isn't new music.
    .filter((a) => !/\b(19|20)\d\d\b/.test(a.subtitle || '') || a.subtitle.includes(year) || (early && a.subtitle.includes(String(Number(year) - 1))))
    .slice(0, before ? 6 : 1)
    .map((a) => ({ id: a.browseId || a.id, title: a.title, artist: artist.name, artistId: artist.id, artworkUrl: a.artworkUrl || null, kind: kindOf(a.subtitle || ''), foundAt: now }));
}

/** Looks at the artists not looked at today and returns everything new, newest first. */
export async function findReleases(who: string, artists: { id: string; name: string }[], stop: () => boolean = () => false): Promise<Release[]> {
  const kept = read(who);
  const now = Date.now();
  const due = artists.filter((a) => now - (kept.checked[a.id] || 0) > DAY).sort((a, b) => (kept.checked[a.id] || 0) - (kept.checked[b.id] || 0)).slice(0, 25);
  for (const a of due) {
    if (stop()) break;
    try {
      const page = await window.grooveDesktop.music.getArtistDetail(a.id);
      const albums = (page.albums || []).filter((x) => x.kind === 'album');
      if (albums.length) {
        for (const r of whatsNew(a, albums, kept.known[a.id] || null, now)) if (!kept.found.some((f) => f.id === r.id)) kept.found.unshift(r);
        kept.known[a.id] = Array.from(new Set([...albums.map((x) => x.id), ...(kept.known[a.id] || [])])).slice(0, 120);
      }
      kept.checked[a.id] = now;
    } catch {
      /* Offline or a page that won't open: tomorrow. */
    }
    await new Promise((r) => setTimeout(r, 400));
  }
  const following = new Set(artists.map((a) => a.id));
  kept.found = kept.found.filter((r) => now - r.foundAt < KEEP_MS && following.has(r.artistId)).slice(0, 60);
  for (const id of Object.keys(kept.known)) if (!following.has(id)) delete kept.known[id], delete kept.checked[id];
  write(who, kept);
  return kept.found;
}

/** At most one notice a week: what came out since the last one. Null when there is nothing to say. */
export function weeklyNotice(who: string, now = Date.now()): { title: string; body: string } | null {
  const kept = read(who);
  if (now - kept.toldAt < 7 * DAY) return null;
  const fresh = kept.found.filter((r) => r.foundAt > kept.toldAt);
  if (!fresh.length) return null;
  kept.toldAt = now;
  write(who, kept);
  const first = fresh[0];
  return {
    title: fresh.length === 1 ? `New from ${first.artist}` : `New music from ${Array.from(new Set(fresh.map((r) => r.artist))).slice(0, 2).join(' and ')}`,
    body: fresh.length === 1 ? first.title : `${first.title} and ${fresh.length - 1} more`,
  };
}
