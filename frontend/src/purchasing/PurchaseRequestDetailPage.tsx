import {
  ArrowLeftOutlined,
  CheckOutlined,
  CloseOutlined,
  EditOutlined,
  FolderOutlined,
  ImportOutlined,
  SendOutlined,
  ShoppingCartOutlined,
  ShoppingOutlined,
  StopOutlined,
} from '@ant-design/icons'
import { useQuery } from '@tanstack/react-query'
import {
  Alert,
  Button,
  Card,
  Descriptions,
  Flex,
  Progress,
  Result,
  Skeleton,
  Steps,
  Table,
  Typography,
  type StepsProps,
  type TableColumnsType,
} from 'antd'
import { useState, type ComponentType, type ReactNode } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { formatDateTime } from '../admin/format'
import { useSettings } from '../admin/organization/useSettings'
import { IconChip } from '../admin/ui/IconChip'
import { TONES } from '../admin/ui/tones'
import { Permission } from '../auth/permissions'
import { usePermission } from '../auth/useAuth'
import { AssetCode } from '../equipment/badges'
import { CriticalSpareTag } from '../inventory/badges'
import { formatQuantity } from '../inventory/inventoryApi'
import { useInventoryChange } from '../inventory/useInventoryChange'
import { personName, type PersonReference } from '../workorders/workOrdersApi'
import { PurchaseRequestNumber, PurchaseStatusBadge } from './badges'
import {
  ApproveDialog,
  CancelDialog,
  CloseDialog,
  OrderDialog,
  RejectDialog,
  STALE_REQUEST,
  type DialogProps,
} from './PurchaseRequestDialogs'
import {
  formatDay,
  isLate,
  ON_ORDER,
  purchaseRequestsApi,
  type PurchaseAction,
  type PurchaseRequest,
  type PurchaseRequestLine,
  estimatedTotal,
  formatEstimate,
} from './purchasingApi'
import { ReceiveGoodsDialog } from './ReceiveGoodsDialog'

/** One purchase request (US-09.4, sub-task 09.4.3): how far it is, its parts, and the steps the user may take. */
export function PurchaseRequestDetailPage() {
  const { id } = useParams()
  const request = useQuery({
    queryKey: ['purchase-requests', id],
    queryFn: () => purchaseRequestsApi.get(id!),
    meta: { silent: true },
    retry: false,
  })

  if (request.isError) {
    return (
      <Result
        status="404"
        title="Purchase request not found"
        subTitle="It does not exist, or it belongs to another organization."
        extra={<Link to="/purchase-requests">Back to the purchase requests</Link>}
      />
    )
  }
  if (!request.data) {
    return <Skeleton active />
  }
  return <RequestDetail request={request.data} />
}

type DialogAction = Exclude<PurchaseAction, 'EDIT' | 'SUBMIT'>

const DIALOG: Record<DialogAction, ComponentType<DialogProps>> = {
  APPROVE: ApproveDialog,
  REJECT: RejectDialog,
  ORDER: OrderDialog,
  RECEIVE: ReceiveGoodsDialog,
  CLOSE: CloseDialog,
  CANCEL: CancelDialog,
}

/** The buttons, the most likely step first. */
const BUTTONS: { action: PurchaseAction; label: string; icon: ReactNode; danger?: boolean }[] = [
  { action: 'SUBMIT', label: 'Submit for approval', icon: <SendOutlined /> },
  { action: 'APPROVE', label: 'Approve', icon: <CheckOutlined /> },
  { action: 'ORDER', label: 'Mark as ordered', icon: <ShoppingOutlined /> },
  { action: 'RECEIVE', label: 'Receive goods', icon: <ImportOutlined /> },
  { action: 'CLOSE', label: 'Close', icon: <FolderOutlined /> },
  { action: 'EDIT', label: 'Edit', icon: <EditOutlined /> },
  { action: 'REJECT', label: 'Reject', icon: <CloseOutlined />, danger: true },
  { action: 'CANCEL', label: 'Cancel request', icon: <StopOutlined />, danger: true },
]

