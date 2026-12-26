import { Flex, Typography } from 'antd'
import { StatusPill } from '../admin/ui/StatusPill'
import { formatMeter } from '../equipment/meterFormat'
import { DUE_STATE, formatDay, type Schedule } from './maintenanceApi'

export function DueStateBadge({ schedule }: { schedule: Pick<Schedule, 'dueState'> }) {
  const { label, tone } = DUE_STATE[schedule.dueState]
  return <StatusPill tone={tone} label={label} />
}

/** The next due date, and how late the work is once the grace period has passed. */
export function NextDue({ schedule }: { schedule: Schedule }) {
  return (
    <Flex vertical gap={0}>
      <span>
        {schedule.nextDueReading !== null && 'About '}
        {formatDay(schedule.nextDueDate)}
      </span>
      {schedule.nextDueReading !== null && schedule.remainingHours !== null && (
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          At {formatMeter(schedule.nextDueReading)},{' '}
          {schedule.remainingHours > 0
            ? `${formatMeter(schedule.remainingHours)} to go`
            : 'reached'}
        </Typography.Text>
      )}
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
