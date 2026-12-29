import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import dayjs from 'dayjs'
import { beforeEach, describe, expect, it, vi, type MockInstance } from 'vitest'
import { ApiError } from '../api/errors'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { renderRoutes, signIn } from '../test/utils'
import { DEFINITION, METER_BASED } from './definitions'
import { DowntimeTrendChart } from './DowntimeTrendChart'
import { axisSteps } from './axisSteps'
import { managementApi, trendLabel, trendTitle, type ManagementDashboard } from './managementApi'

function dashboard(overrides: Partial<ManagementDashboard> = {}): ManagementDashboard {
  return {
    period: { from: '2026-10-26', to: '2026-10-28', timeZone: 'Asia/Colombo', step: 'DAY' },
    currency: 'USD',
    openWorkOrders: {
      total: 7,
      byPriority: [
        { priority: 'CRITICAL', count: 1 },
        { priority: 'HIGH', count: 0 },
        { priority: 'MEDIUM', count: 4 },
        { priority: 'LOW', count: 2 },
      ],
    },
    preventive: {
      overdue: 2,
      longestOverdue: [
        {
          id: 'wo-9',
          numberLabel: 'WO-000009',
          title: 'Lubricate bearings',
          priority: 'MEDIUM',
          dueDate: '2026-10-20',
          equipment: { id: 'eq-1', assetCode: 'PMP-01', name: 'Cooling pump' },
        },
      ],
      compliancePercent: 33.3,
      due: 3,
      completedOnTime: 1,
    },
    downtime: {
      plannedHours: 3,
      unplannedHours: 10,
      downtimeCost: 1700,
      trend: [
        { from: '2026-10-26', to: '2026-10-26', plannedHours: 0, unplannedHours: 4 },
        { from: '2026-10-27', to: '2026-10-27', plannedHours: 0, unplannedHours: 0 },
        { from: '2026-10-28', to: '2026-10-28', plannedHours: 3, unplannedHours: 6 },
      ],
    },
    reliability: {
      mttrHours: 5,
      repairEvents: 2,
      mtbfHours: 321,
      failures: 1,
      availabilityPercent: 96.4,
      operatingTimeSource: 'SCHEDULED',
    },
    maintenanceCost: {
      workOrders: 2,
      laborHours: 2.5,
      laborCost: 1250,
      partsCost: 37.5,
      totalCost: 1287.5,
    },
    lowStock: {
      parts: 6,
      outOfStock: 1,
      lowest: [
        {
          id: 'p-1',
          partNumber: 'SEAL-1',
          name: 'Shaft seal',
          unit: 'EA',
          available: 0,
          minimumStock: 5,
        },
      ],
    },
    ...overrides,
  }
}

const MANAGER = [Permission.REPORT_VIEW, Permission.WORK_ORDER_READ, Permission.INVENTORY_READ]

/** The tile with this label: everything up to the box that holds its label, value and hint. */
async function tile(section: string, label: string) {
  const region = await screen.findByRole('region', { name: section })
  return within(region).getByText(label).parentElement!
}

