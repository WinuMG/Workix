import {
  BarChartOutlined,
  BulbOutlined,
  CalendarOutlined,
  DollarOutlined,
  GlobalOutlined,
  ReloadOutlined,
  SettingOutlined,
  ShopOutlined,
  SlidersOutlined,
  ToolOutlined,
} from '@ant-design/icons'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  Button,
  App,
  Card,
  Col,
  Flex,
  Form,
  InputNumber,
  Row,
  Select,
  Skeleton,
  Switch,
  Tabs,
  Typography,
  theme,
} from 'antd'
import { useMemo, useState, type ReactNode } from 'react'
import { applyFieldErrors } from '../../api/formErrors'
import { toApiError } from '../../api/errors'
import { Meter } from '../ui/Meter'
import { IconChip } from '../ui/IconChip'
import { PageHeader } from '../ui/PageHeader'
import { FactoryDetailsFields } from './FactoryDetailsFields'
import {
  organizationApi,
  WEEKDAYS,
  type FactoryDetails,
  type OrganizationProfile,
  type Settings,
  type SettingsResponse,
} from './organizationApi'
import { currencyOptions, timeZoneOptions } from './regionOptions'

const WEIGHTS = [
  { name: 'criticality', label: 'Equipment criticality (C)' },
  { name: 'severity', label: 'Failure severity (S)' },
  { name: 'impact', label: 'Production impact (I)' },
  { name: 'safety', label: 'Safety risk (R)' },
  { name: 'urgency', label: 'Maintenance urgency (U)' },
] as const

/** Ant Design's own message for a stale edit is too technical; this says what to do. */
function saveErrorMessage(error: unknown, fallback: string | null): string | null {
  return toApiError(error).code === 'STALE_VERSION'
    ? 'Someone else changed these values in the meantime. Reload the page and make your change again.'
    : fallback
}

/** One group of settings: an icon and a heading, then the fields, so a long form stays scannable. */
function Section({
  icon,
  title,
  extra,
  children,
}: {
  icon: ReactNode
  title: string
  extra?: string
  children: ReactNode
}) {
  const { token } = theme.useToken()

  return (
    <div
      className="workix-section"
      style={{
        border: `1px solid ${token.colorBorderSecondary}`,
        borderRadius: token.borderRadiusLG,
        padding: '16px 16px 2px',
        marginBottom: 16,
        background: token.colorBgContainer,
      }}
    >
      <Flex gap={12} align="flex-start" style={{ marginBottom: extra ? 4 : 12 }}>
        <IconChip icon={icon} size={32} />
        <Flex vertical gap={2} style={{ minWidth: 0 }}>
          <Typography.Text strong style={{ fontSize: 15 }}>
            {title}
          </Typography.Text>
          {extra && (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              {extra}
            </Typography.Text>
          )}
        </Flex>
      </Flex>
      <div style={{ marginTop: 12 }}>{children}</div>
    </div>
  )
}

/** The bar that holds a form's save button, kept in view while a long form is scrolled. */
function SaveBar({ children }: { children: ReactNode }) {
  const { token } = theme.useToken()

  return (
    <div
      style={{
        position: 'sticky',
        bottom: 0,
        paddingBlock: 12,
        background: token.colorBgContainer,
        borderTop: `1px solid ${token.colorBorderSecondary}`,
      }}
    >
      {children}
    </div>
  )
}

