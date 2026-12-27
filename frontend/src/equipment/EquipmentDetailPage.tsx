import {
  AppstoreOutlined,
  ArrowLeftOutlined,
  CalendarOutlined,
  DashboardOutlined,
  EditOutlined,
  EnvironmentOutlined,
  IdcardOutlined,
  InboxOutlined,
  SafetyCertificateOutlined,
  SwapOutlined,
  WalletOutlined,
} from '@ant-design/icons'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  App,
  Card,
  Col,
  Descriptions,
  Flex,
  Form,
  Input,
  Modal,
  Radio,
  Result,
  Row,
  Skeleton,
  Tabs,
  Typography,
  theme,
} from 'antd'
import dayjs from 'dayjs'
import type { ReactNode } from 'react'
import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { toApiError } from '../api/errors'
import { formatDateTime, formatMoney } from '../admin/format'
import { useSettings } from '../admin/organization/useSettings'
import { IconChip } from '../admin/ui/IconChip'
import { StatRow, StatTile } from '../admin/ui/StatTile'
import { TONES } from '../admin/ui/tones'
import { Permission } from '../auth/permissions'
import { PermissionButton } from '../auth/PermissionButton'
import { AssetCode, CriticalityBadge, EquipmentStatusBadge } from './badges'
import { EquipmentComponentsTab } from './EquipmentComponentsTab'
import { EquipmentHistoryTab } from './EquipmentHistoryTab'
import { formatMeter } from './meterFormat'
import { MeterReadingsTab, RecordReadingModal } from './MeterReadingsTab'
import {
  COST_SOURCE,
  SETTABLE_STATUSES,
  STATUS,
  equipmentApi,
  type DowntimeCostSource,
  type Equipment,
  type EquipmentStatus,
} from './equipmentApi'

const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })

function formatDate(value?: string): string {
  return value ? dateFormat.format(dayjs(value).toDate()) : '–'
}

/** "3 years 2 months", "5 months" or "less than a month". */
function age(from: string): string {
  const months = dayjs().diff(dayjs(from), 'month')
  const years = Math.floor(months / 12)
  const rest = months % 12
  const parts = [
    years > 0 ? `${years} ${years === 1 ? 'year' : 'years'}` : '',
    rest > 0 ? `${rest} ${rest === 1 ? 'month' : 'months'}` : '',
  ].filter(Boolean)
  return parts.length > 0 ? parts.join(' ') : 'less than a month'
}

function warranty(expiry?: string): {
  value: string
  hint: string
  tone: 'good' | 'warning' | 'neutral'
} {
  if (!expiry) {
    return { value: '–', hint: 'No warranty date', tone: 'neutral' }
  }
  const days = dayjs(expiry).startOf('day').diff(dayjs().startOf('day'), 'day')
  if (days < 0) {
    return { value: 'Expired', hint: `Ended ${formatDate(expiry)}`, tone: 'neutral' }
  }
  return {
    value: days === 0 ? 'Ends today' : `${days} ${days === 1 ? 'day' : 'days'} left`,
    hint: `Until ${formatDate(expiry)}`,
    tone: days <= 90 ? 'warning' : 'good',
  }
}

/**
 * One piece of equipment (US-04.1): what it is, where it stands, its dates and the downtime cost that applies; its
 * components, its history (US-04.2) and a manual status change (US-04.4).
 */
export function EquipmentDetailPage() {
  const { id } = useParams()
  const equipment = useQuery({
    queryKey: ['equipment', id],
    queryFn: () => equipmentApi.get(id!),
    meta: { silent: true },
    retry: false,
  })

  if (equipment.isError) {
    return (
      <Result
        status="404"
        title="Equipment not found"
        subTitle="It does not exist, or it belongs to another organization."
        extra={<Link to="/equipment">Back to the equipment list</Link>}
      />
    )
  }
  if (!equipment.data) {
    return <Skeleton active />
  }
  return <EquipmentDetail item={equipment.data} />
}

