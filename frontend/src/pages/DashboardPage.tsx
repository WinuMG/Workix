import {
  AlertOutlined,
  AppstoreOutlined,
  ArrowRightOutlined,
  BulbOutlined,
  CheckCircleOutlined,
  ClockCircleOutlined,
  FileSearchOutlined,
  FireOutlined,
  PauseCircleOutlined,
  PlusOutlined,
  ShoppingCartOutlined,
  ThunderboltOutlined,
  ToolOutlined,
  UserAddOutlined,
} from '@ant-design/icons'
import { useQuery } from '@tanstack/react-query'
import { Button, Card, Col, Empty, Flex, Progress, Row, Skeleton, Typography, theme } from 'antd'
import dayjs from 'dayjs'
import { useState, type CSSProperties, type MouseEvent, type ReactNode } from 'react'
import { Link, useNavigate } from 'react-router'
import { IconChip } from '../admin/ui/IconChip'
import { StatRow, StatTile } from '../admin/ui/StatTile'
import { TONES, type Tone } from '../admin/ui/tones'
import { Permission } from '../auth/permissions'
import { useAuth, usePermissionCheck } from '../auth/useAuth'
import {
  STATUS as EQUIPMENT_STATUS,
  equipmentApi,
  type EquipmentStatus,
} from '../equipment/equipmentApi'
import { OverdueInvestigationsPanel } from '../investigations/OverdueInvestigationsPanel'
import { NAVIGATION } from '../layout/navigation'
import { PendingApprovalsPanel } from '../purchasing/PendingApprovalsPanel'
import { PendingRecommendationsPanel } from '../recommendations/PendingRecommendationsPanel'
import { PriorityBadge, WorkOrderNumber } from '../workorders/badges'
import {
  PRIORITY,
  UNFINISHED,
  isOverdue,
  workOrdersApi,
  type WorkOrderFilter,
  type WorkOrderSummary,
} from '../workorders/workOrdersApi'

const BRAND_GRADIENT = 'linear-gradient(135deg, #0d3f4f 0%, #1a5d75 45%, #2b88a8 100%)'

/** The dashboard's panels: rounded, lifted a little off the page, no rule under the heading. */
const PANEL: CSSProperties = {
  height: '100%',
  borderRadius: 16,
  boxShadow: '0 1px 2px rgba(16, 42, 56, 0.04), 0 6px 20px rgba(16, 42, 56, 0.06)',
}
const PANEL_STYLES = { header: { borderBottom: 'none', minHeight: 60 }, body: { paddingTop: 0 } }

const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })
const longDate = new Intl.DateTimeFormat(undefined, {
  weekday: 'long',
  day: 'numeric',
  month: 'long',
  year: 'numeric',
})

function greeting(hour: number): string {
  if (hour < 12) {
    return 'Good morning'
  }
  return hour < 17 ? 'Good afternoon' : 'Good evening'
}

/** "MAINTENANCE_MANAGER" becomes "Maintenance manager". */
function roleLabel(role: string): string {
  const words = role.replaceAll('_', ' ').toLowerCase()
  return words.charAt(0).toUpperCase() + words.slice(1)
}

/** Lifts a card-like button a little while the pointer is on it. */
const lift = {
  onMouseEnter: (event: MouseEvent<HTMLElement>) => {
    event.currentTarget.style.boxShadow = '0 8px 20px rgba(16, 42, 56, 0.10)'
    event.currentTarget.style.transform = 'translateY(-2px)'
  },
  onMouseLeave: (event: MouseEvent<HTMLElement>) => {
    event.currentTarget.style.boxShadow = 'none'
    event.currentTarget.style.transform = 'none'
  },
}

/**
 * The start page: a greeting, the actions this user can take, and, as far as their permissions reach, how the
 * work and the equipment stand right now. Every number opens the list behind it.
 */
