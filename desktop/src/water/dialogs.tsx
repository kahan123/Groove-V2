import React, { useEffect, useMemo, useRef, useState } from 'react';
import type { Playlist, PublicPlaylistSummary, Track } from '../../electron/types';
import { ai, aiError } from '../engine/ai';
import { linger } from '../engine/clock';
import { onFrame } from '../engine/frame';
import { paletteFor } from '../engine/palette';
import { pauseSnippet, playSnippet, resumeSnippet, useSnippet } from '../engine/snippet';
import { community, social, socialError, useFollowedArtistsCache, useFriendsCache, type Clip, type FollowedArtist, type Person } from '../engine/social';
import { NewMusic } from './fresh';
import { bridge, useEng } from '../engine/useEngine';
import { coverFor } from '../ui/ai';
import { isGrooveCover, PorcelainCover } from '../ui/cover';
import { Icon } from '../ui/icons';
import { Art, Avatar, cx, Empty, Mosaic, splitTitle, songCount } from '../ui/kit';
import { useNav, type SendTarget } from '../ui/nav';
import { PlaylistThumb } from '../ui/tracks';
import { Mirror } from './mirror';
import { Card } from './card';
import { Btn, Chip, Field, Modal, PlayDrop, Segmented, Spinner } from './parts';
import { Tile } from './rows';
import { standing } from './world';

