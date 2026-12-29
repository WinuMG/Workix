import { apiClient } from '../api/client'
import type { PageResponse } from '../api/types'

export type NotificationType =
  | 'BREAKDOWN_REPORTED'
  | 'CRITICAL_BREAKDOWN'
  | 'WORK_ORDER_ASSIGNED'
  | 'CRITICAL_WORK_ORDER'
  | 'PREVENTIVE_ORDER_CREATED'
  | 'MAINTENANCE_OVERDUE'
  | 'INVESTIGATION_ASSIGNED'
  | 'RECOMMENDATION_CREATED'
  | 'LOW_STOCK'
  | 'PURCHASE_REQUEST_SUBMITTED'
  | 'PURCHASE_REQUEST_DECIDED'
  | 'REPORT_EXPORT'

export type NotificationTarget =
  | 'WORK_ORDER'
  | 'FAILURE_REPORT'
  | 'INVESTIGATION'
  | 'RECOMMENDATION'
  | 'SPARE_PART'
  | 'PURCHASE_REQUEST'
  | 'REPORT_EXPORT'

export interface AppNotification {
  id: string
  type: NotificationType
  /** About a Critical item: sent even when the type is turned off. */
  critical: boolean
  title: string
  message: string
  /** The record it opens. */
  target: { type: NotificationTarget; id: string }
  createdAt: string
  /** Missing while unread. */
  readAt: string | null
}

export interface NotificationPreference {
  type: NotificationType
  inApp: boolean
  email: boolean
}

export const notificationsApi = {
  async list(size: number): Promise<PageResponse<AppNotification>> {
    return (
      await apiClient.get<PageResponse<AppNotification>>('/notifications', { params: { size } })
    ).data
  },

  async unreadCount(): Promise<number> {
    return (await apiClient.get<{ unread: number }>('/notifications/unread-count')).data.unread
  },

  async markRead(id: string): Promise<AppNotification> {
    return (await apiClient.post<AppNotification>(`/notifications/${id}/read`)).data
  },

  /** @param upTo creation time of the newest one the user saw; newer ones stay unread */
  async markAllRead(upTo: string): Promise<number> {
    return (await apiClient.post<{ unread: number }>('/notifications/read-all', { upTo })).data
      .unread
  },

  async preferences(): Promise<NotificationPreference[]> {
    return (
      await apiClient.get<{ preferences: NotificationPreference[] }>('/notifications/preferences')
    ).data.preferences
  },

  async savePreference(preference: NotificationPreference): Promise<NotificationPreference[]> {
    return (
      await apiClient.put<{ preferences: NotificationPreference[] }>('/notifications/preferences', {
        preferences: [preference],
      })
    ).data.preferences
  },
}

/** The page a notification opens. Emails link to the same pages (`NotificationSender.path` in the backend). */
export function targetPath(target: AppNotification['target']): string {
  switch (target.type) {
    case 'WORK_ORDER':
      return `/work-orders/${target.id}`
    case 'FAILURE_REPORT':
      return `/failures/${target.id}`
    case 'INVESTIGATION':
      return `/investigations/${target.id}`
    case 'RECOMMENDATION':
      return `/recommendations/${target.id}`
    case 'SPARE_PART':
      return `/inventory/parts/${target.id}`
    case 'PURCHASE_REQUEST':
      return `/purchase-requests/${target.id}`
    case 'REPORT_EXPORT':
      // The files have no page of their own: they are listed on the reports page.
      return '/reports'
  }
}
