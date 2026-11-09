import { Button, Tooltip, type ButtonProps } from 'antd'
import type { Permission } from './permissions'
import { usePermission } from './useAuth'

export const NO_PERMISSION_MESSAGE = 'You do not have permission to do this.'

interface PermissionButtonProps extends ButtonProps {
  permission: Permission
  /**
   * What to do when the user lacks the permission:
   * - `disable` (default): show the button greyed out with an explanation on hover, so users know the
   *   action exists
   * - `hide`: do not show the button at all
   */
  whenDenied?: 'disable' | 'hide'
  deniedMessage?: string
}

/**
 * An Ant Design button that is disabled or hidden for users without the permission.
 *
 * ```tsx
 * <PermissionButton permission={Permission.WORK_ORDER_MANAGE} type="primary" onClick={openForm}>
 *   New work order
 * </PermissionButton>
 * ```
 */
export function PermissionButton({
  permission,
  whenDenied = 'disable',
  deniedMessage = NO_PERMISSION_MESSAGE,
  disabled,
  ...buttonProps
}: PermissionButtonProps) {
  const allowed = usePermission(permission)

  if (allowed) {
    return <Button disabled={disabled} {...buttonProps} />
  }
  if (whenDenied === 'hide') {
    return null
  }
  return (
    <Tooltip title={deniedMessage}>
      {/* Disabled buttons do not fire mouse events, so the wrapper carries the tooltip. */}
      <span style={{ display: 'inline-block', cursor: 'not-allowed' }}>
        <Button {...buttonProps} disabled aria-disabled />
      </span>
    </Tooltip>
  )
}
