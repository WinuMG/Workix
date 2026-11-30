import { useMutation, useQueryClient } from '@tanstack/react-query'
import { App } from 'antd'
import { useState } from 'react'
import { toApiError } from '../api/errors'
import type { WorkOrder } from './workOrdersApi'

export const STALE_MESSAGE =
  'Someone else changed this work order in the meantime. Reload the page and try again.'

/**
 * A change of a work order that answers with the whole order: the answer replaces the cached order (so the next change
 * carries the new version) and the lists are refreshed. The error is kept for the dialog or page to show.
 */
export function useWorkOrderChange<T>(
  mutationFn: (variables: T) => Promise<WorkOrder>,
  options: { success?: (saved: WorkOrder) => string; onDone?: (saved: WorkOrder) => void } = {},
) {
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  const [error, setError] = useState<string | null>(null)
  const mutation = useMutation({
    mutationFn,
    meta: { silent: true },
    onMutate: () => setError(null),
    onSuccess: async (saved) => {
      queryClient.setQueryData(['work-orders', saved.id], saved)
      await queryClient.invalidateQueries({
        queryKey: ['work-orders'],
        predicate: (query) => query.queryKey[1] !== saved.id,
      })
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
