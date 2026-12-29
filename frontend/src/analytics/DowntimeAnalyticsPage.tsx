import {
  BarChartOutlined,
  CalendarOutlined,
  FieldTimeOutlined,
  TableOutlined,
  ThunderboltOutlined,
  WalletOutlined,
} from '../admin/ui/icons'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import {
  Button,
  Card,
  DatePicker,
  Empty,
  Flex,
  Result,
  Segmented,
  Select,
  Skeleton,
  Table,
  Typography,
  type TableColumnsType,
} from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import { useState, type ReactNode } from 'react'
import { Link, useSearchParams } from 'react-router'
import { departmentsApi } from '../admin/departments/departmentsApi'
import { formatDateTime, formatMoney } from '../admin/format'
import { useSettings } from '../admin/organization/useSettings'
import { PageHeader } from '../admin/ui/PageHeader'
import { StatRow, StatTile } from '../admin/ui/StatTile'
import { ApiError } from '../api/errors'
import { Permission } from '../auth/permissions'
import { usePermission } from '../auth/useAuth'
import { CATEGORY_LABEL } from '../failures/failuresApi'
import { EquipmentSelect } from '../workorders/EquipmentSelect'
import {
  DowntimeLegend,
  MonthlyDowntimeChart,
  RankedDowntimeChart,
  type RankedRow,
} from './downtimeCharts'
import {
  COST_SOURCE,
  DEFINITION,
  downtimeReportApi,
  formatExactHours,
  formatHours,
  formatMonth,
  formatRoundedMoney,
  type DowntimeReport,
  type DowntimeReportFilter,
  type Figures,
} from './downtimeReportApi'

const FILTERS = ['from', 'to', 'departmentId', 'equipmentId'] as const
const DATE = 'YYYY-MM-DD'

function presets(today: Dayjs): { label: string; value: [Dayjs, Dayjs] }[] {
  const month = today.startOf('month')
  return [
    { label: 'This month', value: [month, today] },
    { label: 'Last month', value: [month.subtract(1, 'month'), month.subtract(1, 'day')] },
    { label: 'Last 3 months', value: [month.subtract(2, 'month'), today] },
    { label: 'Last 12 months', value: [month.subtract(11, 'month'), today] },
    { label: 'This year', value: [today.startOf('year'), today] },
  ]
}

/**
 * Downtime analytics (US-12.6, sub-task 12.6.2): how long equipment was down in a period, how much of it was
 * unplanned, where, why and at what cost. The filters are in the address, so a view can be shared.
 */
