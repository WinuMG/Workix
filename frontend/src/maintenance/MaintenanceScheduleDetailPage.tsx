import {
  ArrowLeftOutlined,
  CalendarOutlined,
  CheckSquareOutlined,
  EditOutlined,
  FileTextOutlined,
  PauseCircleOutlined,
  PlayCircleOutlined,
  ToolOutlined,
} from '@ant-design/icons'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  App,
  Button,
  Card,
  Col,
  Descriptions,
  Empty,
  Flex,
  Popconfirm,
  Result,
  Row,
  Skeleton,
  Typography,
} from 'antd'
import type { ReactNode } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { toApiError } from '../api/errors'
import { formatDateTime } from '../admin/format'
import { IconChip } from '../admin/ui/IconChip'
import { PageHeader } from '../admin/ui/PageHeader'
import { WorkOrderNumber, WorkOrderStatusBadge } from '../workorders/badges'
import { formatMeter } from '../equipment/meterFormat'
import { DueStateBadge, NextDue } from './badges'
import {
  DUE_BASIS,
  HOURS_HINT,
  formatDay,
  intervalLabel,
  maintenanceApi,
  type Schedule,
} from './maintenanceApi'

/** A work order that is not cancelled still belongs to the current cycle: no second one is created. */
function hasOpenWorkOrder(schedule: Schedule): boolean {
  return schedule.currentWorkOrder !== null && schedule.currentWorkOrder.status !== 'CANCELLED'
}

/**
 * One preventive maintenance schedule (US-08.1, sub-tasks 08.1.2 and 08.1.3): when it is due, its checklist and
 * the work order of the current cycle. A manager can create that work order now instead of waiting for the daily
 * run, and pause or resume the schedule.
 */
export function MaintenanceScheduleDetailPage() {
  const { id } = useParams()
  const schedule = useQuery({
    queryKey: ['maintenance-schedules', id],
    queryFn: () => maintenanceApi.get(id!),
    meta: { silent: true },
    retry: false,
  })

  if (schedule.isError) {
    return (
      <Result
        status="404"
        title="Schedule not found"
        subTitle="It does not exist, or it belongs to another organization."
        extra={<Link to="/maintenance-plans">Back to the maintenance plans</Link>}
      />
    )
  }
  if (!schedule.data) {
    return <Skeleton active />
  }
  return <ScheduleDetail schedule={schedule.data} />
}

