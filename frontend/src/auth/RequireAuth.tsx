import { Flex, Spin } from 'antd'
import type { ReactNode } from 'react'
import { Navigate, useLocation } from 'react-router'
import { ForbiddenPage } from '../pages/ForbiddenPage'
import type { Permission } from './permissions'
import { useAuth, usePermission } from './useAuth'

/** Where the login page sends the user back to after logging in. */
export interface LoginLocationState {
  from?: string
}

/**
 * Renders its children only for logged-in users. While the session is being restored after a page load it
 * shows a spinner; users who are not logged in are sent to the login page.
 */
export function RequireAuth({ children }: { children: ReactNode }) {
  const { status } = useAuth()
  const location = useLocation()

  if (status === 'loading') {
    return (
      <Flex align="center" justify="center" style={{ minHeight: '100vh' }}>
        <Spin size="large" description="Loading Workix" />
      </Flex>
    )
  }
  if (status === 'anonymous') {
    const state: LoginLocationState = { from: location.pathname + location.search + location.hash }
    return <Navigate to="/login" replace state={state} />
  }
  return children
}

/** Shows a 403 page instead of its children when the user lacks the permission. */
export function RequirePermission({
  permission,
  children,
}: {
  permission: Permission
  children: ReactNode
}) {
  return usePermission(permission) ? children : <ForbiddenPage />
}
