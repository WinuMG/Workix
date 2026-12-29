import {
  CheckCircleOutlined,
  EditOutlined,
  FieldTimeOutlined,
  PlusOutlined,
  ScissorOutlined,
} from '../admin/ui/icons'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import {
  Button,
  DatePicker,
  Empty,
  Flex,
  Select,
  Table,
  Tooltip,
  Typography,
  type TableColumnsType,
} from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import { useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { formatDateTime, sortParam } from '../admin/format'
import { ListCard } from '../admin/ui/ListCard'
import { PageHeader } from '../admin/ui/PageHeader'
import { StatusPill } from '../admin/ui/StatusPill'
import { Permission } from '../auth/permissions'
import { PermissionButton } from '../auth/PermissionButton'
import { usePermission } from '../auth/useAuth'
import { AssetCode } from '../equipment/badges'
import { EquipmentSelect } from '../workorders/EquipmentSelect'
import { WorkOrderNumber } from '../workorders/badges'
import { CloseDowntimeDialog, DowntimeFormDialog, SplitDowntimeDialog } from './DowntimeDialogs'
import {
  downtimeApi,
  formatDuration,
  IMPACT,
  REASON_LABEL,
  REASONS,
  type DowntimeEvent,
  type DowntimeFilter,
  type DowntimeReason,
} from './downtimeApi'

/** URL parameters that are filters (the page number resets when one of them changes). */
const FILTERS = ['equipmentId', 'state', 'reason', 'from', 'to'] as const

const DATE = 'YYYY-MM-DD'

type Dialog = { kind: 'record' } | { kind: 'edit' | 'close' | 'split'; event: DowntimeEvent }

/**
 * Equipment downtime (US-06.2, sub-task 06.2.3): every period a machine could not run, latest first, with what
 * caused it and what it cost production. Open events show how long the machine has been down so far.
 */
export function DowntimeListPage() {
  const [params, setParams] = useSearchParams()
  const [dialog, setDialog] = useState<Dialog | null>(null)
  const canManage = usePermission(Permission.DOWNTIME_MANAGE)
  const canSeeEquipment = usePermission(Permission.EQUIPMENT_READ)
  const canSeeWorkOrders = usePermission(Permission.WORK_ORDER_READ)

  const state = params.get('state') ?? undefined
  const from = params.get('from') ?? undefined
  const to = params.get('to') ?? undefined
  const filter: DowntimeFilter = {
    equipmentId: params.get('equipmentId') ?? undefined,
    open: state === 'open' ? true : state === 'closed' ? false : undefined,
    reason: params.getAll('reason') as DowntimeReason[],
    // Whole days in the user's time zone: from the start of the first to the end of the last.
    from: from ? dayjs(from, DATE).startOf('day').toISOString() : undefined,
    to: to ? dayjs(to, DATE).add(1, 'day').startOf('day').toISOString() : undefined,
    page: Number(params.get('page') ?? 0),
    size: Number(params.get('size') ?? 20),
    sort: params.get('sort') ?? undefined,
  }

  const downtime = useQuery({
    queryKey: ['downtime', filter],
    queryFn: () => downtimeApi.list(filter),
    placeholderData: keepPreviousData,
  })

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

  const columns: TableColumnsType<DowntimeEvent> = [
    {
      title: 'Equipment',
      key: 'equipment',
      render: (_, event) =>
        event.equipment ? (
          <Flex gap={8} align="center" wrap style={{ minWidth: 200 }}>
            <AssetCode code={event.equipment.assetCode} />
            {canSeeEquipment ? (
              <Link to={`/equipment/${event.equipment.id}`}>{event.equipment.name}</Link>
            ) : (
              event.equipment.name
            )}
          </Flex>
        ) : (
          '–'
        ),
    },
    {
      title: 'Period',
      dataIndex: 'startedAt',
      key: 'startedAt',
      sorter: true,
      sortOrder: sortOrder(filter.sort, 'startedAt'),
      render: (_, event) => (
        <Flex vertical gap={2}>
          <span>{formatDateTime(event.startedAt)}</span>
          {event.open ? (
            <span>
              <StatusPill tone="critical" label="Still down" />
            </span>
          ) : (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              to {formatDateTime(event.endedAt)}
            </Typography.Text>
          )}
        </Flex>
      ),
    },
    {
      title: 'Duration',
      dataIndex: 'durationMinutes',
      key: 'duration',
      render: (minutes: number, event) => (
        <Typography.Text strong={event.open}>
          {formatDuration(minutes)}
          {event.open && ' so far'}
        </Typography.Text>
      ),
    },
    {
      title: 'Reason',
      dataIndex: 'reason',
      key: 'reason',
      render: (reason: DowntimeReason, event) => (
        <Flex vertical gap={2} style={{ maxWidth: 260 }}>
          <span>
            {REASON_LABEL[reason]}
            {event.planned && <Typography.Text type="secondary"> · planned</Typography.Text>}
          </span>
          {event.notes && (
            <Typography.Text
              type="secondary"
              ellipsis={{ tooltip: event.notes }}
              style={{ fontSize: 13 }}
            >
              {event.notes}
            </Typography.Text>
          )}
        </Flex>
      ),
    },
    {
      title: 'Production impact',
      key: 'impact',
      render: (_, event) => (
        <Flex vertical gap={2}>
          <span>
            <StatusPill
              tone={IMPACT[event.productionImpact].tone}
              label={IMPACT[event.productionImpact].label}
            />
          </span>
          {event.lostProduction !== null && (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              {event.lostProduction} units lost
            </Typography.Text>
          )}
        </Flex>
      ),
    },
    {
      title: 'Linked to',
      key: 'links',
      render: (_, event) =>
        event.workOrder || event.failureReport ? (
          <Flex gap={6} wrap>
            {event.failureReport && <WorkOrderNumber label={event.failureReport.numberLabel} />}
            {event.workOrder &&
              (canSeeWorkOrders ? (
                <Link to={`/work-orders/${event.workOrder.id}`}>
                  <WorkOrderNumber label={event.workOrder.numberLabel} />
                </Link>
              ) : (
                <WorkOrderNumber label={event.workOrder.numberLabel} />
              ))}
          </Flex>
        ) : (
          <Typography.Text type="secondary">–</Typography.Text>
        ),
    },
  ]
  if (canManage) {
    columns.push({
      title: 'Actions',
      key: 'actions',
      align: 'right',
      render: (_, event) => (
        <Flex gap={4} justify="flex-end">
          {event.open && (
            <Button
              size="small"
              icon={<CheckCircleOutlined />}
              onClick={() => setDialog({ kind: 'close', event })}
            >
              Close
            </Button>
          )}
          <Tooltip title="Split in two">
            <Button
              size="small"
              aria-label="Split"
              icon={<ScissorOutlined />}
              onClick={() => setDialog({ kind: 'split', event })}
            />
          </Tooltip>
          <Tooltip title="Correct">
            <Button
              size="small"
              aria-label="Correct"
              icon={<EditOutlined />}
              onClick={() => setDialog({ kind: 'edit', event })}
            />
          </Tooltip>
        </Flex>
      ),
    })
  }

  const recordButton = (
    <PermissionButton
      permission={Permission.DOWNTIME_MANAGE}
      whenDenied="hide"
      type="primary"
      icon={<PlusOutlined />}
      onClick={() => setDialog({ kind: 'record' })}
    >
      Record downtime
    </PermissionButton>
  )

  const range: [Dayjs | null, Dayjs | null] = [
    from ? dayjs(from, DATE) : null,
    to ? dayjs(to, DATE) : null,
  ]

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<FieldTimeOutlined />}
        title="Downtime"
        description="Every period a machine could not run, without gaps or overlaps, so availability and reliability figures can be trusted."
        actions={recordButton}
      />

      <ListCard
        toolbar={
          <Flex gap={8} wrap align="center">
            {canSeeEquipment && (
              <EquipmentSelect
                aria-label="Equipment"
                placeholder="Any equipment"
                allowClear
                style={{ width: 240 }}
                value={filter.equipmentId}
                onChange={(equipmentId) => update({ equipmentId })}
              />
            )}
            <Select
              aria-label="State"
              placeholder="Open and closed"
              allowClear
              style={{ width: 170 }}
              value={state}
              options={[
                { value: 'open', label: 'Still down' },
                { value: 'closed', label: 'Ended' },
              ]}
              onChange={(value?: string) => update({ state: value })}
            />
            <Select
              aria-label="Reason"
              mode="multiple"
              placeholder="Any reason"
              allowClear
              maxTagCount="responsive"
              style={{ width: 240 }}
              value={filter.reason}
              options={REASONS.map((reason) => ({ value: reason.value, label: reason.label }))}
              onChange={(reason: DowntimeReason[]) => update({ reason })}
            />
            <DatePicker.RangePicker
              aria-label="Between"
              placeholder={['From', 'To']}
              allowEmpty={[true, true]}
              format={DATE}
              value={range}
              onChange={(dates) =>
                update({ from: dates?.[0]?.format(DATE), to: dates?.[1]?.format(DATE) })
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
        <Table<DowntimeEvent>
          rowKey="id"
          columns={columns}
          dataSource={downtime.data?.content}
          loading={downtime.isFetching}
          scroll={{ x: 'max-content' }}
          locale={{
            emptyText: (
              <Empty
                image={<FieldTimeOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
                description={
                  filtered ? 'No downtime matches these filters.' : 'No downtime recorded yet.'
                }
                style={{ padding: 24 }}
              />
            ),
          }}
          pagination={{
            current: (filter.page ?? 0) + 1,
            pageSize: filter.size,
            total: downtime.data?.totalElements,
            showSizeChanger: true,
            showTotal: (total) => `${total} ${total === 1 ? 'event' : 'events'}`,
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

      <DowntimeFormDialog open={dialog?.kind === 'record'} onClose={() => setDialog(null)} />
      {dialog && dialog.kind !== 'record' && (
        <>
          <DowntimeFormDialog
            event={dialog.event}
            open={dialog.kind === 'edit'}
            onClose={() => setDialog(null)}
          />
          <CloseDowntimeDialog
            event={dialog.event}
            open={dialog.kind === 'close'}
            onClose={() => setDialog(null)}
          />
          <SplitDowntimeDialog
            event={dialog.event}
            open={dialog.kind === 'split'}
            onClose={() => setDialog(null)}
          />
        </>
      )}
    </Flex>
  )
}

/** The table's sort arrow for a column; without a `sort` parameter the list is latest first. */
function sortOrder(sort: string | undefined, field: string): 'ascend' | 'descend' | null {
  if (!sort?.startsWith(field + ',')) {
    return sort === undefined && field === 'startedAt' ? 'descend' : null
  }
  return sort.endsWith(',desc') ? 'descend' : 'ascend'
}
