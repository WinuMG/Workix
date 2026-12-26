import { apiClient } from '../api/client'
import type { PageParams, PageResponse } from '../api/types'
import type { Tone } from '../admin/ui/tones'

export type Criticality = 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL'
export type EquipmentStatus = 'RUNNING' | 'STOPPED' | 'UNDER_MAINTENANCE' | 'RETIRED'
export type DowntimeCostSource = 'EQUIPMENT' | 'DEPARTMENT' | 'ORGANIZATION'

/** Lowest to highest, the order the API sorts them in. */
export const CRITICALITIES: Criticality[] = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL']

export const CRITICALITY: Record<Criticality, { label: string; tone: Tone; hint: string }> = {
  LOW: { label: 'Low', tone: 'neutral', hint: 'Little effect on production or safety' },
  MEDIUM: { label: 'Medium', tone: 'warning', hint: 'Slows production when it stops' },
  HIGH: { label: 'High', tone: 'serious', hint: 'Stops a line when it stops' },
  CRITICAL: { label: 'Critical', tone: 'critical', hint: 'Stops the plant or is a safety risk' },
}

export const STATUS: Record<EquipmentStatus, { label: string; tone: Tone }> = {
  RUNNING: { label: 'Running', tone: 'good' },
  STOPPED: { label: 'Stopped', tone: 'critical' },
  UNDER_MAINTENANCE: { label: 'Under maintenance', tone: 'warning' },
  RETIRED: { label: 'Retired', tone: 'neutral' },
}

/** Every status except retired: what "in service" means in the list. */
export const IN_SERVICE: EquipmentStatus[] = ['RUNNING', 'STOPPED', 'UNDER_MAINTENANCE']

export const COST_SOURCE: Record<DowntimeCostSource, string> = {
  EQUIPMENT: 'Own rate',
  DEPARTMENT: 'Department rate',
  ORGANIZATION: 'Organization default',
}

export interface Equipment {
  id: string
  /** Unique in the organization, upper case, for example `PRS-01`. */
  assetCode: string
  name: string
  description?: string
  category?: { id: string; name: string; active: boolean }
  manufacturer?: string
  modelNumber?: string
  serialNumber?: string
  /** `downtimeCostPerHour` is missing when the department uses the organization default. */
  department?: { id: string; name: string; downtimeCostPerHour?: number | null; active: boolean }
  /** `path` is for example "Main plant / Press shop / Line 1". */
  location?: { id: string; type: string; path: string; active: boolean }
  /** Dates are `YYYY-MM-DD`. */
  purchaseDate?: string
  installationDate?: string
  warrantyExpiry?: string
  criticality: Criticality
  status: EquipmentStatus
  /** The equipment's own rate; missing when it has none. */
  downtimeCostPerHour?: number | null
  /** The rate that applies: its own, its department's or the organization default (FR-02). */
  effectiveDowntimeCostPerHour: { perHour: number; source: DowntimeCostSource }
  /** Missing or null when the equipment has no hour meter. */
  currentMeterReading?: number | null
  retiredAt?: string
  retirementReason?: string
  createdAt: string
  updatedAt: string
  version: number
}

export interface EquipmentFilter extends PageParams {
  q?: string
  categoryId?: string
  departmentId?: string
  locationId?: string
  status?: EquipmentStatus[]
  criticality?: Criticality[]
}

export interface EquipmentRequest {
  assetCode: string
  name: string
  description: string | null
  categoryId: string | null
  manufacturer: string | null
  modelNumber: string | null
  serialNumber: string | null
  departmentId: string | null
  locationId: string | null
  purchaseDate: string | null
  installationDate: string | null
  warrantyExpiry: string | null
  criticality: Criticality
  downtimeCostPerHour: number | null
}

export interface EquipmentSummary {
  total: number
  byStatus: Record<EquipmentStatus, number>
  /** Critical equipment that is not retired. */
  criticalInService: number
}

export interface EquipmentCategory {
  id: string
  name: string
  description?: string
  active: boolean
  createdAt?: string
  updatedAt?: string
  version: number
}

export interface CategoryFilter extends PageParams {
  /** Missing: active and deactivated categories. */
  active?: boolean
}

export interface CategoryRequest {
  name: string
  description: string | null
}

/** Statuses that can be set by hand; retiring has its own action. */
export const SETTABLE_STATUSES: EquipmentStatus[] = ['RUNNING', 'STOPPED', 'UNDER_MAINTENANCE']

/** A part of a piece of equipment that can fail on its own (US-04.4). */
export interface EquipmentComponent {
  id: string
  equipmentId: string
  name: string
  manufacturer?: string
  partNumber?: string
  serialNumber?: string
  description?: string
  /** Deactivated components stay visible but cannot be named in new breakdown reports. */
  active: boolean
  createdAt: string
  updatedAt: string
  version: number
}

export interface ComponentRequest {
  name: string
  manufacturer: string | null
  partNumber: string | null
  serialNumber: string | null
  description: string | null
}

export type HistoryKind = 'WORK_ORDER' | 'BREAKDOWN' | 'DOWNTIME' | 'INVESTIGATION'

/** One record in a machine's history (US-04.2). */
export interface HistoryEntry {
  kind: HistoryKind
  /** The work order, breakdown report, investigation or downtime event. */
  id: string
  /** For example `WO-000042`; downtime has none. */
  reference: string | null
  /** For an investigation the root cause, once it is complete. */
  title: string | null
  /** Work order type, failure category or downtime reason. */
  category: string
  /** Work order, failure report or investigation status, or OPEN or CLOSED for downtime. */
  status: string
  at: string
  until: string | null
}

