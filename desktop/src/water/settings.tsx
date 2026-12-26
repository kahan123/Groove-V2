import React, { useEffect, useMemo, useRef, useState } from 'react';
import pkg from '../../package.json';
import type { AccountImportProgress, AccountImportResult, AppUpdateInfo, AudioQualityPreference, ImportableAccountPlaylist, Playlist, StudioThemePack } from '../../electron/types';
import { social, socialError, useMyProfileCache, type Privacy } from '../engine/social';
import { bridge, themeOf, useEng } from '../engine/useEngine';
import { Icon } from '../ui/icons';
import { Art, Avatar, Confirm, cx, Empty, fmtBytes, Modal, relTime, SwitchRow, TextArea, songCount } from '../ui/kit';
import { useNav, type Route } from '../ui/nav';
import { markNewAccount, useTour } from './tour';
import { Title } from './pages';
import { Btn, Field, PlayDrop, Progress, Segmented, Slider, Spinner } from './parts';
import { Card } from './card';
import { CoverCard } from './rows';
import { setPlain, stage, standing, usePlain, useScene } from './world';

/** Inside the Android app, some settings are the phone's own. */
const phone = 'GrooveNative' in window;
const SITE = 'https://groove-studio-app.vercel.app/#download';
/** One group of settings, on a card. */
function Group({ title, children }: { title?: string; children: React.ReactNode }) {
  return (
    <section className="mb-6 break-inside-avoid">
      {title && <h2 className="hk m-0 mb-2.5 text-[20px]">{title}</h2>}
      <Card level="58px" className="group px-4 py-1">
        {children}
      </Card>
    </section>
  );
}
/** A line that does something. */
function Act({ label, value, onClick, danger }: { label: string; value?: string; onClick: () => void; danger?: boolean }) {
  return (
    <button onClick={onClick} className="line flex w-full items-center gap-4 py-3.5 text-left" style={{ color: danger ? 'var(--alert)' : undefined }}>
      <span className="flex-1 text-[16.5px] font-semibold">{label}</span>
      {value && <span className="text-[14.5px] tnum ink2">{value}</span>}
      <Icon name="chevronRight" size={17} className="ink3" />
    </button>
  );
}
const REGIONS: [string, string][] = [['', 'Wherever I am'], ['IN', 'India'], ['PK', 'Pakistan'], ['BD', 'Bangladesh'], ['NP', 'Nepal'], ['LK', 'Sri Lanka'], ['AE', 'United Arab Emirates'], ['SA', 'Saudi Arabia'], ['GB', 'United Kingdom'], ['US', 'United States'], ['CA', 'Canada'], ['AU', 'Australia'], ['NZ', 'New Zealand'], ['SG', 'Singapore'], ['MY', 'Malaysia'], ['ID', 'Indonesia'], ['PH', 'Philippines'], ['JP', 'Japan'], ['KR', 'South Korea'], ['DE', 'Germany'], ['FR', 'France'], ['ES', 'Spain'], ['IT', 'Italy'], ['NL', 'Netherlands'], ['SE', 'Sweden'], ['TR', 'Türkiye'], ['BR', 'Brazil'], ['MX', 'Mexico'], ['NG', 'Nigeria'], ['ZA', 'South Africa'], ['KE', 'Kenya'], ['EG', 'Egypt']];
const QUALITY: { v: AudioQualityPreference; t: string; n: string }[] = [
  { v: 'HIGHEST_OPUS', t: 'Best', n: 'The best each song comes in' },
  { v: 'BALANCED_M4A', t: 'Balanced', n: 'Sounds great, uses less data' },
  { v: 'DATA_SAVER', t: 'Light', n: 'For slow or costly internet' },
];

export function PrivacyChoices() {
  const mine = useMyProfileCache();
  const e = useEng();
  const [p, setP] = useState<Privacy | null>(mine?.privacy || null);
  useEffect(() => {
    if (mine?.privacy) setP(mine.privacy);
  }, [mine?.privacy]);
  useEffect(() => {
    social.myProfile().then((r) => r.privacy && setP(r.privacy)).catch(() => {});
  }, []);
  if (!p) return null;
  const save = async (patch: Partial<Privacy>) => {
    const old = p;
    const next = { ...p, ...patch };
    setP(next);
    await social.saveProfile({ privacy: next }).catch((err) => (setP(old), e.notify(socialError(err))));
  };
  return (
    <>
      <div className="line py-3">
      <p className="m-0 mb-2.5 text-[16.5px] font-semibold">Who can find you</p>
      <Segmented<Privacy['discoverable']> value={p.discoverable} onChange={(v) => void save({ discoverable: v })} options={[{ value: 'everyone', label: 'Everyone' }, { value: 'friends_of_friends', label: 'Friends’ friends' }, { value: 'nobody', label: 'No one' }]} />
      </div>
      <SwitchRow title="Friends see what you’re playing" checked={p.showNowPlaying} onChange={(v) => void save({ showNowPlaying: v })} />
      <SwitchRow title="People who aren’t friends can write to you" note="Their first message waits under Requests until you answer" checked={p.messageRequests !== false} onChange={(v) => void save({ messageRequests: v })} />
      <SwitchRow title="Friends see how much you listen" note="Hours, plays, recent songs and top artists" checked={p.showListening} onChange={(v) => void save({ showListening: v })} />
    </>
  );
}

