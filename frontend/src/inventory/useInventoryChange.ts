import { useMutation, useQueryClient } from '@tanstack/react-query'
import { App } from 'antd'
import { useState } from 'react'
import { toApiError } from '../api/errors'

export const STALE_MESSAGE =
  'Someone else changed this part in the meantime. Close this dialog, reload and try again.'

/** What a change of a part, its stock, a supplier or a purchase request can show up in. */
const AFFECTED = ['parts', 'work-order-parts', 'suppliers', 'purchase-requests', 'recommendations']

/**
 * A change of the store: its parts, suppliers or purchase requests. Everything that shows them is refreshed. The error
 * is kept for the dialog or panel to show.
 */
export function useInventoryChange<T, R>(
  mutationFn: (variables: T) => Promise<R>,
  options: {
    success?: (saved: R) => string
    onDone?: (saved: R) => void
    /** Puts field errors next to their fields; returns what is left for the alert. */
    formatError?: (error: unknown) => string | null
    /** Shown when someone else changed it first; what is on the page is refreshed. */
    staleMessage?: string
  } = {},
) {
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  const [error, setError] = useState<string | null>(null)
  const refresh = () =>
    Promise.all(AFFECTED.map((key) => queryClient.invalidateQueries({ queryKey: [key] })))
  const mutation = useMutation({
    mutationFn,
    meta: { silent: true },
    onMutate: () => setError(null),
    onSuccess: async (saved) => {
      await refresh()
      if (options.success) {
        void message.success(options.success(saved))
      }
      options.onDone?.(saved)
    },
    onError: (e) => {
      const apiError = toApiError(e)
      setError(
        apiError.code === 'STALE_VERSION'
          ? (options.staleMessage ?? STALE_MESSAGE)
          : options.formatError
            ? options.formatError(e)
            : apiError.message,
      )
      if (apiError.code === 'STALE_VERSION') {
        void refresh()
      }
    },
  })
  return { ...mutation, error, clearError: () => setError(null) }
}
