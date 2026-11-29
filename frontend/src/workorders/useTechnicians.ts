import { useQuery } from '@tanstack/react-query'
import type { PersonReference, Technician } from './workOrdersApi'
import { personName, workOrdersApi } from './workOrdersApi'

/** The people work orders can be assigned to (users who may execute work orders), loaded only when needed. */
export function useTechnicians(enabled = true) {
  return useQuery({
    queryKey: ['work-orders', 'technicians'],
    queryFn: workOrdersApi.technicians,
    enabled,
  })
}

/**
 * Select options for technicians. People already on the order stay choosable even when they are no longer in the
 * list (deactivated, or their role changed), so a reassignment can keep them without an error.
 */
export function technicianOptions(
  technicians: Technician[],
  keep: (PersonReference | null)[] = [],
): { value: string; label: string }[] {
  const options = technicians.map((technician) => ({
    value: technician.id,
    label: `${technician.fullName} (${technician.email})`,
  }))
  for (const person of keep) {
    if (person && !options.some((option) => option.value === person.id)) {
      options.push({ value: person.id, label: personName(person) })
    }
  }
  return options
}
