import { apiClient } from '../api/client'
import type { PageParams, PageResponse } from '../api/types'
import type { Tone } from '../admin/ui/tones'
import type { EquipmentStatus } from '../equipment/equipmentApi'
import {
  CATEGORY_LABEL,
  type FailureCategory,
  type FailureReportStatus,
} from '../failures/failuresApi'
import type { PersonReference } from '../workorders/workOrdersApi'

export type InvestigationStatus = 'OPEN' | 'IN_PROGRESS' | 'COMPLETED' | 'CANCELLED'
export type InvestigationTrigger = 'SEVERITY' | 'REPEAT_FAILURE' | 'MANUAL' | 'RECOMMENDATION'
export type RootCauseCategory =
  'MACHINE' | 'METHOD' | 'MATERIAL' | 'MAN' | 'MEASUREMENT' | 'ENVIRONMENT'
export type CapaActionType = 'CORRECTIVE' | 'PREVENTIVE'
export type CapaActionStatus = 'OPEN' | 'IN_PROGRESS' | 'DONE' | 'VERIFIED'

export const STATUS: Record<InvestigationStatus, { label: string; tone: Tone }> = {
  OPEN: { label: 'Open', tone: 'accent' },
  IN_PROGRESS: { label: 'In progress', tone: 'warning' },
  COMPLETED: { label: 'Completed', tone: 'good' },
  CANCELLED: { label: 'Cancelled', tone: 'neutral' },
}

