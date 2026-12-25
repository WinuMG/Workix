import { ScissorOutlined, CheckCircleOutlined } from '@ant-design/icons'
import {
  Alert,
  DatePicker,
  Form,
  Input,
  InputNumber,
  Modal,
  Radio,
  Select,
  Typography,
  type FormInstance,
} from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import { formatDateTime } from '../admin/format'
import { Permission } from '../auth/permissions'
import { usePermission } from '../auth/useAuth'
import { EquipmentSelect } from '../workorders/EquipmentSelect'
import {
  downtimeApi,
  formatDuration,
  IMPACT,
  IMPACTS,
  REASONS,
  type DowntimeEvent,
  type DowntimeReason,
  type ProductionImpact,
} from './downtimeApi'
import { useDowntimeChange } from './useDowntimeChange'
import { WorkOrderSelect } from './WorkOrderSelect'

const DATE_TIME = 'YYYY-MM-DD HH:mm'

interface DetailsValues {
  reason: DowntimeReason
  productionImpact: ProductionImpact
  lostProduction?: number | null
  notes?: string
}

function details(values: DetailsValues) {
  return {
    reason: values.reason,
    productionImpact: values.productionImpact,
    lostProduction: values.lostProduction ?? null,
    notes: values.notes?.trim() || null,
  }
}

/** No moment in the future can be picked: downtime is recorded as it happens or afterwards. */
function notInFuture(day: Dayjs) {
  return day.isAfter(dayjs(), 'day')
}

/** Reason, production impact, lost production and notes (US-06.2, 06.2.4). */
function DetailsFields({ form }: { form: FormInstance }) {
  const reason = Form.useWatch('reason', form) as DowntimeReason | undefined
  return (
    <>
      <Form.Item
        name="reason"
        label="Reason"
        rules={[{ required: true, message: 'Choose why the equipment was down.' }]}
      >
        <Select
          options={REASONS.map((option) => ({
            value: option.value,
            label: option.planned ? `${option.label} (planned)` : option.label,
          }))}
        />
      </Form.Item>
      <Form.Item
        name="productionImpact"
        label="Production impact"
        rules={[{ required: true, message: 'Choose what it did to production.' }]}
      >
        <Radio.Group
          optionType="button"
          options={IMPACTS.map((value) => ({ value, label: IMPACT[value].label }))}
        />
      </Form.Item>
      <Form.Item
        name="lostProduction"
        label="Lost production"
        extra="Units of product not made because of it, if known."
      >
        <InputNumber min={0} precision={3} style={{ width: 200 }} />
      </Form.Item>
      <Form.Item
        name="notes"
        label="Notes"
        rules={[
          {
            required: reason === 'OTHER',
            whitespace: true,
            message: 'Say what happened when the reason is Other.',
          },
          { max: 1000 },
        ]}
      >
        <Input.TextArea autoSize={{ minRows: 2, maxRows: 5 }} />
      </Form.Item>
    </>
  )
}

interface FormValues extends DetailsValues {
  equipmentId?: string
  startedAt: Dayjs
  endedAt?: Dayjs | null
  workOrderId?: string | null
}

/**
 * Records downtime by hand, or corrects an event (`event`): its period, reason, production impact and the work
 * order behind it. An event without an end is still going on and sets the equipment to Stopped.
 */
