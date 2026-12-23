import { Mp3Encoder } from '@breezystack/lamejs';
import type { Track } from '../../electron/types';

function synchsafeInt(val: number): [number, number, number, number] {
  return [
    (val >> 21) & 0x7f,
    (val >> 14) & 0x7f,
    (val >> 7) & 0x7f,
    val & 0x7f,
  ];
}

function uint32BE(val: number): [number, number, number, number] {
  return [(val >>> 24) & 0xff, (val >>> 16) & 0xff, (val >>> 8) & 0xff, val & 0xff];
}

function encodeUtf16LeWithBom(str: string): Uint8Array {
  const bytes = new Uint8Array(3 + str.length * 2);
  bytes[0] = 0x01; // UTF-16 w/ BOM (universal ID3v2.3)
  bytes[1] = 0xff;
  bytes[2] = 0xfe;
  for (let i = 0; i < str.length; i++) {
    const code = str.charCodeAt(i);
    bytes[3 + i * 2] = code & 0xff;
    bytes[3 + i * 2 + 1] = (code >>> 8) & 0xff;
  }
  return bytes;
}

function makeTextFrame(id: string, text: string): Uint8Array {
  const payload = encodeUtf16LeWithBom(text);
  const frame = new Uint8Array(10 + payload.length);
  for (let i = 0; i < 4; i++) frame[i] = id.charCodeAt(i);
  const sizeBytes = uint32BE(payload.length);
  frame.set(sizeBytes, 4);
  frame.set(payload, 10);
  return frame;
}

function makeApicFrame(mimeType: string, imageBytes: Uint8Array): Uint8Array {
  const mimeBytes = new TextEncoder().encode(mimeType || 'image/jpeg');
  const payloadLen = 1 + mimeBytes.length + 1 + 1 + 1 + imageBytes.length;
  const frame = new Uint8Array(10 + payloadLen);
  frame[0] = 0x41; // A
  frame[1] = 0x50; // P
  frame[2] = 0x49; // I
  frame[3] = 0x43; // C
  frame.set(uint32BE(payloadLen), 4);
  let p = 10;
  frame[p++] = 0x00; // ISO-8859-1 encoding
  frame.set(mimeBytes, p);
  p += mimeBytes.length;
  frame[p++] = 0x00; // null terminate mime
  frame[p++] = 0x03; // picture type: Cover (front)
  frame[p++] = 0x00; // empty description
  frame.set(imageBytes, p);
  return frame;
}

function buildId3v23Tag(frames: Uint8Array[]): Uint8Array {
  const totalFramesSize = frames.reduce((s, f) => s + f.length, 0);
  const tag = new Uint8Array(10 + totalFramesSize);
  tag[0] = 0x49; // I
  tag[1] = 0x44; // D
  tag[2] = 0x33; // 3
  tag[3] = 0x03; // v2.3
  tag[4] = 0x00;
  tag[5] = 0x00;
  tag.set(synchsafeInt(totalFramesSize), 6);
  let offset = 10;
  for (const f of frames) {
    tag.set(f, offset);
    offset += f.length;
  }
  return tag;
}

function floatToInt16Pcm(floatBuf: Float32Array): Int16Array {
  const out = new Int16Array(floatBuf.length);
  for (let i = 0; i < floatBuf.length; i++) {
    const s = Math.max(-1, Math.min(1, floatBuf[i]));
    out[i] = s < 0 ? Math.round(s * 0x8000) : Math.round(s * 0x7fff);
  }
  return out;
}

/**
 * Decodes downloaded raw Opus/AAC bytes using Chromium Web Audio and encodes a 192kbps
 * MP3 with embedded ID3v2.3 tags & cover art, exporting directly to Downloads/Groove Music/.
 */
export async function exportTrackAsId3Mp3(track: Track): Promise<string | null> {
  const rawBytes = await window.grooveDesktop.music.readDownloadedBytes(track.id);
  if (!rawBytes || !rawBytes.byteLength) return null;

  const AudioCtx = window.AudioContext || (window as any).webkitAudioContext;
  const ctx = new AudioCtx();
  try {
    const copyBuf = rawBytes.slice().buffer;
    const audioBuf = await ctx.decodeAudioData(copyBuf);
    const channels = Math.min(2, Math.max(1, audioBuf.numberOfChannels));
    const left = floatToInt16Pcm(audioBuf.getChannelData(0));
    const right = channels > 1 ? floatToInt16Pcm(audioBuf.getChannelData(1)) : left;

    const encoder = new Mp3Encoder(channels, audioBuf.sampleRate, 192);
    const mp3Chunks: Uint8Array[] = [];

    // Fetch optional artwork bytes cleanly for ID3 APIC embedding
    const frames: Uint8Array[] = [
      makeTextFrame('TIT2', track.title || 'Unknown Title'),
      makeTextFrame('TPE1', track.artist || 'Unknown Artist'),
      makeTextFrame('TALB', track.album || 'Groove Music Studio'),
    ];
    if (track.artworkUrl) {
      try {
        // The page may not fetch pictures from the web itself; the app does it and hands them over.
        const viaApp = /^https:/.test(track.artworkUrl) ? await window.grooveDesktop.music.fetchArtworkDataUrl(track.artworkUrl) : null;
        const artRes = await fetch(viaApp || track.artworkUrl);
        if (artRes.ok) {
          const mime = artRes.headers.get('content-type') || 'image/jpeg';
          const artArr = new Uint8Array(await artRes.arrayBuffer());
          if (artArr.length > 0 && artArr.length < 2 * 1024 * 1024) {
            frames.push(makeApicFrame(mime, artArr));
          }
        }
      } catch {
        // Skip artwork if offline
      }
    }
    mp3Chunks.push(buildId3v23Tag(frames));

    const blockSize = 1152;
    for (let i = 0; i < left.length; i += blockSize) {
      const lChunk = left.subarray(i, i + blockSize);
      const rChunk = right.subarray(i, i + blockSize);
      const encoded = channels === 2 ? encoder.encodeBuffer(lChunk, rChunk) : encoder.encodeBuffer(lChunk);
      if (encoded.length > 0) mp3Chunks.push(new Uint8Array(encoded));
    }
    const tail = encoder.flush();
    if (tail.length > 0) mp3Chunks.push(new Uint8Array(tail));

    const totalLen = mp3Chunks.reduce((sum, c) => sum + c.length, 0);
    const merged = new Uint8Array(totalLen);
    let pos = 0;
    for (const c of mp3Chunks) {
      merged.set(c, pos);
      pos += c.length;
    }

    return await window.grooveDesktop.music.saveExportedMp3(track, merged);
  } finally {
    await ctx.close().catch(() => {});
  }
}
