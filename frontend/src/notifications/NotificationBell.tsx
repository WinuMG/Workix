import {
  AlertOutlined,
  ArrowLeftOutlined,
  BellOutlined,
  CalendarOutlined,
  DownloadOutlined,
  InboxOutlined,
  SettingOutlined,
  ToolOutlined,
  WarningOutlined,
} from '@ant-design/icons'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Badge, Button, Empty, Flex, Popover, Skeleton, Switch, Typography, theme } from 'antd'
import { useState, type ReactNode } from 'react'
import { useNavigate } from 'react-router'
import { formatDateTime } from '../admin/format'
import { IconChip } from '../admin/ui/IconChip'
import type { Tone } from '../admin/ui/tones'
import { toApiError } from '../api/errors'
import { useAuth } from '../auth/useAuth'
import {
  notificationsApi,
  targetPath,
  TYPE,
  type AppNotification,
  type NotificationType,
} from './notificationsApi'

/** FR-11: the app looks for new notifications every 30 seconds. */
export const POLL_INTERVAL = 30_000

const PAGE_SIZE = 10

const ICON: Record<NotificationType, { icon: ReactNode; tone: Tone }> = {
  BREAKDOWN_REPORTED: { icon: <WarningOutlined />, tone: 'serious' },
  WORK_ORDER_ASSIGNED: { icon: <ToolOutlined />, tone: 'accent' },
  CRITICAL_WORK_ORDER: { icon: <AlertOutlined />, tone: 'critical' },
  MAINTENANCE_OVERDUE: { icon: <CalendarOutlined />, tone: 'warning' },
  LOW_STOCK: { icon: <InboxOutlined />, tone: 'warning' },
  REPORT_EXPORT: { icon: <DownloadOutlined />, tone: 'accent' },
}

/**
 * The bell in the top bar (US-11.1, sub-task 11.1.2): how many notifications are unread, checked every 30 seconds
 * while the page is visible, and the list behind it. A check that fails is not reported; the next one follows soon.
 */
export function NotificationBell() {
  const { user } = useAuth()
  const [open, setOpen] = useState(false)
  const [view, setView] = useState<'list' | 'settings'>('list')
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
      onOpenChange={(next) => {
        setOpen(next)
        setView('list')
      }}
      destroyOnHidden
      styles={{ container: { padding: 0 } }}
      content={
        <div style={{ width: 'min(400px, calc(100vw - 32px))' }}>
          {view === 'list' ? (
            <NotificationList
              queryKey={queryKey}
              unread={count}
              onSettings={() => setView('settings')}
              onOpened={() => setOpen(false)}
            />
          ) : (
            <NotificationSettings queryKey={queryKey} onBack={() => setView('list')} />
          )}
        </div>
      }
    >
      <Button
        type="text"
        aria-label={count > 0 ? `Notifications, ${count} unread` : 'Notifications'}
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

function PanelHeader({ title, start, actions }: PanelHeaderProps) {
  const { token } = theme.useToken()
  return (
    <Flex
      align="center"
      justify="space-between"
      gap={8}
      style={{
        padding: '8px 8px 8px 16px',
        borderBottom: `1px solid ${token.colorBorderSecondary}`,
      }}
    >
      <Flex align="center" gap={4}>
        {start}
        <Typography.Text strong>{title}</Typography.Text>
      </Flex>
      <Flex align="center" gap={4}>
        {actions}
      </Flex>
    </Flex>
  )
}

interface PanelHeaderProps {
  title: string
  start?: ReactNode
  actions?: ReactNode
}

function NotificationList({
  queryKey,
  unread,
  onSettings,
  onOpened,
}: {
  queryKey: unknown[]
  unread: number
  onSettings: () => void
  onOpened: () => void
}) {
  const [size, setSize] = useState(PAGE_SIZE)
  const queryClient = useQueryClient()
  const navigate = useNavigate()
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
      <PanelHeader
        title="Notifications"
        actions={
          <>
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
              onClick={onSettings}
            />
          </>
        }
      />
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
  const { icon, tone } = ICON[notification.type]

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

/** Which types to get (sub-task 11.1.3). Notifications about Critical items come regardless; the page says so. */
function NotificationSettings({ queryKey, onBack }: { queryKey: unknown[]; onBack: () => void }) {
  const queryClient = useQueryClient()
  const key = [...queryKey, 'preferences']
  const preferences = useQuery({ queryKey: key, queryFn: notificationsApi.preferences })
  const save = useMutation({
    mutationFn: notificationsApi.savePreference,
    onSuccess: (saved) => queryClient.setQueryData(key, saved),
  })

  return (
    <>
      <PanelHeader
        title="Notify me about"
        start={
          <Button type="text" aria-label="Back" icon={<ArrowLeftOutlined />} onClick={onBack} />
        }
      />
      <Flex vertical gap={16} style={{ padding: 16 }}>
        {preferences.isPending && <Skeleton active title={false} paragraph={{ rows: 3 }} />}
        {preferences.data?.length === 0 && (
          <Typography.Text type="secondary">
            Your role does not get notifications at the moment.
          </Typography.Text>
        )}
        {preferences.data?.map(({ type, inApp }) => (
          <Flex key={type} align="center" justify="space-between" gap={16}>
            <Flex vertical>
              <span id={`notify-${type}`}>{TYPE[type].label}</span>
              <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                {type === 'CRITICAL_WORK_ORDER' ? 'Always on' : TYPE[type].hint}
              </Typography.Text>
            </Flex>
            <Switch
              aria-labelledby={`notify-${type}`}
              checked={inApp || type === 'CRITICAL_WORK_ORDER'}
              disabled={type === 'CRITICAL_WORK_ORDER'}
              loading={save.isPending && save.variables?.type === type}
              onChange={(checked) => save.mutate({ type, inApp: checked })}
            />
          </Flex>
        ))}
        {!!preferences.data?.length && (
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            Notifications about Critical items cannot be turned off.
          </Typography.Text>
        )}
      </Flex>
    </>
  )
}
