import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

export default defineConfig({
  plugins: [react()],
  build: { assetsInlineLimit: 0 },
  server: {
    proxy: {
      '/boards': process.env.WHITEBOARD_API_URL || 'http://127.0.0.1:8080',
    },
  },
});
