import {
  ArrowLeftOutlined,
  CheckSquareOutlined,
  EditOutlined,
  FileTextOutlined,
  HistoryOutlined,
  TeamOutlined,
  ToolOutlined,
  UserAddOutlined,
} from '@ant-design/icons'
import { useQuery } from '@tanstack/react-query'
import {
  Card,
  Col,
  Descriptions,
  Empty,
  Flex,
  Result,
  Row,
  Skeleton,
  Timeline,
  Typography,
  theme,
} from 'antd'
import dayjs from 'dayjs'
import type { ReactNode } from 'react'
import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { formatDateTime } from '../admin/format'
import { IconChip } from '../admin/ui/IconChip'
import { Permission } from '../auth/permissions'
import { PermissionButton } from '../auth/PermissionButton'
import { AssetCode } from '../equipment/badges'
import { AssignTechniciansModal } from './AssignTechniciansModal'
import { PriorityBadge, WorkOrderNumber, WorkOrderStatusBadge } from './badges'
import {
  ACTION,
  ASSIGNABLE,
  isOverdue,
  personName,
  PLANNABLE,
  SOURCE,
  STATUS,
  TYPE,
  workOrdersApi,
  type HistoryEntry,
  type WorkOrder,
} from './workOrdersApi'

const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })

/**
 * One work order (US-05.1, sub-task 05.1.4): what to do and how (instructions and checklist), who does it, and
 * everything that happened to it.
 */
export function WorkOrderDetailPage() {
  const { id } = useParams()
  const workOrder = useQuery({
    queryKey: ['work-orders', id],
    queryFn: () => workOrdersApi.get(id!),
    meta: { silent: true },
    retry: false,
  })

  if (workOrder.isError) {
    return (
      <Result
        status="404"
        title="Work order not found"
        subTitle="It does not exist, or it belongs to another organization."
        extra={<Link to="/work-orders">Back to the work orders</Link>}
      />
    )
  }
  if (!workOrder.data) {
    return <Skeleton active />
  }
  return <WorkOrderDetail order={workOrder.data} />
}

