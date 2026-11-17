import { avatarColor, initials } from './tones'

/** A person's initials in a colored circle, so a long list of names is easier to scan. */
export function EntityAvatar({ name, size = 36 }: { name: string; size?: number }) {
  const color = avatarColor(name)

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
        borderRadius: '50%',
        background: color + '24',
        color,
        fontSize: Math.round(size / 2.8),
        fontWeight: 600,
        letterSpacing: 0.3,
      }}
    >
      {initials(name)}
    </span>
  )
}
