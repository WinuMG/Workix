import { Permission } from '../../auth/permissions'

/** How the role editor groups the permission checklist. Permissions not listed here go under "Other". */
export const PERMISSION_GROUPS: { label: string; permissions: Permission[] }[] = [
  {
    label: 'Administration',
    permissions: [
      Permission.ORGANIZATION_READ,
      Permission.ORGANIZATION_MANAGE,
      Permission.USER_MANAGE,
      Permission.ROLE_MANAGE,
      Permission.AUDIT_READ,
    ],
  },
  {
    label: 'Equipment',
    permissions: [
      Permission.EQUIPMENT_READ,
      Permission.EQUIPMENT_MANAGE,
      Permission.METER_READING_RECORD,
      Permission.BREAKDOWN_REPORT,
    ],
  },
  {
    label: 'Maintenance and work orders',
    permissions: [
      Permission.MAINTENANCE_PLAN_MANAGE,
      Permission.WORK_ORDER_READ,
      Permission.WORK_ORDER_MANAGE,
      Permission.WORK_ORDER_EXECUTE,
      Permission.WORK_ORDER_CLOSE,
      Permission.PRIORITY_OVERRIDE,
    ],
  },
  {
    label: 'Failure analysis',
    permissions: [
      Permission.FAILURE_READ,
      Permission.FAILURE_INVESTIGATE,
      Permission.DOWNTIME_READ,
      Permission.DOWNTIME_MANAGE,
    ],
  },
  {
    label: 'Inventory and purchasing',
    permissions: [
      Permission.INVENTORY_READ,
      Permission.INVENTORY_MANAGE,
      Permission.PURCHASE_REQUEST_CREATE,
      Permission.PURCHASE_REQUEST_APPROVE,
    ],
  },
  {
    label: 'Insight',
    permissions: [
      Permission.RECOMMENDATION_READ,
      Permission.RECOMMENDATION_REVIEW,
      Permission.DASHBOARD_VIEW,
      Permission.REPORT_VIEW,
    ],
  },
]
