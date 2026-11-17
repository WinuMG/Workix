import { TONES, type Tone } from './tones'

/**
 * How much of something is filled, as a thin bar: one hue, on a lighter step of the same hue.
 * It sits beside the number it pictures, never instead of it.
 */
export function Meter({
  value,
  max,
  tone = 'accent',
  width = 96,
}: {
  value: number
  max: number
  tone?: Tone
  width?: number | string
}) {
  const share = max > 0 ? Math.min(1, Math.max(0, value / max)) : 0

  return (
    <span
      aria-hidden
      style={{
        display: 'block',
        width,
        height: 6,
        borderRadius: 999,
        background: TONES[tone].tint,
        overflow: 'hidden',
      }}
    >
      <span
        style={{
          display: 'block',
          width: `${share * 100}%`,
          height: '100%',
          borderRadius: 999,
          background: TONES[tone].mark,
        }}
      />
    </span>
  )
}
