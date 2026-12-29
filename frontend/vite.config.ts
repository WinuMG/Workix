import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    // The browser talks to the same origin; Vite forwards API calls to the backend. This keeps the
    // refresh-token cookie first-party and avoids CORS in development.
    // Set WORKIX_API_URL if the backend runs elsewhere (for example http://localhost:8081).
    proxy: {
      '/api': process.env.WORKIX_API_URL ?? 'http://localhost:8080',
    },
  },
  test: {
    // The browser tests in e2e/ run with Playwright.
    include: ['src/**/*.test.{ts,tsx}'],
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    css: false,
    restoreMocks: true,
    // Typing into Ant Design forms in jsdom is slow when every test file runs at once.
    testTimeout: 20_000,
  },
})
