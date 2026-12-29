import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { apiProblem, renderRoutes, signIn } from '../test/utils'
import { allowedPriorities, priorityApi } from './priorityApi'
import { maya, mockWorkOrderPages, pickOption, priorityBreakdown, workOrder } from './testData'
import { workOrdersApi } from './workOrdersApi'

const manager = [
  Permission.WORK_ORDER_READ,
  Permission.WORK_ORDER_MANAGE,
  Permission.PRIORITY_OVERRIDE,
  Permission.EQUIPMENT_READ,
]
const technician = [Permission.WORK_ORDER_READ, Permission.WORK_ORDER_EXECUTE]

beforeEach(() => {
  mockWorkOrderPages()
  vi.mocked(workOrdersApi.get).mockResolvedValue(workOrder({ priorityScore: 4.05 }))
  vi.mocked(priorityApi.get).mockResolvedValue(priorityBreakdown())
})

function priorityCard() {
  return screen.getByText('Priority', { selector: '.ant-card-head-title *' }).closest('.ant-card')!
}

describe('priority breakdown', () => {
  it('shows each factor with its rating, weight and contribution', async () => {
    await signIn(technician)
    renderRoutes(routes, '/work-orders/wo-1')

    const table = (await screen.findByText('Equipment criticality')).closest('table')!
    const rows = within(table).getAllByRole('row')
    expect(rows.map((row) => row.textContent)).toEqual([
      'FactorRatingWeightContribution',
      expect.stringMatching(/^Equipment criticality.*5 \/ 520 %1\.00$/),
      expect.stringMatching(/^Failure severity.*4 \/ 525 %1\.00$/),
      expect.stringMatching(/^Production impact.*4 \/ 520 %0\.80$/),
      expect.stringMatching(/^Safety risk.*3 \/ 525 %0\.75$/),
      expect.stringMatching(/^Urgency.*5 \/ 510 %0\.50$/),
    ])
    expect(screen.getByText('Score')).toBeInTheDocument()
    expect(screen.getByText('A score of 4.05 is High.')).toBeInTheDocument()
    expect(screen.getByText('Calculated')).toBeInTheDocument()
    // Technicians see the breakdown but cannot override.
    expect(screen.queryByRole('button', { name: /override priority/i })).not.toBeInTheDocument()
  })

  it('opens the breakdown from the badge', async () => {
    await signIn(technician)
    renderRoutes(routes, '/work-orders/wo-1')

    await userEvent.click(
      await screen.findByRole('button', { name: /priority high.*show how it was calculated/i }),
    )

    const popover = await screen.findByRole('tooltip')
    expect(within(popover).getByText('How the priority was calculated')).toBeInTheDocument()
    expect(within(popover).getByText('Equipment criticality')).toBeInTheDocument()
    expect(within(popover).getByText('4.05')).toBeInTheDocument()
  })

  it('explains a priority set by hand', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(workOrder())
    vi.mocked(priorityApi.get).mockResolvedValue(priorityBreakdown({ calculation: null }))
    await signIn(manager)
    renderRoutes(routes, '/work-orders/wo-1')

    expect(await screen.findByText(/The priority was set by hand/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /override priority/i })).not.toBeInTheDocument()
  })

  it('shows the override with its reason next to the calculated priority', async () => {
    vi.mocked(priorityApi.get).mockResolvedValue(
      priorityBreakdown({
        priority: 'LOW',
        overridden: true,
        override: {
          priority: 'LOW',
          reason: 'Standby press covers the line',
          overriddenBy: maya,
          overriddenAt: '2026-11-02T08:00:00Z',
        },
      }),
    )
    await signIn(manager)
    renderRoutes(routes, '/work-orders/wo-1')

    expect(await screen.findByText('Overridden to Low by Maya Manager')).toBeInTheDocument()
    expect(screen.getByText('“Standby press covers the line”')).toBeInTheDocument()
    expect(screen.getByText('Overridden')).toBeInTheDocument()
    expect(within(priorityCard() as HTMLElement).getByText('High')).toBeInTheDocument()
  })
})

