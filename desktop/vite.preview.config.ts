import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

/** The real screens on sample data: `npx vite build -c vite.preview.config.ts`. */
export default defineConfig({
  root: 'preview',
  plugins: [react()],
  base: './',
  build: { outDir: '../preview-dist', emptyOutDir: true, assetsInlineLimit: 0, chunkSizeWarningLimit: 2000 },
});
