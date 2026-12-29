import { DownloadOutlined } from '../admin/ui/icons'
import { keepPreviousData, useMutation, useQuery } from '@tanstack/react-query'
import { Button, Card, Empty, Flex, Result, Table, Typography } from 'antd'
import { useState } from 'react'
import { formatDateTime } from '../admin/format'
import { StatusPill } from '../admin/ui/StatusPill'
import type { Tone } from '../admin/ui/tones'
import { ApiError } from '../api/errors'
import {
  formatFileSize,
  reportsApi,
  saveFile,
  type ExportStatus,
  type ReportExport,
} from './reportsApi'

/** While a file is being made the list looks again this often. */
export const POLL_INTERVAL = 5_000

const PAGE_SIZE = 10

const STATUS: Record<ExportStatus, { label: string; tone: Tone }> = {
  PENDING: { label: 'Being prepared', tone: 'accent' },
  READY: { label: 'Ready', tone: 'good' },
  FAILED: { label: 'Failed', tone: 'critical' },
}

/** The files that were made in the background for this user, ready to download (US-12.4, sub-task 12.4.2). */
export function ReportFiles() {
  const [page, setPage] = useState(0)
  const exports = useQuery({
    queryKey: ['reports', 'exports', page],
    queryFn: () => reportsApi.exports({ page, size: PAGE_SIZE }),
    placeholderData: keepPreviousData,
    refetchInterval: (query) =>
      query.state.data?.content.some((file) => file.status === 'PENDING') ? POLL_INTERVAL : false,
    // Someone may come here from the notification that a file is ready.
    staleTime: 0,
    meta: { silent: true },
  })
  const download = useMutation({
    mutationFn: async (id: string) => saveFile(await reportsApi.downloadExport(id)),
  })

  if (exports.isError && !exports.data) {
    return (
      <Card title="Prepared files">
        <Result
          status="warning"
          title="Your files could not be loaded"
          subTitle={exports.error instanceof ApiError ? exports.error.message : undefined}
          extra={<Button onClick={() => void exports.refetch()}>Try again</Button>}
        />
      </Card>
    )
  }
  return (
    <Card title="Prepared files" styles={{ body: { padding: 0 } }}>
      <Table<ReportExport>
        aria-label="Prepared files"
        rowKey="id"
        loading={exports.isPending}
        dataSource={exports.data?.content}
        scroll={{ x: 'max-content' }}
        locale={{
          emptyText: (
            <Empty description="No files yet. Large reports, and those you prepare in the background, appear here for 7 days." />
          ),
        }}
        pagination={{
          current: page + 1,
          pageSize: PAGE_SIZE,
          total: exports.data?.totalElements,
          hideOnSinglePage: true,
          showSizeChanger: false,
          onChange: (next) => setPage(next - 1),
        }}
        columns={[
          {
            title: 'Report',
            key: 'report',
            render: (_, file) => (
              <Flex vertical>
                <span>
                  {file.title} ({file.format.toUpperCase()})
                </span>
                <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                  {file.summary}
                </Typography.Text>
              </Flex>
            ),
          },
          {
            title: 'Requested',
            key: 'requestedAt',
            render: (_, file) => formatDateTime(file.requestedAt),
          },
          {
            title: 'Status',
            key: 'status',
            render: (_, file) => (
              <Flex vertical align="flex-start">
                <StatusPill {...STATUS[file.status]} />
                {file.status === 'FAILED' && (
                  <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                    Request it again, or choose a shorter period.
                  </Typography.Text>
                )}
              </Flex>
            ),
          },
          {
            title: 'Size',
            key: 'size',
            render: (_, file) =>
              file.fileSize === null || file.rowCount === null
                ? '–'
                : `${file.rowCount.toLocaleString()} ${file.rowCount === 1 ? 'row' : 'rows'}, ${formatFileSize(file.fileSize)}`,
          },
          {
            title: 'Available until',
            key: 'expiresAt',
            render: (_, file) => (file.status === 'READY' ? formatDateTime(file.expiresAt) : '–'),
          },
          {
            title: 'Actions',
            key: 'action',
            align: 'right',
            render: (_, file) =>
              file.status === 'READY' && (
                <Button
                  icon={<DownloadOutlined />}
                  aria-label={`Download ${file.fileName}`}
                  loading={download.isPending && download.variables === file.id}
                  onClick={() => download.mutate(file.id)}
                >
                  Download
                </Button>
              ),
          },
        ]}
      />
    </Card>
  )
}
