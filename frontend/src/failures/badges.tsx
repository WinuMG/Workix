import { StatusPill } from '../admin/ui/StatusPill'
import { REPORT_STATUS, type FailureReportStatus } from './failuresApi'

export function FailureStatusBadge({ status }: { status: FailureReportStatus }) {
  const { label, tone } = REPORT_STATUS[status]
  return <StatusPill tone={tone} label={label} />
}
