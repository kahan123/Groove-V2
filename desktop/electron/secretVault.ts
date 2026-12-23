const PREFIX = 'enc:v1:';

export interface SecretCipher {
  isAvailable: () => boolean;
  encrypt: (plain: string) => string;
  decrypt: (encoded: string) => string;
}

function getSafeStorage(): {
  isEncryptionAvailable?: () => boolean;
  encryptString?: (s: string) => Buffer;
  decryptString?: (b: Buffer) => string;
} | null {
  try {
    // eslint-disable-next-line @typescript-eslint/no-var-requires
    const mod = require('electron');
    return mod && typeof mod === 'object' ? mod.safeStorage ?? null : null;
  } catch {
    return null;
  }
}

const defaultElectronCipher: SecretCipher = {
  isAvailable: () => {
    try {
      return Boolean(getSafeStorage()?.isEncryptionAvailable?.());
    } catch {
      return false;
    }
  },
  encrypt: (plain: string) => getSafeStorage()!.encryptString!(plain).toString('base64'),
  decrypt: (encoded: string) => getSafeStorage()!.decryptString!(Buffer.from(encoded, 'base64')),
};

export function protectSecret(value: string | null | undefined, cipher: SecretCipher = defaultElectronCipher): string | null | undefined {
  if (!value) return value;
  if (value.startsWith(PREFIX)) return value;
  if (!cipher.isAvailable()) return value;
  try {
    return `${PREFIX}${cipher.encrypt(value)}`;
  } catch {
    return value;
  }
}

export function revealSecret(value: string | null | undefined, cipher: SecretCipher = defaultElectronCipher): string | null {
  if (!value) return value ?? null;
  if (!value.startsWith(PREFIX)) return value;
  if (!cipher.isAvailable()) return null;
  try {
    return cipher.decrypt(value.slice(PREFIX.length));
  } catch {
    return null;
  }
}

export function encryptVaultSecretsForDisk<T extends {
  account?: { token?: string | null };
  savedAccounts?: Array<{ token?: string | null }>;
  accounts?: {
    spotify?: { accessToken?: string; refreshToken?: string | null } | null;
    youtube?: { cookie?: string | null; accessToken?: string | null; refreshToken?: string | null } | null;
  };
}>(state: T, cipher: SecretCipher = defaultElectronCipher): T {
  const clone: any = structuredClone(state);
  if (clone.account?.token) {
    clone.account.token = protectSecret(clone.account.token, cipher);
  }
  if (Array.isArray(clone.savedAccounts)) {
    clone.savedAccounts = clone.savedAccounts.map((acc: any) =>
      acc && typeof acc === 'object'
        ? { ...acc, token: protectSecret(acc.token, cipher) }
        : acc
    );
  }
  if (clone.accounts?.spotify) {
    clone.accounts.spotify.accessToken = protectSecret(clone.accounts.spotify.accessToken, cipher);
    clone.accounts.spotify.refreshToken = protectSecret(clone.accounts.spotify.refreshToken, cipher);
  }
  if (clone.accounts?.youtube) {
    clone.accounts.youtube.cookie = protectSecret(clone.accounts.youtube.cookie, cipher);
    clone.accounts.youtube.accessToken = protectSecret(clone.accounts.youtube.accessToken, cipher);
    clone.accounts.youtube.refreshToken = protectSecret(clone.accounts.youtube.refreshToken, cipher);
  }
  return clone as T;
}

export function decryptVaultSecretsFromDisk<T extends {
  account?: { token?: string | null };
  savedAccounts?: Array<{ token?: string | null }>;
  accounts?: {
    spotify?: { accessToken?: string; refreshToken?: string | null } | null;
    youtube?: { cookie?: string | null; accessToken?: string | null; refreshToken?: string | null } | null;
  };
}>(state: T, cipher: SecretCipher = defaultElectronCipher): T {
  if (state.account?.token) {
    state.account.token = revealSecret(state.account.token, cipher);
  }
  if (Array.isArray(state.savedAccounts)) {
    state.savedAccounts = state.savedAccounts.map((acc: any) =>
      acc && typeof acc === 'object'
        ? { ...acc, token: revealSecret(acc.token, cipher) }
        : acc
    );
  }
  if (state.accounts?.spotify) {
    state.accounts.spotify.accessToken = revealSecret(state.accounts.spotify.accessToken, cipher) || '';
    state.accounts.spotify.refreshToken = revealSecret(state.accounts.spotify.refreshToken, cipher);
    if (!state.accounts.spotify.accessToken && !state.accounts.spotify.refreshToken) {
      state.accounts.spotify = null;
    }
  }
  if (state.accounts?.youtube) {
    state.accounts.youtube.cookie = revealSecret(state.accounts.youtube.cookie, cipher);
    state.accounts.youtube.accessToken = revealSecret(state.accounts.youtube.accessToken, cipher);
    state.accounts.youtube.refreshToken = revealSecret(state.accounts.youtube.refreshToken, cipher);
    if (!state.accounts.youtube.cookie && !state.accounts.youtube.accessToken) {
      state.accounts.youtube = null;
    }
  }
  return state;
}