function EquipmentDetail({ item }: { item: Equipment }) {
  const navigate = useNavigate()
  const { token } = theme.useToken()
  const settings = useSettings()
  const currency = settings.data?.settings.currency
  const [retiring, setRetiring] = useState(false)
  const [changingStatus, setChangingStatus] = useState(false)
  const [recordingReading, setRecordingReading] = useState(false)
  const retired = item.status === 'RETIRED'
  const cover = warranty(item.warrantyExpiry)

  return (
    <Flex vertical gap={16}>
      <div>
        <Link to="/equipment">
          <ArrowLeftOutlined /> Equipment
        </Link>
      </div>

      <div
        style={{
          background: `linear-gradient(120deg, ${token.colorPrimaryBg} 0%, ${token.colorBgContainer} 58%)`,
          border: `1px solid ${token.colorBorderSecondary}`,
          borderRadius: token.borderRadiusLG,
          padding: 20,
        }}
      >
        <Flex align="center" justify="space-between" gap={16} wrap>
          <Flex align="center" gap={16} style={{ minWidth: 0 }}>
            <IconChip icon={<AppstoreOutlined />} variant="solid" size={56} />
            <Flex vertical gap={6} style={{ minWidth: 0 }}>
              <Flex gap={8} align="center" wrap>
                <AssetCode code={item.assetCode} />
                {item.category && (
                  <Typography.Text type="secondary">{item.category.name}</Typography.Text>
                )}
              </Flex>
              <Typography.Title level={2} style={{ margin: 0, fontSize: 24, lineHeight: 1.25 }}>
                {item.name}
              </Typography.Title>
              <Flex gap={8} wrap>
                <EquipmentStatusBadge status={item.status} />
                <CriticalityBadge criticality={item.criticality} />
              </Flex>
            </Flex>
          </Flex>
          {!retired && (
            <Flex gap={8} wrap>
              <PermissionButton
                permission={Permission.EQUIPMENT_MANAGE}
                whenDenied="hide"
                type="primary"
                icon={<EditOutlined />}
                onClick={() => navigate(`/equipment/${item.id}/edit`)}
              >
                Edit
              </PermissionButton>
              <PermissionButton
                permission={Permission.METER_READING_RECORD}
                whenDenied="hide"
                icon={<DashboardOutlined />}
                onClick={() => setRecordingReading(true)}
              >
                Record reading
              </PermissionButton>
              <PermissionButton
                permission={Permission.EQUIPMENT_MANAGE}
                whenDenied="hide"
                icon={<SwapOutlined />}
                onClick={() => setChangingStatus(true)}
              >
                Change status
              </PermissionButton>
              <PermissionButton
                permission={Permission.EQUIPMENT_MANAGE}
                whenDenied="hide"
                danger
                icon={<InboxOutlined />}
                onClick={() => setRetiring(true)}
              >
                Retire
              </PermissionButton>
            </Flex>
          )}
        </Flex>
      </div>

      {retired && (
        <Alert
          type="info"
          showIcon
          icon={<InboxOutlined />}
          title={`Retired on ${formatDateTime(item.retiredAt)}`}
          description={
            <>
              {item.retirementReason && <div>{item.retirementReason}</div>}
              <div>
                Its record and history are kept. It is read-only and gets no new work orders.
              </div>
            </>
          }
        />
      )}

      <StatRow>
        <StatTile
          label="Downtime cost / hour"
          value={formatMoney(item.effectiveDowntimeCostPerHour.perHour, currency)}
          icon={<WalletOutlined />}
          tone="accent"
          hint={COST_SOURCE[item.effectiveDowntimeCostPerHour.source]}
        />
        <StatTile
          label="Hour meter"
          value={
            typeof item.currentMeterReading === 'number'
              ? formatMeter(item.currentMeterReading)
              : '–'
          }
          icon={<DashboardOutlined />}
          tone="neutral"
          hint={typeof item.currentMeterReading === 'number' ? 'Latest reading' : 'No reading yet'}
        />
        <StatTile
          label="Warranty"
          value={cover.value}
          icon={<SafetyCertificateOutlined />}
          tone={cover.tone}
          hint={cover.hint}
        />
        <StatTile
          label="In service for"
          value={item.installationDate ? age(item.installationDate) : '–'}
          icon={<CalendarOutlined />}
          tone="neutral"
          hint={
            item.installationDate
              ? `Installed ${formatDate(item.installationDate)}`
              : 'No installation date'
          }
        />
      </StatRow>

      <Tabs
        defaultActiveKey="overview"
        items={[
          {
            key: 'overview',
            label: 'Overview',
            children: (
              <Row gutter={[16, 16]}>
                <Col xs={24} lg={14}>
                  <Flex vertical gap={16}>
                    <DetailCard icon={<IdcardOutlined />} title="Identification">
                      <Descriptions
                        className="workix-fields"
                        layout="vertical"
                        colon={false}
                        column={{ xs: 1, sm: 2 }}
                      >
                        <Descriptions.Item label="Asset code">{item.assetCode}</Descriptions.Item>
                        <Descriptions.Item label="Category">
                          {item.category?.name ?? '–'}
                        </Descriptions.Item>
                        <Descriptions.Item label="Manufacturer">
                          {item.manufacturer ?? '–'}
                        </Descriptions.Item>
                        <Descriptions.Item label="Model number">
                          {item.modelNumber ?? '–'}
                        </Descriptions.Item>
                        <Descriptions.Item label="Serial number">
                          {item.serialNumber ?? '–'}
                        </Descriptions.Item>
                        <Descriptions.Item label="Criticality">
                          <CriticalityBadge criticality={item.criticality} />
                        </Descriptions.Item>
                        {item.description && (
                          <Descriptions.Item label="Description" span="filled">
                            {item.description}
                          </Descriptions.Item>
                        )}
                      </Descriptions>
                    </DetailCard>

                    <DetailCard icon={<EnvironmentOutlined />} title="Placement">
                      <Descriptions
                        className="workix-fields"
                        layout="vertical"
                        colon={false}
                        column={{ xs: 1, sm: 2 }}
                      >
                        <Descriptions.Item label="Department">
                          {item.department ? (
                            <>
                              {item.department.name}
                              {!item.department.active && (
                                <Typography.Text type="secondary"> (deactivated)</Typography.Text>
                              )}
                            </>
                          ) : (
                            '–'
                          )}
                        </Descriptions.Item>
                        <Descriptions.Item label="Location">
                          {item.location ? (
                            <LocationPath path={item.location.path} />
                          ) : (
                            'Not placed'
                          )}
                        </Descriptions.Item>
                      </Descriptions>
                    </DetailCard>

                    <DetailCard icon={<CalendarOutlined />} title="Lifecycle">
                      <Descriptions
                        className="workix-fields"
                        layout="vertical"
                        colon={false}
                        column={{ xs: 1, sm: 2 }}
                      >
                        <Descriptions.Item label="Purchased">
                          {formatDate(item.purchaseDate)}
                        </Descriptions.Item>
                        <Descriptions.Item label="Installed">
                          {formatDate(item.installationDate)}
                        </Descriptions.Item>
                        <Descriptions.Item label="Warranty until">
                          {formatDate(item.warrantyExpiry)}
                        </Descriptions.Item>
                        <Descriptions.Item label="Registered">
                          {formatDateTime(item.createdAt)}
                        </Descriptions.Item>
                        <Descriptions.Item label="Last changed">
                          {formatDateTime(item.updatedAt)}
                        </Descriptions.Item>
                      </Descriptions>
                    </DetailCard>
                  </Flex>
                </Col>
                <Col xs={24} lg={10}>
                  <DowntimeCostCard
                    item={item}
                    currency={currency}
                    defaultRate={settings.data?.settings.defaultDowntimeCostPerHour}
                  />
                </Col>
              </Row>
            ),
          },
          {
            key: 'components',
            label: 'Components',
            children: <EquipmentComponentsTab equipment={item} />,
          },
          {
            key: 'meter',
            label: 'Meter readings',
            children: (
              <MeterReadingsTab equipment={item} onRecord={() => setRecordingReading(true)} />
            ),
          },
          {
            key: 'history',
            label: 'History',
            children: <EquipmentHistoryTab equipmentId={item.id} />,
          },
        ]}
      />

      <RecordReadingModal
        equipment={item}
        open={recordingReading}
        onClose={() => setRecordingReading(false)}
      />
      <RetireModal item={item} open={retiring} onClose={() => setRetiring(false)} />
      <ChangeStatusModal
        item={item}
        open={changingStatus}
        onClose={() => setChangingStatus(false)}
      />
    </Flex>
  )
}

