import React, { useEffect, useLayoutEffect, useRef, useState } from 'react';
import type { Track } from '../../electron/types';
import { warmHooksOnStartup } from '../engine/hookFeed';
import { refreshAiQuota, setAiQuota } from '../engine/ai';
import { useBadgePolling, useBadges } from '../engine/social';
import { onFrame } from '../engine/frame';
import { bridge, useEng } from '../engine/useEngine';
import { Icon, type IconName } from '../ui/icons';
import { Art, Avatar, cx, splitTitle, useCompact, useMenu } from '../ui/kit';
import { useSongMenu } from '../ui/tracks';
import { useNav, type Route } from '../ui/nav';
import { IconBtn, PlayDrop, Segmented, Slider } from './parts';
import { Card } from './card';
import { Title, TONES } from './pages';
import { refreshNow } from './flow';
import { buzz, justHeld, useTouch } from './touch';
import { Lagoon } from './world';

/** Things that keep themselves up to date while you're signed in. */
export function useKeepers() {
  const e = useEng();
  const user = e.vault?.account.user;
  const on = !!e.vault?.account.token;
  useBadgePolling(on, user?.id);
  useEffect(() => {
    if (on && user?.id) warmHooksOnStartup(e.vault, user.id, () => e.isBuffering);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [on, user?.id]);
  useEffect(() => {
    if (!on || !e.aiOn) return void setAiQuota(null);
    void refreshAiQuota();
    const id = setInterval(() => void refreshAiQuota(), 10 * 60_000);
    return () => clearInterval(id);
  }, [on, e.aiOn, user?.id]);
}

export function TopBar() {
  const e = useEng();
  const nav = useNav();
  const compact = useCompact();
  return (
    <header className="drag-region pointer-events-none fixed inset-x-0 top-0 z-[60] flex h-[52px] items-center">
      <span className="flex-1" />
      <span className="pointer-events-auto no-drag flex pr-1">
        {!compact && !document.fullscreenElement && (
          <>
            {([['winMinimize', 'Minimize', () => bridge().window.minimize()], ['winMaximize', e.maximized ? 'Restore' : 'Maximize', () => bridge().window.maximizeToggle()], ['close', 'Close Groove', () => bridge().window.close()]] as [IconName, string, () => void][]).map(([icon, label, f]) => (
              <button key={icon} aria-label={label} title={label} onClick={f} className="press grid h-11 w-11 place-items-center ink2 hover:text-[var(--ink)]">
                <Icon name={icon} size={17} />
              </button>
            ))}
          </>
        )}
      </span>
      <span className="hidden">{nav.route.name}</span>
    </header>
  );
}

function MiniSong({ t, line, at = '' }: { t: Track; line?: React.ReactNode; at?: '' | 'before' | 'after' }) {
  return (
    <span className={cx('mini-song', at)} aria-hidden={!!at || undefined}>
      <Art url={t.artworkUrl} seed={t.id} radius={16} className="h-[50px] w-[50px]" />
      <span className="min-w-0 flex-1">
        <span className="block truncate1 text-[18.5px] font-semibold">{splitTitle(t.title)[0]}</span>
        <span key={String(line)} className={cx('block truncate1 text-[15.5px] ink2', !at && 'surface')}>{line || t.artist}</span>
      </span>
    </span>
  );
}
/** The song that's on, with its neighbours just out of sight. Push it aside and the next one is there; push it up and you're in front of it. */
function MiniSongs({ line }: { line?: React.ReactNode }) {
  const e = useEng();
  const nav = useNav();
  const menu = useSongMenu();
  const t = e.currentTrack!;
  const i = e.currentIndex;
  const before = i > 0 ? e.queue[i - 1] : null;
  const after = e.queue[i + 1] || (e.repeatMode === 'ALL' && e.queue.length > 1 ? e.queue[0] : null);
  const strip = useRef<HTMLSpanElement>(null);
  const back = useRef(0);
  const put = (x: string, ms: number) => {
    const s = strip.current;
    if (!s) return;
    s.style.transition = ms ? `transform ${ms}ms cubic-bezier(.2, .9, .25, 1)` : 'none';
    s.style.transform = x;
  };
  const land = (way: 1 | -1) => {
    put(`translate3d(${way * 100}%, 0, 0)`, 220);
    buzz(true);
    setTimeout(() => (way < 0 ? e.next() : e.jumpTo(i - 1)), 130);
    // In someone else's Jam they pick the songs: then it comes back.
    clearTimeout(back.current);
    back.current = window.setTimeout(() => put('', 380), 1300);
  };
  useLayoutEffect(() => {
    clearTimeout(back.current);
    put('', 0);
  }, [t.id, i]);
  const ref = useTouch<HTMLButtonElement>({
    still: true,
    free: true,
    at: 78,
    left: after ? () => land(-1) : null,
    right: before ? () => land(1) : null,
    up: () => nav.openPlayer('cover' as any),
    hold: (at) => menu(at, t),
    onPull: (x, _, letGo) => put(x ? `translate3d(${x.toFixed(1)}px, 0, 0)` : '', letGo ? 320 : 0),
  });
  return (
    <button ref={ref} type="button" aria-label={`${t.title}. Step closer to the song`} onClick={() => nav.openPlayer('cover' as any)} onContextMenu={(ev) => (ev.preventDefault(), justHeld() || menu(ev, t))} className="mini-songs">
      <span ref={strip} className="mini-strip">
        {before && <MiniSong t={before} at="before" />}
        <MiniSong t={t} line={line} />
        {after && <MiniSong t={after} at="after" />}
      </span>
    </button>
  );
}

type Tab = 'home' | 'explore' | 'hooks' | 'library' | 'more';
export function Dock() {
  const e = useEng();
  const nav = useNav();
  const compact = useCompact();
  const badges = useBadges();
  const r = nav.route.name;
  const tab: Tab = r === 'home' || r === 'explore' || r === 'hooks' || r === 'library' ? r : r === 'detail' || r === 'public' || r === 'disliked' ? 'library' : 'more';
  const go = (to: Tab) => {
    if (to !== tab || r !== to) return nav.go({ name: to } as Route);
    // The tab you're on already: back up. On Search it's the box you want, and at the top of a page, what's new.
    const page = document.querySelector<HTMLElement>('main.page');
    if (to === 'explore') dispatchEvent(new CustomEvent('groove:focus-search'));
    if (page && page.scrollTop > 6) page.scrollTo({ top: 0, behavior: 'smooth' });
    else if (to === 'home') void refreshNow();
  };
  const menu = useMenu();
  const songMenu = useSongMenu();
  const v = e.vault;
  /** Hold a tab for what you'd most likely do there. */
  const tabMenu = (at: { clientX: number; clientY: number }) => {
    const all = [...(tabsRef.current?.querySelectorAll('[role=tab]') || [])];
    const on = all.findIndex((b) => {
      const q = b.getBoundingClientRect();
      return at.clientX >= q.left && at.clientX <= q.right;
    });
    const which = (['home', 'explore', 'hooks', 'library', 'more'] as Tab[])[on];
    const liked = v?.likedTracks || [];
    if (which === 'home') menu(at, [{ label: 'Play something for me', icon: 'play', onClick: () => (e.recommended.length ? e.playAll(e.recommended, false, 'For you') : e.playAll(liked, true, 'Liked')) }, { label: 'Fetch new picks', icon: 'refresh', onClick: () => (nav.go({ name: 'home' }), void e.loadHome()) }]);
    else if (which === 'explore') menu(at, [{ label: 'Search', icon: 'search', onClick: () => (nav.go({ name: 'explore' }), setTimeout(() => dispatchEvent(new CustomEvent('groove:focus-search')), 60)) }, { label: 'Say it', icon: 'mic', onClick: () => (nav.go({ name: 'explore' }), setTimeout(() => dispatchEvent(new CustomEvent('groove:focus-search', { detail: 'voice' })), 60)) }, ...(e.aiOn ? [{ label: 'Ask Groove AI', icon: 'sparkle' as const, onClick: () => nav.go({ name: 'chat' }) }] : [])]);
    else if (which === 'library')
      menu(at, [
        ...(liked.length ? [{ label: 'Shuffle your liked songs', icon: 'shuffle' as const, onClick: () => e.playAll(liked, true, 'Liked') }] : []),
        { label: 'Liked songs', icon: 'heart', onClick: () => nav.go({ name: 'library', filter: 'liked' }) },
        { label: 'Saved on this device', icon: 'download', onClick: () => nav.go({ name: 'library', filter: 'downloads' }) },
        { label: 'New playlist', icon: 'add', onClick: () => nav.editPlaylist(null) },
      ]);
    else if (which === 'more') menu(at, [{ label: 'Messages', icon: 'chat', onClick: () => nav.go({ name: 'messages' }) }, { label: 'Friends', icon: 'users', onClick: () => nav.go({ name: 'friends' }) }, { label: 'Start a Jam', icon: 'radio', onClick: () => nav.go({ name: 'together', tab: 'jam' }) }, { label: 'Settings', icon: 'settings', onClick: () => nav.go({ name: 'settings' }) }]);
    else if (which === 'hooks') nav.go({ name: 'hooks' });
  };
  const tabsRef = useTouch<HTMLDivElement>({ hold: tabMenu, still: true });
  const t = e.currentTrack;
  const [ending, setEnding] = useState(false);
  useEffect(() => {
    let was = false;
    return onFrame((f) => {
      const now = f.playing && f.durationMs > 45_000 && f.durationMs - f.positionMs < 16_000;
      if (now !== was) setEnding((was = now));
    });
  }, []);
  const next = ending && e.repeatMode !== 'ONE' ? e.queue[e.currentIndex + 1] : null;
  const line = e.mixNote ? 'Mixing into the next one' : next ? `Next, ${splitTitle(next.title)[0]}` : t?.artist;
  const tabs = (
    <div ref={tabsRef} onContextMenu={(ev) => (ev.preventDefault(), justHeld() || tabMenu(ev))}>
    <Segmented<Tab>
      value={tab}
      onChange={go}
      height={compact ? 50 : 52}
      className={compact ? 'w-full' : ''}
      options={[
        { value: 'home', label: 'Home' },
        { value: 'explore', label: 'Search' },
        { value: 'hooks', label: 'Hooks' },
        { value: 'library', label: 'Library' },
        { value: 'more', label: badges.messages + (badges.notifications || 0) > 0 ? <span className="news">More</span> : 'More' },
      ]}
    />
    </div>
  );
  const mini = t && (
    <div data-tour="player_bar" className="flex min-w-0 items-center gap-3">
      {compact ? <MiniSongs line={line} /> : (
      <button aria-label="Step closer to the song" onClick={() => nav.openPlayer('cover' as any)} onContextMenu={(ev) => (ev.preventDefault(), songMenu(ev, t))} className="press flex min-w-0 items-center gap-3.5 text-left">
        <Art url={t.artworkUrl} seed={t.id} radius={16} className="h-[58px] w-[58px]" />
        <span className="min-w-0">
          <span className="block truncate1 text-[18.5px] font-semibold">{splitTitle(t.title)[0]}</span>
          <span key={line} className="surface block truncate1 text-[15.5px] ink2">{line}</span>
        </span>
      </button>
      )}
      <PlayDrop playing={e.isPlaying} buffering={e.isBuffering} onClick={() => void e.togglePlay()} size={50} />
      <IconBtn icon="next" label="Next" onClick={e.next} size={44} iconSize={24} />
    </div>
  );
  const home = r === 'home';
  const dock = compact ? (
    <footer className={cx('dock px-3 pb-[calc(10px+var(--sab))] pt-6', !home && 'bed')}>
      {mini && <div className="mb-3 px-2">{mini}</div>}
      {tabs}
    </footer>
  ) : (
    <footer className={cx('dock grid h-[96px] grid-cols-[minmax(0,1fr)_auto_minmax(0,1fr)] items-center gap-8 px-7', !home && 'bed')}>
      <div className="min-w-0">{mini}</div>
      {tabs}
      <div className="flex items-center justify-end gap-3">
        {t && (
          <>
            <Icon name="volume" size={20} className="ink2" />
            <div className="w-[132px]" onWheel={(ev) => e.setVolume(Math.max(0, Math.min(1, e.volume - Math.sign(ev.deltaY) * 0.04)))}>
              <Slider value={e.volume} onChange={e.setVolume} label="Volume" />
            </div>
          </>
        )}
      </div>
    </footer>
  );
  // The tabs have a small piece of water of their own, so the rest can lie still.
  return <Lagoon className="dock-water !fixed inset-x-0 bottom-0 z-[30]">{dock}</Lagoon>;
}

/** Every other place in Groove. */
export function MorePage() {
  const nav = useNav();
  const e = useEng();
  const badges = useBadges();
  const user = e.vault?.account.user;
  const places: { name: string; note: string; icon: IconName; badge?: number; go: () => void }[] = [
    { name: 'Groove AI', note: e.aiOn ? 'Ask for a mood, a playlist or a meaning' : 'Switched off in Settings', icon: 'sparkle', go: () => nav.go({ name: 'chat' }) },
    { name: 'Friends', note: 'Who’s listening to what', icon: 'users', badge: badges.notifications || 0, go: () => nav.go({ name: 'friends' }) },
    { name: 'Messages', note: 'Send songs and lyric clips', icon: 'chat', badge: badges.messages || 0, go: () => nav.go({ name: 'messages' }) },
    { name: 'Jam', note: 'Everyone hears the same moment', icon: 'radio', go: () => nav.go({ name: 'together', tab: 'jam' }) },
    { name: 'Blend', note: 'Your taste and a friend’s, mixed', icon: 'heart', go: () => nav.go({ name: 'together', tab: 'blend' }) },
    { name: 'Community', note: 'Charts, battles and open rooms', icon: 'globe', go: () => nav.go({ name: 'community' }) },
    { name: 'Sound', note: 'Slowed, nightcore, bass and more', icon: 'equalizer', go: () => nav.go({ name: 'sound' }) },
    { name: 'Your year', note: 'Minutes, songs and hours', icon: 'star', go: () => nav.go({ name: 'stats' }) },
    { name: 'Bring music in', note: 'From Spotify or YouTube Music', icon: 'download', go: () => nav.go({ name: 'import' }) },
    { name: 'Settings', note: 'Look, playback and privacy', icon: 'settings', go: () => nav.go({ name: 'settings' }) },
  ];
  return (
    <div>
      <Title>More</Title>
      <Card as="button" data-tour="account" level="44%" onClick={() => nav.setAccountOpen(true)} className="surface mb-3 flex w-full items-center gap-4 p-4 text-left">
        <Avatar name={user?.username || 'G'} size={54} />
        <span className="min-w-0 flex-1">
          <b className="block truncate1 text-[18px] font-semibold">{user?.username || 'Your account'}</b>
          <span className="block truncate1 text-[14.5px] ink2">Profile, accounts and sync</span>
        </span>
        <Icon name="chevronRight" size={20} className="ink2" />
      </Card>
      <div className="places">
        {places.map((p, i) => (
          <Card as="button" key={p.name} tone={TONES[(i * 3 + 1) % TONES.length]} level={`${34 + ((i * 13) % 4) * 7}%`} onClick={p.go} className="surface flex min-h-[126px] w-full flex-col items-start p-4 text-left" style={{ ['--i' as string]: i + 1 }}>
            <span className="flex w-full items-center">
              <Icon name={p.icon} size={24} />
              <span className="flex-1" />
              {!!p.badge && <b className="btn-main grid h-6 min-w-6 place-items-center rounded-full px-1.5 text-[13px] tnum">{p.badge}</b>}
            </span>
            <span className="flex-1" />
            <b className="mt-3 block text-[17px] font-semibold">{p.name}</b>
            <span className="block text-[13.5px] leading-[1.3] ink2">{p.note}</span>
          </Card>
        ))}
      </div>
    </div>
  );
}
