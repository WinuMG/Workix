import { Flex, Tooltip, Typography, theme } from 'antd'
import type { ReactNode } from 'react'
import { formatMoney } from '../admin/format'
import { formatHours, formatMonth, type DowntimeReport, type Figures } from './downtimeReportApi'
import { axisTicks } from './scale'

/**
 * Checked together for color blindness, on white. Unplanned downtime always starts at the baseline, so it can be
 * compared across bars; the order, the legend and the table view say the same without color.
 */
const SERIES = [
  { key: 'unplannedHours', label: 'Unplanned', color: '#f47230' },
  { key: 'plannedHours', label: 'Planned', color: '#257de0' },
] as const

const PLOT_HEIGHT = 220
const AXIS_WIDTH = 52
const GAP = 2

export function DowntimeLegend() {
  return (
    <Flex gap={16} wrap aria-label="Legend">
      {SERIES.map((series) => (
        <Flex key={series.key} gap={6} align="center">
          <Swatch color={series.color} />
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            {series.label}
          </Typography.Text>
        </Flex>
      ))}
    </Flex>
  )
}

function Swatch({ color }: { color: string }) {
  return (
    <span
      aria-hidden
      style={{ width: 10, height: 10, borderRadius: 2, background: color, flex: 'none' }}
    />
  )
}

/** Everything one bar stands for; shown on hover and on keyboard focus. */
function FiguresTooltip({
  title,
  figures,
  currency,
  children,
}: {
  title: string
  figures: Figures
  currency: string | undefined
  children: ReactNode
}) {
  return (
    <Tooltip
      trigger={['hover', 'focus']}
      title={
        <Flex vertical gap={4} style={{ minWidth: 170 }}>
          <strong>{title}</strong>
          {SERIES.map((series) => (
            <Flex key={series.key} justify="space-between" align="center" gap={16}>
              <Flex gap={6} align="center">
                <Swatch color={series.color} />
                {series.label}
              </Flex>
              {formatHours(figures[series.key])}
            </Flex>
          ))}
          <Flex justify="space-between" gap={16}>
            <span>Events</span>
            {figures.events}
          </Flex>
          <Flex justify="space-between" gap={16}>
            <span>Estimated cost</span>
            {formatMoney(figures.cost, currency)}
          </Flex>
        </Flex>
      }
    >
      {children}
    </Tooltip>
  )
}

function describe(title: string, figures: Figures, currency: string | undefined): string {
  return `${title}: ${formatHours(figures.unplannedHours)} unplanned, ${formatHours(figures.plannedHours)} planned, estimated cost ${formatMoney(figures.cost, currency)}`
}

/** Hours of downtime per month, planned stacked on unplanned. */
export function MonthlyDowntimeChart({
  months,
  currency,
}: {
  months: DowntimeReport['byMonth']
  currency: string | undefined
}) {
  const { token } = theme.useToken()
  const ticks = axisTicks(Math.max(...months.map((month) => month.figures.totalHours)))
  const top = ticks[ticks.length - 1]
  // About twelve labels fit; a longer period names every second, third, ... month.
  const labelEvery = Math.ceil(months.length / 12)

  return (
    <div style={{ position: 'relative', paddingTop: 8 }}>
      <div style={{ position: 'relative', height: PLOT_HEIGHT }}>
        {ticks.map((tick) => (
          <div
            key={tick}
            aria-hidden
            style={{
              position: 'absolute',
              left: 0,
              right: 0,
              bottom: `${(tick / top) * 100}%`,
              display: 'flex',
              alignItems: 'center',
              height: 0,
            }}
          >
            <span
              style={{
                width: AXIS_WIDTH,
                paddingRight: 8,
                textAlign: 'right',
                fontSize: 12,
                fontVariantNumeric: 'tabular-nums',
                color: token.colorTextSecondary,
              }}
            >
              {formatHours(tick)}
            </span>
            <span
              style={{
                flex: 1,
                borderTop: `1px solid ${tick === 0 ? token.colorBorder : token.colorBorderSecondary}`,
              }}
            />
          </div>
        ))}
        <div
          role="list"
          aria-label="Downtime by month"
          style={{ position: 'absolute', inset: `0 0 0 ${AXIS_WIDTH}px`, display: 'flex' }}
        >
          {months.map(({ month, figures }) => (
            <FiguresTooltip
              key={month}
              title={formatMonth(month)}
              figures={figures}
              currency={currency}
            >
              {/* The whole column reacts, not just the bar: short bars would be hard to hit. */}
              <div
                role="listitem"
                tabIndex={0}
                aria-label={describe(formatMonth(month), figures, currency)}
                className="workix-chart-column"
              >
                <StackedBar figures={figures} scale={top} direction="column" />
              </div>
            </FiguresTooltip>
          ))}
        </div>
      </div>
      <div aria-hidden style={{ display: 'flex', marginLeft: AXIS_WIDTH, height: 38 }}>
        {months.map(({ month }, index) => (
          <div
            key={month}
            style={{
              flex: '1 1 0',
              minWidth: 0,
              display: 'flex',
              flexDirection: 'column',
              alignItems: 'center',
              paddingTop: 6,
              fontSize: 12,
              lineHeight: 1.3,
              whiteSpace: 'nowrap',
              color: token.colorTextSecondary,
            }}
          >
            {index % labelEvery === 0 && (
              <>
                <span>{formatMonth(month, 'short')}</span>
                {(index === 0 || startsYear(months, index, labelEvery)) && (
                  <span>{month.slice(0, 4)}</span>
                )}
              </>
            )}
          </div>
        ))}
      </div>
    </div>
  )
}

