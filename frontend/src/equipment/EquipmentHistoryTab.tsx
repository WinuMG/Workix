import {
  HistoryOutlined,
  SearchOutlined,
  StopOutlined,
  ToolOutlined,
  WarningOutlined,
} from '../admin/ui/icons'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Alert, Card, Empty, Flex, Pagination, Select, Skeleton, Timeline, Typography } from 'antd'
import { useState, type ReactNode } from 'react'
import { Link } from 'react-router'
import { formatDateTime } from '../admin/format'
import { IconChip } from '../admin/ui/IconChip'
import { StatusPill } from '../admin/ui/StatusPill'
import type { Tone } from '../admin/ui/tones'
import { toApiError } from '../api/errors'
import { Permission } from '../auth/permissions'
import { usePermissionCheck } from '../auth/useAuth'
import { formatDuration, REASON_LABEL, type DowntimeReason } from '../downtime/downtimeApi'
import { CATEGORY_LABEL, type FailureCategory } from '../failures/failuresApi'
import {
  STATUS as INVESTIGATION_STATUS,
  type InvestigationStatus,
} from '../investigations/investigationsApi'
import {
  STATUS as WORK_ORDER_STATUS,
  TYPE,
  type WorkOrderStatus,
  type WorkOrderType,
} from '../workorders/workOrdersApi'
import { equipmentApi, type HistoryEntry, type HistoryKind } from './equipmentApi'

const PAGE_SIZE = 20

const KIND: Record<
  HistoryKind,
  { label: string; plural: string; icon: ReactNode; tone: Tone; permission: Permission }
> = {
  WORK_ORDER: {
    label: 'Work order',
    plural: 'Work orders',
    icon: <ToolOutlined />,
    tone: 'accent',
    permission: Permission.WORK_ORDER_READ,
  },
  BREAKDOWN: {
    label: 'Breakdown',
    plural: 'Breakdowns',
    icon: <WarningOutlined />,
    tone: 'critical',
    permission: Permission.FAILURE_READ,
  },
  DOWNTIME: {
    label: 'Downtime',
    plural: 'Downtime',
    icon: <StopOutlined />,
    tone: 'warning',
    permission: Permission.DOWNTIME_READ,
  },
  INVESTIGATION: {
    label: 'Investigation',
    plural: 'Investigations',
    icon: <SearchOutlined />,
    tone: 'neutral',
    permission: Permission.FAILURE_READ,
  },
}

/** In the order of the filter. */
const FILTER_KINDS: HistoryKind[] = ['WORK_ORDER', 'BREAKDOWN', 'INVESTIGATION', 'DOWNTIME']

/** Records with a page of their own. */
const PAGE_OF: Partial<Record<HistoryKind, string>> = {
  WORK_ORDER: '/work-orders',
  INVESTIGATION: '/investigations',
}

const LIST = new Intl.ListFormat('en-GB')

const REPORT_STATUS: Record<string, { label: string; tone: Tone }> = {
  REPORTED: { label: 'Reported', tone: 'critical' },
  IN_REPAIR: { label: 'In repair', tone: 'warning' },
  RESOLVED: { label: 'Resolved', tone: 'good' },
  CLOSED: { label: 'Closed', tone: 'neutral' },
}

/**
 * Everything that happened to a machine, newest first (US-04.2, sub-task 04.2.2): its work orders, breakdowns,
 * investigations and downtime. Retired equipment keeps its history. People see the records they may read elsewhere.
 */
