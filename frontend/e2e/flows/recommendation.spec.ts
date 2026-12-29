import { expect, test } from './factory.ts'

test('a recommendation is accepted and becomes a purchase request', async ({ factory }) => {
  const part = await factory.post('INVENTORY_MANAGER', '/parts', {
    partNumber: 'PUMP-01',
    name: 'Main hydraulic pump',
    unit: 'pcs',
    critical: true,
    minimumStock: 2,
    maximumStock: 5,
    openingQuantity: 3,
    openingUnitCost: 185000,
  })

  const store = await factory.open('INVENTORY_MANAGER')
  await test.step('a count shows that a critical spare is running out', async () => {
    await store.goto(`/inventory/parts/${part.id}`)
    await store.getByRole('button', { name: /\bAdjust$/ }).click()
    const dialog = store.getByRole('dialog')
    await dialog.getByLabel('Counted on the shelf').fill('1')
    await dialog.getByRole('button', { name: 'Adjust', exact: true }).click()
    await expect(dialog).toBeHidden()
  })

  await test.step('Workix recommends to reorder it, with the figures behind it', async () => {
    const row = store.getByRole('row', { name: /Reorder the spare part/ })
    await expect(async () => {
      await store.goto('/recommendations')
      await expect(row).toBeVisible({ timeout: 3_000 })
    }).toPass({ timeout: 30_000 })
    await row.getByRole('link', { name: /REC-\d+/ }).click()
    await expect(store.getByText('Only 1 pcs available, the minimum is 2 pcs.')).toBeVisible()
  })

  await test.step('the inventory manager accepts it', async () => {
    await store.getByRole('button', { name: /^Accept REC-/ }).click()
    await store.getByRole('dialog').getByRole('button', { name: 'Accept recommendation' }).click()
    await expect(store.getByRole('dialog')).toBeHidden()
    await expect(store.getByText(`Accepted by ${factory.name('INVENTORY_MANAGER')}`)).toBeVisible()
  })

  await test.step('the purchase request is ready with the missing quantity', async () => {
    await store.getByRole('link', { name: /PR-\d+/ }).click()
    // Up to the maximum of 5, with 1 on the shelf.
    await expect(store.getByRole('row', { name: /PUMP-01/ })).toContainText('4')
    await store.getByRole('button', { name: 'Submit for approval' }).click()
    await expect(store.getByRole('button', { name: 'Submit for approval' })).toBeHidden()
  })

  const factoryManager = await factory.open('FACTORY_MANAGER')
  await test.step('the factory manager approves it', async () => {
    await factoryManager.goto(new URL(store.url()).pathname)
    await factoryManager.getByRole('button', { name: 'Approve' }).click()
    const dialog = factoryManager.getByRole('dialog')
    await dialog.getByRole('button', { name: 'Approve' }).click()
    await expect(dialog).toBeHidden()
    await store.reload()
    await expect(store.getByRole('button', { name: 'Mark as ordered' })).toBeVisible()
  })
})
