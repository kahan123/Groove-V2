import React, { useEffect, useMemo, useState } from 'react';
import type { AdminBroadcastMessage, AdminOverviewResponse, AdminUserDetailResponse } from '../../../electron/types';
import { bridge, useEng } from '../../engine/useEngine';
import { CountUp } from '../effects';
import { cleanDetail, cleanMessages, cleanOverview } from '../../engine/adminData';
import { social, socialError, useFriendsCache } from '../../engine/social';
import { Icon } from '../icons';
import { Avatar, Btn, Chip, Confirm, Empty, Field, fmtTime, IconBtn, Label, Mono, relTime, SectionHead, Skeleton, Spinner, Switch, Tag, TextArea, useCompact } from '../kit';
import { useNav } from '../nav';

const hours = (ms: number) => Math.round(ms / 3_600_000);

/** What the console showed a moment ago, so coming back from a listener doesn't start over. Only in memory: these are other people's records. */
let last: AdminOverviewResponse | null = null;

/**
 * Where you stand with someone, and the next step: ask to be friends, take that back, or say yes. An admin can ask
 * anyone from here, also people who can't be found by their name.
 */
function AddFriend({ id, name, small }: { id: string; name: string; small?: boolean }) {
  const e = useEng();
  const nav = useNav();
  const f = useFriendsCache();
  const [busy, setBusy] = useState(false);
  if (!f || id === e.vault?.account.user?.id) return small ? <span className="w-10 flex-none" /> : null;
  const has = (l: { id: string }[]) => l.some((x) => x.id === id);
  const act = async (action: string, say: string) => {
    setBusy(true);
    try {
      const r = await social.friendAction(action, id);
      e.notify(action === 'request' && r.relation === 'friends' ? `You and ${name} are friends` : say);
      void social.friends(true).catch(() => {});
    } catch (err) {
      e.notify(socialError(err));
    } finally {
      setBusy(false);
    }
  };
  const [icon, label, run]: ['add' | 'check' | 'chat' | 'heart', string, () => void] = has(f.friends)
    ? ['chat', 'Write a message', () => nav.go({ name: 'messages', with: id })]
    : has(f.outgoing)
      ? ['check', 'Request sent', () => void act('cancel', 'Request taken back')]
      : has(f.incoming)
        ? ['heart', 'Accept their request', () => void act('accept', `You and ${name} are friends`)]
        : ['add', 'Add friend', () => void act('request', `${name} has your friend request`)];
  if (has(f.blocked)) return small ? <span className="w-10 flex-none" /> : null;
  return small ? (
    <IconBtn icon={icon} label={icon === 'check' ? `Request sent to ${name}. Tap to take it back` : `${label}: ${name}`} size={40} iconSize={18} disabled={busy} active={icon === 'heart'} className={icon === 'check' ? 'ink3' : ''} onClick={run} />
  ) : (
    <Btn kind={icon === 'heart' ? 'bronze' : 'cream'} className={icon === 'heart' ? '' : 'ink'} icon={icon} loading={busy} title={icon === 'check' ? 'Tap to take it back' : undefined} onClick={run}>
      {label}
    </Btn>
  );
}

