import { expect, test as setup } from '@playwright/test'
import { account } from './environment.ts'

/**
 * Makes sure the account of the smoke tests exists. The first run on a new server registers its own organization, so
 * the tests never touch anybody else's data. Later runs find it again.
 */
setup('the smoke test account exists', async ({ request }) => {
  const { email, password } = account()

  // A server that was just deployed for the first time may still be getting its certificate.
  let status = 0
  await expect
    .poll(
      async () => {
        const login = await request
          .post('/api/v1/auth/login', { data: { email, password } })
          .catch(() => null)
        status = login?.status() ?? 0
        return [200, 401].includes(status)
      },
      { message: 'the API answers a login', timeout: 50_000, intervals: [1_000, 3_000, 5_000] },
    )
    .toBe(true)
  if (status === 200) {
    return
  }

  const registration = await request.post('/api/v1/organizations', {
    data: {
      organization: { name: 'Smoke tests' },
      timeZone: 'UTC',
      currency: 'LKR',
      administrator: { fullName: 'Smoke Test', email, password },
    },
  })
  expect(
    registration.status(),
    'registering the smoke test organization (409: it exists, but E2E_PASSWORD is not its password)',
  ).toBe(201)
})
