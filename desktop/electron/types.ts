export type SourceType = 'STREAM' | 'LOCAL';
export type SearchFilter = 'SONGS' | 'ALL' | 'ALBUMS' | 'ARTISTS' | 'PLAYLISTS';
export type RepeatMode = 'OFF' | 'ALL' | 'ONE';
export type AmbientSoundscape =
  | 'OFF'
  | 'VINYL_CRACKLE'
  | 'MIDNIGHT_RAIN'
  | 'TAPE_HISS'
  | 'BROWN_NOISE';
export type ReverbPreset = 'NONE' | 'SMALL_ROOM' | 'MEDIUM_HALL' | 'LARGE_HALL' | 'PLATE';
export type EqPresetId =
  | 'FLAT'
  | 'BASS_BOOST'
  | 'VOCAL_CLARITY'
  | 'ELECTRONIC'
  | 'ROCK'
  | 'LATE_NIGHT'
  | 'STUDIO'
  | 'CUSTOM';
export type StudioThemePack =
  | 'DYNAMIC_ALBUM'
  | 'OBSIDIAN_EMERALD'
  | 'ANALOG_GOLD'
  | 'CYBER_VIOLET'
  | 'MONOCHROME_INK';
export type AudioQualityPreference = 'HIGHEST_OPUS' | 'BALANCED_M4A' | 'DATA_SAVER';
export type LibrarySortOrder = 'RECENT' | 'TITLE' | 'ARTIST' | 'DURATION';

export interface StreamQualityInfo {
  codec: string;
  bitrateKbps: number;
  isLossless: boolean;
}

export interface Track {
  id: string;
  title: string;
  artist: string;
  artistId?: string | null;
  album?: string | null;
  albumId?: string | null;
  durationMs: number;
  artworkUrl?: string | null;
  sourceType: SourceType;
  localPath?: string | null;
  streamQuality: StreamQualityInfo;
  isLiked?: boolean;
  isDisliked?: boolean;
  dislikedAt?: number;
  isDownloaded?: boolean;
  addedAt: number;
  /** You corrected this file's title, artist or cover: a new scan leaves them alone. */
  edited?: boolean;
  /** Set when this is the album-audio version Groove played instead of a music video (that video's id). */
  albumAudioOf?: string | null;
  /** Set when this is the music video Groove is showing for a song (that song's id). */
  musicVideoOf?: string | null;
}

export interface TombstoneEntry {
  id: string;
  deletedAt: number;
}

export type MusicServiceKind = 'spotify' | 'youtube';

export interface Playlist {
  id: string;
  name: string;
  description?: string | null;
  artworkUrl?: string | null;
  collageArtworkUrls: string[];
  isLocal: boolean;
  isEditable: boolean;
  browseId?: string | null;
  tracks: Track[];
  createdAt: number;
  updatedAt: number;
  /** 'blend' and 'shared' playlists follow a Blend or a playlist edited together (sourceId is its id). */
  sourceProvider?: MusicServiceKind | 'link' | 'blend' | 'shared' | null;
  sourceId?: string | null;
  sourceUrl?: string | null;
  lastSyncedAt?: number;
  removedTrackIds?: TombstoneEntry[];
}

/** What an import found, and what it couldn't. */
export interface ImportedPlaylist extends Playlist {
  unmatched?: string[];
  total?: number;
  note?: string;
}

export interface ConnectedServiceStatus {
  service: MusicServiceKind;
  isConnected: boolean;
  accountName: string | null;
  isAvailable: boolean;
  hasCustomClientId?: boolean;
  authMethod?: 'oauth' | 'browser' | null;
}

export interface ConnectedAccountsStatus {
  spotify: ConnectedServiceStatus;
  youtube: ConnectedServiceStatus;
}

export interface ImportableAccountPlaylist {
  service: MusicServiceKind;
  id: string;
  name: string;
  trackCount: number;
  artworkUrl?: string | null;
  owner?: string | null;
  isLikedSongs: boolean;
  alreadyImported: boolean;
}

export interface AccountImportProgress {
  service: MusicServiceKind;
  playlistIndex: number;
  playlistCount: number;
  currentName: string;
  songsDone: number;
  songsTotal: number;
}

export interface AccountImportResult {
  name: string;
  playlistId: string | null;
  matched: number;
  total: number;
  unmatched: string[];
  error?: string | null;
}

