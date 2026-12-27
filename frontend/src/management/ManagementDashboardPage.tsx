import {
  CheckCircleOutlined,
  ClockCircleOutlined,
  FundProjectionScreenOutlined,
  InboxOutlined,
  InfoCircleOutlined,
  ReloadOutlined,
  SafetyCertificateOutlined,
  ThunderboltOutlined,
  ToolOutlined,
  WalletOutlined,
} from '@ant-design/icons'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import {
  Button,
  Card,
  Col,
  Empty,
  Flex,
  Result,
  Row,
  Segmented,
  Select,
  Skeleton,
  Tooltip,
  Typography,
} from 'antd'
import dayjs from 'dayjs'
import { useState, type ReactNode } from 'react'
import { Link, useSearchParams } from 'react-router'
import { formatMoney } from '../admin/format'
import { Meter } from '../admin/ui/Meter'
import { PageHeader } from '../admin/ui/PageHeader'
import { StatTile } from '../admin/ui/StatTile'
import type { Tone } from '../admin/ui/tones'
import { Permission } from '../auth/permissions'
import { usePermissionCheck } from '../auth/useAuth'
import { formatQuantity } from '../inventory/inventoryApi'
import { WorkOrderNumber } from '../workorders/badges'
import { PRIORITY } from '../workorders/workOrdersApi'
import { DEFINITION, METER_BASED } from './definitions'
import { DowntimeTrendChart, DowntimeTrendTable, TrendLegend } from './DowntimeTrendChart'
import {
  formatDay,
  formatHours,
  formatPercent,
  managementApi,
  type ManagementDashboard,
} from './managementApi'
import './managementTiles.css'

const PERIODS = [
  { value: '7', label: 'Last 7 days' },
  { value: '30', label: 'Last 30 days' },
  { value: '90', label: 'Last 90 days' },
  { value: '365', label: 'Last 12 months' },
]
const DEFAULT_PERIOD = '30'

/** The first day of the last `days` days; the default period is left to the server, which knows the factory's date. */
function firstDay(days: string): string | undefined {
  return days === DEFAULT_PERIOD
    ? undefined
    : dayjs()
        .subtract(Number(days) - 1, 'day')
        .format('YYYY-MM-DD')
}

/**
 * The management dashboard (US-12.2): what needs attention now, and how reliable the factory was in the chosen
 * period. The period is in the address, so a view can be bookmarked or sent to a colleague.
 */
export function ManagementDashboardPage() {
  const [params, setParams] = useSearchParams()
  const asked = params.get('period')
  const period = PERIODS.some((option) => option.value === asked) ? asked! : DEFAULT_PERIOD
  const from = firstDay(period)
  const { data, isError, isFetching, refetch } = useQuery({
    queryKey: ['management-dashboard', from ?? 'default'],
    queryFn: () => managementApi.dashboard(from),
    placeholderData: keepPreviousData,
  })

  return (
    <Flex vertical gap={20}>
      <PageHeader
        icon={<FundProjectionScreenOutlined />}
        title="Management dashboard"
        description="What needs attention now, and how reliably the factory ran."
        actions={
          <>
            <Select
              aria-label="Period"
              value={period}
              options={PERIODS}
              onChange={(value) =>
                setParams(value === DEFAULT_PERIOD ? {} : { period: value }, { replace: true })
              }
              style={{ width: 160 }}
            />
            <Button icon={<ReloadOutlined />} loading={isFetching} onClick={() => refetch()}>
              Refresh
            </Button>
          </>
        }
      />
      {isError && !data ? (
        <Result
          status="warning"
          title="The dashboard could not be loaded"
          extra={<Button onClick={() => refetch()}>Try again</Button>}
        />
      ) : (
        <>
          <Now data={data} />
          <Period data={data} />
        </>
      )}
    </Flex>
  )
}

