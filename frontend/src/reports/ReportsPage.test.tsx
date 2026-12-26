import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { apiClient } from '../api/client'
import { toApiError } from '../api/errors'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { mockEquipmentPages } from '../equipment/testData'
import { targetPath } from '../notifications/notificationsApi'
import { apiProblem, page, renderRoutes, signIn } from '../test/utils'
import { formatFileSize, reportsApi, saveFile, type ReportExport } from './reportsApi'

const manager = [Permission.REPORT_VIEW, Permission.EQUIPMENT_READ, Permission.INVENTORY_READ]

function file(overrides: Partial<ReportExport> = {}): ReportExport {
  return {
    id: 'exp-1',
    type: 'downtime',
    title: 'Downtime',
    format: 'csv',
    summary: '1 Oct 2026 to 31 Oct 2026',
    status: 'READY',
    requestedAt: '2026-11-02T08:00:00Z',
    finishedAt: '2026-11-02T08:01:00Z',
    expiresAt: '2026-11-09T08:01:00Z',
    fileName: 'downtime_2026-10-01_2026-10-31.csv',
    fileSize: 7_400_000,
    rowCount: 61_250,
    ...overrides,
  }
}

const PENDING = file({
  id: 'exp-2',
  title: 'Equipment history',
  type: 'equipment-history',
  status: 'PENDING',
  finishedAt: null,
  expiresAt: null,
  fileName: null,
  fileSize: null,
  rowCount: null,
})

const DOWNLOADED = { name: 'downtime.csv', content: new Blob(['x']) }

let click: ReturnType<typeof vi.spyOn>

beforeEach(async () => {
  mockEquipmentPages()
  vi.spyOn(reportsApi, 'exports').mockResolvedValue(page<ReportExport>([]))
  // jsdom can neither make addresses for files nor follow links.
  URL.createObjectURL = vi.fn(() => 'blob:file')
  URL.revokeObjectURL = vi.fn()
  click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
  await signIn(manager)
})

/** Its icon is part of its name. */
const downloadButton = () => screen.findByRole('button', { name: /^download Download$/ })