function DetailCard({
  icon,
  title,
  children,
}: {
  icon: ReactNode
  title: string
  children: ReactNode
}) {
  return (
    <Card
      className="workix-detail-card"
      title={
        <Flex gap={12} align="center">
          <IconChip icon={icon} size={32} />
          {title}
        </Flex>
      }
    >
      {children}
    </Card>
  )
}

/** "Main plant / Press shop / Line 1" with the levels set apart. */
function LocationPath({ path }: { path: string }) {
  const parts = path.split(' / ')
  return (
    <Flex align="center" gap={4} wrap>
      {parts.map((part, index) => (
        <Flex key={index} align="center" gap={4}>
          {index > 0 && <Typography.Text type="secondary"> › </Typography.Text>}
          <span
            style={{
              padding: '2px 10px',
              borderRadius: 999,
              background: index === parts.length - 1 ? TONES.accent.tint : TONES.neutral.tint,
              color: index === parts.length - 1 ? TONES.accent.glyph : undefined,
              fontWeight: index === parts.length - 1 ? 600 : 500,
            }}
          >
            {part}
          </span>
        </Flex>
      ))}
    </Flex>
  )
}

/**
 * FR-02 made visible: the three places a downtime cost can come from, in the order they are tried, with the one
 * that applies marked.
 */
