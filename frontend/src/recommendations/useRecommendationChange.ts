import { useMutation, useQueryClient } from '@tanstack/react-query'
import { App } from 'antd'
import { useState } from 'react'
import { toApiError } from '../api/errors'
import type { Recommendation } from './recommendationsApi'

export const STALE_MESSAGE =
  'This recommendation changed in the meantime. Close this dialog, look at it again and decide then.'

/** What a decision can change besides the recommendation: accepting starts work orders and investigations. */
const AFFECTED = ['recommendations', 'work-orders', 'investigations', 'failures', 'audit-log']

/** Accepts or rejects a recommendation. The error is kept for the dialog to show. */
export function useRecommendationChange<T>(
  mutationFn: (variables: T) => Promise<Recommendation>,
  options: { success: (saved: Recommendation) => string; onDone: () => void },
) {
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  const [error, setError] = useState<string | null>(null)
  const refresh = (keys: string[]) =>
    Promise.all(keys.map((key) => queryClient.invalidateQueries({ queryKey: [key] })))
  const mutation = useMutation({
    mutationFn,
    meta: { silent: true },
    onMutate: () => setError(null),
    onSuccess: async (saved) => {
      await refresh(AFFECTED)
      void message.success(options.success(saved))
      options.onDone()
    },
    onError: async (e) => {
      const apiError = toApiError(e)
      setError(apiError.code === 'STALE_VERSION' ? STALE_MESSAGE : apiError.message)
      // Someone else decided it, or the problem is gone: show what is true now behind the dialog.
      if (apiError.code === 'STALE_VERSION' || apiError.code === 'PROBLEM_ALREADY_SOLVED') {
        await refresh(['recommendations'])
      }
    },
  })
  return { ...mutation, error, clearError: () => setError(null) }
}