// ------------------------------------------------------------------ playlists
export function AddToPlaylistDialog({ track: what, onClose }: { track: Track | Track[] | null; onClose: () => void }) {
  const e = useEng();
  const many = Array.isArray(what) ? what : what ? [what] : [];
  const track = many[0] || null;
  const called = many.length > 1 ? `${many.length} songs` : track ? splitTitle(track.title)[0] : '';
  const put = (id: string) => (many.length > 1 ? e.addAllToPlaylist(id, many) : e.addToPlaylist(id, track!));
  const [name, setName] = useState('');
  useEffect(() => setName(''), [what]);
  const pls = [...(e.vault?.playlists || [])].filter((p) => p.isEditable).sort((a, b) => b.updatedAt - a.updatedAt);
  const make = async () => {
    const n = name.trim();
    if (!n || !track) return;
    const made = await e.createPlaylist(n, undefined, many.length > 1 ? undefined : track);
    if (many.length > 1 && made) await e.addAllToPlaylist(made.id, many);
    e.notify(`${called} ${many.length > 1 ? 'are' : 'is'} in ${n}`);
    onClose();
  };
  return (
    <Modal open={!!track} onClose={onClose} title={track ? `Add ${called}` : ''} width={520}>
      {track && (
        <>
          <div className="mb-4 flex items-center gap-2.5">
            <Field value={name} onChange={setName} placeholder="To a new playlist" className="flex-1" onEnter={() => void make()} />
            {name.trim() && <Btn onClick={() => void make()}>Make it</Btn>}
          </div>
          {pls.map((p, i) => {
            const has = many.every((t) => p.tracks.some((x) => x.id === t.id));
            return (
              <button key={p.id} className="line surface flex w-full items-center gap-3.5 py-2.5 text-left" style={{ ['--i' as string]: Math.min(i, 10), opacity: has ? 0.5 : 1 }} disabled={has} onClick={() => void put(p.id).then(onClose)}>
                <PlaylistThumb p={p} className="h-[50px] w-[50px]" radius={12} />
                <span className="min-w-0 flex-1">
                  <b className="block truncate1 text-[16.5px] font-semibold">{p.name}</b>
                  <span className="text-[14.5px] ink2">{has ? 'Already in here' : songCount(p.tracks.length)}</span>
                </span>
              </button>
            );
          })}
        </>
      )}
    </Modal>
  );
}
export function PlaylistEditDialog({ open, playlist, onClose }: { open: boolean; playlist: Playlist | null; onClose: () => void }) {
  const e = useEng();
  const nav = useNav();
  const [name, setName] = useState('');
  const [desc, setDesc] = useState('');
  const [cover, setCover] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    setName(playlist?.name || '');
    setDesc(playlist?.description || '');
    setCover(null);
  }, [playlist, open]);
  const save = async () => {
    if (!name.trim()) return;
    if (playlist) {
      if (cover) await bridge().vault.setPlaylistCover(playlist.id, cover);
      e.setVault(await bridge().vault.renamePlaylist(playlist.id, name.trim(), desc.trim() || null));
    } else {
      const pl = await e.createPlaylist(name.trim(), desc.trim() || undefined);
      if (pl) nav.go({ name: 'detail', view: { kind: 'playlist', id: pl.id } });
    }
    onClose();
  };
  return (
    <Modal open={open} onClose={onClose} title={playlist ? 'Name and cover' : 'A new playlist'} width={540}>
      <Field value={name} onChange={setName} placeholder="What’s it called?" autoFocus onEnter={() => void save()} />
      <Field value={desc} onChange={setDesc} placeholder="A line about it, if you like" className="mt-2.5" onEnter={() => void save()} />
      {cover && <PorcelainCover recipe={cover} className="surface mt-4 h-[130px] w-[130px]" radius={16} />}
      <div className="mt-7 flex flex-wrap gap-3">
        <Btn size="lg" className="flex-1" disabled={!name.trim()} onClick={() => void save()}>
          {playlist ? 'Save' : 'Make it'}
        </Btn>
        {playlist && e.aiOn && playlist.tracks.length > 2 && (
          <Btn
            size="lg"
            kind="cream"
            loading={busy}
            onClick={async () => {
              setBusy(true);
              try {
                const r = await ai.playlist(playlist.tracks);
                setName(r.name);
                setDesc(r.description);
                setCover(coverFor(r.name));
              } catch (err) {
                e.notify(aiError(err));
              } finally {
                setBusy(false);
              }
            }}
          >
            Let Groove AI name it
          </Btn>
        )}
      </div>
    </Modal>
  );
}
export function EditTrackDialog({ track, onClose }: { track: Track | null; onClose: () => void }) {
  const e = useEng();
  const [f, setF] = useState({ title: '', artist: '', album: '', artworkUrl: '' });
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    if (track) setF({ title: track.title, artist: track.artist, album: track.album || '', artworkUrl: track.artworkUrl || '' });
  }, [track]);
  return (
    <Modal open={!!track} onClose={onClose} title="Fix the details" width={560}>
      <div className="flex gap-6">
        <Art url={f.artworkUrl} seed={track?.id || 'x'} className="h-[104px] w-[104px]" radius={14} />
        <div className="min-w-0 flex-1">
          <Field value={f.title} onChange={(title) => setF((x) => ({ ...x, title }))} placeholder="Song" />
          <Field value={f.artist} onChange={(artist) => setF((x) => ({ ...x, artist }))} placeholder="Artist" className="mt-2" />
          <Field value={f.album} onChange={(album) => setF((x) => ({ ...x, album }))} placeholder="Album" className="mt-2" />
        </div>
      </div>
      <Field value={f.artworkUrl} onChange={(artworkUrl) => setF((x) => ({ ...x, artworkUrl }))} placeholder="Link to a cover picture" className="mt-2" />
      <div className="mt-7 flex gap-3">
        <Btn
          size="lg"
          className="flex-1"
          onClick={async () => {
            if (!track) return;
            e.setVault(await bridge().vault.updateTrackMetadata(track.id, { title: f.title, artist: f.artist, album: f.album || null, artworkUrl: f.artworkUrl || null }));
            onClose();
          }}
        >
          Save
        </Btn>
        <Btn
          size="lg"
          kind="cream"
          loading={busy}
          onClick={async () => {
            setBusy(true);
            const m = await bridge().local.enrichMetadata(f.title, f.artist).catch(() => null);
            if (m) setF((x) => ({ title: m.title || x.title, artist: m.artist || x.artist, album: m.album || x.album, artworkUrl: m.artworkUrl || x.artworkUrl }));
            else e.notify('Nothing matched online');
            setBusy(false);
          }}
        >
          Look it up
        </Btn>
      </div>
    </Modal>
  );
}
export function PublicCover({ p, className, radius = 14 }: { p: PublicPlaylistSummary; className: string; radius?: number }) {
  return isGrooveCover(p.artworkUrl) ? <PorcelainCover recipe={p.artworkUrl} className={className} radius={radius} /> : <Mosaic urls={p.previewArt.length ? p.previewArt : [p.artworkUrl]} seed={p.publicId} className={className} radius={radius} />;
}

