import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { Playlist, Track } from '../electron/types';
import { EngineContext, useEng, useEngine, type Engine } from './engine/useEngine';
import { HomePage } from './water/home';
import { Player } from './water/player';
import { Dock, MorePage, TopBar, useKeepers } from './water/shell';
import { ChatPage, SoundPage, TogetherPage } from './water/rooms';
import { StatsPage } from './water/year';
import { AddToPlaylistDialog, EditTrackDialog, PlaylistEditDialog, PosterDialog, SendToFriendDialog, type SendItem } from './water/dialogs';
import { HooksPage } from './water/hooks';
import { CommunityPage, FriendsPage, MessagesPage, ProfilePage } from './water/people';
import { AccountPanel, AuthForm, AuthScreen, ImportPage, LoadingScreen, Offline, SettingsPage, Toasts, UpdateDialog } from './water/settings';
import { AskBar } from './water/panels';
import { BarTitle, Refresher, refreshNow, ShortcutsSheet } from './water/flow';
import { NewsBanner, Notes } from './water/fresh';
import { jamCodeIn } from './engine/jam';
import { TourProvider } from './water/tour';
import { awake } from './engine/clock';
import { frame } from './engine/frame';
import { World } from './water/world';
import { IconBtn, MenuHost, Modal } from './ui/kit';
import { NavContext, type Nav, type PlayerPanel, type Route } from './ui/nav';
import { AdminPage, AdminUserPage } from './ui/pages/admin';
import { PageGuard } from './ui/ErrorBoundary';
import { tidy } from './engine/keep';
import { DetailPage, DislikedPage, LibraryPage, PublicPage, SearchPage } from './water/pages';
import { bridge } from './engine/useEngine';

export default function App({ use = useEngine }: { use?: () => Engine }) {
  const engine = use();
  return (
    <EngineContext.Provider value={engine}>
      <MenuHost>
        <Shell />
      </MenuHost>
    </EngineContext.Provider>
  );
}

/** Phones close pages that aren't in front when memory runs short. The app then opens the page with #back, and it's where it was. */
const WHERE = 'groove.where';
function whereWas(): Route[] {
  try {
    const w = JSON.parse(localStorage.getItem(WHERE) || 'null') as { at: number; stack: Route[] } | null;
    if (location.hash === '#back' && w && Date.now() - w.at < 6 * 3600_000 && w.stack.length) {
      // Only this once: a page that can't be shown shouldn't be opened again and again.
      localStorage.removeItem(WHERE);
      history.replaceState(null, '', location.pathname + location.search);
      return w.stack;
    }
  } catch {
    /* Home, then. */
  }
  return [{ name: 'home' }];
}

