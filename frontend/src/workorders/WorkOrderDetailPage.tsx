import {
  AlertOutlined,
  ArrowLeftOutlined,
  CheckSquareOutlined,
  EditOutlined,
  FieldTimeOutlined,
  FileTextOutlined,
  HistoryOutlined,
  InboxOutlined,
  MessageOutlined,
  TeamOutlined,
  ThunderboltOutlined,
  ToolOutlined,
  UserAddOutlined,
} from '@ant-design/icons'
import { useQuery } from '@tanstack/react-query'
import {
  Alert,
  Card,
  Col,
  Descriptions,
  Empty,
  Flex,
  Result,
  Row,
  Skeleton,
  Tabs,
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
import { usePermission } from '../auth/useAuth'
import { StatusPill } from '../admin/ui/StatusPill'
import { BreakdownReportPanel } from '../failures/BreakdownReportPanel'
import { LaborPanel, NotesPanel } from './LaborAndNotes'
import { LifecycleActions } from './LifecycleActions'
import { WorkOrderPartsPanel } from './WorkOrderPartsPanel'
import { AssetCode } from '../equipment/badges'
import { AssignTechniciansModal } from './AssignTechniciansModal'
import { WorkOrderNumber, WorkOrderStatusBadge } from './badges'
import { PriorityBreakdownBadge, PriorityPanel } from './PriorityBreakdown'
import {
  ACTION,
  ASSIGNABLE,
  formatMinutes,
  HOLD_REASON,
  isOverdue,
  personName,
  PLANNABLE,
  SOURCE,
  STATUS,
  TASK_RESULT,
  TYPE,
  workOrdersApi,
  type HistoryEntry,
  type WorkOrder,
} from './workOrdersApi'

const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })

