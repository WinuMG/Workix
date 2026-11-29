import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { equipmentApi } from '../equipment/equipmentApi'
import { renderRoutes, signIn, testUser } from '../test/utils'
import { mockWorkOrderPages, summary } from './testData'
import { workOrdersApi } from './workOrdersApi'

const manager = [
  Permission.WORK_ORDER_READ,
  Permission.WORK_ORDER_MANAGE,
  Permission.EQUIPMENT_READ,
  Permission.ORGANIZATION_READ,
]

describe('work order list', () => {
  beforeEach(() => {
    mockWorkOrderPages([
      summary(),
      summary({
        id: 'wo-2',
        numberLabel: 'WO-000043',
        title: 'Check conveyor belt',
        status: 'OPEN',
        priority: 'CRITICAL',
        priorityScore: 4.65,
        dueDate: '2020-01-01',
        leadTechnician: null,
      }),
    ])
  })

  it('shows each order with its priority, status, lead technician and due date', async () => {
    await signIn(manager)
    renderRoutes(routes, '/work-orders')

    const row = (await screen.findByText('Replace main bearing')).closest('tr')!
    expect(within(row).getByText('WO-000042')).toBeInTheDocument()
    expect(within(row).getByText('High')).toBeInTheDocument()
    expect(within(row).getByText('Assigned')).toBeInTheDocument()
    expect(within(row).getByText('Ravi Perera')).toBeInTheDocument()

    const late = screen.getByText('Check conveyor belt').closest('tr')!
    expect(within(late).getByText('Critical · 4.65')).toBeInTheDocument()
    expect(within(late).getByText('Not assigned')).toBeInTheDocument()
    expect(within(late).getByText('Overdue')).toBeInTheDocument()
  })

  it('lists unfinished work in priority order unless asked otherwise', async () => {
    await signIn(manager)
    renderRoutes(routes, '/work-orders')

    await screen.findByText('Replace main bearing')
    expect(workOrdersApi.list).toHaveBeenCalledWith(
      expect.objectContaining({
        status: ['OPEN', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD'],
        sort: undefined,
      }),
    )
  })

  it('searches and filters through the address', async () => {
    await signIn(manager)
    const { router } = renderRoutes(routes, '/work-orders')

    await userEvent.type(await screen.findByLabelText('Search work orders'), 'WO-000042{Enter}')
    await waitFor(() =>
      expect(workOrdersApi.list).toHaveBeenLastCalledWith(
        expect.objectContaining({ q: 'WO-000042' }),
      ),
    )
    expect(router.state.location.search).toBe('?q=WO-000042')
  })

  it('lets managers filter by technician and create orders', async () => {
    await signIn(manager)
    renderRoutes(routes, '/work-orders?technicianId=user-ravi')

    expect(await screen.findByRole('button', { name: /new work order/i })).toBeInTheDocument()
    expect(screen.getByLabelText('Technician')).toBeInTheDocument()
    await waitFor(() =>
      expect(workOrdersApi.list).toHaveBeenCalledWith(
        expect.objectContaining({ technicianId: 'user-ravi' }),
      ),
    )
  })

  it('lets technicians see their own work but not create any', async () => {
    await signIn([Permission.WORK_ORDER_READ, Permission.WORK_ORDER_EXECUTE])
    renderRoutes(routes, '/work-orders')

    await screen.findByText('Replace main bearing')
    expect(screen.queryByRole('button', { name: /new work order/i })).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Technician')).not.toBeInTheDocument()
    expect(workOrdersApi.technicians).not.toHaveBeenCalled()
    // Without EQUIPMENT_READ there is no equipment filter (it would search the registry).
    expect(screen.queryByLabelText('Equipment')).not.toBeInTheDocument()
    expect(equipmentApi.list).not.toHaveBeenCalled()

    await userEvent.click(screen.getByRole('checkbox', { name: 'Assigned to me' }))
    await waitFor(() =>
      expect(workOrdersApi.list).toHaveBeenLastCalledWith(
        expect.objectContaining({ technicianId: testUser().id }),
      ),
    )
  })
})