describe('ReportsPage', () => {
  it('downloads the chosen report with its filters', async () => {
    const download = vi.spyOn(reportsApi, 'download').mockResolvedValue(DOWNLOADED)
    const { router } = renderRoutes(
      routes,
      '/reports?report=downtime&from=2026-10-01&to=2026-10-31&departmentId=dep-1',
    )

    await userEvent.click(await screen.findByText('PDF'))
    await userEvent.click(await downloadButton())

    await waitFor(() =>
      expect(download).toHaveBeenCalledWith('downtime', 'pdf', {
        from: '2026-10-01',
        to: '2026-10-31',
        departmentId: 'dep-1',
      }),
    )
    await waitFor(() => expect(click).toHaveBeenCalledOnce())
    expect(router.state.location.search).toContain('format=pdf')
  })

  it('offers only the filters of the report and leaves out the others', async () => {
    const download = vi.spyOn(reportsApi, 'download').mockResolvedValue(DOWNLOADED)
    renderRoutes(
      routes,
      '/reports?report=downtime&departmentId=dep-1&from=2026-10-01&to=2026-10-31',
    )
    expect(await screen.findByLabelText('Department')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('radio', { name: 'CAPA status' }))

    expect(screen.queryByLabelText('Department')).not.toBeInTheDocument()
    expect(screen.getByText('Due between')).toBeInTheDocument()
    await userEvent.click(screen.getByLabelText('Status'))
    await userEvent.click(await screen.findByTitle('In progress'))
    await userEvent.click(await downloadButton())
    await waitFor(() =>
      expect(download).toHaveBeenCalledWith('capa-status', 'csv', {
        from: '2026-10-01',
        to: '2026-10-31',
        status: 'IN_PROGRESS',
      }),
    )
  })

  it('prepares a report that is too large in the background without asking again', async () => {
    vi.spyOn(reportsApi, 'download').mockRejectedValue(
      toApiError(apiProblem(422, 'REPORT_TOO_LARGE', 'This report has 61,250 rows.')),
    )
    const request = vi.spyOn(reportsApi, 'requestExport').mockResolvedValue(PENDING)
    renderRoutes(routes, '/reports')

    await userEvent.click(await downloadButton())

    expect(await screen.findByText('Your file is being prepared')).toBeInTheDocument()
    expect(request).toHaveBeenCalledWith('equipment-history', 'csv', {})
    expect(click).not.toHaveBeenCalled()
    expect(screen.queryByText('This report has 61,250 rows.')).not.toBeInTheDocument()
    // The list is read again, so the new file shows up.
    await waitFor(() => expect(reportsApi.exports).toHaveBeenCalledTimes(2))
  })

  it('shows any other problem', async () => {
    vi.spyOn(reportsApi, 'download').mockRejectedValue(
      toApiError(apiProblem(422, 'INVALID_PERIOD', 'The period can be at most 5 years.')),
    )
    const request = vi.spyOn(reportsApi, 'requestExport')
    renderRoutes(routes, '/reports')

    await userEvent.click(await downloadButton())

    expect(await screen.findByText('The period can be at most 5 years.')).toBeInTheDocument()
    expect(request).not.toHaveBeenCalled()
  })

  it('lists the prepared files and downloads one that is ready', async () => {
    vi.mocked(reportsApi.exports).mockResolvedValue(
      page([PENDING, file(), file({ ...PENDING, id: 'exp-3', status: 'FAILED' })]),
    )
    const download = vi.spyOn(reportsApi, 'downloadExport').mockResolvedValue(DOWNLOADED)
    renderRoutes(routes, '/reports')

    const files = within(await screen.findByRole('table'))
    expect(await files.findByText('Being prepared')).toBeInTheDocument()
    expect(files.getByText('Failed')).toBeInTheDocument()
    expect(files.getByText('61,250 rows, 7.4 MB')).toBeInTheDocument()
    expect(files.getAllByRole('button', { name: /^Download/ })).toHaveLength(1)

    await userEvent.click(files.getByRole('button', { name: /^Download downtime_/ }))
    await waitFor(() => expect(download).toHaveBeenCalledWith('exp-1'))
    await waitFor(() => expect(click).toHaveBeenCalledOnce())
  })

  it('looks again while a file is being prepared', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    vi.mocked(reportsApi.exports)
      .mockResolvedValueOnce(page([PENDING]))
      .mockResolvedValue(page([file()]))
    renderRoutes(routes, '/reports')
    expect(await screen.findByText('Being prepared')).toBeInTheDocument()

    await vi.advanceTimersByTimeAsync(5_000)

    expect(await screen.findByText('Ready')).toBeInTheDocument()
    await vi.advanceTimersByTimeAsync(20_000)
    expect(reportsApi.exports).toHaveBeenCalledTimes(2)
  })

  it('is only for people who may see reports', async () => {
    await signIn([Permission.WORK_ORDER_READ])
    renderRoutes(routes, '/reports')

    await waitFor(() => expect(screen.queryByText('Export reports')).not.toBeInTheDocument())
    expect(reportsApi.exports).not.toHaveBeenCalled()
  })
})

describe('reportsApi', () => {
  it('takes the file name from the response', async () => {
    const get = vi.spyOn(apiClient, 'get').mockResolvedValue({
      data: new Blob(['a']),
      headers: { 'content-disposition': 'attachment; filename="downtime_2026-10-01.csv"' },
    })

    const downloaded = await reportsApi.download('downtime', 'csv', { from: '2026-10-01' })

    expect(downloaded.name).toBe('downtime_2026-10-01.csv')
    expect(get).toHaveBeenCalledWith('/reports/downtime', {
      params: { format: 'csv', from: '2026-10-01' },
      responseType: 'blob',
    })
  })

  it('saves a file under its name', () => {
    saveFile(DOWNLOADED)

    expect((click.mock.contexts[0] as HTMLAnchorElement).download).toBe('downtime.csv')
  })

  it('says how large a file is', () => {
    expect(formatFileSize(512)).toBe('512 bytes')
    expect(formatFileSize(1_500)).toBe('1.5 KB')
    expect(formatFileSize(7_400_000)).toBe('7.4 MB')
  })

  it('opens the reports page from a notification', () => {
    expect(targetPath({ type: 'REPORT_EXPORT', id: 'exp-1' })).toBe('/reports')
  })
})
