import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AxiosError, AxiosHeaders, type AxiosResponse } from 'axios'
import { describe, expect, it, vi } from 'vitest'
import { authApi } from '../auth/authApi'
import { Permission } from '../auth/permissions'
import { session } from '../auth/session'
import { renderRoutes, signIn, testUser, tokenResponse } from '../test/utils'
import { routes } from './routes'

function problem(status: number, code: string, detail: string): AxiosError {
  const config = { headers: new AxiosHeaders() }
  const response = { status, data: { code, detail }, statusText: '', headers: {}, config }
  return new AxiosError('failed', 'ERR_BAD_RESPONSE', config, null, response as AxiosResponse)
}

async function noSession() {
  vi.spyOn(authApi, 'refresh').mockRejectedValue(problem(401, 'INVALID_REFRESH_TOKEN', ''))
  await session.restore()
}

describe('routing and login', () => {
  it('shows a spinner while the session is being restored', () => {
    renderRoutes(routes, '/')

    expect(screen.getByText('Loading Workix')).toBeInTheDocument()
  })

  it('sends users who are not logged in to the login page', async () => {
    await noSession()

    const { router } = renderRoutes(routes, '/equipment')

    expect(await screen.findByRole('heading', { name: 'Log in to Workix' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/login')
  })

  it('logs in and returns to the page the user wanted', async () => {
    await noSession()
    vi.spyOn(authApi, 'login').mockResolvedValue(
      tokenResponse(testUser({ permissions: [Permission.EQUIPMENT_READ] })),
    )
    const { router } = renderRoutes(routes, '/equipment')

    await userEvent.type(await screen.findByLabelText('Email'), 'tech@example.com')
    await userEvent.type(screen.getByLabelText('Password'), 'secret')
    await userEvent.click(screen.getByRole('button', { name: /log in/i }))

    await waitFor(() => expect(router.state.location.pathname).toBe('/equipment'))
    expect(await screen.findByRole('heading', { name: 'Equipment' })).toBeInTheDocument()
    expect(authApi.login).toHaveBeenCalledWith('tech@example.com', 'secret')
  })

  it('shows the backend message when login fails', async () => {
    await noSession()
    vi.spyOn(authApi, 'login').mockRejectedValue(
      problem(
        429,
        'TOO_MANY_LOGIN_ATTEMPTS',
        'Too many failed login attempts. Try again in 15 minutes.',
      ),
    )
    renderRoutes(routes, '/login')

    await userEvent.type(await screen.findByLabelText('Email'), 'tech@example.com')
    await userEvent.type(screen.getByLabelText('Password'), 'wrong')
    await userEvent.click(screen.getByRole('button', { name: /log in/i }))

    expect(
      await screen.findByText('Too many failed login attempts. Try again in 15 minutes.'),
    ).toBeInTheDocument()
  })

  it('checks the form before calling the server', async () => {
    await noSession()
    const login = vi.spyOn(authApi, 'login')
    renderRoutes(routes, '/login')

    await userEvent.click(await screen.findByRole('button', { name: /log in/i }))

    expect(await screen.findByText('Enter your email address.')).toBeInTheDocument()
    expect(login).not.toHaveBeenCalled()
  })

  it('tells the user when their session has ended', async () => {
    await signIn([Permission.EQUIPMENT_READ])
    vi.spyOn(authApi, 'refresh').mockRejectedValue(problem(401, 'REFRESH_TOKEN_REUSED', ''))
    const { router } = renderRoutes(routes, '/equipment')

    await session.refresh()

    expect(
      await screen.findByText('Your session has ended. Please log in again.'),
    ).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/login')
  })

  it('does not redirect to other sites after login', async () => {
    await noSession()
    vi.spyOn(authApi, 'login').mockResolvedValue(tokenResponse())
    const { router } = renderRoutes(routes, '/login')
    await router.navigate('/login', { state: { from: '//evil.example.com' } })

    await userEvent.type(await screen.findByLabelText('Email'), 'tech@example.com')
    await userEvent.type(screen.getByLabelText('Password'), 'secret')
    await userEvent.click(screen.getByRole('button', { name: /log in/i }))

    await waitFor(() => expect(router.state.location.pathname).toBe('/'))
  })
})

describe('layout and permissions', () => {
  it('shows only the menu items the user may open', async () => {
    await signIn([Permission.WORK_ORDER_READ, Permission.INVENTORY_READ])

    renderRoutes(routes, '/')

    await userEvent.click(await screen.findByRole('button', { name: 'Open menu' }))
    const menu = await screen.findByRole('menu')
    expect(within(menu).getByText('Work orders')).toBeInTheDocument()
    expect(within(menu).getByText('Inventory')).toBeInTheDocument()
    expect(within(menu).queryByText('Equipment')).not.toBeInTheDocument()
    expect(within(menu).queryByText('Users')).not.toBeInTheDocument()
  })

  it('shows a 403 page when the user opens a page without permission', async () => {
    await signIn([Permission.WORK_ORDER_READ])

    renderRoutes(routes, '/admin/users')

    expect(await screen.findByText('No access')).toBeInTheDocument()
  })

  it('shows a 404 page for unknown addresses', async () => {
    await signIn([])

    renderRoutes(routes, '/does-not-exist')

    expect(await screen.findByText('Page not found')).toBeInTheDocument()
  })

  it('logs out from the user menu', async () => {
    await signIn([], { fullName: 'Tess Technician' })
    const logout = vi.spyOn(authApi, 'logout').mockResolvedValue()
    const { router } = renderRoutes(routes, '/')

    await userEvent.click(await screen.findByRole('button', { name: /^User menu/ }))
    await userEvent.click(await screen.findByText('Log out'))

    expect(logout).toHaveBeenCalledOnce()
    await waitFor(() => expect(router.state.location.pathname).toBe('/login'))
  })
})
