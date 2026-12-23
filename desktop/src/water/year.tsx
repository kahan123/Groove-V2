import React, { useEffect, useMemo, useState } from 'react';
import type { Track, WrappedStats } from '../../electron/types';
import { bridge, useEng } from '../engine/useEngine';
import { CountUp } from '../ui/effects';
import { cx, SkRows } from '../ui/kit';
import { Card, Glass } from './card';
import { Btn, IconBtn, Modal, Segmented, Spinner } from './parts';
import { H, Title } from './pages';
import { keepPicture, loadArt, Sheet, TALL, WIDE } from './picture';
import { Diary } from './rooms';
import { Row } from './rows';

const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];
function persona(h: number | null): string {
  if (h === null) return 'Play a few more songs to see your tide';
  if (h >= 5 && h <= 10) return 'Your tide is high in the morning';
  if (h >= 11 && h <= 16) return 'Your tide is high in the afternoon';
  if (h >= 17 && h <= 21) return 'Your tide is high in the evening';
  return 'Your tide is high after dark';
}
function Month({ k, name, minutes, best }: { k: number; name: string; minutes: number; best: boolean }) {
  return (
    <div className="flex min-w-0 flex-1 flex-col items-center" title={`${name}: ${Math.round(minutes)} minutes`}>
      <Glass k={minutes ? 0.06 + k * 0.9 : 0} className="h-[clamp(96px,18vh,160px)] w-full max-w-[56px] !rounded-[11px]" />
      <span className={cx('mt-1.5 text-[13.5px]', best ? 'font-semibold' : 'ink3')}>{name.slice(0, innerWidth < 860 ? 1 : 3)}</span>
    </div>
  );
}
/** Twenty-four hours as one tide: high where you listen most. */
function Tide({ hours }: { hours: number[] }) {
  const max = Math.max(1, ...hours);
  const soft = hours.map((_, i) => (hours[(i + 23) % 24] + hours[i] * 2 + hours[(i + 1) % 24]) / 4 / max);
  const pts = [...soft, soft[0]].map((v, i) => [(i / 24) * 1000, 170 - v * 150]);
  const line = pts.reduce((d, [x, y], i) => (i ? `${d} C${(pts[i - 1][0] + x) / 2} ${pts[i - 1][1]} ${(pts[i - 1][0] + x) / 2} ${y} ${x} ${y}` : `M${x} ${y}`), '');
  return (
    <figure className="m-0">
      <svg viewBox="0 0 1000 200" preserveAspectRatio="none" className="block h-[150px] w-full overflow-visible" aria-hidden>
        <defs>
          <linearGradient id="tide" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stopColor="currentColor" stopOpacity=".62" />
            <stop offset="1" stopColor="currentColor" stopOpacity="0" />
          </linearGradient>
        </defs>
        <path d={`${line} V200 H0Z`} fill="url(#tide)" className="surface" />
        <path d={line} fill="none" stroke="currentColor" strokeWidth="3" vectorEffect="non-scaling-stroke" />
      </svg>
      <figcaption className="mt-1 flex justify-between text-[13.5px] ink2">
        {['Midnight', '6 am', 'Noon', '6 pm', 'Midnight'].map((x, i) => (
          <span key={i}>{x}</span>
        ))}
      </figcaption>
    </figure>
  );
}

const thisYear = () => new Date().getFullYear();
/** In the first days of January the year people want to look back on is the one that just ended. */
const firstYear = () => (new Date().getMonth() === 0 && new Date().getDate() <= 20 ? thisYear() - 1 : thisYear());

