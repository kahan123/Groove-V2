const test = require('node:test');
const assert = require('node:assert/strict');
const { normalizeTitle, titleParts, pickAlbumVersion, looksLikeVideoArtwork } = require('../dist-electron/albumAudio.js');
const { dedupePlaylist, normalizeVault, createEmptyVault } = require('../dist-electron/vaultModel.js');

const track = (id, title, artist, secs, artworkUrl = null) => ({
  id,
  title,
  artist,
  durationMs: secs * 1000,
  artworkUrl,
  sourceType: 'STREAM',
  streamQuality: { codec: 'OPUS', bitrateKbps: 160, isLossless: false },
  addedAt: 1,
});

test('titles lose video noise, brackets and featured artists', () => {
  assert.equal(normalizeTitle('Ed Sheeran - Shape of You (Official Music Video)'), 'ed sheeran shape of you');
  assert.equal(normalizeTitle('Kesariya (From "Brahmastra")'), 'kesariya');
  assert.equal(normalizeTitle('Believer [Official Video] ft. Someone'), 'believer');
  assert.deepEqual(titleParts('Ed Sheeran - Shape of You (Official Music Video)').sort(), ['ed sheeran', 'ed sheeran shape of you', 'shape of you']);
});

test('artwork tells album audio from videos', () => {
  assert.equal(looksLikeVideoArtwork('https://i.ytimg.com/vi/abc/hqdefault.jpg'), true);
  assert.equal(looksLikeVideoArtwork('https://lh3.googleusercontent.com/xyz=w544-h544'), false);
  assert.equal(looksLikeVideoArtwork(null), null);
});

test('picks the album version of an official music video', () => {
  const video = track('JGwWNGJdvx8', 'Ed Sheeran - Shape of You (Official Music Video)', 'Ed Sheeran', 264);
  const pick = pickAlbumVersion(video, [
    track('cover1', 'Shape of You', 'Some Cover Band', 230),
    track('atv1', 'Shape of You', 'Ed Sheeran', 234),
  ]);
  assert.equal(pick.id, 'atv1');
  assert.equal(pick.albumAudioOf, 'JGwWNGJdvx8');
});

test('matches Bollywood videos whose title lists the film and singers', () => {
  const video = track('vid', 'Kesariya - Brahmastra | Ranbir Kapoor | Alia Bhatt | Pritam | Arijit Singh', 'T-Series', 268);
  const pick = pickAlbumVersion(video, [track('atv', 'Kesariya (From "Brahmastra")', 'Pritam, Arijit Singh, Amitabh Bhattacharya', 268)]);
  assert.equal(pick && pick.id, 'atv');
});

test('refuses look-alikes: other songs, much longer versions and short edits', () => {
  const video = track('v', 'Arijit Singh - Tum Hi Ho (Official Video)', 'Arijit Singh', 262);
  assert.equal(pickAlbumVersion(video, [track('a', 'Tum Hi Ho Bandhu', 'Arijit Singh', 262)]), null);
  assert.equal(pickAlbumVersion(video, [track('b', 'Tum Hi Ho', 'Arijit Singh', 600)]), null);
  assert.equal(pickAlbumVersion(video, [track('c', 'Tum Hi Ho', 'Arijit Singh', 60)]), null);
  assert.equal(pickAlbumVersion(video, [track('d', 'Tum Hi Ho', 'Unrelated Artist', 262)]), null);
  assert.equal(pickAlbumVersion(video, [track('v', 'Tum Hi Ho', 'Arijit Singh', 262)]), null); // itself
  assert.equal(pickAlbumVersion(video, [track('e', 'Tum Hi Ho (Lofi Mix)', 'Arijit Singh', 262)]), null); // other recording
  assert.equal(pickAlbumVersion(video, [track('f', 'Tum Hi Ho (Unplugged)', 'Arijit Singh', 250)]), null);
});

test('a shorter video edit still finds the full album song', () => {
  const video = track('v', 'Apna Bana Le - Bhediya | Varun Dhawan | Sachin-Jigar, Arijit Singh', 'Romance Rewind', 205);
  const pick = pickAlbumVersion(video, [track('atv', 'Apna Bana Le (From "Bhediya")', 'Sachin-Jigar, Arijit Singh', 261)]);
  assert.equal(pick && pick.id, 'atv');
  const remixVideo = track('r', 'Tum Hi Ho (Lofi Mix)', 'Arijit Singh', 240);
  assert.equal(pickAlbumVersion(remixVideo, [track('l', 'Tum Hi Ho (Lofi Mix)', 'Arijit Singh', 238)])?.id, 'l'); // same kind is fine
});

test('vault model: duplicates go, lyrics timing survives a reload', () => {
  const v = createEmptyVault('test');
  v.playlists = [
    { id: 'p', name: 'P', tracks: [track('1', 'A', 'X', 100), track('2', 'A', 'X', 100), track('3', 'B', 'Y', 90)], createdAt: 1, updatedAt: 1, collageArtworkUrls: [] },
  ];
  assert.equal(dedupePlaylist(v, 'p'), 1);
  assert.equal(v.playlists[0].tracks.length, 2);
  const restored = normalizeVault({ trackMemories: { s1: { trackId: 's1', speed: 1, pitch: 1, lyricsOffsetMs: 4200, updatedAt: 5 } } }, createEmptyVault('test'));
  assert.equal(restored.trackMemories.s1.lyricsOffsetMs, 4200);
  assert.equal(restored.settings.preferAlbumAudio, true);
});

test('finds the music video for a song, strictly', () => {
  const { pickMusicVideo } = require('../dist-electron/albumAudio.js');
  const song = { id: 'song1', title: 'Kesariya', artist: 'Pritam, Arijit Singh', durationMs: 268000, sourceType: 'STREAM', addedAt: 5 };
  const vids = [
    { id: 'v0', title: 'Kesariya (Lofi Remix)', artist: 'DJ Someone', durationMs: 200000 },
    { id: 'v1', title: 'Kesariya - Brahmāstra | Ranbir Kapoor | Pritam | Arijit Singh', artist: 'Sony Music India', durationMs: 170000 },
    { id: 'v2', title: 'Kesariya - Brahmāstra | Official Video | Arijit Singh', artist: 'Sony Music India', durationMs: 285000 },
  ];
  const v = pickMusicVideo(song, vids);
  assert.equal(v.id, 'v2'); // v0 is a remix, v1 is a teaser-length edit
  assert.equal(v.musicVideoOf, 'song1');
  assert.equal(pickMusicVideo(song, [{ id: 'x', title: 'Tum Hi Ho', artist: 'Arijit Singh', durationMs: 260000 }]), null);
});
