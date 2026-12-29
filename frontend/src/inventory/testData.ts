import { vi } from 'vitest'
import { organizationApi, type SettingsResponse } from '../admin/organization/organizationApi'
import { page } from '../test/utils'
import { inventoryApi, type SparePart, type WorkOrderPart } from './inventoryApi'

export function part(overrides: Partial<SparePart> = {}): SparePart {
  return {
    id: 'part-1',
    partNumber: 'BRG-6204',
    name: 'Ball bearing 6204',
    description: null,
    category: 'Bearings',
    unit: 'EA',
    storageLocation: 'A-01',
    minimumStock: 5,
    maximumStock: 40,
    reorderQuantity: 20,
    active: true,
    critical: false,
    quantityOnHand: 10,
    quantityReserved: 3,
    quantityAvailable: 7,
    averageUnitCost: 6.5,
    stockValue: 65,
    lowStock: false,
    quantityOnOrder: 0,
    suggestedOrder: 30,
    preferredSupplier: null,
    createdAt: '2026-11-01T08:00:00Z',
    updatedAt: '2026-11-01T08:00:00Z',
    version: 4,
    ...overrides,
  }
}

export function line(overrides: Partial<WorkOrderPart> = {}): WorkOrderPart {
  return {
    id: 'line-1',
    workOrder: { id: 'wo-1', numberLabel: 'WO-000042', status: 'ASSIGNED' },
    part: {
      id: 'part-1',
      partNumber: 'BRG-6204',
      name: 'Ball bearing 6204',
      unit: 'EA',
      active: true,
      quantityOnHand: 10,
      quantityReserved: 3,
      quantityAvailable: 7,
      averageUnitCost: 6.5,
    },
    quantityRequired: 4,
    quantityReserved: 2,
    quantityIssued: 1,
    quantityReturned: 0,
    quantityInUse: 1,
    shortfall: 1,
    issuedCost: 6.5,
    createdAt: '2026-11-01T08:00:00Z',
    updatedAt: '2026-11-01T08:00:00Z',
    version: 1,
    ...overrides,
  }
}

/** The calls every inventory page makes. */
export function mockInventoryPages(items: SparePart[] = [part()]) {
  vi.spyOn(inventoryApi, 'list').mockResolvedValue(page(items))
  vi.spyOn(inventoryApi, 'get').mockResolvedValue(items[0] ?? part())
  vi.spyOn(inventoryApi, 'summary').mockResolvedValue({
    activeParts: 12,
    lowStock: 2,
    outOfStock: 1,
    stockValue: 1234.5,
  })
  vi.spyOn(inventoryApi, 'movements').mockResolvedValue(page([]))
  vi.spyOn(inventoryApi, 'workOrderParts').mockResolvedValue(page([]))
  vi.spyOn(organizationApi, 'settings').mockResolvedValue({
    settings: { currency: 'USD' },
    version: 1,
  } as unknown as SettingsResponse)
}
