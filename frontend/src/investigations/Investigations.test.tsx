import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { failuresApi } from '../failures/failuresApi'
import { report } from '../failures/testData'
import { apiProblem, renderRoutes, signIn } from '../test/utils'
import { investigationsApi } from './investigationsApi'
import { action, investigation, me, mockInvestigationPages, summary } from './testData'

const manager = [Permission.FAILURE_READ, Permission.FAILURE_INVESTIGATE, Permission.EQUIPMENT_READ]
const technician = [Permission.FAILURE_READ]

beforeEach(() => {
  mockInvestigationPages([
    summary(),
    summary({ id: 'inv-2', numberLabel: 'INV-000002', overdue: true }),
  ])
})

describe('an investigation a recommendation led to', () => {
  const recommended = {
    trigger: 'RECOMMENDATION',
    category: null,
    subject: 'Repairs take longer than before',
  } as const

  it('is listed with what it is about instead of a kind of failure', async () => {
    mockInvestigationPages([summary(recommended)])
    await signIn(technician)
    renderRoutes(routes, '/investigations')
    expect(await screen.findByText('Repairs take longer than before')).toBeInTheDocument()
  })

  it('leads back to the recommendation, has no breakdowns and can be cancelled', async () => {
    mockInvestigationPages()
    vi.spyOn(investigationsApi, 'get').mockResolvedValue(
      investigation({ ...recommended, recommendationId: 'rec-1', reports: [] }),
    )
    await signIn([...manager, Permission.RECOMMENDATION_READ])
    renderRoutes(routes, '/investigations/inv-1')

    expect(
      await screen.findByRole('heading', { name: 'PRS-01: Repairs take longer than before' }),
    ).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /the recommendation/i })).toHaveAttribute(
      'href',
      '/recommendations/rec-1',
    )
    expect(screen.queryByText('Breakdowns')).not.toBeInTheDocument()
    expect(screen.queryByText('Did it work?')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: /cancel/i })).toBeInTheDocument()
  })
})

describe('the investigation list', () => {
  it('shows what is still to be done and flags overdue ones', async () => {
    await signIn(technician)
    renderRoutes(routes, '/investigations')

    const late = (await screen.findByText('INV-000002')).closest('tr')!
    expect(within(late).getByText('Overdue')).toBeInTheDocument()
    expect(within(late).getByText('Serious failure')).toBeInTheDocument()
    expect(within(late).getByText('Ravi Perera')).toBeInTheDocument()
    expect(investigationsApi.list).toHaveBeenCalledWith(
      expect.objectContaining({ status: ['OPEN', 'IN_PROGRESS'] }),
    )
  })

  it('filters overdue investigations', async () => {
    await signIn(technician)
    renderRoutes(routes, '/investigations')

    await userEvent.click(await screen.findByRole('checkbox', { name: 'Overdue only' }))

    await waitFor(() =>
      expect(investigationsApi.list).toHaveBeenLastCalledWith(
        expect.objectContaining({ overdue: true }),
      ),
    )
  })
})

