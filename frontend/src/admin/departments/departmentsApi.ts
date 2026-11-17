import { apiClient } from '../../api/client'
import type { PageParams, PageResponse } from '../../api/types'

export interface Department {
  id: string
  name: string
  code: string | null
  description: string | null
  /** Used for equipment without its own rate; empty means the organization default. */
  downtimeCostPerHour: number | null
  active: boolean
  createdAt: string
  updatedAt: string
  version: number
}

export interface DepartmentFilter extends PageParams {
  q?: string
  active?: boolean
}

export interface DepartmentRequest {
  name: string
  code: string | null
  description: string | null
  downtimeCostPerHour: number | null
}

export const departmentsApi = {
  async list(filter: DepartmentFilter): Promise<PageResponse<Department>> {
    return (await apiClient.get<PageResponse<Department>>('/departments', { params: filter })).data
  },

  async create(request: DepartmentRequest): Promise<Department> {
    return (await apiClient.post<Department>('/departments', request)).data
  },

  async update(id: string, request: DepartmentRequest & { version: number }): Promise<Department> {
    return (await apiClient.put<Department>(`/departments/${id}`, request)).data
  },

  async deactivate(id: string): Promise<Department> {
    return (await apiClient.post<Department>(`/departments/${id}/deactivate`)).data
  },

  async activate(id: string): Promise<Department> {
    return (await apiClient.post<Department>(`/departments/${id}/activate`)).data
  },
}
