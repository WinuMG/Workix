import {
  AlertOutlined,
  ApartmentOutlined,
  ArrowLeftOutlined,
  BulbOutlined,
  CheckCircleOutlined,
  FileSearchOutlined,
  MessageOutlined,
  ProfileOutlined,
  RedoOutlined,
  SafetyCertificateOutlined,
  SearchOutlined,
  StopOutlined,
  ToolOutlined,
  UserAddOutlined,
} from '@ant-design/icons'
import { useQuery } from '@tanstack/react-query'
import {
  Alert,
  Button,
  Card,
  Col,
  Descriptions,
  Empty,
  Flex,
  Form,
  Input,
  Result,
  Row,
  Skeleton,
  Timeline,
  Typography,
  theme,
} from 'antd'
import dayjs from 'dayjs'
import { useState, type ReactNode } from 'react'
import { Link, useParams } from 'react-router'
import { formatDateTime } from '../admin/format'
import { IconChip } from '../admin/ui/IconChip'
import { Permission } from '../auth/permissions'
import { usePermission } from '../auth/useAuth'
import { AssetCode } from '../equipment/badges'
import { FailureStatusBadge } from '../failures/badges'
import { WorkOrderNumber } from '../workorders/badges'
import { personName } from '../workorders/workOrdersApi'
import { InvestigationStatusBadge, OverduePill } from './badges'
import { CapaPanel } from './CapaPanel'
import { EffectivenessCard } from './EffectivenessCard'
import { FishboneCard } from './FishboneCard'
import { FiveWhysCard } from './FiveWhysCard'
import { AssignDialog, CompleteDialog, ReasonDialog } from './InvestigationDialogs'
import {
  investigationsApi,
  investigationTitle,
  ROOT_CAUSE_LABEL,
  TRIGGER,
  type Investigation,
} from './investigationsApi'
import { useInvestigationAbilities, useInvestigationChange } from './useInvestigationChange'

const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })

/**
 * One failure investigation (US-10.2, sub-task 10.2.3): the breakdowns it covers, who investigates by when, the
 * findings, the fishbone of possible causes (US-10.5), the 5 Whys with the root cause (US-10.3) and the corrective and
 * preventive actions (US-10.4).
 */
export function InvestigationDetailPage() {
  const { id } = useParams()
  const investigation = useQuery({
    queryKey: ['investigations', id],
    queryFn: () => investigationsApi.get(id!),
    meta: { silent: true },
    retry: false,
  })

  if (investigation.isError) {
    return (
      <Result
        status="404"
        title="Investigation not found"
        subTitle="It does not exist, or you are not working on it."
        extra={<Link to="/investigations">Back to the investigations</Link>}
      />
    )
  }
  if (!investigation.data) {
    return <Skeleton active />
  }
  return <InvestigationDetail investigation={investigation.data} />
}

type Dialog = 'assign' | 'complete' | 'reopen' | 'cancel'

