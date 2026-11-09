import { MutationCache, QueryCache, QueryClient } from '@tanstack/react-query'
import { ApiError } from '../api/errors'
import { showError } from './feedback'

declare module '@tanstack/react-query' {
  interface Register {
    queryMeta: { silent?: boolean }
    mutationMeta: { silent?: boolean }
  }
}

/** Retry only problems that may go away: network failures and server errors. Never 4xx. */
function shouldRetry(failureCount: number, error: unknown): boolean {
  if (error instanceof ApiError && error.status >= 400 && error.status < 500) {
    return false
  }
  return failureCount < 2
}

/**
 * Data fetching defaults. Failed requests show a notification with the backend's message, unless the
 * query or mutation sets `meta: { silent: true }` because the page shows the error itself (for example a
 * form showing field errors). A 401 is never shown: the user is sent to the login page instead.
 */
export function createQueryClient(): QueryClient {
  const notify = (error: unknown, silent: boolean | undefined) => {
    if (!silent && !(error instanceof ApiError && error.status === 401)) {
      showError(error)
    }
  }
  return new QueryClient({
    queryCache: new QueryCache({ onError: (error, query) => notify(error, query.meta?.silent) }),
    mutationCache: new MutationCache({
      onError: (error, _variables, _context, mutation) => notify(error, mutation.meta?.silent),
    }),
    defaultOptions: {
      queries: { retry: shouldRetry, staleTime: 30_000, refetchOnWindowFocus: false },
      mutations: { retry: false },
    },
  })
}
