import {
  CheckCircleOutlined,
  CloseCircleOutlined,
  PauseCircleOutlined,
  PlayCircleOutlined,
  RollbackOutlined,
  StopOutlined,
} from '@ant-design/icons'
import { Alert, Button, Form, Input, Modal, Radio, Typography } from 'antd'
import { useState } from 'react'
import { useNavigate } from 'react-router'
import { useWorkOrderAbilities } from './useWorkOrderAbilities'
import { useWorkOrderChange } from './useWorkOrderChange'
import { HOLD_REASON, workOrdersApi, type HoldReason, type WorkOrder } from './workOrdersApi'

type Dialog = 'hold' | 'verify' | 'reject' | 'cancel' | null

/**
 * The lifecycle buttons of a work order (FR-04), shown only to people who may use them: the lead technician (or a
 * manager) runs the work; a manager verifies, rejects or cancels it. Large buttons, so they work on a tablet.
 */
export function LifecycleActions({ order }: { order: WorkOrder }) {
  const navigate = useNavigate()
  const can = useWorkOrderAbilities(order)
  const [dialog, setDialog] = useState<Dialog>(null)
  const simple = useWorkOrderChange(
    (action: 'start' | 'resume') => workOrdersApi.act(order.id, action, { version: order.version }),
    {
      success: (saved) =>
        `${saved.numberLabel} is ${saved.status === 'IN_PROGRESS' ? 'in progress' : 'updated'}.`,
    },
  )

  const status = order.status
  const buttons = []
  if (can.execute && status === 'ASSIGNED') {
    buttons.push(
      <Button
        key="start"
        type="primary"
        size="large"
        icon={<PlayCircleOutlined />}
        loading={simple.isPending}
        onClick={() => simple.mutate('start')}
      >
        Start work
      </Button>,
    )
  }
  if (can.execute && status === 'IN_PROGRESS') {
    buttons.push(
      <Button
        key="complete"
        type="primary"
        size="large"
        icon={<CheckCircleOutlined />}
        onClick={() => navigate(`/work-orders/${order.id}/complete`)}
      >
        Complete work
      </Button>,
      <Button
        key="hold"
        size="large"
        icon={<PauseCircleOutlined />}
        onClick={() => setDialog('hold')}
      >
        Put on hold
      </Button>,
    )
  }
  if (can.execute && status === 'ON_HOLD') {
    buttons.push(
      <Button
        key="resume"
        type="primary"
        size="large"
        icon={<PlayCircleOutlined />}
        loading={simple.isPending}
        onClick={() => simple.mutate('resume')}
      >
        Resume work
      </Button>,
    )
  }
  if (can.close && status === 'COMPLETED') {
    buttons.push(
      <Button
        key="verify"
        type="primary"
        size="large"
        icon={<CheckCircleOutlined />}
        onClick={() => setDialog('verify')}
      >
        Verify and close
      </Button>,
      <Button
        key="reject"
        size="large"
        icon={<RollbackOutlined />}
        onClick={() => setDialog('reject')}
      >
        Reject
      </Button>,
    )
  }
  if (can.cancel && (status === 'OPEN' || status === 'ASSIGNED' || status === 'ON_HOLD')) {
    buttons.push(
      <Button
        key="cancel"
        danger
        size="large"
        icon={<StopOutlined />}
        onClick={() => setDialog('cancel')}
      >
        Cancel order
      </Button>,
    )
  }

  return (
    <>
      {buttons}
      {simple.error && (
        <Alert
          type="error"
          showIcon
          title={simple.error}
          closable={{ onClose: simple.clearError }}
          style={{ width: '100%' }}
        />
      )}
      <HoldDialog order={order} open={dialog === 'hold'} onClose={() => setDialog(null)} />
      <VerifyDialog order={order} open={dialog === 'verify'} onClose={() => setDialog(null)} />
      <ReasonDialog
        order={order}
        action="reject"
        open={dialog === 'reject'}
        onClose={() => setDialog(null)}
      />
      <ReasonDialog
        order={order}
        action="cancel"
        open={dialog === 'cancel'}
        onClose={() => setDialog(null)}
      />
    </>
  )
}

interface DialogProps {
  order: WorkOrder
  open: boolean
  onClose: () => void
}