export interface AccountCredentialState {
  spotify?: {
    accessToken: string;
    refreshToken?: string | null;
    expiresAt: number;
    clientId?: string | null;
    displayName?: string | null;
  } | null;
  customSpotifyClientId?: string | null;
  youtube?: {
    cookie?: string | null;
    accessToken?: string | null;
    refreshToken?: string | null;
    expiresAt?: number;
    displayName?: string | null;
    authMethod?: 'oauth' | 'browser';
  } | null;
}

export interface SearchHistoryRecord {
  query: string;
  searchedAt: number;
}

export interface PlayHistoryRecord {
  playSessionId: string;
  trackId: string;
  title: string;
  artist: string;
  album?: string | null;
  artworkUrl?: string | null;
  durationMs: number;
  sourceType: SourceType;
  playedAt: number;
  durationPlayedMs: number;
}

export interface TrackMemory {
  trackId: string;
  speed: number;
  pitch: number;
  eqPresetName?: string | null;
  /** Your lyrics timing fix for this song, in ms (positive = lyrics later). null/absent = none. */
  lyricsOffsetMs?: number | null;
  updatedAt: number;
}

export interface MorningAlarmConfig {
  enabled: boolean;
  hour: number;
  minute: number;
}

export interface AudioFxSettings {
  eqEnabled: boolean;
  fiveBandMode: boolean;
  eqPreset: EqPresetId;
  tenBandEq: number[]; // 31, 62, 125, 250, 500, 1k, 2k, 4k, 8k, 16k (-12..+12 dB)
  bassBoostPercent: number; // 0..100
  playbackSpeed: number; // 0.5..2.0
  playbackPitch: number; // 0.75..1.5
  reverbPreset: ReverbPreset;
  loudnessNormalize: boolean;
  vocalReduceEnabled: boolean;
  spatialOrbitEnabled: boolean;
  spatialOrbitRateHz: number; // 0.05..0.6
  stereoWidth: number; // 0.5..1.8
  ambientSoundscape: AmbientSoundscape;
  ambientVolume: number; // 0..1
  matchedHeadphoneName?: string | null;
}

export interface UserSettings {
  sponsorBlockEnabled: boolean;
  autoRadioEnabled: boolean;
  smartQueueEnabled: boolean;
  skipSilenceEnabled: boolean;
  gaplessEnabled: boolean;
  liveVisualizerEnabled: boolean;
  perTrackMemoryEnabled: boolean;
  /** Play a song's album audio instead of its music video when YouTube Music has it. */
  preferAlbumAudio?: boolean;
  /** The server address last read from the website's config file. */
  serverUrl?: string;
  /** Music video picture height: 360 (default) or 720. */
  videoQuality?: number;
  /** Groove AI features (song meanings, describe-it playlists, DJ…). */
  aiEnabled?: boolean;
  /** The AI DJ speaks between songs. */
  aiDjEnabled?: boolean;
  incognitoModeEnabled: boolean;
  vinylModePreferred: boolean;
  autoCacheLikedWifi: boolean;
  autoCacheRepeatWifi: boolean;
  /** Keep the songs you play most on this device, up to this many megabytes (0 = off). */
  smartOfflineMb?: number;
  /** Phone: songs flow into each other on the beat. (Windows keeps this for itself.) */
  djMix?: boolean;
  /** Music videos only on Wi-Fi (Android). */
  videoWifiOnly?: boolean;
  /** Two-letter country for Home, charts and search. Empty: YouTube decides. */
  region?: string;
  /** 0..1, remembered on this device. */
  volume?: number;
  /** Show what's playing on Discord (Windows). */
  discordPresence?: boolean;
  qualityPreference: AudioQualityPreference;
  crossfadeSeconds: number; // 0..12
  sleepFadeSeconds: number; // 0..60
  themePack: StudioThemePack;
  morningAlarm?: MorningAlarmConfig;
  deviceEqProfiles: Record<string, EqPresetId>;
  scannedFolders: string[];
  minimizeToTray: boolean;
  dismissedAuthPrompt?: boolean;
  audioFx: AudioFxSettings;
}

/** An album kept in the library (its songs are fetched when it's opened). */
export interface SavedAlbum {
  id: string;
  title: string;
  artist: string;
  artworkUrl?: string | null;
  year?: string | null;
  addedAt: number;
}

/** A folder of playlists. */
export interface LibraryFolder {
  id: string;
  name: string;
  playlistIds: string[];
  updatedAt: number;
}

