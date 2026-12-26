// Writes public/version.json (what /api/version answers on the static site) from src/release.json. This file can't
// know who's asking, so it only speaks up for versions that have to update; the server answers the others (backend/lib/release.js).
import fs from 'node:fs';
const r = JSON.parse(fs.readFileSync(new URL('../src/release.json', import.meta.url), 'utf8'));
const out = {
  platform: 'android',
  latestVersionCode: r.oldest,
  latestVersionName: r.version,
  minVersionCode: r.oldest,
  minSupportedVersionCode: r.oldest,
  websiteUrl: 'https://groove-studio-app.vercel.app/#download',
  directApkUrl: new URL(r.android.url, 'https://groove-studio-app.vercel.app').href,
  releaseNotes: r.notes,
  mandatory: true,
};
fs.writeFileSync(new URL('../public/version.json', import.meta.url), JSON.stringify(out, null, 2) + '\n');
console.log('public/version.json →', r.version);
