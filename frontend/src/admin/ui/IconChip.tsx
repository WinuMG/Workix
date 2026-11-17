import { theme } from 'antd'
import type { ReactNode } from 'react'
import { TONES, type Tone } from './tones'

/**
 * An icon in a rounded square: the quiet picture next to a heading, a tile label or a table row.
 * `solid` fills the square with the brand color for the one chip that leads a page.
 */
export function IconChip({
  icon,
  tone = 'accent',
  size = 36,
  variant = 'tint',
}: {
  icon: ReactNode
  tone?: Tone
  size?: number
  variant?: 'tint' | 'solid'
}) {
  const { token } = theme.useToken()
  const colors = TONES[tone]

  return (
    <span
      aria-hidden
      style={{
        display: 'inline-flex',
        alignItems: 'center',
        justifyContent: 'center',
        flex: 'none',
        width: size,
        height: size,
        borderRadius: Math.round(size / 3),
        fontSize: Math.round(size / 2),
        background: variant === 'solid' ? token.colorPrimary : colors.tint,
        color: variant === 'solid' ? '#ffffff' : colors.glyph,
      }}
    >
      {icon}
    </span>
  )
}
