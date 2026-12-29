import { expect, test, type Page } from '@playwright/test'
import { account } from './environment.ts'

/** Pages an administrator can open, with the heading each one must show. */
const PAGES = [
  { path: '/equipment', heading: 'Equipment' },
  { path: '/admin/users', heading: 'Users' },
  { path: '/admin/roles', heading: 'Roles' },
  { path: '/admin/organization', heading: 'Organization' },
  { path: '/admin/audit-log', heading: 'Audit log' },
  { path: '/notifications/preferences', heading: 'Notification settings' },
]

async function logIn(page: Page): Promise<void> {
  const { email, password } = account()
  await page.goto('/login')
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password', { exact: true }).fill(password)
  await page.getByRole('button', { name: 'Log in' }).click()
  await expect(page).not.toHaveURL(/\/login/)
}

test('the API answers, and refuses requests without a login', async ({ request }) => {
  const response = await request.get('/api/v1/equipment')
  expect(response.status()).toBe(401)
  expect(await response.json()).toMatchObject({ code: 'AUTHENTICATION_REQUIRED' })
  expect(response.headers()['x-request-id']).toBeTruthy()
})

test('health and metrics are not open to the public', async ({ request }) => {
  for (const path of ['/actuator/health', '/actuator/prometheus', '/api/actuator/prometheus']) {
    const body = await (await request.get(path)).text()
    expect(body, path).not.toContain('jvm_memory')
    expect(body, path).not.toContain('"status":"UP"')
  }
})

test('a wrong password is refused with a message', async ({ page }) => {
  await page.goto('/login')
  // Nobody has this address, so no account gets locked.
  await page.getByLabel('Email').fill('nobody@workix.example')
  await page.getByLabel('Password', { exact: true }).fill('not-the-password')
  await page.getByRole('button', { name: 'Log in' }).click()
  await expect(page.getByRole('alert')).toBeVisible()
  await expect(page).toHaveURL(/\/login/)
})

test('the main pages open without errors', async ({ page }) => {
  await logIn(page)
  const problems: string[] = []
  page.on('pageerror', (error) => problems.push(`${page.url()}: ${error.message}`))
  page.on('console', (message) => {
    if (message.type() === 'error') problems.push(`${page.url()}: ${message.text()}`)
  })
  page.on('response', (response) => {
    if (response.status() >= 500) problems.push(`${response.status()} ${response.url()}`)
  })

  await expect(page.getByRole('heading').first()).toBeVisible()
  for (const { path, heading } of PAGES) {
    // A full page load each time: it also shows that the login survives one, and that the web server knows the address.
    await page.goto(path)
    await expect(page.getByRole('heading', { name: heading }).first()).toBeVisible()
    await page.waitForLoadState('networkidle')
  }
  expect(problems).toEqual([])
})