export function AdminPage() {
  const e = useEng();
  const nav = useNav();
  const compact = useCompact();
  const [o, setO] = useState<AdminOverviewResponse | null>(last);
  const [msgs, setMsgs] = useState<AdminBroadcastMessage[]>(last?.messages || []);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [q, setQ] = useState('');
  const [del, setDel] = useState<string | null>(null);
  const load = async () => {
    setLoading(true);
    setError(null);
    try {
      const r = cleanOverview(await bridge().cloud.adminOverview());
      last = r;
      setO(r);
      setMsgs(r.messages || []);
    } catch (err: any) {
      setError(err?.message || 'Couldn’t load the console');
    } finally {
      setLoading(false);
    }
  };
  useEffect(() => {
    void load();
    void social.friends().catch(() => {});
  }, []);
  const users = useMemo(
    () =>
      (o?.users || [])
        .filter((u) => !q || u.username.toLowerCase().includes(q.toLowerCase()) || u.email.toLowerCase().includes(q.toLowerCase()))
        .sort((a, b) => Number(b.isOnline) - Number(a.isOnline) || b.lastSeenAt - a.lastSeenAt),
    [o, q]
  );
  if (!e.vault?.account.user?.isAdmin) return <Empty icon="shield" title="Admins only" body="This console is only for Groove admins." />;
  const s = o?.summary;

  return (
    <div className="pb-10">
      <div className="mb-6 flex items-center gap-3">
        <h1 className="hk m-0 flex-1 text-[54px] leading-[1.02]">Admin</h1>
        {loading ? <Spinner /> : <IconBtn icon="refresh" label="Refresh" onClick={() => void load()} />}
      </div>
      {error && <p className="mb-4 text-[13.5px]" style={{ color: 'var(--alert)' }}>{error}</p>}
      <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
        {[
          ['Listeners', s?.totalUsers],
          ['Online now', s?.onlineNowCount],
          ['Plays', s?.totalPlays],
          ['Hours listened', s ? hours(s.totalListeningMs) : undefined],
        ].map(([l, v], i) => (
          <div key={l as string} className="satin rise rounded-[22px] p-5" style={{ ['--i' as any]: i }}>
            <div className="flex items-center gap-2">
              {l === 'Online now' && <span className="sonar h-2 w-2 rounded-full" style={{ background: 'var(--sage)' }} />}
              <Mono>{l}</Mono>
            </div>
            <div className="hk mt-2 text-[32px] tnum">{v === undefined ? <Skeleton w={70} h={30} /> : <CountUp value={v as number} />}</div>
          </div>
        ))}
      </div>

      <div className="mt-8 grid gap-6 xl:grid-cols-[420px_minmax(0,1fr)]">
        <div>
          <SectionHead title="New broadcast" />
          <div className="satin rounded-[24px] p-5">
            <Composer users={o?.users || []} onSent={setMsgs} />
          </div>
          {msgs.length > 0 && (
            <>
              <SectionHead title="Broadcasts" className="mt-8" />
              <div className="flex flex-col gap-2">
                {msgs.map((m) => (
                  <div key={m.id} className="satin flex items-start gap-3 rounded-[18px] p-4">
                    <div className="min-w-0 flex-1">
                      <div className="mb-1 flex flex-wrap gap-1.5">
                        <Tag tone={m.severity === 'warning' || m.severity === 'urgent' ? 'alert' : m.severity === 'feature' ? 'mist' : 'well'}>{m.severity}</Tag>
                        {m.isDirect && <Tag tone="ink">To {m.targetLabel || m.targetEmail || 'one listener'}</Tag>}
                      </div>
                      <div className="truncate1 text-[14px] font-semibold">{m.title || m.body}</div>
                      {m.title && <div className="clamp2 text-[12.5px] ink2">{m.body}</div>}
                      <div className="mt-1 text-[12px] ink3">
                        {relTime(m.createdAt)}
                        {m.dismissCount ? ` · dismissed ${m.dismissCount}×` : ''}
                      </div>
                    </div>
                    <div className="flex flex-col items-end gap-2">
                      <Switch checked={m.active !== false} onChange={async (v) => setMsgs(cleanMessages(await bridge().cloud.adminToggleMessage(m.id, v)))} label={`Show ${m.title}`} />
                      <IconBtn icon="trash" label="Delete broadcast" size={30} iconSize={15} onClick={() => setDel(m.id)} />
                    </div>
                  </div>
                ))}
              </div>
            </>
          )}
        </div>
        <div className="min-w-0">
          <Reports />
          <Crashes />
          <div className="mb-3 flex flex-wrap items-center gap-3">
            <h2 className="m-0 flex-1 text-[20px] font-bold">Listeners</h2>
            <Field value={q} onChange={setQ} placeholder="Search by name or email" icon="search" className="h-11 w-full sm:w-[300px]" />
          </div>
          <div className="satin overflow-hidden rounded-[22px]">
            {!compact && (
              <div className="grid grid-cols-[minmax(0,2fr)_minmax(0,1.6fr)_80px_70px_60px_60px] gap-3 border-b py-2.5 pl-4 pr-[60px] text-[12px] font-semibold ink2" style={{ borderColor: 'var(--divider)' }}>
                <span>Listener</span>
                <span>Status</span>
                <span>Plays</span>
                <span>Hours</span>
                <span>Lists</span>
                <span>AI today</span>
              </div>
            )}
            {!o && Array.from({ length: 6 }).map((_, i) => <Skeleton key={i} h={60} r={0} className="border-b" />)}
            {users.map((u) => {
              const status = u.isOnline && u.nowPlaying?.title ? `♪ ${u.nowPlaying.title}, ${u.nowPlaying.artist}` : u.isOnline ? `Online on ${u.lastPlatform || 'the app'}` : u.lastSeenAt ? `Seen ${relTime(u.lastSeenAt)}${u.lastPlatform ? ` on ${u.lastPlatform}` : ''}` : 'Never opened the app';
              const who = (
                <span className="flex min-w-0 flex-1 items-center gap-3">
                  <Avatar name={u.username} size={compact ? 44 : 36} online={u.isOnline} />
                  <span className="min-w-0">
                    <span className="block truncate1 font-semibold">
                      {u.username} {u.isAdmin && <Tag tone="ink">Admin</Tag>}
                    </span>
                    <span className="block truncate1 text-[12.5px] ink2">{u.email}</span>
                    {compact && (
                      <span className="block truncate1 text-[12.5px]" style={{ color: u.isOnline ? 'var(--sage)' : 'var(--ink-2)' }}>
                        {status}
                      </span>
                    )}
                  </span>
                </span>
              );
              return compact ? (
                <div key={u.id} className="hover-row flex items-center border-b pr-2" style={{ borderColor: 'var(--divider)' }}>
                <button onClick={() => nav.go({ name: 'adminUser', id: u.id })} className="flex min-w-0 flex-1 items-center gap-3 py-3 pl-4 pr-2 text-left text-[15px]">
                  {who}
                  <span className="flex-none text-right text-[13px] tnum">
                    <b className="block text-[16px]">{u.totalPlays}</b>
                    <span className="ink2">{u.totalPlays === 1 ? 'play' : 'plays'}</span>
                  </span>
                </button>
                <AddFriend id={u.id} name={u.username} small />
                </div>
              ) : (
                <div key={u.id} className="hover-row flex items-center border-b pr-2" style={{ borderColor: 'var(--divider)' }}>
                <button onClick={() => nav.go({ name: 'adminUser', id: u.id })} className="grid min-w-0 flex-1 grid-cols-[minmax(0,2fr)_minmax(0,1.6fr)_80px_70px_60px_60px] items-center gap-3 py-2.5 pl-4 pr-3 text-left text-[14px]">
                  {who}
                  <span className="truncate1 text-[13px]" style={{ color: u.isOnline ? 'var(--sage)' : 'var(--ink-2)' }}>
                    {status}
                  </span>
                  <span className="text-[13px] tnum">{u.totalPlays}</span>
                  <span className="text-[13px] tnum">{hours(u.totalListeningMs)}</span>
                  <span className="text-[13px] tnum">{u.playlistCount}</span>
                  <span className="text-[13px] tnum">{u.aiToday ?? 0}</span>
                </button>
                <AddFriend id={u.id} name={u.username} small />
                </div>
              );
            })}
            {o && users.length === 0 && <p className="p-6 text-center text-[13.5px] ink2">No one matches.</p>}
          </div>
        </div>
      </div>
      <Confirm open={!!del} danger title="Delete this broadcast?" body="It disappears from every device right away." confirm="Delete" onConfirm={async () => del && setMsgs(await bridge().cloud.adminDeleteMessage(del))} onClose={() => setDel(null)} />
    </div>
  );
}

