import React, { useEffect, useMemo, useRef, useState } from 'react';
import { flushSync } from 'react-dom';
import type { PublicJamRoom, PublicPlaylistSummary, Track } from '../../electron/types';
import { jamRooms } from '../engine/jam';
import { pauseSnippet, playSnippet, useSnippet } from '../engine/snippet';
import { keepPicture, Sheet } from './picture';
import { friendLink, Qr } from './qr';
import { aiError, duoPicks, findSong, personality, resolveSongs, type Personality } from '../engine/ai';
import { ago, agoText, asChatTrack, asTrack, cachedProfile, keptProfile, community, couldRetry, hoursText, isNetworkErr, lastLine, refreshBadges, social, socialError, syncNow, useBattlesCache, useBountiesCache, useChartsCache, useConversationsCache, useFeedCache, useFriendsCache, useNotificationsCache, useThreadCache, useTwinsCache, type Battle, type Bounty, type BountyAnswer, type Message, type Notice, type Person, type Profile, type Relation, type Suggestion, type Thread, type Anthem, type Conversation, type Quote, noticeRoute } from '../engine/social';
import { bridge, useEng } from '../engine/useEngine';
import { Icon } from '../ui/icons';
import { Art, Avatar, Confirm, cx, Empty, Modal, splitTitle, TextArea, useCompact, useMenu } from '../ui/kit';
import { useNav } from '../ui/nav';
import { ArtistGrid, ClipCard, PublicCover, ReportDialog, SongPicker } from './dialogs';
import { H, PublicTile, Title } from './pages';
import { Card, Glass, Water } from './card';
import { Btn, Field, IconBtn, PlayDrop, Segmented, Spinner } from './parts';
import { Send } from './rooms';
import { Row } from './rows';
import { ChatTop, clockOf, dayName, ToEnd, useAtEnd, Words, Writer } from './talk';
import { buzz, justHeld, touch, typeIn, useTouch } from './touch';
import { useRefresh } from './flow';

const Loading = () => (
  <div className="grid min-h-[34vh] place-items-center">
    <Spinner size={38} />
  </div>
);
const plural = (n: number, one: string, many = `${one}s`) => `${n} ${n === 1 ? one : many}`;

/** Friends share what's on by name; find that song and play it. */
async function playNamed(e: ReturnType<typeof useEng>, s: { title: string; artist: string }, who: string) {
  const t = await findSong({ title: s.title, artist: s.artist }).catch(() => null);
  if (t) void e.play(t, [t], 'USER', `What ${who} is playing`);
  else e.notify(`Couldn’t find ${splitTitle(s.title)[0]}`);
}

// ------------------------------------------------------------------ friends
/** A person on a card. Whoever is listening right now has more water in theirs. */
function PersonCard({ p, line, live, i, onOpen, children }: { p: Person; line?: React.ReactNode; live?: boolean; i: number; onOpen: () => void; children?: React.ReactNode }) {
  return (
    <Card level={live ? '66%' : '30%'} className="surface flex h-full flex-col items-center px-3 pb-4 pt-5 text-center" style={{ ['--i' as string]: Math.min(i, 14) }}>
      <button className="press flex max-w-full flex-col items-center" aria-label={`Open ${p.username}`} onClick={onOpen}>
        <Avatar name={p.username} argb={p.avatarColorArgb} size={72} online={live} />
        <b className="mt-3 max-w-full truncate1 text-[16.5px] font-semibold">{p.username}</b>
      </button>
      {line && <span className="line-clamp-2 text-[14px] leading-[1.3] ink2">{line}</span>}
      {children && <span className="mt-auto flex items-center gap-1 pt-3">{children}</span>}
    </Card>
  );
}

export function FriendsPage({ tab }: { tab?: 'friends' | 'requests' | 'find' | 'activity' }) {
  const e = useEng();
  const nav = useNav();
  const data = useFriendsCache();
  const news = useNotificationsCache();
  const feed = useFeedCache();
  const [error, setError] = useState('');
  const [q, setQ] = useState('');
  const [found, setFound] = useState<(Person & { relation: Relation; mutualFriends: number })[] | null>(null);
  const [maybe, setMaybe] = useState<Suggestion[]>([]);
  const [asked, setAsked] = useState<Set<string>>(new Set());
  const load = (now = false) => social.friends(now).then(() => setError('')).catch((err) => setError(socialError(err)));
  useRefresh(() => Promise.all([load(true), social.feed(true), social.suggestions(true).then(setMaybe), social.notifications(true)]));
  useEffect(() => {
    void load();
    void social.feed().catch(() => {});
    void social.suggestions().then(setMaybe).catch(() => {});
    void social.notifications().then((r) => (r?.unread ? social.readNotifications() : undefined)).then(() => refreshBadges()).catch(() => {});
    const id = setInterval(() => (void syncNow(true), void social.feed().catch(() => {})), 30_000);
    return () => clearInterval(id);
  }, []);
  useEffect(() => {
    if (q.trim().replace(/^@/, '').length < 2) return setFound(null);
    let live = true;
    const t = setTimeout(() => social.search(q).then((r) => live && setFound(r)).catch(() => live && setFound([])), 280);
    return () => {
      live = false;
      clearTimeout(t);
    };
  }, [q]);
  const act = async (action: string, p: Person, say?: string) => {
    try {
      const r = await social.friendAction(action, p.id);
      if (action === 'request') setAsked((s) => new Set(s).add(p.id));
      setFound((l) => l?.map((x) => (x.id === p.id ? { ...x, relation: r?.relation ?? x.relation } : x)) || null);
      if (say) e.notify(say);
      await load();
      void refreshBadges();
    } catch (err) {
      e.notify(socialError(err));
    }
  };
  const open = (id: string) => nav.go({ name: 'profile', id });
  const read = (n: Notice) => void dispatchEvent(new CustomEvent('groove:route', { detail: noticeRoute(n) }));
  const friends = [...(data?.friends || [])].sort((a, b) => Number(!!b.nowPlaying) - Number(!!a.nowPlaying) || Number(!!b.online) - Number(!!a.online));
  const [allNews, setAllNews] = useState(false);
  const [code, setCode] = useState(false);
  const every = (news || []).filter((n) => n.type !== 'friend_request');
  const fresh = every.slice(0, allNews ? 50 : 5);
  const myId = e.vault?.account.user?.id || '';
  const colourOf = new Map([...(data?.friends || []), ...(data?.incoming || [])].map((p) => [p.id, p.avatarColorArgb]));
  return (
    <div>
      <Title
        right={
          <span className="flex items-center gap-2.5 max-[859px]:w-[calc(100vw-32px)]">
            <Field value={q} onChange={setQ} placeholder="Find people by username" icon="search" className="min-w-0 flex-1 min-[860px]:w-[320px]" autoFocus={tab === 'find'} trailing={q ? <IconBtn icon="close" label="Clear" size={32} iconSize={14} onClick={() => setQ('')} /> : undefined} />
            <Btn kind="cream" icon="grid" onClick={() => setCode(true)}>
              My code
            </Btn>
          </span>
        }
      >
        Friends
      </Title>
      <Modal open={code} onClose={() => setCode(false)} title="Add me on Groove" width={400}>
        <div className="flex flex-col items-center gap-4 pb-2 text-center">
          <Qr text={friendLink(myId)} size={230} label="Your friend code" />
          <p className="m-0 max-w-[34ch] text-[15.5px] leading-[1.45] ink2">A friend points their camera at this and Groove opens on your profile. Or send them the link.</p>
          <Btn icon="copy" onClick={() => void navigator.clipboard.writeText(friendLink(myId)).then(() => e.notify('Link copied'))}>
            Copy my link
          </Btn>
        </div>
      </Modal>
      {found ? (
        found.length ? (
          <div className="people">
            {found.map((p, i) => (
              <PersonCard key={p.id} p={p} i={i} onOpen={() => open(p.id)} line={p.mutualFriends ? plural(p.mutualFriends, 'friend') + ' in common' : undefined}>
                {p.relation === 'friends' ? (
                  <span className="text-[14.5px] ink2">Friends</span>
                ) : p.relation === 'outgoing' || asked.has(p.id) ? (
                  <span className="text-[14.5px] ink2">Asked</span>
                ) : p.relation === 'incoming' ? (
                  <Btn size="sm" onClick={() => void act('accept', p, `You and ${p.username} are friends`)}>
                    Accept
                  </Btn>
                ) : p.relation === 'blocked' ? (
                  <span className="text-[14.5px] ink2">Blocked</span>
                ) : (
                  <Btn size="sm" onClick={() => void act('request', p)}>
                    Add
                  </Btn>
                )}
              </PersonCard>
            ))}
          </div>
        ) : (
          <Empty title={`No one called ${q.trim()}`} body="Check the spelling. Some people also choose not to be found." />
        )
      ) : (
        <>
          {data?.incoming.map((p) => (
            <Card key={p.id} level="60%" className="surface mb-3 flex flex-wrap items-center gap-3 p-4">
              <Avatar name={p.username} size={48} />
              <p className="m-0 min-w-0 flex-1 basis-[180px] text-[17px] font-semibold">{p.username} wants to be friends</p>
              <Btn onClick={() => void act('accept', p, `You and ${p.username} are friends`)}>Accept</Btn>
              <Btn kind="cream" onClick={() => void act('decline', p)}>
                No thanks
              </Btn>
            </Card>
          ))}
          {error && !data ? (
            <Empty title="Your friends didn’t load" body={error} action="Try again" onAction={() => void load()} />
          ) : !data ? (
            <Loading />
          ) : friends.length ? (
            <div className="people">
              {friends.map((f, i) => (
                <PersonCard key={f.id} p={f} i={i} live={!!f.nowPlaying} onOpen={() => open(f.id)} line={f.nowPlaying ? splitTitle(f.nowPlaying.title)[0] : f.online ? 'Around now' : undefined}>
                  {f.nowPlaying ? (
                    <Btn size="sm" kind="cream" icon="play" onClick={() => void playNamed(e, f.nowPlaying!, f.username)}>
                      Play it too
                    </Btn>
                  ) : (
                    <Btn size="sm" kind="cream" onClick={() => nav.go({ name: 'messages', with: f.id })}>
                      Message
                    </Btn>
                  )}
                </PersonCard>
              ))}
            </div>
          ) : (
            <Empty title="No friends here yet" body="Find someone by their username, or add a person below." />
          )}
          {maybe.length > 0 && (
            <section data-tour="friends_suggest">
              <H>People you might know</H>
              <div className="people">
                {maybe.map((p, i) => (
                  <PersonCard key={p.id} p={p} i={i} onOpen={() => open(p.id)} line={p.reason}>
                      <Btn size="sm" kind={asked.has(p.id) ? 'cream' : 'bronze'} disabled={asked.has(p.id)} onClick={() => void act('request', p)}>
                        {asked.has(p.id) ? 'Asked' : 'Add'}
                      </Btn>
                      <IconBtn icon="close" label={`Don’t suggest ${p.username}`} size={34} iconSize={14} onClick={() => (setMaybe((l) => l.filter((x) => x.id !== p.id)), void social.friendAction('dismiss_suggestion', p.id).catch(() => {}))} />
                  </PersonCard>
                ))}
              </div>
            </section>
          )}
          {!!data?.outgoing.length && (
            <p className="mt-6 text-[15px] ink2">
              Waiting for{' '}
              {data.outgoing.map((p, i) => (
                <React.Fragment key={p.id}>
                  {i ? ', ' : ''}
                  <button className="font-semibold text-[var(--ink)] underline underline-offset-4" onClick={() => open(p.id)}>
                    {p.username}
                  </button>
                </React.Fragment>
              ))}{' '}
              to answer.
            </p>
          )}
          <div className="grid gap-x-6 lg:grid-cols-2">
            {!!feed?.length && (
              <section>
                <H>What they’ve played</H>
                <div className="rows">
                {feed.slice(0, 14).map((it, i) => (
                  <div key={it.friend.id + it.track.id + i} className="card row surface flex h-[66px] items-center gap-3.5 px-2" style={{ ['--i' as string]: Math.min(i, 10) }}>
                    <button aria-label={`Play ${it.track.title}`} className="press h-[50px] w-[50px] flex-none" onClick={() => void e.play(asTrack(it.track), [asTrack(it.track)], 'USER', `${it.friend.username}’s music`)}>
                      <Art url={it.track.artworkUrl} seed={it.track.id || it.track.title} className="h-full w-full" radius={12} />
                    </button>
                    <span className="min-w-0 flex-1">
                      <b className="block truncate1 text-[16.5px] font-semibold">{splitTitle(it.track.title)[0]}</b>
                      <button className="block max-w-full truncate1 text-left text-[14px] ink2" onClick={() => open(it.friend.id)}>
                        {it.live ? `${it.friend.username}, right now` : `${it.friend.username}, ${agoText(it.at)}`}
                      </button>
                    </span>
                    {it.track.id && (
                      <IconBtn
                        icon="add"
                        label={`Add ${it.track.title} to what’s next`}
                        onClick={() => {
                          e.addToQueue(asTrack(it.track), true);
                          e.notify(`${splitTitle(it.track.title)[0]} is in your queue`);
                          void social.friendAction('snatch', it.friend.id, { track: it.track }).catch(() => {});
                        }}
                      />
                    )}
                  </div>
                ))}
                </div>
              </section>
            )}
            {fresh.length > 0 && (
              <section>
                <H right={every.length > 5 && <Btn kind="ghost" size="sm" onClick={() => setAllNews(!allNews)}>{allNews ? 'Show less' : 'See all'}</Btn>}>News for you</H>
                <div className="rows">
                {fresh.map((n, i) => (
                  <button key={n.id} className="card tap row surface flex min-h-[66px] w-full items-center gap-3.5 px-3 py-2 text-left" style={{ ['--i' as string]: i }} onClick={() => read(n)}>
                    <Avatar name={n.fromName || 'G'} argb={colourOf.get(n.fromUserId || '')} size={44} online={!n.readAt} />
                    <span className="min-w-0 flex-1">
                      <b className="block text-[16px] font-semibold">{n.title}</b>
                      <span className="block truncate1 text-[14px] ink2">{[n.body, agoText(n.createdAt)].filter(Boolean).join(', ')}</span>
                    </span>
                  </button>
                ))}
                </div>
              </section>
            )}
          </div>
        </>
      )}
    </div>
  );
}

