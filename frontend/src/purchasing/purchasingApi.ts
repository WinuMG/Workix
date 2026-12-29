import dayjs from 'dayjs'
import { formatMoney } from '../admin/format'
import { apiClient } from '../api/client'
import type { PageParams, PageResponse } from '../api/types'
import type { Tone } from '../admin/ui/tones'
import type { PersonReference } from '../workorders/workOrdersApi'

export type PurchaseRequestStatus =
  | 'DRAFT'
  | 'SUBMITTED'
  | 'APPROVED'
  | 'REJECTED'
  | 'ORDERED'
  | 'PARTIALLY_RECEIVED'
  | 'RECEIVED'
  | 'CLOSED'
  | 'CANCELLED'

/** What the server lets the logged-in user do with a request now. */
export type PurchaseAction =
  'EDIT' | 'SUBMIT' | 'APPROVE' | 'REJECT' | 'ORDER' | 'RECEIVE' | 'CLOSE' | 'CANCEL'

export const STATUS: Record<PurchaseRequestStatus, { label: string; tone: Tone }> = {
  DRAFT: { label: 'Draft', tone: 'neutral' },
  SUBMITTED: { label: 'Waiting for approval', tone: 'warning' },
  APPROVED: { label: 'Approved', tone: 'accent' },
  REJECTED: { label: 'Rejected', tone: 'critical' },
  ORDERED: { label: 'Ordered', tone: 'accent' },
  PARTIALLY_RECEIVED: { label: 'Partly received', tone: 'serious' },
  RECEIVED: { label: 'Received', tone: 'good' },
  CLOSED: { label: 'Closed', tone: 'neutral' },
  CANCELLED: { label: 'Cancelled', tone: 'neutral' },
}

export const STATUSES = Object.keys(STATUS) as PurchaseRequestStatus[]

/** Something may still arrive. */
export const ON_ORDER: PurchaseRequestStatus[] = ['ORDERED', 'PARTIALLY_RECEIVED']

/** How dates without a time travel to and from the API. */
export const DATE = 'YYYY-MM-DD'

export interface Supplier {
  id: string
  name: string
  contactName: string | null
  email: string | null
  phone: string | null
  address: string | null
  notes: string | null
  active: boolean
  createdAt: string
  updatedAt: string
  version: number
}

export interface SupplierRequest {
  name: string
  contactName: string | null
  email: string | null
  phone: string | null
  address: string | null
  notes: string | null
}

export interface SupplierFilter extends PageParams {
  q?: string
  active?: boolean
}

export interface SupplierReference {
  id: string
  name: string
  active: boolean
}

export interface PurchaseRequestReference {
  id: string
  numberLabel: string
  status: PurchaseRequestStatus
}

export interface PurchaseRequestListItem {
  id: string
  numberLabel: string
  status: PurchaseRequestStatus
  origin: 'MANUAL' | 'RECOMMENDATION'
  supplier: SupplierReference | null
  partCount: number
  firstPartName: string | null
  estimatedTotal: number
  /** Parts without a known cost, so missing from the total. */
  unpricedParts: number
  neededBy: string | null
  expectedOn: string | null
  requestedBy: PersonReference
  createdAt: string
  submittedAt: string | null
}

/** A part on a request, with its stock now. */
export interface PartOnRequest {
  id: string
  partNumber: string
  name: string
  unit: string
  active: boolean
  critical: boolean
  quantityOnHand: number
  quantityAvailable: number
  minimumStock: number
  maximumStock: number | null
  averageUnitCost: number
  lowStock: boolean
}

export interface PurchaseRequestLine {
  id: string
  part: PartOnRequest | null
  quantity: number
  quantityReceived: number
  quantityOutstanding: number
  estimatedUnitCost: number
  estimatedCost: number
}

export interface PurchaseRequest {
  id: string
  numberLabel: string
  status: PurchaseRequestStatus
  /** Drafted for an accepted recommendation, or by someone. */
  origin: 'MANUAL' | 'RECOMMENDATION'
  supplier: SupplierReference | null
  reason: string | null
  neededBy: string | null
  lines: PurchaseRequestLine[]
  estimatedTotal: number
  /** Parts without a known cost, so missing from the total. */
  unpricedParts: number
  requestedBy: PersonReference
  submittedBy: PersonReference | null
  submittedAt: string | null
  decidedBy: PersonReference | null
  decidedAt: string | null
  /** Given with the approval, or why it was rejected. */
  decisionNote: string | null
  orderedBy: PersonReference | null
  orderedAt: string | null
  orderReference: string | null
  expectedOn: string | null
  lastReceivedAt: string | null
  /** Who cancelled or closed it. */
  endedBy: PersonReference | null
  endedAt: string | null
  endNote: string | null
  allowedActions: PurchaseAction[]
  createdAt: string
  updatedAt: string
  version: number
}

export interface PurchaseRequestFilter extends PageParams {
  q?: string
  status?: PurchaseRequestStatus[]
  supplierId?: string
  partId?: string
  mine?: boolean
}

export interface PurchaseSummary {
  drafts: number
  submitted: number
  /** Submitted requests the logged-in user may decide about. */
  toDecide: number
  approved: number
  onOrder: number
  onOrderCost: number
}

