import { choose, dayFromNow, enterDay, expect, test } from './factory.ts'
import { assignTechnician, completeWork, panel, startWork, verifyAndClose } from './steps.ts'

// The job that creates the orders normally runs every hour. Here it has to run at least every minute: compose.flows.yaml.
test('preventive work orders are created by themselves', async ({ factory }) => {
  const title = 'Monthly lubrication'
  const tasks = ['Lock out the main isolator', 'Grease the bearings']

  const manager = await factory.open('MAINTENANCE_MANAGER')
  await test.step('the maintenance manager plans the maintenance', async () => {
    await manager.goto('/maintenance-plans/new')
    await choose(manager, manager.getByLabel('Equipment'), factory.machine.name)
    await manager.getByLabel('Title').fill(title)
    await enterDay(manager.getByLabel('Next due date'), dayFromNow(3))
    for (const [index, task] of tasks.entries()) {
      await manager.getByRole('button', { name: 'Add task' }).click()
      await manager.getByLabel(`Task ${index + 1}`, { exact: true }).fill(task)
    }
    await manager.getByRole('button', { name: 'Create schedule' }).click()
    await expect(manager.getByRole('heading', { name: title })).toBeVisible()
  })

  const current = panel(manager, 'Current work order')
  await test.step('Workix creates the work order without anybody asking for it', async () => {
    await expect(async () => {
      await manager.reload()
      await expect(current.getByRole('link', { name: /WO-\d+/ })).toBeVisible({ timeout: 3_000 })
    }).toPass({ timeout: 150_000, intervals: [5_000] })
  })

  const plan = manager.url()
  await test.step('the order has the checklist of the plan and is given to a technician', async () => {
    await current.getByRole('link', { name: /WO-\d+/ }).click()
    for (const task of tasks) {
      await expect(panel(manager, 'Task checklist')).toContainText(task)
    }
    await assignTechnician(manager, factory)
  })

  const technician = await factory.open('MAINTENANCE_TECHNICIAN')
  await test.step('the technician works through the checklist', async () => {
    await startWork(technician, new RegExp(title))
    await completeWork(technician, { tasks, notes: 'All bearings greased' })
  })

  await test.step('closing the order plans the next one a month later', async () => {
    await verifyAndClose(manager)
    await expect(async () => {
      await manager.goto(plan)
      await expect(panel(manager, 'Schedule')).not.toContainText('Last completed–', {
        timeout: 3_000,
      })
      await expect(current).toContainText('It is created on', { timeout: 3_000 })
    }).toPass({ timeout: 30_000 })
  })
})
