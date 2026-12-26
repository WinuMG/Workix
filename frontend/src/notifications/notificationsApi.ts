import { apiClient } from '../api/client'
import type { PageResponse } from '../api/types'

export type NotificationType =
  | 'BREAKDOWN_REPORTED'
  | 'WORK_ORDER_ASSIGNED'
  | 'CRITICAL_WORK_ORDER'
  | 'MAINTENANCE_OVERDUE'
  | 'LOW_STOCK'
  | 'REPORT_EXPORT'

export type NotificationTarget = 'WORK_ORDER' | 'SPARE_PART' | 'REPORT_EXPORT'

export const TYPE: Record<NotificationType, { label: string; hint: string }> = {
  BREAKDOWN_REPORTED: { label: 'Breakdowns', hint: 'Someone reported a breakdown' },
  WORK_ORDER_ASSIGNED: { label: 'My assignments', hint: 'A work order was assigned to you' },
  CRITICAL_WORK_ORDER: {
    label: 'Critical work orders',
    hint: 'A work order got Critical priority',
  },
  MAINTENANCE_OVERDUE: {
    label: 'Overdue maintenance',
    hint: 'Preventive maintenance was not done in time',
  },
  LOW_STOCK: { label: 'Low stock', hint: 'A part fell to its minimum stock' },
  REPORT_EXPORT: { label: 'Report files', hint: 'A report you asked for is ready' },
}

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

/** The page a notification opens. */
export function targetPath(target: AppNotification['target']): string {
  switch (target.type) {
    case 'WORK_ORDER':
      return `/work-orders/${target.id}`
    case 'SPARE_PART':
      return `/inventory/parts/${target.id}`
    case 'REPORT_EXPORT':
      // The files have no page of their own: they are listed on the reports page.
      return '/reports'
  }
}