export function StatsPage() {
  const e = useEng();
  const v = e.vault!;
  const [year, setYear] = useState(firstYear);
  const [w, setW] = useState<WrappedStats | null>(null);
  const [failed, setFailed] = useState(false);
  const [sharing, setSharing] = useState(false);
  useEffect(() => {
    let live = true;
    setW(null);
    setFailed(false);
    bridge().cloud.getWrappedStats(year).then((r) => live && setW(r)).catch(() => live && setFailed(true));
    return () => {
      live = false;
    };
  }, [year]);
  const months = (w?.byMonth || new Array(12).fill(0)).map((ms) => ms / 60000);
  const hours = w?.byHour || new Array(24).fill(0);
  const peak = hours.some((x) => x > 0) ? hours.indexOf(Math.max(...hours)) : null;
  const max = Math.max(1, ...months);
  const best = months.indexOf(Math.max(...months));
  const minutes = w?.totalListeningMinutes || 0;
  const top = w?.topArtists.slice(0, 6) || [];
  const known = useMemo(() => new Map([...v.likedTracks, ...v.downloadedTracks, ...v.playlists.flatMap((p) => p.tracks)].map((t) => [t.id, t])), [v]);
  const songs = (w?.topTracks || []).slice(0, 8).map((x) => ({ plays: x.plays, t: known.get(x.trackId) || ({ id: x.trackId, title: x.title, artist: x.artist, artworkUrl: x.artworkUrl, durationMs: x.durationMs || 0, sourceType: 'STREAM', addedAt: 0, streamQuality: { codec: 'OPUS', bitrateKbps: 160, isLossless: false } } as Track) }));
  return (
    <div>
      <Title right={<Segmented value={String(year)} onChange={(y) => setYear(Number(y))} options={[thisYear() - 1, thisYear()].map((y) => ({ value: String(y), label: y }))} />}>Your year</Title>
      <Card level="56%" className="mb-3 p-5">
        {!w && !failed ? (
          <div className="grid h-[170px] place-items-center">
            <Spinner size={44} />
          </div>
        ) : (
          <>
            <p className="hk m-0 text-[clamp(56px,11vw,116px)] !leading-[.95] tnum">
              <CountUp value={minutes} />
            </p>
            <p className="m-0 mt-2 text-[18px] font-medium">
              minutes of music in {year}
              {minutes >= 1440 ? `. That’s ${Math.floor(minutes / 1440)} whole ${minutes >= 2880 ? 'days' : 'day'}.` : ''}
            </p>
            <p className="m-0 mt-1 text-[15.5px] ink2">
              {[`${w?.totalPlays || 0} plays`, `${w?.artistCount || 0} artists`, w?.daysListened ? `on ${w.daysListened} ${w.daysListened === 1 ? 'day' : 'days'}` : '', (w?.longestStreak || 0) > 2 ? `${w!.longestStreak} days in a row` : ''].filter(Boolean).join(', ')}
            </p>
            {failed && <p className="m-0 mt-3 text-[15px] ink2">This is only what this device remembers. Check your connection for the whole year.</p>}
            {minutes > 0 && (
              <Btn className="mt-5" icon="image" onClick={() => setSharing(true)}>
                Share my year
              </Btn>
            )}
          </>
        )}
      </Card>
      <Card dry className="flex gap-[clamp(4px,1vw,14px)] p-4">
        {months.map((m, i) => (
          <Month key={i} k={m / max} minutes={m} name={MONTHS[i]} best={i === best && m > 0} />
        ))}
      </Card>
      <H>{persona(peak)}</H>
      <Card dry className="p-4">
        <Tide hours={hours} />
      </Card>
      <div className="grid gap-x-6 lg:grid-cols-2">
        <section>
          <H>On repeat</H>
          {!w && !failed && <SkRows count={5} />}
          <div className="rows">
            {songs.map((s, i) => (
              <Row key={s.t.id} t={s.t} list={songs.map((x) => x.t)} from="Your year" style={{ ['--i' as string]: i }} />
            ))}
          </div>
          {w && !songs.length && <p className="text-[15.5px] ink2">Nothing played in {year} yet.</p>}
        </section>
        {top.length > 0 && (
          <section>
            <H>Who you listened to</H>
            <Card level="64px" className="group px-4 py-1">
              {top.map((a, i) => (
                <div key={a.artist} className="line flex items-center gap-3 py-3">
                  <span className="w-5 text-[15px] tnum ink3">{i + 1}</span>
                  <span className="min-w-0 flex-1">
                    <b className="block truncate1 text-[16.5px] font-semibold">{a.artist}</b>
                    <span className="progress mt-1.5 block h-[5px]"><i style={{ transform: `scaleX(${a.listeningMs / Math.max(1, top[0].listeningMs)})` }} /></span>
                  </span>
                  <span className="text-[14.5px] tnum ink2">{Math.round(a.listeningMs / 60000)} min</span>
                </div>
              ))}
            </Card>
          </section>
        )}
      </div>
      <Diary />
      {sharing && w && <ShareYear w={w} year={year} peak={peak} onClose={() => setSharing(false)} />}
    </div>
  );
}

