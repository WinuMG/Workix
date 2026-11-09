import { Card, Empty, Typography } from 'antd'

/** Stands in for module pages that later sprints will build. */
export function PlaceholderPage({ title }: { title: string }) {
  return (
    <>
      <Typography.Title level={2}>{title}</Typography.Title>
      <Card>
        <Empty description="This page is coming in a later sprint." />
      </Card>
    </>
  )
}
