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

  it('gives production supervisors the breakdown form and the downtime list', () => {
    const allowed = new Set<Permission>([
      Permission.BREAKDOWN_REPORT,
      Permission.DOWNTIME_READ,
      Permission.DOWNTIME_MANAGE,
    ])

    const groups = visibleNavigation(NAVIGATION, (p) => allowed.has(p))

    expect(paths(groups)).toEqual(['/', '/breakdowns/new', '/downtime'])
  })

  it('gives factory managers the management dashboard', () => {
    const groups = visibleNavigation(NAVIGATION, (p) => p === Permission.REPORT_VIEW)

    expect(paths(groups)).toEqual(['/', '/management', '/analytics', '/reports'])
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
    expect(selectedNavKey(NAVIGATION, '/inventory/parts/7')).toBe('/inventory')
    expect(selectedNavKey(NAVIGATION, '/unknown')).toBeUndefined()
  })
})
