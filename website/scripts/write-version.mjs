// Writes public/version.json (what /api/version answers on the static site) from src/release.json.
import fs from 'node:fs';
const r = JSON.parse(fs.readFileSync(new URL('../src/release.json', import.meta.url), 'utf8'));
const out = {
  platform: 'android',
  latestVersionCode: r.versionCode,
  latestVersionName: r.version,
  minVersionCode: r.versionCode,
  minSupportedVersionCode: r.versionCode,
  websiteUrl: r.websiteUrl || '/',
  directApkUrl: r.android.url,
  releaseNotes: r.notes,
  mandatory: true,
};
fs.writeFileSync(new URL('../public/version.json', import.meta.url), JSON.stringify(out, null, 2) + '\n');
console.log('public/version.json →', r.version);