// ------------------------------------------------------------------ sending
export type SendItem = SendTarget;
export function SendToFriendDialog({ item, onClose }: { item: SendItem | null; onClose: () => void }) {
  const e = useEng();
  const nav = useNav();
  const friends = useFriendsCache()?.friends ?? null;
  const [note, setNote] = useState('');
  const [sent, setSent] = useState<Set<string>>(new Set());
  useEffect(() => {
    if (!item) return;
    setNote('');
    setSent(new Set());
    void social.friends().catch(() => {});
  }, [item]);
  const send = async (f: Person) => {
    if (!item || sent.has(f.id)) return;
    setSent((s) => new Set(s).add(f.id));
    try {
      if (item.kind === 'song') await social.sendSong(f.id, item.track, note);
      else if (item.kind === 'clip') await social.sendClip(f.id, item.track, item.clip, note);
      else await social.sendPlaylist(f.id, item.playlist, note);
    } catch (err) {
      setSent((s) => new Set([...s].filter((id) => id !== f.id)));
      e.notify(socialError(err));
    }
  };
  const name = item?.kind === 'playlist' ? item.playlist.name : item ? splitTitle(item.track.title)[0] : '';
  return (
    <Modal open={!!item} onClose={onClose} title={`Send ${name}`} width={640}>
      <Field value={note} onChange={setNote} placeholder="Say something with it" />
      {friends === null ? (
        <div className="grid h-[180px] place-items-center">
          <Spinner size={34} />
        </div>
      ) : !friends.length ? (
        <div className="mt-6">
          <p className="m-0 mb-4 text-[15.5px] ink2">Add a friend first, then you can send them music.</p>
          <Btn onClick={() => (onClose(), nav.go({ name: 'friends', tab: 'find' }))}>Find people</Btn>
        </div>
      ) : (
        <div className="mt-5 flex flex-wrap justify-center gap-x-3 gap-y-5">
          {friends.map((f, i) => (
            <button key={f.id} aria-label={sent.has(f.id) ? `Sent to ${f.username}` : `Send to ${f.username}`} className="surface press flex w-[104px] flex-col items-center text-center" style={{ ['--i' as string]: Math.min(i, 12) }} onClick={() => void send(f)}>
              <span className="relative" style={{ transform: sent.has(f.id) ? 'scale(.86)' : undefined, transition: 'transform .6s cubic-bezier(.2,1.6,.4,1)' }}>
                <Avatar name={f.username} size={62} online={f.online} />
                {sent.has(f.id) && (
                  <span className="surface absolute -bottom-1 -right-1 grid h-9 w-9 place-items-center rounded-full" style={{ background: 'var(--mocha)', color: 'var(--on-mocha)' }}>
                    <Icon name="check" size={18} />
                  </span>
                )}
              </span>
              <b className="mt-2 max-w-full truncate1 text-[14.5px] font-semibold">{f.username}</b>
              {sent.has(f.id) && <span className="text-[13.5px] ink2">Sent</span>}
            </button>
          ))}
        </div>
      )}
    </Modal>
  );
}
export function SongPicker({ open, onClose, onPick }: { open: boolean; onClose: () => void; onPick: (t: Track, note: string) => void }) {
  const e = useEng();
  const [q, setQ] = useState('');
  const [note, setNote] = useState('');
  const [found, setFound] = useState<Track[] | null>(null);
  useEffect(() => {
    if (open) setQ(''), setNote(''), setFound(null);
  }, [open]);
  useEffect(() => {
    if (q.trim().length < 2) return setFound(null);
    let live = true;
    const t = setTimeout(() => bridge().music.search(q.trim(), 'SONGS').then((r) => live && setFound(r.songs.slice(0, 14))).catch(() => live && setFound([])), 300);
    return () => {
      live = false;
      clearTimeout(t);
    };
  }, [q]);
  const recent = useMemo(
    () =>
      [...new Map((e.vault?.listeningHistory || []).filter((h) => h.sourceType === 'STREAM').map((h) => [h.trackId, h])).values()].slice(0, 12).map((h) => ({ id: h.trackId, title: h.title, artist: h.artist, album: h.album, artworkUrl: h.artworkUrl, durationMs: h.durationMs, sourceType: h.sourceType, streamQuality: { codec: 'OPUS', bitrateKbps: 160, isLossless: false }, addedAt: 0 }) as Track),
    [e.vault?.listeningHistory]
  );
  return (
    <Modal open={open} onClose={onClose} title="Pick a song" width={620}>
      <Field value={q} onChange={setQ} placeholder="Search, or pick one you’ve just played" icon="search" autoFocus />
      <Field value={note} onChange={setNote} placeholder="Say something with it" className="mt-2.5" />
      <div className="mt-4">
        {!found && e.currentTrack?.sourceType === 'STREAM' && (
          <button className="line surface flex h-[66px] w-full items-center gap-3.5 text-left" onClick={() => onPick(e.currentTrack!, note)}>
            <Art url={e.currentTrack.artworkUrl} seed={e.currentTrack.id} className="h-[48px] w-[48px]" radius={12} />
            <span className="min-w-0 flex-1">
              <b className="block truncate1 text-[16.5px] font-semibold">{splitTitle(e.currentTrack.title)[0]}</b>
              <span className="block truncate1 text-[14px] ink2">Playing now</span>
            </span>
          </button>
        )}
        {(found ?? recent.filter((t) => t.id !== e.currentTrack?.id)).map((t, i) => (
          <button key={t.id} className="line surface flex h-[66px] w-full items-center gap-3.5 text-left" style={{ ['--i' as string]: Math.min(i, 10) }} onClick={() => onPick(t, note)}>
            <Art url={t.artworkUrl} seed={t.id} className="h-[48px] w-[48px]" radius={12} />
            <span className="min-w-0 flex-1">
              <b className="block truncate1 text-[16.5px] font-semibold">{splitTitle(t.title)[0]}</b>
              <span className="block truncate1 text-[14px] ink2">{t.artist}</span>
            </span>
          </button>
        ))}
        {found && !found.length && <p className="text-[15.5px] ink2">Nothing came up for that.</p>}
      </div>
    </Modal>
  );
}
export function ReportDialog({ open, userId, name, messageId, content, onClose }: { open: boolean; userId: string; name: string; messageId?: string; /** A post, an answer or a public playlist instead of a person. */ content?: { kind: 'bounty' | 'answer' | 'playlist'; id: string }; onClose: () => void }) {
  const e = useEng();
  const [why, setWhy] = useState('');
  return (
    <Modal open={open} onClose={onClose} title={`Report ${name}`} width={520}>
      <div className="mb-4 flex flex-wrap gap-2.5">
        {['Spam', 'Harassment', 'Pretending to be someone', 'Something else'].map((x) => (
          <Chip key={x} label={x} selected={why.startsWith(x)} onClick={() => setWhy(`${x}. `)} />
        ))}
      </div>
      <Field value={why} onChange={setWhy} placeholder="What happened?" />
      <Btn
        size="lg"
        className="mt-7 w-full"
        disabled={why.trim().length < 3}
        onClick={async () => {
          await (content ? community.report(content.kind, content.id, why) : social.report(userId, why, messageId)).then(() => (e.notify('Thank you. Someone will look at it.'), setWhy(''), onClose())).catch((err) => e.notify(socialError(err)));
        }}
      >
        Send it
      </Btn>
    </Modal>
  );
}