export interface CloudUser {
  id: string;
  email: string;
  emailVerified?: boolean;
  /** An admin address that still has to be confirmed before the admin page opens. */
  adminPending?: boolean;
  username: string;
  avatarIndex: number;
  avatarColorArgb: number;
  isAdmin?: boolean;
}

export interface CloudAccountState {
  token: string | null;
  user: CloudUser | null;
  lastSyncedAt: number;
  deviceId: string;
  /** Why the sign-in screen is showing, when Groove signed someone out by itself. */
  signedOutBecause?: string | null;
}

export interface PendingActivityEvent {
  eventId: string;
  type: string;
  targetId?: string | null;
  targetTitle?: string | null;
  targetSubtitle?: string | null;
  numericValue: number;
  metadata: Record<string, string>;
  timestamp: number;
}

export interface PlaybackSnapshot {
  currentTrack: Track | null;
  currentIndex: number;
  queue: Track[];
  positionMs: number;
  isPlaying: boolean;
  shuffleEnabled: boolean;
  repeatMode: RepeatMode;
  updatedAt: number;
}

export interface SavedCloudAccount {
  id: string;
  email: string;
  username: string;
  avatarIndex: number;
  avatarColorArgb: number;
  isAdmin?: boolean;
  lastUsedAt: number;
  token?: string | null;
}

export interface AdminBroadcastMessage {
  id: string;
  title: string;
  body: string;
  severity: 'info' | 'feature' | 'warning' | 'urgent' | string;
  type?: string;
  dismissible?: boolean;
  targetUserId?: string | null;
  targetEmail?: string | null;
  targetPlatform?: string;
  targetLabel?: string;
  isDirect?: boolean;
  active?: boolean;
  createdAt: number;
  updatedAt?: number;
  expiresAt?: number | null;
  dismissCount?: number;
  createdBy?: string;
  createdByEmail?: string;
}

export interface VaultState {
  account: CloudAccountState;
  savedAccounts?: SavedCloudAccount[];
  lastLibraryOwnerId?: string | null;
  playlists: Playlist[];
  deletedPlaylistIds: { id: string; deletedAt: number }[];
  likedTracks: Track[];
  unlikedTrackIds: { id: string; deletedAt: number }[];
  dislikedTracks: Track[];
  undislikedTrackIds: { id: string; deletedAt: number }[];
  downloadedTracks: Track[];
  downloadedFiles: Record<string, string>; // trackId -> internal playable file path
  localTracks: Track[];
  recentSearches: SearchHistoryRecord[];
  listeningHistory: PlayHistoryRecord[];
  trackMemories: Record<string, TrackMemory>;
  playbackSnapshot: PlaybackSnapshot | null;
  lyricsCache: Record<string, LyricsData>;
  settings: UserSettings;
  pendingOutbox: PendingActivityEvent[];
  activeMessages?: AdminBroadcastMessage[];
  dismissedMessageIds?: string[];
  migratedDarkDefaultV1?: boolean;
  migratedFlatSoundV1?: boolean;
  themeUserChosen?: boolean;
  accounts?: AccountCredentialState;
  vaultUpdatedAt: number;
  /** When settings were last changed by hand, on any device: the newest set wins. */
  settingsUpdatedAt?: number;
  profileUpdatedAt?: number;
  searchesClearedAt?: number;
  removedSearches?: TombstoneEntry[];
  forgottenMemories?: TombstoneEntry[];
  savedAlbums?: SavedAlbum[];
  unsavedAlbumIds?: TombstoneEntry[];
  folders?: LibraryFolder[];
  deletedFolderIds?: TombstoneEntry[];
  /** What the server and this PC last agreed on, so a start doesn't fetch the whole library again. */
  syncMark?: { userId: string; updatedAt: number; hash: string } | null;
}

export interface BrowseCategory {
  id: string;
  title: string;
  browseId: string;
  params?: string | null;
  accentColor: string;
}

export interface HomeShelfItem {
  kind: 'track' | 'playlist' | 'album' | 'artist' | 'category';
  id: string;
  title: string;
  subtitle: string;
  artworkUrl?: string | null;
  browseId?: string | null;
  params?: string | null;
  track?: Track;
}

export interface HomeShelf {
  id: string;
  title: string;
  items: HomeShelfItem[];
}

export interface ArtistDetail {
  id: string;
  browseId: string;
  name: string;
  subscriberCount?: string | null;
  description?: string | null;
  artworkUrl?: string | null;
  topTracks: Track[];
  albums: HomeShelfItem[];
}

