import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { equipmentApi } from '../equipment/equipmentApi'
import { apiProblem, renderRoutes, signIn } from '../test/utils'
import { mockWorkOrderPages, pickOption, workOrder } from '../workorders/testData'
import { workOrdersApi } from '../workorders/workOrdersApi'
import { failuresApi, type FailureReport } from './failuresApi'

function report(overrides: Partial<FailureReport> = {}): FailureReport {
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

beforeEach(() => {
  mockWorkOrderPages()
  vi.spyOn(equipmentApi, 'components').mockResolvedValue([])
})

describe('reporting a breakdown', () => {
  it('takes three screens and creates the repair work order', async () => {
    const send = vi.spyOn(failuresApi, 'report').mockResolvedValue(report())
    await signIn([
      Permission.BREAKDOWN_REPORT,
      Permission.EQUIPMENT_READ,
      Permission.WORK_ORDER_READ,
    ])
    renderRoutes(routes, '/breakdowns/new')

    // 1: the machine and whether it stopped.
    await userEvent.click(await screen.findByRole('button', { name: /next/i }))
    expect(await screen.findByText('Choose the machine that broke down.')).toBeInTheDocument()
    await userEvent.click(screen.getByLabelText('Which machine?'))
    await pickOption('PRS-01 · 200 t hydraulic press')
    await userEvent.click(screen.getByText('Yes, it stopped'))
    await userEvent.click(screen.getByRole('button', { name: /next/i }))

    // 2: what happened.
    await userEvent.click(await screen.findByText('Mechanical'))
    await userEvent.type(screen.getByLabelText('What do you see, hear or smell?'), 'Loud knocking')
    await userEvent.click(screen.getByRole('button', { name: /next/i }))

    // 3: how bad.
    const severity = await screen.findByRole('radiogroup', { name: /how badly is it damaged/i })
    await userEvent.click(within(severity).getByText(/Function lost/))
    const impact = screen.getByRole('radiogroup', { name: /how much production/i })
    await userEvent.click(within(impact).getByText(/One line stopped/))
    const safety = screen.getByRole('radiogroup', { name: /is anyone at risk/i })
    await userEvent.click(within(safety).getByText(/Minor injury possible/))
    await userEvent.click(screen.getByRole('button', { name: /send report/i }))

    await waitFor(() =>
      expect(send).toHaveBeenCalledWith(
        expect.objectContaining({
          equipmentId: 'eq-1',
          equipmentStopped: true,
          category: 'MECHANICAL',
          symptoms: 'Loud knocking',
          severity: 4,
          productionImpact: 4,
          safetyRisk: 3,
          componentId: null,
        }),
      ),
    )
    expect(await screen.findByText('Breakdown FR-000007 reported')).toBeInTheDocument()
    expect(screen.getByText('Repair work order WO-000009 was created.')).toBeInTheDocument()
    expect(screen.getByText('High · 4.05')).toBeInTheDocument()
  })

  it('names the failed component when the machine has components', async () => {
    const components = vi.mocked(equipmentApi.components).mockResolvedValue([
      {
        id: 'cmp-1',
        equipmentId: 'eq-1',
        name: 'Main hydraulic pump',
        active: true,
        createdAt: '2026-11-01T00:00:00Z',
        updatedAt: '2026-11-01T00:00:00Z',
        version: 0,
      },
    ])
    const send = vi.spyOn(failuresApi, 'report').mockResolvedValue(report())
    await signIn([Permission.BREAKDOWN_REPORT, Permission.EQUIPMENT_READ])
    renderRoutes(routes, '/breakdowns/new')

    await userEvent.click(await screen.findByLabelText('Which machine?'))
    await pickOption('PRS-01 · 200 t hydraulic press')
    await userEvent.click(await screen.findByText('Main hydraulic pump'))
    expect(components).toHaveBeenCalledWith('eq-1', true)
    await userEvent.click(screen.getByText('Yes, it stopped'))
    await userEvent.click(screen.getByRole('button', { name: /next/i }))
    await userEvent.click(await screen.findByText('Hydraulic'))
    await userEvent.type(screen.getByLabelText('What do you see, hear or smell?'), 'Oil leak')
    await userEvent.click(screen.getByRole('button', { name: /next/i }))
    for (const name of [/how badly/i, /how much production/i, /is anyone at risk/i]) {
      await userEvent.click(
        within(await screen.findByRole('radiogroup', { name })).getAllByRole('radio')[0],
      )
    }
    await userEvent.click(screen.getByRole('button', { name: /send report/i }))

    await waitFor(() =>
      expect(send).toHaveBeenCalledWith(expect.objectContaining({ componentId: 'cmp-1' })),
    )
  })

  it('clears the chosen part when it is tapped again', async () => {
    vi.mocked(equipmentApi.components).mockResolvedValue([
      {
        id: 'cmp-1',
        equipmentId: 'eq-1',
        name: 'Main hydraulic pump',
        active: true,
        createdAt: '2026-11-01T00:00:00Z',
        updatedAt: '2026-11-01T00:00:00Z',
        version: 0,
      },
    ])
    await signIn([Permission.BREAKDOWN_REPORT, Permission.EQUIPMENT_READ])
    renderRoutes(routes, '/breakdowns/new')

    await userEvent.click(await screen.findByLabelText('Which machine?'))
    await pickOption('PRS-01 · 200 t hydraulic press')
    const part = await screen.findByRole('radio', { name: 'Main hydraulic pump' })
    await userEvent.click(screen.getByText('Main hydraulic pump'))
    expect(part).toBeChecked()
    await userEvent.click(screen.getByText('Main hydraulic pump'))
    await waitFor(() => expect(part).not.toBeChecked())
  })

  it('goes back to the screen of a field the server rejected', async () => {
    vi.spyOn(failuresApi, 'report').mockRejectedValue(
      apiProblem(422, 'EQUIPMENT_RETIRED', 'Equipment PRS-01 is retired.'),
    )
    await signIn([Permission.BREAKDOWN_REPORT, Permission.EQUIPMENT_READ])
    renderRoutes(routes, '/breakdowns/new')

    await userEvent.click(await screen.findByLabelText('Which machine?'))
    await pickOption('PRS-01 · 200 t hydraulic press')
    await userEvent.click(screen.getByText('No, still running'))
    await userEvent.click(screen.getByRole('button', { name: /next/i }))
    await userEvent.click(await screen.findByText('Electrical'))
    await userEvent.type(screen.getByLabelText('What do you see, hear or smell?'), 'Sparks')
    await userEvent.click(screen.getByRole('button', { name: /next/i }))
    for (const name of [/how badly/i, /how much production/i, /is anyone at risk/i]) {
      await userEvent.click(
        within(await screen.findByRole('radiogroup', { name })).getAllByRole('radio')[0],
      )
    }
    await userEvent.click(screen.getByRole('button', { name: /send report/i }))

    expect(await screen.findByText('Equipment PRS-01 is retired.')).toBeInTheDocument()
    expect(screen.getByLabelText('Which machine?')).toBeVisible()
  })
})

describe('the breakdown behind a work order', () => {
  it('lets the maintenance manager correct the ratings', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(
      workOrder({ source: 'BREAKDOWN', failureReportId: 'fr-1' }),
    )
    vi.spyOn(failuresApi, 'get').mockResolvedValue(report())
    const assess = vi
      .spyOn(failuresApi, 'assess')
      .mockResolvedValue(report({ ratings: { severity: 4, productionImpact: 4, safetyRisk: 5 } }))
    await signIn([
      Permission.WORK_ORDER_READ,
      Permission.FAILURE_READ,
      Permission.FAILURE_INVESTIGATE,
    ])
    renderRoutes(routes, '/work-orders/wo-1')

    expect(await screen.findByText('FR-000007')).toBeInTheDocument()
    expect(screen.getByText('Not yet confirmed by a maintenance manager.')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /confirm or correct ratings/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByLabelText('Safety risk'))
    await pickOption('5 – Life-threatening, or a regulatory breach')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save ratings' }))

    await waitFor(() =>
      expect(assess).toHaveBeenCalledWith('fr-1', {
        severity: 4,
        productionImpact: 4,
        safetyRisk: 5,
        version: 0,
      }),
    )
  })

  it('is not shown to people who cannot read failure reports', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(
      workOrder({ source: 'BREAKDOWN', failureReportId: 'fr-1' }),
    )
    const get = vi.spyOn(failuresApi, 'get')
    await signIn([Permission.WORK_ORDER_READ])
    renderRoutes(routes, '/work-orders/wo-1')

    await screen.findByRole('heading', { name: 'Replace main bearing' })
    expect(screen.queryByText('Breakdown report')).not.toBeInTheDocument()
    expect(get).not.toHaveBeenCalled()
  })
})
