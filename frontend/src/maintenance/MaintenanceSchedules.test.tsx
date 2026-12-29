import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { apiProblem, renderRoutes, signIn } from '../test/utils'
import { pickOption } from '../workorders/testData'
import { intervalLabel, maintenanceApi } from './maintenanceApi'
import { mockSchedulePages, schedule } from './testData'

beforeEach(async () => {
  await signIn([
    Permission.MAINTENANCE_PLAN_MANAGE,
    Permission.WORK_ORDER_READ,
    Permission.EQUIPMENT_READ,
  ])
  mockSchedulePages()
})

describe('interval labels', () => {
  it('says the interval the way people say it', () => {
    expect(intervalLabel(1, 'DAYS')).toBe('Every day')
    expect(intervalLabel(2, 'WEEKS')).toBe('Every 2 weeks')
    expect(intervalLabel(3, 'MONTHS')).toBe('Every 3 months')
    expect(intervalLabel(500, 'HOURS')).toBe('Every 500 operating hours')
  })
})

describe('maintenance plans list', () => {
  it('shows upcoming and overdue work first', async () => {
    const due = vi.spyOn(maintenanceApi, 'due').mockResolvedValue({
      content: [
        schedule({
          id: 'pm-2',
          title: 'Quarterly hydraulic oil change',
          dueState: 'OVERDUE',
          overdueDays: 3,
          intervalValue: 3,
          needsLineShutdown: true,
          currentWorkOrder: {
            id: 'wo-7',
            numberLabel: 'WO-000007',
            status: 'ASSIGNED',
            priority: 'MEDIUM',
          },
        }),
      ],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
    })
    renderRoutes(routes, '/maintenance-plans')

    expect(await screen.findByText('Quarterly hydraulic oil change')).toBeInTheDocument()
    expect(screen.getByText('Overdue by 3 days')).toBeInTheDocument()
    expect(screen.getByText('Every 3 months')).toBeInTheDocument()
    expect(screen.getByText(/needs a line shutdown/)).toBeInTheDocument()
    expect(screen.getByText('WO-000007')).toBeInTheDocument()
    expect(due).toHaveBeenCalledWith(30, { page: 0, size: 20 })
  })

  it('looks further ahead when asked', async () => {
    const due = vi.spyOn(maintenanceApi, 'due')
    renderRoutes(routes, '/maintenance-plans')

    await userEvent.click(await screen.findByText('90 days'))

    await waitFor(() => expect(due).toHaveBeenLastCalledWith(90, { page: 0, size: 20 }))
  })

  it('lists every schedule, active and paused', async () => {
    const list = vi.spyOn(maintenanceApi, 'list').mockResolvedValue({
      content: [schedule({ active: false, dueState: 'PAUSED', title: 'Paused job' })],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
    })
    const { router } = renderRoutes(routes, '/maintenance-plans')

    await userEvent.click(await screen.findByRole('tab', { name: 'All schedules' }))

    expect(await screen.findByText('Paused job')).toBeInTheDocument()
    expect(screen.getAllByText('Paused').length).toBeGreaterThan(0)
    expect(router.state.location.search).toBe('?view=all')
    await userEvent.type(screen.getByLabelText('Search schedules'), 'oil{Enter}')
    await waitFor(() =>
      expect(list).toHaveBeenLastCalledWith(expect.objectContaining({ q: 'oil', page: 0 })),
    )
  })

  it('is not open to people who cannot plan maintenance', async () => {
    await signIn([Permission.WORK_ORDER_READ])
    renderRoutes(routes, '/maintenance-plans')

    expect(
      await screen.findByText(/do not have access|not allowed|permission/i),
    ).toBeInTheDocument()
    expect(maintenanceApi.due).not.toHaveBeenCalled()
  })
})

