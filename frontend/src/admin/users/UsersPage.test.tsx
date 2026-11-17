import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../../app/routes'
import { Permission } from '../../auth/permissions'
import { apiProblem, page, renderRoutes, signIn } from '../../test/utils'
import { rolesApi, type Role } from '../roles/rolesApi'
import { usersApi, type User } from './usersApi'

const ME = '0195f3a0-0000-7000-8000-00000000000a'

const technicianRole: Role = {
  id: 'role-tech',
  code: 'MAINTENANCE_TECHNICIAN',
  name: 'Maintenance Technician',
  description: '',
  standard: true,
  permissions: [],
  userCount: 1,
  createdAt: '2026-11-01T00:00:00Z',
  updatedAt: '2026-11-01T00:00:00Z',
  version: 0,
}

function user(overrides: Partial<User>): User {
  return {
    id: 'user-1',
    email: 'tess@example.com',
    fullName: 'Tess Technician',
    active: true,
    locked: false,
    roles: [{ id: technicianRole.id, code: technicianRole.code, name: technicianRole.name }],
    lastLoginAt: null,
    createdAt: '2026-11-01T00:00:00Z',
    updatedAt: '2026-11-01T00:00:00Z',
    version: 3,
    ...overrides,
  }
}

const admin = user({ id: ME, email: 'admin@example.com', fullName: 'Ada Admin', roles: [] })

beforeEach(async () => {
  await signIn([Permission.USER_MANAGE], { id: ME })
  vi.spyOn(rolesApi, 'list').mockResolvedValue([technicianRole])
  vi.spyOn(usersApi, 'list').mockResolvedValue(page([admin, user({})]))
})

describe('users page', () => {
  it('lists users with their roles and status', async () => {
    renderRoutes(routes, '/admin/users')

    const row = (await screen.findByText('Tess Technician')).closest('tr')!
    expect(within(row).getByText('tess@example.com')).toBeInTheDocument()
    expect(within(row).getByText('Maintenance Technician')).toBeInTheDocument()
    expect(within(row).getByText('Active')).toBeInTheDocument()
    expect(usersApi.list).toHaveBeenCalledWith(expect.objectContaining({ active: true, page: 0 }))
  })

  it('does not let administrators deactivate themselves', async () => {
    renderRoutes(routes, '/admin/users')

    const myRow = (await screen.findByText('Ada Admin')).closest('tr')!
    expect(within(myRow).getByText('You')).toBeInTheDocument()
    expect(within(myRow).getByRole('button', { name: 'Deactivate' })).toBeDisabled()
  })

  it('creates a user with the chosen roles', async () => {
    const create = vi.spyOn(usersApi, 'create').mockResolvedValue(user({ id: 'new' }))
    renderRoutes(routes, '/admin/users')

    await userEvent.click(await screen.findByRole('button', { name: /new user/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Full name'), 'Tess Technician')
    await userEvent.type(within(dialog).getByLabelText('Email'), 'tess@example.com')
    await userEvent.type(within(dialog).getByLabelText('Initial password'), 'Correct-Horse-9')
    await userEvent.click(within(dialog).getByRole('combobox'))
    await userEvent.click(await screen.findByTitle('Maintenance Technician'))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create user' }))

    await waitFor(() =>
      expect(create).toHaveBeenCalledWith({
        fullName: 'Tess Technician',
        email: 'tess@example.com',
        password: 'Correct-Horse-9',
        roleIds: [technicianRole.id],
      }),
    )
  })

  it('shows an email that is already used next to the email field', async () => {
    vi.spyOn(usersApi, 'create').mockRejectedValue(
      apiProblem(409, 'EMAIL_ALREADY_IN_USE', 'A user with this email address already exists.'),
    )
    renderRoutes(routes, '/admin/users')

    await userEvent.click(await screen.findByRole('button', { name: /new user/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Full name'), 'Tess')
    await userEvent.type(within(dialog).getByLabelText('Email'), 'taken@example.com')
    await userEvent.type(within(dialog).getByLabelText('Initial password'), 'Correct-Horse-9')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create user' }))

    expect(
      await within(dialog).findByText('A user with this email address already exists.'),
    ).toBeInTheDocument()
  })

  it('checks the password length before calling the server', async () => {
    const create = vi.spyOn(usersApi, 'create')
    renderRoutes(routes, '/admin/users')

    await userEvent.click(await screen.findByRole('button', { name: /new user/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Initial password'), 'short')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create user' }))

    expect(await within(dialog).findByText('Use at least 12 characters.')).toBeInTheDocument()
    expect(create).not.toHaveBeenCalled()
  })

  it('edits a user with the version it read', async () => {
    const update = vi.spyOn(usersApi, 'update').mockResolvedValue(user({}))
    renderRoutes(routes, '/admin/users')

    const row = (await screen.findByText('Tess Technician')).closest('tr')!
    await userEvent.click(within(row).getByRole('button', { name: 'Edit' }))
    const dialog = await screen.findByRole('dialog')
    const name = within(dialog).getByLabelText('Full name')
    await userEvent.clear(name)
    await userEvent.type(name, 'Tess T. Technician')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))

    await waitFor(() =>
      expect(update).toHaveBeenCalledWith('user-1', {
        fullName: 'Tess T. Technician',
        email: 'tess@example.com',
        roleIds: [technicianRole.id],
        version: 3,
      }),
    )
  })

  it('deactivates a user after confirmation', async () => {
    const deactivate = vi.spyOn(usersApi, 'deactivate').mockResolvedValue(user({ active: false }))
    renderRoutes(routes, '/admin/users')

    const row = (await screen.findByText('Tess Technician')).closest('tr')!
    await userEvent.click(within(row).getByRole('button', { name: 'Deactivate' }))
    const confirm = await screen.findByText('Deactivate Tess Technician?')
    await userEvent.click(
      within(confirm.closest('.ant-popover')! as HTMLElement).getByRole('button', {
        name: 'Deactivate',
      }),
    )

    await waitFor(() => expect(deactivate).toHaveBeenCalledWith('user-1'))
  })
})