export function DowntimeAnalyticsPage() {
  const [params, setParams] = useSearchParams()
  const [view, setView] = useState<'charts' | 'table'>('charts')
  const canSeeEquipment = usePermission(Permission.EQUIPMENT_READ)
  const currency = useSettings().data?.settings.currency
  const departments = useQuery({
    queryKey: ['departments', { size: 100, sort: 'name,asc' }],
    queryFn: () => departmentsApi.list({ size: 100, sort: 'name,asc' }),
  })

  const filter: DowntimeReportFilter = Object.fromEntries(
    FILTERS.map((key) => [key, params.get(key) ?? undefined]),
  )
  const query = useQuery({
    queryKey: ['downtime', 'report', filter],
    queryFn: () => downtimeReportApi.get(filter),
    // The last figures stay on screen while new ones load.
    placeholderData: keepPreviousData,
    meta: { silent: true },
  })
  const report = query.data

  const update = (changes: DowntimeReportFilter) => {
    setParams((previous) => {
      const next = new URLSearchParams(previous)
      for (const [key, value] of Object.entries(changes)) {
        if (value) {
          next.set(key, value)
        } else {
          next.delete(key)
        }
      }
      return next
    })
  }

  // Without dates the server picks the period; the picker shows which one it was.
  const from = filter.from ?? report?.from
  const to = filter.to ?? report?.to

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<BarChartOutlined />}
        title="Downtime analytics"
        description="How long equipment was down, how much of it was unplanned, and what it cost."
      />

      <Card styles={{ body: { padding: 16 } }}>
        <Flex gap={8} wrap align="center">
          <DatePicker.RangePicker
            aria-label="Period"
            allowClear={false}
            format={DATE}
            presets={presets(dayjs())}
            value={from && to ? [dayjs(from, DATE), dayjs(to, DATE)] : null}
            onChange={(dates) =>
              update({ from: dates?.[0]?.format(DATE), to: dates?.[1]?.format(DATE) })
            }
          />
          <Select
            aria-label="Department"
            placeholder="Any department"
            allowClear
            showSearch={{ optionFilterProp: 'label' }}
            style={{ width: 200 }}
            value={filter.departmentId}
            options={departments.data?.content.map((department) => ({
              value: department.id,
              label: department.name,
            }))}
            onChange={(departmentId?: string) => update({ departmentId })}
          />
          {canSeeEquipment && (
            <EquipmentSelect
              aria-label="Equipment"
              placeholder="Any equipment"
              allowClear
              style={{ width: 240 }}
              value={filter.equipmentId}
              onChange={(equipmentId) => update({ equipmentId })}
            />
          )}
          {FILTERS.some((key) => params.has(key)) && (
            <Button
              type="link"
              onClick={() => update(Object.fromEntries(FILTERS.map((key) => [key, undefined])))}
            >
              Clear filters
            </Button>
          )}
          <Segmented
            aria-label="View"
            style={{ marginLeft: 'auto' }}
            value={view}
            onChange={setView}
            options={[
              { value: 'charts', label: 'Charts', icon: <BarChartOutlined /> },
              { value: 'table', label: 'Table', icon: <TableOutlined /> },
            ]}
          />
        </Flex>
      </Card>

      {query.isError ? (
        <Card>
          <Result
            status="warning"
            title="The downtime report could not be loaded"
            subTitle={query.error instanceof ApiError ? query.error.message : undefined}
            extra={<Button onClick={() => void query.refetch()}>Try again</Button>}
          />
        </Card>
      ) : (
        <div
          aria-busy={query.isFetching}
          style={{
            display: 'grid',
            gap: 16,
            opacity: query.isPlaceholderData ? 0.6 : 1,
            transition: 'opacity 0.2s',
          }}
        >
          <Totals total={report?.total} currency={currency} />
          {report === undefined ? (
            <Card>
              <Skeleton active paragraph={{ rows: 6 }} />
            </Card>
          ) : report.total.events === 0 ? (
            <Card>
              <Empty
                description={
                  filter.departmentId || filter.equipmentId
                    ? 'No downtime matches these filters.'
                    : 'No downtime was recorded in this period.'
                }
              />
            </Card>
          ) : (
            <Groupings
              report={report}
              currency={currency}
              asTable={view === 'table'}
              linkEquipment={canSeeEquipment}
            />
          )}
          {report && (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              Days and months are in the organization’s time zone ({report.timeZone}). Downtime that
              is still going on is counted up to {formatDateTime(report.calculatedAt)}. Departments
              are the ones the equipment is in now.
            </Typography.Text>
          )}
        </div>
      )}
    </Flex>
  )
}

function Totals({ total, currency }: { total: Figures | undefined; currency: string | undefined }) {
  const share = (part: number) =>
    total && total.totalHours > 0
      ? `${Math.round((part / total.totalHours) * 100)}% of all downtime`
      : undefined

  return (
    <StatRow>
      <StatTile
        label="Total downtime"
        definition={DEFINITION.total}
        value={total && formatHours(total.totalHours)}
        hint={total && `${total.events} ${total.events === 1 ? 'event' : 'events'}`}
        icon={<FieldTimeOutlined />}
      />
      <StatTile
        label="Unplanned"
        definition={DEFINITION.unplanned}
        value={total && formatHours(total.unplannedHours)}
        hint={total && share(total.unplannedHours)}
        icon={<ThunderboltOutlined />}
      />
      <StatTile
        label="Planned"
        definition={DEFINITION.planned}
        value={total && formatHours(total.plannedHours)}
        hint={total && share(total.plannedHours)}
        icon={<CalendarOutlined />}
      />
      <StatTile
        label="Estimated cost"
        definition={DEFINITION.cost}
        value={total && formatRoundedMoney(total.cost, currency)}
        hint="Of unplanned downtime"
        icon={<WalletOutlined />}
      />
    </StatRow>
  )
}

