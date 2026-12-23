import { handleCorsAndMethod } from '../lib/http.js';

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET'])) return;
  res.status(200).json({
    service: 'groove-v3-api',
    version: '4.2.0',
    database: 'MongoDB Atlas',
    endpoints: [
      'GET /api/health',
      'GET|PUT /api/version',
      'POST /api/auth/register',
      'POST /api/auth/login',
      'POST /api/auth/reset',
      'GET|POST /api/auth/oauth',
      'GET|PUT|DELETE /api/auth/me',
      'GET|PUT /api/sync/state',
      'GET|POST /api/history',
      'GET|POST /api/activity',
      'GET|POST|PUT /api/share/playlist',
      'GET|POST|PUT /api/jam',
      'POST /api/blend',
    ],
  });
}
