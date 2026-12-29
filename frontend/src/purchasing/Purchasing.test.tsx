import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { inventoryApi } from '../inventory/inventoryApi'
import { part } from '../inventory/testData'
import { apiProblem, page, renderRoutes, signIn } from '../test/utils'
import { estimatedTotal, isLate, purchaseRequestsApi, suppliersApi } from './purchasingApi'
import {
  listItem,
  mockPurchasingPages,
  request,
  requestLine,
  suggestion,
  supplier,
} from './testData'

const storekeeper = [
  Permission.INVENTORY_READ,
  Permission.INVENTORY_MANAGE,
  Permission.PURCHASE_REQUEST_CREATE,
]
const approver = [Permission.INVENTORY_READ, Permission.PURCHASE_REQUEST_APPROVE]
const technician = [Permission.INVENTORY_READ]

beforeEach(mockPurchasingPages)

describe('suppliers', () => {
  it('shows contacts, and no buttons to those who may only read', async () => {
    await signIn(technician)
    renderRoutes(routes, '/suppliers')

    expect(await screen.findByText('Bearings & Co')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /sales@bearings/ })).toHaveAttribute(
      'href',
      'mailto:sales@bearings.example',
    )
    expect(screen.getByRole('link', { name: /234 5678/ })).toHaveAttribute(
      'href',
      'tel:+94112345678',
    )
    expect(screen.queryByRole('button', { name: /new supplier/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /edit/i })).not.toBeInTheDocument()
  })

  it('shows a taken name next to its field', async () => {
    vi.spyOn(suppliersApi, 'create').mockRejectedValue(
      apiProblem(409, 'SUPPLIER_NAME_TAKEN', "A supplier named 'Belts' already exists."),
    )
    await signIn(storekeeper)
    renderRoutes(routes, '/suppliers')

    await userEvent.click(await screen.findByRole('button', { name: /new supplier/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Name'), ' Belts ')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add supplier' }))

    expect(
      await within(dialog).findByText("A supplier named 'Belts' already exists."),
    ).toBeInTheDocument()
    expect(suppliersApi.create).toHaveBeenCalledWith(
      expect.objectContaining({ name: 'Belts', email: null }),
    )
  })

  it('deactivates only after a confirmation', async () => {
    const setActive = vi
      .spyOn(suppliersApi, 'setActive')
      .mockResolvedValue(supplier({ active: false }))
    await signIn(storekeeper)
    renderRoutes(routes, '/suppliers')

    await userEvent.click(await screen.findByRole('button', { name: 'Deactivate Bearings & Co' }))
    expect(setActive).not.toHaveBeenCalled()
    await userEvent.click(await screen.findByRole('button', { name: 'Deactivate' }))

    await waitFor(() => expect(setActive).toHaveBeenCalledWith('supplier-1', false))
    expect(await screen.findByText('Bearings & Co is now deactivated.')).toBeInTheDocument()
  })
})

describe('the purchase request list', () => {
  it('shows what waits for whom and filters by a tile', async () => {
    await signIn(approver)
    renderRoutes(routes, '/purchase-requests')

    const row = (await screen.findByText('Ball bearing 6204 and 2 more')).closest('tr')!
    expect(within(row).getByText('Waiting for approval')).toBeInTheDocument()
    expect(within(row).getByText('$160.00')).toBeInTheDocument()
    expect(await screen.findByText('2 for you to decide')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /new purchase request/i })).not.toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: /^On order/ }))
    await waitFor(() =>
      expect(purchaseRequestsApi.list).toHaveBeenLastCalledWith(
        expect.objectContaining({ status: ['ORDERED', 'PARTIALLY_RECEIVED'] }),
      ),
    )
  })

  it('calls a delivery late only while it is on order', () => {
    expect(isLate({ status: 'ORDERED', expectedOn: '2020-01-01' })).toBe(true)
    expect(isLate({ status: 'RECEIVED', expectedOn: '2020-01-01' })).toBe(false)
    expect(isLate({ status: 'ORDERED', expectedOn: null })).toBe(false)
  })
})

