import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../../app/routes'
import { Permission } from '../../auth/permissions'
import { apiProblem, renderRoutes, signIn } from '../../test/utils'
import { locationsApi, type Location, type LocationNode } from './locationsApi'

const line: LocationNode = {
  id: 'line-1',
  type: 'PRODUCTION_LINE',
  name: 'Line 2',
  description: null,
  active: true,
  version: 0,
  children: [],
}
const area: LocationNode = {
  ...line,
  id: 'area-1',
  type: 'AREA',
  name: 'Packaging',
  children: [line],
}
const site: LocationNode = {
  ...line,
  id: 'site-1',
  type: 'SITE',
  name: 'Main plant',
  children: [area],
}

const saved: Location = {
  id: 'new',
  type: 'AREA',
  parentId: 'site-1',
  name: 'Assembly',
  description: null,
  path: 'Main plant / Assembly',
  active: true,
  version: 0,
}

beforeEach(async () => {
  await signIn([Permission.ORGANIZATION_MANAGE])
  vi.spyOn(locationsApi, 'tree').mockResolvedValue([site])
})

describe('locations page', () => {
  it('shows the whole hierarchy expanded', async () => {
    renderRoutes(routes, '/admin/locations')

    expect(await screen.findByText('Main plant')).toBeInTheDocument()
    expect(screen.getByText('Packaging')).toBeInTheDocument()
    expect(screen.getByText('Line 2')).toBeInTheDocument()
    expect(screen.getByText('Production line')).toBeInTheDocument()
  })

  it('narrows the list to one kind of location from the tiles', async () => {
    renderRoutes(routes, '/admin/locations')
    expect(await screen.findByText('Main plant')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: /^areas/i }))

    expect(screen.getByText('Packaging')).toBeInTheDocument()
    expect(screen.queryByText('Line 2')).not.toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: /all locations/i }))
    expect(screen.getByText('Line 2')).toBeInTheDocument()
  })

  it('offers only the next level down', async () => {
    renderRoutes(routes, '/admin/locations')

    const siteRow = (await screen.findByText('Main plant')).closest('tr')!
    expect(within(siteRow).getByRole('button', { name: /add area/i })).toBeInTheDocument()
    const areaRow = screen.getByText('Packaging').closest('tr')!
    expect(
      within(areaRow).getByRole('button', { name: /add production line/i }),
    ).toBeInTheDocument()
    const lineRow = screen.getByText('Line 2').closest('tr')!
    expect(within(lineRow).queryByRole('button', { name: /add/i })).not.toBeInTheDocument()
  })

  it('adds an area to a site', async () => {
    const create = vi.spyOn(locationsApi, 'create').mockResolvedValue(saved)
    renderRoutes(routes, '/admin/locations')

    const siteRow = (await screen.findByText('Main plant')).closest('tr')!
    await userEvent.click(within(siteRow).getByRole('button', { name: /add area/i }))
    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).getByText('New area in Main plant')).toBeInTheDocument()
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Assembly')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))

    await waitFor(() =>
      expect(create).toHaveBeenCalledWith({
        type: 'AREA',
        parentId: 'site-1',
        name: 'Assembly',
        description: null,
      }),
    )
  })

  it('explains why a location with active children cannot be deactivated', async () => {
    vi.spyOn(locationsApi, 'deactivate').mockRejectedValue(
      apiProblem(
        422,
        'LOCATION_HAS_ACTIVE_CHILDREN',
        "Deactivate the locations inside 'Main plant' first.",
      ),
    )
    renderRoutes(routes, '/admin/locations')

    const siteRow = (await screen.findByText('Main plant')).closest('tr')!
    await userEvent.click(within(siteRow).getByRole('button', { name: 'Deactivate' }))
    const confirm = await screen.findByText('Deactivate Main plant?')
    await userEvent.click(
      within(confirm.closest('.ant-popover') as HTMLElement).getByRole('button', {
        name: 'Deactivate',
      }),
    )

    expect(
      await screen.findByText("Deactivate the locations inside 'Main plant' first."),
    ).toBeInTheDocument()
  })

  it('invites the user to add the first site', async () => {
    vi.mocked(locationsApi.tree).mockResolvedValue([])
    renderRoutes(routes, '/admin/locations')

    expect(await screen.findByText('No locations yet. Start by adding a site.')).toBeInTheDocument()
  })
})
