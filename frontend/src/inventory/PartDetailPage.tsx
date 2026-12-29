import {
  ArrowLeftOutlined,
  TruckOutlined,
  CheckCircleOutlined,
  EditOutlined,
  ImportOutlined,
  InboxOutlined,
  LockOutlined,
  ShoppingCartOutlined,
  SlidersOutlined,
  WalletOutlined,
} from '@ant-design/icons'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import {
  Card,
  Descriptions,
  Empty,
  Flex,
  Result,
  Skeleton,
  Table,
  Tabs,
  Typography,
  type TableColumnsType,
} from 'antd'
import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { formatDateTime, formatMoney } from '../admin/format'
import { useSettings } from '../admin/organization/useSettings'
import { IconChip } from '../admin/ui/IconChip'
import { StatRow, StatTile } from '../admin/ui/StatTile'
import { StatusPill } from '../admin/ui/StatusPill'
import { Permission } from '../auth/permissions'
import { PermissionButton } from '../auth/PermissionButton'
import { usePermission } from '../auth/useAuth'
import { AssetCode } from '../equipment/badges'
import { PurchaseRequestNumber } from '../purchasing/badges'
import { PurchaseRequestsOfPart } from '../purchasing/PurchaseRequestsOfPart'
import { WorkOrderNumber, WorkOrderStatusBadge } from '../workorders/badges'
import { personName } from '../workorders/workOrdersApi'
import { CriticalSpareTag, StockBadge } from './badges'
import {
  ADJUSTMENT_REASON,
  formatQuantity,
  inventoryApi,
  MOVEMENT,
  type SparePart,
  type StockMovement,
  type WorkOrderPart,
} from './inventoryApi'
import { AdjustStockModal, PartFormModal, ReceiveStockModal } from './PartDialogs'

/**
 * One spare part (US-09.1, sub-task 09.1.2): its stock, every movement that changed it, and the work orders it is
 * reserved for or issued to.
 */
export function PartDetailPage() {
  const { id } = useParams()
  const part = useQuery({
    queryKey: ['parts', id],
    queryFn: () => inventoryApi.get(id!),
    meta: { silent: true },
    retry: false,
  })

  if (part.isError) {
    return (
      <Result
        status="404"
        title="Spare part not found"
        subTitle="It does not exist, or it belongs to another organization."
        extra={<Link to="/inventory">Back to the spare parts</Link>}
      />
    )
  }
  if (!part.data) {
    return <Skeleton active />
  }
  return <PartDetail part={part.data} />
}

