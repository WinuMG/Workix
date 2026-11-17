import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { authApi } from '../auth/authApi'
import { session } from '../auth/session'
import { apiProblem, renderRoutes, testUser, tokenResponse } from '../test/utils'
import { registrationApi } from './registrationApi'

async function noSession() {
  vi.spyOn(authApi, 'refresh').mockRejectedValue(apiProblem(401, 'INVALID_REFRESH_TOKEN', ''))
  await session.restore()
}

async function fillIn() {
  await userEvent.type(await screen.findByLabelText('Organization name'), 'Lanka Textiles')
  await userEvent.type(screen.getByLabelText('Your full name'), 'Nimal Perera')
  await userEvent.type(screen.getByLabelText('Your email'), 'nimal@example.com')
  await userEvent.type(screen.getByLabelText('Password'), 'Factory-Admin-2026')
  await userEvent.type(screen.getByLabelText('Repeat password'), 'Factory-Admin-2026')
}

describe('organization registration', () => {
  it('is linked from the login page', async () => {
    await noSession()
    const { router } = renderRoutes(routes, '/login')

    await userEvent.click(await screen.findByRole('link', { name: 'Register your organization' }))

    await waitFor(() => expect(router.state.location.pathname).toBe('/register'))
  })

  it('registers the organization and logs the administrator in', async () => {
    await noSession()
    const register = vi.spyOn(registrationApi, 'register').mockResolvedValue({
      organizationId: 'org-1',
      name: 'Lanka Textiles',
      administratorId: 'user-1',
    })
    vi.spyOn(authApi, 'login').mockResolvedValue(tokenResponse(testUser({ fullName: 'Nimal' })))
    const { router } = renderRoutes(routes, '/register')

    await fillIn()
    await userEvent.click(screen.getByRole('button', { name: 'Register and log in' }))

    await waitFor(() => expect(router.state.location.pathname).toBe('/'))
    expect(register).toHaveBeenCalledWith({
      organization: expect.objectContaining({ name: 'Lanka Textiles' }),
      timeZone: expect.any(String),
      currency: 'USD',
      administrator: {
        fullName: 'Nimal Perera',
        email: 'nimal@example.com',
        password: 'Factory-Admin-2026',
      },
    })
    expect(authApi.login).toHaveBeenCalledWith('nimal@example.com', 'Factory-Admin-2026')
  })

  it('checks that both passwords match', async () => {
    await noSession()
    const register = vi.spyOn(registrationApi, 'register')
    renderRoutes(routes, '/register')

    await userEvent.type(await screen.findByLabelText('Password'), 'Factory-Admin-2026')
    await userEvent.type(screen.getByLabelText('Repeat password'), 'Something-Else-2026')
    await userEvent.click(screen.getByRole('button', { name: 'Register and log in' }))

    expect(await screen.findByText('The passwords do not match.')).toBeInTheDocument()
    expect(register).not.toHaveBeenCalled()
  })

  it('shows an email that is already used next to the email field', async () => {
    await noSession()
    vi.spyOn(registrationApi, 'register').mockRejectedValue(
      apiProblem(409, 'EMAIL_ALREADY_IN_USE', 'A user with this email address already exists.'),
    )
    renderRoutes(routes, '/register')

    await fillIn()
    await userEvent.click(screen.getByRole('button', { name: 'Register and log in' }))

    expect(
      await screen.findByText('A user with this email address already exists.'),
    ).toBeInTheDocument()
  })
})
