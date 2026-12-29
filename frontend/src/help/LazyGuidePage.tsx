import { Skeleton } from 'antd'
import { lazy, Suspense } from 'react'

const GuidePage = lazy(() =>
  import('./GuidePage').then((module) => ({ default: module.GuidePage })),
)

/** Loaded when somebody opens a guide: no other page needs what it takes to show Markdown. */
export function LazyGuidePage() {
  return (
    <Suspense fallback={<Skeleton active paragraph={{ rows: 8 }} />}>
      <GuidePage />
    </Suspense>
  )
}
