import { DeleteOutlined, PlusOutlined } from '../admin/ui/icons'
import {
  Alert,
  Button,
  DatePicker,
  Empty,
  Flex,
  Form,
  Input,
  InputNumber,
  Popconfirm,
  Select,
  Table,
  Typography,
} from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import { formatDateTime, ignoreShownError } from '../admin/format'
import { useWorkOrderAbilities } from './useWorkOrderAbilities'
import { useWorkOrderChange } from './useWorkOrderChange'
import { personName, workOrdersApi, type LaborEntry, type WorkOrder } from './workOrdersApi'

const DATE = 'YYYY-MM-DD'
const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })

interface LaborForm {
  technicianId?: string
  workDate: Dayjs
  hours: number
  notes?: string
}

/** Labor is recorded while the work is in progress or on hold. */
function laborOpen(order: WorkOrder) {
  return order.status === 'IN_PROGRESS' || order.status === 'ON_HOLD'
}

/**
 * Labor hours per technician and day (FR-04). People on the order log their own hours; the lead or a manager logs
 * hours for anyone who is or was on it, and removes entries made by mistake.
 */
export function LaborPanel({ order }: { order: WorkOrder }) {
  const can = useWorkOrderAbilities(order)
  const [form] = Form.useForm<LaborForm>()
  const add = useWorkOrderChange(
    (values: LaborForm) =>
      workOrdersApi.addLabor(order.id, {
        technicianId: values.technicianId ?? null,
        workDate: values.workDate.format(DATE),
        hours: values.hours,
        notes: values.notes?.trim() || null,
      }),
    { success: () => 'Hours recorded.', onDone: () => form.resetFields() },
  )
  const remove = useWorkOrderChange((laborId: string) =>
    workOrdersApi.removeLabor(order.id, laborId),
  )
  const open = laborOpen(order)
  const mayLog = open && (can.logOwnHours || can.logForOthers)
  const people = [order.leadTechnician, ...order.helpers].filter((person) => person !== null)

  const columns = [
    {
      title: 'Technician',
      key: 'technician',
      render: (_: unknown, entry: LaborEntry) => personName(entry.technician),
    },
    {
      title: 'Day',
      dataIndex: 'workDate',
      key: 'workDate',
      render: (day: string) => dateFormat.format(dayjs(day, DATE).toDate()),
    },
    {
      title: 'Hours',
      dataIndex: 'hours',
      key: 'hours',
      align: 'right' as const,
      render: (hours: number) => hours.toFixed(2),
    },
    {
      title: 'Notes',
      dataIndex: 'notes',
      key: 'notes',
      render: (notes: string | null) => notes ?? '–',
    },
    {
      title: 'Actions',
      key: 'remove',
      render: (_: unknown, entry: LaborEntry) =>
        open && (entry.recordedBy.id === can.userId || can.logForOthers) ? (
          <Popconfirm
            title="Remove these hours?"
            onConfirm={() => remove.mutateAsync(entry.id).catch(ignoreShownError)}
          >
            <Button type="text" aria-label="Remove hours" icon={<DeleteOutlined />} />
          </Popconfirm>
        ) : null,
    },
  ]

  return (
    <Flex vertical gap={12}>
      <Table<LaborEntry>
        rowKey="id"
        size="small"
        pagination={false}
        columns={columns}
        dataSource={order.labor}
        locale={{
          emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="No hours yet" />,
        }}
      />
      {order.labor.length > 0 && (
        <Typography.Text strong>Total: {order.execution.laborHours.toFixed(2)} h</Typography.Text>
      )}
      {(add.error || remove.error) && (
        <Alert type="error" showIcon title={add.error ?? remove.error} />
      )}
      {mayLog && (
        <Form<LaborForm>
          form={form}
          layout="inline"
          initialValues={{ workDate: dayjs() }}
          onFinish={(values) => add.mutate(values)}
          style={{ rowGap: 8 }}
        >
          {can.logForOthers && (
            <Form.Item
              name="technicianId"
              style={{ minWidth: 200 }}
              rules={[{ required: !can.logOwnHours, message: 'Choose whose hours these are.' }]}
            >
              <Select
                aria-label="Technician"
                allowClear
                placeholder={can.logOwnHours ? 'My own hours' : 'Choose a technician'}
                options={people.map((person) => ({ value: person.id, label: personName(person) }))}
              />
            </Form.Item>
          )}
          <Form.Item name="workDate" rules={[{ required: true, message: 'Choose the day.' }]}>
            <DatePicker
              aria-label="Day worked"
              format={DATE}
              disabledDate={(day) => day.isAfter(dayjs(), 'day')}
            />
          </Form.Item>
          <Form.Item name="hours" rules={[{ required: true, message: 'Enter the hours.' }]}>
            <InputNumber
              aria-label="Hours"
              min={0.25}
              max={24}
              step={0.25}
              precision={2}
              suffix="h"
            />
          </Form.Item>
          <Form.Item name="notes" rules={[{ max: 1000 }]} style={{ flex: 1, minWidth: 160 }}>
            <Input aria-label="Labor note" placeholder="What was done (optional)" />
          </Form.Item>
          <Button htmlType="submit" icon={<PlusOutlined />} loading={add.isPending}>
            Add hours
          </Button>
        </Form>
      )}
    </Flex>
  )
}

/** Progress notes (US-05.2), newest first; written by people on the order or a manager. */
export function NotesPanel({ order }: { order: WorkOrder }) {
  const can = useWorkOrderAbilities(order)
  const [form] = Form.useForm<{ text: string }>()
  const add = useWorkOrderChange(
    ({ text }: { text: string }) => workOrdersApi.addNote(order.id, text.trim()),
    {
      onDone: () => form.resetFields(),
    },
  )
  const closed = order.status === 'CLOSED' || order.status === 'CANCELLED'

  return (
    <Flex vertical gap={12}>
      {can.writeNotes && !closed && (
        <Form form={form} onFinish={(values) => add.mutate(values)}>
          <Form.Item
            name="text"
            rules={[{ required: true, whitespace: true, message: 'Write a note.' }, { max: 2000 }]}
            style={{ marginBottom: 8 }}
          >
            <Input.TextArea
              aria-label="Progress note"
              autoSize={{ minRows: 2, maxRows: 6 }}
              placeholder="What has been found or done so far"
            />
          </Form.Item>
          <Button htmlType="submit" loading={add.isPending}>
            Add note
          </Button>
        </Form>
      )}
      {add.error && <Alert type="error" showIcon title={add.error} />}
      {order.notes.length === 0 ? (
        <Typography.Text type="secondary">No progress notes.</Typography.Text>
      ) : (
        [...order.notes].reverse().map((note) => (
          <Flex key={note.id} vertical gap={2}>
            <Typography.Paragraph style={{ whiteSpace: 'pre-wrap', margin: 0 }}>
              {note.text}
            </Typography.Paragraph>
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              {personName(note.author)} · {formatDateTime(note.at)}
            </Typography.Text>
          </Flex>
        ))
      )}
    </Flex>
  )
}
