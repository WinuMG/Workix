import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { equipmentApi } from '../equipment/equipmentApi'
import { summary as equipmentSummary } from '../equipment/testData'
import { page, renderRoutes, signIn } from '../test/utils'
import { summary } from '../workorders/testData'
import { workOrdersApi } from '../workorders/workOrdersApi'

beforeEach(() => {
  vi.spyOn(equipmentApi, 'summary').mockResolvedValue(equipmentSummary)
  vi.spyOn(workOrdersApi, 'list').mockResolvedValue({
    ...page([summary({ title: 'Replace main bearing', priority: 'CRITICAL', priorityScore: 4.4 })]),
    totalElements: 3,
  })
})

describe('dashboard', () => {
  it('greets the user and shows their roles', async () => {
    await signIn([], { fullName: 'Tess Technician', roles: ['MAINTENANCE_TECHNICIAN'] })
    renderRoutes(routes, '/')

    expect(await screen.findByText(/, Tess Technician$/)).toBeInTheDocument()
    expect(screen.getByText('Maintenance technician')).toBeInTheDocument()
  })

  it('shows the work and the equipment to a maintenance manager', async () => {
    await signIn([
      Permission.WORK_ORDER_READ,
      Permission.WORK_ORDER_MANAGE,
      Permission.EQUIPMENT_READ,
    ])
    renderRoutes(routes, '/')

    expect(await screen.findByText('Needs attention')).toBeInTheDocument()
    expect(await screen.findByText('Replace main bearing')).toBeInTheDocument()
    expect(screen.getByText('Critical · 4.40')).toBeInTheDocument()
    expect(screen.getByText('Open work orders')).toBeInTheDocument()
    // 5 of the 8 machines in service run.
    expect(await screen.findByText('63%')).toBeInTheDocument()
    expect(workOrdersApi.list).toHaveBeenCalledWith(
      expect.objectContaining({ priority: ['CRITICAL', 'HIGH'], size: 1 }),
    )
  })

  it('shows a technician their own work', async () => {
    await signIn([Permission.WORK_ORDER_READ, Permission.WORK_ORDER_EXECUTE], { id: 'tech-1' })
    renderRoutes(routes, '/')

    expect(await screen.findByText('My most urgent work')).toBeInTheDocument()
    await waitFor(() =>
      expect(workOrdersApi.list).toHaveBeenCalledWith(
        expect.objectContaining({ technicianId: 'tech-1', size: 5 }),
      ),
    )
  })

  it('leaves out what the user may not see', async () => {
    await signIn([Permission.INVENTORY_READ])
    renderRoutes(routes, '/')

    const shortcuts = await screen.findByRole('region', { name: 'Go to' })
    expect(within(shortcuts).getByRole('button', { name: /inventory/i })).toBeInTheDocument()
    expect(screen.queryByText('Needs attention')).not.toBeInTheDocument()
    expect(screen.queryByText('Equipment health')).not.toBeInTheDocument()
    expect(workOrdersApi.list).not.toHaveBeenCalled()
    expect(equipmentApi.summary).not.toHaveBeenCalled()
  })

  it('opens the breakdown report from the quick actions', async () => {
    await signIn([Permission.BREAKDOWN_REPORT])
    renderRoutes(routes, '/')

    vi.spyOn(equipmentApi, 'list').mockResolvedValue(page([]))
    const welcome = await screen.findByRole('region', { name: 'Welcome' })
    await userEvent.click(within(welcome).getByRole('button', { name: /report breakdown/i }))
    expect(await screen.findByRole('heading', { name: /report a breakdown/i })).toBeInTheDocument()
  })
})
