# Architecture

Workix is **one backend application made of separate modules** (a modular monolith), a web app, and one PostgreSQL database. One application is easy to run for a small team; the modules keep the parts apart, so that one of them could become a service of its own later.

## The parts at run time

```mermaid
flowchart LR
    people([People, on a computer or tablet]) -- HTTPS --> caddy[Web server<br>Caddy + web app]
    caddy -- /api --> backend[Backend<br>Spring Boot]
    backend --> db[(PostgreSQL)]
    backend -- SMTP --> mail[Mail server]
    prometheus[Prometheus] -- metrics, port 9001 --> backend
    grafana[Grafana] --> prometheus
    grafana -- alerts --> mail
```

| Part | Does | Built with |
| --- | --- | --- |
| Web app (`frontend/`) | All screens. Knows nothing the API does not tell it | React, TypeScript, Ant Design, TanStack Query |
| Web server | HTTPS, serves the web app, passes `/api` on. The only part that is open to the internet | Caddy |
| Backend (`backend/`) | All rules, permissions, calculations and scheduled jobs | Java 21, Spring Boot, Spring Modulith |
| Database | All data, also the waiting events and emails | PostgreSQL 17, Flyway |
| Monitoring (`deploy/monitoring/`) | Dashboards and alerts | Prometheus, Grafana |

There is no message broker, cache or search server. PostgreSQL does these jobs well enough for this size (see [the speed test](../performance/README.md)), and every further part would need somebody to look after it.

## The modules of the backend

Each module is a package below `com.workix`. Only its top-level package can be used by the others; the test `ModularityTests` fails when a module reaches into another one or when two depend on each other.

| Module | Responsible for |
| --- | --- |
| `identity` | Login, users, roles, permissions |
| `organization` | Organizations, departments, locations, maintenance teams, settings |
| `equipment` | Machines, their components, categories and meter readings |
| `workorder` | Work orders from open to closed, assignments, hours, checklists |
| `priority` | The priority score and how it was calculated |
| `inventory` | Parts, stock, reservations, suppliers, purchase requests |
| `maintenance` | Preventive maintenance plans, and the work orders they create |
| `failureanalysis` | Breakdown reports, downtime, investigations and their actions |
| `analytics` | Key figures, dashboards, report files |
| `recommendation` | Rules that suggest what to do next |
| `notification` | Messages in the app and by email |
| `audit` | Who did what, and when |
| `shared` | Technical basics every module uses. No business rules |

An arrow means "uses":

```mermaid
flowchart TD
    recommendation --> analytics & maintenance & failureanalysis & inventory
    notification --> failureanalysis & inventory & workorder
    analytics --> failureanalysis & inventory
    maintenance --> priority
    failureanalysis --> priority
    priority --> workorder
    inventory --> workorder
    workorder --> equipment
    equipment --> organization
    organization --> identity
```

To keep it readable, the picture leaves out arrows that go further down than the next step, and `audit`, which listens to everybody. Every `./mvnw test` writes exact diagrams to `backend/target/spring-modulith-docs`.

## How modules work together

1. **They ask each other** through a public service, when the answer is needed at once. Example: the inventory asks whether a work order is still open before it hands out a part.
2. **They tell each other** with an event, when something has happened and others may react. The event is saved in the same transaction as the change, and delivered after it. So nothing is lost if the application stops in between, and a slow listener never keeps a person waiting.

What happens when somebody reports a breakdown:

```mermaid
sequenceDiagram
    actor supervisor as Production supervisor
    participant failure as failureanalysis
    participant workorder
    participant priority
    participant others as notification, audit, recommendation
    supervisor->>failure: report the breakdown
    failure->>workorder: create the repair order
    workorder->>priority: calculate its priority
    failure-->>supervisor: "WO-000042 was created"
    failure-)others: event FailureReported
    Note over others: message to the maintenance managers,<br>entry in the audit log,<br>check for a repeat failure
```

An event can arrive twice after a failure, so every listener checks whether it has already done its work. An event that fails is delivered again every minute for a while, and then waits for a person: [Operations](operations.md#events-could-not-be-delivered).

## Rules that hold everywhere

| Rule | How it is enforced |
| --- | --- |
| **An organization never sees another one's data** | The organization comes only from the login token. Hibernate adds it to every query. `TenantIsolationIT` tries every endpoint as a stranger |
| **Everybody can do only what their job needs** | Every endpoint names the permission it needs. The web app hides what is not allowed, but the backend decides |
| **Two people never overwrite each other** | Every change says which version it is based on. The later one gets the answer 409 and reloads |
| **The past does not change** | Audit entries, stock movements and priority calculations are only ever added |
| **The document of the API is right** | The tests compare every request and answer with it |

Logins: a short-lived access token (15 minutes) and a refresh token in a cookie that scripts cannot read. Each refresh token works once; if one is used a second time, somebody may have copied it, and the whole session ends.

## Scheduled jobs

They run inside the backend. A lock in the database makes sure that only one instance runs a job at a time. Jobs that depend on the time of day start every hour and look for the organizations where that time has come, because factories can be in different time zones.

| Job | When |
| --- | --- |
| Deliver events again | Every minute |
| Send emails | Every 15 seconds |
| Create preventive work orders | From 01:00, factory time |
| Look for recommendations | From 02:00, factory time |
| Email the overview of overdue maintenance | From 07:00, factory time |
| Warn about overdue maintenance, update priorities, check whether fixes and recommendations worked, delete old files and emails | Hourly |

## The web app

- One folder per subject (`workorders`, `inventory`, …). `admin/ui` holds the parts every page is made of: page header, list card, number tile, status pill. Use them, so that every page looks and works the same.
- Colors and spacing are set once, in `app/theme.ts` and `index.css`.
- Data comes from the API through TanStack Query, which also decides when to load it again. Nothing about the login is stored in the browser except the cookie.
- Every page has one main heading (`PageTitle`), which also names the browser tab. Icons are silent for screen readers unless they get a label (`admin/ui/icons`). `npm run e2e:a11y` checks the main screens against WCAG 2.1 AA.

## Decisions, and what they cost

| Decision | Why | The price |
| --- | --- | --- |
| One application instead of many services | A small team can build, test and run it | All of it is deployed together |
| Events in the database instead of a message broker | Saved together with the change, nothing more to run | Up to a few seconds until others react |
| All organizations in one database, told apart by a column | One migration, one backup | A single missing filter would be serious, hence the automatic filter and its tests |
| Figures are calculated when somebody opens them | Always up to date, nothing to rebuild | Needs the right indexes: measure with the [speed test](../performance/README.md) after changing a query |
| Large reports are made in the background | A page never waits for minutes | The person comes back for the file |