// ------------------------------------------------------------------ artists
export function FollowArtistButton({ artist }: { artist: FollowedArtist }) {
  const e = useEng();
  const known = useFollowedArtistsCache();
  const [s, setS] = useState<{ following: boolean; followers: number } | null>(() => (known ? { following: known.some((a) => a.id === artist.id), followers: 0 } : null));
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    let live = true;
    social.artistStatus(artist.id).then((r) => live && setS(r)).catch(() => {});
    return () => {
      live = false;
    };
  }, [artist.id]);
  if (!e.vault?.account.token || !s) return null;
  return (
    <span className="flex flex-wrap items-center gap-4">
      <Btn
        kind={s.following ? 'cream' : 'bronze'}
        loading={busy}
        onClick={async () => {
          setBusy(true);
          await social.follow(artist, !s.following).then(setS).catch((err) => e.notify(socialError(err)));
          setBusy(false);
        }}
      >
        {s.following ? 'Following' : 'Follow'}
      </Btn>
      {s.followers > 0 && <span className="text-[14.5px] ink2">{s.followers === 1 ? '1 person on Groove follows' : `${s.followers} people on Groove follow`}</span>}
    </span>
  );
}
export function ArtistGrid({ artists }: { artists: FollowedArtist[] }) {
  return (
    <div className="tiles">
      {artists.map((a, i) => (
        <div key={a.id} className="surface" style={{ ['--i' as string]: Math.min(i, 12) }}>
          <Tile item={{ kind: 'artist', id: a.id, title: a.name, subtitle: '', artworkUrl: a.artworkUrl, browseId: a.id }} />
        </div>
      ))}
    </div>
  );
}
export function FollowedArtistsView() {
  const nav = useNav();
  const list = useFollowedArtistsCache();
  useEffect(() => {
    void social.followedArtists().catch(() => {});
  }, []);
  if (!list) return <Spinner size={38} />;
  if (list.length) return <><NewMusic /><ArtistGrid artists={list} /></>;
  if (!list.length) return <Empty title="No one followed yet" body="Open an artist and tap Follow. Their new music turns up here." action="Find artists" onAction={() => nav.go({ name: 'explore' })} />;
  return <ArtistGrid artists={list} />;
}

