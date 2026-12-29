import {
  BellOutlined,
  LogoutOutlined,
  MenuFoldOutlined,
  MenuUnfoldOutlined,
  QuestionCircleOutlined,
  UserOutlined,
} from '../admin/ui/icons'
import {
  Avatar,
  Button,
  Dropdown,
  Flex,
  Grid,
  Layout,
  Menu,
  Tooltip,
  Typography,
  theme,
  type MenuProps,
} from 'antd'
import { useEffect, useMemo, useRef, useState } from 'react'
import { Outlet, useLocation, useNavigate } from 'react-router'
import { ButtonLink } from '../admin/ui/ButtonLink'
import { useAuth, usePermissionCheck } from '../auth/useAuth'
import { NotificationBell } from '../notifications/NotificationBell'
import { NAVIGATION, selectedNavKey, visibleNavigation } from './navigation'

const { Header, Sider, Content } = Layout

/**
 * The page frame around every logged-in page: side menu, top bar with the user menu, and the page content.
 * - Desktop (lg and wider): menu with labels, can be collapsed.
 * - Tablet (md to lg): menu starts collapsed to icons to leave room for content.
 * - Phone (below md): menu is hidden and slides in over the content from the top-bar button.
 */
export function AppLayout() {
  const screens = Grid.useBreakpoint()
  const isDesktop = screens.lg ?? true
  const isPhone = screens.md === false
  const [collapsedByUser, setCollapsedByUser] = useState<boolean | null>(null)
  const collapsed = collapsedByUser ?? !isDesktop

  const { user, logout } = useAuth()
  const hasPermission = usePermissionCheck()
  const navigate = useNavigate()
  const location = useLocation()
  const { token } = theme.useToken()
  const content = useRef<HTMLElement>(null)
  const shownPath = useRef(location.pathname)

  // A new page starts at its top, also for the keyboard and for screen readers. A page that already put the cursor
  // into one of its fields keeps it there.
  useEffect(() => {
    if (shownPath.current === location.pathname) {
      return
    }
    shownPath.current = location.pathname
    if (!content.current?.contains(document.activeElement)) {
      content.current?.focus({ preventScroll: true })
    }
  }, [location.pathname])

  const menuCoversPage = isPhone && !collapsed
  useEffect(() => {
    if (!menuCoversPage) {
      return
    }
    const close = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setCollapsedByUser(true)
      }
    }
    document.addEventListener('keydown', close)
    return () => document.removeEventListener('keydown', close)
  }, [menuCoversPage])

  const navigation = useMemo(() => visibleNavigation(NAVIGATION, hasPermission), [hasPermission])
  const menuItems: MenuProps['items'] = navigation.map((group) => ({
    type: 'group',
    key: group.label,
    label: collapsed && !isPhone ? null : group.label,
    children: group.items.map((item) => ({ key: item.path, icon: item.icon, label: item.label })),
  }))

  const userMenu: MenuProps = {
    items: [
      {
        key: 'identity',
        disabled: true,
        label: (
          <Flex vertical>
            <Typography.Text strong>{user?.fullName}</Typography.Text>
            <Typography.Text type="secondary">{user?.email}</Typography.Text>
          </Flex>
        ),
      },
      { type: 'divider' },
      { key: 'notifications', icon: <BellOutlined />, label: 'Notification settings' },
      { key: 'help', icon: <QuestionCircleOutlined />, label: 'Help' },
      { key: 'logout', icon: <LogoutOutlined />, label: 'Log out', danger: true },
    ],
    onClick: ({ key }) => {
      if (key === 'logout') {
        void logout()
      } else if (key === 'notifications') {
        navigate('/notifications/preferences')
      } else if (key === 'help') {
        navigate('/help')
      }
    },
  }

  return (
    <Layout style={{ minHeight: '100vh' }}>
      <a className="workix-skip-link" href="#content">
        Skip to the content
      </a>
      <Sider
        className="workix-sider"
        theme="light"
        width={232}
        collapsible
        collapsed={collapsed}
        collapsedWidth={isPhone ? 0 : 72}
        trigger={null}
        style={{
          borderRight: `1px solid ${token.colorBorderSecondary}`,
          ...(isPhone && { position: 'fixed', insetBlock: 0, zIndex: 20 }),
          // Closed on a phone, its entries must not be reached with the keyboard either.
          ...(isPhone && collapsed && { visibility: 'hidden' }),
        }}
      >
        <Flex align="center" gap={10} style={{ height: 64, paddingInline: collapsed ? 19 : 18 }}>
          <span
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              justifyContent: 'center',
              width: 34,
              height: 34,
              flex: 'none',
              borderRadius: 10,
              background: token.colorPrimaryBg,
            }}
          >
            <img src="/favicon.svg" alt="" width={20} height={20} />
          </span>
          {!collapsed && (
            <Typography.Text strong style={{ fontSize: 20 }}>
              Workix
            </Typography.Text>
          )}
        </Flex>
        <nav aria-label="Main menu">
          <Menu
            mode="inline"
            items={menuItems}
            selectedKeys={[selectedNavKey(navigation, location.pathname) ?? '']}
            onClick={({ key }) => {
              navigate(key)
              if (isPhone) {
                setCollapsedByUser(true)
              }
            }}
            style={{ borderInlineEnd: 'none' }}
          />
        </nav>
      </Sider>
      {menuCoversPage && (
        <div
          aria-hidden
          onClick={() => setCollapsedByUser(true)}
          style={{ position: 'fixed', inset: 0, zIndex: 10, background: token.colorBgMask }}
        />
      )}
      <Layout>
        <Header
          style={{
            background: token.colorBgContainer,
            borderBottom: `1px solid ${token.colorBorderSecondary}`,
            paddingInline: 16,
            position: 'sticky',
            top: 0,
            zIndex: 5,
          }}
        >
          <Flex align="center" justify="space-between" style={{ height: '100%' }}>
            <Button
              type="text"
              aria-label={collapsed ? 'Open menu' : 'Close menu'}
              icon={collapsed ? <MenuUnfoldOutlined /> : <MenuFoldOutlined />}
              onClick={() => setCollapsedByUser(!collapsed)}
            />
            <Flex align="center" gap={4}>
              <Tooltip title="Help">
                <ButtonLink
                  to="/help"
                  type="text"
                  aria-label="Help"
                  icon={<QuestionCircleOutlined style={{ fontSize: 18 }} />}
                />
              </Tooltip>
              <NotificationBell />
              <Dropdown menu={userMenu} trigger={['click']} placement="bottomRight">
                <Button
                  type="text"
                  aria-label={`User menu, ${user?.fullName}`}
                  style={{ height: 48 }}
                >
                  <Flex align="center" gap={8}>
                    <Avatar size="small" icon={<UserOutlined />} />
                    {!isPhone && <span>{user?.fullName}</span>}
                  </Flex>
                </Button>
              </Dropdown>
            </Flex>
          </Flex>
        </Header>
        <Content
          id="content"
          ref={content}
          tabIndex={-1}
          style={{ padding: isPhone ? 12 : 24, outline: 'none' }}
        >
          <Outlet />
        </Content>
      </Layout>
    </Layout>
  )
}
