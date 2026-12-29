import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { apiProblem, page, renderRoutes, signIn } from '../test/utils'
import { inventoryApi } from './inventoryApi'
import { line, mockInventoryPages, part } from './testData'

const storekeeper = [Permission.INVENTORY_READ, Permission.INVENTORY_MANAGE]
const technician = [Permission.INVENTORY_READ]

beforeEach(() => {
  mockInventoryPages([
    part(),
    part({
      id: 'part-2',
      partNumber: 'BLT-SPA',
      name: 'V-belt SPA 1250',
      quantityOnHand: 0,
      quantityReserved: 0,
      quantityAvailable: 0,
      lowStock: true,
    }),
  ])
})

describe('the parts list', () => {
  it('shows each part with its stock and the store at a glance', async () => {
    await signIn(technician)
    renderRoutes(routes, '/inventory')

    const bearing = (await screen.findByText('Ball bearing 6204')).closest('tr')!
    expect(within(bearing).getByText('10 EA')).toBeInTheDocument()
    expect(within(bearing).getByText('7 EA')).toBeInTheDocument()
    expect(within(bearing).getByText('In stock')).toBeInTheDocument()
    const belt = screen.getByText('V-belt SPA 1250').closest('tr')!
    expect(within(belt).getByText('Out of stock')).toBeInTheDocument()
    expect(await screen.findByText('$1,234.50')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /new part/i })).not.toBeInTheDocument()
  })

  it('lists the parts to reorder from the low stock tile', async () => {
    await signIn(technician)
    renderRoutes(routes, '/inventory')

    await userEvent.click(await screen.findByRole('button', { name: /low on stock/i }))

    await waitFor(() =>
      expect(inventoryApi.list).toHaveBeenLastCalledWith(
        expect.objectContaining({ lowStock: true, active: true }),
      ),
    )
  })

  it('shows a taken part number next to its field', async () => {
    vi.spyOn(inventoryApi, 'create').mockRejectedValue(
      apiProblem(409, 'PART_NUMBER_TAKEN', "A part with part number 'BRG-6204' already exists."),
    )
    await signIn(storekeeper)
    renderRoutes(routes, '/inventory')

    await userEvent.click(await screen.findByRole('button', { name: /new part/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Part number'), 'brg-6204')
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Bearing')
    await userEvent.click(within(dialog).getByRole('button', { name: /register part/i }))

    expect(
      await within(dialog).findByText("A part with part number 'BRG-6204' already exists."),
    ).toBeInTheDocument()
    expect(inventoryApi.create).toHaveBeenCalledWith(
      expect.objectContaining({
        partNumber: 'brg-6204',
        name: 'Bearing',
        unit: 'EA',
        active: true,
      }),
    )
  })
})

describe('one part', () => {
  it('shows its movements and the work orders it is on', async () => {
    vi.mocked(inventoryApi.movements).mockResolvedValue(
      page([
        {
          id: 'mv-1',
          type: 'ISSUE',
          quantity: -2,
          unitCost: 6.5,
          value: -13,
          quantityAfter: 10,
          averageCostAfter: 6.5,
          adjustmentReason: null,
          reference: null,
          notes: null,
          workOrder: { id: 'wo-1', numberLabel: 'WO-000042', status: 'IN_PROGRESS' },
          purchaseRequest: null,
          performedBy: { id: 'user-ravi', fullName: 'Ravi Perera', active: true },
          createdAt: '2026-11-02T08:00:00Z',
        },
      ]),
    )
    vi.mocked(inventoryApi.workOrderParts).mockResolvedValue(page([line()]))
    await signIn(technician)
    renderRoutes(routes, '/inventory/parts/part-1')

    const issue = (await screen.findByText('Issued')).closest('tr')!
    expect(within(issue).getByText('-2 EA')).toBeInTheDocument()
    expect(within(issue).getByText('WO-000042')).toBeInTheDocument()
    expect(within(issue).getByText('Ravi Perera')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('tab', { name: 'Work orders' }))
    expect(await screen.findByText('Assigned')).toBeInTheDocument()
  })

  it('receives stock and previews the new average cost', async () => {
    const receive = vi
      .spyOn(inventoryApi, 'receive')
      .mockResolvedValue(part({ quantityOnHand: 20 }))
    await signIn(storekeeper)
    renderRoutes(routes, '/inventory/parts/part-1')

    await userEvent.click(await screen.findByRole('button', { name: /receive stock/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Quantity'), '10')
    const cost = within(dialog).getByLabelText('Unit cost')
    await userEvent.clear(cost)
    await userEvent.type(cost, '8.5')
    // (10 * 6.50 + 10 * 8.50) / 20 = 7.50
    expect(await within(dialog).findByText(/after this receipt \$7\.50/)).toBeInTheDocument()
    await userEvent.type(within(dialog).getByLabelText('Delivery note or order number'), 'GRN-7')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Receive' }))

    await waitFor(() =>
      expect(receive).toHaveBeenCalledWith('part-1', {
        quantity: 10,
        unitCost: 8.5,
        reference: 'GRN-7',
        notes: null,
      }),
    )
  })

  it('works out an adjustment from the counted quantity', async () => {
    const adjust = vi.spyOn(inventoryApi, 'adjust').mockResolvedValue(part({ quantityOnHand: 8 }))
    await signIn(storekeeper)
    renderRoutes(routes, '/inventory/parts/part-1')

    await userEvent.click(await screen.findByRole('button', { name: /adjust/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Counted on the shelf'), '8')
    expect(await within(dialog).findByText('-2: 8 EA on hand afterwards.')).toBeInTheDocument()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Adjust' }))

    await waitFor(() =>
      expect(adjust).toHaveBeenCalledWith('part-1', {
        change: -2,
        reason: 'COUNT_CORRECTION',
        reference: null,
        notes: null,
      }),
    )
  })

  it('will not count reserved stock away', async () => {
    const adjust = vi.spyOn(inventoryApi, 'adjust')
    await signIn(storekeeper)
    renderRoutes(routes, '/inventory/parts/part-1')

    await userEvent.click(await screen.findByRole('button', { name: /adjust/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Counted on the shelf'), '1')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Adjust' }))

    expect(
      await within(dialog).findByText('3 EA is reserved for work orders and must stay.'),
    ).toBeInTheDocument()
    expect(adjust).not.toHaveBeenCalled()
  })
})