describe('maintenance schedule form', () => {
  it('creates a schedule with a checklist', async () => {
    const create = vi.spyOn(maintenanceApi, 'create').mockResolvedValue(schedule({ id: 'pm-9' }))
    const { router } = renderRoutes(routes, '/maintenance-plans/new')

    await userEvent.click(await screen.findByLabelText('Equipment'))
    await pickOption('PRS-01 · 200 t hydraulic press')
    await userEvent.type(screen.getByLabelText('Title'), ' Monthly lubrication ')
    await userEvent.clear(screen.getByLabelText('Every'))
    await userEvent.type(screen.getByLabelText('Every'), '2')
    await userEvent.click(screen.getByLabelText('Unit'))
    await pickOption('weeks')
    await userEvent.click(screen.getByRole('radio', { name: 'Fixed calendar' }).closest('label')!)
    await userEvent.click(screen.getByLabelText(/^Needs a line shutdown/))
    await userEvent.click(screen.getByRole('button', { name: /add task/i }))
    await userEvent.type(screen.getByLabelText('Task 1'), 'Grease the bearing')
    await userEvent.click(screen.getByRole('button', { name: /add task/i }))
    await userEvent.type(screen.getByLabelText('Task 2'), 'Check the oil')
    await userEvent.click(screen.getByRole('button', { name: 'Move task 2 up' }))
    // Enter only confirms the typed date, the form is sent with its button.
    await userEvent.type(screen.getByLabelText('Next due date'), '2099-12-01{Enter}')
    expect(create).not.toHaveBeenCalled()
    await userEvent.click(screen.getByRole('button', { name: 'Create schedule' }))

    await waitFor(() =>
      expect(create).toHaveBeenCalledWith({
        equipmentId: 'eq-1',
        title: 'Monthly lubrication',
        maintenanceInstructions: null,
        intervalValue: 2,
        intervalUnit: 'WEEKS',
        dueBasis: 'FIXED',
        nextDueDate: '2099-12-01',
        nextDueReading: null,
        leadTimeDays: null,
        gracePeriodDays: null,
        needsLineShutdown: true,
        tasks: ['Check the oil', 'Grease the bearing'],
      }),
    )
    await waitFor(() => expect(router.state.location.pathname).toBe('/maintenance-plans/pm-9'))
  })

  it('creates a schedule by operating hours without a due date', async () => {
    const create = vi.spyOn(maintenanceApi, 'create').mockResolvedValue(schedule({ id: 'pm-9' }))
    renderRoutes(routes, '/maintenance-plans/new')

    await userEvent.click(await screen.findByLabelText('Equipment'))
    await pickOption('PRS-01 · 200 t hydraulic press')
    await userEvent.type(screen.getByLabelText('Title'), 'Oil change')
    await userEvent.click(screen.getByLabelText('Unit'))
    await pickOption('operating hour')
    expect(screen.queryByLabelText('Next due date')).not.toBeInTheDocument()
    expect(screen.queryByText('After each job')).not.toBeInTheDocument()
    await userEvent.clear(screen.getByLabelText('Every'))
    await userEvent.type(screen.getByLabelText('Every'), '1500')
    await userEvent.type(screen.getByLabelText(/^Next due at meter reading/), '19000')
    await userEvent.click(screen.getByRole('button', { name: 'Create schedule' }))

    await waitFor(() =>
      expect(create).toHaveBeenCalledWith(
        expect.objectContaining({
          intervalValue: 1500,
          intervalUnit: 'HOURS',
          dueBasis: 'FLOATING',
          nextDueDate: null,
          nextDueReading: 19000,
        }),
      ),
    )
  })

  it('says next to the equipment that it has no meter reading', async () => {
    vi.spyOn(maintenanceApi, 'create').mockRejectedValue(
      apiProblem(422, 'EQUIPMENT_HAS_NO_METER', 'PRS-01 has no meter reading yet.'),
    )
    renderRoutes(routes, '/maintenance-plans/new')

    await userEvent.click(await screen.findByLabelText('Equipment'))
    await pickOption('PRS-01 · 200 t hydraulic press')
    await userEvent.type(screen.getByLabelText('Title'), 'Oil change')
    await userEvent.click(screen.getByLabelText('Unit'))
    await pickOption('operating hour')
    await userEvent.click(screen.getByRole('button', { name: 'Create schedule' }))

    expect(await screen.findByText('PRS-01 has no meter reading yet.')).toBeInTheDocument()
  })

  it('requires the equipment, a title and the due date', async () => {
    const create = vi.spyOn(maintenanceApi, 'create')
    renderRoutes(routes, '/maintenance-plans/new')

    await userEvent.click(await screen.findByRole('button', { name: 'Create schedule' }))

    expect(await screen.findByText('Choose the equipment.')).toBeInTheDocument()
    expect(screen.getByText('Enter a title.')).toBeInTheDocument()
    expect(screen.getByText('Choose the next due date.')).toBeInTheDocument()
    expect(create).not.toHaveBeenCalled()
  })

  it('shows next to the equipment that retired equipment cannot be scheduled', async () => {
    vi.spyOn(maintenanceApi, 'create').mockRejectedValue(
      apiProblem(422, 'EQUIPMENT_RETIRED', 'PRS-01 is retired and cannot be scheduled.'),
    )
    renderRoutes(routes, '/maintenance-plans/new')

    await userEvent.click(await screen.findByLabelText('Equipment'))
    await pickOption('PRS-01 · 200 t hydraulic press')
    await userEvent.type(screen.getByLabelText('Title'), 'Monthly lubrication')
    await userEvent.type(screen.getByLabelText('Next due date'), '2099-12-01{Enter}')
    await userEvent.click(screen.getByRole('button', { name: 'Create schedule' }))

    expect(
      await screen.findByText('PRS-01 is retired and cannot be scheduled.'),
    ).toBeInTheDocument()
  })

  it('saves changes with the version that was read', async () => {
    vi.spyOn(maintenanceApi, 'get').mockResolvedValue(schedule({ version: 4 }))
    const update = vi.spyOn(maintenanceApi, 'update').mockResolvedValue(schedule({ version: 5 }))
    renderRoutes(routes, '/maintenance-plans/pm-1/edit')

    const title = await screen.findByLabelText('Title')
    await userEvent.clear(title)
    await userEvent.type(title, 'Lubrication')
    await userEvent.click(screen.getByRole('button', { name: 'Save changes' }))

    await waitFor(() =>
      expect(update).toHaveBeenCalledWith(
        'pm-1',
        expect.objectContaining({
          title: 'Lubrication',
          leadTimeDays: 7,
          gracePeriodDays: 0,
          tasks: ['Grease the main bearing', 'Check the oil level'],
          version: 4,
        }),
      ),
    )
  })

  it('asks for a reload when someone else saved first', async () => {
    vi.spyOn(maintenanceApi, 'update').mockRejectedValue(apiProblem(409, 'STALE_VERSION', 'Stale.'))
    renderRoutes(routes, '/maintenance-plans/pm-1/edit')

    await userEvent.click(await screen.findByRole('button', { name: 'Save changes' }))

    expect(await screen.findByText(/Someone else changed this schedule/)).toBeInTheDocument()
  })
})

