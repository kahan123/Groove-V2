import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { useEng } from '../engine/useEngine';
import { useNav, type Route } from '../ui/nav';
import { Btn } from './parts';
import { Card } from './card';
import { TONES } from './pages';

/*
 * First-run help. "What's new" once per version, "Welcome" for a new account, then one tour: it opens each
 * page and lights up the thing it's talking about, so you're shown the app, not a picture of it.
 */
export const ONBOARDING_VERSION = '6.3.0';
const SEEN = 'groove.whatsNewSeen';
const NEW_ACCOUNT = 'groove.welcomeAccount';
/** Call right after an account is made: it gets the welcome and the tour. */
export function markNewAccount(userId: string | null | undefined) {
  if (userId) localStorage.setItem(NEW_ACCOUNT, userId);
}
type Intro = 'whatsNew' | 'welcome';
interface TourApi {
  showWhatsNew: () => void;
  startTour: () => void;
}
const Ctx = createContext<TourApi | null>(null);
export const useTour = () => useContext(Ctx);

const STEPS: { route: Route; target: string | null; title: string; body: string }[] = [
  { route: { name: 'home' }, target: null, title: 'Songs stand on the water', body: 'Drag them along. Tap the one in front to play it. The water takes its colour from the cover.' },
  { route: { name: 'home' }, target: 'player_bar', title: 'Step closer', body: 'Tap the song to stand in front of it. Swipe across for the next one, up for the words. Scroll the words and tap a line to go there.' },
  { route: { name: 'explore' }, target: 'search_field', title: 'Search', body: 'Songs, albums and artists, or a mood to browse. On a PC, Ctrl K takes whole sentences, like “play Kesariya and slow it down”.' },
  { route: { name: 'hooks' }, target: null, title: 'Hooks', body: 'The best part of song after song. Pull up and the next one washes in. Tap twice to like it, and it learns.' },
  { route: { name: 'library' }, target: null, title: 'Your library', body: 'Playlists, liked songs, and what’s saved on this device. The song that’s playing fills its card as it goes.' },
  { route: { name: 'more' }, target: null, title: 'Everything else', body: 'Friends, messages, Jam, Blend, your year and settings. It’s all one tap away in More.' },
  { route: { name: 'friends' }, target: 'friends_suggest', title: 'Friends', body: 'Whoever is listening right now has a green dot. Tap “Play it too” to hear what they’re hearing.' },
  { route: { name: 'community' }, target: 'community_tabs', title: 'Community', body: 'Playlist battles, song requests, open rooms, and people whose taste matches yours.' },
  { route: { name: 'chat' }, target: 'ai_composer', title: 'Groove AI', body: 'Ask for a mood, a playlist, or what a song means. It knows what you’ve been playing.' },
  { route: { name: 'sound' }, target: null, title: 'Sound', body: 'Slow a song down, speed it up, or pull the glasses to change the bass, width and pitch.' },
];
const NEW: [string, string][] = [
  ['Songs start sooner', 'Groove gets the ones you’re likely to press ready, so they begin right away.'],
  ['Already there', 'Home, albums, searches, chats and your year open at once, also without internet.'],
  ['Your year, to share', 'Your top songs, artists and minutes as pictures you can send.'],
  ['A Jam that works', 'Join with a QR code, add songs and vote. Everyone hears the same second.'],
  ['Carry on where you left off', 'Open Groove on your other device and it offers the song you were in.'],
  ['New from artists you follow', 'Fresh albums and singles have their own row on Home.'],
  ['Words with the singer', 'Lyrics light up word by word, and you can sing along for points.'],
  ['A proper library', 'Save albums, put playlists in folders, search everything, and pick many songs at once.'],
  ['Bring more music in', 'Playlists from Apple Music and JioSaavn, or a CSV file.'],
  ['Blend for groups', 'One playlist from everyone’s taste, new every week.'],
];
const HELLO: [string, string][] = [
  ['Home', 'Songs picked from what you play and like'],
  ['Hooks', 'The best part of song after song'],
  ['Friends', 'See what they’re hearing, and listen together'],
  ['Groove AI', 'A playlist for any mood you can describe'],
];

export function TourProvider({ children }: { children: ReactNode }) {
  const e = useEng();
  const on = !!e.vault?.account.token;
  const id = on ? e.vault?.account.user?.id || null : null;
  const [intro, setIntro] = useState<Intro | null>(null);
  const [step, setStep] = useState(-1);
  useEffect(() => {
    if (!on) setIntro(null), setStep(-1);
  }, [on]);
  useEffect(() => {
    if (!id) return;
    const t = setTimeout(() => {
      if (localStorage.getItem(NEW_ACCOUNT) === id) {
        localStorage.removeItem(NEW_ACCOUNT);
        localStorage.setItem(SEEN, ONBOARDING_VERSION);
        setIntro('welcome');
      } else if (localStorage.getItem(SEEN) !== ONBOARDING_VERSION) setIntro('whatsNew');
    }, 1400);
    return () => clearTimeout(t);
  }, [id]);
  const seen = () => localStorage.setItem(SEEN, ONBOARDING_VERSION);
  const api = useMemo<TourApi>(() => ({ showWhatsNew: () => (setStep(-1), setIntro('whatsNew')), startTour: () => (setIntro(null), setStep(0)) }), []);
  return (
    <Ctx.Provider value={api}>
      {children}
      {on && intro && <Hello kind={intro} name={e.vault?.account.user?.username} go={() => (seen(), setIntro(null), setStep(0))} skip={() => (seen(), setIntro(null))} />}
      {on && step >= 0 && <Guide step={step} setStep={setStep} />}
    </Ctx.Provider>
  );
}

