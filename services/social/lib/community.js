// COPIED from backend/lib/community.js by backend/scripts/sync-services.mjs. Edit the original.
/*
 * Community helpers (pure, so they're easy to test): taste scores from Hooks signals, taste twins,
 * remix detection, playlist battle results, curator badges. Copied into the social service.
 */

// ------------------------------------------------------------------ Hooks taste
export const SIGNAL_WEIGHTS = { keep: 4, send: 3, replay: 2, full: 1, watched: 0.5, skip: -2, dislike: -5 };
export const SIGNAL_KINDS = new Set(Object.keys(SIGNAL_WEIGHTS));

/** Artist → score from Hooks signals; newer signals count more (half-life two weeks). */
export function artistAffinity(signals, now = Date.now()) {
  const out = {};
  for (const s of signals || []) {
    const w = SIGNAL_WEIGHTS[s.kind];
    if (!w || !s.artist) continue;
    const age = Math.max(0, now - Number(s.at || now));
    const decay = Math.pow(0.5, age / (14 * 86_400_000));
    const key = String(s.artist).toLowerCase().slice(0, 80);
    out[key] = Math.round(((out[key] || 0) + w * decay) * 100) / 100;
  }
  return out;
}

/** A better hook source replaces a worse one: YouTube's most-replayed beats the chorus, which beats a guess. */
export const HOOK_RANK = { heatmap: 3, chorus: 2, default: 1 };

export function cleanHook(h) {
  const startMs = Math.round(Number(h?.startMs));
  const endMs = Math.round(Number(h?.endMs));
  const source = HOOK_RANK[h?.source] ? h.source : null;
  if (!source || !Number.isFinite(startMs) || !Number.isFinite(endMs) || startMs < 0 || endMs - startMs < 5_000 || endMs - startMs > 45_000) return null;
  return { startMs, endMs, source };
}

// ------------------------------------------------------------------ taste twins
/** Cosine similarity of two artist → plays maps, as a 0–100 match. */
export function tasteMatch(a, b) {
  let dot = 0;
  let na = 0;
  let nb = 0;
  for (const v of Object.values(a)) na += v * v;
  for (const v of Object.values(b)) nb += v * v;
  for (const [k, v] of Object.entries(a)) if (b[k]) dot += v * b[k];
  if (!na || !nb) return 0;
  return Math.round((dot / Math.sqrt(na * nb)) * 100);
}

export function sharedArtists(a, b, limit = 5) {
  return Object.keys(a)
    .filter((k) => b[k])
    .sort((x, y) => b[y] + a[y] - (b[x] + a[x]))
    .slice(0, limit);
}

// ------------------------------------------------------------------ remixes
/**
 * A published playlist is a remix of a playlist its owner stole when most of its songs came from
 * it. Returns the publicId it remixes, or null.
 */
export function detectRemix(tracks, stolen) {
  const mine = new Set((tracks || []).map((t) => t?.id).filter(Boolean));
  if (mine.size < 3) return null;
  let best = null;
  for (const s of stolen || []) {
    const theirs = new Set((s.trackIds || []).filter(Boolean));
    if (!theirs.size) continue;
    let common = 0;
    for (const id of mine) if (theirs.has(id)) common++;
    // At least 3 shared songs, making up at least half of the new playlist.
    const share = common / mine.size;
    if (common >= 3 && share >= 0.5 && (!best || share > best.share)) best = { publicId: s.publicId, share };
  }
  return best?.publicId || null;
}

// ------------------------------------------------------------------ battles
export const BATTLE_MS = 7 * 86_400_000;

/** 'a', 'b', or 'tie' once a battle is over; null while it runs. */
export function battleWinner(battle, now = Date.now()) {
  if (now < Number(battle?.endsAt || 0)) return null;
  const a = Number(battle?.votes?.a || 0);
  const b = Number(battle?.votes?.b || 0);
  return a === b ? 'tie' : a > b ? 'a' : 'b';
}

// ------------------------------------------------------------------ curators
export const CURATOR_LEVELS = [
  { name: 'Gold curator', min: 100 },
  { name: 'Silver curator', min: 25 },
  { name: 'Bronze curator', min: 5 },
];

export function curatorBadge(totalSteals) {
  return CURATOR_LEVELS.find((l) => Number(totalSteals || 0) >= l.min)?.name || null;
}

// ------------------------------------------------------------------ bounties
export const BOUNTY_POINTS = 10;

// ------------------------------------------------------------------ people you may know
/** Ranks a suggested person: mutual friends count most, then taste, then artists you both follow. */
export function suggestionScore({ mutual = 0, match = 0, sharedFollows = 0, online = false }) {
  return Math.round((mutual * 3 + match / 20 + Math.min(4, sharedFollows) * 1.5 + (online ? 0.3 : 0)) * 100) / 100;
}

/** Why someone is suggested, in a few words. */
export function suggestionReason({ mutual = 0, mutualNames = [], match = 0, sharedFollowNames = [] }) {
  if (mutual >= 1) return mutual === 1 && mutualNames[0] ? `Friends with ${mutualNames[0]}` : `${mutual} mutual friend${mutual === 1 ? '' : 's'}`;
  if (match >= 40) return `${match}% taste match`;
  if (sharedFollowNames.length) return `You both follow ${sharedFollowNames.slice(0, 2).join(' and ')}`;
  if (match > 0) return `${match}% taste match`;
  return 'New on Groove';
}