function WorkOrderDetail({ order }: { order: WorkOrder }) {
  const navigate = useNavigate()
  const { token } = theme.useToken()
  const [assigning, setAssigning] = useState(false)
  const canAssign = ASSIGNABLE.includes(order.status)
  const canEdit = PLANNABLE.includes(order.status)
  const overdue = isOverdue(order)

  return (
    <Flex vertical gap={16}>
      <div>
        <Link to="/work-orders">
          <ArrowLeftOutlined /> Work orders
        </Link>
      </div>

      <div
        style={{
          background: `linear-gradient(120deg, ${token.colorPrimaryBg} 0%, ${token.colorBgContainer} 58%)`,
          border: `1px solid ${token.colorBorderSecondary}`,
          borderRadius: token.borderRadiusLG,
          padding: 20,
        }}
      >
        <Flex align="center" justify="space-between" gap={16} wrap>
          <Flex align="center" gap={16} style={{ minWidth: 0 }}>
            <IconChip icon={<ToolOutlined />} variant="solid" size={56} />
            <Flex vertical gap={6} style={{ minWidth: 0 }}>
              <Flex gap={8} align="center" wrap>
                <WorkOrderNumber label={order.numberLabel} />
                <Typography.Text type="secondary">
                  {TYPE[order.type].label} · {SOURCE[order.source]}
                </Typography.Text>
              </Flex>
              <Typography.Title level={2} style={{ margin: 0, fontSize: 24, lineHeight: 1.25 }}>
                {order.title}
              </Typography.Title>
              <Flex gap={8} wrap>
                <WorkOrderStatusBadge status={order.status} />
                <PriorityBadge priority={order.priority} score={order.priorityScore} />
              </Flex>
            </Flex>
          </Flex>
          <Flex gap={8} wrap>
            {canEdit && (
              <PermissionButton
                permission={Permission.WORK_ORDER_MANAGE}
                whenDenied="hide"
                icon={<EditOutlined />}
                onClick={() => navigate(`/work-orders/${order.id}/edit`)}
              >
                Edit
              </PermissionButton>
            )}
            {canAssign && (
              <PermissionButton
                permission={Permission.WORK_ORDER_MANAGE}
                whenDenied="hide"
                type="primary"
                icon={<UserAddOutlined />}
                onClick={() => setAssigning(true)}
              >
                {order.leadTechnician ? 'Reassign' : 'Assign'}
              </PermissionButton>
            )}
          </Flex>
        </Flex>
      </div>

      <Row gutter={[16, 16]}>
        <Col xs={24} lg={15}>
          <Flex vertical gap={16}>
            <DetailCard icon={<ToolOutlined />} title="The job">
              <Descriptions column={{ xs: 1, sm: 2 }} size="small">
                <Descriptions.Item label="Equipment">
                  {order.equipment ? (
                    <Flex gap={8} align="center" wrap>
                      <AssetCode code={order.equipment.assetCode} />
                      <Link to={`/equipment/${order.equipment.id}`}>{order.equipment.name}</Link>
                    </Flex>
                  ) : (
                    '–'
                  )}
                </Descriptions.Item>
                <Descriptions.Item label="Due">
                  {order.dueDate ? (
                    <>
                      {dateFormat.format(dayjs(order.dueDate).toDate())}
                      {overdue && <Typography.Text type="danger"> · Overdue</Typography.Text>}
                    </>
                  ) : (
                    '–'
                  )}
                </Descriptions.Item>
                <Descriptions.Item label="Created">
                  {formatDateTime(order.createdAt)} by {personName(order.createdBy)}
                </Descriptions.Item>
                <Descriptions.Item label="Last changed">
                  {formatDateTime(order.updatedAt)}
                </Descriptions.Item>
                {order.description && (
                  <Descriptions.Item label="Description" span="filled">
                    <Typography.Paragraph style={{ whiteSpace: 'pre-wrap', margin: 0 }}>
                      {order.description}
                    </Typography.Paragraph>
                  </Descriptions.Item>
                )}
              </Descriptions>
            </DetailCard>

            <DetailCard icon={<FileTextOutlined />} title="Maintenance instructions">
              {order.maintenanceInstructions ? (
                <Typography.Paragraph style={{ whiteSpace: 'pre-wrap', margin: 0 }}>
                  {order.maintenanceInstructions}
                </Typography.Paragraph>
              ) : (
                <Typography.Text type="secondary">No instructions were given.</Typography.Text>
              )}
            </DetailCard>

            <DetailCard icon={<CheckSquareOutlined />} title="Task checklist">
              {order.tasks.length > 0 ? (
                <ol aria-label="Task checklist" style={{ margin: 0, paddingInlineStart: 20 }}>
                  {order.tasks.map((task) => (
                    <li key={task.id} style={{ paddingBlock: 4 }}>
                      {task.description}
                    </li>
                  ))}
                </ol>
              ) : (
                <Typography.Text type="secondary">No checklist.</Typography.Text>
              )}
            </DetailCard>
          </Flex>
        </Col>

        <Col xs={24} lg={9}>
          <Flex vertical gap={16}>
            <DetailCard icon={<TeamOutlined />} title="Technicians">
              <Descriptions column={1} size="small">
                <Descriptions.Item label="Lead">
                  {order.leadTechnician ? (
                    personName(order.leadTechnician)
                  ) : (
                    <Typography.Text type="secondary">Not assigned yet</Typography.Text>
                  )}
                </Descriptions.Item>
                <Descriptions.Item label="Helpers">
                  {order.helpers.length > 0
                    ? order.helpers.map((helper) => personName(helper)).join(', ')
                    : '–'}
                </Descriptions.Item>
              </Descriptions>
            </DetailCard>

            <DetailCard icon={<HistoryOutlined />} title="Status history">
              {order.history.length > 0 ? (
                <Timeline
                  items={[...order.history].reverse().map((entry) => ({
                    key: entry.id,
                    content: <HistoryItem entry={entry} />,
                  }))}
                />
              ) : (
                <Empty description="No history" image={Empty.PRESENTED_IMAGE_SIMPLE} />
              )}
            </DetailCard>
          </Flex>
        </Col>
      </Row>

      <AssignTechniciansModal order={order} open={assigning} onClose={() => setAssigning(false)} />
    </Flex>
  )
}

/** One status history entry: what happened, to whom, by whom and when. */
function HistoryItem({ entry }: { entry: HistoryEntry }) {
  const leadChanged = entry.previousLeadTechnician !== null
  const statusChanged = entry.fromStatus !== null && entry.fromStatus !== entry.toStatus
  return (
    <Flex vertical gap={2}>
      <Typography.Text strong>
        {ACTION[entry.action]}
        {statusChanged && (
          <Typography.Text type="secondary">
            {' '}
            ({STATUS[entry.fromStatus!].label} → {STATUS[entry.toStatus].label})
          </Typography.Text>
        )}
      </Typography.Text>
      {(entry.action === 'ASSIGNED' || entry.action === 'REASSIGNED') && (
        <Typography.Text>
          {leadChanged
            ? `Lead: ${personName(entry.previousLeadTechnician)} → ${personName(entry.leadTechnician)}`
            : `Lead: ${personName(entry.leadTechnician)}`}
          {entry.helpers.length > 0
            ? ` · Helpers: ${entry.helpers.map((helper) => personName(helper)).join(', ')}`
            : ' · No helpers'}
        </Typography.Text>
      )}
      {entry.reason && <Typography.Text italic>“{entry.reason}”</Typography.Text>}
      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
        {formatDateTime(entry.at)} · {personName(entry.changedBy)}
      </Typography.Text>
    </Flex>
  )
}

function DetailCard({
  icon,
  title,
  children,
}: {
  icon: ReactNode
  title: string
  children: ReactNode
}) {
  return (
    <Card
      title={
        <Flex gap={10} align="center">
          <IconChip icon={icon} size={28} />
          {title}
        </Flex>
      }
    >
      {children}
    </Card>
  )
}
