import { Typography } from 'antd'
import { useEffect, type CSSProperties, type ReactNode } from 'react'

/** Puts the page into the title of the browser tab, so open tabs and the history can be told apart. */
function useDocumentTitle(title: string): void {
  useEffect(() => {
    document.title = `${title} · Workix`
  }, [title])
}

/**
 * The one main heading of a page. The browser tab shows the same text, or `tab` where the heading alone does not say
 * which record it is.
 */
export function PageTitle({
  children,
  tab,
  size = 24,
  style,
}: {
  children: string
  tab?: string
  size?: number
  style?: CSSProperties
}): ReactNode {
  useDocumentTitle(tab ?? children)
  return (
    <Typography.Title level={1} style={{ margin: 0, fontSize: size, lineHeight: 1.25, ...style }}>
      {children}
    </Typography.Title>
  )
}
