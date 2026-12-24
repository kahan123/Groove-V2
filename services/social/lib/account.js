// COPIED from backend/lib/account.js by backend/scripts/sync-services.mjs. Edit the original.
/*
 * One account's data: names nobody else has, and deleting every trace of it.
 */
import { bumpSync, friendIds } from './social.js';

export const cleanUsername = (raw) => String(raw || '').replace(/\s+/g, ' ').trim().slice(0, 32);

/** Is this name someone else's? Names are compared without capitals. */
export async function usernameTaken(db, name, exceptId = null) {
  const doc = await db.collection('users').findOne({ usernameLower: cleanUsername(name).toLowerCase(), ...(exceptId ? { id: { $ne: exceptId } } : {}) }, { projection: { _id: 1 } });
  return !!doc;
}

/** The name itself, or the name with the first free number after it (for names Google gives us). */
export async function freeUsername(db, raw) {
  const base = cleanUsername(raw) || 'Groove listener';
  if (!(await usernameTaken(db, base))) return base;
  for (let i = 2; i < 60; i++) {
    const next = `${base.slice(0, 28)} ${i}`;
    if (!(await usernameTaken(db, next))) return next;
  }
  return `${base.slice(0, 24)} ${Date.now().toString(36).slice(-6)}`;
}

/**
 * Deletes everything Groove holds about someone. The account itself goes last, so if anything fails
 * part-way they can simply press delete again.
 */
export async function deleteAccountData(db, user) {
  const id = user.id;
  const actors = [id, ...(Array.isArray(user.deviceIds) ? user.deviceIds.map((d) => `device:${d}`) : [])];
  const col = (name) => db.collection(name);
  const [friends, playlists, posts] = await Promise.all([
    friendIds(db, id),
    col('public_playlists').find({ ownerId: id }, { projection: { _id: 0, publicId: 1 } }).toArray(),
    col('bounties').find({ userId: id }, { projection: { _id: 0, id: 1 } }).toArray(),
  ]);
  const publicIds = playlists.map((p) => p.publicId);
  const battles = await col('battles').find({ $or: [{ startedBy: id }, { a: { $in: publicIds } }, { b: { $in: publicIds } }] }, { projection: { _id: 0, id: 1 } }).toArray();
  const battleIds = battles.map((b) => b.id);
  await Promise.all([
    // The library and listening
    ...['cloud_vaults', 'play_history', 'search_history', 'user_activity_events', 'broadcast_dismissals', 'app_crashes'].map((name) => col(name).deleteMany({ userId: { $in: actors } })),
    col('shared_playlists').deleteMany({ ownerUserId: id }),
    col('public_playlists').deleteMany({ ownerId: id }),
    col('playlist_steals').deleteMany({ $or: [{ userId: id }, { ownerId: id }] }),
    // Friends and messages
    col('friendships').deleteMany({ $or: [{ a: id }, { b: id }] }),
    col('blocks').deleteMany({ $or: [{ blocker: id }, { blocked: id }] }),
    col('messages').deleteMany({ $or: [{ from: id }, { to: id }] }),
    col('conversations').deleteMany({ users: id }),
    col('blends').deleteMany({ users: id }),
    col('snatches').deleteMany({ $or: [{ fromUserId: id }, { byUserId: id }] }),
    col('notifications').deleteMany({ $or: [{ userId: id }, { fromUserId: id }] }),
    col('push_tokens').deleteMany({ userId: id }),
    col('suggestion_dismissals').deleteMany({ $or: [{ userId: id }, { targetId: id }] }),
    col('reports').deleteMany({ $or: [{ reporterId: id }, { targetUserId: id }] }),
    // Groove AI, Hooks and followed artists
    ...['ai_chat', 'ai_log', 'ai_usage', 'artist_follows', 'hook_signals', 'lyrics_offsets'].map((name) => col(name).deleteMany({ userId: id })),
    col('word_times').updateMany({ userId: id }, { $unset: { userId: '' } }),
    // Community and Jam
    col('battles').deleteMany({ id: { $in: battleIds } }),
    col('battle_votes').deleteMany({ $or: [{ userId: id }, { battleId: { $in: battleIds } }] }),
    col('bounties').deleteMany({ userId: id }),
    col('bounty_answers').deleteMany({ $or: [{ userId: id }, { bountyId: { $in: posts.map((p) => p.id) } }] }),
    col('jam_rooms').deleteMany({ hostUserId: id }),
    col('jam_rooms').updateMany({ 'participants.userId': id }, { $pull: { participants: { userId: id } } }),
    col('broadcast_messages').deleteMany({ targetUserId: id }),
    user.emailLower ? col('password_resets').deleteMany({ emailLower: user.emailLower }) : Promise.resolve(),
  ]);
  await col('users').deleteOne({ id });
  await bumpSync(db, friends, 'friends');
  await bumpSync(db, friends, 'inbox');
}