function InvestigationDetail({ investigation }: { investigation: Investigation }) {
  const { token } = theme.useToken()
  const can = useInvestigationAbilities(investigation)
  const readsRecommendations = usePermission(Permission.RECOMMENDATION_READ)
  const [dialog, setDialog] = useState<Dialog | null>(null)
  // It is about the equipment, not about breakdowns; the recommendation itself is reviewed after 90 days.
  const recommended = investigation.trigger === 'RECOMMENDATION'
  const close = () => setDialog(null)

  return (
    <Flex vertical gap={16}>
      <div>
        <Link to="/investigations">
          <ArrowLeftOutlined /> Investigations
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
            <IconChip icon={<SearchOutlined />} variant="solid" size={56} />
            <Flex vertical gap={6} style={{ minWidth: 0 }}>
              <Flex gap={8} align="center" wrap>
                <WorkOrderNumber label={investigation.numberLabel} />
                <Typography.Text type="secondary">{TRIGGER[investigation.trigger]}</Typography.Text>
              </Flex>
              <Typography.Title level={2} style={{ margin: 0, fontSize: 24, lineHeight: 1.25 }}>
                {investigationTitle(investigation)}
              </Typography.Title>
              <Flex gap={8} wrap>
                <InvestigationStatusBadge status={investigation.status} />
                {investigation.overdue && <OverduePill />}
              </Flex>
            </Flex>
          </Flex>
          <Flex gap={8} wrap>
            {can.work && (
              <Button
                type="primary"
                icon={<CheckCircleOutlined />}
                onClick={() => setDialog('complete')}
              >
                Complete
              </Button>
            )}
            {can.manage && can.active && (
              <Button icon={<UserAddOutlined />} onClick={() => setDialog('assign')}>
                {investigation.investigator ? 'Reassign' : 'Assign'}
              </Button>
            )}
            {can.manage && investigation.status === 'COMPLETED' && (
              <Button icon={<RedoOutlined />} onClick={() => setDialog('reopen')}>
                Reopen
              </Button>
            )}
            {can.manage && can.active && (investigation.trigger === 'MANUAL' || recommended) && (
              <Button danger icon={<StopOutlined />} onClick={() => setDialog('cancel')}>
                Cancel
              </Button>
            )}
          </Flex>
        </Flex>
      </div>

      <Banner investigation={investigation} />

      <DetailCard icon={<ApartmentOutlined />} title="Fishbone">
        <FishboneCard investigation={investigation} editable={can.work} />
      </DetailCard>

      <Row gutter={[16, 16]}>
        <Col xs={24} lg={15}>
          <Flex vertical gap={16}>
            <DetailCard icon={<BulbOutlined />} title="5 Whys">
              <FiveWhysCard investigation={investigation} editable={can.work} />
            </DetailCard>
            <DetailCard icon={<ToolOutlined />} title="Corrective and preventive actions">
              <CapaPanel investigation={investigation} />
            </DetailCard>
            <DetailCard icon={<MessageOutlined />} title="Findings">
              <Findings investigation={investigation} editable={can.work} />
            </DetailCard>
          </Flex>
        </Col>
        <Col xs={24} lg={9}>
          <Flex vertical gap={16}>
            <DetailCard icon={<ProfileOutlined />} title="Investigation">
              <Descriptions column={1} size="small">
                <Descriptions.Item label="Equipment">
                  {investigation.equipment ? (
                    <Flex gap={8} align="center" wrap>
                      <AssetCode code={investigation.equipment.assetCode} />
                      <Link to={`/equipment/${investigation.equipment.id}`}>
                        {investigation.equipment.name}
                      </Link>
                    </Flex>
                  ) : (
                    '–'
                  )}
                </Descriptions.Item>
                <Descriptions.Item label="Investigator">
                  {investigation.investigator ? (
                    personName(investigation.investigator)
                  ) : (
                    <Typography.Text type="secondary">Not assigned yet</Typography.Text>
                  )}
                </Descriptions.Item>
                <Descriptions.Item label="Due">
                  {dateFormat.format(dayjs(investigation.dueDate).toDate())}
                </Descriptions.Item>
                <Descriptions.Item label="Opened">
                  {formatDateTime(investigation.createdAt)}
                  {investigation.openedBy
                    ? ` by ${personName(investigation.openedBy)}`
                    : ' automatically'}
                </Descriptions.Item>
                {investigation.recommendationId && readsRecommendations && (
                  <Descriptions.Item label="Opened for">
                    <Link to={`/recommendations/${investigation.recommendationId}`}>
                      The recommendation and its evidence
                    </Link>
                  </Descriptions.Item>
                )}
                {investigation.reopenedCount > 0 && (
                  <Descriptions.Item label="Reopened">
                    {investigation.reopenedCount}{' '}
                    {investigation.reopenedCount === 1 ? 'time' : 'times'}
                  </Descriptions.Item>
                )}
              </Descriptions>
            </DetailCard>
            {!recommended && (
              <DetailCard icon={<AlertOutlined />} title="Breakdowns">
                {investigation.alert && (
                  <Alert
                    type="warning"
                    showIcon
                    style={{ marginBottom: 12 }}
                    title={`Repeat failure: ${investigation.alert.failureCount} in ${investigation.alert.windowDays} days`}
                    description={`The limit is ${investigation.alert.threshold}. These breakdowns close once the investigation is complete.`}
                  />
                )}
                <Timeline
                  items={investigation.reports.map((report) => ({
                    key: report.id,
                    content: (
                      <Flex vertical gap={2}>
                        <Flex gap={8} align="center" wrap>
                          <Link to={`/failures/${report.id}`}>
                            <WorkOrderNumber label={report.numberLabel} />
                          </Link>
                          <FailureStatusBadge status={report.status} />
                        </Flex>
                        <Typography.Text>{report.symptoms}</Typography.Text>
                        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                          Failed {formatDateTime(report.failedAt)}
                        </Typography.Text>
                      </Flex>
                    ),
                  }))}
                />
              </DetailCard>
            )}
            {investigation.status !== 'CANCELLED' && !recommended && (
              <DetailCard icon={<SafetyCertificateOutlined />} title="Did it work?">
                <EffectivenessCard investigationId={investigation.id} />
              </DetailCard>
            )}
          </Flex>
        </Col>
      </Row>

      {can.manage && (
        <AssignDialog investigation={investigation} open={dialog === 'assign'} onClose={close} />
      )}
      <CompleteDialog investigation={investigation} open={dialog === 'complete'} onClose={close} />
      {can.manage && (
        <>
          <ReasonDialog
            investigation={investigation}
            kind="reopen"
            open={dialog === 'reopen'}
            onClose={close}
          />
          <ReasonDialog
            investigation={investigation}
            kind="cancel"
            open={dialog === 'cancel'}
            onClose={close}
          />
        </>
      )}
    </Flex>
  )
}