/**
 * One work order (US-05.1, sub-task 05.1.4): what to do and how (instructions and checklist), who does it, and
 * everything that happened to it. The Parts tab reserves, issues and returns spare parts (US-09.2).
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
  const canReadFailures = usePermission(Permission.FAILURE_READ)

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
                <PriorityBreakdownBadge order={order} />
              </Flex>
            </Flex>
          </Flex>
          <Flex gap={8} wrap>
            <LifecycleActions order={order} />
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
                type={order.status === 'OPEN' ? 'primary' : 'default'}
                icon={<UserAddOutlined />}
                onClick={() => setAssigning(true)}
              >
                {order.leadTechnician ? 'Reassign' : 'Assign'}
              </PermissionButton>
            )}
          </Flex>
        </Flex>
      </div>

      <ExecutionBanner order={order} />

      <Row gutter={[16, 16]}>
        <Col xs={24} lg={15}>
          <Tabs
            aria-label="Work order sections"
            items={[
              {
                key: 'overview',
                label: 'Overview',
                children: (
                  <Flex vertical gap={16}>
                    <DetailCard icon={<ToolOutlined />} title="The job">
                      <Descriptions column={{ xs: 1, sm: 2 }} size="small">
                        <Descriptions.Item label="Equipment">
                          {order.equipment ? (
                            <Flex gap={8} align="center" wrap>
                              <AssetCode code={order.equipment.assetCode} />
                              <Link to={`/equipment/${order.equipment.id}`}>
                                {order.equipment.name}
                              </Link>
                            </Flex>
                          ) : (
                            '–'
                          )}
                        </Descriptions.Item>
                        <Descriptions.Item label="Due">
                          {order.dueDate ? (
                            <>
                              {dateFormat.format(dayjs(order.dueDate).toDate())}
                              {overdue && (
                                <Typography.Text type="danger"> · Overdue</Typography.Text>
                              )}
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
                        <Descriptions.Item label="Estimated">
                          {order.execution.estimatedMinutes !== null
                            ? formatMinutes(order.execution.estimatedMinutes)
                            : '–'}
                        </Descriptions.Item>
                        <Descriptions.Item label="Worked so far">
                          {order.execution.startedAt
                            ? formatMinutes(order.execution.workedMinutes)
                            : '–'}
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
                        <Typography.Text type="secondary">
                          No instructions were given.
                        </Typography.Text>
                      )}
                    </DetailCard>

                    <DetailCard icon={<CheckSquareOutlined />} title="Task checklist">
                      {order.tasks.length > 0 ? (
                        <ol
                          aria-label="Task checklist"
                          style={{ margin: 0, paddingInlineStart: 20 }}
                        >
                          {order.tasks.map((task) => (
                            <li key={task.id} style={{ paddingBlock: 4 }}>
                              <Flex gap={8} align="center" wrap>
                                <span>{task.description}</span>
                                {task.result && (
                                  <StatusPill
                                    tone={TASK_RESULT[task.result].tone}
                                    label={TASK_RESULT[task.result].label}
                                  />
                                )}
                              </Flex>
                              {task.resultNote && (
                                <Typography.Text type="secondary">
                                  {task.resultNote}
                                </Typography.Text>
                              )}
                            </li>
                          ))}
                        </ol>
                      ) : (
                        <Typography.Text type="secondary">No checklist.</Typography.Text>
                      )}
                    </DetailCard>

                    {order.execution.startedAt && (
                      <DetailCard icon={<FieldTimeOutlined />} title="Labor hours">
                        <LaborPanel order={order} />
                      </DetailCard>
                    )}

                    <DetailCard icon={<MessageOutlined />} title="Progress notes">
                      <NotesPanel order={order} />
                    </DetailCard>
                  </Flex>
                ),
              },
              {
                key: 'parts',
                label: (
                  <span>
                    <InboxOutlined /> Parts
                  </span>
                ),
                children: (
                  <DetailCard icon={<InboxOutlined />} title="Parts">
                    <WorkOrderPartsPanel order={order} />
                  </DetailCard>
                ),
              },
            ]}
          />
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

            <DetailCard icon={<ThunderboltOutlined />} title="Priority">
              <PriorityPanel order={order} />
            </DetailCard>

            {order.failureReportId && canReadFailures && (
              <DetailCard icon={<AlertOutlined />} title="Breakdown report">
                <BreakdownReportPanel reportId={order.failureReportId} />
              </DetailCard>
            )}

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

/** What the work order is waiting for, or how it ended: hold, completion, verification or cancellation. */
function ExecutionBanner({ order }: { order: WorkOrder }) {
  const execution = order.execution
  if (order.status === 'ON_HOLD' && execution.holdReason) {
    return (
      <Alert
        type="warning"
        showIcon
        title={`On hold: ${HOLD_REASON[execution.holdReason]}`}
        description={execution.holdNote ?? undefined}
      />
    )
  }
  if ((order.status === 'COMPLETED' || order.status === 'CLOSED') && execution.completedAt) {
    return (
      <Alert
        type={order.status === 'CLOSED' ? 'success' : 'info'}
        showIcon
        title={
          order.status === 'CLOSED'
            ? `Verified by ${personName(execution.verifiedBy)} on ${formatDateTime(execution.verifiedAt)}`
            : `Completed on ${formatDateTime(execution.completedAt)}, waiting for verification`
        }
        description={
          <>
            <div>
              <Typography.Text strong>Work notes: </Typography.Text>
              {execution.workNotes}
            </div>
            <div>
              <Typography.Text strong>Parts used: </Typography.Text>
              {execution.partsUsed}
            </div>
            <div>
              <Typography.Text strong>Actual duration: </Typography.Text>
              {formatMinutes(execution.workedMinutes)}
              {execution.estimatedMinutes !== null &&
                ` (estimated ${formatMinutes(execution.estimatedMinutes)})`}
            </div>
          </>
        }
      />
    )
  }
  if (order.status === 'CANCELLED') {
    return (
      <Alert
        type="info"
        showIcon
        title={`Cancelled on ${formatDateTime(execution.cancelledAt)}`}
        description={execution.cancellationReason ?? undefined}
      />
    )
  }
  return null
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