function DowntimeCostCard({
  item,
  currency,
  defaultRate,
}: {
  item: Equipment
  currency: string | undefined
  defaultRate: number | undefined
}) {
  const { token } = theme.useToken()
  const applied = item.effectiveDowntimeCostPerHour.source
  const steps: {
    source: DowntimeCostSource
    label: string
    rate: number | undefined | null
    note: string
  }[] = [
    {
      source: 'EQUIPMENT',
      label: 'This equipment',
      rate: item.downtimeCostPerHour,
      note: typeof item.downtimeCostPerHour === 'number' ? 'Its own rate' : 'No rate of its own',
    },
    {
      source: 'DEPARTMENT',
      label: item.department ? `${item.department.name} department` : 'Department',
      rate: item.department?.downtimeCostPerHour,
      note: !item.department
        ? 'No department'
        : typeof item.department.downtimeCostPerHour === 'number'
          ? 'Department rate'
          : 'Uses the organization default',
    },
    {
      source: 'ORGANIZATION',
      label: 'Organization default',
      rate: defaultRate,
      note: 'Set in Organization › Settings',
    },
  ]

  return (
    <DetailCard icon={<WalletOutlined />} title="Downtime cost">
      <Typography.Paragraph type="secondary" style={{ marginTop: 0 }}>
        Every downtime report multiplies unplanned hours by this rate. It is taken from the first
        place below that has one.
      </Typography.Paragraph>
      <Flex vertical gap={8}>
        {steps.map((step, index) => {
          const isApplied = step.source === applied
          return (
            <Flex
              key={step.source}
              align="center"
              gap={12}
              style={{
                padding: '10px 12px',
                borderRadius: token.borderRadius,
                border: `1px solid ${isApplied ? token.colorPrimary : token.colorBorderSecondary}`,
                background: isApplied ? TONES.accent.tint : 'transparent',
                opacity: isApplied ? 1 : 0.75,
              }}
            >
              <span
                aria-hidden
                style={{
                  width: 24,
                  height: 24,
                  flex: 'none',
                  borderRadius: '50%',
                  display: 'inline-flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  fontSize: 12,
                  fontWeight: 600,
                  background: isApplied ? token.colorPrimary : token.colorFillSecondary,
                  color: isApplied ? '#ffffff' : token.colorTextSecondary,
                }}
              >
                {index + 1}
              </span>
              <Flex vertical style={{ flex: 1, minWidth: 0 }}>
                <Typography.Text strong={isApplied}>{step.label}</Typography.Text>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  {isApplied ? 'Applies' : step.note}
                </Typography.Text>
              </Flex>
              <Typography.Text
                strong={isApplied}
                type={isApplied ? undefined : 'secondary'}
                style={{ fontVariantNumeric: 'tabular-nums' }}
              >
                {step.rate !== undefined && step.rate !== null
                  ? formatMoney(step.rate, currency)
                  : '–'}
              </Typography.Text>
            </Flex>
          )
        })}
      </Flex>
    </DetailCard>
  )
}