function Hello({ kind, name, go, skip }: { kind: Intro; name?: string; go: () => void; skip: () => void }) {
  useEffect(() => {
    const k = (ev: KeyboardEvent) => ev.key === 'Escape' && skip();
    addEventListener('keydown', k);
    return () => removeEventListener('keydown', k);
  }, [skip]);
  const list = kind === 'whatsNew' ? NEW : HELLO;
  return (
    <div role="dialog" aria-label={kind === 'whatsNew' ? 'What’s new' : 'Welcome'} className="fixed inset-0 z-[120]" style={{ background: 'var(--veil)', animation: 'fadeIn .3s both' }}>
      <div className="scroll h-full">
          <div className="mx-auto flex min-h-full max-w-[1060px] flex-col justify-center px-7 py-12">
            <h1 className="hk surface m-0 text-[clamp(40px,6vw,72px)]">{kind === 'whatsNew' ? 'What’s new' : `Hello${name ? `, ${name}` : ''}`}</h1>
            <div className="mt-6 grid gap-3 md:grid-cols-2">
              {list.map(([a, b], i) => (
                <Card key={a} level={`${32 + ((i * 13) % 4) * 8}%`} tone={TONES[(i * 3 + 1) % TONES.length]} className="surface p-4" style={{ ['--i' as string]: i * 2 + 3 }}>
                  <p className="m-0 text-[18px] font-semibold">{a}</p>
                  <p className="m-0 mt-1 text-[15px] leading-[1.4] ink2">{b}</p>
                </Card>
              ))}
            </div>
            <div className="surface sticky bottom-0 mt-5 flex flex-wrap gap-3 pb-[calc(18px+var(--sab))] pt-4" style={{ ['--i' as string]: 16, background: 'linear-gradient(transparent, var(--ground) 30%)' }}>
              <Btn size="lg" onClick={go}>
                Show me around
              </Btn>
              <Btn size="lg" kind="cream" onClick={skip}>
                {kind === 'whatsNew' ? 'Straight to the music' : 'I’ll find my way'}
              </Btn>
            </div>
          </div>
      </div>
    </div>
  );
}

function Guide({ step, setStep }: { step: number; setStep: (n: number) => void }) {
  const nav = useNav();
  const s = STEPS[Math.min(step, STEPS.length - 1)];
  const [low, setLow] = useState(true);
  const end = useCallback(() => {
    setStep(-1);
    nav.go({ name: 'home' });
  }, [nav, setStep]);
  const go = useCallback((i: number) => (i >= STEPS.length ? end() : setStep(Math.max(0, i))), [end, setStep]);
  useEffect(() => {
    if (nav.playerOpen) nav.closePlayer();
    nav.go(s.route);
    setLow(true);
    // The thing being talked about lights up, and the card keeps out of its way.
    let lit: Element[] = [];
    const look = () => {
      const el = s.target ? [...document.querySelectorAll(`[data-tour="${s.target}"]`)].find((x) => x.getBoundingClientRect().width > 2) : null;
      if (!el) return;
      const r = el.getBoundingClientRect();
      el.classList.add('spot');
      lit.push(el);
      setLow(r.top + r.height / 2 < innerHeight * 0.55);
    };
    const a = setTimeout(look, 700);
    return () => {
      clearTimeout(a);
      lit.forEach((el) => el.classList.remove('spot'));
      lit = [];
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [step]);
  useEffect(() => {
    const k = (ev: KeyboardEvent) => {
      if (ev.key === 'Escape') ev.preventDefault(), end();
      if (ev.key === 'ArrowRight' || ev.key === 'Enter') ev.preventDefault(), go(step + 1);
      if (ev.key === 'ArrowLeft') ev.preventDefault(), go(step - 1);
    };
    addEventListener('keydown', k, true);
    return () => removeEventListener('keydown', k, true);
  }, [end, go, step]);
  return (
    <div className="fixed inset-0 z-[110]" onPointerDown={(ev) => ev.target === ev.currentTarget && go(step + 1)}>
      <div className="absolute inset-x-3 mx-auto max-w-[620px]" style={low ? { bottom: 'calc(var(--dock) + 16px)' } : { top: 74 }}>
        <Card level="46%" className="solid fade-in" key={String(low)}>
          <div className="p-5" key={step}>
            <p className="hk surface m-0 text-[24px]">{s.title}</p>
            <p className="surface m-0 mt-1.5 text-[16px] leading-[1.45]" style={{ ['--i' as string]: 2 }}>
              {s.body}
            </p>
            <div className="mt-5 flex items-center gap-3">
              <Btn onClick={() => go(step + 1)}>{step === STEPS.length - 1 ? 'Start listening' : 'Next'}</Btn>
              {step > 0 && (
                <Btn kind="ghost" onClick={() => go(step - 1)}>
                  Back
                </Btn>
              )}
              <span className="flex-1" />
              {step < STEPS.length - 1 && (
                <Btn kind="ghost" onClick={end}>
                  Skip
                </Btn>
              )}
            </div>
          </div>
        </Card>
      </div>
    </div>
  );
}
