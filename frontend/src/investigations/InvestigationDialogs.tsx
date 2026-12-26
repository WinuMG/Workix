import { Alert, DatePicker, Form, Input, Modal, Radio, Select, Typography } from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import {
  investigationsApi,
  ROOT_CAUSES,
  type Investigation,
  type RootCauseCategory,
} from './investigationsApi'
import { notBeforeToday, useInvestigators } from './investigationHooks'
import { useInvestigationChange } from './useInvestigationChange'

const DATE = 'YYYY-MM-DD'

/** Gives the investigation to an investigator with a due date. */
export function AssignDialog({
  investigation,
  open,
  onClose,
}: {
  investigation: Investigation
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<{ investigatorId: string; dueDate: Dayjs }>()
  const investigators = useInvestigators(open)
  const assign = useInvestigationChange(
    investigation.id,
    (values: { investigatorId: string; dueDate: Dayjs }) =>
      investigationsApi.assign(investigation.id, {
        investigatorId: values.investigatorId,
        dueDate: values.dueDate.format(DATE),
        version: investigation.version,
      }),
    { success: (saved) => `${saved.numberLabel} assigned.`, onDone: onClose },
  )

  return (
    <Modal
      title={`Assign ${investigation.numberLabel}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Assign"
      confirmLoading={assign.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && assign.clearError()}
    >
      {assign.error && (
        <Alert type="error" title={assign.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form
        form={form}
        layout="vertical"
        preserve={false}
        initialValues={{
          investigatorId: investigation.investigator?.id,
          dueDate: dayjs(investigation.dueDate).isBefore(dayjs(), 'day')
            ? dayjs().add(7, 'day')
            : dayjs(investigation.dueDate),
        }}
        onFinish={(values) => assign.mutate(values)}
      >
        <Form.Item
          name="investigatorId"
          label="Investigator"
          rules={[{ required: true, message: 'Choose who investigates.' }]}
        >
          <Select
            showSearch={{ optionFilterProp: 'label' }}
            loading={investigators.isFetching}
            options={(investigators.data ?? []).map((person) => ({
              value: person.id,
              label: person.fullName,
            }))}
          />
        </Form.Item>
        <Form.Item
          name="dueDate"
          label="Due"
          rules={[{ required: true, message: 'Choose a due date.' }]}
        >
          <DatePicker format={DATE} disabledDate={notBeforeToday} />
        </Form.Item>
      </Form>
    </Modal>
  )
}

/** Completes the investigation: the root cause category and, if it says more than the 5 Whys, a summary. */
export function CompleteDialog({
  investigation,
  open,
  onClose,
}: {
  investigation: Investigation
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<{ rootCauseCategory: RootCauseCategory; rootCauseSummary?: string }>()
  const rootCause = investigation.whys.find((why) => why.rootCause)
  const complete = useInvestigationChange(
    investigation.id,
    (values: { rootCauseCategory: RootCauseCategory; rootCauseSummary?: string }) =>
      investigationsApi.complete(investigation.id, {
        rootCauseCategory: values.rootCauseCategory,
        rootCauseSummary: values.rootCauseSummary?.trim() || null,
        version: investigation.version,
      }),
    {
      success: (saved) =>
        `${saved.numberLabel} is complete; its breakdowns close once their repairs are closed.`,
      onDone: onClose,
    },
  )

  return (
    <Modal
      title={`Complete ${investigation.numberLabel}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Complete investigation"
      confirmLoading={complete.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && complete.clearError()}
      width={560}
    >
      {complete.error && (
        <Alert type="error" title={complete.error} showIcon style={{ marginBottom: 16 }} />
      )}
      {rootCause ? (
        <Typography.Paragraph>
          Root cause from the 5 Whys: <Typography.Text strong>{rootCause.answer}</Typography.Text>
        </Typography.Paragraph>
      ) : (
        <Alert
          type="warning"
          showIcon
          style={{ marginBottom: 16 }}
          title="Mark the root cause in the 5 Whys first."
        />
      )}
      <Form
        form={form}
        layout="vertical"
        preserve={false}
        onFinish={(values) => complete.mutate(values)}
      >
        <Form.Item
          name="rootCauseCategory"
          label="Kind of root cause"
          rules={[{ required: true, message: 'Choose what kind of cause it is.' }]}
        >
          <Radio.Group>
            {ROOT_CAUSES.map((cause) => (
              <Radio
                key={cause.value}
                value={cause.value}
                style={{ display: 'flex', marginBottom: 6 }}
              >
                {cause.label} <Typography.Text type="secondary">: {cause.hint}</Typography.Text>
              </Radio>
            ))}
          </Radio.Group>
        </Form.Item>
        <Form.Item
          name="rootCauseSummary"
          label="Summary"
          extra="Leave empty to use the root cause answer."
          rules={[{ max: 1000 }]}
        >
          <Input.TextArea autoSize={{ minRows: 2, maxRows: 5 }} />
        </Form.Item>
      </Form>
    </Modal>
  )
}

/** Reopens a completed investigation or cancels one opened by mistake; both need a reason. */
export function ReasonDialog({
  investigation,
  kind,
  open,
  onClose,
}: {
  investigation: Investigation
  kind: 'reopen' | 'cancel'
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<{ reason: string }>()
  const change = useInvestigationChange(
    investigation.id,
    ({ reason }: { reason: string }) =>
      kind === 'reopen'
        ? investigationsApi.reopen(investigation.id, reason.trim(), investigation.version)
        : investigationsApi.cancel(investigation.id, reason.trim(), investigation.version),
    {
      success: (saved) =>
        kind === 'reopen'
          ? `${saved.numberLabel} is open again.`
          : `${saved.numberLabel} cancelled.`,
      onDone: onClose,
    },
  )

  return (
    <Modal
      title={`${kind === 'reopen' ? 'Reopen' : 'Cancel'} ${investigation.numberLabel}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={kind === 'reopen' ? 'Reopen' : 'Cancel investigation'}
      okButtonProps={{ danger: kind === 'cancel' }}
      cancelText="Back"
      confirmLoading={change.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && change.clearError()}
    >
      <Typography.Paragraph type="secondary">
        {kind === 'reopen'
          ? 'Its breakdowns cannot close until it is complete again.'
          : 'Only an investigation opened by hand can be cancelled; its breakdown can then close.'}
      </Typography.Paragraph>
      {change.error && (
        <Alert type="error" title={change.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form
        form={form}
        layout="vertical"
        preserve={false}
        onFinish={(values) => change.mutate(values)}
      >
        <Form.Item
          name="reason"
          label="Reason"
          rules={[{ required: true, whitespace: true, message: 'Give a reason.' }, { max: 500 }]}
        >
          <Input.TextArea autoSize={{ minRows: 2, maxRows: 4 }} />
        </Form.Item>
      </Form>
    </Modal>
  )
}
