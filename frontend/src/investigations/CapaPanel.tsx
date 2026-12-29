import { CheckOutlined, EditOutlined, PlayCircleOutlined, PlusOutlined } from '../admin/ui/icons'
import {
  Alert,
  Button,
  DatePicker,
  Empty,
  Flex,
  Form,
  Input,
  Modal,
  Radio,
  Select,
  Table,
  Tooltip,
  Typography,
  type TableColumnsType,
} from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import { useState } from 'react'
import { personName } from '../workorders/workOrdersApi'
import { ActionStatusBadge, OverduePill } from './badges'
import { notBeforeToday, useInvestigators } from './investigationHooks'
import {
  ACTION_TYPE,
  investigationsApi,
  type CapaAction,
  type CapaActionType,
  type Investigation,
} from './investigationsApi'
import { useInvestigationAbilities, useInvestigationChange } from './useInvestigationChange'

const DATE = 'YYYY-MM-DD'
const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })

type Dialog =
  { kind: 'plan'; action?: CapaAction } | { kind: 'done' | 'verify'; action: CapaAction }

/**
 * Corrective and preventive actions of an investigation (US-10.4, sub-task 10.4.3): what is done about the root cause,
 * by whom and by when. The owner starts and finishes an action; a maintenance manager verifies that it worked. An
 * action that did not work opens again and reopens the investigation.
 */
export function CapaPanel({ investigation }: { investigation: Investigation }) {
  const can = useInvestigationAbilities(investigation)
  const [dialog, setDialog] = useState<Dialog | null>(null)
  const start = useInvestigationChange(investigation.id, (action: CapaAction) =>
    investigationsApi.actOnAction(action.id, 'start', { version: action.version }),
  )
  const worksOn = (action: CapaAction) => can.manage || action.owner.id === can.userId

  const columns: TableColumnsType<CapaAction> = [
    {
      title: 'Action',
      key: 'description',
      render: (_, action) => (
        <Flex vertical gap={2} style={{ minWidth: 200 }}>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            {ACTION_TYPE[action.type].label}
          </Typography.Text>
          <span>{action.description}</span>
          {action.ineffectiveCount > 0 && action.verificationNote && (
            <Typography.Text type="danger" style={{ fontSize: 12 }}>
              Did not work: {action.verificationNote}
            </Typography.Text>
          )}
        </Flex>
      ),
    },
    {
      title: 'Owner',
      key: 'owner',
      render: (_, action) => personName(action.owner),
    },
    {
      title: 'Due',
      dataIndex: 'dueDate',
      key: 'dueDate',
      render: (due: string, action) => (
        <Flex vertical gap={2} align="flex-start">
          <span>{dateFormat.format(dayjs(due).toDate())}</span>
          {action.overdue && <OverduePill />}
        </Flex>
      ),
    },
    {
      title: 'Status',
      key: 'status',
      render: (_, action) => <ActionStatusBadge status={action.status} />,
    },
    {
      title: 'Actions',
      key: 'actions',
      align: 'right',
      render: (_, action) => (
        <Flex gap={4} justify="flex-end">
          {action.status === 'OPEN' && worksOn(action) && (
            <Tooltip title="Start">
              <Button
                size="small"
                aria-label="Start action"
                icon={<PlayCircleOutlined />}
                loading={start.isPending}
                onClick={() => start.mutate(action)}
              />
            </Tooltip>
          )}
          {(action.status === 'OPEN' || action.status === 'IN_PROGRESS') && worksOn(action) && (
            <Button size="small" onClick={() => setDialog({ kind: 'done', action })}>
              Done
            </Button>
          )}
          {action.status === 'DONE' && can.manage && (
            <Button
              size="small"
              type="primary"
              icon={<CheckOutlined />}
              onClick={() => setDialog({ kind: 'verify', action })}
            >
              Verify
            </Button>
          )}
          {action.status !== 'VERIFIED' && can.work && (
            <Tooltip title="Change">
              <Button
                size="small"
                type="text"
                aria-label="Change action"
                icon={<EditOutlined />}
                onClick={() => setDialog({ kind: 'plan', action })}
              />
            </Tooltip>
          )}
        </Flex>
      ),
    },
  ]

  return (
    <Flex vertical gap={12}>
      {start.error && <Alert type="error" showIcon title={start.error} />}
      <Table<CapaAction>
        rowKey="id"
        size="small"
        pagination={false}
        columns={columns}
        dataSource={investigation.actions}
        scroll={{ x: 'max-content' }}
        locale={{
          emptyText: (
            <Empty
              image={Empty.PRESENTED_IMAGE_SIMPLE}
              description="No corrective or preventive actions yet"
            />
          ),
        }}
      />
      {can.work && (
        <div>
          <Button icon={<PlusOutlined />} onClick={() => setDialog({ kind: 'plan' })}>
            Add action
          </Button>
        </div>
      )}
      {dialog?.kind === 'plan' && (
        <PlanDialog
          investigation={investigation}
          action={dialog.action}
          onClose={() => setDialog(null)}
        />
      )}
      {dialog && dialog.kind !== 'plan' && (
        <ResultDialog
          investigation={investigation}
          action={dialog.action}
          kind={dialog.kind}
          onClose={() => setDialog(null)}
        />
      )}
    </Flex>
  )
}