// ------------------------------------------------------------------ a few seconds of a song
export const clipSeconds = (c: Clip) => Math.max(1, Math.round((c.endMs - c.startMs) / 1000));
/** Which line of a clip is being sung at positionMs (or -1). */
export function activeClipLine(c: Clip, positionMs: number): number {
  const times = c.times && c.times.length === c.lines.length ? c.times : c.lines.map((_, i) => ((c.endMs - c.startMs) / Math.max(1, c.lines.length)) * i);
  let idx = -1;
  for (let i = 0; i < times.length; i++) if (times[i] <= positionMs - c.startMs + 150) idx = i;
  return idx;
}
export function ClipCard({ id, track, clip }: { id: string; track: Track; clip: Clip }) {
  const e = useEng();
  const s = useSnippet();
  const mine = s.key === id;
  const at = mine ? activeClipLine(clip, s.positionMs) : -1;
  const last = useRef(mine);
  last.current = mine;
  useEffect(() => () => void (last.current && pauseSnippet()), []);
  const toggle = () => {
    if (mine && s.playing) return pauseSnippet();
    if (mine && !s.loading) return void resumeSnippet();
    void playSnippet(id, track, clip.startMs, clip.endMs).catch((err) => e.notify(err.message));
  };
  return (
    <Card level="46%" from={track.artworkUrl} className="w-[min(400px,76vw)] p-4">
      {clip.lines.map((l, i) => (
        <p key={i} className="hk m-0 py-0.5 text-[21px] !leading-[1.16] transition-opacity duration-300" style={{ opacity: at < 0 || i === at ? 1 : 0.4 }}>
          {l}
        </p>
      ))}
      <div className="mt-3 flex items-center gap-4">
        <PlayDrop playing={mine && s.playing} buffering={mine && s.loading} onClick={toggle} size={54} label="Play this part" />
        <button className="min-w-0 flex-1 text-left" title="Play the whole song" onClick={() => void e.play(track, [track], 'USER', 'Messages')}>
          <b className="block truncate1 text-[16px] font-semibold">{splitTitle(track.title)[0]}</b>
          <span className="block truncate1 text-[14px] ink2">
            {track.artist}, {clipSeconds(clip)} seconds
          </span>
        </button>
      </div>
    </Card>
  );
}

