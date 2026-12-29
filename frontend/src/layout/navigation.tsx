import {
  AuditOutlined,
  AlertOutlined,
  ApartmentOutlined,
  AppstoreOutlined,
  BarChartOutlined,
  BulbOutlined,
  CalendarOutlined,
  CarryOutOutlined,
  DashboardOutlined,
  DownloadOutlined,
  FieldTimeOutlined,
  FundProjectionScreenOutlined,
  FileSearchOutlined,
  EnvironmentOutlined,
  IdcardOutlined,
  InboxOutlined,
  SafetyOutlined,
  SettingOutlined,
  ShopOutlined,
  ShoppingCartOutlined,
  TeamOutlined,
  UsergroupAddOutlined,
  ToolOutlined,
  WarningOutlined,
} from '@ant-design/icons'
import type { ReactNode } from 'react'
import { Permission } from '../auth/permissions'

export interface NavItem {
  path: string
  label: string
  icon: ReactNode
  /** Hidden from users without this permission. No permission: visible to every logged-in user. */
  permission?: Permission
}

export interface NavGroup {
  label: string
  items: NavItem[]
}

/** The side menu. Pages of later sprints are placeholders until their module is built. */
export const NAVIGATION: NavGroup[] = [
  {
    label: 'Operations',
    items: [
      { path: '/', label: 'Dashboard', icon: <DashboardOutlined /> },
      {
        path: '/management',
        label: 'Management',
        icon: <FundProjectionScreenOutlined />,
        permission: Permission.REPORT_VIEW,
      },
      {
        path: '/breakdowns/new',
        label: 'Report breakdown',
        icon: <WarningOutlined />,
        permission: Permission.BREAKDOWN_REPORT,
      },
      {
        path: '/my-work-orders',
        label: 'My work orders',
        icon: <CarryOutOutlined />,
        permission: Permission.WORK_ORDER_EXECUTE,
      },
      {
        path: '/work-orders',
        label: 'Work orders',
        icon: <ToolOutlined />,
        permission: Permission.WORK_ORDER_READ,
      },
      {
        path: '/equipment',
        label: 'Equipment',
        icon: <AppstoreOutlined />,
        permission: Permission.EQUIPMENT_READ,
      },
      {
        path: '/maintenance-plans',
        label: 'Maintenance plans',
        icon: <CalendarOutlined />,
        permission: Permission.MAINTENANCE_PLAN_MANAGE,
      },
      {
        path: '/failures',
        label: 'Failures',
        icon: <AlertOutlined />,
        permission: Permission.FAILURE_READ,
      },
      {
        path: '/investigations',
        label: 'Investigations',
        icon: <FileSearchOutlined />,
        permission: Permission.FAILURE_READ,
      },
      {
        path: '/recommendations',
        label: 'Recommendations',
        icon: <BulbOutlined />,
        permission: Permission.RECOMMENDATION_READ,
      },
      {
        path: '/downtime',
        label: 'Downtime',
        icon: <FieldTimeOutlined />,
        permission: Permission.DOWNTIME_READ,
      },
      {
        path: '/inventory',
        label: 'Inventory',
        icon: <InboxOutlined />,
        permission: Permission.INVENTORY_READ,
      },
      {
        path: '/purchase-requests',
        label: 'Purchase requests',
        icon: <ShoppingCartOutlined />,
        permission: Permission.INVENTORY_READ,
      },
      {
        path: '/suppliers',
        label: 'Suppliers',
        icon: <ShopOutlined />,
        permission: Permission.INVENTORY_READ,
      },
      {
        path: '/analytics',
        label: 'Reports',
        icon: <BarChartOutlined />,
        permission: Permission.REPORT_VIEW,
      },
      {
        path: '/reports',
        label: 'Export reports',
        icon: <DownloadOutlined />,
        permission: Permission.REPORT_VIEW,
      },
    ],
  },
  {
    label: 'Administration',
    items: [
      {
        path: '/admin/users',
        label: 'Users',
        icon: <TeamOutlined />,
        permission: Permission.USER_MANAGE,
      },
      {
        path: '/admin/roles',
        label: 'Roles',
        icon: <SafetyOutlined />,
        permission: Permission.ROLE_MANAGE,
      },
      {
        path: '/admin/departments',
        label: 'Departments',
        icon: <ApartmentOutlined />,
        permission: Permission.ORGANIZATION_MANAGE,
      },
      {
        path: '/admin/employees',
        label: 'Employees',
        icon: <IdcardOutlined />,
        permission: Permission.ORGANIZATION_MANAGE,
      },
      {
        path: '/admin/teams',
        label: 'Maintenance teams',
        icon: <UsergroupAddOutlined />,
        permission: Permission.ORGANIZATION_MANAGE,
      },
      {
        path: '/admin/locations',
        label: 'Locations',
        icon: <EnvironmentOutlined />,
        permission: Permission.ORGANIZATION_MANAGE,
      },
      {
        path: '/admin/organization',
        label: 'Organization',
        icon: <SettingOutlined />,
        permission: Permission.ORGANIZATION_MANAGE,
      },
      {
        path: '/admin/audit-log',
        label: 'Audit log',
        icon: <AuditOutlined />,
        permission: Permission.AUDIT_READ,
      },
    ],
  },
]

/** The menu as a given user sees it: items they may not open are removed, then empty groups. */
export function visibleNavigation(
  navigation: NavGroup[],
  hasPermission: (permission: Permission) => boolean,
): NavGroup[] {
  return navigation
    .map((group) => ({
      ...group,
      items: group.items.filter((item) => !item.permission || hasPermission(item.permission)),
    }))
    .filter((group) => group.items.length > 0)
}

/** The menu key to highlight for a URL: the longest menu path that the URL starts with. */
export function selectedNavKey(navigation: NavGroup[], pathname: string): string | undefined {
  return navigation
    .flatMap((group) => group.items.map((item) => item.path))
    .filter((path) => pathname === path || (path !== '/' && pathname.startsWith(path + '/')))
    .sort((a, b) => b.length - a.length)[0]
}