/** A part that is low on stock, and how much of it to order. */
export interface PurchaseSuggestion {
  part: PartOnRequest
  preferredSupplier: SupplierReference | null
  quantityOnOrder: number
  suggestedQuantity: number
  estimatedCost: number
  openRequests: PurchaseRequestReference[]
}

export interface PurchaseDraft {
  supplierId: string | null
  reason: string | null
  neededBy: string | null
  lines: { partId: string; quantity: number; estimatedUnitCost: number | null }[]
}

export interface Delivery {
  version: number
  reference: string | null
  notes: string | null
  lines: { lineId: string; quantity: number; unitCost: number }[]
}

/** Repeated parameters as `status=A&status=B`, the way the API reads lists. */
const repeatLists = { indexes: null }

export const suppliersApi = {
  async list(filter: SupplierFilter): Promise<PageResponse<Supplier>> {
    return (await apiClient.get<PageResponse<Supplier>>('/suppliers', { params: filter })).data
  },

  async get(id: string): Promise<Supplier> {
    return (await apiClient.get<Supplier>(`/suppliers/${id}`)).data
  },

  async create(request: SupplierRequest): Promise<Supplier> {
    return (await apiClient.post<Supplier>('/suppliers', request)).data
  },

  async update(id: string, request: SupplierRequest & { version: number }): Promise<Supplier> {
    return (await apiClient.put<Supplier>(`/suppliers/${id}`, request)).data
  },

  async setActive(id: string, active: boolean): Promise<Supplier> {
    return (
      await apiClient.post<Supplier>(`/suppliers/${id}/${active ? 'activate' : 'deactivate'}`)
    ).data
  },
}

async function step(id: string, action: string, body: object): Promise<PurchaseRequest> {
  return (await apiClient.post<PurchaseRequest>(`/purchase-requests/${id}/${action}`, body)).data
}

export const purchaseRequestsApi = {
  async list(filter: PurchaseRequestFilter): Promise<PageResponse<PurchaseRequestListItem>> {
    return (
      await apiClient.get<PageResponse<PurchaseRequestListItem>>('/purchase-requests', {
        params: filter,
        paramsSerializer: repeatLists,
      })
    ).data
  },

  async summary(): Promise<PurchaseSummary> {
    return (await apiClient.get<PurchaseSummary>('/purchase-requests/summary')).data
  },

  async suggestions(): Promise<PurchaseSuggestion[]> {
    return (await apiClient.get<PurchaseSuggestion[]>('/purchase-requests/suggestions')).data
  },

  async get(id: string): Promise<PurchaseRequest> {
    return (await apiClient.get<PurchaseRequest>(`/purchase-requests/${id}`)).data
  },

  async create(draft: PurchaseDraft): Promise<PurchaseRequest> {
    return (await apiClient.post<PurchaseRequest>('/purchase-requests', draft)).data
  },

  async update(id: string, draft: PurchaseDraft & { version: number }): Promise<PurchaseRequest> {
    return (await apiClient.put<PurchaseRequest>(`/purchase-requests/${id}`, draft)).data
  },

  submit: (id: string, version: number) => step(id, 'submit', { version }),
  approve: (id: string, version: number, note: string | null) =>
    step(id, 'approve', { version, note }),
  reject: (id: string, version: number, reason: string) => step(id, 'reject', { version, reason }),
  cancel: (id: string, version: number, reason: string | null) =>
    step(id, 'cancel', { version, reason }),
  close: (id: string, version: number, reason: string | null) =>
    step(id, 'close', { version, reason }),
  order: (
    id: string,
    order: {
      version: number
      supplierId: string
      reference: string | null
      expectedOn: string | null
    },
  ) => step(id, 'order', order),
  receive: (id: string, delivery: Delivery) => step(id, 'receipts', delivery),
}

/** "Ball bearing" or "Ball bearing and 2 more". */
export function partsLabel(
  request: Pick<PurchaseRequestListItem, 'firstPartName' | 'partCount'>,
): string {
  const first = request.firstPartName ?? 'Unknown part'
  return request.partCount > 1 ? `${first} and ${request.partCount - 1} more` : first
}

/** An average cost of zero means that the part was never bought yet, not that it is free. */
export function formatEstimate(cost: number, currency: string | undefined): string {
  return cost === 0 ? 'Not known' : formatMoney(cost, currency)
}

/** "LKR 78.40", "LKR 78.40 + 1 part without a price" or "Not known". */
export function estimatedTotal(
  request: Pick<PurchaseRequestListItem, 'estimatedTotal' | 'unpricedParts'>,
  currency: string | undefined,
): string {
  const total = formatEstimate(request.estimatedTotal, currency)
  if (request.unpricedParts === 0 || request.estimatedTotal === 0) {
    return total
  }
  const parts = request.unpricedParts === 1 ? 'part' : 'parts'
  return `${total} + ${request.unpricedParts} ${parts} without a price`
}

/** Ordered, and the day the goods should have arrived has passed. */
export function isLate(
  request: Pick<PurchaseRequestListItem, 'status' | 'expectedOn'>,
): request is { status: PurchaseRequestStatus; expectedOn: string } {
  return (
    ON_ORDER.includes(request.status) &&
    request.expectedOn !== null &&
    dayjs(request.expectedOn, DATE).isBefore(dayjs(), 'day')
  )
}

const date = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })

/** A date without a time, or a dash when there is none. */
export function formatDay(value: string | null): string {
  return value ? date.format(dayjs(value, DATE).toDate()) : '–'
}
