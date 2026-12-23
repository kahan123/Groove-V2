import { useEffect, useRef, useState } from 'react';
import type { Track } from '../../electron/types';
import { useEng } from '../engine/useEngine';
import { Art, cx } from './kit';

/**
 * The music video's picture. Sound comes from the player as usual (same video, same timeline);
 * this follows the player's clock, play/pause and speed.
 */
/** With "Music videos only on Wi-Fi" on, mobile data gets the cover instead. */
export const videoAllowed = () => localStorage.getItem('groove.videoWifiOnly') !== '1' || (navigator as unknown as { connection?: { type?: string } }).connection?.type !== 'cellular';

export function MusicVideo({ track, width, height }: { track: Track; width: number; height: number }) {
  const e = useEng();
  const ref = useRef<HTMLVideoElement>(null);
  const [src, setSrc] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  const [ready, setReady] = useState(false);
  const quality = e.vault?.settings.videoQuality === 720 ? 720 : 360;
  useEffect(() => {
    let live = true;
    setReady(false);
    setFailed(false);
    setSrc(null);
    void window.grooveDesktop.music.videoUrl(track.id, quality).then((u) => live && setSrc(u));
    return () => {
      live = false;
    };
  }, [track.id, quality]);
  // Follow the player.
  useEffect(() => {
    const v = ref.current;
    if (!v || !ready) return;
    const speed = e.vault?.settings.audioFx?.playbackSpeed || 1;
    if (v.playbackRate !== speed) v.playbackRate = speed;
    const drift = v.currentTime * 1000 - e.positionMs;
    if (Math.abs(drift) > 350) v.currentTime = Math.max(0, e.positionMs / 1000);
    if (e.isPlaying && !e.isBuffering && v.paused) void v.play().catch(() => {});
    if ((!e.isPlaying || e.isBuffering) && !v.paused) v.pause();
  }, [e.positionMs, e.isPlaying, e.isBuffering, ready, e.vault?.settings.audioFx?.playbackSpeed]);
  return (
    <div className="relative overflow-hidden rounded-[22px] bg-black satin" style={{ width, height }}>
      {(!ready || failed) && (
        <div className="absolute inset-0 grid place-items-center">
          <Art url={track.artworkUrl} seed={track.id} radius={0} style={{ width, height, opacity: 0.5 }} />
          <div className="absolute rounded-full px-3 py-1.5 text-[12.5px] font-bold" style={{ background: 'color-mix(in srgb, var(--ground) 70%, transparent)' }}>
            {failed ? 'The video won’t load, the song keeps playing' : 'Loading the video…'}
          </div>
        </div>
      )}
      {src && !failed && (
        <video
          ref={ref}
          src={src}
          muted
          playsInline
          preload="auto"
          className={cx('h-full w-full object-contain transition-opacity duration-500', ready ? 'opacity-100' : 'opacity-0')}
          onLoadedData={() => setReady(true)}
          onError={() => setFailed(true)}
        />
      )}
    </div>
  );
}
