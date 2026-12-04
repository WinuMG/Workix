import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { inventoryApi } from '../inventory/inventoryApi'
import { line, mockInventoryPages } from '../inventory/testData'
import { apiProblem, page, renderRoutes, signIn, testUser } from '../test/utils'
import { mockWorkOrderPages, pickOption, workOrder } from './testData'
import { workOrdersApi } from './workOrdersApi'
import { partsInUseText } from './useWorkOrderParts'

const technician = [
  Permission.WORK_ORDER_READ,
  Permission.WORK_ORDER_EXECUTE,
  Permission.INVENTORY_READ,
]
const me = testUser().id

/** An order the signed-in test user leads. */
function mine(status: 'ASSIGNED' | 'IN_PROGRESS' | 'CLOSED' = 'ASSIGNED') {
  return workOrder({
    status,
    leadTechnician: { id: me, fullName: 'Tess Technician', active: true },
  })
}

async function openPartsTab() {
  await userEvent.click(await screen.findByRole('tab', { name: /parts/i }))
}

beforeEach(() => {
  mockWorkOrderPages()
  mockInventoryPages()
  vi.mocked(inventoryApi.workOrderParts).mockResolvedValue(page([line()]))
})

describe('the parts tab of a work order', () => {
  it('shows what the job needs next to the stock available now', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(mine())
    await signIn(technician)
    renderRoutes(routes, '/work-orders/wo-1')

    await openPartsTab()

    const row = (await screen.findByText('Ball bearing 6204')).closest('tr')!
    expect(within(row).getByText('4 EA')).toBeInTheDocument()
    expect(within(row).getByText('1 still to reserve')).toBeInTheDocument()
    expect(within(row).getByText('7 EA')).toBeInTheDocument()
    expect(inventoryApi.workOrderParts).toHaveBeenCalledWith(
      expect.objectContaining({ workOrderId: 'wo-1' }),
    )
  })

  it('lets the lead issue parts, reservation first', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(mine('IN_PROGRESS'))
    const act = vi.spyOn(inventoryApi, 'act').mockResolvedValue(line({ quantityIssued: 3 }))
    await signIn(technician)
    renderRoutes(routes, '/work-orders/wo-1')

    await openPartsTab()
    await userEvent.click(await screen.findByRole('button', { name: /issue/i }))
    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).getByText(/2 EA reserved for this order comes first/)).toBeInTheDocument()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Issue' }))

    await waitFor(() => expect(act).toHaveBeenCalledWith('line-1', 'issue', 2))
  })

  it('shows the server refusing when the stock ran out meanwhile', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(mine())
    vi.spyOn(inventoryApi, 'act').mockRejectedValue(
      apiProblem(
        422,
        'STOCK_INSUFFICIENT',
        'Not enough BRG-6204 in stock to reserve 1 EA: 0 EA available.',
      ),
    )
    await signIn(technician)
    renderRoutes(routes, '/work-orders/wo-1')

    await openPartsTab()
    await userEvent.click(await screen.findByRole('button', { name: 'Reserve' }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Reserve' }))

    expect(
      await within(dialog).findByText(
        'Not enough BRG-6204 in stock to reserve 1 EA: 0 EA available.',
      ),
    ).toBeInTheDocument()
  })

  it('shows the stock of a part while it is added', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(mine())
    const add = vi.spyOn(inventoryApi, 'addToWorkOrder').mockResolvedValue(line())
    await signIn(technician)
    renderRoutes(routes, '/work-orders/wo-1')

    await openPartsTab()
    await userEvent.click(await screen.findByRole('button', { name: /add part/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByLabelText('Spare part'))
    expect(await screen.findByText('7 EA available')).toBeInTheDocument()
    await pickOption('BRG-6204 · Ball bearing 6204')
    expect(
      await within(dialog).findByText('10 EA on hand, 3 EA reserved for other work orders.'),
    ).toBeInTheDocument()
    await userEvent.click(within(dialog).getByRole('button', { name: /add and reserve/i }))

    await waitFor(() =>
      expect(add).toHaveBeenCalledWith({
        workOrderId: 'wo-1',
        partId: 'part-1',
        quantity: 1,
        reserve: true,
      }),
    )
  })

  it('offers no changes to someone who does not lead the order', async () => {
    await signIn(technician)
    renderRoutes(routes, '/work-orders/wo-1')

    await openPartsTab()
    await screen.findByText('Ball bearing 6204')
    expect(screen.queryByRole('button', { name: /add part/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /issue/i })).not.toBeInTheDocument()
  })

  it('offers no changes once the order is closed', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(mine('CLOSED'))
    await signIn(technician)
    renderRoutes(routes, '/work-orders/wo-1')

    await openPartsTab()
    await screen.findByText('Ball bearing 6204')
    expect(screen.queryByRole('button', { name: /add part/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Return' })).not.toBeInTheDocument()
  })
})

describe('completing with parts from the store', () => {
  it('fills in the parts used from what was issued', async () => {
    vi.mocked(workOrdersApi.get).mockResolvedValue(mine('IN_PROGRESS'))
    vi.mocked(inventoryApi.workOrderParts).mockResolvedValue(
      page([line({ quantityInUse: 2 }), line({ id: 'line-2', quantityInUse: 0 })]),
    )
    await signIn(technician)
    renderRoutes(routes, '/work-orders/wo-1/complete')

    expect(await screen.findByDisplayValue('2 EA BRG-6204 Ball bearing 6204')).toBeInTheDocument()
  })

  it('lists only the parts still in use', () => {
    expect(
      partsInUseText([
        line({ quantityInUse: 1.5 }),
        line({ id: 'line-2', quantityInUse: 0 }),
        line({
          id: 'line-3',
          quantityInUse: 2,
          part: { ...line().part!, partNumber: 'OIL-46', name: 'Hydraulic oil', unit: 'L' },
        }),
      ]),
    ).toBe('1.5 EA BRG-6204 Ball bearing 6204; 2 L OIL-46 Hydraulic oil')
  })
})
