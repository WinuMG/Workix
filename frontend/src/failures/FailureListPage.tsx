import {
  AlertOutlined,
  CheckCircleOutlined,
  LockOutlined,
  ToolOutlined,
  WarningOutlined,
} from '../admin/ui/icons'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Button, Empty, Flex, Select, Table, Typography, type TableColumnsType } from 'antd'
import type { ReactNode } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { formatDateTime, sortParam } from '../admin/format'
import { clickableRow } from '../admin/ui/clickableRow'
import { ListCard } from '../admin/ui/ListCard'
import { PageHeader } from '../admin/ui/PageHeader'
import { StatRow, StatTile } from '../admin/ui/StatTile'
import { Permission } from '../auth/permissions'
import { PermissionButton } from '../auth/PermissionButton'
import { usePermission } from '../auth/useAuth'
import { WorkOrderNumber } from '../workorders/badges'
import { EquipmentSelect } from '../workorders/EquipmentSelect'
import { FailureStatusBadge } from './badges'
import {
  CATEGORIES,
  CATEGORY_LABEL,
  failuresApi,
  REPORT_STATUS,
  REPORT_STATUSES,
  type FailureCategory,
  type FailureFilter,
  type FailureReport,
  type FailureReportStatus,
} from './failuresApi'

/** URL parameters that are filters (the page number resets when one of them changes). */
const FILTERS = ['status', 'category', 'equipmentId'] as const

const TILE_ICON: Record<FailureReportStatus, ReactNode> = {
  REPORTED: <WarningOutlined />,
  IN_REPAIR: <ToolOutlined />,
  RESOLVED: <CheckCircleOutlined />,
  CLOSED: <LockOutlined />,
}

/**
 * Every reported breakdown and how far its repair is (US-06.3, sub-task 06.3.2), newest first. The tiles count each
 * status and filter the list. Filters live in the address, so going back from a report returns to the same list.
 */
