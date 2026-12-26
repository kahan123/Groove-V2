import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { AppUpdateInfo, AudioFxSettings, BrowseCategory, ConnectedAccountsStatus, HomeShelf, JamRoomState, Playlist, Track, UserSettings, VaultState } from '../../electron/types';
import { ask, drain, hear, readFrame, says, snapshot, type LyricsSays, type PlayerSays } from '../../phone/native';
import { choose, partOf, seeds, type Suggestion } from './forYou';
import { isGone, jamDo, joinRoom } from './jam';
import { blends, carried, leftElsewhere, refreshFollowed, type CarryOn } from './follow';
import { nowMine, runSmartOffline } from './smartOffline';
import { runClock } from './clock';
import { read, write } from './keep';
import { frame, pushFrame } from './frame';
import type { Engine } from './useEngine';
import { themeOf } from './useEngine';

/*
 * The engine on a phone. The Android app plays; this asks it to, and shows what it says. Same shape as
 * useEngine, so every screen works with either.
 */
const B = () => window.grooveDesktop;
let toastIds = 0;

export function usePhoneEngine(): Engine {
  const [vault, setVault] = useState<VaultState | null>(null);
  const [queue, setQueue] = useState<Track[]>([]);
  const [p, setP] = useState<PlayerSays>(says.player);
  const [ly, setLy] = useState<LyricsSays>(says.lyrics);
  const [jam, setJam] = useState<JamRoomState | null>(null);
  const jamNow = useRef(jam);
  jamNow.current = jam;
  const [carryOn, setCarryOn] = useState<CarryOn | null>(null);
  const [videoMode, setVideo] = useState(false);
  const [positionMs, setPositionMs] = useState(0);
  const [homeShelves, setHomeShelves] = useState<HomeShelf[]>([]);
  const [loadingHome, setLoadingHome] = useState(true);
  const [homeError, setHomeError] = useState<string | null>(null);
  const [moodCategories, setMoods] = useState<BrowseCategory[]>([]);
  const [forYou, setForYou] = useState<Suggestion[]>([]);
  const [accountsStatus, setAccountsStatus] = useState<ConnectedAccountsStatus | null>(null);
  const [mandatoryUpdate, setMandatoryUpdate] = useState<AppUpdateInfo | null>(null);
  const [newer, setNewer] = useState<AppUpdateInfo | null>(null);
  const [pendingImport, setPendingImport] = useState<string | null>(null);
  const [toasts, setToasts] = useState<Engine['toasts']>([]);
  const [playingFrom, setPlayingFrom] = useState(() => localStorage.getItem('groove.from') || 'Your queue');
  const [showTranslation, setShowTranslation] = useState(false);
  const [showRomanization, setShowRomanization] = useState(false);
  const [sleepChoice, setSleepChoice] = useState<number | 'end' | null>(null);
  const [bulkDl, setBulkDl] = useState<Engine['bulkDl']>(null);
  const v = useRef(vault);
  v.current = vault;

  const notify = useCallback((text: string, action?: string, onAction?: () => void) => {
    const id = Date.now() + ++toastIds / 1000;
    setToasts((t) => [...t.slice(-2), { id, text, action, onAction }]);
    setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), action ? 5200 : 3400);
  }, []);
  const dismissToast = useCallback((id: number) => setToasts((t) => t.filter((x) => x.id !== id)), []);
  const fail = useCallback((e: unknown) => notify((e as Error)?.message || 'That didn’t work. Try again.'), [notify]);
  /** Ask for something whose answer doesn't matter unless it goes wrong. */
  const go = useCallback((name: string, ...a: unknown[]) => void ask(name, ...a).catch(fail), [fail]);

  // ------------------------------------------------------------------ listening to the app
  useEffect(() => {
    const offs = [
      hear('vault', () => says.ready && setVault(snapshot())),
      hear('queue', (q) => (setQueue(q.songs), setP(says.player))),
      hear('player', setP),
      hear('lyrics', setLy),
      hear('jam', setJam),
      hear('video', setVideo),
      hear('notice', (s) => notify(s)),
      hear('import', setPendingImport),
      hear('accounts', setAccountsStatus),
      hear('newAccount', (id) => localStorage.setItem('groove.welcomeAccount', id)),
      hear('update', (u) => u && (u.mandatory ? setMandatoryUpdate : setNewer)(u)),
      hear('saving', (s) => setBulkDl((old) => (s ? { done: s.done, total: s.total, currentTitle: s.title || old?.currentTitle || 'your songs', finished: false } : null))),
    ];
    void ask('ready');
    drain();
    return () => offs.forEach((f) => f());
  }, [notify]);

  // The song's clock and its loudness, once a frame.
  useEffect(() => {
    let shown = -1;
    const bands = new Float32Array(46);
    const loop = (_: number, dt: number) => {
      const [pos, len, on, b] = readFrame().split('|');
      frame.positionMs = Number(pos);
      frame.durationMs = Number(len);
      frame.playing = on === '1';
      if (b) b.split(',').forEach((x, i) => i < 46 && (bands[i] = Number(x) / 99));
      pushFrame(b ? bands : null, dt);
      const q = Math.round(frame.positionMs / 500);
      if (q !== shown) setPositionMs(frame.positionMs), (shown = q);
    };
    return runClock(loop, { playing: () => frame.playing || frame.life > 0 });
  }, []);

  const theme = themeOf(vault?.settings.themePack);
  useEffect(() => document.documentElement.setAttribute('data-theme', theme), [theme]);

  // ------------------------------------------------------------------ home
  const loadHome = useCallback(async () => {
    setLoadingHome(true);
    setHomeError(null);
    try {
      const shelves = await B().music.getHomeFeed();
      if (!shelves.length) throw new Error('Nothing came through.');
      setHomeShelves(shelves);
      write('home', shelves);
    } catch (e) {
      setHomeError((e as Error).message);
    } finally {
      setLoadingHome(false);
    }
  }, []);
  useEffect(() => {
    const moods = () => B().music.getMoodCategories().then((m) => (setMoods(m), write('moods', m))).catch(() => {});
    // Last time's covers stand there while today's are on their way.
    void read<HomeShelf[]>('home').then((old) => old?.v.length && (setHomeShelves((now) => (now.length ? now : old.v)), setLoadingHome(false)));
    void read<BrowseCategory[]>('moods').then((old) => old?.v.length && setMoods((now) => (now.length ? now : old.v)));
    void loadHome();
    void moods();
    localStorage.removeItem('groove.home');
    const back = () => (void loadHome(), void moods());
    addEventListener('online', back);
    return () => removeEventListener('online', back);
  }, [loadHome]);
  const loadForYou = useCallback(async (again = false) => {
    const w = v.current;
    if (!w) return;
    const who = w.account.user?.id || 'me';
    const key = `groove.forYou.${who}`;
    const now = Date.now();
    const never = new Set((w.dislikedTracks || []).map((t) => t.id));
    if (!again) {
      try {
        const kept = JSON.parse(localStorage.getItem(key) || 'null') as { part: string; picks: Suggestion[] } | null;
        const good = kept?.part === partOf(now) ? kept.picks.filter((x) => !never.has(x.track.id)) : [];
        if (good.length >= 6) return setForYou(good);
      } catch {
        /* Unreadable: work it out again. */
      }
    }
    const start = seeds(w.listeningHistory, w.likedTracks, never, now);
    if (!start.length) return setForYou([]);
    const found = await Promise.all(start.map(async (seed) => ({ seed, tracks: await B().music.getRadioNext(seed.id).catch(() => [] as Track[]) })));
    if ((v.current?.account.user?.id || 'me') !== who) return;
    const picks = choose(found, w.listeningHistory, w.likedTracks, w.dislikedTracks || [], now);
    if (!picks.length) return;
    setForYou(picks);
    try {
      localStorage.setItem(key, JSON.stringify({ part: partOf(now), picks }));
    } catch {
      /* Full. */
    }
  }, []);
  const who = vault?.account.user?.id;
  const known = (vault?.listeningHistory.length || 0) > 0 || (vault?.likedTracks.length || 0) > 0;
  useEffect(() => {
    if (who && known) void loadForYou();
  }, [who, known, loadForYou]);
  const recommended = useMemo(() => forYou.map((x) => x.track), [forYou]);

  // ------------------------------------------------------------------ playing
  const from = useCallback((s?: string) => {
    setPlayingFrom(s || 'Your queue');
    localStorage.setItem('groove.from', s || 'Your queue');
  }, []);
  const play: Engine['play'] = useCallback(
    async (t: Track, list?: Track[], _source?: unknown, where?: string) => {
      from(where);
      await ask('play', t, list?.length ? list : [t]).catch(fail);
    },
    [fail, from]
  );
  const playAll: Engine['playAll'] = useCallback(
    (list: Track[], shuffle = false, where?: string) => {
      if (!list.length) return;
      from(where);
      go('playAll', list, 0, shuffle);
    },
    [from, go]
  );
  const currentTrack = queue[p.i] || null;
  const likedSet = useMemo(() => {
    const ids = new Set((vault?.likedTracks || []).map((t) => t.id));
    for (const t of queue) if (t.albumAudioOf && ids.has(t.albumAudioOf)) ids.add(t.id);
    return ids;
  }, [vault?.likedTracks, queue]);
  const dislikedSet = useMemo(() => new Set((vault?.dislikedTracks || []).map((t) => t.id)), [vault?.dislikedTracks]);
  const dlSet = useMemo(() => new Set((vault?.downloadedTracks || []).map((t) => t.id)), [vault?.downloadedTracks]);
  const mine = useMemo(() => new Set(p.mine), [p.mine]);
  const queueSources = useMemo(() => Object.fromEntries(queue.map((t) => [t.id, mine.has(t.id) ? 'USER' : 'SMART'])) as Record<string, 'USER' | 'SMART'>, [queue, mine]);

  const lines = ly.lyrics?.syncedLines.length ? ly.lyrics.syncedLines.length : (ly.lyrics?.plainText || '').split('\n').length;
  const spread = (m: Record<string, string> | null) => (m ? Array.from({ length: lines }, (_, i) => m[i] || '') : []);
  const translatedLines = useMemo(() => spread(ly.said), [ly.said, lines]);
  const romanizedLines = useMemo(() => spread(ly.letters), [ly.letters, lines]);
  const aiOn = !!(vault?.account.token && vault.settings.aiEnabled !== false);

  const setSleep: Engine['setSleep'] = useCallback(
    (c: number | 'end' | null) => {
      setSleepChoice(c);
      go('sleep', c === null ? null : c === 'end' ? -1 : c * 60_000);
    },
    [go]
  );
  useEffect(() => {
    if (p.sleepMs === null) setSleepChoice(null);
  }, [p.sleepMs]);

  const isJamHost = !!jam?.isHost;
  // The app keeps the room in step by itself (also with the screen off); this is what someone does in it.
  const jamAct = useCallback(
    async (action: string, extra: Record<string, unknown> = {}) => {
      const room = jamNow.current;
      if (!room) return null;
      try {
        const next = joinRoom(room, await jamDo(room.roomCode, action, extra));
        setJam(next);
        return next;
      } catch (e) {
        if (isGone(e)) go('jamLeave');
        fail(e);
        return null;
      }
    },
    [fail, go]
  );

  // ------------------------------------------------------------------ things that look after themselves
  const signedIn = !!vault?.account.token;
  useEffect(() => {
    if (!signedIn) return;
    const look = () => {
      if (!says.player.playing) void leftElsewhere().then(setCarryOn).catch(() => {});
    };
    look();
    const id = setTimeout(() => v.current && void refreshFollowed(v.current).then((x) => x && setVault(x)), 20_000);
    let away = Date.now();
    const seen = () => {
      if (document.hidden) away = Date.now();
      else if (Date.now() - away > 5 * 60_000) look();
    };
    document.addEventListener('visibilitychange', seen);
    return () => {
      clearTimeout(id);
      document.removeEventListener('visibilitychange', seen);
    };
  }, [signedIn, who]);
  const offlineMb = vault?.settings.smartOfflineMb;
  useEffect(() => {
    if (offlineMb === undefined) return;
    const wifi = () => navigator.onLine && (navigator as unknown as { connection?: { type?: string } }).connection?.type !== 'cellular';
    const run = () => v.current && wifi() && void runSmartOffline(v.current, () => wifi() && (v.current?.settings.smartOfflineMb || 0) > 0).then((x) => x && setVault(x));
    const first = setTimeout(run, 40_000);
    const id = setInterval(run, 6 * 3_600_000);
    return () => {
      clearTimeout(first);
      clearInterval(id);
    };
  }, [offlineMb]);
  const later = async (job: Promise<VaultState>) => setVault(await job);
  const says_ = {
    vault,
    setVault,
    lyricsOffsetMs: ly.offsetMs,
    lyricsOffsetSource: ly.source,
    setLyricsOffset: async (ms: number | null) => void (await ask('lyricsOffset', ms).catch(fail)),
    homeShelves,
    loadingHome,
    homeError,
    loadHome,
    recommended,
    forYou,
    refreshForYou: () => loadForYou(true),
    moodCategories,
    accountsStatus,
    setAccountsStatus,
    maximized: false,
    mandatoryUpdate,
    newer,
    setMandatoryUpdate,
    pendingImport,
    setPendingImport,
    toasts,
    notify,
    dismissToast,
    theme,
    likedSet,
    dislikedSet,
    dlSet,
    deckARef: { current: null },
    deckBRef: { current: null },
    handleTrackEnd: () => {},
    handleDeckError: () => {},
    queue,
    queueSources,
    currentIndex: p.i,
    currentTrack,
    isPlaying: p.playing,
    isBuffering: p.waiting,
    positionMs,
    durationMs: p.length,
    volume: 1,
    shuffleEnabled: p.shuffle,
    repeatMode: p.repeat,
    automix: vault?.settings.djMix !== false,
    setAutomix: (on: boolean) => void later(B().vault.updateSettings({ djMix: on })).catch(fail),
    mixNote: p.mix || null,
    outputDeviceName: p.device,
    dye: { hue: 0, sat: '0%', accent: '', ink: '', secondary: '' },
    playingFrom,
    play,
    playAll,
    togglePlay: async () => go('toggle'),
    videoMode,
    setVideoMode: async (on: boolean) => go('video', on),
    next: () => go('nextSong'),
    prev: () => go('previousSong'),
    seek: (ms: number) => ((frame.positionMs = ms), go('seek', Math.round(ms))),
    setVolume: () => {},
    toggleShuffle: () => go('shuffle'),
    cycleRepeat: () => go('repeat'),
    playNext: (t: Track) => (go('playNext', t), notify('It’s up next')),
    addToQueue: (t: Track, quiet = false) => (go('addToQueue', t), quiet || notify(jam && !isJamHost ? 'Added to the room' : 'Added to your queue')),
    removeFromQueue: (i: number) => go('takeOut', i),
    moveInQueue: (a: number, b: number) => go('move', a, b),
    jumpTo: (i: number) => go('jump', i),
    clearUpcoming: () => go('clearNext'),
    replaceUpcoming: (l: Track[]) => go('replaceNext', l),
    refreshSmartQueue: async () => go('otherSongs'),
    aiOn,
    saveQueue: async (n: string) => {
      await later(B().vault.saveQueueAsPlaylist(n, queue));
      notify(`${n} is in your library`);
    },
    lyrics: ly.lyrics,
    lyricsLoading: ly.loading,
    translatedLines,
    romanizedLines,
    showTranslation,
    showRomanization,
    translating: ly.translating,
    toggleTranslation: () => (setShowTranslation((s) => !s), go('translate')),
    toggleRomanization: () => (setShowRomanization((s) => !s), go('translate')),
    sponsorSegments: [],
    skippedNotice: null,
    sleepChoice,
    sleepRemainingMs: p.sleepMs,
    setSleep,
    like: async (t: Track) => later(B().vault.toggleLike(t)).catch(fail),
    dislike: async (t: Track) => {
      const was = dislikedSet.has(t.id);
      await later(B().vault.toggleDislike(t)).catch(fail);
      if (!was) notify('You won’t hear that one again', 'Undo', () => void later(B().vault.toggleDislike(t)));
    },
    download: async (t: Track) => (nowMine(t.id), go('download', t)),
    saveFile: async (t: Track) => (nowMine(t.id), go('download', t)),
    stopSaving: () => go('stopDownloads'),
    bulkDownload: async (l: Track[]) => {
      l.forEach((t) => nowMine(t.id));
      setBulkDl({ done: 0, total: l.length, currentTitle: l[0]?.title || '', finished: false });
      go('downloadAll', l);
    },
    bulkDl,
    radio: async (t: Track) => {
      from(`Songs like ${t.title}`);
      go('radio', t);
      notify('Finding songs like it');
    },
    updateSettings: async (patch: Partial<UserSettings>) => later(B().vault.updateSettings(patch)).catch(fail),
    updateFx: (fx: AudioFxSettings) => {
      setVault((w) => w && { ...w, settings: { ...w.settings, audioFx: fx } });
      go('fx', fx);
    },
    addToPlaylist: async (id: string, t: Track) => {
      await later(B().vault.addTrackToPlaylist(id, t)).catch(fail);
      const pl = v.current?.playlists.find((x) => x.id === id);
      if (pl?.sourceProvider === 'shared' && pl.sourceId) void B().cloud.contributeSharedPlaylist(pl.sourceId, t, '').catch(() => {});
      notify(`Added to ${pl?.name || 'your playlist'}`);
    },
    addAllToPlaylist: async (id: string, l: Track[]) => {
      await later(B().vault.addTracksToPlaylist(id, l)).catch(fail);
      notify(`Added ${l.length} song${l.length === 1 ? '' : 's'} to ${v.current?.playlists.find((x) => x.id === id)?.name || 'your playlist'}`);
    },
    freshen: async (id: string) => {
      const x = v.current && (await refreshFollowed(v.current, id));
      if (x) setVault(x);
    },
    createPlaylist: async (name: string, description?: string, t?: Track) => {
      const before = new Set((v.current?.playlists || []).map((x) => x.id));
      let after = await B().vault.createPlaylist(name, description);
      const made = after.playlists.find((x) => !before.has(x.id)) || after.playlists.find((x) => x.name === name);
      if (made && t) after = await B().vault.addTrackToPlaylist(made.id, t);
      setVault(after);
      return made!;
    },
    sharePlaylist: async (pl: Playlist) => {
      const { shareUrl, shareCode } = await B().cloud.sharePlaylist(pl, '');
      if (!pl.sourceProvider) await later(B().vault.linkPlaylist(pl.id, 'shared', shareCode)).catch(() => {});
      await navigator.clipboard.writeText(shareUrl);
      notify('Link copied. Anyone who opens it can add songs.');
      return shareUrl;
    },
    jamRoom: jam,
    jamAct,
    isJamHost,
    createJam: async (o: { isPublic?: boolean; title?: string } = {}) => {
      const r = await ask('jamStart', o);
      setJam(r);
      return r;
    },
    joinJam: async (code: string) => setJam(await ask('jamJoin', code)),
    leaveJam: () => (setJam(null), go('jamLeave')),
    addToJam: async (t?: Track) => {
      const song = t || currentTrack;
      if (song && (await jamAct('add_track', { track: song }))) notify(`Added to the room: ${song.title}`);
    },
    pulse: (e: string) => jamAct('react', { emoji: e }),
    keepBlend: async (b: { name: string; tracks: Track[]; blendId?: string }) => {
      const before = new Set((v.current?.playlists || []).map((x) => x.id));
      let after = await B().vault.saveQueueAsPlaylist(b.name, b.tracks);
      const made = after.playlists.find((x) => !before.has(x.id));
      if (made && b.blendId) after = await B().vault.linkPlaylist(made.id, 'blend', b.blendId);
      setVault(after);
      notify(b.blendId ? 'In your library. It changes every week.' : 'Saved to your library');
      return made || null;
    },
    blendWith: blends.withFriend,
    carryOn,
    takeOver: async () => {
      if (!carryOn) return;
      carried(carryOn);
      setCarryOn(null);
      from(carryOn.platform === 'windows' ? 'From your PC' : 'From your other phone');
      const list = carryOn.queue.some((t) => t.id === carryOn.track.id) ? carryOn.queue : [carryOn.track, ...carryOn.queue];
      await ask('play', carryOn.track, list, Math.round(carryOn.positionMs)).catch(fail);
    },
    notNow: () => {
      if (carryOn) carried(carryOn);
      setCarryOn(null);
    },
  };
  // Everything the screens use has to be here too, with the same shape.
  return says_ satisfies Partial<Record<keyof Engine, unknown>> as unknown as Engine;
}