/** Whether this is the first labeled month of its year. */
function startsYear(months: DowntimeReport['byMonth'], index: number, labelEvery: number) {
  return months[index].month.slice(0, 4) !== months[index - labelEvery].month.slice(0, 4)
}

export interface RankedRow {
  key: string
  label: string
  /** Shown in place of the label, for example a link. */
  content?: ReactNode
  figures: Figures
}

const SHOWN = 8

/** The groups with the most downtime, longest bar first. */
export function RankedDowntimeChart({
  rows,
  currency,
  label,
}: {
  rows: RankedRow[]
  currency: string | undefined
  label: string
}) {
  const shown = rows.slice(0, SHOWN)
  const longest = Math.max(...shown.map((row) => row.figures.totalHours))

  return (
    <Flex vertical gap={12}>
      <div role="list" aria-label={label} style={{ display: 'grid', gap: 4 }}>
        {shown.map((row) => (
          <div role="listitem" key={row.key} className="workix-chart-row">
            <Typography.Text ellipsis={{ tooltip: false }} title={row.label}>
              {row.content ?? row.label}
            </Typography.Text>
            <FiguresTooltip title={row.label} figures={row.figures} currency={currency}>
              <div
                role="img"
                tabIndex={0}
                aria-label={describe(row.label, row.figures, currency)}
                className="workix-chart-bar"
              >
                <StackedBar figures={row.figures} scale={longest} direction="row" />
              </div>
            </FiguresTooltip>
            <span style={{ textAlign: 'right', fontVariantNumeric: 'tabular-nums' }}>
              {formatHours(row.figures.totalHours)}
            </span>
          </div>
        ))}
      </div>
      {rows.length > SHOWN && (
        <Typography.Text type="secondary" style={{ fontSize: 13 }}>
          The {SHOWN} with the most downtime. All {rows.length} are in the table view.
        </Typography.Text>
      )}
    </Flex>
  )
}

/** One bar made of the two series, the data end rounded, with a gap between them. */
function StackedBar({
  figures,
  scale,
  direction,
}: {
  figures: Figures
  scale: number
  direction: 'row' | 'column'
}) {
  const segments = SERIES.filter((series) => figures[series.key] > 0)
  const horizontal = direction === 'row'

  return segments.map((series, index) => {
    const last = index === segments.length - 1
    const size = `max(${GAP}px, calc(${(figures[series.key] / scale) * 100}% - ${last ? 0 : GAP}px))`
    return (
      <span
        key={series.key}
        data-series={series.key}
        style={{
          display: 'block',
          flex: 'none',
          background: series.color,
          marginRight: horizontal && !last ? GAP : 0,
          marginBottom: !horizontal && index > 0 ? GAP : 0,
          borderRadius: last ? (horizontal ? '0 4px 4px 0' : '4px 4px 0 0') : 0,
          ...(horizontal
            ? { width: size, height: 16 }
            : { height: size, width: '64%', maxWidth: 24 }),
        }}
      />
    )
  })
}
