import {
  AppstoreOutlined,
  CheckCircleOutlined,
  EnvironmentOutlined,
  InboxOutlined,
  PauseCircleOutlined,
  PlusOutlined,
  TagsOutlined,
  ToolOutlined,
} from '@ant-design/icons'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import {
  Button,
  Empty,
  Flex,
  Input,
  Select,
  Table,
  TreeSelect,
  Typography,
  type TableColumnsType,
} from 'antd'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { formatMoney, sortParam } from '../admin/format'
import { useSettings } from '../admin/organization/useSettings'
import { EntityAvatar } from '../admin/ui/EntityAvatar'
import { ListCard } from '../admin/ui/ListCard'
import { PageHeader } from '../admin/ui/PageHeader'
import { StatRow, StatTile } from '../admin/ui/StatTile'
import { TONES } from '../admin/ui/tones'
import { Permission } from '../auth/permissions'
import { PermissionButton } from '../auth/PermissionButton'
import { AssetCode, CriticalityBadge, EquipmentStatusBadge } from './badges'
import {
  COST_SOURCE,
  CRITICALITIES,
  CRITICALITY,
  equipmentApi,
  IN_SERVICE,
  type Criticality,
  type Equipment,
  type EquipmentFilter,
  type EquipmentStatus,
} from './equipmentApi'
import { locationOptions, useEquipmentOptions } from './options'

/** URL parameters that are filters (the page number resets when one of them changes). */
const FILTERS = ['q', 'categoryId', 'departmentId', 'locationId', 'criticality', 'status'] as const

/**
 * The equipment registry (US-04.1): every machine of the organization, searchable and filtered. Filters live in
 * the address, so going back from a detail page returns to the same list.
 */
