import { Flex, Skeleton, Typography, theme } from 'antd'
import type { ReactNode } from 'react'
import { IconChip } from './IconChip'
import { InfoHint } from './InfoHint'
import type { Tone } from './tones'

/** The row of tiles above a list. Fits as many per line as the window allows, down to one on a phone. */
export function StatRow({ children }: { children: ReactNode }) {
  return <div className="workix-stat-row">{children}</div>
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

  return (
    <div
      role="group"
      aria-label={label}
      className="workix-tile"
      style={{
        background: token.colorBgContainer,
        border: `1px solid ${active ? token.colorPrimary : token.colorBorderSecondary}`,
        boxShadow: active ? `inset 0 0 0 1px ${token.colorPrimary}` : token.boxShadowTertiary,
        borderRadius: token.borderRadiusLG,
        padding: 16,
        transition: 'border-color 0.2s, box-shadow 0.2s',
      }}
    >
      <Flex align="flex-start" justify="space-between" gap={12}>
        <Flex vertical gap={2} style={{ minWidth: 0 }}>
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            {onClick ? (
              // The button covers the whole tile (see index.css), so the info sign can stay a button of its own.
              <button
                type="button"
                className="workix-plain-button workix-tile-button"
                aria-label={[label, value, hint].filter((part) => part !== undefined).join(' ')}
                aria-pressed={active}
                onClick={onClick}
              >
                {label}
              </button>
            ) : (
              label
            )}
            {definition && <InfoHint about={label} text={definition} />}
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
