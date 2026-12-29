# Access matrix

Roles come from section 5.1 and access from section 5.2 of the specification (confirmed with the team). Roles are bundles of permissions. The code only checks **permissions** (`@RequiresPermission` in the backend, `<Can>` / `<PermissionButton>` in the frontend), never role names, so changing what a role may do only needs a database change.

## Roles belong to each organization

The matrix below is the **template**: the six standard roles in `standard_role` / `standard_role_permission`. When an organization registers, it gets its own copy in `role` / `role_permission` (US-03.4). From then on its administrators (`ROLE_MANAGE`) can:

- change the name and permissions of any of its roles, including the standard ones;
- create their own roles; the role code is derived from the name (`Shift Lead (Night)` becomes `SHIFT_LEAD_NIGHT`) and never changes;
- delete roles they created, once no user (active or not) holds them. Standard roles cannot be deleted.

No change may leave the organization without an active user who has `USER_MANAGE` and one who has `ROLE_MANAGE` (422 `LAST_ADMINISTRATOR`). Users get changed permissions at their next token refresh, because the access token carries them.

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
| Manage organization settings and users | ● | – | – | – | – | – | `ORGANIZATION_MANAGE`, `USER_MANAGE`, `ROLE_MANAGE` (everyone has `ORGANIZATION_READ`, see below) |
| Register and edit equipment | ● | ○ | ● | ○ | – | ○ | ● `EQUIPMENT_MANAGE` + `EQUIPMENT_READ`; ○ `EQUIPMENT_READ` |
| Report a breakdown | – | ● | ● | ● | – | ● | `BREAKDOWN_REPORT` |
| Record meter readings | – | – | ● | ● | – | ● | `METER_READING_RECORD` |
| Create and assign work orders | – | – | ● | – | – | – | `WORK_ORDER_MANAGE` |
| Execute work orders (start, hold, complete) | – | – | ● | ● own | – | – | `WORK_ORDER_EXECUTE` |
| Verify and close work orders | – | – | ● | – | – | – | `WORK_ORDER_CLOSE` |
| Run failure investigations and CAPA | – | ○ | ● | ○ assigned | – | – | ● `FAILURE_INVESTIGATE` + `FAILURE_READ`; ○ `FAILURE_READ` |
| Override priority | – | – | ● | – | – | – | `PRIORITY_OVERRIDE` |
| Record and correct downtime | – | ○ | ● | ○ | – | ● | ● `DOWNTIME_MANAGE` + `DOWNTIME_READ`; ○ `DOWNTIME_READ` |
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
| `DOWNTIME_READ`, `DOWNTIME_MANAGE` | see the row above | 5.1: production supervisors report production interruptions; downtime is its own capability so they need no failure investigation rights (V14). |
| `ORGANIZATION_READ` | everyone | Departments, locations, time zone and currency are needed on equipment, work order and report screens. |

### Limits the feature modules must enforce

A permission opens a feature for a role. Where 5.2 limits a role to some records, the owning module must also check the record:

- **Execute work orders, Tech "own":** only the **lead technician** of a work order (or a user with `WORK_ORDER_MANAGE`) starts, holds, resumes, completes it and records its checklist results. Helpers log their own labor hours and write progress notes. Verifying and rejecting need `WORK_ORDER_CLOSE`; cancelling needs `WORK_ORDER_MANAGE`.
- **Parts on work orders:** reserving, issuing and returning parts for an order (`WORK_ORDER_EXECUTE`) follows the same rule: the lead technician or a user with `WORK_ORDER_MANAGE`.
- **Breakdown ratings:** confirming or correcting the reported severity, production impact and safety risk (US-06.1) needs `FAILURE_INVESTIGATE`.
- **Failure investigations, Tech "assigned":** without `FAILURE_INVESTIGATE` or `REPORT_VIEW` (so technicians), a user sees only the investigations they investigate or own an action in; others are not found. Findings, fishbone, 5 Whys and completing: the investigator or `FAILURE_INVESTIGATE`. Actions are started and finished by their owner or `FAILURE_INVESTIGATE`; only `FAILURE_INVESTIGATE` assigns, verifies, reopens and cancels.
- **Review recommendations, Inv "stock":** without `RECOMMENDATION_REVIEW` a user only sees the recommendations about spare parts (others are not found), and accepts or rejects them, and confirms their result, with `INVENTORY_MANAGE`.
- **Purchase requests:** a requester edits, submits and cancels their own; with `INVENTORY_MANAGE` also those of others. Nobody approves or rejects a request they made or submitted, whatever their roles. Ordering, receiving and closing need `INVENTORY_MANAGE`. Everyone with `INVENTORY_READ` sees purchase requests and suppliers; only `INVENTORY_MANAGE` changes suppliers.
- **Equipment history:** `EQUIPMENT_READ` opens the history (US-04.2), but it only lists the kinds of record the user may read elsewhere: work orders need `WORK_ORDER_READ`, breakdowns and investigations `FAILURE_READ`, downtime `DOWNTIME_READ`; technicians see only the investigations they investigate or own an action in. So a factory manager sees breakdowns, investigations and downtime but no work orders, and an administrator sees an empty history.
- **Dashboards ○:** each role's dashboard only shows its own area; full reports need `REPORT_VIEW`.

A user with several roles gets all of their permissions.

## Changing the matrix

Keep these in step; `AccessMatrixIT` fails if they disagree:

1. A Flyway migration that changes `standard_role_permission` (the template new organizations copy). Never edit a merged migration; add a new one. The template does not touch organizations that already exist: if they should get the change too, the same migration updates their standard roles (`role.standard = true`) in `role_permission`, as `V7__identity_roles_per_organization.sql` does for `ORGANIZATION_READ`. Their administrators may have changed those roles on purpose, so decide this case by case.
2. `backend/src/test/resources/access-matrix.csv`
3. This page.
4. For a **new permission**, also `com.workix.identity.Permission` and `frontend/src/auth/permissions.ts`.