/** What the hour meter showed at one moment (US-04.3). */
export interface MeterReading {
  id: string
  readAt: string
  /** Hours on the meter. */
  reading: number
  /** Hours according to all meters the machine has had; subtract these, not the readings. */
  runningHours: number
  /** The first reading of a new meter. */
  meterReplaced: boolean
  note: string | null
  /** Empty for a reading that came with the equipment record. */
  recordedBy: { id: string; fullName: string } | null
  createdAt: string
}

export interface MeterReadingRequest {
  reading: number
  /** ISO instant; empty for now. */
  readAt: string | null
  meterReplaced: boolean
  note: string | null
}

/** Repeated parameters as `status=A&status=B`, the way the API reads lists. */
const repeatLists = { indexes: null }

export const equipmentApi = {
  async list(filter: EquipmentFilter): Promise<PageResponse<Equipment>> {
    return (
      await apiClient.get<PageResponse<Equipment>>('/equipment', {
        params: filter,
        paramsSerializer: repeatLists,
      })
    ).data
  },

  async summary(): Promise<EquipmentSummary> {
    return (await apiClient.get<EquipmentSummary>('/equipment/summary')).data
  },

  async get(id: string): Promise<Equipment> {
    return (await apiClient.get<Equipment>(`/equipment/${id}`)).data
  },

  /** Newest first. */
  async history(
    id: string,
    filter: PageParams & { kind?: HistoryKind[] },
  ): Promise<PageResponse<HistoryEntry>> {
    return (
      await apiClient.get<PageResponse<HistoryEntry>>(`/equipment/${id}/history`, {
        params: filter,
        paramsSerializer: repeatLists,
      })
    ).data
  },

  /** Newest first. */
  async meterReadings(id: string, params: PageParams): Promise<PageResponse<MeterReading>> {
    return (
      await apiClient.get<PageResponse<MeterReading>>(`/equipment/${id}/meter-readings`, {
        params,
      })
    ).data
  },

  async recordMeterReading(id: string, request: MeterReadingRequest): Promise<MeterReading> {
    return (await apiClient.post<MeterReading>(`/equipment/${id}/meter-readings`, request)).data
  },

  async create(
    request: EquipmentRequest & { initialMeterReading: number | null },
  ): Promise<Equipment> {
    return (await apiClient.post<Equipment>('/equipment', request)).data
  },

  async update(id: string, request: EquipmentRequest & { version: number }): Promise<Equipment> {
    return (await apiClient.put<Equipment>(`/equipment/${id}`, request)).data
  },

  async retire(id: string, reason: string, version: number): Promise<Equipment> {
    return (await apiClient.post<Equipment>(`/equipment/${id}/retire`, { reason, version })).data
  },

  /** Sets RUNNING, STOPPED or UNDER_MAINTENANCE by hand; the reason goes to the audit trail. */
  async changeStatus(
    id: string,
    status: EquipmentStatus,
    reason: string,
    version: number,
  ): Promise<Equipment> {
    return (await apiClient.post<Equipment>(`/equipment/${id}/status`, { status, reason, version }))
      .data
  },

  async categories(): Promise<EquipmentCategory[]> {
    return (
      await apiClient.get<PageResponse<EquipmentCategory>>('/equipment-categories', {
        params: { size: 100, sort: 'name,asc' },
      })
    ).data.content
  },

  async createCategory(name: string, description?: string | null): Promise<EquipmentCategory> {
    return (
      await apiClient.post<EquipmentCategory>('/equipment-categories', {
        name,
        ...(description ? { description } : {}),
      })
    ).data
  },

  async listCategories(filter: CategoryFilter): Promise<PageResponse<EquipmentCategory>> {
    return (
      await apiClient.get<PageResponse<EquipmentCategory>>('/equipment-categories', {
        params: filter,
      })
    ).data
  },

  async updateCategory(
    id: string,
    request: CategoryRequest & { version: number },
  ): Promise<EquipmentCategory> {
    return (await apiClient.put<EquipmentCategory>(`/equipment-categories/${id}`, request)).data
  },

  async deactivateCategory(id: string, version: number): Promise<EquipmentCategory> {
    return (
      await apiClient.post<EquipmentCategory>(`/equipment-categories/${id}/deactivate`, {
        version,
      })
    ).data
  },

  async activateCategory(id: string, version: number): Promise<EquipmentCategory> {
    return (
      await apiClient.post<EquipmentCategory>(`/equipment-categories/${id}/activate`, { version })
    ).data
  },

  /** Every component of the equipment, active and deactivated, by name. */
  async components(equipmentId: string, active?: boolean): Promise<EquipmentComponent[]> {
    return (
      await apiClient.get<PageResponse<EquipmentComponent>>('/equipment-components', {
        params: { equipmentId, active, size: 100, sort: 'name,asc' },
      })
    ).data.content
  },

  async createComponent(
    request: ComponentRequest & { equipmentId: string },
  ): Promise<EquipmentComponent> {
    return (await apiClient.post<EquipmentComponent>('/equipment-components', request)).data
  },

  async updateComponent(
    id: string,
    request: ComponentRequest & { version: number },
  ): Promise<EquipmentComponent> {
    return (await apiClient.put<EquipmentComponent>(`/equipment-components/${id}`, request)).data
  },

  async deactivateComponent(id: string, version: number): Promise<EquipmentComponent> {
    return (
      await apiClient.post<EquipmentComponent>(`/equipment-components/${id}/deactivate`, {
        version,
      })
    ).data
  },

  async activateComponent(id: string, version: number): Promise<EquipmentComponent> {
    return (
      await apiClient.post<EquipmentComponent>(`/equipment-components/${id}/activate`, { version })
    ).data
  },
}
