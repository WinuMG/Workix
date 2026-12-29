import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Flex, Select, Typography } from 'antd'
import { useEffect, useState } from 'react'
import { formatQuantity, inventoryApi, type SparePart } from './inventoryApi'

export type PartOption = Pick<
  SparePart,
  'id' | 'partNumber' | 'name' | 'unit' | 'quantityAvailable'
>

/**
 * Picks an active spare part by searching the store, showing how much of each is available right now (US-09.2,
 * sub-task 09.2.3), so nobody plans with parts that are not there. `onPick` gets the whole part, with its stock.
 */
export function SparePartSelect({
  value,
  onChange,
  onPick,
  current,
  id,
}: {
  value?: string
  onChange?: (value: string | undefined) => void
  onPick?: (part: SparePart | undefined) => void
  /** The part chosen before, when the caller knows it: saves asking for its name. */
  current?: PartOption | null
  id?: string
}) {
  const [typed, setTyped] = useState('')
  const [search, setSearch] = useState('')
  useEffect(() => {
    const timer = setTimeout(() => setSearch(typed.trim()), 250)
    return () => clearTimeout(timer)
  }, [typed])
  const filter = { q: search || undefined, active: true, size: 20, sort: 'partNumber,asc' }
  const results = useQuery({
    queryKey: ['parts', filter],
    queryFn: () => inventoryApi.list(filter),
    placeholderData: keepPreviousData,
  })
  const found = results.data?.content ?? []
  const known = current?.id === value ? current : undefined
  // The chosen part keeps its name while someone searches for another, or when it was chosen before a reload.
  const chosen = useQuery({
    queryKey: ['parts', value],
    queryFn: () => inventoryApi.get(value!),
    enabled:
      value !== undefined &&
      !known &&
      results.isSuccess &&
      !found.some((part) => part.id === value),
  })
  const extra = known ?? chosen.data
  const offered: PartOption[] =
    extra && !found.some((part) => part.id === extra.id) ? [extra, ...found] : found

  return (
    <Select
      id={id}
      aria-label="Spare part"
      value={value}
      onChange={(next?: string) => {
        onChange?.(next)
        onPick?.(found.find((part) => part.id === next))
      }}
      showSearch={{ filterOption: false, onSearch: setTyped }}
      onBlur={() => setTyped('')}
      loading={results.isFetching}
      allowClear
      placeholder="Search by part number or name"
      notFoundContent={results.isFetching ? 'Searching…' : 'No active part matches.'}
      optionLabelProp="label"
      options={offered.map((part) => ({
        value: part.id,
        label: `${part.partNumber} · ${part.name}`,
        part,
      }))}
      optionRender={renderOption}
    />
  )
}

/** One option: the part, and how much of it is available right now. */
function renderOption(option: { data: { part: PartOption } }) {
  const part = option.data.part
  return (
    <Flex justify="space-between" gap={12}>
      <span style={{ overflow: 'hidden', textOverflow: 'ellipsis' }}>
        {part.partNumber} · {part.name}
      </span>
      <Typography.Text type={part.quantityAvailable > 0 ? 'secondary' : 'danger'}>
        {formatQuantity(part.quantityAvailable, part.unit)} available
      </Typography.Text>
    </Flex>
  )
}
