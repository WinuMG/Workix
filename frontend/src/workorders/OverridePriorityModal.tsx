import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Alert, App, Form, Input, Modal, Select, Typography } from 'antd'
import { useState } from 'react'
import { toApiError } from '../api/errors'
import {
  allowedPriorities,
  priorityApi,
  priorityQueryKey,
  type PriorityBreakdown,
} from './priorityApi'
import { STALE_MESSAGE } from './useWorkOrderChange'
import { PRIORITIES, PRIORITY, type WorkOrder, type WorkOrderPriority } from './workOrdersApi'

interface OverrideForm {
  priority: WorkOrderPriority
  reason: string
}

const MAX_REASON = 500

/**
 * Overrides a work order's calculated priority with a written reason (US-07.2, sub-task 07.2.2). Classes below the
 * safety minimum cannot be chosen. Recalculations keep the override; the new score still shows next to it.
 */
export function OverridePriorityModal({
  order,
  breakdown,
  open,
  onClose,
}: {
  order: WorkOrder
  breakdown: PriorityBreakdown
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<OverrideForm>()
  const [error, setError] = useState<string | null>(null)
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  const safetyMinimum = breakdown.calculation?.safetyMinimum ?? null
  const allowed = allowedPriorities(safetyMinimum)
  const current = breakdown.override?.priority ?? breakdown.priority

  const override = useMutation({
    mutationFn: (values: OverrideForm) =>
      priorityApi.override(order.id, {
        priority: values.priority,
        reason: values.reason.trim(),
        version: order.version,
      }),
    meta: { silent: true },
    onSuccess: async (saved) => {
      queryClient.setQueryData(priorityQueryKey(order.id, saved.version), saved)
      await queryClient.invalidateQueries({ queryKey: ['work-orders'] })
      void message.success(
        `${saved.numberLabel} now has ${PRIORITY[saved.priority].label} priority.`,
      )
      onClose()
    },
    onError: (e) => {
      const apiError = toApiError(e)
      setError(apiError.code === 'STALE_VERSION' ? STALE_MESSAGE : apiError.message)
    },
  })

  return (
    <Modal
      title={`Override the priority of ${order.numberLabel}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Override priority"
      confirmLoading={override.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && setError(null)}
    >
      <Typography.Paragraph type="secondary">
        The calculated priority is{' '}
        {breakdown.calculation ? PRIORITY[breakdown.calculation.priority].label : '–'}
        {breakdown.calculation && ` (score ${breakdown.calculation.score.toFixed(2)})`}. Your choice
        stays when the priority is recalculated; the new score is still shown next to it.
      </Typography.Paragraph>
      {safetyMinimum && (
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 16 }}
          title={`The safety risk requires at least ${PRIORITY[safetyMinimum].label} priority.`}
        />
      )}
      {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}
      <Form<OverrideForm>
        form={form}
        layout="vertical"
        initialValues={{
          priority: allowed.includes(current) ? current : breakdown.priority,
          reason: '',
        }}
        onFinish={(values) => override.mutate(values)}
      >
        <Form.Item
          label="Priority"
          name="priority"
          rules={[{ required: true, message: 'Choose the priority.' }]}
        >
          <Select
            options={PRIORITIES.map((priority) => ({
              value: priority,
              label: `${PRIORITY[priority].label} – ${PRIORITY[priority].hint}`,
              disabled: !allowed.includes(priority),
            }))}
          />
        </Form.Item>
        <Form.Item
          label="Reason"
          name="reason"
          rules={[
            {
              required: true,
              whitespace: true,
              message: 'Say why the calculated priority does not fit.',
            },
            { max: MAX_REASON, message: `At most ${MAX_REASON} characters.` },
          ]}
        >
          <Input.TextArea
            rows={3}
            showCount
            maxLength={MAX_REASON}
            placeholder="For example: the standby press covers the line until Friday"
          />
        </Form.Item>
      </Form>
    </Modal>
  )
}
