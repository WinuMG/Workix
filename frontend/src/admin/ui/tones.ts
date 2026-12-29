/**
 * The colors the admin pages use to mark meaning (an icon chip, a status dot, a meter).
 *
 * `glyph` is for icons and small shapes and clears 3:1 on white and on its own `tint`; `mark` is the status color
 * for a dot beside a label. A tone never carries the meaning on its own: every chip and dot sits next to its label.
 */
export type Tone = 'accent' | 'good' | 'warning' | 'serious' | 'critical' | 'neutral'

export const TONES: Record<Tone, { tint: string; glyph: string; mark: string }> = {
  accent: { tint: 'rgba(31, 111, 139, 0.12)', glyph: '#1a5d75', mark: '#1f6f8b' },
  good: { tint: 'rgba(12, 163, 12, 0.12)', glyph: '#0a7d0a', mark: '#0ca30c' },
  warning: { tint: 'rgba(250, 178, 25, 0.18)', glyph: '#96650a', mark: '#fab219' },
  serious: { tint: 'rgba(236, 131, 90, 0.16)', glyph: '#a4502c', mark: '#ec835a' },
  critical: { tint: 'rgba(208, 59, 59, 0.12)', glyph: '#b02f2f', mark: '#d03b3b' },
  neutral: { tint: 'rgba(0, 0, 0, 0.06)', glyph: '#595959', mark: '#8c8c8c' },
}

/** Avatar colors. The hue only says "a different thing", so any stable pick does; nothing reads it as a value. */
const AVATAR_COLORS = ['#1a5d75', '#6b4fa1', '#086b4d', '#96491f', '#3b5fbf']

/** The same name always gets the same color. */
export function avatarColor(seed: string): string {
  let hash = 0
  for (const character of seed) {
    hash = (hash * 31 + character.codePointAt(0)!) % 100_000
  }
  return AVATAR_COLORS[hash % AVATAR_COLORS.length]
}

/** Up to two initials: "Tess Technician" becomes "TT", "press shop" becomes "PS". */
export function initials(name: string): string {
  const words = name.trim().split(/\s+/).filter(Boolean)
  if (words.length === 0) {
    return '?'
  }
  const picked = words.length === 1 ? [words[0]] : [words[0], words[words.length - 1]]
  return picked.map((word) => word.charAt(0).toUpperCase()).join('')
}
