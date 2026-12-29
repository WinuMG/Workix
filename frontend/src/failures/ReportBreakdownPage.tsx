import {
  AlertOutlined,
  ArrowLeftOutlined,
  ArrowRightOutlined,
  SendOutlined,
} from '../admin/ui/icons'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  Button,
  Card,
  DatePicker,
  Flex,
  Form,
  Input,
  Radio,
  Result,
  Steps,
  Typography,
} from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import { useState } from 'react'
import { toApiError } from '../api/errors'
import { applyFieldErrors } from '../api/formErrors'
import { ButtonLink } from '../admin/ui/ButtonLink'
import { PageHeader } from '../admin/ui/PageHeader'
import { Permission } from '../auth/permissions'
import { usePermission } from '../auth/useAuth'
import { equipmentApi } from '../equipment/equipmentApi'
import { PriorityBadge } from '../workorders/badges'
import { EquipmentSelect } from '../workorders/EquipmentSelect'
import {
  CATEGORIES,
  failuresApi,
  SCALES,
  type FailureCategory,
  type FailureReport,
  type Rating,
} from './failuresApi'

interface BreakdownForm {
  equipmentId: string
  /** Optional: the part that failed, if the machine has components (US-04.4). */
  componentId?: string
  equipmentStopped: boolean
  category: FailureCategory
  symptoms: string
  failedAt: Dayjs
  severity: Rating
  productionImpact: Rating
  safetyRisk: Rating
}

/** The fields each screen asks for; "Next" checks only those. */
const STEPS: { title: string; fields: (keyof BreakdownForm)[] }[] = [
  { title: 'Machine', fields: ['equipmentId', 'componentId', 'equipmentStopped'] },
  { title: 'What happened', fields: ['category', 'symptoms', 'failedAt'] },
  { title: 'How bad', fields: ['severity', 'productionImpact', 'safetyRisk'] },
]

const RATINGS: { name: 'severity' | 'productionImpact' | 'safetyRisk'; label: string }[] = [
  { name: 'severity', label: 'How badly is it damaged?' },
  { name: 'productionImpact', label: 'How much production is affected?' },
  { name: 'safetyRisk', label: 'Is anyone at risk?' },
]

/** Errors about one field are shown next to it; this says which field (and screen) each code belongs to. */
const FIELD_OF_ERROR: Record<string, keyof BreakdownForm> = {
  UNKNOWN_EQUIPMENT: 'equipmentId',
  EQUIPMENT_RETIRED: 'equipmentId',
  UNKNOWN_COMPONENT: 'componentId',
  COMPONENT_INACTIVE: 'componentId',
  FAILURE_TIME_IN_FUTURE: 'failedAt',
}

/** Large touch targets: the form is used on a tablet next to the machine. */
const BIG_OPTION = { minHeight: 56, display: 'flex', alignItems: 'center', fontSize: 16 }

/**
 * Reporting a breakdown in three screens (US-06.1, sub-task 06.1.3): which machine and whether it stopped, what
 * happened, how bad it is. Saving creates the repair work order with its priority calculated.
 */
