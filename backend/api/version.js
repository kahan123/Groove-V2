import { getDb } from '../lib/db.js';
import { isTokenVersionValid, verifyAuthToken } from '../lib/auth.js';
import {
  detectClientPlatform,
  enforceMinClientVersion,
  fetchActiveBroadcastMessages,
  handleCorsAndMethod,
  isAdminUser,
  readDeviceId,
  readJsonBody,
} from '../lib/http.js';

const ANDROID_LATEST_NAME = process.env.LATEST_VERSION_NAME || '5.0.2';
const ANDROID_APK_URL =
  process.env.ANDROID_APK_URL ||
  `https://groove-studio-app.vercel.app/downloads/Groove-v${ANDROID_LATEST_NAME}-release.apk`;
const ANDROID_WEBSITE_URL = 'https://groove-studio-app.vercel.app/#download';
const DEFAULT_RELEASE_NOTES =
  'New Groove servers, streaming Groove AI replies, Hooks with music videos, lyric clips, Community, smoother loading, and a guided tour.';

const DEFAULT_ANDROID_RELEASE = {
  platform: 'android',
  latestVersionCode: Number(process.env.LATEST_VERSION_CODE || 19),
  latestVersionName: ANDROID_LATEST_NAME,
  websiteUrl: ANDROID_WEBSITE_URL,
  directApkUrl: ANDROID_APK_URL,
  directInstallerUrl: ANDROID_APK_URL,
  releaseNotes: process.env.RELEASE_NOTES || DEFAULT_RELEASE_NOTES,
  mandatory: process.env.FORCE_UPDATE !== 'false',
  minSupportedVersionCode: Number(process.env.MIN_SUPPORTED_VERSION_CODE ?? 19),
};

const WINDOWS_LATEST_NAME = process.env.LATEST_WINDOWS_VERSION_NAME || '5.0.2';
const WINDOWS_SETUP_URL = `https://groove-studio-app.vercel.app/downloads/Groove-Setup-v${WINDOWS_LATEST_NAME}.exe`;

const DEFAULT_WINDOWS_RELEASE = {
  platform: 'windows',
  latestVersionCode: Number(process.env.LATEST_WINDOWS_VERSION_CODE || 19),
  latestVersionName: WINDOWS_LATEST_NAME,
  websiteUrl: 'https://groove-studio-app.vercel.app/#download',
  directInstallerUrl:
    process.env.WINDOWS_INSTALLER_URL ||
    WINDOWS_SETUP_URL,
  directApkUrl:
    process.env.WINDOWS_INSTALLER_URL ||
    WINDOWS_SETUP_URL,
  portableUrl:
    process.env.WINDOWS_PORTABLE_URL ||
    WINDOWS_SETUP_URL,
  sha256:
    process.env.WINDOWS_INSTALLER_SHA256 ||
    '',
  releaseNotes: process.env.WINDOWS_RELEASE_NOTES || DEFAULT_RELEASE_NOTES,
  mandatory: process.env.FORCE_WINDOWS_UPDATE !== 'false',
  minSupportedVersionCode: Number(process.env.MIN_WINDOWS_SUPPORTED_VERSION_CODE ?? 19),
};

const ALLOWED_RELEASE_HOSTS = new Set([
  'groove-studio-app.vercel.app',
  'groove-core-api.vercel.app',
  'groove-music-studio.vercel.app',
  'groove-apk.vercel.app',
  'groove-v3-api.vercel.app',
  'github.com',
  'objects.githubusercontent.com',
  'release-assets.githubusercontent.com',
]);

function isTrustedReleaseUrl(raw) {
  if (typeof raw !== 'string' || !raw.trim() || /\s/.test(raw)) return false;
  try {
    const u = new URL(raw.trim());
    return u.protocol === 'https:' && ALLOWED_RELEASE_HOSTS.has(u.hostname.toLowerCase());
  } catch {
    return false;
  }
}

async function verifyAdminRequester(db, token) {
  if (!token) return false;
  const claims = verifyAuthToken(token);
  if (!claims?.sub) return false;
  const user = await db.collection('users').findOne(
    { id: claims.sub },
    { projection: { id: 1, email: 1, emailVerified: 1, banned: 1, tokenVersion: 1 } }
  );
  if (!user || user.banned || !isTokenVersionValid(user, claims)) return false;
  return isAdminUser(user);
}

