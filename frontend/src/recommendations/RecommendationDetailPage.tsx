import { ArrowLeftOutlined, BulbOutlined } from '@ant-design/icons'
import { useQuery } from '@tanstack/react-query'
import { Card, Flex, Result, Skeleton, Typography } from 'antd'
import { Link, useParams } from 'react-router'
import { formatDateTime } from '../admin/format'
import { IconChip } from '../admin/ui/IconChip'
import { WorkOrderNumber } from '../workorders/badges'
import { RecommendationPriorityBadge, RecommendationStatusBadge } from './badges'
import { RecommendationEvidence } from './RecommendationEvidence'
import { ReviewButtons } from './ReviewButtons'
import { RULE, recommendationsApi } from './recommendationsApi'
import { SubjectName } from './SubjectName'

/** One recommendation with its evidence (US-13.2), for links that lead straight to it. */
export function RecommendationDetailPage() {
  const { id } = useParams()
  const query = useQuery({
    queryKey: ['recommendations', id],
    queryFn: () => recommendationsApi.get(id!),
    meta: { silent: true },
    retry: false,
  })

  if (query.isError) {
    return (
      <Result
        status="404"
        title="Recommendation not found"
        subTitle="It does not exist, or it is not yours to see."
        extra={<Link to="/recommendations">Back to the recommendations</Link>}
      />
    )
  }
  if (!query.data) {
    return <Skeleton active />
  }
  const recommendation = query.data
  return (
    <Flex vertical gap={16}>
      <div>
        <Link to="/recommendations">
          <ArrowLeftOutlined /> Recommendations
        </Link>
      </div>
      <Card>
        <Flex align="center" justify="space-between" gap={16} wrap>
          <Flex align="center" gap={16} style={{ minWidth: 0 }}>
            <IconChip icon={<BulbOutlined />} variant="solid" size={56} />
            <Flex vertical gap={6} style={{ minWidth: 0 }}>
              <Flex gap={8} align="center" wrap>
                <WorkOrderNumber label={recommendation.numberLabel} />
                <SubjectName subject={recommendation.subject} />
              </Flex>
              <Typography.Title level={2} style={{ margin: 0, fontSize: 24, lineHeight: 1.25 }}>
                {RULE[recommendation.rule].advice}
              </Typography.Title>
              <Typography.Text>{recommendation.summary}</Typography.Text>
              <Flex gap={8} align="center" wrap>
                <RecommendationPriorityBadge priority={recommendation.priority} />
                <RecommendationStatusBadge status={recommendation.status} />
                <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                  Found {formatDateTime(recommendation.generatedAt)}
                </Typography.Text>
              </Flex>
            </Flex>
          </Flex>
          <ReviewButtons recommendation={recommendation} />
        </Flex>
      </Card>
      <Card title="Why this is recommended">
        <RecommendationEvidence recommendation={recommendation} />
      </Card>
    </Flex>
  )
}
