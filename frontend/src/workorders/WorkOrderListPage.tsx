import { PlusOutlined, ToolOutlined } from '@ant-design/icons'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import {
  Button,
  Checkbox,
  DatePicker,
  Empty,
  Flex,
  Input,
  Select,
  Table,
  Typography,
  type TableColumnsType,
} from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { sortParam } from '../admin/format'
import { ListCard } from '../admin/ui/ListCard'
import { PageHeader } from '../admin/ui/PageHeader'
import { Permission } from '../auth/permissions'
import { PermissionButton } from '../auth/PermissionButton'
import { useAuth, usePermission } from '../auth/useAuth'
import { PriorityBadge, WorkOrderNumber, WorkOrderStatusBadge } from './badges'
import { EquipmentSelect } from './EquipmentSelect'
import { technicianOptions, useTechnicians } from './useTechnicians'
import {
  isOverdue,
  personName,
  PRIORITIES,
  PRIORITY,
  STATUS,
  STATUSES,
  TYPE,
  UNFINISHED,
  workOrdersApi,
  type WorkOrderFilter,
  type WorkOrderPriority,
  type WorkOrderStatus,
  type WorkOrderSummary,
  type WorkOrderType,
} from './workOrdersApi'

/** URL parameters that are filters (the page number resets when one of them changes). */
const FILTERS = [
  'q',
  'status',
  'priority',
  'type',
  'equipmentId',
  'technicianId',
  'dueFrom',
  'dueTo',
] as const

const DATE = 'YYYY-MM-DD'
const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })

/**
 * The work order list (US-05.1, sub-task 05.1.3): the most urgent work first (priority class, then score, then due
 * date, then creation time, FR-07). Filters live in the address, so going back from an order returns to the same
 * list.
 */
