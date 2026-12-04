import { apiClient } from '../api/client'
import type { PageParams, PageResponse } from '../api/types'
import type { Tone } from '../admin/ui/tones'
import type { EquipmentStatus } from '../equipment/equipmentApi'
import type {
  PersonReference,
  WorkOrderPriority,
  WorkOrderStatus,
} from '../workorders/workOrdersApi'

export type DowntimeReason =
  | 'BREAKDOWN'
  | 'PLANNED_MAINTENANCE'
  | 'SETUP_CHANGEOVER'
  | 'WAITING_FOR_PARTS'
  | 'WAITING_FOR_TECHNICIAN'
  | 'MATERIAL_SHORTAGE'
  | 'UTILITY_FAILURE'
  | 'QUALITY_ISSUE'
  | 'OPERATOR_UNAVAILABLE'
  | 'OTHER'
export type ProductionImpact = 'NONE' | 'REDUCED' | 'STOPPED'
export type DowntimeSource = 'BREAKDOWN' | 'MANUAL' | 'SPLIT'

/** In the order the forms offer them; planned reasons are downtime the factory chose. */
export const REASONS: { value: DowntimeReason; label: string; planned: boolean }[] = [
  { value: 'BREAKDOWN', label: 'Breakdown', planned: false },
  { value: 'WAITING_FOR_PARTS', label: 'Waiting for parts', planned: false },
  { value: 'WAITING_FOR_TECHNICIAN', label: 'Waiting for a technician', planned: false },
  { value: 'MATERIAL_SHORTAGE', label: 'Material shortage', planned: false },
  { value: 'UTILITY_FAILURE', label: 'Utility failure (power, air, water)', planned: false },
  { value: 'QUALITY_ISSUE', label: 'Quality issue', planned: false },
  { value: 'OPERATOR_UNAVAILABLE', label: 'No operator', planned: false },
  { value: 'PLANNED_MAINTENANCE', label: 'Planned maintenance', planned: true },
  { value: 'SETUP_CHANGEOVER', label: 'Setup or changeover', planned: true },
  { value: 'OTHER', label: 'Other', planned: false },
]

export const REASON_LABEL = Object.fromEntries(
  REASONS.map((reason) => [reason.value, reason.label]),
) as Record<DowntimeReason, string>

export const IMPACT: Record<ProductionImpact, { label: string; tone: Tone; hint: string }> = {
  STOPPED: { label: 'Production stopped', tone: 'critical', hint: 'Nothing was made' },
  REDUCED: { label: 'Reduced output', tone: 'warning', hint: 'Production went on more slowly' },
  NONE: { label: 'No loss', tone: 'neutral', hint: 'On standby, or a spare took over' },
}

export const IMPACTS: ProductionImpact[] = ['STOPPED', 'REDUCED', 'NONE']

export const SOURCE: Record<DowntimeSource, string> = {
  BREAKDOWN: 'Opened by a breakdown report',
  MANUAL: 'Recorded by hand',
  SPLIT: 'Split from an earlier event',
}

export interface DowntimeEvent {
  id: string
  equipment: { id: string; assetCode: string; name: string; status: EquipmentStatus } | null
  startedAt: string
  /** Missing while the equipment is still down. */
  endedAt: string | null
  open: boolean
  /** How long it lasted; for an open event, so far. */
  durationMinutes: number
  reason: DowntimeReason
  planned: boolean
  productionImpact: ProductionImpact
  /** Units of product not made, when known. */
  lostProduction: number | null
  notes: string | null
  source: DowntimeSource
  failureReport: { id: string; numberLabel: string } | null
  workOrder: {
    id: string
    numberLabel: string
    status: WorkOrderStatus
    priority: WorkOrderPriority
    priorityScore: number | null
  } | null
  openedBy: PersonReference | null
  closedBy: PersonReference | null
  createdAt: string
  updatedAt: string
  version: number
}

export interface DowntimeFilter extends PageParams {
  equipmentId?: string
  /** `true` only open events, `false` only closed ones. */
  open?: boolean
  reason?: DowntimeReason[]
  /** With `to`: events overlapping the period. */
  from?: string
  to?: string
  failureReportId?: string
  workOrderId?: string
}

/** What describes an event; `notes` are required for the reason OTHER. */
export interface DowntimeDetails {
  reason: DowntimeReason
  productionImpact: ProductionImpact
  lostProduction: number | null
  notes: string | null
}

export interface RecordDowntimeRequest extends DowntimeDetails {
  equipmentId: string
  startedAt: string
  /** `null` while the equipment is still down: it is then set to Stopped. */
  endedAt: string | null
  failureReportId: string | null
  workOrderId: string | null
}

export interface UpdateDowntimeRequest extends DowntimeDetails {
  startedAt: string
  /** `null` for an open event (close it to end it); required for a closed one. */
  endedAt: string | null
  failureReportId: string | null
  workOrderId: string | null
  version: number
}

export interface CloseDowntimeRequest {
  /** `null` for now. */
  endedAt: string | null
  productionImpact: ProductionImpact | null
  lostProduction: number | null
  notes: string | null
  version: number
}

export interface SplitDowntimeRequest extends DowntimeDetails {
  at: string
  version: number
}

/** Repeated parameters as `reason=A&reason=B`, the way the API reads lists. */
const repeatLists = { indexes: null }

export const downtimeApi = {
  async list(filter: DowntimeFilter): Promise<PageResponse<DowntimeEvent>> {
    return (
      await apiClient.get<PageResponse<DowntimeEvent>>('/downtime', {
        params: filter,
        paramsSerializer: repeatLists,
      })
    ).data
  },

  async get(id: string): Promise<DowntimeEvent> {
    return (await apiClient.get<DowntimeEvent>(`/downtime/${id}`)).data
  },

  async record(request: RecordDowntimeRequest): Promise<DowntimeEvent> {
    return (await apiClient.post<DowntimeEvent>('/downtime', request)).data
  },

  async update(id: string, request: UpdateDowntimeRequest): Promise<DowntimeEvent> {
    return (await apiClient.put<DowntimeEvent>(`/downtime/${id}`, request)).data
  },

  async close(id: string, request: CloseDowntimeRequest): Promise<DowntimeEvent> {
    return (await apiClient.post<DowntimeEvent>(`/downtime/${id}/close`, request)).data
  },

  async split(
    id: string,
    request: SplitDowntimeRequest,
  ): Promise<{ first: DowntimeEvent; second: DowntimeEvent }> {
    return (
      await apiClient.post<{ first: DowntimeEvent; second: DowntimeEvent }>(
        `/downtime/${id}/split`,
        request,
      )
    ).data
  },
}

/** "2 h 05 min", "45 min", "3 d 4 h". */
export function formatDuration(minutes: number): string {
  if (minutes < 60) {
    return `${minutes} min`
  }
  const days = Math.floor(minutes / 1440)
  const hours = Math.floor((minutes % 1440) / 60)
  const rest = minutes % 60
  if (days > 0) {
    return hours > 0 ? `${days} d ${hours} h` : `${days} d`
  }
  return rest > 0 ? `${hours} h ${String(rest).padStart(2, '0')} min` : `${hours} h`
}
