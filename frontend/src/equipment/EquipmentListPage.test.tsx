import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { renderRoutes, signIn } from '../test/utils'
import { equipmentApi } from './equipmentApi'
import { equipment, mockEquipmentPages } from './testData'

beforeEach(async () => {
  await signIn([
    Permission.EQUIPMENT_READ,
    Permission.EQUIPMENT_MANAGE,
    Permission.ORGANIZATION_READ,
  ])
  mockEquipmentPages()
})

describe('equipment list', () => {
  it('shows each machine with its location, criticality and downtime cost', async () => {
    renderRoutes(routes, '/equipment')

    const row = (await screen.findByText('200 t hydraulic press')).closest('tr')!
    expect(within(row).getByText('PRS-01')).toBeInTheDocument()
    expect(within(row).getByText('Main plant / Press shop / Line 1')).toBeInTheDocument()
    expect(within(row).getByText('Critical')).toBeInTheDocument()
    expect(within(row).getByText('Running')).toBeInTheDocument()
    expect(within(row).getByText('$2,500.00')).toBeInTheDocument()
    expect(within(row).getByText('Department rate')).toBeInTheDocument()
  })

  it('counts the equipment by status and lists equipment in service first', async () => {
    renderRoutes(routes, '/equipment')

    const inService = await screen.findByRole('button', { name: /in service/i })
    await waitFor(() => expect(inService).toHaveTextContent('8'))
    expect(inService).toHaveTextContent('2 critical')
    expect(equipmentApi.list).toHaveBeenCalledWith(
      expect.objectContaining({ status: ['RUNNING', 'STOPPED', 'UNDER_MAINTENANCE'] }),
    )
  })

  it('filters by status from the tiles and searches', async () => {
    renderRoutes(routes, '/equipment')

    await userEvent.click(await screen.findByRole('button', { name: /^stopped/i }))
    await waitFor(() =>
      expect(equipmentApi.list).toHaveBeenLastCalledWith(
        expect.objectContaining({ status: ['STOPPED'] }),
      ),
    )

    await userEvent.type(screen.getByLabelText('Search equipment'), 'press{Enter}')
    await waitFor(() =>
      expect(equipmentApi.list).toHaveBeenLastCalledWith(
        expect.objectContaining({ q: 'press', status: ['STOPPED'], page: 0 }),
      ),
    )
  })

  it('opens a machine from its row', async () => {
    vi.spyOn(equipmentApi, 'get').mockResolvedValue(equipment())
    const { router } = renderRoutes(routes, '/equipment')

    await userEvent.click(await screen.findByText('Main plant / Press shop / Line 1'))

    expect(router.state.location.pathname).toBe('/equipment/eq-1')
  })

  it('hides registration from people who may only look', async () => {
    await signIn([Permission.EQUIPMENT_READ, Permission.ORGANIZATION_READ])
    renderRoutes(routes, '/equipment')

    expect(await screen.findByText('200 t hydraulic press')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /new equipment/i })).not.toBeInTheDocument()
  })

  it('invites the first registration when there is no equipment', async () => {
    vi.mocked(equipmentApi.summary).mockResolvedValue({
      total: 0,
      byStatus: { RUNNING: 0, STOPPED: 0, UNDER_MAINTENANCE: 0, RETIRED: 0 },
      criticalInService: 0,
    })
    renderRoutes(routes, '/equipment')

    expect(await screen.findByText(/no equipment yet/i)).toBeInTheDocument()
  })
})
