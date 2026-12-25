import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Select } from 'antd'
import { useEffect, useState } from 'react'
import { STATUSES, workOrdersApi } from '../workorders/workOrdersApi'

/**
 * Picks a work order of one piece of equipment, finished ones included (downtime is often recorded afterwards).
 * Searches by title or number; the chosen order keeps its label even when it is not in the current results.
 */
export function WorkOrderSelect({
  equipmentId,
  value,
  onChange,
  chosenLabel,
  id,
}: {
  equipmentId: string | undefined
  value?: string | null
  onChange?: (value: string | null) => void
  /** The label of the order already linked, shown before any search. */
  chosenLabel?: string
  id?: string
}) {
  const [typed, setTyped] = useState('')
  const [search, setSearch] = useState('')
  useEffect(() => {
    const timer = setTimeout(() => setSearch(typed.trim()), 250)
    return () => clearTimeout(timer)
  }, [typed])
  const filter = {
    q: search || undefined,
    equipmentId,
    status: STATUSES,
    size: 20,
    sort: 'createdAt,desc',
  }
  const results = useQuery({
    queryKey: ['work-orders', 'for-downtime', filter],
    queryFn: () => workOrdersApi.list(filter),
    enabled: equipmentId !== undefined,
    placeholderData: keepPreviousData,
  })

  const options = (results.data?.content ?? []).map((order) => ({
    value: order.id,
    label: `${order.numberLabel} · ${order.title}`,
  }))
  if (value && chosenLabel && !options.some((option) => option.value === value)) {
    options.unshift({ value, label: chosenLabel })
  }

  return (
    <Select
      id={id}
      aria-label="Work order"
      value={value ?? undefined}
      onChange={(next?: string) => onChange?.(next ?? null)}
      showSearch={{ filterOption: false, onSearch: setTyped }}
      onBlur={() => setTyped('')}
      loading={results.isFetching}
      allowClear
      disabled={equipmentId === undefined}
      placeholder={equipmentId ? 'Search by number or title' : 'Choose the equipment first'}
      notFoundContent={results.isFetching ? 'Searching…' : 'No work orders on this equipment.'}
      options={options}
    />
  )
}