describe('the management dashboard', () => {
  let load: MockInstance<typeof managementApi.dashboard>

  beforeEach(() => {
    load = vi.spyOn(managementApi, 'dashboard').mockResolvedValue(dashboard())
  })

  it('shows what needs attention now and how the period went', async () => {
    await signIn(MANAGER)
    renderRoutes(routes, '/management')

    expect(await screen.findByText('1 critical')).toBeInTheDocument()
    expect(await tile('Right now', 'Open work orders')).toHaveTextContent('7')
    expect(await tile('Right now', 'Overdue preventive maintenance')).toHaveTextContent('2')
    expect(await tile('Right now', 'Parts low on stock')).toHaveTextContent('61 with nothing')

    expect(await tile('In this period', 'Availability')).toHaveTextContent('96.4 %')
    expect(await tile('In this period', 'MTBF')).toHaveTextContent('321 hBetween 1 failure')
    expect(await tile('In this period', 'MTTR')).toHaveTextContent('5 hOver 2 repairs')
    expect(await tile('In this period', 'Preventive maintenance on time')).toHaveTextContent(
      '33.3 %1 of 3 due',
    )
    expect(await tile('In this period', 'Downtime cost')).toHaveTextContent('1,700.00')
    expect(await tile('In this period', 'Maintenance cost')).toHaveTextContent('1,287.50')
  })

  it('counts open work by priority and links to the orders and parts behind the numbers', async () => {
    await signIn(MANAGER)
    renderRoutes(routes, '/management')

    const priorities = await screen.findByRole('list', { name: 'Open work orders by priority' })
    expect(
      within(priorities)
        .getAllByRole('listitem')
        .map((row) => row.textContent),
    ).toEqual(['Critical1', 'High0', 'Medium4', 'Low2'])
    expect(within(priorities).getByRole('link', { name: 'Critical' })).toHaveAttribute(
      'href',
      '/work-orders?priority=CRITICAL',
    )
    expect(screen.getByRole('link', { name: 'Lubricate bearings' })).toHaveAttribute(
      'href',
      '/work-orders/wo-9',
    )
    expect(screen.getByRole('link', { name: 'Shaft seal' })).toHaveAttribute(
      'href',
      '/inventory/parts/p-1',
    )
    expect(screen.getByRole('link', { name: 'All 6' })).toHaveAttribute(
      'href',
      '/inventory?lowStock=true',
    )
  })

  it('offers no links to pages the user may not open', async () => {
    await signIn([Permission.REPORT_VIEW])
    renderRoutes(routes, '/management')

    expect(await screen.findByText('Lubricate bearings')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Lubricate bearings' })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Critical' })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Shaft seal' })).not.toBeInTheDocument()
  })

  it('explains every measure', async () => {
    await signIn(MANAGER)
    renderRoutes(routes, '/management')
    await screen.findByText('1 critical')

    for (const definition of Object.values(DEFINITION)) {
      expect(
        screen.getByRole('button', { name: (name) => name.endsWith(definition) }),
      ).toBeInTheDocument()
    }
    await userEvent.hover(screen.getByRole('button', { name: /^What mtbf means/ }))
    expect(await screen.findByRole('tooltip')).toHaveTextContent(DEFINITION.mtbf)
  })

  it('says when operating time comes from the hour meters', async () => {
    vi.spyOn(managementApi, 'dashboard').mockResolvedValue({
      ...dashboard(),
      reliability: { ...dashboard().reliability, operatingTimeSource: 'METER' },
    })
    await signIn(MANAGER)
    renderRoutes(routes, '/management')

    expect(
      await screen.findByRole('button', {
        name: `What mtbf means: ${DEFINITION.mtbf} ${METER_BASED}`,
      }),
    ).toBeInTheDocument()
  })

  it('draws the downtime trend and has the same numbers in a table', async () => {
    await signIn(MANAGER)
    renderRoutes(routes, '/management')

    const chart = await screen.findByRole('list', { name: 'Downtime trend' })
    const days = within(chart).getAllByRole('listitem')
    expect(days).toHaveLength(3)
    expect(days[2]).toHaveAccessibleName(/6 h unplanned, 3 h planned$/)
    expect([...days[2].children].map((bar) => bar.getAttribute('data-series'))).toEqual([
      'unplannedHours',
      'plannedHours',
    ])
    expect(days[1].children).toHaveLength(0)

    await userEvent.click(screen.getByText('Table'))
    const rows = within(await screen.findByRole('table')).getAllByRole('row')
    expect(rows[3]).toHaveTextContent(/6 h3 h$/)
    expect(screen.queryByRole('list', { name: 'Downtime trend' })).not.toBeInTheDocument()
  })

  it('asks for the chosen period and keeps it in the address', async () => {
    await signIn(MANAGER)
    const { router } = renderRoutes(routes, '/management')
    await screen.findByText('1 critical')
    expect(load).toHaveBeenLastCalledWith(undefined)

    await userEvent.click(screen.getByRole('combobox', { name: 'Period' }))
    await userEvent.click(await screen.findByTitle('Last 7 days'))

    await waitFor(() =>
      expect(load).toHaveBeenLastCalledWith(dayjs().subtract(6, 'day').format('YYYY-MM-DD')),
    )
    expect(router.state.location.search).toBe('?period=7')
  })

  it('says that there is nothing to measure instead of showing zero', async () => {
    load.mockResolvedValue(
      dashboard({
        preventive: {
          overdue: 0,
          longestOverdue: [],
          compliancePercent: null,
          due: 0,
          completedOnTime: 0,
        },
        reliability: {
          mttrHours: null,
          repairEvents: 0,
          mtbfHours: null,
          failures: 0,
          availabilityPercent: null,
          operatingTimeSource: 'SCHEDULED',
        },
        downtime: {
          plannedHours: 0,
          unplannedHours: 0,
          downtimeCost: 0,
          trend: [{ from: '2026-10-26', to: '2026-10-26', plannedHours: 0, unplannedHours: 0 }],
        },
        lowStock: { parts: 0, outOfStock: 0, lowest: [] },
      }),
    )
    await signIn(MANAGER)
    renderRoutes(routes, '/management')

    expect(await screen.findByText('No failures in period')).toBeInTheDocument()
    expect(screen.getByText('No repairs in period')).toBeInTheDocument()
    expect(screen.getByText('Nothing was due')).toBeInTheDocument()
    expect(screen.getByText('No operating time planned')).toBeInTheDocument()
    expect(screen.getByText('Nothing was down in this period.')).toBeInTheDocument()
    expect(screen.getByText('No preventive maintenance is overdue.')).toBeInTheDocument()
    expect(screen.getByText('Every part is above its minimum.')).toBeInTheDocument()
  })

  it('offers another try when it cannot be loaded', async () => {
    load.mockReset()
    load.mockRejectedValueOnce(new ApiError(403, 'X', 'No')).mockResolvedValue(dashboard())
    await signIn(MANAGER)
    renderRoutes(routes, '/management')

    await userEvent.click(await screen.findByRole('button', { name: 'Try again' }))

    expect(await screen.findByText('1 critical')).toBeInTheDocument()
  })

  it('is only for people who may see reports', async () => {
    await signIn([Permission.WORK_ORDER_READ])
    renderRoutes(routes, '/management')

    await waitFor(() => expect(screen.queryByText('Right now')).not.toBeInTheDocument())
    expect(load).not.toHaveBeenCalled()
  })
})

