import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { apiProblem, renderRoutes, signIn } from '../test/utils'
import { mockWorkOrderPages, pickOption, workOrder } from './testData'
import { workOrdersApi } from './workOrdersApi'

beforeEach(async () => {
  await signIn([
    Permission.WORK_ORDER_READ,
    Permission.WORK_ORDER_MANAGE,
    Permission.EQUIPMENT_READ,
    Permission.ORGANIZATION_READ,
  ])
  mockWorkOrderPages()
})

async function chooseEquipment() {
  await userEvent.click(await screen.findByLabelText('Equipment'))
  await pickOption('PRS-01 · 200 t hydraulic press')
}

describe('work order form', () => {
  it('creates an order with instructions and a checklist', async () => {
    const create = vi
      .spyOn(workOrdersApi, 'create')
      .mockResolvedValue(workOrder({ id: 'wo-9', status: 'OPEN' }))
    const { router } = renderRoutes(routes, '/work-orders/new')

    await chooseEquipment()
    await userEvent.type(screen.getByLabelText('Title'), ' Replace main bearing ')
    await userEvent.click(screen.getByRole('radio', { name: 'Critical' }).closest('label')!)
    await userEvent.type(
      screen.getByLabelText(/^Instructions/),
      'Lock out the main isolator first.',
    )
    await userEvent.click(screen.getByRole('button', { name: /add task/i }))
    await userEvent.type(screen.getByLabelText('Task 1'), 'Isolate power')
    await userEvent.click(screen.getByRole('button', { name: /add task/i }))
    await userEvent.type(screen.getByLabelText('Task 2'), 'Replace bearing')
    await userEvent.click(screen.getByRole('button', { name: 'Create work order' }))

    await waitFor(() =>
      expect(create).toHaveBeenCalledWith({
        equipmentId: 'eq-1',
        type: 'CORRECTIVE',
        title: 'Replace main bearing',
        description: null,
        maintenanceInstructions: 'Lock out the main isolator first.',
        priority: 'CRITICAL',
        dueDate: null,
        estimatedMinutes: null,
        tasks: ['Isolate power', 'Replace bearing'],
        assignment: null,
      }),
    )
    await waitFor(() => expect(router.state.location.pathname).toBe('/work-orders/wo-9'))
  })

  it('assigns a lead technician and helpers while creating', async () => {
    const create = vi.spyOn(workOrdersApi, 'create').mockResolvedValue(workOrder())
    renderRoutes(routes, '/work-orders/new')

    await chooseEquipment()
    await userEvent.type(screen.getByLabelText('Title'), 'Replace main bearing')
    await userEvent.click(screen.getByLabelText(/^Lead technician/))
    await pickOption('Ravi Perera (ravi@example.com)')
    await userEvent.click(screen.getByLabelText(/^Helpers/))
    await pickOption('Nimal Silva (nimal@example.com)')
    await userEvent.click(screen.getByRole('button', { name: 'Create work order' }))

    await waitFor(() =>
      expect(create).toHaveBeenCalledWith(
        expect.objectContaining({
          assignment: { leadTechnicianId: 'user-ravi', helperIds: ['user-nimal'] },
        }),
      ),
    )
  })

  it('requires the equipment and a title', async () => {
    const create = vi.spyOn(workOrdersApi, 'create')
    renderRoutes(routes, '/work-orders/new')

    await userEvent.click(await screen.findByRole('button', { name: 'Create work order' }))

    expect(await screen.findByText('Choose the equipment.')).toBeInTheDocument()
    expect(screen.getByText('Enter a title.')).toBeInTheDocument()
    expect(create).not.toHaveBeenCalled()
  })

  it('shows retired equipment next to the equipment field', async () => {
    vi.spyOn(workOrdersApi, 'create').mockRejectedValue(
      apiProblem(422, 'EQUIPMENT_RETIRED', 'Equipment PRS-01 is retired and cannot get new work.'),
    )
    renderRoutes(routes, '/work-orders/new')

    await chooseEquipment()
    await userEvent.type(screen.getByLabelText('Title'), 'Fix it')
    await userEvent.click(screen.getByRole('button', { name: 'Create work order' }))

    expect(
      await screen.findByText('Equipment PRS-01 is retired and cannot get new work.'),
    ).toBeInTheDocument()
  })

  it('changes the plan with the version it was read at', async () => {
    const update = vi.spyOn(workOrdersApi, 'update').mockResolvedValue(workOrder({ version: 3 }))
    renderRoutes(routes, '/work-orders/wo-1/edit')

    const instructions = await screen.findByLabelText(/^Instructions/)
    expect(instructions).toHaveValue('Lock out the main isolator.\nUse the bearing puller.')
    await userEvent.clear(instructions)
    await userEvent.type(instructions, 'Use the hydraulic puller.')
    await userEvent.click(screen.getByRole('button', { name: 'Remove task 1' }))
    await userEvent.click(screen.getByRole('button', { name: 'Save changes' }))

    await waitFor(() =>
      expect(update).toHaveBeenCalledWith('wo-1', {
        title: 'Replace main bearing',
        description: 'Grinding noise from the drive side',
        maintenanceInstructions: 'Use the hydraulic puller.',
        priority: 'HIGH',
        dueDate: '2099-11-20',
        estimatedMinutes: 90,
        tasks: ['Replace bearing'],
        version: 2,
      }),
    )
  })

  it('locks the plan once the work has started', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(workOrder({ status: 'IN_PROGRESS' }))
    renderRoutes(routes, '/work-orders/wo-1/edit')

    expect(
      await screen.findByText('The work has started, so the plan can no longer be changed.'),
    ).toBeInTheDocument()
    expect(screen.getByLabelText(/^Instructions/)).toBeDisabled()
  })
})
