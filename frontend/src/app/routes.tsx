import type { ReactNode } from 'react'
import { Navigate, type RouteObject } from 'react-router'
import { DepartmentsPage } from '../admin/departments/DepartmentsPage'
import { LocationsPage } from '../admin/locations/LocationsPage'
import { OrganizationPage } from '../admin/organization/OrganizationPage'
import { RolesPage } from '../admin/roles/RolesPage'
import { UsersPage } from '../admin/users/UsersPage'
import { DowntimeAnalyticsPage } from '../analytics/DowntimeAnalyticsPage'
import { Permission } from '../auth/permissions'
import { EquipmentDetailPage } from '../equipment/EquipmentDetailPage'
import { EquipmentFormPage } from '../equipment/EquipmentFormPage'
import { EquipmentListPage } from '../equipment/EquipmentListPage'
import { RequireAuth, RequirePermission } from '../auth/RequireAuth'
import { AppLayout } from '../layout/AppLayout'
import { DashboardPage } from '../pages/DashboardPage'
import { LoginPage } from '../pages/LoginPage'
import { NotFoundPage } from '../pages/NotFoundPage'
import { PlaceholderPage } from '../pages/PlaceholderPage'
import { RouteErrorPage } from '../pages/RouteErrorPage'
import { RegisterPage } from '../registration/RegisterPage'
import { DowntimeListPage } from '../downtime/DowntimeListPage'
import { ReportBreakdownPage } from '../failures/ReportBreakdownPage'
import { PartDetailPage } from '../inventory/PartDetailPage'
import { PartsListPage } from '../inventory/PartsListPage'
import { MyWorkOrdersPage } from '../workorders/MyWorkOrdersPage'
import { WorkOrderCompletePage } from '../workorders/WorkOrderCompletePage'
import { WorkOrderDetailPage } from '../workorders/WorkOrderDetailPage'
import { WorkOrderFormPage } from '../workorders/WorkOrderFormPage'
import { WorkOrderListPage } from '../workorders/WorkOrderListPage'

function page(path: string, permission: Permission, element: ReactNode): RouteObject {
  return { path, element: <RequirePermission permission={permission}>{element}</RequirePermission> }
}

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
  { path: '/register', element: <RegisterPage />, errorElement: <RouteErrorPage /> },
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
          page('work-orders', Permission.WORK_ORDER_READ, <WorkOrderListPage />),
          page('work-orders/new', Permission.WORK_ORDER_MANAGE, <WorkOrderFormPage />),
          page('work-orders/:id', Permission.WORK_ORDER_READ, <WorkOrderDetailPage />),
          page('work-orders/:id/edit', Permission.WORK_ORDER_MANAGE, <WorkOrderFormPage />),
          page(
            'work-orders/:id/complete',
            Permission.WORK_ORDER_EXECUTE,
            <WorkOrderCompletePage />,
          ),
          page('my-work-orders', Permission.WORK_ORDER_EXECUTE, <MyWorkOrdersPage />),
          page('breakdowns/new', Permission.BREAKDOWN_REPORT, <ReportBreakdownPage />),
          page('equipment', Permission.EQUIPMENT_READ, <EquipmentListPage />),
          page('equipment/new', Permission.EQUIPMENT_MANAGE, <EquipmentFormPage />),
          page('equipment/:id', Permission.EQUIPMENT_READ, <EquipmentDetailPage />),
          page('equipment/:id/edit', Permission.EQUIPMENT_MANAGE, <EquipmentFormPage />),
          placeholder('maintenance-plans', 'Maintenance plans', Permission.MAINTENANCE_PLAN_MANAGE),
          placeholder('failures', 'Failures', Permission.FAILURE_READ),
          page('downtime', Permission.DOWNTIME_READ, <DowntimeListPage />),
          page('inventory', Permission.INVENTORY_READ, <PartsListPage />),
          page('inventory/parts/:id', Permission.INVENTORY_READ, <PartDetailPage />),
          // Downtime is the first report; the others get a path of their own next to it.
          { path: 'analytics', element: <Navigate to="/analytics/downtime" replace /> },
          page('analytics/downtime', Permission.REPORT_VIEW, <DowntimeAnalyticsPage />),
          page('admin/users', Permission.USER_MANAGE, <UsersPage />),
          page('admin/roles', Permission.ROLE_MANAGE, <RolesPage />),
          page('admin/departments', Permission.ORGANIZATION_MANAGE, <DepartmentsPage />),
          page('admin/locations', Permission.ORGANIZATION_MANAGE, <LocationsPage />),
          page('admin/organization', Permission.ORGANIZATION_MANAGE, <OrganizationPage />),
          { path: '*', element: <NotFoundPage /> },
        ],
      },
    ],
  },
]
