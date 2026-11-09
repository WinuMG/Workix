import type { ReactNode } from 'react'
import type { Permission } from './permissions'
import { usePermission } from './useAuth'

interface CanProps {
  permission: Permission
  children: ReactNode
  /** Shown instead when the user lacks the permission (default: nothing). */
  fallback?: ReactNode
}

/**
 * Shows its children only to users with the permission.
 *
 * ```tsx
 * <Can permission={Permission.EQUIPMENT_MANAGE}>
 *   <EditEquipmentForm />
 * </Can>
 * ```
 */
export function Can({ permission, children, fallback = null }: CanProps) {
  return usePermission(permission) ? children : fallback
}
