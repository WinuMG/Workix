import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../../app/routes'
import { Permission } from '../../auth/permissions'
import { apiProblem, page, renderRoutes, signIn } from '../../test/utils'
import { departmentsApi, type Department } from '../departments/departmentsApi'
import { employeesApi, type Employee } from './employeesApi'
import { teamsApi, type Team, type TeamMember } from './teamsApi'

const pressTeam: Team = {
  id: 'team-1',
  name: 'Press team',
  description: 'Night shift',
  active: true,
  memberCount: 1,
  createdAt: '2026-11-01T00:00:00Z',
  updatedAt: '2026-11-01T00:00:00Z',
  version: 2,
}

const ada = { id: 'user-ada', fullName: 'Ada Admin', active: true }
const tess = { id: 'user-tess', fullName: 'Tess Technician', active: true }

const tessInTeam: TeamMember = {
  id: 'member-1',
  employee: tess,
  joinedAt: '2026-11-02T08:00:00Z',
  addedBy: ada,
  leftAt: null,
  removedBy: null,
}

function employee(overrides: Partial<Employee>): Employee {
  return {
    id: tess.id,
    fullName: tess.fullName,
    email: 'tess@example.com',
    active: true,
    department: null,
    teams: [{ id: pressTeam.id, name: pressTeam.name }],
    ...overrides,
  }
}

const omar = employee({
  id: 'user-omar',
  fullName: 'Omar Operator',
  email: 'omar@example.com',
  teams: [],
})

const pressShop: Department = {
  id: 'dep-1',
  name: 'Press shop',
  code: null,
  description: null,
  downtimeCostPerHour: null,
  active: true,
  createdAt: '2026-11-01T00:00:00Z',
  updatedAt: '2026-11-01T00:00:00Z',
  version: 0,
}

beforeEach(async () => {
  await signIn([Permission.ORGANIZATION_MANAGE, Permission.ORGANIZATION_READ])
  vi.spyOn(teamsApi, 'list').mockResolvedValue(page([pressTeam]))
  vi.spyOn(teamsApi, 'get').mockResolvedValue(pressTeam)
  vi.spyOn(teamsApi, 'members').mockResolvedValue(page([tessInTeam]))
  vi.spyOn(employeesApi, 'list').mockResolvedValue(page([employee({}), omar]))
  vi.spyOn(departmentsApi, 'list').mockResolvedValue(page([pressShop]))
})

describe('maintenance teams page', () => {
  it('lists teams with the number of members', async () => {
    renderRoutes(routes, '/admin/teams')

    const row = (await screen.findByText('Press team')).closest('tr')!
    expect(within(row).getByText('Night shift')).toBeInTheDocument()
    expect(within(row).getByText('1')).toBeInTheDocument()
    expect(within(row).getByText('Active')).toBeInTheDocument()
  })

  it('creates a team and opens it to add members', async () => {
    const create = vi.spyOn(teamsApi, 'create').mockResolvedValue(pressTeam)
    const { router } = renderRoutes(routes, '/admin/teams')

    await userEvent.click(await screen.findByRole('button', { name: /new team/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Press team')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create team' }))

    await waitFor(() =>
      expect(create).toHaveBeenCalledWith({ name: 'Press team', description: null }),
    )
    await waitFor(() => expect(router.state.location.pathname).toBe('/admin/teams/team-1'))
  })

  it('shows a name that is already used next to the name field', async () => {
    vi.spyOn(teamsApi, 'create').mockRejectedValue(
      apiProblem(409, 'TEAM_NAME_TAKEN', "A team named 'Press team' already exists."),
    )
    renderRoutes(routes, '/admin/teams')

    await userEvent.click(await screen.findByRole('button', { name: /new team/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Press team')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create team' }))

    expect(
      await within(dialog).findByText("A team named 'Press team' already exists."),
    ).toBeInTheDocument()
  })

  it('deactivates a team after confirmation', async () => {
    const deactivate = vi
      .spyOn(teamsApi, 'deactivate')
      .mockResolvedValue({ ...pressTeam, active: false })
    renderRoutes(routes, '/admin/teams')

    const row = (await screen.findByText('Press team')).closest('tr')!
    await userEvent.click(within(row).getByRole('button', { name: 'Deactivate' }))
    const confirm = await screen.findByText('Deactivate Press team?')
    await userEvent.click(
      within(confirm.closest('.ant-popover') as HTMLElement).getByRole('button', {
        name: 'Deactivate',
      }),
    )

    await waitFor(() => expect(deactivate).toHaveBeenCalledWith('team-1'))
  })
})

