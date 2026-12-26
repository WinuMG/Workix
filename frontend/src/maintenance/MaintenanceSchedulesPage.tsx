import { CalendarOutlined, PlusOutlined } from '@ant-design/icons'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import {
  Button,
  Empty,
  Flex,
  Input,
  Segmented,
  Select,
  Table,
  Tabs,
  Typography,
  type TableColumnsType,
} from 'antd'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { clickableRow } from '../admin/ui/clickableRow'
import { ListCard } from '../admin/ui/ListCard'
import { PageHeader } from '../admin/ui/PageHeader'
import { WorkOrderNumber, WorkOrderStatusBadge } from '../workorders/badges'
import { EquipmentSelect } from '../workorders/EquipmentSelect'
import { DueStateBadge, NextDue } from './badges'
import { intervalLabel, maintenanceApi, type Schedule } from './maintenanceApi'

type View = 'due' | 'all'

/** How far ahead the "Upcoming and overdue" view looks, in days. */
const WINDOWS = [7, 30, 90] as const

const columns: TableColumnsType<Schedule> = [
  {
    title: 'Schedule',
    dataIndex: 'title',
    key: 'title',
    render: (title: string, schedule) => (
      <Flex vertical gap={2} style={{ minWidth: 240 }}>
        <Link to={`/maintenance-plans/${schedule.id}`}>
          <Typography.Text strong>{title}</Typography.Text>
        </Link>
        <Typography.Text type="secondary" style={{ fontSize: 13 }}>
          {schedule.equipment
            ? `${schedule.equipment.assetCode} · ${schedule.equipment.name}`
            : 'Unknown equipment'}
          {schedule.needsLineShutdown ? ' · needs a line shutdown' : ''}
        </Typography.Text>
      </Flex>
    ),
  },
  {
    title: 'Interval',
    key: 'interval',
    render: (_, schedule) => intervalLabel(schedule.intervalValue, schedule.intervalUnit),
  },
  {
    title: 'Next due',
    dataIndex: 'nextDueDate',
    key: 'nextDueDate',
    render: (_, schedule) => <NextDue schedule={schedule} />,
  },
  {
    title: 'State',
    dataIndex: 'dueState',
    key: 'dueState',
    render: (_, schedule) => <DueStateBadge schedule={schedule} />,
  },
  {
    title: 'Work order',
    key: 'currentWorkOrder',
    render: (_, schedule) =>
      schedule.currentWorkOrder ? (
        <Flex gap={8} align="center" wrap>
          <Link to={`/work-orders/${schedule.currentWorkOrder.id}`}>
            <WorkOrderNumber label={schedule.currentWorkOrder.numberLabel} />
          </Link>
          <WorkOrderStatusBadge status={schedule.currentWorkOrder.status} />
        </Flex>
      ) : (
        <Typography.Text type="secondary">None yet</Typography.Text>
      ),
  },
]

/**
 * Preventive maintenance schedules (US-08.1, sub-task 08.1.2; US-08.2, sub-task 08.2.2). The first view is the
 * work that is coming up or late: overdue means the due date plus the grace period has passed and the work is not
 * completed. The second lists every schedule. The view and its filters live in the address.
 */
export function MaintenanceSchedulesPage() {
  const navigate = useNavigate()
  const [params, setParams] = useSearchParams()
  const view: View = params.get('view') === 'all' ? 'all' : 'due'
  const days = Number(params.get('days') ?? 30)
  const q = params.get('q') ?? undefined
  const equipmentId = params.get('equipmentId') ?? undefined
  const active = params.get('active')
  const pageIndex = Number(params.get('page') ?? 0)
  const size = Number(params.get('size') ?? 20)

  const schedules = useQuery({
    queryKey: ['maintenance-schedules', view, { days, q, equipmentId, active, pageIndex, size }],
    queryFn: () =>
      view === 'due'
        ? maintenanceApi.due(days, { page: pageIndex, size })
        : maintenanceApi.list({
            q,
            equipmentId,
            active: active === null ? undefined : active === 'true',
            page: pageIndex,
            size,
          }),
    placeholderData: keepPreviousData,
  })

  /** Sets or removes URL parameters; anything but the page number goes back to the first page. */
  const update = (changes: Record<string, string | undefined>) => {
    setParams((previous) => {
      const next = new URLSearchParams(previous)
      for (const [key, value] of Object.entries(changes)) {
        if (value === undefined || value === '') {
          next.delete(key)
        } else {
          next.set(key, value)
        }
      }
      if (!('page' in changes)) {
        next.delete('page')
      }
      return next
    })
  }

  const toolbar =
    view === 'due' ? (
      <Flex gap={12} wrap align="center">
        <Typography.Text type="secondary">Due within</Typography.Text>
        <Segmented
          aria-label="Due within"
          value={WINDOWS.includes(days as (typeof WINDOWS)[number]) ? days : 30}
          options={WINDOWS.map((value) => ({ value, label: `${value} days` }))}
          onChange={(value) => update({ days: String(value) })}
        />
        <Typography.Text type="secondary">Overdue work is always shown.</Typography.Text>
      </Flex>
    ) : (
      <Flex gap={8} wrap align="center">
        <Input.Search
          key={q ?? ''}
          defaultValue={q}
          placeholder="Search the title"
          allowClear
          aria-label="Search schedules"
          style={{ width: 260 }}
          onSearch={(value) => update({ q: value.trim() || undefined })}
        />
        <EquipmentSelect
          aria-label="Equipment"
          placeholder="Any equipment"
          allowClear
          style={{ width: 240 }}
          value={equipmentId}
          onChange={(value) => update({ equipmentId: value })}
        />
        <Select
          aria-label="Active"
          style={{ width: 160 }}
          value={active ?? 'any'}
          options={[
            { value: 'any', label: 'Active and paused' },
            { value: 'true', label: 'Active' },
            { value: 'false', label: 'Paused' },
          ]}
          onChange={(value: string) => update({ active: value === 'any' ? undefined : value })}
        />
      </Flex>
    )

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<CalendarOutlined />}
        title="Maintenance plans"
        description="Preventive maintenance schedules. Each one creates its work order, with the checklist, a few days before the work is due."
        actions={
          <Button
            type="primary"
            icon={<PlusOutlined />}
            onClick={() => navigate('/maintenance-plans/new')}
          >
            New schedule
          </Button>
        }
      />

      <Tabs
        activeKey={view}
        onChange={(key) =>
          setParams(key === 'all' ? new URLSearchParams({ view: 'all' }) : new URLSearchParams())
        }
        items={[
          { key: 'due', label: 'Upcoming and overdue' },
          { key: 'all', label: 'All schedules' },
        ]}
      />

      <ListCard toolbar={toolbar}>
        <Table<Schedule>
          rowKey="id"
          columns={columns}
          dataSource={schedules.data?.content}
          loading={schedules.isFetching}
          scroll={{ x: 'max-content' }}
          onRow={clickableRow((schedule) => navigate(`/maintenance-plans/${schedule.id}`))}
          locale={{
            emptyText: (
              <Empty
                description={
                  view === 'due'
                    ? `Nothing is due in the next ${days} days, and nothing is overdue.`
                    : 'No schedules yet. Create one for each recurring job.'
                }
              />
            ),
          }}
          pagination={{
            current: pageIndex + 1,
            pageSize: size,
            total: schedules.data?.totalElements ?? 0,
            showSizeChanger: true,
            onChange: (current, pageSize) =>
              update({
                page: String(current - 1),
                size: pageSize === 20 ? undefined : String(pageSize),
              }),
          }}
        />
      </ListCard>
    </Flex>
  )
}
