import { Col, Flex, Row, Typography, theme } from 'antd'
import type { ReactNode } from 'react'
import { Link } from 'react-router'
import { formatDateTime } from '../admin/format'
import { StatusPill } from '../admin/ui/StatusPill'
import { Permission } from '../auth/permissions'
import { usePermissionCheck } from '../auth/useAuth'
import {
  STATUS as INVESTIGATION_STATUS,
  type InvestigationStatus,
} from '../investigations/investigationsApi'
import { STATUS as WORK_ORDER_STATUS, type WorkOrderStatus } from '../workorders/workOrdersApi'
import { RecommendationEffect } from './RecommendationEffect'
import {
  formatMetric,
  type EvidenceMetric,
  type EvidenceRecordType,
  type Recommendation,
  type RecommendationAction,
} from './recommendationsApi'

/** Where a record opens, and what one needs to open it. */
const PAGE: Record<EvidenceRecordType, { path: string; permission: Permission }> = {
  FAILURE_REPORT: { path: '/failures', permission: Permission.FAILURE_READ },
  INVESTIGATION: { path: '/investigations', permission: Permission.FAILURE_READ },
  WORK_ORDER: { path: '/work-orders', permission: Permission.WORK_ORDER_READ },
  MAINTENANCE_SCHEDULE: {
    path: '/maintenance-plans',
    permission: Permission.MAINTENANCE_PLAN_MANAGE,
  },
  SPARE_PART: { path: '/inventory/parts', permission: Permission.INVENTORY_READ },
}

/** The name of a record, as a link for those who may open it. */
function RecordLink({ type, id, label }: { type: EvidenceRecordType; id: string; label: string }) {
  const can = usePermissionCheck()
  return can(PAGE[type].permission) ? <Link to={`${PAGE[type].path}/${id}`}>{label}</Link> : label
}

/**
 * Why it is recommended (US-13.2, sub-task 13.2.2): what was measured, the limits it passed and the records behind it,
 * then what was decided, the work that came of it and whether it helped (US-13.4).
 */
export function RecommendationEvidence({ recommendation }: { recommendation: Recommendation }) {
  const { evidence, actions } = recommendation

  return (
    <Row gutter={[32, 20]}>
      <Col xs={24} md={12} xl={7}>
        <Section title="Measured">
          <Metrics items={evidence.metrics} />
        </Section>
      </Col>
      <Col xs={24} md={12} xl={7}>
        <Section title="Limits">
          <Metrics items={evidence.thresholds} />
        </Section>
      </Col>
      <Col xs={24} xl={10}>
        <Section title="Records behind it">
          <Flex vertical gap={6} component="ul" style={{ margin: 0, padding: 0 }}>
            {evidence.records.map((record) => (
              <li key={record.id} style={{ listStyle: 'none' }}>
                <RecordLink type={record.type} id={record.id} label={record.label} />
                <Typography.Text type="secondary">
                  {[record.note, record.at && formatDateTime(record.at)]
                    .filter(Boolean)
                    .map((text) => ` · ${text}`)
                    .join('')}
                </Typography.Text>
              </li>
            ))}
          </Flex>
        </Section>
      </Col>
      {recommendation.reviewedAt && (
        <Col xs={24} xl={14}>
          <Section title="Decision">
            <Typography.Text>
              {recommendation.status === 'REJECTED' ? 'Rejected' : 'Accepted'}
              {recommendation.reviewedBy?.fullName &&
                ` by ${recommendation.reviewedBy.fullName}`},{' '}
              {formatDateTime(recommendation.reviewedAt)}
            </Typography.Text>
            {recommendation.reviewNote && (
              <Typography.Text type="secondary">“{recommendation.reviewNote}”</Typography.Text>
            )}
          </Section>
        </Col>
      )}
      {actions.length > 0 && (
        <Col xs={24} xl={10}>
          <Section title="Work it led to">
            {actions.map((action) => (
              <Flex key={action.id} gap={8} align="center">
                {action.type === 'PURCHASE_REQUEST' ? (
                  <Typography.Text>{action.numberLabel ?? 'Purchase request'}</Typography.Text>
                ) : (
                  <RecordLink
                    type={action.type}
                    id={action.targetId}
                    label={action.numberLabel ?? 'Deleted'}
                  />
                )}
                <WorkStatus action={action} />
              </Flex>
            ))}
          </Section>
        </Col>
      )}
      {recommendation.effect && (
        <Col xs={24}>
          <Section title="Did it help?">
            <RecommendationEffect effect={recommendation.effect} />
          </Section>
        </Col>
      )}
      {recommendation.closingNote && (
        <Col xs={24}>
          <Typography.Text type="secondary">{recommendation.closingNote}</Typography.Text>
        </Col>
      )}
    </Row>
  )
}

function WorkStatus({ action }: { action: RecommendationAction }) {
  if (action.workStatus === null) {
    return null
  }
  if (action.type === 'PURCHASE_REQUEST') {
    // Purchase requests bring their own statuses, for example PENDING_APPROVAL.
    const words = action.workStatus.toLowerCase().replaceAll('_', ' ')
    return <StatusPill tone="neutral" label={words.charAt(0).toUpperCase() + words.slice(1)} />
  }
  const { tone, label } =
    action.type === 'WORK_ORDER'
      ? WORK_ORDER_STATUS[action.workStatus as WorkOrderStatus]
      : INVESTIGATION_STATUS[action.workStatus as InvestigationStatus]
  return <StatusPill tone={tone} label={label} />
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <Flex vertical gap={8}>
      <Typography.Text strong>{title}</Typography.Text>
      {children}
    </Flex>
  )
}

function Metrics({ items }: { items: EvidenceMetric[] }) {
  const { token } = theme.useToken()
  return (
    <dl style={{ margin: 0 }}>
      {items.map((metric) => (
        <Flex
          key={metric.label}
          justify="space-between"
          gap={16}
          style={{ padding: '4px 0', borderBottom: `1px solid ${token.colorBorderSecondary}` }}
        >
          <dt>{metric.label}</dt>
          <dd style={{ margin: 0, fontWeight: 600 }}>{formatMetric(metric)}</dd>
        </Flex>
      ))}
    </dl>
  )
}