export function SettingsPage() {
  const e = useEng();
  const nav = useNav();
  const tour = useTour();
  const s = e.vault!.settings;
  const set = (patch: Partial<typeof s>) => void e.updateSettings(patch);
  const [fade, setFade] = useState(s.crossfadeSeconds);
  const [cache, setCache] = useState<{ cacheBytes: number; downloadsBytes: number } | null>(null);
  const [sure, setSure] = useState(false);
  const [checking, setChecking] = useState(false);
  const [update, setUpdate] = useState<AppUpdateInfo | null>(null);
  const [fresh, setFresh] = useState(false);
  const [where, setWhere] = useState(false);
  const [discord, setDiscord] = useState(false);
  useEffect(() => {
    if (!phone) void bridge().discord.available().then(setDiscord).catch(() => {});
    bridge().music.getCacheStats().then(setCache).catch(() => {});
  }, []);
  const theme = themeOf(s.themePack);
  const plain = usePlain();
  const q = QUALITY.find((x) => x.v === s.qualityPreference) || QUALITY[0];
  return (
    <div className="mx-auto max-w-[1180px]">
      <Title>Settings</Title>
      <div className="gap-x-6 lg:columns-2">
          <Group title="Look">
          <div className="line flex items-center justify-between gap-5 py-3">
            <span className="text-[16.5px] font-semibold">Theme</span>
            <Segmented value={theme} onChange={(v) => void bridge().vault.updateSettings({ themePack: (v === 'dark' ? 'MONOCHROME_INK' : 'DYNAMIC_ALBUM') as StudioThemePack }).then(e.setVault)} options={[{ value: 'dark', label: 'Night' }, { value: 'light', label: 'Daylight' }]} />
          </div>
          <SwitchRow title="Moving water" note={phone ? 'Off shows the covers as still pictures. Easier on older phones and on the battery.' : 'Off shows the covers as still pictures. Easier on older computers.'} checked={!plain} onChange={(v) => setPlain(!v)} />
          </Group>
          <Group title="Playing">
          <div className="line flex flex-wrap items-center justify-between gap-x-5 gap-y-2.5 py-3">
            <span>
              <span className="block text-[16.5px] font-semibold">Quality</span>
              <span className="text-[14.5px] ink2">{q.n}</span>
            </span>
            <Segmented value={q.v} onChange={(v) => set({ qualityPreference: v })} options={QUALITY.map((x) => ({ value: x.v, label: x.t }))} />
          </div>
          <SwitchRow title="Mix songs like a DJ" note={phone ? 'Each song flows into the next on the beat. Uses a little more battery.' : 'Each song flows into the next on the beat. Albums stay as they are.'} checked={e.automix} onChange={e.setAutomix} />
          <div className="line py-3">
            <p className="m-0 mb-1.5 flex items-baseline text-[16.5px]">
              <span className="flex-1 font-semibold">Fade between songs</span>
              <span className="text-[14.5px] tnum ink2">{fade < 0.5 ? 'Off' : `${Math.round(fade)} seconds`}</span>
            </p>
            <Slider value={fade} min={0} max={12} step={1} onChange={setFade} onCommit={(v) => set({ crossfadeSeconds: Math.round(v) })} label="Fade between songs" />
          </div>
          <SwitchRow title="Keep the music going" note="When your queue runs out, similar songs follow" checked={s.autoRadioEnabled} onChange={(v) => set({ autoRadioEnabled: v })} />
          <SwitchRow title="Mix in similar artists" note="The songs that follow aren’t only by the artist you started with" checked={s.smartQueueEnabled} onChange={(v) => set({ smartQueueEnabled: v })} />
          <SwitchRow title="Album version over music video" note="Keeps the words in time and skips long intros" checked={s.preferAlbumAudio !== false} onChange={(v) => set({ preferAlbumAudio: v })} />
          <SwitchRow title="Skip talking and sponsors" checked={s.sponsorBlockEnabled} onChange={(v) => set({ sponsorBlockEnabled: v })} />
          <SwitchRow title="Skip silence" checked={s.skipSilenceEnabled} onChange={(v) => set({ skipSilenceEnabled: v })} />
          <SwitchRow title="Remember the speed I set for a song" checked={s.perTrackMemoryEnabled} onChange={(v) => set({ perTrackMemoryEnabled: v })} />
          <SwitchRow title="Sharper music videos" note="Uses more data" checked={s.videoQuality === 720} onChange={(v) => set({ videoQuality: v ? 720 : 360 })} />
          {phone && <SwitchRow title="Music videos only on Wi-Fi" note="On mobile data you see the cover instead" checked={!!s.videoWifiOnly} onChange={(v) => set({ videoWifiOnly: v })} />}
          <Act label="Country for Home and charts" value={REGIONS.find(([c]) => c === (s.region || ''))?.[1] || s.region} onClick={() => setWhere(true)} />
          </Group>
          <Group title="Without internet">
          <SwitchRow title="Save liked songs on this device" checked={s.autoCacheLikedWifi} onChange={(v) => set({ autoCacheLikedWifi: v })} />
          <div className="line py-3">
            <p className="m-0 text-[16.5px] font-semibold">Keep the songs I play most</p>
            <p className="m-0 mb-2.5 text-[14.5px] ink2">Chosen for you and swapped as your taste changes{phone ? ', over Wi-Fi only' : ''}. What you save yourself always stays.</p>
            <Segmented value={String(s.smartOfflineMb || 0)} onChange={(v) => set({ smartOfflineMb: Number(v) })} options={[{ value: '0', label: 'Off' }, { value: '500', label: '100 songs' }, { value: '1500', label: '350 songs' }, { value: '4000', label: '900 songs' }]} />
          </div>
          {discord && <SwitchRow title="Show what I’m playing on Discord" checked={!!s.discordPresence} onChange={(v) => set({ discordPresence: v })} />}
          {!phone && <SwitchRow title="Keep playing when I close the window" checked={s.minimizeToTray} onChange={(v) => set({ minimizeToTray: v })} />}
          </Group>
          <Group title="Groove AI">
          <SwitchRow title="Groove AI" note="Chat, playlists from a sentence, what songs mean, your week. It uses your plays, likes and playlists." checked={s.aiEnabled !== false} onChange={(v) => set({ aiEnabled: v })} />
          {s.aiEnabled !== false && <SwitchRow title="A voice between songs" note="Says a line as each song starts, with the music turned down" checked={!!s.aiDjEnabled} onChange={(v) => set({ aiDjEnabled: v })} />}
          </Group>
          <Group title="Privacy">
          <SwitchRow title="Private session" note="Nothing you play is saved or shown to friends" checked={s.incognitoModeEnabled} onChange={(v) => set({ incognitoModeEnabled: v })} />
          <PrivacyChoices />
          </Group>
          <Group title="Your data">
          <Act label="Disliked songs" value={String(e.vault!.dislikedTracks.length)} onClick={() => nav.go({ name: 'disliked' })} />
          <Act label="Forget my searches" onClick={async () => (e.setVault(await bridge().vault.clearRecentSearches()), e.notify('Searches forgotten'))} />
          <Act label="Clear the song cache" value={cache ? fmtBytes(cache.cacheBytes) : ''} onClick={() => setSure(true)} />
          <Act label="Save a backup" onClick={async () => (await bridge().backup.exportJson()) && e.notify('Backup saved')} />
          <Act
            label="Restore a backup"
            onClick={async () => {
              const r = await bridge().backup.importJson();
              if (r) e.setVault(r.vault), e.notify(`Brought back ${r.restoredPlaylists} playlists and ${r.restoredLiked} liked songs`);
            }}
          />
          </Group>
          <Group title={`Groove ${pkg.version}`}>
          <Act
            label={checking ? 'Looking for an update' : fresh ? 'You have the newest version' : 'Check for an update'}
            onClick={async () => {
              if (checking) return;
              setChecking(true);
              setFresh(false);
              try {
                const info = await bridge().cloud.checkVersion();
                if (info.updateRequired || (info.installedVersionCode ?? 0) < info.latestVersionCode) setUpdate(info);
                else setFresh(true);
              } catch {
                e.notify('Couldn’t check. Are you online?');
              } finally {
                setChecking(false);
              }
            }}
          />
          <Act label={phone ? 'What your fingers can do' : 'Keys and shortcuts'} onClick={() => void dispatchEvent(new CustomEvent('groove:route', { detail: 'shortcuts' }))} />
          {tour?.showWhatsNew && <Act label="See what’s new" onClick={tour.showWhatsNew} />}
          {tour && <Act label="Show me around" onClick={tour.startTour} />}
          </Group>
      </div>
      <Confirm open={sure} title="Clear the song cache?" body="Songs load again when you next play them. Anything you saved on this device stays." confirm="Clear it" onConfirm={async () => (setCache(await bridge().music.clearCache()), e.notify('Cleared'))} onClose={() => setSure(false)} />
      {update && <UpdateDialog info={update} onClose={() => setUpdate(null)} />}
      <Modal open={where} onClose={() => setWhere(false)} title="Country" width={420}>
        {REGIONS.map(([c, label]) => (
          <button
            key={c}
            role="radio"
            aria-checked={(s.region || '') === c}
            className="line flex w-full items-center gap-3 py-3 text-left text-[16.5px]"
            onClick={async () => {
              setWhere(false);
              await e.updateSettings({ region: c });
              void e.loadHome();
            }}
          >
            <span className="flex-1 font-semibold">{label}</span>
            {(s.region || '') === c && <Icon name="check" size={18} />}
          </button>
        ))}
      </Modal>
    </div>
  );
}