/** A heading for a group of tiles, with one line on what time they are about. */
function Section({ title, note, children }: { title: string; note?: string; children: ReactNode }) {
  return (
    <Flex vertical gap={12} component="section" aria-label={title}>
      <Flex align="baseline" gap={10} wrap>
        <Typography.Title level={3} style={{ margin: 0, fontSize: 18 }}>
          {title}
        </Typography.Title>
        {note && <Typography.Text type="secondary">{note}</Typography.Text>}
      </Flex>
      {children}
    </Flex>
  )
}

function Panel({
  title,
  definition,
  extra,
  children,
}: {
  title: string
  definition?: string
  extra?: ReactNode
  children: ReactNode
}) {
  return (
    <Card
      style={{ height: '100%' }}
      title={
        <>
          {title}
          {definition && (
            <Tooltip title={definition} trigger={['hover', 'focus']}>
              <InfoCircleOutlined
                role="img"
                tabIndex={0}
                aria-label={`What ${title.toLowerCase()} means: ${definition}`}
                style={{ marginLeft: 8, fontSize: 13, opacity: 0.6 }}
              />
            </Tooltip>
          )}
        </>
      }
      extra={extra}
    >
      {children}
    </Card>
  )
}

function Now({ data }: { data: ManagementDashboard | undefined }) {
  const critical = data?.openWorkOrders.byPriority.find((row) => row.priority === 'CRITICAL')?.count
  return (
    <Section title="Right now">
      <div className="workix-management-tiles">
        <StatTile
          label="Open work orders"
          definition={DEFINITION.openWorkOrders}
          value={data?.openWorkOrders.total}
          hint={data && (critical ? `${critical} critical` : 'None critical')}
          icon={<ToolOutlined />}
          tone={critical ? 'critical' : 'accent'}
          loading={!data}
        />
        <StatTile
          label="Overdue preventive maintenance"
          definition={DEFINITION.overdue}
          value={data?.preventive.overdue}
          hint={data && (data.preventive.overdue > 0 ? 'Past the due date' : 'Everything on time')}
          icon={<ClockCircleOutlined />}
          tone={data?.preventive.overdue ? 'serious' : 'good'}
          loading={!data}
        />
        <StatTile
          label="Parts low on stock"
          definition={DEFINITION.lowStock}
          value={data?.lowStock.parts}
          hint={data && `${data.lowStock.outOfStock} with nothing available`}
          icon={<InboxOutlined />}
          tone={lowStockTone(data)}
          loading={!data}
        />
      </div>
      <Row gutter={[16, 16]}>
        <Col xs={24} lg={8}>
          <OpenByPriority data={data} />
        </Col>
        <Col xs={24} lg={8}>
          <LongestOverdue data={data} />
        </Col>
        <Col xs={24} lg={8}>
          <LowestStock data={data} />
        </Col>
      </Row>
    </Section>
  )
}

function lowStockTone(data: ManagementDashboard | undefined): Tone {
  if (!data || data.lowStock.parts === 0) {
    return 'good'
  }
  return data.lowStock.outOfStock > 0 ? 'critical' : 'warning'
}

function OpenByPriority({ data }: { data: ManagementDashboard | undefined }) {
  // Factory managers see the numbers but may not open work orders.
  const canOpen = usePermissionCheck()(Permission.WORK_ORDER_READ)
  const most = Math.max(...(data?.openWorkOrders.byPriority.map((row) => row.count) ?? [0]))

  return (
    <Panel title="Open work orders by priority">
      {data ? (
        <Flex vertical gap={14} role="list" aria-label="Open work orders by priority">
          {data.openWorkOrders.byPriority.map(({ priority, count }) => {
            const { label, tone } = PRIORITY[priority]
            return (
              <Flex key={priority} role="listitem" align="center" gap={12}>
                <span style={{ width: 64, flex: 'none' }}>
                  {canOpen && count > 0 ? (
                    <Link to={`/work-orders?priority=${priority}`}>{label}</Link>
                  ) : (
                    label
                  )}
                </span>
                <span style={{ flex: 1 }}>
                  <Meter value={count} max={most} tone={tone} width="100%" />
                </span>
                <Typography.Text strong style={{ minWidth: 28, textAlign: 'right' }}>
                  {count}
                </Typography.Text>
              </Flex>
            )
          })}
        </Flex>
      ) : (
        <Skeleton active title={false} />
      )}
    </Panel>
  )
}

