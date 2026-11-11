import type { NotificationInstance } from 'antd/es/notification/interface'
import { toApiError } from '../api/errors'

/*
 * Lets non-React code (the query client) show Ant Design notifications. <FeedbackBridge /> registers the
 * themed notification API from <App> when the app starts.
 */
let notificationApi: NotificationInstance | null = null

export function setNotificationApi(api: NotificationInstance | null): void {
  notificationApi = api
}

/** Shows an error from an API call (or anything else) as a notification in the top-right corner. */
export function showError(error: unknown, title = 'Something went wrong'): void {
  const apiError = toApiError(error)
  if (notificationApi) {
    notificationApi.error({ title, description: apiError.message, key: apiError.code })
  } else {
    console.error(title, apiError)
  }
}
