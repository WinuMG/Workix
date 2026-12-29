# Workix

Industrial maintenance and operations management platform: a modular monolith (Spring Boot 4.1 + Spring Modulith 2.1) with a React + TypeScript frontend and PostgreSQL 17.

```
backend/       Spring Boot application (Maven)
frontend/      React + TypeScript app (Vite, Ant Design)
compose.yaml   Local PostgreSQL 17 + Mailpit
deploy/        Staging server, dashboards and alerts
performance/   Speed test and the data for it
docs/          Guides for users, architecture, operations, access matrix
```

The guides for every role, the architecture and the operations handbook start at [docs/README.md](docs/README.md).

## Prerequisites

- JDK 21 (`JAVA_HOME` must point to it)
- Docker Desktop (local database and Testcontainers)
- No Maven install needed: use `./mvnw` (`mvnw.cmd` on Windows)
- Node.js 24 or newer for the frontend

## Run locally

```bash
docker compose up -d              # PostgreSQL on localhost:5432, Mailpit UI on http://localhost:8025
cd backend
./mvnw spring-boot:run            # uses the "local" profile automatically
```

- API base path: http://localhost:8080/api/v1
- OpenAPI document: http://localhost:8080/v3/api-docs
- Swagger UI: http://localhost:8080/swagger-ui.html

Change host ports with `WORKIX_DB_PORT`, `WORKIX_SMTP_PORT` and `WORKIX_MAIL_UI_PORT` if they clash. `docker compose down -v` deletes all local data.

Other environments supply the database through `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD`, and the access token signing key through `WORKIX_IDENTITY_JWT_SECRET` (Base64, at least 32 bytes: `openssl rand -base64 32`). The app refuses to start without it. No credentials are committed except the local-only ones in `application-local.yml`.

### Frontend

```bash
cd frontend
npm install
npm run dev                       # http://localhost:5173, forwards /api to the backend on :8080
```

If the backend runs on another port, set `WORKIX_API_URL` (for example `WORKIX_API_URL=http://localhost:8081 npm run dev`).

`npm run check` runs everything CI runs: lint (oxlint), format check (Prettier), type check and tests (Vitest). `npm run format` fixes formatting.

### Logging in locally

On first start the `local` profile creates one demo user per role, all with the password `Workix-Demo-2026`:

| Email | Role |
| --- | --- |
| `admin@workix.local` | System Administrator |
| `factory.manager@workix.local` | Factory Manager |
| `maintenance.manager@workix.local` | Maintenance Manager |
| `technician@workix.local` | Maintenance Technician |
| `inventory.manager@workix.local` | Inventory Manager |
| `production.supervisor@workix.local` | Production Supervisor |

They belong to the demo organization "Demo Factory" (UTC, LKR). To try a fresh organization, open http://localhost:5173/register: it creates the organization with its own six standard roles and logs you in as its first System Administrator.

What each role may do is in [docs/access-matrix.md](docs/access-matrix.md).

## Tests

```bash
./mvnw test      # unit and module tests (*Test, *Tests), no Docker needed
./mvnw verify    # also integration tests (*IT) against PostgreSQL 17 in Testcontainers
```

`ModularityTests` fails the build if a module uses another module's internal types or if modules form a cycle. It also writes module diagrams to `backend/target/spring-modulith-docs`.

`./mvnw verify` ends with a **coverage gate**: it merges the coverage of unit and integration tests, writes a report to `backend/target/site/jacoco/index.html`, and fails when the `priority`, `inventory` or `analytics` module is below 80% line coverage (NFR-06). Each of the three is checked on its own. Do not exclude classes to pass it.

### API contract tests

Every request a test sends to the API and every answer it gets is compared with the OpenAPI document (`ApiContract` in `testsupport/contract`). This happens by itself in every test that uses `MockMvc` with the whole application: there is nothing to add to a new test. The test fails when

- an address, a parameter, a field or a status is not in the document,
- a value has the wrong type, or a required one is missing.

`ApiContractIT` checks that every endpoint is in the document, with a summary. So the document at `/v3/api-docs` can be trusted by whoever writes a client.

### Browser tests

Playwright runs quick smoke tests, the five critical flows (breakdown to closure, preventive maintenance, parts, investigation, recommendation) and an accessibility check of the main screens of every role (WCAG 2.1 AA, keyboard, tablet): [frontend/e2e/README.md](frontend/e2e/README.md).

### Speed test

[performance/](performance/README.md) fills a database with 5,000 machines and 200,000 work orders and measures every list, detail page and dashboard with 20 people at work (NFR-04). It also has the latest results. Run it after changing a query, an index or a dashboard.

### Checking the API with Postman

Import `docs/postman/Workix.postman_collection.json` into Postman, start the backend with the `local` profile and run the collection from top to bottom. It calls every endpoint as the demo users and checks the answers, the links between records and what each role may not do.

- **It creates real records** in the database the backend uses (equipment, work orders, users and one extra organization). `docker compose down -v` removes them together with all other local data.
- To check that data survives a restart, run the whole collection, restart the backend and run only the folder **13 After a backend restart**.
- Change the collection variable `baseUrl` if the backend is not on port 8080.

## Continuous integration

