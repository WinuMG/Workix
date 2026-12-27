import { vi } from 'vitest'
import { page, testUser } from '../test/utils'
import { mockEquipmentPages } from '../equipment/testData'
import { causesApi, type Cause } from './causesApi'
import { effectivenessApi, type Effectiveness } from './effectivenessApi'
import {
  investigationsApi,
  type CapaAction,
  type Investigation,
  type InvestigationSummary,
} from './investigationsApi'

const ravi = { id: 'user-ravi', fullName: 'Ravi Perera', active: true }
export const me = { id: testUser().id, fullName: 'Tess Technician', active: true }

export function summary(overrides: Partial<InvestigationSummary> = {}): InvestigationSummary {
  return {
    id: 'inv-1',
    numberLabel: 'INV-000001',
    status: 'IN_PROGRESS',
    trigger: 'SEVERITY',
    category: 'HYDRAULIC',
    subject: null,
    equipment: {
      id: 'eq-1',
      assetCode: 'PRS-01',
      name: '200 t hydraulic press',
      status: 'RUNNING',
    },
    investigator: ravi,
    dueDate: '2099-11-16',
    overdue: false,
    createdAt: '2026-11-02T08:00:00Z',
    version: 3,
    ...overrides,
  }
}

export function action(overrides: Partial<CapaAction> = {}): CapaAction {
  return {
    id: 'act-1',
    investigationId: 'inv-1',
    investigationNumber: 'INV-000001',
    type: 'CORRECTIVE',
    description: 'Replace the gearbox seal',
    owner: ravi,
    dueDate: '2099-12-01',
    status: 'DONE',
    overdue: false,
    startedAt: null,
    doneAt: '2026-11-03T08:00:00Z',
    doneBy: ravi,
    doneNote: null,
    verifiedAt: null,
    verifiedBy: null,
    verificationNote: null,
    ineffectiveCount: 0,
    createdAt: '2026-11-02T09:00:00Z',
    version: 2,
    ...overrides,
  }
}

export function investigation(overrides: Partial<Investigation> = {}): Investigation {
  return {
    ...summary(),
    assignedAt: '2026-11-02T08:30:00Z',
    rootCauseCategory: null,
    rootCauseSummary: null,
    completedBy: null,
    completedAt: null,
    cancellationReason: null,
    reopenedCount: 0,
    openedBy: null,
    reports: [
      {
        id: 'fr-1',
        numberLabel: 'FR-000001',
        failedAt: '2026-11-02T07:45:00Z',
        symptoms: 'Hydraulic leak',
        status: 'RESOLVED',
      },
    ],
    alert: null,
    recommendationId: null,
    whys: [
      { position: 1, question: 'Why did it leak?', answer: 'Seal worn', rootCause: false },
      { position: 2, question: 'Why worn?', answer: 'No lubrication plan', rootCause: true },
    ],
    findings: [],
    actions: [action()],
    updatedAt: '2026-11-02T09:00:00Z',
    ...overrides,
  }
}

export function effectiveness(overrides: Partial<Effectiveness> = {}): Effectiveness {
  return { state: 'NOT_COMPLETED', checkFrom: null, checkUntil: null, checks: [], ...overrides }
}

export function cause(overrides: Partial<Cause> = {}): Cause {
  return {
    id: 'cause-1',
    investigationId: 'inv-1',
    heading: 'MACHINE',
    description: 'Seal worn',
    status: 'POSSIBLE',
    reviewNote: null,
    reviewedBy: null,
    reviewedAt: null,
    createdBy: ravi,
    createdAt: '2026-11-02T08:40:00Z',
    version: 0,
    ...overrides,
  }
}

/** The calls every investigation page makes. */
export function mockInvestigationPages(items: InvestigationSummary[] = [summary()]) {
  mockEquipmentPages()
  vi.spyOn(investigationsApi, 'list').mockResolvedValue(page(items))
  vi.spyOn(investigationsApi, 'get').mockResolvedValue(investigation())
  vi.spyOn(causesApi, 'list').mockResolvedValue([])
  vi.spyOn(investigationsApi, 'summary').mockResolvedValue({
    active: 4,
    overdue: 1,
    dueThisWeek: 2,
  })
  vi.spyOn(effectivenessApi, 'get').mockResolvedValue(effectiveness())
  vi.spyOn(investigationsApi, 'investigators').mockResolvedValue([
    { id: ravi.id, fullName: ravi.fullName, email: 'ravi@example.com' },
  ])
}
