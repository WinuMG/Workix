import { Alert, Form, Input, Modal, Radio, Typography } from 'antd'
import { EffectFigures } from './RecommendationEffect'
import {
  OUTCOME,
  OUTCOMES,
  RULE,
  recommendationsApi,
  type Recommendation,
  type ReviewOutcome,
} from './recommendationsApi'
import { useRecommendationChange } from './useRecommendationChange'

interface DialogProps {
  recommendation: Recommendation
  open: boolean
  onClose: () => void
}

/** What the message after accepting says: the work it started, or that it was acknowledged. */
function accepted(saved: Recommendation): string {
  const work = saved.actions.map((action) => action.numberLabel).filter(Boolean)
  return work.length > 0
    ? `${saved.numberLabel} accepted: see ${work.join(', ')}.`
    : `${saved.numberLabel} accepted.`
}

/** Accepts a recommendation (US-13.2): says what will happen, and takes an optional note. */
export function AcceptDialog({ recommendation, open, onClose }: DialogProps) {
  const [form] = Form.useForm<{ note?: string }>()
  const accept = useRecommendationChange(
    ({ note }: { note?: string }) =>
      recommendationsApi.accept(recommendation.id, {
        note: note?.trim() || null,
        version: recommendation.version,
      }),
    { success: accepted, onDone: onClose },
  )

  return (
    <Modal
      title={`Accept ${recommendation.numberLabel}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Accept recommendation"
      confirmLoading={accept.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && accept.clearError()}
    >
      <Problem recommendation={recommendation} />
      <Typography.Paragraph type="secondary">
        {RULE[recommendation.rule].onAccept}
      </Typography.Paragraph>
      {accept.error && (
        <Alert type="error" title={accept.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form
        form={form}
        layout="vertical"
        preserve={false}
        onFinish={(values) => accept.mutate(values)}
      >
        <Form.Item name="note" label="Note (optional)" rules={[{ max: 500 }]}>
          <Input.TextArea autoSize={{ minRows: 2, maxRows: 4 }} />
        </Form.Item>
      </Form>
    </Modal>
  )
}

/** Rejects a recommendation (US-13.2); the reason is required and stays with it. */
export function RejectDialog({ recommendation, open, onClose }: DialogProps) {
  const [form] = Form.useForm<{ reason: string }>()
  const reject = useRecommendationChange(
    ({ reason }: { reason: string }) =>
      recommendationsApi.reject(recommendation.id, {
        reason: reason.trim(),
        version: recommendation.version,
      }),
    { success: (saved) => `${saved.numberLabel} rejected.`, onDone: onClose },
  )

  return (
    <Modal
      title={`Reject ${recommendation.numberLabel}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Reject recommendation"
      okButtonProps={{ danger: true }}
      confirmLoading={reject.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && reject.clearError()}
    >
      <Problem recommendation={recommendation} />
      <Typography.Paragraph type="secondary">
        The same problem is not recommended again for 30 days, unless it goes away and comes back.
      </Typography.Paragraph>
      {reject.error && (
        <Alert type="error" title={reject.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form
        form={form}
        layout="vertical"
        preserve={false}
        onFinish={(values) => reject.mutate(values)}
      >
        <Form.Item
          name="reason"
          label="Reason"
          rules={[
            { required: true, whitespace: true, message: 'Say why it is not followed.' },
            { max: 500 },
          ]}
        >
          <Input.TextArea autoSize={{ minRows: 2, maxRows: 4 }} />
        </Form.Item>
      </Form>
    </Modal>
  )
}

/**
 * Confirms whether a completed recommendation helped (US-13.4, sub-task 13.4.2). What the figures suggest is chosen
 * already; the manager may know better, for example that the machine stood still.
 */
export function ConfirmEffectDialog({ recommendation, open, onClose }: DialogProps) {
  const [form] = Form.useForm<{ outcome: ReviewOutcome; note?: string }>()
  const confirm = useRecommendationChange(
    ({ outcome, note }: { outcome: ReviewOutcome; note?: string }) =>
      recommendationsApi.confirmEffect(recommendation.id, {
        outcome,
        note: note?.trim() || null,
        version: recommendation.version,
      }),
    { success: (saved) => `Result of ${saved.numberLabel} confirmed.`, onDone: onClose },
  )

  return (
    <Modal
      title={`Did ${recommendation.numberLabel} help?`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Confirm result"
      confirmLoading={confirm.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && confirm.clearError()}
    >
      <Problem recommendation={recommendation} />
      {recommendation.effect && <EffectFigures effect={recommendation.effect} />}
      {confirm.error && (
        <Alert type="error" title={confirm.error} showIcon style={{ marginTop: 16 }} />
      )}
      <Form
        form={form}
        layout="vertical"
        preserve={false}
        style={{ marginTop: 16 }}
        initialValues={{ outcome: recommendation.effect?.suggested ?? undefined }}
        onFinish={(values) => confirm.mutate(values)}
      >
        <Form.Item
          name="outcome"
          label="Result"
          rules={[{ required: true, message: 'Choose a result.' }]}
        >
          <Radio.Group
            options={OUTCOMES.map((value) => ({ value, label: OUTCOME[value].label }))}
          />
        </Form.Item>
        <Form.Item name="note" label="Note (optional)" rules={[{ max: 500 }]}>
          <Input.TextArea autoSize={{ minRows: 2, maxRows: 4 }} />
        </Form.Item>
      </Form>
    </Modal>
  )
}

function Problem({ recommendation }: { recommendation: Recommendation }) {
  const { subject, summary } = recommendation
  return (
    <Typography.Paragraph>
      <Typography.Text strong>{subject.code ?? subject.name}</Typography.Text>: {summary}
    </Typography.Paragraph>
  )
}
