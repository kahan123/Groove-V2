// COPIED from backend/lib/mailer.js by backend/scripts/sync-services.mjs. Edit the original.
import nodemailer from 'nodemailer';

/**
 * Outgoing email over plain SMTP, so any normal mailbox works (Gmail, Outlook, Zoho, your own
 * domain's mail server) with no extra email service account.
 *
 * Environment:
 *   SMTP_USER    Mailbox to send from, e.g. groove.music.app@gmail.com
 *   SMTP_PASS    Its password. For Gmail this must be an App Password
 *                (Google Account > Security > 2-Step Verification > App passwords), not the normal password.
 *   SMTP_HOST    Defaults to smtp.gmail.com
 *   SMTP_PORT    Defaults to 465 (SSL). Use 587 for STARTTLS servers.
 *   EMAIL_FROM   Optional display sender, e.g. "Groove Music <groove.music.app@gmail.com>".
 *                Defaults to "Groove Music <SMTP_USER>".
 */

let cachedTransport = null;

export function isMailConfigured() {
  return Boolean(process.env.SMTP_USER && process.env.SMTP_PASS);
}

function transport() {
  if (cachedTransport) return cachedTransport;
  const port = Number(process.env.SMTP_PORT || 465);
  cachedTransport = nodemailer.createTransport({
    host: process.env.SMTP_HOST || 'smtp.gmail.com',
    port,
    secure: port === 465,
    requireTLS: port !== 465,
    auth: {
      user: process.env.SMTP_USER,
      pass: process.env.SMTP_PASS,
    },
    // Serverless functions are short-lived: fail fast instead of hanging the request.
    connectionTimeout: 10_000,
    greetingTimeout: 10_000,
    socketTimeout: 15_000,
  });
  return cachedTransport;
}

function fromAddress() {
  return process.env.EMAIL_FROM || `Groove Music <${process.env.SMTP_USER}>`;
}

/** Sends one email. Returns { sent, reason } and never throws. */
export async function sendMail({ to, subject, text, html }) {
  if (!isMailConfigured()) return { sent: false, reason: 'not_configured' };
  try {
    await transport().sendMail({ from: fromAddress(), to, subject, text, html });
    return { sent: true, reason: 'sent' };
  } catch (err) {
    // Logged for the Vercel function logs; the caller still answers generically.
    console.error('[mailer] send failed:', err?.code || '', err?.message || err);
    return { sent: false, reason: err?.code || 'send_failed' };
  }
}

function escapeHtml(value) {
  return String(value).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

/** The "Confirm your email" message: the password email with its own words. */
export function confirmEmailMessage(code) {
  const m = passwordResetEmail(code);
  const words = (s) =>
    s
      .replace('Your Groove password reset code is:', 'Your Groove code is:')
      .replace('Reset your password', 'Confirm your email')
      .replace('within 15 minutes to choose a new password', 'within 15 minutes to confirm this address is yours')
      .replace('Enter this code in the Groove app to choose a new password.', 'Enter this code in the Groove app to confirm this address is yours.')
      .replace(/If you didn't ask to reset your password, you can ignore this email[;.] ?[Yy]our account is unchanged\./, "If you didn't ask for this, you can ignore this email.");
  return { subject: 'Confirm your email for Groove', text: words(m.text), html: words(m.html) };
}

/** The password reset email: plain text plus a simple HTML version that reads well in any mail app. */
export function passwordResetEmail(code) {
  const safeCode = escapeHtml(code);
  const text = [
    'Your Groove password reset code is:',
    '',
    `    ${code}`,
    '',
    'Enter it in the app within 15 minutes to choose a new password.',
    "If you didn't ask to reset your password, you can ignore this email; your account is unchanged.",
  ].join('\n');
  const html = `<!doctype html>
<html><body style="margin:0;background:#12121a;font-family:-apple-system,Segoe UI,Roboto,Helvetica,Arial,sans-serif;color:#f5f1ea">
  <table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="padding:32px 16px">
    <tr><td align="center">
      <table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="max-width:440px;background:#1c1c26;border-radius:20px;padding:32px">
        <tr><td style="font-size:12px;letter-spacing:3px;color:#ef7a52;font-weight:700">GROOVE</td></tr>
        <tr><td style="padding-top:16px;font-size:22px;font-weight:700">Reset your password</td></tr>
        <tr><td style="padding-top:12px;font-size:15px;line-height:22px;color:#c9c3b8">Enter this code in the Groove app to choose a new password. It works for 15 minutes.</td></tr>
        <tr><td align="center" style="padding:24px 0">
          <div style="display:inline-block;background:#0e0e14;border-radius:14px;padding:14px 22px;font-family:Consolas,Menlo,monospace;font-size:30px;letter-spacing:8px;font-weight:700;color:#ffffff">${safeCode}</div>
        </td></tr>
        <tr><td style="font-size:13px;line-height:20px;color:#8f897f">If you didn't ask to reset your password, you can ignore this email. Your account is unchanged.</td></tr>
      </table>
    </td></tr>
  </table>
</body></html>`;
  return { subject: 'Your Groove password reset code', text, html };
}