// ------------------------------------------------------------------ pictures of it
const n = (x: number) => x.toLocaleString('en-IN');
type Maker = (w: WrappedStats, year: number, peak: number | null, who: string) => Promise<Sheet>;

const minutesPicture: Maker = async (w, year, _p, who) => {
  const s = await Sheet.in(w.topTracks[0]?.artworkUrl);
  s.water(0.52, 1);
  s.text(`My ${year}`, 90, 190, 64, { weight: 600, alpha: 0.85 });
  const y = s.text(n(w.totalListeningMinutes), 84, 330, 300, { weight: 800, lines: 1 });
  s.text('minutes of music', 90, y + 6, 70, { weight: 700 });
  let at = 1190;
  const facts = [
    w.totalListeningMinutes >= 1440 ? `${Math.floor(w.totalListeningMinutes / 1440)} whole ${w.totalListeningMinutes >= 2880 ? 'days' : 'day'} of it` : '',
    `${n(w.totalPlays)} plays by ${n(w.artistCount || 0)} artists`,
    (w.longestStreak || 0) > 2 ? `${w.longestStreak} days in a row at best` : '',
  ].filter(Boolean);
  for (const f of facts) at = s.text(f, 90, at, 54, { weight: 600 }) + 22;
  s.sign(who);
  return s;
};
const songsPicture: Maker = async (w, year, _p, who) => {
  const list = w.topTracks.slice(0, 5);
  const s = await Sheet.in(list[0]?.artworkUrl);
  s.water(0.34, 4);
  const y0 = s.text(`My songs of ${year}`, 90, 150, 92, { weight: 800 }) + 40;
  const arts = await Promise.all(list.map((t) => loadArt(t.artworkUrl)));
  s.art(arts[0], 90, y0, 420, 34);
  s.text(list[0].title, 550, y0 + 40, 74, { weight: 800, lines: 3 });
  s.text(`${list[0].artist}, ${list[0].plays} plays`, 550, y0 + 310, 40, { weight: 500, alpha: 0.8 });
  list.slice(1).forEach((t, i) => {
    const y = y0 + 500 + i * 200;
    s.art(arts[i + 1], 90, y, 160, 20);
    s.text(t.title, 290, y + 18, 50, { weight: 700, lines: 1 });
    s.text(t.artist, 290, y + 86, 38, { weight: 500, alpha: 0.78, lines: 1 });
  });
  s.sign(who);
  return s;
};
const artistsPicture: Maker = async (w, year, _p, who) => {
  const list = w.topArtists.slice(0, 5);
  const s = await Sheet.in(w.topTracks.find((t) => t.artist === list[0]?.artist)?.artworkUrl || w.topTracks[0]?.artworkUrl);
  s.water(0.42, 7);
  s.text(`${year} was all about`, 90, 190, 60, { weight: 600, alpha: 0.85 });
  const y = s.text(list[0].artist, 84, 280, 190, { weight: 800, lines: 3 });
  s.text(`${n(Math.round(list[0].listeningMs / 60000))} minutes together`, 90, y + 8, 56, { weight: 600 });
  let at = 1230;
  for (const a of list.slice(1)) at = s.text(a.artist, 90, at, 58, { weight: 700, lines: 1 }) + 18;
  s.sign(who);
  return s;
};
const tidePicture: Maker = async (w, year, peak, who) => {
  const s = await Sheet.in(w.topTracks[1]?.artworkUrl || w.topTracks[0]?.artworkUrl);
  const hours = w.byHour || [];
  s.water(0.02, 2);
  s.text(`My ${year}`, 90, 190, 64, { weight: 600, alpha: 0.85 });
  s.text(persona(peak).replace('Your tide is', 'My tide is'), 84, 280, 132, { weight: 800, lines: 4 });
  // The day itself, as the water.
  const g = s.g;
  const max = Math.max(1, ...hours);
  const base = TALL - 330;
  const pt = (i: number) => [(i / 24) * WIDE, base - (((hours[(i + 23) % 24] || 0) + (hours[i % 24] || 0) * 2 + (hours[(i + 1) % 24] || 0)) / 4 / max) * 620] as const;
  g.beginPath();
  g.moveTo(0, TALL);
  g.lineTo(...pt(0));
  for (let i = 1; i <= 24; i++) {
    const [x, y] = pt(i);
    const [a, b] = pt(i - 1);
    g.bezierCurveTo((a + x) / 2, b, (a + x) / 2, y, x, y);
  }
  g.lineTo(WIDE, TALL);
  g.closePath();
  const f = g.createLinearGradient(0, base - 620, 0, TALL);
  f.addColorStop(0, `rgba(${s.tone.join(',')},.95)`);
  f.addColorStop(1, 'rgba(8,10,16,1)');
  g.fillStyle = f;
  g.fill();
  ['Midnight', '6 am', 'Noon', '6 pm'].forEach((l, i) => s.text(l, 40 + (i * WIDE) / 4, TALL - 300, 34, { weight: 600, alpha: 0.85, lines: 1, max: 240 }));
  s.sign(who);
  return s;
};