describe('team page', () => {
  it('adds an employee who is not in the team yet', async () => {
    const add = vi
      .spyOn(teamsApi, 'addMember')
      .mockResolvedValue({ ...tessInTeam, id: 'member-2', employee: { ...ada, id: omar.id } })
    renderRoutes(routes, '/admin/teams/team-1')

    await userEvent.click(await screen.findByRole('combobox', { name: 'Employee to add' }))
    const already = await screen.findByTitle('Tess Technician (already in the team)')
    expect(already).toHaveClass('ant-select-item-option-disabled')
    await userEvent.click(await screen.findByTitle('Omar Operator · omar@example.com'))
    await userEvent.click(screen.getByRole('button', { name: /add member/i }))

    await waitFor(() => expect(add).toHaveBeenCalledWith('team-1', 'user-omar'))
  })

  it('removes a member after confirmation', async () => {
    const remove = vi.spyOn(teamsApi, 'removeMember').mockResolvedValue(tessInTeam)
    renderRoutes(routes, '/admin/teams/team-1')

    const row = (await screen.findByText('Tess Technician')).closest('tr')!
    expect(teamsApi.members).toHaveBeenCalledWith(
      'team-1',
      expect.objectContaining({ current: true }),
    )
    await userEvent.click(within(row).getByRole('button', { name: 'Remove' }))
    const confirm = await screen.findByText('Remove Tess Technician?')
    await userEvent.click(
      within(confirm.closest('.ant-popover') as HTMLElement).getByRole('button', {
        name: 'Remove',
      }),
    )

    await waitFor(() => expect(remove).toHaveBeenCalledWith('team-1', 'user-tess'))
  })

  it('shows in the history who left and who removed them', async () => {
    vi.mocked(teamsApi.members).mockImplementation((_, filter) =>
      Promise.resolve(
        page(
          filter.current
            ? []
            : [{ ...tessInTeam, leftAt: '2026-12-02T08:00:00Z', removedBy: ada, addedBy: null }],
        ),
      ),
    )
    renderRoutes(routes, '/admin/teams/team-1')

    await userEvent.click(await screen.findByRole('tab', { name: 'History' }))

    const row = (await screen.findByText('Tess Technician')).closest('tr')!
    expect(within(row).getByText('Ada Admin')).toBeInTheDocument()
    expect(within(row).queryByText('In the team')).not.toBeInTheDocument()
  })

  it('does not offer to add members to a deactivated team', async () => {
    vi.mocked(teamsApi.get).mockResolvedValue({ ...pressTeam, active: false })
    renderRoutes(routes, '/admin/teams/team-1')

    expect(await screen.findByText(/this team is deactivated/i)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /add member/i })).not.toBeInTheDocument()
  })
})

describe('employees page', () => {
  it('assigns an employee to a department', async () => {
    const assign = vi
      .spyOn(employeesApi, 'assignDepartment')
      .mockResolvedValue(employee({ department: { id: 'dep-1', name: 'Press shop' } }))
    renderRoutes(routes, '/admin/employees')

    await userEvent.click(
      await screen.findByRole('combobox', { name: 'Department of Tess Technician' }),
    )
    await userEvent.click(await screen.findByTitle('Press shop'))

    await waitFor(() => expect(assign).toHaveBeenCalledWith('user-tess', 'dep-1'))
  })

  it('shows where an employee was before', async () => {
    vi.spyOn(employeesApi, 'assignments').mockResolvedValue([
      {
        id: 'a-1',
        kind: 'TEAM',
        target: { id: pressTeam.id, name: 'Press team' },
        joinedAt: '2026-11-02T08:00:00Z',
        addedBy: ada,
        leftAt: null,
        removedBy: null,
      },
      {
        id: 'a-2',
        kind: 'DEPARTMENT',
        target: { id: 'dep-2', name: 'Paint shop' },
        joinedAt: '2026-10-01T08:00:00Z',
        addedBy: ada,
        leftAt: '2026-11-01T08:00:00Z',
        removedBy: ada,
      },
    ])
    renderRoutes(routes, '/admin/employees')

    const row = (await screen.findByText('tess@example.com')).closest('tr')!
    await userEvent.click(within(row).getByRole('button', { name: 'History' }))

    const drawer = await screen.findByRole('dialog')
    expect(await within(drawer).findByText('Paint shop')).toBeInTheDocument()
    expect(within(drawer).getByText(/by Ada Admin until now/)).toBeInTheDocument()
  })
})
