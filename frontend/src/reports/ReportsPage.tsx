import {
  CloudDownloadOutlined,
  DownloadOutlined,
  FileExcelOutlined,
  FilePdfOutlined,
} from '../admin/ui/icons'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { App, Button, Card, DatePicker, Flex, Form, Radio, Segmented, Select } from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import { useSearchParams } from 'react-router'
import { departmentsApi } from '../admin/departments/departmentsApi'
import { PageHeader } from '../admin/ui/PageHeader'
import { ApiError } from '../api/errors'
import { Permission } from '../auth/permissions'
import { usePermission } from '../auth/useAuth'
import { ACTION_STATUS } from '../investigations/investigationsApi'
import { SparePartSelect } from '../inventory/SparePartSelect'
import { EquipmentSelect } from '../workorders/EquipmentSelect'
import { ReportFiles } from './ReportFiles'
import {
  REPORT,
  REPORT_TOO_LARGE,
  reportsApi,
  saveFile,
  type FilterKey,
  type ReportFilter,
  type ReportFormat,
  type ReportType,
} from './reportsApi'

const DATE = 'YYYY-MM-DD'
const TYPES = Object.keys(REPORT) as ReportType[]
const FILTERS = ['from', 'to', 'equipmentId', 'departmentId', 'partId', 'status'] as const

function presets(today: Dayjs): { label: string; value: [Dayjs, Dayjs] }[] {
  const month = today.startOf('month')
  return [
    { label: 'Last 30 days', value: [today.subtract(29, 'day'), today] },
    { label: 'This month', value: [month, today] },
    { label: 'Last month', value: [month.subtract(1, 'month'), month.subtract(1, 'day')] },
    { label: 'Last 12 months', value: [month.subtract(11, 'month'), today] },
    { label: 'This year', value: [today.startOf('year'), today] },
  ]
}

/** What applies to the chosen report: a filter left over from another one would be refused by the server. */
function filterFor(type: ReportType, params: URLSearchParams): ReportFilter {
  const keys = ['from', 'to', ...REPORT[type].filters]
  return Object.fromEntries(
    FILTERS.filter((key) => keys.includes(key) && params.get(key)).map((key) => [
      key,
      params.get(key),
    ]),
  )
}

/**
 * Report files (US-12.3, US-12.4): choose a report, what it is about and the kind of file, and download it. A report
 * that is too large to wait for is prepared in the background without asking again; its file appears in the list
 * below. The choices are in the address, so they survive a reload and can be shared.
 */