function LongestOverdue({ data }: { data: ManagementDashboard | undefined }) {
  const canOpen = usePermissionCheck()(Permission.WORK_ORDER_READ)
  const orders = data?.preventive.longestOverdue

  return (
    <Panel title="Overdue the longest">
      <Rows loading={!orders} empty="No preventive maintenance is overdue." label="Overdue orders">
        {orders?.map((order) => (
          <PanelRow
            key={order.id}
            code={order.numberLabel}
            to={canOpen ? `/work-orders/${order.id}` : undefined}
            title={order.title}
            detail={order.equipment && `${order.equipment.assetCode} ${order.equipment.name}`}
            value={`Due ${formatDay(order.dueDate)}`}
          />
        ))}
      </Rows>
    </Panel>
  )
}

function LowestStock({ data }: { data: ManagementDashboard | undefined }) {
  const canOpen = usePermissionCheck()(Permission.INVENTORY_READ)
  const parts = data?.lowStock.lowest

  return (
    <Panel
      title="Lowest stock"
      extra={
        canOpen &&
        data &&
        data.lowStock.parts > data.lowStock.lowest.length && (
          <Link to="/inventory?lowStock=true">All {data.lowStock.parts}</Link>
        )
      }
    >
      <Rows loading={!parts} empty="Every part is above its minimum." label="Low parts">
        {parts?.map((part) => (
          <PanelRow
            key={part.id}
            code={part.partNumber}
            to={canOpen ? `/inventory/parts/${part.id}` : undefined}
            title={part.name}
            detail={`Minimum ${formatQuantity(part.minimumStock, part.unit)}`}
            value={
              part.available > 0
                ? `${formatQuantity(part.available, part.unit)} left`
                : 'Out of stock'
            }
          />
        ))}
      </Rows>
    </Panel>
  )
}

function Rows({
  loading,
  empty,
  label,
  children,
}: {
  loading: boolean
  empty: string
  label: string
  children: ReactNode[] | undefined
}) {
  if (loading) {
    return <Skeleton active title={false} />
  }
  if (!children?.length) {
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={empty} />
  }
  return (
    <Flex vertical gap={14} role="list" aria-label={label}>
      {children}
    </Flex>
  )
}

function PanelRow({
  code,
  to,
  title,
  detail,
  value,
}: {
  code: string
  to: string | undefined
  title: string
  detail: ReactNode
  value: string
}) {
  return (
    <Flex role="listitem" align="center" justify="space-between" gap={12}>
      <Flex vertical gap={2} style={{ minWidth: 0 }}>
        <Flex gap={8} align="center" style={{ minWidth: 0 }}>
          <WorkOrderNumber label={code} />
          <Typography.Text ellipsis title={title}>
            {to ? <Link to={to}>{title}</Link> : title}
          </Typography.Text>
        </Flex>
        <Typography.Text type="secondary" ellipsis style={{ fontSize: 13 }}>
          {detail}
        </Typography.Text>
      </Flex>
      <Typography.Text style={{ whiteSpace: 'nowrap', fontSize: 13 }}>{value}</Typography.Text>
    </Flex>
  )
}

function plural(count: number, one: string, many = `${one}s`): string {
  return `${count} ${count === 1 ? one : many}`
}

