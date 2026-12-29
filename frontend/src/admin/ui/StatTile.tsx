import { InfoCircleOutlined } from '@ant-design/icons'
import { Flex, Skeleton, Tooltip, Typography, theme } from 'antd'
import type { ReactNode } from 'react'
import { IconChip } from './IconChip'
import type { Tone } from './tones'

/** The row of tiles above a list. Fits as many per line as the window allows, down to one on a phone. */
export function StatRow({ children }: { children: ReactNode }) {
  return (
    <div
      style={{
        display: 'grid',
        gap: 12,
        gridTemplateColumns: 'repeat(auto-fit, minmax(190px, 1fr))',
      }}
    >
      {children}
    </div>
  )
}

/**
 * One number worth seeing before the list: a count, with the word for what it counts.
 * With `onClick` the tile also filters the list below it, and `active` marks the filter that is on. `definition`
 * says how the number is calculated, behind an info icon next to the label.
 */
export function StatTile({
  label,
  definition,
  value,
  hint,
  icon,
  tone = 'accent',
  loading = false,
  active = false,
  onClick,
}: {
  label: string
  definition?: string
  value: number | string | undefined
  hint?: string
  icon: ReactNode
  tone?: Tone
  loading?: boolean
  active?: boolean
  onClick?: () => void
}) {
  const { token } = theme.useToken()
  const clickable = onClick !== undefined

  return (
    <div
      role={clickable ? 'button' : 'group'}
      aria-label={clickable ? undefined : label}
      tabIndex={clickable ? 0 : undefined}
      aria-pressed={clickable ? active : undefined}
      onClick={onClick}
      onKeyDown={(event) => {
        if (clickable && (event.key === 'Enter' || event.key === ' ')) {
          event.preventDefault()
          onClick()
        }
      }}
      style={{
        background: token.colorBgContainer,
        border: `1px solid ${active ? token.colorPrimary : token.colorBorderSecondary}`,
        boxShadow: active ? `inset 0 0 0 1px ${token.colorPrimary}` : token.boxShadowTertiary,
        borderRadius: token.borderRadiusLG,
        padding: 16,
        cursor: clickable ? 'pointer' : 'default',
        transition: 'border-color 0.2s, box-shadow 0.2s',
      }}
    >
      <Flex align="flex-start" justify="space-between" gap={12}>
        <Flex vertical gap={2} style={{ minWidth: 0 }}>
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            {label}
            {definition && (
              <Tooltip title={definition} trigger={['hover', 'focus']}>
                <InfoCircleOutlined
                  role="img"
                  tabIndex={0}
                  aria-label={`What ${label.toLowerCase()} means: ${definition}`}
                  style={{ marginLeft: 6 }}
                />
              </Tooltip>
            )}
          </Typography.Text>
          {loading || value === undefined ? (
            <Skeleton.Button active size="small" style={{ width: 56, height: 30 }} />
          ) : (
            <span
              style={{
                // An amount of money is longer than a count and would run into the icon.
                fontSize: String(value).length > 10 ? 20 : 28,
                fontWeight: 600,
                lineHeight: '32px',
                overflowWrap: 'anywhere',
              }}
            >
              {value}
            </span>
          )}
          {hint && (
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              {hint}
            </Typography.Text>
          )}
        </Flex>
        <IconChip icon={icon} tone={tone} />
      </Flex>
    </div>
  )
}
