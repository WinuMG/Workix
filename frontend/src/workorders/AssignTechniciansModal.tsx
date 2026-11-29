import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Alert, App, Form, Input, Modal, Select, Typography } from 'antd'
import { useState } from 'react'
import { toApiError } from '../api/errors'
import { technicianOptions, useTechnicians } from './useTechnicians'
import { personName, workOrdersApi, type WorkOrder } from './workOrdersApi'

interface AssignForm {
  leadTechnicianId: string
  helperIds: string[]
  reason?: string
}

export const MAX_HELPERS = 10

/**
 * Assigns the lead technician and helpers of an open work order, or changes them later (US-05.1, sub-task 05.1.5).
 * The people who get a new role are notified, and the change is kept in the status history.
 */
export function AssignTechniciansModal({
  order,
  open,
  onClose,
}: {
  order: WorkOrder
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<AssignForm>()
  const [error, setError] = useState<string | null>(null)
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  const technicians = useTechnicians(open)
  const lead = Form.useWatch('leadTechnicianId', form)
  const reassigning = order.status !== 'OPEN'

  const options = technicianOptions(technicians.data ?? [], [
    order.leadTechnician,
    ...order.helpers,
  ])

  const assign = useMutation({
    mutationFn: (values: AssignForm) =>
      workOrdersApi.assign(order.id, {
        leadTechnicianId: values.leadTechnicianId,
        helperIds: values.helperIds ?? [],
        reason: values.reason?.trim() || null,
        version: order.version,
      }),
    meta: { silent: true },
    onSuccess: async (saved) => {
      queryClient.setQueryData(['work-orders', order.id], saved)
      await queryClient.invalidateQueries({ queryKey: ['work-orders'] })
      void message.success(
        `${saved.numberLabel} is assigned to ${personName(saved.leadTechnician)}.`,
      )
      onClose()
    },
    onError: (e) => {
      const apiError = toApiError(e)
      setError(
        apiError.code === 'STALE_VERSION'
          ? 'Someone else changed this work order in the meantime. Reload the page and try again.'
          : apiError.message,
      )
    },
  })

  return (
    <Modal
      title={`${reassigning ? 'Reassign' : 'Assign'} ${order.numberLabel}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={reassigning ? 'Save technicians' : 'Assign'}
      confirmLoading={assign.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && setError(null)}
    >
      <Typography.Paragraph type="secondary">
        One lead technician owns the work; helpers support them. Everyone who gets a new role on the
        order is notified.
      </Typography.Paragraph>
      {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}
      <Form<AssignForm>
        form={form}
        layout="vertical"
        requiredMark="optional"
        initialValues={{
          leadTechnicianId: order.leadTechnician?.id,
          helperIds: order.helpers.map((helper) => helper.id),
        }}
        onValuesChange={(changed: Partial<AssignForm>) => {
          // The lead cannot also be a helper: choosing a helper as lead takes them off the helpers.
          if (changed.leadTechnicianId) {
            const helpers: string[] = form.getFieldValue('helperIds') ?? []
            form.setFieldValue(
              'helperIds',
              helpers.filter((id) => id !== changed.leadTechnicianId),
            )
          }
        }}
        onFinish={(values) => assign.mutate(values)}
      >
        <Form.Item
          label="Lead technician"
          name="leadTechnicianId"
          rules={[{ required: true, message: 'Choose the lead technician.' }]}
        >
          <Select
            showSearch={{ optionFilterProp: 'label' }}
            placeholder="Choose a technician"
            loading={technicians.isLoading}
            options={options}
          />
        </Form.Item>
        <Form.Item
          label="Helpers"
          name="helperIds"
          rules={[
            {
              type: 'array',
              max: MAX_HELPERS,
              message: `Choose at most ${MAX_HELPERS} helpers.`,
            },
          ]}
        >
          <Select
            mode="multiple"
            showSearch={{ optionFilterProp: 'label' }}
            placeholder="No helpers"
            loading={technicians.isLoading}
            options={options.filter((option) => option.value !== lead)}
          />
        </Form.Item>
        {reassigning && (
          <Form.Item label="Reason" name="reason" rules={[{ max: 500 }]}>
            <Input.TextArea
              autoSize={{ minRows: 2, maxRows: 4 }}
              placeholder="For example: Ravi is on leave this week"
            />
          </Form.Item>
        )}
      </Form>
    </Modal>
  )
}