function PartDetail({ part }: { part: SparePart }) {
  const currency = useSettings().data?.settings.currency
  const navigate = useNavigate()
  const [dialog, setDialog] = useState<'edit' | 'receive' | 'adjust' | null>(null)
  const close = () => setDialog(null)

  return (
    <Flex vertical gap={16}>
      <div>
        <Link to="/inventory">
          <ArrowLeftOutlined /> Spare parts
        </Link>
      </div>

      <Card>
        <Flex align="center" justify="space-between" gap={16} wrap>
          <Flex align="center" gap={16} style={{ minWidth: 0 }}>
            <IconChip icon={<InboxOutlined />} variant="solid" size={56} />
            <Flex vertical gap={6} style={{ minWidth: 0 }}>
              <Flex gap={8} align="center" wrap>
                <AssetCode code={part.partNumber} />
                <StockBadge part={part} />
                {part.critical && <CriticalSpareTag />}
              </Flex>
              <Typography.Title level={2} style={{ margin: 0, fontSize: 24, lineHeight: 1.25 }}>
                {part.name}
              </Typography.Title>
            </Flex>
          </Flex>
          <Flex gap={8} wrap>
            <PermissionButton
              permission={Permission.INVENTORY_MANAGE}
              whenDenied="hide"
              type="primary"
              icon={<ImportOutlined />}
              disabled={!part.active}
              onClick={() => setDialog('receive')}
            >
              Receive stock
            </PermissionButton>
            <PermissionButton
              permission={Permission.PURCHASE_REQUEST_CREATE}
              whenDenied="hide"
              icon={<ShoppingCartOutlined />}
              disabled={!part.active}
              onClick={() => navigate(`/purchase-requests/new?partId=${part.id}`)}
            >
              Request purchase
            </PermissionButton>
            <PermissionButton
              permission={Permission.INVENTORY_MANAGE}
              whenDenied="hide"
              icon={<SlidersOutlined />}
              onClick={() => setDialog('adjust')}
            >
              Adjust
            </PermissionButton>
            <PermissionButton
              permission={Permission.INVENTORY_MANAGE}
              whenDenied="hide"
              icon={<EditOutlined />}
              onClick={() => setDialog('edit')}
            >
              Edit
            </PermissionButton>
          </Flex>
        </Flex>
      </Card>

      <StatRow>
        <StatTile
          label="On hand"
          value={formatQuantity(part.quantityOnHand, part.unit)}
          icon={<InboxOutlined />}
        />
        <StatTile
          label="Reserved"
          value={formatQuantity(part.quantityReserved, part.unit)}
          hint="Held for work orders"
          icon={<LockOutlined />}
          tone="warning"
        />
        <StatTile
          label="Available"
          value={formatQuantity(part.quantityAvailable, part.unit)}
          hint={`Minimum ${formatQuantity(part.minimumStock, part.unit)}`}
          icon={<CheckCircleOutlined />}
          tone={part.lowStock ? 'critical' : 'good'}
        />
        <StatTile
          label="On order"
          value={formatQuantity(part.quantityOnOrder, part.unit)}
          hint={
            part.lowStock && part.suggestedOrder > 0
              ? `Order ${formatQuantity(part.suggestedOrder, part.unit)} more`
              : 'Not delivered yet'
          }
          icon={<TruckOutlined />}
        />
        <StatTile
          label="Stock value"
          value={formatMoney(part.stockValue, currency)}
          hint={`Average ${formatMoney(part.averageUnitCost, currency)} per ${part.unit}`}
          icon={<WalletOutlined />}
          tone="good"
        />
      </StatRow>

      <Card>
        <Descriptions column={{ xs: 1, sm: 2, lg: 3 }} size="small">
          <Descriptions.Item label="Category">{part.category ?? '–'}</Descriptions.Item>
          <Descriptions.Item label="Storage location">
            {part.storageLocation ?? '–'}
          </Descriptions.Item>
          <Descriptions.Item label="Unit">{part.unit}</Descriptions.Item>
          <Descriptions.Item label="Maximum stock">
            {part.maximumStock !== null ? formatQuantity(part.maximumStock, part.unit) : '–'}
          </Descriptions.Item>
          <Descriptions.Item label="Reorder quantity">
            {part.reorderQuantity !== null ? formatQuantity(part.reorderQuantity, part.unit) : '–'}
          </Descriptions.Item>
          <Descriptions.Item label="Preferred supplier">
            {part.preferredSupplier
              ? `${part.preferredSupplier.name}${part.preferredSupplier.active ? '' : ' (deactivated)'}`
              : '–'}
          </Descriptions.Item>
          <Descriptions.Item label="Last changed">
            {formatDateTime(part.updatedAt)}
          </Descriptions.Item>
          {part.description && (
            <Descriptions.Item label="Description" span="filled">
              {part.description}
            </Descriptions.Item>
          )}
        </Descriptions>
      </Card>

      <Card styles={{ body: { paddingTop: 4 } }}>
        <Tabs
          items={[
            {
              key: 'movements',
              label: 'Stock movements',
              children: <MovementHistory part={part} currency={currency} />,
            },
            {
              key: 'work-orders',
              label: 'Work orders',
              children: <WorkOrderLines part={part} />,
            },
            {
              key: 'purchase-requests',
              label: 'Purchase requests',
              children: <PurchaseRequestsOfPart partId={part.id} />,
            },
          ]}
        />
      </Card>

      <PartFormModal part={part} open={dialog === 'edit'} onClose={close} />
      <ReceiveStockModal part={part} open={dialog === 'receive'} onClose={close} />
      <AdjustStockModal part={part} open={dialog === 'adjust'} onClose={close} />
    </Flex>
  )
}

