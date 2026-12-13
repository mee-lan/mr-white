import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

export default defineConfig({
  plugins: [react()],
  build: { assetsInlineLimit: 0 },
  server: {
    proxy: {
      '/auth': process.env.WHITEBOARD_API_URL || 'http://127.0.0.1:8080',
      '/boards': { target: process.env.WHITEBOARD_API_URL || 'http://127.0.0.1:8080', ws: true },
    },
  },
});
