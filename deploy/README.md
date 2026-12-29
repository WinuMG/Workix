# Staging server

Every merge to `main` is tested, built into images, deployed here and tried out with browser tests ([delivery.yml](../.github/workflows/delivery.yml)). This page is for the person who sets up and looks after the server.

```
internet ── 80/443 ── frontend (Caddy: HTTPS, web app) ── /api ── backend ── postgres
                                                                       ├──── mailpit (catches every email)
                                                          prometheus ──┘ ◄── grafana (dashboards and alerts)
```

Only the web server is public. Staging never sends email to real people, and the demo users of local development do not exist here.

## Set up a server (once)

You need a Linux server (2 CPUs and 4 GB of memory are enough) and a domain name whose DNS record points at it.

1. Install [Docker Engine with the Compose plugin](https://docs.docker.com/engine/install/) and open ports 22, 80 and 443 in the firewall, nothing else.
2. Create the user that deploys, and its folder:

   ```bash
   sudo useradd --create-home --shell /bin/bash --groups docker deploy
   sudo install -d -o deploy -g deploy -m 750 /opt/workix
   ```

   Whoever can log in as this user controls the server, because Docker gives that much power. Use its key for nothing else.
3. Create a key pair for the pipeline on your own computer and add the public half to `/home/deploy/.ssh/authorized_keys`:

   ```bash
   ssh-keygen -t ed25519 -N '' -C workix-staging -f staging_key
   ```
4. Copy [.env.example](.env.example) to `/opt/workix/.env`, fill it in, and make it private: `chmod 600 /opt/workix/.env`, owned by `deploy`.
5. Add these in GitHub under Settings > Secrets and variables > Actions:

   | Name | Kind | Value |
   | --- | --- | --- |
   | `STAGING_HOST` | Variable | The domain name. **Deployments start once this exists**, so add it last |
   | `STAGING_USER` | Variable | Only if the user is not `deploy` |
   | `STAGING_SSH_KEY` | Secret | The private key, the whole file |
   | `STAGING_KNOWN_HOSTS` | Secret | The output of `ssh-keyscan -t ed25519 <domain>`. Compare its fingerprint with the server's own: `ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub` |
   | `STAGING_SMOKE_EMAIL`, `STAGING_SMOKE_PASSWORD` | Secret | The browser tests' own account, at least 12 characters for the password. The first run registers it |

6. Run the **Delivery** workflow by hand, or merge something.

## What a deployment does

[deploy.sh](deploy.sh) saves the database, starts the new version and waits until every part reports healthy. If that takes longer than 5 minutes or fails, it starts the previous version again and the pipeline run turns red.

The database is **not** put back when a version is rolled back: migrations must work with the version before them (specification 15).

## Everyday tasks

Log in as `deploy` and go to `/opt/workix`. Compose needs to know the version:

```bash
export WORKIX_VERSION=$(cat .version) COMPOSE_FILE=compose.staging.yaml
```

| Task | Command |
| --- | --- |
| What is running | `docker compose ps` |
| Logs | `docker compose logs -f backend` |
| Everything about one request | `docker compose logs --no-log-prefix backend \| grep '<X-Request-Id of the response>'` |
| Health | `docker compose exec backend wget -qO- http://127.0.0.1:9001/actuator/health` |
| Metrics | `docker compose exec backend wget -qO- http://127.0.0.1:9001/actuator/prometheus` |
| Read the caught emails | On your computer: `ssh -L 8025:127.0.0.1:8025 deploy@<domain>`, then open http://localhost:8025 |
| Open the dashboards | On your computer: `ssh -L 3000:127.0.0.1:3000 deploy@<domain>`, then open http://localhost:3000 and log in as `admin` with `WORKIX_GRAFANA_PASSWORD` |
| Check that the monitoring works | `bash monitoring/check.sh` (needs `jq`) |
| Go back to an older version | Re-run the Delivery run of that commit in GitHub |
| Go back to the previous version, without GitHub | `./deploy.sh <commit>`; the images of the version before are kept on the server |

## Dashboards and alerts

Prometheus reads the backend's numbers every 15 seconds and keeps them for 30 days. Grafana shows them and sends an email when something is wrong. Neither is reachable from the internet.

| Dashboard | Answers |
| --- | --- |
| **Workix operations** | Is it working? Is it fast? Did a job fail, does an event wait, was an email given up? |
| **Workix security** | How many logins, refused logins and refused actions are there, and was a session used twice? |

An alert goes to `WORKIX_ALERT_EMAIL` when it starts, every 12 hours while it lasts, and once more when it is over. On staging it ends in the mail catcher. Each email says what is wrong and what to do first.

| Alert | It means |
| --- | --- |
| **Workix is not answering** | The backend has not answered for 2 minutes |
| **Requests are failing** | More than 2% of the requests end with an error |
| Workix is slow | One in twenty requests has taken longer than half a second for 10 minutes |
| Errors in the log | The backend wrote an error to its log |
| Requests wait for the database | All database connections are in use |
| The disk is nearly full | Less than 10% is free |
| **A background job failed** | For all organizations or for some of them |
| **Background jobs have stopped** | Not even the job that runs every minute has run |
| **Events could not be delivered** | A notification, an audit entry or automatic work is missing |
| Events are piling up | More than 20 have waited for 10 minutes |
| **Emails were given up** | Not delivered after 6 attempts |
| Emails cannot be delivered | The mail server is probably not reachable |
| **A login session may be stolen** | Somebody used a session that was already replaced. Workix ended it |
| Many logins are refused | More than 20 in 10 minutes |
| Many actions are refused | More than 30 in 10 minutes, because the person has no permission |

Bold ones need somebody at once, the others the same day. Who did what is never in the numbers: that is in the audit log of Workix.

Dashboards and alerts are files in [monitoring/](monitoring/), so changes made in Grafana are gone after the next deployment. To change one, start Grafana on your own computer (see the README of the project), save the dashboard there as JSON and commit the file.

## Restore a database

Restore a saved database (this **replaces** what is there now):

```bash
docker compose stop backend
docker compose exec postgres dropdb -U workix workix
docker compose exec postgres createdb -U workix workix
docker compose exec -T postgres pg_restore -U workix -d workix --exit-on-error < backups/<file>.dump
docker compose start backend
```

The last 7 dumps are kept, on the same server. They protect against a bad deployment, not against losing the server.
