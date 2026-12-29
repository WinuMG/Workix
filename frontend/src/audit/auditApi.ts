import { apiClient } from '../api/client'
import type { PageResponse } from '../api/types'
import type { Tone } from '../admin/ui/tones'

/** One entry of the append-only audit trail (US-14.1, US-14.2). */
export interface AuditEntry {
  id: string
  occurredAt: string
  /** Empty for the system and for refused logins. */
  actorId: string | null
  actorName: string | null
  entityType: string
  entityId: string
  /** What people call the record: `WO-000012`, an asset code, a person's name. Empty when it is not known. */
  entityName: string | null
  action: string
  /** Changed fields: `{ "status": { "before": "RUNNING", "after": "STOPPED" } }`. */
  changes: Record<string, { before?: unknown; after?: unknown }>
  details: Record<string, unknown>
  /** Names of the users whose ids are in the changes and details. */
  people: Record<string, string>
  ipAddress: string | null
  requestId: string | null
}

/** Someone with at least one entry. */
export interface AuditActor {
  id: string
  fullName: string
  email: string
  active: boolean
}

export interface AuditFilter {
  entityType?: string
  entityId?: string
  /** The record as people know it: `WO-000012`, or part of an asset code, role code, team name or schedule title. */
  item?: string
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
  REPORT_EXPORT: 'Report file',
  ROLE: 'Role',
  ORGANIZATION: 'Organization',
  EQUIPMENT: 'Equipment',
  WORK_ORDER: 'Work order',
  FAILURE_REPORT: 'Breakdown report',
  INVESTIGATION: 'Investigation',
  RECOMMENDATION: 'Recommendation',
  MAINTENANCE_SCHEDULE: 'Maintenance schedule',
  MAINTENANCE_TEAM: 'Maintenance team',
  SUPPLIER: 'Supplier',
  PURCHASE_REQUEST: 'Purchase request',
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
  TEAM_CREATED: { label: 'Team created', tone: 'good' },
  TEAM_UPDATED: { label: 'Team changed', tone: 'accent' },
  TEAM_DEACTIVATED: { label: 'Team deactivated', tone: 'neutral' },
  TEAM_ACTIVATED: { label: 'Team activated', tone: 'good' },
  TEAM_MEMBER_ADDED: { label: 'Team member added', tone: 'accent' },
  TEAM_MEMBER_REMOVED: { label: 'Team member removed', tone: 'neutral' },
  DEPARTMENT_CHANGED: { label: 'Department changed', tone: 'accent' },
  STATUS_CHANGED: { label: 'Status changed', tone: 'warning' },
  METER_READING_RECORDED: { label: 'Meter reading recorded', tone: 'neutral' },
  CREATED: { label: 'Created', tone: 'good' },
  ASSIGNED: { label: 'Assigned', tone: 'accent' },
  REASSIGNED: { label: 'Reassigned', tone: 'accent' },
  PRIORITY_CALCULATED: { label: 'Priority calculated', tone: 'accent' },
  PRIORITY_OVERRIDDEN: { label: 'Priority overridden', tone: 'warning' },
  PRIORITY_OVERRIDE_REMOVED: { label: 'Priority override removed', tone: 'neutral' },
  REPORTED: { label: 'Breakdown reported', tone: 'serious' },
  CAUSE_REVIEWED: { label: 'Possible cause reviewed', tone: 'accent' },
  INVESTIGATION_REOPENED: { label: 'Investigation reopened', tone: 'warning' },
  EFFECTIVENESS_CHECKED: { label: 'Effectiveness checked', tone: 'accent' },
  SUPPLIER_CREATED: { label: 'Supplier added', tone: 'good' },
  SUPPLIER_UPDATED: { label: 'Supplier changed', tone: 'accent' },
  SUPPLIER_DEACTIVATED: { label: 'Supplier deactivated', tone: 'neutral' },
  SUPPLIER_ACTIVATED: { label: 'Supplier activated', tone: 'good' },
  RECOMMENDATION_GENERATED: { label: 'Recommendation made', tone: 'accent' },
  SCHEDULE_CREATED: { label: 'Schedule created', tone: 'good' },
  SCHEDULE_UPDATED: { label: 'Schedule changed', tone: 'accent' },
  SCHEDULE_PAUSED: { label: 'Schedule paused', tone: 'neutral' },
  SCHEDULE_RESUMED: { label: 'Schedule resumed', tone: 'good' },
  SCHEDULE_COMPLETED: { label: 'Preventive work done, next due date set', tone: 'good' },
  REPORT_REQUESTED: { label: 'Report file requested', tone: 'accent' },
  REPORT_READY: { label: 'Report file ready', tone: 'good' },
  REPORT_FAILED: { label: 'Report file failed', tone: 'warning' },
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

/** The words for a changed field or detail: `leadTechnicianId` becomes "Lead technician". */
export function fieldLabel(field: string): string {
  const words = field
    .replace(/Ids$/, 's')
    .replace(/Id$/, '')
    .replace(/([a-z\d])([A-Z])/g, '$1 $2')
    .toLowerCase()
  return words.charAt(0).toUpperCase() + words.slice(1)
}

export const auditApi = {
  async list(filter: AuditFilter): Promise<PageResponse<AuditEntry>> {
    return (await apiClient.get<PageResponse<AuditEntry>>('/audit-log', { params: filter })).data
  },

  /** Who the log can be filtered by. */
  async actors(): Promise<AuditActor[]> {
    return (await apiClient.get<AuditActor[]>('/audit-log/actors')).data
  },

  async get(id: string): Promise<AuditEntry> {
    return (await apiClient.get<AuditEntry>(`/audit-log/${id}`)).data
  },
}
