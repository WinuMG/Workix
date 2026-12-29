/// <reference lib="dom" />
import { AxeBuilder } from '@axe-core/playwright'
import { dayFromNow, expect, test, type Factory, type Role } from './flows/factory.ts'
import type { Page } from '@playwright/test'

// Everybody can use the main screens (US-15.3): WCAG 2.1 AA, by keyboard, and on a tablet from 768 pixels on.

interface Records {
  order: string
  failure: string
  investigation: string
  plan: string
  part: string
  purchase: string
}

/** One of every record, so that the pages have something to show. */
async function fill(factory: Factory): Promise<Records> {
  const { id } = await factory.post('INVENTORY_MANAGER', '/parts', {
    partNumber: 'SEAL-40',
    name: 'Pump seal 40 mm',
    unit: 'pcs',
    critical: true,
    minimumStock: 5,
    maximumStock: 10,
    openingQuantity: 2,
    openingUnitCost: 1250,
  })
  const supplier = await factory.post('INVENTORY_MANAGER', '/suppliers', { name: 'Seal & Sons' })
  const purchase = await factory.post('INVENTORY_MANAGER', '/purchase-requests', {
    supplierId: supplier.id,
    lines: [{ partId: id, quantity: 8, estimatedUnitCost: 1250 }],
  })
  await factory.post('INVENTORY_MANAGER', `/purchase-requests/${purchase.id}/submit`, {
    version: 0,
  })
  const plan = await factory.post('MAINTENANCE_MANAGER', '/maintenance-schedules', {
    equipmentId: factory.machine.id,
    title: 'Monthly lubrication',
    intervalValue: 1,
    intervalUnit: 'MONTHS',
    dueBasis: 'FLOATING',
    nextDueDate: dayFromNow(-2),
    needsLineShutdown: false,
    tasks: ['Lock out the main isolator', 'Grease the bearings'],
  })
  const failure = await factory.post('PRODUCTION_SUPERVISOR', '/failures', {
    equipmentId: factory.machine.id,
    failedAt: `${dayFromNow(-1)}T06:00:00Z`,
    symptoms: 'The hydraulic line burst',
    equipmentStopped: true,
    category: 'HYDRAULIC',
    // From a damage of 4 on, Workix also opens an investigation.
    severity: 4,
    productionImpact: 3,
    safetyRisk: 4,
  })

  let investigation = ''
  await expect(async () => {
    const all = await factory.get<{ content: { id: string }[] }>(
      'MAINTENANCE_MANAGER',
      '/investigations',
    )
    investigation = all.content[0].id
  }).toPass({ timeout: 30_000 })
  const orders = await factory.get<{ content: { id: string }[] }>(
    'MAINTENANCE_MANAGER',
    '/work-orders',
  )
  return {
    order: orders.content[0].id,
    failure: failure.id,
    investigation,
    plan: plan.id,
    part: id,
    purchase: purchase.id,
  }
}

const SCREENS: { role: Role; paths: (records: Records) => string[] }[] = [
  {
    role: 'PRODUCTION_SUPERVISOR',
    paths: () => ['/', '/breakdowns/new', '/downtime', '/help', '/help/production-supervisor'],
  },
  {
    role: 'MAINTENANCE_TECHNICIAN',
    paths: ({ order }) => ['/', '/my-work-orders', `/work-orders/${order}`],
  },
  {
    role: 'MAINTENANCE_MANAGER',
    paths: ({ order, failure, investigation, plan }) => [
      '/',
      '/work-orders',
      '/work-orders/new',
      `/work-orders/${order}`,
      '/maintenance-plans',
      '/maintenance-plans/new',
      `/maintenance-plans/${plan}`,
      '/failures',
      `/failures/${failure}`,
      '/investigations',
      `/investigations/${investigation}`,
      '/recommendations',
    ],
  },
  {
    role: 'INVENTORY_MANAGER',
    paths: ({ part, purchase }) => [
      '/',
      '/inventory',
      `/inventory/parts/${part}`,
      '/purchase-requests',
      '/purchase-requests/new',
      `/purchase-requests/${purchase}`,
      '/suppliers',
    ],
  },
  {
    role: 'FACTORY_MANAGER',
    paths: () => ['/', '/management', '/analytics/downtime', '/reports'],
  },
  {
    role: 'SYSTEM_ADMIN',
    paths: () => [
      '/',
      '/equipment',
      '/equipment/new',
      '/equipment/categories',
      '/admin/users',
      '/admin/roles',
      '/admin/departments',
      '/admin/employees',
      '/admin/teams',
      '/admin/locations',
      '/admin/organization',
      '/admin/audit-log',
      '/notifications/preferences',
    ],
  },
]

/** What the accessibility tool finds against WCAG 2.1 level AA, one line for each place. */
async function violations(page: Page): Promise<string[]> {
  const { violations: found } = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
    .analyze()
  return found.flatMap(({ help, nodes }) =>
    nodes.map(({ target, failureSummary }) => `${help}: ${target.join(' ')} ${failureSummary}`),
  )
}

