import { choose, dayFromNow, expect, test, type Factory } from './factory.ts'
import { panel } from './steps.ts'

/** The third failure of one kind within 30 days opens an investigation. */
async function breakDownThreeTimes(factory: Factory): Promise<void> {
  for (const daysAgo of [9, 5, 1]) {
    await factory.post('PRODUCTION_SUPERVISOR', '/failures', {
      equipmentId: factory.machine.id,
      failedAt: `${dayFromNow(-daysAgo)}T06:00:00Z`,
      symptoms: 'Pressure drops while the press closes',
      equipmentStopped: false,
      category: 'HYDRAULIC',
      severity: 2,
      productionImpact: 2,
      safetyRisk: 1,
    })
  }
}

test('a repeat failure is investigated and its cause removed', async ({ factory }) => {
  await breakDownThreeTimes(factory)
  const cause = 'The oil filter is not part of any maintenance plan'
  const action = 'Add the oil filter to the monthly maintenance plan'

  const manager = await factory.open('MAINTENANCE_MANAGER')
  await test.step('the manager finds the investigation Workix opened and assigns it', async () => {
    const row = manager.getByRole('row', { name: /INV-\d+/ })
    await expect(async () => {
      await manager.goto('/investigations')
      await expect(row).toBeVisible({ timeout: 3_000 })
    }).toPass({ timeout: 30_000 })
    await row.getByRole('link').first().click()
    await expect(manager.getByText('Repeat failure: 3 in 30 days')).toBeVisible()
    await manager.getByRole('button', { name: /\bAssign$/ }).click()
    const dialog = manager.getByRole('dialog')
    await choose(manager, dialog.getByLabel('Investigator'), factory.name('MAINTENANCE_TECHNICIAN'))
    await dialog.getByRole('button', { name: 'Assign', exact: true }).click()
    await expect(dialog).toBeHidden()
  })

  const technician = await factory.open('MAINTENANCE_TECHNICIAN')
  await test.step('the technician asks why until the root cause is clear', async () => {
    await technician.goto(new URL(manager.url()).pathname)
    await technician.getByLabel('Answer 1').fill('The oil filter was blocked')
    await technician.getByRole('button', { name: 'Ask why again' }).click()
    await technician.getByLabel('Why 2', { exact: true }).fill('Why was it blocked?')
    await technician.getByLabel('Answer 2').fill(cause)
    await technician.getByRole('radio', { name: 'This is the root cause' }).nth(1).check()
    await technician.getByRole('button', { name: 'Save' }).click()
    await expect(technician.getByText('5 Whys saved.')).toBeVisible()
  })

  const actions = panel(technician, 'Corrective and preventive actions')
  const dialog = technician.getByRole('dialog')
  await test.step('the technician plans what will be done about it and does it', async () => {
    await technician.getByRole('button', { name: 'Add action' }).click()
    await dialog.getByText('Preventive', { exact: true }).click()
    await dialog.getByLabel('What is to be done').fill(action)
    await dialog.getByRole('button', { name: 'Add action' }).click()
    await expect(dialog).toBeHidden()

    await actions.getByRole('button', { name: 'Done', exact: true }).click()
    await dialog.getByLabel('What was done').fill('The plan has a new task for the filter')
    await dialog.getByRole('button', { name: 'Mark as done' }).click()
    await expect(dialog).toBeHidden()
  })

  await test.step('the technician completes the investigation with its root cause', async () => {
    await technician.getByRole('button', { name: /\bComplete$/ }).click()
    await dialog.getByRole('radio', { name: /^Method/ }).check()
    await dialog.getByRole('button', { name: 'Complete investigation' }).click()
    await expect(dialog).toBeHidden()
    await expect(technician.getByText(`Root cause (Method): ${cause}`)).toBeVisible()
  })

  await test.step('the manager confirms that the action worked', async () => {
    await manager.reload()
    const verify = panel(manager, 'Corrective and preventive actions')
    await verify.getByRole('button', { name: 'Verify' }).click()
    await manager.getByRole('dialog').getByRole('radio', { name: 'It worked' }).check()
    await manager.getByRole('dialog').getByRole('button', { name: 'Record' }).click()
    await expect(manager.getByRole('dialog')).toBeHidden()
    await expect(verify).toContainText('Verified')
  })
})
