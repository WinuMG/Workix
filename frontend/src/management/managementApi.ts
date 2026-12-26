import { apiClient } from '../api/client'
import type { WorkOrderPriority } from '../workorders/workOrdersApi'

/** How the trend is cut up: days up to a month, then weeks, then calendar months. */
export type TrendStep = 'DAY' | 'WEEK' | 'MONTH'

export interface EquipmentRef {
  id: string
  assetCode: string
  name: string
}

export interface TrendPoint {
  /** First and last day, in the factory's time zone. */
  from: string
  to: string
  plannedHours: number
  unplannedHours: number
}

export interface ManagementDashboard {
  period: { from: string; to: string; timeZone: string; step: TrendStep }
  currency: string
  /** Now, not in the period. Every priority, highest first. */
  openWorkOrders: { total: number; byPriority: { priority: WorkOrderPriority; count: number }[] }
  preventive: {
    /** Now, not in the period. */
    overdue: number
    longestOverdue: {
      id: string
      numberLabel: string
      title: string
      priority: WorkOrderPriority
      dueDate: string
      equipment: EquipmentRef | null
    }[]
    /** `null` when no preventive order was due in the period. */
    compliancePercent: number | null
    due: number
    completedOnTime: number
  }
  downtime: {
    plannedHours: number
    unplannedHours: number
    downtimeCost: number
    trend: TrendPoint[]
  }
  reliability: {
    /** `null` when no repair ended in the period. */
    mttrHours: number | null
    repairEvents: number
    /** `null` when nothing failed in the period: that is not the same as zero. */
    mtbfHours: number | null
    failures: number
    /** `null` when nothing was meant to run. */
    availabilityPercent: number | null
    /** Where operating time comes from: working hours minus downtime, or hour meters (US-12.5). */
    operatingTimeSource: 'SCHEDULED' | 'METER'
  }
  /** Work completed in the period. */
  maintenanceCost: {
    workOrders: number
    laborHours: number
    laborCost: number
    partsCost: number
    totalCost: number
  }
  /** Now, not in the period. */
  lowStock: {
    parts: number
    outOfStock: number
    lowest: {
      id: string
      partNumber: string
      name: string
      unit: string
      available: number
      minimumStock: number
    }[]
  }
}

export const managementApi = {
  /** Without `from` the last 30 days; the period always ends today at the factory. */
  async dashboard(from?: string): Promise<ManagementDashboard> {
    return (await apiClient.get<ManagementDashboard>('/analytics/dashboard', { params: { from } }))
      .data
  },
}

const hourFormat = new Intl.NumberFormat(undefined, { maximumFractionDigits: 1 })
const percentFormat = new Intl.NumberFormat(undefined, { maximumFractionDigits: 1 })

/** "73 h", "1,284.5 h". */
export function formatHours(hours: number): string {
  return `${hourFormat.format(hours)} h`
}

export function formatPercent(percent: number): string {
  return `${percentFormat.format(percent)} %`
}

const day = new Intl.DateTimeFormat(undefined, { day: 'numeric', month: 'short' })
const fullDay = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })
const month = new Intl.DateTimeFormat(undefined, { month: 'short' })
const fullMonth = new Intl.DateTimeFormat(undefined, { month: 'long', year: 'numeric' })

/** A calendar day from the API ("2026-11-02") as that same day here, whatever the browser's time zone. */
function localDay(value: string): Date {
  const [year, monthOfYear, dayOfMonth] = value.split('-').map(Number)
  return new Date(year, monthOfYear - 1, dayOfMonth)
}

export function formatDay(value: string): string {
  return fullDay.format(localDay(value))
}

/** What a bar of the trend is about, in full: "2 Nov 2026", "2 Nov – 8 Nov 2026", "November 2026". */
export function trendTitle(point: TrendPoint, step: TrendStep): string {
  if (step === 'MONTH') {
    return fullMonth.format(localDay(point.from))
  }
  return point.from === point.to
    ? formatDay(point.from)
    : `${day.format(localDay(point.from))} – ${formatDay(point.to)}`
}

/** The same under the axis, where there is less room: "2 Nov", "Nov". */
export function trendLabel(point: TrendPoint, step: TrendStep): string {
  return (step === 'MONTH' ? month : day).format(localDay(point.from))
}
