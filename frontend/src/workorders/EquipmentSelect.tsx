import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Select } from 'antd'
import { useEffect, useState, type CSSProperties } from 'react'
import { equipmentApi, IN_SERVICE } from '../equipment/equipmentApi'

/**
 * Picks a piece of equipment by searching the registry (an organization can have thousands, so the server
 * searches). Only equipment in service is offered: retired equipment gets no new work. The chosen machine keeps
 * its label even when it is not in the current search results.
 */
export function EquipmentSelect({
  value,
  onChange,
  placeholder = 'Search by name or asset code',
  allowClear,
  style,
  'aria-label': ariaLabel,
  id,
}: {
  value?: string
  onChange?: (value: string | undefined) => void
  placeholder?: string
  allowClear?: boolean
  style?: CSSProperties
  'aria-label'?: string
  id?: string
}) {
  const [typed, setTyped] = useState('')
  const [search, setSearch] = useState('')
  // Search once the user pauses typing, not on every key.
  useEffect(() => {
    const timer = setTimeout(() => setSearch(typed.trim()), 250)
    return () => clearTimeout(timer)
  }, [typed])
  const results = useQuery({
    queryKey: ['equipment', { q: search, status: IN_SERVICE, size: 20, sort: 'name,asc' }],
    queryFn: () =>
      equipmentApi.list({ q: search || undefined, status: IN_SERVICE, size: 20, sort: 'name,asc' }),
    placeholderData: keepPreviousData,
  })
  const found = results.data?.content ?? []
  const chosen = useQuery({
    queryKey: ['equipment', value],
    queryFn: () => equipmentApi.get(value!),
    enabled: value !== undefined && !found.some((item) => item.id === value),
  })

  const options = found.map((item) => ({
    value: item.id,
    label: `${item.assetCode} · ${item.name}`,
  }))
  if (chosen.data && !options.some((option) => option.value === chosen.data.id)) {
    options.unshift({
      value: chosen.data.id,
      label: `${chosen.data.assetCode} · ${chosen.data.name}`,
    })
  }

  return (
    <Select
      id={id}
      aria-label={ariaLabel}
      value={value}
      onChange={(next?: string) => onChange?.(next)}
      showSearch={{ filterOption: false, onSearch: setTyped }}
      onBlur={() => setTyped('')}
      loading={results.isFetching}
      allowClear={allowClear}
      placeholder={placeholder}
      notFoundContent={results.isFetching ? 'Searching…' : 'No equipment in service matches.'}
      options={options}
      style={style}
    />
  )
}