function ScheduleDetail({ schedule }: { schedule: Schedule }) {
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { message } = App.useApp()

  const saved = async (next: Schedule, text: string) => {
    queryClient.setQueryData(['maintenance-schedules', next.id], next)
    await queryClient.invalidateQueries({ queryKey: ['maintenance-schedules'] })
    void message.success(text)
  }
  const failed = (e: unknown) => {
    const apiError = toApiError(e)
    void message.error(
      apiError.code === 'STALE_VERSION'
        ? 'Someone else changed this schedule in the meantime. Reload the page and try again.'
        : apiError.message,
    )
  }

  const createWorkOrder = useMutation({
    mutationFn: () => maintenanceApi.createWorkOrder(schedule.id),
    meta: { silent: true },
    onSuccess: async (next) => {
      await queryClient.invalidateQueries({ queryKey: ['work-orders'] })
      await saved(
        next,
        `${next.currentWorkOrder?.numberLabel ?? 'The work order'} was created with the checklist.`,
      )
    },
    onError: failed,
  })
  const toggle = useMutation({
    mutationFn: () =>
      schedule.active
        ? maintenanceApi.pause(schedule.id, schedule.version)
        : maintenanceApi.resume(schedule.id, schedule.version),
    meta: { silent: true },
    onSuccess: (next) =>
      saved(next, next.active ? 'The schedule was resumed.' : 'The schedule was paused.'),
    onError: failed,
  })

  const open = hasOpenWorkOrder(schedule)
  const byHours = schedule.intervalUnit === 'HOURS'
  const actions = (
    <Flex gap={8} wrap>
      <Popconfirm
        title="Create the work order now?"
        description="It gets this schedule's checklist and is due on the next due date."
        okText="Create"
        onConfirm={() => createWorkOrder.mutate()}
        disabled={!schedule.active || open}
      >
        <Button
          type="primary"
          icon={<ToolOutlined />}
          loading={createWorkOrder.isPending}
          disabled={!schedule.active || open}
          title={
            !schedule.active
              ? 'A paused schedule creates no work orders.'
              : open
                ? 'This cycle already has its work order.'
                : undefined
          }
        >
          Create work order now
        </Button>
      </Popconfirm>
      <Button
        icon={<EditOutlined />}
        onClick={() => navigate(`/maintenance-plans/${schedule.id}/edit`)}
      >
        Edit
      </Button>
      <Popconfirm
        title={schedule.active ? 'Pause this schedule?' : 'Resume this schedule?'}
        description={
          schedule.active
            ? 'No work orders are created while it is paused.'
            : 'Work orders are created again from the next due date.'
        }
        okText={schedule.active ? 'Pause' : 'Resume'}
        onConfirm={() => toggle.mutate()}
      >
        <Button
          icon={schedule.active ? <PauseCircleOutlined /> : <PlayCircleOutlined />}
          loading={toggle.isPending}
        >
          {schedule.active ? 'Pause' : 'Resume'}
        </Button>
      </Popconfirm>
    </Flex>
  )

  return (
    <Flex vertical gap={16}>
      <div>
        <Link to="/maintenance-plans">
          <ArrowLeftOutlined /> Maintenance plans
        </Link>
      </div>
      <PageHeader
        icon={<CalendarOutlined />}
        title={schedule.title}
        description={
          schedule.equipment
            ? `${schedule.equipment.assetCode} · ${schedule.equipment.name}`
            : undefined
        }
        actions={actions}
      />
      {!schedule.active && (
        <Alert
          type="info"
          showIcon
          title="This schedule is paused. It creates no work orders until it is resumed."
        />
      )}
      {schedule.dueState === 'OVERDUE' && (
        <Alert
          type="error"
          showIcon
          title={`This maintenance is overdue: the grace period of ${schedule.gracePeriodDays} days after ${formatDay(schedule.nextDueDate)} has passed.`}
        />
      )}

      <Row gutter={[16, 16]}>
        <Col xs={24} lg={14}>
          <DetailCard icon={<CalendarOutlined />} title="Schedule">
            <Descriptions column={{ xs: 1, md: 2 }} size="small">
              <Descriptions.Item label="State">
                <DueStateBadge schedule={schedule} />
              </Descriptions.Item>
              <Descriptions.Item label="Interval">
                {intervalLabel(schedule.intervalValue, schedule.intervalUnit)}
              </Descriptions.Item>
              <Descriptions.Item label="Next due">
                <NextDue schedule={schedule} />
              </Descriptions.Item>
              <Descriptions.Item label="Last completed">
                {formatDay(schedule.lastCompletedOn)}
              </Descriptions.Item>
              {byHours ? (
                <Descriptions.Item label="Meter">
                  {schedule.currentReading === null
                    ? '–'
                    : `${formatMeter(schedule.currentReading)} now`}
                </Descriptions.Item>
              ) : (
                <Descriptions.Item label="After each job">
                  {DUE_BASIS[schedule.dueBasis].label}
                </Descriptions.Item>
              )}
              <Descriptions.Item label="Line shutdown">
                {schedule.needsLineShutdown ? 'Needed' : 'Not needed'}
              </Descriptions.Item>
              <Descriptions.Item label="Lead time">{days(schedule.leadTimeDays)}</Descriptions.Item>
              <Descriptions.Item label="Grace period">
                {days(schedule.gracePeriodDays)}
              </Descriptions.Item>
              <Descriptions.Item label="Last changed">
                {formatDateTime(schedule.updatedAt)}
              </Descriptions.Item>
            </Descriptions>
            <Typography.Paragraph type="secondary" style={{ marginTop: 12, marginBottom: 0 }}>
              {byHours ? HOURS_HINT : DUE_BASIS[schedule.dueBasis].hint}
            </Typography.Paragraph>
          </DetailCard>
        </Col>
        <Col xs={24} lg={10}>
          <DetailCard icon={<ToolOutlined />} title="Current work order">
            {schedule.currentWorkOrder ? (
              <Flex vertical gap={8}>
                <Flex gap={8} align="center" wrap>
                  <Link to={`/work-orders/${schedule.currentWorkOrder.id}`}>
                    <WorkOrderNumber label={schedule.currentWorkOrder.numberLabel} />
                  </Link>
                  <WorkOrderStatusBadge status={schedule.currentWorkOrder.status} />
                </Flex>
                <Typography.Text type="secondary">
                  {schedule.currentWorkOrder.status === 'CANCELLED'
                    ? 'It was cancelled, so a new one can be created for this cycle.'
                    : 'Closing it sets the next due date.'}
                </Typography.Text>
              </Flex>
            ) : (
              <Empty
                image={Empty.PRESENTED_IMAGE_SIMPLE}
                description={
                  schedule.active
                    ? `It is created on ${formatDay(schedule.workOrderDate)}, ${days(schedule.leadTimeDays)} before the due date.`
                    : 'None. The schedule is paused.'
                }
              />
            )}
          </DetailCard>
        </Col>
        <Col xs={24} lg={14}>
          <DetailCard icon={<CheckSquareOutlined />} title="Checklist template">
            {schedule.tasks.length === 0 ? (
              <Typography.Text type="secondary">
                No checklist. Edit the schedule to add steps.
              </Typography.Text>
            ) : (
              <ol style={{ margin: 0, paddingLeft: 20 }}>
                {schedule.tasks.map((task) => (
                  <li key={task.position} style={{ padding: '4px 0' }}>
                    {task.description}
                  </li>
                ))}
              </ol>
            )}
          </DetailCard>
        </Col>
        <Col xs={24} lg={10}>
          <DetailCard icon={<FileTextOutlined />} title="Maintenance instructions">
            {schedule.maintenanceInstructions ? (
              <Typography.Paragraph style={{ whiteSpace: 'pre-wrap', marginBottom: 0 }}>
                {schedule.maintenanceInstructions}
              </Typography.Paragraph>
            ) : (
              <Typography.Text type="secondary">None.</Typography.Text>
            )}
          </DetailCard>
        </Col>
      </Row>
    </Flex>
  )
}

function days(count: number): string {
  return `${count} ${count === 1 ? 'day' : 'days'}`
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
      style={{ height: '100%' }}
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
