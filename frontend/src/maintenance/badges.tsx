import { Flex, Typography } from 'antd'
import { StatusPill } from '../admin/ui/StatusPill'
import { DUE_STATE, formatDay, type Schedule } from './maintenanceApi'

export function DueStateBadge({ schedule }: { schedule: Pick<Schedule, 'dueState'> }) {
  const { label, tone } = DUE_STATE[schedule.dueState]
  return <StatusPill tone={tone} label={label} />
}

/** The next due date, and how late the work is once the grace period has passed. */
export function NextDue({ schedule }: { schedule: Schedule }) {
  return (
    <Flex vertical gap={0}>
      <span>{formatDay(schedule.nextDueDate)}</span>
      {schedule.dueState === 'OVERDUE' ? (
        <Typography.Text type="danger" style={{ fontSize: 12 }}>
          {schedule.overdueDays === 0
            ? 'Overdue since today'
            : `Overdue by ${schedule.overdueDays} ${schedule.overdueDays === 1 ? 'day' : 'days'}`}
        </Typography.Text>
      ) : (
        schedule.active && (
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            Work order on {formatDay(schedule.workOrderDate)}
          </Typography.Text>
        )
      )}
    </Flex>
  )
}