export function EquipmentHistoryTab({ equipmentId }: { equipmentId: string }) {
  const can = usePermissionCheck()
  const readable = FILTER_KINDS.filter((kind) => can(KIND[kind].permission))
  // Technicians: the API leaves out the investigations they have no part in.
  const ownInvestigationsOnly =
    can(Permission.FAILURE_READ) &&
    !can(Permission.FAILURE_INVESTIGATE) &&
    !can(Permission.REPORT_VIEW)
  const [kinds, setKinds] = useState<HistoryKind[]>([])
  const [page, setPage] = useState(0)
  const history = useQuery({
    queryKey: ['equipment', equipmentId, 'history', { kinds, page }],
    queryFn: () => equipmentApi.history(equipmentId, { kind: kinds, page, size: PAGE_SIZE }),
    placeholderData: keepPreviousData,
    enabled: readable.length > 0,
    meta: { silent: true },
    // Work orders and downtime change on other pages.
    staleTime: 0,
  })

  if (readable.length === 0) {
    return (
      <Card>
        <Empty description="Your role cannot read work orders, breakdowns, investigations or downtime." />
      </Card>
    )
  }
  return (
    <Card
      title={
        <Flex gap={10} align="center">
          <IconChip icon={<HistoryOutlined />} size={28} />
          History
        </Flex>
      }
      extra={
        <Select
          aria-label="Show"
          mode="multiple"
          placeholder="Everything"
          allowClear
          maxTagCount="responsive"
          style={{ width: 240 }}
          value={kinds}
          options={readable.map((value) => ({ value, label: KIND[value].plural }))}
          onChange={(next: HistoryKind[]) => {
            setKinds(next)
            setPage(0)
          }}
        />
      }
    >
      <Flex vertical gap={16}>
        {readable.length < FILTER_KINDS.length && (
          <Typography.Text type="secondary">
            Your role sees {LIST.format(readable.map((kind) => KIND[kind].plural.toLowerCase()))}{' '}
            here.
          </Typography.Text>
        )}
        {ownInvestigationsOnly && (
          <Typography.Text type="secondary">
            Investigations are listed only if you investigate them or own an action in them.
          </Typography.Text>
        )}
        {history.isError && (
          <Alert
            type="error"
            showIcon
            title="The history could not be loaded"
            description={toApiError(history.error).message}
          />
        )}
        {history.isPending && <Skeleton active />}
        {history.data &&
          (history.data.content.length === 0 ? (
            <Empty
              description={
                kinds.length > 0
                  ? 'Nothing of this kind has happened to this machine.'
                  : 'Nothing has happened to this machine yet.'
              }
            />
          ) : (
            <Timeline
              items={history.data.content.map((entry) => ({
                key: `${entry.kind}-${entry.id}`,
                icon: (
                  <IconChip icon={KIND[entry.kind].icon} tone={KIND[entry.kind].tone} size={28} />
                ),
                content: <Entry entry={entry} />,
              }))}
            />
          ))}
        {history.data && history.data.totalElements > PAGE_SIZE && (
          <Pagination
            align="end"
            current={page + 1}
            pageSize={PAGE_SIZE}
            total={history.data.totalElements}
            showSizeChanger={false}
            showTotal={(total) => `${total} records`}
            onChange={(next) => setPage(next - 1)}
          />
        )}
      </Flex>
    </Card>
  )
}

function Entry({ entry }: { entry: HistoryEntry }) {
  const { heading, status } = describe(entry)
  const path = PAGE_OF[entry.kind]
  return (
    <Flex vertical gap={2} style={{ paddingInlineStart: 8, paddingBottom: 8 }}>
      <Flex gap={8} align="center" wrap>
        <Typography.Text strong>
          {KIND[entry.kind].label}
          {entry.reference && (
            <>
              {' '}
              {path ? <Link to={`${path}/${entry.id}`}>{entry.reference}</Link> : entry.reference}
            </>
          )}
        </Typography.Text>
        <StatusPill tone={status.tone} label={status.label} />
      </Flex>
      <Typography.Text>{heading}</Typography.Text>
      {entry.title && (
        <Typography.Paragraph
          type="secondary"
          ellipsis={{ rows: 2, expandable: true, symbol: 'more' }}
          style={{ whiteSpace: 'pre-line', margin: 0 }}
        >
          {entry.kind === 'INVESTIGATION' && entry.status === 'COMPLETED'
            ? `Root cause: ${entry.title}`
            : entry.title}
        </Typography.Paragraph>
      )}
      <Typography.Text type="secondary" style={{ fontSize: 13 }}>
        {formatDateTime(entry.at)}
        {entry.until &&
          ` to ${formatDateTime(entry.until)} (${formatDuration(minutesBetween(entry.at, entry.until))})`}
      </Typography.Text>
    </Flex>
  )
}

function minutesBetween(from: string, until: string): number {
  return Math.floor((Date.parse(until) - Date.parse(from)) / 60_000)
}

/** The category and status in words; each kind has its own. */
function describe(entry: HistoryEntry): {
  heading: string
  status: { label: string; tone: Tone }
} {
  switch (entry.kind) {
    case 'WORK_ORDER':
      return {
        heading: `${TYPE[entry.category as WorkOrderType].label} maintenance`,
        status: WORK_ORDER_STATUS[entry.status as WorkOrderStatus],
      }
    case 'BREAKDOWN':
      return {
        heading: `${CATEGORY_LABEL[entry.category as FailureCategory]} failure`,
        status: REPORT_STATUS[entry.status],
      }
    case 'INVESTIGATION':
      return {
        // One that a recommendation led to has no kind of failure.
        heading:
          entry.category === 'RECOMMENDATION'
            ? 'Investigation of a recommendation'
            : `${CATEGORY_LABEL[entry.category as FailureCategory]} failure`,
        status: INVESTIGATION_STATUS[entry.status as InvestigationStatus],
      }
    case 'DOWNTIME':
      return {
        heading: REASON_LABEL[entry.category as DowntimeReason],
        status:
          entry.status === 'OPEN'
            ? { label: 'Still down', tone: 'critical' }
            : { label: 'Ended', tone: 'neutral' },
      }
  }
}
