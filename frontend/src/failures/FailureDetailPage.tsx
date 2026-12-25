import {
  AlertOutlined,
  ArrowLeftOutlined,
  FileSearchOutlined,
  FileTextOutlined,
  ProfileOutlined,
  ToolOutlined,
} from '@ant-design/icons'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  Button,
  Card,
  Col,
  Descriptions,
  Flex,
  Result,
  Row,
  Skeleton,
  Steps,
  Typography,
  theme,
} from 'antd'
import type { ReactNode } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { formatDateTime } from '../admin/format'
import { IconChip } from '../admin/ui/IconChip'
import { Permission } from '../auth/permissions'
import { usePermission } from '../auth/useAuth'
import { AssetCode } from '../equipment/badges'
import { investigationsApi } from '../investigations/investigationsApi'
import { PriorityBadge, WorkOrderNumber, WorkOrderStatusBadge } from '../workorders/badges'
import { FailureStatusBadge } from './badges'
import { BreakdownReportPanel } from './BreakdownReportPanel'
import {
  CATEGORY_LABEL,
  failuresApi,
  REPORT_STATUS,
  REPORT_STATUSES,
  type FailureReport,
} from './failuresApi'

/** One breakdown and how far it is on the way from reported to closed (US-06.3, sub-task 06.3.2). */
export function FailureDetailPage() {
  const { id } = useParams()
  const report = useQuery({
    queryKey: ['failures', id],
    queryFn: () => failuresApi.get(id!),
    meta: { silent: true },
    retry: false,
    // The status follows the work order, so a report seen before may be out of date.
    staleTime: 0,
  })

  if (report.isError) {
    return (
      <Result
        status="404"
        title="Breakdown report not found"
        subTitle="It does not exist, or it belongs to another organization."
        extra={<Link to="/failures">Back to the failures</Link>}
      />
    )
  }
  if (!report.data) {
    return <Skeleton active />
  }
  return <FailureDetail report={report.data} />
}

function FailureDetail({ report }: { report: FailureReport }) {
  const { token } = theme.useToken()
  return (
    <Flex vertical gap={16}>
      <div>
        <Link to="/failures">
          <ArrowLeftOutlined /> Failures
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
        <Flex align="center" gap={16}>
          <IconChip icon={<AlertOutlined />} variant="solid" size={56} />
          <Flex vertical gap={6} style={{ minWidth: 0 }}>
            <Flex gap={8} align="center" wrap>
              <WorkOrderNumber label={report.numberLabel} />
              <Typography.Text type="secondary">
                {CATEGORY_LABEL[report.category]} failure, {formatDateTime(report.failedAt)}
              </Typography.Text>
            </Flex>
            <Typography.Title level={2} style={{ margin: 0, fontSize: 24, lineHeight: 1.25 }}>
              {report.equipment ? report.equipment.name : 'Equipment no longer available'}
            </Typography.Title>
            <Flex gap={8} wrap align="center">
              <FailureStatusBadge status={report.status} />
              {report.equipment && <AssetCode code={report.equipment.assetCode} />}
            </Flex>
          </Flex>
        </Flex>
      </div>

      <Card>
        <Steps
          aria-label="Progress"
          current={REPORT_STATUSES.indexOf(report.status)}
          status={report.status === 'CLOSED' ? 'finish' : 'process'}
          items={REPORT_STATUSES.map((status) => ({
            title: REPORT_STATUS[status].label,
            content: REPORT_STATUS[status].hint,
          }))}
        />
      </Card>
      <NextStep report={report} />

      <Row gutter={[16, 16]}>
        <Col xs={24} lg={14}>
          <Flex vertical gap={16}>
            <DetailCard icon={<FileTextOutlined />} title="What happened">
              <Typography.Paragraph style={{ whiteSpace: 'pre-line', margin: 0 }}>
                {report.symptoms}
              </Typography.Paragraph>
            </DetailCard>
            <RepairCard report={report} />
          </Flex>
        </Col>
        <Col xs={24} lg={10}>
          <DetailCard icon={<ProfileOutlined />} title="Report">
            <BreakdownReportPanel reportId={report.id} linked={false} />
          </DetailCard>
        </Col>
      </Row>
    </Flex>
  )
}

/** What a report still needs, when the steps alone do not explain it. */
function NextStep({ report }: { report: FailureReport }) {
  const investigation = report.investigationRef
  if (report.investigation === 'OPEN' && investigation) {
    return (
      <Alert
        type="warning"
        showIcon
        title={`Under investigation in ${investigation.numberLabel}`}
        description="The report closes when its work order is closed and the investigation is complete."
        action={<Link to={`/investigations/${investigation.id}`}>Open the investigation</Link>}
      />
    )
  }
  if (report.investigation === 'OPEN') {
    return (
      <Alert
        type="warning"
        showIcon
        title="This breakdown needs an investigation"
        description="Its severity or safety risk is 4 or more. The report closes when its work order is closed and the investigation is complete."
      />
    )
  }
  if (investigation?.status === 'COMPLETED') {
    return (
      <Alert
        type="success"
        showIcon
        title={`Investigated in ${investigation.numberLabel}`}
        action={<Link to={`/investigations/${investigation.id}`}>See the root cause</Link>}
      />
    )
  }
  if (report.workOrder?.status === 'CANCELLED') {
    return (
      <Alert
        type="warning"
        showIcon
        title="The repair was cancelled"
        description={`${report.workOrder.numberLabel} was cancelled, so nobody is repairing this breakdown.`}
      />
    )
  }
  if (!investigation) {
    return <OpenInvestigation report={report} />
  }
  return null
}

/** A maintenance manager may investigate any breakdown, also one that did not require it (US-10.2). */
function OpenInvestigation({ report }: { report: FailureReport }) {
  const canInvestigate = usePermission(Permission.FAILURE_INVESTIGATE)
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const open = useMutation({
    mutationFn: () =>
      investigationsApi.open({ failureReportId: report.id, investigatorId: null, dueDate: null }),
    onSuccess: async (investigation) => {
      await queryClient.invalidateQueries({ queryKey: ['failures'] })
      void navigate(`/investigations/${investigation.id}`)
    },
  })
  if (!canInvestigate) {
    return null
  }
  return (
    <div>
      <Button icon={<FileSearchOutlined />} loading={open.isPending} onClick={() => open.mutate()}>
        Investigate this breakdown
      </Button>
    </div>
  )
}

function RepairCard({ report }: { report: FailureReport }) {
  const canSeeWorkOrders = usePermission(Permission.WORK_ORDER_READ)
  const order = report.workOrder
  return (
    <DetailCard icon={<ToolOutlined />} title="Repair">
      {order ? (
        <Descriptions column={1} size="small">
          <Descriptions.Item label="Work order">
            {canSeeWorkOrders ? (
              <Link to={`/work-orders/${order.id}`}>{order.numberLabel}</Link>
            ) : (
              order.numberLabel
            )}
          </Descriptions.Item>
          <Descriptions.Item label="Status">
            <WorkOrderStatusBadge status={order.status} />
          </Descriptions.Item>
          <Descriptions.Item label="Priority">
            <PriorityBadge priority={order.priority} score={order.priorityScore} />
          </Descriptions.Item>
        </Descriptions>
      ) : (
        <Typography.Text type="secondary">No work order.</Typography.Text>
      )}
    </DetailCard>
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
        <Flex gap={8} align="center">
          {icon}
          {title}
        </Flex>
      }
    >
      {children}
    </Card>
  )
}
