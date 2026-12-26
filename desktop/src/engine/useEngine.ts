/**
 * Groove's desktop playback + library engine. Everything that isn't drawing lives here: the two
 * <audio> decks and their equal-power crossfade, the DSP chain, SponsorBlock and silence skipping,
 * the sleep timer's fade, Smart Queue top-ups, listening history, jam sync, presence, media keys
 * and the vault (library) state. The UI reads it through EngineContext.
 */
import { ai } from './ai';
import { registerMainPause, stopSnippet } from './snippet';
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import type {
  AppUpdateInfo,
  AudioFxSettings,
  BrowseCategory,
  ConnectedAccountsStatus,
  DownloadProgressEvent,
  HomeShelf,
  JamRoomState,
  JamTrack,
  LyricsData,
  Playlist,
  RepeatMode,
  SponsorSegment,
  Track,
  UserSettings,
  VaultState,
} from '../../electron/types';
import { type AlbumDye, GrooveAudioDspEngine, extractAlbumDye } from '../audio/dspEngine';
import { exportTrackAsId3Mp3 } from '../audio/mp3Exporter';
import { BeatLock, deckMixAt, planMix, type DeckMix, type MixPlan } from '../audio/mixPlan';
import { runClock } from './clock';
import { read, write } from './keep';
import { frame, pushFrame } from './frame';
import { mapSong } from './songMap';
import { around, shuffled, unshuffled } from './queueOrder';
import { choose, partOf, seeds, type Suggestion } from './forYou';
import { clock, correction, freshPulses, isGone, jamDo, jamFetch, jamOpen, joinRoom, JumpAim, queueMark, roomPosition } from './jam';
import { blends, carried, leftElsewhere, refreshFollowed, type CarryOn } from './follow';
import { nowMine, runSmartOffline } from './smartOffline';

export interface Toast {
  id: number;
  text: string;
  action?: string;
  onAction?: () => void;
}

const DEFAULT_FX: AudioFxSettings = {
  eqEnabled: true,
  fiveBandMode: false,
  eqPreset: 'STUDIO',
  tenBandEq: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
  bassBoostPercent: 0,
  playbackSpeed: 1,
  playbackPitch: 1,
  reverbPreset: 'NONE',
  loudnessNormalize: false,
  vocalReduceEnabled: false,
  spatialOrbitEnabled: false,
  spatialOrbitRateHz: 0.16,
  stereoWidth: 1,
  ambientSoundscape: 'OFF',
  ambientVolume: 0.28,
  matchedHeadphoneName: null,
};

const newSessionId = () => `win_ps_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`;
export const bridge = () => window.grooveDesktop;

const OPEN_DECK: DeckMix = { gain: 1, bass: 0, cut: 10 };
const SHUT_DECK: DeckMix = { gain: 0, bass: 0, cut: 10 };
interface Prepared {
  curId: string;
  ids: Set<string>;
  track: Track;
  url: string;
  /** undefined while it's being worked out, null when there's nothing to match. */
  plan: MixPlan | null | undefined;
  loaded: boolean;
  gapless?: boolean;
}
interface LiveMix {
  plan: Pick<MixPlan, 'startMs' | 'lengthMs' | 'inMs' | 'rate' | 'beats'> & { kind: MixPlan['kind'] | 'fade' };
  nextIdx: number;
  track: Track;
  out: HTMLAudioElement;
  inc: HTMLAudioElement;
  incId: 'A' | 'B';
  promoted: boolean;
  lock: BeatLock;
}

export function themeOf(pack?: string | null): 'dark' | 'light' {
  return pack === 'DYNAMIC_ALBUM' || pack === 'ANALOG_GOLD' ? 'light' : 'dark';
}

