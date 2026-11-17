import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../../app/routes'
import { Permission } from '../../auth/permissions'
import { apiProblem, renderRoutes, signIn } from '../../test/utils'
import { organizationApi, type Settings } from './organizationApi'

const settings: Settings = {
  timeZone: 'Asia/Colombo',
  currency: 'LKR',
  workingHours: {
    monday: 24,
    tuesday: 24,
    wednesday: 24,
    thursday: 24,
    friday: 24,
    saturday: 24,
    sunday: 24,
  },
  priorityWeights: { criticality: 0.2, severity: 0.25, impact: 0.2, safety: 0.25, urgency: 0.1 },
  repeatFailureThreshold: 3,
  repeatFailureWindowDays: 30,
  defaultDowntimeCostPerHour: 0,
  laborRatePerHour: 0,
  pmLeadTimeDays: 7,
  pmGracePeriodDays: 0,
  recommendations: {
    pmOverdueDays: 3,
    comparisonWindowDays: 90,
    mtbfDeclinePercent: 20,
    mttrIncreasePercent: 20,
    minEventsPerWindow: 3,
    repeatedCorrectiveCount: 3,
    repeatedCorrectiveDays: 60,
    monthlyDowntimeCostThreshold: null,
  },
  meterBasedOperatingTime: false,
}

beforeEach(async () => {
  await signIn([Permission.ORGANIZATION_MANAGE])
  vi.spyOn(organizationApi, 'profile').mockResolvedValue({
    id: 'org-1',
    details: {
      name: 'Lanka Textiles',
      address: null,
      city: 'Colombo',
      country: null,
      contactEmail: null,
      contactPhone: null,
    },
    version: 1,
  })
  vi.spyOn(organizationApi, 'settings').mockResolvedValue({ settings, version: 5 })
})

async function openSettings() {
  renderRoutes(routes, '/admin/organization')
  await userEvent.click(await screen.findByRole('tab', { name: 'Settings' }))
  return screen.findByLabelText('Safety risk (R)')
}

describe('organization page', () => {
  it('saves the factory details with the version it read', async () => {
    const update = vi.spyOn(organizationApi, 'updateProfile').mockResolvedValue({
      id: 'org-1',
      details: {
        name: 'Lanka Textiles Ltd',
        address: null,
        city: 'Colombo',
        country: null,
        contactEmail: null,
        contactPhone: null,
      },
      version: 2,
    })
    renderRoutes(routes, '/admin/organization')

    const name = await screen.findByLabelText('Organization name')
    expect(name).toHaveValue('Lanka Textiles')
    await userEvent.clear(name)
    await userEvent.type(name, 'Lanka Textiles Ltd')
    await userEvent.click(screen.getByRole('button', { name: 'Save factory details' }))

    await waitFor(() =>
      expect(update).toHaveBeenCalledWith(
        expect.objectContaining({ name: 'Lanka Textiles Ltd', city: 'Colombo' }),
        1,
      ),
    )
  })

  it('shows the priority weight total while editing', async () => {
    const safety = await openSettings()
    expect(screen.getByRole('status')).toHaveTextContent('Total: 1.00')

    await userEvent.clear(safety)
    await userEvent.type(safety, '0.3')

    await waitFor(() => expect(screen.getByRole('status')).toHaveTextContent('Total: 1.05'))
    expect(screen.getByRole('status')).toHaveTextContent('(must be 1.00)')
  })

  it('saves every setting with the version it read', async () => {
    const update = vi
      .spyOn(organizationApi, 'updateSettings')
      .mockResolvedValue({ settings, version: 6 })
    const safety = await openSettings()
    const urgency = screen.getByLabelText('Maintenance urgency (U)')
    await userEvent.clear(safety)
    await userEvent.type(safety, '0.3')
    await userEvent.clear(urgency)
    await userEvent.type(urgency, '0.05')
    await userEvent.click(screen.getByRole('button', { name: 'Save settings' }))

    await waitFor(() =>
      expect(update).toHaveBeenCalledWith(
        {
          ...settings,
          priorityWeights: { ...settings.priorityWeights, safety: 0.3, urgency: 0.05 },
        },
        5,
      ),
    )
  })

  it("shows the server's explanation when a rule is broken", async () => {
    vi.spyOn(organizationApi, 'updateSettings').mockRejectedValue(
      apiProblem(
        422,
        'PRIORITY_WEIGHTS_MUST_TOTAL_ONE',
        'The priority weights must add up to exactly 1.00 (they add up to 1.05).',
      ),
    )
    await openSettings()
    await userEvent.click(screen.getByRole('button', { name: 'Save settings' }))

    expect(
      await screen.findByText(
        'The priority weights must add up to exactly 1.00 (they add up to 1.05).',
      ),
    ).toBeInTheDocument()
  })

  it('puts validation errors next to their fields', async () => {
    vi.spyOn(organizationApi, 'updateSettings').mockRejectedValue(
      apiProblem(400, 'VALIDATION_FAILED', 'Request validation failed.', [
        { field: 'settings.repeatFailureThreshold', message: 'must be less than or equal to 10' },
      ]),
    )
    await openSettings()
    await userEvent.click(screen.getByRole('button', { name: 'Save settings' }))

    expect(await screen.findByText('Must be less than or equal to 10')).toBeInTheDocument()
  })
})
