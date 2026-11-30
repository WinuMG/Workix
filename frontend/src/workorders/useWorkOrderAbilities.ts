import { Permission } from '../auth/permissions'
import { useAuth, usePermissionCheck } from '../auth/useAuth'
import type { WorkOrder } from './workOrdersApi'

/**
 * What the logged-in user may do on a work order, following the backend's rules (US-05.2, US-05.3). The UI only
 * hides what would be refused; the backend still checks every request.
 *
 * - `execute`: start, hold, resume, check off tasks and complete: the lead technician or a manager.
 * - `logOwnHours` and `writeNotes`: anyone on the order (lead or helper) or a manager.
 * - `logForOthers`: the lead or a manager records hours for anyone who is or was on the order.
 * - `close`: verify or reject completed work. `cancel`: cancel unfinished work.
 */
export function useWorkOrderAbilities(order: WorkOrder) {
  const { user } = useAuth()
  const has = usePermissionCheck()
  const manager = has(Permission.WORK_ORDER_MANAGE)
  const canExecute = has(Permission.WORK_ORDER_EXECUTE)
  const isLead = user !== null && order.leadTechnician?.id === user.id
  const onOrder = isLead || (user !== null && order.helpers.some((helper) => helper.id === user.id))
  return {
    execute: canExecute && (isLead || manager),
    logOwnHours: canExecute && onOrder,
    logForOthers: canExecute && (isLead || manager),
    writeNotes: canExecute && (onOrder || manager),
    close: has(Permission.WORK_ORDER_CLOSE),
    cancel: manager,
    userId: user?.id ?? null,
  }
}