function RetireModal({
  item,
  open,
  onClose,
}: {
  item: Equipment
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<{ reason: string }>()
  const [error, setError] = useState<string | null>(null)
  const queryClient = useQueryClient()
  const { message } = App.useApp()

  const retire = useMutation({
    mutationFn: ({ reason }: { reason: string }) =>
      equipmentApi.retire(item.id, reason.trim(), item.version),
    meta: { silent: true },
    onSuccess: async (saved) => {
      queryClient.setQueryData(['equipment', item.id], saved)
      await queryClient.invalidateQueries({ queryKey: ['equipment'] })
      void message.success(`${saved.assetCode} was retired.`)
      onClose()
    },
    onError: (e) =>
      setError(
        toApiError(e).code === 'STALE_VERSION'
          ? 'Someone else changed this equipment in the meantime. Reload the page and try again.'
          : toApiError(e).message,
      ),
  })

  return (
    <Modal
      title={`Retire ${item.assetCode} ${item.name}?`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Retire equipment"
      okButtonProps={{ danger: true }}
      confirmLoading={retire.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && setError(null)}
    >
      <Typography.Paragraph>
        Retired equipment keeps its record and history, but becomes read-only and can no longer get
        work orders or maintenance schedules. This cannot be undone.
      </Typography.Paragraph>
      {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}
      <Form form={form} layout="vertical" onFinish={(values) => retire.mutate(values)}>
        <Form.Item
          label="Reason"
          name="reason"
          rules={[
            { required: true, whitespace: true, message: 'Say why it is retired.' },
            { max: 500 },
          ]}
        >
          <Input.TextArea autoSize={{ minRows: 2, maxRows: 4 }} placeholder="Replaced by PRS-07" />
        </Form.Item>
      </Form>
    </Modal>
  )
}

/** Sets the status by hand (US-04.4). The reason is kept in the audit trail with who made the change. */
function ChangeStatusModal({
  item,
  open,
  onClose,
}: {
  item: Equipment
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<{ status: EquipmentStatus; reason: string }>()
  const { token } = theme.useToken()
  const [error, setError] = useState<string | null>(null)
  const queryClient = useQueryClient()
  const { message } = App.useApp()

  const change = useMutation({
    mutationFn: ({ status, reason }: { status: EquipmentStatus; reason: string }) =>
      equipmentApi.changeStatus(item.id, status, reason.trim(), item.version),
    meta: { silent: true },
    onSuccess: async (saved) => {
      queryClient.setQueryData(['equipment', item.id], saved)
      await queryClient.invalidateQueries({ queryKey: ['equipment'] })
      void message.success(`${saved.assetCode} is now ${STATUS[saved.status].label.toLowerCase()}.`)
      onClose()
    },
    onError: (e) =>
      setError(
        toApiError(e).code === 'STALE_VERSION'
          ? 'Someone else changed this equipment in the meantime. Reload the page and try again.'
          : toApiError(e).message,
      ),
  })

  return (
    <Modal
      title={`Change the status of ${item.assetCode} ${item.name}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Change status"
      confirmLoading={change.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && setError(null)}
    >
      <Typography.Paragraph type="secondary">
        Use this to correct the status when it does not match the floor. The change and its reason
        are recorded in the audit trail.
      </Typography.Paragraph>
      <Flex
        align="center"
        gap={8}
        style={{
          marginBottom: 16,
          padding: '10px 12px',
          background: token.colorFillQuaternary,
          borderRadius: token.borderRadius,
        }}
      >
        <AssetCode code={item.assetCode} />
        <EquipmentStatusBadge status={item.status} />
      </Flex>
      {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}
      <Form form={form} layout="vertical" onFinish={(values) => change.mutate(values)}>
        <Form.Item
          label="New status"
          name="status"
          rules={[{ required: true, message: 'Choose the new status.' }]}
        >
          <Radio.Group
            aria-label="New status"
            style={{
              display: 'grid',
              gridTemplateColumns: 'repeat(auto-fill, minmax(140px, 1fr))',
              gap: 8,
            }}
          >
            {SETTABLE_STATUSES.filter((status) => status !== item.status).map((status) => (
              <Radio.Button
                key={status}
                value={status}
                style={{
                  height: 'auto',
                  padding: '12px 14px',
                  borderRadius: token.borderRadius,
                  borderInlineStartWidth: 1,
                }}
              >
                <Flex align="center" gap={10}>
                  <span
                    aria-hidden
                    style={{
                      width: 12,
                      height: 12,
                      borderRadius: '50%',
                      background: TONES[STATUS[status].tone].mark,
                      boxShadow: `0 0 0 4px ${TONES[STATUS[status].tone].tint}`,
                      flex: 'none',
                    }}
                  />
                  <Typography.Text strong>{STATUS[status].label}</Typography.Text>
                </Flex>
              </Radio.Button>
            ))}
          </Radio.Group>
        </Form.Item>
        <Form.Item
          label="Reason"
          name="reason"
          rules={[
            { required: true, whitespace: true, message: 'Say why the status changes.' },
            { max: 500 },
          ]}
        >
          <Input.TextArea
            autoSize={{ minRows: 2, maxRows: 4 }}
            placeholder="Restarted after the night shift"
          />
        </Form.Item>
      </Form>
    </Modal>
  )
}