/** You: opened from More. */
export function AccountPanel() {
  const e = useEng();
  const nav = useNav();
  const v = e.vault;
  const user = v?.account.user;
  const [sure, setSure] = useState<'out' | 'delete' | null>(null);
  const [busy, setBusy] = useState(false);
  if (!v || !user) return null;
  const go = (r: Route) => (nav.setAccountOpen(false), nav.go(r));
  const others = (v.savedAccounts || []).filter((a) => a.id !== user.id);
  return (
    <>
      <Modal open={nav.accountOpen} onClose={() => nav.setAccountOpen(false)} title={user.username} width={560}>
        <p className="m-0 -mt-1 mb-3 text-[15px] ink2">
          {user.email && `${user.email}. `}
          {v.account.lastSyncedAt ? `Synced ${relTime(v.account.lastSyncedAt)}.` : 'Not synced yet.'}{' '}
          <button
            className="font-semibold text-[var(--ink)] underline underline-offset-4"
            disabled={busy}
            onClick={async () => {
              setBusy(true);
              await bridge().cloud.syncNow().then((n) => (e.setVault(n), e.notify('Everything’s up to date'))).catch(() => e.notify('Couldn’t sync just now'));
              setBusy(false);
            }}
          >
            {busy ? 'Syncing' : 'Sync now'}
          </button>
        </p>
        {user.email && user.emailVerified === false && <ConfirmEmail admin={!!user.adminPending} />}
        <Act label="My profile, name and picture" onClick={() => go({ name: 'profile', id: user.id })} />
        <Act label="Settings" onClick={() => go({ name: 'settings' })} />
        {user.isAdmin && <Act label="Admin" onClick={() => go({ name: 'admin' })} />}
        {others.map((a) => (
          <div key={a.id} className="flex items-center gap-4 py-2">
            <Avatar name={a.username} size={46} />
            <span className="min-w-0 flex-1 truncate1 text-[16.5px] font-semibold">{a.username}</span>
            <Btn size="sm" kind="cream" onClick={async () => (e.setVault(await bridge().cloud.switchAccount(a.id)), nav.setAccountOpen(false))}>
              Switch
            </Btn>
            <Btn size="sm" kind="ghost" onClick={async () => e.setVault(await bridge().cloud.removeSavedAccount(a.id))}>
              Remove
            </Btn>
          </div>
        ))}
        <Act label="Add another account" onClick={() => (nav.setAccountOpen(false), nav.addAccount())} />
        <Act label="Sign out" onClick={() => setSure('out')} />
        <Act label="Delete my account" danger onClick={() => setSure('delete')} />
      </Modal>
      <Confirm open={sure === 'out'} title="Sign out?" body="Your music stays in your account. Sign in again to get it back." confirm="Sign out" onConfirm={async () => e.setVault(await bridge().cloud.logout())} onClose={() => setSure(null)} />
      <Confirm open={sure === 'delete'} danger title="Delete your account?" body="Your playlists, likes and history go from every device, for good. This can’t be undone." confirm="Delete it" onConfirm={async () => e.setVault(await bridge().cloud.deleteAccount())} onClose={() => setSure(null)} />
    </>
  );
}

