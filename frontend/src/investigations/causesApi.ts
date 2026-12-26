import { apiClient } from '../api/client'
import type { PageResponse } from '../api/types'
import type { Tone } from '../admin/ui/tones'
import type { PersonReference } from '../workorders/workOrdersApi'
import type { RootCauseCategory } from './investigationsApi'

/** `POSSIBLE` until someone checked it. */
export type CauseStatus = 'POSSIBLE' | 'CONFIRMED' | 'RULED_OUT'

export const CAUSE_STATUS: Record<CauseStatus, { label: string; tone: Tone }> = {
  POSSIBLE: { label: 'Possible', tone: 'warning' },
  CONFIRMED: { label: 'Confirmed', tone: 'critical' },
  RULED_OUT: { label: 'Ruled out', tone: 'neutral' },
}

/** A possible cause on the fishbone diagram of an investigation (US-10.5). */
export interface Cause {
  id: string
  investigationId: string
  heading: RootCauseCategory
  description: string
  status: CauseStatus
  /** What the check showed. */
  reviewNote: string | null
  reviewedBy: PersonReference | null
  reviewedAt: string | null
  createdBy: PersonReference
  createdAt: string
  version: number
}

export const causesApi = {
  /** Every cause of an investigation, oldest first; the backend keeps it to one page (100). */
  async list(investigationId: string): Promise<Cause[]> {
    return (
      await apiClient.get<PageResponse<Cause>>('/investigation-causes', {
        params: { investigationId, size: 100 },
      })
    ).data.content
  },

  async add(request: {
    investigationId: string
    heading: RootCauseCategory
    description: string
  }): Promise<Cause> {
    return (await apiClient.post<Cause>('/investigation-causes', request)).data
  },

  async update(
    id: string,
    request: { heading: RootCauseCategory; description: string; version: number },
  ): Promise<Cause> {
    return (await apiClient.put<Cause>(`/investigation-causes/${id}`, request)).data
  },

  async review(
    id: string,
    request: { status: CauseStatus; note: string | null; version: number },
  ): Promise<Cause> {
    return (await apiClient.post<Cause>(`/investigation-causes/${id}/review`, request)).data
  },
}
