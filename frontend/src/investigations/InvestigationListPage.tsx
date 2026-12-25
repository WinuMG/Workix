import { SearchOutlined } from '@ant-design/icons'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import {
  Button,
  Checkbox,
  Empty,
  Flex,
  Select,
  Table,
  Typography,
  type TableColumnsType,
} from 'antd'
import dayjs from 'dayjs'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { sortParam } from '../admin/format'
import { ListCard } from '../admin/ui/ListCard'
import { PageHeader } from '../admin/ui/PageHeader'
import { Permission } from '../auth/permissions'
import { usePermission } from '../auth/useAuth'
import { AssetCode } from '../equipment/badges'
import { CATEGORY_LABEL } from '../failures/failuresApi'
import { EquipmentSelect } from '../workorders/EquipmentSelect'
import { WorkOrderNumber } from '../workorders/badges'
import { personName } from '../workorders/workOrdersApi'
import { InvestigationStatusBadge, OverduePill } from './badges'
import {
  ACTIVE,
  investigationsApi,
  STATUS,
  STATUSES,
  TRIGGER,
  type InvestigationFilter,
  type InvestigationStatus,
  type InvestigationSummary,
} from './investigationsApi'

const FILTERS = ['status', 'overdue', 'equipmentId'] as const
const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })

/**
 * Failure investigations (US-10.2, sub-task 10.2.3): the ones still to be done first, with who investigates and by
 * when, and those past their due date flagged. Technicians see only their own.
 */
export function InvestigationListPage() {
  const navigate = useNavigate()
  const [params, setParams] = useSearchParams()
  const canSeeEquipment = usePermission(Permission.EQUIPMENT_READ)

  const statuses = params.getAll('status') as InvestigationStatus[]
  const filter: InvestigationFilter = {
    status: statuses.length > 0 ? statuses : ACTIVE,
    overdue: params.get('overdue') === 'true' || undefined,
    equipmentId: params.get('equipmentId') ?? undefined,
    page: Number(params.get('page') ?? 0),
    size: Number(params.get('size') ?? 20),
    sort: params.get('sort') ?? undefined,
  }
  const investigations = useQuery({
    queryKey: ['investigations', filter],
    queryFn: () => investigationsApi.list(filter),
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

  const columns: TableColumnsType<InvestigationSummary> = [
    {
      title: 'Investigation',
      dataIndex: 'numberLabel',
      key: 'number',
      sorter: true,
      sortOrder: sortOrder(filter.sort, 'number'),
      render: (label: string, investigation) => (
        <Flex vertical gap={2} style={{ minWidth: 220 }}>
          <Flex gap={8} align="center" wrap>
            <Link
              to={`/investigations/${investigation.id}`}
              onClick={(event) => event.stopPropagation()}
            >
              <WorkOrderNumber label={label} />
            </Link>
            <Typography.Text>{CATEGORY_LABEL[investigation.category]} failure</Typography.Text>
          </Flex>
          {investigation.equipment && (
            <Flex gap={6} align="center">
              <AssetCode code={investigation.equipment.assetCode} />
              <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                {investigation.equipment.name}
              </Typography.Text>
            </Flex>
          )}
        </Flex>
      ),
    },
    {
      title: 'Why',
      dataIndex: 'trigger',
      key: 'trigger',
      render: (trigger: InvestigationSummary['trigger']) => TRIGGER[trigger],
    },
    {
      title: 'Investigator',
      key: 'investigator',
      render: (_, investigation) =>
        investigation.investigator ? (
          personName(investigation.investigator)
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
      render: (due: string, investigation) => (
        <Flex vertical gap={2} align="flex-start">
          <span>{dateFormat.format(dayjs(due).toDate())}</span>
          {investigation.overdue && <OverduePill />}
        </Flex>
      ),
    },
    {
      title: 'Status',
      dataIndex: 'status',
      key: 'status',
      render: (status: InvestigationStatus) => <InvestigationStatusBadge status={status} />,
    },
  ]

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<SearchOutlined />}
        title="Investigations"
        description="Why serious and repeated breakdowns happened, and what is done so they do not happen again. A breakdown closes only once its investigation is complete."
      />
      <ListCard
        toolbar={
          <Flex gap={8} wrap align="center">
            <Select
              aria-label="Status"
              mode="multiple"
              placeholder="Still to be done"
              allowClear
              maxTagCount="responsive"
              style={{ width: 220 }}
              value={statuses}
              options={STATUSES.map((value) => ({ value, label: STATUS[value].label }))}
              onChange={(status: InvestigationStatus[]) => update({ status })}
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
            <Checkbox
              checked={filter.overdue === true}
              onChange={(event) => update({ overdue: event.target.checked ? 'true' : undefined })}
            >
              Overdue only
            </Checkbox>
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
        <Table<InvestigationSummary>
          rowKey="id"
          columns={columns}
          dataSource={investigations.data?.content}
          loading={investigations.isFetching}
          scroll={{ x: 'max-content' }}
          onRow={(investigation) => ({
            onClick: () => navigate(`/investigations/${investigation.id}`),
            style: { cursor: 'pointer' },
          })}
          locale={{
            emptyText: (
              <Empty
                image={<SearchOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
                description={
                  filtered
                    ? 'No investigations match these filters.'
                    : 'No investigations to do. Serious and repeated breakdowns open one automatically.'
                }
                style={{ padding: 24 }}
              />
            ),
          }}
          pagination={{
            current: (filter.page ?? 0) + 1,
            pageSize: filter.size,
            total: investigations.data?.totalElements,
            showSizeChanger: true,
            showTotal: (total) => `${total} ${total === 1 ? 'investigation' : 'investigations'}`,
            style: { marginInline: 16 },
          }}
          onChange={(pagination, _filters, sorter) => {
            const single = Array.isArray(sorter) ? sorter[0] : sorter
            update({
              page: String((pagination.current ?? 1) - 1),
              size: String(pagination.pageSize ?? 20),
              sort: sortParam(
                single?.field === 'numberLabel' ? 'number' : single?.field,
                single?.order,
              ),
            })
          }}
        />
      </ListCard>
    </Flex>
  )
}

function sortOrder(sort: string | undefined, field: string): 'ascend' | 'descend' | null {
  if (!sort?.startsWith(field + ',')) {
    return null
  }
  return sort.endsWith(',desc') ? 'descend' : 'ascend'
}
