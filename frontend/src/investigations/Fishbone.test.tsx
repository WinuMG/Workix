import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { apiProblem, renderRoutes, signIn } from '../test/utils'
import { causesApi } from './causesApi'
import { investigationsApi } from './investigationsApi'
import { cause, investigation, me, mockInvestigationPages } from './testData'

const manager = [Permission.FAILURE_READ, Permission.FAILURE_INVESTIGATE]
const technician = [Permission.FAILURE_READ]

beforeEach(() => {
  mockInvestigationPages()
  vi.mocked(causesApi.list).mockResolvedValue([
    cause(),
    cause({
      id: 'cause-2',
      heading: 'MATERIAL',
      description: 'Wrong oil',
      status: 'RULED_OUT',
      reviewNote: 'Oil analysis was fine',
      reviewedBy: me,
      reviewedAt: '2026-11-03T08:00:00Z',
      version: 1,
    }),
  ])
})

describe('the fishbone of an investigation', () => {
  it('shows the causes under the six headings, beside the 5 Whys', async () => {
    await signIn(technician)
    renderRoutes(routes, '/investigations/inv-1')

    const machine = await screen.findByRole('region', { name: 'Machine' })
    expect(within(machine).getByText('Seal worn')).toBeInTheDocument()
    expect(within(machine).getByText('Possible')).toBeInTheDocument()
    const material = screen.getByRole('region', { name: 'Material' })
    expect(within(material).getByText('Ruled out')).toBeInTheDocument()
    expect(within(material).getByText('Oil analysis was fine')).toBeInTheDocument()
    for (const heading of ['Method', 'Manpower', 'Measurement', 'Environment']) {
      expect(screen.getByRole('region', { name: heading })).toBeInTheDocument()
    }
    expect(screen.getByText('1 to check · 0 confirmed · 1 ruled out')).toBeInTheDocument()
    expect(screen.getByText('No lubrication plan')).toBeInTheDocument()

    // Not their investigation: to read only.
    expect(screen.queryByRole('button', { name: /add a cause/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /^review/i })).not.toBeInTheDocument()
  })

  it('lets the investigator add a cause under a heading', async () => {
    vi.mocked(investigationsApi.get).mockResolvedValue(investigation({ investigator: me }))
    const added = cause({ id: 'cause-3', heading: 'MAN', description: 'New operator' })
    const add = vi.spyOn(causesApi, 'add').mockImplementation(async () => {
      vi.mocked(causesApi.list).mockResolvedValue([cause(), added])
      return added
    })
    await signIn(technician)
    renderRoutes(routes, '/investigations/inv-1')

    await userEvent.click(await screen.findByRole('button', { name: 'Add a cause under Manpower' }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(
      within(dialog).getByLabelText('What could have caused the failure'),
      ' New operator ',
    )
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add cause' }))

    await waitFor(() =>
      expect(add).toHaveBeenCalledWith({
        investigationId: 'inv-1',
        heading: 'MAN',
        description: 'New operator',
      }),
    )
    const manpower = screen.getByRole('region', { name: 'Manpower' })
    expect(await within(manpower).findByText('New operator')).toBeInTheDocument()
  })

  it('confirms a cause with what the check showed', async () => {
    const review = vi
      .spyOn(causesApi, 'review')
      .mockResolvedValue(cause({ status: 'CONFIRMED', version: 1 }))
    await signIn(manager)
    renderRoutes(routes, '/investigations/inv-1')

    await userEvent.click(await screen.findByRole('button', { name: 'Review Seal worn' }))
    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).queryByText(/open it again/)).not.toBeInTheDocument()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Record' }))
    expect(await within(dialog).findByText('Say what the check showed.')).toBeInTheDocument()

    await userEvent.click(within(dialog).getByText('Confirmed'))
    await userEvent.type(within(dialog).getByLabelText('What the check showed'), '2 mm wear')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Record' }))

    await waitFor(() =>
      expect(review).toHaveBeenCalledWith('cause-1', {
        status: 'CONFIRMED',
        note: '2 mm wear',
        version: 0,
      }),
    )
  })

  it('opens a checked cause again, without its note', async () => {
    const review = vi.spyOn(causesApi, 'review').mockResolvedValue(cause({ version: 2 }))
    await signIn(manager)
    renderRoutes(routes, '/investigations/inv-1')

    await screen.findByText('Wrong oil')
    expect(screen.queryByRole('button', { name: 'Change Wrong oil' })).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Review Wrong oil' }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByText(/open it again/))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Record' }))

    await waitFor(() =>
      expect(review).toHaveBeenCalledWith('cause-2', {
        status: 'POSSIBLE',
        note: null,
        version: 1,
      }),
    )
  })

  it('says so when someone else reviewed the cause first', async () => {
    vi.spyOn(causesApi, 'update').mockRejectedValue(apiProblem(409, 'STALE_VERSION', 'Stale'))
    await signIn(manager)
    renderRoutes(routes, '/investigations/inv-1')

    await userEvent.click(await screen.findByRole('button', { name: 'Change Seal worn' }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))

    expect(await within(dialog).findByText(/someone else changed/i)).toBeInTheDocument()
  })

  it('is read only once the investigation is complete', async () => {
    vi.mocked(investigationsApi.get).mockResolvedValue(investigation({ status: 'COMPLETED' }))
    await signIn(manager)
    renderRoutes(routes, '/investigations/inv-1')

    expect(await screen.findByText('Seal worn')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /add a cause/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /^review/i })).not.toBeInTheDocument()
  })

  it('does not ask for causes when a finished investigation has none', async () => {
    vi.mocked(investigationsApi.get).mockResolvedValue(investigation({ status: 'COMPLETED' }))
    vi.mocked(causesApi.list).mockResolvedValue([])
    await signIn(manager)
    renderRoutes(routes, '/investigations/inv-1')

    expect(await screen.findByText('No possible causes recorded.')).toBeInTheDocument()
    expect(screen.queryByText(/go through the six headings/i)).not.toBeInTheDocument()
  })
})
