// COPIED from backend/lib/blendCore.js by backend/scripts/sync-services.mjs. Edit the original.
import { sanitizeFiniteInt } from './http.js';

/*
 * Sonic Blend: what two listeners have in common (shared artists, a match %), and a mixed
 * playlist of both. Used by /api/blend and by Blend requests accepted in Messages.
 */
export function sanitizePublicTrack(t) {
  if (!t || !t.id || !t.title) return null;
  return {
    id: String(t.id).slice(0, 120),
    title: String(t.title).slice(0, 180),
    artist: String(t.artist || 'Unknown Artist').slice(0, 140),
    album: t.album ? String(t.album).slice(0, 160) : null,
    artworkUrl: typeof t.artworkUrl === 'string' && /^https?:\/\//i.test(t.artworkUrl) ? t.artworkUrl.slice(0, 500) : null,
    durationMs: sanitizeFiniteInt(t.durationMs, 0, 0, 86_400_000),
    sourceType: 'STREAM',
  };
}

export function collectUserTracks(vault, historyDocs) {
  const dislikedIds = new Set((vault?.dislikedTracks || []).map((t) => String(t?.id || '')));
  const map = new Map();
  const add = (raw) => {
    const t = sanitizePublicTrack(raw);
    if (t && !dislikedIds.has(t.id) && !map.has(t.id)) {
      map.set(t.id, t);
    }
  };
  for (const h of historyDocs || []) {
    if (h?.track) {
      add(h.track);
    } else if (h?.trackId && h?.title) {
      add({
        id: h.trackId,
        title: h.title,
        artist: h.artist || 'Unknown Artist',
        artworkUrl: h.artworkUrl || null,
        durationMs: h.durationMs || 0,
      });
    }
  }
  for (const t of vault?.likedTracks || []) add(t);
  for (const pl of vault?.playlists || []) {
    for (const t of pl.tracks || []) add(t);
  }
  return Array.from(map.values());
}


// ------------------------------------------------------------------ the match
/** "Arijit Singh, Shreya Ghoshal & KK" → each of them. */
const people = (artist) => String(artist || '').split(/,|&|;|\bfeat\.?|\bft\.?|\bfeaturing\b/i).map((a) => a.trim()).filter((a) => a && !/^(unknown artist|various artists|youtube)$/i.test(a));

/** How much of someone's music each artist is (adds up to 1), and how their name is written. */
function tasteOf(tracks) {
  const share = new Map();
  const names = new Map();
  tracks.slice(0, 400).forEach((t, i) => {
    const w = Math.exp(-i / 160); // newest plays come first and count most
    for (const p of people(t.artist)) {
      const k = p.toLowerCase();
      share.set(k, (share.get(k) || 0) + w);
      if (!names.has(k)) names.set(k, p);
    }
  });
  const total = [...share.values()].reduce((a, b) => a + b, 0) || 1;
  for (const [k, v] of share) share.set(k, v / total);
  return { share, names };
}

/**
 * How alike two tastes are, 0 to 99: the part of their music they have in common. The square root
 * spreads it out, because even good friends share only a slice of all their artists. Nothing in
 * common is 0, not a polite 54.
 */
export function matchOf(a, b) {
  let common = 0;
  for (const [k, v] of a.share) common += Math.min(v, b.share.get(k) || 0);
  return Math.min(99, Math.round(100 * Math.sqrt(common)));
}

const hashOf = (text) => {
  let h = 2166136261;
  for (let i = 0; i < text.length; i++) h = Math.imul(h ^ text.charCodeAt(i), 16777619);
  return h >>> 0;
};
export const weekOf = (now = Date.now()) => Math.floor(now / (7 * 86_400_000));

