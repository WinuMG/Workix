import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Select } from 'antd'
import { useEffect, useState } from 'react'
import { suppliersApi, type SupplierReference } from './purchasingApi'

/**
 * Picks an active supplier by searching. `current` is the one chosen before: it keeps its name while someone searches,
 * also when it was deactivated since.
 */
export function SupplierSelect({
  value,
  onChange,
  current,
  id,
  placeholder = 'Search suppliers',
  style,
}: {
  value?: string
  onChange?: (value: string | undefined) => void
  current?: SupplierReference | null
  id?: string
  placeholder?: string
  style?: React.CSSProperties
}) {
  const [typed, setTyped] = useState('')
  const [search, setSearch] = useState('')
  useEffect(() => {
    const timer = setTimeout(() => setSearch(typed.trim()), 250)
    return () => clearTimeout(timer)
  }, [typed])
  const filter = { q: search || undefined, active: true, size: 20, sort: 'name,asc' }
  const results = useQuery({
    queryKey: ['suppliers', filter],
    queryFn: () => suppliersApi.list(filter),
    placeholderData: keepPreviousData,
  })
  const found: SupplierReference[] = results.data?.content ?? []
  const known = current?.id === value ? current : undefined
  const chosen = useQuery({
    queryKey: ['suppliers', value],
    queryFn: () => suppliersApi.get(value!),
    enabled:
      value !== undefined &&
      !known &&
      results.isSuccess &&
      !found.some((supplier) => supplier.id === value),
  })
  const extra = known ?? chosen.data
  const offered =
    extra && !found.some((supplier) => supplier.id === extra.id) ? [extra, ...found] : found

  return (
    <Select
      id={id}
      aria-label="Supplier"
      value={value}
      onChange={onChange}
      showSearch={{ filterOption: false, onSearch: setTyped }}
      onBlur={() => setTyped('')}
      loading={results.isFetching}
      allowClear
      placeholder={placeholder}
      style={style}
      notFoundContent={results.isFetching ? 'Searching…' : 'No active supplier matches.'}
      options={offered.map((supplier) => ({
        value: supplier.id,
        label: supplier.active ? supplier.name : `${supplier.name} (deactivated)`,
      }))}
    />
  )
}
