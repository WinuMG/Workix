# Speed test

Shows that Workix stays fast with the amount of data a large factory collects in three years (requirement NFR-04):

| What | Limit, for 95 of 100 requests |
| --- | --- |
| Every list and every detail page | less than 500 ms |
| Every dashboard | less than 2 seconds |

The limits apply to **each** request on its own, so a slow one cannot hide behind many fast ones. The test fails if a single one is over its limit or answers with an error.

| File | Purpose |
| --- | --- |
| [reference-data.sql](reference-data.sql) | Fills one organization with 5,000 machines, 200,000 work orders and everything that belongs to them |
| [speed-test.js](speed-test.js) | 20 people who open lists, records and dashboards for 3 minutes ([k6](https://k6.io)) |

## Run it

You need Docker, the backend and [k6](https://grafana.com/docs/k6/latest/set-up/install-k6/). Use a separate database: the data is not meant to be mixed with your own, and it is easiest to delete as a whole.

```bash
# 1. A database of its own, next to the one you develop with
WORKIX_DB_PORT=55432 docker compose -p workix-speed up -d postgres

# 2. The backend with that database. The local profile creates the demo users.
cd backend
WORKIX_DB_PORT=55432 SERVER_PORT=8091 SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run

# 3. The reference data, in another terminal (about 2 minutes)
docker compose -p workix-speed exec -T postgres \
  psql -U workix -d workix -v owner=admin@workix.local < performance/reference-data.sql

# 4. The test
API_URL=http://localhost:8091 k6 run performance/speed-test.js

# 5. Delete the database again
docker compose -p workix-speed down -v
```

`PEOPLE` and `DURATION` change the load, `EMAIL_DOMAIN` and `PASSWORD` the users. The test only reads, so it can be repeated on the same data. Run it once to warm up and use the second result: the first minutes after a start are always slower.

Run it again after a change to a query, an index or a dashboard. It is not part of the pipeline, because the shared computers there are not equally fast from one day to the next.

## Results

Measured on 29 December 2026 on a laptop (16 threads, 16 GB of memory) that ran the database, the backend with 1 GB of memory, the test itself and other programs at the same time. A server that does nothing else should be faster.

20 people, about 21 requests per second. All values are for 95 of 100 requests; "now" is the slower of two runs one after the other, and both were within every limit.

| Request | Limit | Before | Now |
| --- | --- | --- | --- |
| Management dashboard, 1 year | 2,000 ms | **4,700 ms** | 1,640 ms |
| Maintenance cost, 1 year | 2,000 ms | **3,920 ms** | 1,030 ms |
| Availability, 1 year | 2,000 ms | 1,220 ms | 858 ms |
| Time between failures, 1 year | 2,000 ms | 1,100 ms | 813 ms |
| Management dashboard, 30 days (what opens first) | 2,000 ms | 602 ms | 391 ms |
| Work orders, last page | 500 ms | **904 ms** | 176 ms |
| Work orders of a technician | 500 ms | 499 ms | 164 ms |
| Audit log, last page | 500 ms | 491 ms | 250 ms |
| Work orders, search in the title | 500 ms | 366 ms | 164 ms |
| Every other list and detail page | 500 ms | up to 385 ms | up to 174 ms |

The management dashboard over a whole year has the least room left. If it gets near its limit, that is the first place to look.

## What made the difference

- **Indexes for the parts of a record** ([V44](../backend/src/main/resources/db/migration/V44__shared_add_indexes_for_large_organizations.sql)). Opening one work order used to read the whole table of tasks, notes and hours.
- **A page of a list is found first, then read.** The database picks the 20 ids from the index and loads only those rows, instead of loading and sorting everything before them.
- **The dashboard reads only the numbers it shows**, not whole work orders.
- **Searching in titles** uses an index for text in the middle of a word (`pg_trgm`).
- **No just-in-time compilation in PostgreSQL** for this application: it took longer to prepare a query than to run it.
