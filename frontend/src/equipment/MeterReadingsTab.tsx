import { DashboardOutlined, PlusOutlined } from '../admin/ui/icons'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  App,
  Card,
  DatePicker,
  Empty,
  Flex,
  Form,
  Input,
  InputNumber,
  Modal,
  Switch,
  Table,
  Typography,
  type TableColumnsType,
} from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import { useState } from 'react'
import { formatDateTime } from '../admin/format'
import { IconChip } from '../admin/ui/IconChip'
import { StatusPill } from '../admin/ui/StatusPill'
import { toApiError } from '../api/errors'
import { applyFieldErrors } from '../api/formErrors'
import { Permission } from '../auth/permissions'
import { PermissionButton } from '../auth/PermissionButton'
import { equipmentApi, type Equipment, type MeterReading } from './equipmentApi'
import { formatMeter } from './meterFormat'

const PAGE_SIZE = 20
const DATE_TIME = 'YYYY-MM-DD HH:mm'

interface ReadingForm {
  reading: number
  readAt?: Dayjs | null
  meterReplaced?: boolean
  note?: string
}

/** Errors about one field are shown next to that field. */
const FIELD_OF_ERROR: Record<string, keyof ReadingForm> = {
  METER_READING_TOO_LOW: 'reading',
  METER_READING_NOT_AFTER_PREVIOUS: 'readAt',
  METER_READ_IN_FUTURE: 'readAt',
}

/** Hours the machine ran since the reading before; the running hours carry on when a meter is replaced. */
function ranSince(readings: MeterReading[], index: number): number | null {
  const previous = readings[index + 1]
  return previous ? readings[index].runningHours - previous.runningHours : null
}

function readingsKey(equipmentId: string) {
  return ['equipment', equipmentId, 'meter-readings']
}

/**
 * The hour meter of a machine (US-04.3, sub-task 04.3.3): every reading, newest first, with what the machine ran in
 * between.
 */
export function MeterReadingsTab({
  equipment,
  onRecord,
}: {
  equipment: Equipment
  onRecord: () => void
}) {
  const [page, setPage] = useState(0)
  const readings = useQuery({
    queryKey: [...readingsKey(equipment.id), { page }],
    queryFn: () => equipmentApi.meterReadings(equipment.id, { page, size: PAGE_SIZE }),
    placeholderData: keepPreviousData,
    meta: { silent: true },
  })
  const rows = readings.data?.content ?? []

  const columns: TableColumnsType<MeterReading> = [
    { title: 'Read on', key: 'readAt', render: (_, row) => formatDateTime(row.readAt) },
    {
      title: 'Reading',
      key: 'reading',
      align: 'right',
      render: (_, row) => <Typography.Text strong>{formatMeter(row.reading)}</Typography.Text>,
    },
    {
      title: 'Ran since the one before',
      key: 'ran',
      align: 'right',
      render: (_, row, index) => {
        if (row.meterReplaced) {
          return <StatusPill tone="accent" label="New meter" />
        }
        const ran = ranSince(rows, index)
        return ran === null ? '–' : formatMeter(ran)
      },
    },
    { title: 'Recorded by', key: 'by', render: (_, row) => row.recordedBy?.fullName ?? '–' },
    { title: 'Note', key: 'note', render: (_, row) => row.note ?? '–' },
  ]

  return (
    <Card
      title={
        <Flex gap={10} align="center">
          <IconChip icon={<DashboardOutlined />} size={28} />
          Meter readings
        </Flex>
      }
      extra={
        equipment.status !== 'RETIRED' && (
          <PermissionButton
            permission={Permission.METER_READING_RECORD}
            whenDenied="hide"
            type="primary"
            icon={<PlusOutlined />}
            onClick={onRecord}
          >
            Add reading
          </PermissionButton>
        )
      }
    >
      {readings.isError ? (
        <Alert
          type="error"
          showIcon
          title="The meter readings could not be loaded"
          description={toApiError(readings.error).message}
        />
      ) : (
        <Table<MeterReading>
          rowKey="id"
          size="middle"
          columns={columns}
          dataSource={rows}
          loading={readings.isFetching}
          scroll={{ x: 'max-content' }}
          locale={{
            emptyText: <Empty description="No readings yet. The first one starts the history." />,
          }}
          pagination={{
            current: page + 1,
            pageSize: PAGE_SIZE,
            total: readings.data?.totalElements ?? 0,
            hideOnSinglePage: true,
            showSizeChanger: false,
            onChange: (next) => setPage(next - 1),
          }}
        />
      )}
    </Card>
  )
}

