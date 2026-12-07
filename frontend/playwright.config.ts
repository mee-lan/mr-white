import { fileURLToPath } from 'node:url';
import { defineConfig } from '@playwright/test';

const backendURL = 'http://127.0.0.1:8085';
const viteURL = 'http://127.0.0.1:5173';
const useVite = process.env.WHITEBOARD_E2E_USE_VITE === '1';
const backend = {
  command: './backend/mvnw -f backend/pom.xml -q clean spring-boot:run',
  cwd: fileURLToPath(new URL('..', import.meta.url)),
  url: `${backendURL}/actuator/health`,
  timeout: 90_000,
  env: { SERVER_PORT: '8085' },
};

export default defineConfig({
  testDir: './e2e',
  use: {
    baseURL: useVite ? viteURL : backendURL,
    channel: process.env.WHITEBOARD_E2E_BROWSER || undefined,
    viewport: { width: 1440, height: 900 },
  },
  webServer: useVite ? [backend, {
    command: 'npm run dev -- --host 127.0.0.1 --port 5173 --strictPort',
    url: viteURL,
    env: { WHITEBOARD_API_URL: backendURL },
  }] : backend,
});
