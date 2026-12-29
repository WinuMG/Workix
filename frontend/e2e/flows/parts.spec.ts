import { choose, expect, test } from './factory.ts'
import { assignTechnician, completeWork, panel, startWork, verifyAndClose } from './steps.ts'

test('parts are reserved for a work order, issued and given back', async ({ factory }) => {
  const part = await factory.post('INVENTORY_MANAGER', '/parts', {
    partNumber: 'SEAL-40',
    name: 'Pump seal 40 mm',
    unit: 'pcs',
    minimumStock: 2,
    openingQuantity: 10,
    openingUnitCost: 1250,
  })
  const order = await factory.post<{ id: string; numberLabel: string }>(
    'MAINTENANCE_MANAGER',
    '/work-orders',
    {
      title: 'Replace the pump seals',
      type: 'CORRECTIVE',
      priority: 'MEDIUM',
      equipmentId: factory.machine.id,
    },
  )

  const manager = await factory.open('MAINTENANCE_MANAGER')
  await test.step('the manager reserves four seals for the job', async () => {
    await manager.goto(`/work-orders/${order.id}`)
    await assignTechnician(manager, factory)
    await manager.getByRole('tab', { name: /Parts/ }).click()
    await manager.getByRole('button', { name: 'Add part' }).click()
    const dialog = manager.getByRole('dialog')
    await choose(manager, dialog.getByLabel('Spare part'), 'SEAL-40')
    await expect(dialog.getByText('10 PCS available')).toBeVisible()
    await dialog.getByLabel('Quantity needed').fill('4')
    await dialog.getByRole('button', { name: 'Add and reserve' }).click()
    await expect(dialog).toBeHidden()
  })

  const store = await factory.open('INVENTORY_MANAGER')
  await test.step('the store sees that they are taken', async () => {
    await store.goto(`/inventory/parts/${part.id}`)
    await expect(store.getByRole('group', { name: 'Reserved' })).toContainText('4 PCS')
    await expect(store.getByRole('group', { name: 'Available' })).toContainText('6 PCS')
  })

  const technician = await factory.open('MAINTENANCE_TECHNICIAN')
  const parts = panel(technician, 'Parts')
  await test.step('the technician takes three and brings one back', async () => {
    await startWork(technician, new RegExp(order.numberLabel))
    await technician.getByRole('tab', { name: /Parts/ }).click()
    await parts.getByRole('button', { name: 'Issue' }).click()
    await technician.getByRole('dialog').getByLabel('Quantity').fill('3')
    await technician.getByRole('dialog').getByRole('button', { name: 'Issue' }).click()
    await expect(technician.getByRole('dialog')).toBeHidden()
    await parts.getByRole('button', { name: 'Return' }).click()
    await technician.getByRole('dialog').getByLabel('Quantity').fill('1')
    await technician.getByRole('dialog').getByRole('button', { name: 'Return' }).click()
    await expect(technician.getByRole('dialog')).toBeHidden()
    await expect(parts).toContainText('1 returned')
  })

  await test.step('the parts used are filled in when the work is completed', async () => {
    await technician.getByRole('button', { name: 'Complete work' }).click()
    await expect(technician.getByLabel('Parts used')).toHaveValue(/2.*SEAL-40/)
    await technician.goBack()
    await completeWork(technician, { notes: 'Two seals replaced, one was not needed' })
    await verifyAndClose(manager)
  })

  await test.step('closing the order releases the seal nobody took', async () => {
    await expect(async () => {
      await store.reload()
      const options = { timeout: 3_000 }
      await expect(store.getByRole('group', { name: 'On hand' })).toContainText('8 PCS', options)
      await expect(store.getByRole('group', { name: 'Reserved' })).toContainText('0 PCS', options)
      await expect(store.getByRole('group', { name: 'Available' })).toContainText('8 PCS', options)
    }).toPass({ timeout: 30_000 })
  })
})
