import '@testing-library/jest-dom/vitest'
import { cleanup, configure } from '@testing-library/react'
import { afterEach, beforeEach, vi } from 'vitest'
import { resetSessionForTests } from '../auth/session'
import { notificationsApi } from '../notifications/notificationsApi'

// jsdom has no layout engine; Ant Design needs these browser APIs to exist.
Object.defineProperty(window, 'matchMedia', {
  writable: true,
  value: (query: string) => ({
    matches: false,
    media: query,
    onchange: null,
    addListener: vi.fn(),
    removeListener: vi.fn(),
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
    dispatchEvent: vi.fn(),
  }),
})

// findBy* and waitFor give up after 1 second by default. Full pages (tables, forms, several queries) can take longer
// when the whole suite runs in parallel, so they get 5 seconds; a test that really fails still fails.
configure({ asyncUtilTimeout: 5000 })

window.ResizeObserver ??= class {
  observe() {}
  unobserve() {}
  disconnect() {}
}

beforeEach(() => {
  resetSessionForTests()
  // The bell is on every page and asks at once; tests about notifications override this.
  vi.spyOn(notificationsApi, 'unreadCount').mockResolvedValue(0)
})

afterEach(() => {
  cleanup()
  vi.useRealTimers()
})
