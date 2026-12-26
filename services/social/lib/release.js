// COPIED from backend/lib/release.js by backend/scripts/sync-services.mjs. Edit the original.
/*
 * The newest Groove, and the oldest one that may still be used. Written when a release goes out; the
 * tests in desktop/tests/release.test.cjs check that the apps, the website and this file agree.
 */
export const RELEASE = {
  code: 25,
  name: '6.4.1',
  /** Anything older asks its owner to update before going on. From here up to `code`, updating is a choice. */
  oldest: 25,
  notes: 'Bug fixes.',
  android: {
    url: 'https://groove-studio-app.vercel.app/downloads/Groove-v6.4.1-release.apk',
    sha256: 'acd969f771f4fa31fce8a26e9093f53bf5b624a4c049f2e14e6f5ebe34041148',
  },
  windows: {
    url: 'https://github.com/kahan123/Groove-V2/releases/download/v6.4.1/Groove-Setup-v6.4.1.exe',
    sha256: 'a238e1edf2ad0ea34daddbdb5f2c3efeb6f7674f6e4468e92cb5f29d097fe52f',
  },
};

/** A setting on the server only counts when it is about a newer version than this file. */
export const newerSetting = (code, value) => (Number(code) > RELEASE.code ? value : undefined);
