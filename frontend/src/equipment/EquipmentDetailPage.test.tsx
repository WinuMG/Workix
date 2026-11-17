import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { renderRoutes, signIn } from '../test/utils'
import { equipmentApi } from './equipmentApi'
import { equipment, mockEquipmentPages } from './testData'

beforeEach(async () => {
  await signIn([
    Permission.EQUIPMENT_READ,
    Permission.EQUIPMENT_MANAGE,
    Permission.ORGANIZATION_READ,
  ])
  mockEquipmentPages()
  vi.spyOn(equipmentApi, 'get').mockResolvedValue(equipment())
})

describe('equipment detail', () => {
  it('shows the machine and where its downtime cost comes from', async () => {
    renderRoutes(routes, '/equipment/eq-1')

    expect(
      await screen.findByRole('heading', { name: '200 t hydraulic press' }),
    ).toBeInTheDocument()
    expect(screen.getByText('Schuler')).toBeInTheDocument()
    expect(screen.getByText('18,250 h')).toBeInTheDocument()

    const department = screen
      .getByText('Production department')
      .closest('div[style]')!.parentElement!
    expect(within(department).getByText('Applies')).toBeInTheDocument()
    expect(screen.getByText('No rate of its own')).toBeInTheDocument()
  })

  it('retires equipment with a reason', async () => {
    const retire = vi
      .spyOn(equipmentApi, 'retire')
      .mockResolvedValue(
        equipment({ status: 'RETIRED', retiredAt: '2026-11-17T08:00:00Z', version: 4 }),
      )
    renderRoutes(routes, '/equipment/eq-1')

    await userEvent.click(await screen.findByRole('button', { name: /retire/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Reason'), 'Replaced by PRS-07')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Retire equipment' }))

    await waitFor(() => expect(retire).toHaveBeenCalledWith('eq-1', 'Replaced by PRS-07', 3))
  })

  it('shows retired equipment as read-only', async () => {
    vi.mocked(equipmentApi.get).mockResolvedValue(
      equipment({
        status: 'RETIRED',
        retiredAt: '2026-11-10T08:00:00Z',
        retirementReason: 'Replaced by PRS-07',
      }),
    )
    renderRoutes(routes, '/equipment/eq-1')

    expect(await screen.findByText('Replaced by PRS-07')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /edit/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /retire/i })).not.toBeInTheDocument()
  })

  it('says when the equipment does not exist', async () => {
    vi.mocked(equipmentApi.get).mockRejectedValue(new Error('404'))
    renderRoutes(routes, '/equipment/unknown')

    expect(await screen.findByText('Equipment not found')).toBeInTheDocument()
  })
})