export function DashboardPage() {
  const can = usePermissionCheck()
  const seesWork = can(Permission.WORK_ORDER_READ)
  const seesEquipment = can(Permission.EQUIPMENT_READ)
  const managesInvestigations = can(Permission.FAILURE_INVESTIGATE)
  const approvesPurchases = can(Permission.PURCHASE_REQUEST_APPROVE)
  const seesRecommendations = can(Permission.RECOMMENDATION_READ)

  return (
    <Flex vertical gap={20}>
      <Hero />
      {seesWork && <WorkOrderTiles />}
      {(seesWork || seesEquipment) && (
        <Row gutter={[20, 20]}>
          {seesWork && (
            <Col xs={24} xl={seesEquipment ? 15 : 24}>
              <UrgentWork />
            </Col>
          )}
          {seesEquipment && (
            <Col xs={24} xl={seesWork ? 9 : 24}>
              <EquipmentHealth />
            </Col>
          )}
        </Row>
      )}
      {approvesPurchases && (
        <PendingApprovalsPanel
          style={PANEL}
          styles={PANEL_STYLES}
          title={
            <PanelTitle
              icon={<ShoppingCartOutlined />}
              tone="warning"
              title="Purchases to approve"
            />
          }
        />
      )}
      {seesRecommendations && (
        <PendingRecommendationsPanel
          style={PANEL}
          styles={PANEL_STYLES}
          title={
            <PanelTitle icon={<BulbOutlined />} tone="warning" title="Recommendations to review" />
          }
        />
      )}
      {managesInvestigations && (
        <OverdueInvestigationsPanel
          style={PANEL}
          styles={PANEL_STYLES}
          title={
            <PanelTitle
              icon={<FileSearchOutlined />}
              tone="critical"
              title="Overdue investigations"
            />
          }
        />
      )}
      <Shortcuts />
    </Flex>
  )
}

function Hero() {
  const { user } = useAuth()
  const navigate = useNavigate()
  const can = usePermissionCheck()
  const [now] = useState(() => new Date())

  const actions: { label: string; icon: ReactNode; path: string; permission: Permission }[] = [
    {
      label: 'Report breakdown',
      icon: <AlertOutlined />,
      path: '/breakdowns/new',
      permission: Permission.BREAKDOWN_REPORT,
    },
    {
      label: 'New work order',
      icon: <PlusOutlined />,
      path: '/work-orders/new',
      permission: Permission.WORK_ORDER_MANAGE,
    },
    {
      label: 'Add equipment',
      icon: <PlusOutlined />,
      path: '/equipment/new',
      permission: Permission.EQUIPMENT_MANAGE,
    },
    {
      label: 'Invite user',
      icon: <UserAddOutlined />,
      path: '/admin/users',
      permission: Permission.USER_MANAGE,
    },
  ]
  const allowed = actions.filter((action) => can(action.permission))

  return (
    <section
      aria-label="Welcome"
      style={{
        position: 'relative',
        overflow: 'hidden',
        borderRadius: 20,
        padding: '28px 32px',
        background: BRAND_GRADIENT,
        color: '#ffffff',
        boxShadow: '0 12px 32px rgba(13, 63, 79, 0.25)',
      }}
    >
      <Decoration />
      <Flex justify="space-between" align="center" gap={24} wrap style={{ position: 'relative' }}>
        <Flex vertical gap={10} style={{ minWidth: 0 }}>
          <Typography.Text style={{ color: 'rgba(255,255,255,0.78)', fontSize: 14 }}>
            {longDate.format(now)}
          </Typography.Text>
          <Typography.Title
            level={2}
            style={{ color: '#ffffff', margin: 0, fontSize: 30, lineHeight: 1.2 }}
          >
            {greeting(now.getHours())}, {user?.fullName}
          </Typography.Title>
          <Flex gap={8} wrap>
            {user?.roles.map((role) => (
              <span
                key={role}
                style={{
                  padding: '3px 12px',
                  borderRadius: 999,
                  fontSize: 13,
                  background: 'rgba(255,255,255,0.16)',
                  border: '1px solid rgba(255,255,255,0.25)',
                }}
              >
                {roleLabel(role)}
              </span>
            ))}
          </Flex>
        </Flex>
        {allowed.length > 0 && (
          <Flex gap={10} wrap>
            {allowed.map((action, index) => (
              <Button
                key={action.path}
                size="large"
                icon={action.icon}
                onClick={() => navigate(action.path)}
                style={
                  index === 0
                    ? {
                        background: '#ffffff',
                        color:
                          action.permission === Permission.BREAKDOWN_REPORT
                            ? TONES.critical.glyph
                            : TONES.accent.glyph,
                        border: 'none',
                        fontWeight: 600,
                        boxShadow: '0 4px 14px rgba(0,0,0,0.18)',
                      }
                    : {
                        background: 'rgba(255,255,255,0.12)',
                        color: '#ffffff',
                        border: '1px solid rgba(255,255,255,0.35)',
                      }
                }
              >
                {action.label}
              </Button>
            ))}
          </Flex>
        )}
      </Flex>
    </section>
  )
}

