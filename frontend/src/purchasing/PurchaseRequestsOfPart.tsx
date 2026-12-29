import { useQuery } from '@tanstack/react-query'
import { Empty, Table, type TableColumnsType } from 'antd'
import { Link } from 'react-router'
import { formatDateTime } from '../admin/format'
import { PurchaseRequestNumber, PurchaseStatusBadge } from './badges'
import { formatDay, purchaseRequestsApi, type PurchaseRequestListItem } from './purchasingApi'

const COLUMNS: TableColumnsType<PurchaseRequestListItem> = [
  {
    title: 'Request',
    key: 'number',
    render: (_, request) => (
      <Link to={`/purchase-requests/${request.id}`}>
        <PurchaseRequestNumber label={request.numberLabel} />
      </Link>
    ),
  },
  {
    title: 'Status',
    key: 'status',
    render: (_, request) => <PurchaseStatusBadge status={request.status} />,
  },
  { title: 'Supplier', key: 'supplier', render: (_, request) => request.supplier?.name ?? '–' },
  {
    title: 'Expected',
    dataIndex: 'expectedOn',
    key: 'expectedOn',
    render: (day: string | null) => formatDay(day),
  },
  {
    title: 'Created',
    dataIndex: 'createdAt',
    key: 'createdAt',
    render: (at: string) => formatDateTime(at),
  },
]

/** The latest purchase requests that ask for a part. */
export function PurchaseRequestsOfPart({ partId }: { partId: string }) {
  const filter = { partId, size: 20 }
  const requests = useQuery({
    queryKey: ['purchase-requests', filter],
    queryFn: () => purchaseRequestsApi.list(filter),
  })

  return (
    <Table<PurchaseRequestListItem>
      rowKey="id"
      size="small"
      columns={COLUMNS}
      dataSource={requests.data?.content}
      loading={requests.isFetching}
      pagination={false}
      scroll={{ x: 'max-content' }}
      locale={{
        emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="Never requested" />,
      }}
    />
  )
}
