import { apiClient } from '../api/client'
import type { Permission } from './permissions'

export interface SessionUser {
  id: string
  organizationId: string
  email: string
  fullName: string
  roles: string[]
  permissions: Permission[]
}

/** Body of a successful login or refresh. The refresh token travels only in an HttpOnly cookie. */
export interface TokenResponse {
  accessToken: string
  tokenType: 'Bearer'
  /** Seconds until the access token expires. */
  expiresIn: number
  expiresAt: string
  user: SessionUser
}

export const authApi = {
  async login(email: string, password: string): Promise<TokenResponse> {
    const response = await apiClient.post<TokenResponse>(
      '/auth/login',
      { email, password },
      { skipAuth: true },
    )
    return response.data
  },

  async refresh(): Promise<TokenResponse> {
    const response = await apiClient.post<TokenResponse>('/auth/refresh', undefined, {
      skipAuth: true,
    })
    return response.data
  },

  async logout(): Promise<void> {
    await apiClient.post('/auth/logout', undefined, { skipAuth: true })
  },
}
