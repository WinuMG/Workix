import { Button, type ButtonProps } from 'antd'
import type { MouseEvent } from 'react'
import { useHref, useLinkClickHandler } from 'react-router'

/** A link to another page that looks like a button. It is one link, not a button inside a link. */
export function ButtonLink({
  to,
  ...button
}: { to: string } & Omit<ButtonProps, 'href' | 'onClick'>) {
  const href = useHref(to)
  const open = useLinkClickHandler<HTMLElement>(to)
  return (
    <Button
      {...button}
      href={href}
      onClick={(event) => open(event as MouseEvent<HTMLAnchorElement>)}
    />
  )
}
