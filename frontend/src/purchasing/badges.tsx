import { StatusPill } from '../admin/ui/StatusPill'
import { WorkOrderNumber } from '../workorders/badges'
import { STATUS, type PurchaseRequestStatus } from './purchasingApi'

export function PurchaseStatusBadge({ status }: { status: PurchaseRequestStatus }) {
  const { label, tone } = STATUS[status]
  return <StatusPill tone={tone} label={label} />
}

/** A purchase request's number, looking like every other record number. */
export { WorkOrderNumber as PurchaseRequestNumber }
