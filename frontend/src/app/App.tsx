import { QueryClientProvider, type QueryClient } from '@tanstack/react-query'
import { App as AntApp, ConfigProvider } from 'antd'
import enGB from 'antd/locale/en_GB'
import { useEffect, useState, type ReactNode } from 'react'
import { createBrowserRouter, RouterProvider } from 'react-router'
import { session } from '../auth/session'
import { setNotificationApi } from './feedback'
import { createQueryClient } from './queryClient'
import { routes } from './routes'
import { workixTheme } from './theme'
import { useDateFieldEnter } from './useDateFieldEnter'

/** Hands the themed notification API to non-React code (see feedback.ts). */
function FeedbackBridge() {
  const { notification } = AntApp.useApp()
  useEffect(() => {
    setNotificationApi(notification)
    return () => setNotificationApi(null)
  }, [notification])
  return null
}

/** Theme, notifications and data fetching. Shared by the app and by component tests. */
export function AppProviders({
  queryClient,
  children,
}: {
  queryClient: QueryClient
  children: ReactNode
}) {
  useDateFieldEnter()
  return (
    <ConfigProvider theme={workixTheme} locale={enGB}>
      <AntApp>
        <FeedbackBridge />
        <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
      </AntApp>
    </ConfigProvider>
  )
}

export function App() {
  const [queryClient] = useState(createQueryClient)
  const [router] = useState(() => createBrowserRouter(routes))

  // Continue the session from the refresh cookie after a page load, if there is one.
  useEffect(() => {
    void session.restore()
  }, [])

  // Forget cached data from the previous user when the session ends.
  useEffect(
    () =>
      session.subscribe(() => {
        if (session.getState().status === 'anonymous') {
          queryClient.clear()
        }
      }),
    [queryClient],
  )

  return (
    <AppProviders queryClient={queryClient}>
      <RouterProvider router={router} />
    </AppProviders>
  )
}
