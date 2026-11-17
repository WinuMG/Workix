import { apiClient } from '../../api/client'

export type LocationType = 'SITE' | 'AREA' | 'PRODUCTION_LINE'

export const LOCATION_TYPE_LABELS: Record<LocationType, string> = {
  SITE: 'Site',
  AREA: 'Area',
  PRODUCTION_LINE: 'Production line',
}

/** What can be added inside a location of each type (site > area > production line). */
export const CHILD_TYPE: Record<LocationType, LocationType | null> = {
  SITE: 'AREA',
  AREA: 'PRODUCTION_LINE',
  PRODUCTION_LINE: null,
}

export interface LocationNode {
  id: string
  type: LocationType
  name: string
  description: string | null
  active: boolean
  version: number
  children: LocationNode[]
}

export interface Location {
  id: string
  type: LocationType
  parentId: string | null
  name: string
  description: string | null
  /** For example "Main plant / Packaging / Line 2". */
  path: string
  active: boolean
  version: number
}

export interface CreateLocationRequest {
  type: LocationType
  parentId: string | null
  name: string
  description: string | null
}

export const locationsApi = {
  async tree(): Promise<LocationNode[]> {
    return (await apiClient.get<LocationNode[]>('/locations/tree')).data
  },

  async create(request: CreateLocationRequest): Promise<Location> {
    return (await apiClient.post<Location>('/locations', request)).data
  },

  async update(
    id: string,
    request: { name: string; description: string | null; version: number },
  ): Promise<Location> {
    return (await apiClient.put<Location>(`/locations/${id}`, request)).data
  },

  async deactivate(id: string): Promise<Location> {
    return (await apiClient.post<Location>(`/locations/${id}/deactivate`)).data
  },

  async activate(id: string): Promise<Location> {
    return (await apiClient.post<Location>(`/locations/${id}/activate`)).data
  },
}