/** Every change of the quantity on hand, newest first. */
function MovementHistory({ part, currency }: { part: SparePart; currency?: string }) {
  const [page, setPage] = useState({ page: 0, size: 20 })
  const canSeeWorkOrders = usePermission(Permission.WORK_ORDER_READ)
  const movements = useQuery({
    queryKey: ['parts', part.id, 'movements', page],
    queryFn: () => inventoryApi.movements(part.id, page),
    placeholderData: keepPreviousData,
  })

  const columns: TableColumnsType<StockMovement> = [
    {
      title: 'When',
      dataIndex: 'createdAt',
      key: 'createdAt',
      render: (at: string) => formatDateTime(at),
    },
    {
      title: 'Movement',
      dataIndex: 'type',
      key: 'type',
      render: (_, movement) => (
        <Flex vertical gap={2}>
          <span>
            <StatusPill tone={MOVEMENT[movement.type].tone} label={MOVEMENT[movement.type].label} />
          </span>
          {movement.adjustmentReason && (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              {ADJUSTMENT_REASON[movement.adjustmentReason]}
            </Typography.Text>
          )}
        </Flex>
      ),
    },
    {
      title: 'Quantity',
      dataIndex: 'quantity',
      key: 'quantity',
      align: 'right',
      render: (quantity: number) => (
        <Typography.Text strong type={quantity < 0 ? 'danger' : 'success'}>
          {quantity > 0 ? '+' : ''}
          {formatQuantity(quantity, part.unit)}
        </Typography.Text>
      ),
    },
    {
      title: 'Unit cost',
      dataIndex: 'unitCost',
      key: 'unitCost',
      align: 'right',
      render: (cost: number) => formatMoney(cost, currency),
    },
    {
      title: 'Balance',
      dataIndex: 'quantityAfter',
      key: 'quantityAfter',
      align: 'right',
      render: (quantity: number) => formatQuantity(quantity),
    },
    {
      title: 'Average after',
      dataIndex: 'averageCostAfter',
      key: 'averageCostAfter',
      align: 'right',
      render: (cost: number) => formatMoney(cost, currency),
    },
    {
      title: 'For',
      key: 'reference',
      render: (_, movement) => (
        <Flex vertical gap={2}>
          {movement.workOrder &&
            (canSeeWorkOrders ? (
              <Link to={`/work-orders/${movement.workOrder.id}`}>
                <WorkOrderNumber label={movement.workOrder.numberLabel ?? 'Work order'} />
              </Link>
            ) : (
              <WorkOrderNumber label={movement.workOrder.numberLabel ?? 'Work order'} />
            ))}
          {movement.purchaseRequest && (
            <Link to={`/purchase-requests/${movement.purchaseRequest.id}`}>
              <PurchaseRequestNumber label={movement.purchaseRequest.numberLabel} />
            </Link>
          )}
          {movement.reference && movement.reference !== movement.purchaseRequest?.numberLabel && (
            <span>{movement.reference}</span>
          )}
          {movement.notes && (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              {movement.notes}
            </Typography.Text>
          )}
          {!movement.workOrder && !movement.reference && !movement.notes && '–'}
        </Flex>
      ),
    },
    {
      title: 'By',
      key: 'performedBy',
      render: (_, movement) => (movement.performedBy ? personName(movement.performedBy) : 'System'),
    },
  ]

  return (
    <Table<StockMovement>
      rowKey="id"
      size="small"
      columns={columns}
      dataSource={movements.data?.content}
      loading={movements.isFetching}
      scroll={{ x: 'max-content' }}
      locale={{
        emptyText: (
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="No stock movements yet" />
        ),
      }}
      pagination={{
        current: page.page + 1,
        pageSize: page.size,
        total: movements.data?.totalElements,
        hideOnSinglePage: true,
        onChange: (current, size) => setPage({ page: current - 1, size }),
      }}
    />
  )
}

/** The work orders the part is planned, reserved for or issued to. */
function WorkOrderLines({ part }: { part: SparePart }) {
  const canSeeWorkOrders = usePermission(Permission.WORK_ORDER_READ)
  const lines = useQuery({
    queryKey: ['work-order-parts', { partId: part.id }],
    queryFn: () =>
      inventoryApi.workOrderParts({ partId: part.id, size: 100, sort: 'createdAt,desc' }),
  })

  const columns: TableColumnsType<WorkOrderPart> = [
    {
      title: 'Work order',
      key: 'workOrder',
      render: (_, line) =>
        canSeeWorkOrders ? (
          <Link to={`/work-orders/${line.workOrder.id}`}>
            <WorkOrderNumber label={line.workOrder.numberLabel ?? 'Work order'} />
          </Link>
        ) : (
          <WorkOrderNumber label={line.workOrder.numberLabel ?? 'Work order'} />
        ),
    },
    {
      title: 'Status',
      key: 'status',
      render: (_, line) =>
        line.workOrder.status ? <WorkOrderStatusBadge status={line.workOrder.status} /> : '–',
    },
    {
      title: 'Needed',
      dataIndex: 'quantityRequired',
      key: 'quantityRequired',
      align: 'right',
      render: (quantity: number) => formatQuantity(quantity),
    },
    {
      title: 'Reserved',
      dataIndex: 'quantityReserved',
      key: 'quantityReserved',
      align: 'right',
      render: (quantity: number) => formatQuantity(quantity),
    },
    {
      title: 'In use',
      dataIndex: 'quantityInUse',
      key: 'quantityInUse',
      align: 'right',
      render: (quantity: number) => formatQuantity(quantity),
    },
  ]

  return (
    <Table<WorkOrderPart>
      rowKey="id"
      size="small"
      columns={columns}
      dataSource={lines.data?.content}
      loading={lines.isFetching}
      pagination={false}
      locale={{
        emptyText: (
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="Not on any work order" />
        ),
      }}
    />
  )
}