describe('the trend axis', () => {
  it('writes each label under its own bar when there are too many to name them all', () => {
    const trend = Array.from({ length: 30 }, (_, day) => {
      const date = dayjs('2026-11-01').add(day, 'day').format('YYYY-MM-DD')
      return { from: date, to: date, plannedHours: 0, unplannedHours: 1 }
    })
    render(<DowntimeTrendChart trend={trend} step="DAY" />)

    const center = (day: number) => screen.getByText(trendLabel(trend[day], 'DAY')).style.left
    expect(parseFloat(center(0))).toBeCloseTo((0.5 / 30) * 100)
    expect(parseFloat(center(27))).toBeCloseTo((27.5 / 30) * 100)
    expect(screen.queryByText(trendLabel(trend[1], 'DAY'))).not.toBeInTheDocument()
  })

  it('ends at or above the longest bar, in round steps', () => {
    expect(axisSteps(0)).toEqual([0, 1])
    expect(axisSteps(9)).toEqual([0, 2, 4, 6, 8, 10])
    expect(axisSteps(0.3)).toEqual([0, 0.1, 0.2, 0.3])
    expect(axisSteps(168)).toEqual([0, 50, 100, 150, 200])
  })
})

describe('the names of trend steps', () => {
  const point = { from: '2026-11-02', to: '2026-11-08', plannedHours: 0, unplannedHours: 0 }

  it('are the calendar days of the API, whatever the time zone of the browser', () => {
    expect(trendTitle({ ...point, to: point.from }, 'DAY')).toMatch(/2/)
    expect(trendTitle(point, 'WEEK')).toMatch(/2.*8/)
    expect(trendTitle(point, 'MONTH')).toMatch(/November 2026/)
  })
})
