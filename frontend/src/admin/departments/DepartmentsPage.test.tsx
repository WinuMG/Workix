import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../../app/routes'
import { Permission } from '../../auth/permissions'
import { apiProblem, page, renderRoutes, signIn } from '../../test/utils'
import { organizationApi } from '../organization/organizationApi'
import { departmentsApi, type Department } from './departmentsApi'

const pressShop: Department = {
  id: 'dep-1',
  name: 'Press shop',
  code: 'PS',
  description: 'Stamping presses',
  downtimeCostPerHour: null,
  active: true,
  createdAt: '2026-11-01T00:00:00Z',
  updatedAt: '2026-11-01T00:00:00Z',
  version: 4,
}

beforeEach(async () => {
  await signIn([Permission.ORGANIZATION_MANAGE, Permission.ORGANIZATION_READ])
  vi.spyOn(departmentsApi, 'list').mockResolvedValue(page([pressShop]))
  vi.spyOn(organizationApi, 'settings').mockRejectedValue(new Error('not needed'))
})

describe('departments page', () => {
  it('lists departments and explains an empty rate', async () => {
    renderRoutes(routes, '/admin/departments')

    const row = (await screen.findByText('Press shop')).closest('tr')!
    expect(within(row).getByText('PS')).toBeInTheDocument()
    expect(within(row).getByText('Organization default')).toBeInTheDocument()
  })

  it('creates a department', async () => {
    const create = vi.spyOn(departmentsApi, 'create').mockResolvedValue(pressShop)
    renderRoutes(routes, '/admin/departments')

    await userEvent.click(await screen.findByRole('button', { name: /new department/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Paint shop')
    await userEvent.type(within(dialog).getByLabelText(/^Code/), 'pnt')
    await userEvent.type(within(dialog).getByLabelText(/^Downtime cost per hour/), '850')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create department' }))

    await waitFor(() =>
      expect(create).toHaveBeenCalledWith({
        name: 'Paint shop',
        code: 'pnt',
        description: null,
        downtimeCostPerHour: 850,
      }),
    )
  })

  it('shows a name that is already used next to the name field', async () => {
    vi.spyOn(departmentsApi, 'create').mockRejectedValue(
      apiProblem(409, 'DEPARTMENT_NAME_TAKEN', "A department named 'Press shop' already exists."),
    )
    renderRoutes(routes, '/admin/departments')

    await userEvent.click(await screen.findByRole('button', { name: /new department/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Press shop')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create department' }))

    expect(
      await within(dialog).findByText("A department named 'Press shop' already exists."),
    ).toBeInTheDocument()
  })

  it('deactivates a department after confirmation', async () => {
    const deactivate = vi
      .spyOn(departmentsApi, 'deactivate')
      .mockResolvedValue({ ...pressShop, active: false })
    renderRoutes(routes, '/admin/departments')

    const row = (await screen.findByText('Press shop')).closest('tr')!
    await userEvent.click(within(row).getByRole('button', { name: 'Deactivate' }))
    const confirm = await screen.findByText('Deactivate Press shop?')
    await userEvent.click(
      within(confirm.closest('.ant-popover') as HTMLElement).getByRole('button', {
        name: 'Deactivate',
      }),
    )

    await waitFor(() => expect(deactivate).toHaveBeenCalledWith('dep-1'))
  })
})
