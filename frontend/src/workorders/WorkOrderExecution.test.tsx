import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { apiProblem, renderRoutes, signIn, testUser } from '../test/utils'
import { mockWorkOrderPages, workOrder } from './testData'
import { workOrdersApi, type WorkOrder } from './workOrdersApi'

const technician = [Permission.WORK_ORDER_READ, Permission.WORK_ORDER_EXECUTE]
const manager = [
  Permission.WORK_ORDER_READ,
  Permission.WORK_ORDER_EXECUTE,
  Permission.WORK_ORDER_MANAGE,
  Permission.WORK_ORDER_CLOSE,
  Permission.EQUIPMENT_READ,
]
const me = testUser().id

/** An order the signed-in test user leads. */
function mine(overrides: Partial<WorkOrder> = {}) {
  return workOrder({
    leadTechnician: { id: me, fullName: 'Tess Technician', active: true },
    ...overrides,
  })
}

beforeEach(() => {
  mockWorkOrderPages()
})

describe('executing a work order', () => {
  it('lets the lead start the work with the version they saw', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(mine())
    const act = vi.spyOn(workOrdersApi, 'act').mockResolvedValue(mine({ status: 'IN_PROGRESS' }))
    await signIn(technician)
    renderRoutes(routes, '/work-orders/wo-1')

    await userEvent.click(await screen.findByRole('button', { name: /start work/i }))

    await waitFor(() => expect(act).toHaveBeenCalledWith('wo-1', 'start', { version: 2 }))
  })

  it('shows no execution buttons to a helper or another technician', async () => {
    await signIn(technician)
    renderRoutes(routes, '/work-orders/wo-1')

    await screen.findByRole('heading', { name: 'Replace main bearing' })
    expect(screen.queryByRole('button', { name: /start work/i })).not.toBeInTheDocument()
  })

  it('needs a reason to put work on hold, and a note for "Other"', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(mine({ status: 'IN_PROGRESS' }))
    const act = vi.spyOn(workOrdersApi, 'act').mockResolvedValue(mine({ status: 'ON_HOLD' }))
    await signIn(technician)
    renderRoutes(routes, '/work-orders/wo-1')

    await userEvent.click(await screen.findByRole('button', { name: /put on hold/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Put on hold' }))
    expect(await within(dialog).findByText('Choose why the work is on hold.')).toBeInTheDocument()

    await userEvent.click(within(dialog).getByLabelText('Other'))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Put on hold' }))
    expect(await within(dialog).findByText('Say why the work is on hold.')).toBeInTheDocument()
    expect(act).not.toHaveBeenCalled()

    await userEvent.type(within(dialog).getByLabelText('Note'), 'Crane booked elsewhere')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Put on hold' }))
    await waitFor(() =>
      expect(act).toHaveBeenCalledWith('wo-1', 'hold', {
        reason: 'OTHER',
        note: 'Crane booked elsewhere',
        version: 2,
      }),
    )
  })

  it('shows why work is on hold and lets the lead resume it', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(
      mine({
        status: 'ON_HOLD',
        execution: {
          ...workOrder().execution,
          startedAt: '2026-11-02T08:00:00Z',
          holdReason: 'WAITING_FOR_PARTS',
          holdNote: 'Seal kit on order',
        },
      }),
    )
    const act = vi.spyOn(workOrdersApi, 'act').mockResolvedValue(mine({ status: 'IN_PROGRESS' }))
    await signIn(technician)
    renderRoutes(routes, '/work-orders/wo-1')

    expect(await screen.findByText('On hold: Waiting for parts')).toBeInTheDocument()
    expect(screen.getByText('Seal kit on order')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /resume work/i }))
    await waitFor(() => expect(act).toHaveBeenCalledWith('wo-1', 'resume', { version: 2 }))
  })
})

