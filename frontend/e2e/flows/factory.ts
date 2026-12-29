import { randomUUID } from 'node:crypto'
import {
  test as base,
  expect,
  type APIRequestContext,
  type Browser,
  type BrowserContext,
  type Locator,
  type Page,
} from '@playwright/test'

/** The people of the flows, by the code of their role. */
export type Role =
  | 'SYSTEM_ADMIN'
  | 'MAINTENANCE_MANAGER'
  | 'MAINTENANCE_TECHNICIAN'
  | 'INVENTORY_MANAGER'
  | 'FACTORY_MANAGER'
  | 'PRODUCTION_SUPERVISOR'

const NAMES: Record<Role, string> = {
  SYSTEM_ADMIN: 'Asha Admin',
  MAINTENANCE_MANAGER: 'Mala Manager',
  MAINTENANCE_TECHNICIAN: 'Tharindu Technician',
  INVENTORY_MANAGER: 'Ishara Inventory',
  FACTORY_MANAGER: 'Fathima Factory',
  PRODUCTION_SUPERVISOR: 'Sunil Supervisor',
}

/** People next to the machine use a tablet, so their part of a flow also shows that Workix works on one. */
const ON_A_TABLET: Role[] = ['MAINTENANCE_TECHNICIAN', 'PRODUCTION_SUPERVISOR']
const TABLET = { viewport: { width: 768, height: 1024 }, hasTouch: true }
const DESKTOP = { viewport: { width: 1366, height: 850 } }

interface Created {
  id: string
}

/**
 * An organization of its own for one test, with a person for every role and one machine. It is made through the API;
 * what the test is about happens in the browser.
 */
export class Factory {
  readonly machine = { id: '', assetCode: 'PRESS-01', name: 'Hydraulic press' }
  private readonly run = randomUUID()
  private readonly password = randomUUID()
  private readonly tokens = new Map<Role, string>()
  private readonly browsers: BrowserContext[] = []
  private readonly browser: Browser
  private readonly request: APIRequestContext

  constructor(browser: Browser, request: APIRequestContext) {
    this.browser = browser
    this.request = request
  }

  async build(): Promise<void> {
    const registration = await this.request.post('/api/v1/organizations', {
      data: {
        organization: { name: `Browser test ${this.run}` },
        timeZone: 'UTC',
        currency: 'LKR',
        administrator: {
          fullName: NAMES.SYSTEM_ADMIN,
          email: this.email('SYSTEM_ADMIN'),
          password: this.password,
        },
      },
    })
    expect(registration.status(), 'registering an organization').toBe(201)

    const roles = await this.get<{ content: (Created & { code: Role })[] }>(
      'SYSTEM_ADMIN',
      '/roles',
    )
    for (const role of Object.keys(NAMES) as Role[]) {
      if (role !== 'SYSTEM_ADMIN') {
        await this.post('SYSTEM_ADMIN', '/users', {
          email: this.email(role),
          fullName: NAMES[role],
          password: this.password,
          roleIds: [roles.content.find(({ code }) => code === role)!.id],
        })
      }
    }
    const machine = await this.post('SYSTEM_ADMIN', '/equipment', {
      assetCode: this.machine.assetCode,
      name: this.machine.name,
      criticality: 'HIGH',
    })
    this.machine.id = machine.id
  }

  name(role: Role): string {
    return NAMES[role]
  }

  /** Opens a browser of their own for this person and logs in, so two people can work at the same time. */
  async open(role: Role): Promise<Page> {
    const context = await this.browser.newContext(ON_A_TABLET.includes(role) ? TABLET : DESKTOP)
    this.browsers.push(context)
    const page = await context.newPage()
    await page.goto('/login')
    await page.getByLabel('Email').fill(this.email(role))
    await page.getByLabel('Password', { exact: true }).fill(this.password)
    await page.getByRole('button', { name: 'Log in' }).click()
    await expect(page).not.toHaveURL(/\/login/)
    return page
  }

  async get<T>(role: Role, path: string): Promise<T> {
    const response = await this.request.get(`/api/v1${path}`, { headers: await this.header(role) })
    expect(response.status(), `GET ${path}`).toBe(200)
    return (await response.json()) as T
  }

  async post<T = Created>(role: Role, path: string, data: object): Promise<T> {
    const headers = await this.header(role)
    const response = await this.request.post(`/api/v1${path}`, { headers, data })
    expect(response.ok(), `POST ${path}: ${response.status()}`).toBe(true)
    return (await response.json()) as T
  }

  async close(): Promise<void> {
    await Promise.all(this.browsers.map((context) => context.close()))
  }

  private email(role: Role): string {
    return `${role.toLowerCase().replaceAll('_', '.')}@${this.run}.example`
  }

  private async header(role: Role): Promise<{ Authorization: string }> {
    let token = this.tokens.get(role)
    if (!token) {
      const login = await this.request.post('/api/v1/auth/login', {
        data: { email: this.email(role), password: this.password },
      })
      expect(login.status(), `${NAMES[role]} logs in`).toBe(200)
      token = ((await login.json()) as { accessToken: string }).accessToken
      this.tokens.set(role, token)
    }
    return { Authorization: `Bearer ${token}` }
  }
}

export const test = base.extend<{ factory: Factory }>({
  factory: async ({ browser, request }, provide) => {
    const factory = new Factory(browser, request)
    await factory.build()
    await provide(factory)
    await factory.close()
  },
})

/** Picks an entry of a drop-down list by typing a part of it. */
export async function choose(page: Page, list: Locator, text: string): Promise<void> {
  await list.click()
  await list.fill(text)
  // The list is loaded again a moment after typing. A click at exactly that moment is lost, so look whether it closed.
  const entry = page.locator('.ant-select-item-option').filter({ hasText: text })
  await expect(async () => {
    if ((await list.getAttribute('aria-expanded')) === 'true') {
      await entry.click({ timeout: 5_000 })
    }
    await expect(list).toHaveAttribute('aria-expanded', 'false', { timeout: 1_000 })
  }).toPass({ timeout: 20_000 })
}

/** Types a day into a date field. */
export async function enterDay(field: Locator, day: string): Promise<void> {
  await field.fill(day)
  await field.press('Enter')
}

/** The day this many days from now, as Workix writes it. */
export function dayFromNow(days: number): string {
  return new Date(Date.now() + days * 86_400_000).toISOString().slice(0, 10)
}

export { expect }