function RequestDetail({ request }: { request: PurchaseRequest }) {
  const navigate = useNavigate()
  const currency = useSettings().data?.settings.currency
  const approves = usePermission(Permission.PURCHASE_REQUEST_APPROVE)
  const [dialog, setDialog] = useState<DialogAction | null>(null)
  const submit = useInventoryChange(() => purchaseRequestsApi.submit(request.id, request.version), {
    success: (saved) => `${saved.numberLabel} was submitted for approval.`,
    staleMessage: STALE_REQUEST,
  })

  const take = (action: PurchaseAction) => {
    if (action === 'EDIT') {
      void navigate(`/purchase-requests/${request.id}/edit`)
    } else if (action === 'SUBMIT') {
      submit.mutate(undefined)
    } else {
      setDialog(action)
    }
  }
  const buttons = BUTTONS.filter(({ action }) => request.allowedActions.includes(action))
  const ownDecision =
    request.status === 'SUBMITTED' && approves && !request.allowedActions.includes('APPROVE')

  return (
    <Flex vertical gap={16}>
      <div>
        <Link to="/purchase-requests">
          <ArrowLeftOutlined /> Purchase requests
        </Link>
      </div>

      <Card>
        <Flex align="center" justify="space-between" gap={16} wrap>
          <Flex align="center" gap={16} style={{ minWidth: 0 }}>
            <IconChip icon={<ShoppingCartOutlined />} variant="solid" size={56} />
            <Flex vertical gap={6} style={{ minWidth: 0 }}>
              <Flex gap={8} align="center" wrap>
                <PurchaseRequestNumber label={request.numberLabel} />
                <PurchaseStatusBadge status={request.status} />
              </Flex>
              <Typography.Title level={2} style={{ margin: 0, fontSize: 24, lineHeight: 1.25 }}>
                {request.supplier?.name ?? 'No supplier yet'}
              </Typography.Title>
              <Typography.Text type="secondary">
                {request.lines.length} {request.lines.length === 1 ? 'part' : 'parts'}, estimated
                cost: {estimatedTotal(request, currency)}
              </Typography.Text>
            </Flex>
          </Flex>
          {buttons.length > 0 && (
            <Flex gap={8} wrap>
              {buttons.map(({ action, label, icon, danger }, index) => (
                <Button
                  key={action}
                  type={index === 0 && !danger ? 'primary' : 'default'}
                  danger={danger}
                  icon={icon}
                  loading={action === 'SUBMIT' && submit.isPending}
                  onClick={() => take(action)}
                >
                  {label}
                </Button>
              ))}
            </Flex>
          )}
        </Flex>
      </Card>

      {submit.error && <Alert type="error" title={submit.error} showIcon />}
      {ownDecision && (
        <Alert
          type="info"
          showIcon
          title="You requested this yourself, so someone else has to decide about it."
        />
      )}
      {isLate(request) && (
        <Alert
          type="warning"
          showIcon
          title={`The delivery was expected on ${formatDay(request.expectedOn)}.`}
        />
      )}

      <Card>
        <Steps
          size="small"
          styles={{ itemTitle: { whiteSpace: 'nowrap' } }}
          {...progress(request)}
        />
      </Card>

      <Card title="Details">
        <Descriptions column={{ xs: 1, sm: 2, lg: 3 }} size="small">
          <Descriptions.Item label="Requested by">
            {personName(request.requestedBy)}
          </Descriptions.Item>
          <Descriptions.Item label="Needed by">{formatDay(request.neededBy)}</Descriptions.Item>
          <Descriptions.Item label="Order number">
            {request.orderReference ?? '–'}
          </Descriptions.Item>
          <Descriptions.Item label="Expected delivery">
            {formatDay(request.expectedOn)}
          </Descriptions.Item>
          <Descriptions.Item label="Last delivery">
            {formatDateTime(request.lastReceivedAt)}
          </Descriptions.Item>
          <Descriptions.Item label="Origin">
            {request.origin === 'RECOMMENDATION' ? 'An accepted recommendation' : 'By hand'}
          </Descriptions.Item>
          <Descriptions.Item label="Reason" span="filled">
            <span style={{ whiteSpace: 'pre-line' }}>{request.reason ?? '–'}</span>
          </Descriptions.Item>
          {request.decisionNote && (
            <Descriptions.Item
              label={request.status === 'REJECTED' ? 'Why it was rejected' : 'Note on the approval'}
              span="filled"
            >
              {request.decisionNote}
            </Descriptions.Item>
          )}
          {request.endNote && (
            <Descriptions.Item
              label={request.status === 'CANCELLED' ? 'Why it was cancelled' : 'Closing note'}
              span="filled"
            >
              {request.endNote}
            </Descriptions.Item>
          )}
        </Descriptions>
      </Card>

      <Card title="Parts" styles={{ body: { padding: 0 } }}>
        <Lines request={request} currency={currency} />
      </Card>

      {(Object.keys(DIALOG) as DialogAction[]).map((action) => {
        const Dialog = DIALOG[action]
        return (
          <Dialog
            key={action}
            request={request}
            open={dialog === action}
            onClose={() => setDialog(null)}
          />
        )
      })}
    </Flex>
  )
}

