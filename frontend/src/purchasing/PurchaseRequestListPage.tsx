import {
  AuditOutlined,
  TruckOutlined,
  EditOutlined,
  PlusOutlined,
  ShoppingCartOutlined,
  ShoppingOutlined,
} from '../admin/ui/icons'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import {
  Button,
  Checkbox,
  Empty,
  Flex,
  Input,
  Select,
  Table,
  Typography,
  type TableColumnsType,
} from 'antd'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { formatMoney, sortParam } from '../admin/format'
import { useSettings } from '../admin/organization/useSettings'
import { ListCard } from '../admin/ui/ListCard'
import { PageHeader } from '../admin/ui/PageHeader'
import { StatRow, StatTile } from '../admin/ui/StatTile'
import { Permission } from '../auth/permissions'
import { PermissionButton } from '../auth/PermissionButton'
import { personName } from '../workorders/workOrdersApi'
import { PurchaseRequestNumber, PurchaseStatusBadge } from './badges'
import {
  formatDay,
  isLate,
  ON_ORDER,
  partsLabel,
  purchaseRequestsApi,
  STATUS,
  STATUSES,
  type PurchaseRequestFilter,
  type PurchaseRequestListItem,
  type PurchaseRequestStatus,
  estimatedTotal,
} from './purchasingApi'
import { SupplierSelect } from './SupplierSelect'

const FILTERS = ['q', 'status', 'supplierId', 'mine'] as const

