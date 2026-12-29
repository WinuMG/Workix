import { Alert, Col, Form, Input, Modal, Row } from 'antd'
import { toApiError } from '../api/errors'
import { applyFieldErrors } from '../api/formErrors'
import { useInventoryChange } from '../inventory/useInventoryChange'
import { suppliersApi, type Supplier } from './purchasingApi'

interface SupplierValues {
  name: string
  contactName?: string
  email?: string
  phone?: string
  address?: string
  notes?: string
}

function text(value: string | undefined) {
  return value?.trim() || null
}

/** Adds a supplier, or edits one (`supplier`) (US-09.3). */
export function SupplierFormModal({
  supplier,
  open,
  onClose,
}: {
  supplier: Supplier | null
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<SupplierValues>()
  const save = useInventoryChange(
    (values: SupplierValues) => {
      const request = {
        name: values.name.trim(),
        contactName: text(values.contactName),
        email: text(values.email),
        phone: text(values.phone),
        address: text(values.address),
        notes: text(values.notes),
      }
      return supplier
        ? suppliersApi.update(supplier.id, { ...request, version: supplier.version })
        : suppliersApi.create(request)
    },
    {
      success: (saved) => `${saved.name} was ${supplier ? 'saved' : 'added'}.`,
      onDone: onClose,
      staleMessage:
        'Someone else changed this supplier in the meantime. Close this dialog and edit it again.',
      formatError: (error) => {
        const apiError = toApiError(error)
        if (apiError.code !== 'SUPPLIER_NAME_TAKEN') {
          return applyFieldErrors(form, error)
        }
        form.setFields([{ name: 'name', errors: [apiError.message] }])
        return null
      },
    },
  )

  return (
    <Modal
      title={supplier ? `Edit ${supplier.name}` : 'New supplier'}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={supplier ? 'Save' : 'Add supplier'}
      confirmLoading={save.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && save.clearError()}
      width={600}
    >
      {save.error && (
        <Alert type="error" title={save.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form<SupplierValues>
        form={form}
        layout="vertical"
        requiredMark="optional"
        preserve={false}
        initialValues={
          supplier
            ? {
                name: supplier.name,
                contactName: supplier.contactName ?? undefined,
                email: supplier.email ?? undefined,
                phone: supplier.phone ?? undefined,
                address: supplier.address ?? undefined,
                notes: supplier.notes ?? undefined,
              }
            : undefined
        }
        onFinish={(values) => save.mutate(values)}
      >
        <Row gutter={16}>
          <Col xs={24} sm={12}>
            <Form.Item
              name="name"
              label="Name"
              rules={[
                { required: true, whitespace: true, message: "Enter the supplier's name." },
                { max: 200 },
              ]}
            >
              <Input autoComplete="off" />
            </Form.Item>
          </Col>
          <Col xs={24} sm={12}>
            <Form.Item name="contactName" label="Contact person" rules={[{ max: 200 }]}>
              <Input autoComplete="off" />
            </Form.Item>
          </Col>
          <Col xs={24} sm={12}>
            <Form.Item
              name="email"
              label="Email"
              validateTrigger="onBlur"
              rules={[{ type: 'email', message: 'Enter a valid email address.' }, { max: 254 }]}
            >
              <Input type="email" autoComplete="off" />
            </Form.Item>
          </Col>
          <Col xs={24} sm={12}>
            <Form.Item name="phone" label="Phone" rules={[{ max: 50 }]}>
              <Input type="tel" autoComplete="off" />
            </Form.Item>
          </Col>
          <Col xs={24}>
            <Form.Item name="address" label="Address" rules={[{ max: 500 }]}>
              <Input.TextArea autoSize={{ minRows: 1, maxRows: 4 }} />
            </Form.Item>
          </Col>
          <Col xs={24}>
            <Form.Item
              name="notes"
              label="Notes"
              extra="For example payment terms or usual delivery time."
              rules={[{ max: 1000 }]}
            >
              <Input.TextArea autoSize={{ minRows: 2, maxRows: 4 }} />
            </Form.Item>
          </Col>
        </Row>
      </Form>
    </Modal>
  )
}
