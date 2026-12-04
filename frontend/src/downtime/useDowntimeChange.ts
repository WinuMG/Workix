import { useMutation, useQueryClient } from '@tanstack/react-query'
import { App } from 'antd'
import { useState } from 'react'
import { toApiError } from '../api/errors'

export const STALE_MESSAGE =
  'Someone else changed this downtime event in the meantime. Close this dialog, reload and try again.'

/**
 * A change of downtime: the downtime lists are refreshed, and so is equipment (its status follows open downtime).
 * The error is kept for the dialog to show.
 */
export function useDowntimeChange<T, R>(
  mutationFn: (variables: T) => Promise<R>,
  options: { success?: (saved: R) => string; onDone?: (saved: R) => void } = {},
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
        queryClient.invalidateQueries({ queryKey: ['downtime'] }),
        queryClient.invalidateQueries({ queryKey: ['equipment'] }),
      ])
      if (options.success) {
        void message.success(options.success(saved))
      }
      options.onDone?.(saved)
    },
    onError: (e) => {
      const apiError = toApiError(e)
      setError(apiError.code === 'STALE_VERSION' ? STALE_MESSAGE : apiError.message)
    },
  })
  return { ...mutation, error, clearError: () => setError(null) }
}
