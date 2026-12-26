import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { vi } from 'vitest'
import { equipmentApi } from '../equipment/equipmentApi'
import { equipment } from '../equipment/testData'
import { page } from '../test/utils'
import { priorityApi, type PriorityBreakdown } from './priorityApi'
import {
  workOrdersApi,
  type PersonReference,
  type Technician,
  type WorkOrder,
  type WorkOrderSummary,
} from './workOrdersApi'

export const ravi: PersonReference = { id: 'user-ravi', fullName: 'Ravi Perera', active: true }
export const nimal: PersonReference = { id: 'user-nimal', fullName: 'Nimal Silva', active: true }
export const maya: PersonReference = { id: 'user-maya', fullName: 'Maya Manager', active: true }

export const technicians: Technician[] = [
  { id: ravi.id, fullName: 'Ravi Perera', email: 'ravi@example.com' },
  { id: nimal.id, fullName: 'Nimal Silva', email: 'nimal@example.com' },
  { id: 'user-kamal', fullName: 'Kamal Fernando', email: 'kamal@example.com' },
]

export function summary(overrides: Partial<WorkOrderSummary> = {}): WorkOrderSummary {
  return {
    id: 'wo-1',
    number: 42,
    numberLabel: 'WO-000042',
    title: 'Replace main bearing',
    type: 'CORRECTIVE',
    source: 'MANUAL',
    status: 'ASSIGNED',
    priority: 'HIGH',
    priorityScore: null,
    dueDate: '2099-11-20',
    equipment: {
      id: 'eq-1',
      assetCode: 'PRS-01',
      name: '200 t hydraulic press',
      status: 'RUNNING',
    },
    leadTechnician: ravi,
    createdAt: '2026-11-01T08:00:00Z',
    updatedAt: '2026-11-01T09:00:00Z',
    version: 2,
    ...overrides,
  }
}

export function workOrder(overrides: Partial<WorkOrder> = {}): WorkOrder {
  return {
    ...summary(),
    description: 'Grinding noise from the drive side',
    maintenanceInstructions: 'Lock out the main isolator.\nUse the bearing puller.',
    failureReportId: null,
    scheduleId: null,
    helpers: [nimal],
    tasks: [
      {
        id: 't-1',
        position: 0,
        description: 'Isolate power',
        result: null,
        resultNote: null,
        completedBy: null,
        completedAt: null,
      },
      {
        id: 't-2',
        position: 1,
        description: 'Replace bearing',
        result: null,
        resultNote: null,
        completedBy: null,
        completedAt: null,
      },
    ],
    history: [
      {
        id: 'h-1',
        sequence: 1,
        action: 'CREATED',
        fromStatus: null,
        toStatus: 'OPEN',
        reason: null,
        changedBy: maya,
        leadTechnician: null,
        previousLeadTechnician: null,
        helpers: [],
        at: '2026-11-01T08:00:00Z',
      },
      {
        id: 'h-2',
        sequence: 2,
        action: 'ASSIGNED',
        fromStatus: 'OPEN',
        toStatus: 'ASSIGNED',
        reason: null,
        changedBy: maya,
        leadTechnician: ravi,
        previousLeadTechnician: null,
        helpers: [nimal],
        at: '2026-11-01T09:00:00Z',
      },
    ],
    execution: {
      estimatedMinutes: 90,
      workedMinutes: 0,
      laborHours: 0,
      startedAt: null,
      holdReason: null,
      holdNote: null,
      completedAt: null,
      workNotes: null,
      partsUsed: null,
      verifiedBy: null,
      verifiedAt: null,
      closedAt: null,
      cancelledAt: null,
      cancellationReason: null,
    },
    labor: [],
    notes: [],
    createdBy: maya,
    ...overrides,
  }
}

/**
 * The priority breakdown of the FR-07 worked example: C 5, S 4, I 4, R 3, U 5 with the default weights is 4.05 High.
 */
export function priorityBreakdown(overrides: Partial<PriorityBreakdown> = {}): PriorityBreakdown {
  return {
    workOrderId: 'wo-1',
    numberLabel: 'WO-000042',
    status: 'ASSIGNED',
    priority: 'HIGH',
    overridden: false,
    version: 2,
    calculation: {
      score: 4.05,
      scorePriority: 'HIGH',
      safetyMinimum: null,
      priority: 'HIGH',
      raisedBySafety: false,
      algorithmVersion: 'PRI-1.0',
      cause: 'WORK_ORDER_CREATED',
      calculatedAt: '2026-11-01T08:00:00Z',
      factors: [
        { factor: 'CRITICALITY', rating: 5, weight: 0.2, contribution: 1 },
        { factor: 'SEVERITY', rating: 4, weight: 0.25, contribution: 1 },
        { factor: 'IMPACT', rating: 4, weight: 0.2, contribution: 0.8 },
        { factor: 'SAFETY', rating: 3, weight: 0.25, contribution: 0.75 },
        { factor: 'URGENCY', rating: 5, weight: 0.1, contribution: 0.5 },
      ],
    },
    override: null,
    ...overrides,
  }
}

/** The calls every work order page makes. */
export function mockWorkOrderPages(items: WorkOrderSummary[] = [summary()]) {
  vi.spyOn(workOrdersApi, 'list').mockResolvedValue(page(items))
  vi.spyOn(workOrdersApi, 'get').mockResolvedValue(workOrder())
  vi.spyOn(workOrdersApi, 'technicians').mockResolvedValue(technicians)
  vi.spyOn(equipmentApi, 'list').mockResolvedValue(page([equipment()]))
  vi.spyOn(equipmentApi, 'get').mockResolvedValue(equipment())
  // Orders without a score have a priority set by hand: no calculation to show.
  vi.spyOn(priorityApi, 'get').mockResolvedValue(priorityBreakdown({ calculation: null }))
}

/**
 * Clicks an option of the select dropdown opened last. A chosen value of a multiple select shows a tag with the
 * same title, so options are told apart by their class; an earlier dropdown may still be in the page while it
 * closes, so the last one wins.
 */
export async function pickOption(title: string) {
  const option = (await screen.findAllByTitle(title))
    .filter((element) => element.classList.contains('ant-select-item-option'))
    .at(-1)
  if (!option) {
    throw new Error(`No open dropdown option titled "${title}"`)
  }
  await userEvent.click(option)
}
