# Workix

Industrial maintenance and operations management platform: a modular monolith (Spring Boot 4.1 + Spring Modulith 2.1) with a React + TypeScript frontend and PostgreSQL 17.

```
backend/       Spring Boot application (Maven)
frontend/      React + TypeScript app (Vite, Ant Design)
compose.yaml   Local PostgreSQL 17 + Mailpit
docs/          Team documentation (access matrix)
```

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

They belong to the demo organization "Demo Factory" (UTC, USD). To try a fresh organization, open http://localhost:5173/register: it creates the organization with its own six standard roles and logs you in as its first System Administrator.

What each role may do is in [docs/access-matrix.md](docs/access-matrix.md).

## Tests

```bash
./mvnw test      # unit and module tests (*Test, *Tests), no Docker needed
./mvnw verify    # also integration tests (*IT) against PostgreSQL 17 in Testcontainers
```

`ModularityTests` fails the build if a module uses another module's internal types or if modules form a cycle. It also writes module diagrams to `backend/target/spring-modulith-docs`.

`./mvnw verify` ends with a **coverage gate**: it merges the coverage of unit and integration tests, writes a report to `backend/target/site/jacoco/index.html`, and fails when the `priority`, `inventory` or `analytics` module is below 80% line coverage (NFR-06). Each of the three is checked on its own. Do not exclude classes to pass it.

## Continuous integration

Every push to `main` and every pull request runs three GitHub Actions workflows:

| Workflow | Check name | What it does |
| --- | --- | --- |
| [Backend](.github/workflows/backend.yml) | Compile and test | `./mvnw verify`: compile, unit and module tests, integration tests against PostgreSQL 17 (Testcontainers), coverage gate; uploads the coverage report |
| [Frontend](.github/workflows/frontend.yml) | Lint, test and build | `npm ci`, lint, format check, type check, tests, production build |
| [Security](.github/workflows/security.yml) | Scan dependencies | Checks the backend's libraries (from its SBOM) and `frontend/package-lock.json` against the OSV vulnerability database; also runs every Monday |

- A failing dependency scan means a library has a known vulnerability: upgrade it. Accept one only when no fix exists, in [osv-scanner.toml](osv-scanner.toml) with a reason and an end date.
- The backend build writes the SBOM (every library the app ships) to `backend/target/classes/META-INF/sbom/application.cdx.json`; it is also inside the jar.
- Dependabot ([.github/dependabot.yml](.github/dependabot.yml)) opens weekly update pull requests for Maven, npm and the GitHub Actions, which are pinned to commit SHAs.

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
- Users are never deleted. Deactivating one revokes all their refresh tokens (their access token stays valid until it expires, at most 15 minutes) and blocks login. Identity publishes `UserDeactivated`, `UserActivated`, `UserRolesChanged` and `RoleChanged` for the audit trail.

### Equipment

- `/api/v1/equipment` is the equipment registry (US-04.1). The asset code is unique in the organization and stored in upper case. Equipment is never deleted: `POST /equipment/{id}/retire` (reason required) makes it read-only (422 `EQUIPMENT_RETIRED`) and publishes `EquipmentStatusChanged`. Edits carry the `version` they were based on (409 `STALE_VERSION`).
- The downtime cost per hour that applies comes from the equipment, then its department, then the organization default (`effectiveDowntimeCostPerHour` with its `source`). Other modules get it through `EquipmentDowntimeCost`.
- Departments and locations belong to the organization module; equipment reads them through `OrganizationStructure`, never their tables. A location filter also finds the equipment in the locations inside it.
- Categories can be listed and added (`/api/v1/equipment-categories`); editing and deactivating them, components and manual status changes come with US-04.4.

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
