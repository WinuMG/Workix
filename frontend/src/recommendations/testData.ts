import { vi } from 'vitest'
import { page } from '../test/utils'
import { recommendationsApi, type Recommendation } from './recommendationsApi'

export function recommendation(overrides: Partial<Recommendation> = {}): Recommendation {
  return {
    id: 'rec-1',
    numberLabel: 'REC-000001',
    rule: 'REPEAT_FAILURE',
    subject: { type: 'EQUIPMENT', id: 'eq-1', code: 'PRS-01', name: '200 t hydraulic press' },
    priority: 'CRITICAL',
    status: 'PENDING_REVIEW',
    summary: '3 hydraulic failures within 30 days.',
    evidence: {
      metrics: [{ label: 'Hydraulic failures', value: 3, unit: null }],
      thresholds: [
        { label: 'Failures of the same kind', value: 3, unit: null },
        { label: 'Within', value: 30, unit: 'days' },
      ],
      records: [
        {
          type: 'FAILURE_REPORT',
          id: 'fr-7',
          label: 'FR-000007',
          note: 'Hydraulic',
          at: '2026-12-01T08:00:00Z',
        },
      ],
    },
    generatedAt: '2026-12-02T02:00:00Z',
    evidenceUpdatedAt: '2026-12-02T02:00:00Z',
    reviewedAt: null,
    reviewedBy: null,
    reviewNote: null,
    closedAt: null,
    closingNote: null,
    actions: [],
    mayReview: true,
    version: 2,
    ...overrides,
  }
}

export const lowStock = recommendation({
  id: 'rec-2',
  numberLabel: 'REC-000002',
  rule: 'CRITICAL_STOCK_LOW',
  subject: { type: 'SPARE_PART', id: 'part-1', code: 'BRG-6204', name: 'Ball bearing 6204' },
  priority: 'HIGH',
  summary: 'Only 1 EA available, the minimum is 5 EA.',
  evidence: {
    metrics: [{ label: 'Available', value: 1, unit: 'EA' }],
    thresholds: [{ label: 'Minimum stock', value: 5, unit: 'EA' }],
    records: [
      { type: 'SPARE_PART', id: 'part-1', label: 'BRG-6204', note: 'Ball bearing 6204', at: null },
    ],
  },
})

/** The calls the recommendation pages make. */
export function mockRecommendationPages(items: Recommendation[] = [recommendation()]) {
  vi.spyOn(recommendationsApi, 'list').mockResolvedValue(page(items))
  vi.spyOn(recommendationsApi, 'get').mockResolvedValue(items[0] ?? recommendation())
  vi.spyOn(recommendationsApi, 'summary').mockResolvedValue({
    pending: 4,
    urgent: 2,
    accepted: 1,
    lastRunAt: '2026-12-02T02:00:00Z',
  })
}
