import { Tooltip } from 'antd'
import { StatusPill } from '../admin/ui/StatusPill'
import { PRIORITY, STATUS, type WorkOrderPriority, type WorkOrderStatus } from './workOrdersApi'

export function WorkOrderStatusBadge({ status }: { status: WorkOrderStatus }) {
  const { label, tone } = STATUS[status]
  return <StatusPill tone={tone} label={label} />
}

/** The priority class, with the calculated score next to it once the priority engine has one. */
export function PriorityBadge({
  priority,
  score,
}: {
  priority: WorkOrderPriority
  score?: number | null
}) {
  const { label, tone } = PRIORITY[priority]
  const scored = score !== null && score !== undefined
  return (
    <Tooltip title={scored ? `Priority score ${score.toFixed(2)} of 5` : 'Not scored yet'}>
      <span>
        <StatusPill tone={tone} label={scored ? `${label} · ${score.toFixed(2)}` : label} />
      </span>
    </Tooltip>
  )
}

/** A work order number as a small monospace chip, the way it is written on job cards. */
export function WorkOrderNumber({ label }: { label: string }) {
  return (
    <span
      style={{
        fontFamily: "ui-monospace, SFMono-Regular, Menlo, Consolas, 'Courier New', monospace",
        fontSize: 12.5,
        letterSpacing: 0.4,
        padding: '2px 8px',
        borderRadius: 6,
        background: 'rgba(31, 111, 139, 0.10)',
        color: '#1a5d75',
        whiteSpace: 'nowrap',
      }}
    >
      {label}
    </span>
  )
}
