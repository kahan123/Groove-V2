import { getDb } from '../lib/db.js';
import { handleCorsAndMethod } from '../lib/http.js';

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET'])) return;
  try {
    const db = await getDb();
    await db.command({ ping: 1 });
    res.status(200).json({
      ok: true,
      service: 'groove-v3-api',
      dbConnected: true,
      database: db.databaseName,
      timestamp: Date.now(),
    });
  } catch (err) {
    res.status(500).json({
      ok: false,
      service: 'groove-v3-api',
      dbConnected: false,
      error: err?.message || 'Database health check failed',
    });
  }
}
