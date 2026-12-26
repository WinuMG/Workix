import { StatusPill } from '../admin/ui/StatusPill'
import {
  ACTION_STATUS,
  STATUS,
  type CapaActionStatus,
  type InvestigationStatus,
} from './investigationsApi'

export function InvestigationStatusBadge({ status }: { status: InvestigationStatus }) {
  return <StatusPill tone={STATUS[status].tone} label={STATUS[status].label} />
}

export function ActionStatusBadge({ status }: { status: CapaActionStatus }) {
  return <StatusPill tone={ACTION_STATUS[status].tone} label={ACTION_STATUS[status].label} />
}

export function OverduePill() {
  return <StatusPill tone="critical" label="Overdue" />
}
