import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../api/client'
import {
  PRIORITIES,
  type PersonReference,
  type WorkOrder,
  type WorkOrderPriority,
  type WorkOrderStatus,
} from './workOrdersApi'

export type PriorityFactor = 'CRITICALITY' | 'SEVERITY' | 'IMPACT' | 'SAFETY' | 'URGENCY'

export type AssessmentCause =
  | 'WORK_ORDER_CREATED'
  | 'ASSESSMENT_CORRECTED'
  | 'EQUIPMENT_STATUS_CHANGED'
  | 'CRITICALITY_CHANGED'
  | 'DUE_DATE_APPROACHED'

/** The five FR-07 factors in formula order, with what each rating means. */
export const FACTOR: Record<PriorityFactor, { label: string; hint: string }> = {
  CRITICALITY: { label: 'Equipment criticality', hint: 'From the equipment record' },
  SEVERITY: { label: 'Failure severity', hint: 'From the breakdown report' },
  IMPACT: { label: 'Production impact', hint: 'From the breakdown report' },
  SAFETY: { label: 'Safety risk', hint: 'Confirmed by the maintenance manager' },
  URGENCY: { label: 'Urgency', hint: 'From the due date and whether the equipment is stopped' },
}

export const CAUSE: Record<AssessmentCause, string> = {
  WORK_ORDER_CREATED: 'Calculated when the order was created',
  ASSESSMENT_CORRECTED: 'Recalculated after the ratings were corrected',
  EQUIPMENT_STATUS_CHANGED: 'Recalculated when the equipment stopped or restarted',
  CRITICALITY_CHANGED: "Recalculated when the equipment's criticality changed",
  DUE_DATE_APPROACHED: 'Recalculated as the due date came closer',
}

export interface FactorContribution {
  factor: PriorityFactor
  /** 1 to 5. */
  rating: number
  /** 0 to 1; the five add up to 1. */
  weight: number
  /** Weight × rating. */
  contribution: number
}

/** The latest calculation of the priority engine (FR-07). */
export interface PriorityCalculation {
  /** 1.00 to 5.00. */
  score: number
  /** The band of the score alone. */
  scorePriority: WorkOrderPriority
  /** The lowest class the safety rating allows; empty when it forces none. */
  safetyMinimum: WorkOrderPriority | null
  /** The band, raised to the safety minimum. */
  priority: WorkOrderPriority
  raisedBySafety: boolean
  algorithmVersion: string
  cause: AssessmentCause
  calculatedAt: string
  factors: FactorContribution[]
}

export interface PriorityOverride {
  priority: WorkOrderPriority
  reason: string
  overriddenBy: PersonReference
  overriddenAt: string
}

/** A work order's priority and how it came about (US-07.2). */
export interface PriorityBreakdown {
  workOrderId: string
  numberLabel: string
  status: WorkOrderStatus
  /** What the order has now: the override (raised to the safety minimum), or else the calculated class. */
  priority: WorkOrderPriority
  overridden: boolean
  /** The work order's version, for the next change. */
  version: number
  /** Empty when the priority was set by hand. */
  calculation: PriorityCalculation | null
  override: PriorityOverride | null
}

export interface OverrideRequest {
  priority: WorkOrderPriority
  reason: string
  version: number
}

export const priorityApi = {
  async get(workOrderId: string): Promise<PriorityBreakdown> {
    return (await apiClient.get<PriorityBreakdown>(`/work-orders/${workOrderId}/priority`)).data
  },

  async override(workOrderId: string, request: OverrideRequest): Promise<PriorityBreakdown> {
    return (
      await apiClient.put<PriorityBreakdown>(
        `/work-orders/${workOrderId}/priority-override`,
        request,
      )
    ).data
  },

  async removeOverride(workOrderId: string, version: number): Promise<PriorityBreakdown> {
    return (
      await apiClient.delete<PriorityBreakdown>(`/work-orders/${workOrderId}/priority-override`, {
        params: { version },
      })
    ).data
  },
}

/** The query key of an order's breakdown: the order's version is part of it, so any change of the order reloads it. */
export function priorityQueryKey(workOrderId: string, version: number) {
  return ['work-orders', workOrderId, 'priority', version] as const
}

/** The breakdown of an order's priority, loaded once per version of the order. */
export function usePriorityBreakdown(order: WorkOrder, enabled = true) {
  return useQuery({
    queryKey: priorityQueryKey(order.id, order.version),
    queryFn: () => priorityApi.get(order.id),
    enabled,
    meta: { silent: true },
  })
}

const RANK: Record<WorkOrderPriority, number> = { LOW: 1, MEDIUM: 2, HIGH: 3, CRITICAL: 4 }

/** The classes an override may choose: none below the safety minimum (FR-07's mandatory safety rule). */
export function allowedPriorities(safetyMinimum: WorkOrderPriority | null): WorkOrderPriority[] {
  return PRIORITIES.filter((priority) => !safetyMinimum || RANK[priority] >= RANK[safetyMinimum])
}