/** What Groove AI makes of someone's listening, as a sentence you'd want to screenshot. */
export function Portrait({ userId, name }: { userId?: string; name?: string }) {
  const e = useEng();
  const [p, setP] = useState<Personality | null>(null);
  const [busy, setBusy] = useState(false);
  if (!e.aiOn) return null;
  return p ? (
    <Card level="62%" className="my-3 p-5">
      <p className="hk m-0 text-[clamp(28px,4vw,44px)] !leading-[1.05]" style={{ textWrap: 'balance' }}>
        {p.title}
      </p>
      {p.tagline && <p className="m-0 mt-2 max-w-[56ch] text-[16.5px] leading-[1.4]">{p.tagline}</p>}
      <p className="m-0 mt-2 text-[15px] ink2">{p.traits.join(', ')}</p>
      <Btn
        kind="cream"
        size="sm"
        icon="image"
        className="mt-4"
        loading={busy}
        onClick={async () => {
          setBusy(true);
          try {
            const s = await Sheet.in(e.vault?.likedTracks[0]?.artworkUrl || e.currentTrack?.artworkUrl);
            s.water(0.4, 5);
            s.text(name || e.vault?.account.user?.username || 'My music', 90, 190, 60, { weight: 600, alpha: 0.85 });
            let y = s.text(p.title, 84, 290, 150, { weight: 800, lines: 4 });
            if (p.tagline) y = s.text(p.tagline, 90, y + 30, 56, { weight: 500, lines: 5, alpha: 0.92 });
            let at = Math.max(y + 70, 1240);
            for (const x of p.traits) at = s.text(x, 90, at, 50, { weight: 600, lines: 2 }) + 18;
            s.sign('What my music says about me');
            if (await keepPicture(s, 'groove-my-music.png')) e.notify('Picture saved');
          } catch {
            e.notify('The picture didn’t come out. Try again.');
          } finally {
            setBusy(false);
          }
        }}
      >
        Save as a picture
      </Btn>
    </Card>
  ) : (
    <p className="m-0 my-4 px-1 text-[15.5px] ink2">
      {name ? `What does ${name}’s music say about them? ` : 'What does your music say about you? '}
      <button
        disabled={busy}
        className="font-semibold text-[var(--ink)] underline underline-offset-4"
        onClick={async () => {
          setBusy(true);
          await personality(userId).then(setP).catch((err) => e.notify(aiError(err)));
          setBusy(false);
        }}
      >
        {busy ? 'Listening back' : 'Ask Groove AI'}
      </button>
    </p>
  );
}

