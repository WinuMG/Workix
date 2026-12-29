import { Result } from 'antd'
import { ButtonLink } from '../admin/ui/ButtonLink'
import { PageTitle } from '../layout/PageTitle'

export function NotFoundPage() {
  return (
    <Result
      status="404"
      title={<PageTitle>Page not found</PageTitle>}
      subTitle="The page you are looking for does not exist."
      extra={
        <ButtonLink to="/" type="primary">
          Back to dashboard
        </ButtonLink>
      }
    />
  )
}
