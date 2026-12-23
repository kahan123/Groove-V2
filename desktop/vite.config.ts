import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  base: './',
  build: {
    outDir: 'dist',
    emptyOutDir: true,
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (id.includes('@breezystack/lamejs')) return 'mp3_encoder';
          if (id.includes('node_modules/react') || id.includes('node_modules/scheduler')) return 'react_vendor';
          return undefined;
        },
      },
    },
  },
});
