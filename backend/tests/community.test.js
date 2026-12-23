import test from 'node:test';
import assert from 'node:assert/strict';
import { artistAffinity, battleWinner, cleanHook, curatorBadge, detectRemix, sharedArtists, suggestionReason, suggestionScore, tasteMatch } from '../lib/community.js';
import { buildDuo, buildPersonality, finishPersonality } from '../lib/aiTasks.js';

test('hooks taste: keeps and sends count up, skips count down, old signals fade', () => {
  const now = Date.now();
  const s = artistAffinity([
    { kind: 'keep', artist: 'Arijit Singh', at: now },
    { kind: 'send', artist: 'Arijit Singh', at: now },
    { kind: 'skip', artist: 'Kordhell', at: now },
    { kind: 'keep', artist: 'Old Band', at: now - 56 * 86_400_000 },
    { kind: 'nonsense', artist: 'X', at: now },
  ], now);
  assert.equal(s['arijit singh'], 7);
  assert.equal(s.kordhell, -2);
  assert.ok(s['old band'] > 0 && s['old band'] <= 0.25); // eight weeks: a sixteenth of a like
  assert.equal(s.x, undefined);
});

test('hook times must be 5–45 seconds with a known source', () => {
  assert.deepEqual(cleanHook({ startMs: 60000, endMs: 90000, source: 'heatmap' }), { startMs: 60000, endMs: 90000, source: 'heatmap' });
  assert.equal(cleanHook({ startMs: 0, endMs: 2000, source: 'chorus' }), null);
  assert.equal(cleanHook({ startMs: 0, endMs: 90000, source: 'chorus' }), null);
  assert.equal(cleanHook({ startMs: 0, endMs: 20000, source: 'made-up' }), null);
});

test('taste match is 100 for the same taste and 0 for none in common', () => {
  assert.equal(tasteMatch({ a: 3, b: 1 }, { a: 3, b: 1 }), 100);
  assert.equal(tasteMatch({ a: 3 }, { b: 3 }), 0);
  assert.ok(tasteMatch({ a: 5, b: 1 }, { a: 4, c: 2 }) > 50);
  assert.deepEqual(sharedArtists({ a: 5, b: 1, c: 2 }, { a: 1, c: 9 }), ['c', 'a']);
});

test('a playlist mostly built from a stolen one is a remix of it', () => {
  const tracks = ['1', '2', '3', '4', 'x'].map((id) => ({ id }));
  assert.equal(detectRemix(tracks, [{ publicId: 'P1', trackIds: ['1', '2', '3', '9'] }, { publicId: 'P2', trackIds: ['1'] }]), 'P1');
  assert.equal(detectRemix(tracks, [{ publicId: 'P3', trackIds: ['7', '8', '9', '10'] }]), null);
  assert.equal(detectRemix([{ id: '1' }], [{ publicId: 'P1', trackIds: ['1'] }]), null);
});

test('battles have no winner until they end', () => {
  const now = Date.now();
  assert.equal(battleWinner({ endsAt: now + 1000, votes: { a: 5, b: 1 } }, now), null);
  assert.equal(battleWinner({ endsAt: now - 1, votes: { a: 5, b: 1 } }, now), 'a');
  assert.equal(battleWinner({ endsAt: now - 1, votes: { a: 2, b: 2 } }, now), 'tie');
});

test('curator badges by total steals', () => {
  assert.equal(curatorBadge(0), null);
  assert.equal(curatorBadge(5), 'Bronze curator');
  assert.equal(curatorBadge(30), 'Silver curator');
  assert.equal(curatorBadge(250), 'Gold curator');
});

test('personality card and duo picks validate model output', () => {
  const p = buildPersonality({ topArtists: ['Arijit Singh'] }, 'Krish');
  assert.match(p.prompt, /Krish/);
  const r = p.validate({ title: 'Midnight Romantic', tagline: 'Soft songs, late nights.', traits: ['a', 'b', 'c', 'd'], motif: 'moon', tone: 'ink' });
  assert.equal(r.title, 'The Midnight Romantic');
  assert.equal(r.traits.length, 3);
  assert.match(finishPersonality(r, 'u1').cover, /^groove-cover:/);
  assert.throws(() => p.validate({}), /No title/);
  const d = buildDuo({ topArtists: ['A'] }, { topArtists: ['B'] }, 'road trip');
  assert.match(d.prompt, /road trip/);
  assert.throws(() => d.validate({ songs: [{ title: 'x', artist: 'y' }] }), /Too few/);
  assert.equal(d.validate({ reply: 'hi', songs: [{ title: 'x', artist: 'y', why: 'w' }, { title: 'z', artist: 'q' }] }).songs.length, 2);
});

test('friend suggestions: mutual friends count most, with a short reason', () => {
  assert.ok(suggestionScore({ mutual: 2 }) > suggestionScore({ match: 90 }));
  assert.ok(suggestionScore({ match: 90 }) > suggestionScore({ match: 30 }));
  assert.ok(suggestionScore({ sharedFollows: 2 }) > 0);
  assert.equal(suggestionReason({ mutual: 1, mutualNames: ['riya'] }), 'Friends with riya');
  assert.equal(suggestionReason({ mutual: 3 }), '3 mutual friends');
  assert.equal(suggestionReason({ match: 72 }), '72% taste match');
  assert.equal(suggestionReason({ match: 10, sharedFollowNames: ['Arijit Singh'] }), 'You both follow Arijit Singh');
});
