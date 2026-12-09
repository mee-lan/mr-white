import { fileURLToPath } from 'node:url';
import { defineConfig } from '@playwright/test';

function testPort(name: string, fallback: number) {
  const port = Number(process.env[name] ?? fallback);
  if (!Number.isInteger(port) || port < 1 || port > 65535) {
    throw new Error(`${name} must be a TCP port from 1 through 65535.`);
  }
  return port;
}

const backendPort = testPort('WHITEBOARD_E2E_BACKEND_PORT', 8085);
const backendURL = `http://127.0.0.1:${backendPort}`;
const useVite = process.env.WHITEBOARD_E2E_USE_VITE === '1';
const vitePort = useVite ? testPort('WHITEBOARD_E2E_VITE_PORT', 5173) : 5173;
const viteURL = `http://127.0.0.1:${vitePort}`;
const backend = {
  command: './backend/mvnw -f backend/pom.xml -q clean spring-boot:run',
  cwd: fileURLToPath(new URL('..', import.meta.url)),
  url: `${backendURL}/actuator/health`,
  timeout: 180_000,
  env: { SERVER_PORT: String(backendPort) },
};

export default defineConfig({
  testDir: './e2e',
  use: {
    baseURL: useVite ? viteURL : backendURL,
    channel: process.env.WHITEBOARD_E2E_BROWSER || undefined,
    screenshot: 'only-on-failure',
    viewport: { width: 1440, height: 900 },
  },
  webServer: useVite ? [backend, {
    command: `npm run dev -- --host 127.0.0.1 --port ${vitePort} --strictPort`,
    url: viteURL,
    env: { WHITEBOARD_API_URL: backendURL },
  }] : backend,
});
