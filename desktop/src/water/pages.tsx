import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { ArtistDetail, CategoryDetail, LibrarySortOrder, Playlist, PublicPlaylist, PublicPlaylistSummary, SearchFilter, SearchResultBundle, Track } from '../../electron/types';
import { aiError } from '../engine/ai';
import { read, useKept, write } from '../engine/keep';
import { soon } from '../engine/soon';
import { bridge, useEng } from '../engine/useEngine';
import { Icon } from '../ui/icons';
import { Art, Confirm, cx, Empty, fmtLong, relTime, SkRows, splitTitle, useCompact, useMenu, songCount } from '../ui/kit';
import { useNav, type DetailView, type LibFilter } from '../ui/nav';
import { FollowArtistButton, FollowedArtistsView, PublicCover, ReportDialog } from './dialogs';
import { MenuHead, openShelfItem, PlaylistThumb, sourceLabel, useItemMenu } from '../ui/tracks';
import { useRefresh } from './flow';
import { typeIn } from './touch';
import { Card, Water } from './card';
import { Btn, Field, IconBtn, Modal, PlayDrop, Progress, Segmented } from './parts';
import { CoverCard, Row, Stream } from './rows';
import { matches, SongList } from './list';
import { bigger, useTintWhile } from './world';

// ------------------------------------------------------------------ shared
export function Title({ children, note, right }: { children: React.ReactNode; note?: React.ReactNode; right?: React.ReactNode }) {
  return (
    <header className="mb-5 flex flex-wrap items-end justify-between gap-x-6 gap-y-3">
      <div className="min-w-0">
        <h1 className="hk surface m-0 text-[clamp(34px,4vw,48px)]">{children}</h1>
        {note && <p className="m-0 mt-1.5 max-w-[56ch] text-[15.5px] leading-[1.4] ink2">{note}</p>}
      </div>
      {right && <div className="flex flex-wrap items-center gap-3">{right}</div>}
    </header>
  );
}
export function H({ children, right }: { children: React.ReactNode; right?: React.ReactNode }) {
  return (
    <div className="mb-3 mt-9 flex flex-wrap items-center gap-3">
      <h2 className="hk m-0 min-w-0 flex-1 text-[22px]">{children}</h2>
      {right}
    </div>
  );
}
/** Long lists arrive as you reach them. */
export function Rows({ list, from, onRemove, onMove }: { list: Track[]; from?: string; onRemove?: (t: Track) => void; onMove?: (a: number, b: number) => void }) {
  const [n, setN] = useState(60);
  const end = useRef<HTMLDivElement>(null);
  const drag = useRef<number | null>(null);
  useEffect(() => {
    if (n >= list.length) return;
    const io = new IntersectionObserver((x) => x[0].isIntersecting && setN((v) => v + 80), { rootMargin: '900px' });
    io.observe(end.current!);
    return () => io.disconnect();
  }, [n, list.length]);
  return (
    <div className="rows">
      {list.slice(0, n).map((t, i) => (
        <Row
          key={t.id + i}
          t={t}
          list={list}
          index={i}
          from={from}
          style={{ ['--i' as string]: Math.min(i, 12) }}
          onRemove={onRemove && (() => onRemove(t))}
          draggable={!!onMove}
          onDragStart={() => (drag.current = i)}
          onDropOn={
            onMove &&
            (() => {
              const a = drag.current;
              drag.current = null;
              if (a !== null && a !== i) onMove(a, i);
            })
          }
        />
      ))}
      <div ref={end} />
    </div>
  );
}

/** The top of an album, playlist or artist: its cover on a card of water in its own colour, then its songs. */
export function Album({ art, id, title, sub, actions, children, extra, round }: { art?: string | null; id: string; title: React.ReactNode; sub?: React.ReactNode; actions?: React.ReactNode; children?: React.ReactNode; extra?: React.ReactNode; round?: boolean }) {
  useTintWhile(art || null);
  return (
    <div>
      <Card level="52%" from={art} className="album surface mb-4">
        <Art url={bigger(art)} seed={id} radius={round ? 999 : 16} className="album-art" />
        <div className="min-w-0 flex-1">
          <h1 className="hk m-0 text-[clamp(27px,3.6vw,46px)] !leading-[1.04]" style={{ textWrap: 'balance' }}>
            {title}
          </h1>
          {sub && <div className="mt-2 text-[15px] leading-[1.4] ink2">{sub}</div>}
          {actions && <div className="album-actions mt-4 flex flex-wrap items-center gap-2.5">{actions}</div>}
          {extra}
        </div>
      </Card>
      {children}
    </div>
  );
}

// ------------------------------------------------------------------ search
const FILTERS: { value: SearchFilter; label: string }[] = [
  { value: 'SONGS', label: 'Songs' },
  { value: 'ALBUMS', label: 'Albums' },
  { value: 'ARTISTS', label: 'Artists' },
  { value: 'PLAYLISTS', label: 'Playlists' },
  { value: 'ALL', label: 'All' },
];
export const TONES = ['232 92 84', '74 160 240', '240 176 66', '72 205 146', '164 118 244', '240 110 172', '70 200 214', '176 196 76'];

/** A mood to browse, on a card filled with water of its own colour. */
function Mood({ label, i, onClick }: { label: string; i: number; onClick: () => void }) {
  return (
    <Card as="button" tone={TONES[i % TONES.length]} level={`${44 + ((i * 17) % 5) * 7}%`} onClick={onClick} className="surface h-[92px] w-full p-4 text-left" style={{ ['--i' as string]: Math.min(i, 14) }}>
      <span className="hk clamp2 text-[19px] !leading-[1.12]">{label}</span>
    </Card>
  );
}

/** What you searched for last: an album you opened from it is one step away from the same answers. */
let found: { q: string; filter: SearchFilter; res: SearchResultBundle; at: number } | null = null;