export function ProfilePage({ id }: { id: string }) {
  const compact = useCompact();
  const e = useEng();
  const nav = useNav();
  const menu = useMenu();
  const [p, setP] = useState<Profile | null>(() => cachedProfile(id));
  const [error, setError] = useState('');
  const [editing, setEditing] = useState(false);
  const [bio, setBio] = useState('');
  const [name, setName] = useState('');
  const [colour, setColour] = useState(0);
  const [saving, setSaving] = useState(false);
  const [picking, setPicking] = useState(false);
  const [sure, setSure] = useState<'remove' | 'block' | null>(null);
  const [report, setReport] = useState(false);
  const load = (force = false) => social.profile(id, force).then((r) => (setP(r), setBio(r.user.bio), setError(''))).catch(async (err) => !(await keptProfile(id)) && setError(socialError(err)));
  useEffect(() => {
    setP(cachedProfile(id));
    setBio(cachedProfile(id)?.user.bio || '');
    setError('');
    void keptProfile(id).then((k) => k && k.user.id === id && setP((now) => now || k));
    void load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);
  if (error) return <Empty title="This profile isn’t available" body={error} />;
  if (!p) return <Loading />;
  const who = p.user.username;
  const me = p.relation === 'self';
  const act = async (action: string, say?: string) => {
    try {
      await social.friendAction(action, p.user.id);
      if (say) e.notify(say);
      await load(true);
      void refreshBadges();
    } catch (err) {
      e.notify(socialError(err));
    }
  };
  const facts = [
    plural(p.friendCount, 'friend'),
    p.mutualFriends.count ? `${p.mutualFriends.count} in common` : '',
    p.blend ? `${p.blend.matchPercent}% like you` : '',
    p.curator?.badge || '',
    p.curator?.steals ? `playlists stolen ${p.curator.steals} times` : '',
    p.curator?.bountyPoints ? `${p.curator.bountyPoints} points for finding songs` : '',
  ].filter(Boolean);
  return (
    <div>
      <Card level="46%" className="flex flex-wrap items-center gap-x-6 gap-y-4 p-5">
        <Avatar name={(editing && name) || who} argb={editing ? colour : p.user.avatarColorArgb} size={Math.min(124, innerWidth * 0.24)} online={!!p.nowPlaying} />
        <div className="min-w-0 flex-1 basis-[240px]">
          <h1 className="hk m-0 break-words text-[clamp(30px,4vw,46px)]">{who}</h1>
          {editing ? (
            <div className="mt-3 max-w-[520px]">
              <Field value={name} onChange={(v) => setName(v.slice(0, 32))} placeholder="Your name" className="mb-3" />
              <div className="mb-3 flex flex-wrap gap-2.5" role="radiogroup" aria-label="Colour of your picture">
                {AVATAR_COLOURS.map(([argb, label]) => (
                  <button key={argb} type="button" role="radio" aria-checked={colour === argb} aria-label={label} title={label} onClick={() => setColour(argb)} className="press rounded-full p-[3px]" style={{ boxShadow: colour === argb ? '0 0 0 2.5px var(--ink)' : undefined }}>
                    <Avatar name={name || who} argb={argb} size={40} />
                  </button>
                ))}
              </div>
              <TextArea value={bio} onChange={setBio} rows={2} placeholder="A line about you and your music" />
              <div className="mt-3 flex gap-3">
                <Btn
                  loading={saving}
                  disabled={name.trim().length < 2}
                  onClick={async () => {
                    setSaving(true);
                    try {
                      if (name.trim() !== who || colour !== p.user.avatarColorArgb) e.setVault(await bridge().cloud.updateProfile({ username: name.trim(), avatarColorArgb: colour }));
                      if (bio !== p.user.bio) await social.saveProfile({ bio });
                      setEditing(false);
                      await load(true);
                    } catch (err) {
                      e.notify(socialError(err));
                    } finally {
                      setSaving(false);
                    }
                  }}
                >
                  Save
                </Btn>
                <Btn kind="ghost" onClick={() => setEditing(false)}>
                  Cancel
                </Btn>
              </div>
            </div>
          ) : (
            (p.user.bio || me) && <p className="m-0 mt-1.5 max-w-[56ch] text-[16px] leading-[1.4]">{p.user.bio || 'Say something about you and your music.'}</p>
          )}
          <p className="m-0 mt-1.5 text-[14.5px] ink2">{facts.join(', ')}</p>
          <div className="mt-4 flex flex-wrap items-center gap-2.5">
            {me ? (
              !editing && (
                <>
                  <Btn kind="cream" icon="edit" onClick={() => (setName(who), setColour(p.user.avatarColorArgb), setEditing(true))}>
                    Edit my profile
                  </Btn>
                  <Btn kind="cream" icon="music" onClick={() => setPicking(true)}>
                    {p.anthem ? 'Change my anthem' : 'Pick an anthem'}
                  </Btn>
                </>
              )
            ) : p.relation === 'friends' ? (
              <>
                <Btn icon="chat" onClick={() => nav.go({ name: 'messages', with: p.user.id })}>
                  Message
                </Btn>
                <Btn
                  kind="cream"
                  onClick={async () => {
                    try {
                      await social.send(p.user.id, { kind: 'blend_request' });
                      e.notify(`Asked ${who} to blend`);
                      nav.go({ name: 'messages', with: p.user.id });
                    } catch (err) {
                      e.notify(socialError(err));
                    }
                  }}
                >
                  {compact ? 'Blend' : 'Blend with them'}
                </Btn>
              </>
            ) : p.relation === 'incoming' ? (
              <>
                <Btn onClick={() => void act('accept', `You and ${who} are friends`)}>Accept</Btn>
                <Btn kind="cream" onClick={() => void act('decline')}>
                  No thanks
                </Btn>
              </>
            ) : p.relation === 'outgoing' ? (
              <Btn kind="cream" onClick={() => void act('cancel')}>
                Take back the request
              </Btn>
            ) : p.relation === 'blocked' ? (
              <Btn kind="cream" onClick={() => void act('unblock', `${who} is unblocked`)}>
                Unblock
              </Btn>
            ) : (
              <Btn icon="add" onClick={() => void act('request', `Asked ${who} to be friends`)}>
                Add friend
              </Btn>
            )}
            {p.canMessage && p.relation !== 'friends' && (
              <Btn kind="cream" icon="chat" onClick={() => nav.go({ name: 'messages', with: p.user.id })}>
                Message
              </Btn>
            )}
            {!me && p.relation !== 'blocked' && (
              <IconBtn
                icon="more"
                label="More"
                size={48}
                onClick={(ev) =>
                  menu((ev.currentTarget as HTMLElement).getBoundingClientRect(), [
                    ...(p.relation === 'friends' ? [{ label: 'Stop being friends', icon: 'close' as const, onClick: () => setSure('remove') }] : []),
                    { label: 'Report', icon: 'shield', onClick: () => setReport(true) },
                    { label: 'Block', icon: 'lock', danger: true, onClick: () => setSure('block') },
                  ])
                }
              />
            )}
          </div>
        </div>
      </Card>
      {p.anthem && <AnthemCard key={p.anthem.track.id} anthem={p.anthem} who={me ? '' : who} onRemove={me ? () => void social.saveProfile({ anthem: null }).then(() => load(true)).catch((err) => e.notify(socialError(err))) : undefined} />}
      <SongPicker
        open={picking}
        onClose={() => setPicking(false)}
        onPick={async (t) => {
          setPicking(false);
          // It starts at the part everyone knows.
          const best = await bridge().music.heatmapHook(t.id, t.durationMs).catch(() => null);
          await social.saveProfile({ anthem: { track: asChatTrack(t), startMs: best?.startMs ?? Math.round((t.durationMs || 0) * 0.3) } }).then(() => load(true)).catch((err) => e.notify(socialError(err)));
        }}
      />
      {p.nowPlaying && !me && (
        <Card level="56%" className="mt-3 flex items-center gap-4 p-4">
          <PlayDrop playing={e.currentTrack?.title === p.nowPlaying.title && e.isPlaying} onClick={() => (e.currentTrack?.title === p.nowPlaying!.title ? void e.togglePlay() : void playNamed(e, p.nowPlaying!, who))} size={54} />
          <p className="m-0 min-w-0 text-[16.5px]">
            <b className="font-semibold">{splitTitle(p.nowPlaying.title)[0]}</b> <span className="ink2">{p.nowPlaying.artist}, right now</span>
          </p>
        </Card>
      )}
      {(me || (p.relation === 'friends' && !!p.listening)) && <Portrait key={p.user.id} userId={me ? undefined : p.user.id} name={me ? undefined : who} />}
      {p.listening ? (
        <div className="mt-3 grid gap-3 min-[560px]:grid-cols-2">
          {[[hoursText(p.listening.weekMs), `this week, ${plural(p.listening.weekPlays, 'play')}`], [hoursText(p.listening.totalMs), `in all, ${plural(p.listening.totalPlays, 'play')}`]].map(([a, b], i) => (
            <Card key={b} level={i ? '58%' : '36%'} className="p-4">
              <b className="hk block text-[clamp(28px,4vw,40px)] tnum">{a}</b>
              <span className="mt-1 block text-[14.5px] ink2">{b}</span>
            </Card>
          ))}
          {!!p.listening.topArtists.length && (
            <Card level="50%" className="p-4 text-[16.5px] font-medium leading-[1.4] min-[560px]:col-span-2">
              {p.listening.topArtists.map((a) => a.artist).join(', ')}
              <span className="block text-[14.5px] font-normal ink2">most played</span>
            </Card>
          )}
        </div>
      ) : (
        <p className="m-0 mt-4 px-1 text-[15.5px] ink2">{p.relation === 'friends' ? `${who} keeps their listening private.` : `Once you’re friends you can see what ${who} listens to.`}</p>
      )}
      {!!p.publicPlaylists.length && (
        <section>
          <H>Playlists</H>
          <div className="stream dry">
            {p.publicPlaylists.map((x) => (
              <div key={x.publicId} className="w-[164px] flex-none">
                <PublicTile p={x as PublicPlaylistSummary} note={x.steals ? `Stolen ${x.steals} ${x.steals === 1 ? 'time' : 'times'}` : plural(x.trackCount, 'song')} />
              </div>
            ))}
          </div>
        </section>
      )}
      {!!p.followedArtists?.length && (
        <section>
          <H>Artists {me ? 'you follow' : `${who} follows`}</H>
          <ArtistGrid artists={p.followedArtists} />
        </section>
      )}
      <Confirm
        open={!!sure}
        danger
        title={sure === 'block' ? `Block ${who}?` : `Stop being friends with ${who}?`}
        body={sure === 'block' ? 'They can’t find you, message you or ask to be friends. They aren’t told.' : 'You can ask again later.'}
        confirm={sure === 'block' ? 'Block' : 'Remove'}
        onClose={() => setSure(null)}
        onConfirm={() => void act(sure === 'block' ? 'block' : 'remove', sure === 'block' ? `${who} is blocked` : undefined)}
      />
      <ReportDialog open={report} userId={p.user.id} name={who} onClose={() => setReport(false)} />
    </div>
  );
}

const AVATAR_COLOURS: [number, string][] = [
  [0xff2fbf71, 'Green'],
  [0xff5c7cf2, 'Blue'],
  [0xffe85c54, 'Red'],
  [0xfff0b042, 'Gold'],
  [0xffa476f4, 'Purple'],
  [0xfff06eac, 'Pink'],
  [0xff46c8d6, 'Teal'],
  [0xfff07a3c, 'Orange'],
];

/** The song someone chose for their profile: half a minute of its best part. */
function AnthemCard({ anthem, who, onRemove }: { anthem: Anthem; who: string; onRemove?: () => void }) {
  const e = useEng();
  const s = useSnippet();
  const t = asTrack(anthem.track);
  const key = `anthem:${t.id}`;
  const mine = s.key === key;
  const on = useRef(mine);
  on.current = mine;
  useEffect(() => () => void (on.current && pauseSnippet()), []);
  return (
    <Card level="54%" from={t.artworkUrl} className="mt-3 flex items-center gap-4 p-4">
      <PlayDrop playing={mine && s.playing} buffering={mine && s.loading} label={`Play ${t.title}`} onClick={() => (mine && s.playing ? pauseSnippet() : void playSnippet(key, t, anthem.startMs, anthem.startMs + 30_000).catch((err) => e.notify(err.message)))} size={54} />
      <p className="m-0 min-w-0 flex-1 text-[16.5px]">
        <b className="block truncate1 font-semibold">{splitTitle(t.title)[0]}</b>
        <span className="block truncate1 text-[15px] ink2">{t.artist}. {who ? `${who}’s anthem` : 'Your anthem'}</span>
      </p>
      {onRemove ? <IconBtn icon="close" label="Remove your anthem" size={42} iconSize={17} onClick={onRemove} /> : <IconBtn icon="add" label={`Add ${t.title} to your queue`} size={42} onClick={() => e.addToQueue(t)} />}
    </Card>
  );
}

// ------------------------------------------------------------------ messages
/** What you started to write to someone, kept until you send it. */
const draftKey = (id: string) => `groove.draft.${id}`;
const draftOf = (id: string) => localStorage.getItem(draftKey(id)) || '';

export function MessagesPage({ withId }: { withId?: string }) {
  const e = useEng();
  const nav = useNav();
  const menu = useMenu();
  const compact = useCompact(1000);
  const list = useConversationsCache();
  const [failed, setFailed] = useState(false);
  const [writing, setWriting] = useState(false);
  const me = e.vault?.account.user?.id || '';
  const load = (now = false) => social.conversations(now).then(() => setFailed(false)).catch(() => setFailed(true));
  useRefresh(withId ? null : () => load(true));
  useEffect(() => {
    void load();
    const id = setInterval(() => !document.hidden && void syncNow(true), 30_000);
    return () => clearInterval(id);
  }, []);
  const more = (c: Conversation) => (at: { clientX: number; clientY: number }) =>
    menu(
      at,
      [
        { label: `See ${c.with.username}’s profile`, icon: 'user', onClick: () => nav.go({ name: 'profile', id: c.with.id }) },
        ...(c.unread ? [{ label: 'Mark as read', icon: 'check' as const, onClick: () => void social.markRead(c.with.id).then(() => load(true)).catch((err) => e.notify(socialError(err))) }] : []),
        { label: c.muted ? 'Turn notifications on' : 'Turn notifications off', icon: 'volume', onClick: () => void social.mute(c.with.id, !c.muted).then(() => e.notify(c.muted ? `You’ll hear from ${c.with.username} again` : `${c.with.username} is quiet now`)).catch((err) => e.notify(socialError(err))) },
      ],
      <WhoHead name={c.with.username} argb={c.with.avatarColorArgb} />
    );
  const people = (
    <div>
      <Title right={<IconBtn icon="edit" label="Write to someone" size={46} className="btn-soft" onClick={() => setWriting(true)} />}>{compact || !withId ? 'Messages' : <span className="text-[.7em]">Messages</span>}</Title>
      <AlertsOff />
      {!list ? (
        failed ? (
          <Empty title="Your messages didn’t load" action="Try again" onAction={() => void load()} />
        ) : (
          <Loading />
        )
      ) : !list.length ? (
        <Empty title="No one to talk to yet" body="Pick a friend and send them a song." action="Write to someone" onAction={() => setWriting(true)} />
      ) : (
        <div className="rows">
          {[...list].sort((a, b) => Number(b.request === 'incoming') - Number(a.request === 'incoming')).map((c, i) => (
            <ChatRow key={c.convId} c={c} me={me} i={i} open={withId === c.with.id} onOpen={() => nav.go({ name: 'messages', with: c.with.id })} onMore={more(c)} />
          ))}
        </div>
      )}
      <WriteTo open={writing} onClose={() => setWriting(false)} />
    </div>
  );
  if (!withId) return <div className="mx-auto max-w-[820px]">{people}</div>;
  return compact ? (
    <Chat key={withId} withId={withId} onActivity={() => load(true)} />
  ) : (
    <div className="grid grid-cols-[minmax(280px,340px)_minmax(0,1fr)] gap-8">
      <div className="sticky top-[66px] max-h-[calc(100vh-190px)] self-start overflow-y-auto scroll pb-4">{people}</div>
      <Chat key={withId} withId={withId} onActivity={() => load(true)} />
    </div>
  );
}
export function WhoHead({ name, argb, line }: { name: string; argb?: number; line?: string }) {
  return (
    <span className="flex items-center gap-3">
      <Avatar name={name} argb={argb} size={42} />
      <span className="min-w-0">
        <b className="block truncate1 text-[17px] font-semibold">{name}</b>
        {line && <span className="block truncate1 text-[14px] ink2">{line}</span>}
      </span>
    </span>
  );
}
function ChatRow({ c, me, i, open, onOpen, onMore }: { c: Conversation; me: string; i: number; open: boolean; onOpen: () => void; onMore: (at: { clientX: number; clientY: number }) => void }) {
  const ref = useTouch<HTMLButtonElement>({ hold: onMore, still: true });
  const draft = !c.request && !open ? draftOf(c.with.id) : '';
  return (
    <button ref={ref} aria-current={open} onClick={onOpen} onContextMenu={(ev) => (ev.preventDefault(), justHeld() || onMore(ev))} className={cx('card tap row surface flex w-full items-center gap-3.5 px-3 py-2.5 text-left', open && 'chosen')} style={{ ['--i' as string]: Math.min(i, 12) }}>
      {c.unread > 0 && <Water level="58%" />}
      <Avatar name={c.with.username} argb={c.with.avatarColorArgb} size={46} online={c.with.online} />
      <span className="min-w-0 flex-1">
        <span className="flex items-baseline gap-3">
          <b className={cx('min-w-0 flex-1 truncate1 text-[16.5px]', c.unread ? 'font-bold' : 'font-semibold')}>{c.with.username}</b>
          <span className="text-[13.5px] ink3">{ago(c.lastAt)}</span>
        </span>
        <span className={cx('block truncate1 text-[14.5px]', c.unread ? 'font-semibold' : 'ink2')}>
          {draft ? (
            <>
              <span style={{ color: 'var(--alert)' }}>Draft: </span>
              {draft}
            </>
          ) : c.request === 'incoming' ? (
            'Wants to send you a message'
          ) : c.request === 'outgoing' ? (
            'Waiting for their answer'
          ) : (
            lastLine(c, me)
          )}
        </span>
      </span>
      {c.muted && <Icon name="volume" size={16} className="ink3 opacity-60" />}
      {c.unread > 0 && <span className="btn-main grid h-6 min-w-6 place-items-center rounded-full px-1.5 text-[13px] font-bold tnum">{c.unread}</span>}
    </button>
  );
}
/** Your friends, to write to one of them. */
function WriteTo({ open, onClose }: { open: boolean; onClose: () => void }) {
  const nav = useNav();
  const f = useFriendsCache();
  const [q, setQ] = useState('');
  useEffect(() => {
    if (open) setQ(''), void social.friends().catch(() => {});
  }, [open]);
  const list = (f?.friends || []).filter((x) => x.username.toLowerCase().includes(q.trim().toLowerCase())).sort((a, b) => Number(b.online) - Number(a.online) || a.username.localeCompare(b.username));
  return (
    <Modal open={open} onClose={onClose} title="Write to" width={480}>
      {!f ? (
        <Loading />
      ) : !f.friends.length ? (
        <Empty title="No friends here yet" body="Find someone by their name, or let them scan your code." action="Find friends" onAction={() => (onClose(), nav.go({ name: 'friends', tab: 'find' }))} />
      ) : (
        <>
          {f.friends.length > 7 && <Field value={q} onChange={setQ} placeholder="Find a friend" icon="search" className="mb-3" />}
          {list.map((x, i) => (
            <button key={x.id} className="line surface flex h-[64px] w-full items-center gap-3.5 text-left" style={{ ['--i' as string]: Math.min(i, 10) }} onClick={() => (onClose(), nav.go({ name: 'messages', with: x.id }))}>
              <Avatar name={x.username} argb={x.avatarColorArgb} size={44} online={x.online} />
              <span className="min-w-0 flex-1">
                <b className="block truncate1 text-[16.5px] font-semibold">{x.username}</b>
                {x.nowPlaying?.isPlaying && <span className="block truncate1 text-[14px] ink2">Listening to {splitTitle(x.nowPlaying.title)[0]}</span>}
              </span>
            </button>
          ))}
          {!list.length && <p className="m-0 py-4 text-[15.5px] ink2">None of your friends is called that.</p>}
        </>
      )}
    </Modal>
  );
}
/** On a phone that keeps Groove quiet: you wouldn't hear when someone writes. */
function AlertsOff() {
  const w = bridge().window as { alerts?: () => Promise<boolean>; allowAlerts?: () => Promise<boolean> };
  const [off, setOff] = useState(false);
  const look = () => void w.alerts?.().then((on) => setOff(!on)).catch(() => {});
  useEffect(() => {
    look();
    const back = () => !document.hidden && look();
    document.addEventListener('visibilitychange', back);
    return () => document.removeEventListener('visibilitychange', back);
  }, []);
  if (!off || !w.allowAlerts) return null;
  return (
    <Card level="54%" className="surface mb-4 flex items-center gap-4 p-4">
      <p className="m-0 min-w-0 flex-1 text-[15.5px] leading-[1.4]">
        <b className="block font-semibold">Notifications are off</b>
        <span className="ink2">You won’t hear when someone writes to you.</span>
      </p>
      <Btn size="sm" onClick={() => void w.allowAlerts!().then((on) => setOff(!on)).catch(() => {})}>
        Turn on
      </Btn>
    </Card>
  );
}

function Chat({ withId, onActivity }: { withId: string; onActivity: () => void }) {
  const e = useEng();
  const nav = useNav();
  const menu = useMenu();
  const me = e.vault?.account.user?.id || '';
  const friendsNow = useFriendsCache();
  const cached = useThreadCache(withId);
  const [t, setT] = useState<Thread | null>(cached);
  const [error, setError] = useState('');
  const [text, setText] = useState(() => draftOf(withId));
  const [answering, setAnswering] = useState<Message | null>(null);
  const writer = useRef<HTMLTextAreaElement>(null);
  const [picking, setPicking] = useState(false);
  const [box, setBox] = useState(false);
  /** Older than the ones the chat opens with, fetched as you scroll up. */
  const [older, setOlder] = useState<{ list: Message[]; more: boolean | null; busy: boolean }>({ list: [], more: null, busy: false });
  /** How many you hadn't read when you came in: a line stands above the first of them. */
  const unread = useRef(useConversationsCache()?.find((c) => c.with.id === withId)?.unread || 0);
  useEffect(() => {
    // A draft is kept a moment after you stop typing, and gone once it's sent.
    const id = setTimeout(() => (text.trim() ? localStorage.setItem(draftKey(withId), text) : localStorage.removeItem(draftKey(withId))), 250);
    return () => clearTimeout(id);
  }, [text, withId]);
  const [report, setReport] = useState(false);
  const [block, setBlock] = useState(false);
  const [thinking, setThinking] = useState(false);
  const seq = useRef(0);
  /** What the server says, plus anything of yours still on its way. */
  const merge = (r: Thread) =>
    setT((old) => {
      const ids = new Set(r.messages.map((m) => m.id));
      const cids = new Set(r.messages.map((m) => m.clientId).filter(Boolean));
      const mine = (old?.messages || []).filter((m) => (m.pending || m.failed) && !ids.has(m.id) && (!m.clientId || !cids.has(m.clientId)));
      return { ...r, songBox: r.songBox || old?.songBox, messages: [...r.messages, ...mine] };
    });
  const load = () => social.thread(withId).then((r) => (merge(r), setError(''))).catch((err) => setError(socialError(err)));
  useEffect(() => {
    if (cached) merge(cached);
  }, [cached]);
  useEffect(() => {
    // Quick while you're both talking, slower when it has gone quiet, and not at all while Groove is hidden.
    let timer = 0;
    let gone = false;
    const again = async () => {
      if (!document.hidden) await load();
      if (gone) return;
      const last = latest.current;
      const quiet = Date.now() - last;
      timer = window.setTimeout(again, document.hidden ? 5000 : quiet < 120_000 ? 4000 : quiet < 900_000 ? 9000 : 20_000);
    };
    void again();
    return () => {
      gone = true;
      clearTimeout(timer);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [withId]);
  useEffect(() => {
    const here = () => dispatchEvent(new CustomEvent('groove:chat', { detail: document.hidden ? '' : withId }));
    here();
    document.addEventListener('visibilitychange', here);
    // Something just came in: look now instead of at the next turn.
    const news = () => void load();
    addEventListener('groove:arrived', news);
    return () => {
      document.removeEventListener('visibilitychange', here);
      removeEventListener('groove:arrived', news);
      dispatchEvent(new CustomEvent('groove:chat', { detail: '' }));
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [withId]);
  const latest = useRef(Date.now());
  useEffect(() => {
    latest.current = Math.max(t?.messages[t.messages.length - 1]?.createdAt || 0, text ? Date.now() : 0);
  }, [t?.messages.length, text]);
  const { box: page, away, toEnd, scroller } = useAtEnd(!!t);
  const newest = t?.messages[t.messages.length - 1];
  /** How many came in while you were reading further up. */
  const [missed, setMissed] = useState(0);
  const seenLast = useRef(newest?.id);
  useEffect(() => {
    if (!newest || newest.id === seenLast.current) return;
    seenLast.current = newest.id;
    if (newest.from === me) toEnd();
    else if (away) setMissed((n) => n + 1);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [newest?.id]);
  useEffect(() => {
    if (!away) setMissed(0);
  }, [away]);
  const all = useMemo(() => {
    const ids = new Set(t?.messages.map((m) => m.id));
    return [...older.list.filter((m) => !ids.has(m.id)), ...(t?.messages || [])];
  }, [older.list, t?.messages]);
  const earlier = async () => {
    const first = all[0];
    if (!first || older.busy || !(older.more ?? t?.hasMore)) return;
    setOlder((o) => ({ ...o, busy: true }));
    try {
      const r = await social.thread(withId, first.createdAt);
      const sc = scroller();
      const from = sc ? sc.scrollHeight - sc.scrollTop : 0;
      flushSync(() => setOlder((o) => ({ list: [...r.messages, ...o.list], more: r.hasMore && r.messages.length > 0, busy: false })));
      // What you were reading stays under your finger.
      if (sc) sc.scrollTop = sc.scrollHeight - from;
    } catch {
      setOlder((o) => ({ ...o, busy: false }));
    }
  };
  const run = useRef(earlier);
  run.current = earlier;
  const top = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!top.current) return;
    const io = new IntersectionObserver((x) => x[0].isIntersecting && void run.current(), { rootMargin: '500px 0px 0px' });
    // Not in the first moment, while the chat is still finding its newest line.
    const id = setTimeout(() => top.current && io.observe(top.current), 700);
    return () => (clearTimeout(id), io.disconnect());
  }, [!!t, all.length]);
  const jump = (id: string) => {
    const el = document.getElementById(`m-${id}`);
    if (!el) return e.notify('That message is further back');
    el.scrollIntoView({ block: 'center', behavior: 'smooth' });
    el.classList.remove('found');
    void el.offsetWidth;
    el.classList.add('found');
  };
  const answer = (m: Message) => {
    setAnswering(m);
    typeIn(writer.current);
  };
  /** `again` is the message being retried: it keeps its id, so it can never arrive twice. */
  const pend = (m: Partial<Message> & { kind: Message['kind'] }, again?: string | null): string => {
    const cid = again || `local_${++seq.current}_${Date.now()}`;
    const full: Message = { id: cid, clientId: cid, convId: '', from: me, to: withId, reactions: {}, createdAt: Date.now(), readAt: null, pending: true, text: '', note: '', track: null, playlist: null, blend: null, ...m };
    setT((o) => o && { ...o, messages: [...o.messages, full] });
    return cid;
  };
  const land = (cid: string | null, m: Message) => setT((o) => o && { ...o, messages: [...o.messages.filter((x) => x.id !== m.id && (!cid || x.clientId !== cid)), m] });
  const sink = (cid: string, waiting: boolean) => setT((o) => o && { ...o, messages: o.messages.map((x) => (x.clientId === cid ? { ...x, pending: false, failed: true, waiting } : x)) });
  /** Sends it. A "no" from the server takes the bubble away again and says why; only what could still work offers a retry. */
  const push = async (cid: string, job: Promise<Message>, refused?: () => void) => {
    try {
      land(cid, await job);
      onActivity();
      if (t?.with.relation !== 'friends') void load(); // whether it waits for their yes
      return true;
    } catch (err) {
      if (couldRetry(err)) sink(cid, isNetworkErr(err));
      else {
        setT((o) => o && { ...o, messages: o.messages.filter((x) => x.clientId !== cid) });
        refused?.();
      }
      e.notify(socialError(err));
      return false;
    }
  };
  const quote = (m: Message | null): Quote | null => m && { id: m.id, from: m.from, kind: m.kind, preview: previewOf(m), artworkUrl: m.track?.artworkUrl || null };
  const say = (s: string, was?: string | null, reply = quote(answering)) => {
    setAnswering(null);
    const cid = pend({ kind: 'text', text: s, reply }, was);
    return push(cid, social.send(withId, { kind: 'text', text: s, ...(reply ? { replyTo: reply.id } : {}) }, cid), () => setText((now) => now || s));
  };
  const sendSong = (track: Track, note: string, was?: string | null, reply = quote(answering)) => {
    setPicking(false);
    setAnswering(null);
    const cid = pend({ kind: 'song', note: note.trim(), track: asChatTrack(track), reply }, was);
    void push(cid, social.sendSong(withId, track, note, cid, reply?.id));
  };
  const ask = async (prompt: string) => {
    setThinking(true);
    try {
      const r = await duoPicks(withId, prompt);
      const tracks = await resolveSongs(r.songs);
      if (!tracks.length) throw new Error('Groove AI couldn’t find those songs just now. Try again.');
      land(null, await social.sendGroovePick(withId, r.reply, tracks.map(asChatTrack)));
      onActivity();
    } catch (err) {
      e.notify(aiError(err));
    } finally {
      setThinking(false);
    }
  };
  const send = () => {
    const s = text.trim();
    if (!s) return;
    setText('');
    const at = /^@groove\b[\s,:]*/i.exec(s);
    if (at && e.aiOn) void ask(s.slice(at[0].length));
    else void say(s);
  };
  const jam = async () => {
    try {
      const room = e.jamRoom && e.isJamHost ? e.jamRoom : await e.createJam();
      const cid = pend({ kind: 'jam_invite', jam: { roomCode: room.roomCode, title: '' } });
      if (await push(cid, social.sendJamInvite(withId, room.roomCode, '', cid))) nav.go({ name: 'together', tab: 'jam' });
    } catch (err) {
      e.notify(socialError(err));
    }
  };
  const askBlend = (was?: string | null) => {
    const cid = pend({ kind: 'blend_request', blend: { status: 'pending' } as Message['blend'] }, was);
    void push(cid, social.send(withId, { kind: 'blend_request' }, cid));
  };
  const again = (m: Message) => {
    setT((o) => o && { ...o, messages: o.messages.filter((x) => x.clientId !== m.clientId) });
    if (m.kind === 'text') void say(m.text, m.clientId, m.reply || null);
    else if (m.kind === 'song' && m.track) sendSong(asTrack(m.track), m.note, m.clientId, m.reply || null);
    else if (m.kind === 'jam_invite' && m.jam) {
      const cid = pend({ kind: 'jam_invite', jam: m.jam }, m.clientId);
      void push(cid, social.sendJamInvite(withId, m.jam.roomCode, m.jam.title, cid));
    } else if (m.kind === 'blend_request') askBlend(m.clientId);
  };
  if (error && !t) return <Empty title="This chat didn’t open" body={error} />;
  if (!t) return <Loading />;
  const who = t.with.username;
  const friends = t.with.relation === 'friends';
  const blocked = t.with.relation === 'blocked' || t.with.relation === 'blocked_by';
  const can = !blocked;
  const live = friendsNow?.friends.find((x) => x.id === withId)?.nowPlaying;
  const line = live?.isPlaying ? `Listening to ${splitTitle(live.title)[0]}` : t.with.online ? 'Online' : friends ? '' : 'Not friends yet';
  // The first one you hadn't read.
  const theirs = all.filter((m) => m.from !== me);
  const firstNew = unread.current > 0 ? theirs[theirs.length - unread.current]?.id : undefined;
  return (
    <div ref={page} className="mx-auto flex min-h-[calc(100vh-216px)] w-full max-w-[860px] flex-col max-[859px]:min-h-[calc(100svh-54px-var(--sat)-var(--dock)-40px)]">
      <ChatTop
        right={
          <IconBtn
            icon="more"
            label="More for this chat"
            size={46}
            onClick={(ev) =>
              menu((ev.currentTarget as HTMLElement).getBoundingClientRect(), [
                { label: `See ${who}’s profile`, icon: 'user', onClick: () => nav.go({ name: 'profile', id: withId }) },
                ...(friends
                  ? [
                      { label: 'Listen together', icon: 'users' as const, onClick: () => void jam() },
                      { label: 'Ask to blend', icon: 'sparkle' as const, onClick: () => askBlend() },
                    ]
                  : []),
                ...(t.songBox?.length ? [{ label: `Every song you’ve shared (${t.songBox.length})`, icon: 'music' as const, onClick: () => setBox(true) }] : []),
                { label: t.muted ? 'Turn notifications on' : 'Turn notifications off', icon: 'volume', onClick: async () => (await social.mute(withId, !t.muted).catch(() => {}), void load()) },
                { label: 'Report', icon: 'shield', onClick: () => setReport(true) },
                { label: 'Block', icon: 'lock', danger: true, onClick: () => setBlock(true) },
              ])
            }
          />
        }
      >
        <button className="press flex min-w-0 items-center gap-3 text-left" onClick={() => nav.go({ name: 'profile', id: withId })}>
          <Avatar name={who} argb={t.with.avatarColorArgb} size={42} online={t.with.online} />
          <span className="min-w-0">
            <b className="block truncate1 text-[18.5px] font-semibold leading-[1.2]">{who}</b>
            {line && <span className="block truncate1 text-[14px] ink2">{line}</span>}
          </span>
        </button>
      </ChatTop>
      <div ref={top} />
      {older.busy && <span className="grid place-items-center py-3"><Spinner size={22} /></span>}
      <div className="flex flex-1 flex-col justify-end gap-1.5">
        {!all.length && <p className="m-0 mb-6 text-center text-[16.5px] ink2">Say hi, or send {who} a song.</p>}
        {all.map((m, i) => {
          const day = dayName(m.createdAt);
          const next = all[i + 1];
          return (
            <React.Fragment key={m.clientId || m.id}>
              {(!i || dayName(all[i - 1].createdAt) !== day) && <span className="day-mark">{day}</span>}
              {m.id === firstNew && <span className="new-mark">New</span>}
              <Said m={m} me={me} who={who} mine={m.from === me} joined={next?.from === m.from && next.createdAt - m.createdAt < 240_000 && next.id !== firstNew} can={can && t.request !== 'incoming'} onAnswer={() => answer(m)} onJump={jump} onChanged={() => void load()} onRetry={() => again(m)} withId={withId} />
            </React.Fragment>
          );
        })}
        {thinking && <p className="surface m-0 mt-2 text-[15.5px] ink2">Groove AI is picking songs for you both</p>}
      </div>
      <div className="above-dock pt-6">
        <ToEnd show={away} count={missed} onClick={() => toEnd()} />
        {t.request === 'incoming' && (
          <Card level="56%" className="solid mb-3 flex flex-wrap items-center gap-3 p-4">
            <p className="m-0 min-w-0 flex-1 basis-[220px] text-[15.5px] leading-[1.4]">
              <b className="font-semibold">You and {who} aren’t friends yet.</b> They won’t know you’ve read this until you answer.
            </p>
            <Btn size="sm" onClick={() => void social.answerRequest(withId, true).then(() => load()).catch((err) => e.notify(socialError(err)))}>
              Accept
            </Btn>
            <Btn size="sm" kind="cream" onClick={() => void social.answerRequest(withId, false).then(() => nav.go({ name: 'messages' })).catch((err) => e.notify(socialError(err)))}>
              Delete
            </Btn>
          </Card>
        )}
        {!friends && can && (t.request === 'outgoing' || (!t.request && !t.messages.length)) && <p className="m-0 mb-2.5 text-center text-[14.5px] ink2">{t.messages.length ? `${who} can answer when they accept your message.` : `You aren’t friends yet, so this waits under ${who}’s requests. You can send words or a song.`}</p>}
        {can ? (
          <Writer
            input={writer}
            value={text}
            onChange={setText}
            onSend={send}
            placeholder={`Message ${who}`}
            label={`Message ${who}`}
            before={
              <>
                <IconBtn icon="music" label="Send a song" size={44} onClick={() => setPicking(true)} />
                {e.aiOn && friends && <IconBtn icon="sparkle" label="Ask Groove AI for songs you’d both like" size={44} disabled={thinking} onClick={() => void ask(text.trim())} />}
              </>
            }
            top={
              answering && (
                <div className="fade-in flex items-center gap-1 pl-3 pr-1.5 pt-2">
                  <Quoted q={quote(answering)!} me={me} who={who} onClick={() => jump(answering.id)} title={`Answering ${answering.from === me ? 'yourself' : who}`} />
                  <IconBtn icon="close" label="Don’t answer this message" size={38} iconSize={16} onClick={() => setAnswering(null)} />
                </div>
              )
            }
          />
        ) : (
          <p className="text-center text-[15px] ink2">You can’t message each other.</p>
        )}
      </div>
      <Modal open={box} onClose={() => setBox(false)} title={`You and ${who}`} width={620}>
        <div className="rows">
        {(t.songBox || []).flatMap(tracksOf).map((x, i, all) => (
          <Row key={x.id + i} t={x} list={all} from={`You and ${who}`} />
        ))}
        </div>
      </Modal>
      <SongPicker open={picking} onClose={() => setPicking(false)} onPick={sendSong} />
      <ReportDialog open={report} userId={withId} name={who} onClose={() => setReport(false)} />
      <Confirm open={block} danger title={`Block ${who}?`} body="They can’t message you, find you or ask to be friends." confirm="Block" onClose={() => setBlock(false)} onConfirm={async () => (await social.friendAction('block', withId).catch((err) => e.notify(socialError(err))), nav.go({ name: 'messages' }))} />
    </div>
  );
}
const tracksOf = (m: Message): Track[] => (m.track ? [asTrack(m.track)] : (m.playlist?.tracks || m.groove?.tracks || m.blend?.tracks || []).map(asTrack));

const previewOf = (m: Message): string => {
  const t = m.track?.title ? splitTitle(m.track.title)[0] : '';
  return m.kind === 'song' ? `${t}, ${m.track?.artist || ''}` : m.kind === 'clip' ? `A part of ${t}` : m.kind === 'playlist' ? m.playlist?.name || 'A playlist' : m.kind === 'jam_invite' ? 'An invitation to a Jam' : m.kind === 'groove_pick' ? 'Songs from Groove AI' : m.kind === 'blend_request' || m.kind === 'blend_ready' ? 'A Blend' : m.text.slice(0, 140);
};
/** The message being answered, in small. */
function Quoted({ q, me, who, onClick, title }: { q: Quote; me: string; who: string; onClick?: () => void; title?: string }) {
  return (
    <button type="button" className="quote" onClick={(ev) => (ev.stopPropagation(), onClick?.())}>
      {q.artworkUrl && <img src={q.artworkUrl} alt="" />}
      <span>
        <b>{title || (q.from === me ? 'You' : who)}</b>
        <span className="truncate1 block ink2">{q.preview.replace(/^\p{Extended_Pictographic}\uFE0F?\s*/u, '').replace(' — ', ', ')}</span>
      </span>
    </button>
  );
}

const REACT = ['❤️', '🔥', '😂', '😮', '😢', '👍'];
function Said({ m, me, who, mine, joined, can, withId, onAnswer, onJump, onChanged, onRetry }: { m: Message; me: string; who: string; mine: boolean; joined: boolean; can: boolean; withId: string; onAnswer: () => void; onJump: (id: string) => void; onChanged: () => void; onRetry: () => void }) {
  const e = useEng();
  const nav = useNav();
  const menu = useMenu();
  const [busy, setBusy] = useState(false);
  const [report, setReport] = useState(false);
  const [sure, setSure] = useState(false);
  const settled = !m.pending && !m.failed && !m.deletedAt;
  const marks = useMemo(() => {
    const by = new Map<string, number>();
    for (const r of Object.values(m.reactions || {})) by.set(r, (by.get(r) || 0) + 1);
    return [...by];
  }, [m.reactions]);
  const own = m.reactions?.[me];
  const react = (r: string) => {
    buzz();
    void social.react(m.id, own === r ? '' : r).then(onChanged).catch((err) => e.notify(socialError(err)));
  };
  const options = (at: { clientX: number; clientY: number } | DOMRect) => {
    if (!settled) return;
    menu(
      at,
      [
        ...(can ? [{ label: 'Answer', icon: 'chat' as const, onClick: onAnswer }] : []),
        ...(m.kind === 'text' ? [{ label: 'Copy', icon: 'copy' as const, onClick: () => void navigator.clipboard.writeText(m.text).then(() => e.notify('Copied')).catch(() => {}) }] : []),
        ...(m.kind === 'song' && m.track ? [{ label: 'Play next', icon: 'next' as const, onClick: () => e.playNext(asTrack(m.track!)) }, { label: 'Add to a playlist', icon: 'add' as const, onClick: () => nav.addToPlaylist(asTrack(m.track!)) }] : []),
        ...(mine ? [{ label: 'Delete for both of you', icon: 'trash' as const, danger: true, onClick: () => setSure(true) }] : [{ label: 'Report', icon: 'shield' as const, onClick: () => setReport(true) }]),
      ],
      can
        ? (close) => (
            <span className="-ml-1.5 flex">
              {REACT.map((r) => (
                <button key={r} type="button" aria-label={`React ${r}`} aria-pressed={own === r} className={cx('press grid h-11 w-11 place-items-center rounded-full text-[25px]', own === r && 'btn-soft')} onClick={() => (close(), react(r))}>
                  {r}
                </button>
              ))}
            </span>
          )
        : undefined
    );
  };
  const hint = useRef<HTMLSpanElement>(null);
  const ref = useTouch<HTMLDivElement>({
    hold: options,
    right: can && settled ? onAnswer : null,
    onPull: (x, armed, letGo) => {
      const h = hint.current;
      if (!h) return;
      h.style.opacity = letGo ? '0' : String(Math.min(1, x / 56));
      h.toggleAttribute('data-on', armed);
    },
  });
  const run = async (f: () => Promise<unknown>, bad?: string) => {
    setBusy(true);
    await f().catch((err) => e.notify(bad || socialError(err)));
    setBusy(false);
  };
  const tracks = useMemo(() => tracksOf(m), [m]);
  let body: React.ReactNode = null;
  const songs = (name: string, from: string, line = '') => (
    <Card level="44%" from={tracks[0]?.artworkUrl} className="w-[min(380px,74vw)] p-4">
      {name && <p className="m-0 mb-2 text-[17px] font-semibold">{name}</p>}
      {line && <p className="m-0 -mt-1 mb-3 text-[15px] ink2">{line}</p>}
      {m.text && <p className="m-0 mb-2 text-[15px]">{m.text}</p>}
      <div className="flex flex-wrap items-center gap-3">
        <PlayDrop playing={e.playingFrom === from && e.isPlaying} onClick={() => (e.playingFrom === from ? void e.togglePlay() : e.playAll(tracks, false, from))} size={54} label={`Play ${name}`} />
        <span className="text-[14.5px] ink2">{plural(tracks.length, 'song')}</span>
        <Btn kind="cream" size="sm" icon="add" onClick={() => void run(async () => (e.setVault(await bridge().vault.saveQueueAsPlaylist(name, tracks)), e.notify(`${name} is in your library`)))}>
          Keep it
        </Btn>
      </div>
    </Card>
  );
  const link = (url: string) => (/groove:\/\/|[?&](jam|friend)=|\/share\//i.test(url) ? e.setPendingImport(url) : void bridge().window.openExternal(url));
  const answered = m.reply && <Quoted q={m.reply} me={me} who={who} onClick={() => onJump(m.reply!.id)} />;
  if (m.deletedAt)
    body = <span className="inline-block rounded-[18px] px-4 py-2.5 text-[15.5px] ink3" style={{ boxShadow: 'inset 0 0 0 1px var(--line)' }}>Message deleted</span>;
  else if (m.kind === 'text')
    body = (
      <span className={cx('say-text inline-block select-text whitespace-pre-line px-4 py-2.5 text-[16.5px] leading-[1.35]', mine && 'mine', joined && 'joined')} style={{ overflowWrap: 'anywhere' }} onDoubleClick={() => can && settled && react('❤️')}>
        {answered}
        <Words text={m.text} onLink={link} />
      </span>
    );
  else if (m.kind === 'song' && tracks[0])
    body = (
      <Card as="button" level="46%" from={tracks[0].artworkUrl} className="flex w-[min(380px,74vw)] items-center gap-3.5 p-2.5 text-left" onClick={() => (e.currentTrack?.id === tracks[0].id ? void e.togglePlay() : void e.play(tracks[0], tracks, 'USER', 'Messages'))}>
        <Art url={tracks[0].artworkUrl} seed={tracks[0].id} className="h-[66px] w-[66px]" radius={12} />
        <span className="min-w-0 flex-1">
          <b className="clamp2 text-[16.5px] font-semibold leading-[1.2]">{splitTitle(tracks[0].title)[0]}</b>
          <span className="block truncate1 text-[14.5px] ink2">{tracks[0].artist}</span>
        </span>
        <Icon name={e.currentTrack?.id === tracks[0].id && e.isPlaying ? 'pause' : 'play'} size={22} className="mr-2 flex-none" />
      </Card>
    );
  else if (m.kind === 'clip' && m.track && m.clip) body = <ClipCard id={m.id} track={asTrack(m.track)} clip={m.clip} />;
  else if (m.kind === 'playlist' && m.playlist) body = songs(m.playlist.name, m.playlist.name);
  else if (m.kind === 'groove_pick' && m.groove) body = songs('Groove AI’s picks for you both', 'Groove AI picks');
  else if (m.kind === 'blend_request') {
    const st = m.blend?.status || 'pending';
    body = (
      <Card level="50%" className="w-[min(380px,74vw)] p-4">
        <p className="m-0 text-[17px] font-semibold">{st === 'accepted' ? m.blend?.name || 'You two are blended' : mine ? 'You asked to blend' : 'Wants to blend with you'}</p>
        {st === 'accepted' && tracks.length ? (
          <div className="mt-3">{songs('', m.blend?.name || 'Blend')}</div>
        ) : st === 'pending' && !mine ? (
          <div className="mt-3 flex gap-3">
            <Btn size="sm" loading={busy} onClick={() => void run(async () => (await social.blendAnswer(m.id, true), onChanged()))}>
              Mix us
            </Btn>
            <Btn size="sm" kind="cream" onClick={() => void run(async () => (await social.blendAnswer(m.id, false), onChanged()))}>
              Not now
            </Btn>
          </div>
        ) : (
          <p className="m-0 text-[15px] ink2">{st === 'declined' ? 'Not this time' : st === 'accepted' ? 'Your mix is below' : 'Waiting for an answer'}</p>
        )}
      </Card>
    );
  } else if (m.kind === 'blend_ready' && m.blend) {
    const shared = m.blend.sharedArtists || [];
    body = tracks.length ? (
      <div className="flex flex-col gap-1.5">
        {songs(m.blend.name || 'Your Blend', m.blend.name || 'Your Blend', `${m.blend.matchPercent || 0}% alike${shared.length ? `. You both play ${shared.slice(0, 3).join(', ')}` : ''}`)}
      </div>
    ) : (
      <Card level="30%" className="w-[min(380px,74vw)] p-4">
        <p className="m-0 text-[17px] font-semibold">{m.blend.name || 'Your Blend'}</p>
        <p className="m-0 text-[15px] ink2">There’s nothing to mix yet. Play some music first, then blend again.</p>
      </Card>
    );
  } else if (m.kind === 'jam_invite' && m.jam) {
    const inside = e.jamRoom?.roomCode === m.jam.roomCode;
    body = (
      <Card level="50%" className="w-[min(320px,74vw)] p-4">
        <p className="m-0 text-[17px] font-semibold">{mine ? 'You started a room' : 'Come and listen with me'}</p>
        <p className="m-0 mb-3 text-[15px] ink2">Room {m.jam.roomCode}</p>
        {!mine && (
          <Btn size="sm" loading={busy} disabled={inside} onClick={() => void run(async () => (await e.joinJam(m.jam!.roomCode), nav.go({ name: 'together', tab: 'jam' })), 'That room has closed')}>
            {inside ? 'You’re in it' : 'Join'}
          </Btn>
        )}
      </Card>
    );
  }
  return (
    <div id={`m-${m.id}`} className={cx('surface group relative flex flex-col', mine ? 'items-end' : 'items-start', !joined && 'mb-4')} style={{ opacity: m.pending ? 0.6 : 1 }} onContextMenu={(ev) => (ev.preventDefault(), justHeld() || options(ev))}>
      {touch && can && (
        <span ref={hint} className="answer-hint" aria-hidden>
          <Icon name="chat" size={19} />
        </span>
      )}
      {m.note && <p className="m-0 mb-1 text-[15px] ink2">{m.note}</p>}
      <div ref={ref} className={cx('flex max-w-full items-center gap-1 touch-pan-y', mine && 'flex-row-reverse')}>
        <div className="min-w-0 max-w-[min(560px,82vw)]">
          {m.kind !== 'text' && answered}
          {body}
        </div>
        {settled && (
          <span className="beside">
            {can && <IconBtn icon="chat" label="Answer" size={34} iconSize={17} onClick={onAnswer} />}
            <IconBtn icon="more" label="More for this message" size={34} iconSize={17} onClick={(ev) => options((ev.currentTarget as HTMLElement).getBoundingClientRect())} />
          </span>
        )}
      </div>
      {marks.length > 0 && (
        <span className={cx('relative -mt-2 flex gap-1', mine ? 'mr-2.5' : 'ml-2.5')}>
          {marks.map(([r, n]) => (
            <button key={r} type="button" className="react-chip pop-in" aria-pressed={own === r} aria-label={`${r}, ${n}`} disabled={!can} onClick={() => react(r)}>
              {r}
              {n > 1 && <b>{n}</b>}
            </button>
          ))}
        </span>
      )}
      {!joined && (
        <span className="mt-1 px-2 text-[13px] ink3">
          {m.failed ? (
            <button className="font-semibold underline underline-offset-4" style={{ color: 'var(--alert)' }} onClick={onRetry}>
              {m.waiting ? 'Goes out when you’re online. Try now' : 'Didn’t send. Try again'}
            </button>
          ) : m.pending ? (
            'Sending'
          ) : (
            `${clockOf(m.createdAt)}${mine && m.readAt ? ', seen' : ''}`
          )}
        </span>
      )}
      <Confirm
        open={sure}
        danger
        title="Delete this message?"
        body={`It goes for ${who} too.`}
        confirm="Delete"
        onClose={() => setSure(false)}
        onConfirm={() => void social.unsend(withId, m.id).then(onChanged).catch((err) => e.notify(socialError(err)))}
      />
      {report && <ReportDialog open userId={m.from} name="this message" messageId={m.id} onClose={() => setReport(false)} />}
    </div>
  );
}

// ------------------------------------------------------------------ community
export type CommunityTab = 'charts' | 'battles' | 'bounties' | 'rooms' | 'twins';
let lastTab: CommunityTab = 'charts';
export function CommunityPage({ tab }: { tab?: CommunityTab }) {
  const [t, setTab] = useState<CommunityTab>(tab || lastTab);
  // Coming back from a playlist, you're on the tab you left.
  const setT = (x: CommunityTab) => setTab((lastTab = x));
  useEffect(() => void (tab && setT(tab)), [tab]);
  return (
    <div>
      <Title>Community</Title>
      <div data-tour="community_tabs" className="mb-5 max-w-full">
        <Segmented<CommunityTab> value={t} onChange={setT} options={[{ value: 'charts', label: 'Charts' }, { value: 'battles', label: 'Battles' }, { value: 'bounties', label: 'Song requests' }, { value: 'rooms', label: 'Open rooms' }, { value: 'twins', label: 'Your twins' }]} />
      </div>
      {t === 'charts' ? <Charts /> : t === 'battles' ? <Battles /> : t === 'bounties' ? <Asks /> : t === 'rooms' ? <Rooms /> : <Twins />}
    </div>
  );
}
/** Loads once, keeps what was there while refreshing. */
function useLoad<T>(cached: T | null | undefined, f: () => Promise<T>) {
  const [d, setD] = useState<T | null>(null);
  const [error, setError] = useState('');
  const load = () => f().then((r) => (setD(r), setError(''))).catch((err) => setError(socialError(err)));
  useRefresh(load);
  useEffect(() => void load(), []);
  const now = d ?? cached ?? null;
  return { d: now, setD, error: now ? '' : error, load };
}
const Oops = ({ error, load }: { error: string; load: () => void }) => <Empty title="This didn’t load" body={error} action="Try again" onAction={load} />;

function Charts() {
  const nav = useNav();
  const { d, error, load } = useLoad(useChartsCache(), () => community.charts());
  if (error) return <Oops error={error} load={load} />;
  if (!d) return <Loading />;
  if (!d.curators.length && !d.playlists.length) return <Empty title="A quiet week so far" body="Make one of your playlists public. When people steal it, you go up the chart." />;
  const most = Math.max(1, ...d.curators.map((c) => c.stealsThisWeek));
  return (
    <>
      <Card dry className="flex items-end justify-center gap-[clamp(8px,2vw,22px)] p-4 pt-6">
        {d.curators.slice(0, 5).map((c, i) => (
          <button key={c.user.id} className="surface press flex min-w-0 max-w-[130px] flex-1 flex-col items-center text-center" style={{ ['--i' as string]: i * 2, order: [2, 1, 3, 0, 4][i] }} onClick={() => nav.go({ name: 'profile', id: c.user.id })}>
            <Avatar name={c.user.username} size={[64, 54, 50, 44, 44][i]} />
            <b className="mt-2 max-w-full truncate1 text-[14.5px] font-semibold">{c.user.username}</b>
            <span className="text-[13px] ink2">{plural(c.stealsThisWeek, 'steal')}</span>
            <Glass k={0.2 + (c.stealsThisWeek / most) * 0.76} className="mt-2.5 grid h-[clamp(90px,17vh,150px)] w-full place-items-end justify-center pb-2.5">
              <b className="hk text-[28px]">{i + 1}</b>
            </Glass>
          </button>
        ))}
      </Card>
      {d.playlists.length > 0 && (
        <>
          <H>Stolen most this week</H>
          <div className="tiles">
            {d.playlists.map((p) => (
              <PublicTile key={p.publicId} p={p as unknown as PublicPlaylistSummary} note={`${p.ownerName}, ${plural(p.stealsThisWeek, 'steal')}`} />
            ))}
          </div>
        </>
      )}
    </>
  );
}
function Battles() {
  const e = useEng();
  const { d, setD, error, load } = useLoad(useBattlesCache(), () => community.battles(true));
  const [starting, setStarting] = useState(false);
  const vote = async (b: Battle, side: 'a' | 'b') => {
    try {
      const nb = await community.vote(b.id, side);
      setD(d && { ...d, active: d.active.map((x) => (x.id === nb.id ? nb : x)) });
    } catch (err) {
      e.notify(socialError(err));
    }
  };
  if (error) return <Oops error={error} load={load} />;
  if (!d) return <Loading />;
  return (
    <>
      <div className="mb-4 flex flex-wrap items-center gap-4">
        <p className="m-0 max-w-[52ch] flex-1 text-[15.5px] ink2">Two playlists, one theme, seven days of votes. The winner keeps a trophy.</p>
        <Btn icon="add" onClick={() => setStarting(true)}>
          Start a battle
        </Btn>
      </div>
      {!d.active.length && <Empty title="No battles right now" body="Start one with a playlist you’ve made public." />}
      {d.active.map((b) => (
        <Fight key={b.id} b={b} onVote={(s) => void vote(b, s)} />
      ))}
      {d.recent.length > 0 && <H>How the last ones ended</H>}
      {d.recent.map((b) => (
        <Fight key={b.id} b={b} />
      ))}
      <StartBattle open={starting} onClose={() => setStarting(false)} onStarted={() => (setStarting(false), void load())} />
    </>
  );
}
/** Two playlists and one tank between them: the water stands higher on the side that's winning. */
function Fight({ b, onVote }: { b: Battle; onVote?: (s: 'a' | 'b') => void }) {
  const nav = useNav();
  const total = b.votes.a + b.votes.b;
  const seen = !!b.myVote || b.status === 'finished';
  const share = seen && total ? b.votes.a / total : 0.5;
  const days = Math.ceil(Math.max(0, b.endsAt - Date.now()) / 86_400_000);
  const side = (k: 'a' | 'b') => {
    const p = b[k];
    return (
      <div className={cx('flex min-w-0 flex-1 flex-col', k === 'b' && 'items-end text-right')}>
        {p ? (
          <button className="press w-full max-w-[180px]" onClick={() => nav.go({ name: 'public', id: p.publicId })}>
            <PublicCover p={p as unknown as PublicPlaylistSummary} className="aspect-square w-full" radius={14} />
          </button>
        ) : (
          <span className="text-[15px] ink2">Made private</span>
        )}
        {p && (
          <>
            <b className="mt-2 max-w-full truncate1 text-[16px] font-semibold">{p.name}</b>
            <span className="text-[14px] ink2">{p.ownerName}</span>
          </>
        )}
        {onVote && (
          <Btn size="sm" className="mt-2.5" kind={b.myVote === k ? 'bronze' : 'cream'} pressed={b.myVote === k} onClick={() => onVote(k)}>
            {b.myVote === k ? 'Your vote' : 'Vote for this'}
          </Btn>
        )}
      </div>
    );
  };
  return (
    <Card as="article" level={seen ? `${22 + share * 40}%` : '34%'} className="mb-3 max-w-[720px] p-5">
      <h2 className="hk m-0 text-[22px]">
        {b.theme}
      </h2>
      <p className="m-0 mb-4 mt-1 text-[14.5px] ink2">
        {b.status === 'finished' ? (b.winner === 'tie' ? 'It was a tie' : `${b[b.winner as 'a' | 'b']?.name || 'One side'} won`) : days <= 1 ? 'Ends today' : `${days} days left`}. {plural(total, 'vote')}.
      </p>
      <div className="flex gap-8">
        {side('a')}
        {side('b')}
      </div>
      {seen && (
        <>
          <div className="versus mt-4"><i style={{ transform: `scaleX(${share})` }} /></div>
          <div className="mt-1.5 flex justify-between text-[16.5px] font-semibold tnum">
            <span>{Math.round(share * 100)}%</span>
            <span>{100 - Math.round(share * 100)}%</span>
          </div>
        </>
      )}
    </Card>
  );
}
function StartBattle({ open, onClose, onStarted }: { open: boolean; onClose: () => void; onStarted: () => void }) {
  const e = useEng();
  const [mine, setMine] = useState<PublicPlaylistSummary[] | null>(null);
  const [others, setOthers] = useState<PublicPlaylistSummary[]>([]);
  const [q, setQ] = useState('');
  const [a, setA] = useState('');
  const [b, setB] = useState('');
  const [theme, setTheme] = useState('');
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    if (!open) return;
    setA('');
    setB('');
    setTheme('');
    void bridge().cloud.myPublicPlaylists().then(setMine).catch(() => setMine([]));
  }, [open]);
  useEffect(() => {
    if (!open) return;
    const t = setTimeout(() => void bridge().cloud.publicPlaylists(q, 'steals').then((r) => setOthers(r.filter((x) => !mine?.some((m) => m.publicId === x.publicId)).slice(0, 12))).catch(() => setOthers([])), 280);
    return () => clearTimeout(t);
  }, [q, open, mine]);
  const pick = (l: PublicPlaylistSummary[], sel: string, set: (id: string) => void) => (
    <div className="flex gap-4 overflow-x-auto py-2 [scrollbar-width:none]">
      {l.map((p) => (
        <button key={p.publicId} aria-pressed={sel === p.publicId} className="press w-[116px] flex-none text-left transition-opacity" style={{ opacity: sel && sel !== p.publicId ? 0.45 : 1 }} onClick={() => set(p.publicId)}>
          <PublicCover p={p} className="aspect-square w-full" radius={13} />
          <b className="mt-1.5 block truncate1 text-[14.5px]">{p.name}</b>
        </button>
      ))}
    </div>
  );
  return (
    <Modal open={open} onClose={onClose} title="Start a battle" width={640}>
      <Field value={theme} onChange={setTheme} placeholder="The theme, like best road trip" />
      <p className="mb-0 mt-5 text-[16px] font-semibold">Yours</p>
      {mine && !mine.length ? <p className="m-0 text-[15.5px] ink2">Make one of your playlists public first, from its page. A battle always has one of your own in it.</p> : pick(mine || [], a, setA)}
      <p className="mb-2 mt-4 text-[16px] font-semibold">Against</p>
      <Field value={q} onChange={setQ} placeholder="Find a public playlist" icon="search" />
      {pick(others, b, setB)}
      <Btn
        size="lg"
        className="mt-5 w-full"
        loading={busy}
        disabled={!a || !b || theme.trim().length < 2}
        onClick={async () => {
          setBusy(true);
          await community.startBattle(a, b, theme).then(() => (e.notify('It’s on. Voting runs for a week.'), onStarted())).catch((err) => e.notify(socialError(err)));
          setBusy(false);
        }}
      >
        Start
      </Btn>
    </Modal>
  );
}

function Asks() {
  const e = useEng();
  const nav = useNav();
  const { d, error, load } = useLoad(useBountiesCache(), () => community.bounties(true));
  const [text, setText] = useState('');
  const [open, setOpen] = useState<string | null>(null);
  const ask = async () => {
    if (text.trim().length < 4) return;
    await community.postBounty(text).then(() => (setText(''), load())).catch((err) => e.notify(socialError(err)));
  };
  if (error) return <Oops error={error} load={load} />;
  return (
    <>
      <div className="composer mb-4 flex max-w-[720px] items-center gap-2 py-1.5 pl-4 pr-1.5">
        <input value={text} onChange={(ev) => setText(ev.target.value)} onKeyDown={(ev) => ev.key === 'Enter' && void ask()} placeholder="Ask for a song: something for a long night drive" aria-label="Ask people for a song" className="h-[44px] min-w-0 flex-1 bg-transparent text-[16.5px] outline-none" />
        <Send onClick={() => void ask()} off={text.trim().length < 4} />
      </div>
      {!d ? (
        <Loading />
      ) : (
        <div className="grid items-start gap-x-6 gap-y-6 lg:grid-cols-[minmax(0,1.7fr)_minmax(0,1fr)]">
          <div className="rows">
            {!d.bounties.length && <Empty title="No one’s asking right now" body="Ask for a song, and people who know one will answer." />}
            {d.bounties.map((b, i) => (
              <Card as="button" key={b.id} level={`${Math.min(80, 18 + b.answers * 14)}%`} className="surface block w-full p-4 text-left" style={{ ['--i' as string]: Math.min(i, 10) }} onClick={() => setOpen(b.id)}>
                <b className="block text-[17px] font-semibold leading-[1.25]">{b.text}</b>
                <span className="mt-1 block text-[14.5px] ink2">
                  {b.username}, {agoText(b.createdAt)}. {b.answers ? plural(b.answers, 'answer') : 'No answers yet'}.
                </span>
              </Card>
            ))}
          </div>
          {!!d.leaders.length && (
            <aside>
              <p className="m-0 mb-2.5 text-[15.5px] font-semibold">Best at finding songs</p>
              <Card level="50px" className="group px-3 py-1">
              {d.leaders.map((l) => (
                <button key={l.id} className="line press flex w-full items-center gap-3 py-2.5 text-left" onClick={() => nav.go({ name: 'profile', id: l.id })}>
                  <Avatar name={l.username} size={38} />
                  <b className="min-w-0 flex-1 truncate1 text-[16px] font-semibold">{l.username}</b>
                  <span className="text-[16px] font-semibold tnum">{l.points}</span>
                </button>
              ))}
              </Card>
            </aside>
          )}
        </div>
      )}
      <AskSheet id={open} onClose={() => (setOpen(null), void load())} />
    </>
  );
}
function AskSheet({ id, onClose }: { id: string | null; onClose: () => void }) {
  const e = useEng();
  const [d, setD] = useState<{ bounty: Bounty; answers: BountyAnswer[]; isMine: boolean } | null>(null);
  const [picking, setPicking] = useState(false);
  const [report, setReport] = useState<{ kind: 'bounty' | 'answer'; id: string } | null>(null);
  const load = () => id && community.bounty(id).then(setD).catch((err) => e.notify(socialError(err)));
  useEffect(() => {
    setD(null);
    void load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);
  const all = (d?.answers || []).map((a) => asTrack(a.track));
  return (
    <Modal open={!!id} onClose={onClose} title={d?.bounty.text || ''} width={640}>
      {!d ? (
        <Loading />
      ) : (
        <>
          {!d.answers.length && <p className="m-0 mb-4 text-[15.5px] ink2">No answers yet. {d.isMine ? 'Give it a little time.' : 'Know one?'}</p>}
          {d.answers.map((a, i) => (
            <div key={a.id} className="mb-2">
              <Row t={all[i]} list={all} from="Song requests" />
              <p className="m-0 flex flex-wrap items-center gap-3 pl-[72px] pt-1 text-[14.5px] ink2">
                {a.picked ? `Picked, from ${a.username}` : `From ${a.username}`}
                {a.note ? `. ${a.note}` : ''}
                {d.isMine && !a.picked && (
                  <button className="font-semibold text-[var(--ink)] underline underline-offset-4" onClick={async () => (await community.pickAnswer(a.id).catch((err) => e.notify(socialError(err))), void load())}>
                    This is the one
                  </button>
                )}
              </p>
            </div>
          ))}
          {d.isMine ? (
            d.bounty.status === 'open' && (
              <Btn kind="cream" className="mt-5" onClick={async () => (await community.closeBounty(d.bounty.id).catch((err) => e.notify(socialError(err))), onClose())}>
                Stop asking
              </Btn>
            )
          ) : (
            <div className="mt-5 flex items-center gap-3">
              <Btn size="lg" icon="music" onClick={() => setPicking(true)}>
                Suggest a song
              </Btn>
              <Btn kind="ghost" onClick={() => setReport({ kind: 'bounty', id: d.bounty.id })}>
                Report
              </Btn>
            </div>
          )}
          {report && <ReportDialog open userId={d.bounty.userId} name="this post" content={report} onClose={() => setReport(null)} />}
          <SongPicker open={picking} onClose={() => setPicking(false)} onPick={(t, note) => (setPicking(false), void community.answerBounty(id!, t, note).then(() => void load()).catch((err) => e.notify(socialError(err))))} />
        </>
      )}
    </Modal>
  );
}

function Rooms() {
  const e = useEng();
  const nav = useNav();
  const [rooms, setRooms] = useState<PublicJamRoom[] | null>(null);
  const [name, setName] = useState('');
  const [busy, setBusy] = useState('');
  const load = () => jamRooms().then(setRooms).catch(() => setRooms((r) => r || []));
  useEffect(() => {
    void load();
    const id = setInterval(() => void load(), 15_000);
    return () => clearInterval(id);
  }, []);
  const enter = async (id: string, f: () => Promise<unknown>, bad: string) => {
    setBusy(id);
    await f().then(() => nav.go({ name: 'together', tab: 'jam' })).catch(() => (e.notify(bad), void load()));
    setBusy('');
  };
  return (
    <>
      {rooms === null ? (
        <Loading />
      ) : rooms.length ? (
        rooms.map((r, i) => (
          <Card key={r.roomCode} from={r.nowPlaying?.artworkUrl} level="48%" className="surface mb-3 flex flex-wrap items-center gap-4 p-3.5" style={{ ['--i' as string]: i }}>
            <Art url={r.nowPlaying?.artworkUrl} seed={r.roomCode} className="h-[72px] w-[72px]" radius={13} />
            <div className="min-w-0 flex-1 basis-[180px]">
              <b className="block truncate1 text-[17.5px] font-semibold">{r.title}</b>
              <span className="block truncate1 text-[15px]">{r.nowPlaying ? `${splitTitle(r.nowPlaying.title)[0]}, ${r.nowPlaying.artist}` : 'Choosing a song'}</span>
              <span className="text-[14.5px] ink2">
                {r.hostName}’s room, {r.listeners} listening
              </span>
            </div>
            <Btn loading={busy === r.roomCode} disabled={e.jamRoom?.roomCode === r.roomCode} onClick={() => void enter(r.roomCode, () => e.joinJam(r.roomCode), 'That room has closed')}>
              {e.jamRoom?.roomCode === r.roomCode ? 'You’re in it' : 'Join'}
            </Btn>
          </Card>
        ))
      ) : (
        <Empty title="No open rooms right now" body="Open one, and anyone on Groove can come and listen." />
      )}
      {!e.jamRoom && (
        <div className="mt-4 flex max-w-[560px] flex-wrap items-center gap-3">
          <Field value={name} onChange={setName} placeholder="Name your room" className="min-w-[220px] flex-1" />
          <Btn loading={busy === 'new'} onClick={() => void enter('new', () => e.createJam({ isPublic: true, title: name.trim() || undefined }), 'Couldn’t open a room')}>
            Open a room
          </Btn>
        </div>
      )}
    </>
  );
}

function Twins() {
  const e = useEng();
  const nav = useNav();
  const { d, error, load } = useLoad(useTwinsCache(), () => community.twins());
  const [asked, setAsked] = useState<Set<string>>(new Set());
  if (error) return <Oops error={error} load={load} />;
  if (!d) return <Loading />;
  if (d.needMore || !d.twins.length) return <Empty title={d.needMore ? 'Listen a little more first' : 'No twins yet'} body={d.needMore ? 'Groove needs to know a few of your artists before it can find someone like you.' : 'Check back as more people join.'} />;
  return (
    <div className="people wide">
      {d.twins.map((t, i) => (
        <Card key={t.id} level={`${t.match}%`} className="surface flex flex-col items-center px-4 pb-4 pt-5 text-center" style={{ ['--i' as string]: i }}>
          <button className="press flex max-w-full flex-col items-center" onClick={() => nav.go({ name: 'profile', id: t.id })}>
            <Avatar name={t.username} size={72} />
            <b className="hk mt-3 text-[30px] tnum">{t.match}%</b>
            <b className="max-w-full truncate1 text-[16.5px] font-semibold">{t.username}</b>
          </button>
          <span className="line-clamp-2 text-[14px] leading-[1.3] ink2">{t.sharedArtists.length ? `You both play ${t.sharedArtists.slice(0, 3).join(', ')}` : 'Likes what you like'}</span>
          {!t.isFriend && (
            <Btn size="sm" className="mt-3" kind={asked.has(t.id) ? 'cream' : 'bronze'} disabled={asked.has(t.id)} onClick={() => void social.friendAction('request', t.id).then(() => setAsked((s) => new Set(s).add(t.id))).catch((err) => e.notify(socialError(err)))}>
              {asked.has(t.id) ? 'Asked' : 'Add friend'}
            </Btn>
          )}
        </Card>
      ))}
    </div>
  );
}