export default async function handler(req, res) {
  if (handleCorsAndMethod(req, res, ['GET', 'PUT'])) return;
  const platform = detectClientPlatform(req);
  const defaults = platform === 'windows' ? DEFAULT_WINDOWS_RELEASE : DEFAULT_ANDROID_RELEASE;
  const docId = platform === 'windows' ? 'windows_latest' : 'android_latest';

  if (req.method === 'GET') {
    try {
      const db = await getDb();
      const releases = db.collection('app_releases');
      const authHeader = req.headers.authorization || '';
      const token = authHeader.startsWith('Bearer ') ? authHeader.slice(7).trim() : '';
      let authedUserId = null;
      if (token) {
        const claims = verifyAuthToken(token);
        if (claims?.sub) {
          const u = await db.collection('users').findOne(
            { id: claims.sub },
            { projection: { id: 1, tokenVersion: 1 } }
          );
          if (u && isTokenVersionValid(u, claims)) {
            authedUserId = u.id;
          }
        }
      }
      const devId = readDeviceId(req);
      const actorId = authedUserId || (devId ? `device:${devId}` : null);
      const [stored, activeMessages] = await Promise.all([
        releases.findOne({ _id: docId }),
        fetchActiveBroadcastMessages(db, { userId: authedUserId, actorId, platform }),
      ]);
      const storedCode = Number(stored?.latestVersionCode ?? 0);
      const payload =
        stored && Number.isFinite(storedCode) && storedCode >= defaults.latestVersionCode
          ? {
              ...defaults,
              latestVersionCode: storedCode,
              latestVersionName: String(stored.latestVersionName || defaults.latestVersionName),
              websiteUrl: stored.websiteUrl || defaults.websiteUrl,
              directApkUrl: stored.directInstallerUrl || stored.directApkUrl || defaults.directApkUrl,
              directInstallerUrl: stored.directInstallerUrl || stored.directApkUrl || defaults.directInstallerUrl,
              portableUrl: stored.portableUrl || defaults.portableUrl || null,
              sha256: stored.sha256 || defaults.sha256 || '',
              releaseNotes: String(stored.releaseNotes || ''),
              mandatory: typeof stored.mandatory === 'boolean' ? stored.mandatory : defaults.mandatory,
              minSupportedVersionCode: Number.isFinite(Number(stored.minSupportedVersionCode))
                ? Number(stored.minSupportedVersionCode)
                : defaults.minSupportedVersionCode,
              updatedAt: stored.updatedAt || Date.now(),
              messages: activeMessages,
              activeMessages,
            }
          : { ...defaults, updatedAt: Date.now(), messages: activeMessages, activeMessages };

      res.setHeader('Cache-Control', 'no-store, no-cache, must-revalidate, max-age=0');
      res.setHeader('CDN-Cache-Control', 'no-store');
      res.setHeader('Vercel-CDN-Cache-Control', 'no-store');
      return res.status(200).json(payload);
    } catch {
      res.setHeader('Cache-Control', 'no-store, no-cache, must-revalidate, max-age=0');
      res.setHeader('CDN-Cache-Control', 'no-store');
      res.setHeader('Vercel-CDN-Cache-Control', 'no-store');
      return res.status(200).json({ ...defaults, updatedAt: Date.now(), messages: [], activeMessages: [] });
    }
  }

  try {
    const db = await getDb();
    const releases = db.collection('app_releases');
    const authHeader = req.headers.authorization || '';
    const token = authHeader.startsWith('Bearer ') ? authHeader.slice(7).trim() : '';
    const okAdmin = await verifyAdminRequester(db, token);
    if (!okAdmin) {
      return res.status(403).json({ error: 'Forbidden. Admin credentials required.' });
    }

    const body = await readJsonBody(req);
    const targetPlatform = body.platform === 'windows' ? 'windows' : platform;
    const targetDefaults = targetPlatform === 'windows' ? DEFAULT_WINDOWS_RELEASE : DEFAULT_ANDROID_RELEASE;
    const targetDocId = targetPlatform === 'windows' ? 'windows_latest' : 'android_latest';

    const nextCode = Number(body.latestVersionCode ?? targetDefaults.latestVersionCode);
    if (!Number.isFinite(nextCode) || nextCode < 1) {
      return res.status(400).json({ error: 'Invalid latestVersionCode.' });
    }
    const nextName = String(body.latestVersionName || targetDefaults.latestVersionName).trim();
    const defaultUrl =
      targetPlatform === 'windows'
        ? targetDefaults.directInstallerUrl
        : `https://groove-studio-app.vercel.app/downloads/Groove-v${nextName}-release.apk`;
    const installerUrl = String(body.directInstallerUrl || body.directApkUrl || defaultUrl);
    const websiteUrl = String(body.websiteUrl || targetDefaults.websiteUrl);
    if (!isTrustedReleaseUrl(installerUrl) || !isTrustedReleaseUrl(websiteUrl)) {
      return res.status(400).json({ error: 'Release URLs must use HTTPS on an approved host.' });
    }
    if (body.portableUrl && !isTrustedReleaseUrl(body.portableUrl)) {
      return res.status(400).json({ error: 'Portable release URL must use HTTPS on an approved host.' });
    }

    const minSupported = Number(body.minSupportedVersionCode ?? 0);
    const doc = {
      _id: targetDocId,
      platform: targetPlatform,
      latestVersionCode: nextCode,
      latestVersionName: nextName,
      websiteUrl,
      directApkUrl: installerUrl,
      directInstallerUrl: installerUrl,
      portableUrl: typeof body.portableUrl === 'string' && isTrustedReleaseUrl(body.portableUrl) ? body.portableUrl.trim() : null,
      sha256: typeof body.sha256 === 'string' && /^[a-f0-9]{64}$/i.test(body.sha256.trim()) ? body.sha256.trim().toLowerCase() : '',
      releaseNotes: String(body.releaseNotes || '').slice(0, 500),
      mandatory: typeof body.mandatory === 'boolean' ? body.mandatory : targetDefaults.mandatory,
      minSupportedVersionCode: Number.isFinite(minSupported) && minSupported >= 0 ? minSupported : 0,
      updatedAt: Date.now(),
    };

    await releases.updateOne({ _id: targetDocId }, { $set: doc }, { upsert: true });
    return res.status(200).json(doc);
  } catch (err) {
    const status = err?.status === 400 ? 400 : 500;
    return res.status(status).json({ error: status === 400 ? err.message : 'Release update failed.' });
  }
}
