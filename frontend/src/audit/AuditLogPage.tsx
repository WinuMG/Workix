import {
  AuditOutlined,
  CheckCircleOutlined,
  HistoryOutlined,
  LockOutlined,
  StopOutlined,
} from '../admin/ui/icons'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import {
  Button,
  DatePicker,
  Descriptions,
  Drawer,
  Empty,
  Flex,
  Input,
  Select,
  Table,
  Tag,
  Typography,
  theme,
  type TableColumnsType,
} from 'antd'
import type { Dayjs } from 'dayjs'
import { useState } from 'react'
import { formatDateTime } from '../admin/format'
import { ListCard } from '../admin/ui/ListCard'
import { PageHeader } from '../admin/ui/PageHeader'
import { StatRow, StatTile } from '../admin/ui/StatTile'
import { StatusPill } from '../admin/ui/StatusPill'
import {
  ACTION,
  ENTITY_TYPE,
  actionInfo,
  auditApi,
  fieldLabel,
  type AuditEntry,
  type AuditFilter,
} from './auditApi'

const PAGE_SIZE = 50

/** The first part of an id is enough to tell entries apart on screen; the drawer shows all of it. */
const shortId = (id: string) => id.slice(0, 8)

/** The record as people know it, or the start of its id. */
const recordName = (entry: AuditEntry) => entry.entityName ?? shortId(entry.entityId)

/** Who did it, or `null` for the system and refused logins. */
const actorName = (entry: AuditEntry) =>
  entry.actorId === null ? null : (entry.actorName ?? shortId(entry.actorId))

/** A changed value as text: people by name, lists joined, nothing as a dash. */
function show(value: unknown, people: Record<string, string>): string {
  if (value === null || value === undefined || value === '') {
    return '–'
  }
  if (Array.isArray(value)) {
    return value.length === 0 ? '–' : value.map((item) => show(item, people)).join(', ')
  }
  return typeof value === 'object'
    ? JSON.stringify(value)
    : (people[String(value)] ?? String(value))
}

/** The count of entries for a filter: one row is enough to read the total. */
function useCount(action: string | undefined) {
  return useQuery({
    queryKey: ['audit-log', 'count', action ?? 'all'],
    queryFn: async () => (await auditApi.list({ action, page: 0, size: 1 })).totalElements,
  })
}

/**
 * The audit trail (US-14.1, US-14.2), read-only: who logged in or was refused, and who changed what, newest first. It
 * can be narrowed to a user, a record, an action and dates. Entries cannot be changed or deleted, by anyone.
 */