describe('one investigation', () => {
  it('saves the 5 Whys in order with the root cause marked', async () => {
    const save = vi.spyOn(investigationsApi, 'saveWhys').mockResolvedValue(investigation())
    await signIn(manager)
    renderRoutes(routes, '/investigations/inv-1')

    await userEvent.click(await screen.findByRole('button', { name: /ask why again/i }))
    await userEvent.type(screen.getByLabelText('Why 3'), 'Why no plan?')
    await userEvent.type(screen.getByLabelText('Answer 3'), 'Nobody owned the press')
    await userEvent.click(screen.getAllByText('This is the root cause')[2])
    await userEvent.click(screen.getByRole('button', { name: /save 5 whys/i }))

    await waitFor(() =>
      expect(save).toHaveBeenCalledWith('inv-1', {
        steps: [
          { question: 'Why did it leak?', answer: 'Seal worn' },
          { question: 'Why worn?', answer: 'No lubrication plan' },
          { question: 'Why no plan?', answer: 'Nobody owned the press' },
        ],
        rootCauseIndex: 2,
        version: 3,
      }),
    )
  })

  it('shows the chain read only to someone who does not work on it', async () => {
    await signIn(technician)
    renderRoutes(routes, '/investigations/inv-1')

    expect(await screen.findByText('No lubrication plan')).toBeInTheDocument()
    expect(screen.getByText('Root cause')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /save 5 whys/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /complete/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /add action/i })).not.toBeInTheDocument()
  })

  it('lets the investigator complete it with the kind of root cause', async () => {
    vi.mocked(investigationsApi.get).mockResolvedValue(investigation({ investigator: me }))
    const complete = vi
      .spyOn(investigationsApi, 'complete')
      .mockResolvedValue(investigation({ status: 'COMPLETED' }))
    await signIn(technician)
    renderRoutes(routes, '/investigations/inv-1')

    await userEvent.click(await screen.findByRole('button', { name: /complete/i }))
    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).getByText('No lubrication plan')).toBeInTheDocument()
    await userEvent.click(within(dialog).getByText('Method'))
    await userEvent.click(within(dialog).getByRole('button', { name: /complete investigation/i }))

    await waitFor(() =>
      expect(complete).toHaveBeenCalledWith('inv-1', {
        rootCauseCategory: 'METHOD',
        rootCauseSummary: null,
        version: 3,
      }),
    )
  })

  it('says what is missing when completing is refused', async () => {
    vi.spyOn(investigationsApi, 'complete').mockRejectedValue(
      apiProblem(
        422,
        'INVESTIGATION_INCOMPLETE',
        'Every corrective and preventive action must be done first.',
      ),
    )
    await signIn(manager)
    renderRoutes(routes, '/investigations/inv-1')

    await userEvent.click(await screen.findByRole('button', { name: /complete/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByText('Machine'))
    await userEvent.click(within(dialog).getByRole('button', { name: /complete investigation/i }))

    expect(
      await within(dialog).findByText('Every corrective and preventive action must be done first.'),
    ).toBeInTheDocument()
  })

  it('assigns an investigator with a due date', async () => {
    const assign = vi.spyOn(investigationsApi, 'assign').mockResolvedValue(investigation())
    await signIn(manager)
    renderRoutes(routes, '/investigations/inv-1')

    await userEvent.click(await screen.findByRole('button', { name: /reassign/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Assign' }))

    await waitFor(() =>
      expect(assign).toHaveBeenCalledWith('inv-1', {
        investigatorId: 'user-ravi',
        dueDate: '2099-11-16',
        version: 3,
      }),
    )
  })
})

describe('corrective and preventive actions', () => {
  it('records that an action did not work, which reopens the investigation', async () => {
    const verify = vi
      .spyOn(investigationsApi, 'actOnAction')
      .mockResolvedValue(action({ status: 'OPEN', ineffectiveCount: 1 }))
    await signIn(manager)
    renderRoutes(routes, '/investigations/inv-1')

    await userEvent.click(await screen.findByRole('button', { name: /verify/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByText('It did not work: open it again'))
    expect(within(dialog).getByText(/investigation will be reopened/)).toBeInTheDocument()
    await userEvent.type(within(dialog).getByLabelText('What was checked'), 'Leaks again')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Record' }))

    await waitFor(() =>
      expect(verify).toHaveBeenCalledWith('act-1', 'verify', {
        version: 2,
        note: 'Leaks again',
        effective: false,
      }),
    )
  })

  it('lets the investigator add an action that they own', async () => {
    vi.mocked(investigationsApi.get).mockResolvedValue(
      investigation({ investigator: me, actions: [] }),
    )
    const add = vi.spyOn(investigationsApi, 'addAction').mockResolvedValue(action())
    await signIn(technician)
    renderRoutes(routes, '/investigations/inv-1')

    await userEvent.click(await screen.findByRole('button', { name: /add action/i }))
    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).getByText('You will own this action.')).toBeInTheDocument()
    await userEvent.click(within(dialog).getByText('Preventive'))
    await userEvent.type(
      within(dialog).getByLabelText('What is to be done'),
      'Add a lubrication task',
    )
    await userEvent.click(within(dialog).getByRole('button', { name: /add action/i }))

    await waitFor(() =>
      expect(add).toHaveBeenCalledWith(
        'inv-1',
        expect.objectContaining({
          type: 'PREVENTIVE',
          description: 'Add a lubrication task',
          ownerId: null,
        }),
      ),
    )
  })
})

describe('the dashboard', () => {
  it('shows maintenance managers the overdue investigations', async () => {
    vi.mocked(investigationsApi.list).mockResolvedValue({
      content: [summary({ overdue: true, numberLabel: 'INV-000007' })],
      page: 0,
      size: 5,
      totalElements: 1,
      totalPages: 1,
    })
    await signIn(manager)
    renderRoutes(routes, '/')

    expect(await screen.findByText('Overdue investigations')).toBeInTheDocument()
    expect(await screen.findByText('INV-000007')).toBeInTheDocument()
    expect(screen.getByText('1 overdue · 2 due this week · 4 open')).toBeInTheDocument()
    expect(investigationsApi.list).toHaveBeenCalledWith({
      overdue: true,
      size: 5,
      sort: 'dueDate,asc',
    })
  })

  it('does not show it to people who do not run investigations', async () => {
    await signIn(technician)
    renderRoutes(routes, '/')

    expect(await screen.findByText(/, Tess Technician$/)).toBeInTheDocument()
    expect(screen.queryByText('Overdue investigations')).not.toBeInTheDocument()
  })
})

describe('a breakdown report', () => {
  it('links to the investigation that keeps it open', async () => {
    vi.spyOn(failuresApi, 'get').mockResolvedValue(
      report({
        investigation: 'OPEN',
        investigationRef: { id: 'inv-1', numberLabel: 'INV-000001', status: 'IN_PROGRESS' },
      }),
    )
    await signIn([Permission.FAILURE_READ])
    const { router } = renderRoutes(routes, '/failures/fr-1')

    expect(await screen.findByText('Under investigation in INV-000001')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('link', { name: 'Open the investigation' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/investigations/inv-1'))
  })

  it('lets a maintenance manager investigate a breakdown that has no investigation', async () => {
    vi.spyOn(failuresApi, 'get').mockResolvedValue(
      report({ id: 'fr-9', investigation: 'NOT_REQUIRED', investigationRef: null }),
    )
    const open = vi.spyOn(investigationsApi, 'open').mockResolvedValue(investigation())
    await signIn(manager)
    const { router } = renderRoutes(routes, '/failures/fr-9')

    await userEvent.click(
      await screen.findByRole('button', { name: /investigate this breakdown/i }),
    )

    await waitFor(() =>
      expect(open).toHaveBeenCalledWith({
        failureReportId: 'fr-9',
        investigatorId: null,
        dueDate: null,
      }),
    )
    await waitFor(() => expect(router.state.location.pathname).toBe('/investigations/inv-1'))
  })
})
