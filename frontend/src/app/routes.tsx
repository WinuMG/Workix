import type { RouteObject } from 'react-router'
import { Permission } from '../auth/permissions'
import { RequireAuth, RequirePermission } from '../auth/RequireAuth'
import { AppLayout } from '../layout/AppLayout'
import { DashboardPage } from '../pages/DashboardPage'
import { LoginPage } from '../pages/LoginPage'
import { NotFoundPage } from '../pages/NotFoundPage'
import { PlaceholderPage } from '../pages/PlaceholderPage'
import { RouteErrorPage } from '../pages/RouteErrorPage'

function placeholder(path: string, title: string, permission: Permission): RouteObject {
  return {
    path,
    element: (
      <RequirePermission permission={permission}>
        <PlaceholderPage title={title} />
      </RequirePermission>
    ),
  }
}

export const routes: RouteObject[] = [
  { path: '/login', element: <LoginPage />, errorElement: <RouteErrorPage /> },
  {
    path: '/',
    element: (
      <RequireAuth>
        <AppLayout />
      </RequireAuth>
    ),
    errorElement: <RouteErrorPage />,
    children: [
      {
        errorElement: <RouteErrorPage />,
        children: [
          { index: true, element: <DashboardPage /> },
          placeholder('work-orders', 'Work orders', Permission.WORK_ORDER_READ),
          placeholder('equipment', 'Equipment', Permission.EQUIPMENT_READ),
          placeholder('maintenance-plans', 'Maintenance plans', Permission.MAINTENANCE_PLAN_MANAGE),
          placeholder('failures', 'Failures', Permission.FAILURE_READ),
          placeholder('inventory', 'Inventory', Permission.INVENTORY_READ),
          placeholder('analytics', 'Reports', Permission.REPORT_VIEW),
          placeholder('admin/users', 'Users', Permission.USER_MANAGE),
          placeholder('admin/roles', 'Roles', Permission.ROLE_MANAGE),
          { path: '*', element: <NotFoundPage /> },
        ],
      },
    ],
  },
]
