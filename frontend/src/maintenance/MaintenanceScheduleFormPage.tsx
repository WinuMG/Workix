import {
  ArrowDownOutlined,
  ArrowLeftOutlined,
  ArrowUpOutlined,
  CalendarOutlined,
  CheckSquareOutlined,
  DeleteOutlined,
  FileTextOutlined,
  PlusOutlined,
  ScheduleOutlined,
} from '@ant-design/icons'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  App,
  Button,
  Card,
  Col,
  DatePicker,
  Flex,
  Form,
  Input,
  InputNumber,
  Radio,
  Result,
  Row,
  Select,
  Skeleton,
  Switch,
  Typography,
} from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { toApiError } from '../api/errors'
import { applyFieldErrors } from '../api/formErrors'
import { FormSection } from '../admin/ui/FormSection'
import { PageHeader } from '../admin/ui/PageHeader'
import { SaveBar } from '../admin/ui/SaveBar'
import { EquipmentSelect } from '../workorders/EquipmentSelect'
import {
  DATE,
  DUE_BASIS,
  HOURS_HINT,
  INTERVAL_UNIT,
  INTERVAL_UNITS,
  maintenanceApi,
  maxInterval,
  type DueBasis,
  type IntervalUnit,
  type Schedule,
  type SchedulePlanRequest,
} from './maintenanceApi'

interface ScheduleForm {
  equipmentId?: string
  title: string
  maintenanceInstructions?: string
  intervalValue: number
  intervalUnit: IntervalUnit
  dueBasis: DueBasis
  nextDueDate?: Dayjs | null
  nextDueReading?: number | null
  leadTimeDays?: number | null
  gracePeriodDays?: number | null
  needsLineShutdown: boolean
  tasks: { description?: string }[]
}

/** Errors about one field are shown next to that field; this says which field each code belongs to. */
const FIELD_OF_ERROR: Record<string, keyof ScheduleForm> = {
  UNKNOWN_EQUIPMENT: 'equipmentId',
  EQUIPMENT_RETIRED: 'equipmentId',
  EQUIPMENT_HAS_NO_METER: 'equipmentId',
  INTERVAL_TOO_LONG: 'intervalValue',
}

const MAX_TASKS = 50

function toForm(schedule: Schedule): ScheduleForm {
  return {
    equipmentId: schedule.equipment?.id,
    title: schedule.title,
    maintenanceInstructions: schedule.maintenanceInstructions ?? undefined,
    intervalValue: schedule.intervalValue,
    intervalUnit: schedule.intervalUnit,
    dueBasis: schedule.dueBasis,
    nextDueDate: dayjs(schedule.nextDueDate, DATE),
    nextDueReading: schedule.nextDueReading,
    leadTimeDays: schedule.leadTimeDays,
    gracePeriodDays: schedule.gracePeriodDays,
    needsLineShutdown: schedule.needsLineShutdown,
    tasks: schedule.tasks.map((task) => ({ description: task.description })),
  }
}

function toPlan(values: ScheduleForm): SchedulePlanRequest {
  const byHours = values.intervalUnit === 'HOURS'
  return {
    title: values.title.trim(),
    maintenanceInstructions: values.maintenanceInstructions?.trim() || null,
    intervalValue: values.intervalValue,
    intervalUnit: values.intervalUnit,
    // Operating hours are always counted from the last completion.
    dueBasis: byHours ? 'FLOATING' : values.dueBasis,
    nextDueDate: byHours ? null : values.nextDueDate!.format(DATE),
    nextDueReading: byHours ? (values.nextDueReading ?? null) : null,
    leadTimeDays: values.leadTimeDays ?? null,
    gracePeriodDays: values.gracePeriodDays ?? null,
    needsLineShutdown: values.needsLineShutdown,
    tasks: (values.tasks ?? [])
      .map((task) => task.description?.trim() ?? '')
      .filter((description) => description !== ''),
  }
}