export function AuditLogPage() {
  const [filter, setFilter] = useState<AuditFilter>({ page: 0, size: PAGE_SIZE })
  const [range, setRange] = useState<[Dayjs | null, Dayjs | null] | null>(null)
  const [open, setOpen] = useState<AuditEntry | null>(null)
  const [item, setItem] = useState('')
  /** The one record whose history is shown; `filter.entityId` is its id. */
  const [record, setRecord] = useState<AuditEntry | null>(null)

  const entries = useQuery({
    queryKey: ['audit-log', 'list', filter],
    queryFn: () => auditApi.list(filter),
    placeholderData: keepPreviousData,
  })
  const all = useCount(undefined)
  const logins = useCount('LOGIN_SUCCEEDED')
  const refused = useCount('LOGIN_FAILED')
  const denied = useCount('PERMISSION_DENIED')

  const actors = useQuery({
    queryKey: ['audit-log', 'actors'],
    queryFn: auditApi.actors,
    staleTime: 60_000,
  })

  const update = (changes: Partial<AuditFilter>) =>
    setFilter((previous) => ({ ...previous, ...changes, page: 0 }))
  const showAction = (action: string | undefined) => update({ action })
  const filtered = Object.entries(filter).some(
    ([key, value]) => key !== 'page' && key !== 'size' && value !== undefined,
  )
  const search = (text: string) => update({ item: text.trim() || undefined })
  /** Everything that happened to one record, whoever did it and whenever. */
  const showHistory = (entry: AuditEntry) => {
    setOpen(null)
    setItem('')
    setRange(null)
    setRecord(entry)
    setFilter({
      entityType: entry.entityType,
      entityId: entry.entityId,
      page: 0,
      size: PAGE_SIZE,
    })
  }
  const leaveRecord = () => {
    setRecord(null)
    update({ entityId: undefined, entityType: undefined })
  }

  const columns: TableColumnsType<AuditEntry> = [
    {
      title: 'When',
      dataIndex: 'occurredAt',
      key: 'occurredAt',
      render: (at: string) => <span style={{ whiteSpace: 'nowrap' }}>{formatDateTime(at)}</span>,
    },
    {
      title: 'What happened',
      dataIndex: 'action',
      key: 'action',
      render: (action: string) => {
        const { label, tone } = actionInfo(action)
        return <StatusPill tone={tone} label={label} />
      },
    },
    {
      title: 'Record',
      key: 'entity',
      render: (_, entry) => (
        <Flex vertical>
          <span>{ENTITY_TYPE[entry.entityType] ?? entry.entityType}</span>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            {recordName(entry)}
          </Typography.Text>
        </Flex>
      ),
    },
    {
      title: 'By',
      key: 'actorId',
      render: (_, entry) =>
        actorName(entry) ?? (
          <Typography.Text type="secondary">System or not logged in</Typography.Text>
        ),
    },
    {
      title: 'Changed',
      key: 'changes',
      render: (_, entry) => {
        const fields = Object.keys(entry.changes)
        return fields.length === 0 ? (
          <Typography.Text type="secondary">–</Typography.Text>
        ) : (
          fields.map(fieldLabel).join(', ')
        )
      },
    },
    {
      title: 'IP address',
      dataIndex: 'ipAddress',
      key: 'ipAddress',
      render: (ip: string | null) => (
        <Typography.Text type="secondary" style={{ fontFamily: 'monospace', fontSize: 12.5 }}>
          {ip ?? '–'}
        </Typography.Text>
      ),
    },
  ]

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<AuditOutlined />}
        title="Audit log"
        description="Who logged in or was refused, and who changed what, newest first. Entries can be read but never changed or deleted."
      />

      <StatRow>
        <StatTile
          label="All entries"
          value={all.data}
          loading={all.isPending}
          icon={<AuditOutlined />}
          tone="accent"
          hint="Everything recorded"
          active={filter.action === undefined}
          onClick={() => showAction(undefined)}
        />
        <StatTile
          label="Logins"
          value={logins.data}
          loading={logins.isPending}
          icon={<CheckCircleOutlined />}
          tone="good"
          hint="Successful"
          active={filter.action === 'LOGIN_SUCCEEDED'}
          onClick={() => showAction('LOGIN_SUCCEEDED')}
        />
        <StatTile
          label="Refused logins"
          value={refused.data}
          loading={refused.isPending}
          icon={<LockOutlined />}
          tone="critical"
          hint="Wrong password, locked or deactivated"
          active={filter.action === 'LOGIN_FAILED'}
          onClick={() => showAction('LOGIN_FAILED')}
        />
        <StatTile
          label="Permission denied"
          value={denied.data}
          loading={denied.isPending}
          icon={<StopOutlined />}
          tone="serious"
          hint="Tried something not allowed"
          active={filter.action === 'PERMISSION_DENIED'}
          onClick={() => showAction('PERMISSION_DENIED')}
        />
      </StatRow>

      <ListCard
        toolbar={
          <Flex gap={8} wrap align="center">
            <Select
              aria-label="User"
              placeholder="Anyone"
              allowClear
              showSearch={{ optionFilterProp: 'label' }}
              loading={actors.isFetching}
              style={{ width: 220 }}
              value={filter.actorId}
              options={actors.data?.map((actor) => ({
                value: actor.id,
                label: `${actor.fullName} (${actor.email})${actor.active ? '' : ', deactivated'}`,
              }))}
              onChange={(actorId?: string) => update({ actorId })}
            />
            {record ? (
              <Tag closable onClose={leaveRecord} style={{ margin: 0, paddingBlock: 4 }}>
                History of {ENTITY_TYPE[record.entityType] ?? record.entityType}{' '}
                {recordName(record)}
              </Tag>
            ) : (
              <Input.Search
                aria-label="Item"
                placeholder="WO-000012 or asset code"
                allowClear
                maxLength={100}
                style={{ width: 230 }}
                value={item}
                onChange={(event) => setItem(event.target.value)}
                onSearch={search}
              />
            )}
            <Select
              aria-label="Record type"
              placeholder="Any record"
              allowClear
              style={{ width: 190 }}
              value={filter.entityType}
              disabled={record !== null}
              options={Object.entries(ENTITY_TYPE).map(([value, label]) => ({ value, label }))}
              onChange={(entityType?: string) => update({ entityType })}
            />
            <Select
              aria-label="Action"
              placeholder="Any action"
              allowClear
              showSearch={{ optionFilterProp: 'label' }}
              style={{ width: 220 }}
              value={filter.action}
              options={Object.entries(ACTION).map(([value, { label }]) => ({ value, label }))}
              onChange={(action?: string) => update({ action })}
            />
            <DatePicker.RangePicker
              aria-label="Dates"
              value={range}
              onChange={(dates) => {
                setRange(dates)
                update({
                  from: dates?.[0]?.startOf('day').toISOString(),
                  // "To" is exclusive: the end of the chosen day is the start of the next.
                  to: dates?.[1]?.add(1, 'day').startOf('day').toISOString(),
                })
              }}
            />
            {filtered && (
              <Button
                type="link"
                onClick={() => {
                  setRange(null)
                  setItem('')
                  setRecord(null)
                  setFilter({ page: 0, size: PAGE_SIZE })
                }}
              >
                Clear filters
              </Button>
            )}
          </Flex>
        }
      >
        <Table<AuditEntry>
          rowKey="id"
          columns={columns}
          dataSource={entries.data?.content}
          loading={entries.isFetching}
          scroll={{ x: 'max-content' }}
          onRow={(entry) => ({ onClick: () => setOpen(entry), style: { cursor: 'pointer' } })}
          locale={{
            emptyText: (
              <Empty
                image={<AuditOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
                description={filtered ? 'No entries match these filters.' : 'Nothing recorded yet.'}
                style={{ padding: 24 }}
              />
            ),
          }}
          pagination={{
            current: (filter.page ?? 0) + 1,
            pageSize: filter.size,
            total: entries.data?.totalElements,
            showSizeChanger: false,
            showTotal: (total) => `${total} ${total === 1 ? 'entry' : 'entries'}`,
            style: { marginInline: 16 },
          }}
          onChange={(pagination) =>
            setFilter((previous) => ({ ...previous, page: (pagination.current ?? 1) - 1 }))
          }
        />
      </ListCard>

      <EntryDrawer entry={open} onClose={() => setOpen(null)} onShowHistory={showHistory} />
    </Flex>
  )
}