/** Soft circles in the banner's corner: shape without meaning. */
function Decoration() {
  const circle = (size: number, top: number, right: number, opacity: number) => (
    <span
      aria-hidden
      style={{
        position: 'absolute',
        width: size,
        height: size,
        top,
        right,
        borderRadius: '50%',
        background: `rgba(255,255,255,${opacity})`,
      }}
    />
  )
  return (
    <>
      {circle(280, -130, -70, 0.07)}
      {circle(160, 50, 140, 0.05)}
      {circle(90, -30, 290, 0.06)}
    </>
  )
}

/** The number of orders that match a filter: one row is enough to read the total. */
function useWorkOrderCount(key: string, filter: WorkOrderFilter) {
  return useQuery({
    queryKey: ['work-orders', 'dashboard', key, filter],
    queryFn: async () => (await workOrdersApi.list({ ...filter, page: 0, size: 1 })).totalElements,
  })
}

function WorkOrderTiles() {
  const navigate = useNavigate()
  const yesterday = dayjs().subtract(1, 'day').format('YYYY-MM-DD')
  const open = useWorkOrderCount('open', { status: UNFINISHED })
  const urgent = useWorkOrderCount('urgent', { status: UNFINISHED, priority: ['CRITICAL', 'HIGH'] })
  const overdue = useWorkOrderCount('overdue', { status: UNFINISHED, dueTo: yesterday })
  const inProgress = useWorkOrderCount('in-progress', { status: ['IN_PROGRESS'] })
  const unfinished = UNFINISHED.map((status) => `status=${status}`).join('&')

  return (
    <StatRow>
      <StatTile
        label="Open work orders"
        value={open.data}
        loading={open.isPending}
        icon={<ToolOutlined />}
        tone="accent"
        hint="Not finished yet"
        onClick={() => navigate(`/work-orders?${unfinished}`)}
      />
      <StatTile
        label="Critical and high"
        value={urgent.data}
        loading={urgent.isPending}
        icon={<FireOutlined />}
        tone="critical"
        hint="Open and most urgent"
        onClick={() => navigate(`/work-orders?${unfinished}&priority=CRITICAL&priority=HIGH`)}
      />
      <StatTile
        label="Overdue"
        value={overdue.data}
        loading={overdue.isPending}
        icon={<ClockCircleOutlined />}
        tone="warning"
        hint="Past their due date"
        onClick={() => navigate(`/work-orders?${unfinished}&dueTo=${yesterday}`)}
      />
      <StatTile
        label="In progress"
        value={inProgress.data}
        loading={inProgress.isPending}
        icon={<ThunderboltOutlined />}
        tone="good"
        hint="Being worked on now"
        onClick={() => navigate('/work-orders?status=IN_PROGRESS')}
      />
    </StatRow>
  )
}

function PanelTitle({
  icon,
  title,
  tone = 'accent',
}: {
  icon: ReactNode
  title: string
  tone?: Tone
}) {
  return (
    <Flex gap={12} align="center">
      <IconChip icon={icon} size={34} tone={tone} />
      <span style={{ fontSize: 16, minWidth: 0, whiteSpace: 'normal' }}>{title}</span>
    </Flex>
  )
}

/** The five most urgent unfinished orders; a technician, who does not plan work, sees their own. */
function UrgentWork() {
  const { user } = useAuth()
  const can = usePermissionCheck()
  const { token } = theme.useToken()
  const navigate = useNavigate()
  const ownWorkOnly = can(Permission.WORK_ORDER_EXECUTE) && !can(Permission.WORK_ORDER_MANAGE)
  const filter: WorkOrderFilter = {
    status: UNFINISHED,
    page: 0,
    size: 5,
    ...(ownWorkOnly ? { technicianId: user?.id } : {}),
  }
  const orders = useQuery({
    queryKey: ['work-orders', 'dashboard', 'urgent-list', filter],
    queryFn: () => workOrdersApi.list(filter),
  })

  return (
    <Card
      style={PANEL}
      styles={PANEL_STYLES}
      title={
        <PanelTitle
          icon={<FireOutlined />}
          tone="critical"
          title={ownWorkOnly ? 'My most urgent work' : 'Needs attention'}
        />
      }
      extra={
        <Link to={ownWorkOnly ? '/my-work-orders' : '/work-orders'}>
          View all <ArrowRightOutlined />
        </Link>
      }
    >
      {orders.isPending ? (
        <Skeleton active />
      ) : orders.data && orders.data.content.length > 0 ? (
        <Flex vertical gap={10}>
          {orders.data.content.map((order) => (
            <WorkRow
              key={order.id}
              order={order}
              onOpen={() => navigate(`/work-orders/${order.id}`)}
            />
          ))}
        </Flex>
      ) : (
        <Empty
          image={<CheckCircleOutlined style={{ fontSize: 48, color: TONES.good.mark }} />}
          description="All clear: no unfinished work orders."
          style={{ padding: 24, color: token.colorTextSecondary }}
        />
      )}
    </Card>
  )
}

