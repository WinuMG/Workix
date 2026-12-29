import { BellOutlined, LockOutlined } from '../admin/ui/icons'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { App, Button, Card, Empty, Flex, Result, Skeleton, Switch, Typography, theme } from 'antd'
import { IconChip } from '../admin/ui/IconChip'
import { PageHeader } from '../admin/ui/PageHeader'
import { toApiError } from '../api/errors'
import { useAuth } from '../auth/useAuth'
import { notificationsApi, type NotificationPreference } from './notificationsApi'
import { GROUPS, TYPE } from './notificationTypes'

/** What it is about, then one narrow column per way to be told. Fits a phone as it is. */
const COLUMNS = 'minmax(0, 1fr) 64px 64px'

/**
 * Which notifications the logged-in user gets, in the app and by email (US-11.3, sub-task 11.3.2). It lists the types
 * that can concern them. Every switch saves at once.
 */
export function NotificationPreferencesPage() {
  const { user } = useAuth()
  const { message } = App.useApp()
  const queryClient = useQueryClient()
  const queryKey = ['notifications', user?.id, 'preferences']
  const preferences = useQuery({ queryKey, queryFn: notificationsApi.preferences })
  const save = useMutation({
    mutationFn: notificationsApi.savePreference,
    onSuccess: (saved) => {
      queryClient.setQueryData(queryKey, saved)
      void message.success({ content: 'Saved', key: 'notification-preferences' })
    },
  })

  const groups = GROUPS.map(({ title, types }) => ({
    title,
    items: types.flatMap((type) => preferences.data?.find((item) => item.type === type) ?? []),
  })).filter(({ items }) => items.length > 0)

  return (
    <Flex vertical gap={16} style={{ maxWidth: 880 }}>
      <PageHeader
        icon={<BellOutlined />}
        title="Notification settings"
        description={`Choose what you hear about in the app and by email. Emails go to ${user?.email ?? 'your address'}.`}
      />
      {preferences.isPending ? (
        <Card>
          <Skeleton active paragraph={{ rows: 8 }} />
        </Card>
      ) : preferences.isError ? (
        <Card>
          <Result
            status="warning"
            title="Your settings could not be loaded"
            subTitle={toApiError(preferences.error).message}
            extra={<Button onClick={() => void preferences.refetch()}>Try again</Button>}
          />
        </Card>
      ) : groups.length === 0 ? (
        <Card>
          <Empty
            image={<BellOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
            description="Your role does not get notifications at the moment."
          />
        </Card>
      ) : (
        <>
          {groups.map(({ title, items }) => (
            <PreferenceGroup
              key={title}
              title={title}
              items={items}
              saving={save.isPending ? save.variables : undefined}
              onChange={save.mutate}
            />
          ))}
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            <LockOutlined /> In the app, notifications about Critical items always reach you, even
            when you turn their type off.
          </Typography.Text>
        </>
      )}
    </Flex>
  )
}

function PreferenceGroup({
  title,
  items,
  saving,
  onChange,
}: {
  title: string
  items: NotificationPreference[]
  /** The choice on its way to the server. */
  saving: NotificationPreference | undefined
  onChange: (preference: NotificationPreference) => void
}) {
  const { token } = theme.useToken()
  const row = { display: 'grid', gridTemplateColumns: COLUMNS, columnGap: 8, alignItems: 'center' }

  return (
    <Card styles={{ body: { padding: 0 } }}>
      <section aria-label={title}>
        <div
          style={{
            ...row,
            padding: '12px 16px',
            background: token.colorFillAlter,
            borderRadius: `${token.borderRadiusLG}px ${token.borderRadiusLG}px 0 0`,
          }}
        >
          <Typography.Title level={2} style={{ margin: 0, fontSize: 15 }}>
            {title}
          </Typography.Title>
          {['In app', 'Email'].map((column) => (
            <Typography.Text
              key={column}
              type="secondary"
              aria-hidden
              style={{ fontSize: 13, textAlign: 'center' }}
            >
              {column}
            </Typography.Text>
          ))}
        </div>
        {items.map((item) => {
          const { label, hint, emailHint, icon, tone, alwaysInApp = false } = TYPE[item.type]
          const own = saving?.type === item.type ? saving : undefined
          return (
            <div
              key={item.type}
              role="group"
              aria-label={label}
              style={{
                ...row,
                padding: '14px 16px',
                borderTop: `1px solid ${token.colorBorderSecondary}`,
              }}
            >
              <Flex gap={12} align="center" style={{ minWidth: 0 }}>
                <IconChip icon={icon} tone={tone} size={34} />
                <Flex vertical style={{ minWidth: 0 }}>
                  <Typography.Text strong>{label}</Typography.Text>
                  <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                    {hint} {emailHint}
                    {alwaysInApp && ' Always on in the app.'}
                  </Typography.Text>
                </Flex>
              </Flex>
              <Switch
                aria-label={`${label} in the app`}
                checked={own?.inApp ?? (item.inApp || alwaysInApp)}
                disabled={alwaysInApp || own !== undefined}
                loading={own !== undefined && own.inApp !== item.inApp}
                onChange={(inApp) => onChange({ ...item, inApp })}
                style={{ justifySelf: 'center' }}
              />
              <Switch
                aria-label={`${label} by email`}
                checked={own?.email ?? item.email}
                disabled={own !== undefined}
                loading={own !== undefined && own.email !== item.email}
                onChange={(email) => onChange({ ...item, email })}
                style={{ justifySelf: 'center' }}
              />
            </div>
          )
        })}
      </section>
    </Card>
  )
}
