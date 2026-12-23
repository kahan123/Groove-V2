import crypto from 'node:crypto';
import { getDb } from '../../lib/db.js';
import { currentUser, getJwtSecret, hashPassword } from '../../lib/auth.js';
import { enforceMinClientVersion, handleCorsAndMethod, readJsonBody } from '../../lib/http.js';
import { checkRateLimit } from '../../lib/rateLimit.js';
import { confirmEmailMessage, isMailConfigured, passwordResetEmail, sendMail } from '../../lib/mailer.js';

const RESET_TTL_MS = 15 * 60 * 1000;
const MAX_ATTEMPTS = 5;

function hashResetCode(emailLower, code) {
  return crypto
    .createHmac('sha256', getJwtSecret())
    .update(`${emailLower}:${String(code).trim()}`)
    .digest('hex');
}

async function sendResetEmail(email, code) {
  const message = passwordResetEmail(code);
  return sendMail({ to: email, ...message });
}

/** "Confirm your email" for someone who is signed in: a code to their own address, then the code back. */
async function confirmEmail(req, res, body, action) {
  const db = await getDb();
  const user = await currentUser(db, req, res);
  if (!user) return;
  if (user.emailVerified === true) return res.status(200).json({ verified: true });
  if (!user.email) return res.status(400).json({ error: 'This account has no email address.' });
  if (checkRateLimit(req, res, 'auth_verify', 6, 15 * 60 * 1000, user.id)) return;
  const users = db.collection('users');
  if (action === 'verify_request') {
    if (!isMailConfigured()) return res.status(503).json({ error: 'Groove can’t send email yet. Sign in with Google instead; that confirms your address.' });
    const code = String(crypto.randomInt(100000, 1000000));
    await users.updateOne({ id: user.id }, { $set: { emailCheck: { hash: hashResetCode(`verify:${user.emailLower}`, code), tries: 0, until: Date.now() + RESET_TTL_MS } } });
    const mail = await sendMail({ to: user.email, ...confirmEmailMessage(code) });
    if (!mail.sent) return res.status(503).json({ error: 'The email couldn’t be sent just now. Try again in a few minutes.' });
    return res.status(200).json({ sent: true });
  }
  // Counting the try first means many guesses at once can't slip past the limit.
  const before = await users.findOneAndUpdate(
    { id: user.id, 'emailCheck.tries': { $lt: MAX_ATTEMPTS }, 'emailCheck.until': { $gt: Date.now() } },
    { $inc: { 'emailCheck.tries': 1 } },
    { returnDocument: 'before', projection: { _id: 0, emailCheck: 1 } }
  );
  const given = Buffer.from(hashResetCode(`verify:${user.emailLower}`, body.code), 'hex');
  const wanted = Buffer.from(String(before?.emailCheck?.hash || ''), 'hex');
  if (!before || wanted.length !== given.length || !crypto.timingSafeEqual(wanted, given)) {
    return res.status(400).json({ error: before ? 'That code isn’t right.' : 'That code has run out. Ask for a new one.' });
  }
  await users.updateOne({ id: user.id }, { $set: { emailVerified: true, updatedAt: Date.now() }, $unset: { emailCheck: '' } });
  return res.status(200).json({ verified: true });
}

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['POST'])) return;
  if (enforceMinClientVersion(req, res)) return;
  if (checkRateLimit(req, res, 'auth_reset_ip', 8, 15 * 60 * 1000)) return;

  try {
    const body = await readJsonBody(req);
    const action = String(body.action || 'request').toLowerCase();
    if (action === 'verify_request' || action === 'verify_confirm') return await confirmEmail(req, res, body, action);
    const email = String(body.email || '').trim().toLowerCase();

    if (!email || !email.includes('@')) {
      return res.status(400).json({ error: 'Enter a valid email address.' });
    }
    if (checkRateLimit(req, res, 'auth_reset_email', 5, 15 * 60 * 1000, email)) return;

    const db = await getDb();
    const users = db.collection('users');
    const resets = db.collection('password_resets');

    if (action === 'request') {
      if (!isMailConfigured()) {
        return res.status(503).json({
          error: 'Password reset email is not configured on the server yet. Sign in with Google or contact support.',
        });
      }

      const user = await users.findOne({ emailLower: email }, { projection: { id: 1, email: 1 } });
      if (user) {
        const code = String(crypto.randomInt(100000, 1000000));
        const now = Date.now();
        await resets.updateOne(
          { emailLower: email },
          {
            $set: {
              emailLower: email,
              userId: user.id,
              codeHash: hashResetCode(email, code),
              attempts: 0,
              createdAt: now,
              expiresDate: new Date(now + RESET_TTL_MS),
            },
          },
          { upsert: true }
        );
        const mail = await sendResetEmail(email, code);
        if (!mail.sent) {
          await resets.deleteOne({ emailLower: email });
          return res.status(503).json({ error: 'The email couldn’t be sent just now. Try again in a few minutes, or sign in with Google.' });
        }
      }
      return res.status(200).json({
        sent: true,
        message: 'If an account matches that email, a 6-digit reset code was sent.',
      });
    }

    if (action === 'confirm') {
      const code = String(body.code || '').trim();
      const newPassword = String(body.newPassword || '');
      if (!/^\d{6}$/.test(code)) {
        return res.status(400).json({ error: 'Enter the 6-digit reset code from your email.' });
      }
      if (newPassword.length < 6 || newPassword.length > 128) {
        return res.status(400).json({ error: 'New password must be 6 to 128 characters.' });
      }

      // Atomic check-and-increment prevents concurrent brute-force races against MAX_ATTEMPTS
      const doc = await resets.findOneAndUpdate(
        {
          emailLower: email,
          attempts: { $lt: MAX_ATTEMPTS },
          expiresDate: { $gt: new Date() },
        },
        { $inc: { attempts: 1 } },
        { returnDocument: 'before' }
      );

      if (!doc) {
        const existing = await resets.findOne({ emailLower: email }, { projection: { attempts: 1 } });
        if (existing && Number(existing.attempts || 0) >= MAX_ATTEMPTS) {
          await resets.deleteOne({ emailLower: email });
          return res.status(429).json({ error: 'Too many invalid attempts. Request a new reset code.' });
        }
        return res.status(400).json({ error: 'Reset code is invalid or has expired.' });
      }

      const candidate = Buffer.from(hashResetCode(email, code), 'hex');
      const stored = Buffer.from(String(doc.codeHash || ''), 'hex');
      const match = stored.length === candidate.length && crypto.timingSafeEqual(candidate, stored);
      if (!match) {
        if (Number(doc.attempts || 0) + 1 >= MAX_ATTEMPTS) {
          await resets.deleteOne({ emailLower: email });
        }
        return res.status(400).json({ error: 'Incorrect reset code.' });
      }

      await users.updateOne(
        { id: doc.userId },
        {
          $set: {
            passwordHash: hashPassword(newPassword),
            emailVerified: true,
            updatedAt: Date.now(),
          },
          $inc: { tokenVersion: 1 },
        }
      );
      await resets.deleteOne({ emailLower: email });
      return res.status(200).json({ reset: true, message: 'Password updated. You can now sign in.' });
    }

    return res.status(400).json({ error: 'Unknown password reset action.' });
  } catch (err) {
    const status = err?.status === 400 ? 400 : 500;
    return res.status(status).json({ error: status === 400 ? err.message : 'Password reset failed.' });
  }
}
