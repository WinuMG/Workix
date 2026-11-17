import { apiClient } from '../../api/client'
import type { PageParams, PageResponse } from '../../api/types'

export interface RoleReference {
  id: string
  code: string
  name: string
}

export interface User {
  id: string
  email: string
  fullName: string
  active: boolean
  /** Locked for a while after too many failed logins. */
  locked: boolean
  roles: RoleReference[]
  lastLoginAt: string | null
  createdAt: string
  updatedAt: string
  version: number
}

export interface UserFilter extends PageParams {
  q?: string
  active?: boolean
  roleId?: string
}

export interface CreateUserRequest {
  email: string
  fullName: string
  password: string
  roleIds: string[]
}

export interface UpdateUserRequest {
  email: string
  fullName: string
  roleIds: string[]
  version: number
}

export const usersApi = {
  async list(filter: UserFilter): Promise<PageResponse<User>> {
    return (await apiClient.get<PageResponse<User>>('/users', { params: filter })).data
  },

  async create(request: CreateUserRequest): Promise<User> {
    return (await apiClient.post<User>('/users', request)).data
  },

  async update(id: string, request: UpdateUserRequest): Promise<User> {
    return (await apiClient.put<User>(`/users/${id}`, request)).data
  },

  /** Ends every session of the user and blocks their login. */
  async deactivate(id: string): Promise<User> {
    return (await apiClient.post<User>(`/users/${id}/deactivate`)).data
  },

  async activate(id: string): Promise<User> {
    return (await apiClient.post<User>(`/users/${id}/activate`)).data
  },
}
