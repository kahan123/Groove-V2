/*
 * "Listening to …" on Discord. Discord's own app listens on a local pipe; nothing goes over the network
 * from here. It needs the ID of an application made at discord.com/developers (free, one minute):
 * without one this stays silent and the setting isn't shown.
 */
import net from 'net';
import type { Track } from './types';

/** Paste the application ID here, or set GROOVE_DISCORD_ID. It is not a secret. */
export const DISCORD_CLIENT_ID = process.env.GROOVE_DISCORD_ID || '';

const frame = (op: number, body: unknown) => {
  const data = Buffer.from(JSON.stringify(body), 'utf8');
  const head = Buffer.alloc(8);
  head.writeInt32LE(op, 0);
  head.writeInt32LE(data.length, 4);
  return Buffer.concat([head, data]);
};

export class DiscordPresence {
  private socket: net.Socket | null = null;
  private ready = false;
  private wanted: unknown = null;
  private retryAt = 0;

  get available(): boolean {
    return /^\d{15,22}$/.test(DISCORD_CLIENT_ID);
  }

  private connect(): void {
    if (!this.available || this.socket || Date.now() < this.retryAt) return;
    this.retryAt = Date.now() + 30_000;
    const s = net.createConnection('\\\\?\\pipe\\discord-ipc-0');
    this.socket = s;
    s.on('connect', () => s.write(frame(0, { v: 1, client_id: DISCORD_CLIENT_ID })));
    s.on('data', () => {
      if (this.ready) return;
      this.ready = true;
      this.send();
    });
    const gone = () => {
      this.socket = null;
      this.ready = false;
    };
    s.on('error', gone); // Discord isn't running
    s.on('close', gone);
  }

  private send(): void {
    if (!this.ready || !this.socket) return;
    this.socket.write(frame(1, { cmd: 'SET_ACTIVITY', args: { pid: process.pid, activity: this.wanted }, nonce: String(Date.now()) }));
  }

  /** What's playing now; null clears it. */
  show(track: Track | null, playing: boolean, positionMs: number): void {
    if (!this.available) return;
    const start = Date.now() - Math.max(0, positionMs);
    const pad = (s: string) => (s.length < 2 ? `${s}  ` : s).slice(0, 120);
    this.wanted =
      track && playing
        ? {
            type: 2,
            details: pad(track.title),
            state: pad(track.artist),
            timestamps: { start, ...(track.durationMs ? { end: start + track.durationMs } : {}) },
            assets: { large_image: track.artworkUrl?.startsWith('https://') ? track.artworkUrl.slice(0, 256) : 'groove', large_text: pad(track.album || 'Groove') },
          }
        : null;
    if (this.socket) this.send();
    else if (this.wanted) this.connect();
  }

  stop(): void {
    this.socket?.destroy();
    this.socket = null;
    this.ready = false;
  }
}
