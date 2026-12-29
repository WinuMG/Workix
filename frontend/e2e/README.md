# Browser tests

They use a running Workix the way people do, in a real browser. There are two kinds:

| Command             | What it shows                                                                                           | Where it runs                                                                    |
| ------------------- | ------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------- |
| `npm run e2e`       | Workix is up: logging in, the main pages on a desktop and a phone, health and metrics are not public    | Every pull request, and staging after each deployment                            |
| `npm run e2e:flows` | The five critical flows work from beginning to end, with several people who hand the work to each other | Every pull request. Not on staging: each run would leave five more organizations |

Install the browser once with `npx playwright install chromium`.

## Smoke tests

```bash
E2E_BASE_URL=http://localhost:5173 E2E_EMAIL=smoke@workix.example E2E_PASSWORD='<at least 12 characters>' npm run e2e
```

| Variable                    | Meaning                                                                                     |
| --------------------------- | ------------------------------------------------------------------------------------------- |
| `E2E_BASE_URL`              | Where Workix runs. Default: `https://localhost`                                             |
| `E2E_EMAIL`, `E2E_PASSWORD` | The tests' own account. The first run registers it with its own organization, "Smoke tests" |

## The five critical flows

| File                                                   | Flow                                                                                           |
| ------------------------------------------------------ | ---------------------------------------------------------------------------------------------- |
| [breakdown.spec.ts](flows/breakdown.spec.ts)           | A breakdown is reported, repaired, verified and closed                                         |
| [preventive.spec.ts](flows/preventive.spec.ts)         | A maintenance plan creates its work order by itself; closing it plans the next one             |
| [parts.spec.ts](flows/parts.spec.ts)                   | Parts are reserved, issued and returned; closing the order releases the rest                   |
| [investigation.spec.ts](flows/investigation.spec.ts)   | A repeat failure is investigated with the 5 Whys, and an action removes the cause              |
| [recommendation.spec.ts](flows/recommendation.spec.ts) | A critical spare runs out, the recommendation is accepted and its purchase request is approved |

Each test registers an organization of its own with one person per role, so the tests need no preparation and never meet each other's data. Technicians and supervisors work on a tablet of 768 pixels, everybody else on a desktop.

The backend must create preventive work orders more often than once an hour, or that flow waits in vain. With the container images, add [compose.flows.yaml](compose.flows.yaml). With a backend on your computer:

```bash
WORKIX_MAINTENANCE_PREVENTIVE_CRON='*/15 * * * * *' WORKIX_MAINTENANCE_PREVENTIVE_RUNAT=00:00 \
  SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run        # in backend/
E2E_BASE_URL=http://localhost:5173 npm run e2e:flows         # in frontend/, next to npm run dev
```

If a test fails, `npx playwright show-report` shows the step that failed and what each person saw at that moment.
