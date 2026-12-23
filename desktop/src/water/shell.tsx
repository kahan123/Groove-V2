import React, { useEffect, useState } from 'react';
import { warmHooksOnStartup } from '../engine/hookFeed';
import { refreshAiQuota, setAiQuota } from '../engine/ai';
import { useBadgePolling, useBadges } from '../engine/social';
import { onFrame } from '../engine/frame';
import { bridge, useEng } from '../engine/useEngine';
import { Icon, type IconName } from '../ui/icons';
import { Art, Avatar, cx, splitTitle, useCompact } from '../ui/kit';
import { useNav, type Route } from '../ui/nav';
import { IconBtn, PlayDrop, Segmented, Slider } from './parts';
import { Card } from './card';
import { Title, TONES } from './pages';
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

type Tab = 'home' | 'explore' | 'hooks' | 'library' | 'more';
export function Dock() {
  const e = useEng();
  const nav = useNav();
  const compact = useCompact();
  const badges = useBadges();
  const r = nav.route.name;
  const tab: Tab = r === 'home' || r === 'explore' || r === 'hooks' || r === 'library' ? r : r === 'detail' || r === 'public' || r === 'disliked' ? 'library' : 'more';
  const go = (t: Tab) => nav.go({ name: t } as Route);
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
  );
  const mini = t && (
    <div data-tour="player_bar" className="flex min-w-0 items-center gap-3">
      <button aria-label="Step closer to the song" onClick={() => nav.openPlayer('cover' as any)} className="press flex min-w-0 items-center gap-3.5 text-left">
        <Art url={t.artworkUrl} seed={t.id} radius={16} className={cx('h-[58px] w-[58px]', compact && '!h-[50px] !w-[50px]')} />
        <span className="min-w-0">
          <span className="block truncate1 text-[18.5px] font-semibold">{splitTitle(t.title)[0]}</span>
          <span key={line} className="surface block truncate1 text-[15.5px] ink2">{line}</span>
        </span>
      </button>
      {compact && <span className="flex-1" />}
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
  return <Lagoon className="!fixed inset-x-0 bottom-0 z-[30]">{dock}</Lagoon>;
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
