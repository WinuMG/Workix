import { apiClient } from '../api/client'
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
  status: 'REPORTED' | 'IN_REPAIR' | 'RESOLVED' | 'CLOSED'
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

export const failuresApi = {
  async report(request: ReportBreakdownRequest): Promise<FailureReport> {
    return (await apiClient.post<FailureReport>('/failures', request)).data
  },

  async get(id: string): Promise<FailureReport> {
    return (await apiClient.get<FailureReport>(`/failures/${id}`)).data
  },

  async assess(id: string, ratings: Ratings & { version: number }): Promise<FailureReport> {
    return (await apiClient.put<FailureReport>(`/failures/${id}/assessment`, ratings)).data
  },
}
