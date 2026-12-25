import { apiClient } from '../api/client'
import type { FailureCategory } from '../failures/failuresApi'

/** Hours have two decimals; the cost is in the organization's currency. An event in two months counts in both. */
export interface Figures {
  totalHours: number
  plannedHours: number
  unplannedHours: number
  events: number
  cost: number
}

export type CostSource = 'EQUIPMENT' | 'DEPARTMENT' | 'ORGANIZATION'

export interface DowntimeReport {
  /** First and last day of the period, in the organization's time zone. */
  from: string
  to: string
  timeZone: string
  /** Until when downtime that is still open was counted. */
  calculatedAt: string
  total: Figures
  byEquipment: {
    equipmentId: string
    assetCode: string
    name: string
    costPerHour: number
    costSource: CostSource
    figures: Figures
  }[]
  /** Without an id: equipment that has no department. */
  byDepartment: { departmentId: string | null; name: string | null; figures: Figures }[]
  /** Without a category: downtime that no breakdown was reported for. */
  byFailureCategory: { category: FailureCategory | null; figures: Figures }[]
  /** Every month of the period, `YYYY-MM`, also those without downtime. */
  byMonth: { month: string; figures: Figures }[]
}

export interface DowntimeReportFilter {
  from?: string
  to?: string
  departmentId?: string
  equipmentId?: string
}

export const downtimeReportApi = {
  async get(filter: DowntimeReportFilter): Promise<DowntimeReport> {
    return (await apiClient.get<DowntimeReport>('/analytics/downtime', { params: filter })).data
  },
}

/** What each figure means (FR-09), shown wherever the figure is. */
export const DEFINITION = {
  total:
    'All recorded downtime in the period. Events are cut off at the start and end of the period, and downtime that is still going on counts up to now.',
  planned: 'Downtime the factory chose: planned maintenance, and setup or changeover.',
  unplanned:
    'Every other reason: breakdowns, waiting for parts or a technician, shortages, utility failures and so on.',
  cost: 'Unplanned hours × downtime cost per hour. The cost is the one set on the equipment, otherwise its department’s, otherwise the organization’s default. Planned downtime costs nothing here.',
}

export const COST_SOURCE: Record<CostSource, string> = {
  EQUIPMENT: 'set on the equipment',
  DEPARTMENT: 'from the department',
  ORGANIZATION: 'organization default',
}

const hours = new Intl.NumberFormat(undefined, { maximumFractionDigits: 1 })
const smallHours = new Intl.NumberFormat(undefined, { maximumFractionDigits: 2 })

/** "1,240.5 h"; two decimals below ten hours, where they still matter. */
export function formatHours(value: number): string {
  return `${(value < 10 ? smallHours : hours).format(value)} h`
}

const exactHours = new Intl.NumberFormat(undefined, {
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
})

/** Always two decimals, so the numbers in a table column line up. */
export function formatExactHours(value: number): string {
  return `${exactHours.format(value)} h`
}

/** "$76,519": an estimate for a whole period needs no cents. */
export function formatRoundedMoney(value: number, currency: string | undefined): string {
  return new Intl.NumberFormat(undefined, {
    ...(currency ? { style: 'currency', currency } : {}),
    maximumFractionDigits: 0,
  }).format(value)
}

/** "Oct 2026" from "2026-10". */
export function formatMonth(month: string, style: 'short' | 'withYear' = 'withYear'): string {
  const [year, number] = month.split('-').map(Number)
  return new Intl.DateTimeFormat(undefined, {
    month: 'short',
    year: style === 'withYear' ? 'numeric' : undefined,
  }).format(new Date(year, number - 1, 1))
}