function ShareYear({ w, year, peak, onClose }: { w: WrappedStats; year: number; peak: number | null; onClose: () => void }) {
  const e = useEng();
  const [at, setAt] = useState(0);
  const [sheets, setSheets] = useState<(Sheet | null)[]>([]);
  const [saving, setSaving] = useState(false);
  const makers = useMemo(() => [minutesPicture, ...(w.topTracks.length >= 3 ? [songsPicture] : []), ...(w.topArtists.length >= 2 ? [artistsPicture] : []), ...(peak !== null ? [tidePicture] : [])], [w, peak]);
  const names = ['minutes', ...(w.topTracks.length >= 3 ? ['songs'] : []), ...(w.topArtists.length >= 2 ? ['artists'] : []), 'day'];
  useEffect(() => {
    if (sheets[at]) return;
    let live = true;
    makers[at](w, year, peak, e.vault?.account.user?.username || 'groove').then((s) => live && setSheets((l) => Object.assign([...l], { [at]: s }))).catch(() => live && e.notify('That picture didn’t come out. Try the next one.'));
    return () => {
      live = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [at]);
  const url = useMemo(() => sheets[at]?.canvas.toDataURL('image/jpeg', 0.86), [sheets, at]);
  return (
    <Modal open onClose={onClose} title={`Your ${year}`} width={400}>
      <div className="flex items-center justify-center gap-1">
        <IconBtn icon="chevronLeft" label="Previous picture" disabled={at === 0} onClick={() => setAt((i) => i - 1)} />
        <div className="grid aspect-[9/16] h-[min(56vh,500px)] place-items-center overflow-hidden rounded-[20px]" style={{ background: 'var(--well)' }}>
          {url ? <img src={url} alt={`Picture ${at + 1} of ${makers.length}: your ${names[at]}`} className="fade-in h-full w-full object-cover" /> : <Spinner size={36} />}
        </div>
        <IconBtn icon="chevronRight" label="Next picture" disabled={at === makers.length - 1} onClick={() => setAt((i) => i + 1)} />
      </div>
      <Btn
        className="mt-4 w-full"
        icon="download"
        disabled={!sheets[at]}
        loading={saving}
        onClick={async () => {
          setSaving(true);
          const ok = await keepPicture(sheets[at]!, `groove-${year}-${names[at]}.png`).catch(() => null);
          setSaving(false);
          if (ok) e.notify('Saved. Put it in your story.');
        }}
      >
        Save this picture
      </Btn>
    </Modal>
  );
}
