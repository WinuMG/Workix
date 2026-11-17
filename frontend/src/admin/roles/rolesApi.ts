import { apiClient } from '../../api/client'
import type { PageResponse } from '../../api/types'
import type { Permission } from '../../auth/permissions'

export interface Role {
  id: string
  /** Fixed when the role is created; access tokens carry it. */
  code: string
  name: string
  description: string
  /** One of the six standard roles: can be edited, not deleted. */
  standard: boolean
  permissions: Permission[]
  userCount: number
  createdAt: string
  updatedAt: string
  version: number
}

export interface PermissionInfo {
  code: Permission
  description: string
}

export interface RoleRequest {
  name: string
  description: string
  permissions: Permission[]
}

/** Organizations have few roles; one page of the maximum size holds them all. */
const ALL_ROLES = { size: 100, sort: 'name,asc' }

export const rolesApi = {
  async list(): Promise<Role[]> {
    return (await apiClient.get<PageResponse<Role>>('/roles', { params: ALL_ROLES })).data.content
  },

  async permissions(): Promise<PermissionInfo[]> {
    return (await apiClient.get<PermissionInfo[]>('/permissions')).data
  },

  async create(request: RoleRequest): Promise<Role> {
    return (await apiClient.post<Role>('/roles', request)).data
  },

  async update(id: string, request: RoleRequest & { version: number }): Promise<Role> {
    return (await apiClient.put<Role>(`/roles/${id}`, request)).data
  },

  async remove(id: string): Promise<void> {
    await apiClient.delete(`/roles/${id}`)
  },
}
