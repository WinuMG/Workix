import { apiClient } from '../api/client'
import type { PageResponse } from '../api/types'
import type { Tone } from '../admin/ui/tones'

/** One entry of the append-only audit trail (US-14.1). */
export interface AuditEntry {
  id: string
  occurredAt: string
  /** Empty for the system and for refused logins. */
  actorId: string | null
  entityType: string
  entityId: string
  action: string
  /** Changed fields: `{ "status": { "before": "RUNNING", "after": "STOPPED" } }`. */
  changes: Record<string, { before?: unknown; after?: unknown }>
  details: Record<string, unknown>
  ipAddress: string | null
  requestId: string | null
}

export interface AuditFilter {
  entityType?: string
  entityId?: string
  actorId?: string
  action?: string
  /** ISO instant, inclusive. */
  from?: string
  /** ISO instant, exclusive. */
  to?: string
  page?: number
  size?: number
}

/** What the audit trail records about, as people say it. */
export const ENTITY_TYPE: Record<string, string> = {
  USER: 'User',
  ROLE: 'Role',
  ORGANIZATION: 'Organization',
  EQUIPMENT: 'Equipment',
  WORK_ORDER: 'Work order',
  FAILURE_REPORT: 'Breakdown report',
  MAINTENANCE_SCHEDULE: 'Maintenance schedule',
}

/** Every action the audit trail records, with its words and color. */
export const ACTION: Record<string, { label: string; tone: Tone }> = {
  LOGIN_SUCCEEDED: { label: 'Logged in', tone: 'good' },
  LOGIN_FAILED: { label: 'Login refused', tone: 'critical' },
  REFRESH_TOKEN_REUSED: { label: 'Session token reused', tone: 'critical' },
  SESSION_REVOKED: { label: 'Session revoked', tone: 'serious' },
  PERMISSION_DENIED: { label: 'Permission denied', tone: 'serious' },
  USER_ACTIVATED: { label: 'User activated', tone: 'good' },
  USER_DEACTIVATED: { label: 'User deactivated', tone: 'neutral' },
  USER_ROLES_CHANGED: { label: 'Roles changed', tone: 'accent' },
  ROLE_CREATED: { label: 'Role created', tone: 'good' },
  ROLE_UPDATED: { label: 'Role changed', tone: 'accent' },
  ROLE_DELETED: { label: 'Role deleted', tone: 'neutral' },
  SETTINGS_CHANGED: { label: 'Settings changed', tone: 'accent' },
  STATUS_CHANGED: { label: 'Status changed', tone: 'warning' },
  CREATED: { label: 'Created', tone: 'good' },
  ASSIGNED: { label: 'Assigned', tone: 'accent' },
  REASSIGNED: { label: 'Reassigned', tone: 'accent' },
  PRIORITY_CALCULATED: { label: 'Priority calculated', tone: 'accent' },
  PRIORITY_OVERRIDDEN: { label: 'Priority overridden', tone: 'warning' },
  PRIORITY_OVERRIDE_REMOVED: { label: 'Priority override removed', tone: 'neutral' },
  REPORTED: { label: 'Breakdown reported', tone: 'serious' },
  SCHEDULE_CREATED: { label: 'Schedule created', tone: 'good' },
  SCHEDULE_UPDATED: { label: 'Schedule changed', tone: 'accent' },
  SCHEDULE_PAUSED: { label: 'Schedule paused', tone: 'neutral' },
  SCHEDULE_RESUMED: { label: 'Schedule resumed', tone: 'good' },
  SCHEDULE_COMPLETED: { label: 'Preventive work done, next due date set', tone: 'good' },
}

/** "SOME_NEW_ACTION" becomes "Some new action", for actions added after this list. */
export function actionInfo(action: string): { label: string; tone: Tone } {
  const known = ACTION[action]
  if (known) {
    return known
  }
  const words = action.replaceAll('_', ' ').toLowerCase()
  return { label: words.charAt(0).toUpperCase() + words.slice(1), tone: 'neutral' }
}

export const auditApi = {
  async list(filter: AuditFilter): Promise<PageResponse<AuditEntry>> {
    return (await apiClient.get<PageResponse<AuditEntry>>('/audit-log', { params: filter })).data
  },

  async get(id: string): Promise<AuditEntry> {
    return (await apiClient.get<AuditEntry>(`/audit-log/${id}`)).data
  },
}
