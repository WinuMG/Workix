import { useQuery } from '@tanstack/react-query'
import { departmentsApi } from '../admin/departments/departmentsApi'
import { locationsApi, type LocationNode } from '../admin/locations/locationsApi'
import { equipmentApi } from './equipmentApi'

/** The lists the equipment filters and form choose from, each cached under the key its own page uses. */
export function useEquipmentOptions() {
  const categories = useQuery({
    queryKey: ['equipment-categories'],
    queryFn: equipmentApi.categories,
  })
  const departments = useQuery({
    queryKey: ['departments', { size: 100, sort: 'name,asc' }],
    queryFn: () => departmentsApi.list({ size: 100, sort: 'name,asc' }),
  })
  const locations = useQuery({ queryKey: ['locations', 'tree'], queryFn: locationsApi.tree })
  return {
    categories: categories.data ?? [],
    departments: departments.data?.content ?? [],
    locations: locations.data ?? [],
  }
}

export interface LocationOption {
  value: string
  title: string
  disabled?: boolean
  children?: LocationOption[]
}

/**
 * The location tree for a tree select. Deactivated locations are shown but cannot be picked, except `keep`, the
 * one the equipment already has.
 */
export function locationOptions(nodes: LocationNode[], keep?: string): LocationOption[] {
  return nodes.map((node) => ({
    value: node.id,
    title: node.active ? node.name : `${node.name} (deactivated)`,
    disabled: !node.active && node.id !== keep,
    children: node.children.length > 0 ? locationOptions(node.children, keep) : undefined,
  }))
}
