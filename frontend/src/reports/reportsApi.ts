import type { AxiosResponse } from 'axios'
import { apiClient } from '../api/client'
import type { PageResponse } from '../api/types'
import type { CapaActionStatus } from '../investigations/investigationsApi'

export type ReportType =
  | 'equipment-history'
  | 'downtime'
  | 'maintenance-performance'
  | 'inventory-movements'
  | 'capa-status'

export type ReportFormat = 'csv' | 'pdf'

export interface ReportFilter {
  /** Days in the factory's time zone, both inclusive. */
  from?: string
  to?: string
  equipmentId?: string
  departmentId?: string
  partId?: string
  status?: CapaActionStatus
}

export type FilterKey = 'equipmentId' | 'departmentId' | 'partId' | 'status'

/** The reports with what is in them and what they can be limited to; the server refuses any other filter. */
export const REPORT: Record<ReportType, { label: string; contents: string; filters: FilterKey[] }> =
  {
    'equipment-history': {
      label: 'Equipment history',
      contents: 'Breakdowns, downtime, work orders and investigations, oldest first.',
      filters: ['equipmentId'],
    },
    downtime: {
      label: 'Downtime',
      contents: 'Every downtime event with its reason, the hours in the period and what they cost.',
      filters: ['departmentId', 'equipmentId'],
    },
    'maintenance-performance': {
      label: 'Maintenance performance',
      contents:
        'Compliance, backlog, MTTR, MTBF and availability for each machine and for all together.',
      filters: ['equipmentId'],
    },
    'inventory-movements': {
      label: 'Inventory movements',
      contents: 'Every receipt, issue, return and adjustment of spare parts with its value.',
      filters: ['partId'],
    },
    'capa-status': {
      label: 'CAPA status',
      contents: 'Corrective and preventive actions with their owner, due date and status.',
      filters: ['equipmentId', 'status'],
    },
  }

/** The server's code for a report that is only made in the background. */
export const REPORT_TOO_LARGE = 'REPORT_TOO_LARGE'

export type ExportStatus = 'PENDING' | 'READY' | 'FAILED'

/** A file made in the background. */
export interface ReportExport {
  id: string
  type: ReportType
  title: string
  format: ReportFormat
  /** What it is about, in words. */
  summary: string
  status: ExportStatus
  requestedAt: string
  /** Missing while it is being made, like everything below. */
  finishedAt: string | null
  /** When the file is deleted. */
  expiresAt: string | null
  fileName: string | null
  fileSize: number | null
  rowCount: number | null
}

export interface DownloadedFile {
  name: string
  content: Blob
}

function fileOf(response: AxiosResponse<Blob>): DownloadedFile {
  const disposition = String(response.headers['content-disposition'] ?? '')
  return { name: /filename="([^"]+)"/.exec(disposition)?.[1] ?? 'report', content: response.data }
}

export const reportsApi = {
  async download(
    type: ReportType,
    format: ReportFormat,
    filter: ReportFilter,
  ): Promise<DownloadedFile> {
    return fileOf(
      await apiClient.get<Blob>(`/reports/${type}`, {
        params: { format, ...filter },
        responseType: 'blob',
      }),
    )
  },

  /** Asks for a file that is made in the background, of any size. */
  async requestExport(
    type: ReportType,
    format: ReportFormat,
    filter: ReportFilter,
  ): Promise<ReportExport> {
    return (await apiClient.post<ReportExport>('/reports/exports', { type, format, ...filter }))
      .data
  },

  /** The user's own files, newest first. */
  async exports(params: { page: number; size: number }): Promise<PageResponse<ReportExport>> {
    return (await apiClient.get<PageResponse<ReportExport>>('/reports/exports', { params })).data
  },

  async downloadExport(id: string): Promise<DownloadedFile> {
    return fileOf(
      await apiClient.get<Blob>(`/reports/exports/${id}/file`, { responseType: 'blob' }),
    )
  },
}

/** Hands a file to the browser, which saves it like any download. */
export function saveFile({ name, content }: DownloadedFile): void {
  const url = URL.createObjectURL(content)
  const link = document.createElement('a')
  link.href = url
  link.download = name
  link.click()
  // The browser reads the file after the click; releasing it at once would cancel the download in some browsers.
  setTimeout(() => URL.revokeObjectURL(url), 60_000)
}

/** "1.4 MB". */
export function formatFileSize(bytes: number): string {
  if (bytes < 1000) {
    return `${bytes} bytes`
  }
  const [value, unit] = bytes < 1_000_000 ? [bytes / 1000, 'KB'] : [bytes / 1_000_000, 'MB']
  return `${new Intl.NumberFormat(undefined, { maximumFractionDigits: 1 }).format(value)} ${unit}`
}
