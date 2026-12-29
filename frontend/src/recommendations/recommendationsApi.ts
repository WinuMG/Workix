import { apiClient } from '../api/client'
import type { PageParams, PageResponse } from '../api/types'
import type { Tone } from '../admin/ui/tones'
import type { WorkOrderPriority } from '../workorders/workOrdersApi'

export type RecommendationRule =
  | 'REPEAT_FAILURE'
  | 'PM_OVERDUE'
  | 'CRITICAL_STOCK_LOW'
  | 'MTBF_DECLINING'
  | 'MTTR_INCREASING'
  | 'REPEATED_CORRECTIVE'
  | 'HIGH_DOWNTIME_COST'
export type RecommendationStatus =
  | 'PENDING_REVIEW'
  | 'ACCEPTED'
  | 'IN_PROGRESS'
  | 'COMPLETED'
  | 'EFFECTIVENESS_REVIEWED'
  | 'REJECTED'
  | 'EXPIRED'
export type RecommendationActionType = 'WORK_ORDER' | 'INVESTIGATION' | 'PURCHASE_REQUEST'
/** Whether it helped, as a manager confirms it 90 days after it was completed (US-13.4). */
export type ReviewOutcome = 'IMPROVED' | 'NO_CHANGE' | 'WORSE'
export type RecommendationActionStatus = 'OPEN' | 'DONE' | 'CANCELLED'
export type EvidenceRecordType =
  'FAILURE_REPORT' | 'INVESTIGATION' | 'WORK_ORDER' | 'MAINTENANCE_SCHEDULE' | 'SPARE_PART'

const OPENS_INVESTIGATION =
  'An investigation of this equipment is opened, linked to the recommendation. The recommendation is completed when the investigation is.'

/** Each rule (FR-10): the problem it finds, what it recommends, and what accepting it does. */
export const RULE: Record<RecommendationRule, { label: string; advice: string; onAccept: string }> =
  {
    REPEAT_FAILURE: {
      label: 'Repeat failure',
      advice: 'Investigate the root cause',
      onAccept:
        'An investigation is opened for the repeated failures, or the one already open is linked. The recommendation is completed when the investigation is.',
    },
    PM_OVERDUE: {
      label: 'Maintenance overdue',
      advice: 'Do the overdue preventive maintenance',
      onAccept:
        'A work order is created for every overdue schedule, or the one already open is linked. The recommendation is completed when the work orders are closed.',
    },
    CRITICAL_STOCK_LOW: {
      label: 'Critical spare low',
      advice: 'Reorder the spare part',
      onAccept:
        'A purchase request is drafted for the missing quantity, or the one already open is linked. The recommendation is completed when enough is available again.',
    },
    MTBF_DECLINING: {
      label: 'Fails more often',
      advice: 'Find out why it fails more often',
      onAccept: OPENS_INVESTIGATION,
    },
    MTTR_INCREASING: {
      label: 'Repairs take longer',
      advice: 'Find out why repairs take longer',
      onAccept: OPENS_INVESTIGATION,
    },
    REPEATED_CORRECTIVE: {
      label: 'Repeated corrective work',
      advice: 'Review how it is maintained',
      onAccept: OPENS_INVESTIGATION,
    },
    HIGH_DOWNTIME_COST: {
      label: 'High downtime cost',
      advice: 'Reduce its costly downtime',
      onAccept: OPENS_INVESTIGATION,
    },
  }

export const RULES = Object.keys(RULE) as RecommendationRule[]

export const STATUS: Record<RecommendationStatus, { label: string; tone: Tone }> = {
  PENDING_REVIEW: { label: 'To review', tone: 'warning' },
  ACCEPTED: { label: 'Accepted', tone: 'accent' },
  IN_PROGRESS: { label: 'In progress', tone: 'accent' },
  COMPLETED: { label: 'Completed', tone: 'good' },
  EFFECTIVENESS_REVIEWED: { label: 'Result confirmed', tone: 'good' },
  REJECTED: { label: 'Rejected', tone: 'neutral' },
  EXPIRED: { label: 'Expired', tone: 'neutral' },
}

export const OUTCOME: Record<ReviewOutcome, { label: string; tone: Tone }> = {
  IMPROVED: { label: 'Improved', tone: 'good' },
  NO_CHANGE: { label: 'No change', tone: 'neutral' },
  WORSE: { label: 'Worse', tone: 'critical' },
}

export const OUTCOMES = Object.keys(OUTCOME) as ReviewOutcome[]

export const STATUSES = Object.keys(STATUS) as RecommendationStatus[]

/** Not finished yet: what the list shows unless a status is picked. */
export const OPEN: RecommendationStatus[] = ['PENDING_REVIEW', 'ACCEPTED', 'IN_PROGRESS']

