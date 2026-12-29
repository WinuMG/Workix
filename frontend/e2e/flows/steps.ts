import { choose, expect, type Factory } from './factory.ts'
import type { Locator, Page } from '@playwright/test'

/** Steps that several flows share. They read like the user guide: who clicks what. */

/** A panel of a page, by its title. */
export function panel(page: Page, title: string): Locator {
  return page
    .locator('.ant-card')
    .filter({ has: page.locator('.ant-card-head-title', { hasText: title }) })
}

/** The manager gives the work order that is open to the technician. */
export async function assignTechnician(manager: Page, factory: Factory): Promise<void> {
  await manager.getByRole('button', { name: /\bAssign$/ }).click()
  const dialog = manager.getByRole('dialog')
  await choose(
    manager,
    dialog.getByLabel('Lead technician'),
    factory.name('MAINTENANCE_TECHNICIAN'),
  )
  await dialog.getByRole('button', { name: 'Assign', exact: true }).click()
  await expect(dialog).toBeHidden()
}

/** The technician finds the job on their own list and starts it. */
export async function startWork(technician: Page, title: string | RegExp): Promise<void> {
  await technician.goto('/my-work-orders')
  await technician.getByRole('link', { name: title }).click()
  await technician.getByRole('button', { name: 'Start work' }).click()
  await expect(technician.getByRole('button', { name: 'Put on hold' })).toBeVisible()
}

/** The technician writes down the hours and what was done. Every task of the checklist gets the answer "Done". */
export async function completeWork(
  technician: Page,
  { tasks = [], notes }: { tasks?: string[]; notes: string },
): Promise<void> {
  await technician.getByRole('button', { name: 'Complete work' }).click()
  await expect(technician.getByRole('heading', { name: /^Complete WO-/ })).toBeVisible()
  for (const task of tasks) {
    const results = technician.getByRole('radiogroup', { name: `Result of ${task}` })
    await results.getByText('Done', { exact: true }).click()
    await expect(results.getByRole('radio', { name: 'Done', exact: true })).toBeChecked()
    await expect(results.getByRole('radio', { name: 'Done', exact: true })).toBeEnabled()
  }
  await technician.getByLabel('Hours', { exact: true }).fill('1.5')
  await technician.getByRole('button', { name: 'Add hours' }).click()
  await expect(technician.getByRole('button', { name: 'Remove hours' })).toBeVisible()
  await technician.getByLabel('Work notes').fill(notes)
  const parts = technician.getByLabel('Parts used')
  if ((await parts.inputValue()) === '') {
    await parts.fill('None')
  }
  await technician.getByRole('button', { name: 'Complete work order' }).click()
  await expect(technician.getByText(/^Completed on /)).toBeVisible()
}

/** The manager checks the finished work and closes the order. */
export async function verifyAndClose(manager: Page): Promise<void> {
  await manager.reload()
  await manager.getByRole('button', { name: 'Verify and close' }).click()
  const dialog = manager.getByRole('dialog')
  await dialog.getByRole('button', { name: 'Verify and close' }).click()
  await expect(dialog).toBeHidden()
  await expect(manager.getByText(/^Verified by /)).toBeVisible()
}