export interface CategoryDetail {
  title: string;
  browseId: string;
  shelves: HomeShelf[];
}

export interface SearchResultBundle {
  topResult?: HomeShelfItem | null;
  songs: Track[];
  albums: HomeShelfItem[];
  artists: HomeShelfItem[];
  playlists: HomeShelfItem[];
}

export interface LyricLine {
  timeMs: number;
  text: string;
}

export interface LyricsData {
  trackId: string;
  syncedLines: LyricLine[];
  plainText?: string | null;
  isInstrumental: boolean;
  source?: string | null;
  /** Length of the recording the lyrics were timed to (LRCLIB's duration), for spotting intros. */
  sourceDurationMs?: number | null;
}

export interface TranslateResult {
  translations: string[];
  romanized: string[];
}

export interface SponsorSegment {
  startMs: number;
  endMs: number;
  category: string;
}

/** A song in a Jam's queue. */
export interface JamTrack extends Track {
  key: string;
  votes: number;
  voted: boolean;
  /** You added it. */
  mine: boolean;
  addedBy?: string;
}
export interface JamPulse {
  id: string;
  emoji: string;
  text?: string;
  /** The AI DJ said it. */
  dj?: boolean;
  from: string;
  userId?: string;
  at: number;
}
export interface JamRoomState {
  roomCode: string;
  hostUserId: string;
  hostName: string;
  isHost: boolean;
  isPlaying: boolean;
  currentIndex: number;
  currentKey: string | null;
  /** Where the song was at `stateAt`, on the server's clock. */
  positionMs: number;
  stateAt: number;
  /** How fast the host is playing (1 is normal). */
  rate?: number;
  serverNow: number;
  effectivePositionMs: number;
  queueRev: number;
  queue: JamTrack[];
  participants: { userId: string; name: string; joinedAt: number; isHost?: boolean }[];
  pulses?: JamPulse[];
  latestPulse?: JamPulse | null;
  /** A "finish the line" quiz running in the room (answers stay on the server). */
  game?: JamGame | null;
  isPublic?: boolean;
  title?: string | null;
}

export interface PublicJamRoom {
  roomCode: string;
  title: string;
  hostName: string;
  listeners: number;
  isPlaying: boolean;
  nowPlaying: { title: string; artist: string; artworkUrl?: string | null } | null;
}

export interface PublicPlaylistSummary {
  publicId: string;
  playlistId: string;
  name: string;
  description: string | null;
  ownerName: string;
  artworkUrl: string | null;
  previewArt: string[];
  trackCount: number;
  steals: number;
  /** Playlist battles won. */
  trophies?: number;
  /** How many public playlists were built from this one. */
  remixes?: number;
  /** Set when this playlist was built mostly from another public one. */
  remixOf?: { publicId: string; name: string; ownerName: string } | null;
  updatedAt: number;
}

export interface PublicPlaylist extends PublicPlaylistSummary {
  tracks: Track[];
  isMine?: boolean;
  /** Public playlists built from this one. */
  remixList?: PublicPlaylistSummary[];
}

export interface JamQuizQuestion {
  title: string;
  artist: string;
  start: string;
  options: string[];
}

export interface JamGame {
  id: string;
  kind: 'finish_the_line';
  questions: JamQuizQuestion[];
  startedAt: number;
  scores: Record<string, { name: string; points: number; answered: number[] }>;
}

export interface JamAnswerResult {
  room: JamRoomState;
  correct: boolean;
  answer: number;
}

export interface SonicBlendResult {
  blendName: string;
  friendUsername: string;
  matchPercent: number;
  sharedArtists: string[];
  tracks: Track[];
  savedPlaylistId?: string;
}

export interface SharedPlaylistData {
  shareCode: string;
  name: string;
  description?: string | null;
  ownerName: string;
  collaborative: boolean;
  contributors: string[];
  artworkUrl?: string | null;
  tracks: Track[];
}

export interface WrappedStats {
  totalPlays: number;
  totalListeningMs: number;
  totalListeningMinutes: number;
  topArtists: { artist: string; plays: number; listeningMs: number }[];
  topTracks: {
    trackId: string;
    title: string;
    artist: string;
    artworkUrl?: string | null;
    durationMs?: number;
    plays: number;
    listeningMs: number;
  }[];
  /** Only when one year was asked for; times are in milliseconds, in the listener's own time zone. */
  year?: number;
  artistCount?: number;
  byMonth?: number[];
  byHour?: number[];
  daysListened?: number;
  longestStreak?: number;
  bestDay?: { day: number; listeningMs: number } | null;
}