/** How it ended: the root cause of a completed investigation, or why it was cancelled. */
function Banner({ investigation }: { investigation: Investigation }) {
  if (investigation.status === 'COMPLETED' && investigation.rootCauseCategory) {
    return (
      <Alert
        type="success"
        showIcon
        icon={<FileSearchOutlined />}
        title={`Root cause (${ROOT_CAUSE_LABEL[investigation.rootCauseCategory]}): ${investigation.rootCauseSummary}`}
        description={`Completed by ${personName(investigation.completedBy)} on ${formatDateTime(investigation.completedAt)}`}
      />
    )
  }
  if (investigation.status === 'CANCELLED') {
    return (
      <Alert
        type="info"
        showIcon
        title="Cancelled"
        description={investigation.cancellationReason ?? undefined}
      />
    )
  }
  return null
}

function Findings({
  investigation,
  editable,
}: {
  investigation: Investigation
  editable: boolean
}) {
  const [form] = Form.useForm<{ text: string }>()
  const add = useInvestigationChange(
    investigation.id,
    ({ text }: { text: string }) => investigationsApi.addFinding(investigation.id, text.trim()),
    { onDone: () => form.resetFields() },
  )

  return (
    <Flex vertical gap={12}>
      {editable && (
        <Form form={form} onFinish={(values) => add.mutate(values)}>
          {add.error && (
            <Alert type="error" title={add.error} showIcon style={{ marginBottom: 8 }} />
          )}
          <Form.Item
            name="text"
            rules={[
              { required: true, whitespace: true, message: 'Write what you found.' },
              { max: 2000 },
            ]}
            style={{ marginBottom: 8 }}
          >
            <Input.TextArea
              aria-label="Finding"
              autoSize={{ minRows: 2, maxRows: 6 }}
              placeholder="What was found: measurements, photos taken, what people saw"
            />
          </Form.Item>
          <Button htmlType="submit" loading={add.isPending}>
            Add finding
          </Button>
        </Form>
      )}
      {investigation.findings.length === 0 ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="No findings yet" />
      ) : (
        <Timeline
          items={[...investigation.findings].reverse().map((finding) => ({
            key: finding.id,
            content: (
              <Flex vertical gap={2}>
                <Typography.Text style={{ whiteSpace: 'pre-wrap' }}>{finding.text}</Typography.Text>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  {formatDateTime(finding.createdAt)} · {personName(finding.author)}
                </Typography.Text>
              </Flex>
            ),
          }))}
        />
      )}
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
      title={
        <Flex gap={10} align="center">
          <IconChip icon={icon} size={28} />
          {title}
        </Flex>
      }
    >
      {children}
    </Card>
  )
}
