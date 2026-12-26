import { useQuery } from '@tanstack/react-query'
import dayjs, { type Dayjs } from 'dayjs'
import { investigationsApi } from './investigationsApi'

/** No day before today can be picked as a due date. */
export function notBeforeToday(day: Dayjs) {
  return day.isBefore(dayjs(), 'day')
}

/** Who investigations and actions can be given to; only maintenance managers can list them. */
export function useInvestigators(enabled: boolean) {
  return useQuery({
    queryKey: ['investigations', 'investigators'],
    queryFn: investigationsApi.investigators,
    enabled,
  })
}
