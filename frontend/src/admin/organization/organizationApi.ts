import { apiClient } from '../../api/client'

export interface FactoryDetails {
  name: string
  address: string | null
  city: string | null
  country: string | null
  contactEmail: string | null
  contactPhone: string | null
}

export interface OrganizationProfile {
  /** The organization's id. */
  id: string
  details: FactoryDetails
  version: number
}

export const WEEKDAYS = [
  'monday',
  'tuesday',
  'wednesday',
  'thursday',
  'friday',
  'saturday',
  'sunday',
] as const

export type Weekday = (typeof WEEKDAYS)[number]

/** Every organization setting (FR-01). Money is in `currency`. */
export interface Settings {
  timeZone: string
  currency: string
  workingHours: Record<Weekday, number>
  priorityWeights: {
    criticality: number
    severity: number
    impact: number
    safety: number
    urgency: number
  }
  repeatFailureThreshold: number
  repeatFailureWindowDays: number
  defaultDowntimeCostPerHour: number
  laborRatePerHour: number
  pmLeadTimeDays: number
  pmGracePeriodDays: number
  recommendations: {
    pmOverdueDays: number
    comparisonWindowDays: number
    mtbfDeclinePercent: number
    mttrIncreasePercent: number
    minEventsPerWindow: number
    repeatedCorrectiveCount: number
    repeatedCorrectiveDays: number
    /** Empty turns the high-downtime-cost rule off. */
    monthlyDowntimeCostThreshold: number | null
  }
  meterBasedOperatingTime: boolean
}

export interface SettingsResponse {
  settings: Settings
  version: number
}

export const organizationApi = {
  async profile(): Promise<OrganizationProfile> {
    return (await apiClient.get<OrganizationProfile>('/organization')).data
  },

  async updateProfile(details: FactoryDetails, version: number): Promise<OrganizationProfile> {
    return (await apiClient.put<OrganizationProfile>('/organization', { details, version })).data
  },

  async settings(): Promise<SettingsResponse> {
    return (await apiClient.get<SettingsResponse>('/settings')).data
  },

  async updateSettings(settings: Settings, version: number): Promise<SettingsResponse> {
    return (await apiClient.put<SettingsResponse>('/settings', { settings, version })).data
  },
}