describe('drafting a purchase request', () => {
  it('starts with a part, what fills the store up and its supplier', async () => {
    vi.mocked(inventoryApi.get).mockResolvedValue(
      part({
        suggestedOrder: 16,
        preferredSupplier: { id: 'supplier-1', name: 'Bearings & Co', active: true },
      }),
    )
    const create = vi.spyOn(purchaseRequestsApi, 'create').mockResolvedValue(request())
    const submit = vi
      .spyOn(purchaseRequestsApi, 'submit')
      .mockResolvedValue(request({ status: 'SUBMITTED', version: 4 }))
    await signIn(storekeeper)
    const { router } = renderRoutes(routes, '/purchase-requests/new?partId=part-1')

    expect(await screen.findByLabelText('Quantity')).toHaveValue('16')
    // 16 at 6.50 each
    await waitFor(() => expect(screen.getByText(/Estimated total/)).toHaveTextContent('$104.00'))
    await userEvent.type(screen.getByLabelText(/Reason/), 'Running low')
    await userEvent.click(screen.getByRole('button', { name: 'Submit for approval' }))

    await waitFor(() => expect(router.state.location.pathname).toBe('/purchase-requests/pr-1'))
    expect(create).toHaveBeenCalledWith({
      supplierId: 'supplier-1',
      reason: 'Running low',
      neededBy: null,
      lines: [{ partId: 'part-1', quantity: 16, estimatedUnitCost: 6.5 }],
    })
    expect(submit).toHaveBeenCalledWith('pr-1', 3)
  })

  it('adds the low parts that nobody requested yet', async () => {
    vi.mocked(purchaseRequestsApi.suggestions).mockResolvedValue([
      suggestion(),
      suggestion({ id: 'part-2', partNumber: 'BLT-1', name: 'V-belt' }, { suggestedQuantity: 8 }),
      suggestion(
        { id: 'part-3', partNumber: 'SEAL-1', name: 'Seal' },
        { openRequests: [{ id: 'pr-9', numberLabel: 'PR-000009', status: 'ORDERED' }] },
      ),
    ])
    await signIn(storekeeper)
    renderRoutes(routes, '/purchase-requests/new')

    await userEvent.click(await screen.findByRole('button', { name: /add low-stock parts/i }))

    expect(await screen.findByText('2 parts low on stock added.')).toBeInTheDocument()
    expect(screen.getAllByLabelText('Quantity')).toHaveLength(2)
    expect(screen.getByText('BLT-1 · V-belt')).toBeInTheDocument()
    expect(screen.queryByText('SEAL-1 · Seal')).not.toBeInTheDocument()
  })

  it('asks for a part and a quantity', async () => {
    const create = vi.spyOn(purchaseRequestsApi, 'create')
    await signIn(storekeeper)
    renderRoutes(routes, '/purchase-requests/new')

    await userEvent.click(await screen.findByRole('button', { name: 'Save draft' }))

    expect(await screen.findByText('Choose a part.')).toBeInTheDocument()
    expect(screen.getByText('Enter a quantity.')).toBeInTheDocument()
    expect(create).not.toHaveBeenCalled()
  })

  it('says why a request cannot be edited any more', async () => {
    vi.mocked(purchaseRequestsApi.get).mockResolvedValue(request({ status: 'ORDERED' }))
    await signIn(storekeeper)
    renderRoutes(routes, '/purchase-requests/pr-1/edit')

    expect(await screen.findByText('PR-000001 can no longer be edited')).toBeInTheDocument()
  })
})

