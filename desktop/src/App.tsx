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
import { Notes } from './water/fresh';
import { jamCodeIn } from './engine/jam';
import { TourProvider } from './water/tour';
import { awake } from './engine/clock';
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

function Shell() {
  const e = useEng();
  useKeepers();
  const [stack, setStack] = useState<Route[]>([{ name: 'home' }]);
  const route = stack[stack.length - 1];
  const [playerOpen, setPlayerOpen] = useState(false);
  const [playerPanel, setPlayerPanel] = useState<PlayerPanel>('cover' as PlayerPanel);
  const [accountOpen, setAccountOpen] = useState(false);
  const [addTrack, setAddTrack] = useState<Track | Track[] | null>(null);
  const [sending, setSending] = useState<SendItem | null>(null);
  const [editTrack, setEditTrack] = useState<Track | null>(null);
  const [editPl, setEditPl] = useState<{ open: boolean; pl: Playlist | null }>({ open: false, pl: null });
  const [poster, setPoster] = useState(false);
  const [adding, setAdding] = useState(false);
  const [asking, setAsking] = useState(false);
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

  // Keyboard: Ctrl+K ask, Ctrl+F search, Space play/pause, Ctrl+←/→ skip, Alt+← back.
  useEffect(() => {
    const k = (ev: KeyboardEvent) => {
      const el = ev.target as HTMLElement | null;
      const typing = !!el && (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA' || el.isContentEditable);
      if ((ev.ctrlKey || ev.metaKey) && ev.key.toLowerCase() === 'k') {
        ev.preventDefault();
        setAsking((x) => !x);
      } else if ((ev.ctrlKey || ev.metaKey) && ev.key.toLowerCase() === 'f') {
        ev.preventDefault();
        go({ name: 'explore', focus: Date.now() });
      } else if (!typing && ev.code === 'Space' && el?.tagName !== 'BUTTON') {
        ev.preventDefault();
        void e.togglePlay();
      } else if (ev.ctrlKey && ev.key === 'ArrowRight') {
        ev.preventDefault();
        e.next();
      } else if (ev.ctrlKey && ev.key === 'ArrowLeft') {
        ev.preventDefault();
        e.prev();
      } else if (ev.altKey && ev.key === 'ArrowLeft') {
        back();
      }
    };
    window.addEventListener('keydown', k);
    return () => window.removeEventListener('keydown', k);
  }, [back, e, go]);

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
  const state = useRef({ playerOpen, playerPanel, stack });
  state.current = { playerOpen, playerPanel, stack };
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
            <PageGuard name="account" onBreak={() => setAccountOpen(false)}>
              <AccountPanel />
            </PageGuard>
            <PageGuard name="notes" onBreak={() => {}}>
              <Notes />
            </PageGuard>
            <PageGuard name="player" onBreak={() => setPlayerOpen(false)}>{playerOpen && hasTrack ? <Player /> : <Dock />}</PageGuard>
          </>
        )}
        <AskBar open={asking && !!e.vault?.account.token} onClose={() => setAsking(false)} />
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
