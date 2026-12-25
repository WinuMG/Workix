import { EditOutlined, SafetyOutlined, UndoOutlined } from '@ant-design/icons'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  App,
  Button,
  Descriptions,
  Flex,
  Popconfirm,
  Popover,
  Progress,
  Skeleton,
  Table,
  Typography,
} from 'antd'
import { useState } from 'react'
import { formatDateTime } from '../admin/format'
import { StatusPill } from '../admin/ui/StatusPill'
import { toApiError } from '../api/errors'
import { Permission } from '../auth/permissions'
import { PermissionButton } from '../auth/PermissionButton'
import { usePermission } from '../auth/useAuth'
import { PriorityBadge } from './badges'
import { OverridePriorityModal } from './OverridePriorityModal'
import {
  CAUSE,
  FACTOR,
  priorityApi,
  priorityQueryKey,
  usePriorityBreakdown,
  type PriorityBreakdown,
  type PriorityCalculation,
} from './priorityApi'
import { STALE_MESSAGE } from './useWorkOrderChange'
import { personName, PRIORITY, UNFINISHED, type WorkOrder } from './workOrdersApi'

/**
 * Each factor's rating, weight and contribution to the score (FR-07: P = Σ weight × rating), so people can see why an
 * order has its priority.
 */
export function PriorityFactorsTable({ calculation }: { calculation: PriorityCalculation }) {
  return (
    <Flex vertical gap={4}>
      <Table
        size="small"
        pagination={false}
        rowKey="factor"
        aria-label="Priority factors"
        dataSource={calculation.factors}
        columns={[
          {
            title: 'Factor',
            dataIndex: 'factor',
            render: (factor: keyof typeof FACTOR) => (
              <Flex vertical>
                <span>{FACTOR[factor].label}</span>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  {FACTOR[factor].hint}
                </Typography.Text>
              </Flex>
            ),
          },
          {
            title: 'Rating',
            dataIndex: 'rating',
            align: 'right',
            render: (rating) => `${rating} / 5`,
          },
          {
            title: 'Weight',
            dataIndex: 'weight',
            align: 'right',
            render: (weight: number) => `${Math.round(weight * 100)} %`,
          },
          {
            title: 'Contribution',
            dataIndex: 'contribution',
            align: 'right',
            render: (contribution: number) => (
              <Flex gap={8} align="center" justify="flex-end">
                <Progress
                  percent={(contribution / 5) * 100}
                  showInfo={false}
                  size="small"
                  style={{ width: 56, margin: 0 }}
                />
                <span style={{ fontVariantNumeric: 'tabular-nums' }}>
                  {contribution.toFixed(2)}
                </span>
              </Flex>
            ),
          },
        ]}
      />
      <Flex justify="space-between" style={{ paddingInline: 8 }}>
        <Typography.Text strong>Score</Typography.Text>
        <Typography.Text strong style={{ fontVariantNumeric: 'tabular-nums' }}>
          {calculation.score.toFixed(2)}
        </Typography.Text>
      </Flex>
    </Flex>
  )
}

/** One sentence on how the calculated class follows from the score and the safety rule. */
function calculatedClass(calculation: PriorityCalculation): string {
  const band = PRIORITY[calculation.scorePriority].label
  if (calculation.raisedBySafety && calculation.safetyMinimum) {
    return `The score alone is ${band}; the safety risk raises it to ${PRIORITY[calculation.priority].label}.`
  }
  return `A score of ${calculation.score.toFixed(2)} is ${band}.`
}

/**
 * The priority badge of a work order, with the score's breakdown by factor a click away (US-07.2, sub-task 07.2.2).
 * The breakdown is only loaded when it is opened.
 */
export function PriorityBreakdownBadge({ order }: { order: WorkOrder }) {
  const [open, setOpen] = useState(false)
  const breakdown = usePriorityBreakdown(order, open && order.priorityScore !== null)
  const badge = <PriorityBadge priority={order.priority} score={order.priorityScore} />
  if (order.priorityScore === null) {
    return badge
  }
  return (
    <Popover
      open={open}
      onOpenChange={setOpen}
      trigger="click"
      placement="bottomLeft"
      title="How the priority was calculated"
      content={
        <div style={{ width: 420, maxWidth: '80vw' }}>
          {breakdown.data?.calculation ? (
            <Flex vertical gap={8}>
              <PriorityFactorsTable calculation={breakdown.data.calculation} />
              <Typography.Text type="secondary">
                {calculatedClass(breakdown.data.calculation)}
              </Typography.Text>
              {breakdown.data.override && (
                <Typography.Text>
                  Overridden to {PRIORITY[breakdown.data.override.priority].label}:{' '}
                  <Typography.Text italic>“{breakdown.data.override.reason}”</Typography.Text>
                </Typography.Text>
              )}
            </Flex>
          ) : breakdown.isError ? (
            <Typography.Text type="danger">The breakdown could not be loaded.</Typography.Text>
          ) : (
            <Skeleton active paragraph={{ rows: 3 }} />
          )}
        </div>
      }
    >
      <button
        type="button"
        aria-label={`Priority ${PRIORITY[order.priority].label}, show how it was calculated`}
        style={{ all: 'unset', cursor: 'pointer' }}
      >
        {badge}
      </button>
    </Popover>
  )
}

