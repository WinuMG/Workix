import { useCallback, useSyncExternalStore } from 'react'
import type { Permission } from './permissions'
import { session } from './session'

/** The current session: status, user, and login/logout actions. Re-renders when the session changes. */
export function useAuth() {
  const state = useSyncExternalStore(session.subscribe, session.getState)
  return {
    ...state,
    login: session.login,
    logout: session.logout,
  }
}

/** A function that tells whether the logged-in user has a permission. */
export function usePermissionCheck(): (permission: Permission) => boolean {
  const { user } = useAuth()
  return useCallback(
    (permission: Permission) => user?.permissions.includes(permission) ?? false,
    [user],
  )
}

/** True when the logged-in user has the permission. */
export function usePermission(permission: Permission): boolean {
  return usePermissionCheck()(permission)
}

/** True when the logged-in user has at least one of the permissions. */
export function useAnyPermission(permissions: readonly Permission[]): boolean {
  const has = usePermissionCheck()
  return permissions.some(has)
}
