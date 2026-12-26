import { ArrowRightOutlined, CheckCircleOutlined } from '@ant-design/icons'
import { useQuery } from '@tanstack/react-query'
import { Card, Empty, Flex, Skeleton, Typography, theme, type CardProps } from 'antd'
import dayjs from 'dayjs'
import type { CSSProperties, ReactNode } from 'react'
import { Link } from 'react-router'
import { TONES } from '../admin/ui/tones'
import { AssetCode } from '../equipment/badges'
import { CATEGORY_LABEL } from '../failures/failuresApi'
import { WorkOrderNumber } from '../workorders/badges'
import { personName } from '../workorders/workOrdersApi'
import { investigationsApi } from './investigationsApi'

const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })

/**
 * The maintenance manager's overdue investigations (US-10.2, sub-task 10.2.5): the ones past their due date, oldest
 * due first, with how many are open and due this week.
 */
export function OverdueInvestigationsPanel({
  style,
  styles,
  title,
}: {
  style?: CSSProperties
  styles?: CardProps['styles']
  title: ReactNode
}) {
  const { token } = theme.useToken()
  const counts = useQuery({
    queryKey: ['investigations', 'summary'],
    queryFn: investigationsApi.summary,
  })
  const overdue = useQuery({
    queryKey: ['investigations', 'dashboard', 'overdue'],
    queryFn: () => investigationsApi.list({ overdue: true, size: 5, sort: 'dueDate,asc' }),
  })

  return (
    <Card
      style={style}
      styles={styles}
      title={title}
      extra={
        <Link to="/investigations?overdue=true">
          View all <ArrowRightOutlined />
        </Link>
      }
    >
      {counts.data && (
        <Typography.Paragraph type="secondary">
          {counts.data.overdue} overdue · {counts.data.dueThisWeek} due this week ·{' '}
          {counts.data.active} open
        </Typography.Paragraph>
      )}
      {overdue.isPending ? (
        <Skeleton active />
      ) : overdue.data && overdue.data.content.length > 0 ? (
        <Flex vertical gap={10}>
          {overdue.data.content.map((investigation) => (
            <Link key={investigation.id} to={`/investigations/${investigation.id}`}>
              <Flex
                justify="space-between"
                align="center"
                gap={12}
                wrap
                style={{
                  padding: '10px 12px',
                  borderRadius: token.borderRadius,
                  border: `1px solid ${token.colorBorderSecondary}`,
                  color: token.colorText,
                }}
              >
                <Flex gap={8} align="center" wrap>
                  <WorkOrderNumber label={investigation.numberLabel} />
                  {investigation.equipment && (
                    <AssetCode code={investigation.equipment.assetCode} />
                  )}
                  <span>{CATEGORY_LABEL[investigation.category]} failure</span>
                </Flex>
                <Typography.Text type="danger" style={{ fontSize: 13 }}>
                  Due {dateFormat.format(dayjs(investigation.dueDate).toDate())} ·{' '}
                  {investigation.investigator
                    ? personName(investigation.investigator)
                    : 'not assigned'}
                </Typography.Text>
              </Flex>
            </Link>
          ))}
        </Flex>
      ) : (
        <Empty
          image={<CheckCircleOutlined style={{ fontSize: 48, color: TONES.good.mark }} />}
          description="No investigation is overdue."
          style={{ padding: 24, color: token.colorTextSecondary }}
        />
      )}
    </Card>
  )
}