/** Enter what the hour meter shows. Without a time it was read now. */
export function RecordReadingModal({
  equipment,
  open,
  onClose,
}: {
  equipment: Equipment
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<ReadingForm>()
  const [error, setError] = useState<string | null>(null)
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  const reading = Form.useWatch('reading', form)
  const readAt = Form.useWatch('readAt', form)
  const meterReplaced = Form.useWatch('meterReplaced', form)
  const newest = useQuery({
    queryKey: [...readingsKey(equipment.id), 'newest'],
    queryFn: () => equipmentApi.meterReadings(equipment.id, { page: 0, size: 1 }),
    enabled: open,
    meta: { silent: true },
  })
  const previous = newest.data?.content[0]

  const save = useMutation({
    mutationFn: (values: ReadingForm) =>
      equipmentApi.recordMeterReading(equipment.id, {
        reading: values.reading,
        readAt: values.readAt?.toISOString() ?? null,
        meterReplaced: values.meterReplaced ?? false,
        note: values.note?.trim() || null,
      }),
    meta: { silent: true },
    onSuccess: async (saved) => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['equipment'] }),
        // Schedules by operating hours follow the readings.
        queryClient.invalidateQueries({ queryKey: ['maintenance-schedules'] }),
      ])
      void message.success(`${equipment.assetCode} is now at ${formatMeter(saved.reading)}.`)
      onClose()
    },
    onError: (e) => {
      const problem = toApiError(e)
      const field = FIELD_OF_ERROR[problem.code]
      if (field) {
        form.setFields([{ name: field, errors: [problem.message] }])
        setError(null)
      } else {
        setError(applyFieldErrors(form, e))
      }
    },
  })

  const more = previous && typeof reading === 'number' ? reading - previous.reading : 0
  const elapsed = previous ? (readAt ?? dayjs()).diff(dayjs(previous.readAt), 'hour', true) : 0
  // A digit too many could only be put right as a "new meter" later, so point it out now.
  const tooFast = !meterReplaced && more > 1 && more > elapsed + 1

  return (
    <Modal
      title={`Meter reading of ${equipment.assetCode} ${equipment.name}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Save reading"
      confirmLoading={save.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => {
        if (visible) {
          setError(null)
          form.resetFields()
        }
      }}
    >
      <Typography.Paragraph type="secondary">
        {previous
          ? `The last reading was ${formatMeter(previous.reading)} on ${formatDateTime(previous.readAt)}.`
          : 'Enter the operating hours the meter shows.'}
      </Typography.Paragraph>
      {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}
      <Form<ReadingForm>
        form={form}
        layout="vertical"
        requiredMark="optional"
        onFinish={(values) => save.mutate(values)}
      >
        <Form.Item
          label="Reading"
          name="reading"
          dependencies={['meterReplaced']}
          rules={[
            { required: true, message: 'Enter the reading.' },
            {
              validator: async (_, value?: number) => {
                if (
                  previous &&
                  typeof value === 'number' &&
                  value < previous.reading &&
                  !form.getFieldValue('meterReplaced')
                ) {
                  throw new Error(
                    `Lower than the last reading (${formatMeter(previous.reading)}). Turn on "New meter" if the meter was replaced.`,
                  )
                }
              },
            },
          ]}
        >
          <InputNumber
            min={0}
            max={99_999_999_999}
            precision={1}
            suffix="h"
            style={{ width: '100%' }}
          />
        </Form.Item>
        {tooFast && (
          <Alert
            type="warning"
            showIcon
            style={{ marginBottom: 16 }}
            title={`That is ${formatMeter(more)} more than last time, but only ${formatMeter(Math.max(elapsed, 0))} have passed. Check the number.`}
          />
        )}
        <Form.Item label="Read on" name="readAt" extra="Leave empty if you read it just now.">
          <DatePicker
            showTime
            format={DATE_TIME}
            placeholder="Now"
            style={{ width: '100%' }}
            disabledDate={(day) => day.isAfter(dayjs(), 'day')}
          />
        </Form.Item>
        {previous && (
          <Form.Item
            label="New meter"
            name="meterReplaced"
            valuePropName="checked"
            extra="The meter was replaced and this is its first reading, so it may be lower."
          >
            <Switch />
          </Form.Item>
        )}
        <Form.Item label="Note" name="note" rules={[{ max: 500 }]}>
          <Input placeholder="End of the night shift" />
        </Form.Item>
      </Form>
    </Modal>
  )
}
