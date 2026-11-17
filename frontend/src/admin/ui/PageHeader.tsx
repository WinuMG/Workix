import { Flex, Space, Typography, theme } from 'antd'
import type { ReactNode } from 'react'
import { IconChip } from './IconChip'

/**
 * The top of an admin page: what the page is, one line on what it is for, and the actions that belong to the
 * whole page. Every admin page starts with one, so they all look like parts of the same product.
 */
export function PageHeader({
  icon,
  title,
  description,
  actions,
}: {
  icon: ReactNode
  title: string
  description?: string
  actions?: ReactNode
}) {
  const { token } = theme.useToken()

  return (
    <div
      style={{
        background: `linear-gradient(120deg, ${token.colorPrimaryBg} 0%, ${token.colorBgContainer} 58%)`,
        border: `1px solid ${token.colorBorderSecondary}`,
        borderRadius: token.borderRadiusLG,
        padding: 20,
      }}
    >
      <Flex align="center" justify="space-between" gap={16} wrap>
        <Flex align="center" gap={16}>
          <IconChip icon={icon} variant="solid" size={48} />
          <Flex vertical gap={2}>
            <Typography.Title level={2} style={{ margin: 0, fontSize: 24, lineHeight: 1.25 }}>
              {title}
            </Typography.Title>
            {description && (
              <Typography.Text type="secondary" style={{ maxWidth: 640 }}>
                {description}
              </Typography.Text>
            )}
          </Flex>
        </Flex>
        {actions && (
          <Space wrap size={8}>
            {actions}
          </Space>
        )}
      </Flex>
    </div>
  )
}
