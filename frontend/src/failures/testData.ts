import type { FailureReport } from './failuresApi'

/** A severe breakdown that was just reported. */
export function report(overrides: Partial<FailureReport> = {}): FailureReport {
  return {
    id: 'fr-1',
    number: 7,
    numberLabel: 'FR-000007',
    equipment: {
      id: 'eq-1',
      assetCode: 'PRS-01',
      name: '200 t hydraulic press',
      status: 'RUNNING',
    },
    component: null,
    failedAt: '2026-11-02T07:45:00Z',
    symptoms: 'Loud knocking',
    equipmentStopped: true,
    category: 'MECHANICAL',
    status: 'REPORTED',
    investigation: 'OPEN',
    reported: { severity: 4, productionImpact: 4, safetyRisk: 3 },
    ratings: { severity: 4, productionImpact: 4, safetyRisk: 3 },
    reportedBy: { id: 'user-sam', fullName: 'Sam Supervisor', active: true },
    confirmedBy: null,
    confirmedAt: null,
    workOrder: {
      id: 'wo-9',
      numberLabel: 'WO-000009',
      status: 'OPEN',
      priority: 'HIGH',
      priorityScore: 4.05,
    },
    createdAt: '2026-11-02T08:00:00Z',
    updatedAt: '2026-11-02T08:00:00Z',
    version: 0,
    ...overrides,
  }
}