interface Report {
  id: string;
  reason: string;
  status: string;
  kind: string;
  quote: string | null;
  contentId: string | null;
  createdAt: number;
  reporter: string;
  targetUserId: string;
  target: string;
  targetBanned: boolean;
}
const admin = <T,>(body: Record<string, unknown>) => bridge().cloud.social<T>('POST', '/api/admin', body);
const WHAT: Record<string, string> = { person: 'a person', bounty: 'a song request', answer: 'an answer', playlist: 'a public playlist' };

/** Everything people have reported, with what was said, and what can be done about it. */
function Reports() {
  const e = useEng();
  const nav = useNav();
  const [list, setList] = useState<Report[] | null>(null);
  const [all, setAll] = useState(false);
  const [ban, setBan] = useState<Report | null>(null);
  const load = () => bridge().cloud.social<{ reports: Report[] }>('GET', '/api/admin?reports=1').then((r) => setList(r.reports)).catch(() => setList([]));
  useEffect(() => void load(), []);
  const run = async (body: Record<string, unknown>, say: string) => {
    try {
      await admin(body);
      e.notify(say);
      await load();
    } catch (err: any) {
      e.notify(err?.message || 'That didn’t work');
    }
  };
  const open = (list || []).filter((r) => r.status !== 'closed');
  const shown = all ? list || [] : open;
  if (!list || !list.length) return null;
  return (
    <div className="mb-8">
      <div className="mb-3 flex items-center gap-3">
        <h2 className="m-0 flex-1 text-[20px] font-bold">Reports{open.length ? `, ${open.length} to look at` : ''}</h2>
        <Btn kind="cream" size="sm" onClick={() => setAll(!all)}>
          {all ? 'Only open ones' : 'Show closed too'}
        </Btn>
      </div>
      {!shown.length && <p className="m-0 text-[14px] ink2">All dealt with.</p>}
      {shown.map((r) => (
        <div key={r.id} className="satin mb-2 rounded-[18px] p-4" style={{ opacity: r.status === 'closed' ? 0.6 : 1 }}>
          <div className="text-[14px]">
            <b>{r.reporter}</b> reported {WHAT[r.kind] || 'something'} by{' '}
            <button className="font-bold underline underline-offset-4" onClick={() => nav.go({ name: 'adminUser', id: r.targetUserId })}>
              {r.target}
            </button>
            , {relTime(r.createdAt)}
          </div>
          <div className="mt-1 text-[14px]">{r.reason}</div>
          {r.quote && <div className="well mt-2 rounded-[12px] px-3 py-2 text-[13.5px]">“{r.quote}”</div>}
          {r.status !== 'closed' && (
            <div className="mt-3 flex flex-wrap gap-2">
              <Btn kind="cream" size="sm" icon="check" onClick={() => void run({ action: 'report_close', reportId: r.id }, 'Closed')}>
                Nothing wrong
              </Btn>
              {r.contentId && (
                <Btn kind="cream" size="sm" icon="trash" onClick={() => void run({ action: 'remove_post', kind: r.kind, id: r.contentId }, 'Taken down').then(() => run({ action: 'report_close', reportId: r.id }, 'Taken down'))}>
                  Take it down
                </Btn>
              )}
              {!r.targetBanned && (
                <Btn kind="cream" size="sm" icon="lock" onClick={() => setBan(r)}>
                  Suspend {r.target}
                </Btn>
              )}
            </div>
          )}
        </div>
      ))}
      <Confirm open={!!ban} danger title={`Suspend ${ban?.target}?`} body="They are signed out everywhere and can’t come back until you lift it. Their public playlists and posts go." confirm="Suspend" onClose={() => setBan(null)} onConfirm={async () => ban && (await run({ action: 'ban', userId: ban.targetUserId, reason: ban.reason }, `${ban.target} is suspended`), await run({ action: 'report_close', reportId: ban.id }, `${ban.target} is suspended`))} />
    </div>
  );
}

