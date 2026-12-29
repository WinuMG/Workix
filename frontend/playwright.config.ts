import { defineConfig, devices } from '@playwright/test'
import { baseUrl } from './e2e/environment.ts'

// Browser tests against a running Workix. See e2e/README.md.
//   npm run e2e         quick smoke tests, for example on staging after a deployment (US-01.2)
//   npm run e2e:flows   the five critical flows from beginning to end (US-15.2)
//   npm run e2e:a11y    every main screen for people with a disability and on tablets (US-15.3)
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
    actionTimeout: 15_000,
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
      testMatch: /smoke\.spec\.ts/,
      use: { ...devices['Desktop Chrome'] },
      dependencies: ['account'],
    },
    {
      name: 'phone',
      testMatch: /smoke\.spec\.ts/,
      use: { ...devices['Pixel 7'] },
      dependencies: ['account'],
    },
    {
      name: 'flows',
      testMatch: /flows\/.*\.spec\.ts/,
      // Several people work one after the other in each of them, and some steps wait for a job.
      timeout: 240_000,
    },
    { name: 'accessibility', testMatch: /accessibility\.spec\.ts/, timeout: 180_000 },
  ],
})