function Period({ data }: { data: ManagementDashboard | undefined }) {
  const reliability = data?.reliability
  const preventive = data?.preventive
  const cost = data?.maintenanceCost
  /** Says so when the organization takes operating time from hour meters (US-12.5). */
  const withMeters = (definition: string) =>
    reliability?.operatingTimeSource === 'METER' ? `${definition} ${METER_BASED}` : definition

  return (
    <Section
      title="In this period"
      note={
        data &&
        `${formatDay(data.period.from)} to ${formatDay(data.period.to)}, ${data.period.timeZone} time`
      }
    >
      <div className="workix-management-tiles">
        <StatTile
          label="Availability"
          definition={withMeters(DEFINITION.availability)}
          value={reliability && orNone(reliability.availabilityPercent, formatPercent)}
          hint={
            reliability?.availabilityPercent === null
              ? 'No operating time planned'
              : 'All equipment'
          }
          icon={<CheckCircleOutlined />}
          loading={!data}
        />
        <StatTile
          label="MTBF"
          definition={withMeters(DEFINITION.mtbf)}
          value={reliability && orNone(reliability.mtbfHours, formatHours)}
          hint={
            reliability &&
            (reliability.failures === 0
              ? 'No failures in period'
              : `Between ${plural(reliability.failures, 'failure')}`)
          }
          icon={<SafetyCertificateOutlined />}
          loading={!data}
        />
        <StatTile
          label="MTTR"
          definition={DEFINITION.mttr}
          value={reliability && orNone(reliability.mttrHours, formatHours)}
          hint={
            reliability &&
            (reliability.repairEvents === 0
              ? 'No repairs in period'
              : `Over ${plural(reliability.repairEvents, 'repair')}`)
          }
          icon={<ToolOutlined />}
          loading={!data}
        />
        <StatTile
          label="Preventive maintenance on time"
          definition={DEFINITION.compliance}
          value={preventive && orNone(preventive.compliancePercent, formatPercent)}
          hint={
            preventive &&
            (preventive.due === 0
              ? 'Nothing was due'
              : `${preventive.completedOnTime} of ${preventive.due} due`)
          }
          icon={<ClockCircleOutlined />}
          loading={!data}
        />
        <StatTile
          label="Downtime cost"
          definition={DEFINITION.downtimeCost}
          value={data && formatMoney(data.downtime.downtimeCost, data.currency)}
          hint={data && `${formatHours(data.downtime.unplannedHours)} unplanned`}
          icon={<ThunderboltOutlined />}
          loading={!data}
        />
        <StatTile
          label="Maintenance cost"
          definition={DEFINITION.maintenanceCost}
          value={data && formatMoney(data.maintenanceCost.totalCost, data.currency)}
          hint={cost && plural(cost.workOrders, 'completed work order')}
          icon={<WalletOutlined />}
          loading={!data}
        />
      </div>
      <Trend data={data} />
    </Section>
  )
}

/** A dash where there is nothing to measure: zero would be a claim. The hint below it says why. */
function orNone(value: number | null, format: (value: number) => string): string {
  return value === null ? '–' : format(value)
}

function Trend({ data }: { data: ManagementDashboard | undefined }) {
  const [view, setView] = useState<'chart' | 'table'>('chart')
  const quiet = data && data.downtime.plannedHours === 0 && data.downtime.unplannedHours === 0

  return (
    <Panel
      title="Downtime trend"
      definition={DEFINITION.trend}
      extra={
        <Segmented
          aria-label="Show as"
          value={view}
          onChange={setView}
          options={[
            { value: 'chart', label: 'Chart' },
            { value: 'table', label: 'Table' },
          ]}
        />
      }
    >
      {!data && <Skeleton active />}
      {quiet && (
        <Empty
          image={Empty.PRESENTED_IMAGE_SIMPLE}
          description="Nothing was down in this period."
        />
      )}
      {data && !quiet && view === 'chart' && (
        <Flex vertical gap={12}>
          <TrendLegend />
          <DowntimeTrendChart trend={data.downtime.trend} step={data.period.step} />
        </Flex>
      )}
      {data && !quiet && view === 'table' && (
        <DowntimeTrendTable trend={data.downtime.trend} step={data.period.step} />
      )}
    </Panel>
  )
}