interface CrashRow {
  message: string;
  page: string;
  version: string;
  platform: string;
  count: number;
  people: number;
  lastAt: number;
  stack: string;
}
/** What broke in people's apps, the most common first, with enough to find it. */
function Crashes() {
  const e = useEng();
  const [list, setList] = useState<CrashRow[]>([]);
  useEffect(() => {
    void bridge().cloud.social<{ crashes?: CrashRow[] }>('GET', '/api/admin?crashes=1').then((r) => setList(r.crashes || [])).catch(() => {});
  }, []);
  if (!list.length) return null;
  return (
    <div className="mb-8">
      <div className="mb-3 flex items-center gap-3">
        <h2 className="m-0 flex-1 text-[20px] font-bold">Crashes</h2>
        <Btn kind="cream" size="sm" onClick={() => void admin({ action: 'crashes_clear' }).then(() => (setList([]), e.notify('Cleared'))).catch((err) => e.notify(err?.message || 'That didn’t work'))}>
          Clear
        </Btn>
      </div>
      {list.map((c) => (
        <details key={c.message + c.page + c.version} className="satin mb-2 rounded-[18px] p-4">
          <summary className="cursor-pointer text-[14px]">
            <b className="break-words">{c.message}</b>
            <span className="mt-1 block text-[12.5px] ink2">
              {c.count} time{c.count === 1 ? '' : 's'} for {c.people} {c.people === 1 ? 'person' : 'people'}, on {c.page} in {c.version || 'an old version'} ({c.platform}), last {relTime(c.lastAt)}
            </span>
          </summary>
          <pre className="well scroll mt-3 max-h-[260px] whitespace-pre-wrap break-words rounded-[12px] p-3 text-[11.5px]">{c.stack}</pre>
        </details>
      ))}
    </div>
  );
}