export interface AppUpdateInfo {
  platform?: 'windows' | 'android';
  latestVersionCode: number;
  latestVersionName: string;
  websiteUrl: string;
  directApkUrl: string;
  directInstallerUrl?: string;
  portableUrl?: string | null;
  sha256?: string;
  releaseNotes: string;
  mandatory: boolean;
  updateRequired?: boolean;
  installedVersionCode?: number;
}

export interface DownloadProgressEvent {
  done: number;
  total: number;
  currentTitle: string;
  finished: boolean;
}

export interface AdminNowPlaying {
  trackId: string;
  title: string;
  artist: string;
  durationMs: number;
  isPlaying: boolean;
  updatedAt: number;
}

export interface AdminUserSummary {
  id: string;
  email: string;
  username: string;
  avatarIndex: number;
  avatarColorArgb: number;
  authProvider: 'google' | 'email' | string;
  isAdmin: boolean;
  createdAt: number;
  lastLoginAt: number;
  lastSeenAt: number;
  isOnline: boolean;
  lastPlatform?: string | null;
  lastVersionName?: string | null;
  nowPlaying?: AdminNowPlaying | null;
  playlistCount: number;
  playlistNames: string[];
  likedCount: number;
  libraryTrackCount: number;
  totalPlays: number;
  totalListeningMs: number;
  lastPlayedAt: number;
  searchCount: number;
  eventCount: number;
  lastEventAt: number;
  deviceCount: number;
  vaultUpdatedAt: number;
  aiToday?: number;
  aiTotal?: number;
}

export interface AdminOverviewResponse {
  summary: {
    totalUsers: number;
    onlineNowCount: number;
    totalPlaylists: number;
    totalLikedTracks: number;
    totalPlays: number;
    totalListeningMs: number;
    totalSearches: number;
    totalEvents: number;
    generatedAt: number;
  };
  users: AdminUserSummary[];
  messages?: AdminBroadcastMessage[];
}

export interface AdminTrackItem {
  id: string;
  title: string;
  artist: string;
  album?: string | null;
  artworkUrl?: string | null;
  durationMs: number;
}

export interface AdminPlaylistItem {
  id: string;
  name: string;
  trackCount: number;
  updatedAt: number;
  tracks: AdminTrackItem[];
}

export interface AdminUserDetailResponse {
  generatedAt: number;
  user: AdminUserSummary;
  stats: {
    playlistCount: number;
    likedCount: number;
    totalPlays: number;
    totalListeningMs: number;
    searchCount: number;
    eventCount: number;
  };
  playlists: AdminPlaylistItem[];
  likedTracks: AdminTrackItem[];
  searches: { query: string; searchedAt: number }[];
  playHistory: {
    trackId: string;
    title: string;
    artist: string;
    album?: string | null;
    durationPlayedMs: number;
    durationMs: number;
    sourceType?: string | null;
    playedAt: number;
  }[];
  topArtists: { artist: string; plays: number; listeningMs: number }[];
  recentActivity: {
    type: string;
    targetTitle?: string | null;
    targetSubtitle?: string | null;
    numericValue: number;
    timestamp: number;
  }[];
  eventBreakdown: { type: string; count: number; lastAt: number }[];
  ai?: { today: number; total: number; dailyLimit: number; unlimited: boolean; byDay: { day: string; count: number }[] };
  aiLog?: { task: string; summary: string; cached: boolean; ok: boolean; error?: string; at: number }[];
  aiChat?: { role: 'user' | 'assistant'; text: string; songs: { title: string; artist: string }[]; playlist: { name: string; songCount: number } | null; createdAt: number }[];
  publicPlaylists?: { publicId: string; playlistId: string; name: string; trackCount: number; steals: number }[];
  stolenPlaylists?: { publicId: string; name: string; at: number }[];
  friends?: { id: string; username: string; since: number }[];
  pendingFriendRequests?: number;
  conversations?: { with: { id: string; username: string }; messages: { mine: boolean; kind: string; text: string; createdAt: number }[] }[];
  reports?: { against: AdminReport[]; filed: AdminReport[] };
}

export interface AdminReport {
  id: string;
  reporter: string;
  target: string;
  reason: string;
  status: string;
  createdAt: number;
}