// ------------------------------------------------------------------ poster
const SHAPES = { story: [1080, 1920], post: [1080, 1350], square: [1080, 1080] } as const;
/** A photograph of the words standing over the water, with your song behind them. */
export function PosterDialog({ onClose }: { onClose: () => void }) {
  const e = useEng();
  const t = e.currentTrack;
  const lines = useMemo(() => {
    const l = e.lyrics;
    if (!l) return [] as string[];
    return [...new Set((l.syncedLines.length ? l.syncedLines.map((x) => x.text) : (l.plainText || '').split('\n')).map((s) => s.trim()).filter(Boolean))];
  }, [e.lyrics]);
  const start = useMemo(() => {
    const cur = [...(e.lyrics?.syncedLines || [])].reverse().find((x) => x.timeMs <= e.positionMs - e.lyricsOffsetMs);
    return Math.max(0, lines.indexOf(cur?.text.trim() || ''));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [lines]);
  const [picked, setPicked] = useState<number[]>([start]);
  const [shape, setShape] = useState<keyof typeof SHAPES>('post');
  const [busy, setBusy] = useState(false);
  const cv = useRef<HTMLCanvasElement>(null);
  const words = [...picked].sort((a, b) => a - b).map((i) => lines[i]).join('\n');
  const now = useRef(words);
  now.current = words;
  const [W, H] = SHAPES[shape];
  const day = e.theme === 'light';
  const build = async (canvas: HTMLCanvasElement) => {
    const m = new Mirror(canvas, async (u) => (u.startsWith('https://') ? (await bridge().music.fetchArtworkDataUrl(u).catch(() => null)) || u : u));
    m.items = t ? [standing(t)] : [];
    m.pose = 'words';
    m.day = day;
    if (t?.artworkUrl) m.colour((await paletteFor(t.artworkUrl)).light[0].map((v) => Math.pow(v, 0.6)));
    return m;
  };
  useEffect(() => {
    if (!cv.current || !t) return;
    let off = () => {};
    let live = true;
    void build(cv.current).then((m) => {
      if (live) off = onFrame((f, dt) => (linger(200), m.frame(dt, { level: f.level, hit: f.hit * 0.5, bass: 0, life: f.life }, { text: now.current || ' ', k: 0.5 })));
    });
    return () => {
      live = false;
      off();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [t?.id, shape, day]);
  const save = async () => {
    if (!t) return;
    setBusy(true);
    const big = document.createElement('canvas');
    big.style.cssText = `position:fixed;left:-99999px;top:0;width:${W}px;height:${H}px`;
    document.body.append(big);
    try {
      const m = await build(big);
      m.fine(1);
      const still = { level: 0, hit: 0, bass: 0, life: 0 };
      // Let the cover arrive and the camera settle, then drop one last ring and take the picture.
      for (let i = 0; i < 90; i++) {
        m.frame(16, still, { text: now.current, k: 0.5 });
        if (i % 6 === 0) await new Promise((r) => setTimeout(r, 24));
      }
      for (let i = 0; i < 160; i++) m.step(16);
      m.splash(0, 0.35, 0.06);
      for (let i = 0; i < 40; i++) m.step(16);
      m.frame(16, still, { text: now.current, k: 0.5 });
      const out = document.createElement('canvas');
      out.width = W;
      out.height = H;
      const g = out.getContext('2d')!;
      g.drawImage(big, 0, 0, W, H);
      g.fillStyle = day ? '#04202e' : '#fff';
      g.textBaseline = 'alphabetic';
      g.font = '700 50px "Anek Latin","Anek Devanagari",sans-serif';
      g.fillText(splitTitle(t.title)[0].slice(0, 34), 70, H - 108);
      g.globalAlpha = 0.75;
      g.font = '500 36px "Anek Latin","Anek Devanagari",sans-serif';
      g.fillText(t.artist.slice(0, 42), 70, H - 60);
      g.textAlign = 'right';
      g.fillText('Groove', W - 70, H - 60);
      const saved = await bridge().music.savePosterPng(out.toDataURL('image/png'), `${t.title.replace(/[^\p{L}\p{N}\-_ ]/gu, '')}.png`);
      if (saved) e.notify('Poster saved'), onClose();
    } catch {
      e.notify('The poster didn’t come out. Try again.');
    } finally {
      big.remove();
      setBusy(false);
    }
  };
  return (
    <Modal open onClose={onClose} title="Make a poster" width={860}>
      {!t || !lines.length ? (
        <Empty title="No words to use" body="Play a song that has lyrics, then pick your favourite lines." />
      ) : (
        <div className="flex flex-wrap gap-8">
          <div className="mx-auto">
            <canvas key={shape} ref={cv} className="block rounded-[18px]" style={{ height: 'min(46vh, 430px)', aspectRatio: `${W} / ${H}` }} />
            <Segmented value={shape} onChange={setShape} options={[{ value: 'story', label: 'Story' }, { value: 'post', label: 'Post' }, { value: 'square', label: 'Square' }]} className="mx-auto mt-4" />
          </div>
          <div className="min-w-0 flex-1 basis-[280px]">
            <div className="scroll max-h-[42vh]">
              {lines.map((l, i) => {
                const on = picked.includes(i);
                return (
                  <button key={i} role="checkbox" aria-checked={on} className={cx('hk block w-full py-1 text-left text-[20px] transition-opacity')} style={{ opacity: on ? 1 : 0.42 }} onClick={() => setPicked((p) => (on ? (p.length > 1 ? p.filter((x) => x !== i) : p) : p.length < 4 ? [...p, i] : [...p.slice(1), i]))}>
                    {l}
                  </button>
                );
              })}
            </div>
            <Btn size="lg" className="mt-5 w-full" loading={busy} onClick={() => void save()}>
              Save the picture
            </Btn>
          </div>
        </div>
      )}
    </Modal>
  );
}
