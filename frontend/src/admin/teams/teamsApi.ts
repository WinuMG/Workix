import { apiClient } from '../../api/client'
import type { PageParams, PageResponse } from '../../api/types'

/** A maintenance team (US-03.3). Deactivated instead of deleted. */
export interface Team {
  id: string
  name: string
  description: string | null
  active: boolean
  /** How many people are in the team now. */
  memberCount: number
  createdAt: string
  updatedAt: string
  version: number
}

export interface TeamFilter extends PageParams {
  q?: string
  active?: boolean
}

export interface TeamRequest {
  name: string
  description: string | null
}

export interface PersonReference {
  id: string
  fullName: string
  active: boolean
}

/** One period of an employee in a team; `leftAt` is empty while they are in it. */
export interface TeamMember {
  id: string
  employee: PersonReference
  joinedAt: string
  addedBy: PersonReference | null
  leftAt: string | null
  removedBy: PersonReference | null
}

export interface MemberFilter extends PageParams {
  /** `true` for who is in the team now, `false` for who left, empty for both. */
  current?: boolean
}

export const teamsApi = {
  async list(filter: TeamFilter): Promise<PageResponse<Team>> {
    return (await apiClient.get<PageResponse<Team>>('/teams', { params: filter })).data
  },

  async get(id: string): Promise<Team> {
    return (await apiClient.get<Team>(`/teams/${id}`)).data
  },

  async create(request: TeamRequest): Promise<Team> {
    return (await apiClient.post<Team>('/teams', request)).data
  },

  async update(id: string, request: TeamRequest & { version: number }): Promise<Team> {
    return (await apiClient.put<Team>(`/teams/${id}`, request)).data
  },

  async deactivate(id: string): Promise<Team> {
    return (await apiClient.post<Team>(`/teams/${id}/deactivate`)).data
  },

  async activate(id: string): Promise<Team> {
    return (await apiClient.post<Team>(`/teams/${id}/activate`)).data
  },

  async members(id: string, filter: MemberFilter): Promise<PageResponse<TeamMember>> {
    return (
      await apiClient.get<PageResponse<TeamMember>>(`/teams/${id}/members`, { params: filter })
    ).data
  },

  async addMember(id: string, userId: string): Promise<TeamMember> {
    return (await apiClient.post<TeamMember>(`/teams/${id}/members`, { userId })).data
  },

  /** Ends the membership; it stays in the history. */
  async removeMember(id: string, userId: string): Promise<TeamMember> {
    return (await apiClient.delete<TeamMember>(`/teams/${id}/members/${userId}`)).data
  },
}
