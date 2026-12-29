import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { mockEquipmentPages } from '../equipment/testData'
import { apiProblem, renderRoutes, signIn } from '../test/utils'
import { downtimeReportApi, type DowntimeReport, type Figures } from './downtimeReportApi'

const manager = [Permission.REPORT_VIEW, Permission.EQUIPMENT_READ]

function figures(planned: number, unplanned: number, events: number, cost: number): Figures {
  return {
    totalHours: planned + unplanned,
    plannedHours: planned,
    unplannedHours: unplanned,
    events,
    cost,
  }
}

function report(overrides: Partial<DowntimeReport> = {}): DowntimeReport {
  return {
    from: '2026-10-01',
    to: '2026-11-02',
    timeZone: 'Asia/Colombo',
    calculatedAt: '2026-11-02T08:00:00Z',
    total: figures(3, 4.25, 3, 265),
    byEquipment: [
      {
        equipmentId: 'eq-2',
        assetCode: 'MIX-01',
        name: 'Mixer',
        costPerHour: 60,
        costSource: 'DEPARTMENT',
        figures: figures(0, 4, 1, 240),
      },
      {
        equipmentId: 'eq-1',
        assetCode: 'PRS-01',
        name: 'Main press',
        costPerHour: 100,
        costSource: 'EQUIPMENT',
        figures: figures(3, 0.25, 2, 25),
      },
    ],
    byDepartment: [
      { departmentId: 'dep-2', name: 'Mixing', figures: figures(0, 4, 1, 240) },
      { departmentId: null, name: null, figures: figures(3, 0.25, 2, 25) },
    ],
    byFailureCategory: [
      { category: null, figures: figures(3, 4, 2, 240) },
      { category: 'HYDRAULIC', figures: figures(0, 0.25, 1, 25) },
    ],
    byMonth: [
      { month: '2026-10', figures: figures(3, 1, 2, 60) },
      { month: '2026-11', figures: figures(0, 3.25, 2, 205) },
    ],
    ...overrides,
  }
}

const EMPTY = report({
  total: figures(0, 0, 0, 0),
  byEquipment: [],
  byDepartment: [],
  byFailureCategory: [],
  byMonth: [{ month: '2026-11', figures: figures(0, 0, 0, 0) }],
})

beforeEach(async () => {
  mockEquipmentPages()
  await signIn(manager)
})

describe('DowntimeAnalyticsPage', () => {
  it('opens from the Reports menu and shows the totals', async () => {
    const get = vi.spyOn(downtimeReportApi, 'get').mockResolvedValue(report())

    const { router } = renderRoutes(routes, '/analytics')

    expect(await screen.findByText('7.25 h')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/analytics/downtime')
    expect(get).toHaveBeenCalledWith({})
    expect(screen.getByText('4.25 h')).toBeInTheDocument()
    expect(screen.getByText('59% of all downtime')).toBeInTheDocument()
    expect(await screen.findByText('$265')).toBeInTheDocument()
  })

  it('explains each figure, also on keyboard focus', async () => {
    vi.spyOn(downtimeReportApi, 'get').mockResolvedValue(report())
    renderRoutes(routes, '/analytics/downtime')

    const info = await screen.findByRole('button', { name: /What estimated cost means/ })
    info.focus()

    expect(await screen.findByRole('tooltip')).toHaveTextContent(
      'Unplanned hours × downtime cost per hour',
    )
  })

  it('draws every grouping, with the figures of a bar in its tooltip', async () => {
    vi.spyOn(downtimeReportApi, 'get').mockResolvedValue(report())
    renderRoutes(routes, '/analytics/downtime')

    const months = await screen.findByRole('list', { name: 'Downtime by month' })
    expect(within(months).getAllByRole('listitem')).toHaveLength(2)
    const equipment = screen.getByRole('list', { name: 'Downtime by equipment' })
    expect(within(equipment).getByRole('link', { name: 'MIX-01 · Mixer' })).toHaveAttribute(
      'href',
      '/equipment/eq-2',
    )
    expect(
      within(screen.getByRole('list', { name: 'Downtime by department' })).getByText(
        'No department',
      ),
    ).toBeInTheDocument()
    expect(
      within(screen.getByRole('list', { name: 'Downtime by failure category' })).getByText(
        'No breakdown report',
      ),
    ).toBeInTheDocument()

    await userEvent.hover(within(equipment).getByRole('img', { name: /^PRS-01/ }))
    const tooltip = await screen.findByRole('tooltip')
    expect(tooltip).toHaveTextContent('Unplanned0.25 h')
    expect(tooltip).toHaveTextContent('Planned3 h')
    expect(tooltip).toHaveTextContent('Estimated cost$25.00')
  })

  it('shows the same figures as tables', async () => {
    vi.spyOn(downtimeReportApi, 'get').mockResolvedValue(report())
    renderRoutes(routes, '/analytics/downtime')
    await screen.findByRole('list', { name: 'Downtime by month' })

    await userEvent.click(screen.getByText('Table'))

    expect(screen.queryByRole('list', { name: 'Downtime by month' })).not.toBeInTheDocument()
    const row = (await screen.findByRole('link', { name: 'MIX-01 · Mixer' })).closest('tr')!
    expect(row).toHaveTextContent('4.00 h')
    expect(row).toHaveTextContent('$60.00from the department')
    expect(row).toHaveTextContent('$240.00')
  })

  it('takes the filters from the address and changes them', async () => {
    const get = vi.spyOn(downtimeReportApi, 'get').mockResolvedValue(report())
    const { router } = renderRoutes(
      routes,
      '/analytics/downtime?from=2026-10-01&to=2026-10-31&equipmentId=eq-1',
    )
    await screen.findByText('7.25 h')
    expect(get).toHaveBeenLastCalledWith({
      from: '2026-10-01',
      to: '2026-10-31',
      equipmentId: 'eq-1',
    })

    await userEvent.click(screen.getByRole('combobox', { name: 'Department' }))
    await userEvent.click(await screen.findByTitle('Production'))
    await waitFor(() =>
      expect(get).toHaveBeenLastCalledWith({
        from: '2026-10-01',
        to: '2026-10-31',
        departmentId: 'dep-1',
        equipmentId: 'eq-1',
      }),
    )

    await userEvent.click(screen.getByRole('button', { name: 'Clear filters' }))
    await waitFor(() => expect(router.state.location.search).toBe(''))
  })

  it('says so when nothing was down', async () => {
    vi.spyOn(downtimeReportApi, 'get').mockResolvedValue(EMPTY)
    renderRoutes(routes, '/analytics/downtime')

    expect(await screen.findByText('No downtime was recorded in this period.')).toBeInTheDocument()
    expect(screen.queryByRole('list', { name: 'Downtime by month' })).not.toBeInTheDocument()
  })

  it('shows why a period was refused', async () => {
    vi.spyOn(downtimeReportApi, 'get').mockRejectedValue(
      apiProblem(422, 'INVALID_PERIOD', 'The period can be at most 5 years.'),
    )
    renderRoutes(routes, '/analytics/downtime?from=2010-01-01&to=2026-10-31')

    expect(await screen.findByText('The downtime report could not be loaded')).toBeInTheDocument()
  })

  it('is not for roles that cannot view reports', async () => {
    await signIn([Permission.DOWNTIME_READ])
    const get = vi.spyOn(downtimeReportApi, 'get')
    renderRoutes(routes, '/analytics/downtime')

    await waitFor(() => expect(document.body).toHaveTextContent(/permission|access/i))
    expect(get).not.toHaveBeenCalled()
  })
})
