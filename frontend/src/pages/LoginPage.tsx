import { LockOutlined, MailOutlined } from '../admin/ui/icons'
import { Alert, Button, Card, Flex, Form, Input, Typography } from 'antd'
import { useState } from 'react'
import { Link, Navigate, useLocation, useNavigate } from 'react-router'
import { toApiError } from '../api/errors'
import type { LoginLocationState } from '../auth/RequireAuth'
import { useAuth } from '../auth/useAuth'
import { PageTitle } from '../layout/PageTitle'

interface LoginForm {
  email: string
  password: string
}

/** Only send users back to pages of this app, never to another site. */
function safeRedirect(from: string | undefined): string {
  return from && from.startsWith('/') && !from.startsWith('//') && from !== '/login' ? from : '/'
}

export function LoginPage() {
  const { status, endedReason, login } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const redirectTo = safeRedirect((location.state as LoginLocationState | null)?.from)
  const [error, setError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  if (status === 'authenticated' && !submitting) {
    return <Navigate to={redirectTo} replace />
  }

  const onFinish = async ({ email, password }: LoginForm) => {
    setError(null)
    setSubmitting(true)
    try {
      await login(email, password)
      navigate(redirectTo, { replace: true })
    } catch (e) {
      setError(toApiError(e).message)
      setSubmitting(false)
    }
  }

  return (
    <Flex
      component="main"
      align="center"
      justify="center"
      style={{ minHeight: '100vh', padding: 16 }}
    >
      <Card style={{ width: '100%', maxWidth: 400 }}>
        <Flex vertical align="center" gap={4} style={{ marginBottom: 24 }}>
          <img src="/favicon.svg" alt="" width={40} height={40} />
          <PageTitle tab="Log in">Log in to Workix</PageTitle>
        </Flex>

        {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}
        {!error && endedReason === 'expired' && (
          <Alert
            type="info"
            title="Your session has ended. Please log in again."
            showIcon
            style={{ marginBottom: 16 }}
          />
        )}

        <Form<LoginForm>
          layout="vertical"
          requiredMark={false}
          onFinish={onFinish}
          disabled={submitting}
        >
          <Form.Item
            label="Email"
            name="email"
            rules={[
              { required: true, message: 'Enter your email address.' },
              { type: 'email', message: 'Enter a valid email address.' },
            ]}
          >
            <Input
              prefix={<MailOutlined />}
              type="email"
              autoComplete="username"
              autoFocus
              size="large"
            />
          </Form.Item>
          <Form.Item
            label="Password"
            name="password"
            rules={[{ required: true, message: 'Enter your password.' }]}
          >
            <Input.Password
              prefix={<LockOutlined />}
              autoComplete="current-password"
              size="large"
            />
          </Form.Item>
          <Button type="primary" htmlType="submit" size="large" block loading={submitting}>
            Log in
          </Button>
        </Form>
        <Typography.Paragraph style={{ textAlign: 'center', marginTop: 16, marginBottom: 0 }}>
          New to Workix? <Link to="/register">Register your organization</Link>
        </Typography.Paragraph>
      </Card>
    </Flex>
  )
}