/** Proves the address is theirs: a code by email, typed back. An admin's address needs it. */
function ConfirmEmail({ admin }: { admin: boolean }) {
  const e = useEng();
  const [sent, setSent] = useState(false);
  const [code, setCode] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const run = async (f: () => Promise<unknown>) => {
    setBusy(true);
    setError('');
    await f().catch((err) => setError(why(err, 'That didn’t work. Try again.')));
    setBusy(false);
  };
  const ask = () => run(async () => (await bridge().cloud.social('POST', '/api/auth/reset', { action: 'verify_request' }), setSent(true)));
  const check = (c: string) =>
    run(async () => {
      await bridge().cloud.social('POST', '/api/auth/reset', { action: 'verify_confirm', code: c });
      e.setVault(await bridge().cloud.refreshSession());
      e.notify('Your email is confirmed');
    });
  return (
    <Card level="58%" className="mb-3 p-4">
      <p className="m-0 text-[16px] font-semibold">{admin ? 'Confirm your email to open the admin page' : 'Confirm your email'}</p>
      <p className="m-0 mt-1 text-[14.5px] leading-[1.4] ink2">{sent ? 'We sent you 6 digits. They work for 15 minutes.' : 'So you can always get back in, and nobody else can use your address.'}</p>
      <div className="mt-3 flex flex-wrap items-center gap-2.5">
        {sent && (
          <Field
            value={code}
            onChange={(v) => {
              const c = v.replace(/\D/g, '').slice(0, 6);
              setCode(c);
              if (c.length === 6) void check(c);
            }}
            placeholder="123456"
            className="w-[150px]"
            autoFocus
          />
        )}
        <Btn size="sm" kind={sent ? 'ghost' : 'bronze'} loading={busy} onClick={() => void ask()}>
          {sent ? 'Send it again' : 'Email me a code'}
        </Btn>
      </div>
      {error && <p className="m-0 mt-2 text-[14.5px]" style={{ color: 'var(--alert)' }}>{error}</p>}
    </Card>
  );
}

// ------------------------------------------------------------------ bringing music in
/** Songs an import couldn't find, each one a search away. */
function Missing({ songs, into }: { songs: string[]; into?: string | null }) {
  const e = useEng();
  const nav = useNav();
  const [all, setAll] = useState(false);
  if (!songs.length) return null;
  return (
    <div className="mt-6">
      <p className="m-0 mb-1 text-[16.5px] font-semibold">{songs.length === 1 ? 'One song wasn’t found' : `${songs.length} songs weren’t found`}</p>
      <p className="m-0 mb-2 text-[14.5px] ink2">Groove only takes a song when it’s sure it’s the right one. Tap one to look for it yourself.</p>
      {(all ? songs : songs.slice(0, 8)).map((s, i) => (
        <button key={s + i} className="line flex w-full items-center gap-3 py-2.5 text-left text-[15.5px]" onClick={() => nav.go({ name: 'explore', q: s.replace(/\s+[-–—]\s+/, ' ') })}>
          <span className="min-w-0 flex-1 truncate1">{s}</span>
          <Icon name="search" size={16} className="ink3" />
        </button>
      ))}
      <div className="mt-3 flex flex-wrap gap-2.5">
        {songs.length > 8 && !all && (
          <Btn size="sm" kind="cream" onClick={() => setAll(true)}>
            Show all {songs.length}
          </Btn>
        )}
        <Btn size="sm" kind="ghost" icon="copy" onClick={() => void navigator.clipboard.writeText(songs.join('\n')).then(() => e.notify('List copied'))}>
          Copy the list
        </Btn>
      </div>
      {into && <span className="hidden">{into}</span>}
    </div>
  );
}