async function check(page: Page, path: string): Promise<void> {
  expect.soft(await violations(page), `${path} for everybody`).toEqual([])
  await expect.soft(page.getByRole('heading', { level: 1 }), `${path} has one title`).toHaveCount(1)
  await expect.soft(page, `${path} is named in the browser tab`).toHaveTitle(/.+ · Workix$/)

  const rowsForTheMouseOnly = await page
    .locator('.workix-clickable-row')
    .evaluateAll((rows) => rows.filter((row) => !row.querySelector('a, button')).length)
  expect.soft(rowsForTheMouseOnly, `rows of ${path} that the keyboard cannot open`).toBe(0)

  for (const width of [768, 1024]) {
    await page.setViewportSize({ width, height: 1024 })
    await expect
      .soft(async () => {
        const wider = await page.evaluate(
          () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
        )
        expect(wider, `${path} is wider than ${width} pixels by`).toBe(0)
      })
      .toPass({ timeout: 5_000 })
  }
}

test('the pages before the login', async ({ page }) => {
  for (const path of ['/login', '/register']) {
    await page.setViewportSize({ width: 1366, height: 850 })
    await page.goto(path)
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
    await check(page, path)
  }
})

for (const { role, paths } of SCREENS) {
  test(`the screens of the ${role.toLowerCase().replace('_', ' ')}`, async ({ factory }) => {
    const records = await fill(factory)
    const page = await factory.open(role)
    for (const path of paths(records)) {
      await test.step(path, async () => {
        await page.setViewportSize({ width: 1366, height: 850 })
        await page.goto(path)
        await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
        await page.waitForLoadState('networkidle')
        await check(page, path)
      })
    }
  })
}

const DIALOGS: { role: Role; path: (records: Records) => string; button: RegExp }[] = [
  { role: 'MAINTENANCE_MANAGER', path: ({ order }) => `/work-orders/${order}`, button: /^Assign$/ },
  {
    role: 'MAINTENANCE_MANAGER',
    path: ({ investigation }) => `/investigations/${investigation}`,
    button: /^Assign$/,
  },
  { role: 'INVENTORY_MANAGER', path: ({ part }) => `/inventory/parts/${part}`, button: /^Adjust$/ },
  { role: 'INVENTORY_MANAGER', path: () => '/suppliers', button: /^New supplier$/ },
  {
    role: 'FACTORY_MANAGER',
    path: ({ purchase }) => `/purchase-requests/${purchase}`,
    button: /^Approve$/,
  },
  { role: 'SYSTEM_ADMIN', path: () => '/admin/users', button: /^New user$/ },
]

test('dialogs hold the keyboard and give it back', async ({ factory }) => {
  const records = await fill(factory)
  for (const { role, path, button } of DIALOGS) {
    await test.step(`${path(records)} ${button}`, async () => {
      const page = await factory.open(role)
      await page.goto(path(records))
      const opener = page.getByRole('button', { name: button })
      await opener.focus()
      await page.keyboard.press('Enter')
      const dialog = page.getByRole('dialog')
      await expect(dialog).toBeVisible()
      // The text of a dialog that is still fading in is too pale.
      await page.waitForFunction(() => document.getAnimations().length === 0)
      expect.soft(await violations(page), path(records)).toEqual([])

      for (let presses = 0; presses < 12; presses++) {
        await page.keyboard.press('Tab')
      }
      const stays = await dialog.evaluate((element) => element.matches(':focus-within'))
      expect.soft(stays, `${path(records)}: Tab stays in the dialog`).toBe(true)
      await page.keyboard.press('Escape')
      await expect(dialog).toBeHidden()
      await expect.soft(opener).toBeFocused()
    })
  }
})

test('a breakdown can be reported with the keyboard alone', async ({ factory }) => {
  const page = await factory.open('PRODUCTION_SUPERVISOR')
  /** Goes on with Tab until this is where the keyboard is. */
  const tabTo = async (
    role: 'link' | 'button' | 'combobox' | 'radio' | 'textbox',
    name: RegExp,
  ) => {
    const target = page.getByRole(role, { name })
    await target.first().waitFor({ state: 'attached' })
    for (let presses = 0; presses < 40; presses++) {
      const there = await target.evaluateAll((all) =>
        all.some((element) => element === document.activeElement),
      )
      if (there) {
        return
      }
      await page.keyboard.press('Tab')
    }
    throw new Error(`Tab does not reach the ${role} ${name}`)
  }

  await page.goto('/')
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
  await page.keyboard.press('Tab')
  await expect(page.getByRole('link', { name: 'Skip to the content' })).toBeFocused()
  await page.keyboard.press('Enter')
  await tabTo('button', /^Report breakdown/)
  await page.keyboard.press('Enter')

  await tabTo('combobox', /Which machine/)
  await page.keyboard.type(factory.machine.name)
  await expect(page.getByRole('option')).toHaveCount(1)
  await page.keyboard.press('Enter')
  await tabTo('radio', /./)
  await page.keyboard.press('Space')
  await tabTo('button', /Next/)
  await page.keyboard.press('Enter')
  await tabTo('radio', /./)
  await page.keyboard.press('Space')
  await tabTo('textbox', /What do you see/)
  await page.keyboard.type('Smoke from the motor')
  await tabTo('button', /Next/)
  await page.keyboard.press('Enter')
  for (const question of await page.getByRole('radiogroup').all()) {
    await expect(async () => {
      await page.keyboard.press('Tab')
      expect(await question.evaluate((group) => group.matches(':focus-within'))).toBe(true)
    }).toPass({ timeout: 10_000, intervals: [0] })
    await page.keyboard.press('Space')
  }
  await tabTo('button', /Send report/)
  await page.keyboard.press('Enter')

  await expect(page.getByText(/^Breakdown .+ reported$/)).toBeVisible()
})
