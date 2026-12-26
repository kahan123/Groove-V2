import test from 'node:test';
import assert from 'node:assert/strict';
import { mergeVaultDocuments } from '../lib/vaultMerge.js';
import { mergeHostQueue, orderByVotes, view } from '../api/jam.js';

const song = (id, addedAt = 1) => ({ id, title: id, artist: 'A', addedAt });

test('settings: the side that changed them last wins, whoever uploads last', () => {
  const merged = mergeVaultDocuments({ settings: { crossfadeSeconds: 9 }, settingsUpdatedAt: 5000, updatedAt: 5000 }, { settings: { crossfadeSeconds: 2 }, settingsUpdatedAt: 3000, updatedAt: 9000 }, 9000);
  assert.equal(merged.settings.crossfadeSeconds, 9);
  assert.equal(merged.settingsUpdatedAt, 5000);
});
test('searches that were cleared stay cleared, newer ones stay', () => {
  const merged = mergeVaultDocuments({ recentSearches: [{ query: 'old', searchedAt: 100 }], updatedAt: 100 }, { searchesClearedAt: 200, recentSearches: [{ query: 'new', searchedAt: 300 }], updatedAt: 300 }, 300);
  assert.deepEqual(merged.recentSearches.map((s) => s.query), ['new']);
});
test('saved albums and folders: deletions stick, later saves come back', () => {
  const had = { savedAlbums: [{ id: 'a', title: 'A', addedAt: 100 }], folders: [{ id: 'f', name: 'Gym', playlistIds: [], updatedAt: 100 }], updatedAt: 100 };
  const gone = mergeVaultDocuments(had, { unsavedAlbumIds: [{ id: 'a', deletedAt: 200 }], deletedFolderIds: [{ id: 'f', deletedAt: 200 }], updatedAt: 200 }, 200);
  assert.equal(gone.savedAlbums.length + gone.folders.length, 0);
  const back = mergeVaultDocuments(gone, { savedAlbums: [{ id: 'a', title: 'A', addedAt: 300 }], updatedAt: 300 }, 300);
  assert.equal(back.savedAlbums.length, 1);
});
test('the same play told by two devices counts once', () => {
  const play = { trackId: 'x', title: 'X', playedAt: 1_700_000_000_000, durationPlayedMs: 30_000 };
  const merged = mergeVaultDocuments({ listeningHistory: [play], updatedAt: 1 }, { listeningHistory: [{ ...play, durationPlayedMs: 200_000 }], updatedAt: 2 }, 2);
  assert.equal(merged.listeningHistory.length, 1);
  assert.equal(merged.listeningHistory[0].durationPlayedMs, 200_000);
});
test('Jam: a song a guest added a moment ago survives the host changing the queue', () => {
  const room = [{ ...song('a'), key: 'k1' }, { ...song('b'), key: 'k2' }, { ...song('guest'), key: 'k3', addedBy: 'G' }];
  const next = mergeHostQueue(room, [{ ...song('b'), key: 'k2' }, { ...song('a'), key: 'k1' }], ['k1', 'k2']);
  assert.deepEqual(next.map((t) => t.key), ['k2', 'k1', 'k3']);
  // Known and gone: the host took it out.
  assert.deepEqual(mergeHostQueue(room, [{ ...song('a'), key: 'k1' }], ['k1', 'k2', 'k3']).map((t) => t.key), ['k1']);
});
test('Jam: votes move songs that are still to come, never the one playing', () => {
  const q = [{ key: 'a', votes: [] }, { key: 'b', votes: [] }, { key: 'c', votes: ['x', 'y'] }, { key: 'd', votes: ['x'] }];
  assert.deepEqual(orderByVotes(q, 0).map((t) => t.key), ['a', 'c', 'd', 'b']);
});

test('a room answers in whole milliseconds, also with a slowed song', () => {
  // Apps up to 6.3.0 closed when they got a fraction here.
  const room = { roomCode: 'TIDE42', hostUserId: 'h', queue: [{ key: 'k', id: 'a', durationMs: 209370.61 }], currentIndex: 0, positionMs: 1234.56, stateAt: 1000, isPlaying: true, rate: 0.84, participants: [] };
  for (const now of [1007, 5333, 9_999_999]) {
    const v = view(room, 'g', { now });
    for (const k of ['positionMs', 'effectivePositionMs', 'stateAt']) assert.ok(Number.isInteger(v[k]), `${k} is ${v[k]}`);
  }
});
