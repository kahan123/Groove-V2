/*
 * Jam: one room, one queue, everyone at the same second. Talks to /api/jam (see backend/api/jam.js for
 * the rules). On Android the app keeps the room going by itself, also with the screen off; there these
 * calls are only for what someone does in the room.
 */
import type { JamPulse, JamRoomState, JamTrack, PublicJamRoom, Track } from '../../electron/types';

const cloud = () => window.grooveDesktop.cloud;

/**
 * How far this device's clock is from the server's. The answer that came back fastest says it best, so
 * the quickest of the last dozen is used: good to a few hundredths of a second on ordinary internet.
 */
export class ServerClock {
  private samples: { off: number; trip: number }[] = [];
  heard(sentAt: number, gotAt: number, serverNow: number) {
    if (!serverNow) return;
    const trip = Math.max(0, gotAt - sentAt);
    this.samples = [...this.samples.slice(-11), { off: serverNow + trip / 2 - gotAt, trip }];
  }
  get offset(): number {
    return this.samples.length ? this.samples.reduce((a, b) => (b.trip < a.trip ? b : a)).off : 0;
  }
  now(): number {
    return Date.now() + this.offset;
  }
}
export const clock = new ServerClock();

/** The server leaves the queue out when this device already has it. */
export function joinRoom(had: JamRoomState | null, got: JamRoomState & { queueSame?: boolean }): JamRoomState {
  return got.queueSame && had ? { ...got, queue: had.queue } : got;
}

/** Where the room's song is right now. */
export function roomPosition(room: JamRoomState, now = clock.now()): number {
  const at = room.positionMs + (room.isPlaying ? Math.max(0, now - room.stateAt) * (room.rate || 1) : 0);
  const len = room.queue[room.currentIndex]?.durationMs || 0;
  return len ? Math.min(at, len) : at;
}

async function call(method: 'GET' | 'POST' | 'PUT', path: string, body?: unknown): Promise<JamRoomState> {
  const sent = Date.now();
  const room = await cloud().social<JamRoomState>(method, path, body);
  clock.heard(sent, Date.now(), room?.serverNow);
  return room;
}
/** Anything someone does in a room: join, leave, add_track, vote, remove_track, react, say, kick, handover, queue, state… */
export const jamDo = (roomCode: string, action: string, extra: Record<string, unknown> = {}) => call('PUT', '/api/jam', { ...extra, roomCode, action });
export const jamFetch = (roomCode: string, qrev = -1) => call('GET', `/api/jam?code=${encodeURIComponent(roomCode)}&qrev=${qrev}`);
export const jamOpen = (room: { queue: Track[]; currentId?: string; currentIndex: number; positionMs: number; isPlaying: boolean; isPublic?: boolean; title?: string }) => call('POST', '/api/jam', room);
export const jamRooms = () => cloud().social<{ rooms: PublicJamRoom[] }>('GET', '/api/jam?public=1').then((r) => r.rooms || []);

export const isGone = (err: unknown) => /has ended|room not found|removed you/i.test(String((err as Error)?.message || ''));

/** Which songs, in which order: changes whenever the queue really does. */
export const queueMark = (list: Track[]) => list.map((t) => (t as JamTrack).key || t.id).join('|');

/**
 * How a guest gets back in step. Far off: jump. A little off: play a touch faster or slower, too little
 * to hear, until it fits. `offMs` is how far ahead of the room this device is. Just after a song starts
 * (`settling`) a small jump is kinder than half a minute of echo.
 */
export function correction(offMs: number, settling = false): { jump: boolean; rate: number } {
  const off = Math.abs(offMs);
  if (off > (settling ? 160 : 900)) return { jump: true, rate: 1 };
  if (off < 35) return { jump: false, rate: 1 };
  return { jump: false, rate: 1 - Math.max(-0.03, Math.min(0.03, offMs / 6000)) };
}

/**
 * Jumping takes a moment, and how long depends on the device and the connection. This remembers where
 * the last jumps landed and aims the next one ahead by as much.
 */
export class JumpAim {
  lead = 120;
  private song = '';
  private at = 0;
  private jumps = 0;
  private learnt = true;
  /** Looks at how far off it is now. True while the song has only just started here. */
  settling(song: string, offMs: number, now = Date.now()): boolean {
    if (song !== this.song) {
      this.song = song;
      this.at = now;
      this.jumps = 0;
      this.learnt = true;
    }
    if (now - this.at < 1200) return false; // let the last jump land first
    if (!this.learnt) {
      this.learnt = true;
      if (Math.abs(offMs) < 3000) this.lead = Math.max(0, Math.min(2000, this.lead - offMs));
    }
    return this.jumps < 3;
  }
  jumped(now = Date.now()) {
    this.at = now;
    this.jumps++;
    this.learnt = false;
  }
}

/** Pulses this device hasn't shown yet. */
export function freshPulses(room: JamRoomState, seen: Set<string>): JamPulse[] {
  const out = (room.pulses || []).filter((p) => !seen.has(p.id));
  out.forEach((p) => seen.add(p.id));
  return out;
}

/** The link in a room's QR code, and the code in a link or whatever someone typed. */
export const jamLink = (code: string) => `https://groove-studio-app.vercel.app/open/?jam=${code}`;
export function jamCodeIn(text: string): string | null {
  const s = text.trim();
  const m = s.match(/[?&]jam=([A-Za-z0-9]{4,12})/) || s.match(/groove:\/\/jam\/([A-Za-z0-9]{4,12})/i) || s.match(/^([A-Za-z0-9]{6})$/);
  return m ? m[1].toUpperCase() : null;
}
