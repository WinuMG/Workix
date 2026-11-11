import { setAuthHandlers } from '../api/client'
import { toApiError } from '../api/errors'
import { authApi, type SessionUser, type TokenResponse } from './authApi'

export type SessionStatus = 'loading' | 'authenticated' | 'anonymous'

export interface SessionState {
  status: SessionStatus
  user: SessionUser | null
  /** Set when a session ended without the user logging out (shown on the login page). */
  endedReason: 'expired' | null
}

/** Renew the access token this long before it expires. */
const RENEW_BEFORE_EXPIRY_MS = 60_000
const MIN_RENEW_DELAY_MS = 5_000
/** Wait before retrying when another tab renewed the session at the same moment. */
const ROTATED_RETRY_DELAY_MS = 300

/*
 * The access token lives only in this module's memory: never in localStorage, sessionStorage or a cookie,
 * so injected scripts cannot read it from storage and it disappears when the tab closes. After a page reload
 * the session is restored with the refresh token, which the browser keeps in an HttpOnly cookie.
 */
let accessToken: string | null = null
let state: SessionState = { status: 'loading', user: null, endedReason: null }
let renewTimer: ReturnType<typeof setTimeout> | undefined
let refreshInFlight: Promise<boolean> | null = null
const listeners = new Set<() => void>()

function setState(next: SessionState): void {
  state = next
  listeners.forEach((listener) => listener())
}

function scheduleRenewal(expiresInSeconds: number): void {
  clearTimeout(renewTimer)
  const delay = Math.max(expiresInSeconds * 1000 - RENEW_BEFORE_EXPIRY_MS, MIN_RENEW_DELAY_MS)
  renewTimer = setTimeout(() => {
    void refresh()
  }, delay)
}

function startSession(tokens: TokenResponse): void {
  accessToken = tokens.accessToken
  scheduleRenewal(tokens.expiresIn)
  setState({ status: 'authenticated', user: tokens.user, endedReason: null })
}

function endSession(endedReason: SessionState['endedReason']): void {
  accessToken = null
  clearTimeout(renewTimer)
  setState({ status: 'anonymous', user: null, endedReason })
}

async function requestRefresh(): Promise<TokenResponse> {
  try {
    return await authApi.refresh()
  } catch (error) {
    // Another tab replaced the refresh token a moment ago; the browser now has the new cookie.
    if (toApiError(error).code === 'REFRESH_TOKEN_ROTATED') {
      await new Promise((resolve) => setTimeout(resolve, ROTATED_RETRY_DELAY_MS))
      return authApi.refresh()
    }
    throw error
  }
}

/**
 * Gets a new access token with the refresh cookie. Calls made while one is running share it, so the
 * refresh token is only used once. Resolves to false (and ends the session) when that is not possible.
 */
function refresh(): Promise<boolean> {
  refreshInFlight ??= (async () => {
    const wasAuthenticated = state.status === 'authenticated'
    try {
      startSession(await requestRefresh())
      return true
    } catch {
      endSession(wasAuthenticated ? 'expired' : null)
      return false
    } finally {
      refreshInFlight = null
    }
  })()
  return refreshInFlight
}

setAuthHandlers({ getAccessToken: () => accessToken, refresh })

export const session = {
  getState: (): SessionState => state,

  getAccessToken: (): string | null => accessToken,

  subscribe(listener: () => void): () => void {
    listeners.add(listener)
    return () => listeners.delete(listener)
  },

  /** @throws ApiError with the backend's message (wrong password, account locked, ...) */
  async login(email: string, password: string): Promise<void> {
    try {
      startSession(await authApi.login(email, password))
    } catch (error) {
      throw toApiError(error)
    }
  },

  async logout(): Promise<void> {
    try {
      await authApi.logout()
    } catch {
      // The local session ends anyway; the refresh token expires on the server.
    } finally {
      endSession(null)
    }
  },

  /** On app start: continue an existing session from the refresh cookie, if there is one. */
  restore(): Promise<boolean> {
    return refresh()
  },

  refresh,
}

/** Test helper: forget everything. */
export function resetSessionForTests(): void {
  accessToken = null
  clearTimeout(renewTimer)
  refreshInFlight = null
  state = { status: 'loading', user: null, endedReason: null }
  listeners.clear()
  setAuthHandlers({ getAccessToken: () => accessToken, refresh })
}