function WorkRow({ order, onOpen }: { order: WorkOrderSummary; onOpen: () => void }) {
  const { token } = theme.useToken()
  const late = isOverdue(order)
  return (
    <button
      type="button"
      onClick={onOpen}
      {...lift}
      style={{
        all: 'unset',
        boxSizing: 'border-box',
        cursor: 'pointer',
        display: 'flex',
        alignItems: 'center',
        gap: 14,
        padding: '12px 14px',
        borderRadius: 12,
        border: `1px solid ${token.colorBorderSecondary}`,
        borderLeft: `4px solid ${TONES[PRIORITY[order.priority].tone].mark}`,
        background: token.colorBgContainer,
        transition: 'box-shadow .2s, transform .2s',
      }}
    >
      <Flex vertical gap={4} style={{ flex: 1, minWidth: 0 }}>
        <Flex gap={8} align="center" style={{ minWidth: 0 }}>
          <WorkOrderNumber label={order.numberLabel} />
          <Typography.Text strong ellipsis>
            {order.title}
          </Typography.Text>
        </Flex>
        <Typography.Text type="secondary" style={{ fontSize: 13 }}>
          {order.equipment
            ? `${order.equipment.assetCode} · ${order.equipment.name}`
            : 'No equipment'}
          {order.dueDate && (
            <span
              style={{
                color: late ? TONES.critical.glyph : undefined,
                fontWeight: late ? 600 : 400,
              }}
            >
              {' · '}
              {late ? 'Overdue since ' : 'Due '}
              {dateFormat.format(dayjs(order.dueDate).toDate())}
            </span>
          )}
        </Typography.Text>
      </Flex>
      <PriorityBadge priority={order.priority} score={order.priorityScore} />
    </button>
  )
}

function AvailabilityLabel({ percent }: { percent?: number }) {
  const { token } = theme.useToken()
  return (
    <Flex vertical align="center">
      <span style={{ fontSize: 28, fontWeight: 700, color: token.colorText }}>{percent}%</span>
      <span style={{ fontSize: 12, color: token.colorTextSecondary }}>running</span>
    </Flex>
  )
}

const availabilityLabel = (percent?: number) => <AvailabilityLabel percent={percent} />

const HEALTH_ORDER: EquipmentStatus[] = ['RUNNING', 'UNDER_MAINTENANCE', 'STOPPED']
const HEALTH_ICON: Partial<Record<EquipmentStatus, ReactNode>> = {
  RUNNING: <CheckCircleOutlined />,
  UNDER_MAINTENANCE: <ToolOutlined />,
  STOPPED: <PauseCircleOutlined />,
}

