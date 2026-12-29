# Browser smoke tests

A few quick tests in a real browser that show a running Workix works: logging in, opening the main pages on a desktop and a phone, and that health and metrics are not public. The pipeline runs them against every pull request's images and against staging after each deployment.

```bash
npx playwright install chromium      # once
E2E_BASE_URL=http://localhost:5173 E2E_EMAIL=smoke@workix.example E2E_PASSWORD='<at least 12 characters>' npm run e2e
```

| Variable                    | Meaning                                                                                     |
| --------------------------- | ------------------------------------------------------------------------------------------- |
| `E2E_BASE_URL`              | Where Workix runs. Default: `https://localhost`                                             |
| `E2E_EMAIL`, `E2E_PASSWORD` | The tests' own account. The first run registers it with its own organization, "Smoke tests" |
