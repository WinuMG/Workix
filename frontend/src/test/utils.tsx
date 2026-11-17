import { render } from '@testing-library/react'
import { AxiosError, AxiosHeaders, type AxiosResponse } from 'axios'
import type { ReactNode } from 'react'
import { createMemoryRouter, RouterProvider, type RouteObject } from 'react-router'
import { vi } from 'vitest'
import { AppProviders } from '../app/App'
import { createQueryClient } from '../app/queryClient'
import { authApi, type SessionUser, type TokenResponse } from '../auth/authApi'
import type { Permission } from '../auth/permissions'
import { session } from '../auth/session'

export function testUser(overrides: Partial<SessionUser> = {}): SessionUser {
  return {
    id: '0195f3a0-0000-7000-8000-00000000000a',
    organizationId: '0195f3a0-0000-7000-8000-000000000001',
    email: 'tech@example.com',
    fullName: 'Tess Technician',
    roles: ['MAINTENANCE_TECHNICIAN'],
    permissions: [],
    ...overrides,
  }
}

export function tokenResponse(
  user: SessionUser = testUser(),
  accessToken = 'access-1',
): TokenResponse {
  return {
    accessToken,
    tokenType: 'Bearer',
    expiresIn: 900,
    expiresAt: new Date(Date.now() + 900_000).toISOString(),
    user,
  }
}

/** Puts the app in a logged-in state with the given permissions (no HTTP calls). */
export async function signIn(permissions: Permission[] = [], user: Partial<SessionUser> = {}) {
  vi.spyOn(authApi, 'login').mockResolvedValueOnce(
    tokenResponse(testUser({ permissions, ...user })),
  )
  await session.login('tech@example.com', 'secret')
}

/** A failed API call as axios reports it, with a Problem Details body. */
export function apiProblem(
  status: number,
  code: string,
  detail: string,
  errors: { field: string | null; message: string }[] = [],
): AxiosError {
  const config = { headers: new AxiosHeaders() }
  const response = { status, data: { code, detail, errors }, statusText: '', headers: {}, config }
  return new AxiosError('failed', 'ERR_BAD_RESPONSE', config, null, response as AxiosResponse)
}

/** One page holding all of `content`. */
export function page<T>(content: T[]) {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: 1 }
}

export function renderWithProviders(ui: ReactNode) {
  return render(<AppProviders queryClient={createQueryClient()}>{ui}</AppProviders>)
}

export function renderRoutes(routes: RouteObject[], initialEntry: string) {
  const router = createMemoryRouter(routes, { initialEntries: [initialEntry] })
  const result = render(
    <AppProviders queryClient={createQueryClient()}>
      <RouterProvider router={router} />
    </AppProviders>,
  )
  return { ...result, router }
}