/** How much of the equipment in service is running, and what the rest is doing. */
function EquipmentHealth() {
  const navigate = useNavigate()
  const { token } = theme.useToken()
  const summary = useQuery({ queryKey: ['equipment', 'summary'], queryFn: equipmentApi.summary })
  const data = summary.data
  const inService = data ? data.total - data.byStatus.RETIRED : 0
  const running = data?.byStatus.RUNNING ?? 0
  const availability = inService > 0 ? Math.round((running / inService) * 100) : 0

  return (
    <Card
      style={PANEL}
      styles={PANEL_STYLES}
      title={<PanelTitle icon={<AppstoreOutlined />} title="Equipment health" />}
      extra={
        <Link to="/equipment">
          Equipment <ArrowRightOutlined />
        </Link>
      }
    >
      {!data ? (
        <Skeleton active />
      ) : inService === 0 ? (
        <Empty description="No equipment in service yet." style={{ padding: 24 }} />
      ) : (
        <Flex vertical gap={18}>
          <Flex align="center" gap={20} wrap>
            <Progress
              type="dashboard"
              percent={availability}
              size={132}
              strokeWidth={10}
              strokeColor={{ '0%': '#2b88a8', '100%': TONES.good.mark }}
              format={availabilityLabel}
            />
            <Flex vertical gap={4} style={{ flex: 1, minWidth: 160 }}>
              <Typography.Text style={{ fontSize: 15 }}>
                <strong>{running}</strong> of <strong>{inService}</strong> machines in service are
                running.
              </Typography.Text>
              {data.criticalInService > 0 && (
                <Typography.Text type="secondary">
                  {data.criticalInService} critical{' '}
                  {data.criticalInService === 1 ? 'machine' : 'machines'} in service.
                </Typography.Text>
              )}
            </Flex>
          </Flex>

          <div
            role="img"
            aria-label={HEALTH_ORDER.map(
              (status) => `${EQUIPMENT_STATUS[status].label}: ${data.byStatus[status]}`,
            ).join(', ')}
            style={{
              display: 'flex',
              gap: 2,
              height: 10,
              borderRadius: 999,
              overflow: 'hidden',
              background: token.colorFillSecondary,
            }}
          >
            {HEALTH_ORDER.map((status) => (
              <span
                key={status}
                style={{
                  width: `${(data.byStatus[status] / inService) * 100}%`,
                  background: TONES[EQUIPMENT_STATUS[status].tone].mark,
                }}
              />
            ))}
          </div>

          <Flex vertical gap={8}>
            {HEALTH_ORDER.map((status) => (
              <button
                key={status}
                type="button"
                onClick={() => navigate(`/equipment?status=${status}`)}
                style={{
                  all: 'unset',
                  boxSizing: 'border-box',
                  cursor: 'pointer',
                  display: 'flex',
                  alignItems: 'center',
                  gap: 12,
                  padding: '8px 12px',
                  borderRadius: 10,
                  background: TONES[EQUIPMENT_STATUS[status].tone].tint,
                }}
              >
                <IconChip
                  icon={HEALTH_ICON[status]}
                  size={28}
                  tone={EQUIPMENT_STATUS[status].tone}
                />
                <span style={{ flex: 1 }}>{EQUIPMENT_STATUS[status].label}</span>
                <strong style={{ fontSize: 16 }}>{data.byStatus[status]}</strong>
              </button>
            ))}
          </Flex>
        </Flex>
      )}
    </Card>
  )
}

const SHORTCUT_TONES: Tone[] = ['accent', 'good', 'serious', 'warning', 'critical']

/** Every page this user may open, as tiles. */
function Shortcuts() {
  const can = usePermissionCheck()
  const { token } = theme.useToken()
  const navigate = useNavigate()
  const items = NAVIGATION.flatMap((group) => group.items).filter(
    (item) => item.path !== '/' && (item.permission === undefined || can(item.permission)),
  )
  if (items.length === 0) {
    return null
  }

  return (
    <section aria-label="Go to">
      <Typography.Title level={4} style={{ marginTop: 4, marginBottom: 12 }}>
        Go to
      </Typography.Title>
      <div
        style={{
          display: 'grid',
          gap: 12,
          gridTemplateColumns: 'repeat(auto-fill, minmax(200px, 1fr))',
        }}
      >
        {items.map((item, index) => (
          <button
            key={item.path}
            type="button"
            onClick={() => navigate(item.path)}
            {...lift}
            style={{
              all: 'unset',
              boxSizing: 'border-box',
              cursor: 'pointer',
              display: 'flex',
              alignItems: 'center',
              gap: 12,
              padding: '14px 16px',
              borderRadius: 14,
              background: token.colorBgContainer,
              border: `1px solid ${token.colorBorderSecondary}`,
              transition: 'box-shadow .2s, transform .2s',
            }}
          >
            <IconChip
              icon={item.icon}
              size={38}
              tone={SHORTCUT_TONES[index % SHORTCUT_TONES.length]}
            />
            <span style={{ flex: 1, fontWeight: 500 }}>{item.label}</span>
            <ArrowRightOutlined style={{ color: token.colorTextTertiary }} />
          </button>
        ))}
      </div>
    </section>
  )
}
