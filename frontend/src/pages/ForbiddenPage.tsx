import { Button, Result } from 'antd'
import { Link } from 'react-router'

export function ForbiddenPage() {
  return (
    <Result
      status="403"
      title="No access"
      subTitle="You do not have permission to view this page. Ask your administrator if you need it."
      extra={
        <Link to="/">
          <Button type="primary">Back to dashboard</Button>
        </Link>
      }
    />
  )
}