/** Every purchase request with its step (US-09.4, sub-task 09.4.3); the tiles show what waits for whom. */
export function PurchaseRequestListPage() {
  const navigate = useNavigate()
  const [params, setParams] = useSearchParams()
  const currency = useSettings().data?.settings.currency
  const statuses = params
    .getAll('status')
    .filter((status): status is PurchaseRequestStatus => status in STATUS)
  const filter: PurchaseRequestFilter = {
    q: params.get('q') ?? undefined,
    status: statuses.length > 0 ? statuses : undefined,
    supplierId: params.get('supplierId') ?? undefined,
    mine: params.get('mine') === 'true' || undefined,
    page: Number(params.get('page') ?? 0),
    size: Number(params.get('size') ?? 20),
    sort: params.get('sort') ?? undefined,
  }
  const requests = useQuery({
    queryKey: ['purchase-requests', filter],
    queryFn: () => purchaseRequestsApi.list(filter),
    placeholderData: keepPreviousData,
  })
  const summary = useQuery({
    queryKey: ['purchase-requests', 'summary'],
    queryFn: purchaseRequestsApi.summary,
  }).data

  const update = (changes: Record<string, string | string[] | undefined>) => {
    setParams((previous) => {
      const next = new URLSearchParams(previous)
      for (const [key, value] of Object.entries(changes)) {
        next.delete(key)
        for (const item of Array.isArray(value) ? value : value ? [value] : []) {
          next.append(key, item)
        }
      }
      if (Object.keys(changes).some((key) => (FILTERS as readonly string[]).includes(key))) {
        next.delete('page')
      }
      return next
    })
  }
  const filtered = FILTERS.some((key) => params.has(key))
  /** A tile that shows only its statuses, and everything again on a second click. */
  const showing = (...wanted: PurchaseRequestStatus[]) => {
    const active =
      statuses.length === wanted.length && wanted.every((status) => statuses.includes(status))
    return { active, onClick: () => update({ status: active ? undefined : wanted }) }
  }

  const columns: TableColumnsType<PurchaseRequestListItem> = [
    {
      title: 'Request',
      dataIndex: 'number',
      key: 'number',
      sorter: true,
      sortOrder: sortOrder(filter.sort, 'number'),
      render: (_, request) => (
        <Flex vertical gap={4} align="flex-start" style={{ minWidth: 220 }}>
          <Link
            to={`/purchase-requests/${request.id}`}
            onClick={(event) => event.stopPropagation()}
          >
            <PurchaseRequestNumber label={request.numberLabel} />
          </Link>
          <Typography.Text strong>{partsLabel(request)}</Typography.Text>
        </Flex>
      ),
    },
    {
      title: 'Status',
      key: 'status',
      render: (_, request) => <PurchaseStatusBadge status={request.status} />,
    },
    {
      title: 'Supplier',
      key: 'supplier',
      render: (_, request) =>
        request.supplier?.name ?? <Typography.Text type="secondary">Not chosen</Typography.Text>,
    },
    {
      title: 'Requested by',
      key: 'requestedBy',
      render: (_, request) => (
        <Flex vertical>
          <span>{personName(request.requestedBy)}</span>
          {request.origin === 'RECOMMENDATION' && (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              From a recommendation
            </Typography.Text>
          )}
        </Flex>
      ),
    },
    {
      title: 'Needed by',
      dataIndex: 'neededBy',
      key: 'neededBy',
      sorter: true,
      sortOrder: sortOrder(filter.sort, 'neededBy'),
      render: (day: string | null) => formatDay(day),
    },
    {
      title: 'Expected',
      dataIndex: 'expectedOn',
      key: 'expectedOn',
      sorter: true,
      sortOrder: sortOrder(filter.sort, 'expectedOn'),
      render: (day: string | null, request) =>
        isLate(request) ? (
          <Typography.Text type="danger">Late since {formatDay(day)}</Typography.Text>
        ) : (
          formatDay(day)
        ),
    },
    {
      title: 'Estimated cost',
      dataIndex: 'estimatedTotal',
      key: 'estimatedTotal',
      align: 'right',
      render: (_, request) => estimatedTotal(request, currency),
    },
  ]

  const newRequest = (
    <PermissionButton
      permission={Permission.PURCHASE_REQUEST_CREATE}
      whenDenied="hide"
      type="primary"
      icon={<PlusOutlined />}
      onClick={() => navigate('/purchase-requests/new')}
    >
      New purchase request
    </PermissionButton>
  )

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<ShoppingCartOutlined />}
        title="Purchase requests"
        description="Spare parts to buy, from the draft to the delivery into the store."
        actions={newRequest}
      />

      <StatRow>
        <StatTile
          label="Drafts"
          value={summary?.drafts}
          hint="Not submitted yet"
          icon={<EditOutlined />}
          tone="neutral"
          {...showing('DRAFT')}
        />
        <StatTile
          label="Waiting for approval"
          value={summary?.submitted}
          hint={summary && summary.toDecide > 0 ? `${summary.toDecide} for you to decide` : ' '}
          icon={<AuditOutlined />}
          tone="warning"
          {...showing('SUBMITTED')}
        />
        <StatTile
          label="To order"
          value={summary?.approved}
          hint="Approved, not ordered yet"
          icon={<ShoppingOutlined />}
          {...showing('APPROVED')}
        />
        <StatTile
          label="On order"
          value={summary?.onOrder}
          hint={summary && `${formatMoney(summary.onOrderCost, currency)} still to arrive`}
          icon={<TruckOutlined />}
          tone="good"
          {...showing(...ON_ORDER)}
        />
      </StatRow>

      <ListCard
        toolbar={
          <Flex gap={8} wrap align="center">
            <Input.Search
              key={filter.q ?? ''}
              defaultValue={filter.q}
              placeholder="Search number, reason or supplier"
              allowClear
              aria-label="Search purchase requests"
              style={{ width: 300, maxWidth: '100%' }}
              onSearch={(q) => update({ q: q.trim() || undefined })}
            />
            <Select
              mode="multiple"
              aria-label="Status"
              placeholder="Any status"
              allowClear
              maxTagCount="responsive"
              style={{ width: 240 }}
              value={statuses}
              options={STATUSES.map((status) => ({ value: status, label: STATUS[status].label }))}
              onChange={(value: PurchaseRequestStatus[]) => update({ status: value })}
            />
            <SupplierSelect
              value={filter.supplierId}
              onChange={(supplierId) => update({ supplierId })}
              placeholder="Any supplier"
              style={{ width: 220 }}
            />
            <Checkbox
              checked={filter.mine ?? false}
              onChange={(event) => update({ mine: event.target.checked ? 'true' : undefined })}
            >
              Only mine
            </Checkbox>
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
        <Table<PurchaseRequestListItem>
          rowKey="id"
          columns={columns}
          dataSource={requests.data?.content}
          loading={requests.isFetching}
          scroll={{ x: 'max-content' }}
          onRow={(request) => ({
            onClick: () => navigate(`/purchase-requests/${request.id}`),
            style: { cursor: 'pointer' },
          })}
          locale={{
            emptyText: (
              <Empty
                image={<ShoppingCartOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
                description={
                  filtered ? 'No purchase request matches these filters.' : 'Nothing requested yet.'
                }
                style={{ padding: 24 }}
              >
                {!filtered && newRequest}
              </Empty>
            ),
          }}
          pagination={{
            current: (filter.page ?? 0) + 1,
            pageSize: filter.size,
            total: requests.data?.totalElements,
            showSizeChanger: true,
            showTotal: (total) => `${total} ${total === 1 ? 'request' : 'requests'}`,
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
    </Flex>
  )
}

/** The table's sort arrow for a column; without a `sort` parameter the newest come first. */
function sortOrder(sort: string | undefined, field: string): 'ascend' | 'descend' | null {
  if (!sort?.startsWith(field + ',')) {
    return sort === undefined && field === 'number' ? 'descend' : null
  }
  return sort.endsWith(',desc') ? 'descend' : 'ascend'
}
