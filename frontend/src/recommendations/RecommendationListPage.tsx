import {
  BulbOutlined,
  CheckCircleOutlined,
  FireOutlined,
  InboxOutlined,
  SafetyCertificateOutlined,
} from '../admin/ui/icons'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Button, Empty, Flex, Select, Table, Typography, type TableColumnsType } from 'antd'
import { Link, useSearchParams } from 'react-router'
import { formatDateTime, sortParam } from '../admin/format'
import { ListCard } from '../admin/ui/ListCard'
import { PageHeader } from '../admin/ui/PageHeader'
import { StatRow, StatTile } from '../admin/ui/StatTile'
import { WorkOrderNumber } from '../workorders/badges'
import { PRIORITY, type WorkOrderPriority } from '../workorders/workOrdersApi'
import { RecommendationPriorityBadge, RecommendationStatusBadge } from './badges'
import { RecommendationEvidence } from './RecommendationEvidence'
import { ReviewButtons } from './ReviewButtons'
import {
  OPEN,
  RULE,
  RULES,
  STATUS,
  STATUSES,
  recommendationsApi,
  type Recommendation,
  type RecommendationFilter,
  type RecommendationRule,
  type RecommendationStatus,
} from './recommendationsApi'
import { SubjectName } from './SubjectName'

const FILTERS = ['status', 'rule', 'priority', 'toConfirm'] as const
const URGENT: WorkOrderPriority[] = ['CRITICAL', 'HIGH']

function same(picked: string[], values: string[]) {
  return picked.length === values.length && values.every((value) => picked.includes(value))
}

/**
 * What the rules recommend (US-13.2, sub-task 13.2.2): most urgent first, each with the evidence behind it one click
 * away, and accept and reject for those who may decide. A tile leads to the finished ones whose result a manager still
 * has to confirm (US-13.4).
 */
