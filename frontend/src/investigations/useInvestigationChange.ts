import { useMutation, useQueryClient } from '@tanstack/react-query'
import { App } from 'antd'
import { useState } from 'react'
import { toApiError } from '../api/errors'
import { Permission } from '../auth/permissions'
import { useAuth, usePermissionCheck } from '../auth/useAuth'
import type { Investigation } from './investigationsApi'

export const STALE_MESSAGE =
  'Someone else changed this investigation in the meantime. Close this dialog, reload and try again.'

/**
 * A change of an investigation or one of its actions. The investigation is read again, and so are the lists and the
 * failure reports, whose status depends on it. The error is kept for the dialog or card to show.
 */
export function useInvestigationChange<T, R>(
  investigationId: string,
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
        queryClient.invalidateQueries({ queryKey: ['investigations'] }),
        queryClient.invalidateQueries({ queryKey: ['investigations', investigationId] }),
        queryClient.invalidateQueries({ queryKey: ['failures'] }),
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

/**
 * What the logged-in user may do on an investigation, following the backend's rules (US-10.2, US-10.4). The UI only
 * hides what would be refused; the backend still checks every request.
 *
 * - `manage`: assign, reopen, cancel, verify actions: maintenance managers (`FAILURE_INVESTIGATE`).
 * - `work`: findings, 5 Whys, planning actions and completing: the investigator or a manager, while it is open.
 */
export function useInvestigationAbilities(investigation: Investigation) {
  const { user } = useAuth()
  const has = usePermissionCheck()
  const manager = has(Permission.FAILURE_INVESTIGATE)
  const isInvestigator = user !== null && investigation.investigator?.id === user.id
  const active = investigation.status === 'OPEN' || investigation.status === 'IN_PROGRESS'
  return {
    manage: manager,
    work: active && (isInvestigator || manager),
    active,
    userId: user?.id ?? null,
  }
}
