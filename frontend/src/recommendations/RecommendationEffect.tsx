import { Flex, Typography, theme } from 'antd'
import dayjs from 'dayjs'
import { formatDateTime } from '../admin/format'
import { OutcomeBadge } from './badges'
import { formatMetric, type RecommendationEffect as Effect } from './recommendationsApi'

const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })
const day = (value: string) => dateFormat.format(dayjs(value).toDate())

/** Whether the recommendation helped (US-13.4): when it is measured, what came out and what a manager confirmed. */
export function RecommendationEffect({ effect }: { effect: Effect }) {
  if (effect.dueOn) {
    return (
      <Typography.Text type="secondary">
        Measured on {day(effect.dueOn)}, when the 90 days after the work can be compared with the 90
        days before the problem was found.
      </Typography.Text>
    )
  }
  return (
    <Flex vertical gap={10}>
      <EffectFigures effect={effect} />
      {effect.outcome ? (
        <Flex gap={8} align="center" wrap>
          <OutcomeBadge outcome={effect.outcome} />
          <Typography.Text>
            Confirmed
            {effect.confirmedBy?.fullName && ` by ${effect.confirmedBy.fullName}`}
            {effect.confirmedAt && `, ${formatDateTime(effect.confirmedAt)}`}
          </Typography.Text>
          {effect.confirmationNote && (
            <Typography.Text type="secondary">“{effect.confirmationNote}”</Typography.Text>
          )}
        </Flex>
      ) : (
        <Typography.Text type="secondary">
          Waiting for a manager to confirm the result.
        </Typography.Text>
      )}
    </Flex>
  )
}

/** The measure before and after side by side, with what it suggests. */
export function EffectFigures({ effect }: { effect: Effect }) {
  const { token } = theme.useToken()
  const periods = [
    { title: 'Before', value: effect.before, period: effect.beforePeriod },
    { title: 'After', value: effect.after, period: effect.afterPeriod },
  ]
  return (
    <Flex vertical gap={8}>
      <Typography.Text>{effect.measure}</Typography.Text>
      <Flex gap={12} wrap>
        {periods.map(({ title, value, period }) => (
          <Flex
            key={title}
            vertical
            gap={2}
            style={{
              flex: '1 1 160px',
              maxWidth: 260,
              padding: '10px 12px',
              borderRadius: token.borderRadius,
              border: `1px solid ${token.colorBorderSecondary}`,
            }}
          >
            <Typography.Text type="secondary">{title}</Typography.Text>
            <Typography.Text strong style={{ fontSize: 18 }}>
              {value === null ? '–' : formatMetric({ value, unit: effect.unit })}
            </Typography.Text>
            {period && (
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                {day(period.from)} to {day(period.to)}
              </Typography.Text>
            )}
          </Flex>
        ))}
      </Flex>
      {effect.note && <Typography.Text type="secondary">{effect.note}</Typography.Text>}
      {effect.suggested && !effect.outcome && (
        <Flex gap={8} align="center">
          <Typography.Text type="secondary">The figures suggest</Typography.Text>
          <OutcomeBadge outcome={effect.suggested} />
        </Flex>
      )}
    </Flex>
  )
}
