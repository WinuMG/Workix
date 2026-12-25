import { CheckOutlined } from '@ant-design/icons'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Alert, App, Descriptions, Flex, Form, Modal, Select, Skeleton, Typography } from 'antd'
import { useState } from 'react'
import { Link } from 'react-router'
import { toApiError } from '../api/errors'
import { formatDateTime } from '../admin/format'
import { Permission } from '../auth/permissions'
import { PermissionButton } from '../auth/PermissionButton'
import { personName } from '../workorders/workOrdersApi'
import {
  CATEGORY_LABEL,
  failuresApi,
  SCALES,
  type FailureReport,
  type Rating,
  type Ratings,
} from './failuresApi'

const FIELDS: { key: keyof Ratings; label: string }[] = [
  { key: 'severity', label: 'Severity' },
  { key: 'productionImpact', label: 'Production impact' },
  { key: 'safetyRisk', label: 'Safety risk' },
]

/** "4 – Function lost", from the FR-07 scale. */
function rating(key: keyof Ratings, value: Rating) {
  return `${value} – ${SCALES[key][value - 1]}`
}

/**
 * The breakdown report behind a corrective work order (US-06.1). The maintenance manager confirms the reported
 * ratings or corrects them (06.1.5); a correction recalculates the work order's priority.
 *
 * @param linked whether the report's number opens its page; off on that page itself
 */
export function BreakdownReportPanel({
  reportId,
  linked = true,
}: {
  reportId: string
  linked?: boolean
}) {
  const report = useQuery({
    queryKey: ['failures', reportId],
    queryFn: () => failuresApi.get(reportId),
    meta: { silent: true },
    retry: false,
  })
  const [assessing, setAssessing] = useState(false)

  if (report.isError) {
    return <Typography.Text type="secondary">The breakdown report cannot be shown.</Typography.Text>
  }
  if (!report.data) {
    return <Skeleton active paragraph={{ rows: 3 }} />
  }
  const item = report.data
  const corrected = FIELDS.some(({ key }) => item.ratings[key] !== item.reported[key])

  return (
    <Flex vertical gap={12}>
      <Descriptions column={1} size="small">
        <Descriptions.Item label="Report">
          {linked ? <Link to={`/failures/${item.id}`}>{item.numberLabel}</Link> : item.numberLabel}
        </Descriptions.Item>
        <Descriptions.Item label="Failed at">{formatDateTime(item.failedAt)}</Descriptions.Item>
        <Descriptions.Item label="Equipment stopped">
          {item.equipmentStopped ? 'Yes' : 'No'}
        </Descriptions.Item>
        <Descriptions.Item label="Category">{CATEGORY_LABEL[item.category]}</Descriptions.Item>
        {item.component && (
          <Descriptions.Item label="Component">{item.component.name}</Descriptions.Item>
        )}
        <Descriptions.Item label="Reported by">{personName(item.reportedBy)}</Descriptions.Item>
        {FIELDS.map(({ key, label }) => (
          <Descriptions.Item key={key} label={label}>
            {rating(key, item.ratings[key])}
            {item.ratings[key] !== item.reported[key] && (
              <Typography.Text type="secondary"> (reported {item.reported[key]})</Typography.Text>
            )}
          </Descriptions.Item>
        ))}
      </Descriptions>
      {item.confirmedBy ? (
        <Typography.Text type="secondary">
          <CheckOutlined /> {corrected ? 'Corrected' : 'Confirmed'} by{' '}
          {personName(item.confirmedBy)} {formatDateTime(item.confirmedAt)}
        </Typography.Text>
      ) : (
        <Typography.Text type="warning">
          Not yet confirmed by a maintenance manager.
        </Typography.Text>
      )}
      <div>
        <PermissionButton
          permission={Permission.FAILURE_INVESTIGATE}
          whenDenied="hide"
          onClick={() => setAssessing(true)}
        >
          Confirm or correct ratings
        </PermissionButton>
      </div>
      <AssessmentModal report={item} open={assessing} onClose={() => setAssessing(false)} />
    </Flex>
  )
}

function AssessmentModal({
  report,
  open,
  onClose,
}: {
  report: FailureReport
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<Ratings>()
  const [error, setError] = useState<string | null>(null)
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  const assess = useMutation({
    mutationFn: (ratings: Ratings) =>
      failuresApi.assess(report.id, { ...ratings, version: report.version }),
    meta: { silent: true },
    onSuccess: async (saved) => {
      queryClient.setQueryData(['failures', report.id], saved)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['work-orders'] }),
        queryClient.invalidateQueries({
          queryKey: ['failures'],
          predicate: (query) => query.queryKey[1] !== report.id,
        }),
      ])
      void message.success(
        saved.workOrder
          ? `Ratings saved. ${saved.workOrder.numberLabel} is now ${saved.workOrder.priority.toLowerCase()} priority.`
          : 'Ratings saved.',
      )
      onClose()
    },
    onError: (e) =>
      setError(
        toApiError(e).code === 'STALE_VERSION'
          ? 'Someone else changed this report in the meantime. Reload the page and try again.'
          : toApiError(e).message,
      ),
  })

  return (
    <Modal
      title={`Confirm or correct ${report.numberLabel}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Save ratings"
      confirmLoading={assess.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && setError(null)}
    >
      <Typography.Paragraph type="secondary">
        Keep the reported values to confirm them. A changed value recalculates the priority of the
        work order for this breakdown.
      </Typography.Paragraph>
      {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}
      <Form<Ratings>
        form={form}
        layout="vertical"
        initialValues={report.ratings}
        onFinish={(values) => assess.mutate(values)}
      >
        {FIELDS.map(({ key, label }) => (
          <Form.Item key={key} label={label} name={key} rules={[{ required: true }]}>
            <Select
              options={([1, 2, 3, 4, 5] as Rating[]).map((value) => ({
                value,
                label: rating(key, value),
              }))}
            />
          </Form.Item>
        ))}
      </Form>
    </Modal>
  )
}
