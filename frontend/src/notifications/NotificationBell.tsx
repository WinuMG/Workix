import { BellOutlined, SettingOutlined } from '../admin/ui/icons'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Badge, Button, Empty, Flex, Popover, Skeleton, Typography, theme } from 'antd'
import { useState } from 'react'
import { useNavigate } from 'react-router'
import { formatDateTime } from '../admin/format'
import { IconChip } from '../admin/ui/IconChip'
import { toApiError } from '../api/errors'
import { useAuth } from '../auth/useAuth'
import { notificationsApi, targetPath, type AppNotification } from './notificationsApi'
import { TYPE } from './notificationTypes'

/** FR-11: the app looks for new notifications every 30 seconds. */
export const POLL_INTERVAL = 30_000

const PAGE_SIZE = 10

/**
 * The bell in the top bar (US-11.1, sub-task 11.1.2): how many notifications are unread, checked every 30 seconds
 * while the page is visible, and the list behind it. A check that fails is not reported; the next one follows soon.
 */
export function NotificationBell() {
  const { user } = useAuth()
  const [open, setOpen] = useState(false)
  // Per user, so someone who logs in after another person never sees that person's notifications.
  const queryKey = ['notifications', user?.id]

  const unread = useQuery({
    queryKey: [...queryKey, 'unread'],
    queryFn: notificationsApi.unreadCount,
    refetchInterval: POLL_INTERVAL,
    refetchOnWindowFocus: true,
    staleTime: 0,
    meta: { silent: true },
  })
  const count = unread.data ?? 0

  return (
    <Popover
      trigger="click"
      placement="bottomRight"
      arrow={false}
      open={open}
      onOpenChange={setOpen}
      destroyOnHidden
      styles={{ container: { padding: 0 } }}
      content={
        // It ends below the bell, which has the user menu to its right: on a phone that much less fits.
        <div style={{ width: 'min(400px, calc(100vw - 88px))' }}>
          <NotificationList queryKey={queryKey} unread={count} onOpened={() => setOpen(false)} />
        </div>
      }
    >
      <Button
        type="text"
        aria-label={
          count > 0 ? `Notifications, ${count > 99 ? '99+' : count} unread` : 'Notifications'
        }
        style={{ height: 48, width: 48 }}
        icon={
          <Badge count={count} size="small" overflowCount={99}>
            <BellOutlined style={{ fontSize: 18 }} />
          </Badge>
        }
      />
    </Popover>
  )
}

function NotificationList({
  queryKey,
  unread,
  onOpened,
}: {
  queryKey: unknown[]
  unread: number
  onOpened: () => void
}) {
  const [size, setSize] = useState(PAGE_SIZE)
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const { token } = theme.useToken()
  // The count is part of the key: when the bell finds new ones while the list is open, the list follows.
  const list = useQuery({
    queryKey: [...queryKey, 'list', size, unread],
    queryFn: () => notificationsApi.list(size),
    placeholderData: keepPreviousData,
    staleTime: 0,
    meta: { silent: true },
  })
  const refresh = () => queryClient.invalidateQueries({ queryKey })
  const markRead = useMutation({
    mutationFn: notificationsApi.markRead,
    // The record opens either way; the notification just stays unread when this fails.
    meta: { silent: true },
    onSuccess: refresh,
  })
  const markAllRead = useMutation({ mutationFn: notificationsApi.markAllRead, onSuccess: refresh })

  const items = list.data?.content ?? []
  const open = (notification: AppNotification) => {
    if (!notification.readAt) {
      markRead.mutate(notification.id)
    }
    onOpened()
    navigate(targetPath(notification.target))
  }

  return (
    <>
      <Flex
        align="center"
        justify="space-between"
        gap={8}
        style={{
          padding: '8px 8px 8px 16px',
          borderBottom: `1px solid ${token.colorBorderSecondary}`,
        }}
      >
        <Typography.Text strong>Notifications</Typography.Text>
        <Flex align="center" gap={4}>
          {unread > 0 && items.length > 0 && (
            <Button
              type="link"
              size="small"
              loading={markAllRead.isPending}
              onClick={() => markAllRead.mutate(items[0].createdAt)}
            >
              Mark all as read
            </Button>
          )}
          <Button
            type="text"
            aria-label="Notification settings"
            icon={<SettingOutlined />}
            onClick={() => {
              onOpened()
              navigate('/notifications/preferences')
            }}
          />
        </Flex>
      </Flex>
      <div style={{ maxHeight: 'min(480px, 70vh)', overflowY: 'auto' }}>
        {list.isPending ? (
          <Skeleton active paragraph={{ rows: 3 }} style={{ padding: 16 }} />
        ) : list.isError ? (
          <Flex vertical align="center" gap={8} style={{ padding: 24 }}>
            <Typography.Text type="secondary">{toApiError(list.error).message}</Typography.Text>
            <Button size="small" onClick={() => void list.refetch()}>
              Try again
            </Button>
          </Flex>
        ) : items.length === 0 ? (
          <Empty
            image={<BellOutlined style={{ fontSize: 32, opacity: 0.35 }} />}
            styles={{ image: { height: 40 } }}
            description="Nothing yet. What concerns you will show up here."
            style={{ padding: 24 }}
          />
        ) : (
          <ul aria-label="Notifications" style={{ listStyle: 'none', margin: 0, padding: 0 }}>
            {items.map((notification) => (
              <li key={notification.id}>
                <NotificationItem notification={notification} onOpen={() => open(notification)} />
              </li>
            ))}
          </ul>
        )}
        {items.length < (list.data?.totalElements ?? 0) && size < 100 && (
          <Button
            type="link"
            block
            loading={list.isFetching}
            onClick={() => setSize((current) => Math.min(100, current + PAGE_SIZE))}
          >
            Show older
          </Button>
        )}
      </div>
    </>
  )
}

function NotificationItem({
  notification,
  onOpen,
}: {
  notification: AppNotification
  onOpen: () => void
}) {
  const { token } = theme.useToken()
  const isUnread = notification.readAt === null
  const { icon, tone } = TYPE[notification.type]

  return (
    <button
      type="button"
      onClick={onOpen}
      style={{
        display: 'flex',
        gap: 12,
        width: '100%',
        padding: '12px 16px',
        border: 'none',
        borderBottom: `1px solid ${token.colorBorderSecondary}`,
        background: isUnread ? token.colorPrimaryBg : 'transparent',
        color: 'inherit',
        font: 'inherit',
        textAlign: 'start',
        cursor: 'pointer',
      }}
    >
      <IconChip icon={icon} tone={notification.critical ? 'critical' : tone} />
      <Flex vertical gap={2} style={{ minWidth: 0, flex: 1 }}>
        <Typography.Text strong={isUnread}>{notification.title}</Typography.Text>
        <Typography.Text type="secondary" style={{ fontSize: 13 }}>
          {notification.message}
        </Typography.Text>
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          {formatDateTime(notification.createdAt)}
          {isUnread && ' · Unread'}
        </Typography.Text>
      </Flex>
    </button>
  )
}