/** Everything one entry holds: the change field by field, the details and where the request came from. */
function EntryDrawer({
  entry,
  onClose,
  onShowHistory,
}: {
  entry: AuditEntry | null
  onClose: () => void
  onShowHistory: (entry: AuditEntry) => void
}) {
  const { token } = theme.useToken()
  const changes = entry ? Object.entries(entry.changes) : []
  const details = entry ? Object.entries(entry.details) : []

  return (
    <Drawer
      open={entry !== null}
      onClose={onClose}
      size={520}
      title={entry ? actionInfo(entry.action).label : ''}
    >
      {entry && (
        <Flex vertical gap={24}>
          <Descriptions column={1} size="small" bordered>
            <Descriptions.Item label="When">{formatDateTime(entry.occurredAt)}</Descriptions.Item>
            <Descriptions.Item label="Action">
              <StatusPill {...actionInfo(entry.action)} />
            </Descriptions.Item>
            <Descriptions.Item label="Record">
              <Flex vertical gap={4} align="flex-start">
                <span>
                  {ENTITY_TYPE[entry.entityType] ?? entry.entityType}
                  {entry.entityName && ` ${entry.entityName}`}
                </span>
                <Button
                  size="small"
                  icon={<HistoryOutlined />}
                  onClick={() => onShowHistory(entry)}
                >
                  All entries of this record
                </Button>
              </Flex>
            </Descriptions.Item>
            <Descriptions.Item label="Record id">
              <Typography.Text copyable style={{ fontFamily: 'monospace', fontSize: 12 }}>
                {entry.entityId}
              </Typography.Text>
            </Descriptions.Item>
            <Descriptions.Item label="By">
              {actorName(entry) ?? 'System or not logged in'}
            </Descriptions.Item>
            <Descriptions.Item label="IP address">{entry.ipAddress ?? '–'}</Descriptions.Item>
            <Descriptions.Item label="Request id">
              {entry.requestId ? (
                <Typography.Text copyable style={{ fontFamily: 'monospace', fontSize: 12 }}>
                  {entry.requestId}
                </Typography.Text>
              ) : (
                '–'
              )}
            </Descriptions.Item>
          </Descriptions>

          <Flex vertical gap={8}>
            <Typography.Title level={5} style={{ margin: 0 }}>
              Changes
            </Typography.Title>
            {changes.length === 0 ? (
              <Typography.Text type="secondary">No fields changed.</Typography.Text>
            ) : (
              changes.map(([field, { before, after }]) => (
                <Flex
                  key={field}
                  vertical
                  gap={4}
                  style={{
                    padding: '10px 12px',
                    borderRadius: token.borderRadius,
                    background: token.colorFillQuaternary,
                  }}
                >
                  <Typography.Text strong>{fieldLabel(field)}</Typography.Text>
                  <Flex gap={8} align="baseline" wrap>
                    <Typography.Text delete type="secondary">
                      {show(before, entry.people)}
                    </Typography.Text>
                    <span aria-label="became">→</span>
                    <Typography.Text>{show(after, entry.people)}</Typography.Text>
                  </Flex>
                </Flex>
              ))
            )}
          </Flex>

          {details.length > 0 && (
            <Flex vertical gap={8}>
              <Typography.Title level={5} style={{ margin: 0 }}>
                Details
              </Typography.Title>
              <Descriptions column={1} size="small" bordered>
                {details.map(([key, value]) => (
                  <Descriptions.Item key={key} label={fieldLabel(key)}>
                    {show(value, entry.people)}
                  </Descriptions.Item>
                ))}
              </Descriptions>
            </Flex>
          )}
        </Flex>
      )}
    </Drawer>
  )
}
