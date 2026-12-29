import type { ReactNode } from 'react'
import { Navigate, type RouteObject } from 'react-router'
import { AuditLogPage } from '../audit/AuditLogPage'
import { DepartmentsPage } from '../admin/departments/DepartmentsPage'
import { LocationsPage } from '../admin/locations/LocationsPage'
import { OrganizationPage } from '../admin/organization/OrganizationPage'
import { RoleDetailPage } from '../admin/roles/RoleDetailPage'
import { RolesPage } from '../admin/roles/RolesPage'
import { EmployeesPage } from '../admin/teams/EmployeesPage'
import { TeamDetailPage } from '../admin/teams/TeamDetailPage'
import { TeamsPage } from '../admin/teams/TeamsPage'
import { UsersPage } from '../admin/users/UsersPage'
import { DowntimeAnalyticsPage } from '../analytics/DowntimeAnalyticsPage'
import { ReportsPage } from '../reports/ReportsPage'
import { Permission } from '../auth/permissions'
import { EquipmentCategoriesPage } from '../equipment/EquipmentCategoriesPage'
import { EquipmentDetailPage } from '../equipment/EquipmentDetailPage'
import { EquipmentFormPage } from '../equipment/EquipmentFormPage'
import { EquipmentListPage } from '../equipment/EquipmentListPage'
import { RequireAuth, RequirePermission } from '../auth/RequireAuth'
import { HelpPage } from '../help/HelpPage'
import { LazyGuidePage } from '../help/LazyGuidePage'
import { AppLayout } from '../layout/AppLayout'
import { ManagementDashboardPage } from '../management/ManagementDashboardPage'
import { DashboardPage } from '../pages/DashboardPage'
import { MaintenanceScheduleDetailPage } from '../maintenance/MaintenanceScheduleDetailPage'
import { MaintenanceScheduleFormPage } from '../maintenance/MaintenanceScheduleFormPage'
import { MaintenanceSchedulesPage } from '../maintenance/MaintenanceSchedulesPage'
import { NotificationPreferencesPage } from '../notifications/NotificationPreferencesPage'
import { LoginPage } from '../pages/LoginPage'
import { NotFoundPage } from '../pages/NotFoundPage'
import { RouteErrorPage } from '../pages/RouteErrorPage'
import { RegisterPage } from '../registration/RegisterPage'
import { DowntimeListPage } from '../downtime/DowntimeListPage'
import { FailureDetailPage } from '../failures/FailureDetailPage'
import { FailureListPage } from '../failures/FailureListPage'
import { InvestigationDetailPage } from '../investigations/InvestigationDetailPage'
import { InvestigationListPage } from '../investigations/InvestigationListPage'
import { ReportBreakdownPage } from '../failures/ReportBreakdownPage'
import { PartDetailPage } from '../inventory/PartDetailPage'
import { PartsListPage } from '../inventory/PartsListPage'
import { PurchaseRequestDetailPage } from '../purchasing/PurchaseRequestDetailPage'
import { PurchaseRequestFormPage } from '../purchasing/PurchaseRequestFormPage'
import { PurchaseRequestListPage } from '../purchasing/PurchaseRequestListPage'
import { SuppliersPage } from '../purchasing/SuppliersPage'
import { RecommendationDetailPage } from '../recommendations/RecommendationDetailPage'
import { RecommendationListPage } from '../recommendations/RecommendationListPage'
import { MyWorkOrdersPage } from '../workorders/MyWorkOrdersPage'
import { WorkOrderCompletePage } from '../workorders/WorkOrderCompletePage'
import { WorkOrderDetailPage } from '../workorders/WorkOrderDetailPage'
import { WorkOrderFormPage } from '../workorders/WorkOrderFormPage'
import { WorkOrderListPage } from '../workorders/WorkOrderListPage'