function FactoryDetailsTab({ profile }: { profile: OrganizationProfile }) {
  const [form] = Form.useForm<{ details: FactoryDetails }>()
  const [error, setError] = useState<string | null>(null)
  const queryClient = useQueryClient()
  const { message } = App.useApp()

  const save = useMutation({
    mutationFn: ({ details }: { details: FactoryDetails }) =>
      organizationApi.updateProfile(details, profile.version),
    meta: { silent: true },
    onSuccess: (saved) => {
      queryClient.setQueryData(['organization'], saved)
      setError(null)
      void message.success('Factory details were saved.')
    },
    onError: (e) => setError(saveErrorMessage(e, applyFieldErrors(form, e))),
  })

  return (
    <Form
      form={form}
      layout="vertical"
      requiredMark="optional"
      initialValues={{ details: profile.details }}
      onFinish={(values) => save.mutate(values)}
      style={{ maxWidth: 720 }}
    >
      {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}
      <Section
        icon={<ShopOutlined />}
        title="Factory"
        extra="The name and address that appear on reports and in the top bar."
      >
        <FactoryDetailsFields prefix={['details']} />
      </Section>
      <SaveBar>
        <Button type="primary" htmlType="submit" loading={save.isPending}>
          Save factory details
        </Button>
      </SaveBar>
    </Form>
  )
}

