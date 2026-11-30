import { apiClient } from '../api/client'
import type { PageParams, PageResponse } from '../api/types'
import type { Tone } from '../admin/ui/tones'
import type { EquipmentStatus } from '../equipment/equipmentApi'

export type WorkOrderStatus =
  'OPEN' | 'ASSIGNED' | 'IN_PROGRESS' | 'ON_HOLD' | 'COMPLETED' | 'CLOSED' | 'CANCELLED'
export type WorkOrderPriority = 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL'
export type WorkOrderType = 'PREVENTIVE' | 'CORRECTIVE'
export type WorkOrderSource = 'MANUAL' | 'BREAKDOWN' | 'SCHEDULE'
export type HistoryAction =
  | 'CREATED'
  | 'ASSIGNED'
  | 'REASSIGNED'
  | 'STARTED'
  | 'HELD'
  | 'RESUMED'
  | 'COMPLETED'
  | 'VERIFIED'
  | 'REJECTED'
  | 'CANCELLED'

export const STATUS: Record<WorkOrderStatus, { label: string; tone: Tone }> = {
  OPEN: { label: 'Open', tone: 'accent' },
  ASSIGNED: { label: 'Assigned', tone: 'accent' },
  IN_PROGRESS: { label: 'In progress', tone: 'warning' },
  ON_HOLD: { label: 'On hold', tone: 'serious' },
  COMPLETED: { label: 'Completed', tone: 'good' },
  CLOSED: { label: 'Closed', tone: 'neutral' },
  CANCELLED: { label: 'Cancelled', tone: 'neutral' },
}

/** In lifecycle order, for filters. */
export const STATUSES: WorkOrderStatus[] = [
  'OPEN',
  'ASSIGNED',
  'IN_PROGRESS',
  'ON_HOLD',
  'COMPLETED',
  'CLOSED',
  'CANCELLED',
]

