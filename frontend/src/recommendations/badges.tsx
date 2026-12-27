import { StatusPill } from '../admin/ui/StatusPill'
import { PRIORITY, type WorkOrderPriority } from '../workorders/workOrdersApi'
import {
  OUTCOME,
  STATUS,
  type RecommendationStatus,
  type ReviewOutcome,
} from './recommendationsApi'

export function RecommendationStatusBadge({ status }: { status: RecommendationStatus }) {
  return <StatusPill tone={STATUS[status].tone} label={STATUS[status].label} />
}

export function RecommendationPriorityBadge({ priority }: { priority: WorkOrderPriority }) {
  return <StatusPill tone={PRIORITY[priority].tone} label={PRIORITY[priority].label} />
}

export function OutcomeBadge({ outcome }: { outcome: ReviewOutcome }) {
  return <StatusPill tone={OUTCOME[outcome].tone} label={OUTCOME[outcome].label} />
}