function SettingsTab({ response }: { response: SettingsResponse }) {
  const [form] = Form.useForm<Settings>()
  const [error, setError] = useState<string | null>(null)
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  const timeZones = useMemo(() => timeZoneOptions(), [])
  const currencies = useMemo(() => currencyOptions(), [])
  const currency = Form.useWatch('currency', form) ?? response.settings.currency
  const weights = Form.useWatch('priorityWeights', form)
  const weightTotal =
    Math.round(WEIGHTS.reduce((sum, { name }) => sum + (Number(weights?.[name]) || 0), 0) * 100) /
    100

  const save = useMutation({
    mutationFn: (settings: Settings) => organizationApi.updateSettings(settings, response.version),
    meta: { silent: true },
    onSuccess: (saved) => {
      queryClient.setQueryData(['settings'], saved)
      setError(null)
      void message.success('Settings were saved.')
    },
    onError: (e) => setError(saveErrorMessage(e, applyFieldErrors(form, e, 'settings'))),
  })

  const money = <InputNumber min={0} precision={2} suffix={currency} style={{ width: '100%' }} />

  return (
    <Form<Settings>
      form={form}
      layout="vertical"
      initialValues={response.settings}
      onFinish={(values) => save.mutate(values)}
      style={{ maxWidth: 960 }}
    >
      {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}

      <Section
        icon={<GlobalOutlined />}
        title="Region"
        extra="The time zone and the currency every number in Workix is read in."
      >
        <Row gutter={16}>
          <Col xs={24} md={12}>
            <Form.Item
              label="Time zone"
              name="timeZone"
              extra="Reports and the nightly preventive maintenance job use this time zone."
              rules={[{ required: true, message: 'Choose a time zone.' }]}
            >
              <Select options={timeZones} showSearch={{ optionFilterProp: 'label' }} />
            </Form.Item>
          </Col>
          <Col xs={24} md={12}>
            <Form.Item
              label="Currency"
              name="currency"
              extra="Every cost in Workix is in this currency."
              rules={[{ required: true, message: 'Choose a currency.' }]}
            >
              <Select options={currencies} showSearch={{ optionFilterProp: 'label' }} />
            </Form.Item>
          </Col>
        </Row>
      </Section>

      <Section
        icon={<CalendarOutlined />}
        title="Working calendar"
        extra="Hours the equipment is meant to run on each day. Availability and MTBF are calculated from this."
      >
        <Row gutter={16}>
          {WEEKDAYS.map((day) => (
            <Col xs={12} sm={8} md={6} lg={3} key={day}>
              <Form.Item
                label={day.charAt(0).toUpperCase() + day.slice(1)}
                name={['workingHours', day]}
                rules={[{ required: true, message: 'Required' }]}
              >
                <InputNumber min={0} max={24} precision={2} suffix="h" style={{ width: '100%' }} />
              </Form.Item>
            </Col>
          ))}
        </Row>
      </Section>

      <Section
        icon={<SlidersOutlined />}
        title="Priority weights"
        extra="How much each factor counts in a work order's priority score. They must add up to exactly 1.00. Changing them starts a new version of the priority calculation."
      >
        <Row gutter={16}>
          {WEIGHTS.map(({ name, label }) => (
            <Col xs={24} sm={12} md={8} key={name}>
              <Form.Item
                label={label}
                name={['priorityWeights', name]}
                rules={[{ required: true, message: 'Required' }]}
              >
                <InputNumber min={0} max={1} step={0.05} precision={2} style={{ width: '100%' }} />
              </Form.Item>
            </Col>
          ))}
        </Row>
        <Flex align="center" gap={12} wrap style={{ marginBottom: 14 }}>
          <Meter
            value={weightTotal}
            max={1}
            tone={weightTotal === 1 ? 'good' : 'warning'}
            width={180}
          />
          <Typography.Text type={weightTotal === 1 ? 'success' : 'danger'} strong role="status">
            Total: {weightTotal.toFixed(2)}
            {weightTotal === 1 ? '' : ' (must be 1.00)'}
          </Typography.Text>
        </Flex>
      </Section>

      <Section
        icon={<DollarOutlined />}
        title="Costs"
        extra="What an hour of downtime and an hour of work are worth."
      >
        <Row gutter={16}>
          <Col xs={24} md={12}>
            <Form.Item
              label="Default downtime cost per hour"
              name="defaultDowntimeCostPerHour"
              extra="Used for equipment whose department has no rate of its own."
              rules={[{ required: true, message: 'Required' }]}
            >
              {money}
            </Form.Item>
          </Col>
          <Col xs={24} md={12}>
            <Form.Item
              label="Labor rate per hour"
              name="laborRatePerHour"
              rules={[{ required: true, message: 'Required' }]}
            >
              {money}
            </Form.Item>
          </Col>
        </Row>
      </Section>

      <Section
        icon={<ToolOutlined />}
        title="Preventive maintenance"
        extra="When planned work appears, and how late it may be before it counts as overdue."
      >
        <Row gutter={16}>
          <Col xs={24} md={12}>
            <Form.Item
              label="Lead time"
              name="pmLeadTimeDays"
              extra="Work orders are created this many days before the due date."
              rules={[{ required: true, message: 'Required' }]}
            >
              <InputNumber
                min={0}
                max={365}
                precision={0}
                suffix="days"
                style={{ width: '100%' }}
              />
            </Form.Item>
          </Col>
          <Col xs={24} md={12}>
            <Form.Item
              label="Grace period"
              name="pmGracePeriodDays"
              extra="Days after the due date before the work counts as overdue."
              rules={[{ required: true, message: 'Required' }]}
            >
              <InputNumber
                min={0}
                max={365}
                precision={0}
                suffix="days"
                style={{ width: '100%' }}
              />
            </Form.Item>
          </Col>
        </Row>
      </Section>

      <Section
        icon={<ReloadOutlined />}
        title="Repeat failures"
        extra="A repeat-failure alert is raised when this many similar failures happen within the window."
      >
        <Row gutter={16}>
          <Col xs={24} md={12}>
            <Form.Item
              label="Threshold (2–10 failures)"
              name="repeatFailureThreshold"
              rules={[{ required: true, message: 'Required' }]}
            >
              <InputNumber min={2} max={10} precision={0} style={{ width: '100%' }} />
            </Form.Item>
          </Col>
          <Col xs={24} md={12}>
            <Form.Item
              label="Window (7–365 days)"
              name="repeatFailureWindowDays"
              rules={[{ required: true, message: 'Required' }]}
            >
              <InputNumber
                min={7}
                max={365}
                precision={0}
                suffix="days"
                style={{ width: '100%' }}
              />
            </Form.Item>
          </Col>
        </Row>
      </Section>

      <Section
        icon={<BulbOutlined />}
        title="Recommendation thresholds"
        extra="When Workix should suggest a change to the maintenance plan."
      >
        <Row gutter={16}>
          <Col xs={24} md={12}>
            <Form.Item
              label="Preventive work overdue by more than"
              name={['recommendations', 'pmOverdueDays']}
              rules={[{ required: true, message: 'Required' }]}
            >
              <InputNumber
                min={1}
                max={365}
                precision={0}
                suffix="days"
                style={{ width: '100%' }}
              />
            </Form.Item>
          </Col>
          <Col xs={24} md={12}>
            <Form.Item
              label="MTBF and MTTR comparison window"
              name={['recommendations', 'comparisonWindowDays']}
              rules={[{ required: true, message: 'Required' }]}
            >
              <InputNumber
                min={30}
                max={365}
                precision={0}
                suffix="days"
                style={{ width: '100%' }}
              />
            </Form.Item>
          </Col>
          <Col xs={24} md={12}>
            <Form.Item
              label="MTBF decline of at least"
              name={['recommendations', 'mtbfDeclinePercent']}
              rules={[{ required: true, message: 'Required' }]}
            >
              <InputNumber min={1} max={100} precision={0} suffix="%" style={{ width: '100%' }} />
            </Form.Item>
          </Col>
          <Col xs={24} md={12}>
            <Form.Item
              label="MTTR increase of at least"
              name={['recommendations', 'mttrIncreasePercent']}
              rules={[{ required: true, message: 'Required' }]}
            >
              <InputNumber min={1} max={1000} precision={0} suffix="%" style={{ width: '100%' }} />
            </Form.Item>
          </Col>
          <Col xs={24} md={12}>
            <Form.Item
              label="Minimum events in each window"
              name={['recommendations', 'minEventsPerWindow']}
              rules={[{ required: true, message: 'Required' }]}
            >
              <InputNumber min={1} max={100} precision={0} style={{ width: '100%' }} />
            </Form.Item>
          </Col>
          <Col xs={12} md={6}>
            <Form.Item
              label="Corrective orders"
              name={['recommendations', 'repeatedCorrectiveCount']}
              rules={[{ required: true, message: 'Required' }]}
            >
              <InputNumber min={2} max={50} precision={0} style={{ width: '100%' }} />
            </Form.Item>
          </Col>
          <Col xs={12} md={6}>
            <Form.Item
              label="within"
              name={['recommendations', 'repeatedCorrectiveDays']}
              rules={[{ required: true, message: 'Required' }]}
            >
              <InputNumber
                min={1}
                max={365}
                precision={0}
                suffix="days"
                style={{ width: '100%' }}
              />
            </Form.Item>
          </Col>
          <Col xs={24} md={12}>
            <Form.Item
              label="Monthly downtime cost of one machine above"
              name={['recommendations', 'monthlyDowntimeCostThreshold']}
              extra="Leave empty to turn this rule off."
            >
              {money}
            </Form.Item>
          </Col>
        </Row>
      </Section>

      <Section
        icon={<BarChartOutlined />}
        title="Analytics"
        extra="Where the operating hours behind every report come from."
      >
        <Form.Item
          label="Use hour-meter readings for operating time"
          name="meterBasedOperatingTime"
          valuePropName="checked"
          extra="When readings cover a reporting period, the meter difference is used instead of the working calendar."
        >
          <Switch />
        </Form.Item>
      </Section>

      <SaveBar>
        <Button type="primary" htmlType="submit" loading={save.isPending}>
          Save settings
        </Button>
      </SaveBar>
    </Form>
  )
}

/** The organization's factory details and settings (FR-01, US-03.2). */
export function OrganizationPage() {
  const profile = useQuery({ queryKey: ['organization'], queryFn: organizationApi.profile })
  const settings = useQuery({ queryKey: ['settings'], queryFn: organizationApi.settings })

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<SettingOutlined />}
        title="Organization"
        description="The factory behind this Workix account, and the numbers every other screen is calculated from."
      />
      <Card>
        <Tabs
          items={[
            {
              key: 'details',
              label: 'Factory details',
              children: profile.data ? (
                <FactoryDetailsTab key={profile.data.version} profile={profile.data} />
              ) : (
                <Skeleton active />
              ),
            },
            {
              key: 'settings',
              label: 'Settings',
              children: settings.data ? (
                <SettingsTab key={settings.data.version} response={settings.data} />
              ) : (
                <Skeleton active />
              ),
            },
          ]}
        />
      </Card>
    </Flex>
  )
}
