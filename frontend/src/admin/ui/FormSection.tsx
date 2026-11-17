import { Flex, Typography, theme } from 'antd'
import type { ReactNode } from 'react'
import { IconChip } from './IconChip'

/** One group of form fields: an icon and a heading, then the fields, so a long form stays scannable. */
export function FormSection({
  icon,
  title,
  extra,
  children,
}: {
  icon: ReactNode
  title: string
  extra?: string
  children: ReactNode
}) {
  const { token } = theme.useToken()

  return (
    <section
      className="workix-section"
      aria-label={title}
      style={{
        border: `1px solid ${token.colorBorderSecondary}`,
        borderRadius: token.borderRadiusLG,
        padding: '16px 16px 2px',
        marginBottom: 16,
        background: token.colorBgContainer,
      }}
    >
      <Flex gap={12} align="flex-start" style={{ marginBottom: extra ? 4 : 12 }}>
        <IconChip icon={icon} size={32} />
        <Flex vertical gap={2} style={{ minWidth: 0 }}>
          <Typography.Text strong style={{ fontSize: 15 }}>
            {title}
          </Typography.Text>
          {extra && (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              {extra}
            </Typography.Text>
          )}
        </Flex>
      </Flex>
      <div style={{ marginTop: 12 }}>{children}</div>
    </section>
  )
}
