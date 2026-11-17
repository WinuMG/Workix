import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { apiProblem, renderRoutes, signIn } from '../test/utils'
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

describe('equipment form', () => {
  it('registers equipment with only the required values', async () => {
    const create = vi
      .spyOn(equipmentApi, 'create')
      .mockResolvedValue(equipment({ id: 'eq-9', assetCode: 'CNV-01', name: 'Conveyor' }))
    const { router } = renderRoutes(routes, '/equipment/new')

    await userEvent.type(await screen.findByLabelText('Asset code'), 'cnv-01')
    await userEvent.type(screen.getByLabelText('Name'), 'Conveyor')
    await userEvent.click(screen.getByRole('radio', { name: 'High' }).closest('label')!)
    await userEvent.click(screen.getByRole('button', { name: 'Register equipment' }))

    await waitFor(() =>
      expect(create).toHaveBeenCalledWith(
        expect.objectContaining({
          assetCode: 'CNV-01',
          name: 'Conveyor',
          criticality: 'HIGH',
          departmentId: null,
          downtimeCostPerHour: null,
          initialMeterReading: null,
        }),
      ),
    )
    await waitFor(() => expect(router.state.location.pathname).toBe('/equipment/eq-9'))
  })

  it('explains which rate applies when the cost is left empty', async () => {
    renderRoutes(routes, '/equipment/new')

    expect(
      await screen.findByText('Leave empty to use the organization default: $900.00.'),
    ).toBeInTheDocument()
  })

  it('shows a taken asset code next to the field', async () => {
    vi.spyOn(equipmentApi, 'create').mockRejectedValue(
      apiProblem(409, 'ASSET_CODE_TAKEN', "Equipment with asset code 'PRS-01' already exists."),
    )
    renderRoutes(routes, '/equipment/new')

    await userEvent.type(await screen.findByLabelText('Asset code'), 'PRS-01')
    await userEvent.type(screen.getByLabelText('Name'), 'Press')
    await userEvent.click(screen.getByRole('button', { name: 'Register equipment' }))

    expect(
      await screen.findByText("Equipment with asset code 'PRS-01' already exists."),
    ).toBeInTheDocument()
  })

  it('edits existing equipment with the version it was read at', async () => {
    const update = vi.spyOn(equipmentApi, 'update').mockResolvedValue(equipment({ version: 4 }))
    renderRoutes(routes, '/equipment/eq-1/edit')

    const name = await screen.findByLabelText('Name')
    expect(name).toHaveValue('200 t hydraulic press')
    await userEvent.clear(name)
    await userEvent.type(name, 'Main press')
    await userEvent.click(screen.getByRole('button', { name: 'Save changes' }))

    await waitFor(() =>
      expect(update).toHaveBeenCalledWith(
        'eq-1',
        expect.objectContaining({
          assetCode: 'PRS-01',
          name: 'Main press',
          categoryId: 'cat-1',
          departmentId: 'dep-1',
          locationId: 'loc-3',
          installationDate: '2021-03-01',
          criticality: 'CRITICAL',
          version: 3,
        }),
      ),
    )
  })
})