function Groupings({
  report,
  currency,
  asTable,
  linkEquipment,
}: {
  report: DowntimeReport
  currency: string | undefined
  asTable: boolean
  linkEquipment: boolean
}) {
  const months: RankedRow[] = report.byMonth.map((row) => ({
    key: row.month,
    label: formatMonth(row.month),
    figures: row.figures,
  }))
  const equipment: (RankedRow & { rate: string; rateSource: string })[] = report.byEquipment.map(
    (row) => {
      const label = `${row.assetCode} · ${row.name}`
      return {
        key: row.equipmentId,
        label,
        content: linkEquipment ? (
          <Link to={`/equipment/${row.equipmentId}`}>{label}</Link>
        ) : undefined,
        figures: row.figures,
        rate: formatMoney(row.costPerHour, currency),
        rateSource: COST_SOURCE[row.costSource],
      }
    },
  )
  const departments: RankedRow[] = report.byDepartment.map((row) => ({
    key: row.departmentId ?? 'none',
    label: row.name ?? 'No department',
    figures: row.figures,
  }))
  const categories: RankedRow[] = report.byFailureCategory.map((row) => ({
    key: row.category ?? 'none',
    label: row.category ? CATEGORY_LABEL[row.category] : 'No breakdown report',
    figures: row.figures,
  }))

  const ranked = (title: string, rows: RankedRow[], extra?: TableColumnsType<RankedRow>) => (
    <ChartCard title={title} legend={!asTable}>
      {asTable ? (
        <FiguresTable title={title} rows={rows} currency={currency} extra={extra} />
      ) : (
        <RankedDowntimeChart label={title} rows={rows} currency={currency} />
      )}
    </ChartCard>
  )

  return (
    <>
      <ChartCard title="Downtime by month" legend={!asTable}>
        {asTable ? (
          <FiguresTable title="Downtime by month" rows={months} currency={currency} />
        ) : (
          <MonthlyDowntimeChart months={report.byMonth} currency={currency} />
        )}
      </ChartCard>
      {ranked('Downtime by equipment', equipment, [
        {
          title: 'Cost per hour',
          key: 'rate',
          align: 'right',
          render: (_, row) => {
            const { rate, rateSource } = row as (typeof equipment)[number]
            return (
              <Flex vertical align="flex-end">
                {rate}
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  {rateSource}
                </Typography.Text>
              </Flex>
            )
          },
        },
      ])}
      <div
        style={{
          display: 'grid',
          gap: 16,
          gridTemplateColumns: `repeat(auto-fit, minmax(min(100%, ${asTable ? 560 : 380}px), 1fr))`,
        }}
      >
        {ranked('Downtime by department', departments)}
        {ranked('Downtime by failure category', categories)}
      </div>
    </>
  )
}

function ChartCard({
  title,
  legend,
  children,
}: {
  title: string
  legend: boolean
  children: ReactNode
}) {
  return (
    <Card title={title} extra={legend && <DowntimeLegend />} style={{ minWidth: 0 }}>
      {children}
    </Card>
  )
}

/** The same figures as the chart, exact and without relying on color. */
function FiguresTable({
  title,
  rows,
  currency,
  extra = [],
}: {
  title: string
  rows: RankedRow[]
  currency: string | undefined
  extra?: TableColumnsType<RankedRow>
}) {
  const number = (
    name: string,
    key: keyof Figures,
    format: (value: number) => string,
  ): TableColumnsType<RankedRow>[number] => ({
    title: name,
    key,
    align: 'right',
    sorter: (a, b) => a.figures[key] - b.figures[key],
    render: (_, row) => (
      <span style={{ fontVariantNumeric: 'tabular-nums' }}>{format(row.figures[key])}</span>
    ),
  })

  return (
    <Table<RankedRow>
      aria-label={title}
      size="small"
      dataSource={rows}
      scroll={{ x: 'max-content' }}
      pagination={{ pageSize: 12, hideOnSinglePage: true, showSizeChanger: false }}
      columns={[
        {
          title: title.replace('Downtime by ', '').replace(/^./, (first) => first.toUpperCase()),
          key: 'label',
          render: (_, row) => row.content ?? row.label,
        },
        number('Total', 'totalHours', formatExactHours),
        number('Unplanned', 'unplannedHours', formatExactHours),
        number('Planned', 'plannedHours', formatExactHours),
        number('Events', 'events', String),
        ...extra,
        number('Estimated cost', 'cost', (value) => formatMoney(value, currency)),
      ]}
    />
  )
}