describe('maintenance schedule detail', () => {
  it('shows the schedule and its checklist', async () => {
    renderRoutes(routes, '/maintenance-plans/pm-1')

    expect(await screen.findByRole('heading', { name: 'Monthly lubrication' })).toBeInTheDocument()
    expect(screen.getByText('Every month')).toBeInTheDocument()
    expect(screen.getByText('From completion')).toBeInTheDocument()
    expect(screen.getByText('Grease the main bearing')).toBeInTheDocument()
    expect(screen.getByText('Check the oil level')).toBeInTheDocument()
  })

  it('shows the reading at which a schedule by operating hours is due', async () => {
    mockSchedulePages([
      schedule({
        intervalValue: 500,
        intervalUnit: 'HOURS',
        nextDueReading: 18500,
        currentReading: 18250,
        remainingHours: 250,
      }),
    ])
    renderRoutes(routes, '/maintenance-plans/pm-1')

    expect(await screen.findByText('Every 500 operating hours')).toBeInTheDocument()
    expect(screen.getByText('At 18,500 h, 250 h to go')).toBeInTheDocument()
    expect(screen.getByText('18,250 h now')).toBeInTheDocument()
    expect(screen.getByText(/^About /)).toBeInTheDocument()
    expect(screen.queryByText('After each job')).not.toBeInTheDocument()
  })

  it('creates the work order now', async () => {
    const created = schedule({
      version: 1,
      currentWorkOrder: { id: 'wo-8', numberLabel: 'WO-000008', status: 'OPEN', priority: 'LOW' },
    })
    const createWorkOrder = vi.spyOn(maintenanceApi, 'createWorkOrder').mockImplementation(() => {
      vi.mocked(maintenanceApi.get).mockResolvedValue(created)
      return Promise.resolve(created)
    })
    renderRoutes(routes, '/maintenance-plans/pm-1')

    await userEvent.click(await screen.findByRole('button', { name: /create work order now/i }))
    const confirm = await screen.findByRole('tooltip')
    await userEvent.click(within(confirm).getByRole('button', { name: 'Create' }))

    await waitFor(() => expect(createWorkOrder).toHaveBeenCalledWith('pm-1'))
    expect(await screen.findByText('WO-000008')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /create work order now/i })).toBeDisabled()
  })

  it('does not offer a second work order for the same cycle', async () => {
    vi.spyOn(maintenanceApi, 'get').mockResolvedValue(
      schedule({
        currentWorkOrder: {
          id: 'wo-8',
          numberLabel: 'WO-000008',
          status: 'IN_PROGRESS',
          priority: 'LOW',
        },
      }),
    )
    renderRoutes(routes, '/maintenance-plans/pm-1')

    expect(await screen.findByRole('button', { name: /create work order now/i })).toBeDisabled()
    expect(screen.getByText('Closing it sets the next due date.')).toBeInTheDocument()
  })

  it('pauses the schedule with its version', async () => {
    vi.spyOn(maintenanceApi, 'get').mockResolvedValue(schedule({ version: 3 }))
    const paused = schedule({ version: 4, active: false, dueState: 'PAUSED' })
    const pause = vi.spyOn(maintenanceApi, 'pause').mockImplementation(() => {
      vi.mocked(maintenanceApi.get).mockResolvedValue(paused)
      return Promise.resolve(paused)
    })
    renderRoutes(routes, '/maintenance-plans/pm-1')

    await userEvent.click(await screen.findByRole('button', { name: /pause/i }))
    const confirm = await screen.findByRole('tooltip')
    await userEvent.click(within(confirm).getByRole('button', { name: 'Pause' }))

    await waitFor(() => expect(pause).toHaveBeenCalledWith('pm-1', 3))
    expect(await screen.findByText(/This schedule is paused/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /resume/i })).toBeInTheDocument()
  })

  it('says when the work is overdue', async () => {
    vi.spyOn(maintenanceApi, 'get').mockResolvedValue(
      schedule({
        dueState: 'OVERDUE',
        overdueDays: 1,
        nextDueDate: '2026-11-01',
        gracePeriodDays: 2,
      }),
    )
    renderRoutes(routes, '/maintenance-plans/pm-1')

    expect(await screen.findByText(/This maintenance is overdue/)).toBeInTheDocument()
    expect(screen.getByText('Overdue by 1 day')).toBeInTheDocument()
  })
})
