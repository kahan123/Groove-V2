/*
 * Copies the settings the social service needs from the main API project (groove-v3-api) to
 * groove-social-api on Vercel, so you don't have to type them. Values are never printed.
 *
 *   node C:\GrooveV2\backend\scripts\copy-social-env.mjs
 *
 * Uses your own Vercel login (the same one `vercel deploy` uses). Settings saved on Vercel as
 * "Sensitive" can't be read back by anyone, so those are reported and skipped: add them by hand.
 */
import { spawnSync } from 'node:child_process';
import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const MAIN = path.resolve(here, '..'); // linked to groove-v3-api
const SOCIAL = path.resolve(here, '..', '..', 'services', 'social'); // linked to groove-social-api
const REQUIRED = ['MONGODB_URI', 'JWT_SECRET', 'ADMIN_EMAILS'];
const OPTIONAL = ['FIREBASE_SERVICE_ACCOUNT'];

/** Runs the Vercel CLI. Only fixed names and paths go on the command line; values go through stdin. */
function vercel(args, input) {
  const r = spawnSync('npx', ['vercel', ...args], { shell: true, encoding: 'utf8', input, stdio: [input === undefined ? 'inherit' : 'pipe', 'pipe', 'pipe'] });
  if (r.status !== 0) throw new Error((r.stderr || r.stdout || '').split('\n').filter(Boolean).slice(-3).join(' '));
  return r.stdout;
}

/** Reads KEY="value" lines from a pulled .env file. */
function parseEnv(text) {
  const out = {};
  for (const line of text.split(/\r?\n/)) {
    const m = /^([A-Z_][A-Z0-9_]*)=(.*)$/.exec(line);
    if (!m) continue;
    let v = m[2];
    if (v.startsWith('"') && v.endsWith('"')) v = v.slice(1, -1).replace(/\\n/g, '\n').replace(/\\"/g, '"').replace(/\\\\/g, '\\');
    out[m[1]] = v;
  }
  return out;
}

const tmp = path.join(os.tmpdir(), `groove-env-${crypto.randomUUID()}.env`);
let failed = false;
try {
  console.log('Reading the settings of groove-v3-api…');
  vercel(['env', 'pull', `"${tmp}"`, '--environment=production', '--yes', '--cwd', `"${MAIN}"`]);
  const env = parseEnv(fs.readFileSync(tmp, 'utf8'));
  for (const name of [...REQUIRED, ...OPTIONAL]) {
    const value = (env[name] || '').trim();
    if (!value) {
      if (REQUIRED.includes(name)) {
        failed = true;
        console.log(`✗ ${name}: ${name in env ? 'saved as Sensitive on Vercel, so it can’t be read back. Add it to groove-social-api by hand.' : 'not set on groove-v3-api.'}`);
      }
      continue;
    }
    vercel(['env', 'add', name, 'production', '--force', '--sensitive', '--yes', '--cwd', `"${SOCIAL}"`], value);
    console.log(`✓ Copied ${name} to groove-social-api`);
  }
} catch (err) {
  failed = true;
  console.log(`Couldn’t finish: ${err.message}`);
} finally {
  fs.rmSync(tmp, { force: true }); // the pulled file held all of the main API's settings
}
console.log(failed ? '\nSome settings still need adding (see above).' : '\nDone. Tell Claude to deploy.');
process.exit(failed ? 1 : 0);
