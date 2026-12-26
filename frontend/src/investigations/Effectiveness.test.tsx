import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { apiProblem, renderRoutes, signIn } from '../test/utils'
import { effectivenessApi } from './effectivenessApi'
import { effectiveness, investigation, mockInvestigationPages } from './testData'

beforeEach(async () => {
  mockInvestigationPages()
  await signIn([Permission.FAILURE_READ])
})

describe('the effectiveness check of an investigation', () => {
  it('explains what happens after completion while the investigation is open', async () => {
    renderRoutes(routes, '/investigations/inv-1')

    expect(await screen.findByText(/it is watched for 90 days/)).toBeInTheDocument()
    expect(effectivenessApi.get).toHaveBeenCalledWith('inv-1')
  })

  it('says until when a completed investigation is watched', async () => {
    vi.mocked(effectivenessApi.get).mockResolvedValue(
      effectiveness({ state: 'WATCHING', checkFrom: '2026-12-02', checkUntil: '2027-01-31' }),
    )
    renderRoutes(routes, '/investigations/inv-1')

    expect(await screen.findByText('Being watched')).toBeInTheDocument()
    expect(screen.getByText(/2026.*2027.*reopens this investigation/)).toBeInTheDocument()
  })

  it('says when no similar failure happened', async () => {
    vi.mocked(effectivenessApi.get).mockResolvedValue(
      effectiveness({
        state: 'PASSED',
        checkFrom: '2026-12-02',
        checkUntil: '2027-01-31',
        checks: [
          {
            outcome: 'EFFECTIVE',
            completedAt: '2026-11-02T08:00:00Z',
            checkedAt: '2027-02-01T00:20:00Z',
            failure: null,
          },
        ],
      }),
    )
    renderRoutes(routes, '/investigations/inv-1')

    expect(await screen.findByText('It worked')).toBeInTheDocument()
    expect(screen.getByText('No similar failure')).toBeInTheDocument()
  })

  it('links the failure that reopened the investigation', async () => {
    vi.mocked(effectivenessApi.get).mockResolvedValue(
      effectiveness({
        checks: [
          {
            outcome: 'RECURRED',
            completedAt: '2026-11-02T08:00:00Z',
            checkedAt: '2026-12-02T00:20:00Z',
            failure: { ...investigation().reports[0], id: 'fr-2', numberLabel: 'FR-000002' },
          },
        ],
      }),
    )
    const { router } = renderRoutes(routes, '/investigations/inv-1')

    expect(await screen.findByText(/It happened again/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('link', { name: /FR-000002/ }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/failures/fr-2'))
  })

  it('keeps the rest of the page when the check cannot be loaded', async () => {
    vi.mocked(effectivenessApi.get).mockRejectedValue(apiProblem(500, 'INTERNAL_ERROR', 'Broken'))
    renderRoutes(routes, '/investigations/inv-1')

    expect(await screen.findByText('The check could not be loaded')).toBeInTheDocument()
    expect(screen.getByText('No lubrication plan')).toBeInTheDocument()
  })
})