export function ReportsPage() {
  const { notification } = App.useApp()
  const queryClient = useQueryClient()
  const [params, setParams] = useSearchParams()
  const canSeeEquipment = usePermission(Permission.EQUIPMENT_READ)
  const canSeeParts = usePermission(Permission.INVENTORY_READ)

  const type = TYPES.find((known) => known === params.get('report')) ?? TYPES[0]
  const format: ReportFormat = params.get('format') === 'pdf' ? 'pdf' : 'csv'
  const filter = filterFor(type, params)
  const has = (key: FilterKey) => REPORT[type].filters.includes(key)
  const byDueDate = type === 'capa-status'

  const departments = useQuery({
    queryKey: ['departments', { size: 100, sort: 'name,asc' }],
    queryFn: () => departmentsApi.list({ size: 100, sort: 'name,asc' }),
    enabled: has('departmentId'),
  })

  const update = (changes: Record<string, string | undefined>) => {
    setParams(
      (previous) => {
        const next = new URLSearchParams(previous)
        for (const [key, value] of Object.entries(changes)) {
          if (value) {
            next.set(key, value)
          } else {
            next.delete(key)
          }
        }
        return next
      },
      { replace: true },
    )
  }

  const prepare = useMutation({
    mutationFn: () => reportsApi.requestExport(type, format, filter),
    onSuccess: async () => {
      notification.info({
        title: 'Your file is being prepared',
        description: 'You can go on working: a notification tells you when it is ready.',
      })
      await queryClient.invalidateQueries({ queryKey: ['reports', 'exports'] })
    },
  })
  const download = useMutation({
    mutationFn: async () => {
      try {
        saveFile(await reportsApi.download(type, format, filter))
      } catch (error) {
        if (!(error instanceof ApiError && error.code === REPORT_TOO_LARGE)) {
          throw error
        }
        prepare.mutate()
      }
    },
  })
  const busy = download.isPending || prepare.isPending

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<DownloadOutlined />}
        title="Export reports"
        description="Download maintenance data to analyze in a spreadsheet or to share as a document."
      />

      <Card>
        <Form layout="vertical" onFinish={() => download.mutate()}>
          <Form.Item label="Report" extra={REPORT[type].contents}>
            <Radio.Group
              aria-label="Report"
              value={type}
              onChange={(event) => update({ report: event.target.value as ReportType })}
              options={TYPES.map((value) => ({ value, label: REPORT[value].label }))}
            />
          </Form.Item>

          <Flex gap={16} wrap>
            <Form.Item
              label={byDueDate ? 'Due between' : 'Period'}
              extra={byDueDate ? 'Empty for every action' : 'Empty for the last 30 days'}
            >
              <DatePicker.RangePicker
                aria-label={byDueDate ? 'Due between' : 'Period'}
                format={DATE}
                presets={presets(dayjs())}
                value={filter.from && filter.to ? [dayjs(filter.from), dayjs(filter.to)] : null}
                onChange={(dates) =>
                  update({ from: dates?.[0]?.format(DATE), to: dates?.[1]?.format(DATE) })
                }
              />
            </Form.Item>
            {has('departmentId') && (
              <Form.Item label="Department">
                <Select
                  aria-label="Department"
                  placeholder="Any department"
                  allowClear
                  showSearch={{ optionFilterProp: 'label' }}
                  style={{ width: 200 }}
                  value={filter.departmentId}
                  options={departments.data?.content.map((department) => ({
                    value: department.id,
                    label: department.name,
                  }))}
                  onChange={(departmentId?: string) => update({ departmentId })}
                />
              </Form.Item>
            )}
            {has('equipmentId') && canSeeEquipment && (
              <Form.Item label="Equipment">
                <EquipmentSelect
                  aria-label="Equipment"
                  placeholder="Any equipment"
                  allowClear
                  style={{ width: 260 }}
                  value={filter.equipmentId}
                  onChange={(equipmentId) => update({ equipmentId })}
                />
              </Form.Item>
            )}
            {has('partId') && canSeeParts && (
              <Form.Item label="Spare part" extra="Empty for all parts">
                <div style={{ width: 280, display: 'grid' }}>
                  <SparePartSelect
                    value={filter.partId}
                    onChange={(partId) => update({ partId })}
                  />
                </div>
              </Form.Item>
            )}
            {has('status') && (
              <Form.Item label="Status">
                <Select
                  aria-label="Status"
                  placeholder="Any status"
                  allowClear
                  style={{ width: 160 }}
                  value={filter.status}
                  options={Object.entries(ACTION_STATUS).map(([value, { label }]) => ({
                    value,
                    label,
                  }))}
                  onChange={(status?: string) => update({ status })}
                />
              </Form.Item>
            )}
          </Flex>

          <Form.Item
            label="File"
            extra={
              format === 'csv'
                ? 'For a spreadsheet such as Excel.'
                : 'To read, print or share. Letters outside the Western European alphabet are only in the CSV file.'
            }
          >
            <Segmented
              aria-label="File"
              value={format}
              onChange={(value) => update({ format: value })}
              options={[
                { value: 'csv', label: 'CSV', icon: <FileExcelOutlined /> },
                { value: 'pdf', label: 'PDF', icon: <FilePdfOutlined /> },
              ]}
            />
          </Form.Item>

          <Flex gap={8} wrap>
            <Button
              type="primary"
              htmlType="submit"
              icon={<DownloadOutlined />}
              loading={download.isPending}
              disabled={busy}
            >
              Download
            </Button>
            <Button
              icon={<CloudDownloadOutlined />}
              loading={prepare.isPending}
              disabled={busy}
              onClick={() => prepare.mutate()}
            >
              Prepare in the background
            </Button>
          </Flex>
        </Form>
      </Card>

      <ReportFiles />
    </Flex>
  )
}
