import { vi } from 'vitest'
import { mockInventoryPages, part } from '../inventory/testData'
import { page } from '../test/utils'
import {
  purchaseRequestsApi,
  suppliersApi,
  type PartOnRequest,
  type PurchaseRequest,
  type PurchaseRequestLine,
  type PurchaseRequestListItem,
  type PurchaseSuggestion,
  type Supplier,
} from './purchasingApi'

const REQUESTER = { id: 'user-mia', fullName: 'Mia Manager', active: true }

export function supplier(overrides: Partial<Supplier> = {}): Supplier {
  return {
    id: 'supplier-1',
    name: 'Bearings & Co',
    contactName: 'Nimal Perera',
    email: 'sales@bearings.example',
    phone: '+94 11 234 5678',
    address: null,
    notes: null,
    active: true,
    createdAt: '2026-11-01T08:00:00Z',
    updatedAt: '2026-11-01T08:00:00Z',
    version: 1,
    ...overrides,
  }
}

function requestedPart(overrides: Partial<PartOnRequest> = {}): PartOnRequest {
  const { id, partNumber, name, unit, active, critical, averageUnitCost } = part()
  return {
    id,
    partNumber,
    name,
    unit,
    active,
    critical,
    averageUnitCost,
    quantityOnHand: 4,
    quantityAvailable: 4,
    minimumStock: 5,
    maximumStock: 20,
    lowStock: true,
    ...overrides,
  }
}

export function requestLine(overrides: Partial<PurchaseRequestLine> = {}): PurchaseRequestLine {
  return {
    id: 'line-1',
    part: requestedPart(),
    quantity: 16,
    quantityReceived: 0,
    quantityOutstanding: 16,
    estimatedUnitCost: 5,
    estimatedCost: 80,
    ...overrides,
  }
}

export function request(overrides: Partial<PurchaseRequest> = {}): PurchaseRequest {
  return {
    id: 'pr-1',
    numberLabel: 'PR-000001',
    status: 'DRAFT',
    origin: 'MANUAL',
    supplier: { id: 'supplier-1', name: 'Bearings & Co', active: true },
    reason: 'Below the minimum',
    neededBy: null,
    lines: [requestLine()],
    estimatedTotal: 80,
    unpricedParts: 0,
    requestedBy: REQUESTER,
    submittedBy: null,
    submittedAt: null,
    decidedBy: null,
    decidedAt: null,
    decisionNote: null,
    orderedBy: null,
    orderedAt: null,
    orderReference: null,
    expectedOn: null,
    lastReceivedAt: null,
    endedBy: null,
    endedAt: null,
    endNote: null,
    allowedActions: [],
    createdAt: '2026-11-01T08:00:00Z',
    updatedAt: '2026-11-01T08:00:00Z',
    version: 3,
    ...overrides,
  }
}

export function listItem(
  overrides: Partial<PurchaseRequestListItem> = {},
): PurchaseRequestListItem {
  return {
    id: 'pr-1',
    numberLabel: 'PR-000001',
    status: 'SUBMITTED',
    origin: 'MANUAL',
    supplier: null,
    partCount: 3,
    firstPartName: 'Ball bearing 6204',
    estimatedTotal: 160,
    unpricedParts: 0,
    neededBy: null,
    expectedOn: null,
    requestedBy: REQUESTER,
    createdAt: '2026-11-01T08:00:00Z',
    submittedAt: '2026-11-01T09:00:00Z',
    ...overrides,
  }
}

export function suggestion(
  partOverrides: Partial<PartOnRequest> = {},
  overrides: Partial<PurchaseSuggestion> = {},
): PurchaseSuggestion {
  return {
    part: requestedPart(partOverrides),
    preferredSupplier: null,
    quantityOnOrder: 0,
    suggestedQuantity: 16,
    estimatedCost: 80,
    openRequests: [],
    ...overrides,
  }
}

/** The calls the purchasing pages make. */
export function mockPurchasingPages() {
  mockInventoryPages()
  vi.spyOn(suppliersApi, 'list').mockResolvedValue(page([supplier()]))
  vi.spyOn(suppliersApi, 'get').mockResolvedValue(supplier())
  vi.spyOn(purchaseRequestsApi, 'list').mockResolvedValue(page([listItem()]))
  vi.spyOn(purchaseRequestsApi, 'get').mockResolvedValue(request())
  vi.spyOn(purchaseRequestsApi, 'suggestions').mockResolvedValue([])
  vi.spyOn(purchaseRequestsApi, 'summary').mockResolvedValue({
    drafts: 1,
    submitted: 2,
    toDecide: 2,
    approved: 3,
    onOrder: 4,
    onOrderCost: 250,
  })
}
