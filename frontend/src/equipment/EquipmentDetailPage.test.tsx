import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { apiProblem, renderRoutes, signIn } from '../test/utils'
import { equipmentApi, type EquipmentComponent } from './equipmentApi'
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

  it('shows equipment without an hour meter, which the API sends as null', async () => {
    vi.mocked(equipmentApi.get).mockResolvedValue(
      equipment({ currentMeterReading: null, downtimeCostPerHour: null }),
    )
    renderRoutes(routes, '/equipment/eq-1')

    expect(
      await screen.findByRole('heading', { name: '200 t hydraulic press' }),
    ).toBeInTheDocument()
    expect(screen.getByText('No reading yet')).toBeInTheDocument()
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

  it('changes the status by hand with a reason', async () => {
    const changeStatus = vi
      .spyOn(equipmentApi, 'changeStatus')
      .mockResolvedValue(equipment({ status: 'STOPPED', version: 4 }))
    renderRoutes(routes, '/equipment/eq-1')

    await userEvent.click(await screen.findByRole('button', { name: /change status/i }))
    const dialog = await screen.findByRole('dialog')
    expect(
      within(within(dialog).getByRole('radiogroup', { name: 'New status' })).queryByText('Running'),
    ).not.toBeInTheDocument()
    await userEvent.click(within(dialog).getByText('Stopped'))
    await userEvent.type(within(dialog).getByLabelText('Reason'), 'Belt torn')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Change status' }))

    await waitFor(() =>
      expect(changeStatus).toHaveBeenCalledWith('eq-1', 'STOPPED', 'Belt torn', 3),
    )
  })

  it('hides the status change from users who may only look', async () => {
    await signIn([Permission.EQUIPMENT_READ, Permission.ORGANIZATION_READ])
    renderRoutes(routes, '/equipment/eq-1')

    expect(
      await screen.findByRole('heading', { name: '200 t hydraulic press' }),
    ).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /change status/i })).not.toBeInTheDocument()
  })

  it('lists components, deactivated ones included, and adds one', async () => {
    vi.spyOn(equipmentApi, 'components').mockResolvedValue([
      component({ id: 'cmp-1', name: 'Main pump' }),
      component({ id: 'cmp-2', name: 'Old valve', active: false }),
    ])
    const create = vi
      .spyOn(equipmentApi, 'createComponent')
      .mockResolvedValue(component({ id: 'cmp-3', name: 'Ram' }))
    renderRoutes(routes, '/equipment/eq-1')

    await userEvent.click(await screen.findByRole('tab', { name: 'Components' }))
    const row = (await screen.findByText('Old valve')).closest('article')!
    expect(within(row).getByText('Deactivated')).toBeInTheDocument()
    expect(screen.getByText('Main pump')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: /add component/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Ram')
    await userEvent.type(within(dialog).getByLabelText(/^Part number/), 'R-200')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add component' }))

    await waitFor(() =>
      expect(create).toHaveBeenCalledWith({
        equipmentId: 'eq-1',
        name: 'Ram',
        manufacturer: null,
        partNumber: 'R-200',
        serialNumber: null,
        description: null,
      }),
    )
  })

  it('shows a component name that is already used next to the name field', async () => {
    vi.spyOn(equipmentApi, 'components').mockResolvedValue([])
    vi.spyOn(equipmentApi, 'createComponent').mockRejectedValue(
      apiProblem(409, 'COMPONENT_NAME_TAKEN', "PRS-01 already has a component named 'Ram'."),
    )
    renderRoutes(routes, '/equipment/eq-1')

    await userEvent.click(await screen.findByRole('tab', { name: 'Components' }))
    await userEvent.click(await screen.findByRole('button', { name: /add component/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Ram')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add component' }))

    expect(
      await within(dialog).findByText("PRS-01 already has a component named 'Ram'."),
    ).toBeInTheDocument()
  })

  it('deactivates a component after confirmation', async () => {
    vi.spyOn(equipmentApi, 'components').mockResolvedValue([component({ name: 'Main pump' })])
    const deactivate = vi
      .spyOn(equipmentApi, 'deactivateComponent')
      .mockResolvedValue(component({ name: 'Main pump', active: false, version: 1 }))
    renderRoutes(routes, '/equipment/eq-1')

    await userEvent.click(await screen.findByRole('tab', { name: 'Components' }))
    const row = (await screen.findByText('Main pump')).closest('article')!
    await userEvent.click(within(row).getByRole('button', { name: /Deactivate$/ }))
    const confirm = await screen.findByText('Deactivate Main pump?')
    await userEvent.click(
      within(confirm.closest('.ant-popover') as HTMLElement).getByRole('button', {
        name: 'Deactivate',
      }),
    )

    await waitFor(() => expect(deactivate).toHaveBeenCalledWith('cmp-1', 0))
  })

  it('says when the equipment does not exist', async () => {
    vi.mocked(equipmentApi.get).mockRejectedValue(new Error('404'))
    renderRoutes(routes, '/equipment/unknown')

    expect(await screen.findByText('Equipment not found')).toBeInTheDocument()
  })
})

function component(overrides: Partial<EquipmentComponent> = {}): EquipmentComponent {
  return {
    id: 'cmp-1',
    equipmentId: 'eq-1',
    name: 'Main pump',
    active: true,
    createdAt: '2026-11-01T00:00:00Z',
    updatedAt: '2026-11-01T00:00:00Z',
    version: 0,
    ...overrides,
  }
}
