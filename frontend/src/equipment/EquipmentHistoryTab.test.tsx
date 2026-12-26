import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { apiProblem, page, renderRoutes, signIn } from '../test/utils'
import { pickOption } from '../workorders/testData'
import { equipmentApi, type HistoryEntry } from './equipmentApi'
import { equipment, mockEquipmentPages } from './testData'

const order: HistoryEntry = {
  kind: 'WORK_ORDER',
  id: 'wo-9',
  reference: 'WO-000009',
  title: 'Replace the hose',
  category: 'CORRECTIVE',
  status: 'COMPLETED',
  at: '2026-11-02T08:30:00Z',
  until: '2026-11-02T10:00:00Z',
}
const downtime: HistoryEntry = {
  kind: 'DOWNTIME',
  id: 'dt-1',
  reference: null,
  title: null,
  category: 'WAITING_FOR_PARTS',
  status: 'OPEN',
  at: '2026-11-02T07:45:00Z',
  until: null,
}
const breakdown: HistoryEntry = {
  kind: 'BREAKDOWN',
  id: 'fr-7',
  reference: 'FR-000007',
  title: 'Hydraulic leak',
  category: 'HYDRAULIC',
  status: 'REPORTED',
  at: '2026-11-02T07:45:00Z',
  until: null,
}

const EVERYTHING = [
  Permission.EQUIPMENT_READ,
  Permission.WORK_ORDER_READ,
  Permission.FAILURE_READ,
  Permission.DOWNTIME_READ,
]

beforeEach(() => {
  mockEquipmentPages()
  vi.spyOn(equipmentApi, 'get').mockResolvedValue(equipment())
})

async function openHistory() {
  renderRoutes(routes, '/equipment/eq-1')
  await userEvent.click(await screen.findByRole('tab', { name: 'History' }))
}

describe('equipment history', () => {
  it('lists work orders, downtime and breakdowns in the order of the API', async () => {
    vi.spyOn(equipmentApi, 'history').mockResolvedValue(page([order, downtime, breakdown]))
    await signIn(EVERYTHING)
    await openHistory()

    expect(await screen.findByRole('link', { name: 'WO-000009' })).toHaveAttribute(
      'href',
      '/work-orders/wo-9',
    )
    const items = [...document.querySelectorAll('.ant-timeline-item')].map(
      (item) => item.textContent,
    )
    expect(items).toHaveLength(3)
    expect(items[0]).toContain('Corrective maintenance')
    expect(items[0]).toContain('1 h 30 min')
    expect(items[1]).toContain('Waiting for parts')
    expect(items[1]).toContain('Still down')
    expect(items[2]).toContain('Hydraulic failure')
    expect(items[2]).toContain('Hydraulic leak')
  })

  it('is still there for retired equipment', async () => {
    vi.mocked(equipmentApi.get).mockResolvedValue(
      equipment({ status: 'RETIRED', retiredAt: '2026-11-10T08:00:00Z' }),
    )
    vi.spyOn(equipmentApi, 'history').mockResolvedValue(page([breakdown]))
    await signIn(EVERYTHING)
    await openHistory()

    expect(await screen.findByText('Hydraulic leak')).toBeInTheDocument()
  })

  it('filters by kind', async () => {
    const history = vi.spyOn(equipmentApi, 'history').mockResolvedValue(page([order]))
    await signIn(EVERYTHING)
    await openHistory()

    await userEvent.click(await screen.findByLabelText('Show'))
    await pickOption('Downtime')

    await waitFor(() =>
      expect(history).toHaveBeenLastCalledWith('eq-1', { kind: ['DOWNTIME'], page: 0, size: 20 }),
    )
  })

  it('loads the next page', async () => {
    const history = vi
      .spyOn(equipmentApi, 'history')
      .mockResolvedValue({ ...page([order]), totalElements: 45, totalPages: 3 })
    await signIn(EVERYTHING)
    await openHistory()

    await userEvent.click(await screen.findByRole('button', { name: 'Page 2' }))

    await waitFor(() =>
      expect(history).toHaveBeenLastCalledWith('eq-1', { kind: [], page: 1, size: 20 }),
    )
  })

  it('tells people which records their role leaves out', async () => {
    vi.spyOn(equipmentApi, 'history').mockResolvedValue(page([downtime]))
    await signIn([Permission.EQUIPMENT_READ, Permission.DOWNTIME_READ])
    await openHistory()

    expect(await screen.findByText(/Your role sees downtime/)).toBeInTheDocument()
  })

  it('asks for nothing when the role may read none of it', async () => {
    const history = vi.spyOn(equipmentApi, 'history')
    await signIn([Permission.EQUIPMENT_READ])
    await openHistory()

    expect(
      await screen.findByText('Your role cannot read work orders, breakdowns or downtime.'),
    ).toBeInTheDocument()
    expect(history).not.toHaveBeenCalled()
  })

  it('shows why the history could not be loaded', async () => {
    vi.spyOn(equipmentApi, 'history').mockRejectedValue(apiProblem(403, 'FORBIDDEN', 'Not allowed'))
    await signIn(EVERYTHING)
    await openHistory()

    expect(await screen.findByText('The history could not be loaded')).toBeInTheDocument()
  })
})
