import { ArrowRightOutlined, CheckCircleOutlined } from '../admin/ui/icons'
import { useQuery } from '@tanstack/react-query'
import { Card, Empty, Flex, Skeleton, Typography, theme, type CardProps } from 'antd'
import type { CSSProperties, ReactNode } from 'react'
import { Link } from 'react-router'
import { useSettings } from '../admin/organization/useSettings'
import { TONES } from '../admin/ui/tones'
import { useAuth } from '../auth/useAuth'
import { personName } from '../workorders/workOrdersApi'
import { PurchaseRequestNumber } from './badges'
import { formatDay, partsLabel, purchaseRequestsApi, estimatedTotal } from './purchasingApi'

/** The submitted purchase requests that wait longest for a decision, on the start page (US-09.4). */
export function PendingApprovalsPanel({
  style,
  styles,
  title,
}: {
  style?: CSSProperties
  styles?: CardProps['styles']
  title: ReactNode
}) {
  const { token } = theme.useToken()
  const { user } = useAuth()
  const currency = useSettings().data?.settings.currency
  const submitted = useQuery({
    queryKey: ['purchase-requests', 'dashboard'],
    queryFn: () =>
      purchaseRequestsApi.list({ status: ['SUBMITTED'], size: 5, sort: 'submittedAt,asc' }),
  })
  // Nobody decides about their own request.
  const toDecide = submitted.data?.content.filter((request) => request.requestedBy.id !== user?.id)

  return (
    <Card
      style={style}
      styles={styles}
      title={title}
      extra={
        <Link to="/purchase-requests?status=SUBMITTED">
          View all <ArrowRightOutlined />
        </Link>
      }
    >
      {submitted.isPending ? (
        <Skeleton active />
      ) : toDecide && toDecide.length > 0 ? (
        <Flex vertical gap={10}>
          {toDecide.map((request) => (
            <Link key={request.id} to={`/purchase-requests/${request.id}`}>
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
                <Flex vertical gap={2} style={{ minWidth: 0 }}>
                  <Flex gap={8} align="center" wrap>
                    <PurchaseRequestNumber label={request.numberLabel} />
                    <span>{partsLabel(request)}</span>
                  </Flex>
                  <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                    {personName(request.requestedBy)}
                    {request.neededBy && ` · needed by ${formatDay(request.neededBy)}`}
                  </Typography.Text>
                </Flex>
                <Typography.Text strong>{estimatedTotal(request, currency)}</Typography.Text>
              </Flex>
            </Link>
          ))}
        </Flex>
      ) : (
        <Empty
          image={<CheckCircleOutlined style={{ fontSize: 48, color: TONES.good.mark }} />}
          description="No purchase request is waiting for you."
          style={{ padding: 24, color: token.colorTextSecondary }}
        />
      )}
    </Card>
  )
}
