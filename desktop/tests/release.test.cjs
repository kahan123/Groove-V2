// One version number everywhere. If the server knew a newer version than the app says it is, the app would ask to update for ever.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { pathToFileURL } = require('node:url');
const root = path.join(__dirname, '..', '..');
const read = (f) => fs.readFileSync(path.join(root, f), 'utf8');
const one = (text, re) => text.match(re)?.[1];

test('release: Windows, Android, server and website carry the same version', async () => {
  const { RELEASE } = await import(pathToFileURL(path.join(root, 'backend/lib/release.js')).href);
  const gradle = read('app/build.gradle.kts');
  const cloud = read('desktop/electron/cloudService.ts');
  const site = JSON.parse(read('website/src/release.json'));
  assert.equal(JSON.parse(read('desktop/package.json')).version, RELEASE.name);
  assert.equal(one(cloud, /CLIENT_VERSION_NAME = '([\d.]+)-win'/), RELEASE.name);
  assert.equal(Number(one(cloud, /CLIENT_VERSION_CODE = '(\d+)'/)), RELEASE.code);
  assert.equal(one(gradle, /versionName = "([\d.]+)"/), RELEASE.name);
  assert.equal(Number(one(gradle, /versionCode = (\d+)/)), RELEASE.code);
  assert.equal(site.version, RELEASE.name);
  assert.equal(site.versionCode, RELEASE.code);
  assert.equal(site.oldest, RELEASE.oldest);
  assert.equal(site.windows.sha256, RELEASE.windows.sha256);
  assert.equal(site.android.sha256, RELEASE.android.sha256);
  assert.ok(RELEASE.oldest <= RELEASE.code, 'nobody can be asked for a version that does not exist');
  for (const p of ['android', 'windows']) {
    assert.match(RELEASE[p].sha256, /^[a-f0-9]{64}$/);
    assert.ok(RELEASE[p].url.includes(RELEASE.name));
  }
});