export function WorkOrderListPage() {
  const navigate = useNavigate()
  const { user } = useAuth()
  const canManage = usePermission(Permission.WORK_ORDER_MANAGE)
  // The equipment filter searches the equipment registry, which needs its own permission.
  const canSeeEquipment = usePermission(Permission.EQUIPMENT_READ)
  const [params, setParams] = useSearchParams()
  const technicians = useTechnicians(canManage)

  const statuses = params.getAll('status') as WorkOrderStatus[]
  const filter: WorkOrderFilter = {
    q: params.get('q') ?? undefined,
    status: statuses.length > 0 ? statuses : UNFINISHED,
    priority: params.getAll('priority') as WorkOrderPriority[],
    type: params.getAll('type') as WorkOrderType[],
    equipmentId: params.get('equipmentId') ?? undefined,
    technicianId: params.get('technicianId') ?? undefined,
    dueFrom: params.get('dueFrom') ?? undefined,
    dueTo: params.get('dueTo') ?? undefined,
    page: Number(params.get('page') ?? 0),
    size: Number(params.get('size') ?? 20),
    sort: params.get('sort') ?? undefined,
  }

  const workOrders = useQuery({
    queryKey: ['work-orders', filter],
    queryFn: () => workOrdersApi.list(filter),
    placeholderData: keepPreviousData,
  })

  /** Sets or removes URL parameters; changing a filter goes back to the first page. */
  const update = (changes: Record<string, string | string[] | undefined>) => {
    setParams((previous) => {
      const next = new URLSearchParams(previous)
      for (const [key, value] of Object.entries(changes)) {
        next.delete(key)
        for (const item of value === undefined ? [] : [value].flat()) {
          if (item !== '') {
            next.append(key, item)
          }
        }
      }
      if (Object.keys(changes).some((key) => (FILTERS as readonly string[]).includes(key))) {
        next.delete('page')
      }
      return next
    })
  }

  const filtered = FILTERS.some((key) => params.has(key))
  const mine = user !== null && filter.technicianId === user.id

  const columns: TableColumnsType<WorkOrderSummary> = [
    {
      title: 'Work order',
      dataIndex: 'title',
      key: 'title',
      render: (title: string, order) => (
        <Flex vertical gap={2} style={{ minWidth: 240 }}>
          <Flex gap={8} align="center" wrap>
            <WorkOrderNumber label={order.numberLabel} />
            <Link to={`/work-orders/${order.id}`} onClick={(event) => event.stopPropagation()}>
              <Typography.Text strong>{title}</Typography.Text>
            </Link>
          </Flex>
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            {TYPE[order.type].label}
            {order.equipment ? ` · ${order.equipment.assetCode} ${order.equipment.name}` : ''}
          </Typography.Text>
        </Flex>
      ),
    },
    {
      title: 'Priority',
      dataIndex: 'priority',
      key: 'priority',
      sorter: true,
      sortOrder: sortOrder(filter.sort, 'priority'),
      render: (priority: WorkOrderPriority, order) => (
        <PriorityBadge priority={priority} score={order.priorityScore} />
      ),
    },
    {
      title: 'Status',
      dataIndex: 'status',
      key: 'status',
      render: (status: WorkOrderStatus) => <WorkOrderStatusBadge status={status} />,
    },
    {
      title: 'Lead technician',
      key: 'leadTechnician',
      render: (_, order) =>
        order.leadTechnician ? (
          personName(order.leadTechnician)
        ) : (
          <Typography.Text type="secondary">Not assigned</Typography.Text>
        ),
    },
    {
      title: 'Due',
      dataIndex: 'dueDate',
      key: 'dueDate',
      sorter: true,
      sortOrder: sortOrder(filter.sort, 'dueDate'),
      render: (dueDate: string | null, order) =>
        dueDate ? (
          <Flex vertical gap={0}>
            <span>{dateFormat.format(dayjs(dueDate, DATE).toDate())}</span>
            {isOverdue(order) && (
              <Typography.Text type="danger" style={{ fontSize: 12 }}>
                Overdue
              </Typography.Text>
            )}
          </Flex>
        ) : (
          <Typography.Text type="secondary">–</Typography.Text>
        ),
    },
    {
      title: 'Created',
      dataIndex: 'createdAt',
      key: 'createdAt',
      sorter: true,
      sortOrder: sortOrder(filter.sort, 'createdAt'),
      render: (createdAt: string) => dateFormat.format(new Date(createdAt)),
    },
  ]

  const newWorkOrder = (
    <PermissionButton
      permission={Permission.WORK_ORDER_MANAGE}
      whenDenied="hide"
      type="primary"
      icon={<PlusOutlined />}
      onClick={() => navigate('/work-orders/new')}
    >
      New work order
    </PermissionButton>
  )

  const dueRange: [Dayjs | null, Dayjs | null] = [
    filter.dueFrom ? dayjs(filter.dueFrom, DATE) : null,
    filter.dueTo ? dayjs(filter.dueTo, DATE) : null,
  ]

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<ToolOutlined />}
        title="Work orders"
        description="Every job the maintenance team has to do, the most urgent first: by priority, then score, then due date."
        actions={newWorkOrder}
      />

      <ListCard
        toolbar={
          <Flex gap={8} wrap align="center">
            <Input.Search
              key={params.get('q') ?? ''}
              defaultValue={filter.q}
              placeholder="Search title or number (WO-000042)"
              allowClear
              aria-label="Search work orders"
              style={{ width: 280 }}
              onSearch={(q) => update({ q: q.trim() || undefined })}
            />
            <Select
              aria-label="Status"
              mode="multiple"
              placeholder="Unfinished"
              allowClear
              maxTagCount="responsive"
              style={{ width: 200 }}
              value={statuses}
              options={STATUSES.map((value) => ({ value, label: STATUS[value].label }))}
              onChange={(status: WorkOrderStatus[]) => update({ status })}
            />
            <Select
              aria-label="Priority"
              mode="multiple"
              placeholder="Any priority"
              allowClear
              maxTagCount="responsive"
              style={{ width: 180 }}
              value={filter.priority}
              options={PRIORITIES.map((value) => ({ value, label: PRIORITY[value].label }))}
              onChange={(priority: WorkOrderPriority[]) => update({ priority })}
            />
            <Select
              aria-label="Type"
              mode="multiple"
              placeholder="Any type"
              allowClear
              style={{ width: 170 }}
              value={filter.type}
              options={(['CORRECTIVE', 'PREVENTIVE'] as const).map((value) => ({
                value,
                label: TYPE[value].label,
              }))}
              onChange={(type: WorkOrderType[]) => update({ type })}
            />
            {canSeeEquipment && (
              <EquipmentSelect
                aria-label="Equipment"
                placeholder="Any equipment"
                allowClear
                style={{ width: 220 }}
                value={filter.equipmentId}
                onChange={(equipmentId) => update({ equipmentId })}
              />
            )}
            {canManage && (
              <Select
                aria-label="Technician"
                placeholder="Any technician"
                allowClear
                showSearch={{ optionFilterProp: 'label' }}
                style={{ width: 220 }}
                value={filter.technicianId}
                options={technicianOptions(technicians.data ?? [])}
                onChange={(technicianId?: string) => update({ technicianId })}
              />
            )}
            {user && !canManage && (
              <Checkbox
                checked={mine}
                onChange={(event) =>
                  update({ technicianId: event.target.checked ? user.id : undefined })
                }
              >
                Assigned to me
              </Checkbox>
            )}
            <DatePicker.RangePicker
              aria-label="Due between"
              placeholder={['Due from', 'Due to']}
              allowEmpty={[true, true]}
              format={DATE}
              value={dueRange}
              onChange={(range) =>
                update({
                  dueFrom: range?.[0]?.format(DATE),
                  dueTo: range?.[1]?.format(DATE),
                })
              }
            />
            {filtered && (
              <Button
                type="link"
                onClick={() => update(Object.fromEntries(FILTERS.map((key) => [key, undefined])))}
              >
                Clear filters
              </Button>
            )}
          </Flex>
        }
      >
        <Table<WorkOrderSummary>
          rowKey="id"
          columns={columns}
          dataSource={workOrders.data?.content}
          loading={workOrders.isFetching}
          scroll={{ x: 'max-content' }}
          onRow={(order) => ({
            onClick: () => navigate(`/work-orders/${order.id}`),
            style: { cursor: 'pointer' },
          })}
          locale={{
            emptyText: (
              <Empty
                image={<ToolOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
                description={
                  filtered ? 'No work orders match these filters.' : 'No unfinished work orders.'
                }
                style={{ padding: 24 }}
              >
                {!filtered && newWorkOrder}
              </Empty>
            ),
          }}
          pagination={{
            current: (filter.page ?? 0) + 1,
            pageSize: filter.size,
            total: workOrders.data?.totalElements,
            showSizeChanger: true,
            showTotal: (total) => `${total} ${total === 1 ? 'work order' : 'work orders'}`,
            style: { marginInline: 16 },
          }}
          onChange={(pagination, _filters, sorter) => {
            const single = Array.isArray(sorter) ? sorter[0] : sorter
            update({
              page: String((pagination.current ?? 1) - 1),
              size: String(pagination.pageSize ?? 20),
              sort: sortParam(single?.field, single?.order),
            })
          }}
        />
      </ListCard>
    </Flex>
  )
}

/**
 * The table's sort arrow for a column, from the `sort` URL parameter. Without one the list is in priority order,
 * highest first.
 */
function sortOrder(sort: string | undefined, field: string): 'ascend' | 'descend' | null {
  if (!sort?.startsWith(field + ',')) {
    return sort === undefined && field === 'priority' ? 'descend' : null
  }
  return sort.endsWith(',desc') ? 'descend' : 'ascend'
}
