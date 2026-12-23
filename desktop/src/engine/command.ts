/*
 * What you ask for, understood on this PC. "play kesariya and slow it down", "sleep in 20 minutes",
 * "agla gaana", "skip to the best part". Several requests in one line work. Anything that isn't a command
 * is a search; anything that describes a feeling goes to Groove AI.
 */
export type Action =
  | { do: 'play'; q: string; how: 'now' | 'next' | 'queue' | 'radio' }
  | { do: 'pause' | 'resume' | 'next' | 'prev' | 'restart' | 'hook' | 'like' | 'dislike' | 'download' | 'lyrics' | 'queue' | 'video' | 'poster' | 'meaning' | 'mixOrder' }
  | { do: 'seek'; to?: number; by?: number }
  | { do: 'volume'; to?: number; by?: number }
  | { do: 'speed'; rate: number }
  | { do: 'mood'; id: 'slowed' | 'nightcore' | 'normal' }
  | { do: 'sleep'; min?: number; end?: boolean; off?: boolean }
  | { do: 'fx'; key: 'loudness' | 'vocal' | 'orbit' | 'bass'; on: boolean }
  | { do: 'shuffle' | 'repeat' | 'automix'; on: boolean; one?: boolean }
  | { do: 'playlist'; name: string; withCurrent: boolean }
  | { do: 'addTo'; name: string }
  | { do: 'open'; page: Page }
  | { do: 'theme'; to: 'dark' | 'light' }
  | { do: 'vibe'; prompt: string };

export type Page = 'home' | 'explore' | 'hooks' | 'library' | 'liked' | 'downloads' | 'local' | 'sound' | 'settings' | 'stats' | 'messages' | 'friends' | 'community' | 'chat' | 'jam' | 'blend' | 'import';

const WORDS: Record<string, number> = { a: 1, an: 1, one: 1, ek: 1, two: 2, do: 2, three: 3, four: 4, five: 5, paanch: 5, ten: 10, das: 10, fifteen: 15, twenty: 20, bees: 20, thirty: 30, forty: 40, fortyfive: 45, sixty: 60, half: 0.5 };
const num = (s: string) => {
  const k = s.toLowerCase().replace(/[\s-]/g, '');
  return k in WORDS ? WORDS[k] : parseFloat(s);
};
const N = '(\\d+(?:\\.\\d+)?|a|an|one|ek|two|three|four|five|paanch|ten|das|fifteen|twenty|bees|thirty|forty(?:[ -]five)?|sixty|half)';

const PAGES: [RegExp, Page][] = [
  [/^home$/, 'home'],
  [/^(explore|search|browse)$/, 'explore'],
  [/^hooks?$|^reels?$/, 'hooks'],
  [/^(library|playlists?|my playlists|my music)$/, 'library'],
  [/^(liked|likes|favou?rites|liked songs)$/, 'liked'],
  [/^(downloads?|offline)$/, 'downloads'],
  [/^(local( files)?)$/, 'local'],
  [/^(sound|effects|equali[sz]er|eq)$/, 'sound'],
  [/^settings?$|^preferences$/, 'settings'],
  [/^(stats|statistics|my stats)$/, 'stats'],
  [/^(messages?|chats?|dms?|inbox)$/, 'messages'],
  [/^friends?$/, 'friends'],
  [/^(community|charts?)$/, 'community'],
  [/^(ai|groove ai|ai chat)$/, 'chat'],
  [/^(jam|listen together)$/, 'jam'],
  [/^blend$/, 'blend'],
  [/^import$/, 'import'],
];

// Words that describe how it should feel rather than what it's called.
const FEEL = /\b(something|anything|vibes?|mood|songs? (for|to|about|like)|music (for|to|like)|gaane|gaana kuch|kuch|chill|rainy|late[- ]night|workout|gym|road ?trip|heartbreak|party|study|sleepy|romantic|sad|happy|energetic)\b/;

/**
 * "play …" asks for a song by name unless what follows is plainly a description: "play something chill",
 * "play sad songs", "play music for studying". A mood word inside a title ("Party Rock Anthem", "Don't
 * Worry Be Happy", "Something Just Like This") is still a title.
 */
