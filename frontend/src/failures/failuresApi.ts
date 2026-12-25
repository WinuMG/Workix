import type { Tone } from '../admin/ui/tones'
import { apiClient } from '../api/client'
import type { PageParams, PageResponse } from '../api/types'
import type { EquipmentStatus } from '../equipment/equipmentApi'
import type {
  PersonReference,
  WorkOrderPriority,
  WorkOrderStatus,
} from '../workorders/workOrdersApi'

export type FailureCategory =
  | 'MECHANICAL'
  | 'ELECTRICAL'
  | 'HYDRAULIC'
  | 'PNEUMATIC'
  | 'THERMAL'
  | 'OPERATIONAL'
  | 'ENVIRONMENTAL'
  | 'UNKNOWN'

/** The failure categories of FR-05, with a hint that helps people on the floor pick one. */
export const CATEGORIES: { value: FailureCategory; label: string; hint: string }[] = [
  { value: 'MECHANICAL', label: 'Mechanical', hint: 'Bearings, gears, belts, shafts' },
  { value: 'ELECTRICAL', label: 'Electrical', hint: 'Motors, wiring, drives, sensors' },
  { value: 'HYDRAULIC', label: 'Hydraulic', hint: 'Pumps, hoses, cylinders, leaks' },
  { value: 'PNEUMATIC', label: 'Pneumatic', hint: 'Air lines, valves, actuators' },
  { value: 'THERMAL', label: 'Thermal', hint: 'Overheating, cooling, heaters' },
  { value: 'OPERATIONAL', label: 'Operational', hint: 'Wrong setting or handling' },
  { value: 'ENVIRONMENTAL', label: 'Environmental', hint: 'Dust, water, temperature' },
  { value: 'UNKNOWN', label: 'Not sure', hint: 'The technician will find out' },
]

export const CATEGORY_LABEL: Record<FailureCategory, string> = Object.fromEntries(
  CATEGORIES.map((category) => [category.value, category.label]),
) as Record<FailureCategory, string>

/** The rating scales of FR-07, 1 to 5. */
export const SCALES = {
  severity: [
    'Cosmetic or minor',
    'Degraded, still within tolerance',
    'Function partly lost',
    'Function lost',
    'Major damage, spreading to other parts',
  ],
  productionImpact: [
    'None',
    'Minor slowdown',
    'Reduced output on one line',
    'One line stopped',
    'Several lines or the whole plant stopped',
  ],
  safetyRisk: [
    'No credible hazard',
    'Minor injury unlikely',
    'Minor injury possible',
    'Serious injury possible, or environmental release',
    'Life-threatening, or a regulatory breach',
  ],
} as const

export type Rating = 1 | 2 | 3 | 4 | 5

export interface Ratings {
  severity: Rating
  productionImpact: Rating
  safetyRisk: Rating
}

export type FailureReportStatus = 'REPORTED' | 'IN_REPAIR' | 'RESOLVED' | 'CLOSED'

/** In lifecycle order (US-06.3). */
export const REPORT_STATUSES: FailureReportStatus[] = [
  'REPORTED',
  'IN_REPAIR',
  'RESOLVED',
  'CLOSED',
]

export const REPORT_STATUS: Record<
  FailureReportStatus,
  { label: string; tone: Tone; hint: string }
> = {
  REPORTED: { label: 'Reported', tone: 'critical', hint: 'Waiting for repair' },
  IN_REPAIR: { label: 'In repair', tone: 'warning', hint: 'Being worked on' },
  RESOLVED: { label: 'Resolved', tone: 'good', hint: 'Repaired, not closed yet' },
  CLOSED: { label: 'Closed', tone: 'neutral', hint: 'Verified and finished' },
}

export interface FailureFilter extends PageParams {
  status?: FailureReportStatus[]
  category?: FailureCategory[]
  equipmentId?: string
}

export interface FailureReport {
  id: string
  number: number
  /** For example `FR-000042`. */
  numberLabel: string
  equipment: { id: string; assetCode: string; name: string; status: EquipmentStatus } | null
  component: { id: string; name: string; active: boolean } | null
  failedAt: string
  symptoms: string
  equipmentStopped: boolean
  category: FailureCategory
  /** Follows the work order. */
  status: FailureReportStatus
  /** `OPEN`: an investigation still keeps the report from closing. */
  investigation: 'NOT_REQUIRED' | 'OPEN' | 'COMPLETE'
  /** The investigation covering the report (US-10.2); missing when none does. */
  investigationRef?: {
    id: string
    numberLabel: string
    status: 'OPEN' | 'IN_PROGRESS' | 'COMPLETED' | 'CANCELLED'
  } | null
  /** As the reporter entered them. */
  reported: Ratings
  /** As they apply: reported, or corrected by the maintenance manager. */
  ratings: Ratings
  reportedBy: PersonReference
  confirmedBy: PersonReference | null
  confirmedAt: string | null
  workOrder: {
    id: string
    numberLabel: string
    status: WorkOrderStatus
    priority: WorkOrderPriority
    priorityScore: number | null
  } | null
  createdAt: string
  updatedAt: string
  version: number
}

export interface ReportBreakdownRequest extends Ratings {
  equipmentId: string
  componentId: string | null
  failedAt: string
  symptoms: string
  equipmentStopped: boolean
  category: FailureCategory
}

/** `status=REPORTED&status=IN_REPAIR`, the way the API reads lists. */
const repeatLists = { indexes: null }

export const failuresApi = {
  async report(request: ReportBreakdownRequest): Promise<FailureReport> {
    return (await apiClient.post<FailureReport>('/failures', request)).data
  },

  async list(filter: FailureFilter = {}): Promise<PageResponse<FailureReport>> {
    return (
      await apiClient.get<PageResponse<FailureReport>>('/failures', {
        params: filter,
        paramsSerializer: repeatLists,
      })
    ).data
  },

  async get(id: string): Promise<FailureReport> {
    return (await apiClient.get<FailureReport>(`/failures/${id}`)).data
  },

  async assess(id: string, ratings: Ratings & { version: number }): Promise<FailureReport> {
    return (await apiClient.put<FailureReport>(`/failures/${id}/assessment`, ratings)).data
  },
}
