import { vi } from 'vitest'
import { equipmentApi } from '../equipment/equipmentApi'
import { equipment } from '../equipment/testData'
import { page } from '../test/utils'
import { maintenanceApi, type Schedule } from './maintenanceApi'

export function schedule(overrides: Partial<Schedule> = {}): Schedule {
  return {
    id: 'pm-1',
    equipment: {
      id: 'eq-1',
      assetCode: 'PRS-01',
      name: '200 t hydraulic press',
      status: 'RUNNING',
    },
    title: 'Monthly lubrication',
    maintenanceInstructions: 'Lock out the main isolator.',
    intervalValue: 1,
    intervalUnit: 'MONTHS',
    dueBasis: 'FLOATING',
    nextDueDate: '2099-12-01',
    nextDueReading: null,
    currentReading: null,
    remainingHours: null,
    workOrderDate: '2099-11-24',
    lastCompletedOn: null,
    leadTimeDays: 7,
    gracePeriodDays: 0,
    needsLineShutdown: false,
    active: true,
    dueState: 'UPCOMING',
    overdueDays: 0,
    currentWorkOrder: null,
    tasks: [
      { position: 0, description: 'Grease the main bearing' },
      { position: 1, description: 'Check the oil level' },
    ],
    createdAt: '2026-11-01T08:00:00Z',
    updatedAt: '2026-11-01T08:00:00Z',
    version: 0,
    ...overrides,
  }
}

export function mockSchedulePages(items: Schedule[] = [schedule()]) {
  vi.spyOn(maintenanceApi, 'list').mockResolvedValue(page(items))
  vi.spyOn(maintenanceApi, 'due').mockResolvedValue(page(items))
  vi.spyOn(maintenanceApi, 'get').mockResolvedValue(items[0] ?? schedule())
  vi.spyOn(equipmentApi, 'list').mockResolvedValue(page([equipment()]))
  vi.spyOn(equipmentApi, 'get').mockResolvedValue(equipment())
}