function Composer({ users, onSent, targetUserId }: { users: AdminOverviewResponse['users']; onSent?: (m: AdminBroadcastMessage[]) => void; targetUserId?: string }) {
  const e = useEng();
  const [title, setTitle] = useState('');
  const [body, setBody] = useState('');
  const [sev, setSev] = useState<'info' | 'feature' | 'warning' | 'urgent'>('info');
  const [handle, setHandle] = useState('');
  const [dismissible, setDismissible] = useState(true);
  const [busy, setBusy] = useState(false);
  const target = targetUserId ? null : users.find((u) => handle && (u.email.toLowerCase() === handle.toLowerCase() || u.username.toLowerCase() === handle.replace(/^@/, '').toLowerCase()));
  return (
    <div>
      <Label>Title</Label>
      <Field value={title} onChange={setTitle} placeholder="New: lyric posters" />
      <div className="h-3" />
      <Label>Message</Label>
      <TextArea value={body} onChange={setBody} rows={3} placeholder="What should people know?" />
      <div className="mt-3 flex flex-wrap gap-2">
        {(['info', 'feature', 'warning', 'urgent'] as const).map((s) => (
          <Chip key={s} size="sm" label={s[0].toUpperCase() + s.slice(1)} selected={sev === s} onClick={() => setSev(s)} />
        ))}
      </div>
      {!targetUserId && (
        <>
          <div className="h-3" />
          <Label right={target ? <span className="text-[12px] bronze-ink">Sends to {target.username}</span> : null}>Send to</Label>
          <Field value={handle} onChange={setHandle} placeholder="Everyone (or an email / @name)" icon="user" />
        </>
      )}
      <div className="mt-3 flex items-center">
        <span className="flex-1 text-[13.5px]">People can dismiss it</span>
        <Switch checked={dismissible} onChange={setDismissible} />
      </div>
      <Btn
        kind="bronze"
        icon="megaphone"
        className="mt-4 w-full"
        loading={busy}
        disabled={!body.trim()}
        onClick={async () => {
          setBusy(true);
          try {
            const r = cleanMessages(await bridge().cloud.adminCreateMessage({
              title: title.trim() || 'Groove',
              body: body.trim(),
              severity: sev,
              targetUserId: targetUserId || target?.id || null,
              targetHandle: !targetUserId && !target && handle.trim() ? handle.trim().replace(/^@/, '') : null,
              dismissible,
            }));
            onSent?.(r);
            setTitle('');
            setBody('');
            setHandle('');
            e.notify(targetUserId || handle.trim() ? 'Message sent' : 'Broadcast is live');
          } catch (err: any) {
            e.notify(err?.message || 'Couldn’t send');
          } finally {
            setBusy(false);
          }
        }}
      >
        {targetUserId || handle.trim() ? 'Send message' : 'Broadcast to everyone'}
      </Btn>
    </div>
  );
}