export function ReportBreakdownPage() {
  const [form] = Form.useForm<BreakdownForm>()
  const [step, setStep] = useState(0)
  const [error, setError] = useState<string | null>(null)
  const [reported, setReported] = useState<FailureReport | null>(null)
  const queryClient = useQueryClient()
  const canSeeWorkOrders = usePermission(Permission.WORK_ORDER_READ)
  const equipmentId = Form.useWatch('equipmentId', form)
  /** Only active components can be named; deactivated ones stay in history only. */
  const components = useQuery({
    queryKey: ['equipment-components', equipmentId, 'active'],
    queryFn: () => equipmentApi.components(equipmentId!, true),
    enabled: Boolean(equipmentId),
  })

  const report = useMutation({
    mutationFn: (values: BreakdownForm) =>
      failuresApi.report({
        equipmentId: values.equipmentId,
        componentId: values.componentId ?? null,
        failedAt: values.failedAt.toISOString(),
        symptoms: values.symptoms.trim(),
        equipmentStopped: values.equipmentStopped,
        category: values.category,
        severity: values.severity,
        productionImpact: values.productionImpact,
        safetyRisk: values.safetyRisk,
      }),
    meta: { silent: true },
    onSuccess: async (saved) => {
      await queryClient.invalidateQueries({ queryKey: ['work-orders'] })
      setReported(saved)
    },
    onError: (e) => {
      const apiError = toApiError(e)
      const field = FIELD_OF_ERROR[apiError.code]
      if (field) {
        setStep(STEPS.findIndex((item) => item.fields.includes(field)))
        form.setFields([{ name: field, errors: [apiError.message] }])
        setError(null)
      } else {
        setError(applyFieldErrors(form, e))
      }
    },
  })

  if (reported) {
    return (
      <Card>
        <Result
          status="success"
          title={`Breakdown ${reported.numberLabel} reported`}
          subTitle={
            reported.workOrder ? (
              <Flex vertical gap={8} align="center">
                <span>Repair work order {reported.workOrder.numberLabel} was created.</span>
                <PriorityBadge
                  priority={reported.workOrder.priority}
                  score={reported.workOrder.priorityScore}
                />
              </Flex>
            ) : undefined
          }
          extra={[
            canSeeWorkOrders && reported.workOrder ? (
              <ButtonLink
                key="order"
                to={`/work-orders/${reported.workOrder.id}`}
                type="primary"
                size="large"
              >
                Open the work order
              </ButtonLink>
            ) : null,
            <Button
              key="again"
              size="large"
              onClick={() => {
                form.resetFields()
                setStep(0)
                setReported(null)
              }}
            >
              Report another breakdown
            </Button>,
          ]}
        />
      </Card>
    )
  }

  const next = async () => {
    try {
      await form.validateFields(STEPS[step].fields)
      setStep(step + 1)
    } catch {
      // The form shows what is missing.
    }
  }

  return (
    <Flex vertical gap={16} style={{ maxWidth: 820 }}>
      <PageHeader
        icon={<AlertOutlined />}
        title="Report a breakdown"
        description="Three quick screens. A repair work order is created as soon as you send it."
      />
      <Card>
        <Steps
          current={step}
          items={STEPS.map((item) => ({ title: item.title }))}
          style={{ marginBottom: 24 }}
          responsive={false}
          size="small"
        />
        {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}
        <Form<BreakdownForm>
          form={form}
          layout="vertical"
          requiredMark={false}
          initialValues={{ failedAt: dayjs() }}
          onFinish={(values) => report.mutate(values)}
        >
          {/* Every screen stays mounted so its values are kept; only the current one is shown. */}
          <div hidden={step !== 0}>
            <Form.Item
              label="Which machine?"
              name="equipmentId"
              rules={[{ required: true, message: 'Choose the machine that broke down.' }]}
            >
              <EquipmentSelect
                style={{ width: '100%' }}
                placeholder="Search by name or asset code"
                onChange={() => form.setFieldValue('componentId', undefined)}
              />
            </Form.Item>
            {equipmentId && (components.data?.length ?? 0) > 0 && (
              <Form.Item
                label="Which part failed? (optional)"
                name="componentId"
                extra="Leave empty if you are not sure."
              >
                <Radio.Group
                  aria-label="Which part failed?"
                  style={{
                    display: 'grid',
                    gridTemplateColumns: 'repeat(auto-fill, minmax(170px, 1fr))',
                    gap: 8,
                  }}
                >
                  {components.data?.map((component) => (
                    <Radio.Button
                      key={component.id}
                      value={component.id}
                      style={{ ...BIG_OPTION, justifyContent: 'center', textAlign: 'center' }}
                      onClick={() => {
                        // Tapping the chosen part again clears it, as "leave empty" allows.
                        if (form.getFieldValue('componentId') === component.id) {
                          form.setFieldValue('componentId', undefined)
                        }
                      }}
                    >
                      {component.name}
                    </Radio.Button>
                  ))}
                </Radio.Group>
              </Form.Item>
            )}
            <Form.Item
              label="Has it stopped?"
              name="equipmentStopped"
              rules={[{ required: true, message: 'Say whether the machine stopped.' }]}
            >
              <Radio.Group aria-label="Has it stopped?" style={{ display: 'flex', gap: 12 }}>
                <Radio.Button
                  value={true}
                  style={{ ...BIG_OPTION, flex: 1, justifyContent: 'center' }}
                >
                  Yes, it stopped
                </Radio.Button>
                <Radio.Button
                  value={false}
                  style={{ ...BIG_OPTION, flex: 1, justifyContent: 'center' }}
                >
                  No, still running
                </Radio.Button>
              </Radio.Group>
            </Form.Item>
          </div>

          <div hidden={step !== 1}>
            <Form.Item
              label="What kind of problem?"
              name="category"
              rules={[{ required: true, message: 'Choose the kind of problem.' }]}
            >
              <Radio.Group
                aria-label="What kind of problem?"
                style={{
                  display: 'grid',
                  gridTemplateColumns: 'repeat(auto-fill, minmax(170px, 1fr))',
                  gap: 8,
                }}
              >
                {CATEGORIES.map((category) => (
                  <Radio.Button
                    key={category.value}
                    value={category.value}
                    style={{ height: 'auto', padding: 10 }}
                  >
                    <Flex vertical>
                      <Typography.Text strong>{category.label}</Typography.Text>
                      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                        {category.hint}
                      </Typography.Text>
                    </Flex>
                  </Radio.Button>
                ))}
              </Radio.Group>
            </Form.Item>
            <Form.Item
              label="What do you see, hear or smell?"
              name="symptoms"
              rules={[
                { required: true, whitespace: true, message: 'Describe what is wrong.' },
                { max: 2000 },
              ]}
            >
              <Input.TextArea
                autoSize={{ minRows: 3, maxRows: 8 }}
                placeholder="For example: loud knocking from the gearbox, oil on the floor"
              />
            </Form.Item>
            <Form.Item
              label="When did it happen?"
              name="failedAt"
              rules={[{ required: true, message: 'Say when it happened.' }]}
            >
              <DatePicker
                showTime={{ format: 'HH:mm' }}
                format="YYYY-MM-DD HH:mm"
                size="large"
                disabledDate={(day) => day.isAfter(dayjs(), 'day')}
                style={{ width: '100%' }}
              />
            </Form.Item>
          </div>

          <div hidden={step !== 2}>
            {RATINGS.map(({ name, label }) => (
              <Form.Item
                key={name}
                label={label}
                name={name}
                rules={[{ required: true, message: 'Choose one.' }]}
              >
                <Radio.Group
                  aria-label={label}
                  style={{ display: 'flex', flexDirection: 'column', gap: 6 }}
                >
                  {SCALES[name].map((text, index) => (
                    <Radio key={index} value={index + 1} style={{ fontSize: 15, paddingBlock: 4 }}>
                      <Typography.Text strong>{index + 1}</Typography.Text> – {text}
                    </Radio>
                  ))}
                </Radio.Group>
              </Form.Item>
            ))}
          </div>

          <Flex gap={8} justify="space-between">
            <Button
              size="large"
              icon={<ArrowLeftOutlined />}
              disabled={step === 0}
              onClick={() => setStep(step - 1)}
            >
              Back
            </Button>
            {step < STEPS.length - 1 ? (
              <Button type="primary" size="large" onClick={next}>
                Next <ArrowRightOutlined />
              </Button>
            ) : (
              <Button
                type="primary"
                size="large"
                htmlType="submit"
                icon={<SendOutlined />}
                loading={report.isPending}
              >
                Send report
              </Button>
            )}
          </Flex>
        </Form>
      </Card>
    </Flex>
  )
}
