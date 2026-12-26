import { useQuery } from '@tanstack/react-query'
import { Alert, Flex, Skeleton, Timeline, Typography } from 'antd'
import dayjs from 'dayjs'
import { Link } from 'react-router'
import { toApiError } from '../api/errors'
import { formatDateTime } from '../admin/format'
import { StatusPill } from '../admin/ui/StatusPill'
import { WorkOrderNumber } from '../workorders/badges'
import { effectivenessApi, type Effectiveness, type EffectivenessCheck } from './effectivenessApi'

const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })
const day = (value: string | null) => (value ? dateFormat.format(dayjs(value).toDate()) : '–')

/**
 * Whether the investigation solved the problem (US-10.6): for 90 days after it was completed a similar failure reopens
 * it. Shows how long that is being watched, and what earlier checks found.
 */
export function EffectivenessCard({ investigationId }: { investigationId: string }) {
  const effectiveness = useQuery({
    queryKey: ['investigations', investigationId, 'effectiveness'],
    queryFn: () => effectivenessApi.get(investigationId),
    meta: { silent: true },
  })

  if (effectiveness.isError) {
    return (
      <Alert
        type="error"
        showIcon
        title="The check could not be loaded"
        description={toApiError(effectiveness.error).message}
      />
    )
  }
  if (!effectiveness.data) {
    return <Skeleton active paragraph={{ rows: 2 }} />
  }

  return (
    <Flex vertical gap={16}>
      <State effectiveness={effectiveness.data} />
      {effectiveness.data.checks.length > 0 && (
        <Timeline
          items={effectiveness.data.checks.map((check) => ({
            key: check.checkedAt,
            content: <Result check={check} />,
          }))}
        />
      )}
    </Flex>
  )
}

function State({ effectiveness }: { effectiveness: Effectiveness }) {
  if (effectiveness.state === 'WATCHING') {
    return (
      <Flex vertical gap={6} align="flex-start">
        <StatusPill tone="accent" label="Being watched" />
        <Typography.Text>
          Checked from {day(effectiveness.checkFrom)}. A similar failure up to{' '}
          {day(effectiveness.checkUntil)} reopens this investigation.
        </Typography.Text>
      </Flex>
    )
  }
  if (effectiveness.state === 'PASSED') {
    return (
      <Flex vertical gap={6} align="flex-start">
        <StatusPill tone="good" label="It worked" />
        <Typography.Text>
          No similar failure in the 90 days up to {day(effectiveness.checkUntil)}.
        </Typography.Text>
      </Flex>
    )
  }
  return (
    <Typography.Text type="secondary">
      Once this investigation is complete, it is watched for 90 days. A similar failure in that time
      opens it again.
    </Typography.Text>
  )
}

function Result({ check }: { check: EffectivenessCheck }) {
  return (
    <Flex vertical gap={2}>
      {check.outcome === 'EFFECTIVE' ? (
        <Typography.Text>No similar failure</Typography.Text>
      ) : (
        <>
          <Typography.Text>It happened again, so the investigation was reopened</Typography.Text>
          {check.failure && (
            <Flex gap={8} align="center" wrap>
              <Link to={`/failures/${check.failure.id}`}>
                <WorkOrderNumber label={check.failure.numberLabel} />
              </Link>
              <span>{check.failure.symptoms}</span>
              <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                Failed {formatDateTime(check.failure.failedAt)}
              </Typography.Text>
            </Flex>
          )}
        </>
      )}
      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
        Completed {formatDateTime(check.completedAt)} · checked {formatDateTime(check.checkedAt)}
      </Typography.Text>
    </Flex>
  )
}