export function AdminUserPage({ id }: { id: string }) {
  const e = useEng();
  const nav = useNav();
  const [d, setD] = useState<AdminUserDetailResponse | null>(null);
  /** Saves a copy of one of their playlists into your own library. */
  const addToMyLibrary = async (p: AdminUserDetailResponse['playlists'][number]) => {
    const tracks = (p.tracks || []).map((t) => ({
      id: t.id,
      title: t.title,
      artist: t.artist,
      album: t.album ?? null,
      artworkUrl: t.artworkUrl ?? null,
      durationMs: t.durationMs || 0,
      sourceType: 'STREAM' as const,
      streamQuality: { codec: 'OPUS', bitrateKbps: 160, isLossless: false },
      addedAt: Date.now(),
    }));
    e.setVault(await bridge().vault.saveQueueAsPlaylist(p.name, tracks));
    e.notify(`Added “${p.name}” to your library`);
  };
  const [error, setError] = useState<string | null>(null);
  const [writing, setWriting] = useState(false);
  const [sure, setSure] = useState<'ban' | 'delete' | null>(null);
  const load = () =>
    bridge()
      .cloud.adminUserDetail(id)
      .then((r) => setD(cleanDetail(r)))
      .catch((err) => setError(err?.message || 'Couldn’t load this listener'));
  useEffect(() => {
    setD(null);
    void load();
    void social.friends().catch(() => {});
  }, [id]);
  if (error) return <Empty icon="user" title="Couldn’t load this listener" body={error} />;
  if (!d)
    return (
      <div className="flex flex-col gap-4">
        <Skeleton h={140} r={24} />
        <Skeleton h={80} r={20} />
        <Skeleton h={300} r={20} />
      </div>
    );
  const u = d.user;
  const maxA = Math.max(1, ...d.topArtists.map((a) => a.plays));
  return (
    <div className="pb-10">
      <div className="satin mb-6 flex flex-wrap items-center gap-5 rounded-[26px] p-6">
        <Avatar name={u.username} size={72} tone={u.isAdmin ? 'bronze' : 'cream'} online={u.isOnline} />
        <div className="min-w-0 flex-1">
          <div className="hk truncate1 text-[30px]">{u.username}</div>
          <div className="truncate1 text-[14px] ink2">{u.email}</div>
          <div className="mt-2 flex flex-wrap gap-1.5">
            <Tag tone={u.isOnline ? 'live' : 'well'}>{u.isOnline ? 'Online' : 'Offline'}</Tag>
            <Tag tone="mist">{u.authProvider}</Tag>
            {u.lastPlatform && <Tag>{u.lastPlatform}</Tag>}
            {u.lastVersionName && <Tag>v{u.lastVersionName}</Tag>}
            {u.isAdmin && <Tag tone="ink">Admin</Tag>}
          </div>
          <div className="mt-2 text-[12.5px] ink2">
            Joined {relTime(u.createdAt)} · last seen {u.isOnline ? 'now' : relTime(u.lastSeenAt)} · {u.deviceCount} device{u.deviceCount === 1 ? '' : 's'}
          </div>
        </div>
        {u.isOnline && u.nowPlaying?.title && (
          <div className="mocha flex items-center gap-3 rounded-2xl px-4 py-3">
            <Icon name="music" size={18} />
            <div className="min-w-0">
              <div className="max-w-[220px] truncate1 text-[14px] font-bold">{u.nowPlaying.title}</div>
              <div className="max-w-[220px] truncate1 text-[12px] opacity-75">{u.nowPlaying.artist}</div>
            </div>
          </div>
        )}
        <AddFriend id={u.id} name={u.username} />
        <Btn kind="cream" className="ink" icon="mail" onClick={() => setWriting((w) => !w)}>
          Send a notice
        </Btn>
        {!u.isAdmin && (
          <Btn kind="cream" className="ink" icon="lock" onClick={() => ((u as { banned?: boolean }).banned ? void admin({ action: 'unban', userId: u.id }).then(() => (e.notify(`${u.username} can sign in again`), load())).catch((err) => e.notify(err.message)) : setSure('ban'))}>
            {(u as { banned?: boolean }).banned ? 'Lift the suspension' : 'Suspend'}
          </Btn>
        )}
        {!u.isAdmin && (
          <Btn kind="cream" className="ink" icon="trash" onClick={() => setSure('delete')}>
            Delete
          </Btn>
        )}
      </div>
      <Confirm
        open={!!sure}
        danger
        title={sure === 'delete' ? `Delete ${u.username}’s account?` : `Suspend ${u.username}?`}
        body={sure === 'delete' ? 'Their library, messages and everything else goes, for good.' : 'They are signed out everywhere and can’t come back until you lift it.'}
        confirm={sure === 'delete' ? 'Delete it' : 'Suspend'}
        onClose={() => setSure(null)}
        onConfirm={async () => {
          try {
            await admin({ action: sure === 'delete' ? 'delete_user' : 'ban', userId: u.id });
            e.notify(sure === 'delete' ? 'Account deleted' : `${u.username} is suspended`);
            if (sure === 'delete') nav.go({ name: 'admin' });
            else void load();
          } catch (err: any) {
            e.notify(err?.message || 'That didn’t work');
          }
        }}
      />
      {writing && (
        <div className="satin mb-6 max-w-[520px] rounded-[24px] p-5 fade-in">
          <Composer users={[]} targetUserId={u.id} onSent={() => setWriting(false)} />
        </div>
      )}
      <div className="grid grid-cols-3 gap-4 lg:grid-cols-7">
        {[
          ['Plays', d.stats.totalPlays],
          ['Hours', hours(d.stats.totalListeningMs)],
          ['Liked', d.stats.likedCount],
          ['Playlists', d.stats.playlistCount],
          ['Searches', d.stats.searchCount],
          ['Events', d.stats.eventCount],
          ['AI today', d.ai?.today ?? 0],
        ].map(([l, v]) => (
          <div key={l as string} className="satin rounded-[20px] p-4">
            <Mono>{l}</Mono>
            <div className="hk mt-1 text-[24px] tnum">
              <CountUp value={v as number} />
            </div>
          </div>
        ))}
      </div>
      <div className="mt-8 grid gap-6 xl:grid-cols-2">
        <section>
          <SectionHead title="Recent plays" />
          <div className="satin rounded-[22px] p-2">
            {d.playHistory.slice(0, 14).map((p, i) => (
              <div key={i} className="flex items-center gap-3 px-3 py-2.5">
                <div className="min-w-0 flex-1">
                  <div className="truncate1 text-[14px] font-semibold">{p.title}</div>
                  <div className="truncate1 text-[12.5px] ink2">{p.artist}</div>
                </div>
                <div className="text-right">
                  <div className="text-[13px] tnum">{fmtTime(p.durationPlayedMs)}</div>
                  <div className="text-[11.5px] ink3">{relTime(p.playedAt)}</div>
                </div>
              </div>
            ))}
            {!d.playHistory.length && <p className="p-4 text-[13px] ink2">No plays yet.</p>}
          </div>
        </section>
        <section>
          <SectionHead title="Top artists" />
          <div className="satin rounded-[22px] p-5">
            {d.topArtists.slice(0, 8).map((a, i) => (
              <div key={a.artist} className="mb-3">
                <div className="mb-1 flex text-[13.5px]">
                  <b className="flex-1 truncate1">{a.artist}</b>
                  <span className="tnum ink2">{a.plays}</span>
                </div>
                <div className="well h-2 overflow-hidden rounded-full">
                  <div className={i === 0 ? 'bronze h-full' : 'mocha h-full'} style={{ width: `${(a.plays / maxA) * 100}%` }} />
                </div>
              </div>
            ))}
            {!d.topArtists.length && <p className="m-0 text-[13px] ink2">Nothing yet.</p>}
          </div>
          {d.searches.length > 0 && (
            <>
              <SectionHead title="Searches" className="mt-6" />
              <div className="flex flex-wrap gap-2">
                {d.searches.slice(0, 24).map((s, i) => (
                  <span key={i} className="cream flex h-8 items-center rounded-full px-3 text-[12.5px] font-bold" title={relTime(s.searchedAt)}>
                    {s.query}
                  </span>
                ))}
              </div>
            </>
          )}
        </section>
        <section>
          <SectionHead title="Playlists" />
          <div className="satin rounded-[22px] p-2">
            {d.playlists.map((p) => {
              const pub = d.publicPlaylists?.find((x) => x.playlistId === p.id);
              return (
                <div key={p.id} className="flex items-center gap-2 px-3 py-2">
                  <span className="min-w-0 flex-1">
                    <span className="block truncate1 text-[14px] font-semibold">{p.name}</span>
                    <span className="block text-[12px] ink2">
                      {p.trackCount} songs{pub ? ` · public, stolen ${pub.steals}×` : ''}
                    </span>
                  </span>
                  <Btn kind="cream" size="sm" icon="add" disabled={!p.tracks?.length} onClick={() => void addToMyLibrary(p)}>
                    Add to my library
                  </Btn>
                </div>
              );
            })}
            {!d.playlists.length && <p className="p-4 text-[13px] ink2">No playlists.</p>}
          </div>
        </section>
        <section>
          <SectionHead title="Activity" />
          <div className="satin rounded-[22px] p-4">
            {d.recentActivity.slice(0, 16).map((a, i) => (
              <div key={i} className="flex items-center gap-3 py-2">
                <span className="bronze h-2 w-2 flex-none rounded-full" />
                <div className="min-w-0 flex-1">
                  <div className="text-[13.5px] font-semibold">{a.type.replace(/_/g, ' ').replace(/^\w/, (c) => c.toUpperCase())}</div>
                  {a.targetTitle && <div className="truncate1 text-[12px] ink2">{[a.targetTitle, a.targetSubtitle].filter(Boolean).join(' · ')}</div>}
                </div>
                <span className="text-[12px] ink3">{relTime(a.timestamp)}</span>
              </div>
            ))}
            {!d.recentActivity.length && <p className="m-0 text-[13px] ink2">No activity yet.</p>}
          </div>
        </section>
        <section>
          <SectionHead title="Groove AI" />
          <div className="satin rounded-[22px] p-5">
            <div className="flex flex-wrap items-baseline gap-x-6 gap-y-1">
              <span>
                <b className="text-[22px] tnum">{d.ai?.today ?? 0}</b> <span className="text-[12.5px] ink2">today{d.ai?.unlimited ? ' · unlimited (admin)' : ` of ${d.ai?.dailyLimit ?? 150}`}</span>
              </span>
              <span>
                <b className="text-[22px] tnum">{d.ai?.total ?? 0}</b> <span className="text-[12.5px] ink2">in total</span>
              </span>
            </div>
            <div className="mt-3 flex h-12 items-end gap-1">
              {(d.ai?.byDay || []).slice(0, 14).reverse().map((b) => (
                <span key={b.day} title={`${b.day}: ${b.count}`} className="bronze flex-1 rounded-t" style={{ height: `${Math.max(6, (b.count / Math.max(1, ...(d.ai?.byDay || []).map((x) => x.count))) * 100)}%` }} />
              ))}
            </div>
            <Label>What they asked</Label>
            <div className="scroll max-h-[320px]">
              {(d.aiLog || []).map((a, i) => (
                <div key={i} className="flex items-start gap-3 py-1.5 text-[13px]">
                  <Tag tone={a.ok ? 'well' : 'alert'}>{a.task.replace(/_/g, ' ')}</Tag>
                  <span className="min-w-0 flex-1">{a.summary}{a.cached ? <span className="ink3"> · cached</span> : null}{!a.ok && a.error ? <span className="ink3"> · {a.error}</span> : null}</span>
                  <span className="text-[11.5px] ink3">{relTime(a.at)}</span>
                </div>
              ))}
              {!d.aiLog?.length && <p className="m-0 text-[13px] ink2">No AI use yet.</p>}
            </div>
          </div>
        </section>
        <section>
          <SectionHead title={`Friends · ${d.friends?.length ?? 0}${d.pendingFriendRequests ? ` (+${d.pendingFriendRequests} pending)` : ''}`} />
          <div className="mb-6 flex flex-wrap gap-2">
            {(d.friends || []).map((f) => (
              <button key={f.id} className="cream flex h-8 items-center rounded-full px-3 text-[12.5px] font-bold" onClick={() => nav.go({ name: 'adminUser', id: f.id })}>
                {f.username}
              </button>
            ))}
            {!d.friends?.length && <p className="m-0 text-[13px] ink2">No friends yet.</p>}
          </div>
          <SectionHead title="Messages" />
          <div className="satin scroll max-h-[520px] rounded-[22px] p-3">
            {(d.conversations || []).map((c) => (
              <details key={c.with.id} className="mb-2">
                <summary className="cursor-pointer py-1.5 text-[13.5px] font-semibold">
                  With {c.with.username} · {c.messages.length} messages
                </summary>
                {c.messages.map((m, i) => (
                  <div key={i} className={m.mine ? 'mb-1.5 flex justify-end' : 'mb-1.5 flex'}>
                    <div className={m.mine ? 'mocha max-w-[80%] rounded-2xl px-3 py-1.5 text-[13px]' : 'well max-w-[80%] rounded-2xl px-3 py-1.5 text-[13px]'} style={m.mine ? { color: 'var(--on-mocha)' } : undefined}>
                      {m.text}
                      <div className="text-[10.5px] opacity-60">{relTime(m.createdAt)}</div>
                    </div>
                  </div>
                ))}
              </details>
            ))}
            {!d.conversations?.length && <p className="m-0 text-[13px] ink2">No messages.</p>}
          </div>
        </section>
        <section>
          <SectionHead title="AI chat" />
          <div className="satin scroll max-h-[460px] rounded-[22px] p-4">
            {(d.aiChat || []).map((m, i) => (
              <div key={i} className={m.role === 'user' ? 'mb-2 flex justify-end' : 'mb-2 flex'}>
                <div className={m.role === 'user' ? 'mocha max-w-[80%] rounded-2xl px-3 py-2 text-[13px]' : 'well max-w-[85%] rounded-2xl px-3 py-2 text-[13px]'} style={m.role === 'user' ? { color: 'var(--on-mocha)' } : undefined}>
                  {m.text}
                  {m.songs.length > 0 && <div className="mt-1 text-[11.5px] ink2">♪ {m.songs.map((x) => x.title).join(', ')}</div>}
                  {m.playlist && <div className="mt-1 text-[11.5px] ink2">Playlist: {m.playlist.name} ({m.playlist.songCount} songs)</div>}
                  <div className="mt-1 text-[10.5px] opacity-60">{relTime(m.createdAt)}</div>
                </div>
              </div>
            ))}
            {!d.aiChat?.length && <p className="m-0 text-[13px] ink2">No chat yet.</p>}
          </div>
          {(d.reports?.against.length || d.reports?.filed.length) ? (
            <>
              <SectionHead title="Reports" className="mt-6" />
              <div className="satin rounded-[22px] p-4">
                {[...(d.reports?.against || []).map((r) => ({ ...r, dir: 'against them' })), ...(d.reports?.filed || []).map((r) => ({ ...r, dir: 'by them' }))].map((r) => (
                  <div key={r.id} className="py-1.5 text-[13px]">
                    <Tag tone={r.dir === 'against them' ? 'alert' : 'well'}>{r.dir}</Tag> <b>{r.reporter}</b> → <b>{r.target}</b>: {r.reason} <span className="ink3">· {relTime(r.createdAt)}</span>
                  </div>
                ))}
              </div>
            </>
          ) : null}
          {(d.stolenPlaylists?.length ?? 0) > 0 && (
            <>
              <SectionHead title="Playlists they stole" className="mt-6" />
              <div className="flex flex-wrap gap-2">
                {d.stolenPlaylists!.map((p) => (
                  <span key={p.publicId} className="cream flex h-8 items-center rounded-full px-3 text-[12.5px] font-bold" title={relTime(p.at)}>
                    {p.name}
                  </span>
                ))}
              </div>
            </>
          )}
        </section>
      </div>
    </div>
  );
}
