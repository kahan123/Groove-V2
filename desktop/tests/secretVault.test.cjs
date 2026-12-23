const test = require('node:test');
const assert = require('node:assert/strict');
const {
  protectSecret,
  revealSecret,
  encryptVaultSecretsForDisk,
  decryptVaultSecretsFromDisk,
} = require('../dist-electron/secretVault.js');
const { EQ_PRESETS, matchHeadphoneCurve } = require('../dist-electron/headphoneCurves.js');

function makeMockCipher() {
  return {
    isAvailable: () => true,
    encrypt: (plain) => Buffer.from(`sealed:${plain}`, 'utf8').toString('base64'),
    decrypt: (encoded) => {
      const text = Buffer.from(encoded, 'base64').toString('utf8');
      if (!text.startsWith('sealed:')) throw new Error('corrupt');
      return text.slice('sealed:'.length);
    },
  };
}

test('protectSecret and revealSecret round-trip cleanly and avoid double-wrapping', () => {
  const cipher = makeMockCipher();
  const wrapped = protectSecret('my-refresh-token', cipher);
  assert.ok(wrapped.startsWith('enc:v1:'));
  assert.equal(protectSecret(wrapped, cipher), wrapped);
  assert.equal(revealSecret(wrapped, cipher), 'my-refresh-token');
  assert.equal(revealSecret('legacy-plain-token', cipher), 'legacy-plain-token');
});

test('revealSecret fails closed when encrypted secret cannot be decrypted', () => {
  const cipher = makeMockCipher();
  const unavailableCipher = { isAvailable: () => false, encrypt: () => '', decrypt: () => '' };
  assert.equal(revealSecret('enc:v1:YmFk', unavailableCipher), null);
  assert.equal(revealSecret('enc:v1:not-valid', cipher), null);
});

test('encryptVaultSecretsForDisk seals tokens without mutating caller object and decrypts cleanly', () => {
  const cipher = makeMockCipher();
  const vault = {
    account: { token: 'jwt-123', user: null, lastSyncedAt: 0, deviceId: 'win-test-1234567890' },
    accounts: {
      spotify: { accessToken: 'sp-acc', refreshToken: 'sp-ref', expiresAt: 9999999999999, displayName: 'Alex' },
      youtube: { cookie: 'SAPISID=abc', accessToken: 'yt-acc', refreshToken: 'yt-ref', expiresAt: 9999999999999 },
    },
  };

  const sealed = encryptVaultSecretsForDisk(vault, cipher);
  assert.equal(vault.account.token, 'jwt-123');
  assert.ok(sealed.account.token.startsWith('enc:v1:'));
  assert.ok(sealed.accounts.spotify.accessToken.startsWith('enc:v1:'));
  assert.ok(sealed.accounts.spotify.refreshToken.startsWith('enc:v1:'));
  assert.ok(sealed.accounts.youtube.cookie.startsWith('enc:v1:'));
  assert.ok(sealed.accounts.youtube.refreshToken.startsWith('enc:v1:'));

  const restored = decryptVaultSecretsFromDisk(structuredClone(sealed), cipher);
  assert.equal(restored.account.token, 'jwt-123');
  assert.equal(restored.accounts.spotify.accessToken, 'sp-acc');
  assert.equal(restored.accounts.spotify.refreshToken, 'sp-ref');
  assert.equal(restored.accounts.youtube.cookie, 'SAPISID=abc');
  assert.equal(restored.accounts.youtube.refreshToken, 'yt-ref');
});

test('headphone curves and presets stay valid and match common outputs', () => {
  assert.ok(EQ_PRESETS.length >= 5);
  for (const preset of EQ_PRESETS) {
    assert.equal(preset.bands.length, 10);
  }
  const curve = matchHeadphoneCurve('Sony WH-1000XM5');
  assert.ok(curve);
});
