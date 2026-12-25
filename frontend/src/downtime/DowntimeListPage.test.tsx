import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { mockEquipmentPages } from '../equipment/testData'
import { apiProblem, page, renderRoutes, signIn } from '../test/utils'
import { downtimeApi, formatDuration, type DowntimeEvent } from './downtimeApi'

const supervisor = [Permission.DOWNTIME_READ, Permission.DOWNTIME_MANAGE, Permission.EQUIPMENT_READ]
const technician = [Permission.DOWNTIME_READ]

function event(overrides: Partial<DowntimeEvent> = {}): DowntimeEvent {
  return {
    id: 'dt-1',
    equipment: {
      id: 'eq-1',
      assetCode: 'PRS-01',
      name: '200 t hydraulic press',
      status: 'STOPPED',
    },
    startedAt: '2026-11-02T07:45:00Z',
    endedAt: null,
    open: true,
    durationMinutes: 75,
    reason: 'BREAKDOWN',
    planned: false,
    productionImpact: 'STOPPED',
    lostProduction: null,
    notes: null,
    source: 'BREAKDOWN',
    failureReport: { id: 'fr-1', numberLabel: 'FR-000001' },
    workOrder: {
      id: 'wo-1',
      numberLabel: 'WO-000001',
      status: 'OPEN',
      priority: 'HIGH',
      priorityScore: 4.05,
    },
    openedBy: { id: 'user-sam', fullName: 'Sam Supervisor', active: true },
    closedBy: null,
    createdAt: '2026-11-02T07:46:00Z',
    updatedAt: '2026-11-02T07:46:00Z',
    version: 3,
    ...overrides,
  }
}

const ended = event({
  id: 'dt-2',
  startedAt: '2026-11-01T06:00:00Z',
  endedAt: '2026-11-01T06:30:00Z',
  open: false,
  durationMinutes: 30,
  reason: 'SETUP_CHANGEOVER',
  planned: true,
  productionImpact: 'REDUCED',
  lostProduction: 40,
  failureReport: null,
  workOrder: null,
})

beforeEach(() => {
  mockEquipmentPages()
  vi.spyOn(downtimeApi, 'list').mockResolvedValue(page([event(), ended]))
})

describe('the downtime list', () => {
  it('shows open and ended downtime with its reason, impact and links', async () => {
    await signIn(technician)
    renderRoutes(routes, '/downtime')

    const open = (await screen.findByText('Still down')).closest('tr')!
    expect(within(open).getByText('1 h 15 min so far')).toBeInTheDocument()
    expect(within(open).getByText('Breakdown')).toBeInTheDocument()
    expect(within(open).getByText('Production stopped')).toBeInTheDocument()
    expect(within(open).getByText('FR-000001')).toBeInTheDocument()
    expect(within(open).getByText('WO-000001')).toBeInTheDocument()

    const closed = screen.getByText('Setup or changeover').closest('tr')!
    expect(within(closed).getByText('· planned')).toBeInTheDocument()
    expect(within(closed).getByText('40 units lost')).toBeInTheDocument()
    expect(within(closed).getByText('30 min')).toBeInTheDocument()
  })

  it('offers no changes to people who may only read downtime', async () => {
    await signIn(technician)
    renderRoutes(routes, '/downtime')

    await screen.findByText('Still down')
    expect(screen.queryByRole('button', { name: /record downtime/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Close' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Split' })).not.toBeInTheDocument()
  })

  it('filters open events through the address', async () => {
    await signIn(technician)
    renderRoutes(routes, '/downtime?state=open')

    await waitFor(() =>
      expect(downtimeApi.list).toHaveBeenCalledWith(expect.objectContaining({ open: true })),
    )
  })
})

describe('closing and splitting downtime', () => {
  it('closes an open event with the version that was read', async () => {
    const close = vi
      .spyOn(downtimeApi, 'close')
      .mockResolvedValue(
        event({ open: false, endedAt: '2026-11-02T09:00:00Z', durationMinutes: 75 }),
      )
    await signIn(supervisor)
    renderRoutes(routes, '/downtime')

    await userEvent.click(await screen.findByRole('button', { name: /close/i }))
    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).getByText(/will be set to Running/)).toBeInTheDocument()
    await userEvent.click(within(dialog).getByText('Reduced output'))
    await userEvent.click(within(dialog).getByRole('button', { name: /close downtime/i }))

    await waitFor(() =>
      expect(close).toHaveBeenCalledWith(
        'dt-1',
        expect.objectContaining({ productionImpact: 'REDUCED', version: 3 }),
      ),
    )
    expect(close.mock.calls[0][1].endedAt).toMatch(/^\d{4}-\d{2}-\d{2}T/)
  })

  it('explains a stale version inside the dialog', async () => {
    vi.spyOn(downtimeApi, 'close').mockRejectedValue(apiProblem(409, 'STALE_VERSION', 'Changed'))
    await signIn(supervisor)
    renderRoutes(routes, '/downtime')

    await userEvent.click(await screen.findByRole('button', { name: /close/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByRole('button', { name: /close downtime/i }))

    expect(
      await within(dialog).findByText(/Someone else changed this downtime event/),
    ).toBeInTheDocument()
  })

  it('needs a split moment inside the period', async () => {
    const split = vi.spyOn(downtimeApi, 'split')
    await signIn(supervisor)
    renderRoutes(routes, '/downtime')

    const row = (await screen.findByText('Setup or changeover')).closest('tr')!
    await userEvent.click(within(row).getByRole('button', { name: 'Split' }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByRole('button', { name: /split/i }))

    expect(
      await within(dialog).findByText('Pick the moment the second part starts.'),
    ).toBeInTheDocument()
    expect(split).not.toHaveBeenCalled()
  })
})

describe('recording downtime', () => {
  it('needs the equipment and the reason', async () => {
    const record = vi.spyOn(downtimeApi, 'record')
    await signIn(supervisor)
    renderRoutes(routes, '/downtime')

    await userEvent.click(await screen.findByRole('button', { name: /record downtime/i }))
    const dialog = await screen.findByRole('dialog')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Record' }))
    expect(
      await within(dialog).findByText('Choose the equipment that was down.'),
    ).toBeInTheDocument()
    expect(within(dialog).getByText('Choose why the equipment was down.')).toBeInTheDocument()
    expect(record).not.toHaveBeenCalled()
  })
})

describe('formatDuration', () => {
  it('reads like a person would say it', () => {
    expect(formatDuration(45)).toBe('45 min')
    expect(formatDuration(60)).toBe('1 h')
    expect(formatDuration(125)).toBe('2 h 05 min')
    expect(formatDuration(1440 + 240)).toBe('1 d 4 h')
    expect(formatDuration(2880)).toBe('2 d')
  })
})