const MOOD = '(?:chill|rainy|late[- ]night|workout|gym|road ?trip|heartbreak|party|study|sleepy|romantic|sad|happy|energetic|calm|soft|old|new|upbeat|relaxing|slow|love)';
const FEELING = new RegExp(
  `^(?:some|a few|good|nice)?\\s*(?:${MOOD}\\s+)+(?:songs?|music|vibes?|mix|playlist|tunes|beats|gaane|hits)\\b|^(?:something|anything|kuch)\\s+(?:${MOOD}|for|to|that|good|nice|fun|else|different)\\b|\\b(?:songs?|music|gaane) (?:for|to|about|like|that)\\b|^some ${MOOD}$`
);

type Rule = [RegExp, (m: RegExpMatchArray) => Action | null];
const RULES: Rule[] = [
  [/^(pause|stop|stop (the )?(music|song|playing)|band kar(o| do)?|ruk(o| ja)?|roko)$/, () => ({ do: 'pause' })],
  [/^(play|resume|continue|unpause|chala(o| do)?|start)$/, () => ({ do: 'resume' })],
  [/^(next|skip|next (song|track|one)|skip (this|it|song|this (song|one))|agla( gaana| wala)?|aage)$/, () => ({ do: 'next' })],
  [/^(prev(ious)?|go back|previous (song|track)|last (song|one)|pichla( gaana| wala)?|peeche)$/, () => ({ do: 'prev' })],
  [/^(restart|start over|from the (start|beginning)|play (it )?again|shuru se|replay)$/, () => ({ do: 'restart' })],
  [/^(skip|jump|go|take me)? ?(straight )?(to )?(the )?(best part|hook|chorus|drop|good part|best bit)$/, () => ({ do: 'hook' })],
  [/^(?:go|jump|skip|seek) to (\d+):(\d{2})$/, (m) => ({ do: 'seek', to: (+m[1] * 60 + +m[2]) * 1000 })],
  [new RegExp(`^(?:skip|jump|go|forward|aage)(?: ahead| forward)?(?: by)? ${N} ?(s|secs?|seconds?|m|mins?|minutes?)$`), (m) => ({ do: 'seek', by: num(m[1]) * (/^m/.test(m[2]) ? 60000 : 1000) })],
  [new RegExp(`^(?:rewind|back|go back|peeche)(?: by)? ${N} ?(s|secs?|seconds?|m|mins?|minutes?)$`), (m) => ({ do: 'seek', by: -num(m[1]) * (/^m/.test(m[2]) ? 60000 : 1000) })],
  [/^(?:set )?(?:the )?vol(?:ume)?(?: to| at)? (\d{1,3}) ?%?$/, (m) => ({ do: 'volume', to: Math.min(100, +m[1]) / 100 })],
  [/^(louder|volume up|turn (it )?up|increase (the )?volume|awaaz badha(o| do)?|tez awaaz)$/, () => ({ do: 'volume', by: 0.15 })],
  [/^(quieter|softer|volume down|turn (it )?down|lower (the )?volume|awaaz kam( karo)?)$/, () => ({ do: 'volume', by: -0.15 })],
  [/^mute$/, () => ({ do: 'volume', to: 0 })],
  [/^(unmute|sound on|volume back)$/, () => ({ do: 'volume', to: -1 })],
  [/^(slow(ed)? ?(\+|and|&) ?reverb|slowed|lofi (this|it)|make it (lofi|slowed))$/, () => ({ do: 'mood', id: 'slowed' })],
  [/^(slow (it|this) down|slower|make it slower|dheere|slow)$/, () => ({ do: 'mood', id: 'slowed' })],
  [/^(nightcore|make it nightcore|speed (it|this) up|faster|make it faster|tez)$/, () => ({ do: 'mood', id: 'nightcore' })],
  [/^(normal|normal speed|back to normal|reset (the )?(speed|sound|effects)|original speed|1x)$/, () => ({ do: 'mood', id: 'normal' })],
  [/^(?:(?:set )?speed(?: to)? |play at )?(\d(?:\.\d+)?) ?x$|^speed (\d(?:\.\d+)?)$/, (m) => ({ do: 'speed', rate: Math.max(0.5, Math.min(2, +(m[1] || m[2]))) })],
  [/^(?:cancel|turn off|stop|no) (?:the )?(?:sleep(?: timer)?|timer)$|^sleep(?: timer)? off$/, () => ({ do: 'sleep', off: true })],
  [/^(?:stop|sleep|pause|band karo)(?: playing)? (?:after|at the end of) (?:this|the) (?:song|track|one)$/, () => ({ do: 'sleep', end: true })],
  [new RegExp(`^(?:sleep|stop|sleep timer|pause|band karo|turn off)(?: the music| playing)?(?: in| after| for)? ${N}(?: an?)? ?(h|hrs?|hours?|m|mins?|minutes?)?(?: baad| mein)?$`), (m) => ({ do: 'sleep', min: Math.max(1, Math.round(num(m[1]) * (/^h/.test(m[2] || '') ? 60 : 1))) })],
  [new RegExp(`^${N} ?(mins?|minutes?|hours?) (?:mein|baad) band kar(?:o| do)$`), (m) => ({ do: 'sleep', min: Math.round(num(m[1]) * (/^h/.test(m[2]) ? 60 : 1)) })],
  [/^(karaoke|remove (the )?(vocals?|voice)|no vocals?|instrumental( mode)?|vocals? off)$/, () => ({ do: 'fx', key: 'vocal', on: true })],
  [/^(vocals? (on|back)|bring (the )?vocals? back|karaoke off)$/, () => ({ do: 'fx', key: 'vocal', on: false })],
  [/^(8d|8d (audio|mode)|orbit|spatial( orbit)?)( on)?$/, () => ({ do: 'fx', key: 'orbit', on: true })],
  [/^(8d|orbit|spatial( orbit)?) off$/, () => ({ do: 'fx', key: 'orbit', on: false })],
  [/^(more bass|bass (boost|up)|boost (the )?bass|bass badhao)$/, () => ({ do: 'fx', key: 'bass', on: true })],
  [/^(less bass|bass (down|off))$/, () => ({ do: 'fx', key: 'bass', on: false })],
  [/^(normali[sz]e|same volume|loudness)( on)?$/, () => ({ do: 'fx', key: 'loudness', on: true })],
  [/^shuffle( on| (it|the queue|my queue))?$/, () => ({ do: 'shuffle', on: true })],
  [/^shuffle off$|^(stop|don'?t) shuffl(e|ing)$/, () => ({ do: 'shuffle', on: false })],
  [/^(repeat|loop) (this|this song|one|it|song)$/, () => ({ do: 'repeat', on: true, one: true })],
  [/^(repeat|loop)( on| all| the queue)?$/, () => ({ do: 'repeat', on: true })],
  [/^(repeat|loop) off$|^stop (repeating|looping)$/, () => ({ do: 'repeat', on: false })],
  [/^(automix|auto ?mix|dj mode|mix)( on)?$|^mix (it|them|the songs|like a dj)$/, () => ({ do: 'automix', on: true })],
  [/^(automix|auto ?mix|dj mode) off$/, () => ({ do: 'automix', on: false })],
  [/^(sort|order|arrange) (the |my )?queue( (for|by) (mixing|mix|key|tempo|bpm))?$|^mix in key$/, () => ({ do: 'mixOrder' })],
  [/^(like|love|save|heart)( this| it| this song| this one)?$|^i (like|love) (this|it)( song| one)?$/, () => ({ do: 'like' })],
  [/^(dislike|hate)( this| it| this song)?$|^(never|don'?t) play (this|it)( again)?$/, () => ({ do: 'dislike' })],
  [/^(download|save offline)( this| it| this song)?$/, () => ({ do: 'download' })],
  [/^(show |open )?(the )?lyrics$/, () => ({ do: 'lyrics' })],
  [/^(show |open )?(the |my )?(queue|up next)$|^what'?s next$/, () => ({ do: 'queue' })],
  [/^(show |play |watch )?(the )?(music )?video$/, () => ({ do: 'video' })],
  [/^(make |open )?(a )?(lyric )?poster$/, () => ({ do: 'poster' })],
  [/^what('?s| is| does)?.*(song|this|it).*(about|mean(ing)?)$|^(explain|meaning of) (this|it|the (song|lyrics))$|^iska matlab( kya hai)?$/, () => ({ do: 'meaning' })],
  [/^(?:make|create|new|start)(?: me)? (?:a )?(?:new )?playlist(?: called| named)? (.+?)( with (?:this|it|this song))?$/, (m) => (FEEL.test(m[1]) || /^(of|with|for)\b/.test(m[1]) ? { do: 'vibe', prompt: m[1].replace(/^(of|with|for) /, '') } : { do: 'playlist', name: m[1], withCurrent: !!m[2] })],
  [/^(?:add|save|put)(?: this| it| this song)? (?:to|in|into) (?:my )?(.+?)(?: playlist)?$/, (m) => ({ do: 'addTo', name: m[1] })],
  [/^(dark|light)( mode| theme)?$|^(?:switch to |turn on )(dark|light)( mode| theme)?$/, (m) => ({ do: 'theme', to: (m[1] || m[3]) as 'dark' | 'light' })],
  [/^(?:go to|open|show|take me to)(?: me)?(?: the| my)? (.+)$/, (m) => page(m[1])],
  [/^(?:queue(?: up)?|add) (.+?)(?: to (?:the |my )?queue)?$/, (m) => song(m[1], 'queue')],
  [/^play (.+) next$|^(.+) (?:play|bajao|laga(?:o| do)) next$/, (m) => song(m[1] || m[2], 'next')],
  [/^(?:start )?(?:a )?radio (?:of|for|from|based on|like) (.+)$|^(.+) radio$/, (m) => song(m[1] || m[2], 'radio')],
  [/^(?:more|songs|play more|something) like (?:this|it)$|^(?:start )?(?:a )?radio$/, () => ({ do: 'play', q: '', how: 'radio' })],
  [/^(?:please )?(?:can you )?(?:play|put on|baja(?:o| do)?|chala(?:o| do)|laga(?:o| do)|sunao) (.+)$/, (m) => song(m[1], 'now')],
  [/^(.+?) (?:baja(?:o| do)?|chala(?:o| do)|laga(?:o| do)|sunao|suna do)$/, (m) => song(m[1], 'now')],
];

function page(s: string): Action | null {
  const hit = PAGES.find(([r]) => r.test(s.trim()));
  return hit ? { do: 'open', page: hit[1] } : null;
}
function song(raw: string, how: 'now' | 'next' | 'queue' | 'radio'): Action | null {
  const q = raw.trim().replace(/^(the song|song|track|gaana) /, '');
  if (!q || /^(this|it|music|some music)$/.test(q)) return how === 'now' ? { do: 'resume' } : null;
  const p = PAGES.find(([r]) => r.test(q));
  if (p && ['liked', 'downloads', 'local'].includes(p[1])) return { do: 'open', page: p[1] };
  if (how === 'now' && FEELING.test(q)) return { do: 'vibe', prompt: q };
  return { do: 'play', q, how };
}

function one(text: string): Action | null {
  const s = text.trim().replace(/[.!?]+$/, '').replace(/^(hey groove|groove|ok|please|now|also|then|phir)[, ]+/, '').replace(/[, ]+(please|yaar|bhai|na|now)$/, '').trim();
  if (!s) return null;
  for (const [re, fn] of RULES) {
    const m = s.match(re);
    if (m) {
      const a = fn(m);
      if (a) return a;
    }
  }
  return null;
}

/** The requests in a line, in order. Empty when it reads like a search. */
export function parseCommand(input: string): Action[] {
  const text = input.toLowerCase().replace(/[’‘]/g, "'").replace(/\s+/g, ' ').trim();
  if (!text) return [];
  const cuts = text.split(/\s*(?:,\s*(?:and |then |aur )?|\band then\b|\bthen\b|\band\b|\baur\b|&)\s*/).filter(Boolean);
  if (cuts.length > 1) {
    // "rock and roll" is one thing; "pause and sleep" is two. Join pieces until each one is a request.
    const out: Action[] = [];
    let i = 0;
    while (i < cuts.length) {
      const a = one(cuts[i]);
      if (!a) break;
      out.push(a);
      i++;
    }
    if (i === cuts.length) return out;
    // Try "play X and Y, then Z": the first request may hold an "and" in its name.
    for (let j = cuts.length - 1; j >= 1; j--) {
      const tail = cuts.slice(j).map(one);
      if (tail.some((x) => !x)) break;
      const at = text.lastIndexOf(cuts[j]);
      const head = one(text.slice(0, at).replace(/\s*(?:,|and then|then|and|aur|&)\s*$/, ''));
      if (head) return [head, ...(tail as Action[])];
    }
  }
  const whole = one(text);
  return whole ? [whole] : [];
}

/** Does it describe a feeling more than a title? */
export const soundsLikeAVibe = (input: string) => {
  const s = input.toLowerCase().trim();
  return s.split(/\s+/).length >= 3 && FEEL.test(s);
};