export interface EvidenceMetric {
  label: string
  value: number
  /** For example days; empty for a plain count. */
  unit: string | null
}

export interface EvidenceRecord {
  type: EvidenceRecordType
  id: string
  label: string
  note: string | null
  at: string | null
}

export interface RecommendationAction {
  id: string
  type: RecommendationActionType
  targetId: string
  /** For example `WO-000042` or `INV-000042`; empty when it can no longer be found. */
  numberLabel: string | null
  /** The status of the work itself, for example of the work order. */
  workStatus: string | null
  status: RecommendationActionStatus
  finishedAt: string | null
}

/** Whether a completed recommendation helped: either the day it is measured, or what was measured. */
export interface RecommendationEffect {
  /** The day it is measured; empty once it was. */
  dueOn: string | null
  /** What is compared, for example "Mean time between failures". */
  measure: string | null
  unit: string | null
  /** Both empty when it could not be measured; the note says why. */
  before: number | null
  after: number | null
  beforePeriod: { from: string; to: string } | null
  afterPeriod: { from: string; to: string } | null
  suggested: ReviewOutcome | null
  note: string | null
  /** What a manager confirmed; empty until then. */
  outcome: ReviewOutcome | null
  confirmedAt: string | null
  confirmedBy: { id: string; fullName: string | null } | null
  confirmationNote: string | null
}

export interface Recommendation {
  id: string
  numberLabel: string
  rule: RecommendationRule
  subject: {
    type: 'EQUIPMENT' | 'SPARE_PART'
    id: string
    /** The asset code or part number. */
    code: string | null
    name: string | null
  }
  priority: WorkOrderPriority
  status: RecommendationStatus
  /** The problem in one sentence. */
  summary: string
  /** What the rule measured, the limits it passed, and the records behind it. */
  evidence: { metrics: EvidenceMetric[]; thresholds: EvidenceMetric[]; records: EvidenceRecord[] }
  generatedAt: string
  evidenceUpdatedAt: string
  reviewedAt: string | null
  reviewedBy: { id: string; fullName: string | null } | null
  /** The reason of a rejection, or the note of an acceptance. */
  reviewNote: string | null
  closedAt: string | null
  /** Why it expired. */
  closingNote: string | null
  actions: RecommendationAction[]
  /** Empty until it is completed. */
  effect: RecommendationEffect | null
  /** Whether the logged-in user may accept or reject it now. */
  mayReview: boolean
  /** Whether the logged-in user may confirm its effect now. */
  mayConfirm: boolean
  version: number
}

export interface RecommendationSummary {
  /** Waiting for a decision. */
  pending: number
  /** Of those, with High or Critical priority. */
  urgent: number
  /** Accepted and not finished yet. */
  accepted: number
  /** Completed, and the measured effect waits for a manager. */
  toConfirm: number
  /** When the rules last ran on everything; empty before the first night. */
  lastRunAt: string | null
}

export interface RecommendationFilter extends PageParams {
  status?: RecommendationStatus[]
  rule?: RecommendationRule[]
  priority?: WorkOrderPriority[]
  subjectId?: string
  /** Only those whose measured effect waits to be confirmed. */
  toConfirm?: boolean
}

export const recommendationsApi = {
  async list(filter: RecommendationFilter): Promise<PageResponse<Recommendation>> {
    return (
      await apiClient.get<PageResponse<Recommendation>>('/recommendations', { params: filter })
    ).data
  },

  async summary(): Promise<RecommendationSummary> {
    return (await apiClient.get<RecommendationSummary>('/recommendations/summary')).data
  },

  async get(id: string): Promise<Recommendation> {
    return (await apiClient.get<Recommendation>(`/recommendations/${id}`)).data
  },

  async accept(
    id: string,
    request: { note: string | null; version: number },
  ): Promise<Recommendation> {
    return (await apiClient.post<Recommendation>(`/recommendations/${id}/accept`, request)).data
  },

  async reject(id: string, request: { reason: string; version: number }): Promise<Recommendation> {
    return (await apiClient.post<Recommendation>(`/recommendations/${id}/reject`, request)).data
  },

  async confirmEffect(
    id: string,
    request: { outcome: ReviewOutcome; note: string | null; version: number },
  ): Promise<Recommendation> {
    return (await apiClient.post<Recommendation>(`/recommendations/${id}/effectiveness`, request))
      .data
  },
}

/** "4", "12.5 days", "3 EA". */
export function formatMetric({ value, unit }: Pick<EvidenceMetric, 'value' | 'unit'>): string {
  const text = value.toLocaleString(undefined, { maximumFractionDigits: 3 })
  return unit ? `${text} ${unit}` : text
}