describe('completing a work order', () => {
  it('saves each checklist answer and asks why a task was not done', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(mine({ status: 'IN_PROGRESS' }))
    const record = vi
      .spyOn(workOrdersApi, 'recordTaskResult')
      .mockResolvedValue(mine({ status: 'IN_PROGRESS', version: 3 }))
    await signIn(technician)
    renderRoutes(routes, '/work-orders/wo-1/complete')

    const first = await screen.findByRole('radiogroup', { name: 'Result of Isolate power' })
    await userEvent.click(within(first).getByText('Done'))
    await waitFor(() =>
      expect(record).toHaveBeenCalledWith('wo-1', 't-1', {
        result: 'DONE',
        note: null,
        version: 2,
      }),
    )

    const second = screen.getByRole('radiogroup', { name: 'Result of Replace bearing' })
    await userEvent.click(within(second).getByText('Not done'))
    expect(record).toHaveBeenCalledTimes(1)
    await userEvent.type(
      screen.getByLabelText('Why Replace bearing was not done'),
      'Bearing was fine',
    )
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() =>
      expect(record).toHaveBeenLastCalledWith('wo-1', 't-2', {
        result: 'NOT_DONE',
        note: 'Bearing was fine',
        version: 3,
      }),
    )
  })

  it('completes with work notes and parts used, and shows what is still missing', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(mine({ status: 'IN_PROGRESS' }))
    const act = vi
      .spyOn(workOrdersApi, 'act')
      .mockRejectedValueOnce(
        apiProblem(422, 'LABOR_MISSING', 'Record the labor hours before completing the work.'),
      )
      .mockResolvedValueOnce(mine({ status: 'COMPLETED' }))
    await signIn(technician)
    const { router } = renderRoutes(routes, '/work-orders/wo-1/complete')

    await userEvent.type(await screen.findByLabelText('Work notes'), 'Bearing replaced')
    await userEvent.type(screen.getByLabelText('Parts used'), 'None')
    await userEvent.click(screen.getByRole('button', { name: /complete work order/i }))

    expect(
      await screen.findByText('Record the labor hours before completing the work.'),
    ).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /complete work order/i }))
    await waitFor(() =>
      expect(act).toHaveBeenLastCalledWith('wo-1', 'complete', {
        workNotes: 'Bearing replaced',
        partsUsed: 'None',
        version: 2,
      }),
    )
    await waitFor(() => expect(router.state.location.pathname).toBe('/work-orders/wo-1'))
  })

  it('records labor hours for the signed-in technician', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(mine({ status: 'IN_PROGRESS' }))
    const addLabor = vi
      .spyOn(workOrdersApi, 'addLabor')
      .mockResolvedValue(mine({ status: 'IN_PROGRESS' }))
    await signIn(technician)
    renderRoutes(routes, '/work-orders/wo-1/complete')

    await userEvent.type(await screen.findByLabelText('Hours'), '1.5')
    await userEvent.click(screen.getByRole('button', { name: /add hours/i }))

    await waitFor(() =>
      expect(addLabor).toHaveBeenCalledWith(
        'wo-1',
        expect.objectContaining({ technicianId: null, hours: 1.5, notes: null }),
      ),
    )
  })
})

describe('verifying and cancelling', () => {
  const completed = () =>
    workOrder({
      status: 'COMPLETED',
      execution: {
        ...workOrder().execution,
        startedAt: '2026-11-02T08:00:00Z',
        completedAt: '2026-11-02T09:00:00Z',
        workedMinutes: 60,
        workNotes: 'Bearing replaced',
        partsUsed: '1 bearing',
      },
    })

  it('lets a manager verify and close completed work', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(completed())
    const act = vi.spyOn(workOrdersApi, 'act').mockResolvedValue(workOrder({ status: 'CLOSED' }))
    await signIn(manager)
    renderRoutes(routes, '/work-orders/wo-1')

    expect(await screen.findByText(/waiting for verification/i)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /verify and close/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Verify and close' }))

    await waitFor(() => expect(act).toHaveBeenCalledWith('wo-1', 'verify', { version: 2 }))
  })

  it('rejects completed work with a reason', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(completed())
    const act = vi
      .spyOn(workOrdersApi, 'act')
      .mockResolvedValue(workOrder({ status: 'IN_PROGRESS' }))
    await signIn(manager)
    renderRoutes(routes, '/work-orders/wo-1')

    await userEvent.click(await screen.findByRole('button', { name: /reject/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByRole('button', { name: /send back for rework/i }))
    expect(await within(dialog).findByText('Give a reason.')).toBeInTheDocument()
    await userEvent.type(within(dialog).getByLabelText('Reason'), 'Still noisy')
    await userEvent.click(within(dialog).getByRole('button', { name: /send back for rework/i }))

    await waitFor(() =>
      expect(act).toHaveBeenCalledWith('wo-1', 'reject', { reason: 'Still noisy', version: 2 }),
    )
  })

  it('explains when issued parts block a cancellation', async () => {
    vi.spyOn(workOrdersApi, 'act').mockRejectedValue(
      apiProblem(422, 'PARTS_NOT_SETTLED', 'Return these parts first: 2 pcs BRG-6204.'),
    )
    await signIn(manager)
    renderRoutes(routes, '/work-orders/wo-1')

    await userEvent.click(await screen.findByRole('button', { name: /cancel order/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Reason'), 'Duplicate')
    await userEvent.click(within(dialog).getByRole('button', { name: /cancel order/i }))

    expect(
      await within(dialog).findByText('Return these parts first: 2 pcs BRG-6204.'),
    ).toBeInTheDocument()
  })
})

describe('my work orders', () => {
  it('lists the unfinished orders the technician is on', async () => {
    await signIn(technician)
    renderRoutes(routes, '/my-work-orders')

    expect(
      await screen.findByRole('link', { name: /WO-000042 Replace main bearing/ }),
    ).toBeInTheDocument()
    expect(workOrdersApi.list).toHaveBeenCalledWith(
      expect.objectContaining({
        technicianId: me,
        status: ['OPEN', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD'],
      }),
    )
  })
})
