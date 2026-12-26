import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../../app/routes'
import { Permission } from '../../auth/permissions'
import { renderRoutes, signIn } from '../../test/utils'
import { rolesApi, type Role } from './rolesApi'

function role(overrides: Partial<Role>): Role {
  return {
    id: 'role-1',
    code: 'SYSTEM_ADMIN',
    name: 'System Administrator',
    description: 'Manages access',
    standard: true,
    permissions: [Permission.USER_MANAGE, Permission.ROLE_MANAGE],
    userCount: 1,
    createdAt: '2026-11-01T00:00:00Z',
    updatedAt: '2026-11-01T00:00:00Z',
    version: 2,
    ...overrides,
  }
}

const viewer = role({
  id: 'role-2',
  code: 'VIEWER',
  name: 'Viewer',
  description: 'Looks only',
  standard: false,
  permissions: [Permission.EQUIPMENT_READ],
  userCount: 0,
  version: 0,
})

beforeEach(async () => {
  await signIn([Permission.ROLE_MANAGE])
  vi.spyOn(rolesApi, 'list').mockResolvedValue([role({}), viewer])
  vi.spyOn(rolesApi, 'permissions').mockResolvedValue([
    { code: Permission.EQUIPMENT_READ, description: 'View equipment' },
    { code: Permission.INVENTORY_READ, description: 'View spare parts and stock' },
    { code: Permission.USER_MANAGE, description: 'Manage users' },
    { code: Permission.ROLE_MANAGE, description: 'Change which permissions each role has' },
  ])
})

describe('roles page', () => {
  it('marks standard roles and does not let them be deleted', async () => {
    renderRoutes(routes, '/admin/roles')

    const adminRow = (await screen.findByText('System Administrator')).closest('tr')!
    expect(within(adminRow).getByText('Standard')).toBeInTheDocument()
    expect(within(adminRow).getByRole('button', { name: 'Delete' })).toBeDisabled()
    const viewerRow = screen.getByText('Viewer').closest('tr')!
    expect(within(viewerRow).getByRole('button', { name: 'Delete' })).toBeEnabled()
  })

  it('does not let roles that users hold be deleted', async () => {
    vi.mocked(rolesApi.list).mockResolvedValue([{ ...viewer, userCount: 2 }])
    renderRoutes(routes, '/admin/roles')

    const row = (await screen.findByText('Viewer')).closest('tr')!
    expect(within(row).getByRole('button', { name: 'Delete' })).toBeDisabled()
  })

  it('creates a role from the permission checklist', async () => {
    const create = vi.spyOn(rolesApi, 'create').mockResolvedValue(viewer)
    renderRoutes(routes, '/admin/roles')

    await userEvent.click(await screen.findByRole('button', { name: /new role/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Storekeeper')
    await userEvent.click(await within(dialog).findByRole('checkbox', { name: /view equipment/i }))
    await userEvent.click(within(dialog).getByRole('checkbox', { name: /view spare parts/i }))
    expect(within(dialog).getByText('Equipment')).toBeInTheDocument()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create role' }))

    await waitFor(() =>
      expect(create).toHaveBeenCalledWith({
        name: 'Storekeeper',
        description: '',
        permissions: [Permission.EQUIPMENT_READ, Permission.INVENTORY_READ],
      }),
    )
  })

  it('edits a role with the version it read', async () => {
    const update = vi.spyOn(rolesApi, 'update').mockResolvedValue(viewer)
    renderRoutes(routes, '/admin/roles')

    const row = (await screen.findByText('Viewer')).closest('tr')!
    await userEvent.click(within(row).getByRole('button', { name: 'Edit' }))
    const dialog = await screen.findByRole('dialog')
    expect(await within(dialog).findByRole('checkbox', { name: /view equipment/i })).toBeChecked()
    await userEvent.click(within(dialog).getByRole('checkbox', { name: /view equipment/i }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))

    await waitFor(() =>
      expect(update).toHaveBeenCalledWith('role-2', {
        name: 'Viewer',
        description: 'Looks only',
        permissions: [],
        version: 0,
      }),
    )
  })

  it('opens the role profile when its row is clicked', async () => {
    renderRoutes(routes, '/admin/roles')

    await userEvent.click(await screen.findByText('Looks only'))

    expect(await screen.findByText('What this role can do')).toBeInTheDocument()
    expect(await screen.findByText('View equipment')).toBeInTheDocument()
    expect(screen.queryByText('Manage users')).not.toBeInTheDocument()
  })

  it('narrows the list from the tiles', async () => {
    renderRoutes(routes, '/admin/roles')
    expect(await screen.findByText('Viewer')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: /standard roles/i }))

    expect(screen.queryByText('Viewer')).not.toBeInTheDocument()
    expect(screen.getByText('System Administrator')).toBeInTheDocument()
  })

  it('is only open to users who manage roles', async () => {
    await signIn([Permission.USER_MANAGE])
    renderRoutes(routes, '/admin/roles')

    expect(await screen.findByText('No access')).toBeInTheDocument()
  })
})
