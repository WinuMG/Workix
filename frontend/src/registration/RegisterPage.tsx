import { Alert, Button, Card, Col, Divider, Flex, Form, Input, Row, Select, Typography } from 'antd'
import { useMemo, useState } from 'react'
import { Link, Navigate, useNavigate } from 'react-router'
import { applyFieldErrors } from '../api/formErrors'
import { toApiError } from '../api/errors'
import { FactoryDetailsFields } from '../admin/organization/FactoryDetailsFields'
import type { FactoryDetails } from '../admin/organization/organizationApi'
import {
  browserTimeZone,
  currencyOptions,
  timeZoneOptions,
} from '../admin/organization/regionOptions'
import { useAuth } from '../auth/useAuth'
import { registrationApi } from './registrationApi'

interface RegistrationForm {
  organization: FactoryDetails
  timeZone: string
  currency: string
  administrator: { fullName: string; email: string; password: string; confirmPassword: string }
}

/**
 * Public sign-up for a new factory (US-03.4): factory details, time zone and currency, and the first System
 * Administrator, who is logged in straight away.
 */
export function RegisterPage() {
  const [form] = Form.useForm<RegistrationForm>()
  const { status, login } = useAuth()
  const navigate = useNavigate()
  const [error, setError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const timeZones = useMemo(() => timeZoneOptions(), [])
  const currencies = useMemo(() => currencyOptions(), [])

  if (status === 'authenticated' && !submitting) {
    return <Navigate to="/" replace />
  }

  const onFinish = async (values: RegistrationForm) => {
    setError(null)
    setSubmitting(true)
    const { confirmPassword: _, ...administrator } = values.administrator
    try {
      await registrationApi.register({ ...values, administrator })
    } catch (e) {
      if (toApiError(e).code === 'EMAIL_ALREADY_IN_USE') {
        form.setFields([{ name: ['administrator', 'email'], errors: [toApiError(e).message] }])
      } else {
        setError(applyFieldErrors(form, e))
      }
      setSubmitting(false)
      return
    }
    try {
      await login(administrator.email, administrator.password)
      navigate('/', { replace: true })
    } catch {
      navigate('/login', { replace: true })
    }
  }

  return (
    <Flex justify="center" style={{ minHeight: '100vh', padding: 16 }}>
      <Card style={{ width: '100%', maxWidth: 720, alignSelf: 'flex-start', marginTop: 32 }}>
        <Flex vertical align="center" gap={4} style={{ marginBottom: 24 }}>
          <img src="/favicon.svg" alt="" width={40} height={40} />
          <Typography.Title level={3} style={{ margin: 0 }}>
            Register your organization
          </Typography.Title>
          <Typography.Text type="secondary">
            Set up Workix for your factory. You become its first administrator.
          </Typography.Text>
        </Flex>

        {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}

        <Form<RegistrationForm>
          form={form}
          layout="vertical"
          requiredMark="optional"
          disabled={submitting}
          initialValues={{ timeZone: browserTimeZone(), currency: 'USD' }}
          onFinish={(values) => void onFinish(values)}
        >
          <Divider titlePlacement="start">Factory</Divider>
          <FactoryDetailsFields prefix={['organization']} />
          <Row gutter={16}>
            <Col xs={24} md={12}>
              <Form.Item
                label="Time zone"
                name="timeZone"
                rules={[{ required: true, message: 'Choose a time zone.' }]}
              >
                <Select options={timeZones} showSearch={{ optionFilterProp: 'label' }} />
              </Form.Item>
            </Col>
            <Col xs={24} md={12}>
              <Form.Item
                label="Currency"
                name="currency"
                rules={[{ required: true, message: 'Choose a currency.' }]}
              >
                <Select options={currencies} showSearch={{ optionFilterProp: 'label' }} />
              </Form.Item>
            </Col>
          </Row>

          <Divider titlePlacement="start">Administrator</Divider>
          <Form.Item
            label="Your full name"
            name={['administrator', 'fullName']}
            rules={[
              { required: true, whitespace: true, message: 'Enter your name.' },
              { max: 200 },
            ]}
          >
            <Input autoComplete="name" />
          </Form.Item>
          <Form.Item
            label="Your email"
            name={['administrator', 'email']}
            rules={[
              { required: true, message: 'Enter your email address.' },
              { type: 'email', message: 'Enter a valid email address.' },
              { max: 254 },
            ]}
          >
            <Input type="email" autoComplete="username" />
          </Form.Item>
          <Row gutter={16}>
            <Col xs={24} md={12}>
              <Form.Item
                label="Password"
                name={['administrator', 'password']}
                extra="At least 12 characters."
                rules={[
                  { required: true, message: 'Choose a password.' },
                  { min: 12, message: 'Use at least 12 characters.' },
                  { max: 128 },
                ]}
              >
                <Input.Password autoComplete="new-password" />
              </Form.Item>
            </Col>
            <Col xs={24} md={12}>
              <Form.Item
                label="Repeat password"
                name={['administrator', 'confirmPassword']}
                dependencies={[['administrator', 'password']]}
                rules={[
                  { required: true, message: 'Repeat the password.' },
                  ({ getFieldValue }) => ({
                    validator: (_, value) =>
                      !value || getFieldValue(['administrator', 'password']) === value
                        ? Promise.resolve()
                        : Promise.reject(new Error('The passwords do not match.')),
                  }),
                ]}
              >
                <Input.Password autoComplete="new-password" />
              </Form.Item>
            </Col>
          </Row>

          <Button type="primary" htmlType="submit" size="large" block loading={submitting}>
            Register and log in
          </Button>
        </Form>

        <Typography.Paragraph style={{ textAlign: 'center', marginTop: 16, marginBottom: 0 }}>
          Already using Workix? <Link to="/login">Log in</Link>
        </Typography.Paragraph>
      </Card>
    </Flex>
  )
}
