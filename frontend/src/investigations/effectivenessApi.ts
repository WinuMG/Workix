import { apiClient } from '../api/client'
import type { Investigation } from './investigationsApi'

/** One completion of the investigation that was checked. */
export interface EffectivenessCheck {
  outcome: 'EFFECTIVE' | 'RECURRED'
  completedAt: string
  checkedAt: string
  /** The similar failure that reopened the investigation. */
  failure: Investigation['reports'][number] | null
}

/** Whether a completed investigation solved the problem (US-10.6). */
export interface Effectiveness {
  state: 'NOT_COMPLETED' | 'WATCHING' | 'PASSED'
  /** The first day it is checked; empty while the investigation is not complete. */
  checkFrom: string | null
  /** The last day on which a similar failure counts. */
  checkUntil: string | null
  /** Latest first. */
  checks: EffectivenessCheck[]
}

export const effectivenessApi = {
  async get(investigationId: string): Promise<Effectiveness> {
    return (await apiClient.get<Effectiveness>(`/investigations/${investigationId}/effectiveness`))
      .data
  },
}