export function FailureListPage() {
  const navigate = useNavigate()
  const canSeeEquipment = usePermission(Permission.EQUIPMENT_READ)
  const [params, setParams] = useSearchParams()

  const filter: FailureFilter = {
    status: params.getAll('status') as FailureReportStatus[],
    category: params.getAll('category') as FailureCategory[],
    equipmentId: params.get('equipmentId') ?? undefined,
    page: Number(params.get('page') ?? 0),
    size: Number(params.get('size') ?? 20),
    sort: params.get('sort') ?? undefined,
  }
  const reports = useQuery({
    queryKey: ['failures', 'list', filter],
    queryFn: () => failuresApi.list(filter),
    placeholderData: keepPreviousData,
    // Statuses follow the work orders, so a list seen before may be out of date.
    staleTime: 0,
  })

  /** Sets or removes URL parameters; changing a filter goes back to the first page. */
  const update = (changes: Record<string, string | string[] | undefined>) => {
    setParams((previous) => {
      const next = new URLSearchParams(previous)
      for (const [key, value] of Object.entries(changes)) {
        next.delete(key)
        for (const item of value === undefined ? [] : [value].flat()) {
          next.append(key, item)
        }
      }
      if (Object.keys(changes).some((key) => (FILTERS as readonly string[]).includes(key))) {
        next.delete('page')
      }
      return next
    })
  }
  const filtered = FILTERS.some((key) => params.has(key))

  const columns: TableColumnsType<FailureReport> = [
    {
      title: 'Breakdown',
      key: 'breakdown',
      render: (_, report) => (
        <Flex vertical gap={2} style={{ minWidth: 240, maxWidth: 460 }}>
          <Flex gap={8} align="center">
            <WorkOrderNumber label={report.numberLabel} />
            <Link to={`/failures/${report.id}`} style={{ minWidth: 0 }}>
              <Typography.Text strong ellipsis>
                {report.symptoms}
              </Typography.Text>
            </Link>
          </Flex>
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            {CATEGORY_LABEL[report.category]}
            {report.equipment ? ` · ${report.equipment.assetCode} ${report.equipment.name}` : ''}
          </Typography.Text>
        </Flex>
      ),
    },
    {
      title: 'Status',
      dataIndex: 'status',
      key: 'status',
      render: (status: FailureReportStatus, report) => (
        <Flex vertical gap={2} align="flex-start">
          <FailureStatusBadge status={status} />
          {report.investigation === 'OPEN' && (
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              Needs an investigation
            </Typography.Text>
          )}
        </Flex>
      ),
    },
    {
      title: 'Work order',
      key: 'workOrder',
      render: (_, report) =>
        report.workOrder ? <WorkOrderNumber label={report.workOrder.numberLabel} /> : '–',
    },
    {
      title: 'Failed at',
      dataIndex: 'failedAt',
      key: 'failedAt',
      sorter: true,
      sortOrder: filter.sort?.startsWith('failedAt,')
        ? filter.sort.endsWith(',desc')
          ? 'descend'
          : 'ascend'
        : null,
      render: (failedAt: string) => formatDateTime(failedAt),
    },
  ]

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<AlertOutlined />}
        title="Failures"
        description="Every reported breakdown and how far its repair is. The status follows the work order."
        actions={
          <PermissionButton
            permission={Permission.BREAKDOWN_REPORT}
            whenDenied="hide"
            type="primary"
            icon={<AlertOutlined />}
            onClick={() => navigate('/breakdowns/new')}
          >
            Report breakdown
          </PermissionButton>
        }
      />

      <StatRow>
        {REPORT_STATUSES.map((status) => (
          <StatusTile
            key={status}
            status={status}
            active={filter.status?.length === 1 && filter.status[0] === status}
            onToggle={(on) => update({ status: on ? status : undefined })}
          />
        ))}
      </StatRow>

      <ListCard
        toolbar={
          <Flex gap={8} wrap align="center">
            <Select
              aria-label="Status"
              mode="multiple"
              placeholder="Any status"
              allowClear
              maxTagCount="responsive"
              style={{ width: 200 }}
              value={filter.status}
              options={REPORT_STATUSES.map((value) => ({
                value,
                label: REPORT_STATUS[value].label,
              }))}
              onChange={(status: FailureReportStatus[]) => update({ status })}
            />
            <Select
              aria-label="Category"
              mode="multiple"
              placeholder="Any category"
              allowClear
              maxTagCount="responsive"
              style={{ width: 200 }}
              value={filter.category}
              options={CATEGORIES.map(({ value, label }) => ({ value, label }))}
              onChange={(category: FailureCategory[]) => update({ category })}
            />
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
        <Table<FailureReport>
          rowKey="id"
          columns={columns}
          dataSource={reports.data?.content}
          loading={reports.isPending}
          scroll={{ x: 'max-content' }}
          onRow={clickableRow((report) => navigate(`/failures/${report.id}`))}
          locale={{
            emptyText: (
              <Empty
                image={<AlertOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
                description={
                  filtered ? 'No breakdowns match these filters.' : 'No breakdowns reported yet.'
                }
                style={{ padding: 24 }}
              />
            ),
          }}
          pagination={{
            current: (filter.page ?? 0) + 1,
            pageSize: filter.size,
            total: reports.data?.totalElements,
            showSizeChanger: true,
            showTotal: (total) => `${total} ${total === 1 ? 'breakdown' : 'breakdowns'}`,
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

/** How many reports have a status: one row is enough to read the total. */
function StatusTile({
  status,
  active,
  onToggle,
}: {
  status: FailureReportStatus
  active: boolean
  onToggle: (on: boolean) => void
}) {
  const count = useQuery({
    queryKey: ['failures', 'count', status],
    queryFn: async () => (await failuresApi.list({ status: [status], size: 1 })).totalElements,
    staleTime: 0,
  })
  const { label, tone, hint } = REPORT_STATUS[status]
  return (
    <StatTile
      label={label}
      value={count.data}
      loading={count.isPending}
      hint={hint}
      icon={TILE_ICON[status]}
      tone={tone}
      active={active}
      onClick={() => onToggle(!active)}
    />
  )
}
