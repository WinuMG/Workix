import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import dayjs from 'dayjs'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { apiProblem, page, renderRoutes, signIn } from '../test/utils'
import { equipmentApi, type MeterReading } from './equipmentApi'
import { equipment, mockEquipmentPages } from './testData'

function reading(overrides: Partial<MeterReading> = {}): MeterReading {
  return {
    id: 'mr-1',
    readAt: dayjs().subtract(2, 'day').toISOString(),
    reading: 18250,
    runningHours: 18250,
    meterReplaced: false,
    note: null,
    recordedBy: { id: 'u-1', fullName: 'Tess Technician' },
    createdAt: '2026-11-02T08:00:00Z',
    ...overrides,
  }
}

const TECHNICIAN = [Permission.EQUIPMENT_READ, Permission.METER_READING_RECORD]

beforeEach(() => {
  mockEquipmentPages()
  vi.spyOn(equipmentApi, 'get').mockResolvedValue(equipment())
  vi.spyOn(equipmentApi, 'meterReadings').mockResolvedValue(page([reading()]))
})

async function openDialog() {
  await signIn(TECHNICIAN)
  renderRoutes(routes, '/equipment/eq-1')
  await userEvent.click(await screen.findByRole('button', { name: /record reading/i }))
  const dialog = await screen.findByRole('dialog')
  await within(dialog).findByText(/^The last reading was 18,250 h/)
  return within(dialog)
}

describe('meter readings', () => {
  it('lists the readings with the hours in between', async () => {
    vi.spyOn(equipmentApi, 'meterReadings').mockResolvedValue(
      page([
        reading({ id: 'mr-4', reading: 20.5, runningHours: 18282.5, note: 'Night shift' }),
        reading({ id: 'mr-3', reading: 4, runningHours: 18266, meterReplaced: true }),
        reading({ id: 'mr-2', reading: 18266, runningHours: 18266 }),
        reading({ recordedBy: null }),
      ]),
    )
    await signIn(TECHNICIAN)
    renderRoutes(routes, '/equipment/eq-1')
    await userEvent.click(await screen.findByRole('tab', { name: 'Meter readings' }))

    expect(await screen.findByText('Night shift')).toBeInTheDocument()
    const rows = screen.getAllByRole('row').map((row) => row.textContent)
    expect(rows.find((row) => row?.includes('20.5 h'))).toContain('16.5 h')
    // Hours on a new meter say nothing about the old one.
    expect(rows.find((row) => row?.includes('New meter'))).toContain('4 h')
    expect(rows.find((row) => row?.includes('18,266 h'))).toContain('16 h')
  })

  it('records a reading taken now', async () => {
    const record = vi
      .spyOn(equipmentApi, 'recordMeterReading')
      .mockResolvedValue(reading({ reading: 18270.5 }))
    const dialog = await openDialog()

    await userEvent.type(dialog.getByLabelText('Reading'), '18270.5')
    await userEvent.type(dialog.getByLabelText(/^Note/), ' End of shift ')
    await userEvent.click(dialog.getByRole('button', { name: 'Save reading' }))

    await waitFor(() =>
      expect(record).toHaveBeenCalledWith('eq-1', {
        reading: 18270.5,
        readAt: null,
        meterReplaced: false,
        note: 'End of shift',
      }),
    )
    expect(await screen.findByText('PRS-01 is now at 18,270.5 h.')).toBeInTheDocument()
  })

  it('refuses a lower reading unless the meter is new', async () => {
    const record = vi
      .spyOn(equipmentApi, 'recordMeterReading')
      .mockResolvedValue(reading({ reading: 3 }))
    const dialog = await openDialog()

    await userEvent.type(dialog.getByLabelText('Reading'), '3')
    await userEvent.click(dialog.getByRole('button', { name: 'Save reading' }))
    expect(await dialog.findByText(/^Lower than the last reading/)).toBeInTheDocument()
    expect(record).not.toHaveBeenCalled()

    await userEvent.click(dialog.getByRole('switch'))
    await userEvent.click(dialog.getByRole('button', { name: 'Save reading' }))
    await waitFor(() =>
      expect(record).toHaveBeenCalledWith(
        'eq-1',
        expect.objectContaining({ reading: 3, meterReplaced: true }),
      ),
    )
  })

  it('points out a reading that is higher than the time that passed', async () => {
    const dialog = await openDialog()

    await userEvent.type(dialog.getByLabelText('Reading'), '182700')

    expect(await dialog.findByText(/Check the number/)).toBeInTheDocument()
  })

  it('shows a refusal of the API next to the field', async () => {
    vi.spyOn(equipmentApi, 'recordMeterReading').mockRejectedValue(
      apiProblem(422, 'METER_READING_TOO_LOW', 'A colleague just recorded 18,300.'),
    )
    const dialog = await openDialog()

    await userEvent.type(dialog.getByLabelText('Reading'), '18260')
    await userEvent.click(dialog.getByRole('button', { name: 'Save reading' }))

    expect(await dialog.findByText('A colleague just recorded 18,300.')).toBeInTheDocument()
  })

  it('is read-only without the permission and for retired equipment', async () => {
    await signIn([Permission.EQUIPMENT_READ])
    const first = renderRoutes(routes, '/equipment/eq-1')
    await screen.findByRole('tab', { name: 'Meter readings' })
    expect(screen.queryByRole('button', { name: /reading/i })).not.toBeInTheDocument()
    first.unmount()

    vi.spyOn(equipmentApi, 'get').mockResolvedValue(equipment({ status: 'RETIRED' }))
    await signIn(TECHNICIAN)
    renderRoutes(routes, '/equipment/eq-1')
    await userEvent.click(await screen.findByRole('tab', { name: 'Meter readings' }))
    expect(screen.queryByRole('button', { name: /reading/i })).not.toBeInTheDocument()
  })
})
