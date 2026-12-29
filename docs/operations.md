# Operations

For the person who looks after a running Workix. Setting up a server, the daily commands and the list of alerts are in [Deployment](../deploy/README.md). This page says what to do when something is wrong, and what needs care from time to time.

All commands run on the server, as the user `deploy`, after:

```bash
cd /opt/workix
export WORKIX_VERSION=$(cat .version) COMPOSE_FILE=compose.staging.yaml
sql() { docker compose exec -T postgres psql -U workix -d workix -c "$1"; }
```

## Where to look first

1. **The dashboard "Workix operations"**: "Needs attention now" lists what is wrong at this moment.
2. **The log**, errors only: `docker compose logs --no-log-prefix --since 1h backend | grep '"level":"ERROR"'`
3. **One request of one person**: the message about an unexpected error shows a number. Search the log for it: `docker compose logs --no-log-prefix backend | grep '<number>'`

The log names records by their id and never contains passwords or tokens.

## When an alert arrives

### Workix is not answering

1. `docker compose ps`: is `backend` or `postgres` not "healthy"?
2. `docker compose logs --tail 100 backend`: the last lines say why it stopped.
3. `docker compose up -d --wait` starts what is not running.
4. Did it begin with a new version? Go back: `./deploy.sh <commit before>`.

### Requests are failing, or errors in the log

The table "Requests that failed" names the addresses. Find one of them in the log, with its error. If it began with a new version, go back first and look for the cause afterwards.

### Workix is slow, or requests wait for the database

"Slowest requests" names the addresses. What the database is busy with:

```bash
sql "select now() - query_start as since, state, left(query, 100) as query from pg_stat_activity where state <> 'idle' and pid <> pg_backend_pid() order by 1 desc"
```

After a large import: `sql "analyze"`.

### The disk is nearly full

`df -h /` and `docker system df` show what takes the space. `docker image prune --all --force` deletes images that nothing uses, but then also the one of the version before, which a quick way back needs. Old dumps are in `backups/`. **Never** run `docker volume prune`: the database is a volume.

### A background job failed, or jobs have stopped

"Background jobs" shows which one. The next run catches up on what was missed, so usually only the cause in the log matters. If no job runs at all, restart the backend: `docker compose restart backend`. If one job never starts, look at its lock:

```bash
sql "select name, locked_at, lock_until from shedlock order by name"
```

A lock whose `lock_until` is in the past does not block anything.

### Events could not be delivered

One part of Workix could not be told what happened: a message, an audit entry or an automatic step is missing. After 12 attempts Workix stops trying.

```bash
sql "select id, split_part(event_type, '.', -1) as event, listener_id, publication_date from event_publication where status = 'FAILED' and completion_attempts >= 12"
```

The log has the reason under the same id. Remove the cause, often with a new version, then let Workix try again. It does so within a few minutes:

```bash
sql "update event_publication set completion_attempts = 0 where status = 'FAILED' and completion_attempts >= 12"
```

Never delete such a row: the event would be lost.

### Emails were given up, or cannot be delivered

```bash
sql "select status, last_error, count(*) from notification_email where status <> 'SENT' group by 1, 2"
```

One address: it is probably wrong. An administrator corrects it under **Users**. All of them: the mail server is the problem. When it works again, send what was given up once more:

```bash
sql "update notification_email set status = 'PENDING', attempts = 0, next_attempt_at = now() where status = 'FAILED'"
```

### A login session may be stolen

Workix has already ended the session. In the audit log of the organization, the entry about the reused session says whose it was. Talk to that person: did they copy a browser profile, or is it not them? If in doubt, deactivate the user.

### Many logins or actions are refused

"Why logins were refused" tells a forgotten password (one person, "Wrong password") from guessing ("Unknown email", many of them). An account locks itself for 15 minutes after five wrong passwords, so guessing is slow. If it goes on, block the address in the firewall. The audit log shows it for people who have an account; the log of the web server (`frontend`) shows it for everybody. Many refused actions usually mean that a role lacks a permission.

## What needs care

| How often | What |
| --- | --- |
| Every week | Look at both dashboards for a minute. Merge the updates Dependabot proposes |
| Every week | **Copy the newest file from `backups/` to another place.** The dumps on the server do not help when the server is lost |
| Every month | Install the updates of the operating system and restart the server. Everything starts again by itself |
| Twice a year | Restore a dump into an empty database and log in. A backup nobody has tried is a hope |

A backup at any time:

```bash
docker compose exec -T postgres pg_dump -U workix -Fc workix > backups/$(date -u +%Y%m%dT%H%M%SZ).dump
```

Each deployment keeps only the 7 newest files in that folder.

## Change a password or key

| What | How | What people notice |
| --- | --- | --- |
| Key for the logins | New value for `WORKIX_JWT_SECRET` in `.env`, then `docker compose up -d backend` | Everybody logs in again |
| Database password | `sql "alter user workix password '<new>'"`, the same value for `WORKIX_DB_PASSWORD` in `.env`, then `docker compose up -d backend` | A minute without Workix |
| Password of Grafana | In Grafana, under the profile of `admin`; the same value in `.env`, because `monitoring/check.sh` uses it | Nothing |
| Key of the pipeline | New key pair as in [Deployment](../deploy/README.md#set-up-a-server-once), then remove the old line from `authorized_keys` | Nothing |

Workix has no function to reset a person's password yet. An administrator deactivates the user and creates a new one.

## A server for real work

The staging server is made for trying things out. Before a factory depends on Workix, change this:

- **A real mail server.** Set `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME` and `SPRING_MAIL_PASSWORD` for the backend, `GF_SMTP_*` for Grafana, and leave out `mailpit`. Until then no email reaches anybody.
- **Alerts to people.** Set `WORKIX_ALERT_EMAIL` to an address that somebody reads.
- **Backups every night**, copied to another place.
- **A bigger server**: 4 CPUs and 8 GB of memory for the amount of data in the [speed test](../performance/README.md).
- **No registration by strangers**, if only your own organization shall use it: `POST /api/v1/organizations` is open to everybody.
