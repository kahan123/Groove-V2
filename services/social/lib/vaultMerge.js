// COPIED from backend/lib/vaultMerge.js by backend/scripts/sync-services.mjs. Edit the original.
/**
 * Safe server-side vault merge helpers so syncing across Android & Windows Desktop
 * never accidentally overwrites or shrinks imported/local playlists, likes, or dislikes.
 */

function toTs(val, fallback = 0) {
  const n = Number(val);
  return Number.isFinite(n) && n > 0 ? n : fallback;
}

function normalizeTombstones(raw) {
  const map = new Map();
  if (Array.isArray(raw)) {
    for (const item of raw) {
      if (!item || typeof item !== 'object') continue;
      const id = String(item.id || item.trackId || '').trim();
      if (!id) continue;
      const deletedAt = toTs(item.deletedAt ?? item.ts, 0);
      map.set(id, Math.max(map.get(id) || 0, deletedAt));
    }
  } else if (raw && typeof raw === 'object') {
    for (const [k, v] of Object.entries(raw)) {
      const id = String(k || '').trim();
      if (!id) continue;
      map.set(id, Math.max(map.get(id) || 0, toTs(v, 0)));
    }
  }
  return map;
}

function serializeTombstones(map) {
  const list = [];
  for (const [id, deletedAt] of map.entries()) {
    list.push({ id, deletedAt });
  }
  list.sort((a, b) => b.deletedAt - a.deletedAt);
  return list.slice(0, 500);
}

/** Most likes a library keeps. The newest are kept, so liking one more song never does nothing. */
export const MAX_LIKES = 5000;
export const MAX_DISLIKES = 3000;

const newestFirst = (list, at) => list.sort((a, b) => at(b) - at(a));

/** Lists of things with an id (saved albums, folders): the newer copy wins, deletions stick. */
function mergeById(existing, incoming, tombstones, max) {
  const out = new Map();
  for (const item of [...(Array.isArray(existing) ? existing : []), ...(Array.isArray(incoming) ? incoming : [])]) {
    const id = String(item?.id || '').trim();
    if (!id) continue;
    const at = toTs(item.updatedAt, toTs(item.addedAt, 0));
    if ((tombstones.get(id) || 0) >= Math.max(1, at)) continue;
    const had = out.get(id);
    if (!had || at >= toTs(had.updatedAt, toTs(had.addedAt, 0))) out.set(id, item);
  }
  return Array.from(out.values()).slice(0, max);
}

function mergeTombstones(a, b) {
  const map = normalizeTombstones(a);
  for (const [id, ts] of normalizeTombstones(b).entries()) map.set(id, Math.max(map.get(id) || 0, ts));
  return map;
}

/**
 * Settings and the profile each carry the time they were last changed by hand. Without it (older
 * apps) the whole library's time stands in, but never over a side that does have one.
 */
function pickNewer(existingVal, incomingVal, existingAt, incomingAt, incomingIsNewer) {
  if (!incomingVal) return { value: existingVal || null, at: existingAt };
  if (!existingVal) return { value: incomingVal, at: incomingAt };
  const takeIncoming = existingAt || incomingAt ? incomingAt >= existingAt && incomingAt > 0 : incomingIsNewer;
  return takeIncoming ? { value: { ...existingVal, ...incomingVal }, at: incomingAt } : { value: { ...incomingVal, ...existingVal }, at: existingAt };
}

/** Plays from every device, newest first; the same play reported twice counts once. */
function mergeHistory(a, b, max = 250) {
  const out = new Map();
  for (const h of [...(Array.isArray(a) ? a : []), ...(Array.isArray(b) ? b : [])]) {
    if (!h?.trackId || !toTs(h.playedAt, 0)) continue;
    const key = `${h.trackId}@${Math.round(toTs(h.playedAt, 0) / 30_000)}`;
    const had = out.get(key);
    if (!had || toTs(h.durationPlayedMs, 0) > toTs(had.durationPlayedMs, 0)) out.set(key, h);
  }
  return newestFirst(Array.from(out.values()), (h) => toTs(h.playedAt, 0)).slice(0, max);
}