/** The work that is still to be done: what the list shows unless a status is picked. */
export const UNFINISHED: WorkOrderStatus[] = ['OPEN', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD']

/** Technicians can be (re)assigned while the work is not done yet (FR-04). */
export const ASSIGNABLE: WorkOrderStatus[] = UNFINISHED

/** The plan (instructions, checklist, priority) can change until the work starts. */
export const PLANNABLE: WorkOrderStatus[] = ['OPEN', 'ASSIGNED']

/** Highest first, the order the list sorts in (FR-07). */
export const PRIORITIES: WorkOrderPriority[] = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW']

export const PRIORITY: Record<WorkOrderPriority, { label: string; tone: Tone; hint: string }> = {
  CRITICAL: { label: 'Critical', tone: 'critical', hint: 'Safety risk or the plant is stopped' },
  HIGH: { label: 'High', tone: 'serious', hint: 'A line is stopped or soon will be' },
  MEDIUM: { label: 'Medium', tone: 'warning', hint: 'Reduced output or degraded function' },
  LOW: { label: 'Low', tone: 'neutral', hint: 'Can wait for a convenient time' },
}

export const TYPE: Record<WorkOrderType, { label: string; hint: string }> = {
  CORRECTIVE: { label: 'Corrective', hint: 'Repair an existing problem or failure' },
  PREVENTIVE: { label: 'Preventive', hint: 'Planned work that lowers the risk of failure' },
}

export const SOURCE: Record<WorkOrderSource, string> = {
  MANUAL: 'Created by hand',
  BREAKDOWN: 'From a breakdown report',
  SCHEDULE: 'From a maintenance schedule',
}

export const ACTION: Record<HistoryAction, string> = {
  CREATED: 'Created',
  ASSIGNED: 'Assigned',
  REASSIGNED: 'Reassigned',
  STARTED: 'Started',
  HELD: 'Put on hold',
  RESUMED: 'Resumed',
  COMPLETED: 'Completed',
  VERIFIED: 'Verified and closed',
  REJECTED: 'Sent back for rework',
  CANCELLED: 'Cancelled',
}

/** A user named on a work order. `fullName` is missing only if the user can no longer be found. */
export interface PersonReference {
  id: string
  fullName: string | null
  active: boolean
}

export interface EquipmentReference {
  id: string
  assetCode: string
  name: string
  status: EquipmentStatus
}

/** A row of the work order list. */
export interface WorkOrderSummary {
  id: string
  number: number
  /** For example `WO-000042`. */
  numberLabel: string
  title: string
  type: WorkOrderType
  source: WorkOrderSource
  status: WorkOrderStatus
  priority: WorkOrderPriority
  /** Calculated by the priority engine; empty until it has scored the order. */
  priorityScore: number | null
  /** `YYYY-MM-DD`. */
  dueDate: string | null
  equipment: EquipmentReference | null
  leadTechnician: PersonReference | null
  createdAt: string
  updatedAt: string
  version: number
}

export type TaskResult = 'DONE' | 'NOT_DONE' | 'NOT_APPLICABLE'

export const TASK_RESULT: Record<TaskResult, { label: string; tone: Tone }> = {
  DONE: { label: 'Done', tone: 'good' },
  NOT_DONE: { label: 'Not done', tone: 'critical' },
  NOT_APPLICABLE: { label: 'Not applicable', tone: 'neutral' },
}

export interface WorkOrderTask {
  id: string
  position: number
  description: string
  result: TaskResult | null
  resultNote: string | null
  completedBy: PersonReference | null
  completedAt: string | null
}

export type HoldReason =
  'WAITING_FOR_PARTS' | 'WAITING_FOR_PRODUCTION_WINDOW' | 'WAITING_FOR_ACCESS' | 'OTHER'

export const HOLD_REASON: Record<HoldReason, string> = {
  WAITING_FOR_PARTS: 'Waiting for parts',
  WAITING_FOR_PRODUCTION_WINDOW: 'Waiting for a production window',
  WAITING_FOR_ACCESS: 'Waiting for access',
  OTHER: 'Other',
}

/** Where the work stands (FR-04). */
export interface Execution {
  estimatedMinutes: number | null
  /** Time spent in progress so far, holds excluded: the actual duration once completed. */
  workedMinutes: number
  laborHours: number
  startedAt: string | null
  holdReason: HoldReason | null
  holdNote: string | null
  completedAt: string | null
  workNotes: string | null
  partsUsed: string | null
  verifiedBy: PersonReference | null
  verifiedAt: string | null
  closedAt: string | null
  cancelledAt: string | null
  cancellationReason: string | null
}

export interface LaborEntry {
  id: string
  technician: PersonReference
  /** `YYYY-MM-DD`. */
  workDate: string
  hours: number
  notes: string | null
  recordedBy: PersonReference
  createdAt: string
}

export interface ProgressNote {
  id: string
  author: PersonReference
  text: string
  at: string
}

export interface HistoryEntry {
  id: string
  sequence: number
  action: HistoryAction
  fromStatus: WorkOrderStatus | null
  toStatus: WorkOrderStatus
  reason: string | null
  /** Empty when the system made the change. */
  changedBy: PersonReference | null
  leadTechnician: PersonReference | null
  /** The lead that was replaced, on a reassignment that changed the lead. */
  previousLeadTechnician: PersonReference | null
  /** The helpers after the change. */
  helpers: PersonReference[]
  at: string
}

export interface WorkOrder extends WorkOrderSummary {
  description: string | null
  maintenanceInstructions: string | null
  failureReportId: string | null
  scheduleId: string | null
  helpers: PersonReference[]
  tasks: WorkOrderTask[]
  execution: Execution
  labor: LaborEntry[]
  notes: ProgressNote[]
  history: HistoryEntry[]
  /** Empty when the system created the order. */
  createdBy: PersonReference | null
}

/** Someone a work order can be assigned to. */
export interface Technician {
  id: string
  fullName: string
  email: string
}

export interface WorkOrderFilter extends PageParams {
  q?: string
  status?: WorkOrderStatus[]
  priority?: WorkOrderPriority[]
  type?: WorkOrderType[]
  equipmentId?: string
  technicianId?: string
  /** `YYYY-MM-DD`. */
  dueFrom?: string
  dueTo?: string
}

/** What is planned for an order: what to do, how, how urgent, by when, and the checklist. */
export interface WorkOrderPlanRequest {
  title: string
  description: string | null
  maintenanceInstructions: string | null
  priority: WorkOrderPriority
  dueDate: string | null
  estimatedMinutes: number | null
  tasks: string[]
}

export interface AssignmentRequest {
  leadTechnicianId: string
  helperIds: string[]
}

export interface CreateWorkOrderRequest extends WorkOrderPlanRequest {
  equipmentId: string
  type: WorkOrderType
  /** Assign straight away; `null` leaves the order open. */
  assignment: AssignmentRequest | null
}

/** Today in the browser's calendar, `YYYY-MM-DD`, to tell overdue orders. */
export function today(): string {
  const now = new Date()
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`
}

/** Not finished and past its due date. */
export function isOverdue(order: Pick<WorkOrderSummary, 'dueDate' | 'status'>): boolean {
  return order.dueDate !== null && UNFINISHED.includes(order.status) && order.dueDate < today()
}

/** A person's name, or a note when the user can no longer be found; deactivated users are marked. */
export function personName(person: PersonReference | null): string {
  if (!person) {
    return 'System'
  }
  const name = person.fullName ?? 'Unknown user'
  return person.active ? name : `${name} (deactivated)`
}

/** Repeated parameters as `status=A&status=B`, the way the API reads lists. */
const repeatLists = { indexes: null }

export const workOrdersApi = {
  async list(filter: WorkOrderFilter): Promise<PageResponse<WorkOrderSummary>> {
    return (
      await apiClient.get<PageResponse<WorkOrderSummary>>('/work-orders', {
        params: filter,
        paramsSerializer: repeatLists,
      })
    ).data
  },

  async get(id: string): Promise<WorkOrder> {
    return (await apiClient.get<WorkOrder>(`/work-orders/${id}`)).data
  },

  async create(request: CreateWorkOrderRequest): Promise<WorkOrder> {
    return (await apiClient.post<WorkOrder>('/work-orders', request)).data
  },

  async update(
    id: string,
    request: WorkOrderPlanRequest & { version: number },
  ): Promise<WorkOrder> {
    return (await apiClient.put<WorkOrder>(`/work-orders/${id}`, request)).data
  },

  async assign(
    id: string,
    request: AssignmentRequest & { reason: string | null; version: number },
  ): Promise<WorkOrder> {
    return (await apiClient.post<WorkOrder>(`/work-orders/${id}/assign`, request)).data
  },

  async technicians(): Promise<Technician[]> {
    return (await apiClient.get<Technician[]>('/work-orders/technicians')).data
  },

  /** A lifecycle action: start, resume and verify need only the version; the others take more. */
  async act(
    id: string,
    action: LifecycleAction,
    body: Record<string, unknown> & { version: number },
  ): Promise<WorkOrder> {
    return (await apiClient.post<WorkOrder>(`/work-orders/${id}/${action}`, body)).data
  },

  async recordTaskResult(
    id: string,
    taskId: string,
    request: { result: TaskResult; note: string | null; version: number },
  ): Promise<WorkOrder> {
    return (await apiClient.put<WorkOrder>(`/work-orders/${id}/tasks/${taskId}/result`, request))
      .data
  },

  async addLabor(
    id: string,
    request: { technicianId: string | null; workDate: string; hours: number; notes: string | null },
  ): Promise<WorkOrder> {
    return (await apiClient.post<WorkOrder>(`/work-orders/${id}/labor`, request)).data
  },

  async removeLabor(id: string, laborId: string): Promise<WorkOrder> {
    return (await apiClient.delete<WorkOrder>(`/work-orders/${id}/labor/${laborId}`)).data
  },

  async addNote(id: string, text: string): Promise<WorkOrder> {
    return (await apiClient.post<WorkOrder>(`/work-orders/${id}/notes`, { text })).data
  },
}

export type LifecycleAction =
  'start' | 'hold' | 'resume' | 'complete' | 'verify' | 'reject' | 'cancel'

/** "1 h 25 min", "45 min". */
export function formatMinutes(minutes: number): string {
  const hours = Math.floor(minutes / 60)
  const rest = minutes % 60
  if (hours === 0) {
    return `${rest} min`
  }
  return rest === 0 ? `${hours} h` : `${hours} h ${rest} min`
}
