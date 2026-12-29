import { Button, Result } from 'antd'
import { isRouteErrorResponse, useRouteError } from 'react-router'
import { PageTitle } from '../layout/PageTitle'
import { NotFoundPage } from './NotFoundPage'

/** Shown when a page crashes while rendering, instead of a blank screen. */
export function RouteErrorPage() {
  const error = useRouteError()

  if (isRouteErrorResponse(error) && error.status === 404) {
    return <NotFoundPage />
  }
  console.error(error)
  return (
    <Result
      status="error"
      title={<PageTitle>Something went wrong</PageTitle>}
      subTitle="This page could not be shown. Reload to try again."
      extra={
        <Button type="primary" onClick={() => window.location.reload()}>
          Reload
        </Button>
      }
    />
  )
}
