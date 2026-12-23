/*
 * Finds the song someone meant in a list of search results, or nothing. Used for songs an AI names:
 * it can misremember, so a result has to really be that song. Pure, so it's tested.
 */
interface Named {
  title: string;
  artist: string;
}

// Vowel signs in Hindi, Punjabi and other scripts are marks (\p{M}); dropping them would break words up.
export const plain = (s: string) =>
  s
    .normalize('NFKD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/&/g, ' and ')
    .replace(/[^\p{L}\p{M}\p{N}]+/gu, ' ')
    .trim();
const bare = (s: string) => plain(s.replace(/\(.*?\)|\[.*?\]/g, ' ').split(/\s[|–—]\s|\s-\s/)[0]) || plain(s);
const VERSION = /\b(lofi|lo fi|slowed|reverb|sped up|nightcore|remix|cover|karaoke|instrumental|live|unplugged|acoustic|8d|mashup|reprise|tribute|ringtone)\b/;

const words = (s: string) => new Set(s.split(' ').filter(Boolean));
const share = (a: Set<string>, b: Set<string>) => (a.size ? [...a].filter((w) => b.has(w)).length / a.size : 0);

/** 0 when it isn't that song; higher is a better match. */
export function matchScore(want: Named, got: Named): number {
  const a = bare(want.title);
  const b = bare(got.title);
  if (!a || !b) return 0;
  let s: number;
  if (a === b) s = 1;
  else if (a.replace(/ /g, '') === b.replace(/ /g, '')) s = 0.97;
  else {
    const over = Math.min(share(words(a), words(b)), share(words(b), words(a)));
    if (over < 0.6) return 0;
    s = over * 0.8;
  }
  const wantArtist = plain(want.artist);
  const people = plain(got.artist);
  const first = plain(want.artist.split(/,|&|\bfeat\.?|\bft\.?/i)[0]);
  const known = wantArtist && wantArtist !== 'unknown artist';
  const same = !!first && (people.includes(first) || share(words(first), words(people)) >= 0.5);
  // The right title by someone else is usually a cover; only an exact title is believed then.
  if (known && !same) {
    if (s < 0.97) return 0;
    s -= 0.45;
  }
  const asked = VERSION.test(plain(want.title));
  const isVersion = VERSION.test(plain(got.title));
  if (isVersion && !asked) s -= 0.35;
  if (asked && !isVersion) s -= 0.2;
  return Math.max(0, s);
}

/** The best match, or null when none of them is really the song. */
export function matchSong<T extends Named>(want: Named, results: T[]): T | null {
  let best: T | null = null;
  let top = 0.4;
  results.forEach((r, i) => {
    // Search order breaks ties: the original usually comes first.
    const s = matchScore(want, r) - i * 0.004;
    if (s > top) {
      top = s;
      best = r;
    }
  });
  return best;
}