function Shell() {
  const e = useEng();
  useKeepers();
  const [stack, setStack] = useState<Route[]>(whereWas);
  const route = stack[stack.length - 1];
  const [playerOpen, setPlayerOpen] = useState(false);
  useEffect(() => {
    try {
      localStorage.setItem(WHERE, JSON.stringify({ at: Date.now(), stack: stack.slice(-6) }));
    } catch {
      /* Then it opens at Home. */
    }
  }, [stack]);
  const [playerPanel, setPlayerPanel] = useState<PlayerPanel>('cover' as PlayerPanel);
  const [accountOpen, setAccountOpen] = useState(false);
  const [addTrack, setAddTrack] = useState<Track | Track[] | null>(null);
  const [sending, setSending] = useState<SendItem | null>(null);
  const [editTrack, setEditTrack] = useState<Track | null>(null);
  const [editPl, setEditPl] = useState<{ open: boolean; pl: Playlist | null }>({ open: false, pl: null });
  const [poster, setPoster] = useState(false);
  const [adding, setAdding] = useState(false);
  const [asking, setAsking] = useState(false);
  const [keys, setKeys] = useState(false);
  // The first time your library is ready, the room is set once: rail, page, then the player bar.
  const inside = !!e.vault?.account.token;
  const [arriving, setArriving] = useState(true);
  useEffect(() => {
    if (!inside) return;
    const id = setTimeout(() => setArriving(false), 1500);
    return () => clearTimeout(id);
  }, [inside]);
  const mainRef = useRef<HTMLElement>(null);
  // Where you were on each page, so going back puts you (and the cover) exactly there.
  const places = useRef<{ top: number }[]>([]);
  const restore = useRef(0);
  React.useLayoutEffect(() => {
    mainRef.current?.scrollTo({ top: restore.current });
  }, [route]);
  const stackRef = useRef(stack);
  stackRef.current = stack;

  const go = useCallback((r: Route) => {
    const n = stackRef.current.length;
    if (JSON.stringify(stackRef.current[n - 1]) === JSON.stringify(r)) return setPlayerOpen(false);
    places.current[n - 1] = { top: mainRef.current?.scrollTop || 0 };
    awake(1200);
    setPlayerOpen(false);
    setAsking(false);
    restore.current = 0;
    setStack((s) => [...s.slice(-40), r]);
  }, []);
  const back = useCallback(() => {
    const n = stackRef.current.length;
    if (n < 2) return;
    const p = places.current[n - 2] || { top: 0 };
    awake(1200);
    restore.current = p.top;
    setStack((s) => (s.length > 1 ? s.slice(0, -1) : s));
  }, []);
  const playerOpenRef = useRef(playerOpen);
  playerOpenRef.current = playerOpen;
  const showPlayer = useCallback((open: boolean) => playerOpenRef.current !== open && setPlayerOpen(open), []);

  const nav: Nav = useMemo(
    () => ({
      route,
      go,
      back,
      ask: () => setAsking(true),
      canBack: stack.length > 1,
      playerOpen,
      openPlayer: (panel?: PlayerPanel) => {
        if (panel) setPlayerPanel(panel);
        showPlayer(true);
      },
      closePlayer: () => showPlayer(false),
      playerPanel,
      setPlayerPanel,
      accountOpen,
      setAccountOpen,
      addToPlaylist: setAddTrack,
      sendToFriend: setSending,
      editTrack: setEditTrack,
      editPlaylist: (pl) => setEditPl({ open: true, pl }),
      openPoster: () => setPoster(true),
      addAccount: () => setAdding(true),
    }),
    [accountOpen, back, go, playerOpen, playerPanel, route, showPlayer, stack.length]
  );

  // Deep links (playlist URLs opened with Groove) land on the import page.
  useEffect(() => {
    const link = e.pendingImport;
    if (!link || !inside) return;
    e.setPendingImport(null);
    const room = /jam[=/]/i.test(link) ? jamCodeIn(link) : null;
    const friend = link.match(/[?&]friend=([A-Za-z0-9-]{8,60})/)?.[1] || link.match(/groove:\/\/friend\/([A-Za-z0-9-]{8,60})/i)?.[1];
    if (room) {
      go({ name: 'together', tab: 'jam' });
      if (e.jamRoom?.roomCode !== room) void e.joinJam(room).catch((err: Error) => e.notify(err?.message || 'That room has closed'));
    } else if (friend) go({ name: 'profile', id: friend });
    else go({ name: 'import', tab: 'link', prefill: link });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [e.pendingImport, inside]);

  // Keyboard: everything in the list behind "?" (water/flow.tsx).
  const quiet = useRef(0.8);
  useEffect(() => {
    const k = (ev: KeyboardEvent) => {
      const el = ev.target as HTMLElement | null;
      const typing = !!el && (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA' || el.isContentEditable);
      const ctrl = ev.ctrlKey || ev.metaKey;
      const key = ev.key.toLowerCase();
      const did = () => ev.preventDefault();
      if (ctrl && key === 'k') return did(), setAsking((x) => !x);
      if (ctrl && key === 'f') return did(), go({ name: 'explore', focus: Date.now() });
      if (!e.vault?.account.token) return;
      if (ctrl && /^[1-5]$/.test(key)) return did(), go({ name: (['home', 'explore', 'hooks', 'library', 'more'] as const)[Number(key) - 1] });
      if (ctrl && key === 'l' && e.currentTrack) return did(), void e.like(e.currentTrack).then(() => e.notify(e.likedSet.has(e.currentTrack!.id) ? 'Out of your liked songs' : 'Liked'));
      if (ev.key === 'F5') return did(), void refreshNow();
      if (ev.altKey && ev.key === 'ArrowLeft') return did(), back();
      if (typing) return;
      const loud = (v: number) => (did(), e.setVolume(Math.max(0, Math.min(1, v))));
      if (ctrl && ev.key === 'ArrowRight') return did(), e.next();
      if (ctrl && ev.key === 'ArrowLeft') return did(), e.prev();
      if (ctrl && ev.key === 'ArrowUp') return loud(e.volume + 0.06);
      if (ctrl && ev.key === 'ArrowDown') return loud(e.volume - 0.06);
      if (ev.shiftKey && (ev.key === 'ArrowRight' || ev.key === 'ArrowLeft') && el?.getAttribute('role') !== 'slider' && e.currentTrack) return did(), e.seek(Math.max(0, Math.min((frame.durationMs || 0) - 1000, frame.positionMs + (ev.key === 'ArrowRight' ? 10_000 : -10_000))));
      if (ctrl || ev.altKey) return;
      if (ev.key === '?') return did(), setKeys((x) => !x);
      if (ev.key === '/') return did(), go({ name: 'explore', focus: Date.now() });
      if (document.querySelector('[role=dialog],[role=menu]')) return;
      // Hooks has its own song, and its own space bar.
      const hooks = stackRef.current[stackRef.current.length - 1].name === 'hooks' && !playerOpenRef.current;
      if (ev.code === 'Space' && el?.tagName !== 'BUTTON' && !hooks) return did(), void e.togglePlay();
      if (key === 'm') return loud(e.volume > 0.01 ? ((quiet.current = e.volume), 0) : quiet.current);
      if (!e.currentTrack || hooks) return;
      if (key === 's') e.toggleShuffle(), e.notify(e.shuffleEnabled ? 'Shuffle off' : 'Shuffle on');
      else if (key === 'r') e.cycleRepeat(), e.notify(e.repeatMode === 'OFF' ? 'Repeating the queue' : e.repeatMode === 'ALL' ? 'Repeating this song' : 'Repeat off');
      else if (key === 'q') nav.openPlayer('queue');
      else if (key === 'l' && !playerOpenRef.current) nav.openPlayer('lyrics');
    };
    // The button on the side of a mouse.
    const side = (ev: MouseEvent) => {
      if (ev.button === 3) ev.preventDefault(), playerOpenRef.current ? setPlayerOpen(false) : back();
    };
    window.addEventListener('keydown', k);
    window.addEventListener('mouseup', side);
    return () => {
      window.removeEventListener('keydown', k);
      window.removeEventListener('mouseup', side);
    };
  }, [back, e, go, nav]);

  const page = (() => {
    switch (route.name) {
      case 'home':
        return <HomePage />;
      case 'more':
        return <MorePage />;
      case 'explore':
        return <SearchPage focus={route.focus} q={route.q} />;
      case 'library':
        return <LibraryPage filter={route.filter} folder={route.folder} />;
      case 'detail':
        return <DetailPage view={route.view} />;
      case 'sound':
        return <SoundPage />;
      case 'import':
        return <ImportPage tab={route.tab} prefill={route.prefill} />;
      case 'together':
        return <TogetherPage tab={route.tab} />;
      case 'stats':
        return <StatsPage />;
      case 'chat':
        return <ChatPage />;
      case 'hooks':
        return <HooksPage />;
      case 'community':
        return <CommunityPage tab={route.tab} />;
      case 'friends':
        return <FriendsPage tab={route.tab} />;
      case 'profile':
        return <ProfilePage id={route.id} />;
      case 'messages':
        return <MessagesPage withId={route.with} />;
      case 'public':
        return <PublicPage id={route.id} />;
      case 'settings':
        return <SettingsPage />;
      case 'disliked':
        return <DislikedPage />;
      case 'admin':
        return <AdminPage />;
      case 'adminUser':
        return <AdminUserPage id={route.id} />;
    }
  })();
  useEffect(() => {
    // Old kept pages make room, once Groove has settled.
    const t = setTimeout(() => void tidy(), 20_000);
    return () => clearTimeout(t);
  }, []);
  const hasTrack = !!e.currentTrack;
  const state = useRef({ playerOpen, playerPanel, stack, e });
  state.current = { playerOpen, playerPanel, stack, e };
  /** Asked for from the icon on the home screen before the library was there. */
  const [owed, setOwed] = useState('');
  useEffect(() => {
    if (!owed || !inside || !e.vault) return;
    setOwed('');
    const liked = e.vault.likedTracks;
    if (liked.length) e.playAll(liked, true, 'Liked');
    else e.notify('Like a few songs first, then they play from here');
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [owed, inside, e.vault]);
  useEffect(() => {
    // The phone's back button: whatever is on top goes first.
    Object.assign(window, {
      grooveBack: () => {
        const s = state.current;
        if (document.querySelector('[role=dialog],[role=menu]')) {
          (document.activeElement || document.body).dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
          return true;
        }
        if (s.playerOpen && (s.playerPanel as string) === 'lyrics') return setPlayerPanel('cover' as PlayerPanel), true;
        if (s.playerOpen) return setPlayerOpen(false), true;
        if (s.stack.length > 1) return back(), true;
        if (s.stack[0].name !== 'home') return go({ name: 'home' }), true;
        return false;
      },
    });
    const open = (ev: Event) => {
      const [path, q] = String((ev as CustomEvent).detail || '').split('?');
      const [a, b] = path.split('/');
      const tab = new URLSearchParams(q || '').get('tab') || undefined;
      if (a === 'chat' && b) go({ name: 'messages', with: b });
      else if (a === 'profile' && b) go({ name: 'profile', id: b });
      else if (a === 'public' && b) go({ name: 'public', id: b });
      else if (a === 'messages') go({ name: 'messages' });
      else if (a === 'community') go({ name: 'community', tab: tab as 'charts' });
      else if (a === 'blend' || a === 'jam') go({ name: 'together', tab: a });
      else if (a === 'friends' || a === 'notifications') go({ name: 'friends', tab: tab as 'friends' });
      else if (a === 'search') go({ name: 'explore' }), setTimeout(() => dispatchEvent(new CustomEvent('groove:focus-search')), 350);
      else if (a === 'ai') go({ name: 'chat' });
      else if (a === 'liked') go({ name: 'library', filter: 'liked' });
      else if (a === 'playliked') setOwed('liked');
      else if (a === 'shortcuts') setKeys(true);
    };
    addEventListener('groove:route', open);
    return () => removeEventListener('groove:route', open);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  return (
    <NavContext.Provider value={nav}>
      <TourProvider>
      <World>
      <div className={`relative z-[2] h-full${arriving && inside ? ' arrive' : ''}`}>
        <audio ref={e.deckARef} crossOrigin="anonymous" onEnded={() => e.handleTrackEnd('A')} onError={() => void e.handleDeckError('A')} />
        <audio ref={e.deckBRef} crossOrigin="anonymous" onEnded={() => e.handleTrackEnd('B')} onError={() => void e.handleDeckError('B')} />
        <TopBar />
        {!e.vault ? (
          <LoadingScreen />
        ) : !e.vault.account.token ? (
          <AuthScreen />
        ) : (
          <>
            <main ref={mainRef} className={`page scroll fixed inset-0 z-[2] ${route.name === 'home' ? 'at-home' : route.name === 'hooks' ? 'at-hooks' : ''}`} style={{ visibility: playerOpen && hasTrack ? 'hidden' : undefined }}>
              <div key={JSON.stringify(route)} className={`page-in ${route.name === 'home' ? 'is-home' : ''} ${route.name === 'hooks' ? 'h-full' : ''}`}>
                <PageGuard name={route.name} onHome={() => go({ name: 'home' })}>
                  {page}
                </PageGuard>
              </div>
            </main>
            {stack.length > 1 && !playerOpen && !['home', 'explore', 'hooks', 'library', 'more'].includes(route.name) && <IconBtn icon="chevronLeft" label="Back" size={52} iconSize={30} onClick={back} className="back-btn !fixed left-4 top-3 z-[61] max-[859px]:left-2 max-[859px]:top-[calc(4px+var(--sat))]" />}
            {!playerOpen && route.name !== 'home' && route.name !== 'hooks' && <span className="top-shade" aria-hidden />}
            <Refresher page={mainRef} />
            {!playerOpen && !['home', 'hooks', 'chat'].includes(route.name) && !(route.name === 'messages' && route.with) && <BarTitle page={mainRef} route={JSON.stringify(route)} />}
            <PageGuard name="account" onBreak={() => setAccountOpen(false)}>
              <AccountPanel />
            </PageGuard>
            <PageGuard name="notes" onBreak={() => {}}>
              <Notes />
              <NewsBanner />
            </PageGuard>
            <PageGuard name="player" onBreak={() => setPlayerOpen(false)}>{playerOpen && hasTrack ? <Player /> : <Dock />}</PageGuard>
          </>
        )}
        <AskBar open={asking && !!e.vault?.account.token} onClose={() => setAsking(false)} />
        <ShortcutsSheet open={keys} onClose={() => setKeys(false)} />
        <Toasts />
        <Offline />
        <AddToPlaylistDialog track={addTrack} onClose={() => setAddTrack(null)} />
        <SendToFriendDialog item={sending} onClose={() => setSending(null)} />
        <EditTrackDialog track={editTrack} onClose={() => setEditTrack(null)} />
        <PlaylistEditDialog open={editPl.open} playlist={editPl.pl} onClose={() => setEditPl({ open: false, pl: null })} />
        {poster && <PosterDialog onClose={() => setPoster(false)} />}
        <Modal open={adding} onClose={() => setAdding(false)} title="Add another account" width={440}>
          <AuthForm onDone={() => (setAdding(false), setAccountOpen(false))} />
        </Modal>
        {e.mandatoryUpdate && (
          <UpdateDialog
            info={e.mandatoryUpdate}
            onClose={() => e.setMandatoryUpdate(null)}
            onRecheck={async () => {
              const info = await bridge().cloud.checkVersion();
              e.setMandatoryUpdate(info.updateRequired && info.mandatory ? info : null);
            }}
          />
        )}
      </div>
      </World>
      </TourProvider>
    </NavContext.Provider>
  );
}