export function SearchPage({ focus, q: asked }: { focus?: number; q?: string }) {
  const e = useEng();
  const nav = useNav();
  const compact = useCompact();
  const before = useRef(!asked && found && Date.now() - found.at < 40 * 60_000 ? found : null).current;
  const [q, setQ] = useState(before?.q || '');
  const [filter, setFilter] = useState<SearchFilter>(before?.filter || 'SONGS');
  const [sugs, setSugs] = useState<string[]>([]);
  const [res, setRes] = useState<SearchResultBundle | null>(before?.res || null);
  const [busy, setBusy] = useState(false);
  const input = useRef<HTMLInputElement>(null);
  const turn = useRef(0);
  useEffect(() => {
    found = res ? { q, filter, res, at: Date.now() } : null;
    // Only once the answers are there: while you type, the last ones still count.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [res]);
  const say = useRef(() => {});
  useEffect(() => {
    const ask = (ev: Event) => {
      if ((ev as CustomEvent).detail === 'voice') return say.current();
      typeIn(input.current, true);
    };
    // Scrolling the answers puts the keyboard away.
    const sc = input.current?.closest('.scroll');
    const away = () => document.activeElement === input.current && input.current?.blur();
    addEventListener('groove:focus-search', ask);
    sc?.addEventListener('touchmove', away, { passive: true });
    return () => {
      removeEventListener('groove:focus-search', ask);
      sc?.removeEventListener('touchmove', away);
    };
    // The box moves to another place in the page when the answers come.
  }, [!!res]);
  /** Asked for on purpose: the keyboard has done its work. */
  const now = (text?: string) => {
    if (compact) input.current?.blur();
    void run(text);
  };
  useEffect(() => {
    if (!compact && !before) input.current?.focus({ preventScroll: true });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [focus, compact]);
  useEffect(() => {
    const s = q.trim();
    if (!s) return setSugs([]);
    let live = true;
    const t = setTimeout(() => bridge().music.getSuggestions(s).then((r) => live && setSugs(r)).catch(() => {}), 200);
    return () => {
      live = false;
      clearTimeout(t);
    };
  }, [q]);
  const run = async (text = q, f = filter) => {
    const s = text.trim();
    if (!s) return;
    const me = ++turn.current;
    setQ(s);
    setBusy(true);
    // The same search as before shows its last answer while the new one is on its way.
    const kept = `find:${f}:${s.toLowerCase()}`;
    const old = await read<SearchResultBundle>(kept);
    if (me !== turn.current) return;
    if (old) setRes(old.v), setSugs([]);
    try {
      const r = await bridge().music.search(s, f);
      write(kept, r);
      if (me !== turn.current) return;
      setRes(r);
      setSugs([]);
      e.setVault(await bridge().vault.recordSearch(s));
    } catch {
      if (me === turn.current) e.notify(old ? 'You’re offline. These are the results from last time.' : 'Search didn’t get through. Check your connection.');
    } finally {
      if (me === turn.current) setBusy(false);
    }
  };
  useEffect(() => {
    if (asked) void run(asked);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [asked]);
  // Results come up by themselves once you pause.
  useEffect(() => {
    const s = q.trim();
    if (s.length < 3) return;
    const id = setTimeout(() => s === input.current?.value.trim() && document.activeElement === input.current && void run(s), 650);
    return () => clearTimeout(id);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [q]);
  const voice = () => {
    const Rec = (window as any).SpeechRecognition || (window as any).webkitSpeechRecognition;
    if (!Rec) return e.notify('Voice search isn’t available here');
    try {
      const r = new Rec();
      r.lang = 'en-IN';
      r.onresult = (ev: any) => ev?.results?.[0]?.[0]?.transcript && void run(ev.results[0][0].transcript);
      r.onerror = () => e.notify('Couldn’t hear you. Try typing instead.');
      r.start();
      e.notify('Listening');
    } catch {
      e.notify('Voice search isn’t available here');
    }
  };
  say.current = voice;
  const recent = e.vault?.recentSearches || [];
  const top = res?.topResult || null;
  const other = res ? [...res.albums, ...res.playlists] : [];
  const nothing = res && !res.songs.length && !other.length && !res.artists.length && !top;
  const songs = res?.songs || [];
  const likely = top?.track || songs[0];
  useEffect(() => {
    // Only once you've stopped typing and are looking at the answers.
    const t = setTimeout(() => soon(likely), 1200);
    return () => clearTimeout(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [likely?.id]);

  const box = (
    <div className="mb-5">
      <h1 className="hk surface m-0 mb-4 text-[clamp(34px,4vw,48px)]">Search</h1>
      <label data-tour="search_field" className="field card flex h-[54px] items-center gap-3 pl-4 pr-1.5">
        <Water level={busy ? '78%' : q ? '46%' : '30%'} />
        <Icon name="search" size={20} className="ink2 flex-none" />
        <input
          ref={input}
          value={q}
          onChange={(ev) => {
            const v = ev.target.value;
            setQ(v);
            if (!v) {
              turn.current++;
              setRes(null);
              setBusy(false);
            }
          }}
          onKeyDown={(ev) => ev.key === 'Enter' && now()}
          enterKeyHint="search"
          placeholder="Songs, artists, albums or playlists"
          aria-label="Search songs, artists, albums and playlists"
          className="h-full min-w-0 flex-1 bg-transparent text-[17px] font-medium outline-none"
          autoComplete="off"
          spellCheck={false}
        />
        {q ? <IconBtn icon="close" label="Clear" size={42} iconSize={18} onClick={() => (turn.current++, setQ(''), setRes(null), setBusy(false), input.current?.focus())} /> : <IconBtn icon="mic" label="Search by voice" size={42} iconSize={20} onClick={voice} />}
      </label>
      {sugs.length > 0 && !busy && q.trim() !== (res ? q : '') && (
        <div className="mt-3 flex flex-wrap gap-2">
          {sugs.slice(0, compact ? 5 : 8).map((s, i) => (
            <button key={s} className="surface btn btn-soft h-[36px] rounded-[11px] px-3.5 text-[14.5px] font-medium" style={{ ['--i' as string]: i }} onClick={() => now(s)}>
              {s}
            </button>
          ))}
        </div>
      )}
    </div>
  );
  if (!res)
    return (
      <div>
        {box}
        {busy ? (
          <SkRows count={7} />
        ) : (
          <>
            {recent.length > 0 && !q && (
              <div className="mb-8 flex flex-wrap items-center gap-2">
                {recent.slice(0, compact ? 6 : 12).map((r, i) => (
                  <span key={r.query} className="surface btn-soft inline-flex h-[36px] items-center rounded-[11px] pl-3.5" style={{ ['--i' as string]: i }}>
                    <button className="btn text-[14.5px] font-medium" onClick={() => now(r.query)}>
                      {r.query}
                    </button>
                    <button aria-label={`Forget ${r.query}`} className="grid h-[36px] w-9 place-items-center ink3" onClick={() => void bridge().vault.removeRecentSearch(r.query).then(e.setVault)}>
                      <Icon name="close" size={13} />
                    </button>
                  </span>
                ))}
                <button className="press h-[36px] px-2 text-[14.5px] ink2" onClick={() => void bridge().vault.clearRecentSearches().then(e.setVault)}>
                  Forget all
                </button>
              </div>
            )}
            {e.moodCategories.length > 0 && <h2 className="hk m-0 mb-3 text-[22px]">Browse</h2>}
            <div className="moods">
              {e.moodCategories.map((c, i) => (
                <Mood key={c.id} i={i} label={c.title} onClick={() => nav.go({ name: 'detail', view: { kind: 'category', browseId: c.browseId, params: c.params, title: c.title } })} />
              ))}
            </div>
            <PublicShelf />
          </>
        )}
      </div>
    );
  const filters = <Segmented value={filter} onChange={(f) => (setFilter(f), void run(q, f))} options={FILTERS} className="mb-4 max-w-full" />;
  if (nothing)
    return (
      <div>
        {box}
        {filters}
        <Empty icon="search" title="Nothing came up" body="Try fewer words, or another spelling." />
      </div>
    );
  return (
    <div style={{ opacity: busy ? 0.5 : 1, transition: 'opacity .3s' }}>
      {box}
      {filters}
      {top ? (
        <Album
          key={top.id}
          id={top.id}
          art={top.artworkUrl}
          title={top.kind === 'track' ? splitTitle(top.title)[0] : top.title}
          sub={top.subtitle}
          actions={
            <>
              <PlayDrop playing={!!top.track && e.currentTrack?.id === top.track.id && e.isPlaying} onClick={() => (top.track && e.currentTrack?.id === top.track.id ? void e.togglePlay() : openShelfItem(top, nav, e, songs))} size={72} label={top.kind === 'track' ? `Play ${top.title}` : `Open ${top.title}`} />
              {top.track && (
                <Btn kind="cream" icon="radio" onClick={() => void e.radio(top.track!)}>
                  More like it
                </Btn>
              )}
            </>
          }
        >
          <Rows list={songs} from={`Search, ${q}`} />
        </Album>
      ) : (
        <Rows list={songs} from={`Search, ${q}`} />
      )}
      {res.artists.length > 0 && <Stream title="Artists" items={res.artists.slice(0, 14)} size={150} />}
      {other.length > 0 && <Stream title="Albums and playlists" items={other} />}
    </div>
  );
}

const stolen = (n: number) => (n === 1 ? 'Stolen once' : `Stolen ${n} times`);
export function PublicTile({ p, note }: { p: PublicPlaylistSummary; note?: string }) {
  const nav = useNav();
  return <CoverCard art={p.previewArt[0] || p.artworkUrl} seed={p.publicId} name={p.name} note={note || `${p.ownerName}, ${stolen(p.steals).toLowerCase()}`} onClick={() => nav.go({ name: 'public', id: p.publicId })} cover={<PublicCover p={p} className="h-full w-full" radius={13} />} />;
}
/** Playlists other people made public. Search them, or see which get stolen most. */
function PublicShelf() {
  const [q, setQ] = useState('');
  const [sort, setSort] = useState<'steals' | 'new'>('steals');
  const [asked, setAsked] = useState('');
  useEffect(() => {
    const t = setTimeout(() => setAsked(q), q ? 350 : 0);
    return () => clearTimeout(t);
  }, [q]);
  const kept = useKept<PublicPlaylistSummary[]>(`public:${sort}:${asked.toLowerCase()}`, () => bridge().cloud.publicPlaylists(asked, sort));
  const list = kept.data ?? (kept.error ? [] : null);
  if (!q && list && !list.length) return null;
  return (
    <section>
      <H right={<Segmented value={sort} onChange={setSort} options={[{ value: 'steals', label: 'Most stolen' }, { value: 'new', label: 'New' }]} />}>Playlists by other people</H>
      <Field value={q} onChange={setQ} placeholder="Find one by name, person or artist" icon="search" className="mb-4 max-w-[480px]" />
      {list?.length === 0 ? (
        <p className="text-[15.5px] ink2">No public playlists match that.</p>
      ) : (
        <div className="stream dry">
          {(list || []).map((p) => (
            <div key={p.publicId} className="surface w-[164px] flex-none">
              <PublicTile p={p} />
            </div>
          ))}
        </div>
      )}
    </section>
  );
}

// ------------------------------------------------------------------ album, artist, playlist, mood
interface Loaded {
  title: string;
  subtitle: string;
  artworkUrl?: string | null;
  tracks: Track[];
  artist?: ArtistDetail;
  category?: CategoryDetail;
}
export function DetailPage({ view }: { view: DetailView }) {
  const e = useEng();
  const nav = useNav();
  const menu = useMenu();
  const pm = usePlaylistMenu();
  const local = view.kind === 'playlist' ? e.vault?.playlists.find((p) => p.id === view.id) || null : null;
  // An album, artist or mood you've opened before is there at once, also without internet.
  const kept = useKept<Loaded>(
    view.kind === 'playlist' ? null : `page:${view.kind}:${view.browseId}:${view.kind === 'category' ? view.params || '' : ''}`,
    async () => {
      if (view.kind === 'collection') {
        const c = await bridge().music.getBrowseCollection(view.browseId);
        return { title: c.title || view.title || '', subtitle: c.subtitle, artworkUrl: c.artworkUrl || view.artworkUrl, tracks: c.tracks };
      }
      if (view.kind === 'artist') {
        const a = await bridge().music.getArtistDetail(view.browseId);
        return { title: a.name, subtitle: a.subscriberCount ? `${a.subscriberCount} subscribers` : '', artworkUrl: a.artworkUrl, tracks: a.topTracks, artist: a };
      }
      const c = await bridge().music.getCategoryDetail((view as { browseId: string }).browseId, (view as { params?: string | null }).params, 'title' in view ? view.title : undefined);
      return { title: c.title || ('title' in view ? view.title : '') || '', subtitle: '', tracks: [], category: c };
    },
    30 * 60_000
  );
  useRefresh(view.kind === 'playlist' ? (local?.sourceProvider ? () => e.freshen(local.id) : null) : () => kept.reload());
  // A playlist edited together: pick up what the others added since last time.
  useEffect(() => {
    if (local?.sourceProvider === 'shared') void e.freshen(local.id);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [local?.id]);
  const d: Loaded | null = local ? { title: local.name, subtitle: local.description || '', tracks: local.tracks, artworkUrl: local.artworkUrl } : kept.data;
  if (view.kind === 'playlist' && !local) return <Empty icon="library" title="This playlist is gone" body="It may have been deleted on another device." action="Back to your library" onAction={() => nav.go({ name: 'library' })} />;
  if (kept.error) return <Empty icon="wifiOff" title="This didn’t load" body="Check your connection, then try again." action="Try again" onAction={kept.reload} />;
  if (view.kind === 'category')
    return (
      <div>
        <Title>{d?.title || view.title}</Title>
        {d ? d.category?.shelves.map((s) => <Stream key={s.id} title={s.title} items={s.items} />) : <SkRows count={6} />}
      </div>
    );
  const early = 'artworkUrl' in view ? view.artworkUrl || null : null;
  const tracks = d?.tracks || [];
  const total = tracks.reduce((s, t) => s + (t.durationMs || 0), 0);
  const online = tracks.filter((t) => t.sourceType === 'STREAM');
  const off = online.filter((t) => e.dlSet.has(t.id)).length;
  const from = d?.title;
  const mine = tracks.some((x) => x.id === e.currentTrack?.id) && e.playingFrom === from;
  const art = local ? (local.artworkUrl && !local.artworkUrl.startsWith('groove-cover:') ? local.artworkUrl : tracks[0]?.artworkUrl) : d?.artworkUrl || early;
  return (
    <>
      <Album
        id={view.kind === 'playlist' ? view.id : view.browseId}
        art={art}
        round={view.kind === 'artist'}
        title={d?.title || ('title' in view ? view.title : '') || ' '}
        sub={
          <>
            {[d?.subtitle?.replace(/ [•·] /g, ', '), tracks.length ? songCount(tracks.length) : null, total ? fmtLong(total) : null].filter(Boolean).join(', ')}
            {local?.sourceProvider === 'shared' ? '. Edited together.' : local?.sourceProvider === 'blend' ? '. Changes every week.' : local?.lastSyncedAt ? `, refreshed ${relTime(local.lastSyncedAt)}` : ''}
            {view.kind === 'artist' && d && (
              <span className="mt-3 block">
                <FollowArtistButton artist={{ id: view.browseId, name: d.title, artworkUrl: d.artworkUrl || null }} />
              </span>
            )}
          </>
        }
        actions={
          tracks.length > 0 && (
            <>
              <PlayDrop playing={mine && e.isPlaying} buffering={mine && e.isBuffering} onClick={() => (mine ? void e.togglePlay() : e.playAll(tracks, false, from))} size={76} label={mine && e.isPlaying ? 'Pause' : 'Play all'} />
              <Btn kind="cream" icon="shuffle" onClick={() => e.playAll(tracks, true, from)}>
                Shuffle
              </Btn>
              {online.length > 0 && <Fill have={off} of={online.length} onClick={() => void e.bulkDownload(tracks)} />}
              {local && <IconBtn icon="more" label="More for this playlist" size={48} onClick={(ev) => menu((ev.currentTarget as HTMLElement).getBoundingClientRect(), pm.items(local))} />}
              {!local && view.kind === 'collection' && view.browseId.startsWith('MPRE') && <SaveAlbum id={view.browseId} title={d!.title} artist={d!.subtitle?.split(/ [•·] /).find((x) => !/^(album|single|ep|\d{4})$/i.test(x.trim())) || tracks[0]?.artist || ''} year={d!.subtitle?.match(/\b(19|20)\d\d\b/)?.[0]} artworkUrl={d!.artworkUrl} />}
              {!local && view.kind === 'collection' && !view.browseId.startsWith('MPRE') && (
                <Btn
                  kind="cream"
                  icon="add"
                  onClick={async () => {
                    const pl = await e.createPlaylist(d!.title);
                    if (!pl) return;
                    e.setVault(await bridge().vault.addTracksToPlaylist(pl.id, tracks));
                    e.notify(`${d!.title} is in your library`, 'Open', () => nav.go({ name: 'detail', view: { kind: 'playlist', id: pl.id } }));
                  }}
                >
                  Keep it
                </Btn>
              )}
            </>
          )
        }
        extra={local && <Public playlist={local} />}
      >
        {!d ? (
          <SkRows count={9} />
        ) : tracks.length ? (
          <SongList
            list={tracks}
            from={from}
            onRemoveMany={
              local?.isEditable
                ? async (ts) => {
                    const back = [...local.tracks];
                    const out = new Set(ts.map((t) => t.id));
                    e.setVault(await bridge().vault.setPlaylistTracks(local.id, local.tracks.filter((t) => !out.has(t.id))));
                    e.notify(`Took out ${songCount(ts.length)}`, 'Undo', () => void bridge().vault.setPlaylistTracks(local.id, back).then(e.setVault));
                  }
                : undefined
            }
            onRemove={
              local?.isEditable
                ? async (t) => {
                    const back = [...local.tracks];
                    e.setVault(await bridge().vault.removeTrackFromPlaylist(local.id, t.id));
                    e.notify(`${splitTitle(t.title)[0]} is out of ${local.name}`, 'Undo', () => void bridge().vault.setPlaylistTracks(local.id, back).then(e.setVault));
                  }
                : undefined
            }
            onMove={local?.isEditable ? async (a, b) => e.setVault(await bridge().vault.reorderPlaylistTrack(local.id, a, b)) : undefined}
          />
        ) : (
          local && <Empty icon="music" title="Nothing in here yet" body="Add songs from Search, or from any song’s menu." action="Find songs" onAction={() => nav.go({ name: 'explore' })} />
        )}
      </Album>
      {!!d?.artist?.albums?.length && <Stream title="Albums and singles" items={d.artist.albums} />}
      {pm.dialog}
    </>
  );
}

/** Keeps an album in the library as an album. */
function SaveAlbum({ id, title, artist, year, artworkUrl }: { id: string; title: string; artist: string; year?: string; artworkUrl?: string | null }) {
  const e = useEng();
  const saved = (e.vault?.savedAlbums || []).some((a) => a.id === id);
  return (
    <Btn
      kind={saved ? 'mocha' : 'cream'}
      icon={saved ? 'check' : 'add'}
      pressed={saved}
      onClick={async () => {
        e.setVault(await bridge().vault.saveAlbum({ id, title, artist, year, artworkUrl }, !saved));
        e.notify(saved ? `${title} is out of your library` : `${title} is in your library, under Albums`);
      }}
    >
      {saved ? 'In your library' : 'Keep it'}
    </Btn>
  );
}

/** Fills up as songs are saved to the device. */
function Fill({ have, of, onClick }: { have: number; of: number; onClick: () => void }) {
  const full = have >= of;
  return (
    <button onClick={onClick} disabled={full} title={full ? 'All saved on this device' : `Save all ${of} on this device`} aria-label={full ? 'All saved on this device' : 'Save all on this device'} className="card tap grid h-[44px] w-[44px] flex-none place-items-center !rounded-[13px]">
      <Water level={`${Math.round((have / Math.max(1, of)) * 100)}%`} />
      <Icon name={full ? 'check' : 'download'} size={19} />
    </button>
  );
}

function Public({ playlist }: { playlist: Playlist }) {
  const e = useEng();
  const [pub, setPub] = useState<PublicPlaylistSummary | null | undefined>(undefined);
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    let live = true;
    bridge()
      .cloud.myPublicPlaylists()
      .then((mine) => live && setPub(mine.find((m) => m.playlistId === playlist.id) || null))
      .catch(() => live && setPub(null));
    return () => {
      live = false;
    };
  }, [playlist.id]);
  if (!e.vault?.account.token || !playlist.isEditable || pub === undefined) return null;
  const flip = async () => {
    setBusy(true);
    try {
      if (pub) await bridge().cloud.unpublishPlaylist(playlist.id), setPub(null), e.notify('Only you can see this playlist now');
      else setPub(await bridge().cloud.publishPlaylist(playlist.id)), e.notify('Anyone on Groove can find this playlist and steal it');
    } catch (err) {
      e.notify(aiError(err));
    } finally {
      setBusy(false);
    }
  };
  return (
    <p className="m-0 mt-3 text-[14.5px] ink2">
      {pub ? `Public. ${stolen(pub.steals)}. ` : 'Only you can see this. '}
      <button className="font-semibold text-[var(--ink)] underline underline-offset-4" disabled={busy} onClick={() => void flip()}>
        {pub ? 'Make it private' : 'Make it public'}
      </button>
    </p>
  );
}

export function PublicPage({ id }: { id: string }) {
  const e = useEng();
  const nav = useNav();
  const kept = useKept<PublicPlaylist>(`public1:${id}`, () => bridge().cloud.publicPlaylist(id).catch((err) => Promise.reject(new Error(aiError(err)))));
  const pl = kept.data;
  const error = kept.error;
  const [busy, setBusy] = useState(false);
  const [got, setGot] = useState<string | null>(null);
  const [report, setReport] = useState(false);
  if (error) return <Empty icon="library" title="This playlist isn’t public any more" body={error} />;
  if (!pl) return <SkRows count={8} />;
  const steal = async () => {
    setBusy(true);
    try {
      const r = await bridge().cloud.stealPlaylist(pl.publicId);
      e.setVault(r.vault);
      setGot(r.playlistId);
      kept.put({ ...pl, steals: r.steals });
      e.notify(`${pl.name} is yours now`);
    } catch (err) {
      e.notify(aiError(err));
    } finally {
      setBusy(false);
    }
  };
  const mine = e.playingFrom === pl.name && pl.tracks.some((t) => t.id === e.currentTrack?.id);
  return (
    <>
      <Album
        id={pl.publicId}
        art={pl.tracks[0]?.artworkUrl}
        title={pl.name}
        sub={
          <>
            {pl.description && <span className="mb-1 block">{pl.description}</span>}
            By {pl.ownerName}, {songCount(pl.trackCount)}. {stolen(pl.steals)}
            {pl.trophies ? `, won ${pl.trophies === 1 ? 'a battle' : `${pl.trophies} battles`}` : ''}
            {pl.remixes ? `, remixed ${pl.remixes === 1 ? 'once' : `${pl.remixes} times`}` : ''}.
            {pl.remixOf && (
              <button className="mt-1 block font-semibold underline underline-offset-4" onClick={() => nav.go({ name: 'public', id: pl.remixOf!.publicId })}>
                Made from {pl.remixOf.name} by {pl.remixOf.ownerName}
              </button>
            )}
          </>
        }
        actions={
          <>
            <PlayDrop playing={mine && e.isPlaying} onClick={() => (mine ? void e.togglePlay() : e.playAll(pl.tracks, false, pl.name))} size={76} label="Play all" />
            {!pl.isMine &&
              (got ? (
                <Btn kind="cream" icon="check" onClick={() => nav.go({ name: 'detail', view: { kind: 'playlist', id: got } })}>
                  Open your copy
                </Btn>
              ) : (
                <Btn icon="download" loading={busy} onClick={() => void steal()}>
                  Steal it
                </Btn>
              ))}
            {!pl.isMine && (
              <Btn kind="ghost" size="sm" onClick={() => setReport(true)}>
                Report
              </Btn>
            )}
          </>
        }
      >
        <Rows list={pl.tracks} from={pl.name} />
      </Album>
      <ReportDialog open={report} userId="" name={pl.name} content={{ kind: 'playlist', id: pl.publicId }} onClose={() => setReport(false)} />
      {!!pl.remixList?.length && (
        <section>
          <H>What people made from it</H>
          <div className="stream dry">
            {pl.remixList.map((r) => (
              <div key={r.publicId} className="w-[164px] flex-none">
                <PublicTile p={r} note={`By ${r.ownerName}`} />
              </div>
            ))}
          </div>
        </section>
      )}
    </>
  );
}

// ------------------------------------------------------------------ library
const SORTS: { v: LibrarySortOrder; l: string }[] = [
  { v: 'RECENT', l: 'Newest first' },
  { v: 'TITLE', l: 'By title' },
  { v: 'ARTIST', l: 'By artist' },
  { v: 'DURATION', l: 'Longest first' },
];
function sorted(list: Track[], s: LibrarySortOrder) {
  const l = [...list];
  if (s === 'TITLE') l.sort((a, b) => a.title.localeCompare(b.title));
  else if (s === 'ARTIST') l.sort((a, b) => a.artist.localeCompare(b.artist));
  else if (s === 'DURATION') l.sort((a, b) => b.durationMs - a.durationMs);
  else l.sort((a, b) => (b.addedAt || 0) - (a.addedAt || 0));
  return l;
}

export function usePlaylistMenu() {
  const e = useEng();
  const nav = useNav();
  const [del, setDel] = useState<Playlist | null>(null);
  const [moving, setMoving] = useState<Playlist | null>(null);
  const items = (p: Playlist) =>
    [
      { label: 'Play', icon: 'play' as const, onClick: () => e.playAll(p.tracks, false, p.name) },
      p.sourceProvider === 'youtube' || p.sourceProvider === 'spotify'
        ? {
            label: `Refresh from ${sourceLabel(p)}`,
            icon: 'refresh' as const,
            onClick: async () => {
              try {
                const r = await bridge().accounts.refreshPlaylist(p.id);
                e.setVault(r.vault);
                e.notify(`${p.name}: found ${r.result.matched} of ${r.result.total} songs`);
              } catch (err: any) {
                e.notify(err?.message || 'Couldn’t refresh this playlist');
              }
            },
          }
        : null,
      { label: 'Save on this device', icon: 'download' as const, onClick: () => void e.bulkDownload(p.tracks) },
      { label: 'Invite people to edit', icon: 'users' as const, onClick: () => void e.sharePlaylist(p) },
      { label: 'Send to a friend', icon: 'share' as const, onClick: () => nav.sendToFriend({ kind: 'playlist', playlist: p }) },
      p.isEditable
        ? {
            label: 'Remove repeats',
            icon: 'sparkle' as const,
            onClick: async () => {
              const r = await bridge().vault.removeDuplicatesFromPlaylist(p.id);
              e.setVault(r.vault);
              e.notify(r.removedCount ? `Took out ${r.removedCount} repeated songs` : 'No song is in there twice');
            },
          }
        : null,
      p.isEditable ? { label: 'Move to a folder', icon: 'folder' as const, onClick: () => setMoving(p) } : null,
      p.isEditable ? { label: 'Name and cover', icon: 'edit' as const, onClick: () => nav.editPlaylist(p) } : null,
      p.isEditable ? { label: 'Delete', icon: 'trash' as const, onClick: () => setDel(p), danger: true } : null,
    ].filter(Boolean) as { label: string; icon: any; onClick: () => void; danger?: boolean }[];
  const dialog = (
    <>
    <FolderDialog playlist={moving} onClose={() => setMoving(null)} />
    <Confirm
      open={!!del}
      danger
      title={`Delete ${del?.name}?`}
      body="It goes from all your devices. The songs themselves stay."
      confirm="Delete"
      onConfirm={async () => {
        if (!del) return;
        e.setVault(await bridge().vault.deletePlaylist(del.id));
        e.notify('Playlist deleted');
      }}
      onClose={() => setDel(null)}
    />
    </>
  );
  return { items, dialog };
}

/** Puts a playlist in a folder, in a new one, or back on the shelf. */
function FolderDialog({ playlist, onClose }: { playlist: Playlist | null; onClose: () => void }) {
  const e = useEng();
  const [name, setName] = useState('');
  useEffect(() => setName(''), [playlist]);
  if (!playlist) return null;
  const folders = e.vault?.folders || [];
  const now = folders.find((f) => f.playlistIds.includes(playlist.id));
  const put = async (f: { id: string; name: string; playlistIds: string[] } | null) => {
    if (f) e.setVault(await bridge().vault.saveFolder({ ...f, playlistIds: [...f.playlistIds, playlist.id] }));
    else if (now) e.setVault(await bridge().vault.saveFolder({ ...now, playlistIds: now.playlistIds.filter((id) => id !== playlist.id) }));
    e.notify(f ? `${playlist.name} is in ${f.name}` : `${playlist.name} is out of the folder`);
    onClose();
  };
  const make = () => name.trim() && void put({ id: `fo_${Date.now()}`, name: name.trim(), playlistIds: [] });
  return (
    <Modal open onClose={onClose} title={`Where should ${playlist.name} go?`} width={440}>
      <div className="mb-3 flex items-center gap-2.5">
        <Field value={name} onChange={setName} placeholder="A new folder" icon="folder" className="flex-1" onEnter={make} />
        {name.trim() && <Btn onClick={make}>Make it</Btn>}
      </div>
      {folders.map((f) => (
        <button key={f.id} disabled={f.id === now?.id} className="line flex w-full items-center gap-3 py-3 text-left" style={{ opacity: f.id === now?.id ? 0.5 : 1 }} onClick={() => void put(f)}>
          <Icon name="folder" size={20} />
          <b className="min-w-0 flex-1 truncate1 text-[16.5px] font-semibold">{f.name}</b>
          <span className="text-[14.5px] ink2">{f.id === now?.id ? 'It’s here' : `${f.playlistIds.length} playlists`}</span>
        </button>
      ))}
      {now && (
        <Btn kind="ghost" className="mt-3" onClick={() => void put(null)}>
          Take it out of {now.name}
        </Btn>
      )}
    </Modal>
  );
}

const EMPTY: Partial<Record<LibFilter, [string, string]>> = {
  liked: ['No liked songs yet', 'Tap the heart on any song and it lands here.'],
  downloads: ['Nothing saved on this device', 'Save songs or whole playlists to play them without internet.'],
  local: 'GrooveNative' in window ? ['No music files yet', 'Add songs you have as files, and they play here like any other.'] : ['No music files yet', 'Pick a folder on this PC and Groove keeps up with it.'],
  repeat: ['Nothing on repeat', 'Songs you play again and again collect here.'],
};
const onPhone = 'GrooveNative' in window;
export function LibraryPage({ filter = 'playlists', folder }: { filter?: LibFilter; folder?: string }) {
  const e = useEng();
  const nav = useNav();
  const menu = useMenu();
  const itemMenu = useItemMenu();
  const compact = useCompact();
  const pm = usePlaylistMenu();
  const v = e.vault!;
  const [sort, setSortNow] = useState<LibrarySortOrder>(() => (localStorage.getItem('groove.sort') as LibrarySortOrder) || 'RECENT');
  const setSort = (s: LibrarySortOrder) => (localStorage.setItem('groove.sort', s), setSortNow(s));
  useRefresh(() => bridge().cloud.syncNow().then(e.setVault));
  const [q, setQ] = useState('');
  const folders = v.folders || [];
  const inside = folder ? folders.find((f) => f.id === folder) : null;
  const repeat = useMemo(() => {
    const c = new Map<string, number>();
    for (const h of v.listeningHistory) c.set(h.trackId, (c.get(h.trackId) || 0) + 1);
    const by = new Map<string, Track>();
    for (const t of [...v.likedTracks, ...v.downloadedTracks, ...v.localTracks, ...v.playlists.flatMap((p) => p.tracks)]) by.set(t.id, t);
    return [...c].filter(([, n]) => n > 1).sort((a, b) => b[1] - a[1]).map(([id]) => by.get(id)).filter(Boolean).slice(0, 40) as Track[];
  }, [v]);
  const raw = filter === 'liked' ? v.likedTracks : filter === 'downloads' ? v.downloadedTracks : filter === 'local' ? v.localTracks : filter === 'repeat' ? repeat : [];
  const list = useMemo(() => (filter === 'repeat' ? raw : sorted(raw, sort)), [raw, sort, filter]);
  const put = useMemo(() => new Set(folders.flatMap((f) => f.playlistIds)), [folders]);
  const pls = useMemo(() => v.playlists.filter((p) => (inside ? inside.playlistIds.includes(p.id) : !put.has(p.id))).sort((a, b) => (sort === 'TITLE' ? a.name.localeCompare(b.name) : b.updatedAt - a.updatedAt)), [sort, v.playlists, inside, put]);
  const tabs: { value: LibFilter; label: string }[] = [
    { value: 'playlists', label: 'Playlists' },
    ...(v.savedAlbums?.length ? [{ value: 'albums' as LibFilter, label: 'Albums' }] : []),
    { value: 'liked', label: 'Liked' },
    { value: 'repeat', label: 'On repeat' },
    { value: 'downloads', label: 'Offline' },
    { value: 'local', label: 'Files' },
    ...(v.account.token ? [{ value: 'artists' as LibFilter, label: 'Artists' }] : []),
  ];
  const name = tabs.find((t) => t.value === filter)?.label;
  const addFolder = async () => e.setVault(await bridge().local.pickAndAddFolder());
  return (
    <div>
      <Title
        right={
          <Btn icon="add" onClick={() => nav.editPlaylist(null)}>
            New playlist
          </Btn>
        }
      >
        {inside ? inside.name : 'Library'}
      </Title>
      <Field value={q} onChange={setQ} placeholder="Find anything in your library" icon="search" className="mb-4 max-w-[520px]" trailing={q ? <IconBtn icon="close" label="Clear" size={32} iconSize={14} onClick={() => setQ('')} /> : undefined} />
      {q.trim() ? <Found q={q} /> : <>
      <div className={cx('mb-5 flex items-center justify-between gap-2', !compact && 'flex-wrap')}>
        <Segmented value={filter} onChange={(f) => nav.go({ name: 'library', filter: f })} options={tabs} className={compact ? 'min-w-0 flex-1 w-full' : ''} />
        {compact && <IconBtn icon="sort" label={`Order: ${SORTS.find((s) => s.v === sort)?.l}`} size={48} iconSize={20} className="btn-soft !rounded-[14px]" onClick={(ev) => menu((ev.currentTarget as HTMLElement).getBoundingClientRect(), SORTS.map((s) => ({ label: s.l, icon: s.v === sort ? ('check' as const) : ('sort' as const), onClick: () => setSort(s.v) })), <b className="text-[17px] font-semibold">In what order?</b>)} />}
        {!compact && <Btn kind="ghost" size="sm" icon="sort" onClick={() => menu({ left: innerWidth - 260, right: innerWidth - 40, top: 180, bottom: 210, width: 220, height: 30 } as DOMRect, SORTS.map((s) => ({ label: s.l, icon: s.v === sort ? ('check' as const) : ('sort' as const), onClick: () => setSort(s.v) })))}>
          {SORTS.find((s) => s.v === sort)?.l}
        </Btn>}
      </div>
      {e.bulkDl && !e.bulkDl.finished && (
        <Card level="40%" className="mb-5 max-w-[640px] p-4">
          <p className="m-0 mb-2.5 flex justify-between gap-4 text-[15.5px]">
            <span className="truncate1">Saving {e.bulkDl.currentTitle}</span>
            <span className="tnum ink2">
              {e.bulkDl.done} of {e.bulkDl.total}
            </span>
          </p>
          <Progress value={e.bulkDl.done / Math.max(1, e.bulkDl.total)} />
          <Btn kind="ghost" size="sm" className="mt-2" onClick={e.stopSaving}>
            Stop
          </Btn>
        </Card>
      )}
      {filter === 'local' && onPhone && v.localTracks.length > 0 && (
        <div className="mb-5 flex flex-wrap gap-2.5">
          <Btn kind="cream" size="sm" icon="add" onClick={() => void addFolder()}>
            Add from files
          </Btn>
          <Btn kind="cream" size="sm" icon="refresh" onClick={async () => (e.setVault(await bridge().local.scanAllFolders()), e.notify('Looked again'))}>
            Look again
          </Btn>
        </div>
      )}
      {filter === 'local' && !onPhone && !!v.settings.scannedFolders?.length && (
        <div className="mb-5 flex flex-wrap items-center gap-x-4 gap-y-2 text-[14.5px] ink2">
          {v.settings.scannedFolders.map((f) => (
            <span key={f} className="inline-flex items-center">
              <span className="max-w-[300px] truncate1">{f}</span>
              <IconBtn icon="close" label={`Stop watching ${f}`} size={30} iconSize={13} onClick={async () => e.setVault(await bridge().local.removeFolder(f))} />
            </span>
          ))}
          <Btn kind="cream" size="sm" icon="folder" onClick={() => void addFolder()}>
            Add a folder
          </Btn>
          <Btn kind="cream" size="sm" icon="refresh" onClick={async () => (e.setVault(await bridge().local.scanAllFolders()), e.notify('Looked through your folders again'))}>
            Look again
          </Btn>
        </div>
      )}
      {filter === 'artists' ? (
        <FollowedArtistsView />
      ) : filter === 'albums' ? (
        <div className="tiles">
          {(v.savedAlbums || []).map((a, i) => (
            <CoverCard key={a.id} art={a.artworkUrl} seed={a.id} className="surface" style={{ ['--i' as string]: Math.min(i, 12) }} name={a.title} note={[a.artist, a.year].filter(Boolean).join(', ')} onContextMenu={(at) => itemMenu(at, { kind: 'album', id: a.id, browseId: a.id, title: a.title, subtitle: a.artist, artworkUrl: a.artworkUrl })} onClick={() => nav.go({ name: 'detail', view: { kind: 'collection', browseId: a.id, title: a.title, artworkUrl: a.artworkUrl } })} />
          ))}
        </div>
      ) : filter === 'playlists' ? (
        <>
          {inside && (
            <div className="mb-4 flex flex-wrap gap-2.5">
              <Btn kind="cream" size="sm" icon="chevronLeft" onClick={() => nav.go({ name: 'library', filter: 'playlists' })}>
                All playlists
              </Btn>
              {pls.length > 0 && (
                <Btn kind="cream" size="sm" icon="shuffle" onClick={() => e.playAll(pls.flatMap((p) => p.tracks).filter((t, i, l) => l.findIndex((x) => x.id === t.id) === i), true, inside.name)}>
                  Shuffle them all
                </Btn>
              )}
              <Btn
                kind="ghost"
                size="sm"
                icon="trash"
                onClick={async () => {
                  e.setVault(await bridge().vault.deleteFolder(inside.id));
                  e.notify('Folder gone. The playlists are back with the others.', 'Undo', () => void bridge().vault.saveFolder(inside).then(e.setVault));
                  nav.go({ name: 'library', filter: 'playlists' });
                }}
              >
                Remove this folder
              </Btn>
            </div>
          )}
          {!inside && folders.length > 0 && (
            <div className="mb-4 grid gap-2.5" style={{ gridTemplateColumns: 'repeat(auto-fill,minmax(200px,1fr))' }}>
              {folders.map((f, i) => (
                <Card key={f.id} as="button" level={`${Math.min(80, 24 + f.playlistIds.length * 9)}%`} tone={TONES[i % TONES.length]} className="surface flex items-center gap-3 p-4 text-left" onClick={() => nav.go({ name: 'library', filter: 'playlists', folder: f.id })}>
                  <Icon name="folder" size={22} />
                  <span className="min-w-0 flex-1">
                    <b className="block truncate1 text-[16.5px] font-semibold">{f.name}</b>
                    <span className="text-[14px] ink2">{f.playlistIds.filter((id) => v.playlists.some((p) => p.id === id)).length} playlists</span>
                  </span>
                </Card>
              ))}
            </div>
          )}
          <div className="tiles">
            {pls.map((p, i) => {
              const s = p.tracks.filter((t) => t.sourceType === 'STREAM');
              const off = s.filter((t) => e.dlSet.has(t.id)).length;
              return <CoverCard key={p.id} art={p.artworkUrl || p.tracks[0]?.artworkUrl} seed={p.id} className="surface" style={{ ['--i' as string]: Math.min(i, 12) }} name={p.name} note={`${p.tracks.length} songs${off ? (off === s.length ? ', offline' : `, ${off} offline`) : ''}`} onClick={() => nav.go({ name: 'detail', view: { kind: 'playlist', id: p.id } })} onContextMenu={(at) => menu(at, pm.items(p), <MenuHead art={p.artworkUrl?.startsWith('groove-cover:') ? p.tracks[0]?.artworkUrl : p.artworkUrl || p.tracks[0]?.artworkUrl} seed={p.id} title={p.name} line={songCount(p.tracks.length)} />)} cover={<PlaylistThumb p={p} className="h-full w-full" radius={13} />} />;
            })}
          </div>
          <Card level="44%" className="mt-8 flex flex-wrap items-center gap-x-5 gap-y-4 p-5">
            <h2 className="hk m-0 min-w-[240px] flex-1 text-[21px] !leading-[1.2]">{pls.length ? 'Bring more over from Spotify, YouTube, Apple Music or JioSaavn' : 'Make a playlist, or bring yours over from Spotify, YouTube, Apple Music or JioSaavn'}</h2>
            <Btn kind={pls.length ? 'cream' : 'bronze'} icon="link" onClick={() => nav.go({ name: 'import', tab: 'link' })}>
              Paste a link
            </Btn>
            <Btn kind="cream" icon="download" onClick={() => nav.go({ name: 'import', tab: 'youtube' })}>
              YouTube Music
            </Btn>
          </Card>
        </>
      ) : list.length ? (
        <>
          <div className="mb-4 flex flex-wrap items-center gap-3">
            <PlayDrop playing={e.playingFrom === name && e.isPlaying} onClick={() => (e.playingFrom === name ? void e.togglePlay() : e.playAll(list, false, name))} size={60} label={`Play ${name}`} />
            <Btn kind="cream" icon="shuffle" onClick={() => e.playAll(list, true, name)}>
              Shuffle
            </Btn>
            <span className="text-[15px] ink2">
              {songCount(list.length)}, {fmtLong(list.reduce((s, t) => s + (t.durationMs || 0), 0))}
            </span>
            {filter === 'liked' && v.dislikedTracks.length > 0 && (
              <Btn kind="ghost" size="sm" onClick={() => nav.go({ name: 'disliked' })}>
                {v.dislikedTracks.length} disliked
              </Btn>
            )}
          </div>
          <SongList
            list={list}
            from={name}
            onRemoveMany={
              filter === 'liked'
                ? async (ts) => {
                    for (const t of ts) e.setVault(await bridge().vault.toggleLike(t));
                    e.notify(`Took ${songCount(ts.length)} out of Liked`);
                  }
                : filter === 'downloads'
                  ? async (ts) => {
                      for (const t of ts) e.setVault(await bridge().music.toggleOfflineDownload(t));
                      e.notify(`Freed up ${songCount(ts.length)}`);
                    }
                  : undefined
            }
          />
        </>
      ) : (
        <Empty icon="music" title={EMPTY[filter]?.[0] || ''} body={EMPTY[filter]?.[1]} action={filter === 'local' ? (onPhone ? 'Add from files' : 'Pick a folder') : 'Find songs'} onAction={() => (filter === 'local' ? void addFolder() : nav.go({ name: 'explore' }))} />
      )}
      </>}
      {pm.dialog}
    </div>
  );
}

/** Everything of yours that matches: playlists, albums, then songs. */
function Found({ q }: { q: string }) {
  const e = useEng();
  const nav = useNav();
  const v = e.vault!;
  const songs = useMemo(() => {
    const seen = new Set<string>();
    return [...v.likedTracks, ...v.playlists.flatMap((p) => p.tracks), ...v.downloadedTracks, ...v.localTracks].filter((t) => !seen.has(t.id) && seen.add(t.id) && matches(t, q));
  }, [v, q]);
  const has = (s: string) => s.toLowerCase().includes(q.trim().toLowerCase());
  const pls = v.playlists.filter((p) => has(p.name));
  const albums = (v.savedAlbums || []).filter((a) => has(a.title) || has(a.artist));
  if (!songs.length && !pls.length && !albums.length) return <Empty icon="search" title="Not in your library" body="It may still be out there." action="Search all music" onAction={() => nav.go({ name: 'explore', q })} />;
  return (
    <div className="mt-2">
      {(pls.length > 0 || albums.length > 0) && (
        <div className="tiles mb-5">
          {pls.slice(0, 12).map((p) => (
            <CoverCard key={p.id} art={p.artworkUrl || p.tracks[0]?.artworkUrl} seed={p.id} name={p.name} note={songCount(p.tracks.length)} cover={<PlaylistThumb p={p} className="h-full w-full" radius={13} />} onClick={() => nav.go({ name: 'detail', view: { kind: 'playlist', id: p.id } })} />
          ))}
          {albums.slice(0, 12).map((a) => (
            <CoverCard key={a.id} art={a.artworkUrl} seed={a.id} name={a.title} note={a.artist} onClick={() => nav.go({ name: 'detail', view: { kind: 'collection', browseId: a.id, title: a.title, artworkUrl: a.artworkUrl } })} />
          ))}
        </div>
      )}
      {songs.length > 0 && <Rows list={songs} from="Your library" />}
    </div>
  );
}

export function DislikedPage() {
  const e = useEng();
  const list = e.vault!.dislikedTracks;
  const [q, setQ] = useState('');
  const shown = list.filter((t) => !q || `${t.title} ${t.artist}`.toLowerCase().includes(q.toLowerCase()));
  const flip = async (ts: Track[]) => {
    for (const t of ts) e.setVault(await bridge().vault.toggleDislike(t));
  };
  return (
    <div>
      <Title
        note="These never turn up in your queue, radio or picks. Bring one back if you’ve changed your mind."
        right={
          list.length > 1 && (
            <Btn
              kind="cream"
              onClick={async () => {
                const all = [...list];
                await flip(all);
                e.notify(`${songCount(all.length)} back`, 'Undo', () => void flip(all));
              }}
            >
              Bring them all back
            </Btn>
          )
        }
      >
        Disliked
      </Title>
      {list.length > 6 && <Field value={q} onChange={setQ} placeholder="Find one" icon="search" className="mb-4 max-w-[460px]" />}
      {!list.length ? (
        <Empty icon="thumbDown" title="Nothing here" body="Songs you dislike sink down to this page." />
      ) : (
        <div className="rows">{shown.map((t, i) => (
          <div key={t.id} className={cx('card row surface flex h-[66px] items-center gap-3.5 px-2')} style={{ ['--i' as string]: Math.min(i, 12) }}>
            <img src={t.artworkUrl || ''} alt="" className="h-[50px] w-[50px] rounded-[12px] object-cover opacity-60" />
            <span className="min-w-0 flex-1">
              <span className="block truncate1 text-[16.5px] font-semibold">{splitTitle(t.title)[0]}</span>
              <span className="block truncate1 text-[14px] ink2">
                {t.artist}
                {t.dislikedAt ? `, ${relTime(t.dislikedAt)}` : ''}
              </span>
            </span>
            <Btn kind="cream" size="sm" onClick={async () => (await flip([t]), e.notify(`${splitTitle(t.title)[0]} is back`, 'Undo', () => void flip([t])))}>
              Bring back
            </Btn>
          </div>
        ))}</div>
      )}
    </div>
  );
}