/**
 * Create a preventive maintenance schedule, or change one (US-08.1, sub-task 08.1.2): the equipment, the
 * interval, how the next due date is worked out, the lead time and grace period, and the checklist every work
 * order of the schedule starts with.
 */
export function MaintenanceScheduleFormPage() {
  const { id } = useParams()
  const existing = useQuery({
    queryKey: ['maintenance-schedules', id],
    queryFn: () => maintenanceApi.get(id!),
    enabled: id !== undefined,
    meta: { silent: true },
    retry: false,
  })

  if (existing.isError) {
    return (
      <Result
        status="404"
        title="Schedule not found"
        subTitle="It does not exist, or it belongs to another organization."
        extra={<Link to="/maintenance-plans">Back to the maintenance plans</Link>}
      />
    )
  }
  if (id !== undefined && !existing.data) {
    return <Skeleton active />
  }
  return <ScheduleFormContent key={existing.data?.version ?? 'new'} existing={existing.data} />
}

function ScheduleFormContent({ existing }: { existing?: Schedule }) {
  const [form] = Form.useForm<ScheduleForm>()
  const [error, setError] = useState<string | null>(null)
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  const dueBasis = Form.useWatch('dueBasis', form)
  const intervalValue = Form.useWatch('intervalValue', form)
  const intervalUnit = Form.useWatch('intervalUnit', form)
  const byHours = intervalUnit === 'HOURS'

  const save = useMutation({
    mutationFn: (values: ScheduleForm) =>
      existing
        ? maintenanceApi.update(existing.id, { ...toPlan(values), version: existing.version })
        : maintenanceApi.create({ ...toPlan(values), equipmentId: values.equipmentId! }),
    meta: { silent: true },
    onSuccess: async (saved) => {
      queryClient.setQueryData(['maintenance-schedules', saved.id], saved)
      await queryClient.invalidateQueries({ queryKey: ['maintenance-schedules'] })
      void message.success(`${saved.title} was saved.`)
      navigate(`/maintenance-plans/${saved.id}`)
    },
    onError: (e) => {
      const apiError = toApiError(e)
      const field = FIELD_OF_ERROR[apiError.code]
      if (field) {
        form.setFields([{ name: field, errors: [apiError.message] }])
        form.scrollToField(field)
        setError(null)
      } else if (apiError.code === 'STALE_VERSION') {
        setError(
          'Someone else changed this schedule in the meantime. Reload the page and make your change again.',
        )
      } else {
        setError(applyFieldErrors(form, e))
      }
    },
  })

  const backTo = existing ? `/maintenance-plans/${existing.id}` : '/maintenance-plans'
  const unit = (value: IntervalUnit) =>
    intervalValue === 1 ? INTERVAL_UNIT[value].one : INTERVAL_UNIT[value].many

  return (
    <Flex vertical gap={16}>
      <div>
        <Link to={backTo}>
          <ArrowLeftOutlined /> {existing ? existing.title : 'Maintenance plans'}
        </Link>
      </div>
      <PageHeader
        icon={<CalendarOutlined />}
        title={existing ? `Edit ${existing.title}` : 'New maintenance schedule'}
        description={
          existing
            ? 'Changes apply to the next work order; one that already exists keeps its plan.'
            : 'A recurring job on one machine. Its work order is created with the checklist a few days before it is due.'
        }
      />
      <Card>
        <Form<ScheduleForm>
          form={form}
          layout="vertical"
          requiredMark="optional"
          initialValues={
            existing
              ? toForm(existing)
              : {
                  intervalValue: 1,
                  intervalUnit: 'MONTHS',
                  dueBasis: 'FLOATING',
                  needsLineShutdown: false,
                  tasks: [],
                }
          }
          onFinish={(values) => save.mutate(values)}
          style={{ maxWidth: 960 }}
        >
          {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}

          <FormSection
            icon={<ScheduleOutlined />}
            title="The schedule"
            extra="Which machine, what is done, and how often."
          >
            <Row gutter={16}>
              <Col xs={24} md={12}>
                {existing ? (
                  <Form.Item label="Equipment" extra="The equipment of a schedule cannot change.">
                    <Typography.Text>
                      {existing.equipment
                        ? `${existing.equipment.assetCode} · ${existing.equipment.name}`
                        : '–'}
                    </Typography.Text>
                  </Form.Item>
                ) : (
                  <Form.Item
                    label="Equipment"
                    name="equipmentId"
                    rules={[{ required: true, message: 'Choose the equipment.' }]}
                    extra="Retired equipment cannot be scheduled."
                  >
                    <EquipmentSelect />
                  </Form.Item>
                )}
              </Col>
              <Col xs={24} md={12}>
                <Form.Item
                  label="Title"
                  name="title"
                  rules={[
                    { required: true, whitespace: true, message: 'Enter a title.' },
                    { max: 200 },
                  ]}
                >
                  <Input placeholder="Monthly lubrication" />
                </Form.Item>
              </Col>
              <Col xs={12} md={6}>
                <Form.Item
                  label="Every"
                  name="intervalValue"
                  rules={[{ required: true, message: 'Enter the interval.' }]}
                >
                  <InputNumber
                    min={1}
                    max={maxInterval(intervalUnit ?? 'DAYS')}
                    precision={0}
                    style={{ width: '100%' }}
                  />
                </Form.Item>
              </Col>
              <Col xs={12} md={6}>
                <Form.Item label="Unit" name="intervalUnit" rules={[{ required: true }]}>
                  <Select
                    aria-label="Unit"
                    options={INTERVAL_UNITS.map((value) => ({ value, label: unit(value) }))}
                  />
                </Form.Item>
              </Col>
              {byHours ? (
                <>
                  <Col xs={24} md={12}>
                    <Form.Item
                      label="Next due at meter reading"
                      name="nextDueReading"
                      extra={
                        existing
                          ? 'Leave empty to count from the last completion.'
                          : 'Leave empty for the current reading plus the interval.'
                      }
                    >
                      <InputNumber min={0} precision={1} suffix="h" style={{ width: '100%' }} />
                    </Form.Item>
                  </Col>
                  <Col xs={24}>
                    <Typography.Paragraph type="secondary">{HOURS_HINT}</Typography.Paragraph>
                  </Col>
                </>
              ) : (
                <>
                  <Col xs={24} md={12}>
                    <Form.Item
                      label="Next due date"
                      name="nextDueDate"
                      rules={[{ required: true, message: 'Choose the next due date.' }]}
                      extra={existing ? undefined : 'The day the first job is due.'}
                    >
                      <DatePicker style={{ width: '100%' }} format={DATE} />
                    </Form.Item>
                  </Col>
                  <Col xs={24}>
                    <Form.Item
                      label="After each job"
                      name="dueBasis"
                      rules={[{ required: true }]}
                      extra={dueBasis ? DUE_BASIS[dueBasis].hint : undefined}
                    >
                      <Radio.Group
                        optionType="button"
                        buttonStyle="solid"
                        options={(['FLOATING', 'FIXED'] as const).map((value) => ({
                          value,
                          label: DUE_BASIS[value].label,
                        }))}
                      />
                    </Form.Item>
                  </Col>
                </>
              )}
              <Col xs={12} md={6}>
                <Form.Item
                  label="Lead time"
                  name="leadTimeDays"
                  extra="Days before the due date the work order is created."
                >
                  <InputNumber
                    min={0}
                    max={365}
                    precision={0}
                    suffix="days"
                    placeholder="Default"
                    style={{ width: '100%' }}
                  />
                </Form.Item>
              </Col>
              <Col xs={12} md={6}>
                <Form.Item
                  label="Grace period"
                  name="gracePeriodDays"
                  extra="Days after the due date before the work counts as overdue."
                >
                  <InputNumber
                    min={0}
                    max={365}
                    precision={0}
                    suffix="days"
                    placeholder="Default"
                    style={{ width: '100%' }}
                  />
                </Form.Item>
              </Col>
              <Col xs={24} md={12}>
                <Form.Item
                  label="Needs a line shutdown"
                  name="needsLineShutdown"
                  valuePropName="checked"
                  extra="The work stops the production line, so its work orders get a higher impact rating."
                >
                  <Switch />
                </Form.Item>
              </Col>
              {!existing && (
                <Col xs={24}>
                  <Typography.Text type="secondary">
                    Leave the lead time or grace period empty to use your organization&apos;s
                    defaults (7 and 0 days unless an administrator changed them).
                  </Typography.Text>
                </Col>
              )}
            </Row>
          </FormSection>

          <FormSection
            icon={<FileTextOutlined />}
            title="Maintenance instructions"
            extra="Copied into every work order: isolation and lock-out steps, tools, parts and manual references."
          >
            <Form.Item label="Instructions" name="maintenanceInstructions" rules={[{ max: 4000 }]}>
              <Input.TextArea
                autoSize={{ minRows: 4, maxRows: 14 }}
                placeholder={'1. Lock out and tag out the main isolator.\n2. …'}
              />
            </Form.Item>
          </FormSection>

          <FormSection
            icon={<CheckSquareOutlined />}
            title="Checklist template"
            extra="The steps every work order of this schedule starts with, in order."
          >
            <Form.List
              name="tasks"
              rules={[
                {
                  validator: async (_, tasks?: unknown[]) => {
                    if ((tasks?.length ?? 0) > MAX_TASKS) {
                      throw new Error(`A checklist has at most ${MAX_TASKS} tasks.`)
                    }
                  },
                },
              ]}
            >
              {(fields, { add, remove, move }, { errors }) => (
                <Flex vertical gap={8} style={{ marginBottom: 16 }}>
                  {fields.map((field, index) => (
                    <Flex key={field.key} gap={8} align="flex-start">
                      <Typography.Text
                        type="secondary"
                        style={{ width: 24, paddingTop: 5, textAlign: 'right' }}
                      >
                        {index + 1}.
                      </Typography.Text>
                      <Form.Item
                        name={[field.name, 'description']}
                        rules={[{ max: 500 }]}
                        style={{ flex: 1, marginBottom: 0 }}
                      >
                        <Input aria-label={`Task ${index + 1}`} placeholder="Describe the step" />
                      </Form.Item>
                      <Button
                        aria-label={`Move task ${index + 1} up`}
                        icon={<ArrowUpOutlined />}
                        disabled={index === 0}
                        onClick={() => move(index, index - 1)}
                      />
                      <Button
                        aria-label={`Move task ${index + 1} down`}
                        icon={<ArrowDownOutlined />}
                        disabled={index === fields.length - 1}
                        onClick={() => move(index, index + 1)}
                      />
                      <Button
                        aria-label={`Remove task ${index + 1}`}
                        icon={<DeleteOutlined />}
                        onClick={() => remove(field.name)}
                      />
                    </Flex>
                  ))}
                  <Form.ErrorList errors={errors} />
                  <div>
                    <Button
                      icon={<PlusOutlined />}
                      disabled={fields.length >= MAX_TASKS}
                      onClick={() => add({ description: '' })}
                    >
                      Add task
                    </Button>
                  </div>
                </Flex>
              )}
            </Form.List>
          </FormSection>

          <SaveBar>
            <Button type="primary" htmlType="submit" loading={save.isPending}>
              {existing ? 'Save changes' : 'Create schedule'}
            </Button>
            <Button onClick={() => navigate(backTo)}>Cancel</Button>
          </SaveBar>
        </Form>
      </Card>
    </Flex>
  )
}
