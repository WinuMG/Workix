import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { apiProblem, renderRoutes, signIn } from '../test/utils'
import { maya, mockWorkOrderPages, nimal, pickOption, ravi, workOrder } from './testData'
import { workOrdersApi } from './workOrdersApi'

const manager = [
  Permission.WORK_ORDER_READ,
  Permission.WORK_ORDER_MANAGE,
  Permission.EQUIPMENT_READ,
  Permission.ORGANIZATION_READ,
]

beforeEach(() => {
  mockWorkOrderPages()
})

describe('work order detail', () => {
  it('shows the instructions, checklist, technicians and history', async () => {
    await signIn(manager)
    renderRoutes(routes, '/work-orders/wo-1')

    expect(await screen.findByRole('heading', { name: 'Replace main bearing' })).toBeInTheDocument()
    expect(screen.getByText(/Use the bearing puller\./)).toBeInTheDocument()
    const checklist = screen.getByRole('list', { name: 'Task checklist' })
    expect(
      within(checklist)
        .getAllByRole('listitem')
        .map((item) => item.textContent),
    ).toEqual(['Isolate power', 'Replace bearing'])
    expect(screen.getByText('Nimal Silva')).toBeInTheDocument()
    // The status, and the history entry that set it.
    expect(screen.getAllByText('Assigned')).toHaveLength(2)
    expect(screen.getByText('Lead: Ravi Perera · Helpers: Nimal Silva')).toBeInTheDocument()
  })

  it('shows a reassignment with the replaced lead and the reason', async () => {
    const order = workOrder()
    vi.mocked(workOrdersApi.get).mockResolvedValue(
      workOrder({
        leadTechnician: nimal,
        helpers: [],
        history: [
          ...order.history,
          {
            id: 'h-3',
            sequence: 3,
            action: 'REASSIGNED',
            fromStatus: 'ASSIGNED',
            toStatus: 'ASSIGNED',
            reason: 'Ravi is on leave',
            changedBy: maya,
            leadTechnician: nimal,
            previousLeadTechnician: ravi,
            helpers: [],
            at: '2026-11-02T08:00:00Z',
          },
        ],
      }),
    )
    await signIn(manager)
    renderRoutes(routes, '/work-orders/wo-1')

    expect(await screen.findByText('Reassigned')).toBeInTheDocument()
    expect(screen.getByText('Lead: Ravi Perera → Nimal Silva · No helpers')).toBeInTheDocument()
    expect(screen.getByText('“Ravi is on leave”')).toBeInTheDocument()
  })

  it('reassigns with the version it was read at and keeps the lead out of the helpers', async () => {
    const assign = vi
      .spyOn(workOrdersApi, 'assign')
      .mockResolvedValue(workOrder({ leadTechnician: nimal, helpers: [], version: 3 }))
    await signIn(manager)
    renderRoutes(routes, '/work-orders/wo-1')

    await userEvent.click(await screen.findByRole('button', { name: /reassign/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByLabelText('Lead technician'))
    await pickOption('Nimal Silva (nimal@example.com)')
    await userEvent.type(within(dialog).getByLabelText(/^Reason/), 'Ravi is on leave')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save technicians' }))

    await waitFor(() =>
      expect(assign).toHaveBeenCalledWith('wo-1', {
        leadTechnicianId: 'user-nimal',
        helperIds: [],
        reason: 'Ravi is on leave',
        version: 2,
      }),
    )
  })

  it('explains a stale version in the dialog', async () => {
    vi.spyOn(workOrdersApi, 'assign').mockRejectedValue(
      apiProblem(409, 'STALE_VERSION', 'Changed by someone else.'),
    )
    vi.mocked(workOrdersApi.get).mockResolvedValue(
      workOrder({ status: 'OPEN', leadTechnician: null, helpers: [] }),
    )
    await signIn(manager)
    renderRoutes(routes, '/work-orders/wo-1')

    await userEvent.click(await screen.findByRole('button', { name: /assign/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByLabelText('Lead technician'))
    await pickOption('Ravi Perera (ravi@example.com)')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Assign' }))

    expect(
      await within(dialog).findByText(
        'Someone else changed this work order in the meantime. Reload the page and try again.',
      ),
    ).toBeInTheDocument()
  })

  it('shows no changing buttons to technicians', async () => {
    await signIn([Permission.WORK_ORDER_READ, Permission.WORK_ORDER_EXECUTE])
    renderRoutes(routes, '/work-orders/wo-1')

    await screen.findByRole('heading', { name: 'Replace main bearing' })
    expect(screen.queryByRole('button', { name: /assign/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /edit/i })).not.toBeInTheDocument()
  })

  it('offers no reassignment for finished work', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(workOrder({ status: 'CLOSED' }))
    await signIn(manager)
    renderRoutes(routes, '/work-orders/wo-1')

    await screen.findByRole('heading', { name: 'Replace main bearing' })
    expect(screen.queryByRole('button', { name: /assign/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /edit/i })).not.toBeInTheDocument()
  })

  it('says when the work order does not exist', async () => {
    vi.mocked(workOrdersApi.get).mockRejectedValue(new Error('404'))
    await signIn(manager)
    renderRoutes(routes, '/work-orders/unknown')

    expect(await screen.findByText('Work order not found')).toBeInTheDocument()
  })
})
