import { apiClient } from '../api/client'
import type { FactoryDetails } from '../admin/organization/organizationApi'

export interface RegisterOrganizationRequest {
  organization: FactoryDetails
  timeZone: string
  currency: string
  administrator: { fullName: string; email: string; password: string }
}

export interface Registration {
  organizationId: string
  name: string
  administratorId: string
}

export const registrationApi = {
  /** Public: works without logging in. The administrator then logs in with the same email and password. */
  async register(request: RegisterOrganizationRequest): Promise<Registration> {
    return (
      await apiClient.post<Registration>('/organizations', request, {
        skipAuth: true,
      })
    ).data
  },
}