export function EquipmentListPage() {
  const navigate = useNavigate()
  const [params, setParams] = useSearchParams()
  const settings = useSettings()
  const currency = settings.data?.settings.currency
  const options = useEquipmentOptions()

  const statuses = params.getAll('status') as EquipmentStatus[]
  const filter: EquipmentFilter = {
    q: params.get('q') ?? undefined,
    categoryId: params.get('categoryId') ?? undefined,
    departmentId: params.get('departmentId') ?? undefined,
    locationId: params.get('locationId') ?? undefined,
    criticality: params.getAll('criticality') as Criticality[],
    status: statuses.length > 0 ? statuses : IN_SERVICE,
    page: Number(params.get('page') ?? 0),
    size: Number(params.get('size') ?? 20),
    sort: params.get('sort') ?? undefined,
  }

  const equipment = useQuery({
    queryKey: ['equipment', filter],
    queryFn: () => equipmentApi.list(filter),
    placeholderData: keepPreviousData,
  })
  const summary = useQuery({ queryKey: ['equipment', 'summary'], queryFn: equipmentApi.summary })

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

  const filtered = FILTERS.some((key) => key !== 'status' && params.has(key))
  const showStatus = (status: EquipmentStatus | undefined) => update({ status })
  const onlyStatus = statuses.length === 1 ? statuses[0] : undefined
  const counts = summary.data?.byStatus

  const columns: TableColumnsType<Equipment> = [
    {
      title: 'Equipment',
      dataIndex: 'name',
      key: 'name',
      sorter: true,
      sortOrder: sortOrder(filter.sort, 'name'),
      render: (name: string, item) => (
        <Flex gap={12} align="center" style={{ minWidth: 260 }}>
          <EntityAvatar name={item.category?.name ?? item.name} size={40} />
          <Flex vertical gap={2}>
            <Flex gap={8} align="center" wrap>
              <AssetCode code={item.assetCode} />
              <Link to={`/equipment/${item.id}`} onClick={(event) => event.stopPropagation()}>
                <Typography.Text strong>{name}</Typography.Text>
              </Link>
            </Flex>
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              {[
                item.category?.name,
                [item.manufacturer, item.modelNumber].filter(Boolean).join(' '),
              ]
                .filter(Boolean)
                .join(' · ') || 'No category'}
            </Typography.Text>
          </Flex>
        </Flex>
      ),
    },
    {
      title: 'Location',
      key: 'location',
      render: (_, item) => (
        <Flex gap={10} align="flex-start">
          <EnvironmentOutlined style={{ color: TONES.accent.glyph, marginTop: 4 }} />
          <Flex vertical gap={2}>
            {item.location ? (
              <span>{item.location.path}</span>
            ) : (
              <Typography.Text type="secondary">Not placed</Typography.Text>
            )}
            {item.department && (
              <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                {item.department.name}
              </Typography.Text>
            )}
          </Flex>
        </Flex>
      ),
    },
    {
      title: 'Criticality',
      dataIndex: 'criticality',
      key: 'criticality',
      sorter: true,
      sortOrder: sortOrder(filter.sort, 'criticality'),
      render: (criticality: Criticality) => <CriticalityBadge criticality={criticality} />,
    },
    {
      title: 'Status',
      dataIndex: 'status',
      key: 'status',
      render: (status: EquipmentStatus) => <EquipmentStatusBadge status={status} />,
    },
    {
      title: 'Downtime cost / hour',
      key: 'downtimeCost',
      align: 'right',
      render: (_, item) => (
        <Flex vertical gap={2} align="flex-end">
          <Typography.Text strong style={{ fontVariantNumeric: 'tabular-nums', fontSize: 15 }}>
            {formatMoney(item.effectiveDowntimeCostPerHour.perHour, currency)}
          </Typography.Text>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            {COST_SOURCE[item.effectiveDowntimeCostPerHour.source]}
          </Typography.Text>
        </Flex>
      ),
    },
  ]

  const newEquipment = (
    <PermissionButton
      permission={Permission.EQUIPMENT_MANAGE}
      whenDenied="hide"
      type="primary"
      icon={<PlusOutlined />}
      onClick={() => navigate('/equipment/new')}
    >
      New equipment
    </PermissionButton>
  )

  const registryIsEmpty = summary.data?.total === 0

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<AppstoreOutlined />}
        title="Equipment"
        description="One record for every machine in the factory: where it stands, how critical it is and what an hour of downtime costs."
        actions={
          <Flex gap={8} wrap>
            <Button icon={<TagsOutlined />} onClick={() => navigate('/equipment/categories')}>
              Categories
            </Button>
            {newEquipment}
          </Flex>
        }
      />

      <StatRow>
        <StatTile
          label="In service"
          value={counts && summary.data ? summary.data.total - counts.RETIRED : undefined}
          icon={<AppstoreOutlined />}
          tone="accent"
          hint={
            summary.data ? `${summary.data.criticalInService} critical` : 'Everything not retired'
          }
          active={statuses.length === 0}
          onClick={() => showStatus(undefined)}
        />
        <StatTile
          label="Running"
          value={counts?.RUNNING}
          icon={<CheckCircleOutlined />}
          tone="good"
          active={onlyStatus === 'RUNNING'}
          onClick={() => showStatus('RUNNING')}
        />
        <StatTile
          label="Stopped"
          value={counts?.STOPPED}
          icon={<PauseCircleOutlined />}
          tone="critical"
          active={onlyStatus === 'STOPPED'}
          onClick={() => showStatus('STOPPED')}
        />
        <StatTile
          label="Under maintenance"
          value={counts?.UNDER_MAINTENANCE}
          icon={<ToolOutlined />}
          tone="warning"
          active={onlyStatus === 'UNDER_MAINTENANCE'}
          onClick={() => showStatus('UNDER_MAINTENANCE')}
        />
        <StatTile
          label="Retired"
          value={counts?.RETIRED}
          icon={<InboxOutlined />}
          tone="neutral"
          hint="Read-only, kept for history"
          active={onlyStatus === 'RETIRED'}
          onClick={() => showStatus('RETIRED')}
        />
      </StatRow>

      {registryIsEmpty ? (
        <ListCard>
          <Empty
            image={<AppstoreOutlined style={{ fontSize: 48, opacity: 0.35 }} />}
            description="No equipment yet. Register the first machine to start keeping its records."
            style={{ padding: 40 }}
          >
            {newEquipment}
          </Empty>
        </ListCard>
      ) : (
        <ListCard
          toolbar={
            <Flex gap={8} wrap align="center">
              <Input.Search
                key={params.get('q') ?? ''}
                defaultValue={filter.q}
                placeholder="Search name, asset code, serial number…"
                allowClear
                aria-label="Search equipment"
                style={{ width: 300 }}
                onSearch={(q) => update({ q: q.trim() || undefined })}
              />
              <Select
                aria-label="Category"
                placeholder="Any category"
                allowClear
                showSearch={{ optionFilterProp: 'label' }}
                style={{ width: 180 }}
                value={filter.categoryId}
                options={options.categories.map((category) => ({
                  value: category.id,
                  label: category.name,
                }))}
                onChange={(categoryId?: string) => update({ categoryId })}
              />
              <Select
                aria-label="Department"
                placeholder="Any department"
                allowClear
                showSearch={{ optionFilterProp: 'label' }}
                style={{ width: 180 }}
                value={filter.departmentId}
                options={options.departments.map((department) => ({
                  value: department.id,
                  label: department.name,
                }))}
                onChange={(departmentId?: string) => update({ departmentId })}
              />
              <TreeSelect
                aria-label="Location"
                placeholder="Any location"
                allowClear
                showSearch
                treeNodeFilterProp="title"
                treeDefaultExpandAll
                style={{ width: 200 }}
                value={filter.locationId}
                treeData={locationOptions(options.locations).map(enableAll)}
                onChange={(locationId?: string) => update({ locationId })}
              />
              <Select
                aria-label="Criticality"
                mode="multiple"
                placeholder="Any criticality"
                allowClear
                maxTagCount="responsive"
                style={{ width: 200 }}
                value={filter.criticality}
                options={[...CRITICALITIES].reverse().map((value) => ({
                  value,
                  label: CRITICALITY[value].label,
                }))}
                onChange={(criticality: Criticality[]) => update({ criticality })}
              />
              {filtered && (
                <Button
                  type="link"
                  onClick={() =>
                    update(
                      Object.fromEntries(
                        FILTERS.filter((key) => key !== 'status').map((key) => [key, undefined]),
                      ),
                    )
                  }
                >
                  Clear filters
                </Button>
              )}
            </Flex>
          }
        >
          <Table<Equipment>
            className="workix-list-table"
            rowKey="id"
            columns={columns}
            dataSource={equipment.data?.content}
            loading={equipment.isFetching}
            scroll={{ x: 'max-content' }}
            onRow={(item) => ({
              onClick: () => navigate(`/equipment/${item.id}`),
              style: { cursor: 'pointer' },
            })}
            locale={{
              emptyText: (
                <Empty
                  image={<AppstoreOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
                  description="No equipment matches these filters."
                  style={{ padding: 24 }}
                />
              ),
            }}
            pagination={{
              current: (filter.page ?? 0) + 1,
              pageSize: filter.size,
              total: equipment.data?.totalElements,
              showSizeChanger: true,
              showTotal: (total) => `${total} ${total === 1 ? 'machine' : 'machines'}`,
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
      )}
    </Flex>
  )
}

/** Filters may pick any location, deactivated ones included: old equipment can still stand there. */
function enableAll<T extends { disabled?: boolean; children?: T[] }>(option: T): T {
  return { ...option, disabled: false, children: option.children?.map(enableAll) }
}

/** The table's sort arrow for a column, from the `sort` URL parameter. */
function sortOrder(sort: string | undefined, field: string): 'ascend' | 'descend' | null {
  if (!sort?.startsWith(field + ',')) {
    return sort === undefined && field === 'name' ? 'ascend' : null
  }
  return sort.endsWith(',desc') ? 'descend' : 'ascend'
}
