# Workix

Industrial maintenance and operations management platform: a modular monolith (Spring Boot 4.1 + Spring Modulith 2.1) with a React + TypeScript frontend and PostgreSQL 17.

```
backend/       Spring Boot application (Maven)
frontend/      React + TypeScript app (added in US-01.1.4)
compose.yaml   Local PostgreSQL 17 + Mailpit
```

## Prerequisites

- JDK 21 (`JAVA_HOME` must point to it)
- Docker Desktop (local database and Testcontainers)
- No Maven install needed: use `./mvnw` (`mvnw.cmd` on Windows)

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

Other environments supply the database through `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD`. No credentials are committed except the local-only ones in `application-local.yml`.

## Tests

```bash
./mvnw test      # unit and module tests (*Test, *Tests), no Docker needed
./mvnw verify    # also integration tests (*IT) against PostgreSQL 17 in Testcontainers
```

`ModularityTests` fails the build if a module uses another module's internal types or if modules form a cycle. It also writes module diagrams to `backend/target/spring-modulith-docs`.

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

### REST API

- Map controllers under `ApiPaths.V1`, for example `@RequestMapping(ApiPaths.V1 + "/equipment")`.
- Lifecycle changes are action endpoints (`POST /work-orders/{id}/start`), not free status edits.
- Validate every request with Bean Validation (`@Valid`).
- **Paging:** accept `@ParameterObject Pageable pageable` and return `PageResponse.of(page, mapper)`. Parameters are `page` (zero-based), `size` (default 20, larger values are capped at 100) and `sort` (`sort=createdAt,desc`).

  ```json
  { "content": [ ... ], "page": 0, "size": 20, "totalElements": 250, "totalPages": 13 }
  ```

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