export function ImportPage({ tab = 'link', prefill }: { tab?: 'link' | 'youtube'; prefill?: string }) {
  const [t, setT] = useState<'link' | 'youtube'>(tab);
  useEffect(() => setT(tab), [tab]);
  return (
    <div className="mx-auto max-w-[900px]">
      <Title>Bring music in</Title>
      <Segmented value={t} onChange={setT} options={[{ value: 'link', label: 'A link or a list' }, { value: 'youtube', label: 'YouTube Music' }]} className="mb-4" />
      <Card level="90px" className="p-5">{t === 'link' ? <FromLink prefill={prefill} /> : <FromYouTube />}</Card>
    </div>
  );
}
function FromLink({ prefill }: { prefill?: string }) {
  const e = useEng();
  const nav = useNav();
  const [name, setName] = useState('');
  const [raw, setRaw] = useState(prefill || '');
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState<(Playlist & { missing: string[]; note: string | null }) | null>(null);
  const [step, setStep] = useState<[number, number] | null>(null);
  const [error, setError] = useState('');
  useEffect(() => {
    if (prefill) setRaw(prefill);
  }, [prefill]);
  useEffect(() => bridge().music.onImportStep((a, b) => setStep([a, b])), []);
  if (done)
    return (
      <div className="surface">
        <p className="hk m-0 text-[30px]">{done.name}</p>
        <p className="m-0 mt-1.5 text-[16px] ink2">{songCount(done.tracks.length)}, in your library on every device.</p>
        {done.note && <p className="m-0 mt-3 max-w-[60ch] text-[15px] leading-[1.45]">{done.note}</p>}
        <div className="mt-6 flex flex-wrap items-center gap-3">
          <PlayDrop playing={e.playingFrom === done.name && e.isPlaying} onClick={() => e.playAll(done.tracks, false, done.name)} size={72} label="Play it" />
          <Btn kind="cream" size="lg" onClick={() => nav.go({ name: 'detail', view: { kind: 'playlist', id: done.id } })}>
            Open it
          </Btn>
          <Btn kind="ghost" size="lg" onClick={() => (setDone(null), setRaw(''), setName(''))}>
            Bring in another
          </Btn>
        </div>
        <Missing songs={done.missing} into={done.id} />
      </div>
    );
  return (
    <div>
      <TextArea value={raw} onChange={setRaw} rows={5} placeholder={'Paste a playlist link from Spotify, YouTube Music,\nApple Music or JioSaavn,\nor write one song on each line: Kesariya - Arijit Singh'} />
      <Field value={name} onChange={setName} placeholder="A name for it, if you like" className="mt-3 max-w-[460px]" />
      {error && (
        <p className="m-0 mt-4 text-[15px]" style={{ color: 'var(--alert)' }}>
          {error}
        </p>
      )}
      <div className="mt-7 flex flex-wrap items-center gap-3">
        <Btn
          size="lg"
          loading={busy}
          disabled={!raw.trim()}
          onClick={async () => {
            setBusy(true);
            setError('');
            try {
              const r = await bridge().music.importPlaylist(raw.trim(), name.trim() || undefined);
              e.setVault(r.vault);
              setDone({ ...r.playlist, missing: r.unmatched || [], note: r.note });
            } catch (err: any) {
              setError(err?.message || 'That didn’t work. Check the link and try again.');
            } finally {
              setBusy(false);
              setStep(null);
            }
          }}
        >
          {busy ? (step ? `Found ${step[0]} of ${step[1]}` : 'Reading the list') : 'Bring it in'}
        </Btn>
        <Btn
          kind="cream"
          size="lg"
          icon="folder"
          disabled={busy}
          onClick={async () => {
            const f = await bridge().music.pickList().catch(() => null);
            if (!f) return;
            setRaw(f.text);
            if (!name) setName(f.name);
          }}
        >
          Open a CSV
        </Btn>
        <Btn
          kind="cream"
          size="lg"
          onClick={async () => {
            const t = await navigator.clipboard.readText().catch(() => '');
            if (t) setRaw((r) => (r ? `${r.trimEnd()}\n${t}` : t));
            else e.notify('Nothing to paste');
          }}
        >
          Paste
        </Btn>
      </div>
    </div>
  );
}
function FromYouTube() {
  const e = useEng();
  const nav = useNav();
  const yt = e.accountsStatus?.youtube;
  const [list, setList] = useState<ImportableAccountPlaylist[] | null>(null);
  const [sel, setSel] = useState<Set<string>>(new Set());
  const [busy, setBusy] = useState<'connect' | 'list' | 'import' | null>(null);
  const [progress, setProgress] = useState<AccountImportProgress | null>(null);
  const [results, setResults] = useState<AccountImportResult[] | null>(null);
  const [error, setError] = useState('');
  const load = async () => {
    setBusy('list');
    setError('');
    try {
      const l = await bridge().accounts.listPlaylists('youtube');
      setList(l);
      setSel(new Set(l.filter((p) => !p.alreadyImported).map((p) => p.id)));
    } catch (err: any) {
      setError(err?.message || 'Couldn’t load your playlists');
    } finally {
      setBusy(null);
    }
  };
  useEffect(() => {
    if (yt?.isConnected && !list) void load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [yt?.isConnected]);
  useEffect(() => bridge().accounts.onImportProgress(setProgress), []);
  const connect = async (google: boolean) => {
    setBusy('connect');
    setError('');
    try {
      const r = google ? await bridge().accounts.connectGoogleOAuth(false) : await bridge().accounts.connectYouTubeBrowser();
      e.setAccountsStatus(r.accounts);
      e.setVault(r.vault);
    } catch (err: any) {
      setError(err?.message || 'Sign-in didn’t finish');
    } finally {
      setBusy(null);
    }
  };
  const bad = error && (
    <p className="m-0 mb-4 text-[15px]" style={{ color: 'var(--alert)' }}>
      {error}
    </p>
  );
  if (!yt?.isConnected)
    return (
      <div>
        {bad}
        <p className="m-0 mb-5 max-w-[48ch] text-[16.5px]">Sign in to YouTube Music and pick which playlists come with you. Liked music counts too.</p>
        <div className="flex flex-wrap gap-3">
          <Btn size="lg" icon="google" loading={busy === 'connect'} onClick={() => void connect(true)}>
            Sign in with Google
          </Btn>
          <Btn size="lg" kind="cream" onClick={() => void connect(false)}>
            Use a browser window
          </Btn>
        </div>
      </div>
    );
  if (progress && busy === 'import')
    return (
      <div className="surface">
        <p className="hk m-0 text-[24px]">{progress.currentName}</p>
        <p className="m-0 mb-4 mt-1 text-[15.5px] ink2">
          {progress.songsDone} of {progress.songsTotal} songs. Playlist {Math.min(progress.playlistCount, Math.max(1, progress.playlistIndex))} of {progress.playlistCount}.
        </p>
        <Progress value={progress.songsDone / Math.max(1, progress.songsTotal)} />
        <Btn kind="ghost" className="mt-4" onClick={() => void bridge().accounts.cancelImport()}>
          Stop
        </Btn>
      </div>
    );
  if (results) {
    const miss = results.reduce((s, r) => s + r.unmatched.length, 0);
    return (
      <div className="surface">
        <p className="hk m-0 text-[36px] tnum">{results.reduce((s, r) => s + r.matched, 0)} songs</p>
        <p className="m-0 mb-5 mt-1 text-[16px] ink2">
          from {results.filter((r) => !r.error).length} playlists.{miss ? ` ${miss} couldn’t be found.` : ''}
        </p>
        {results.filter((r) => r.error).map((r) => (
          <p key={r.name} className="m-0 mb-2 text-[15px]" style={{ color: 'var(--alert)' }}>
            {r.name}: {r.error}
          </p>
        ))}
        <Btn size="lg" onClick={() => nav.go({ name: 'library' })}>
          Open your library
        </Btn>
        <Missing songs={results.flatMap((r) => r.unmatched)} />
      </div>
    );
  }
  const picked = (list || []).filter((p) => sel.has(p.id));
  return (
    <div>
      {bad}
      {busy === 'list' && !list ? (
        <Spinner size={56} />
      ) : list && !list.length ? (
        <Empty title="No playlists on this account" />
      ) : (
        <>
          <div className="mb-5 flex flex-wrap items-center gap-3">
            <Btn
              size="lg"
              disabled={!picked.length}
              onClick={async () => {
                setBusy('import');
                try {
                  const r = await bridge().accounts.importPlaylists('youtube', picked);
                  e.setVault(r.vault);
                  setResults(r.results);
                } catch (err: any) {
                  setError(err?.message || 'It stopped part-way');
                } finally {
                  setBusy(null);
                  setProgress(null);
                }
              }}
            >
              {picked.length ? `Bring in ${picked.length}` : 'Pick some playlists'}
            </Btn>
            <button className="text-[17px] ink2 underline underline-offset-4" onClick={() => setSel(picked.length === list?.length ? new Set() : new Set(list?.map((p) => p.id)))}>
              {picked.length === list?.length ? 'Pick none' : 'Pick all'}
            </button>
            <span className="flex-1" />
            <button className="text-[17px] ink2 underline underline-offset-4" onClick={async () => (e.setAccountsStatus(await bridge().accounts.disconnect('youtube')), setList(null))}>
              Disconnect {yt.accountName || 'YouTube Music'}
            </button>
          </div>
          <div className="tiles">
            {(list || []).map((p, i) => {
              const on = sel.has(p.id);
              return (
                <CoverCard
                  key={p.id}
                  art={p.artworkUrl}
                  seed={p.id}
                  pressed={on}
                  className="transition-opacity"
                  style={{ opacity: on ? 1 : 0.5 }}
                  name={p.name}
                  note={p.alreadyImported ? 'Already in your library' : `${p.trackCount} songs`}
                  onClick={() => setSel((s) => { const n = new Set(s); if (on) n.delete(p.id); else n.add(p.id); return n; })}
                  cover={
                    <>
                      <Art url={p.artworkUrl} seed={p.id} radius={13} className="h-full w-full" />
                      {on && (
                        <span className="btn-main absolute right-2 top-2 grid h-8 w-8 place-items-center rounded-full">
                          <Icon name="check" size={17} />
                        </span>
                      )}
                    </>
                  }
                />
              );
            })}
          </div>
        </>
      )}
    </div>
  );
}

// ------------------------------------------------------------------ signing in
const GoogleMark = () => (
  <svg width="20" height="20" viewBox="0 0 48 48" aria-hidden>
    <path fill="#FFC107" d="M43.6 20.5H42V20H24v8h11.3C33.7 32.7 29.2 36 24 36c-6.6 0-12-5.4-12-12s5.4-12 12-12c3.1 0 5.8 1.2 7.9 3.1l5.7-5.7C34 6.1 29.3 4 24 4 12.9 4 4 12.9 4 24s8.9 20 20 20 20-8.9 20-20c0-1.3-.1-2.4-.4-3.5z" />
    <path fill="#FF3D00" d="m6.3 14.7 6.6 4.8C14.7 15.1 19 12 24 12c3.1 0 5.8 1.2 7.9 3.1l5.7-5.7C34 6.1 29.3 4 24 4 16.3 4 9.7 8.3 6.3 14.7z" />
    <path fill="#4CAF50" d="M24 44c5.2 0 9.9-2 13.4-5.2l-6.2-5.2C29.2 35.1 26.7 36 24 36c-5.2 0-9.6-3.3-11.3-7.9l-6.5 5C9.5 39.6 16.2 44 24 44z" />
    <path fill="#1976D2" d="M43.6 20.5H42V20H24v8h11.3c-.8 2.2-2.2 4.2-4.1 5.6l6.2 5.2C37 39.2 44 34 44 24c0-1.3-.1-2.4-.4-3.5z" />
  </svg>
);
const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;
const why = (err: any, or: string) => String(err?.message || '').replace(/^Error invoking remote method '[^']+':\s*(?:Error:\s*)?/i, '').trim() || or;
/** Sign in or make an account. Groove needs one; there's no way round it. */
export function AuthForm({ onDone }: { onDone?: () => void }) {
  const e = useEng();
  const [mode, setMode] = useState<'in' | 'up'>('in');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [name, setName] = useState('');
  const [busy, setBusy] = useState<'form' | 'google' | null>(null);
  const [error, setError] = useState('');
  const [note, setNote] = useState('');
  const [reset, setReset] = useState<{ step: 1 | 2; code: string; pass: string } | null>(null);
  const run = async (kind: 'form' | 'google', f: () => Promise<void>, or: string) => {
    if (busy) return;
    setError('');
    setBusy(kind);
    await f().catch((err) => setError(why(err, or)));
    setBusy(null);
  };
  const submit = () => {
    const m = email.trim();
    if (!EMAIL.test(m)) return setError('That email address doesn’t look right.');
    if (password.length < 6) return setError('Your password needs at least 6 characters.');
    if (mode === 'up' && !name.trim()) return setError('Pick a name people will see.');
    void run(
      'form',
      async () => {
        const v = mode === 'in' ? await bridge().cloud.login(m, password) : await bridge().cloud.register(m, password, name.trim());
        if (mode === 'up') markNewAccount(v.account.user?.id);
        e.setVault(v);
        onDone?.();
      },
      'That didn’t work. Check your details and try again.'
    );
  };
  const google = () =>
    void run(
      'google',
      async () => {
        const r = await bridge().accounts.connectGoogleOAuth(true);
        // An account Google just made gets the welcome and the tour.
        const made = Number((r.vault?.account.user as { createdAt?: number } | null)?.createdAt || 0);
        if (made && Date.now() - made < 10 * 60_000) markNewAccount(r.vault.account.user?.id);
        e.setAccountsStatus(r.accounts);
        e.setVault(r.vault);
        e.setVault(await bridge().cloud.syncNow());
        onDone?.();
      },
      'Google sign-in didn’t finish.'
    );
  const say = (error || note) && (
    <p className="m-0 mt-3 text-[15px]" role="status" style={{ color: error ? 'var(--alert)' : 'var(--sage)' }}>
      {error || note}
    </p>
  );
  if (reset)
    return (
      <form
        onSubmit={(ev) => {
          ev.preventDefault();
          void run(
            'form',
            async () => {
              if (reset.step === 1) {
                setNote((await bridge().cloud.requestPasswordReset(email.trim())).message);
                setReset({ ...reset, step: 2 });
              } else {
                const r = await bridge().cloud.confirmPasswordReset(email.trim(), reset.code, reset.pass);
                if (!r.reset) throw new Error(r.message);
                setReset(null);
                setPassword('');
                setNote('Password changed. Sign in with the new one.');
              }
            },
            'Something went wrong. Try again.'
          );
        }}
      >
        <Field value={email} onChange={setEmail} placeholder="Your email" type="email" />
        {reset.step === 2 && (
          <>
            <Field value={reset.code} onChange={(c) => setReset({ ...reset, code: c.replace(/\D/g, '').slice(0, 6) })} placeholder="The 6 digits we emailed you" className="mt-2" />
            <Field value={reset.pass} onChange={(p) => setReset({ ...reset, pass: p })} type="password" placeholder="A new password" className="mt-2" />
          </>
        )}
        {say}
        <Btn type="submit" size="lg" className="mt-7 w-full" loading={busy === 'form'}>
          {reset.step === 1 ? 'Email me a code' : 'Change my password'}
        </Btn>
        <Btn kind="ghost" className="mt-2 w-full" onClick={() => (setReset(null), setError(''), setNote(''))}>
          Back
        </Btn>
      </form>
    );
  return (
    <form
      onSubmit={(ev) => {
        ev.preventDefault();
        submit();
      }}
    >
      <Segmented value={mode} onChange={(m) => (setMode(m), setError(''))} options={[{ value: 'in', label: 'Sign in' }, { value: 'up', label: 'I’m new here' }]} className="mb-5 w-full" />
      {mode === 'up' && <Field value={name} onChange={setName} placeholder="The name people will see" className="surface mb-2" />}
      <Field value={email} onChange={setEmail} placeholder="Email" type="email" />
      <Field value={password} onChange={setPassword} type="password" placeholder={mode === 'up' ? 'A password, 6 characters or more' : 'Password'} className="mt-2.5" />
      {say}
      <Btn type="submit" size="lg" className="mt-7 w-full" loading={busy === 'form'}>
        {mode === 'in' ? 'Sign in' : 'Make my account'}
      </Btn>
      <Btn kind="cream" size="lg" className="mt-3 w-full" loading={busy === 'google'} onClick={google}>
        <span className="flex items-center gap-3">
          <GoogleMark /> Carry on with Google
        </span>
      </Btn>
      {mode === 'in' && (
        <button type="button" className="mt-4 w-full text-center text-[16px] ink2 underline underline-offset-4" onClick={() => (setError(''), setNote(''), setReset({ step: 1, code: '', pass: '' }))}>
          I forgot my password
        </button>
      )}
    </form>
  );
}
/** The first thing you see: covers drifting past over the water, and a door. */
export function AuthScreen() {
  const e = useEng();
  const items = useMemo(() => e.homeShelves.flatMap((s) => s.items).filter((i) => i.artworkUrl && i.kind !== 'artist').slice(0, 15).map((i) => standing({ id: i.id, artworkUrl: i.artworkUrl })), [e.homeShelves]);
  const [at, setAt] = useState(0);
  useEffect(() => {
    const id = setInterval(() => (setAt((n) => n + 1), stage.mirror?.splash(0, 0.3, 0.035)), 3600);
    return () => clearInterval(id);
  }, []);
  const wide = innerWidth > 999;
  useScene({ pose: items.length > 8 ? 'shelf' : 'down', items, at, shift: wide ? { x: -innerWidth * 0.19, y: 0 } : { x: 0, y: -innerHeight * 0.16 } });
  return (
    <div className="scroll absolute inset-0">
      <div className="mx-auto flex min-h-full max-w-[1400px] flex-col justify-end gap-8 px-[clamp(22px,5vw,90px)] pb-10 pt-16 lg:flex-row lg:items-center lg:justify-between">
        <h1 className="hk surface m-0 text-[clamp(64px,11vw,168px)] !leading-[.86] lg:self-start lg:pt-[4vh]">
          Groove
        </h1>
        <Card level="70px" className="solid surface w-full max-w-[420px] self-center p-5" style={{ ['--i' as string]: 3 }}>
          {e.vault?.account.signedOutBecause && <p className="m-0 mb-4 text-[15.5px] leading-[1.4]">{e.vault.account.signedOutBecause}</p>}
          <AuthForm />
        </Card>
      </div>
    </div>
  );
}

/** A newer Groove. When it's needed to keep syncing, the only ways on are installing it or closing. */
export function UpdateDialog({ info, onClose, onRecheck }: { info: AppUpdateInfo; onClose?: () => void; onRecheck?: () => void }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [got, setGot] = useState<[number, number] | null>(null);
  useEffect(() => bridge().cloud.onUpdateProgress((a, b) => setGot([a, b])), []);
  const must = !!(info.mandatory && info.updateRequired);
  const url = phone ? info.directApkUrl : info.directInstallerUrl || info.portableUrl || '';
  const site = () => void bridge().window.openExternal(info.websiteUrl || SITE);
  return (
    <Modal open onClose={() => !must && onClose?.()} dismissible={!must} width={600} title={`Groove ${info.latestVersionName} is here`}>
      <p className="m-0 whitespace-pre-line text-[18px]">{must ? `Version ${pkg.version} can’t sync any more. Install this one to keep your playlists and likes in step.` : info.releaseNotes || 'Fixes and polish. Your library stays as it is.'}</p>
      {must && info.releaseNotes && <p className="mb-0 mt-3 whitespace-pre-line text-[17px] ink2">{info.releaseNotes}</p>}
      {busy && got && got[1] > 0 && <Progress value={got[0] / got[1]} className="mt-5" />}
      {error && (
        <p className="mb-0 mt-4 text-[15px]" style={{ color: 'var(--alert)' }}>
          {error}
        </p>
      )}
      <div className="mt-7 flex flex-wrap gap-3">
        <Btn
          size="lg"
          className="flex-1"
          loading={busy}
          onClick={async () => {
            setError('');
            if (!url) return site();
            setBusy(true);
            await bridge().cloud.downloadAndRunUpdate(url, info.sha256).catch((err) => setError(err?.message || 'The download stopped. You can also get it from the website.'));
            setBusy(false);
          }}
        >
          {busy ? (got?.[1] ? `${Math.round((got[0] / got[1]) * 100)}% downloaded` : 'Downloading') : 'Install it'}
        </Btn>
        <Btn size="lg" kind="cream" onClick={() => (must ? void bridge().window.close() : onClose?.())}>
          {must ? 'Close Groove' : 'Later'}
        </Btn>
      </div>
      <p className="mb-0 mt-5 flex flex-wrap gap-x-6 text-[16px] ink2">
        <button className="underline underline-offset-4" onClick={site}>
          Get it from the website
        </button>
        {must && onRecheck && (
          <button className="underline underline-offset-4" onClick={onRecheck}>
            I’ve installed it already
          </button>
        )}
      </p>
    </Modal>
  );
}

/** A short word from the app. */
export function Toasts() {
  const e = useEng();
  return (
    <div className="pointer-events-none fixed inset-x-0 z-[90] flex flex-col items-center gap-2 px-4" style={{ bottom: 'calc(var(--dock) + 14px)' }}>
      {e.toasts.map((t) => (
        <div key={t.id} role="status" className={cx('toast pointer-events-auto flex items-center gap-4 rounded-[14px] px-5 py-3 text-[15.5px] font-semibold')}>
          <span>{t.text}</span>
          {t.action && (
            <button
              className="underline underline-offset-4"
              onClick={() => {
                t.onAction?.();
                e.dismissToast(t.id);
              }}
            >
              {t.action}
            </button>
          )}
        </div>
      ))}
    </div>
  );
}
/** Said once, quietly, for as long as it's true. */
export function Offline() {
  const [off, setOff] = useState(!navigator.onLine);
  // After a few seconds only a small sign stays, so it never sits on what you're reading.
  const [small, setSmall] = useState(false);
  useEffect(() => {
    if (!off) return setSmall(false);
    const t = setTimeout(() => setSmall(true), 4500);
    return () => clearTimeout(t);
  }, [off]);
  useEffect(() => {
    const f = () => setOff(!navigator.onLine);
    addEventListener('online', f);
    addEventListener('offline', f);
    return () => {
      removeEventListener('online', f);
      removeEventListener('offline', f);
    };
  }, []);
  return off ? (
    <button type="button" role="status" className={`offline${small ? ' small' : ''}`} aria-label="No internet. Songs saved on this device still play." onClick={() => setSmall((s) => !s)}>
      <Icon name="wifiOff" size={17} />
      <span>No internet. Songs saved on this device still play.</span>
    </button>
  ) : null;
}
export function LoadingScreen() {
  return (
    <div className="grid h-full place-items-center" role="status" aria-label="Opening Groove">
      <Spinner size={54} />
    </div>
  );
}