export function DowntimeFormDialog({
  event,
  open,
  onClose,
}: {
  event?: DowntimeEvent
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<FormValues>()
  const canReadWorkOrders = usePermission(Permission.WORK_ORDER_READ)
  const equipmentId = Form.useWatch('equipmentId', form) ?? event?.equipment?.id
  const editing = event !== undefined
  const save = useDowntimeChange(
    (values: FormValues) => {
      const period = {
        startedAt: values.startedAt.toISOString(),
        endedAt: values.endedAt ? values.endedAt.toISOString() : null,
      }
      const workOrderId = canReadWorkOrders
        ? (values.workOrderId ?? null)
        : (event?.workOrder?.id ?? null)
      // Linking a breakdown's work order brings its report along; unlinking the order unlinks both.
      const failureReportId =
        workOrderId === event?.workOrder?.id ? (event?.failureReport?.id ?? null) : null
      return editing
        ? downtimeApi.update(event.id, {
            ...period,
            ...details(values),
            workOrderId,
            failureReportId,
            version: event.version,
          })
        : downtimeApi.record({
            equipmentId: values.equipmentId!,
            ...period,
            ...details(values),
            workOrderId,
            failureReportId: null,
          })
    },
    {
      success: (saved) =>
        editing
          ? 'Downtime corrected.'
          : saved.open
            ? `Downtime recorded; ${saved.equipment?.assetCode ?? 'the equipment'} is now Stopped.`
            : 'Downtime recorded.',
      onDone: onClose,
    },
  )

  const initialValues: Partial<FormValues> = event
    ? {
        startedAt: dayjs(event.startedAt),
        endedAt: event.endedAt ? dayjs(event.endedAt) : null,
        reason: event.reason,
        productionImpact: event.productionImpact,
        lostProduction: event.lostProduction,
        notes: event.notes ?? undefined,
        workOrderId: event.workOrder?.id ?? null,
      }
    : { startedAt: dayjs(), productionImpact: 'STOPPED' }

  return (
    <Modal
      title={editing ? 'Correct downtime' : 'Record downtime'}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={editing ? 'Save' : 'Record'}
      confirmLoading={save.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && save.clearError()}
      width={560}
    >
      {save.error && (
        <Alert type="error" title={save.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form<FormValues>
        form={form}
        layout="vertical"
        preserve={false}
        initialValues={initialValues}
        onFinish={(values) => save.mutate(values)}
      >
        {editing ? (
          <Form.Item label="Equipment">
            <Typography.Text strong>
              {event.equipment ? `${event.equipment.assetCode} · ${event.equipment.name}` : '–'}
            </Typography.Text>
          </Form.Item>
        ) : (
          <Form.Item
            name="equipmentId"
            label="Equipment"
            rules={[{ required: true, message: 'Choose the equipment that was down.' }]}
          >
            <EquipmentSelect />
          </Form.Item>
        )}
        <Form.Item
          name="startedAt"
          label="Down since"
          rules={[{ required: true, message: 'When did it stop?' }]}
        >
          <DatePicker showTime format={DATE_TIME} disabledDate={notInFuture} />
        </Form.Item>
        {(!editing || !event.open) && (
          <Form.Item
            name="endedAt"
            label="Running again at"
            extra={editing ? undefined : 'Leave empty while the equipment is still down.'}
            dependencies={['startedAt']}
            rules={[
              { required: editing, message: 'A closed event needs an end.' },
              ({ getFieldValue }) => ({
                validator: (_, value?: Dayjs | null) =>
                  !value || value.isAfter(getFieldValue('startedAt'))
                    ? Promise.resolve()
                    : Promise.reject(new Error('It must end after it started.')),
              }),
            ]}
          >
            <DatePicker showTime format={DATE_TIME} disabledDate={notInFuture} />
          </Form.Item>
        )}
        <DetailsFields form={form} />
        {canReadWorkOrders && (
          <Form.Item
            name="workOrderId"
            label="Work order"
            extra="The repair behind the downtime. A breakdown's work order brings its report along."
          >
            <WorkOrderSelect
              equipmentId={equipmentId}
              chosenLabel={event?.workOrder?.numberLabel}
            />
          </Form.Item>
        )}
      </Form>
    </Modal>
  )
}

interface CloseValues {
  endedAt: Dayjs
  productionImpact: ProductionImpact
  lostProduction?: number | null
  notes?: string
}

/** The equipment runs again: ends the event and sets the equipment to Running. */
export function CloseDowntimeDialog({
  event,
  open,
  onClose,
}: {
  event: DowntimeEvent
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<CloseValues>()
  const close = useDowntimeChange(
    (values: CloseValues) =>
      downtimeApi.close(event.id, {
        endedAt: values.endedAt.toISOString(),
        productionImpact: values.productionImpact,
        lostProduction: values.lostProduction ?? null,
        notes: values.notes?.trim() || null,
        version: event.version,
      }),
    {
      success: (saved) =>
        `Downtime closed after ${formatDuration(saved.durationMinutes)}; ${
          saved.equipment?.assetCode ?? 'the equipment'
        } is Running again.`,
      onDone: onClose,
    },
  )

  return (
    <Modal
      title={`${event.equipment?.assetCode ?? 'Equipment'} runs again`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Close downtime"
      okButtonProps={{ icon: <CheckCircleOutlined /> }}
      confirmLoading={close.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && close.clearError()}
    >
      <Typography.Paragraph type="secondary">
        Down since {formatDateTime(event.startedAt)}. The equipment will be set to Running.
      </Typography.Paragraph>
      {close.error && (
        <Alert type="error" title={close.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form<CloseValues>
        form={form}
        layout="vertical"
        preserve={false}
        initialValues={{
          endedAt: dayjs(),
          productionImpact: event.productionImpact,
          lostProduction: event.lostProduction,
          notes: event.notes ?? undefined,
        }}
        onFinish={(values) => close.mutate(values)}
      >
        <Form.Item
          name="endedAt"
          label="Running again at"
          rules={[
            { required: true, message: 'When did it run again?' },
            {
              validator: (_, value?: Dayjs) =>
                !value || value.isAfter(dayjs(event.startedAt))
                  ? Promise.resolve()
                  : Promise.reject(new Error('It must end after it started.')),
            },
          ]}
        >
          <DatePicker showTime format={DATE_TIME} disabledDate={notInFuture} />
        </Form.Item>
        <Form.Item name="productionImpact" label="Production impact" rules={[{ required: true }]}>
          <Radio.Group
            optionType="button"
            options={IMPACTS.map((value) => ({ value, label: IMPACT[value].label }))}
          />
        </Form.Item>
        <Form.Item
          name="lostProduction"
          label="Lost production"
          extra="Units of product, if known."
        >
          <InputNumber min={0} precision={3} style={{ width: 200 }} />
        </Form.Item>
        <Form.Item name="notes" label="Notes" rules={[{ max: 1000 }]}>
          <Input.TextArea autoSize={{ minRows: 2, maxRows: 5 }} />
        </Form.Item>
      </Form>
    </Modal>
  )
}

interface SplitValues extends DetailsValues {
  at: Dayjs
}

/**
 * Splits an event in two (US-06.2), for example when a breakdown turned into waiting for parts: the first part keeps
 * its details and ends at the chosen moment, the second starts there with the details given here.
 */
export function SplitDowntimeDialog({
  event,
  open,
  onClose,
}: {
  event: DowntimeEvent
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<SplitValues>()
  const start = dayjs(event.startedAt)
  const end = event.endedAt ? dayjs(event.endedAt) : null
  const split = useDowntimeChange(
    (values: SplitValues) =>
      downtimeApi.split(event.id, {
        at: values.at.toISOString(),
        ...details(values),
        version: event.version,
      }),
    { success: () => 'Downtime split in two.', onDone: onClose },
  )

  return (
    <Modal
      title="Split downtime"
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Split"
      okButtonProps={{ icon: <ScissorOutlined /> }}
      confirmLoading={split.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && split.clearError()}
      width={560}
    >
      <Typography.Paragraph type="secondary">
        From {formatDateTime(event.startedAt)}{' '}
        {end ? `to ${formatDateTime(event.endedAt)}` : '(still down)'}. The first part keeps its
        reason; the second starts at the moment you pick, with no gap and no overlap.
      </Typography.Paragraph>
      {split.error && (
        <Alert type="error" title={split.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form<SplitValues>
        form={form}
        layout="vertical"
        preserve={false}
        initialValues={{ productionImpact: event.productionImpact }}
        onFinish={(values) => split.mutate(values)}
      >
        <Form.Item
          name="at"
          label="Split at"
          rules={[
            { required: true, message: 'Pick the moment the second part starts.' },
            {
              validator: (_, value?: Dayjs) =>
                !value || (value.isAfter(start) && (end === null || value.isBefore(end)))
                  ? Promise.resolve()
                  : Promise.reject(new Error('Pick a moment inside the period.')),
            },
          ]}
        >
          <DatePicker
            showTime
            format={DATE_TIME}
            disabledDate={(day) => day.isBefore(start, 'day') || day.isAfter(end ?? dayjs(), 'day')}
          />
        </Form.Item>
        <Typography.Title level={5} style={{ marginTop: 0 }}>
          The second part
        </Typography.Title>
        <DetailsFields form={form} />
      </Form>
    </Modal>
  )
}
