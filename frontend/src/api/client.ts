import axios, { type AxiosError, type InternalAxiosRequestConfig } from 'axios'
import { toApiError } from './errors'

declare module 'axios' {
  interface AxiosRequestConfig {
    /** Do not attach the access token and do not try to refresh on 401 (used by the auth endpoints). */
    skipAuth?: boolean
  }
}

/** What the HTTP client needs from the session (set by `auth/session.ts`, which owns the tokens). */
export interface AuthHandlers {
  getAccessToken: () => string | null
  /** Gets a new access token; resolves to false when the session has ended. */
  refresh: () => Promise<boolean>
}

let authHandlers: AuthHandlers | null = null

export function setAuthHandlers(handlers: AuthHandlers | null): void {
  authHandlers = handlers
}

/**
 * Axios instance for the Workix API (`/api/v1`, proxied to the backend in development).
 * - Adds `Authorization: Bearer <access token>` to every request.
 * - On 401, renews the access token once and repeats the request; if that fails the session ends and the
 *   app shows the login page.
 * - Rejects with an {@link ApiError} carrying the backend's message and error code.
 */
export const apiClient = axios.create({
  baseURL: '/api/v1',
  withCredentials: true,
  headers: { Accept: 'application/json' },
})

/** A request for a file gets its error as a file too: this reads the Problem Details inside it. */
async function readBlobProblem(error: AxiosError): Promise<void> {
  const response = error.response
  if (response?.data instanceof Blob) {
    try {
      response.data = JSON.parse(await response.data.text())
    } catch {
      // Not from our API, for example a proxy's error page; toApiError handles it.
    }
  }
}

type RetriableConfig = InternalAxiosRequestConfig & { retriedAfterRefresh?: boolean }

apiClient.interceptors.request.use((config) => {
  const token = config.skipAuth ? null : authHandlers?.getAccessToken()
  if (token) {
    config.headers.set('Authorization', `Bearer ${token}`)
  }
  return config
})

apiClient.interceptors.response.use(undefined, async (error: AxiosError) => {
  const config = error.config as RetriableConfig | undefined
  if (
    error.response?.status === 401 &&
    config &&
    !config.skipAuth &&
    !config.retriedAfterRefresh &&
    authHandlers
  ) {
    config.retriedAfterRefresh = true
    if (await authHandlers.refresh()) {
      return apiClient.request(config)
    }
  }
  await readBlobProblem(error)
  throw toApiError(error)
})
