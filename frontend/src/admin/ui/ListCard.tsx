import { Card, theme } from 'antd'
import type { ReactNode } from 'react'

/**
 * The card a list lives in: the search and filters in a band of their own at the top, then the table itself
 * edge to edge, so the rows are the widest thing on the page.
 */
export function ListCard({ toolbar, children }: { toolbar?: ReactNode; children: ReactNode }) {
  const { token } = theme.useToken()

  return (
    <Card
      styles={{
        body: { padding: 0, overflow: 'hidden', borderRadius: token.borderRadiusLG },
      }}
    >
      {toolbar && (
        <div style={{ padding: 16, borderBottom: `1px solid ${token.colorBorderSecondary}` }}>
          {toolbar}
        </div>
      )}
      {children}
    </Card>
  )
}
