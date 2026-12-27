import { StatusPill } from '../admin/ui/StatusPill'
import { PRIORITY, type WorkOrderPriority } from '../workorders/workOrdersApi'
import { STATUS, type RecommendationStatus } from './recommendationsApi'

export function RecommendationStatusBadge({ status }: { status: RecommendationStatus }) {
  return <StatusPill tone={STATUS[status].tone} label={STATUS[status].label} />
}

export function RecommendationPriorityBadge({ priority }: { priority: WorkOrderPriority }) {
  return <StatusPill tone={PRIORITY[priority].tone} label={PRIORITY[priority].label} />
}
