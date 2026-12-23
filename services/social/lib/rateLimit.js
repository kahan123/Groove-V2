// COPIED from backend/lib/rateLimit.js by backend/scripts/sync-services.mjs. Edit the original.
import { bearerToken, verifyAuthToken } from './auth.js';

const buckets = new Map();
const MAX_BUCKETS = 2000;

export function getClientIp(req) {
  const vercelFwd = String(req.headers?.['x-vercel-forwarded-for'] || '').split(',')[0].trim();
  const realIp = String(req.headers?.['x-real-ip'] || '').trim();
  const fwd = String(req.headers?.['x-forwarded-for'] || '').split(',')[0].trim();
  return vercelFwd || realIp || fwd || req.socket?.remoteAddress || 'unknown';
}

function pruneBuckets(now) {
  if (buckets.size < MAX_BUCKETS) return;
  for (const [k, entry] of buckets.entries()) {
    if (entry.resetAt <= now) buckets.delete(k);
  }
  if (buckets.size >= MAX_BUCKETS) {
    const targetDelete = Math.floor(buckets.size * 0.25);
    let deleted = 0;
    for (const k of buckets.keys()) {
      buckets.delete(k);
      if (++deleted >= targetDelete) break;
    }
  }
}

/**
 * Who a limit counts: the signed-in listener, so four friends on one Wi-Fi don't share one
 * allowance. Signing in and resetting a password always count the network address.
 */
function limitKey(req, name) {
  if (!name.startsWith('auth_')) {
    const sub = verifyAuthToken(bearerToken(req))?.sub;
    if (sub) return `u-${sub}`;
  }
  return getClientIp(req);
}

/**
 * In-memory fixed-window rate limiter for Vercel Node functions.
 * Returns true if the request exceeded the quota and 429 was sent.
 */
export function checkRateLimit(req, res, name, maxRequests, windowMs, extraKey = '') {
  const now = Date.now();
  pruneBuckets(now);
  const key = `${name}:${limitKey(req, name)}:${extraKey}`.slice(0, 180);
  const existing = buckets.get(key);

  if (!existing || existing.resetAt <= now) {
    buckets.set(key, { count: 1, resetAt: now + windowMs });
    res.setHeader('X-RateLimit-Limit', String(maxRequests));
    res.setHeader('X-RateLimit-Remaining', String(Math.max(0, maxRequests - 1)));
    return false;
  }

  existing.count += 1;
  const remaining = Math.max(0, maxRequests - existing.count);
  res.setHeader('X-RateLimit-Limit', String(maxRequests));
  res.setHeader('X-RateLimit-Remaining', String(remaining));

  if (existing.count > maxRequests) {
    const retryAfterSec = Math.max(1, Math.ceil((existing.resetAt - now) / 1000));
    res.setHeader('Retry-After', String(retryAfterSec));
    res.status(429).json({
      error: `Too many requests. Please wait ${retryAfterSec}s and try again.`,
      retryAfterSeconds: retryAfterSec,
    });
    return true;
  }
  return false;
}

export function _resetRateLimits() {
  buckets.clear();
}