function trackKey(track) {
  if (!track || typeof track !== 'object') return '';
  if (track.id && String(track.id).trim()) return String(track.id).trim();
  const title = String(track.title || '').trim().toLowerCase();
  const artist = String(track.artist || '').trim().toLowerCase();
  return title ? `${title}::${artist}` : '';
}

function stripLegacyAbFields(obj) {
  if (!obj || typeof obj !== 'object') return obj;
  const copy = { ...obj };
  delete copy.loopStartMs;
  delete copy.loopEndMs;
  return copy;
}

function pickBetterTrack(a, b) {
  if (!a) return b;
  if (!b) return a;
  return {
    ...a,
    ...b,
    title: b.title || a.title,
    artist: b.artist || a.artist,
    album: b.album || a.album || null,
    artworkUrl: b.artworkUrl || a.artworkUrl || null,
    durationMs: Math.max(toTs(a.durationMs, 0), toTs(b.durationMs, 0)),
    isLiked: typeof b.isLiked === 'boolean' ? b.isLiked : Boolean(a.isLiked),
    isDisliked: typeof b.isDisliked === 'boolean' ? b.isDisliked : Boolean(a.isDisliked),
    playCount: Math.max(toTs(a.playCount, 0), toTs(b.playCount, 0)),
    lastPlayedAt: Math.max(toTs(a.lastPlayedAt, 0), toTs(b.lastPlayedAt, 0)),
    addedAt: Math.max(toTs(a.addedAt, 0), toTs(b.addedAt, 0)) || Date.now(),
  };
}

/**
 * Merges two playlist objects (existing cloud vs incoming client) without losing
 * tracks unless a track is explicitly listed in removedTrackIds after it was added.
 */
export function mergePlaylistPair(existingPl, incomingPl) {
  if (!existingPl) return incomingPl;
  if (!incomingPl) return existingPl;

  const exTs = toTs(existingPl.updatedAt, 0);
  const inTs = toTs(incomingPl.updatedAt, 0);
  const exTracks = Array.isArray(existingPl.tracks) ? existingPl.tracks : [];
  const inTracks = Array.isArray(incomingPl.tracks) ? incomingPl.tracks : [];

  const incomingIsPrimary =
    inTs > exTs || (inTs === exTs && inTracks.length >= exTracks.length);

  const primary = incomingIsPrimary ? incomingPl : existingPl;
  const secondary = incomingIsPrimary ? existingPl : incomingPl;

  const tombstones = normalizeTombstones(existingPl.removedTrackIds);
  for (const [id, ts] of normalizeTombstones(incomingPl.removedTrackIds).entries()) {
    tombstones.set(id, Math.max(tombstones.get(id) || 0, ts));
  }

  const primaryTracks = Array.isArray(primary.tracks) ? primary.tracks : [];
  const secondaryTracks = Array.isArray(secondary.tracks) ? secondary.tracks : [];

  const byId = new Map();
  const orderedKeys = [];

  for (const tr of primaryTracks) {
    const key = trackKey(tr);
    if (!key) continue;
    const removedAt = tombstones.get(String(tr.id || '').trim()) || 0;
    const addedAt = toTs(tr.addedAt, toTs(primary.updatedAt, 0));
    if (removedAt > 0 && removedAt >= addedAt) continue;
    if (!byId.has(key)) orderedKeys.push(key);
    byId.set(key, pickBetterTrack(byId.get(key), tr));
  }

  for (const tr of secondaryTracks) {
    const key = trackKey(tr);
    if (!key) continue;
    const rawId = String(tr.id || '').trim();
    const removedAt = tombstones.get(rawId) || 0;
    const secondaryAddedAt = toTs(tr.addedAt, 0);
    if (removedAt > 0 && removedAt >= secondaryAddedAt) {
      continue;
    }
    if (!byId.has(key)) {
      orderedKeys.push(key);
      byId.set(key, tr);
    } else {
      byId.set(key, pickBetterTrack(byId.get(key), tr));
    }
  }

  const mergedTracks = orderedKeys.map((k) => byId.get(k));

  return {
    ...secondary,
    ...primary,
    name: (primary.name && String(primary.name).trim()) || secondary.name || 'Playlist',
    description: primary.description ?? secondary.description ?? null,
    artworkUrl: primary.artworkUrl || secondary.artworkUrl || mergedTracks[0]?.artworkUrl || null,
    sourceProvider: primary.sourceProvider || secondary.sourceProvider || null,
    sourceId: primary.sourceId || secondary.sourceId || null,
    sourceUrl: primary.sourceUrl || secondary.sourceUrl || null,
    lastSyncedAt: Math.max(toTs(primary.lastSyncedAt, 0), toTs(secondary.lastSyncedAt, 0)),
    createdAt:
      Math.min(
        toTs(existingPl.createdAt, Number.MAX_SAFE_INTEGER),
        toTs(incomingPl.createdAt, Number.MAX_SAFE_INTEGER)
      ) === Number.MAX_SAFE_INTEGER
        ? Date.now()
        : Math.min(
            toTs(existingPl.createdAt, Number.MAX_SAFE_INTEGER),
            toTs(incomingPl.createdAt, Number.MAX_SAFE_INTEGER)
          ),
    updatedAt: Math.max(exTs, inTs),
    removedTrackIds: serializeTombstones(tombstones),
    tracks: mergedTracks,
  };
}

