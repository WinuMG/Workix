import { ArrowRightOutlined, CheckCircleOutlined } from '@ant-design/icons'
import { useQuery } from '@tanstack/react-query'
import { Card, Empty, Flex, Skeleton, Typography, theme, type CardProps } from 'antd'
import type { CSSProperties, ReactNode } from 'react'
import { Link } from 'react-router'
import { TONES } from '../admin/ui/tones'
import { AssetCode } from '../equipment/badges'
import { RecommendationPriorityBadge } from './badges'
import { RULE, recommendationsApi } from './recommendationsApi'

/** The most urgent recommendations waiting for a decision, on the start page (US-13.2). */
export function PendingRecommendationsPanel({
  style,
  styles,
  title,
}: {
  style?: CSSProperties
  styles?: CardProps['styles']
  title: ReactNode
}) {
  const { token } = theme.useToken()
  const pending = useQuery({
    queryKey: ['recommendations', 'dashboard'],
    queryFn: () => recommendationsApi.list({ status: ['PENDING_REVIEW'], size: 5 }),
  })

  return (
    <Card
      style={style}
      styles={styles}
      title={title}
      extra={
        <Link to="/recommendations?status=PENDING_REVIEW">
          View all{pending.data ? ` ${pending.data.totalElements}` : ''} <ArrowRightOutlined />
        </Link>
      }
    >
      {pending.isPending ? (
        <Skeleton active />
      ) : pending.data && pending.data.content.length > 0 ? (
        <Flex vertical gap={10}>
          {pending.data.content.map((recommendation) => (
            <Link key={recommendation.id} to={`/recommendations/${recommendation.id}`}>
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
                    {recommendation.subject.code && (
                      <AssetCode code={recommendation.subject.code} />
                    )}
                    <span>{RULE[recommendation.rule].advice}</span>
                  </Flex>
                  <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                    {recommendation.summary}
                  </Typography.Text>
                </Flex>
                <RecommendationPriorityBadge priority={recommendation.priority} />
              </Flex>
            </Link>
          ))}
        </Flex>
      ) : (
        <Empty
          image={<CheckCircleOutlined style={{ fontSize: 48, color: TONES.good.mark }} />}
          description="No recommendation is waiting for you."
          style={{ padding: 24, color: token.colorTextSecondary }}
        />
      )}
    </Card>
  )
}