Every pull request runs these GitHub Actions workflows. Every merge to `main` runs them through [Delivery](.github/workflows/delivery.yml), which then publishes the images and deploys them to staging (see [Staging](#staging-us-012)):

| Workflow | Check name | What it does |
| --- | --- | --- |
| [Backend](.github/workflows/backend.yml) | Compile and test | `./mvnw verify`: compile, unit and module tests, integration tests against PostgreSQL 17 (Testcontainers), coverage gate; uploads the coverage report |
| [Frontend](.github/workflows/frontend.yml) | Lint, test and build | `npm ci`, lint, format check, type check, tests, production build |
| [Security](.github/workflows/security.yml) | Scan dependencies | Checks the backend's libraries (from its SBOM) and `frontend/package-lock.json` against the OSV vulnerability database; also runs every Monday |
| [Images](.github/workflows/images.yml) | Build, scan and try out | Builds the container images, scans them, starts the whole system from them, runs the browser tests ([frontend/e2e](frontend/e2e/README.md)) and checks the monitoring; also runs every Monday |

- A failing dependency scan means a library has a known vulnerability: upgrade it. Accept one only when no fix exists, in [osv-scanner.toml](osv-scanner.toml) with a reason and an end date.
- A failing image scan means the image contains a high or critical vulnerability that a newer version fixes. Running the workflow again is often enough, because every build takes the newest base image. If a library of the web server is meant, raise it in [frontend/Dockerfile](frontend/Dockerfile).
- The backend build writes the SBOM (every library the app ships) to `backend/target/classes/META-INF/sbom/application.cdx.json`; it is also inside the jar.
- Dependabot ([.github/dependabot.yml](.github/dependabot.yml)) opens weekly update pull requests for Maven, npm, the container images and the GitHub Actions, which are pinned to commit SHAs.

## Staging (US-01.2)

Every merge to `main` whose checks pass is deployed to the staging server, and the browser smoke tests then run against it. A version that does not start is replaced by the one before. How to set up the server, the settings GitHub needs, logs, metrics and restoring a database: [deploy/README.md](deploy/README.md). Until the repository variable `STAGING_HOST` is set, the deployment is skipped.

| Part | Image | Contains |
| --- | --- | --- |
| [backend/Dockerfile](backend/Dockerfile) | `workix-backend` | The API on port 8080; health and metrics on port 9001 |
| [frontend/Dockerfile](frontend/Dockerfile) | `workix-frontend` | The web app and Caddy, which does HTTPS and passes `/api` to the backend |

## Frontend conventions

- **Icons** come from `src/admin/ui/icons.tsx`, not from the icon package. They are silent for screen readers; an icon that stands alone gets an `aria-label`.
- **Every page** has one `PageHeader` or `PageTitle`. It is the only first-level heading and names the browser tab.
- **Colors, borders and the focus ring** come from `src/app/theme.ts`. Text needs a contrast of 4.5:1, borders of fields and the focus ring 3:1.
- **Building blocks** such as `StatTile`, `StatusPill`, `ListCard`, `InfoHint` and `ButtonLink` are in `src/admin/ui`. Use them before writing something new.
- **A link looks like a link and goes somewhere; a button does something.** For a link in the shape of a button, use `ButtonLink`.
- **User guides** are the Markdown files in `src/help/guides`; the app shows them under Help. A test checks that every button and page a guide names in bold exists in the app, so change the guide together with the screen.
- After changing a screen, run `npm run e2e:a11y`.

## Backend conventions

### Modules

Each direct sub-package of `com.workix` is a module: `organization`, `identity`, `equipment`, `maintenance`, `workorder`, `failureanalysis`, `priority`, `inventory`, `analytics`, `recommendation`, `notification`, `audit`, plus the `shared` kernel.

- A module's **top-level package is its public API** (services, events, DTOs). Put everything else (entities, repositories, controllers, implementation) in sub-packages; other modules cannot use them.
- Modules talk through public services and application events. A module never reads another module's tables.
- `shared` exposes only `shared.domain`, `shared.error` and `shared.web`. Keep business concepts out of it.

### Entities

| Base class | Use for | Columns |
| --- | --- | --- |
| `BaseEntity` | append-only records (history, movements, assessments) | `id uuid PRIMARY KEY`, `created_at timestamptz NOT NULL` |
| `VersionedEntity` | records that are edited | the above plus `updated_at timestamptz NOT NULL`, `version bigint NOT NULL DEFAULT 0` |

- Ids are UUIDv7, assigned by Hibernate on persist.
- Timestamps are UTC `Instant`s from the application `Clock` bean. Inject `Clock` instead of calling `Instant.now()`.
- Update requests carry the version the client read; call `entity.checkVersion(request.version())` before changing anything. Stale edits return 409 `STALE_VERSION`.
- Never return entities from controllers; map them to DTOs.

### Database migrations (Flyway)

- Location: `backend/src/main/resources/db/migration`, naming `V<n>__<module>_<description>.sql` (for example `V2__identity_create_users.sql`). Take the next free number when you open your pull request; CI fails on duplicates.
- Never edit a migration after it is merged; add a new one.
- Hibernate runs with `ddl-auto: validate`, so the app will not start if entities and schema disagree.
- Follow section 10.2 of the specification: `organization_id NOT NULL` on tenant-owned tables, indexes starting with `organization_id`, `NUMERIC(14,2)` for money, `NUMERIC(12,3)` for quantities, enumerations as text with CHECK constraints.

### Multi-tenancy (every record belongs to one organization)

Specification 8.4. The organization of a request comes **only from the access token** (`org` claim); the backend never reads it from a header, query parameter, path or body. Tokens without a valid `org` or `sub` are rejected with 401.

- Organization-owned entities extend `OrganizationOwnedEntity` (edited records) or `OrganizationOwnedRecord` (append-only records) from `shared.tenant`. Their table has `organization_id uuid NOT NULL`, every index starts with `organization_id`, and every unique constraint includes it. `TenantSchemaIT` fails on a table that breaks this; a table that is truly global goes into its allow-list with a reason.
- Hibernate fills `organization_id` on insert and adds `organization_id = <current organization>` to every query and load (`@TenantId`). Another organization's record is simply not found: throw `NotFoundException`, which returns 404.
- The current organization is held by `TenantContext`. HTTP requests get it from the token automatically. Jobs and other code without a request use `TenantContext.runAs(organizationId, () -> ...)`, started **before** the transaction. Outside a scope, repositories of organization-owned records throw, and writes are rejected.
- **Never** accept `organizationId` in a request DTO, and never `save()` an entity built from request data: load it, check the version, change it. (Merging a client-built entity with another organization's id turns into an INSERT, and its 409 would reveal that the record exists.)
- Plain SQL (`nativeQuery`, `JdbcTemplate`) is **not** filtered by Hibernate: add `organization_id = :organizationId` yourself.
- `TenantContext.callAsSystem` turns the filter off. Only login, refresh and logout use it, to find a user's organization. `TenantArchitectureTest` rejects any other caller.

**Tenant-isolation suite.** Every new endpoint needs a `TenantIsolationCase`: a `@Component` in the module's test sources (copy `TenantFixtureIsolationCase`) that says how to create a record, read it, list it and change it. `TenantIsolationIT` logs in as users of two organizations and checks that organization B gets 404 for every read and change of A's records, sees none of them in lists (B's total stays what it was before A created the record), gets the same answer as for a missing id, and cannot create records in A. It also fails while any `/api/**` endpoint is not listed in some case's `coveredEndpoints()`. Endpoints with no record id (the caller's own organization and settings, public registration) are listed in its `EXEMPT` map with the reason.

### Organizations, users and roles

- `POST /api/v1/organizations` is public: it registers an organization (factory details, time zone, currency), copies the six standard roles into it and creates its first System Administrator, all in one transaction. The server picks the organization id. The organization module allows it in its own security filter chain (`RegistrationSecurityConfiguration`); every other endpoint still needs a token.
- `GET/PUT /api/v1/organization` and `/api/v1/settings` work on the caller's own organization. Other modules will read settings (priority weights, downtime cost, time zone) through the organization module; changes are announced with `OrganizationSettingsChanged`.
- Roles are organization-owned (see [docs/access-matrix.md](docs/access-matrix.md)). Use `OrganizationAccessSetup` to give a new organization its roles and administrator; in tests, `IdentityTestSupport.TestUsers` does it for any organization id.
- Users are never deleted. Deactivating one revokes all their refresh tokens (their access token stays valid until it expires, at most 15 minutes) and blocks login. Identity publishes `UserDeactivated`, `UserActivated`, `UserRolesChanged` and `RoleChanged` for the audit trail, and `UserLoggedIn`, `LoginFailed` (wrong password, locked out, already locked, deactivated), `RefreshTokenReuseDetected` and `PermissionDenied` (any 403 of a logged-in user, from Spring Security's `AuthorizationDeniedEvent`).

#### Maintenance teams and employees (US-03.3)

- `/api/v1/teams` holds the maintenance teams: list (`q`, `active`), get, create, edit (`version` required), `POST /{id}/deactivate|activate`. Names are unique in the organization (409 `TEAM_NAME_TAKEN`). Everyone can read teams (`ORGANIZATION_READ`); changing them needs `ORGANIZATION_MANAGE`.
- `GET /teams/{id}/members` (`current=true` for who is in the team now, `false` for who left, empty for the whole history), `POST` with a `userId` adds someone and `DELETE /teams/{id}/members/{userId}` removes them. An employee can be in several teams, but once in each (409 `ALREADY_TEAM_MEMBER`). A deactivated team (422 `TEAM_INACTIVE`) or employee (422 `EMPLOYEE_INACTIVE`) cannot be used.
- `/api/v1/employees` (`ORGANIZATION_MANAGE`) lists the users with their department and teams; `PUT /employees/{id}/department` assigns a department or, without `departmentId`, none. An employee works in one department at a time. `GET /employees/{id}/assignments` is their history.
- **History is kept**: `team_member` and `department_member` hold periods (`joined_at` to `left_at`, with who added and removed the person). Leaving ends the period and coming back starts a new one; nothing is deleted. Partial unique indexes allow one current row each.
- Accounts belong to the identity module, which must not depend on this one, so the department of an employee is kept here and not on `app_user`. People come from `UserDirectory`.
- Changes publish `MaintenanceTeamChanged`, `TeamMembershipChanged` and `EmployeeDepartmentChanged` for the audit trail.
- Frontend: **Maintenance teams** (`/admin/teams`, with members and history per team) and **Employees** (`/admin/employees`) under Administration.

### Equipment

- `/api/v1/equipment` is the equipment registry (US-04.1). The asset code is unique in the organization and stored in upper case. Equipment is never deleted: `POST /equipment/{id}/retire` (reason required) makes it read-only (422 `EQUIPMENT_RETIRED`) and publishes `EquipmentStatusChanged`. Edits carry the `version` they were based on (409 `STALE_VERSION`).
- The downtime cost per hour that applies comes from the equipment, then its department, then the organization default (`effectiveDowntimeCostPerHour` with its `source`). Other modules get it through `EquipmentDowntimeCost`.
- Departments and locations belong to the organization module; equipment reads them through `OrganizationStructure`, never their tables. A location filter also finds the equipment in the locations inside it.
- Categories (`/api/v1/equipment-categories`, US-04.4) are listed, added, edited (`PUT`), deactivated and reactivated (`POST /{id}/deactivate|activate` with the `version`). A deactivated category stays on the equipment that has it and in lists (`?active=false`); only choosing it for equipment is refused (422 `CATEGORY_INACTIVE`). The frontend manages them at `/equipment/categories`.
- Components (`/api/v1/equipment-components`, US-04.4) are parts of one piece of equipment that can fail on their own. A flat resource filtered by `?equipmentId=`, so each component has one address; names are unique per equipment (409 `COMPONENT_NAME_TAKEN`). They are deactivated, never deleted: a deactivated component stays visible in history but a breakdown report can no longer name it (422 `COMPONENT_INACTIVE` from failure analysis). Components of retired equipment are read-only. The equipment page shows them on its Components tab, and the breakdown report offers the active ones.
- Manual status change: `POST /equipment/{id}/status` with `status` (`RUNNING`, `STOPPED` or `UNDER_MAINTENANCE`), a required `reason` and the `version` (US-04.4). Needs `EQUIPMENT_MANAGE`; setting the current status is 409 `INVALID_STATE_TRANSITION`, `RETIRED` is 422 `STATUS_NOT_SETTABLE` (retire has its own action). Every status change, manual or automatic (retire, work started on stopped equipment), publishes `EquipmentStatusChanged` with who made it and why; the audit trail (US-14.1) records it from that event.
- Other modules look equipment up through `EquipmentCatalog` (asset code, name, status, criticality, and components with `findComponent`).

#### Meter readings (US-04.3)

- `GET /equipment/{id}/meter-readings` (`EQUIPMENT_READ`, newest first) and `POST` (`METER_READING_RECORD`: Maintenance Manager, Technician, Production Supervisor) keep the hour meter of a machine: `reading`, `readAt` (empty means now), `note`. A new reading updates `currentMeterReading` of the equipment and publishes `MeterReadingRecorded`, which moves the operating-hours schedules and is audited.
- A reading lower than the previous one is 422 `METER_READING_TOO_LOW`, unless `meterReplaced` says a new meter was fitted. Readings are recorded in order (422 `METER_READING_NOT_AFTER_PREVIOUS`) and never for the future (422 `METER_READ_IN_FUTURE`). They cannot be changed or deleted.
- `runningHours` counts on across replaced meters, so the difference between two readings is always the hours the machine ran. Other modules read it through `EquipmentMeters` as a `MeterTrack`, which works out the hours at a moment between two readings.
- `V33` turns the meter reading that equipment already had into its first reading. New equipment registered with a meter reading gets one as well.
- Frontend: the **Meter readings** tab and **Record reading** on the equipment page.

#### Equipment history (US-04.2)

- `GET /equipment/{id}/history` (`EQUIPMENT_READ`; filter `kind`, repeatable; paged) lists everything that happened to a machine, newest first: work orders, breakdowns, investigations and downtime. Retired equipment keeps its history.
- A user only gets the kinds of record they may read elsewhere (`WORK_ORDER_READ`, `FAILURE_READ`, `DOWNTIME_READ`); the rest is left out of the list and the total.
- Equipment does not know the other modules. Each one implements `EquipmentHistorySource` for its own records and the history merges them, so a new kind only needs a new bean. A source returns and counts only what the current user may see: technicians get the investigations they investigate or own an action in, as in `GET /investigations`.
- Frontend: the **History** tab on the equipment page (`/equipment/{id}`), with a filter by kind.

### Work orders

US-05.1 (create, plan and assign), under `/api/v1`. Starting, holding, completing (US-05.2), verifying and cancelling (US-05.3) build on the same tables.

| Endpoint | Permission | What it does |
| --- | --- | --- |
| `GET /work-orders` | `WORK_ORDER_READ` | Lists orders, most urgent first. Filters: `q` (title, or the number: `42`, `WO-000042`), `status`, `priority`, `type` (repeat any of them), `equipmentId`, `technicianId` (lead or helper), `dueFrom`, `dueTo`. |
| `GET /work-orders/{id}` | `WORK_ORDER_READ` | One order with its equipment, instructions, checklist, lead and helpers, and status history. |
| `POST /work-orders` | `WORK_ORDER_MANAGE` | Creates an order (`source` MANUAL). It is OPEN, or ASSIGNED when `assignment` is given. |
| `PUT /work-orders/{id}` | `WORK_ORDER_MANAGE` | Changes the plan (title, description, maintenance instructions, priority, due date, checklist) while the order is OPEN or ASSIGNED. |
| `POST /work-orders/{id}/assign` | `WORK_ORDER_MANAGE` | Sets the lead technician and helpers. OPEN becomes ASSIGNED; on ASSIGNED, IN_PROGRESS or ON_HOLD it is a reassignment and the status stays. |
| `GET /work-orders/technicians` | `WORK_ORDER_MANAGE` | Who an order can be assigned to. |

- **Numbers** are per organization (`WO-000001`, ...), taken under a per-organization lock so two orders created at the same time never share one.
- **Order of the list** (FR-07): priority class, then score (highest first), then due date (none last), then creation time. `sort=priority` gives the same; `dueDate`, `createdAt`, `updatedAt`, `number`, `title` and `status` can be sorted on too, with the priority order as tie-breaker. Until the priority engine (US-07.1) scores an order, the class the manager chose applies and `priorityScore` is empty.
- **Technicians** are active users of the organization who have `WORK_ORDER_EXECUTE` (the code checks permissions, never role names). Only people who get a new place on the order are checked, so a reassignment is not blocked by someone who stays. The lead cannot also be a helper (422 `LEAD_ALSO_HELPER`); other refusals are 422 `UNKNOWN_TECHNICIAN` (also for another organization's user), `TECHNICIAN_INACTIVE` and `NOT_A_TECHNICIAN`.
- **Retired equipment** gets no new orders and no new technicians (422 `EQUIPMENT_RETIRED`); unknown equipment (or another organization's) is 422 `UNKNOWN_EQUIPMENT`.
- **Status history** (`work_order_status_history`) keeps every status change and every change of technicians with who, when, the reason, the lead (and the lead it replaced) and the helpers after the change. `work_order_assignment` rows are never deleted; taking someone off an order sets `released_at`.
- **Concurrency**: every change carries the `version` it was based on (409 `STALE_VERSION`). A change locks the order and always takes a new version, also when only the helpers or the checklist change, so of two changes made at the same moment exactly one wins.
- **Events**: `WorkOrderCreated`; `WorkOrderAssigned` for every (re)assignment, whose `newlyAssignedTechnicianIds` are the people the notification module notifies (US-11.1); `WorkOrderPriorityChanged` when a manager changes the priority in the plan; `WorkOrderStatusChanged` for status transitions (OPEN to ASSIGNED here).
- **Other modules create orders** through `WorkOrderIntake`: `createCorrective` for a breakdown report (one order per report, even when the event is delivered twice) and `createPreventive` for a schedule (at most one unfinished order per schedule, specification 10.3; the schedule's checklist is copied). Both are system-created (`createdBy` empty).
- Work orders read equipment through `EquipmentCatalog` and users through `UserDirectory`, never their tables.

#### Executing, verifying and cancelling (US-05.2, US-05.3)

Lifecycle actions are explicit endpoints under `/work-orders/{id}`; each answers with the whole order and writes a status history entry and `WorkOrderStatusChanged`.

| Endpoint | Permission | Who and when |
| --- | --- | --- |
| `POST start` | `WORK_ORDER_EXECUTE` | Lead technician (or a user with `WORK_ORDER_MANAGE`). ASSIGNED → IN_PROGRESS; STOPPED equipment becomes UNDER_MAINTENANCE (`EquipmentMaintenance`). |
| `POST hold` / `POST resume` | `WORK_ORDER_EXECUTE` | Lead or manager. Hold needs a reason (`WAITING_FOR_PARTS`, `WAITING_FOR_PRODUCTION_WINDOW`, `WAITING_FOR_ACCESS`, `OTHER` with a note). |
| `PUT tasks/{taskId}/result` | `WORK_ORDER_EXECUTE` | Lead or manager, while IN_PROGRESS. `NOT_DONE` needs a note. |
| `POST complete` | `WORK_ORDER_EXECUTE` | Lead or manager. Needs work notes, parts used (`None` allowed), a result for every task (422 `CHECKLIST_INCOMPLETE`) and labor hours (422 `LABOR_MISSING`). |
| `POST labor`, `DELETE labor/{laborId}` | `WORK_ORDER_EXECUTE` | While IN_PROGRESS or ON_HOLD. People on the order log their own hours; the lead or a manager logs hours for anyone who is or was on it. At most 24 h per technician and day; never a future day. |
| `POST notes` | `WORK_ORDER_EXECUTE` | Progress notes by people on the order or a manager, until the order is closed or cancelled. |
| `POST verify` | `WORK_ORDER_CLOSE` | COMPLETED → CLOSED; records who verified and when; publishes `MaintenanceCompleted`. |
| `POST reject` | `WORK_ORDER_CLOSE` | COMPLETED → IN_PROGRESS for rework; reason required. |
| `POST cancel` | `WORK_ORDER_MANAGE` | OPEN, ASSIGNED or ON_HOLD → CANCELLED; reason required. |

- "Technicians execute their **own** work orders" (access matrix) means the **lead** technician; helpers log hours and notes.
- **Actual duration** (`execution.workedMinutes`) is the time spent IN_PROGRESS, holds excluded; rework after a rejection adds to it.
- **Concurrency** (05.2.4): status and checklist changes carry the `version` and lock the order, so of two changes at the same moment exactly one succeeds and the other gets 409 `STALE_VERSION`. Labor and notes do not make other people's copies stale.
- **Parts before cancelling** (05.3.3): cancel asks every `IssuedParts` bean (implemented by inventory, US-09.2) for parts issued and neither returned nor consumed; any → 422 `PARTS_NOT_SETTLED`.
- A calculated priority cannot be changed by editing the plan (422 `PRIORITY_IS_CALCULATED`); a manager overrides it instead (US-07.2, below).
- `WorkOrderStatusChanged` carries `changedAt`: completing an order ends the downtime linked to it at that moment (US-06.2), and cancelling it releases its reserved parts (US-09.2).

### Priority engine (US-07.1)

- `PriorityEngine.calculate(factors)` and `assessWorkOrder(workOrderId, factors, cause)`: FR-07 `P = wC·C + wS·S + wI·I + wR·R + wU·U` with `BigDecimal`, rounded half up to two decimals, then banded (≥ 4.50 Critical, ≥ 3.75 High, ≥ 2.50 Medium, else Low). Safety overrides after the score: R = 5 Critical, R = 4 at least High. `Urgency.rating` gives U.
- Weights come from the organization settings (`OrganizationSettingsLookup`). Every distinct set of weights is stored once as `priority_weight_set` with an algorithm version (`PRI-1.0`, `PRI-1.1`, …); every calculation is stored in `priority_assessment` with its inputs, contributions and result and is never changed.
- The engine sets class and score on the order through `WorkOrderPriorities` (finished orders keep theirs) and publishes `PriorityUpdated`.
- Recalculation (07.1.4) of unfinished orders that were calculated before (orders whose priority was set by hand are left alone). Only the changed rating is worked out again; severity, impact and safety risk are kept from the latest calculation, and a recalculation that changes no rating stores nothing (listeners are idempotent). Each one is stored with its cause:
  - `EQUIPMENT_STATUS_CHANGED`: listener on `EquipmentStatusChanged`. `STOPPED` and `UNDER_MAINTENANCE` count as stopped (U = 5); a restart gives U from the due date and order type again.
  - `CRITICALITY_CHANGED`: listener on `EquipmentCriticalityChanged`, which equipment publishes when an edit changes the criticality (C).
  - `DUE_DATE_APPROACHED`: `PriorityRecalculationJob`, hourly (`workix.priority.recalculation.cron`, default minute 5) because each organization's day starts at its own midnight; it looks at orders due within 7 days or overdue, in the organization's time zone.
  - Outside an equipment status change, "stopped" is kept from the latest calculation (U = 5), because a breakdown report can say the machine stopped before the equipment record does (until downtime tracking, US-06.2, sets the status).
- Work orders give the engine their unfinished orders through `UnfinishedWorkOrders` (by equipment, or due on or before a date).
- FR-07's second worked example (C3 S2 I2 R5 U3) prints 3.00; the weights give 3.05. The result, Critical by safety override, is the same.

### Preventive maintenance (US-08.1, US-08.2, US-08.3)

Under `/api/v1`; every endpoint needs `MAINTENANCE_PLAN_MANAGE`.

| Endpoint | What it does |
| --- | --- |
| `GET /maintenance-schedules` | Lists schedules by next due date. Filters: `q` (title), `equipmentId`, `active`. |
| `GET /maintenance-schedules/due?days=30` | Active schedules due within `days` (0–365), and every overdue one. |
| `GET /maintenance-schedules/{id}` | One schedule with its checklist template and the work order of the current cycle. |
| `POST /maintenance-schedules` | Creates a schedule: equipment (not retired), title, instructions, interval (every n `DAYS`, `WEEKS`, `MONTHS` or operating `HOURS`), due basis, first due date (or `nextDueReading` for hours), lead time, grace period, "needs line shutdown" and checklist. |
| `PUT /maintenance-schedules/{id}` | Changes the plan (`version` required). The equipment cannot change; an existing work order keeps its plan. |
| `POST /maintenance-schedules/{id}/pause`, `/resume` | A paused schedule creates no work orders. Resuming checks the equipment again. |
| `POST /maintenance-schedules/{id}/work-order` | "Create work order now" (08.1.3): this cycle's order, without waiting for the daily run. |

- **Due basis**: `FLOATING` (the default) sets the next due date to the completion date plus the interval; `FIXED` sets it to the previous due date plus the interval, however late the work was. Months keep the day of the month and clamp at the month end (31 January + 1 month = 28 or 29 February). `DueDates` holds the rules and `DueDatesTest` covers them.
- **Operating hours** (US-08.3): with `HOURS` the work is due when the meter reaches the reading at the last completion plus the interval (the first time `nextDueReading`, or the current reading plus the interval). `nextDueDate` is then the *expected* date, from the average daily use of the last 30 days (the working hours when there are too few readings), and is worked out again with every reading and every daily run. Lead time, duplicate prevention and overdue work exactly as for calendar schedules; when the hours are reached early, the next hourly run creates the order. An open order keeps the due date it was created with. These schedules are always `FLOATING` (422 `HOURS_CANNOT_BE_FIXED`) and need a meter reading (422 `EQUIPMENT_HAS_NO_METER`). `OperatingHoursTest` covers the rules.
- **Lead time and grace period**: empty in a request means the organization's defaults (`pmLeadTimeDays`, 7, and `pmGracePeriodDays`, 0). The work order is created lead-time days before the due date and is due on the due date. A schedule is **overdue** once the due date plus the grace period has passed and the work is not completed; the response says so in `dueState` (`UPCOMING`, `DUE_SOON`, `DUE`, `OVERDUE`, `PAUSED`) and `overdueDays`.
- **Daily job** (08.2.1): `PreventiveWorkOrderJob` (lock `preventive-work-orders`) runs hourly (`workix.maintenance.preventive.cron`) and does the work for each organization once its local time has reached `workix.maintenance.preventive.run-at` (01:00), so every factory gets its run at 01:00 in its own time zone. It is idempotent: a schedule whose cycle already has an order is skipped, each schedule is locked and handled in its own transaction, and one schedule's failure is logged without stopping the others.
- **One open order per schedule**: enforced twice, by the schedule (it remembers the current order; a cancelled order frees the cycle) and by the partial unique index `uk_work_order_open_per_schedule` on `work_order`. "Create work order now" on a cycle that has one is 422 `WORK_ORDER_ALREADY_OPEN`; on a paused schedule 422 `SCHEDULE_INACTIVE`.
- **The order** is created through `WorkOrderIntake.createPreventive` with the instructions and checklist copied, and scored by the priority engine with C from the equipment's criticality, S = 1, I = 2 (4 when the work needs a line shutdown), R = 1 and U from the due date (08.2.3).
- **Closing the order** (`MaintenanceCompleted` from the work order module) records the completion date in the organization's time zone and moves the schedule to its next due date. The listener acts only for the schedule's current order, so a repeated event changes nothing.
- **Retired equipment** cannot be scheduled (422 `EQUIPMENT_RETIRED`, unknown equipment 422 `UNKNOWN_EQUIPMENT`); retiring equipment pauses its schedules.
- `maintenance_schedule.current_work_order_id` has no foreign key on purpose: the work order module owns that table, and the module reads orders through its API only.
- Every change publishes `MaintenanceScheduleChanged` (`CREATED`, `UPDATED`, `PAUSED`, `RESUMED`, `COMPLETED`); the audit trail records it with the next due date before and after.
- The **Maintenance plans** page (`/maintenance-plans`) shows "Upcoming and overdue" (7, 30 or 90 days ahead) and "All schedules", a form with the checklist template, and a detail page with "Create work order now", Edit, and Pause or Resume.

### Priority override and breakdown (US-07.2)

| Endpoint | Permission | What it does |
|---|---|---|
| `GET /work-orders/{id}/priority` | `WORK_ORDER_READ` | The latest calculation factor by factor (rating, weight, contribution), score, band, safety minimum, algorithm version and cause, plus the override that applies. `calculation` is empty when the priority was set by hand. |
| `PUT /work-orders/{id}/priority-override` | `PRIORITY_OVERRIDE` | `{priority, reason, version}`: sets the class. Reason required (400). Never below the safety minimum (422 `OVERRIDE_BELOW_SAFETY_MINIMUM`); only calculated orders (422 `PRIORITY_NOT_CALCULATED`); not on finished orders (409). |
| `DELETE /work-orders/{id}/priority-override?version=` | `PRIORITY_OVERRIDE` | The latest calculated priority applies again (422 `PRIORITY_NOT_OVERRIDDEN` when there is none). |

- Every override and removal is a row of `priority_override` (never changed); the latest row of an order says whether an override applies. Each one publishes `PriorityOverridden`, which the audit trail records as `PRIORITY_OVERRIDDEN` / `PRIORITY_OVERRIDE_REMOVED` with the reason.
- **Overrides survive recalculation**: the engine still stores every calculation and sets the new score on the order, but the order keeps the overridden class, raised to the new safety minimum if one comes (an R = 5 correction still makes it Critical).
- An override and a recalculation of the same order take a transaction-scoped advisory lock on the order, so neither works from a stale view; the override also carries the order's `version` (409 `STALE_VERSION`).
- Frontend: the priority badge on the work order opens the factor breakdown; the work order's *Priority* card shows the breakdown, the override with reason and author, and the *Override priority* dialog (classes below the safety minimum cannot be chosen).

### Breakdown reports (US-06.1)

| Endpoint | Permission | What it does |
| --- | --- | --- |
| `POST /failures` | `BREAKDOWN_REPORT` | Reports a breakdown: equipment (not retired), optional component of that equipment, failure time (not in the future), symptoms, stopped or not, category (FR-05) and severity, production impact and safety risk (1–5). |
| `GET /failures`, `GET /failures/{id}` | `FAILURE_READ` | Breakdown reports with their work order, newest first; filters `status`, `category` (both repeatable) and `equipmentId`. |
| `PUT /failures/{id}/assessment` | `FAILURE_INVESTIGATE` | The maintenance manager confirms or corrects the three ratings (`version` required); a change recalculates the priority. |

- Reporting is one transaction: the report (`FR-000001`, …), its corrective work order (`source` BREAKDOWN, created by the system) with the priority calculated (C from the equipment's criticality, S/I/R from the report, U = 5 if stopped else 3), the stored calculation, and `FailureReported` (downtime, US-06.2, opens on it).
- The reported ratings are kept as entered; the ones that apply are shown next to them.

#### Failure report lifecycle (US-06.3)

Nobody sets a report's status. It follows the corrective work order, so there is no endpoint for it:

| Work order | Failure report |
| --- | --- |
| Open, Assigned, Cancelled | `REPORTED` |
| In progress, On hold | `IN_REPAIR` (also after a rejected verification) |
| Completed | `RESOLVED` |
| Closed | `CLOSED`, or still `RESOLVED` while a required investigation is open |

- `FailureReportListener` reacts to `WorkOrderStatusChanged`. It reads the order's current status under a lock on the report instead of trusting the event, so an event that arrives twice or late cannot move the report back.
- An investigation is required when the severity or safety risk that applies is 4 or more (FR-05). `investigation` in the response is `NOT_REQUIRED`, `OPEN` or `COMPLETE`. Correcting the ratings checks the status again: lowering them can close a waiting report, raising them on a closed report takes it back to `RESOLVED`.
- A report that requires an investigation stays `RESOLVED` until that investigation is complete (US-10.2, see Coverage under failure investigations).
- Every change publishes `FailureReportStatusChanged`, which the audit trail records. `V26` gives reports made before this story the status their work order had reached.
- Frontend: **Failures** (`/failures`) lists the reports with a tile per status; `/failures/:id` shows the progress, what still blocks closing, the ratings and the work order.

### Audit trail (US-14.1, US-14.2)

- `audit_log` is append-only: entries are inserted and read, never changed. Triggers refuse `UPDATE`, `DELETE` and `TRUNCATE` for every database user (the owner and superusers included), and the application's user only keeps `SELECT` and `INSERT` on the table (`V19`; a separate `workix_app` role gets the same when a deployment has one).
- Each entry: organization, actor (empty for the system and for refused logins), time, entity type and id, action, changed fields as `{"field": {"before": …, "after": …}}`, details (reason, asset code, …), client IP address and request id. One entry per event (`event_id` is unique), so a repeated event is recorded once.
- Entries are written from module events by synchronous `@EventListener`s in `AuditEventListeners`, unlike the asynchronous `@ApplicationModuleListener`s elsewhere: the entry is part of the same transaction as the change (no change without its entry), and the request's IP and id are still known. Other modules never call the audit module, so it can listen to all of them without a dependency cycle.
- Audited today: logins and refused logins (an unknown email belongs to no organization and is only logged), refresh-token reuse, permission denials, role and user-role changes, user (de)activation, organization settings, every equipment status change (manual and automatic), work order creation, status changes and assignments, every priority calculation, breakdown reports with their status changes, reopened investigations and the results of their effectiveness checks, preventive maintenance schedule changes, and meter readings. A new state change is audited by publishing an event and adding a listener method.
- Every request gets an id (`X-Request-Id`, taken from the caller when it is plausible, otherwise new), echoed in the response and put in the log context (`requestId`). `RequestMetadata` gives the id and client IP to any module. Behind a reverse proxy set `server.forward-headers-strategy` so the IP is the client's.
- `GET /api/v1/audit-log` (`AUDIT_READ`; filters `entityType`, `entityId`, `item`, `actorId`, `action`, `from`, `to`; newest first, `page` and `size` up to 100) and `GET /api/v1/audit-log/{id}`. There is no endpoint that changes entries.
- `item` is a record as people know it: `WO-000012`, `FR-000003`, `INV-000001`, or part of an asset code, role code, team name or schedule title. The trail only holds ids, but at least one entry of a record names it in its details (`AuditItem`), so the search finds the record first and then returns all its entries. An event for a new kind of record needs its naming detail there.
- Names come with the entries (`actorName`, `entityName`, `people` for ids inside the values), and `GET /api/v1/audit-log/actors` lists who the log can be filtered by, so a Factory Manager can read the log without `USER_MANAGE`.
- The **Audit log** page (Administration › Audit log, `/admin/audit-log`, `AUDIT_READ`) reads the same API: tiles for logins, refused logins and permission denials, filters by user, item, record type, action and dates, and a drawer with each entry's before and after values, details, IP address and request id, and the way to all entries of that record. It is read-only.

### Downtime events (US-06.2)

| Endpoint | Permission | What it does |
| --- | --- | --- |
| `GET /downtime`, `GET /downtime/{id}` | `DOWNTIME_READ` | Latest first; filters `equipmentId`, `open`, `reason` (repeatable), `from`/`to` (events overlapping the period), `failureReportId`, `workOrderId`. Open events show their duration so far. |
| `POST /downtime` | `DOWNTIME_MANAGE` | Records downtime by hand. Without `endedAt` it is open and the equipment is set to Stopped. |
| `PUT /downtime/{id}` | `DOWNTIME_MANAGE` | Corrects the period, reason, production impact, lost production, notes and links (`version` required). An open event stays open. |
| `POST /downtime/{id}/close` | `DOWNTIME_MANAGE` | Ends an open event (`endedAt`, default now) and sets the equipment to Running. |
| `POST /downtime/{id}/split` | `DOWNTIME_MANAGE` | Ends the event at `at` and starts a second one there with its own reason and impact: no gap, no overlap. |

- **No overlaps, enforced by the database**: `ex_downtime_event_no_overlap` is a GiST exclusion constraint on `(organization_id, equipment_id, tstzrange(started_at, ended_at, '[)'))` (`btree_gist`, V1). Periods are half-open, so the two parts of a split touch; an open period runs to infinity, so a machine has at most one open event. The service checks first to name the clashing period (422 `DOWNTIME_OVERLAP`); the constraint catches two requests at the same moment. Start and end may not be in the future (5 minutes' clock tolerance).
- **Automatic**: a `FailureReported` with `equipmentStopped` opens unplanned downtime (reason BREAKDOWN, impact from the I rating: 1 none, 2-3 reduced, 4-5 stopped) at the failure time, linked to the report and its work order, and stops the equipment. If the machine is already down, the open event goes on (and is linked if it had no link); if a recorded period reaches past the failure time, the new one starts where it ends. A redelivered event opens nothing (`source_event_id`). When the linked work order is completed (`WorkOrderStatusChanged` to COMPLETED) its open downtime ends at the completion time and the equipment runs again.
- **Equipment status** follows through `EquipmentMaintenance.stop/resume` (equipment module; RUNNING to STOPPED and back, UNDER_MAINTENANCE to RUNNING), each publishing `EquipmentStatusChanged`.
- Reasons (`DowntimeReason`) carry `planned()`: planned maintenance and changeovers are planned, the rest is unplanned and counts against reliability. Reason OTHER needs a note (422 `DOWNTIME_NOTE_REQUIRED`).
- Links must be about the same equipment (422 `LINK_TO_OTHER_EQUIPMENT`). A breakdown report brings its work order along and the other way round.
- Frontend: `/downtime` lists the events with close, split and correct dialogs.

### Downtime analytics (US-12.6)

`GET /analytics/downtime` (`REPORT_VIEW`; `from`, `to`, `departmentId`, `equipmentId`, all optional) answers with one report: the total and the same figures by equipment, department, failure category and month. Without dates it covers this month and the 11 before it; at most five years (422 `INVALID_PERIOD`).

- **Figures** (FR-09): hours in total, planned and unplanned (`DowntimeReason.planned()`), number of events and estimated cost. Events are cut to the period, downtime that is still open counts up to now, and days and months are those of the organization's time zone. An event that runs over the end of a month is split between the months and counts as an event in both.
- **Cost** = unplanned hours × cost per hour, which comes from the equipment, then its department, then the organization default. The rates are today's, and so is the department: moving equipment moves its past downtime too.
- Downtime without a breakdown report has no failure category, and equipment without a department has no department row; both are listed with an empty key, so every grouping adds up to the total.
- `DowntimeCalculator` does the arithmetic without a database; `DowntimeCalculatorTest` checks each grouping against numbers worked out by hand. The analytics module reads other modules only through `DowntimeRecords` and `EquipmentPlacements`.
- Frontend: **Reports** opens `/analytics/downtime`. The filters are in the address, every figure explains itself in a tooltip, and the Table view has the exact numbers behind the charts.

### Spare parts and stock (US-09.1)

| Endpoint | Permission | What it does |
| --- | --- | --- |
| `GET /parts`, `GET /parts/{id}`, `GET /parts/summary` | `INVENTORY_READ` | Search (`q`, `category`, `active`, `lowStock=true`); the summary counts active, low and out-of-stock parts and values the stock. |
| `GET /parts/{id}/movements` | `INVENTORY_READ` | Every stock movement, newest first, with the balance and average cost after it. |
| `POST /parts`, `PUT /parts/{id}` | `INVENTORY_MANAGE` | Register (with an optional opening quantity, recorded as the first receipt) or edit a part. Part numbers are unique per organization, upper case (409 `PART_NUMBER_TAKEN`). |
| `POST /parts/{id}/receipts` | `INVENTORY_MANAGE` | Stock received at a unit cost; the moving weighted average becomes `(onHand * average + quantity * unitCost) / (onHand + quantity)`. |
| `POST /parts/{id}/adjustments` | `INVENTORY_MANAGE` | Signed change with a reason (count, damaged, expired, lost, found, other + note); valued at the average cost. Reserved stock cannot be adjusted away. |

- **Stock never goes negative**: `ck_spare_part_on_hand` (`quantity_on_hand >= 0`) and `ck_spare_part_reserved` (`0 <= reserved <= on hand`) reject it in the database, whatever the application does. Available = on hand - reserved; a part is low on stock when it is active and available <= `minimumStock`.
- Every write to a part locks its row (`SparePartRepository.findLockedById`, `SELECT ... FOR UPDATE`). The stock columns are `@OptimisticLock(excluded = true)`, so a receipt does not make someone's open edit form stale; edits still check `version`.
- Unit costs have four decimals (`NUMERIC(14,4)`) so the moving average does not drift on cheap parts; amounts (stock value, an order's parts cost) are rounded to two.
- Frontend: `/inventory` (tiles, search, low-stock filter) and `/inventory/parts/{id}` (stock, movement history, the work orders using the part) with register, edit, receive and adjust dialogs.

### Parts on work orders (US-09.2)

| Endpoint | Permission | What it does |
| --- | --- | --- |
| `GET /work-order-parts`, `GET /work-order-parts/{id}` | `INVENTORY_READ` | Lines by `workOrderId` or `partId`, each with the part's current stock (09.2.3). |
| `POST /work-order-parts` | `WORK_ORDER_EXECUTE` | Adds a part the job needs to an unfinished order; reserves it at once unless `reserve` is false. |
| `POST /work-order-parts/{id}/reserve` | `WORK_ORDER_EXECUTE` | Holds more for the order (unfinished orders); 422 `STOCK_INSUFFICIENT` when not enough is available. |
| `POST /work-order-parts/{id}/issue` | `WORK_ORDER_EXECUTE` | Takes stock out (ASSIGNED, IN_PROGRESS or ON_HOLD): the order's reservation first, then free stock. Recorded as an ISSUE movement at the average cost. |
| `POST /work-order-parts/{id}/return`, `/release` | `WORK_ORDER_EXECUTE` | Gives unused parts back at the cost they were issued at, or releases a reservation (until the order is closed or cancelled). |
| `DELETE /work-order-parts/{id}` | `WORK_ORDER_EXECUTE` | Removes a line added by mistake and releases its reservation; not once parts were issued (422 `PART_ALREADY_ISSUED`). |

- Only the lead technician or a manager (`WORK_ORDER_MANAGE`) changes an order's parts, like executing it.
- **Two people cannot take the last item**: locks are always taken in the same order: a share lock on the work order (`WorkOrderDirectory.lockShared`, `FOR SHARE`, so it cannot be cancelled meanwhile), then the part's row lock, then the line is loaded. `WorkOrderPartsIT` fires simultaneous requests at the last units and checks that exactly as many succeed as were in stock.
- Closing (`MaintenanceCompleted`) or cancelling (`WorkOrderStatusChanged` to CANCELLED) an order releases what is still reserved for it; idempotent. Completed orders keep their reservation until verified, in case of rework.
- `IssuedParts` is implemented: parts issued and not returned block cancelling (issued parts count as used once the order is completed).
- Frontend: the work order page has a Parts tab (needed, reserved, issued, available now, cost; add, reserve, issue, return, release), the part picker shows the available stock, and the completion page fills in "Parts used" from the parts issued.

### Suppliers and purchase requests (US-09.3, US-09.4)

| Endpoint | Permission | What it does |
| --- | --- | --- |
| `GET /suppliers`, `GET /suppliers/{id}` | `INVENTORY_READ` | Search (`q`, `active`). |
| `POST /suppliers`, `PUT /suppliers/{id}`, `POST /suppliers/{id}/deactivate`, `/activate` | `INVENTORY_MANAGE` | Names are unique per organization, whatever their case (409 `SUPPLIER_NAME_TAKEN`). Suppliers are never deleted. |
| `GET /purchase-requests`, `GET /purchase-requests/{id}`, `GET /purchase-requests/summary` | `INVENTORY_READ` | Filters `q`, `status`, `supplierId`, `partId`, `mine`. One request lists the `allowedActions` of the caller. |
| `GET /purchase-requests/suggestions` | `INVENTORY_READ` | The parts that are low on stock, how much of each to order, and the open requests that ask for it already. |
| `POST /purchase-requests`, `PUT /purchase-requests/{id}`, `POST …/submit`, `…/cancel` | `PURCHASE_REQUEST_CREATE` | Drafts, edits, submits and cancels; someone else's request also needs `INVENTORY_MANAGE`. |
| `POST …/approve`, `…/reject` | `PURCHASE_REQUEST_APPROVE` | Never the requester or whoever submitted it (422 `OWN_PURCHASE_REQUEST`). A rejection needs a reason. |
| `POST …/order`, `…/receipts`, `…/close` | `INVENTORY_MANAGE` | Records the order, receives deliveries into stock, and files the request away. |

- **Lifecycle** (`PurchaseRequest`): DRAFT → SUBMITTED → APPROVED or REJECTED → ORDERED → PARTIALLY_RECEIVED → RECEIVED → CLOSED. It can be cancelled before it is ordered. An order whose rest will never arrive is closed with a reason (422 `CLOSING_REASON_REQUIRED`), so it stops counting as on order.
- **Receiving**: one transaction locks the request, then its parts in the order of their ids, and books one RECEIPT movement per line at the cost that was paid, which updates the average cost. More than was ordered is refused (422 `RECEIPT_EXCEEDS_ORDER`). Every step sends the `version` the user saw and increases it, so a double click books a delivery once (409 `STALE_VERSION`).
- **How much to order** (`SparePart.suggestedOrder`): `maximumStock` - (on hand + on order). Without a maximum: the reorder quantity, or what is missing up to the minimum if that is more, minus what is on order.
- **Recommendations**: accepting a low critical spare drafts a request (`DraftPurchaseRequests`), or links the open one for that part. Whoever submits that draft becomes its requester, so the manager who accepted the recommendation can still approve it.
- Events: `PurchaseRequestStatusChanged` and `SupplierChanged`, both in the audit trail.
- Frontend: `/suppliers`; `/purchase-requests` (tiles, filters), `/purchase-requests/new` (`?partId=` starts with a part, "Add low-stock parts" fills in the rest), `/purchase-requests/{id}` (progress, decision, order and goods-receiving dialogs). The part page shows what is on order, and the dashboard shows approvers what waits for them.

### Failure investigations and CAPA (US-10.1 to US-10.6)

| Endpoint | Permission | What it does |
| --- | --- | --- |
| `GET /investigations`, `GET /investigations/{id}` | `FAILURE_READ` | Still to be done by default; filters `status`, `overdue`, `equipmentId`, `investigatorId`. Technicians see only those they investigate or own an action in. |
| `GET /investigations/summary` | `FAILURE_READ` | Active, overdue and due-this-week counts (the manager dashboard's panel). |
| `POST /investigations` | `FAILURE_INVESTIGATE` | Opens one by hand for a failure report, optionally assigned at once (409 `ALREADY_INVESTIGATED` when one covers it). |
| `PUT /investigations/{id}/assignment` | `FAILURE_INVESTIGATE` | Investigator (active, with `FAILURE_READ`) and due date (not in the past). |
| `POST /investigations/{id}/findings`, `PUT /investigations/{id}/whys`, `POST /investigations/{id}/complete` | `FAILURE_READ` | The investigator or a manager: findings, the 5 Whys chain (1 to 7 steps, at most one root cause, replaced as a whole), completing. |
| `POST /investigations/{id}/reopen`, `/cancel` | `FAILURE_INVESTIGATE` | Reason required; only manual investigations can be cancelled (422 `INVESTIGATION_REQUIRED`). |
| `POST /capa-actions`, `PUT /capa-actions/{id}` | `FAILURE_READ` | The investigator or a manager plans or changes an action: corrective or preventive, owner (default: the caller), due date. |
| `GET /capa-actions` | `FAILURE_READ` | Filters `investigationId`, `mine`, `overdue`. |
| `POST /capa-actions/{id}/start`, `/done` | `FAILURE_READ` | The owner or a manager. |
| `POST /capa-actions/{id}/verify` | `FAILURE_INVESTIGATE` | `effective: true` → VERIFIED; `false` → the action is OPEN again and a completed investigation is reopened. |
| `GET /investigation-causes`, `GET /investigation-causes/{id}` | `FAILURE_READ` | The fishbone: possible causes, oldest first; filters `investigationId`, `status`. Whoever sees the investigation sees its causes. |
| `POST /investigation-causes`, `PUT /investigation-causes/{id}` | `FAILURE_READ` | The investigator or a manager adds a cause under a heading, or corrects one that was not checked yet. |
| `POST /investigation-causes/{id}/review` | `FAILURE_READ` | The investigator or a manager: `CONFIRMED`, `RULED_OUT`, or `POSSIBLE` to take a review back; optional note. |

- **Opened automatically** inside the reporting transaction: a breakdown with severity or safety risk 4 or more (FR-05) opens a SEVERITY investigation due 14 days after the failure; correcting the ratings later opens one, or withdraws a severity investigation that covered only that report.
- **Repeat failures (US-10.1)**: on every new report, the failures of the same equipment and category in the last `repeatFailureWindowDays` (organization settings, default 30) are counted, this one included. At `repeatFailureThreshold` (default 3) a `repeat_failure_alert` is saved, a REPEAT_FAILURE investigation covering every counted failure is opened and `RepeatFailureDetected` is published. **No second alert while an investigation of that kind is open**: the new failure joins it. Decided under an advisory lock per kind of failure, so two reports at once cannot both open one.
- **Coverage**: an investigation covers one or more failure reports (`investigation_failure`, a report at most once). A covered report cannot close while its investigation is OPEN or IN_PROGRESS, whatever opened it; this replaces the `NoInvestigationsYet` placeholder of US-06.3 (`Investigations` in `failureanalysis.internal.service`). Completing, reopening or cancelling moves the reports at once (`FailureReportService.refreshStatus`).
- **Effectiveness check (US-10.6)**: `EffectivenessCheckJob` (hourly, `workix.failure-analysis.effectiveness-check.cron`) looks at every completed investigation from 30 days after its completion, in the factory's time zone. A similar failure since the completion (same equipment and category, and same component when both reports name one) that happened by the end of day 90 reopens it with a new due date two weeks ahead, and takes the failure under it; a failure that another investigation already covers stays there but is linked all the same. When day 90 ends without one, the check has passed. Each completion has one result (`investigation_effectiveness_check`, `V32`), so an investigation that is completed again is checked again. `GET /investigations/{id}/effectiveness` (`FAILURE_READ`) says whether it is being watched, until when, and what the checks found.
- **Completing** needs a marked root cause, its 6M category (machine, method, material, people, measurement, environment), at least one action and every action done or verified (422 `INVESTIGATION_INCOMPLETE`). The summary defaults to the root cause's answer.
- **Fishbone (US-10.5)**: possible causes (`investigation_cause`, `V31`) under the six headings, which are the root cause categories above (`MAN` is shown as Manpower). It stands beside the 5 Whys: one investigation can use both, neither changes the other, and completing still needs the root cause marked in the 5 Whys. Causes are never deleted, only ruled out, and change only while the investigation is still to be done (the investigation's row is locked meanwhile). At most 100 per investigation (422 `TOO_MANY_CAUSES`). Every new status publishes `InvestigationCauseReviewed`, which the audit trail records.
- Changes carry `version` and take a row lock with a new version (like work orders), so of two changes at once the second gets 409 `STALE_VERSION`; findings and new actions lock without a version.
- Events: `RepeatFailureDetected`, `InvestigationAssigned`, `InvestigationCompleted`, `InvestigationReopened`, `InvestigationEffectivenessChecked`, `CapaActionAssigned`, `CapaActionVerified` (for notifications and the audit trail).
- Frontend: `/investigations` (list, overdue filter) and `/investigations/{id}` (fishbone, 5 Whys editor, findings, actions with start/done/verify, assign, complete, reopen, cancel); breakdown reports link to their investigation and managers can open one from a report; the dashboard shows overdue investigations to maintenance managers.

### Maintenance recommendations (US-13.1 to US-13.4)

| Endpoint | Permission | What it does |
| --- | --- | --- |
| `GET /recommendations`, `GET /recommendations/{id}` | `RECOMMENDATION_READ` | Most urgent first; filters `status`, `rule`, `priority`, `subjectId`, and `toConfirm=true` for measured results waiting for a manager; sort by `priority`, `generatedAt` or `number`. Each one carries its evidence, the decision, the work it led to and, once completed, its `effect`. |
| `GET /recommendations/summary` | `RECOMMENDATION_READ` | How many wait for a decision, how many of those are High or Critical, how many are accepted and not finished, how many results wait to be confirmed, and when the rules last ran. |
| `POST /recommendations/{id}/accept` | `RECOMMENDATION_REVIEW`, or `INVENTORY_MANAGE` for a stock recommendation | Optional note. Starts the work (see the table below); 422 `PROBLEM_ALREADY_SOLVED` when nothing is left to start. |
| `POST /recommendations/{id}/reject` | the same | Reason required. The rule stays quiet about this problem for 30 days (`workix.recommendation.quiet-after-rejection`), unless it goes away and comes back. |
| `POST /recommendations/{id}/effectiveness` | the same | Confirms whether a completed one helped: `IMPROVED`, `NO_CHANGE` or `WORSE`, with an optional note. 422 `REVIEW_NOT_READY` until it was measured. |

| Rule | Finds | Accepting it | Runs |
| --- | --- | --- | --- |
| `REPEAT_FAILURE` | The same kind of failure on one machine as often as the organization's repeat failure settings (US-10.1) | Links the open investigation, or opens one | At night and on `FailureReported` |
| `PM_OVERDUE` | Preventive maintenance overdue (due date + grace period) by more than `pmOverdueDays` (settings, default 3) | Links or creates the work order of every overdue schedule | At night |
| `CRITICAL_STOCK_LOW` | A critical spare (`spare_part.critical`, `V38`) with less available than its minimum stock | Creates a draft purchase request, or only acknowledges it when enough is on order | At night and on `CriticalStockChanged` |
| `MTBF_DECLINING` | Mean time between failures at least 20% lower than in the period before (two periods of 90 days, at least 3 failures in each) | Opens an investigation of the machine | At night |
| `MTTR_INCREASING` | Mean time to repair at least 20% higher, the same periods, at least 3 repairs in each | Opens an investigation of the machine | At night |
| `REPEATED_CORRECTIVE` | 3 corrective work orders on one machine within 60 days, cancelled ones not counted. A breakdown creates such an order too | Opens an investigation of the machine | At night |
| `HIGH_DOWNTIME_COST` | Unplanned downtime of one machine that cost more in this month, or the month before, than the monthly limit. Without a limit the rule is off | Opens an investigation of the machine | At night |

- **Lifecycle**: PENDING_REVIEW → REJECTED, or ACCEPTED → IN_PROGRESS (it has work) → COMPLETED when every work order is closed or investigation completed. When all of that work was cancelled it expires, and the rule may raise the problem again. An acknowledged stock recommendation is completed once enough is in stock. A problem that is gone before anyone decided expires.
- **Limits**: all of them are organization settings (`/settings`, `OrganizationSettingsLookup.recommendationThresholds`). MTBF, MTTR and cost are the figures of the reliability reports (`ReliabilityFigures`), so both always agree.
- **Investigations from recommendations**: trigger `RECOMMENDATION`, with a `subject` and `recommendationId` instead of a failure category and breakdowns (`V40`). A manager may cancel one. They are not in the 90-day check for similar failures (US-10.6), because the recommendation is reviewed itself.
- **Draft purchase requests**: `CriticalStockRule` calls the interface `DraftPurchaseRequests` of the inventory module (US-09.4). When the request is rejected or cancelled the recommendation expires; it is completed when enough is in stock again, not when the order is placed.
- **Did it help?** (US-13.4): `EffectivenessReviewJob` runs hourly. When the 90 days after the completion are over it compares the measure of the rule in those days with the 90 days before the problem was found, and stores both with a suggestion in `recommendation_review` (`V41`). A difference below 10% is "no change". A manager confirms the result, which may differ from the suggestion: COMPLETED → EFFECTIVENESS_REVIEWED. Settings: `workix.recommendation.effectiveness`.
- **Quiet after completion**: a rule that looks back in time does not raise the same problem again until its period no longer contains the time before the work was done.
- **One per problem**: at most one open recommendation per rule and machine or part (`uk_recommendation_organization_open`), decided under an advisory lock. While it waits its evidence follows the latest figures; from the decision on it stays as the reviewer saw it.
- **Evidence** (`jsonb`): the measured values, the limits they passed and links to up to 20 records behind them.
- **Priority**: halfway between the rule's own severity and the machine's criticality, rounded up (`Finding.priority`). A spare has no machine: it counts as High, or as Critical when none is available.
- **Nightly job**: `RecommendationJob` runs hourly (`workix.recommendation.nightly.cron`) and does each organization once a day after 02:00 in its own time zone, after the preventive work orders of 01:00. A missed night is caught up (`recommendation_run`). With the `local` profile the rules run every minute, so the demo data shows recommendations soon after the start.
- **Adding a rule**: a value in `RecommendationRule` (and in the check constraint) and a `RuleCheck` bean; the engine does the rest.
- Events: `RecommendationGenerated` and `RecommendationStatusChanged`, both in the audit trail.
- Frontend: `/recommendations` (tiles, filters, evidence in the row, accept, reject and confirm the result), `/recommendations/{id}`, and the most urgent ones on the dashboard. The spare part form has a "Critical spare" switch.

### Notifications (US-11.1, US-11.2, US-11.3)

Under `/api/v1`. Every logged-in user may call these; they only ever reach the caller's **own** notifications (someone else's is 404).

| Endpoint | What it does |
| --- | --- |
| `GET /notifications?unreadOnly=` | My notifications, newest first. |
| `GET /notifications/unread-count` | The number on the bell. |
| `POST /notifications/{id}/read` | Marks one as read; again changes nothing. |
| `POST /notifications/read-all` | `{upTo}`: marks as read what was created up to then, so one that arrives while the user clicks stays unread. |
| `GET`, `PUT /notifications/preferences` | Which types I get in the app (`inApp`) and by email (`email`). Only the types that can concern the caller's permissions are listed. A `PUT` without `email` leaves it as it is. |

| Type | Event | Who is notified (FR-11) | Email unless changed |
| --- | --- | --- | --- |
| `BREAKDOWN_REPORTED` | `FailureReported` | Users with `WORK_ORDER_MANAGE` | yes |
| `CRITICAL_BREAKDOWN` | As `CRITICAL_WORK_ORDER`, when the order repairs a breakdown; once per breakdown | Users with `REPORT_VIEW` and `FAILURE_READ` but not `WORK_ORDER_MANAGE`: the factory manager | yes |
| `WORK_ORDER_ASSIGNED` | `WorkOrderAssigned` | The newly assigned technicians | yes |
| `CRITICAL_WORK_ORDER` | `PriorityUpdated`, `PriorityOverridden`, `WorkOrderCreated` (manual orders), `WorkOrderPriorityChanged`, when the order became Critical | Users with `WORK_ORDER_MANAGE` and the lead technician | yes |
| `PREVENTIVE_ORDER_CREATED` | `WorkOrderCreated` by a schedule | Users with `MAINTENANCE_PLAN_MANAGE` | yes |
| `MAINTENANCE_OVERDUE` | `OverdueMaintenanceJob`, hourly (`workix.notification.overdue-maintenance.cron`) | Users with `MAINTENANCE_PLAN_MANAGE` | one digest a day |
| `INVESTIGATION_ASSIGNED` | `InvestigationAssigned` | The investigator | yes |
| `RECOMMENDATION_CREATED` | `RecommendationGenerated` | Users with `RECOMMENDATION_REVIEW` and `WORK_ORDER_MANAGE`; about spare parts users with `INVENTORY_MANAGE` | no |
| `LOW_STOCK` | `StockBelowMinimum` | Users with `INVENTORY_MANAGE` | critical spares only |
| `PURCHASE_REQUEST_SUBMITTED` | `PurchaseRequestStatusChanged` | Users with `PURCHASE_REQUEST_APPROVE`, except the requester | yes |
| `PURCHASE_REQUEST_DECIDED` | `PurchaseRequestStatusChanged` | The requester | yes |
| `REPORT_EXPORT` | `ReportExportFinished`, ready or failed | Whoever asked for the file | no |

- **Only after the commit** (11.1.1): the listeners are `@ApplicationModuleListener`s, so a change that rolls back notifies nobody, and an event that could not be handled is sent again. `uk_notification_source` and `uk_notification_email_source` keep it to one notification and one email per event, type and person.
- **Critical items** (11.1.3): in the app a notification about a Critical item (`critical`) is written even when the recipient turned the type off. `NotificationSender` decides this, not the client. By email every type can be turned off.
- **Low stock**: inventory publishes `StockBelowMinimum` when a part's available stock *falls to* its reorder level, not again while it stays low, and not for a part that is registered without stock.
- **Overdue**: an unfinished preventive order whose due date plus the organization's `pmGracePeriodDays` lies before today in the factory's time zone (`OverdueMaintenance` in the work order module). Each order is announced once per due date. The grace period of a single schedule (US-08.1) is not taken into account yet.
- Recipients are found by permission, never by role name. The text is stored as it was when the event happened.
- **Frontend**: `NotificationBell` in the top bar asks for the unread count every 30 seconds while the page is visible. Opening a notification marks it as read and opens its record. The gear and the user menu open `/notifications/preferences`.

**Email**

- An email is written to `notification_email` in the same transaction as the notification, and `EmailDeliveryJob` sends what waits every 15 seconds. A slow mail server never holds up a request, and nothing is lost when it is down.
- A failed email is tried again after 1, 5 and 15 minutes, 1 hour and 4 hours (`workix.email.retry-waits`). After the fifth retry it is `FAILED`, logged as an error, and the reason stays in `last_error`. Emails to somebody who was deactivated meanwhile are `SKIPPED`. Finished rows are deleted after 30 days.
- The address is looked up when the email is sent. `email/message.html` and `email/message.txt` are the templates; Thymeleaf escapes what people typed.
- **Digest** (US-11.3): from 07:00 factory time on (`workix.notification.overdue-digest.send-at`), once per maintenance manager and day, with everything that is overdue. Nothing overdue means no email.
- **Settings**: off until these are set. The `local` profile sends to Mailpit; read the emails at http://localhost:8025.

| Variable | What it is |
| --- | --- |
| `WORKIX_EMAIL_ENABLED` | `true` to send emails |
| `WORKIX_EMAIL_FROM` | The sender's address |
| `WORKIX_EMAIL_APP_URL` | Where people open Workix, for the links |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` | The SMTP server |

### Events between modules

Specification 8.3. Modules publish application events and listen with `@ApplicationModuleListener` (asynchronous, after the publishing transaction commits). The event registry saves each event in the same transaction as the business change (`event_publication`), so an event is never lost, and none is left behind when the change rolls back.

- Events are records in the publishing module's top-level package. They carry a unique `eventId`, ids and small values only: no entities, no secrets, no personal data. `ModuleEventContractTest` enforces the shape, and `ModuleEventSerializationIT` checks that every event survives the registry's JSON round trip (otherwise it would only break when it is re-sent).
- Events about one organization's data implement `OrganizationScopedEvent`; their listeners run in that organization's scope automatically, including when the event is re-sent.
- Delivery is **at least once**: a listener may receive the same event twice (after a failure or a restart). Make listeners idempotent, for example with a unique `(organization_id, source_event_id)` or a state check.
- `EventRetryJob` re-sends failed events, and deliveries cut short by a restart, once at startup and then every minute (`workix.events.retry.*`). An event is only re-sent when its last attempt is older than `min-age` (5 minutes, which must stay longer than the slowest listener). After 12 attempts it is logged as an error and left in `event_publication` for a person to handle. Completed events are deleted after 7 days.

### Scheduled jobs

Every `@Scheduled` method also needs `@SchedulerLock(name = "...", lockAtMostFor = "...", lockAtLeastFor = "...")`, so that with several instances only one runs each time (ShedLock, `shedlock` table). `SchedulingArchitectureTest` enforces this, together with unique lock names.

- The scheduled method is not `@Transactional`: it calls a transactional service, so the lock covers the whole transaction.
- A job thread has no access token, so it sees no organization's data on its own. Jobs on organization data go through every organization with `OrganizationJobs.forEach(lockName, organizationDirectory.organizationIds(), organizationId -> service.work())`: each organization runs in its own scope, and one organization's failure is logged without stopping the others. `OrganizationDirectory` (organization module) returns ids only, and only outside a request.

  ```java
  @Scheduled(cron = "${workix.maintenance.due-check.cron}")
  @SchedulerLock(name = "preventive-work-orders", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
  public void createDuePreventiveWorkOrders() {                 // not @Transactional
      OrganizationJobs.forEach("preventive-work-orders", organizations.organizationIds(),
              organizationId -> plans.createDueWorkOrders());   // @Transactional service method
  }
  ```
- Tests run with `workix.scheduling.enabled=false` and call job methods directly.

### Health checks, metrics and logs (US-01.2)

They are on a **port of their own, 9001** (`management.server.port`), need no login and must never be reachable from outside. Every other Actuator endpoint is off.

| Address | Meaning |
| --- | --- |
| `/actuator/health/liveness` | The application runs |
| `/actuator/health/readiness` | It can answer requests: started, and the database answers |
| `/actuator/prometheus` | Metrics for Prometheus |

| Metric | What it tells |
| --- | --- |
| `http_server_requests_seconds` | How long requests take, per address and status |
| `tasks_scheduled_execution_seconds` | How long each scheduled job takes, and whether it failed |
| `workix_job_organization_failures_total` | Organizations a job failed for (`OrganizationJobs` goes on with the others, so the job itself counts as successful) |
| `workix_event_publications` | Module events that have not reached their listener: `state="waiting"` or `"failed"` |
| `workix_emails_total` | Emails `sent`, `retried` and given up (`failed`) |
| `workix_security_events_total` | Logins, refused logins with the reason, refused actions, and session tokens that were used twice |

**Dashboards and alerts (US-15.2):** Prometheus collects the metrics, and Grafana shows them on two dashboards (operations and security) and sends 15 alerts by email. What each alert means and what to do: [deploy/README.md](deploy/README.md#dashboards-and-alerts). To see them for the backend on your computer:

```bash
docker compose --profile monitoring up -d      # http://localhost:3000, no login needed to look
```

Every request has an id: the caller's `X-Request-Id` header, or a new one. It is in the response header, in the audit log and on every log line of the request, also in the event listeners it causes. Each run of a scheduled job gets an id of its own. In the containers the logs are JSON, with the id in the field `requestId`; on your machine they are plain text with the id in brackets.

### Reliability, maintenance cost and the management dashboard (US-12.1, US-12.2)

Under `/api/v1/analytics`, all `REPORT_VIEW`. `from` and `to` are days in the factory's time zone, both inclusive (without them the last 30 days; at most five years; 422 `INVALID_PERIOD`). Every report except the dashboard takes `equipmentId`.

| Endpoint | What it answers |
| --- | --- |
| `GET /mttr`, `/mtbf`, `/availability` | The figure for all equipment together, what it was calculated from, and the same per equipment. |
| `GET /downtime-cost` | Planned and unplanned hours, the cost, the trend and the equipment behind it. |
| `GET /maintenance-cost` | Work completed in the period, in total and per equipment. |
| `GET /maintenance-cost/work-orders/{id}` | One work order, whatever its status. |
| `GET /dashboard` | Everything the management dashboard shows, in one answer. |

The definitions are those of FR-09 and live in `Reliability` and `ReliabilityCalculator`, which need no database; `ReliabilityCalculatorTest` checks them against numbers worked out by hand.

- **Scheduled time** follows the organization's working hours, for the time the equipment was in service (from its installation date until it was retired; without an installation date, the whole period). The settings say how many hours a weekday has, not which ones, so a part of a day counts for the same part of its hours.
- **Operating time** = scheduled time − planned downtime − unplanned downtime, never below zero. **MTBF** = operating time ÷ failures (breakdown reports with the equipment stopped); without failures it is `null` with `noFailuresInPeriod`. **MTTR** = repair time ÷ repairs (closed unplanned downtime linked to a breakdown report; the two parts of a split event are two). **Availability** = operating time ÷ (operating time + unplanned downtime) × 100.
- **Operating time from the meter** (US-12.5): with the organization setting `meterBasedOperatingTime`, the operating time of equipment whose readings cover the period is the difference between its meter readings (read through `EquipmentMeters`); for all other equipment it stays scheduled time − downtime. `operatingTimeSource` (`SCHEDULED` or `METER`) says which one each figure used. The readings cover a period when the meter was read on or before its first day and on or after its last day (`MeteredTime`), so a period that ends today needs a reading from today.
- **Downtime** is cut off at the edges of the period, and open events count up to now. **Cost** = unplanned hours × the cost per hour of the equipment, otherwise its department, otherwise the organization.
- Figures for several machines are the sums of their hours and events, divided once; they are not averages of averages.
- **Maintenance cost** = parts issued at weighted average cost, less returns, + labor hours × the labor rate. Work orders do not keep the rate of the day, so the current one applies to all.
- **Compliance** = preventive orders completed by their due date ÷ preventive orders due × 100. Cancelled orders are left out, and an unfinished order due today counts from tomorrow. **Overdue** uses the organization's `pmGracePeriodDays`; the grace period of a single schedule (US-08.1) is not taken into account yet.
- Analytics reads the other modules only through `DowntimeHistory`, `EquipmentFleet`, `WorkOrderFigures`, `OverdueMaintenance` and `InventoryFigures`.
- Frontend: `/management`. The texts behind the info icons are in `definitions.ts`; the trend has a table view with the exact numbers.

### Report files (US-12.3, US-12.4)

Under `/api/v1/reports`, all `REPORT_VIEW`. `{type}` is one of:

| Type | One row per | Filters next to the period |
| --- | --- | --- |
| `equipment-history` | Breakdown, downtime, work order and investigation, oldest first | `equipmentId` |
| `downtime` | Downtime event that touches the period, with the hours in it and their cost | `equipmentId`, `departmentId` |
| `maintenance-performance` | Piece of equipment, and one for all together: compliance, backlog, MTTR, MTBF, availability | `equipmentId` |
| `inventory-movements` | Receipt, issue, return and adjustment | `partId` |
| `capa-status` | Corrective or preventive action. Its period is about due dates; without one it has every action | `equipmentId`, `status` |

| Endpoint | What it does |
| --- | --- |
| `GET /{type}?format=csv\|pdf` | The file. 422 `REPORT_TOO_LARGE` above 50,000 rows (`workix.reports.synchronous-row-limit`). |
| `POST /exports` | `{type, format, from, to, …}`: has the file made in the background, whatever its size. At most 5 waiting per user (422 `TOO_MANY_EXPORTS`). |
| `GET /exports`, `/exports/{id}` | My exports: `PENDING`, `READY` or `FAILED`. Someone else's is 404. |
| `GET /exports/{id}/file` | Its file; 422 `EXPORT_NOT_READY` until it is there. |

- A report is a `ReportSource`: its columns, a count and its rows. `CsvReportWriter` and `PdfReportWriter` turn the rows into a file, so a new report needs no new writer. A filter a report does not have is refused (422 `REPORT_FILTER_NOT_SUPPORTED`) instead of ignored.
- The figures come from the same calculations as the pages, so a file and the dashboard agree. Moments are in the factory's time zone.
- **CSV** is RFC 4180 in UTF-8 with a byte order mark (for Excel). Typed text that starts like a formula gets an apostrophe in front, so it does not run when the file is opened.
- **PDF** (OpenPDF, version 3 because 4 needs Java 25) uses the built-in fonts, which only have Western European letters: others, such as Sinhala and Tamil, become `?`. The CSV file has all of them.
- **In the background**: `POST /exports` publishes `ReportExportRequested`, and `ReportExporter` makes the file after the commit. The export's row stays locked meanwhile, so a repeated event makes no second file, also when making it takes longer than `min-age` of the event registry. Long reports are read month by month, and files are stored in pieces of 1 MiB in `report_export_chunk`, so neither has to fit in memory and every instance can offer the file. `ReportExportFinished` tells whoever asked (`REPORT_EXPORT` notification). Both events are audited: who took which data out, and the outcome.
- `ReportExportCleanupJob` (hourly) deletes files after 7 days and marks exports that are not finished after 2 hours as failed (`workix.reports.*`).
- Frontend: `/reports` (**Export reports**). A report that is too large to download at once is prepared in the background without asking again; the list below the form shows it when it is ready.

### Module tests

Each module has a `<Module>ModuleIT` annotated with `@WorkixModuleTest`. It starts only that module (plus `shared`) against PostgreSQL, and uses a `Scenario` parameter to check the events the module publishes (`stimulate(...).andWaitForEventOfType(...)`) and consumes (`publish(...).andWaitForStateChange(...)`). See `EquipmentModuleIT` (and `SharedEventsModuleIT`) and the Javadoc of `WorkixModuleTest`. Replace other modules with `@MockitoBean`s of their public interfaces (for example `CurrentUserProvider`, `OrganizationStructure`), so the test also proves the module needs nothing else. `ModuleEventTestCoverageTest` fails while an event in a module's API, or an event a module listens to, is not used by that module's `@WorkixModuleTest`. `EventDeliveryAcrossRestartsIT` and `ScheduledJobRunsOnceIT` check, across real application restarts, that events are not lost and that a job runs only once.

### REST API

- Map controllers under `ApiPaths.V1`, for example `@RequestMapping(ApiPaths.V1 + "/equipment")`.
- Lifecycle changes are action endpoints (`POST /work-orders/{id}/start`), not free status edits.
- Validate every request with Bean Validation (`@Valid`).
- **Paging:** accept `@ParameterObject Pageable pageable` and return `PageResponse.of(page, mapper)`. Parameters are `page` (zero-based), `size` (default 20, larger values are capped at 100) and `sort` (`sort=createdAt,desc`).

  ```json
  { "content": [ ... ], "page": 0, "size": 20, "totalElements": 250, "totalPages": 13 }
  ```

### Security

- Every `/api/**` endpoint needs `Authorization: Bearer <access token>` except `POST /api/v1/auth/login`, `/refresh` and `/logout`. Missing or expired tokens get 401 `AUTHENTICATION_REQUIRED`.
- Protect endpoints with a **permission**, never a role name: `@RequiresPermission(Permission.EQUIPMENT_MANAGE)`. Users without it get 403 `ACCESS_DENIED`.
- Get the logged-in user and their organization from `CurrentUserProvider`: `currentUserProvider.require().organizationId()`. Queries are already limited to that organization (see Multi-tenancy).
- Access tokens last 15 minutes. The refresh token is an HttpOnly cookie, replaced on every refresh; reusing an old one ends the session. Five wrong passwords lock an account for 15 minutes (429 `TOO_MANY_LOGIN_ATTEMPTS`).

### Errors (RFC 9457 Problem Details)

Every error response is `application/problem+json` with a stable `code`:

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "Request validation failed.",
  "instance": "/api/v1/equipment",
  "code": "VALIDATION_FAILED",
  "errors": [ { "field": "assetCode", "message": "must not be blank" } ]
}
```

Throw these from services. Each module defines its own codes as an enum implementing `ErrorCode`.

| Exception | Status | Example |
| --- | --- | --- |
| `NotFoundException.of("Equipment", id)` | 404 | also used for another organization's records |
| `InvalidStateTransitionException` | 409 | starting a closed work order |
| `StaleVersionException` / JPA optimistic lock | 409 | `STALE_VERSION` |
| `BusinessRuleException(InventoryErrorCode.STOCK_INSUFFICIENT, ...)` | 422 | broken business rule |

Exception messages are shown to users: never put SQL, ids from other organizations or internal details in them. Unexpected errors return a generic 500 and are logged.