/**
 * Merges incoming vault payload with existing MongoDB vault state so no playlist
 * tracks, likes, dislikes, or source metadata are dropped across clients.
 */
export function mergeVaultDocuments(existingVaultRaw, incomingPayloadRaw, now = Date.now()) {
  const existingVault = existingVaultRaw && typeof existingVaultRaw === 'object' ? existingVaultRaw : {};
  const incomingPayload = incomingPayloadRaw && typeof incomingPayloadRaw === 'object' ? incomingPayloadRaw : {};

  const existingUpdatedAt = Math.min(toTs(existingVault.updatedAt, 0), now + 60_000);
  const incomingUpdatedAt = Math.min(toTs(incomingPayload.updatedAt, 0), now + 60_000);

  const deletedPlMap = normalizeTombstones(existingVault.deletedPlaylistIds);
  for (const [id, ts] of normalizeTombstones(incomingPayload.deletedPlaylistIds).entries()) {
    deletedPlMap.set(id, Math.max(deletedPlMap.get(id) || 0, ts));
  }

  const unlikedMap = normalizeTombstones(existingVault.unlikedTrackIds);
  for (const [id, ts] of normalizeTombstones(incomingPayload.unlikedTrackIds).entries()) {
    unlikedMap.set(id, Math.max(unlikedMap.get(id) || 0, ts));
  }

  const undislikedMap = normalizeTombstones(existingVault.undislikedTrackIds);
  for (const [id, ts] of normalizeTombstones(incomingPayload.undislikedTrackIds).entries()) {
    undislikedMap.set(id, Math.max(undislikedMap.get(id) || 0, ts));
  }

  const plById = new Map();
  for (const ep of Array.isArray(existingVault.playlists) ? existingVault.playlists : []) {
    if (!ep || !ep.id) continue;
    const delTs = deletedPlMap.get(ep.id) || 0;
    if (delTs >= toTs(ep.updatedAt, 0) && delTs > 0) continue;
    plById.set(ep.id, ep);
  }
  for (const ip of Array.isArray(incomingPayload.playlists) ? incomingPayload.playlists : []) {
    if (!ip || !ip.id) continue;
    const delTs = deletedPlMap.get(ip.id) || 0;
    if (delTs >= toTs(ip.updatedAt, 0) && delTs > 0) continue;
    plById.set(ip.id, mergePlaylistPair(plById.get(ip.id), ip));
  }

  const likedById = new Map();
  for (const lt of Array.isArray(existingVault.likedTracks) ? existingVault.likedTracks : []) {
    if (!lt || !lt.id) continue;
    const unlikedAt = unlikedMap.get(lt.id) || 0;
    const addedAt = toTs(lt.addedAt, 0);
    if (unlikedAt > 0 && unlikedAt >= addedAt) continue;
    likedById.set(lt.id, { ...lt, isLiked: true, isDisliked: false });
  }
  for (const lt of Array.isArray(incomingPayload.likedTracks) ? incomingPayload.likedTracks : []) {
    if (!lt || !lt.id) continue;
    const unlikedAt = unlikedMap.get(lt.id) || 0;
    const addedAt = toTs(lt.addedAt, 0);
    if (unlikedAt > 0 && unlikedAt >= addedAt) continue;
    likedById.set(
      lt.id,
      pickBetterTrack(likedById.get(lt.id), { ...lt, isLiked: true, isDisliked: false })
    );
  }

  const dislikedById = new Map();
  for (const dt of Array.isArray(existingVault.dislikedTracks) ? existingVault.dislikedTracks : []) {
    if (!dt || !dt.id) continue;
    const undislikedAt = undislikedMap.get(dt.id) || 0;
    const dislikedAt = toTs(dt.dislikedAt ?? dt.addedAt, 0);
    if (undislikedAt > 0 && undislikedAt >= dislikedAt) continue;
    dislikedById.set(dt.id, { ...dt, isDisliked: true, isLiked: false });
  }
  for (const dt of Array.isArray(incomingPayload.dislikedTracks) ? incomingPayload.dislikedTracks : []) {
    if (!dt || !dt.id) continue;
    const undislikedAt = undislikedMap.get(dt.id) || 0;
    const dislikedAt = toTs(dt.dislikedAt ?? dt.addedAt, 0);
    if (undislikedAt > 0 && undislikedAt >= dislikedAt) continue;
    dislikedById.set(
      dt.id,
      pickBetterTrack(dislikedById.get(dt.id), {
        ...dt,
        dislikedAt: dislikedAt || now,
        isDisliked: true,
        isLiked: false,
      })
    );
  }

  // Mutual exclusion between liked & disliked by most recent timestamp
  for (const [id, liked] of likedById.entries()) {
    const disliked = dislikedById.get(id);
    if (!disliked) continue;
    const likeTs = toTs(liked.addedAt, 0);
    const dislikeTs = toTs(disliked.dislikedAt ?? disliked.addedAt, 0);
    if (dislikeTs >= likeTs) {
      likedById.delete(id);
      unlikedMap.set(id, Math.max(unlikedMap.get(id) || 0, dislikeTs));
    } else {
      dislikedById.delete(id);
      undislikedMap.set(id, Math.max(undislikedMap.get(id) || 0, likeTs));
    }
  }

  // Prioritize newest playlists, likes, dislikes, incoming tracks, then older catalog
  const trackCatalog = new Map();
  for (const list of [
    Array.from(plById.values()).flatMap((p) => (Array.isArray(p.tracks) ? p.tracks : [])),
    Array.from(likedById.values()),
    Array.from(dislikedById.values()),
    Array.isArray(incomingPayload.tracks) ? incomingPayload.tracks : [],
    Array.isArray(existingVault.tracks) ? existingVault.tracks : [],
  ]) {
    for (const tr of list) {
      if (!tr || !tr.id) continue;
      const clean = {
        ...tr,
        isLiked: likedById.has(tr.id),
        isDisliked: dislikedById.has(tr.id),
      };
      trackCatalog.set(tr.id, pickBetterTrack(trackCatalog.get(tr.id), clean));
    }
  }

  // Searches and song speeds the listener told Groove to forget stay forgotten on every device.
  const searchesClearedAt = Math.max(toTs(existingVault.searchesClearedAt, 0), toTs(incomingPayload.searchesClearedAt, 0));
  const removedSearches = mergeTombstones(existingVault.removedSearches, incomingPayload.removedSearches);
  const forgottenMemories = mergeTombstones(existingVault.forgottenMemories, incomingPayload.forgottenMemories);
  const unsavedAlbums = mergeTombstones(existingVault.unsavedAlbumIds, incomingPayload.unsavedAlbumIds);
  const deletedFolders = mergeTombstones(existingVault.deletedFolderIds, incomingPayload.deletedFolderIds);

  const searchMap = new Map();
  for (const s of [
    ...(Array.isArray(existingVault.recentSearches) ? existingVault.recentSearches : []),
    ...(Array.isArray(incomingPayload.recentSearches) ? incomingPayload.recentSearches : []),
  ]) {
    const q = String(s?.query || '').trim();
    if (!q) continue;
    const searchedAt = toTs(s.searchedAt, 0);
    if (searchesClearedAt && searchedAt <= searchesClearedAt) continue;
    if ((removedSearches.get(q) || 0) >= Math.max(1, searchedAt)) continue;
    const prev = searchMap.get(q);
    if (!prev || toTs(s.searchedAt, 0) > toTs(prev.searchedAt, 0)) {
      searchMap.set(q, { query: q, searchedAt: toTs(s.searchedAt, now) });
    }
  }

  const memMap = new Map();
  for (const m of [
    ...(Array.isArray(existingVault.trackMemories) ? existingVault.trackMemories : []),
    ...(Array.isArray(incomingPayload.trackMemories) ? incomingPayload.trackMemories : []),
  ]) {
    if (!m || !m.trackId) continue;
    if ((forgottenMemories.get(String(m.trackId)) || 0) >= Math.max(1, toTs(m.updatedAt, 0))) continue;
    const prev = memMap.get(m.trackId);
    if (!prev || toTs(m.updatedAt, 0) >= toTs(prev.updatedAt, 0)) {
      memMap.set(m.trackId, stripLegacyAbFields(m));
    }
  }

  const mergeTrackArray = (existingArr, incomingArr, limit) => {
    const map = new Map();
    for (const tr of [
      ...(Array.isArray(incomingArr) ? incomingArr : []),
      ...(Array.isArray(existingArr) ? existingArr : []),
    ]) {
      if (tr && tr.id && !map.has(tr.id)) {
        map.set(tr.id, tr);
      }
    }
    return Array.from(map.values()).slice(0, limit);
  };

  const incomingIsNewer = incomingUpdatedAt >= existingUpdatedAt;
  const settings = pickNewer(existingVault.settings, incomingPayload.settings, toTs(existingVault.settingsUpdatedAt, 0), toTs(incomingPayload.settingsUpdatedAt, 0), incomingIsNewer);
  const profile = pickNewer(existingVault.profile, incomingPayload.profile, toTs(existingVault.profileUpdatedAt, 0), toTs(incomingPayload.profileUpdatedAt, 0), true);

  return {
    ...existingVault,
    ...incomingPayload,
    playlists: Array.from(plById.values()).slice(0, 400),
    deletedPlaylistIds: serializeTombstones(deletedPlMap),
    likedTracks: newestFirst(Array.from(likedById.values()), (t) => toTs(t.addedAt, 0)).slice(0, MAX_LIKES),
    unlikedTrackIds: serializeTombstones(unlikedMap),
    dislikedTracks: newestFirst(Array.from(dislikedById.values()), (t) => toTs(t.dislikedAt ?? t.addedAt, 0)).slice(0, MAX_DISLIKES),
    undislikedTrackIds: serializeTombstones(undislikedMap),
    downloadedTracks: mergeTrackArray(existingVault.downloadedTracks, incomingPayload.downloadedTracks, 500),
    localTracks: mergeTrackArray(existingVault.localTracks, incomingPayload.localTracks, 1000),
    listeningHistory: mergeHistory(existingVault.listeningHistory, incomingPayload.listeningHistory),
    listeningStatsSummary:
      incomingPayload.listeningStatsSummary || existingVault.listeningStatsSummary || null,
    profile: profile.value,
    profileUpdatedAt: profile.at,
    searchesClearedAt,
    removedSearches: serializeTombstones(removedSearches),
    forgottenMemories: serializeTombstones(forgottenMemories),
    savedAlbums: mergeById(existingVault.savedAlbums, incomingPayload.savedAlbums, unsavedAlbums, 1000),
    unsavedAlbumIds: serializeTombstones(unsavedAlbums),
    folders: mergeById(existingVault.folders, incomingPayload.folders, deletedFolders, 100),
    deletedFolderIds: serializeTombstones(deletedFolders),
    tracks: Array.from(trackCatalog.values()).slice(0, 2500),
    recentSearches: Array.from(searchMap.values())
      .sort((a, b) => toTs(b.searchedAt, 0) - toTs(a.searchedAt, 0))
      .slice(0, 120),
    trackMemories: Array.from(memMap.values()).slice(0, 500),
    settings: settings.value,
    settingsUpdatedAt: settings.at,
    playbackSnapshot:
      incomingPayload.playbackSnapshot &&
      (incomingUpdatedAt >= existingUpdatedAt || !existingVault.playbackSnapshot)
        ? incomingPayload.playbackSnapshot
        : existingVault.playbackSnapshot || incomingPayload.playbackSnapshot || null,
    updatedAt: Math.max(existingUpdatedAt, incomingUpdatedAt, now),
    syncedAt: now,
  };
}
