import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { apiProblem, page, renderRoutes, signIn } from '../test/utils'
import { equipmentApi, type EquipmentCategory } from './equipmentApi'

const presses: EquipmentCategory = {
  id: 'cat-1',
  name: 'Hydraulic press',
  description: '200 t and up',
  active: true,
  createdAt: '2026-11-01T00:00:00Z',
  updatedAt: '2026-11-01T00:00:00Z',
  version: 2,
}

const oldPumps: EquipmentCategory = {
  ...presses,
  id: 'cat-2',
  name: 'Old pumps',
  description: undefined,
  active: false,
}

beforeEach(async () => {
  await signIn([Permission.EQUIPMENT_READ, Permission.EQUIPMENT_MANAGE])
  vi.spyOn(equipmentApi, 'listCategories').mockResolvedValue(page([presses, oldPumps]))
})

async function confirmPopover(title: string, button: string) {
  const confirm = await screen.findByText(title)
  await userEvent.click(
    within(confirm.closest('.ant-popover') as HTMLElement).getByRole('button', { name: button }),
  )
}

describe('equipment categories page', () => {
  it('lists active and deactivated categories', async () => {
    renderRoutes(routes, '/equipment/categories')

    const row = (await screen.findByText('Old pumps')).closest('article')!
    expect(within(row).getByText('Deactivated')).toBeInTheDocument()
    expect(within(row).getByRole('button', { name: /(^| )Activate$/ })).toBeInTheDocument()
    expect(screen.getByText('200 t and up')).toBeInTheDocument()
  })

  it('adds a category', async () => {
    const create = vi.spyOn(equipmentApi, 'createCategory').mockResolvedValue(presses)
    renderRoutes(routes, '/equipment/categories')

    await userEvent.click(await screen.findByRole('button', { name: /new category/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Conveyors')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add category' }))

    await waitFor(() => expect(create).toHaveBeenCalledWith('Conveyors', null))
  })

  it('renames a category with its version', async () => {
    const update = vi
      .spyOn(equipmentApi, 'updateCategory')
      .mockResolvedValue({ ...presses, name: 'Presses', version: 3 })
    renderRoutes(routes, '/equipment/categories')

    const row = (await screen.findByText('Hydraulic press')).closest('article')!
    await userEvent.click(within(row).getByRole('button', { name: /Edit$/ }))
    const dialog = await screen.findByRole('dialog')
    const name = within(dialog).getByLabelText('Name')
    await userEvent.clear(name)
    await userEvent.type(name, 'Presses')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))

    await waitFor(() =>
      expect(update).toHaveBeenCalledWith('cat-1', {
        name: 'Presses',
        description: '200 t and up',
        version: 2,
      }),
    )
  })

  it('shows a name that is already used next to the name field', async () => {
    vi.spyOn(equipmentApi, 'createCategory').mockRejectedValue(
      apiProblem(409, 'CATEGORY_NAME_TAKEN', "An equipment category named 'Pumps' already exists."),
    )
    renderRoutes(routes, '/equipment/categories')

    await userEvent.click(await screen.findByRole('button', { name: /new category/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Pumps')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add category' }))

    expect(
      await within(dialog).findByText("An equipment category named 'Pumps' already exists."),
    ).toBeInTheDocument()
  })

  it('deactivates and reactivates categories', async () => {
    const deactivate = vi
      .spyOn(equipmentApi, 'deactivateCategory')
      .mockResolvedValue({ ...presses, active: false, version: 3 })
    const activate = vi
      .spyOn(equipmentApi, 'activateCategory')
      .mockResolvedValue({ ...oldPumps, active: true, version: 3 })
    renderRoutes(routes, '/equipment/categories')

    const pressRow = (await screen.findByText('Hydraulic press')).closest('article')!
    await userEvent.click(within(pressRow).getByRole('button', { name: /Deactivate$/ }))
    await confirmPopover('Deactivate Hydraulic press?', 'Deactivate')
    await waitFor(() => expect(deactivate).toHaveBeenCalledWith('cat-1', 2))

    const pumpRow = screen.getByText('Old pumps').closest('article')!
    await userEvent.click(within(pumpRow).getByRole('button', { name: /(^| )Activate$/ }))
    await waitFor(() => expect(activate).toHaveBeenCalledWith('cat-2', 2))
  })

  it('is read-only for users who may only look', async () => {
    await signIn([Permission.EQUIPMENT_READ])
    renderRoutes(routes, '/equipment/categories')

    expect(await screen.findByText('Hydraulic press')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /new category/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Deactivate$/ })).not.toBeInTheDocument()
  })
})
