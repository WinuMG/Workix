import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { apiProblem, renderRoutes, signIn } from '../test/utils'
import { recommendationsApi } from './recommendationsApi'
import { lowStock, mockRecommendationPages, recommendation } from './testData'

const manager = [
  Permission.RECOMMENDATION_READ,
  Permission.RECOMMENDATION_REVIEW,
  Permission.EQUIPMENT_READ,
  Permission.FAILURE_READ,
  Permission.WORK_ORDER_READ,
]
const storekeeper = [
  Permission.RECOMMENDATION_READ,
  Permission.INVENTORY_READ,
  Permission.INVENTORY_MANAGE,
]

beforeEach(() => mockRecommendationPages([recommendation(), lowStock]))

describe('the recommendation list', () => {
  it('shows what is recommended about what, for everything not finished', async () => {
    await signIn(manager)
    renderRoutes(routes, '/recommendations')

    const row = (await screen.findByText('REC-000001')).closest('tr')!
    expect(within(row).getByText('Investigate the root cause')).toBeInTheDocument()
    expect(within(row).getByText('3 hydraulic failures within 30 days.')).toBeInTheDocument()
    expect(within(row).getByRole('link', { name: '200 t hydraulic press' })).toHaveAttribute(
      'href',
      '/equipment/eq-1',
    )
    expect(within(row).getByText('Critical')).toBeInTheDocument()
    expect(recommendationsApi.list).toHaveBeenCalledWith(
      expect.objectContaining({ status: ['PENDING_REVIEW', 'ACCEPTED', 'IN_PROGRESS'] }),
    )
  })

  it('opens the evidence of a row, with links to the records behind it', async () => {
    await signIn(manager)
    renderRoutes(routes, '/recommendations')

    await userEvent.click(await screen.findByText('3 hydraulic failures within 30 days.'))

    expect(await screen.findByText('Hydraulic failures')).toBeInTheDocument()
    expect(screen.getByText('30 days')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'FR-000007' })).toHaveAttribute(
      'href',
      '/failures/fr-7',
    )
  })

  it('filters by what a tile counts', async () => {
    await signIn(manager)
    renderRoutes(routes, '/recommendations')

    await userEvent.click(await screen.findByRole('button', { name: /urgent/i }))

    await waitFor(() =>
      expect(recommendationsApi.list).toHaveBeenLastCalledWith(
        expect.objectContaining({ status: ['PENDING_REVIEW'], priority: ['CRITICAL', 'HIGH'] }),
      ),
    )
  })

  it('offers no decision to someone who may only read', async () => {
    mockRecommendationPages([recommendation({ mayReview: false })])
    await signIn([Permission.RECOMMENDATION_READ])
    renderRoutes(routes, '/recommendations')

    expect(await screen.findByText('REC-000001')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /accept rec/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /reject rec/i })).not.toBeInTheDocument()
    // Nor links to pages they cannot open.
    expect(screen.queryByRole('link', { name: '200 t hydraulic press' })).not.toBeInTheDocument()
  })
})

describe('deciding a recommendation', () => {
  it('accepts it with a note and says which work it started', async () => {
    const accept = vi.spyOn(recommendationsApi, 'accept').mockResolvedValue(
      recommendation({
        status: 'IN_PROGRESS',
        actions: [
          {
            id: 'act-1',
            type: 'INVESTIGATION',
            targetId: 'inv-3',
            numberLabel: 'INV-000003',
            workStatus: 'OPEN',
            status: 'OPEN',
            finishedAt: null,
          },
        ],
      }),
    )
    await signIn(manager)
    renderRoutes(routes, '/recommendations')

    await userEvent.click(await screen.findByRole('button', { name: 'Accept REC-000001' }))
    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).getByText(/an investigation is opened/i)).toBeInTheDocument()
    await userEvent.type(within(dialog).getByLabelText('Note (optional)'), ' Before the audit ')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Accept recommendation' }))

    await waitFor(() =>
      expect(accept).toHaveBeenCalledWith('rec-1', { note: 'Before the audit', version: 2 }),
    )
    expect(await screen.findByText('REC-000001 accepted: see INV-000003.')).toBeInTheDocument()
  })

  it('rejects it only with a reason', async () => {
    const reject = vi
      .spyOn(recommendationsApi, 'reject')
      .mockResolvedValue(recommendation({ status: 'REJECTED' }))
    await signIn(manager)
    renderRoutes(routes, '/recommendations')

    await userEvent.click(await screen.findByRole('button', { name: 'Reject REC-000001' }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Reject recommendation' }))
    expect(await within(dialog).findByText('Say why it is not followed.')).toBeInTheDocument()
    expect(reject).not.toHaveBeenCalled()

    await userEvent.type(within(dialog).getByLabelText('Reason'), 'Replaced next week')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Reject recommendation' }))
    await waitFor(() =>
      expect(reject).toHaveBeenCalledWith('rec-1', { reason: 'Replaced next week', version: 2 }),
    )
  })

  it('says so when the problem was solved in the meantime', async () => {
    vi.spyOn(recommendationsApi, 'accept').mockRejectedValue(
      apiProblem(422, 'PROBLEM_ALREADY_SOLVED', 'The problem was solved in the meantime.'),
    )
    await signIn(manager)
    renderRoutes(routes, '/recommendations')

    await userEvent.click(await screen.findByRole('button', { name: 'Accept REC-000001' }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Accept recommendation' }))

    expect(
      await within(dialog).findByText('The problem was solved in the meantime.'),
    ).toBeInTheDocument()
  })
})

describe('one recommendation', () => {
  it('shows the decision and the work it led to', async () => {
    mockRecommendationPages([
      recommendation({
        rule: 'PM_OVERDUE',
        status: 'IN_PROGRESS',
        mayReview: false,
        reviewedAt: '2026-12-03T08:00:00Z',
        reviewedBy: { id: 'user-1', fullName: 'Mara Manager' },
        reviewNote: 'On Saturday',
        actions: [
          {
            id: 'act-1',
            type: 'WORK_ORDER',
            targetId: 'wo-9',
            numberLabel: 'WO-000009',
            workStatus: 'ASSIGNED',
            status: 'OPEN',
            finishedAt: null,
          },
        ],
      }),
    ])
    await signIn(manager)
    renderRoutes(routes, '/recommendations/rec-1')

    expect(await screen.findByText(/accepted by mara manager/i)).toBeInTheDocument()
    expect(screen.getByText('“On Saturday”')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'WO-000009' })).toHaveAttribute(
      'href',
      '/work-orders/wo-9',
    )
    expect(screen.getByText('Assigned')).toBeInTheDocument()
  })

  it('lets an inventory manager acknowledge a low critical spare', async () => {
    mockRecommendationPages([lowStock])
    await signIn(storekeeper)
    renderRoutes(routes, '/recommendations/rec-2')

    await userEvent.click(await screen.findByRole('button', { name: 'Accept REC-000002' }))
    expect(
      await screen.findByText(/confirms that you are taking care of the stock/i),
    ).toBeInTheDocument()
  })

  it('says when it cannot be found', async () => {
    vi.mocked(recommendationsApi.get).mockRejectedValue(
      apiProblem(404, 'RESOURCE_NOT_FOUND', 'Not found'),
    )
    await signIn(manager)
    renderRoutes(routes, '/recommendations/nope')

    expect(await screen.findByText('Recommendation not found')).toBeInTheDocument()
  })
})
