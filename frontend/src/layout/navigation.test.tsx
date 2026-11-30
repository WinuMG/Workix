import { describe, expect, it } from 'vitest'
import { Permission } from '../auth/permissions'
import { NAVIGATION, selectedNavKey, visibleNavigation } from './navigation'

const paths = (groups: ReturnType<typeof visibleNavigation>) =>
  groups.flatMap((group) => group.items.map((item) => item.path))

describe('visibleNavigation', () => {
  it('shows only pages the user may open', () => {
    const allowed = new Set<Permission>([Permission.WORK_ORDER_READ, Permission.EQUIPMENT_READ])

    const groups = visibleNavigation(NAVIGATION, (p) => allowed.has(p))

    expect(paths(groups)).toEqual(['/', '/work-orders', '/equipment'])
  })

  it('gives technicians their own work and the breakdown form', () => {
    const allowed = new Set<Permission>([
      Permission.WORK_ORDER_READ,
      Permission.WORK_ORDER_EXECUTE,
      Permission.BREAKDOWN_REPORT,
    ])

    const groups = visibleNavigation(NAVIGATION, (p) => allowed.has(p))

    expect(paths(groups)).toEqual(['/', '/breakdowns/new', '/my-work-orders', '/work-orders'])
  })

  it('removes groups that end up empty', () => {
    const groups = visibleNavigation(NAVIGATION, () => false)

    expect(groups.map((group) => group.label)).toEqual(['Operations'])
  })

  it('shows everything to a user with every permission', () => {
    const groups = visibleNavigation(NAVIGATION, () => true)

    expect(groups.map((group) => group.label)).toEqual(['Operations', 'Administration'])
    expect(paths(groups)).toContain('/admin/roles')
  })
})

describe('selectedNavKey', () => {
  it('highlights the menu item of the current page and its sub-pages', () => {
    expect(selectedNavKey(NAVIGATION, '/')).toBe('/')
    expect(selectedNavKey(NAVIGATION, '/equipment')).toBe('/equipment')
    expect(selectedNavKey(NAVIGATION, '/equipment/42')).toBe('/equipment')
    expect(selectedNavKey(NAVIGATION, '/unknown')).toBeUndefined()
  })
})
