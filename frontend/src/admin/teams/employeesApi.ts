import { apiClient } from '../../api/client'
import type { PageParams, PageResponse } from '../../api/types'
import type { PersonReference } from './teamsApi'

export interface NamedReference {
  id: string
  name: string
}

/** A user of the organization with the department and maintenance teams they belong to (US-03.3). */
export interface Employee {
  id: string
  fullName: string
  email: string
  active: boolean
  department: NamedReference | null
  teams: NamedReference[]
}

export interface EmployeeFilter extends PageParams {
  q?: string
  active?: boolean
  departmentId?: string
  teamId?: string
}

/** One period of an employee in a department or team; `leftAt` is empty while they are in it. */
export interface Assignment {
  id: string
  kind: 'DEPARTMENT' | 'TEAM'
  target: NamedReference
  joinedAt: string
  addedBy: PersonReference | null
  leftAt: string | null
  removedBy: PersonReference | null
}

export const employeesApi = {
  async list(filter: EmployeeFilter): Promise<PageResponse<Employee>> {
    return (await apiClient.get<PageResponse<Employee>>('/employees', { params: filter })).data
  },

  /** Current ones first, then the latest. */
  async assignments(id: string): Promise<Assignment[]> {
    return (await apiClient.get<Assignment[]>(`/employees/${id}/assignments`)).data
  },

  /** `null` takes the employee out of their department. */
  async assignDepartment(id: string, departmentId: string | null): Promise<Employee> {
    return (await apiClient.put<Employee>(`/employees/${id}/department`, { departmentId })).data
  },
}