describe('priority override', () => {
  it('overrides with a reason and the version it was read at', async () => {
    const override = vi
      .spyOn(priorityApi, 'override')
      .mockResolvedValue(priorityBreakdown({ priority: 'LOW', overridden: true, version: 3 }))
    await signIn(manager)
    renderRoutes(routes, '/work-orders/wo-1')

    await userEvent.click(await screen.findByRole('button', { name: /override priority/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByLabelText('Priority'))
    await pickOption('Low – Can wait for a convenient time')
    await userEvent.type(
      within(dialog).getByLabelText('Reason'),
      '  Standby press covers the line ',
    )
    await userEvent.click(within(dialog).getByRole('button', { name: 'Override priority' }))

    await waitFor(() =>
      expect(override).toHaveBeenCalledWith('wo-1', {
        priority: 'LOW',
        reason: 'Standby press covers the line',
        version: 2,
      }),
    )
  })

  it('needs a reason', async () => {
    const override = vi.spyOn(priorityApi, 'override')
    await signIn(manager)
    renderRoutes(routes, '/work-orders/wo-1')

    await userEvent.click(await screen.findByRole('button', { name: /override priority/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Reason'), '   ')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Override priority' }))

    expect(
      await within(dialog).findByText('Say why the calculated priority does not fit.'),
    ).toBeInTheDocument()
    expect(override).not.toHaveBeenCalled()
  })

  it('offers no class below the safety minimum and shows the refusal of the server', async () => {
    vi.mocked(priorityApi.get).mockResolvedValue(
      priorityBreakdown({
        priority: 'CRITICAL',
        calculation: {
          ...priorityBreakdown().calculation!,
          safetyMinimum: 'CRITICAL',
          priority: 'CRITICAL',
          raisedBySafety: true,
        },
      }),
    )
    vi.spyOn(priorityApi, 'override').mockRejectedValue(
      apiProblem(
        422,
        'OVERRIDE_BELOW_SAFETY_MINIMUM',
        'The safety risk requires at least CRITICAL.',
      ),
    )
    await signIn(manager)
    renderRoutes(routes, '/work-orders/wo-1')

    expect(
      await screen.findByText('The score alone is High; the safety risk raises it to Critical.'),
    ).toBeInTheDocument()
    await userEvent.click(await screen.findByRole('button', { name: /override priority/i }))
    const dialog = await screen.findByRole('dialog')
    expect(
      within(dialog).getByText('The safety risk requires at least Critical priority.'),
    ).toBeInTheDocument()
    await userEvent.click(within(dialog).getByLabelText('Priority'))
    const high = (await screen.findAllByTitle('High – A line is stopped or soon will be')).at(-1)!
    expect(high).toHaveClass('ant-select-item-option-disabled')

    await userEvent.type(within(dialog).getByLabelText('Reason'), 'Keep it')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Override priority' }))
    expect(
      await within(dialog).findByText('The safety risk requires at least CRITICAL.'),
    ).toBeInTheDocument()
  })

  it('removes the override', async () => {
    vi.mocked(priorityApi.get).mockResolvedValue(
      priorityBreakdown({
        priority: 'LOW',
        overridden: true,
        override: {
          priority: 'LOW',
          reason: 'Standby press covers the line',
          overriddenBy: maya,
          overriddenAt: '2026-11-02T08:00:00Z',
        },
      }),
    )
    const remove = vi
      .spyOn(priorityApi, 'removeOverride')
      .mockResolvedValue(priorityBreakdown({ version: 3 }))
    await signIn(manager)
    renderRoutes(routes, '/work-orders/wo-1')

    await userEvent.click(await screen.findByRole('button', { name: /remove override/i }))
    expect(
      await screen.findByText('The calculated priority, High, applies again.'),
    ).toBeInTheDocument()
    // The question next to the button has a button with the same name.
    await userEvent.click(screen.getAllByRole('button', { name: 'Remove override' }).at(-1)!)

    await waitFor(() => expect(remove).toHaveBeenCalledWith('wo-1', 2))
  })

  it('cannot override a finished order', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(
      workOrder({ status: 'CLOSED', priorityScore: 4.05 }),
    )
    await signIn(manager)
    renderRoutes(routes, '/work-orders/wo-1')

    expect(await screen.findByText('A score of 4.05 is High.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /override priority/i })).not.toBeInTheDocument()
  })
})

describe('allowedPriorities', () => {
  it('leaves out the classes below the safety minimum', () => {
    expect(allowedPriorities(null)).toEqual(['CRITICAL', 'HIGH', 'MEDIUM', 'LOW'])
    expect(allowedPriorities('HIGH')).toEqual(['CRITICAL', 'HIGH'])
    expect(allowedPriorities('CRITICAL')).toEqual(['CRITICAL'])
  })
})
