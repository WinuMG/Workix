import { defineConfig, devices } from '@playwright/test'
import { baseUrl } from './e2e/environment.ts'

// Browser smoke tests against a running Workix, for example staging after a deployment (US-01.2). See e2e/README.md.
export default defineConfig({
  testDir: './e2e',
  // They share one user, and the server under test may be small.
  workers: 1,
  retries: process.env.CI ? 1 : 0,
  forbidOnly: Boolean(process.env.CI),
  timeout: 60_000,
  expect: { timeout: 15_000 },
  reporter: process.env.CI
    ? [['list'], ['github'], ['html', { open: 'never' }]]
    : [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: baseUrl,
    // Only a local stack has a self-signed certificate. Everywhere else a bad one must fail the tests.
    ignoreHTTPSErrors: new URL(baseUrl).hostname === 'localhost',
    screenshot: 'only-on-failure',
    // No traces or videos: they would record the password.
    trace: 'off',
  },
  projects: [
    { name: 'account', testMatch: /account\.setup\.ts/ },
    {
      name: 'desktop',
      use: { ...devices['Desktop Chrome'] },
      dependencies: ['account'],
    },
    {
      name: 'phone',
      use: { ...devices['Pixel 7'] },
      dependencies: ['account'],
    },
  ],
})