function page(path: string, permission: Permission, element: ReactNode): RouteObject {
  return { path, element: <RequirePermission permission={permission}>{element}</RequirePermission> }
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
          page('management', Permission.REPORT_VIEW, <ManagementDashboardPage />),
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
          page('equipment/categories', Permission.EQUIPMENT_READ, <EquipmentCategoriesPage />),
          page('equipment/:id', Permission.EQUIPMENT_READ, <EquipmentDetailPage />),
          page('equipment/:id/edit', Permission.EQUIPMENT_MANAGE, <EquipmentFormPage />),
          page(
            'maintenance-plans',
            Permission.MAINTENANCE_PLAN_MANAGE,
            <MaintenanceSchedulesPage />,
          ),
          page(
            'maintenance-plans/new',
            Permission.MAINTENANCE_PLAN_MANAGE,
            <MaintenanceScheduleFormPage />,
          ),
          page(
            'maintenance-plans/:id',
            Permission.MAINTENANCE_PLAN_MANAGE,
            <MaintenanceScheduleDetailPage />,
          ),
          page(
            'maintenance-plans/:id/edit',
            Permission.MAINTENANCE_PLAN_MANAGE,
            <MaintenanceScheduleFormPage />,
          ),
          page('failures', Permission.FAILURE_READ, <FailureListPage />),
          page('failures/:id', Permission.FAILURE_READ, <FailureDetailPage />),
          page('investigations', Permission.FAILURE_READ, <InvestigationListPage />),
          page('investigations/:id', Permission.FAILURE_READ, <InvestigationDetailPage />),
          page('recommendations', Permission.RECOMMENDATION_READ, <RecommendationListPage />),
          page('recommendations/:id', Permission.RECOMMENDATION_READ, <RecommendationDetailPage />),
          page('downtime', Permission.DOWNTIME_READ, <DowntimeListPage />),
          page('inventory', Permission.INVENTORY_READ, <PartsListPage />),
          page('inventory/parts/:id', Permission.INVENTORY_READ, <PartDetailPage />),
          page('suppliers', Permission.INVENTORY_READ, <SuppliersPage />),
          page('purchase-requests', Permission.INVENTORY_READ, <PurchaseRequestListPage />),
          page(
            'purchase-requests/new',
            Permission.PURCHASE_REQUEST_CREATE,
            <PurchaseRequestFormPage />,
          ),
          page('purchase-requests/:id', Permission.INVENTORY_READ, <PurchaseRequestDetailPage />),
          page(
            'purchase-requests/:id/edit',
            Permission.PURCHASE_REQUEST_CREATE,
            <PurchaseRequestFormPage />,
          ),
          // Downtime is the first report; the others get a path of their own next to it.
          { path: 'analytics', element: <Navigate to="/analytics/downtime" replace /> },
          page('analytics/downtime', Permission.REPORT_VIEW, <DowntimeAnalyticsPage />),
          page('reports', Permission.REPORT_VIEW, <ReportsPage />),
          page('admin/users', Permission.USER_MANAGE, <UsersPage />),
          page('admin/roles', Permission.ROLE_MANAGE, <RolesPage />),
          page('admin/roles/:id', Permission.ROLE_MANAGE, <RoleDetailPage />),
          page('admin/departments', Permission.ORGANIZATION_MANAGE, <DepartmentsPage />),
          page('admin/employees', Permission.ORGANIZATION_MANAGE, <EmployeesPage />),
          page('admin/teams', Permission.ORGANIZATION_MANAGE, <TeamsPage />),
          page('admin/teams/:id', Permission.ORGANIZATION_MANAGE, <TeamDetailPage />),
          page('admin/locations', Permission.ORGANIZATION_MANAGE, <LocationsPage />),
          page('admin/organization', Permission.ORGANIZATION_MANAGE, <OrganizationPage />),
          page('admin/audit-log', Permission.AUDIT_READ, <AuditLogPage />),
          // Everybody has notifications and may need help, so these need no permission.
          { path: 'notifications/preferences', element: <NotificationPreferencesPage /> },
          { path: 'help', element: <HelpPage /> },
          { path: 'help/:slug', element: <LazyGuidePage /> },
          { path: '*', element: <NotFoundPage /> },
        ],
      },
    ],
  },
]
