import { useQuery } from '@tanstack/react-query'
import { organizationApi } from './organizationApi'

/** The organization's settings (time zone, currency, ...), shared by every page that needs them. */
export function useSettings() {
  return useQuery({ queryKey: ['settings'], queryFn: organizationApi.settings })
}
