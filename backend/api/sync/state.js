import { getDb } from '../../lib/db.js';
import { resolveActor } from '../../lib/auth.js';
import {
  detectClientPlatform,
  enforceMinClientVersion,
  fetchActiveBroadcastMessages,
  handleCorsAndMethod,
  readJsonBody,
  touchUserPresence,
} from '../../lib/http.js';
import { checkRateLimit } from '../../lib/rateLimit.js';
import { MAX_DISLIKES, MAX_LIKES, mergeVaultDocuments } from '../../lib/vaultMerge.js';
import { refreshPublicCopies } from '../../lib/publicPlaylists.js';

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'PUT'])) return;
  if (enforceMinClientVersion(req, res)) return;
  if (checkRateLimit(req, res, 'sync_state', 90, 60 * 1000)) return;

  try {
    const db = await getDb();
    const vaults = db.collection('cloud_vaults');

    if (req.method === 'GET') {
      const actor = await resolveActor(db, req, res);
      if (!actor) return;

      await touchUserPresence(db, actor.userId, req);
      // An app that already has the newest library says so (?since=<its updatedAt>): then only a
      // tiny "unchanged" goes back instead of the whole library.
      const since = Number(req.query?.since);
      if (Number.isFinite(since) && since > 0) {
        const head = await vaults.findOne({ userId: actor.actorId }, { projection: { _id: 0, updatedAt: 1 } });
        if (head && Number(head.updatedAt || 0) <= since) {
          const activeMessages = await fetchActiveBroadcastMessages(db, { userId: actor.userId, actorId: actor.actorId, platform: detectClientPlatform(req) });
          return res.status(200).json({ unchanged: true, updatedAt: head.updatedAt || 0, activeMessages });
        }
      }
      const [doc, activeMessages] = await Promise.all([
        vaults.findOne({ userId: actor.actorId }, { projection: { tracks: 0, localTracks: 0, downloadedTracks: 0 } }),
        fetchActiveBroadcastMessages(db, {
          userId: actor.userId,
          actorId: actor.actorId,
          platform: detectClientPlatform(req),
        }),
      ]);
      return res.status(200).json({
        playlists: doc?.playlists ?? [],
        deletedPlaylistIds: doc?.deletedPlaylistIds ?? [],
        likedTracks: doc?.likedTracks ?? [],
        unlikedTrackIds: doc?.unlikedTrackIds ?? [],
        dislikedTracks: doc?.dislikedTracks ?? [],
        undislikedTrackIds: doc?.undislikedTrackIds ?? [],
        // Per-device lists (offline copies, local files) and the flat song catalog are no longer
        // sent: no app reads them back, and they were most of every sync.
        downloadedTracks: [],
        localTracks: [],
        tracks: [],
        recentSearches: doc?.recentSearches ?? [],
        listeningHistory: doc?.listeningHistory ?? [],
        trackMemories: doc?.trackMemories ?? [],
        playbackSnapshot: doc?.playbackSnapshot ?? null,
        listeningStatsSummary: doc?.listeningStatsSummary ?? null,
        profile: doc?.profile ?? null,
        settings: doc?.settings ?? null,
        settingsUpdatedAt: doc?.settingsUpdatedAt ?? 0,
        profileUpdatedAt: doc?.profileUpdatedAt ?? 0,
        searchesClearedAt: doc?.searchesClearedAt ?? 0,
        removedSearches: doc?.removedSearches ?? [],
        forgottenMemories: doc?.forgottenMemories ?? [],
        savedAlbums: doc?.savedAlbums ?? [],
        unsavedAlbumIds: doc?.unsavedAlbumIds ?? [],
        folders: doc?.folders ?? [],
        deletedFolderIds: doc?.deletedFolderIds ?? [],
        updatedAt: doc?.updatedAt ?? 0,
        activeMessages,
      });
    }

    const body = await readJsonBody(req);
    const actor = await resolveActor(db, req, res, body);
    if (!actor) return;

    const now = Date.now();
    const recentSearches = Array.isArray(body.recentSearches)
      ? body.recentSearches
          .filter((s) => s && typeof s.query === 'string' && s.query.trim())
          .slice(0, 60)
      : [];

    const existing = await vaults.findOne({ userId: actor.actorId });
    const rawUpdatedAt = Number(body.updatedAt);
    const incomingUpdatedAt =
      Number.isFinite(rawUpdatedAt) && rawUpdatedAt > 0 ? Math.min(rawUpdatedAt, now + 60_000) : now;

    const payload = {
      userId: actor.actorId,
      deviceId: actor.deviceId,
      playlists: Array.isArray(body.playlists) ? body.playlists.slice(0, 400) : [],
      deletedPlaylistIds: Array.isArray(body.deletedPlaylistIds) ? body.deletedPlaylistIds.slice(0, 1000) : [],
      likedTracks: Array.isArray(body.likedTracks) ? body.likedTracks.slice(0, MAX_LIKES) : [],
      unlikedTrackIds: Array.isArray(body.unlikedTrackIds) ? body.unlikedTrackIds.slice(0, 1000) : [],
      dislikedTracks: Array.isArray(body.dislikedTracks) ? body.dislikedTracks.slice(0, MAX_DISLIKES) : [],
      undislikedTrackIds: Array.isArray(body.undislikedTrackIds) ? body.undislikedTrackIds.slice(0, 1000) : [],
      downloadedTracks: Array.isArray(body.downloadedTracks) ? body.downloadedTracks.slice(0, 500) : [],
      localTracks: Array.isArray(body.localTracks) ? body.localTracks.slice(0, 1000) : [],
      tracks: Array.isArray(body.tracks) ? body.tracks.slice(0, 2500) : [],
      recentSearches,
      listeningHistory: Array.isArray(body.listeningHistory) ? body.listeningHistory.slice(0, 250) : [],
      trackMemories: Array.isArray(body.trackMemories) ? body.trackMemories.slice(0, 300) : [],
      playbackSnapshot: body.playbackSnapshot && typeof body.playbackSnapshot === 'object' ? body.playbackSnapshot : null,
      listeningStatsSummary:
        body.listeningStatsSummary && typeof body.listeningStatsSummary === 'object'
          ? body.listeningStatsSummary
          : null,
      profile: body.profile && typeof body.profile === 'object' ? body.profile : null,
      settings: body.settings && typeof body.settings === 'object' ? body.settings : null,
      updatedAt: incomingUpdatedAt,
    };
    // Things only newer apps know about. Left out by an older one, they must stay as they were.
    for (const key of ['removedSearches', 'forgottenMemories', 'savedAlbums', 'unsavedAlbumIds', 'folders', 'deletedFolderIds']) {
      if (Array.isArray(body[key])) payload[key] = body[key].slice(0, 1000);
    }
    for (const key of ['settingsUpdatedAt', 'profileUpdatedAt', 'searchesClearedAt']) {
      const at = Number(body[key]);
      if (Number.isFinite(at) && at > 0) payload[key] = Math.min(at, now + 60_000);
    }

    const merged = mergeVaultDocuments(existing, payload, now);
    delete merged._id;
    // Only their sizes are kept (for the admin console); the lists themselves stay on the device.
    merged.deviceCounts = { tracks: payload.tracks.length, localTracks: payload.localTracks.length, downloadedTracks: payload.downloadedTracks.length };
    merged.tracks = [];
    merged.localTracks = [];
    merged.downloadedTracks = [];

    await vaults.updateOne({ userId: actor.actorId }, { $set: merged }, { upsert: true });
    await touchUserPresence(db, actor.userId, req);
    // Public copies of this listener's playlists follow their library.
    if (actor.isAuthenticated) await refreshPublicCopies(db, actor.userId, merged.playlists, merged.deletedPlaylistIds);

    if (merged.recentSearches.length > 0 && recentSearches.length > 0) {
      const searchOps = merged.recentSearches.slice(0, 60).map((s) => ({
        updateOne: {
          filter: { userId: actor.actorId, query: s.query.trim().slice(0, 160) },
          update: {
            $max: { searchedAt: Number.isFinite(Number(s.searchedAt)) ? Number(s.searchedAt) : now },
            $setOnInsert: { userId: actor.actorId, query: s.query.trim().slice(0, 160), deviceId: actor.deviceId },
          },
          upsert: true,
        },
      }));
      await db.collection('search_history').bulkWrite(searchOps, { ordered: false }).catch(() => {});
    }

    return res.status(200).json({
      synced: true,
      playlistsCount: merged.playlists.length,
      likedCount: merged.likedTracks.length,
      dislikedCount: merged.dislikedTracks.length,
      tracksCount: merged.deviceCounts.tracks,
      searchesCount: merged.recentSearches.length,
      updatedAt: merged.updatedAt,
    });
  } catch (err) {
    const status = err?.status === 400 ? 400 : 500;
    return res.status(status).json({ error: status === 400 ? err.message : 'Vault sync failed.' });
  }
}
