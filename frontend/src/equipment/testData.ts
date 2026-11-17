import { vi } from 'vitest'
import { departmentsApi } from '../admin/departments/departmentsApi'
import { locationsApi } from '../admin/locations/locationsApi'
import { organizationApi, type SettingsResponse } from '../admin/organization/organizationApi'
import { page } from '../test/utils'
import { equipmentApi, type Equipment, type EquipmentSummary } from './equipmentApi'

export function equipment(overrides: Partial<Equipment> = {}): Equipment {
  return {
    id: 'eq-1',
    assetCode: 'PRS-01',
    name: '200 t hydraulic press',
    category: { id: 'cat-1', name: 'Hydraulic press', active: true },
    manufacturer: 'Schuler',
    modelNumber: 'HPX-200',
    serialNumber: 'SN-1',
    department: { id: 'dep-1', name: 'Production', downtimeCostPerHour: 2500, active: true },
    location: {
      id: 'loc-3',
      type: 'PRODUCTION_LINE',
      path: 'Main plant / Press shop / Line 1',
      active: true,
    },
    installationDate: '2021-03-01',
    warrantyExpiry: '2099-03-01',
    criticality: 'CRITICAL',
    status: 'RUNNING',
    effectiveDowntimeCostPerHour: { perHour: 2500, source: 'DEPARTMENT' },
    currentMeterReading: 18250,
    createdAt: '2026-11-01T00:00:00Z',
    updatedAt: '2026-11-01T00:00:00Z',
    version: 3,
    ...overrides,
  }
}

export const summary: EquipmentSummary = {
  total: 9,
  byStatus: { RUNNING: 5, STOPPED: 2, UNDER_MAINTENANCE: 1, RETIRED: 1 },
  criticalInService: 2,
}

/** Only what the equipment pages read from the settings. */
const settings = {
  settings: { currency: 'USD', defaultDowntimeCostPerHour: 900 },
  version: 1,
} as unknown as SettingsResponse

/** The lists every equipment page loads. */
export function mockEquipmentPages(items: Equipment[] = [equipment()]) {
  vi.spyOn(equipmentApi, 'list').mockResolvedValue(page(items))
  vi.spyOn(equipmentApi, 'summary').mockResolvedValue(summary)
  vi.spyOn(equipmentApi, 'categories').mockResolvedValue([
    { id: 'cat-1', name: 'Hydraulic press', active: true, version: 0 },
  ])
  vi.spyOn(departmentsApi, 'list').mockResolvedValue(
    page([
      {
        id: 'dep-1',
        name: 'Production',
        code: 'PRD',
        description: null,
        downtimeCostPerHour: 2500,
        active: true,
        createdAt: '2026-11-01T00:00:00Z',
        updatedAt: '2026-11-01T00:00:00Z',
        version: 0,
      },
    ]),
  )
  vi.spyOn(locationsApi, 'tree').mockResolvedValue([])
  vi.spyOn(organizationApi, 'settings').mockResolvedValue(settings)
}
