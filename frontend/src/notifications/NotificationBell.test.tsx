import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from '../api/errors'
import { page, renderRoutes, signIn } from '../test/utils'
import { NotificationBell, POLL_INTERVAL } from './NotificationBell'
import { notificationsApi, type AppNotification } from './notificationsApi'

function notification(overrides: Partial<AppNotification> = {}): AppNotification {
  return {
    id: 'n-1',
    type: 'WORK_ORDER_ASSIGNED',
    critical: false,
    title: 'WO-000042 was assigned to you',
    message: 'PRS-01 Main press, High priority. You are the lead technician.',
    target: { type: 'WORK_ORDER', id: 'wo-42' },
    createdAt: '2026-11-02T08:00:00.123456Z',
    readAt: null,
    ...overrides,
  }
}

const read = notification({
  id: 'n-2',
  type: 'LOW_STOCK',
  title: 'Low stock: BRG-6204 Ball bearing',
  target: { type: 'SPARE_PART', id: 'part-1' },
  createdAt: '2026-11-01T08:00:00Z',
  readAt: '2026-11-01T09:00:00Z',
})

function renderBell() {
  return renderRoutes(
    [
      { path: '/', element: <NotificationBell /> },
      { path: '/work-orders/:id', element: <p>Work order page</p> },
      { path: '/inventory/parts/:id', element: <p>Part page</p> },
    ],
    '/',
  )
}

beforeEach(async () => {
  await signIn()
  vi.spyOn(notificationsApi, 'unreadCount').mockResolvedValue(1)
  vi.spyOn(notificationsApi, 'list').mockResolvedValue(page([notification(), read]))
})

describe('the notification bell', () => {
  it('shows the unread count and checks for new ones every 30 seconds', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const unreadCount = vi.spyOn(notificationsApi, 'unreadCount').mockResolvedValue(0)
    renderBell()
    await screen.findByRole('button', { name: 'Notifications' })
    await waitFor(() => expect(unreadCount).toHaveBeenCalledTimes(1))

    unreadCount.mockResolvedValue(3)
    await act(() => vi.advanceTimersByTimeAsync(POLL_INTERVAL - 5_000))
    expect(unreadCount).toHaveBeenCalledTimes(1)
    await act(() => vi.advanceTimersByTimeAsync(5_000))

    expect(POLL_INTERVAL).toBe(30_000)
    expect(await screen.findByRole('button', { name: 'Notifications, 3 unread' })).toBeVisible()
  })

  it('keeps quiet when a check fails', async () => {
    vi.spyOn(notificationsApi, 'unreadCount').mockRejectedValue(new ApiError(403, 'X', 'Refused'))
    renderBell()

    await waitFor(() => expect(notificationsApi.unreadCount).toHaveBeenCalled())
    expect(screen.getByRole('button', { name: 'Notifications' })).toBeVisible()
    expect(screen.queryByText('Refused')).not.toBeInTheDocument()
  })

  it('lists notifications, and opening one marks it as read and goes to its record', async () => {
    const markRead = vi.spyOn(notificationsApi, 'markRead').mockResolvedValue(read)
    const { router } = renderBell()
    await userEvent.click(await screen.findByRole('button', { name: 'Notifications, 1 unread' }))

    const list = await screen.findByRole('list', { name: 'Notifications' })
    const [first, second] = within(list).getAllByRole('button')
    expect(first).toHaveTextContent('WO-000042 was assigned to you')
    expect(first).toHaveTextContent('Unread')
    expect(second).toHaveTextContent('Low stock: BRG-6204 Ball bearing')
    expect(second).not.toHaveTextContent('Unread')

    await userEvent.click(first)
    expect(markRead.mock.calls[0][0]).toBe('n-1')
    expect(await screen.findByText('Work order page')).toBeVisible()
    expect(router.state.location.pathname).toBe('/work-orders/wo-42')
  })

  it('does not mark one that was read before again', async () => {
    const markRead = vi.spyOn(notificationsApi, 'markRead')
    const { router } = renderBell()
    await userEvent.click(await screen.findByRole('button', { name: 'Notifications, 1 unread' }))
    await userEvent.click(await screen.findByText('Low stock: BRG-6204 Ball bearing'))

    await waitFor(() => expect(router.state.location.pathname).toBe('/inventory/parts/part-1'))
    expect(markRead).not.toHaveBeenCalled()
  })

  it('marks as read only what the list shows', async () => {
    const markAllRead = vi.spyOn(notificationsApi, 'markAllRead').mockImplementation(async () => {
      vi.mocked(notificationsApi.unreadCount).mockResolvedValue(0)
      return 0
    })
    renderBell()
    await userEvent.click(await screen.findByRole('button', { name: 'Notifications, 1 unread' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Mark all as read' }))

    expect(markAllRead.mock.calls[0][0]).toBe('2026-11-02T08:00:00.123456Z')
    expect(await screen.findByRole('button', { name: 'Notifications' })).toBeVisible()
    await waitFor(() =>
      expect(screen.queryByRole('button', { name: 'Mark all as read' })).not.toBeInTheDocument(),
    )
  })

  it('says so when there is nothing, and offers another try when the list cannot load', async () => {
    vi.spyOn(notificationsApi, 'unreadCount').mockResolvedValue(0)
    const list = vi
      .spyOn(notificationsApi, 'list')
      .mockRejectedValueOnce(new ApiError(403, 'X', 'Could not load'))
      .mockResolvedValue(page([]))
    renderBell()
    await userEvent.click(await screen.findByRole('button', { name: 'Notifications' }))

    // The panel fades in, so it is in the document before it can be seen.
    const problem = await screen.findByText('Could not load')
    await waitFor(() => expect(problem).toBeVisible())
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByText(/Nothing yet/)).toBeVisible()
    expect(list).toHaveBeenCalledTimes(2)
  })
})

describe('notification settings', () => {
  it('turns a type off, but not the critical ones', async () => {
    vi.spyOn(notificationsApi, 'preferences').mockResolvedValue([
      { type: 'BREAKDOWN_REPORTED', inApp: true },
      { type: 'CRITICAL_WORK_ORDER', inApp: true },
    ])
    const save = vi.spyOn(notificationsApi, 'savePreference').mockResolvedValue([
      { type: 'BREAKDOWN_REPORTED', inApp: false },
      { type: 'CRITICAL_WORK_ORDER', inApp: true },
    ])
    renderBell()
    await userEvent.click(await screen.findByRole('button', { name: 'Notifications, 1 unread' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Notification settings' }))

    const breakdowns = await screen.findByRole('switch', { name: 'Breakdowns' })
    expect(breakdowns).toBeChecked()
    const critical = screen.getByRole('switch', { name: 'Critical work orders' })
    expect(critical).toBeChecked()
    expect(critical).toBeDisabled()
    expect(
      screen.getByText('Notifications about Critical items cannot be turned off.'),
    ).toBeInTheDocument()

    await userEvent.click(breakdowns)
    expect(save.mock.calls[0][0]).toEqual({ type: 'BREAKDOWN_REPORTED', inApp: false })
    await waitFor(() => expect(breakdowns).not.toBeChecked())
  })
})
