import {
  DollarOutlined,
  InboxOutlined,
  PlusOutlined,
  StopOutlined,
  WarningOutlined,
} from '@ant-design/icons'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Button, Empty, Flex, Input, Select, Table, Typography, type TableColumnsType } from 'antd'
import { useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { formatMoney, sortParam } from '../admin/format'
import { useSettings } from '../admin/organization/useSettings'
import { ListCard } from '../admin/ui/ListCard'
import { PageHeader } from '../admin/ui/PageHeader'
import { StatRow, StatTile } from '../admin/ui/StatTile'
import { Permission } from '../auth/permissions'
import { PermissionButton } from '../auth/PermissionButton'
import { AssetCode } from '../equipment/badges'
import { CriticalSpareTag, StockBadge } from './badges'
import { formatQuantity, inventoryApi, type PartFilter, type SparePart } from './inventoryApi'
import { PartFormModal } from './PartDialogs'

const FILTERS = ['q', 'active', 'lowStock'] as const

/**
 * The parts store (US-09.1, sub-task 09.1.2): every spare part with what is on hand, reserved for work orders and
 * still available, and the parts that need reordering.
 */
export function PartsListPage() {
  const navigate = useNavigate()
  const [params, setParams] = useSearchParams()
  const [creating, setCreating] = useState(false)
  const currency = useSettings().data?.settings.currency

  const active = params.get('active') ?? 'true'
  const lowStock = params.get('lowStock') === 'true'
  const filter: PartFilter = {
    q: params.get('q') ?? undefined,
    active: active === 'all' ? undefined : active === 'true',
    lowStock: lowStock || undefined,
    page: Number(params.get('page') ?? 0),
    size: Number(params.get('size') ?? 20),
    sort: params.get('sort') ?? undefined,
  }

  const parts = useQuery({
    queryKey: ['parts', filter],
    queryFn: () => inventoryApi.list(filter),
    placeholderData: keepPreviousData,
  })
  const summary = useQuery({ queryKey: ['parts', 'summary'], queryFn: inventoryApi.summary })

  const update = (changes: Record<string, string | undefined>) => {
    setParams((previous) => {
      const next = new URLSearchParams(previous)
      for (const [key, value] of Object.entries(changes)) {
        if (value === undefined || value === '') {
          next.delete(key)
        } else {
          next.set(key, value)
        }
      }
      if (Object.keys(changes).some((key) => (FILTERS as readonly string[]).includes(key))) {
        next.delete('page')
      }
      return next
    })
  }
  const filtered = FILTERS.some((key) => params.has(key))

  const columns: TableColumnsType<SparePart> = [
    {
      title: 'Part',
      dataIndex: 'partNumber',
      key: 'partNumber',
      sorter: true,
      sortOrder: sortOrder(filter.sort, 'partNumber'),
      render: (_, part) => (
        <Flex vertical gap={2} style={{ minWidth: 240 }}>
          <Flex gap={8} align="center" wrap>
            <AssetCode code={part.partNumber} />
            <Link to={`/inventory/parts/${part.id}`} onClick={(event) => event.stopPropagation()}>
              <Typography.Text strong>{part.name}</Typography.Text>
            </Link>
            {part.critical && <CriticalSpareTag />}
          </Flex>
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            {[part.category, part.storageLocation && `Bin ${part.storageLocation}`]
              .filter(Boolean)
              .join(' · ') || '–'}
          </Typography.Text>
        </Flex>
      ),
    },
    {
      title: 'On hand',
      dataIndex: 'quantityOnHand',
      key: 'quantityOnHand',
      align: 'right',
      sorter: true,
      sortOrder: sortOrder(filter.sort, 'quantityOnHand'),
      render: (quantity: number, part) => formatQuantity(quantity, part.unit),
    },
    {
      title: 'Reserved',
      dataIndex: 'quantityReserved',
      key: 'quantityReserved',
      align: 'right',
      render: (quantity: number) =>
        quantity > 0 ? (
          formatQuantity(quantity)
        ) : (
          <Typography.Text type="secondary">–</Typography.Text>
        ),
    },
    {
      title: 'Available',
      dataIndex: 'quantityAvailable',
      key: 'quantityAvailable',
      align: 'right',
      render: (quantity: number, part) => (
        <Typography.Text strong>{formatQuantity(quantity, part.unit)}</Typography.Text>
      ),
    },
    {
      title: 'Minimum',
      dataIndex: 'minimumStock',
      key: 'minimumStock',
      align: 'right',
      render: (quantity: number) => formatQuantity(quantity),
    },
    {
      title: 'Stock',
      key: 'stock',
      render: (_, part) => <StockBadge part={part} />,
    },
    {
      title: 'Average cost',
      dataIndex: 'averageUnitCost',
      key: 'averageUnitCost',
      align: 'right',
      render: (cost: number) => formatMoney(cost, currency),
    },
    {
      title: 'Value',
      dataIndex: 'stockValue',
      key: 'stockValue',
      align: 'right',
      render: (value: number) => formatMoney(value, currency),
    },
  ]

  const newPart = (
    <PermissionButton
      permission={Permission.INVENTORY_MANAGE}
      whenDenied="hide"
      type="primary"
      icon={<PlusOutlined />}
      onClick={() => setCreating(true)}
    >
      New part
    </PermissionButton>
  )

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<InboxOutlined />}
        title="Spare parts"
        description="What is in the store, what is held for work orders, and what needs reordering."
        actions={newPart}
      />

      <StatRow>
        <StatTile
          label="Active parts"
          value={summary.data?.activeParts}
          icon={<InboxOutlined />}
          active={!lowStock && active === 'true'}
          onClick={() => update({ lowStock: undefined, active: undefined })}
        />
        <StatTile
          label="Low on stock"
          value={summary.data?.lowStock}
          hint="At or below the minimum"
          icon={<WarningOutlined />}
          tone="warning"
          active={lowStock}
          onClick={() => update({ lowStock: lowStock ? undefined : 'true', active: undefined })}
        />
        <StatTile
          label="Out of stock"
          value={summary.data?.outOfStock}
          icon={<StopOutlined />}
          tone="critical"
        />
        <StatTile
          label="Stock value"
          value={summary.data ? formatMoney(summary.data.stockValue, currency) : undefined}
          hint="On hand at average cost"
          icon={<DollarOutlined />}
          tone="good"
        />
      </StatRow>

      <ListCard
        toolbar={
          <Flex gap={8} wrap align="center">
            <Input.Search
              key={params.get('q') ?? ''}
              defaultValue={filter.q}
              placeholder="Search part number, name, category or bin"
              allowClear
              aria-label="Search parts"
              style={{ width: 320 }}
              onSearch={(q) => update({ q: q.trim() || undefined })}
            />
            <Select
              aria-label="Active"
              style={{ width: 170 }}
              value={active}
              options={[
                { value: 'true', label: 'Active parts' },
                { value: 'false', label: 'Deactivated parts' },
                { value: 'all', label: 'All parts' },
              ]}
              onChange={(value: string) => update({ active: value === 'true' ? undefined : value })}
            />
            {filtered && (
              <Button
                type="link"
                onClick={() => update(Object.fromEntries(FILTERS.map((key) => [key, undefined])))}
              >
                Clear filters
              </Button>
            )}
          </Flex>
        }
      >
        <Table<SparePart>
          rowKey="id"
          columns={columns}
          dataSource={parts.data?.content}
          loading={parts.isFetching}
          scroll={{ x: 'max-content' }}
          onRow={(part) => ({
            onClick: () => navigate(`/inventory/parts/${part.id}`),
            style: { cursor: 'pointer' },
          })}
          locale={{
            emptyText: (
              <Empty
                image={<InboxOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
                description={filtered ? 'No parts match these filters.' : 'No spare parts yet.'}
                style={{ padding: 24 }}
              >
                {!filtered && newPart}
              </Empty>
            ),
          }}
          pagination={{
            current: (filter.page ?? 0) + 1,
            pageSize: filter.size,
            total: parts.data?.totalElements,
            showSizeChanger: true,
            showTotal: (total) => `${total} ${total === 1 ? 'part' : 'parts'}`,
            style: { marginInline: 16 },
          }}
          onChange={(pagination, _filters, sorter) => {
            const single = Array.isArray(sorter) ? sorter[0] : sorter
            update({
              page: String((pagination.current ?? 1) - 1),
              size: String(pagination.pageSize ?? 20),
              sort: sortParam(single?.field, single?.order),
            })
          }}
        />
      </ListCard>

      <PartFormModal open={creating} onClose={() => setCreating(false)} />
    </Flex>
  )
}

/** The table's sort arrow for a column; without a `sort` parameter the list is by part number. */
function sortOrder(sort: string | undefined, field: string): 'ascend' | 'descend' | null {
  if (!sort?.startsWith(field + ',')) {
    return sort === undefined && field === 'partNumber' ? 'ascend' : null
  }
  return sort.endsWith(',desc') ? 'descend' : 'ascend'
}
