import { Result } from 'antd'
import { ButtonLink } from '../admin/ui/ButtonLink'
import { PageTitle } from '../layout/PageTitle'

export function ForbiddenPage() {
  return (
    <Result
      status="403"
      title={<PageTitle>No access</PageTitle>}
      subTitle="You do not have permission to view this page. Ask your administrator if you need it."
      extra={
        <ButtonLink to="/" type="primary">
          Back to dashboard
        </ButtonLink>
      }
    />
  )
}
