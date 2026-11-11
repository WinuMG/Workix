# Access matrix

Roles come from section 5.1 and access from section 5.2 of the specification (confirmed with the team). Roles are bundles of permissions. The code only checks **permissions** (`@RequiresPermission` in the backend, `<Can>` / `<PermissionButton>` in the frontend), never role names, so changing what a role may do only needs a database change.

## Roles

| Role (code) | Responsibilities (specification 5.1) |
| --- | --- |
| System Administrator (`SYSTEM_ADMIN`) | Manages the organization's settings, users, roles and access. |
| Factory Manager (`FACTORY_MANAGER`) | Monitors factory operations, equipment performance and maintenance costs. Approves purchase requests. |
| Maintenance Manager (`MAINTENANCE_MANAGER`) | Manages schedules, work orders, technicians, priorities, investigations and recommendations. |
| Maintenance Technician (`MAINTENANCE_TECHNICIAN`) | Performs assigned maintenance and records work, parts used and meter readings. |
| Inventory Manager (`INVENTORY_MANAGER`) | Manages spare parts, stock, suppliers and purchase requests. |
| Production Supervisor (`PRODUCTION_SUPERVISOR`) | Reports breakdowns and production interruptions and records meter readings. |

## Specification 5.2 and the permissions behind it

● full access, ○ read only or limited as noted, – no access.

| Capability (5.2) | Adm | FM | MM | Tech | Inv | PS | Permissions |
| --- | :-: | :-: | :-: | :-: | :-: | :-: | --- |
| Manage organization settings and users | ● | – | – | – | – | – | `ORGANIZATION_MANAGE`, `USER_MANAGE`, `ROLE_MANAGE` |
| Register and edit equipment | ● | ○ | ● | ○ | – | ○ | ● `EQUIPMENT_MANAGE` + `EQUIPMENT_READ`; ○ `EQUIPMENT_READ` |
| Report a breakdown | – | ● | ● | ● | – | ● | `BREAKDOWN_REPORT` |
| Record meter readings | – | – | ● | ● | – | ● | `METER_READING_RECORD` |
| Create and assign work orders | – | – | ● | – | – | – | `WORK_ORDER_MANAGE` |
| Execute work orders (start, hold, complete) | – | – | ● | ● own | – | – | `WORK_ORDER_EXECUTE` |
| Verify and close work orders | – | – | ● | – | – | – | `WORK_ORDER_CLOSE` |
| Run failure investigations and CAPA | – | ○ | ● | ○ assigned | – | – | ● `FAILURE_INVESTIGATE` + `FAILURE_READ`; ○ `FAILURE_READ` |
| Override priority | – | – | ● | – | – | – | `PRIORITY_OVERRIDE` |
| Manage spare parts and stock | – | ○ | ○ | ○ | ● | – | ● `INVENTORY_MANAGE` + `INVENTORY_READ`; ○ `INVENTORY_READ` |
| Create purchase requests | – | – | ● | – | ● | – | `PURCHASE_REQUEST_CREATE` |
| Approve purchase requests | – | ● | – | – | – | – | `PURCHASE_REQUEST_APPROVE` |
| Review recommendations | – | ● | ● | – | ○ stock | – | ● `RECOMMENDATION_REVIEW` + `RECOMMENDATION_READ`; ○ `RECOMMENDATION_READ` |
| Dashboards and reports | ○ | ● | ● | ○ | ○ | ○ | ● `DASHBOARD_VIEW` + `REPORT_VIEW`; ○ `DASHBOARD_VIEW` |
| View audit logs | ● | ● | – | – | – | – | `AUDIT_READ` |

Adm = System Administrator, FM = Factory Manager, MM = Maintenance Manager, Tech = Maintenance Technician, Inv = Inventory Manager, PS = Production Supervisor.

### Added from section 5.1 (not rows in 5.2)

| Permission | Granted to | Why |
| --- | --- | --- |
| `ROLE_MANAGE` | Adm | 5.1: the administrator manages "roles and access". |
| `MAINTENANCE_PLAN_MANAGE` | MM | 5.1: the maintenance manager manages schedules. |
| `WORK_ORDER_READ` | MM, Tech | Needed to see the work orders they create, assign or execute. |

### Limits the feature modules must enforce

A permission opens a feature for a role. Where 5.2 limits a role to some records, the owning module must also check the record:

- **Execute work orders, Tech "own":** a technician may only start, hold or complete work orders assigned to them.
- **Failure investigations, Tech "assigned":** a technician only sees and contributes to investigations they are assigned to.
- **Review recommendations, Inv "stock":** the inventory manager only sees stock-related recommendations.
- **Dashboards ○:** each role's dashboard only shows its own area; full reports need `REPORT_VIEW`.

A user with several roles gets all of their permissions.

## Changing the matrix

Keep these in step; `AccessMatrixIT` fails if they disagree:

1. A Flyway migration that changes `role_permission`. Once `V3__identity_seed_permissions_and_roles.sql` is merged, never edit it; add a new migration.
2. `backend/src/test/resources/access-matrix.csv`
3. This page.
4. For a **new permission**, also `com.workix.identity.Permission` and `frontend/src/auth/permissions.ts`.