describe('one purchase request', () => {
  it('offers only the steps the server allows', async () => {
    vi.mocked(purchaseRequestsApi.get).mockResolvedValue(
      request({
        status: 'SUBMITTED',
        submittedAt: '2026-11-01T09:00:00Z',
        allowedActions: ['APPROVE', 'REJECT'],
      }),
    )
    const reject = vi
      .spyOn(purchaseRequestsApi, 'reject')
      .mockResolvedValue(request({ status: 'REJECTED' }))
    await signIn(approver)
    renderRoutes(routes, '/purchase-requests/pr-1')

    expect(await screen.findByRole('button', { name: /approve/i })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /edit|receive|ordered/i })).not.toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: /reject/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Reject request' }))
    expect(await within(dialog).findByText('Say why it is rejected.')).toBeInTheDocument()
    await userEvent.type(within(dialog).getByLabelText('Reason'), 'Too expensive')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Reject request' }))

    await waitFor(() => expect(reject).toHaveBeenCalledWith('pr-1', 3, 'Too expensive'))
    expect(await screen.findByText('PR-000001 rejected.')).toBeInTheDocument()
  })

  it('tells an approver why they cannot decide about their own request', async () => {
    vi.mocked(purchaseRequestsApi.get).mockResolvedValue(
      request({ status: 'SUBMITTED', submittedAt: '2026-11-01T09:00:00Z' }),
    )
    await signIn(approver)
    renderRoutes(routes, '/purchase-requests/pr-1')

    expect(await screen.findByText(/someone else has to decide/)).toBeInTheDocument()
  })

  it('receives what arrived and leaves the rest on order', async () => {
    const belt = requestLine({
      id: 'line-2',
      part: { ...requestLine().part!, id: 'part-2', partNumber: 'BLT-1', name: 'V-belt' },
      quantity: 8,
      quantityOutstanding: 3,
      quantityReceived: 5,
      estimatedUnitCost: 10,
    })
    vi.mocked(purchaseRequestsApi.get).mockResolvedValue(
      request({
        status: 'PARTIALLY_RECEIVED',
        submittedAt: '2026-11-01T09:00:00Z',
        decidedAt: '2026-11-01T10:00:00Z',
        orderedAt: '2026-11-01T11:00:00Z',
        lastReceivedAt: '2026-11-05T11:00:00Z',
        lines: [requestLine(), belt],
        allowedActions: ['RECEIVE', 'CLOSE'],
      }),
    )
    const receive = vi
      .spyOn(purchaseRequestsApi, 'receive')
      .mockResolvedValue(request({ status: 'PARTIALLY_RECEIVED' }))
    await signIn(storekeeper)
    renderRoutes(routes, '/purchase-requests/pr-1')

    await userEvent.click(await screen.findByRole('button', { name: /receive goods/i }))
    const dialog = await screen.findByRole('dialog')
    const bearing = within(dialog).getByRole('group', { name: 'Ball bearing 6204' })
    const beltRow = within(dialog).getByRole('group', { name: 'V-belt' })
    // Everything that is missing, at the estimated cost: 16 * 5 + 3 * 10
    await waitFor(() =>
      expect(within(dialog).getByText(/This delivery is worth/)).toHaveTextContent('$110.00'),
    )

    const arrived = within(bearing).getByLabelText('Arrived')
    await userEvent.clear(arrived)
    await userEvent.type(arrived, '17')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Receive into stock' }))
    expect(await within(bearing).findByText('Only 16 is still on order.')).toBeInTheDocument()
    expect(receive).not.toHaveBeenCalled()

    await userEvent.clear(arrived)
    await userEvent.type(arrived, '6')
    const beltArrived = within(beltRow).getByLabelText('Arrived')
    await userEvent.clear(beltArrived)
    await userEvent.type(beltArrived, '0')
    await userEvent.type(within(dialog).getByLabelText(/Delivery note/), 'DN-1')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Receive into stock' }))

    await waitFor(() =>
      expect(receive).toHaveBeenCalledWith('pr-1', {
        version: 3,
        reference: 'DN-1',
        notes: null,
        lines: [{ lineId: 'line-1', quantity: 6, unitCost: 5 }],
      }),
    )
  }, 15_000)

  it('shows how things stand when someone else was faster', async () => {
    vi.mocked(purchaseRequestsApi.get).mockResolvedValue(request({ allowedActions: ['SUBMIT'] }))
    vi.spyOn(purchaseRequestsApi, 'submit').mockRejectedValue(
      apiProblem(409, 'STALE_VERSION', 'Changed in the meantime.'),
    )
    await signIn(storekeeper)
    renderRoutes(routes, '/purchase-requests/pr-1')

    await userEvent.click(await screen.findByRole('button', { name: /submit for approval/i }))

    expect(await screen.findByText(/changed in the meantime. The page now shows/)).toBeVisible()
    await waitFor(() => expect(purchaseRequestsApi.get).toHaveBeenCalledTimes(2))
  })
})

describe('the estimated total', () => {
  it('never passes off a missing price as zero', () => {
    expect(estimatedTotal({ estimatedTotal: 80, unpricedParts: 0 }, 'LKR')).toMatch(/80\.00$/)
    expect(estimatedTotal({ estimatedTotal: 80, unpricedParts: 1 }, 'LKR')).toMatch(
      /80\.00 \+ 1 part without a price$/,
    )
    expect(estimatedTotal({ estimatedTotal: 0, unpricedParts: 2 }, 'LKR')).toBe('Not known')
  })
})

describe('the start page', () => {
  it('shows approvers what waits for them, without their own requests', async () => {
    vi.mocked(purchaseRequestsApi.list).mockResolvedValue(
      page([
        listItem(),
        listItem({
          id: 'pr-2',
          numberLabel: 'PR-000002',
          requestedBy: { id: 'me', fullName: 'Finn Factory', active: true },
        }),
      ]),
    )
    await signIn(approver, { id: 'me' })
    renderRoutes(routes, '/')

    expect(await screen.findByText('PR-000001')).toBeInTheDocument()
    expect(screen.queryByText('PR-000002')).not.toBeInTheDocument()
  })
})
