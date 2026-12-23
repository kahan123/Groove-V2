import react from '@vitejs/plugin-react';
import path from 'node:path';
import { defineConfig } from 'vite';

/** The Water screens for the Android app: `npm run build:phone` writes them into its assets. */
export default defineConfig({
  root: 'phone',
  plugins: [
    react(),
    {
      name: 'phone-parts',
      enforce: 'pre',
      // Things the app does better than a page: playing parts of songs, and reading whole songs.
      resolveId(id, from) {
        if (from && !from.includes('phone') && /\/snippet$/.test(id)) return path.resolve(__dirname, 'phone/snippet.ts');
        if (from && /\/songMap$/.test(id)) return path.resolve(__dirname, 'phone/songMap.ts');
        return null;
      },
    },
  ],
  base: './',
  build: { outDir: '../../app/src/main/assets/water', emptyOutDir: true, target: 'chrome90', chunkSizeWarningLimit: 2000 },
});
