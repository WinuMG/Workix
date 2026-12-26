import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { apiProblem, page, renderRoutes, signIn } from '../test/utils'
import { mockWorkOrderPages, pickOption, workOrder } from '../workorders/testData'
import { workOrdersApi } from '../workorders/workOrdersApi'
import { failuresApi, type FailureReport } from './failuresApi'
import { report } from './testData'

const waiting = report()
const repaired = report({
  id: 'fr-2',
  number: 8,
  numberLabel: 'FR-000008',
  symptoms: 'Oil leak',
  category: 'HYDRAULIC',
  status: 'IN_REPAIR',
  investigation: 'NOT_REQUIRED',
})

/** Answers like the server: only the reports with one of the asked statuses. */
function mockList(reports: FailureReport[] = [waiting, repaired]) {
  return vi
    .spyOn(failuresApi, 'list')
    .mockImplementation(async ({ status = [] } = {}) =>
      page(reports.filter((item) => status.length === 0 || status.includes(item.status))),
    )
}

beforeEach(() => mockWorkOrderPages())

describe('the failures list', () => {
  it('shows every breakdown with its status and what still blocks it', async () => {
    mockList()
    await signIn([Permission.FAILURE_READ])
    renderRoutes(routes, '/failures')

    const severe = (await screen.findByText('Loud knocking')).closest('tr')!
    expect(within(severe).getByText('Reported')).toBeInTheDocument()
    expect(within(severe).getByText('Needs an investigation')).toBeInTheDocument()
    expect(within(severe).getByText('WO-000009')).toBeInTheDocument()
    const minor = screen.getByText('Oil leak').closest('tr')!
    expect(within(minor).getByText('In repair')).toBeInTheDocument()
    expect(within(minor).queryByText('Needs an investigation')).not.toBeInTheDocument()
  })

  it('filters by status from a tile and keeps the filter in the address', async () => {
    mockList()
    await signIn([Permission.FAILURE_READ])
    const { router } = renderRoutes(routes, '/failures?page=2')
    await screen.findByText('Loud knocking')

    await userEvent.click(screen.getByRole('button', { name: /in repair/i }))

    await waitFor(() => expect(screen.queryByText('Loud knocking')).not.toBeInTheDocument())
    expect(screen.getByText('Oil leak')).toBeInTheDocument()
    expect(router.state.location.search).toBe('?status=IN_REPAIR')

    // The same tile again takes the filter off.
    await userEvent.click(screen.getByRole('button', { name: /in repair/i }))
    expect(await screen.findByText('Loud knocking')).toBeInTheDocument()
  })

  it('filters by category', async () => {
    const list = mockList()
    await signIn([Permission.FAILURE_READ])
    renderRoutes(routes, '/failures')

    await userEvent.click(await screen.findByLabelText('Category'))
    await pickOption('Hydraulic')

    await waitFor(() =>
      expect(list).toHaveBeenCalledWith(expect.objectContaining({ category: ['HYDRAULIC'] })),
    )
  })

  it('says so when nothing matches', async () => {
    mockList([])
    await signIn([Permission.FAILURE_READ])
    renderRoutes(routes, '/failures?status=CLOSED')

    expect(await screen.findByText('No breakdowns match these filters.')).toBeInTheDocument()
  })

  it('is closed to people who may not read failures', async () => {
    await signIn([Permission.BREAKDOWN_REPORT])
    renderRoutes(routes, '/failures')

    expect(await screen.findByText('No access')).toBeInTheDocument()
  })
})

describe('one failure', () => {
  function currentStep() {
    return document.querySelector('.ant-steps-item-active')
  }

  it('opens from the list and shows where the repair is', async () => {
    mockList()
    vi.spyOn(failuresApi, 'get').mockResolvedValue(repaired)
    await signIn([Permission.FAILURE_READ, Permission.WORK_ORDER_READ])
    const { router } = renderRoutes(routes, '/failures')

    await userEvent.click(await screen.findByText('Oil leak'))

    expect(
      await screen.findByRole('heading', { name: '200 t hydraulic press' }),
    ).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/failures/fr-2')
    expect(currentStep()).toHaveTextContent('In repair')
    expect(screen.getByRole('link', { name: 'WO-000009' })).toHaveAttribute(
      'href',
      '/work-orders/wo-9',
    )
    expect(screen.queryByText('This breakdown needs an investigation')).not.toBeInTheDocument()
  })

  it('explains why a repaired breakdown is not closed', async () => {
    vi.spyOn(failuresApi, 'get').mockResolvedValue(
      report({ status: 'RESOLVED', workOrder: { ...waiting.workOrder!, status: 'CLOSED' } }),
    )
    await signIn([Permission.FAILURE_READ])
    renderRoutes(routes, '/failures/fr-1')

    expect(await screen.findByText('This breakdown needs an investigation')).toBeInTheDocument()
    expect(currentStep()).toHaveTextContent('Resolved')
    // Without access to work orders the number is not a link.
    expect(screen.queryByRole('link', { name: 'WO-000009' })).not.toBeInTheDocument()
  })

  it('says when the repair was cancelled', async () => {
    vi.spyOn(failuresApi, 'get').mockResolvedValue(
      report({
        investigation: 'NOT_REQUIRED',
        workOrder: { ...waiting.workOrder!, status: 'CANCELLED' },
      }),
    )
    await signIn([Permission.FAILURE_READ])
    renderRoutes(routes, '/failures/fr-1')

    expect(await screen.findByText('The repair was cancelled')).toBeInTheDocument()
  })

  it('shows a not found page for an unknown report', async () => {
    vi.spyOn(failuresApi, 'get').mockRejectedValue(apiProblem(404, 'NOT_FOUND', 'Not found'))
    await signIn([Permission.FAILURE_READ])
    renderRoutes(routes, '/failures/nope')

    expect(await screen.findByText('Breakdown report not found')).toBeInTheDocument()
  })

  it('is linked from its work order', async () => {
    vi.spyOn(failuresApi, 'get').mockResolvedValue(waiting)
    vi.mocked(workOrdersApi.get).mockResolvedValue(workOrder({ failureReportId: 'fr-1' }))
    await signIn([Permission.WORK_ORDER_READ, Permission.FAILURE_READ])
    renderRoutes(routes, '/work-orders/wo-1')

    expect(await screen.findByRole('link', { name: 'FR-000007' })).toHaveAttribute(
      'href',
      '/failures/fr-1',
    )
  })
})