interface PlanValues {
  type: CapaActionType
  description: string
  ownerId?: string
  dueDate: Dayjs
}

/** Plans a new action or changes one; only managers can pick another owner (they can list the people). */
function PlanDialog({
  investigation,
  action,
  onClose,
}: {
  investigation: Investigation
  action?: CapaAction
  onClose: () => void
}) {
  const [form] = Form.useForm<PlanValues>()
  const can = useInvestigationAbilities(investigation)
  const people = useInvestigators(can.manage)
  const save = useInvestigationChange(
    investigation.id,
    (values: PlanValues) => {
      const request = {
        type: values.type,
        description: values.description.trim(),
        dueDate: values.dueDate.format(DATE),
      }
      return action
        ? investigationsApi.updateAction(action.id, {
            ...request,
            ownerId: values.ownerId ?? action.owner.id,
            version: action.version,
          })
        : investigationsApi.addAction(investigation.id, {
            ...request,
            ownerId: values.ownerId ?? null,
          })
    },
    { success: () => (action ? 'Action changed.' : 'Action added.'), onDone: onClose },
  )

  return (
    <Modal
      title={action ? 'Change action' : 'Add a corrective or preventive action'}
      open
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={action ? 'Save' : 'Add action'}
      confirmLoading={save.isPending}
      destroyOnHidden
      width={560}
    >
      {save.error && (
        <Alert type="error" title={save.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form<PlanValues>
        form={form}
        layout="vertical"
        initialValues={
          action
            ? {
                type: action.type,
                description: action.description,
                ownerId: action.owner.id,
                dueDate: dayjs(action.dueDate),
              }
            : { type: 'CORRECTIVE', dueDate: dayjs().add(14, 'day') }
        }
        onFinish={(values) => save.mutate(values)}
      >
        <Form.Item name="type" label="Kind">
          <Radio.Group
            optionType="button"
            options={(['CORRECTIVE', 'PREVENTIVE'] as const).map((value) => ({
              value,
              label: ACTION_TYPE[value].label,
              title: ACTION_TYPE[value].hint,
            }))}
          />
        </Form.Item>
        <Form.Item
          name="description"
          label="What is to be done"
          rules={[
            { required: true, whitespace: true, message: 'Describe the action.' },
            { max: 1000 },
          ]}
        >
          <Input.TextArea autoSize={{ minRows: 2, maxRows: 5 }} />
        </Form.Item>
        {can.manage ? (
          <Form.Item name="ownerId" label="Owner" extra="Leave empty to own it yourself.">
            <Select
              allowClear
              showSearch={{ optionFilterProp: 'label' }}
              loading={people.isFetching}
              options={(people.data ?? []).map((person) => ({
                value: person.id,
                label: person.fullName,
              }))}
            />
          </Form.Item>
        ) : (
          !action && (
            <Typography.Paragraph type="secondary">You will own this action.</Typography.Paragraph>
          )
        )}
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

/** The owner reports an action done, or a manager records whether it worked. */
function ResultDialog({
  investigation,
  action,
  kind,
  onClose,
}: {
  investigation: Investigation
  action: CapaAction
  kind: 'done' | 'verify'
  onClose: () => void
}) {
  const [form] = Form.useForm<{ effective?: boolean; note?: string }>()
  const effective = Form.useWatch('effective', form)
  const save = useInvestigationChange(
    investigation.id,
    (values: { effective?: boolean; note?: string }) =>
      investigationsApi.actOnAction(action.id, kind, {
        version: action.version,
        note: values.note?.trim() || null,
        ...(kind === 'verify' ? { effective: values.effective } : {}),
      }),
    {
      success: () =>
        kind === 'done'
          ? 'Action done; a maintenance manager verifies it.'
          : effective
            ? 'Action verified.'
            : 'The action is open again and the investigation was reopened.',
      onDone: onClose,
    },
  )

  return (
    <Modal
      title={kind === 'done' ? 'Action done' : 'Did the action work?'}
      open
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={kind === 'done' ? 'Mark as done' : 'Record'}
      confirmLoading={save.isPending}
      destroyOnHidden
    >
      <Typography.Paragraph>{action.description}</Typography.Paragraph>
      {save.error && (
        <Alert type="error" title={save.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form form={form} layout="vertical" onFinish={(values) => save.mutate(values)}>
        {kind === 'verify' && (
          <Form.Item
            name="effective"
            label="Result"
            rules={[{ required: true, message: 'Say whether it worked.' }]}
          >
            <Radio.Group
              options={[
                { value: true, label: 'It worked' },
                { value: false, label: 'It did not work: open it again' },
              ]}
            />
          </Form.Item>
        )}
        {kind === 'verify' && effective === false && (
          <Alert
            type="warning"
            showIcon
            style={{ marginBottom: 16 }}
            title="The investigation will be reopened, and its breakdowns cannot close until it is complete again."
          />
        )}
        <Form.Item
          name="note"
          label={kind === 'done' ? 'What was done' : 'What was checked'}
          rules={[
            {
              required: kind === 'verify' && effective === false,
              whitespace: true,
              message: 'Say what went wrong.',
            },
            { max: 1000 },
          ]}
        >
          <Input.TextArea autoSize={{ minRows: 2, maxRows: 5 }} />
        </Form.Item>
      </Form>
    </Modal>
  )
}
