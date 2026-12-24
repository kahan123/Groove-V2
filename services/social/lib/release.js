// COPIED from backend/lib/release.js by backend/scripts/sync-services.mjs. Edit the original.
/*
 * The newest Groove, and the oldest one that may still be used. Written when a release goes out; the
 * tests in desktop/tests/release.test.cjs check that the apps, the website and this file agree.
 */
export const RELEASE = {
  code: 23,
  name: '6.3.0',
  /** Anything older asks its owner to update before going on. */
  oldest: 23,
  notes: 'Songs start sooner, pages you’ve seen open at once and also without internet, a new widget, Jam that keeps everyone on the same second, and a whole new look.',
  android: {
    url: 'https://groove-studio-app.vercel.app/downloads/Groove-v6.3.0-release.apk',
    sha256: 'fba38362b2f397d3235d96ba20a28124d2586a3cb323fced48ae0e22cb96b30d',
  },
  windows: {
    url: 'https://github.com/kahan123/Groove-V2/releases/download/v6.3.0/Groove-Setup-v6.3.0.exe',
    sha256: 'fe1c137006efa943ff5aeca5dce244a1397b476262da6141f57c1bff0046977d',
  },
};

/** A setting on the server only counts when it is about a newer version than this file. */
export const newerSetting = (code, value) => (Number(code) > RELEASE.code ? value : undefined);