export const STATUSES: InvestigationStatus[] = ['OPEN', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED']

/** Still to be done: what the list shows unless a status is picked. */
export const ACTIVE: InvestigationStatus[] = ['OPEN', 'IN_PROGRESS']

export const TRIGGER: Record<InvestigationTrigger, string> = {
  SEVERITY: 'Serious failure',
  REPEAT_FAILURE: 'Repeat failure',
  MANUAL: 'Opened by hand',
  RECOMMENDATION: 'Recommendation',
}

/** The 6M of a fishbone diagram, with what each covers. */
export const ROOT_CAUSES: { value: RootCauseCategory; label: string; hint: string }[] = [
  { value: 'MACHINE', label: 'Machine', hint: 'Wear, design, a failed part' },
  { value: 'METHOD', label: 'Method', hint: 'Procedure, settings, maintenance plan' },
  { value: 'MATERIAL', label: 'Material', hint: 'Raw material, consumables, spare parts' },
  { value: 'MAN', label: 'Manpower', hint: 'Training, staffing, a mistake' },
  { value: 'MEASUREMENT', label: 'Measurement', hint: 'Wrong readings, missing checks' },
  { value: 'ENVIRONMENT', label: 'Environment', hint: 'Heat, dust, humidity, power supply' },
]

export const ROOT_CAUSE_LABEL = Object.fromEntries(
  ROOT_CAUSES.map((cause) => [cause.value, cause.label]),
) as Record<RootCauseCategory, string>

export const ACTION_TYPE: Record<CapaActionType, { label: string; hint: string }> = {
  CORRECTIVE: { label: 'Corrective', hint: 'Removes the cause of this failure' },
  PREVENTIVE: { label: 'Preventive', hint: 'Keeps it from happening again or elsewhere' },
}

export const ACTION_STATUS: Record<CapaActionStatus, { label: string; tone: Tone }> = {
  OPEN: { label: 'Open', tone: 'accent' },
  IN_PROGRESS: { label: 'In progress', tone: 'warning' },
  DONE: { label: 'Done, to verify', tone: 'serious' },
  VERIFIED: { label: 'Verified', tone: 'good' },
}

/** A 5 Whys chain has up to this many steps. */
export const MAX_WHYS = 7

export interface InvestigationSummary {
  id: string
  /** For example `INV-000042`. */
  numberLabel: string
  status: InvestigationStatus
  trigger: InvestigationTrigger
  /** The kind of failure; empty when a recommendation led to it. */
  category: FailureCategory | null
  /** What it is about when a recommendation led to it. */
  subject: string | null
  equipment: { id: string; assetCode: string; name: string; status: EquipmentStatus } | null
  investigator: PersonReference | null
  dueDate: string
  overdue: boolean
  createdAt: string
  version: number
}

/** What it is about: "Hydraulic failure", or the subject of the recommendation it was opened for. */
export function investigationSubject({
  category,
  subject,
}: Pick<InvestigationSummary, 'category' | 'subject'>): string {
  return subject ?? (category ? `${CATEGORY_LABEL[category]} failure` : 'Investigation')
}

/** The same with the equipment: "Hydraulic failure on PRS-01", "PRS-01: Repairs take longer than before". */
export function investigationTitle(
  investigation: Pick<InvestigationSummary, 'category' | 'subject' | 'equipment'>,
): string {
  const text = investigationSubject(investigation)
  const code = investigation.equipment?.assetCode
  if (!code) {
    return text
  }
  return investigation.subject ? `${code}: ${text}` : `${text} on ${code}`
}

export interface Why {
  position: number
  question: string
  answer: string
  rootCause: boolean
}

export interface CapaAction {
  id: string
  investigationId: string
  investigationNumber: string
  type: CapaActionType
  description: string
  owner: PersonReference
  dueDate: string
  status: CapaActionStatus
  overdue: boolean
  startedAt: string | null
  doneAt: string | null
  doneBy: PersonReference | null
  doneNote: string | null
  verifiedAt: string | null
  verifiedBy: PersonReference | null
  /** The last verification, also one that found the action did not work. */
  verificationNote: string | null
  ineffectiveCount: number
  createdAt: string
  version: number
}

export interface Investigation extends InvestigationSummary {
  assignedAt: string | null
  rootCauseCategory: RootCauseCategory | null
  rootCauseSummary: string | null
  completedBy: PersonReference | null
  completedAt: string | null
  cancellationReason: string | null
  reopenedCount: number
  /** Empty when the system opened it. */
  openedBy: PersonReference | null
  /** The failure reports it covers; they close only once it is complete. */
  reports: {
    id: string
    numberLabel: string
    failedAt: string
    symptoms: string
    status: FailureReportStatus
  }[]
  /** The repeat failure it was opened for. */
  alert: { failureCount: number; threshold: number; windowDays: number; raisedAt: string } | null
  whys: Why[]
  findings: { id: string; text: string; author: PersonReference; createdAt: string }[]
  actions: CapaAction[]
  /** The recommendation it was opened for. */
  recommendationId: string | null
  updatedAt: string
}

export interface InvestigationFilter extends PageParams {
  status?: InvestigationStatus[]
  overdue?: boolean
  equipmentId?: string
  investigatorId?: string
}

export interface InvestigationCounts {
  active: number
  overdue: number
  dueThisWeek: number
}

export interface Investigator {
  id: string
  fullName: string
  email: string
}

export interface ActionRequest {
  type: CapaActionType
  description: string
  /** `null`: the caller owns it. */
  ownerId: string | null
  dueDate: string
}

/** Repeated parameters as `status=A&status=B`, the way the API reads lists. */
const repeatLists = { indexes: null }

export const investigationsApi = {
  async list(filter: InvestigationFilter): Promise<PageResponse<InvestigationSummary>> {
    return (
      await apiClient.get<PageResponse<InvestigationSummary>>('/investigations', {
        params: filter,
        paramsSerializer: repeatLists,
      })
    ).data
  },

  async summary(): Promise<InvestigationCounts> {
    return (await apiClient.get<InvestigationCounts>('/investigations/summary')).data
  },

  async investigators(): Promise<Investigator[]> {
    return (await apiClient.get<Investigator[]>('/investigations/investigators')).data
  },

  async get(id: string): Promise<Investigation> {
    return (await apiClient.get<Investigation>(`/investigations/${id}`)).data
  },

  async open(request: {
    failureReportId: string
    investigatorId: string | null
    dueDate: string | null
  }): Promise<Investigation> {
    return (await apiClient.post<Investigation>('/investigations', request)).data
  },

  async assign(
    id: string,
    request: { investigatorId: string; dueDate: string; version: number },
  ): Promise<Investigation> {
    return (await apiClient.put<Investigation>(`/investigations/${id}/assignment`, request)).data
  },

  async addFinding(id: string, text: string): Promise<Investigation> {
    return (await apiClient.post<Investigation>(`/investigations/${id}/findings`, { text })).data
  },

  async saveWhys(
    id: string,
    request: {
      steps: { question: string; answer: string }[]
      rootCauseIndex: number | null
      version: number
    },
  ): Promise<Investigation> {
    return (await apiClient.put<Investigation>(`/investigations/${id}/whys`, request)).data
  },

  async complete(
    id: string,
    request: {
      rootCauseCategory: RootCauseCategory
      rootCauseSummary: string | null
      version: number
    },
  ): Promise<Investigation> {
    return (await apiClient.post<Investigation>(`/investigations/${id}/complete`, request)).data
  },

  async reopen(id: string, reason: string, version: number): Promise<Investigation> {
    return (
      await apiClient.post<Investigation>(`/investigations/${id}/reopen`, { reason, version })
    ).data
  },

  async cancel(id: string, reason: string, version: number): Promise<Investigation> {
    return (
      await apiClient.post<Investigation>(`/investigations/${id}/cancel`, { reason, version })
    ).data
  },

  async addAction(investigationId: string, request: ActionRequest): Promise<CapaAction> {
    return (await apiClient.post<CapaAction>('/capa-actions', { investigationId, ...request })).data
  },

  async updateAction(
    id: string,
    request: ActionRequest & { ownerId: string; version: number },
  ): Promise<CapaAction> {
    return (await apiClient.put<CapaAction>(`/capa-actions/${id}`, request)).data
  },

  async actOnAction(
    id: string,
    action: 'start' | 'done' | 'verify',
    body: { version: number; note?: string | null; effective?: boolean },
  ): Promise<CapaAction> {
    return (await apiClient.post<CapaAction>(`/capa-actions/${id}/${action}`, body)).data
  },
}