/** Who took each step and when; a rejection or cancellation ends the line where it happened. */
function progress(request: PurchaseRequest): StepsProps {
  const { status } = request
  const who = (person: PersonReference | null, at: string | null) =>
    at === null ? undefined : (
      <>
        {personName(person)}
        <br />
        {formatDateTime(at)}
      </>
    )
  const steps = [
    { title: 'Drafted', content: who(request.requestedBy, request.createdAt), done: true },
    {
      title: 'Submitted',
      content: who(request.submittedBy, request.submittedAt),
      done: request.submittedAt !== null,
    },
    {
      title: status === 'REJECTED' ? 'Rejected' : 'Approved',
      content: who(request.decidedBy, request.decidedAt),
      done: request.decidedAt !== null,
    },
    {
      title: 'Ordered',
      content: who(request.orderedBy, request.orderedAt),
      done: request.orderedAt !== null,
    },
    {
      title: ON_ORDER.includes(status) && request.lastReceivedAt ? 'Partly received' : 'Received',
      content: request.lastReceivedAt ? formatDateTime(request.lastReceivedAt) : undefined,
      done: request.lines.every((line) => line.quantityOutstanding === 0),
    },
    {
      title: 'Closed',
      content: who(request.endedBy, request.endedAt),
      done: status === 'CLOSED',
    },
  ]
  const items = steps.map(({ title, content }) => ({ title, content }))
  if (status === 'REJECTED') {
    return { items: items.slice(0, 3), current: 2, status: 'error' }
  }
  if (status === 'CANCELLED') {
    const taken = items.filter((_, index) => index < 4 && steps[index].done)
    return {
      items: [...taken, { title: 'Cancelled', content: items[5].content }],
      current: taken.length,
      status: 'error',
    }
  }
  if (status === 'CLOSED') {
    return { items, current: 5, status: 'finish' }
  }
  return { items, current: steps.findIndex((step) => !step.done) }
}

function Lines({ request, currency }: { request: PurchaseRequest; currency?: string }) {
  const ordered = request.orderedAt !== null
  const columns: TableColumnsType<PurchaseRequestLine> = [
    {
      title: 'Part',
      key: 'part',
      render: (_, { part }) =>
        part ? (
          <Flex vertical gap={4} align="flex-start" style={{ minWidth: 200 }}>
            <Flex gap={8} align="center" wrap>
              <AssetCode code={part.partNumber} />
              {part.critical && <CriticalSpareTag />}
            </Flex>
            <Link to={`/inventory/parts/${part.id}`}>
              <Typography.Text strong>{part.name}</Typography.Text>
            </Link>
          </Flex>
        ) : (
          'Unknown part'
        ),
    },
    {
      title: 'In stock now',
      key: 'stock',
      render: (_, { part }) =>
        part && (
          <Flex vertical>
            <Typography.Text type={part.lowStock ? 'danger' : undefined}>
              {formatQuantity(part.quantityAvailable, part.unit)} available
            </Typography.Text>
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              Minimum {formatQuantity(part.minimumStock)}
              {part.maximumStock !== null && `, maximum ${formatQuantity(part.maximumStock)}`}
            </Typography.Text>
          </Flex>
        ),
    },
    {
      title: 'Quantity',
      dataIndex: 'quantity',
      key: 'quantity',
      align: 'right',
      render: (quantity: number, { part }) => (
        <Typography.Text strong>{formatQuantity(quantity, part?.unit)}</Typography.Text>
      ),
    },
    ...(ordered
      ? [
          {
            title: 'Received',
            key: 'received',
            render: (_: unknown, line: PurchaseRequestLine) => (
              <Flex vertical style={{ minWidth: 120 }}>
                <span>
                  {formatQuantity(line.quantityReceived)} of {formatQuantity(line.quantity)}
                </span>
                <Progress
                  percent={(line.quantityReceived / line.quantity) * 100}
                  showInfo={false}
                  size="small"
                  strokeColor={line.quantityOutstanding === 0 ? TONES.good.mark : undefined}
                  aria-hidden
                />
              </Flex>
            ),
          },
        ]
      : []),
    {
      title: 'Estimated unit cost',
      dataIndex: 'estimatedUnitCost',
      key: 'estimatedUnitCost',
      align: 'right',
      render: (cost: number) => formatEstimate(cost, currency),
    },
    {
      title: 'Estimated cost',
      dataIndex: 'estimatedCost',
      key: 'estimatedCost',
      align: 'right',
      render: (cost: number) => formatEstimate(cost, currency),
    },
  ]

  return (
    <Table<PurchaseRequestLine>
      rowKey="id"
      columns={columns}
      dataSource={request.lines}
      pagination={false}
      scroll={{ x: 'max-content' }}
      summary={totalRow(columns.length - 1, estimatedTotal(request, currency))}
    />
  )
}

/** The last row of the parts table. */
function totalRow(labelSpan: number, total: string): () => ReactNode {
  return () => (
    <Table.Summary.Row>
      <Table.Summary.Cell index={0} colSpan={labelSpan}>
        <Typography.Text strong>Estimated total</Typography.Text>
      </Table.Summary.Cell>
      <Table.Summary.Cell index={1} align="right">
        <Typography.Text strong>{total}</Typography.Text>
      </Table.Summary.Cell>
    </Table.Summary.Row>
  )
}