export function useEngine() {
  const [vault, setVault] = useState<VaultState | null>(null);
  const [homeShelves, setHomeShelves] = useState<HomeShelf[]>([]);
  const [loadingHome, setLoadingHome] = useState(true);
  const [homeError, setHomeError] = useState<string | null>(null);
  const [forYou, setForYou] = useState<Suggestion[]>([]);
  const recommended = useMemo(() => forYou.map((p) => p.track), [forYou]);
  const [moodCategories, setMoodCategories] = useState<BrowseCategory[]>([]);
  const [accountsStatus, setAccountsStatus] = useState<ConnectedAccountsStatus | null>(null);
  const [maximized, setMaximized] = useState(false);
  const [mandatoryUpdate, setMandatoryUpdate] = useState<AppUpdateInfo | null>(null);
  /** A newer Groove you may take or leave (see Notes). */
  const [newer, setNewer] = useState<AppUpdateInfo | null>(null);
  const [pendingImport, setPendingImport] = useState<string | null>(null);
  const [toasts, setToasts] = useState<Toast[]>([]);

  // Decks & DSP
  const deckARef = useRef<HTMLAudioElement>(null);
  const deckBRef = useRef<HTMLAudioElement>(null);
  const activeDeckRef = useRef<'A' | 'B'>('A');
  const dspRef = useRef(new GrooveAudioDspEngine());
  const playStartWallRef = useRef(0);
  const accumulatedPlayMsRef = useRef(0);
  const playSessionIdRef = useRef(newSessionId());
  const preloadedNextRef = useRef<{ trackId: string; url: string } | null>(null);
  /** A hand-over in progress: which decks, where it is, and whether the new song is on screen yet. */
  const liveMixRef = useRef<LiveMix | null>(null);
  /** The next song, found and analysed ahead of time. */
  const prepRef = useRef<Prepared | null>(null);
  /** After a beat-matched hand-over the new song eases back to its own tempo. */
  const glideRef = useRef<{ from: number; at: number } | null>(null);
  /** The list's own order while it's shuffled, and which of its songs you've heard. */
  const originalRef = useRef<Track[] | null>(null);
  const heardRef = useRef(new Set<string>());
  /** Counts play requests: a slow one that has been overtaken gives up. */
  const playSeqRef = useRef(0);
  /** Where to carry on when the app reopens on a song. */
  const resumeAtRef = useRef<{ id: string; ms: number } | null>(null);
  /** Songs in a row that wouldn't play, and a song waiting for the internet to come back. */
  const failsRef = useRef(0);
  const waitingRef = useRef<{ id: string; at: number } | null>(null);
  const lastSponsorSkipKeyRef = useRef<string | null>(null);
  const silenceStartRef = useRef<number | null>(null);
  const lastSilenceSkipRef = useRef(0);
  const deckRetryRef = useRef<string | null>(null);

  const [queue, setQueue] = useState<Track[]>([]);
  const [queueSources, setQueueSources] = useState<Record<string, 'USER' | 'SMART'>>({});
  const [currentIndex, setCurrentIndex] = useState(-1);
  const [isPlaying, setIsPlaying] = useState(false);
  const [isBuffering, setIsBuffering] = useState(false);
  /** For text and lists; updates about four times a second. Anything that moves reads `frame`. */
  const [positionMs, setPositionMs] = useState(0);
  const [durationMs, setDurationMs] = useState(0);
  const [volume, setVolumeState] = useState(0.85);
  const [shuffleEnabled, setShuffleEnabled] = useState(false);
  const [repeatMode, setRepeatMode] = useState<RepeatMode>('OFF');
  const [automix, setAutomixState] = useState(() => localStorage.getItem('groove.automix') !== 'off');
  const [mixNote, setMixNote] = useState<string | null>(null);
  const [outputDeviceName, setOutputDeviceName] = useState('Windows audio output');
  const [dye, setDye] = useState<AlbumDye>({ hue: 4, sat: '60%', accent: '#931910', ink: '#FF7A70', secondary: '#292929' });
  const [playingFrom, setPlayingFrom] = useState('Your queue');

  const [lyrics, setLyrics] = useState<LyricsData | null>(null);
  const [lyricsLoading, setLyricsLoading] = useState(false);
  /** Timing other listeners agreed on for the current song (from Groove's server). */
  const [communityLyricsOffset, setCommunityLyricsOffset] = useState<{ trackId: string; offsetMs: number; votes: number } | null>(null);
  const [translatedLines, setTranslatedLines] = useState<string[]>([]);
  const [romanizedLines, setRomanizedLines] = useState<string[]>([]);
  const [showTranslation, setShowTranslation] = useState(false);
  const [showRomanization, setShowRomanization] = useState(false);
  const [translating, setTranslating] = useState(false);
  const [sponsorSegments, setSponsorSegments] = useState<SponsorSegment[]>([]);
  const [skippedNotice, setSkippedNotice] = useState<string | null>(null);

  const [sleepEndAt, setSleepEndAt] = useState<number | null>(null);
  const [sleepChoice, setSleepChoice] = useState<number | 'end' | null>(null);
  const [sleepRemainingMs, setSleepRemainingMs] = useState<number | null>(null);

  const [jamRoom, setJamRoom] = useState<JamRoomState | null>(null);
  const isJamHost = !!jamRoom?.isHost;
  const jamRef = useRef<JamRoomState | null>(null);
  jamRef.current = jamRoom;
  const [carryOn, setCarryOn] = useState<CarryOn | null>(null);
  const [bulkDl, setBulkDl] = useState<DownloadProgressEvent | null>(null);

  const vaultRef = useRef<VaultState | null>(null);
  vaultRef.current = vault;
  const currentIndexRef = useRef(currentIndex);
  currentIndexRef.current = currentIndex;
  const queueRef = useRef(queue);
  queueRef.current = queue;

  const automixRef = useRef(automix);
  automixRef.current = automix;
  const currentTrack = currentIndex >= 0 && currentIndex < queue.length ? queue[currentIndex] : null;
  const activeDeck = () => (activeDeckRef.current === 'A' ? deckARef.current : deckBRef.current);
  const standbyDeck = () => (activeDeckRef.current === 'A' ? deckBRef.current : deckARef.current);

  const notify = useCallback((text: string, action?: string, onAction?: () => void) => {
    const id = Date.now() + Math.random();
    setToasts((t) => [...t.slice(-2), { id, text, action, onAction }]);
    setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), action ? 5200 : 3400);
  }, []);
  const dismissToast = useCallback((id: number) => setToasts((t) => t.filter((x) => x.id !== id)), []);

  // Likes follow the original: if you liked a music video, its album-audio version shows as liked too.
  const likedSet = useMemo(() => {
    const ids = new Set((vault?.likedTracks || []).map((t) => t.id));
    for (const t of queue) if (t.albumAudioOf && ids.has(t.albumAudioOf)) ids.add(t.id);
    return ids;
  }, [vault?.likedTracks, queue]);
  const dislikedSet = useMemo(() => new Set((vault?.dislikedTracks || []).map((t) => t.id)), [vault?.dislikedTracks]);
  const dlSet = useMemo(() => new Set((vault?.downloadedTracks || []).map((t) => t.id)), [vault?.downloadedTracks]);

  // ------------------------------------------------------------------ theme
  const theme = themeOf(vault?.settings.themePack);
  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
  }, [theme]);

  // ------------------------------------------------------------------ boot
  const loadHome = useCallback(async () => {
    setLoadingHome(true);
    setHomeError(null);
    try {
      const shelves = await bridge().music.getHomeFeed();
      if (!shelves.length) throw new Error('Nothing came through.');
      setHomeShelves(shelves);
      write('home', shelves);
    } catch (e: any) {
      setHomeError(e?.message || 'Could not reach the catalogue');
    } finally {
      setLoadingHome(false);
    }
  }, []);

  useEffect(() => {
    bridge()
      .vault.getState()
      .then((s) => {
        setVault(s);
        if (typeof s.settings.volume === 'number') {
          setVolumeState(s.settings.volume);
          dspRef.current.setVolume(s.settings.volume);
        }
        dspRef.current.applySettings(s.settings.audioFx, deckARef.current, deckBRef.current);
        if (s.account.token) {
          void bridge().cloud.refreshSession().then(setVault).catch(() => {});
        }
        const snap = s.playbackSnapshot;
        if (snap?.queue?.length && snap.currentTrack) {
          setQueue(snap.queue);
          // Snapshots from before 6.0 could point past the part of the queue they kept.
          const found = snap.queue.findIndex((t) => t.id === snap.currentTrack!.id);
          const at = snap.queue[snap.currentIndex]?.id === snap.currentTrack.id ? snap.currentIndex : Math.max(0, found);
          setCurrentIndex(at);
          const ms = Number(snap.positionMs) || 0;
          const len = snap.currentTrack.durationMs || 0;
          if (ms > 5000 && (!len || ms < len - 15_000)) {
            resumeAtRef.current = { id: snap.currentTrack.id, ms };
            frame.positionMs = ms;
            frame.durationMs = len;
            setPositionMs(ms);
            if (len) setDurationMs(len);
          }
          setShuffleEnabled(Boolean(snap.shuffleEnabled));
          setRepeatMode(snap.repeatMode || 'OFF');
        }
      });
    bridge().window.isMaximized().then(setMaximized);
    const unsubWin = bridge().window.onWindowState(setMaximized);
    const unsubUpdate = bridge().cloud.onUpdateRequired((info) => setMandatoryUpdate(info));
    // Last time's covers and moods stand there while today's are on their way.
    void read<HomeShelf[]>('home').then((old) => old?.v.length && (setHomeShelves((now) => (now.length ? now : old.v)), setLoadingHome(false)));
    void read<BrowseCategory[]>('moods').then((old) => old?.v.length && setMoodCategories((now) => (now.length ? now : old.v)));
    void loadHome();
    bridge().music.getMoodCategories().then((m) => (setMoodCategories(m), write('moods', m))).catch(() => {});
    bridge().accounts.getStatus().then(setAccountsStatus).catch(() => {});
    bridge()
      .cloud.checkVersion()
      .then((info) => {
        if (info.updateRequired) (info.mandatory ? setMandatoryUpdate : setNewer)(info);
      })
      .catch(() => {});

    const handleDeepLink = (raw: string) => {
      if (!raw) return;
      if (/^(https?:|spotify:|groove:\/\/)/i.test(raw)) {
        setPendingImport(raw);
      } else {
        void bridge()
          .local.scanAllFolders()
          .then((v) => {
            setVault(v);
            const hit = v.localTracks.find((t) => t.localPath?.toLowerCase() === raw.toLowerCase());
            if (hit) void playRef.current(hit, [hit]);
          });
      }
    };
    bridge().window.getPendingDeepLink().then((d) => d && handleDeepLink(d));
    const unsubDeep = bridge().window.onDeepLink(handleDeepLink);
    const unsubVault = bridge().vault.onChanged(setVault);
    const unsubFixed = bridge().music.onRepaired((gone, track) => {
      setQueue((q) => q.map((t) => (t.id === gone.id ? { ...track } : t)));
      notify(`YouTube took down “${gone.title}”. Groove found the same song and put it in its place.`);
    });
    return () => {
      unsubVault();
      unsubFixed();
      unsubWin();
      unsubUpdate();
      unsubDeep();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Album colour for the ambient glow.
  useEffect(() => {
    extractAlbumDye(currentTrack?.artworkUrl).then(setDye).catch(() => {});
  }, [currentTrack?.id, currentTrack?.artworkUrl]);

  // Presence + now-playing heartbeat.
  useEffect(() => {
    if (!vault?.account.token) return;
    const syncPresence = () => {
      void bridge()
        .cloud.sendPresence(currentTrack, isPlaying, { positionMs: frame.positionMs, queue: around(queueRef.current, currentIndexRef.current).queue })
        .then((next) => {
          setVault((prev) => {
            if (!prev) return next;
            if (
              JSON.stringify(prev.activeMessages || []) !== JSON.stringify(next.activeMessages || []) ||
              prev.account.user?.isAdmin !== next.account.user?.isAdmin
            ) {
              return next;
            }
            return prev;
          });
        })
        .catch(() => {});
    };
    // A song skipped through in a second isn't news to anyone.
    const first = setTimeout(syncPresence, 1500);
    const id = setInterval(syncPresence, 120_000);
    return () => {
      clearTimeout(first);
      clearInterval(id);
    };
  }, [vault?.account.token, currentTrack?.id, isPlaying]);

  // For you: worked out here from what you finish, skip and like, and when. The same for the whole part
  // of the day, so it doesn't change under your finger every time a song plays.
  const loadForYou = useCallback(async (again = false) => {
    const v = vaultRef.current;
    if (!v) return;
    const who = v.account.user?.id || 'me';
    const key = `groove.forYou.${who}`;
    const now = Date.now();
    const never = new Set((v.dislikedTracks || []).map((t) => t.id));
    if (!again) {
      try {
        const kept = JSON.parse(localStorage.getItem(key) || 'null') as { part: string; picks: Suggestion[] } | null;
        const good = kept?.part === partOf(now) ? kept.picks.filter((p) => !never.has(p.track.id)) : [];
        if (good.length >= 6) return setForYou(good);
      } catch {
        // Unreadable: work it out again.
      }
    }
    const start = seeds(v.listeningHistory, v.likedTracks, never, now);
    if (!start.length) return setForYou([]);
    const found = await Promise.all(start.map(async (seed) => ({ seed, tracks: await bridge().music.getRadioNext(seed.id).catch(() => [] as Track[]) })));
    // You may have switched accounts while it was fetching.
    if ((vaultRef.current?.account.user?.id || 'me') !== who) return;
    const picks = choose(found, v.listeningHistory, v.likedTracks, v.dislikedTracks || [], now);
    if (!picks.length) return; // offline: keep what's showing
    setForYou(picks);
    try {
      localStorage.setItem(key, JSON.stringify({ part: partOf(now), picks }));
    } catch {
      // Storage full: they'll be worked out again next time.
    }
  }, []);
  const knowsYou = Math.min(3, (vault?.listeningHistory.length || 0) + (vault?.likedTracks.length || 0));
  useEffect(() => {
    if (!vault) return;
    void loadForYou();
    let part = partOf(Date.now());
    const id = setInterval(() => {
      const now = partOf(Date.now());
      if (now !== part) void loadForYou();
      part = now;
    }, 10 * 60_000);
    return () => clearInterval(id);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [Boolean(vault), vault?.account.user?.id, knowsYou, loadForYou]);
  // A song you've just disliked leaves at once.
  useEffect(() => {
    const never = new Set((vault?.dislikedTracks || []).map((t) => t.id));
    setForYou((p) => (p.some((x) => never.has(x.track.id)) ? p.filter((x) => !never.has(x.track.id)) : p));
  }, [vault?.dislikedTracks]);

  // Output device: per-device EQ, or a matching headphone curve.
  useEffect(() => {
    if (!navigator.mediaDevices?.enumerateDevices) return;
    const syncDevice = async () => {
      try {
        const devs = await navigator.mediaDevices.enumerateDevices();
        const first = devs.find((d) => d.kind === 'audiooutput' && d.label);
        if (!first?.label) return;
        const label = first.label;
        setOutputDeviceName(label);
        // Headphone EQ targets were removed with the equaliser: the output name is just shown.
      } catch {
        // enumerateDevices can fail while devices change; try again on the next event.
      }
    };
    void syncDevice();
    navigator.mediaDevices.addEventListener?.('devicechange', syncDevice);
    return () => navigator.mediaDevices.removeEventListener?.('devicechange', syncDevice);
  }, [Boolean(vault), vault?.account.deviceId, notify]);

  // ------------------------------------------------------------------ history
  const commitPlayDuration = useCallback(async (tr: Track | null, completed: boolean) => {
    if (!tr) return;
    let totalMs = accumulatedPlayMsRef.current;
    if (playStartWallRef.current > 0) {
      totalMs += Date.now() - playStartWallRef.current;
      playStartWallRef.current = 0;
    }
    if (completed) accumulatedPlayMsRef.current = 0;
    // Moving on isn't the same as finishing: a skipped song mustn't count as one you heard out.
    const heardOut = (frame.durationMs > 0 && frame.positionMs >= frame.durationMs * 0.8) || (!!tr.durationMs && totalMs >= tr.durationMs * 0.8);
    if (totalMs >= 5000) {
      setVault(await bridge().vault.recordPlay(tr, totalMs, completed && heardOut, 'desktop', playSessionIdRef.current));
    }
  }, []);

  const autoPersistTrackMemory = useCallback(async (tr: Track | null) => {
    const v = vaultRef.current;
    if (!tr || !v?.settings.perTrackMemoryEnabled) return;
    const fx = v.settings.audioFx;
    if (Math.abs(fx.playbackSpeed - 1) > 0.03 || Math.abs((fx.playbackPitch ?? 1) - 1) > 0.03) {
      setVault(
        await bridge().vault.saveTrackMemory({
          ...(v.trackMemories?.[tr.id] || {}),
          trackId: tr.id,
          speed: fx.playbackSpeed,
          pitch: fx.playbackPitch ?? 1,
          eqPresetName: fx.eqPreset,
          updatedAt: Date.now(),
        })
      );
    }
  }, []);

  /** `ahead` is how many songs are left after this one. */
  const auxForRef = useRef('');
  const loadAuxMetadataForTrack = useCallback((target: Track, ahead: number) => {
    const v = vaultRef.current;
    // Answers for a song already skipped must not land on the next one.
    auxForRef.current = target.id;
    const still = () => auxForRef.current === target.id;
    setLyricsLoading(true);
    bridge()
      .music.getLyrics(target)
      .then((l) => still() && setLyrics(l))
      .catch(() => {})
      .finally(() => still() && setLyricsLoading(false));
    // Segments are fetched even with skipping off: the non-music opening of a video tells us how
    // far to shift its lyrics. Skipping itself still follows the setting (see the frame loop).
    if (target.sourceType === 'STREAM') {
      bridge().music.getSponsorSegments(target.id).then((s) => still() && setSponsorSegments(s)).catch(() => {});
    }
    setCommunityLyricsOffset(null);
    if (target.sourceType === 'STREAM' && v?.account.token) {
      bridge()
        .cloud.getLyricsOffset(target.id)
        .then((r) => r && still() && setCommunityLyricsOffset({ trackId: target.id, ...r }))
        .catch(() => {});
    }
    // In a Jam the queue is everyone's: only when it has run out does the host's app add two similar songs, so the
    // room doesn't fall silent and anyone's own song still comes soon.
    const together = !!jamRef.current;
    if (v?.settings.autoRadioEnabled && (!together || jamRef.current!.isHost) && target.sourceType === 'STREAM' && ahead <= (together ? 0 : 1) && repeatRef.current === 'OFF') {
      const seedCall = v.settings.smartQueueEnabled
        ? bridge().music.getSmartRadio(target.id, target.artist)
        : bridge().music.getRadioNext(target.id);
      seedCall
        .then((radio) => {
          if (!radio.length || !still() || (jamRef.current && !jamRef.current.isHost)) return;
          const disliked = new Set((vaultRef.current?.dislikedTracks || []).map((d) => d.id));
          setQueue((prev) => {
            const ids = new Set(prev.map((p) => p.id));
            const fresh = radio.filter((r) => !ids.has(r.id) && !disliked.has(r.id)).slice(0, together ? 2 : undefined);
            if (!fresh.length) return prev;
            setQueueSources((s) => {
              const map = { ...s };
              for (const r of fresh) map[r.id] = 'SMART';
              return map;
            });
            return [...prev, ...fresh];
          });
        })
        .catch(() => {});
    }
  }, []);

  // ------------------------------------------------------------------ album audio
  // Music videos often have intros and skits the album audio doesn't, which throws lyrics off.
  // When YouTube Music has the same song as album audio, play that instead (Settings can turn it off).
  const albumAudioRef = useRef(new Map<string, Track | null>());

  // ------------------------------------------------------------------ music video mode
  // The Song/Video switch: while it's on, Groove plays each song's music video (its own sound and
  // picture, so they stay in step). Off again, the song comes back.
  const [videoMode, setVideoModeState] = useState(false);
  const videoModeRef = useRef(false);
  const musicVideoRef = useRef(new Map<string, Track | null>());
  const songForVideoRef = useRef(new Map<string, Track>());
  const videoVersionFor = useCallback(async (t: Track): Promise<Track | null> => {
    if (!t || t.sourceType !== 'STREAM') return null;
    if (t.musicVideoOf) return t;
    const known = musicVideoRef.current.get(t.id);
    if (known !== undefined) return known;
    let answered = false;
    const vid = await Promise.race([
      bridge()
        .music.musicVideo(t)
        .then((r) => ((answered = true), r))
        .catch(() => null),
      new Promise<null>((r) => setTimeout(() => r(null), 5000)),
    ]);
    if (answered) musicVideoRef.current.set(t.id, vid);
    if (vid) songForVideoRef.current.set(vid.id, t);
    return vid;
  }, []);
  const songFor = (t: Track): Track =>
    songForVideoRef.current.get(t.id) || { ...t, id: t.musicVideoOf || t.id, musicVideoOf: null, artworkUrl: t.artworkUrl };

  const albumVersionFor = useCallback(async (t0: Track): Promise<Track> => {
    let t = t0;
    if (t?.sourceType === 'STREAM') {
      if (videoModeRef.current) {
        const vid = await videoVersionFor(t);
        if (vid) return vid;
      } else if (t.musicVideoOf) {
        t = songFor(t); // video mode is off: back to the song (album audio rules apply as usual)
      }
    }
    const v = vaultRef.current;
    if (!t || t.sourceType !== 'STREAM' || t.albumAudioOf || v?.settings.preferAlbumAudio === false) return t;
    if (v?.downloadedFiles?.[t.id]) return t; // you saved this exact recording for offline
    const known = albumAudioRef.current.get(t.id);
    if (known !== undefined) return known || t;
    let answered = false;
    const alt = await Promise.race([
      bridge()
        .music.findAlbumAudio(t)
        .then((r) => ((answered = true), r))
        .catch(() => null),
      new Promise<null>((r) => setTimeout(() => r(null), 2500)),
    ]);
    if (answered) albumAudioRef.current.set(t.id, alt);
    return alt || t;
  }, [videoVersionFor]);

  const endMixRef = useRef<() => void>(() => {});
  /** The speed you chose (Slowed, Nightcore…); hand-overs work relative to it. */
  const baseRateRef = useRef(1);
  // ------------------------------------------------------------------ play
  const play = useCallback(
    async (requested: Track, list?: Track[], sourceTag: 'USER' | 'SMART' = 'USER', from?: string, /** Its place in the list, when it's known: the same song can be in there twice. */ place?: number) => {
      const seq = ++playSeqRef.current;
      const overtaken = () => seq !== playSeqRef.current;
      waitingRef.current = null;
      stopSnippet();
      const prevTrack = queueRef.current[currentIndexRef.current] || null;
      await autoPersistTrackMemory(prevTrack);
      await commitPlayDuration(prevTrack, true);
      if (overtaken()) return;
      if (from) setPlayingFrom(from);

      playSessionIdRef.current = newSessionId();
      accumulatedPlayMsRef.current = 0;
      preloadedNextRef.current = null;
      prepRef.current = null;
      glideRef.current = null;
      endMixRef.current();
      lastSponsorSkipKeyRef.current = null;

      setIsBuffering(true);
      // In a Jam everyone plays the very same recording.
      const target = jamRef.current ? requested : await albumVersionFor(requested);
      if (overtaken()) return;
      const known = place !== undefined && list?.[place]?.id === requested.id;
      let idx = known ? place! : Math.max(0, list?.findIndex((t) => t.id === requested.id) ?? 0);
      let nextQueue = list && list.length ? list.map((t, i) => (i === idx ? target : t)) : [target];
      if (!known) {
        // A new list. With shuffle on it's shuffled once, now, starting from this song.
        heardRef.current.clear();
        originalRef.current = null;
        if (shuffleRef.current && nextQueue.length > 1) {
          originalRef.current = nextQueue;
          ({ queue: nextQueue, index: idx } = shuffled(nextQueue, idx, heardRef.current));
        }
      }
      heardRef.current.add(target.id);
      setQueue(nextQueue);
      setQueueSources((prev) => {
        const next = { ...prev };
        for (const t of nextQueue) if (!next[t.id]) next[t.id] = sourceTag;
        return next;
      });
      setCurrentIndex(idx);
      setLyrics(null);
      setTranslatedLines([]);
      setRomanizedLines([]);
      setShowTranslation(false);
      setShowRomanization(false);
      setSponsorSegments([]);
      setSkippedNotice(null);

      const v = vaultRef.current;
      const fxBase = v?.settings.audioFx || DEFAULT_FX;
      let fx = fxBase;
      const mem = v?.trackMemories?.[target.id];
      // A song remembered only for its lyric timing keeps whatever speed is on now.
      const speeds = !!mem && (Math.abs((mem.speed || 1) - 1) > 0.03 || Math.abs((mem.pitch || 1) - 1) > 0.03);
      if (v?.settings.perTrackMemoryEnabled && mem && speeds) {
        fx = {
          ...fxBase,
          playbackSpeed: mem.speed || 1,
          playbackPitch: mem.pitch || 1,
        };
      }

      const dA = deckARef.current;
      const dB = deckBRef.current;
      if (!dA) return;
      dspRef.current.attachDecks(dA, dB, fx);
      dspRef.current.applySettings(fx, dA, dB);
      baseRateRef.current = Math.max(0.5, Math.min(2, fx.playbackSpeed || 1));
      await dspRef.current.resumeContext();
      dspRef.current.setVolume(volumeRef.current);
      const audio = activeDeck();
      const standby = standbyDeck();
      if (!audio) return;
      standby?.pause();
      dspRef.current.setDeck(activeDeckRef.current, OPEN_DECK);
      dspRef.current.setDeck(activeDeckRef.current === 'A' ? 'B' : 'A', SHUT_DECK);
      dspRef.current.fadeTransport(1, 30);

      setIsBuffering(true);
      try {
        const url = await bridge().music.getPlaybackUrl(target);
        if (overtaken()) return;
        audio.pause();
        audio.src = url;
        audio.load();
        const resume = resumeAtRef.current;
        resumeAtRef.current = null;
        if (resume && resume.id === target.id) audio.currentTime = resume.ms / 1000;
        await audio.play();
        if (overtaken()) return;
        setIsPlaying(true);
        playStartWallRef.current = Date.now();
        const near = around(nextQueue, idx);
        void bridge().vault.savePlaybackSnapshot({
          currentTrack: target,
          currentIndex: near.index,
          queue: near.queue,
          positionMs: 0,
          isPlaying: true,
          shuffleEnabled: shuffleRef.current,
          repeatMode: repeatRef.current,
          updatedAt: Date.now(),
        });
      } catch (err: any) {
        // Being replaced by the next request also lands here; that isn't a failure.
        if (overtaken() || err?.name === 'AbortError') return;
        setIsPlaying(false);
        notify(err?.message || "Couldn't play this song");
      } finally {
        if (!overtaken()) setIsBuffering(false);
      }
      loadAuxMetadataForTrack(target, nextQueue.length - idx - 1);
    },
    [albumVersionFor, autoPersistTrackMemory, commitPlayDuration, loadAuxMetadataForTrack, notify]
  );
  const playRef = useRef(play);
  playRef.current = play;
  const volumeRef = useRef(volume);
  volumeRef.current = volume;
  const shuffleRef = useRef(shuffleEnabled);
  shuffleRef.current = shuffleEnabled;
  const repeatRef = useRef(repeatMode);
  repeatRef.current = repeatMode;

  const pauseTimerRef = useRef(0);
  const pausingRef = useRef(false);
  /** In someone else's room the host picks what plays; you can still pause it for yourself. */
  const jamHeldRef = useRef(false);
  const hostPicks = useCallback(() => {
    if (!jamRef.current || jamRef.current.isHost) return false;
    notify('The host picks what plays. Add a song, or vote for one that’s coming up.');
    return true;
  }, [notify]);
  const togglePlay = useCallback(async () => {
    const audio = activeDeck();
    const tr = queueRef.current[currentIndexRef.current];
    if (!audio || !tr) return;
    dspRef.current.attachDecks(deckARef.current!, deckBRef.current, vaultRef.current?.settings.audioFx || DEFAULT_FX);
    await dspRef.current.resumeContext();
    if (!audio.src) {
      await playRef.current(tr, queueRef.current, 'USER', undefined, currentIndexRef.current);
      return;
    }
    const live = liveMixRef.current;
    const both = live ? [live.out, live.inc] : [audio];
    clearTimeout(pauseTimerRef.current);
    if (audio.paused || pausingRef.current) {
      jamHeldRef.current = false;
      pausingRef.current = false;
      stopSnippet();
      dspRef.current.fadeTransport(1, 220);
      await Promise.all(both.map((x) => x.play().catch(() => {})));
      setIsPlaying(true);
      playStartWallRef.current = Date.now();
    } else {
      // The sound lets go over a fifth of a second instead of being cut.
      jamHeldRef.current = true;
      pausingRef.current = true;
      dspRef.current.fadeTransport(0, 200);
      pauseTimerRef.current = window.setTimeout(() => {
        both.forEach((x) => x.pause());
        pausingRef.current = false;
      }, 210);
      setIsPlaying(false);
      if (playStartWallRef.current > 0) {
        accumulatedPlayMsRef.current += Date.now() - playStartWallRef.current;
        playStartWallRef.current = 0;
      }
      void commitPlayDuration(tr, false);
    }
  }, [commitPlayDuration]);
  // A clip or hook pauses the main player while it plays.
  const togglePlayRef = useRef(togglePlay);
  togglePlayRef.current = togglePlay;
  useEffect(() => {
    registerMainPause(() => {
      const a = activeDeck();
      if (a && !a.paused) void togglePlayRef.current();
    });
  }, []);

  const computeNextIndex = useCallback((): number | null => {
    if (!queue.length) return null;
    const next = currentIndex + 1;
    if (next >= queue.length) return repeatMode === 'ALL' ? 0 : null;
    return next;
  }, [currentIndex, queue.length, repeatMode]);

  // A manual skip always advances, even on repeat-one.
  const next = useCallback(() => {
    const idx = computeNextIndex();
    if (idx === null || hostPicks()) return;
    void play(queue[idx], queue, 'USER', undefined, idx);
  }, [computeNextIndex, hostPicks, play, queue]);

  const prev = useCallback(() => {
    if (hostPicks()) return;
    const audio = activeDeck();
    if (audio && audio.currentTime > 4) {
      audio.currentTime = 0;
      return;
    }
    if (!queue.length) return;
    // Nothing before the first song: it starts again, unless the whole list repeats.
    const p = currentIndex > 0 ? currentIndex - 1 : repeatMode === 'ALL' ? queue.length - 1 : -1;
    if (p < 0) return void (audio && (audio.currentTime = 0));
    void play(queue[p], queue, 'USER', undefined, p);
  }, [currentIndex, play, queue, repeatMode]);

  const handleTrackEnd = useCallback(
    (deck: 'A' | 'B') => {
      if (deck !== activeDeckRef.current) return;
      void commitPlayDuration(currentTrack, true);
      // In someone else's room their next song is on its way; it starts here by itself.
      if (jamRef.current && !jamRef.current.isHost) return;
      if (sleepChoice === 'end') {
        setSleepChoice(null);
        setSleepEndAt(null);
        setIsPlaying(false);
        notify('Sleep timer: stopped after the song');
        return;
      }
      if (repeatMode === 'ONE') {
        const audio = activeDeck();
        if (audio) {
          audio.currentTime = 0;
          void audio.play();
          playStartWallRef.current = Date.now();
          return;
        }
      }
      next();
    },
    [commitPlayDuration, currentTrack, next, notify, repeatMode, sleepChoice]
  );

  const handleDeckError = useCallback(
    async (deck: 'A' | 'B') => {
      if (activeDeckRef.current !== deck || !currentTrack) return;
      const audio = activeDeck();
      const at = audio?.currentTime || frame.positionMs / 1000 || 0;
      if (!navigator.onLine) {
        // Nothing is wrong with the song: hold its place and carry on when the internet is back.
        waitingRef.current = { id: currentTrack.id, at };
        setIsPlaying(false);
        notify('You’re offline. The song carries on when you’re back.');
        return;
      }
      if (audio && deckRetryRef.current !== currentTrack.id) {
        deckRetryRef.current = currentTrack.id;
        try {
          const seq = playSeqRef.current;
          const url = await bridge().music.getPlaybackUrl(currentTrack);
          if (seq !== playSeqRef.current) return;
          audio.src = `${url}${url.includes('?') ? '&' : '?'}retry=${Date.now()}`;
          audio.load();
          audio.currentTime = at;
          await audio.play();
          setIsPlaying(true);
          return;
        } catch {
          // fall through to skipping
        }
      }
      deckRetryRef.current = null;
      if (++failsRef.current >= 3) {
        // Three in a row isn't the songs. Stop here rather than run through the whole queue.
        failsRef.current = 0;
        setIsPlaying(false);
        notify('Songs aren’t loading right now. Try again in a moment.', 'Try again', () => void playRef.current(currentTrack, queueRef.current, 'USER', undefined, currentIndexRef.current));
        return;
      }
      notify(`Couldn't stream "${currentTrack.title}", skipping`);
      next();
    },
    [currentTrack, next, notify]
  );

  // Back online: pick the song up where the connection dropped.
  useEffect(() => {
    const back = () => {
      const w = waitingRef.current;
      const cur = queueRef.current[currentIndexRef.current];
      if (!w || !cur || cur.id !== w.id) return;
      resumeAtRef.current = { id: w.id, ms: w.at * 1000 };
      void playRef.current(cur, queueRef.current, 'USER', undefined, currentIndexRef.current);
    };
    window.addEventListener('online', back);
    return () => window.removeEventListener('online', back);
  }, []);

  /** Ends a hand-over at once, leaving only the active deck. */
  const endMix = useCallback(() => {
    const live = liveMixRef.current;
    if (!live) return;
    liveMixRef.current = null;
    frame.mix = -1;
    setMixNote(null);
    const keep = activeDeckRef.current;
    const drop = keep === 'A' ? 'B' : 'A';
    dspRef.current.setDeck(keep, OPEN_DECK);
    dspRef.current.setDeck(drop, SHUT_DECK);
    (drop === 'A' ? deckARef.current : deckBRef.current)?.pause();
    const a = activeDeck();
    if (a) a.playbackRate = baseRateRef.current;
  }, []);
  endMixRef.current = endMix;

  const seek = useCallback((ms: number) => {
    const audio = activeDeck();
    if (!audio || hostPicks()) return;
    endMixRef.current();
    audio.currentTime = Math.max(0, ms / 1000);
    frame.positionMs = ms;
    setPositionMs(ms);
  }, []);

  const setAutomix = useCallback((on: boolean) => {
    localStorage.setItem('groove.automix', on ? 'on' : 'off');
    setAutomixState(on);
    prepRef.current = null;
  }, []);

  const setVideoMode = useCallback(
    async (on: boolean) => {
      const cur = queueRef.current[currentIndexRef.current];
      if (on === videoModeRef.current) return;
      if (!cur || cur.sourceType !== 'STREAM') {
        videoModeRef.current = on;
        setVideoModeState(on);
        return;
      }
      const at = (activeDeck()?.currentTime || 0) * 1000;
      if (on) {
        const vid = await videoVersionFor(cur);
        if (!vid) {
          notify('No music video for this song');
          return;
        }
        videoModeRef.current = true;
        setVideoModeState(true);
        if (vid.id === cur.id) return; // already playing the video
        await playRef.current(cur, queueRef.current, 'USER', undefined, currentIndexRef.current);
      } else {
        videoModeRef.current = false;
        setVideoModeState(false);
        if (!cur.musicVideoOf || cur.musicVideoOf === cur.id) return;
        const song = songFor(cur);
        await playRef.current(song, queueRef.current.map((x) => (x.id === cur.id ? song : x)), 'USER', undefined, currentIndexRef.current);
      }
      if (at > 1500) {
        const a = activeDeck();
        if (a) a.currentTime = at / 1000;
        setPositionMs(at);
      }
    },
    [notify, videoVersionFor]
  );

  const volumeTimer = useRef(0);
  const loudRef = useRef(0.85);
  /** 0 to 1, remembered for next time. A negative number undoes a mute. */
  const setVolume = useCallback((v: number) => {
    const x = v < 0 ? loudRef.current : Math.max(0, Math.min(1, v));
    if (x > 0.02) loudRef.current = x;
    setVolumeState(x);
    dspRef.current.setVolume(x);
    clearTimeout(volumeTimer.current);
    volumeTimer.current = window.setTimeout(() => void bridge().vault.updateSettings({ volume: x }).catch(() => {}), 700);
  }, []);

  const toggleShuffle = useCallback(() => {
    const on = !shuffleRef.current;
    const q = queueRef.current;
    const i = currentIndexRef.current;
    let r = { queue: q, index: i };
    if (on) {
      originalRef.current = q;
      r = shuffled(q, i, heardRef.current);
    } else if (originalRef.current) {
      r = unshuffled(q, i, originalRef.current);
      originalRef.current = null;
    }
    shuffleRef.current = on;
    setShuffleEnabled(on);
    setQueue(r.queue);
    setCurrentIndex(r.index);
    prepRef.current = null;
  }, []);
  const cycleRepeat = useCallback(() => setRepeatMode((r) => (r === 'OFF' ? 'ALL' : r === 'ALL' ? 'ONE' : 'OFF')), []);

  // Media keys.
  useEffect(() => {
    const unsub = bridge().window.onMediaKey((action) => {
      if (action === 'toggle') void togglePlay();
      else if (action === 'next') next();
      else if (action === 'prev') prev();
      else if (action === 'stop' && activeDeck()) {
        activeDeck()!.pause();
        setIsPlaying(false);
      }
    });
    return unsub;
  }, [next, prev, togglePlay]);

  // History heartbeat + snapshot every 15 s while playing.
  useEffect(() => {
    if (!isPlaying || !currentTrack) return;
    const iv = setInterval(() => {
      let elapsed = accumulatedPlayMsRef.current;
      if (playStartWallRef.current > 0) elapsed += Date.now() - playStartWallRef.current;
      if (elapsed >= 5000) {
        void bridge().vault.recordPlay(currentTrack, elapsed, false, 'desktop', playSessionIdRef.current).then(setVault);
      }
      const audio = activeDeck();
      if (audio) {
        const near = around(queueRef.current, currentIndexRef.current);
        // It has been playing for a while: past trouble is over.
        failsRef.current = 0;
        deckRetryRef.current = null;
        void bridge().vault.savePlaybackSnapshot({
          currentTrack,
          currentIndex: near.index,
          queue: near.queue,
          positionMs: Math.round(audio.currentTime * 1000),
          isPlaying: true,
          shuffleEnabled,
          repeatMode,
          updatedAt: Date.now(),
        });
      }
    }, 15_000);
    return () => clearInterval(iv);
  }, [currentTrack, isPlaying, repeatMode, shuffleEnabled]);

  /** Finds the next song, gets its audio ready and (with Automix) works out how to hand over to it. */
  const prepareNext = useCallback(
    async (cur: Track, nextTr: Track, nIdx: number) => {
      const p: Prepared = { curId: cur.id, ids: new Set([nextTr.id]), track: nextTr, url: '', plan: undefined, loaded: false };
      prepRef.current = p;
      const ready = await albumVersionFor(nextTr).catch(() => nextTr);
      if (prepRef.current !== p) return;
      if (ready !== nextTr) {
        // Swap the upcoming music video for its album audio before it starts.
        p.ids.add(ready.id);
        p.track = ready;
        setQueue((q) => q.map((t, i) => (i === nIdx && t.id === nextTr.id ? ready : t)));
      }
      const sameAlbum = !!cur.albumId && cur.albumId === ready.albumId;
      if (automixRef.current && !sameAlbum) {
        const [a, b] = await Promise.all([mapSong(cur), mapSong(ready)]);
        if (prepRef.current !== p) return;
        p.plan = a && b ? planMix(a, b) : null;
      } else p.plan = null;
      p.gapless = sameAlbum;
      p.url = await bridge().music.getPlaybackUrl(ready).catch(() => '');
    },
    [albumVersionFor]
  );

  /** The incoming song becomes the current one on screen (the outgoing one may still be fading). */
  const promote = useCallback(
    (live: LiveMix) => {
      live.promoted = true;
      activeDeckRef.current = live.incId;
      void commitPlayDuration(currentTrack, true);
      playSessionIdRef.current = newSessionId();
      accumulatedPlayMsRef.current = 0;
      playStartWallRef.current = Date.now();
      setCurrentIndex(live.nextIdx);
      lastSponsorSkipKeyRef.current = null;
      prepRef.current = null;
      setLyrics(null);
      setTranslatedLines([]);
      setRomanizedLines([]);
      heardRef.current.add(live.track.id);
      loadAuxMetadataForTrack(live.track, queue.length - live.nextIdx - 1);
    },
    [commitPlayDuration, currentTrack, loadAuxMetadataForTrack, queue.length]
  );

  // The sound engine sleeps while nothing plays, and wakes the moment a deck starts.
  useEffect(() => {
    const wake = () => void dspRef.current.resumeContext();
    const decks = [deckARef.current, deckBRef.current];
    decks.forEach((d) => d?.addEventListener('play', wake));
    return () => decks.forEach((d) => d?.removeEventListener('play', wake));
  }, []);
  useEffect(() => {
    if (isPlaying) return void dspRef.current.resumeContext();
    const id = setTimeout(() => {
      if ([deckARef.current, deckBRef.current].every((d) => !d || d.paused)) void dspRef.current.rest();
    }, 3000);
    return () => clearTimeout(id);
  }, [isPlaying]);

  // The frame loop: position, SponsorBlock, silence skip, hand-overs, and the frame bus.
  useEffect(() => {
    let uiAt = 0;
    const setDeck = (id: 'A' | 'B', m: DeckMix) => dspRef.current.setDeck(id, m);
    const tick = (t: number, dt: number) => {
      const audio = activeDeck();
      const v = vaultRef.current;
      const base = baseRateRef.current;
      const live = liveMixRef.current;
      if (audio) {
        const ms = audio.currentTime * 1000;
        const dur = Number.isFinite(audio.duration) ? audio.duration * 1000 : 0;
        frame.positionMs = ms;
        frame.durationMs = dur;
        // The rest of the app only needs the clock a few times a second.
        if (t - uiAt > 240) {
          uiAt = t;
          setPositionMs(Math.round(ms));
          if (dur > 0) setDurationMs(Math.round(dur));
        }

        if (v?.settings.sponsorBlockEnabled && sponsorSegments.length > 0 && isPlaying) {
          const hit = sponsorSegments.find((x) => ms >= x.startMs && ms < x.endMs - 600);
          if (hit) {
            const key = `${currentTrack?.id}:${hit.startMs}:${hit.endMs}`;
            if (lastSponsorSkipKeyRef.current !== key) {
              lastSponsorSkipKeyRef.current = key;
              audio.currentTime = hit.endMs / 1000;
              setSkippedNotice(hit.category === 'sponsor' ? 'Sponsor skipped' : `Skipped ${hit.category.replace(/_/g, ' ')}`);
              setTimeout(() => setSkippedNotice(null), 2600);
            }
          }
        }

        if (v?.settings.skipSilenceEnabled && isPlaying && !live && ms > 3000 && dur - ms > 5000) {
          const rms = dspRef.current.getTimeDomainRms();
          const now = Date.now();
          if (rms < 0.008) {
            if (!silenceStartRef.current) silenceStartRef.current = now;
            else if (now - silenceStartRef.current > 750 && now - lastSilenceSkipRef.current > 350) {
              audio.currentTime = Math.min(dur / 1000 - 1, audio.currentTime + 0.45);
              lastSilenceSkipRef.current = now;
            }
          } else silenceStartRef.current = null;
        } else silenceStartRef.current = null;

        // ---- the next song: ready early, handed over on the beat
        const cfMs = (v?.settings.crossfadeSeconds ?? 0) * 1000;
        // In a room everyone changes song at the same moment, so songs don't run into each other there.
        const canMix = isPlaying && !live && dur > 20_000 && repeatMode !== 'ONE' && sleepChoice !== 'end' && !videoModeRef.current && !jamRoom;
        if (canMix && currentTrack) {
          const nIdx = computeNextIndex();
          const nextTr = nIdx !== null ? queue[nIdx] : null;
          const prep = prepRef.current;
          if (nextTr && nIdx !== null) {
            if (prep?.curId !== currentTrack.id || !prep.ids.has(nextTr.id)) {
              if (ms > 9000 || dur - ms < 20_000) void prepareNext(currentTrack, nextTr, nIdx);
            } else if (prep.url && prep.plan !== undefined) {
              const plan: Pick<MixPlan, 'startMs' | 'lengthMs' | 'inMs' | 'rate' | 'beats'> & { kind: MixPlan['kind'] | 'fade'; reason?: string } | null =
                prep.plan ?? (cfMs > 400 && !prep.gapless ? { kind: 'fade', startMs: dur - cfMs, lengthMs: cfMs - 80, inMs: 0, rate: 1, beats: 0 } : null);
              const inc = standbyDeck();
              if (inc && !prep.loaded && dur - ms < 45_000) {
                prep.loaded = true;
                inc.src = prep.url;
                inc.load();
              }
              // Start the incoming deck silently a moment early, so it is locked by the time it's heard.
              if (plan && inc && prep.loaded && inc.readyState >= 3 && ms >= plan.startMs - 900 * base && ms < plan.startMs + plan.lengthMs * 0.4) {
                const want = plan.inMs + (ms - plan.startMs) * plan.rate;
                if (want >= 0) {
                  const incId = activeDeckRef.current === 'A' ? 'B' : 'A';
                  setDeck(incId, SHUT_DECK);
                  inc.playbackRate = base * plan.rate;
                  inc.currentTime = want / 1000;
                  void inc.play().catch(() => {});
                  liveMixRef.current = { plan, nextIdx: nIdx, track: prep.track, out: audio, inc, incId, promoted: false, lock: new BeatLock() };
                  if (plan.kind === 'beat') setMixNote(plan.reason || null);
                }
              }
            }
          }
        }
      }

      if (live) {
        const { plan, out, inc, incId } = live;
        const outMs = out.currentTime * 1000;
        const k = (outMs - plan.startMs) / plan.lengthMs;
        frame.mix = Math.max(0, Math.min(1, k));
        // Only a beat-matched mix has beats to hold together.
        if (isPlaying && !inc.paused && plan.kind === 'beat') {
          const err = inc.currentTime * 1000 - (plan.inMs + (outMs - plan.startMs) * plan.rate);
          if (Math.abs(err) > 90 && k < 0.02) {
            inc.currentTime = Math.max(0, inc.currentTime - err / 1000 + 0.02);
            live.lock.reset();
          } else {
            const rate = base * plan.rate * live.lock.step(err, dt);
            if (Math.abs(inc.playbackRate - rate) > 0.0008) inc.playbackRate = rate;
          }
        }
        const m = deckMixAt(plan.kind === 'fade' ? { kind: 'beat', beats: 4 } : { kind: plan.kind, beats: plan.beats }, frame.mix);
        if (plan.kind === 'fade') {
          m.out = { gain: Math.cos((frame.mix * Math.PI) / 2), bass: 0, cut: 10 };
          m.inc = { gain: Math.sin((frame.mix * Math.PI) / 2), bass: 0, cut: 10 };
        }
        setDeck(incId === 'A' ? 'B' : 'A', m.out);
        setDeck(incId, m.inc);
        if (!live.promoted && (k >= 0.5 || out.ended)) promote(live);
        if (k >= 1 || out.ended) {
          liveMixRef.current = null;
          frame.mix = -1;
          out.pause();
          setDeck(incId === 'A' ? 'B' : 'A', SHUT_DECK);
          setDeck(incId, OPEN_DECK);
          setMixNote(null);
          glideRef.current = plan.rate !== 1 ? { from: plan.rate, at: t } : null;
          inc.playbackRate = base * plan.rate;
        }
      } else if (glideRef.current && audio) {
        const g = Math.min(1, (t - glideRef.current.at) / 10_000);
        audio.playbackRate = base * (glideRef.current.from + (1 - glideRef.current.from) * g);
        if (g >= 1) glideRef.current = null;
      }

      frame.playing = isPlaying;
      frame.dance = v?.settings.liveVisualizerEnabled ?? true;
      pushFrame(isPlaying ? dspRef.current.getFftBands(46) : null, dt);
    };
    // Two songs being held on one beat can't wait for a slower clock.
    return runClock(tick, { playing: () => isPlaying || frame.life > 0, urgent: () => !!liveMixRef.current });
  }, [computeNextIndex, currentTrack, isPlaying, !jamRoom, prepareNext, promote, queue, repeatMode, sleepChoice, sponsorSegments]);

  // Sleep timer with a quadratic fade-out over the last `sleepFadeSeconds`.
  useEffect(() => {
    if (!sleepEndAt) {
      setSleepRemainingMs(null);
      dspRef.current.setSleepFadeMultiplier(1);
      return;
    }
    const fadeMs = (vault?.settings.sleepFadeSeconds ?? 30) * 1000;
    const iv = setInterval(() => {
      const rem = sleepEndAt - Date.now();
      if (rem <= 0) {
        setSleepEndAt(null);
        setSleepChoice(null);
        setSleepRemainingMs(null);
        dspRef.current.setSleepFadeMultiplier(1);
        const audio = activeDeck();
        if (audio && !audio.paused) {
          audio.pause();
          setIsPlaying(false);
          notify('Sleep timer faded the music out');
        }
      } else {
        setSleepRemainingMs(rem);
        if (fadeMs > 0 && rem <= fadeMs) {
          const f = Math.max(0, Math.min(1, rem / fadeMs));
          dspRef.current.setSleepFadeMultiplier(f * f);
        } else dspRef.current.setSleepFadeMultiplier(1);
      }
    }, 250);
    return () => clearInterval(iv);
  }, [notify, sleepEndAt, vault?.settings.sleepFadeSeconds]);

  const setSleep = useCallback(
    (choice: number | 'end' | null) => {
      setSleepChoice(choice);
      if (choice === null) {
        setSleepEndAt(null);
        return;
      }
      if (choice === 'end') {
        // The song itself is the timer: pausing, seeking or slowing it down can't throw it off.
        setSleepEndAt(null);
        notify('Music stops after this song');
        return;
      }
      setSleepEndAt(Date.now() + choice * 60_000);
      notify(`Music stops in ${choice} minutes`);
    },
    [notify]
  );

  // ------------------------------------------------------------------ Jam
  // The room's queue is the queue: what a guest adds or votes for lands in the host's player, and the
  // host's changes go to the room. Guests keep in step with the server's clock (see engine/jam.ts).
  const jamMarkRef = useRef('');
  const jamKnownRef = useRef<string[]>([]);
  const jamSaidRef = useRef({ id: '', playing: false, pos: 0, at: 0, rate: 1 });
  const jamHeardRef = useRef(new Set<string>());
  const jamAimRef = useRef(new JumpAim());
  const speakRef = useRef<(line: string) => void>(() => {});
  /** Takes in what the server says about the room. */
  const enterRoom = useCallback((got: JamRoomState) => {
    const room = joinRoom(jamRef.current, got);
    jamRef.current = room;
    setJamRoom(room);
    for (const p of freshPulses(room, jamHeardRef.current)) if (p.dj && p.text && p.userId !== vaultRef.current?.account.user?.id && Date.now() + clock.offset - p.at < 12_000) speakRef.current(p.text);
    const mark = queueMark(room.queue);
    if (mark === jamMarkRef.current) return room;
    jamMarkRef.current = mark;
    jamKnownRef.current = room.queue.map((t) => t.key);
    // Someone else changed the queue: take it over, keeping the song that's playing where it is.
    const playing = queueRef.current[currentIndexRef.current];
    const at = playing ? room.queue.findIndex((t) => ((playing as JamTrack).key ? t.key === (playing as JamTrack).key : t.id === playing.id || t.id === playing.albumAudioOf)) : -1;
    if (at >= 0) {
      setQueue(room.queue.map((t, i) => (i === at ? { ...playing!, key: t.key } : t)));
      setCurrentIndex(at);
    } else if (room.isHost && playing) setQueue((q) => [...q.slice(0, currentIndexRef.current + 1), ...room.queue.slice(room.currentIndex + 1)]);
    return room;
  }, []);
  const roomOver = useCallback(
    (why: string) => {
      jamHeldRef.current = false;
      setJamRoom(null);
      jamRef.current = null;
      jamMarkRef.current = '';
      const a = activeDeck();
      if (a) a.playbackRate = baseRateRef.current;
      notify(why);
    },
    [notify]
  );
  const jamAct = useCallback(
    async (action: string, extra: Record<string, unknown> = {}) => {
      const room = jamRef.current;
      if (!room) return null;
      try {
        return enterRoom(await jamDo(room.roomCode, action, extra));
      } catch (err: any) {
        if (isGone(err)) roomOver(err.message);
        else notify(err?.message || 'That didn’t reach the room. Try again.');
        return null;
      }
    },
    [enterRoom, notify, roomOver]
  );
  const code = jamRoom?.roomCode;
  // Asking what changed, every two seconds.
  useEffect(() => {
    if (!code) return;
    let stop = false;
    let busy = false;
    const look = async () => {
      if (busy || stop) return;
      busy = true;
      try {
        const got = await jamFetch(code, jamRef.current?.queueRev ?? -1);
        if (!stop) enterRoom(got);
      } catch (err: any) {
        if (!stop && isGone(err)) roomOver(err.message);
      } finally {
        busy = false;
      }
    };
    void look();
    const iv = setInterval(look, 2000);
    return () => {
      stop = true;
      clearInterval(iv);
    };
  }, [code, enterRoom, roomOver]);
  // Host: tell the room about the queue when it changes here…
  useEffect(() => {
    if (!code || !isJamHost || !queue.length) return;
    // Files on this PC can't play on anyone else's device, so the room never hears of them.
    const shared = (list: Track[]) => list.filter((t) => t.sourceType === 'STREAM');
    if (queueMark(shared(queue)) === jamMarkRef.current) return;
    const id = setTimeout(() => {
      const cur = queueRef.current[currentIndexRef.current] as JamTrack | undefined;
      const songs = shared(queueRef.current);
      jamMarkRef.current = queueMark(songs);
      void jamAct('queue', { queue: songs.slice(0, 150).map((t) => ({ id: t.id, title: t.title, artist: t.artist, album: t.album, artworkUrl: t.artworkUrl, durationMs: t.durationMs, key: (t as JamTrack).key })), known: jamKnownRef.current, currentKey: cur?.key, currentId: cur?.id });
    }, 250);
    return () => clearTimeout(id);
  }, [code, isJamHost, jamAct, queue]);
  // …and about the song: at once when it starts, stops or jumps, otherwise every ten seconds.
  useEffect(() => {
    if (!code || !isJamHost) return;
    const tell = () => {
      const cur = queueRef.current[currentIndexRef.current] as JamTrack | undefined;
      if (!cur) return;
      const said = jamSaidRef.current;
      const pos = frame.positionMs;
      const rate = baseRateRef.current;
      const expected = said.pos + (said.playing ? (Date.now() - said.at) * said.rate : 0);
      const same = said.id === (cur.key || cur.id) && said.playing === isPlaying && said.rate === rate && Math.abs(pos - expected) < 350;
      if (same && Date.now() - said.at < 10_000) return;
      jamSaidRef.current = { id: cur.key || cur.id, playing: isPlaying, pos, at: Date.now(), rate };
      void jamAct('state', { currentKey: cur.key, currentIndex: currentIndexRef.current, positionMs: Math.round(pos), isPlaying, rate, at: Math.round(clock.now()) });
    };
    const id = setInterval(tell, 400);
    return () => clearInterval(id);
  }, [code, currentIndex, isJamHost, isPlaying, jamAct]);
  // Guest: the same song, at the same second, playing or not.
  useEffect(() => {
    if (!code || isJamHost) return;
    let starting = '';
    const follow = () => {
      const room = jamRef.current;
      const audio = activeDeck();
      const target = room?.queue[room.currentIndex];
      if (!room || !target) return;
      const here = queueRef.current[currentIndexRef.current] as JamTrack | undefined;
      const same = !!here && (here.key ? here.key === target.key : here.id === target.id);
      if (jamHeldRef.current) return;
      if (!same) {
        if (starting === target.key) return;
        starting = target.key;
        resumeAtRef.current = { id: target.id, ms: roomPosition(room) + 700 };
        void playRef.current(target, room.queue, 'USER', room.title || `Jam ${room.roomCode}`, room.currentIndex).finally(() => (starting = ''));
        return;
      }
      if (!audio || starting || audio.seeking || audio.readyState < 2) return;
      // The song is over here and nearly over there: pressing play again would start it from the top.
      const end = Math.min(target.durationMs || Infinity, (audio.duration || Infinity) * 1000);
      if (room.isPlaying && audio.paused && roomPosition(room) >= end - 900) return;
      if (room.isPlaying && audio.paused && !pausingRef.current) {
        audio.currentTime = roomPosition(room) / 1000;
        dspRef.current.fadeTransport(1, 60);
        void audio.play().then(() => setIsPlaying(true)).catch(() => {});
        return;
      }
      if (!room.isPlaying && !audio.paused) {
        audio.pause();
        setIsPlaying(false);
        audio.currentTime = room.positionMs / 1000;
        return;
      }
      if (!room.isPlaying) return;
      const off = audio.currentTime * 1000 - roomPosition(room);
      const fix = correction(off, jamAimRef.current.settling(target.key, off));
      if (fix.jump) {
        audio.currentTime = (roomPosition(room) + jamAimRef.current.lead) / 1000;
        jamAimRef.current.jumped();
      }
      const rate = (room.rate || 1) * fix.rate;
      if (Math.abs(audio.playbackRate - rate) > 0.001) audio.playbackRate = rate;
    };
    const id = setInterval(follow, 300);
    return () => clearInterval(id);
  }, [code, isJamHost]);

  // ------------------------------------------------------------------ things that look after themselves
  const signedIn = !!vault?.account.token;
  // Weekly Blends, and whatever was left playing on another device.
  useEffect(() => {
    if (!signedIn) return;
    const look = () => {
      if (!queueRef.current.length || !activeDeck()?.src || activeDeck()!.paused) void leftElsewhere().then(setCarryOn).catch(() => {});
    };
    look();
    const id = setTimeout(() => vaultRef.current && void refreshFollowed(vaultRef.current).then((v) => v && setVault(v)), 20_000);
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
  }, [signedIn, vault?.account.user?.id]);
  const takeOver = useCallback(async () => {
    const c = carryOn;
    if (!c) return;
    carried(c);
    setCarryOn(null);
    resumeAtRef.current = { id: c.track.id, ms: c.positionMs };
    const list = c.queue.some((t) => t.id === c.track.id) ? c.queue : [c.track, ...c.queue];
    await playRef.current(c.track, list, 'USER', c.platform === 'android' ? 'From your phone' : 'From your PC');
  }, [carryOn]);
  const notNow = useCallback(() => {
    if (carryOn) carried(carryOn);
    setCarryOn(null);
  }, [carryOn]);
  // Your most played songs, kept on this PC.
  const offlineMb = vault?.settings.smartOfflineMb;
  useEffect(() => {
    if (offlineMb === undefined) return;
    const run = () => vaultRef.current && navigator.onLine && void runSmartOffline(vaultRef.current, () => navigator.onLine && (vaultRef.current?.settings.smartOfflineMb || 0) > 0).then((v) => v && setVault(v));
    const first = setTimeout(run, 30_000);
    const id = setInterval(run, 6 * 3_600_000);
    return () => {
      clearTimeout(first);
      clearInterval(id);
    };
  }, [offlineMb]);
  // Media keys belong to Groove while it plays and for ten minutes after; Discord hears the same news.
  useEffect(() => {
    void bridge().discord.show(currentTrack, isPlaying, frame.positionMs).catch(() => {});
    if (!currentTrack) return;
    if (isPlaying) return void bridge().music.mediaActive(true);
    const id = setTimeout(() => void bridge().music.mediaActive(false), 10 * 60_000);
    return () => clearTimeout(id);
  }, [currentTrack?.id, isPlaying, vault?.settings.discordPresence]);

  // Windows media overlay / lock screen.
  useEffect(() => {
    if (!('mediaSession' in navigator)) return;
    if (currentTrack) {
      navigator.mediaSession.metadata = new MediaMetadata({
        title: currentTrack.title,
        artist: currentTrack.artist,
        album: currentTrack.album || 'Groove',
        artwork: currentTrack.artworkUrl ? [{ src: currentTrack.artworkUrl, sizes: '512x512', type: 'image/jpeg' }] : [],
      });
    }
    navigator.mediaSession.playbackState = isPlaying ? 'playing' : 'paused';
    navigator.mediaSession.setActionHandler('play', () => void togglePlay());
    navigator.mediaSession.setActionHandler('pause', () => void togglePlay());
    navigator.mediaSession.setActionHandler('previoustrack', () => prev());
    navigator.mediaSession.setActionHandler('nexttrack', () => next());
    navigator.mediaSession.setActionHandler('seekto', (d) => {
      if (d.seekTime != null) seek(d.seekTime * 1000);
    });
  }, [currentTrack, isPlaying, next, prev, seek, togglePlay]);

  // ------------------------------------------------------------------ queue
  const playAll = useCallback(
    (list: Track[], shuffle = false, from?: string) => {
      if (!list.length) return;
      shuffleRef.current = shuffle;
      setShuffleEnabled(shuffle);
      const start = shuffle ? list[Math.floor(Math.random() * list.length)] : list[0];
      void play(start, list, 'USER', from);
    },
    [play]
  );
  const playNext = useCallback(
    (tr: Track) => {
      if (!queue.length) return void play(tr, [tr]);
      setQueue((p) => {
        const n = [...p];
        const existing = n.findIndex((x, i) => x.id === tr.id && i > currentIndex);
        if (existing >= 0) n.splice(existing, 1);
        n.splice(currentIndex + 1, 0, tr);
        return n;
      });
      setQueueSources((s) => ({ ...s, [tr.id]: 'USER' }));
      notify(`Plays next: ${tr.title}`);
    },
    [currentIndex, notify, play, queue.length]
  );
  const addToQueue = useCallback(
    (tr: Track, quiet = false) => {
      if (!queue.length) return void play(tr, [tr]);
      setQueue((p) => [...p, tr]);
      setQueueSources((s) => ({ ...s, [tr.id]: 'USER' }));
      if (!quiet) notify('Added to your queue');
    },
    [notify, play, queue.length]
  );
  const removeFromQueue = useCallback((idx: number) => {
    if (idx === currentIndexRef.current) return;
    setQueue((p) => p.filter((_, i) => i !== idx));
    if (idx < currentIndexRef.current) setCurrentIndex((c) => c - 1);
  }, []);
  const moveInQueue = useCallback((from: number, to: number) => {
    if (from === to) return;
    setQueue((p) => {
      const n = [...p];
      const [x] = n.splice(from, 1);
      n.splice(to, 0, x);
      return n;
    });
    const c = currentIndexRef.current;
    if (from === c) setCurrentIndex(to);
    else if (from < c && to >= c) setCurrentIndex(c - 1);
    else if (from > c && to <= c) setCurrentIndex(c + 1);
  }, []);
  const jumpTo = useCallback((idx: number) => {
    const q = queueRef.current;
    if (q[idx] && !hostPicks()) void playRef.current(q[idx], q, 'USER', undefined, idx);
  }, [hostPicks]);
  /** Replaces everything after the current song (Groove AI's "tune the queue"). */
  const replaceUpcoming = useCallback((tracks: Track[]) => {
    setQueue((p) => p.slice(0, currentIndexRef.current + 1).concat(tracks));
    setQueueSources((s) => {
      const next = { ...s };
      for (const t of tracks) next[t.id] = 'USER';
      return next;
    });
    preloadedNextRef.current = null;
  }, []);
  const clearUpcoming = useCallback(() => {
    setQueue((p) => p.slice(0, currentIndexRef.current + 1));
  }, []);
  const refreshSmartQueue = useCallback(async () => {
    if (!currentTrack) return;
    const radio = await bridge().music.getSmartRadio(currentTrack.id, currentTrack.artist);
    const disliked = new Set((vaultRef.current?.dislikedTracks || []).map((d) => d.id));
    setQueue((p) => {
      const head = p.slice(0, currentIndexRef.current + 1).concat(p.slice(currentIndexRef.current + 1).filter((t) => queueSources[t.id] === 'USER'));
      const ids = new Set(head.map((t) => t.id));
      const fresh = radio.filter((r) => !ids.has(r.id) && !disliked.has(r.id));
      setQueueSources((s) => {
        const m = { ...s };
        for (const r of fresh) m[r.id] = 'SMART';
        return m;
      });
      return [...head, ...fresh];
    });
    notify('Smart Queue refreshed');
  }, [currentTrack, notify, queueSources]);
  const saveQueue = useCallback(
    async (name: string) => {
      setVault(await bridge().vault.saveQueueAsPlaylist(name, queueRef.current));
      notify(`Saved "${name}"`);
    },
    [notify]
  );

  // ------------------------------------------------------------------ library
  const like = useCallback(
    async (tr: Track) => {
      const original = tr.albumAudioOf ? (vaultRef.current?.likedTracks || []).find((l) => l.id === tr.albumAudioOf) : null;
      const subject = original || tr; // un-liking the album version removes the video you liked
      const was = likedSet.has(subject.id) || Boolean(original);
      const nextV = await bridge().vault.toggleLike(subject);
      setVault(nextV);
      if (!was && nextV.settings.autoCacheLikedWifi && tr.sourceType === 'STREAM' && !nextV.downloadedFiles[tr.id]) {
        void bridge().music.toggleOfflineDownload(tr).then(setVault).catch(() => {});
      }
    },
    [likedSet]
  );
  const dislike = useCallback(
    async (tr: Track) => {
      const was = dislikedSet.has(tr.id);
      setVault(await bridge().vault.toggleDislike(tr));
      if (!was) {
        setQueue((p) => p.filter((item, idx) => idx <= currentIndexRef.current || item.id !== tr.id));
        notify(`Hidden from Smart Queue: ${tr.title}`, 'Undo', () => void bridge().vault.toggleDislike(tr).then(setVault));
      } else notify(`${tr.title} is back`);
    },
    [dislikedSet, notify]
  );
  const download = useCallback(
    async (tr: Track) => {
      const was = dlSet.has(tr.id);
      nowMine(tr.id);
      try {
        setVault(await bridge().music.toggleOfflineDownload(tr));
        notify(was ? 'Removed the offline copy' : 'Saved for offline');
      } catch {
        notify(`Couldn’t save “${tr.title}”. Try again in a moment.`);
      }
    },
    [dlSet, notify]
  );
  /** A file of the song in the music folder: as it came, or as an MP3 for other players. */
  const saveFile = useCallback(
    async (tr: Track, mp3 = false) => {
      notify(mp3 ? 'Making an MP3…' : 'Saving the file…');
      try {
        if (mp3) {
          if (!vaultRef.current?.downloadedFiles?.[tr.id]) setVault(await bridge().music.toggleOfflineDownload(tr));
          await exportTrackAsId3Mp3(tr);
        } else await bridge().music.exportOriginal(tr);
        notify(`“${tr.title}” is in Downloads, in the Groove Music folder`);
      } catch {
        notify(`Couldn’t save “${tr.title}”. Try again in a moment.`);
      }
    },
    [notify]
  );
  const stopSavingRef = useRef(false);
  const stopSaving = useCallback(() => void (stopSavingRef.current = true), []);
  const bulkRef = useRef<(tracks: Track[]) => Promise<void>>(async () => {});
  const bulkDownload = useCallback(
    async (tracks: Track[]) => {
      const todo = tracks.filter((t) => t.sourceType === 'STREAM' && !dlSet.has(t.id));
      if (!todo.length) return notify('Everything here is already offline');
      stopSavingRef.current = false;
      let done = 0;
      const failed: string[] = [];
      let at = 0;
      const show = (title: string) => setBulkDl({ done, total: todo.length, currentTitle: title, finished: false });
      show(todo[0].title);
      // Two at a time: quick, and the song that's playing still gets its share.
      await Promise.all(
        [0, 1].map(async () => {
          while (at < todo.length && !stopSavingRef.current) {
            const t = todo[at++];
            show(t.title);
            nowMine(t.id);
            const v = await bridge().music.toggleOfflineDownload(t).catch(() => null);
            if (v) setVault(v);
            else failed.push(t.title);
            done++;
            show(t.title);
          }
        })
      );
      const saved = done - failed.length;
      setBulkDl({ done, total: todo.length, currentTitle: '', finished: true });
      setTimeout(() => setBulkDl(null), 2500);
      if (!failed.length) notify(`Saved ${saved} song${saved === 1 ? '' : 's'} for offline`);
      else notify(`Saved ${saved} of ${done}. ${failed.length} didn’t work.`, 'Try those again', () => void bulkRef.current(todo.filter((t) => failed.includes(t.title))));
    },
    [dlSet, notify]
  );
  bulkRef.current = bulkDownload;
  const radio = useCallback(
    async (tr: Track) => {
      const r = await bridge().music.getRadioNext(tr.id);
      const disliked = new Set((vaultRef.current?.dislikedTracks || []).map((d) => d.id));
      void play(tr, [tr, ...r.filter((x) => !disliked.has(x.id) && x.id !== tr.id)], 'USER', `Radio · ${tr.title}`);
      notify(`Smart radio from ${tr.title}`);
    },
    [notify, play]
  );
  const updateSettings = useCallback(async (patch: Partial<UserSettings>) => {
    setVault(await bridge().vault.updateSettings(patch));
  }, []);
  const updateFx = useCallback((nextFx: AudioFxSettings) => {
    dspRef.current.applySettings(nextFx, deckARef.current, deckBRef.current);
    baseRateRef.current = Math.max(0.5, Math.min(2, nextFx.playbackSpeed || 1));
    glideRef.current = null;
    setVault((v) => (v ? { ...v, settings: { ...v.settings, audioFx: nextFx } } : v));
    void bridge().vault.updateSettings({ audioFx: nextFx }).then(setVault);
  }, []);
  const addToPlaylist = useCallback(
    async (pid: string, tr: Track) => {
      setVault(await bridge().vault.addTrackToPlaylist(pid, tr));
      const pl = vaultRef.current?.playlists.find((p) => p.id === pid);
      // Edited together: everyone else gets it too.
      if (pl?.sourceProvider === 'shared' && pl.sourceId) void bridge().cloud.contributeSharedPlaylist(pl.sourceId, tr, '').catch(() => {});
      notify(`Added to ${pl?.name || 'the playlist'}`);
    },
    [notify]
  );
  /** Many songs at once. */
  const addAllToPlaylist = useCallback(
    async (pid: string, list: Track[]) => {
      setVault(await bridge().vault.addTracksToPlaylist(pid, list));
      notify(`Added ${list.length} song${list.length === 1 ? '' : 's'} to ${vaultRef.current?.playlists.find((p) => p.id === pid)?.name || 'the playlist'}`);
    },
    [notify]
  );
  /** Brings one playlist that follows something up to date (when it's opened). */
  const freshen = useCallback(async (pid: string) => {
    const v = vaultRef.current && (await refreshFollowed(vaultRef.current, pid));
    if (v) setVault(v);
  }, []);
  const createPlaylist = useCallback(async (name: string, description?: string, withTrack?: Track) => {
    const after = await bridge().vault.createPlaylist(name, description);
    const created = after.playlists.find((p) => p.name === name) || after.playlists[0];
    if (withTrack && created) setVault(await bridge().vault.addTrackToPlaylist(created.id, withTrack));
    else setVault(after);
    return created;
  }, []);
  /** A link others can add songs through; this playlist then takes in what they add. */
  const sharePlaylist = useCallback(
    async (pl: Playlist) => {
      const { shareUrl, shareCode } = await bridge().cloud.sharePlaylist(pl, vaultRef.current?.account.user?.username || 'Groove listener');
      if (!pl.sourceProvider) setVault(await bridge().vault.linkPlaylist(pl.id, 'shared', shareCode));
      try {
        await navigator.clipboard.writeText(shareUrl);
        notify('Link copied. Anyone who opens it can add songs.');
      } catch {
        notify(shareUrl);
      }
      return shareUrl;
    },
    [notify]
  );

  // ------------------------------------------------------------------ lyrics timing
  // Lyrics are timed to the album recording. Your own fix wins, then what other listeners agreed
  // on, then an automatic shift past a music video's non-music opening (from SponsorBlock).
  const lyricsTiming = useMemo((): { offsetMs: number; source: 'you' | 'community' | 'auto' | null } => {
    const t = currentTrack;
    if (!t || !lyrics?.syncedLines.length) return { offsetMs: 0, source: null };
    const mine = vault?.trackMemories?.[t.id]?.lyricsOffsetMs;
    if (typeof mine === 'number') return { offsetMs: mine, source: 'you' };
    if (communityLyricsOffset?.trackId === t.id) return { offsetMs: communityLyricsOffset.offsetMs, source: 'community' };
    if (!t.albumAudioOf) {
      const audioMs = durationMs || t.durationMs || 0;
      const lyricMs = lyrics.sourceDurationMs || 0;
      const extra = lyricMs && audioMs ? audioMs - lyricMs : null; // how much longer this audio is than the song
      const opening = sponsorSegments
        .filter((sg) => sg.startMs <= 3000 && (sg.category === 'music_offtopic' || sg.category === 'intro'))
        .sort((a, b) => a.startMs - b.startMs)[0];
      if (opening) {
        // "Non-music" is reliable on its own; a plain "intro" only counts when the lengths agree.
        const ok = opening.category === 'music_offtopic' ? extra === null || extra > 2500 : extra !== null && extra >= opening.endMs - 2500;
        if (ok) return { offsetMs: opening.endMs, source: 'auto' };
      }
    }
    return { offsetMs: 0, source: null };
  }, [currentTrack, lyrics, vault?.trackMemories, communityLyricsOffset, sponsorSegments, durationMs]);

  const lyricsShareTimer = useRef<ReturnType<typeof setTimeout> | null>(null);
  /** Saves your timing fix for the current song (null clears it) and shares it with other listeners. */
  const setLyricsOffset = useCallback(async (ms: number | null) => {
    const t = queueRef.current[currentIndexRef.current];
    const v = vaultRef.current;
    if (!t || !v) return;
    const clean = ms === null ? null : Math.max(-30_000, Math.min(60_000, Math.round(ms / 50) * 50));
    const prev = v.trackMemories?.[t.id] ?? { trackId: t.id, speed: 1, pitch: 1, eqPresetName: null, updatedAt: 0 };
    setVault(await bridge().vault.saveTrackMemory({ ...prev, trackId: t.id, lyricsOffsetMs: clean, updatedAt: Date.now() }));
    if (lyricsShareTimer.current) clearTimeout(lyricsShareTimer.current);
    lyricsShareTimer.current = setTimeout(() => void bridge().cloud.submitLyricsOffset(t.id, clean), 2000);
  }, []);

  // ------------------------------------------------------------------ AI DJ
  // A short spoken line as the next song starts, in this PC's own voice, with the music lowered.
  const aiOn = !!(vault?.account.token && vault.settings.aiEnabled !== false);
  const djOn = aiOn && !!vault?.settings.aiDjEnabled;
  const djLineRef = useRef<{ id: string; line: string } | null>(null);
  const djFetchingRef = useRef<string | null>(null);
  const djSpokenRef = useRef<string | null>(null);
  const speakOverMusic = useCallback((line: string) => {
    const synth = window.speechSynthesis;
    if (!synth) return;
    const u = new SpeechSynthesisUtterance(line);
    const voices = synth.getVoices();
    // The PC's own (offline) voices only.
    u.voice = voices.find((v) => v.localService && /^en[-_](IN|GB|US)/i.test(v.lang)) || voices.find((v) => v.localService && v.lang.startsWith('en')) || null;
    u.rate = 1.03;
    const restore = () => dspRef.current.setVolume(volumeRef.current);
    u.onstart = () => dspRef.current.setVolume(volumeRef.current * 0.25);
    u.onend = restore;
    u.onerror = restore;
    synth.cancel();
    synth.speak(u);
  }, []);
  useEffect(() => {
    if (!djOn || !currentTrack || durationMs <= 0 || durationMs - positionMs > 30_000) return;
    const next = queue[currentIndex + 1];
    if (!next || djLineRef.current?.id === next.id || djFetchingRef.current === next.id) return;
    djFetchingRef.current = next.id;
    void ai
      .dj(next, currentTrack)
      .then((r) => {
        djLineRef.current = { id: next.id, line: r.line };
      })
      .catch(() => {})
      .finally(() => {
        if (djFetchingRef.current === next.id) djFetchingRef.current = null;
      });
  }, [djOn, currentTrack, positionMs, durationMs, queue, currentIndex]);
  useEffect(() => {
    if (!djOn || !currentTrack) return;
    const ready = djLineRef.current;
    if (!ready || ready.id !== currentTrack.id || djSpokenRef.current === currentTrack.id) return;
    djSpokenRef.current = currentTrack.id;
    djLineRef.current = null;
    speakOverMusic(ready.line);
    // In a room you host, everyone hears the DJ.
    if (jamRef.current?.isHost) void jamAct('say', { text: ready.line });
  }, [djOn, currentTrack, jamAct, speakOverMusic]);

  // ------------------------------------------------------------------ lyrics
  const linesForTranslation = () =>
    lyrics ? (lyrics.syncedLines.length ? lyrics.syncedLines.map((l) => l.text) : (lyrics.plainText || '').split('\n').filter((l) => l.trim())) : [];
  const ensureTranslation = useCallback(async () => {
    if (translatedLines.length || romanizedLines.length) return;
    const lines = linesForTranslation();
    if (!lines.length) return;
    setTranslating(true);
    try {
      // Groove AI keeps the feel and romanizes Hindi, Urdu, Punjabi and Gujarati the way people type
      // them; Google's plain translation is the fallback.
      const v = vaultRef.current;
      const track = queueRef.current[currentIndexRef.current];
      let done = false;
      if (track && v?.account.token && v.settings.aiEnabled !== false) {
        try {
          const res = await ai.translate(track, lines, true);
          setTranslatedLines(res.translations.map((t, i) => t || lines[i]));
          setRomanizedLines((res.romanized || []).map((r, i) => r || lines[i]));
          done = true;
        } catch {
          /* fall back below */
        }
      }
      if (!done) {
        const res = await bridge().music.translateLyrics(lines, 'en');
        setTranslatedLines(res.translations);
        setRomanizedLines(res.romanized);
      }
    } catch {
      notify("Couldn't translate these lyrics");
    } finally {
      setTranslating(false);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [lyrics, notify, romanizedLines.length, translatedLines.length]);
  const toggleTranslation = useCallback(() => {
    setShowTranslation((s) => !s);
    void ensureTranslation();
  }, [ensureTranslation]);
  const toggleRomanization = useCallback(() => {
    setShowRomanization((s) => !s);
    void ensureTranslation();
  }, [ensureTranslation]);

  // ------------------------------------------------------------------ social
  speakRef.current = speakOverMusic;
  const createJam = useCallback(
    async (opts: { isPublic?: boolean; title?: string } = {}) => {
      const q = queueRef.current.filter((t) => t.sourceType === 'STREAM');
      const cur = queueRef.current[currentIndexRef.current];
      if (cur?.sourceType === 'LOCAL') throw new Error('Songs from files on this PC can’t play in a Jam. Start another song first.');
      jamMarkRef.current = '';
      const room = enterRoom(await jamOpen({ queue: q.slice(0, 150), currentId: cur?.id, currentIndex: 0, positionMs: Math.round(frame.positionMs), isPlaying, ...opts }));
      notify(opts.isPublic ? `Your public room ${room.roomCode} is live` : `Room ${room.roomCode} is live`);
      return room;
    },
    [enterRoom, isPlaying, notify]
  );
  const joinJam = useCallback(
    async (codeOrLink: string) => {
      const room = await jamDo(codeOrLink.trim().toUpperCase(), 'join');
      endMixRef.current();
      jamMarkRef.current = '';
      enterRoom(room);
      dspRef.current.attachDecks(deckARef.current!, deckBRef.current, vaultRef.current?.settings.audioFx || DEFAULT_FX);
      await dspRef.current.resumeContext();
    },
    [enterRoom]
  );
  const leaveJam = useCallback(() => {
    const room = jamRef.current;
    if (room) void jamDo(room.roomCode, 'leave').catch(() => {});
    roomOver('Left the room');
  }, [roomOver]);
  /** Puts a song in the room's queue: any song, from any menu. */
  const addToJam = useCallback(
    async (tr?: Track) => {
      const song = tr || queueRef.current[currentIndexRef.current];
      if (!song || !jamRef.current) return;
      if (await jamAct('add_track', { track: { ...song, artworkUrl: song.artworkUrl?.startsWith('https://') ? song.artworkUrl : null } })) notify(`Added to the room: ${song.title}`);
    },
    [jamAct, notify]
  );
  const pulse = useCallback((emoji: string) => jamAct('react', { emoji }), [jamAct]);
  /** A Blend with a friend, kept in the library. Made from a Blend they agreed to, it follows it every week. */
  const keepBlend = useCallback(
    async (b: { name: string; tracks: Track[]; blendId?: string }) => {
      const before = new Set((vaultRef.current?.playlists || []).map((p) => p.id));
      const after = await bridge().vault.saveQueueAsPlaylist(b.name, b.tracks);
      const made = after.playlists.find((p) => !before.has(p.id));
      const next = made && b.blendId ? await bridge().vault.linkPlaylist(made.id, 'blend', b.blendId) : after;
      setVault(next);
      notify(b.blendId ? 'In your library. It changes every week.' : 'Saved to your library');
      return made || null;
    },
    [notify]
  );

  return {
    // state
    vault,
    setVault,
    lyricsOffsetMs: lyricsTiming.offsetMs,
    lyricsOffsetSource: lyricsTiming.source,
    setLyricsOffset,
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
    maximized,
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
    // playback
    deckARef,
    deckBRef,
    handleTrackEnd,
    handleDeckError,
    queue,
    queueSources,
    currentIndex,
    currentTrack,
    isPlaying,
    isBuffering,
    positionMs,
    durationMs,
    volume,
    shuffleEnabled,
    repeatMode,
    automix,
    setAutomix,
    mixNote,
    outputDeviceName,
    dye,
    playingFrom,
    play,
    playAll,
    togglePlay,
    videoMode,
    setVideoMode,
    next,
    prev,
    seek,
    setVolume,
    toggleShuffle,
    cycleRepeat,
    playNext,
    addToQueue,
    removeFromQueue,
    moveInQueue,
    jumpTo,
    clearUpcoming,
    replaceUpcoming,
    refreshSmartQueue,
    aiOn,
    saveQueue,
    // lyrics
    lyrics,
    lyricsLoading,
    translatedLines,
    romanizedLines,
    showTranslation,
    showRomanization,
    translating,
    toggleTranslation,
    toggleRomanization,
    sponsorSegments,
    skippedNotice,
    // sleep
    sleepChoice,
    sleepRemainingMs: sleepChoice === 'end' ? Math.max(0, durationMs - positionMs) / baseRateRef.current : sleepRemainingMs,
    setSleep,
    // library
    like,
    dislike,
    download,
    bulkDownload,
    bulkDl,
    radio,
    updateSettings,
    updateFx,
    addToPlaylist,
    addAllToPlaylist,
    freshen,
    createPlaylist,
    sharePlaylist,
    // social
    jamRoom,
    jamAct,
    isJamHost,
    createJam,
    joinJam,
    leaveJam,
    addToJam,
    pulse,
    keepBlend,
    blendWith: blends.withFriend,
    carryOn,
    takeOver,
    notNow,
    saveFile,
    stopSaving,
  };
}

export type Engine = ReturnType<typeof useEngine>;
export const EngineContext = createContext<Engine | null>(null);
export function useEng(): Engine {
  const e = useContext(EngineContext);
  if (!e) throw new Error('EngineContext missing');
  return e;
}