export function RecommendationListPage() {
  const [params, setParams] = useSearchParams()
  const statuses = params.getAll('status') as RecommendationStatus[]
  const rules = params.getAll('rule') as RecommendationRule[]
  const priorities = params.getAll('priority') as WorkOrderPriority[]
  const toConfirm = params.get('toConfirm') === 'true'
  const filter: RecommendationFilter = {
    // Results to confirm are of completed ones, so they are not limited to what is open.
    status: statuses.length > 0 ? statuses : toConfirm ? undefined : OPEN,
    rule: rules.length > 0 ? rules : undefined,
    priority: priorities.length > 0 ? priorities : undefined,
    toConfirm: toConfirm || undefined,
    page: Number(params.get('page') ?? 0),
    size: Number(params.get('size') ?? 20),
    sort: params.get('sort') ?? undefined,
  }
  const recommendations = useQuery({
    queryKey: ['recommendations', filter],
    queryFn: () => recommendationsApi.list(filter),
    placeholderData: keepPreviousData,
  })
  const summary = useQuery({
    queryKey: ['recommendations', 'summary'],
    queryFn: recommendationsApi.summary,
  })

  const update = (changes: Record<string, string | string[] | undefined>) => {
    setParams((previous) => {
      const next = new URLSearchParams(previous)
      for (const [key, value] of Object.entries(changes)) {
        next.delete(key)
        for (const item of value === undefined ? [] : [value].flat()) {
          next.append(key, item)
        }
      }
      if (Object.keys(changes).some((key) => (FILTERS as readonly string[]).includes(key))) {
        next.delete('page')
      }
      return next
    })
  }
  const filtered = FILTERS.some((key) => params.has(key))
  const clear = () => update(Object.fromEntries(FILTERS.map((key) => [key, undefined])))

  const showsPending = same(statuses, ['PENDING_REVIEW'])
  const showsUrgent = showsPending && same(priorities, URGENT)
  const showsAccepted = same(statuses, ['ACCEPTED', 'IN_PROGRESS'])
  /** A tile shows exactly what it counts, or everything open again when it is already on. */
  const show = (active: boolean, status: string[], priority?: string[]) =>
    active ? clear() : update({ status, priority, rule: undefined, toConfirm: undefined })

  const columns: TableColumnsType<Recommendation> = [
    {
      title: 'Recommendation',
      key: 'recommendation',
      render: (_, recommendation) => (
        <Flex vertical gap={4} style={{ minWidth: 240, maxWidth: 400 }}>
          <Flex gap={8} align="center" wrap>
            <Link to={`/recommendations/${recommendation.id}`}>
              <WorkOrderNumber label={recommendation.numberLabel} />
            </Link>
            <Typography.Text strong>{RULE[recommendation.rule].advice}</Typography.Text>
          </Flex>
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            {recommendation.summary}
          </Typography.Text>
        </Flex>
      ),
    },
    {
      title: 'About',
      key: 'subject',
      render: (_, recommendation) => (
        <div style={{ maxWidth: 200 }}>
          <SubjectName subject={recommendation.subject} />
        </div>
      ),
    },
    {
      title: 'Priority',
      dataIndex: 'priority',
      key: 'priority',
      sorter: true,
      sortOrder: sortOrder(filter.sort, 'priority'),
      render: (priority: WorkOrderPriority) => <RecommendationPriorityBadge priority={priority} />,
    },
    {
      title: 'Found',
      dataIndex: 'generatedAt',
      key: 'generatedAt',
      sorter: true,
      sortOrder: sortOrder(filter.sort, 'generatedAt'),
      render: (at: string) => formatDateTime(at),
    },
    {
      title: 'Status',
      dataIndex: 'status',
      key: 'status',
      render: (status: RecommendationStatus) => <RecommendationStatusBadge status={status} />,
    },
    {
      title: 'Actions',
      key: 'review',
      align: 'right',
      // Stays in sight when the table is wider than the screen.
      fixed: 'right',
      // The dialogs are rendered here too: a click in them must not open or close the row.
      onCell: () => ({ onClick: (event) => event.stopPropagation(), style: { cursor: 'default' } }),
      render: (_, recommendation) => <ReviewButtons recommendation={recommendation} size="small" />,
    },
  ]

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<BulbOutlined />}
        title="Recommendations"
        description="Problems the rules found in your failures, maintenance and stock, with the evidence. Accept one to start the work, or reject it with a reason, and confirm 90 days later whether it helped."
      />
      <StatRow>
        <StatTile
          label="To review"
          value={summary.data?.pending}
          icon={<InboxOutlined />}
          tone="warning"
          active={showsPending && priorities.length === 0}
          onClick={() => show(showsPending && priorities.length === 0, ['PENDING_REVIEW'])}
        />
        <StatTile
          label="Urgent"
          hint="To review, High or Critical"
          value={summary.data?.urgent}
          icon={<FireOutlined />}
          tone="critical"
          active={showsUrgent}
          onClick={() => show(showsUrgent, ['PENDING_REVIEW'], URGENT)}
        />
        <StatTile
          label="Accepted, not finished"
          value={summary.data?.accepted}
          icon={<CheckCircleOutlined />}
          tone="accent"
          active={showsAccepted}
          onClick={() => show(showsAccepted, ['ACCEPTED', 'IN_PROGRESS'])}
        />
        <StatTile
          label="Results to confirm"
          hint="Finished 90 days ago: did it help?"
          value={summary.data?.toConfirm}
          icon={<SafetyCertificateOutlined />}
          tone="good"
          active={toConfirm}
          onClick={() =>
            toConfirm
              ? clear()
              : update({
                  toConfirm: 'true',
                  status: undefined,
                  rule: undefined,
                  priority: undefined,
                })
          }
        />
      </StatRow>
      <ListCard
        toolbar={
          <Flex gap={8} wrap align="center">
            <Select
              aria-label="Status"
              mode="multiple"
              placeholder={toConfirm ? 'Results to confirm' : 'Not finished'}
              allowClear
              maxTagCount="responsive"
              style={{ width: 220 }}
              value={statuses}
              options={STATUSES.map((value) => ({ value, label: STATUS[value].label }))}
              onChange={(status: RecommendationStatus[]) =>
                update({ status, toConfirm: undefined })
              }
            />
            <Select
              aria-label="Problem"
              mode="multiple"
              placeholder="Any problem"
              allowClear
              maxTagCount="responsive"
              style={{ width: 220 }}
              value={rules}
              options={RULES.map((value) => ({ value, label: RULE[value].label }))}
              onChange={(rule: RecommendationRule[]) => update({ rule })}
            />
            <Select
              aria-label="Priority"
              mode="multiple"
              placeholder="Any priority"
              allowClear
              maxTagCount="responsive"
              style={{ width: 200 }}
              value={priorities}
              options={Object.entries(PRIORITY).map(([value, { label }]) => ({ value, label }))}
              onChange={(priority: WorkOrderPriority[]) => update({ priority })}
            />
            {filtered && (
              <Button type="link" onClick={clear}>
                Clear filters
              </Button>
            )}
            {summary.data && (
              <Typography.Text type="secondary" style={{ marginInlineStart: 'auto', fontSize: 13 }}>
                {summary.data.lastRunAt
                  ? `Everything last checked ${formatDateTime(summary.data.lastRunAt)}`
                  : 'Everything is checked every night'}
              </Typography.Text>
            )}
          </Flex>
        }
      >
        <Table<Recommendation>
          rowKey="id"
          columns={columns}
          dataSource={recommendations.data?.content}
          loading={recommendations.isFetching}
          scroll={{ x: 'max-content' }}
          expandable={{
            columnTitle: <span className="workix-sr-only">Evidence</span>,
            expandRowByClick: true,
            expandedRowRender: evidenceOf,
          }}
          onRow={() => ({ className: 'workix-clickable-row', style: { cursor: 'pointer' } })}
          locale={{
            emptyText: (
              <Empty
                image={<BulbOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
                description={
                  filtered
                    ? 'No recommendations match these filters.'
                    : 'Nothing to recommend. The rules look for failures that repeat or become more frequent, long repairs, overdue maintenance, low critical spares and costly downtime.'
                }
                style={{ padding: 24 }}
              />
            ),
          }}
          pagination={{
            current: (filter.page ?? 0) + 1,
            pageSize: filter.size,
            total: recommendations.data?.totalElements,
            showSizeChanger: true,
            showTotal: (total) => `${total} ${total === 1 ? 'recommendation' : 'recommendations'}`,
            style: { marginInline: 16 },
          }}
          onChange={(pagination, _filters, sorter) => {
            const single = Array.isArray(sorter) ? sorter[0] : sorter
            update({
              page: String((pagination.current ?? 1) - 1),
              size: String(pagination.pageSize ?? 20),
              sort: sortParam(single?.field, single?.order),
            })
          }}
        />
      </ListCard>
    </Flex>
  )
}

function evidenceOf(recommendation: Recommendation) {
  return (
    <div style={{ padding: '8px 4px' }}>
      <RecommendationEvidence recommendation={recommendation} />
    </div>
  )
}

function sortOrder(sort: string | undefined, field: string): 'ascend' | 'descend' | null {
  if (!sort?.startsWith(field + ',')) {
    return null
  }
  return sort.endsWith(',desc') ? 'descend' : 'ascend'
}
