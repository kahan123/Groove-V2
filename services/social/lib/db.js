// COPIED from backend/lib/db.js by backend/scripts/sync-services.mjs. Edit the original.
import { MongoClient } from 'mongodb';

const DB_NAME = process.env.MONGODB_DB_NAME || 'groove_music';

/** Collections that forget, and how old (days, by which field) a record without an expireAt may get. */
const EXPIRING = [
  ['user_activity_events', 'timestamp', 60],
  ['hook_signals', 'at', 180],
  ['ai_log', 'at', 90],
  ['ai_cache', 'createdAt', 60],
  ['notifications', 'createdAt', 120],
  ['snatches', 'at', 365],
  ['jam_rooms', 'updatedAt', 1],
  ['app_crashes', 'at', 30],
];

/** Records saved before expireAt existed. Runs on about one cold start in thirty. */
async function cleanOldRecords(db) {
  if (Math.random() > 0.033) return;
  await Promise.allSettled(EXPIRING.map(([name, field, days]) => db.collection(name).deleteMany({ expireAt: { $exists: false }, [field]: { $lt: Date.now() - days * 86_400_000 } })));
}

export async function getDb() {
  const uri = process.env.MONGODB_URI;
  if (!uri) {
    throw new Error('MONGODB_URI environment variable is not configured.');
  }

  if (!globalThis.__grooveMongoPromise) {
    const client = new MongoClient(uri, {
      maxPoolSize: 10,
      serverSelectionTimeoutMS: 8000,
      ignoreUndefined: true,
    });
    globalThis.__grooveMongoPromise = client.connect().catch((err) => {
      globalThis.__grooveMongoPromise = null;
      throw err;
    });
  }

  const client = await globalThis.__grooveMongoPromise;
  const db = client.db(DB_NAME);

  if (!globalThis.__grooveIndexesPromise) {
    globalThis.__grooveIndexesPromise = Promise.allSettled([
      db.collection('users').createIndex({ id: 1 }, { unique: true }),
      db.collection('users').createIndex({ emailLower: 1 }, { unique: true }),
      db.collection('users').createIndex({ usernameLower: 1 }),
      db.collection('users').createIndex({ spotifyId: 1 }, { unique: true, sparse: true }),
      db.collection('users').createIndex({ googleId: 1 }, { unique: true, sparse: true }),
      db.collection('cloud_vaults').createIndex({ userId: 1 }, { unique: true }),
      db.collection('play_history').createIndex({ userId: 1, playedAt: -1 }),
      db.collection('play_history').createIndex(
        { userId: 1, playSessionId: 1 },
        { unique: true, partialFilterExpression: { playSessionId: { $type: 'string' } } }
      ),
      db.collection('search_history').createIndex({ userId: 1, query: 1 }, { unique: true }),
      db.collection('search_history').createIndex({ userId: 1, searchedAt: -1 }),
      db.collection('user_activity_events').createIndex({ userId: 1, eventId: 1 }, { unique: true }),
      db.collection('user_activity_events').createIndex({ userId: 1, timestamp: -1 }),
      db.collection('user_activity_events').createIndex({ userId: 1, type: 1, timestamp: -1 }),
      db.collection('shared_playlists').createIndex({ shareCode: 1 }, { unique: true }),
      db.collection('jam_rooms').createIndex({ roomCode: 1 }, { unique: true }),
      db.collection('jam_rooms').createIndex({ updatedAt: 1 }),
      db.collection('password_resets').createIndex({ emailLower: 1 }, { unique: true }),
      db.collection('password_resets').createIndex({ expiresDate: 1 }, { expireAfterSeconds: 0 }),
      db.collection('broadcast_messages').createIndex({ active: 1, createdAt: -1 }),
      db.collection('broadcast_dismissals').createIndex({ userId: 1, messageId: 1 }, { unique: true }),
      // Records with an expireAt date are deleted by the database itself, so it never fills up.
      ...EXPIRING.map(([name]) => db.collection(name).createIndex({ expireAt: 1 }, { expireAfterSeconds: 0 })),
      cleanOldRecords(db),
    ]).catch(() => {
      globalThis.__grooveIndexesPromise = null;
    });
  }

  await globalThis.__grooveIndexesPromise;
  return db;
}
