// COPIED from backend/lib/publicPlaylists.js by backend/scripts/sync-services.mjs. Edit the original.
/*
 * Public playlists and steals.
 *
 * A listener can make one of their playlists public. A copy lives in `public_playlists` and stays
 * in step with their library: every vault sync refreshes it. Anyone signed in can search public
 * playlists and "steal" one — save it to their own library. Each listener's first steal of a
 * playlist adds one to its steal count (owners stealing their own don't count).
 */
import crypto from 'node:crypto';

export const MAX_PUBLIC_TRACKS = 250;

const str = (v, max) => String(v ?? '').replace(/\s+/g, ' ').trim().slice(0, max);

/** Artwork may be an image URL or a Porcelain cover recipe. */
export function cleanArtwork(v) {
  if (typeof v !== 'string') return null;
  if (/^https?:\/\//i.test(v)) return v.slice(0, 500);
  if (/^groove-cover:[a-z]+:[a-z]+:\d{1,6}$/.test(v)) return v;
  return null;
}

export function cleanPublicTrack(raw) {
  if (!raw || typeof raw !== 'object' || !raw.id || !raw.title) return null;
  if (raw.sourceType === 'LOCAL') return null; // files on someone's phone can't be shared
  return {
    id: str(raw.id, 120),
    title: str(raw.title, 180),
    artist: str(raw.artist || 'Unknown artist', 140),
    album: raw.album ? str(raw.album, 160) : null,
    artworkUrl: typeof raw.artworkUrl === 'string' && /^https?:\/\//i.test(raw.artworkUrl) ? raw.artworkUrl.slice(0, 500) : null,
    durationMs: Math.round(Math.max(0, Math.min(86_400_000, Number(raw.durationMs) || 0))),
    sourceType: 'STREAM',
  };
}

/** The public copy of a library playlist. */
export function publicCopy(pl) {
  const tracks = (Array.isArray(pl?.tracks) ? pl.tracks : []).map(cleanPublicTrack).filter(Boolean).slice(0, MAX_PUBLIC_TRACKS);
  const art = Array.from(new Set(tracks.map((t) => t.artworkUrl).filter(Boolean))).slice(0, 4);
  return {
    name: str(pl?.name, 100) || 'Untitled playlist',
    description: pl?.description ? str(pl.description, 250) : null,
    artworkUrl: cleanArtwork(pl?.artworkUrl),
    previewArt: art,
    tracks,
    trackCount: tracks.length,
  };
}

/** Changes when the name, description, cover or songs do. */
export const contentKeyOf = (copy) => crypto.createHash('sha1').update(JSON.stringify([copy.name, copy.description, copy.artworkUrl, copy.tracks.map((t) => t.id)])).digest('base64url');

/** What lists show (no track list). */
export function summary(doc) {
  return {
    publicId: doc.publicId,
    playlistId: doc.playlistId,
    name: doc.name,
    description: doc.description || null,
    ownerName: doc.ownerName,
    artworkUrl: doc.artworkUrl || null,
    previewArt: doc.previewArt || [],
    trackCount: doc.trackCount || 0,
    steals: doc.steals || 0,
    trophies: doc.trophies || 0,
    remixes: doc.remixes || 0,
    remixOf: doc.remixOf || null,
    updatedAt: doc.updatedAt || 0,
  };
}

export const newPublicId = () => crypto.randomBytes(5).toString('hex');

export const escapeRegex = (s) => String(s).replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

/**
 * After a vault sync: refresh the public copies of this listener's published playlists, and drop
 * the ones whose playlist was deleted. Never throws (a sync must not fail because of this).
 */
export async function refreshPublicCopies(db, ownerId, playlists, deletedIds = []) {
  try {
    const col = db.collection('public_playlists');
    const mine = await col.find({ ownerId }, { projection: { _id: 0, publicId: 1, playlistId: 1, contentKey: 1 } }).toArray();
    if (!mine.length) return 0;
    const byId = new Map((playlists || []).map((p) => [String(p?.id || ''), p]));
    const deleted = new Set((deletedIds || []).map((d) => String(d?.id ?? d)));
    let changed = 0;
    for (const pub of mine) {
      const pl = byId.get(pub.playlistId);
      if (pl) {
        // Only a playlist that really changed moves up in "New".
        const copy = publicCopy(pl);
        const contentKey = contentKeyOf(copy);
        if (contentKey === pub.contentKey) continue;
        await col.updateOne({ publicId: pub.publicId }, { $set: { ...copy, contentKey, ...(pub.contentKey ? { updatedAt: Date.now() } : {}) } });
        changed++;
      } else if (deleted.has(pub.playlistId)) {
        await col.deleteOne({ publicId: pub.publicId });
        changed++;
      }
    }
    return changed;
  } catch {
    return 0;
  }
}

let indexesReady = null;
/** Indexes for the new collections; runs once per cold start and never throws. */
export function ensureAiIndexes(db) {
  if (!indexesReady) {
    indexesReady = Promise.all([
      db.collection('public_playlists').createIndex({ publicId: 1 }, { unique: true }),
      db.collection('public_playlists').createIndex({ ownerId: 1, playlistId: 1 }),
      db.collection('public_playlists').createIndex({ steals: -1, updatedAt: -1 }),
      db.collection('playlist_steals').createIndex({ publicId: 1, userId: 1 }, { unique: true }),
      db.collection('playlist_steals').createIndex({ userId: 1, at: -1 }),
      db.collection('ai_chat').createIndex({ userId: 1, createdAt: -1 }),
      db.collection('ai_log').createIndex({ userId: 1, at: -1 }),
      db.collection('ai_usage').createIndex({ userId: 1, day: 1 }, { unique: true }),
      db.collection('ai_cache').createIndex({ key: 1 }, { unique: true }),
      db.collection('word_times').createIndex({ videoId: 1, textKey: 1 }, { unique: true }),
    ]).catch(() => {});
  }
  return indexesReady;
}
