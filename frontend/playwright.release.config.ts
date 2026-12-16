import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: './release',
  testMatch: 'release-image.test.ts',
  timeout: 90_000,
  outputDir: './test-results/release',
  use: {
    baseURL: process.env.WHITEBOARD_SMOKE_URL,
    screenshot: 'only-on-failure',
  },
});
