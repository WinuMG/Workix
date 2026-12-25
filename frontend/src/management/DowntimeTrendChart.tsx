import { Flex, Table, Tooltip, Typography, theme } from 'antd'
import {
  formatHours,
  trendLabel,
  trendTitle,
  type TrendPoint,
  type TrendStep,
} from './managementApi'
import { axisSteps } from './axisSteps'
import './downtimeTrend.css'

/**
 * Checked together for color blindness, on white. Orange is a little faint next to white, so the legend, the tooltip
 * and the table say the same without color. Unplanned downtime starts at the baseline, where bars compare best.
 */
const SERIES = [
  { key: 'unplannedHours', label: 'Unplanned', color: '#f47230' },
  { key: 'plannedHours', label: 'Planned', color: '#257de0' },
] as const

const PLOT_HEIGHT = 220
const AXIS_WIDTH = 56
const GAP = 2
const MOST_LABELS = 10

export function TrendLegend() {
  return (
    <Flex gap={16} wrap role="group" aria-label="Legend">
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

/** Hours of downtime per day, week or month, planned stacked on unplanned. */
export function DowntimeTrendChart({ trend, step }: { trend: TrendPoint[]; step: TrendStep }) {
  const { token } = theme.useToken()
  const ticks = axisSteps(
    Math.max(...trend.map((point) => point.plannedHours + point.unplannedHours)),
  )
  const top = ticks[ticks.length - 1]
  const labelEvery = Math.ceil(trend.length / MOST_LABELS)
  const labelled = trend.filter((_, index) => index % labelEvery === 0)

  return (
    <div style={{ paddingTop: 8 }}>
      <div style={{ position: 'relative', height: PLOT_HEIGHT }}>
        {ticks.map((tick) => (
          <Flex
            key={tick}
            aria-hidden
            align="center"
            style={{
              position: 'absolute',
              left: 0,
              right: 0,
              bottom: `${(tick / top) * 100}%`,
              height: 0,
            }}
          >
            <span
              style={{
                width: AXIS_WIDTH,
                paddingRight: 8,
                boxSizing: 'border-box',
                textAlign: 'right',
                fontSize: 12,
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
          </Flex>
        ))}
        <div
          role="list"
          aria-label="Downtime trend"
          style={{ position: 'absolute', inset: `0 0 0 ${AXIS_WIDTH}px`, display: 'flex' }}
        >
          {trend.map((point) => (
            <Tooltip
              key={point.from}
              trigger={['hover', 'focus']}
              title={<PointDetails point={point} step={step} />}
            >
              {/* The whole column reacts, not just the bar: short bars would be hard to hit. */}
              <div
                role="listitem"
                tabIndex={0}
                aria-label={`${trendTitle(point, step)}: ${formatHours(point.unplannedHours)} unplanned, ${formatHours(point.plannedHours)} planned`}
                className="workix-trend-column"
              >
                <Bar point={point} top={top} />
              </div>
            </Tooltip>
          ))}
        </div>
      </div>
      <div aria-hidden className="workix-trend-labels" style={{ marginLeft: AXIS_WIDTH }}>
        {labelled.map((point, index) => (
          <span
            key={point.from}
            className={index % 2 === 0 ? undefined : 'workix-trend-label-extra'}
            style={{
              left: `${((index * labelEvery + 0.5) / trend.length) * 100}%`,
              color: token.colorTextSecondary,
            }}
          >
            {trendLabel(point, step)}
          </span>
        ))}
      </div>
    </div>
  )
}

function PointDetails({ point, step }: { point: TrendPoint; step: TrendStep }) {
  return (
    <Flex vertical gap={4} style={{ minWidth: 150 }}>
      <strong>{trendTitle(point, step)}</strong>
      {SERIES.map((series) => (
        <Flex key={series.key} justify="space-between" align="center" gap={16}>
          <Flex gap={6} align="center">
            <Swatch color={series.color} />
            {series.label}
          </Flex>
          {formatHours(point[series.key])}
        </Flex>
      ))}
    </Flex>
  )
}

/** One column of the two series, with a gap between them and the end of the data rounded. */
function Bar({ point, top }: { point: TrendPoint; top: number }) {
  const segments = SERIES.filter((series) => point[series.key] > 0)

  return segments.map((series, index) => {
    const last = index === segments.length - 1
    return (
      <span
        key={series.key}
        data-series={series.key}
        style={{
          flex: 'none',
          width: '64%',
          maxWidth: 24,
          height: `max(${GAP}px, calc(${(point[series.key] / top) * 100}% - ${last ? 0 : GAP}px))`,
          marginBottom: index > 0 ? GAP : 0,
          borderRadius: last ? '4px 4px 0 0' : 0,
          background: series.color,
        }}
      />
    )
  })
}

/** The exact numbers behind the chart. */
export function DowntimeTrendTable({ trend, step }: { trend: TrendPoint[]; step: TrendStep }) {
  return (
    <Table<TrendPoint>
      size="small"
      rowKey="from"
      dataSource={trend}
      pagination={trend.length > 12 ? { pageSize: 12, showSizeChanger: false } : false}
      columns={[
        {
          title: { DAY: 'Day', WEEK: 'Week', MONTH: 'Month' }[step],
          key: 'period',
          render: (_, point) => trendTitle(point, step),
        },
        ...SERIES.map((series) => ({
          title: series.label,
          key: series.key,
          align: 'right' as const,
          render: (_: unknown, point: TrendPoint) => formatHours(point[series.key]),
        })),
      ]}
    />
  )
}
