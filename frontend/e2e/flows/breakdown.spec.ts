import { choose, expect, test } from './factory.ts'
import { assignTechnician, completeWork, startWork, verifyAndClose } from './steps.ts'

test('a breakdown is reported, repaired and closed', async ({ factory }) => {
  const symptoms = 'Loud knocking from the pump, oil on the floor'

  const supervisor = await factory.open('PRODUCTION_SUPERVISOR')
  let order = ''
  await test.step('the supervisor reports the breakdown on a tablet', async () => {
    await supervisor.goto('/breakdowns/new')
    await choose(supervisor, supervisor.getByLabel('Which machine?'), factory.machine.name)
    await supervisor.getByText('Yes, it stopped').click()
    await supervisor.getByRole('button', { name: 'Next' }).click()
    await supervisor.getByText('Hydraulic', { exact: true }).click()
    await supervisor.getByLabel('What do you see, hear or smell?').fill(symptoms)
    await supervisor.getByRole('button', { name: 'Next' }).click()
    // From a damage of 4 on, the breakdown would also need an investigation. This flow is about the repair alone.
    await supervisor.getByText('Function partly lost').click()
    await supervisor.getByText('One line stopped').click()
    await supervisor.getByText('Minor injury unlikely').click()
    await supervisor.getByRole('button', { name: 'Send report' }).click()
    const created = supervisor.getByText(/Repair work order WO-\d+ was created/)
    await expect(created).toBeVisible()
    order = /WO-\d+/.exec((await created.textContent())!)![0]
  })

  const manager = await factory.open('MAINTENANCE_MANAGER')
  await test.step('the maintenance manager finds the order and assigns a technician', async () => {
    await manager.goto('/work-orders')
    await manager
      .getByRole('row', { name: new RegExp(order) })
      .getByRole('link')
      .click()
    await expect(manager.getByText(symptoms).first()).toBeVisible()
    await assignTechnician(manager, factory)
  })

  const technician = await factory.open('MAINTENANCE_TECHNICIAN')
  await test.step('the technician repairs the machine', async () => {
    await startWork(technician, new RegExp(order))
    await completeWork(technician, { notes: 'Replaced the pump seal and cleaned the floor' })
  })

  await test.step('the manager checks the work and closes the order', async () => {
    await verifyAndClose(manager)
  })

  await test.step('the breakdown is closed too', async () => {
    await manager.goto('/failures?status=CLOSED')
    const row = manager.getByRole('row', { name: new RegExp(factory.machine.assetCode) })
    // The report follows the work order a moment later.
    await expect(async () => {
      await manager.reload()
      await expect(row).toBeVisible({ timeout: 3_000 })
    }).toPass({ timeout: 30_000 })
    await expect(row).toContainText('Closed')
  })
})
