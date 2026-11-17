import { theme } from 'antd'
import { TONES, type Tone } from './tones'

/** A state in a table row: a colored dot and the word for it, because the color alone would not say it. */
export function StatusPill({ tone, label }: { tone: Tone; label: string }) {
  const { token } = theme.useToken()

  return (
    <span
      style={{
        display: 'inline-flex',
        alignItems: 'center',
        gap: 6,
        padding: '2px 10px 2px 8px',
        borderRadius: 999,
        background: TONES[tone].tint,
        color: token.colorText,
        fontSize: 13,
        whiteSpace: 'nowrap',
      }}
    >
      <span
        aria-hidden
        style={{
          width: 7,
          height: 7,
          borderRadius: '50%',
          background: TONES[tone].mark,
          flex: 'none',
        }}
      />
      {label}
    </span>
  )
}
