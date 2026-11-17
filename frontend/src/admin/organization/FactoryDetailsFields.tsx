import { Col, Form, Input, Row } from 'antd'

/**
 * The factory detail fields, shared by registration and the organization page. `prefix` is the form path they
 * live under, for example `['organization']`.
 */
export function FactoryDetailsFields({ prefix }: { prefix: string[] }) {
  return (
    <>
      <Form.Item
        label="Organization name"
        name={[...prefix, 'name']}
        rules={[{ required: true, whitespace: true, message: 'Enter the name.' }, { max: 200 }]}
      >
        <Input />
      </Form.Item>
      <Form.Item label="Address" name={[...prefix, 'address']} rules={[{ max: 500 }]}>
        <Input />
      </Form.Item>
      <Row gutter={16}>
        <Col xs={24} md={12}>
          <Form.Item label="City" name={[...prefix, 'city']} rules={[{ max: 100 }]}>
            <Input />
          </Form.Item>
        </Col>
        <Col xs={24} md={12}>
          <Form.Item label="Country" name={[...prefix, 'country']} rules={[{ max: 100 }]}>
            <Input />
          </Form.Item>
        </Col>
      </Row>
      <Row gutter={16}>
        <Col xs={24} md={12}>
          <Form.Item
            label="Contact email"
            name={[...prefix, 'contactEmail']}
            rules={[{ type: 'email', message: 'Enter a valid email address.' }, { max: 254 }]}
          >
            <Input type="email" />
          </Form.Item>
        </Col>
        <Col xs={24} md={12}>
          <Form.Item label="Contact phone" name={[...prefix, 'contactPhone']} rules={[{ max: 50 }]}>
            <Input type="tel" />
          </Form.Item>
        </Col>
      </Row>
    </>
  )
}