/**
 * The priority of a work order in full (US-07.2): the calculated score factor by factor, the safety minimum, and the
 * manager's override with its reason. Managers with the override permission set or remove the override here.
 */
export function PriorityPanel({ order }: { order: WorkOrder }) {
  const breakdown = usePriorityBreakdown(order)
  const [overriding, setOverriding] = useState(false)

  if (breakdown.isError) {
    return (
      <Typography.Text type="danger">The priority breakdown could not be loaded.</Typography.Text>
    )
  }
  if (!breakdown.data) {
    return <Skeleton active paragraph={{ rows: 4 }} />
  }
  const data = breakdown.data
  const changeable = UNFINISHED.includes(order.status)

  if (!data.calculation) {
    return (
      <Typography.Text type="secondary">
        The priority was set by hand when the order was created. It is not calculated, so change it
        by editing the work order.
      </Typography.Text>
    )
  }
  const calculation = data.calculation

  return (
    <Flex vertical gap={12}>
      <Flex gap={8} align="center" wrap>
        <PriorityBadge priority={data.priority} />
        {data.overridden ? (
          <StatusPill tone="warning" label="Overridden" />
        ) : (
          <StatusPill tone="neutral" label="Calculated" />
        )}
      </Flex>

      {data.override && <OverrideSummary breakdown={data} />}

      <PriorityFactorsTable calculation={calculation} />

      <Descriptions column={1} size="small">
        <Descriptions.Item label="Calculated priority">
          <Flex vertical>
            <span>{PRIORITY[calculation.priority].label}</span>
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              {calculatedClass(calculation)}
            </Typography.Text>
          </Flex>
        </Descriptions.Item>
        {calculation.safetyMinimum && (
          <Descriptions.Item label="Safety minimum">
            <Flex gap={6} align="center">
              <SafetyOutlined aria-hidden />
              At least {PRIORITY[calculation.safetyMinimum].label}
            </Flex>
          </Descriptions.Item>
        )}
        <Descriptions.Item label="Last calculated">
          {formatDateTime(calculation.calculatedAt)} · {CAUSE[calculation.cause]}
        </Descriptions.Item>
        <Descriptions.Item label="Algorithm">{calculation.algorithmVersion}</Descriptions.Item>
      </Descriptions>

      {changeable && (
        <Flex gap={8} wrap>
          <PermissionButton
            permission={Permission.PRIORITY_OVERRIDE}
            whenDenied="hide"
            icon={<EditOutlined />}
            onClick={() => setOverriding(true)}
          >
            {data.overridden ? 'Change override' : 'Override priority'}
          </PermissionButton>
          {data.overridden && <RemoveOverrideButton order={order} breakdown={data} />}
        </Flex>
      )}

      <OverridePriorityModal
        order={order}
        breakdown={data}
        open={overriding}
        onClose={() => setOverriding(false)}
      />
    </Flex>
  )
}

function OverrideSummary({ breakdown }: { breakdown: PriorityBreakdown }) {
  const override = breakdown.override!
  const raised = breakdown.priority !== override.priority
  return (
    <Alert
      type="warning"
      showIcon
      title={`Overridden to ${PRIORITY[override.priority].label} by ${personName(override.overriddenBy)}`}
      description={
        <Flex vertical gap={2}>
          <Typography.Text italic>“{override.reason}”</Typography.Text>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            {formatDateTime(override.overriddenAt)}
          </Typography.Text>
          {raised && (
            <Typography.Text>
              The safety risk raises it to {PRIORITY[breakdown.priority].label}.
            </Typography.Text>
          )}
        </Flex>
      }
    />
  )
}

function RemoveOverrideButton({
  order,
  breakdown,
}: {
  order: WorkOrder
  breakdown: PriorityBreakdown
}) {
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  const remove = useMutation({
    mutationFn: () => priorityApi.removeOverride(order.id, order.version),
    meta: { silent: true },
    onSuccess: async (saved) => {
      queryClient.setQueryData(priorityQueryKey(order.id, saved.version), saved)
      await queryClient.invalidateQueries({ queryKey: ['work-orders'] })
      void message.success(
        `${saved.numberLabel} is back to its calculated priority, ${PRIORITY[saved.priority].label}.`,
      )
    },
    onError: (e) => {
      const apiError = toApiError(e)
      void message.error(apiError.code === 'STALE_VERSION' ? STALE_MESSAGE : apiError.message)
    },
  })
  const allowed = usePermission(Permission.PRIORITY_OVERRIDE)
  if (!allowed) {
    return null
  }
  const calculated = breakdown.calculation ? PRIORITY[breakdown.calculation.priority].label : ''
  return (
    <Popconfirm
      title="Remove the override?"
      description={`The calculated priority, ${calculated}, applies again.`}
      okText="Remove override"
      onConfirm={() => remove.mutateAsync().catch(() => undefined)}
    >
      <Button icon={<UndoOutlined />} loading={remove.isPending}>
        Remove override
      </Button>
    </Popconfirm>
  )
}
