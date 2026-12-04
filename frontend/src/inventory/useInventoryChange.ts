import { useMutation, useQueryClient } from '@tanstack/react-query'
import { App } from 'antd'
import { useState } from 'react'
import { toApiError } from '../api/errors'

export const STALE_MESSAGE =
  'Someone else changed this part in the meantime. Close this dialog, reload and try again.'

/**
 * A change of stock: the parts, their movements and the parts on work orders are refreshed, since each shows the
 * stock. The error is kept for the dialog or panel to show.
 */
export function useInventoryChange<T, R>(
  mutationFn: (variables: T) => Promise<R>,
  options: {
    success?: (saved: R) => string
    onDone?: (saved: R) => void
    /** Puts field errors next to their fields; returns what is left for the alert. */
    formatError?: (error: unknown) => string | null
  } = {},
) {
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  const [error, setError] = useState<string | null>(null)
  const mutation = useMutation({
    mutationFn,
    meta: { silent: true },
    onMutate: () => setError(null),
    onSuccess: async (saved) => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['parts'] }),
        queryClient.invalidateQueries({ queryKey: ['work-order-parts'] }),
      ])
      if (options.success) {
        void message.success(options.success(saved))
      }
      options.onDone?.(saved)
    },
    onError: (e) => {
      const apiError = toApiError(e)
      setError(
        apiError.code === 'STALE_VERSION'
          ? STALE_MESSAGE
          : options.formatError
            ? options.formatError(e)
            : apiError.message,
      )
    },
  })
  return { ...mutation, error, clearError: () => setError(null) }
}
