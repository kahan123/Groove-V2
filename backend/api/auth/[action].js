import login from '../../routes/auth/login.js';
import me from '../../routes/auth/me.js';
import oauth from '../../routes/auth/oauth.js';
import register from '../../routes/auth/register.js';
import reset from '../../routes/auth/reset.js';
import { handleCorsAndMethod } from '../../lib/http.js';

/**
 * One serverless function for every /api/auth/* endpoint (11/12 Vercel Hobby functions).
 * Routes: /api/auth/login, /me, /oauth, /register, /reset.
 */
const handlers = { login, me, oauth, register, reset };

export default async function handler(req, res) {
  const action = String(req.query?.action || '').toLowerCase();
  const route = Object.prototype.hasOwnProperty.call(handlers, action) ? handlers[action] : null;
  if (!route) {
    if (handleCorsAndMethod(req, res, ['GET', 'POST', 'PUT', 'DELETE'])) return;
    return res.status(404).json({ error: 'Unknown auth endpoint.' });
  }
  return route(req, res);
}
