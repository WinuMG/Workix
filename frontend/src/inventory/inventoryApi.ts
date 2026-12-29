import { apiClient } from '../api/client'
import type { PageParams, PageResponse } from '../api/types'
import type { Tone } from '../admin/ui/tones'
import type { PurchaseRequestReference, SupplierReference } from '../purchasing/purchasingApi'
import type { PersonReference, WorkOrderStatus } from '../workorders/workOrdersApi'

export type StockMovementType = 'RECEIPT' | 'ADJUSTMENT' | 'ISSUE' | 'RETURN'
export type AdjustmentReason =
  'COUNT_CORRECTION' | 'DAMAGED' | 'EXPIRED' | 'LOST' | 'FOUND' | 'OTHER'

export const MOVEMENT: Record<StockMovementType, { label: string; tone: Tone }> = {
  RECEIPT: { label: 'Received', tone: 'good' },
  ADJUSTMENT: { label: 'Adjusted', tone: 'warning' },
  ISSUE: { label: 'Issued', tone: 'accent' },
  RETURN: { label: 'Returned', tone: 'neutral' },
}

export const ADJUSTMENT_REASON: Record<AdjustmentReason, string> = {
  COUNT_CORRECTION: 'Stock count',
  DAMAGED: 'Damaged',
  EXPIRED: 'Expired',
  LOST: 'Lost',
  FOUND: 'Found',
  OTHER: 'Other',
}

export interface SparePart {
  id: string
  partNumber: string
  name: string
  description: string | null
  category: string | null
  /** For example EA, SET, L, KG. */
  unit: string
  storageLocation: string | null
  /** The reorder level. */
  minimumStock: number
  /** How much the store is filled up to when ordering. */
  maximumStock: number | null
  reorderQuantity: number | null
  active: boolean
  /** The factory cannot run long without it: falling below the minimum leads to a recommendation. */
  critical: boolean
  quantityOnHand: number
  /** Held for work orders. */
  quantityReserved: number
  /** On hand and not reserved. */
  quantityAvailable: number
  averageUnitCost: number
  stockValue: number
  /** Active, and what is available is at or below the minimum stock. */
  lowStock: boolean
  /** Ordered with purchase requests and not here yet. */
  quantityOnOrder: number
  /** How much to order now, counting what is on order. */
  suggestedOrder: number
  preferredSupplier: SupplierReference | null
  createdAt: string
  updatedAt: string
  version: number
}

export interface PartFilter extends PageParams {
  q?: string
  category?: string
  active?: boolean
  lowStock?: boolean
}

export interface PartSummary {
  activeParts: number
  /** Out of stock included. */
  lowStock: number
  outOfStock: number
  stockValue: number
}

export interface PartRequest {
  partNumber: string
  name: string
  description: string | null
  category: string | null
  unit: string
  storageLocation: string | null
  minimumStock: number | null
  maximumStock: number | null
  reorderQuantity: number | null
  active: boolean
  critical: boolean
  preferredSupplierId: string | null
}

export interface StockMovement {
  id: string
  type: StockMovementType
  /** Signed: in is positive, out negative. */
  quantity: number
  unitCost: number
  value: number
  quantityAfter: number
  averageCostAfter: number
  adjustmentReason: AdjustmentReason | null
  reference: string | null
  notes: string | null
  workOrder: { id: string; numberLabel: string | null; status: WorkOrderStatus | null } | null
  /** The request a receipt was ordered with. */
  purchaseRequest: PurchaseRequestReference | null
  performedBy: PersonReference | null
  createdAt: string
}

/** One part on a work order (US-09.2), with the part's current stock (09.2.3). */
export interface WorkOrderPart {
  id: string
  workOrder: { id: string; numberLabel: string | null; status: WorkOrderStatus | null }
  part: {
    id: string
    partNumber: string
    name: string
    unit: string
    active: boolean
    quantityOnHand: number
    quantityReserved: number
    quantityAvailable: number
    averageUnitCost: number
  } | null
  quantityRequired: number
  quantityReserved: number
  quantityIssued: number
  quantityReturned: number
  /** Issued and not given back. */
  quantityInUse: number
  /** Needed and neither reserved nor issued. */
  shortfall: number
  /** What the parts in use cost. */
  issuedCost: number
  createdAt: string
  updatedAt: string
  version: number
}

export type LineAction = 'reserve' | 'issue' | 'return' | 'release'

export const inventoryApi = {
  async list(filter: PartFilter): Promise<PageResponse<SparePart>> {
    return (await apiClient.get<PageResponse<SparePart>>('/parts', { params: filter })).data
  },

  async summary(): Promise<PartSummary> {
    return (await apiClient.get<PartSummary>('/parts/summary')).data
  },

  async get(id: string): Promise<SparePart> {
    return (await apiClient.get<SparePart>(`/parts/${id}`)).data
  },

  async movements(id: string, page: PageParams): Promise<PageResponse<StockMovement>> {
    return (
      await apiClient.get<PageResponse<StockMovement>>(`/parts/${id}/movements`, { params: page })
    ).data
  },

  async create(
    request: PartRequest & { openingQuantity: number | null; openingUnitCost: number | null },
  ): Promise<SparePart> {
    return (await apiClient.post<SparePart>('/parts', request)).data
  },

  async update(id: string, request: PartRequest & { version: number }): Promise<SparePart> {
    return (await apiClient.put<SparePart>(`/parts/${id}`, request)).data
  },

  async receive(
    id: string,
    request: { quantity: number; unitCost: number; reference: string | null; notes: string | null },
  ): Promise<SparePart> {
    return (await apiClient.post<SparePart>(`/parts/${id}/receipts`, request)).data
  },

  async adjust(
    id: string,
    request: {
      change: number
      reason: AdjustmentReason
      reference: string | null
      notes: string | null
    },
  ): Promise<SparePart> {
    return (await apiClient.post<SparePart>(`/parts/${id}/adjustments`, request)).data
  },

  async workOrderParts(
    filter: {
      workOrderId?: string
      partId?: string
    } & PageParams,
  ): Promise<PageResponse<WorkOrderPart>> {
    return (
      await apiClient.get<PageResponse<WorkOrderPart>>('/work-order-parts', { params: filter })
    ).data
  },

  async addToWorkOrder(request: {
    workOrderId: string
    partId: string
    quantity: number
    reserve: boolean
  }): Promise<WorkOrderPart> {
    return (await apiClient.post<WorkOrderPart>('/work-order-parts', request)).data
  },

  async act(lineId: string, action: LineAction, quantity: number | null): Promise<WorkOrderPart> {
    return (
      await apiClient.post<WorkOrderPart>(`/work-order-parts/${lineId}/${action}`, { quantity })
    ).data
  },

  async removeFromWorkOrder(lineId: string): Promise<void> {
    await apiClient.delete(`/work-order-parts/${lineId}`)
  },
}

/** `2.500` as "2.5", with the unit: "2.5 EA". */
export function formatQuantity(quantity: number, unit?: string): string {
  const text = Number.isInteger(quantity) ? String(quantity) : String(Number(quantity.toFixed(3)))
  return unit ? `${text} ${unit}` : text
}
