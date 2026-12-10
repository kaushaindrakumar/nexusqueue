import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  workers: 1,
  use: {
    baseURL: process.env.NEXUS_E2E_URL ?? 'http://localhost:8080',
    browserName: 'chromium',
    channel: process.env.NEXUS_BROWSER_CHANNEL || undefined,
    trace: 'retain-on-failure',
  },
})
