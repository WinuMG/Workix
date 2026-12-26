import dayjs from 'dayjs'
import { apiClient } from '../api/client'
import type { PageParams, PageResponse } from '../api/types'
import type { Tone } from '../admin/ui/tones'
import type { EquipmentStatus } from '../equipment/equipmentApi'
import type { WorkOrderPriority, WorkOrderStatus } from '../workorders/workOrdersApi'

export type IntervalUnit = 'DAYS' | 'WEEKS' | 'MONTHS' | 'HOURS'
export type DueBasis = 'FLOATING' | 'FIXED'
export type DueState = 'UPCOMING' | 'DUE_SOON' | 'DUE' | 'OVERDUE' | 'PAUSED'

export const INTERVAL_UNITS: IntervalUnit[] = ['DAYS', 'WEEKS', 'MONTHS', 'HOURS']

export const INTERVAL_UNIT: Record<IntervalUnit, { one: string; many: string }> = {
  DAYS: { one: 'day', many: 'days' },
  WEEKS: { one: 'week', many: 'weeks' },
  MONTHS: { one: 'month', many: 'months' },
  HOURS: { one: 'operating hour', many: 'operating hours' },
}

/** How the next due date of a schedule by operating hours is found (US-08.3). */
export const HOURS_HINT =
  'Due when the hour meter shows the reading at the last completion plus the interval. The due date is an estimate from the average daily usage of the last 30 days, and moves with new readings.'

/** The longest interval in each unit. */
export function maxInterval(unit: IntervalUnit): number {
  return unit === 'HOURS' ? 99_999 : 999
}

export const DUE_BASIS: Record<DueBasis, { label: string; hint: string }> = {
  FLOATING: {
    label: 'From completion',
    hint: 'The next due date is the day the work was completed plus the interval. Late work moves the plan.',
  },
  FIXED: {
    label: 'Fixed calendar',
    hint: 'The next due date is the previous due date plus the interval, however late the work was done.',
  },
}

export const DUE_STATE: Record<DueState, { label: string; tone: Tone }> = {
  UPCOMING: { label: 'Upcoming', tone: 'neutral' },
  DUE_SOON: { label: 'Due soon', tone: 'accent' },
  DUE: { label: 'Due', tone: 'warning' },
  OVERDUE: { label: 'Overdue', tone: 'critical' },
  PAUSED: { label: 'Paused', tone: 'neutral' },
}

export const DATE = 'YYYY-MM-DD'
const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })

/** A `YYYY-MM-DD` day as the reader writes dates. */
export function formatDay(day: string | null | undefined): string {
  return day ? dateFormat.format(dayjs(day, DATE).toDate()) : '–'
}

/** "Every 3 months", "Every day". */
export function intervalLabel(value: number, unit: IntervalUnit): string {
  return value === 1
    ? `Every ${INTERVAL_UNIT[unit].one}`
    : `Every ${value.toLocaleString()} ${INTERVAL_UNIT[unit].many}`
}

export interface ScheduleEquipment {
  id: string
  assetCode: string
  name: string
  status: EquipmentStatus
}

export interface ScheduleWorkOrder {
  id: string
  numberLabel: string
  status: WorkOrderStatus
  priority: WorkOrderPriority
}

export interface Schedule {
  id: string
  equipment: ScheduleEquipment | null
  title: string
  maintenanceInstructions: string | null
  intervalValue: number
  intervalUnit: IntervalUnit
  dueBasis: DueBasis
  /** `YYYY-MM-DD`; for operating hours the expected day. */
  nextDueDate: string
  /** For operating hours: what the meter shows when the work is due. Empty for calendar schedules. */
  nextDueReading: number | null
  /** For operating hours: the newest meter reading. */
  currentReading: number | null
  /** For operating hours: hours until the work is due, negative when they are over. */
  remainingHours: number | null
  /** The day the work order is created: the due date minus the lead time. */
  workOrderDate: string
  lastCompletedOn: string | null
  leadTimeDays: number
  gracePeriodDays: number
  needsLineShutdown: boolean
  active: boolean
  dueState: DueState
  /** Days since the grace period ended; 0 unless overdue. */
  overdueDays: number
  currentWorkOrder: ScheduleWorkOrder | null
  tasks: { position: number; description: string }[]
  createdAt: string
  updatedAt: string
  version: number
}

/** The plan of a schedule; the equipment is chosen once, when it is created. */
export interface SchedulePlanRequest {
  title: string
  maintenanceInstructions: string | null
  intervalValue: number
  intervalUnit: IntervalUnit
  dueBasis: DueBasis
  /** Empty for operating hours: the API estimates it. */
  nextDueDate: string | null
  /** Only for operating hours; empty for the last completion, or else the current reading, plus the interval. */
  nextDueReading: number | null
  /** Empty for the organization's default. */
  leadTimeDays: number | null
  /** Empty for the organization's default. */
  gracePeriodDays: number | null
  needsLineShutdown: boolean
  tasks: string[]
}

export interface ScheduleFilter extends PageParams {
  q?: string
  equipmentId?: string
  active?: boolean
}

export const maintenanceApi = {
  async list(filter: ScheduleFilter): Promise<PageResponse<Schedule>> {
    return (
      await apiClient.get<PageResponse<Schedule>>('/maintenance-schedules', { params: filter })
    ).data
  },

  /** Active schedules due within `days` days, and every overdue one; the most urgent first. */
  async due(days: number, params: PageParams = {}): Promise<PageResponse<Schedule>> {
    return (
      await apiClient.get<PageResponse<Schedule>>('/maintenance-schedules/due', {
        params: { days, ...params },
      })
    ).data
  },

  async get(id: string): Promise<Schedule> {
    return (await apiClient.get<Schedule>(`/maintenance-schedules/${id}`)).data
  },

  async create(request: SchedulePlanRequest & { equipmentId: string }): Promise<Schedule> {
    return (await apiClient.post<Schedule>('/maintenance-schedules', request)).data
  },

  async update(id: string, request: SchedulePlanRequest & { version: number }): Promise<Schedule> {
    return (await apiClient.put<Schedule>(`/maintenance-schedules/${id}`, request)).data
  },

  async pause(id: string, version: number): Promise<Schedule> {
    return (await apiClient.post<Schedule>(`/maintenance-schedules/${id}/pause`, { version })).data
  },

  async resume(id: string, version: number): Promise<Schedule> {
    return (await apiClient.post<Schedule>(`/maintenance-schedules/${id}/resume`, { version })).data
  },

  /** Creates this cycle's work order now instead of waiting for the daily run. */
  async createWorkOrder(id: string): Promise<Schedule> {
    return (await apiClient.post<Schedule>(`/maintenance-schedules/${id}/work-order`)).data
  },
}