/** FR-04: a hold reason is required; "Other" needs a note. */
function HoldDialog({ order, open, onClose }: DialogProps) {
  const [form] = Form.useForm<{ reason: HoldReason; note?: string }>()
  const reason = Form.useWatch('reason', form)
  const hold = useWorkOrderChange(
    (values: { reason: HoldReason; note?: string }) =>
      workOrdersApi.act(order.id, 'hold', {
        reason: values.reason,
        note: values.note?.trim() || null,
        version: order.version,
      }),
    { success: (saved) => `${saved.numberLabel} is on hold.`, onDone: onClose },
  )

  return (
    <Modal
      title={`Put ${order.numberLabel} on hold`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Put on hold"
      confirmLoading={hold.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && hold.clearError()}
    >
      {hold.error && (
        <Alert type="error" title={hold.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form form={form} layout="vertical" onFinish={(values) => hold.mutate(values)}>
        <Form.Item
          label="Why is the work waiting?"
          name="reason"
          rules={[{ required: true, message: 'Choose why the work is on hold.' }]}
        >
          <Radio.Group
            style={{ display: 'flex', flexDirection: 'column', gap: 8 }}
            options={(Object.keys(HOLD_REASON) as HoldReason[]).map((value) => ({
              value,
              label: HOLD_REASON[value],
            }))}
          />
        </Form.Item>
        <Form.Item
          label="Note"
          name="note"
          rules={[
            {
              required: reason === 'OTHER',
              whitespace: true,
              message: 'Say why the work is on hold.',
            },
            { max: 500 },
          ]}
        >
          <Input.TextArea
            autoSize={{ minRows: 2, maxRows: 4 }}
            placeholder="For example: bearing 6204 ordered, arrives Thursday"
          />
        </Form.Item>
      </Form>
    </Modal>
  )
}

/** COMPLETED to CLOSED: the manager accepts the work. */
function VerifyDialog({ order, open, onClose }: DialogProps) {
  const verify = useWorkOrderChange(
    () => workOrdersApi.act(order.id, 'verify', { version: order.version }),
    { success: (saved) => `${saved.numberLabel} is verified and closed.`, onDone: onClose },
  )

  return (
    <Modal
      title={`Verify and close ${order.numberLabel}?`}
      open={open}
      onCancel={onClose}
      onOk={() => verify.mutate(undefined)}
      okText="Verify and close"
      confirmLoading={verify.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && verify.clearError()}
    >
      {verify.error && (
        <Alert type="error" title={verify.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Typography.Paragraph>
        You confirm the work was done properly. The order is closed and records you as the person
        who verified it. If something is wrong, reject it instead so it goes back for rework.
      </Typography.Paragraph>
      {order.execution.workNotes && (
        <Typography.Paragraph>
          <Typography.Text strong>Work notes: </Typography.Text>
          {order.execution.workNotes}
        </Typography.Paragraph>
      )}
      {order.execution.partsUsed && (
        <Typography.Paragraph>
          <Typography.Text strong>Parts used: </Typography.Text>
          {order.execution.partsUsed}
        </Typography.Paragraph>
      )}
    </Modal>
  )
}

const REASON_TEXT = {
  reject: {
    title: 'Reject',
    ok: 'Send back for rework',
    explain: 'The work goes back to in progress so the technician can fix it.',
    placeholder: 'For example: still leaking at the flange',
    icon: <RollbackOutlined />,
  },
  cancel: {
    title: 'Cancel',
    ok: 'Cancel order',
    explain:
      'Cancelled orders are kept for history and cannot be reopened. Parts already issued must be returned or recorded as consumed first.',
    placeholder: 'For example: duplicate of WO-000041',
    icon: <CloseCircleOutlined />,
  },
} as const

/** Reject (back to rework) or cancel: both need a reason, kept in the status history. */
function ReasonDialog({
  order,
  action,
  open,
  onClose,
}: DialogProps & { action: 'reject' | 'cancel' }) {
  const [form] = Form.useForm<{ reason: string }>()
  const text = REASON_TEXT[action]
  const change = useWorkOrderChange(
    ({ reason }: { reason: string }) =>
      workOrdersApi.act(order.id, action, { reason: reason.trim(), version: order.version }),
    {
      success: (saved) =>
        `${saved.numberLabel} ${action === 'reject' ? 'went back for rework' : 'was cancelled'}.`,
      onDone: onClose,
    },
  )

  return (
    <Modal
      title={`${text.title} ${order.numberLabel}?`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={text.ok}
      okButtonProps={{ danger: action === 'cancel', icon: text.icon }}
      confirmLoading={change.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && change.clearError()}
    >
      <Typography.Paragraph>{text.explain}</Typography.Paragraph>
      {change.error && (
        <Alert type="error" title={change.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form form={form} layout="vertical" onFinish={(values) => change.mutate(values)}>
        <Form.Item
          label="Reason"
          name="reason"
          rules={[{ required: true, whitespace: true, message: 'Give a reason.' }, { max: 500 }]}
        >
          <Input.TextArea autoSize={{ minRows: 2, maxRows: 4 }} placeholder={text.placeholder} />
        </Form.Item>
      </Form>
    </Modal>
  )
}