/** The mix: songs more than one of you plays, then artists you share, then the best of each, in turns. */
export function mixOf(lists, tastes, { count = 30, week = weekOf() } = {}) {
  const owners = new Map();
  lists.forEach((list) => list.forEach((t) => owners.set(t.id, (owners.get(t.id) || 0) + 1)));
  const ranked = lists.map((list, who) =>
    list
      .slice(0, 150)
      .map((t, i) => {
        const others = tastes.filter((_, j) => j !== who);
        const liked = Math.max(0, ...people(t.artist).map((p) => others.filter((o) => o.share.has(p.toLowerCase())).length));
        // A new week shuffles gently, so it isn't the same list again.
        const luck = (hashOf(`${t.id}:${week}`) % 1000) / 1000;
        return { t, score: (owners.get(t.id) > 1 ? 3 : 0) + (liked ? 1.6 + 0.2 * liked : 0) + Math.exp(-i / 50) + luck * 1.2 };
      })
      .sort((a, b) => b.score - a.score)
      .map((x) => x.t)
  );
  const out = [];
  const seen = new Set();
  const perArtist = new Map();
  for (let i = 0; out.length < count && ranked.some((r) => i < r.length); i++) {
    for (const r of ranked) {
      const t = r[i];
      if (!t || seen.has(t.id) || out.length >= count) continue;
      const a = (people(t.artist)[0] || '').toLowerCase();
      if ((perArtist.get(a) || 0) >= 4) continue;
      seen.add(t.id);
      perArtist.set(a, (perArtist.get(a) || 0) + 1);
      out.push(t);
    }
  }
  return out;
}

async function musicOf(db, userId) {
  const [vault, history] = await Promise.all([
    db.collection('cloud_vaults').findOne({ userId }, { projection: { likedTracks: 1, dislikedTracks: 1, 'playlists.tracks': 1 } }),
    db.collection('play_history').find({ userId }).sort({ playedAt: -1 }).limit(150).toArray(),
  ]);
  return collectUserTracks(vault, history);
}

/** Blends any number of listeners ({ id, username }), two or more. */
export async function computeGroupBlend(db, users) {
  const lists = await Promise.all(users.map((u) => musicOf(db, u.id)));
  const tastes = lists.map(tasteOf);
  const pairs = [];
  for (let i = 0; i < tastes.length; i++) for (let j = i + 1; j < tastes.length; j++) pairs.push(matchOf(tastes[i], tastes[j]));
  const shared = [...(tastes[0]?.share.keys() || [])]
    .map((k) => ({ k, both: tastes.filter((t) => t.share.has(k)).length, w: tastes.reduce((n, t) => n + (t.share.get(k) || 0), 0) }))
    .filter((x) => x.both > 1)
    .sort((a, b) => b.both - a.both || b.w - a.w)
    .map((x) => tastes[0].names.get(x.k));
  return {
    blendName: users.length === 2 ? `${users[0].username} × ${users[1].username}` : users.map((u) => u.username).join(', ').slice(0, 80),
    matchPercent: pairs.length ? Math.round(pairs.reduce((a, b) => a + b, 0) / pairs.length) : 0,
    sharedArtists: shared.slice(0, 6),
    tracks: mixOf(lists, tastes),
  };
}

/** Computes the blend between two users ({ id, username }). */
export async function computeBlend(db, user, friend) {
  return { ...(await computeGroupBlend(db, [user, friend])), friendUsername: friend.username };
}

export const BLEND_FRESH_MS = 7 * 86_400_000;

/** A saved Blend, mixed again if it is a week old. */
export async function freshBlend(db, blend, now = Date.now()) {
  if (now - Number(blend.refreshedAt || blend.createdAt || 0) < BLEND_FRESH_MS) return blend;
  const members = blend.members || blend.users;
  const docs = await db.collection('users').find({ id: { $in: members } }, { projection: { _id: 0, id: 1, username: 1 } }).toArray();
  if (docs.length < 2) return blend;
  const r = await computeGroupBlend(db, docs);
  const patch = { matchPercent: r.matchPercent, sharedArtists: r.sharedArtists, tracks: r.tracks.length ? r.tracks : blend.tracks, refreshedAt: now };
  await db.collection('blends').updateOne({ id: blend.id }, { $set: patch });
  return { ...blend, ...patch };
}
