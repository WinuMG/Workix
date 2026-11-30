import {
  ArrowDownOutlined,
  ArrowLeftOutlined,
  ArrowUpOutlined,
  CheckSquareOutlined,
  DeleteOutlined,
  FileTextOutlined,
  PlusOutlined,
  TeamOutlined,
  ToolOutlined,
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
import { MAX_HELPERS } from './AssignTechniciansModal'
import { EquipmentSelect } from './EquipmentSelect'
import { technicianOptions, useTechnicians } from './useTechnicians'
import {
  PLANNABLE,
  PRIORITIES,
  PRIORITY,
  TYPE,
  workOrdersApi,
  type WorkOrder,
  type WorkOrderPlanRequest,
  type WorkOrderPriority,
  type WorkOrderType,
} from './workOrdersApi'

interface WorkOrderForm {
  equipmentId?: string
  type: WorkOrderType
  title: string
  description?: string
  maintenanceInstructions?: string
  priority: WorkOrderPriority
  dueDate?: Dayjs | null
  estimatedMinutes?: number | null
  tasks: { description?: string }[]
  leadTechnicianId?: string
  helperIds?: string[]
}

/** Errors about one field are shown next to that field; this says which field each code belongs to. */
const FIELD_OF_ERROR: Record<string, keyof WorkOrderForm> = {
  UNKNOWN_EQUIPMENT: 'equipmentId',
  EQUIPMENT_RETIRED: 'equipmentId',
  UNKNOWN_TECHNICIAN: 'leadTechnicianId',
  TECHNICIAN_INACTIVE: 'leadTechnicianId',
  NOT_A_TECHNICIAN: 'leadTechnicianId',
  LEAD_ALSO_HELPER: 'helperIds',
}

const DATE = 'YYYY-MM-DD'
const MAX_TASKS = 50

function toForm(order: WorkOrder): WorkOrderForm {
  return {
    equipmentId: order.equipment?.id,
    type: order.type,
    title: order.title,
    description: order.description ?? undefined,
    maintenanceInstructions: order.maintenanceInstructions ?? undefined,
    priority: order.priority,
    dueDate: order.dueDate ? dayjs(order.dueDate, DATE) : null,
    estimatedMinutes: order.execution.estimatedMinutes,
    tasks: order.tasks.map((task) => ({ description: task.description })),
  }
}

function toPlan(values: WorkOrderForm): WorkOrderPlanRequest {
  const text = (value?: string) => value?.trim() || null
  return {
    title: values.title.trim(),
    description: text(values.description),
    maintenanceInstructions: text(values.maintenanceInstructions),
    priority: values.priority,
    dueDate: values.dueDate ? values.dueDate.format(DATE) : null,
    estimatedMinutes: values.estimatedMinutes ?? null,
    tasks: (values.tasks ?? [])
      .map((task) => task.description?.trim() ?? '')
      .filter((description) => description !== ''),
  }
}

/**
 * Create a work order, or change the plan of one that has not started (US-05.1, sub-tasks 05.1.4 and 05.1.6): the
 * equipment, what to do and how (maintenance instructions), priority, due date and the task checklist. A new order
 * can be assigned straight away.
 */
export function WorkOrderFormPage() {
  const { id } = useParams()
  const existing = useQuery({
    queryKey: ['work-orders', id],
    queryFn: () => workOrdersApi.get(id!),
    enabled: id !== undefined,
    meta: { silent: true },
    retry: false,
  })

  if (existing.isError) {
    return (
      <Result
        status="404"
        title="Work order not found"
        subTitle="It does not exist, or it belongs to another organization."
        extra={<Link to="/work-orders">Back to the work orders</Link>}
      />
    )
  }
  if (id !== undefined && !existing.data) {
    return <Skeleton active />
  }
  return <WorkOrderFormContent key={existing.data?.version ?? 'new'} existing={existing.data} />
}

function WorkOrderFormContent({ existing }: { existing?: WorkOrder }) {
  const [form] = Form.useForm<WorkOrderForm>()
  const [error, setError] = useState<string | null>(null)
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  const technicians = useTechnicians(existing === undefined)
  const priority = Form.useWatch('priority', form)
  const type = Form.useWatch('type', form)
  const lead = Form.useWatch('leadTechnicianId', form)
  const locked = existing !== undefined && !PLANNABLE.includes(existing.status)

  const save = useMutation({
    mutationFn: (values: WorkOrderForm) =>
      existing
        ? workOrdersApi.update(existing.id, { ...toPlan(values), version: existing.version })
        : workOrdersApi.create({
            ...toPlan(values),
            equipmentId: values.equipmentId!,
            type: values.type,
            assignment: values.leadTechnicianId
              ? { leadTechnicianId: values.leadTechnicianId, helperIds: values.helperIds ?? [] }
              : null,
          }),
    meta: { silent: true },
    onSuccess: async (saved) => {
      queryClient.setQueryData(['work-orders', saved.id], saved)
      await queryClient.invalidateQueries({ queryKey: ['work-orders'] })
      void message.success(`${saved.numberLabel} ${saved.title} was saved.`)
      navigate(`/work-orders/${saved.id}`)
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
          'Someone else changed this work order in the meantime. Reload the page and make your change again.',
        )
      } else {
        setError(applyFieldErrors(form, e))
      }
    },
  })

  const backTo = existing ? `/work-orders/${existing.id}` : '/work-orders'
  const helperChoices = technicianOptions(technicians.data ?? []).filter(
    (option) => option.value !== lead,
  )

  return (
    <Flex vertical gap={16}>
      <div>
        <Link to={backTo}>
          <ArrowLeftOutlined /> {existing ? existing.numberLabel : 'Work orders'}
        </Link>
      </div>
      <PageHeader
        icon={<ToolOutlined />}
        title={existing ? `Edit ${existing.numberLabel}` : 'New work order'}
        description={
          existing
            ? 'The plan can change until the work starts. If someone else saved first, you are asked to reload.'
            : 'Say what needs doing and how. Assign a technician now, or leave the order open and assign it later.'
        }
      />
      {locked && (
        <Alert
          type="info"
          showIcon
          title="The work has started, so the plan can no longer be changed."
        />
      )}
      <Card>
        <Form<WorkOrderForm>
          form={form}
          layout="vertical"
          requiredMark="optional"
          initialValues={
            existing ? toForm(existing) : { type: 'CORRECTIVE', priority: 'MEDIUM', tasks: [] }
          }
          onFinish={(values) => save.mutate(values)}
          disabled={locked}
          style={{ maxWidth: 960 }}
        >
          {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}

          <FormSection
            icon={<ToolOutlined />}
            title="The job"
            extra="Which machine, what is wrong or due, and how urgent it is."
          >
            <Row gutter={16}>
              <Col xs={24} md={12}>
                {existing ? (
                  <Form.Item label="Equipment">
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
                  >
                    <EquipmentSelect />
                  </Form.Item>
                )}
              </Col>
              <Col xs={24} md={12}>
                {existing ? (
                  <Form.Item label="Type">
                    <Typography.Text>{TYPE[existing.type].label}</Typography.Text>
                  </Form.Item>
                ) : (
                  <Form.Item
                    label="Type"
                    name="type"
                    rules={[{ required: true }]}
                    extra={type ? TYPE[type].hint : undefined}
                  >
                    <Radio.Group
                      optionType="button"
                      buttonStyle="solid"
                      options={(['CORRECTIVE', 'PREVENTIVE'] as const).map((value) => ({
                        value,
                        label: TYPE[value].label,
                      }))}
                    />
                  </Form.Item>
                )}
              </Col>
              <Col xs={24}>
                <Form.Item
                  label="Title"
                  name="title"
                  rules={[
                    { required: true, whitespace: true, message: 'Enter a title.' },
                    { max: 200 },
                  ]}
                >
                  <Input placeholder="Replace the main bearing" />
                </Form.Item>
              </Col>
              <Col xs={24} md={14}>
                <Form.Item
                  label="Priority"
                  name="priority"
                  rules={[{ required: true, message: 'Choose a priority.' }]}
                  extra={
                    priority
                      ? `${PRIORITY[priority].hint}. The priority engine refines it into a score.`
                      : undefined
                  }
                >
                  <Radio.Group
                    optionType="button"
                    buttonStyle="solid"
                    options={[...PRIORITIES].reverse().map((value) => ({
                      value,
                      label: PRIORITY[value].label,
                    }))}
                  />
                </Form.Item>
              </Col>
              <Col xs={12} md={5}>
                <Form.Item label="Due date" name="dueDate">
                  <DatePicker style={{ width: '100%' }} format={DATE} />
                </Form.Item>
              </Col>
              <Col xs={12} md={5}>
                <Form.Item label="Estimated time" name="estimatedMinutes">
                  <InputNumber
                    min={1}
                    max={100000}
                    precision={0}
                    suffix="min"
                    style={{ width: '100%' }}
                  />
                </Form.Item>
              </Col>
              <Col xs={24}>
                <Form.Item
                  label="Description"
                  name="description"
                  rules={[{ max: 2000 }]}
                  extra="What is wrong, or what is due."
                >
                  <Input.TextArea autoSize={{ minRows: 2, maxRows: 6 }} />
                </Form.Item>
              </Col>
            </Row>
          </FormSection>

          <FormSection
            icon={<FileTextOutlined />}
            title="Maintenance instructions"
            extra="How to do the work safely: isolation and lock-out steps, tools, parts and manual references."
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
            title="Task checklist"
            extra="The steps the technician ticks off while working, in order."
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
                        disabled={locked || index === 0}
                        onClick={() => move(index, index - 1)}
                      />
                      <Button
                        aria-label={`Move task ${index + 1} down`}
                        icon={<ArrowDownOutlined />}
                        disabled={locked || index === fields.length - 1}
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
                      disabled={locked || fields.length >= MAX_TASKS}
                      onClick={() => add({ description: '' })}
                    >
                      Add task
                    </Button>
                  </div>
                </Flex>
              )}
            </Form.List>
          </FormSection>

          {!existing && (
            <FormSection
              icon={<TeamOutlined />}
              title="Assign now"
              extra="Optional. One lead technician owns the work; helpers support them. They are notified."
            >
              <Row gutter={16}>
                <Col xs={24} md={12}>
                  <Form.Item label="Lead technician" name="leadTechnicianId">
                    <Select
                      allowClear
                      showSearch={{ optionFilterProp: 'label' }}
                      placeholder="Leave open for now"
                      loading={technicians.isLoading}
                      options={technicianOptions(technicians.data ?? [])}
                      onChange={(value?: string) => {
                        const helpers: string[] = form.getFieldValue('helperIds') ?? []
                        form.setFieldValue(
                          'helperIds',
                          value ? helpers.filter((helper) => helper !== value) : [],
                        )
                      }}
                    />
                  </Form.Item>
                </Col>
                <Col xs={24} md={12}>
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
                    extra={lead ? undefined : 'Choose a lead technician first.'}
                  >
                    <Select
                      mode="multiple"
                      showSearch={{ optionFilterProp: 'label' }}
                      placeholder="No helpers"
                      disabled={!lead}
                      options={helperChoices}
                    />
                  </Form.Item>
                </Col>
              </Row>
            </FormSection>
          )}

          <SaveBar>
            <Button type="primary" htmlType="submit" loading={save.isPending}>
              {existing ? 'Save changes' : 'Create work order'}
            </Button>
            <Button disabled={false} onClick={() => navigate(backTo)}>
              Cancel
            </Button>
          </SaveBar>
        </Form>
      </Card>
    </Flex>
  )
}
