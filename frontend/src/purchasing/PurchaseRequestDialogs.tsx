import { Alert, DatePicker, Form, Input, Modal, Typography } from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import type { ReactNode } from 'react'
import { useSettings } from '../admin/organization/useSettings'
import { toApiError } from '../api/errors'
import { applyFieldErrors } from '../api/formErrors'
import { useInventoryChange } from '../inventory/useInventoryChange'
import { DATE, purchaseRequestsApi, type PurchaseRequest, estimatedTotal } from './purchasingApi'
import { SupplierSelect } from './SupplierSelect'

export const STALE_REQUEST =
  'This purchase request changed in the meantime. The page now shows how it stands; check it and try again.'

export interface DialogProps {
  request: PurchaseRequest
  open: boolean
  onClose: () => void
}

/** A step that takes one text: approving, rejecting, cancelling and closing differ only in words. */
function NoteDialog({
  request,
  open,
  onClose,
  title,
  children,
  okText,
  danger = false,
  label,
  required,
  done,
  step,
}: DialogProps & {
  title: string
  children: ReactNode
  okText: string
  danger?: boolean
  label: string
  /** The message when the text is missing; without one the text is optional. */
  required?: string
  done: string
  step: (text: string | null) => Promise<PurchaseRequest>
}) {
  const [form] = Form.useForm<{ text?: string }>()
  const take = useInventoryChange(({ text }: { text?: string }) => step(text?.trim() || null), {
    success: () => `${request.numberLabel} ${done}.`,
    onDone: onClose,
    staleMessage: STALE_REQUEST,
  })

  return (
    <Modal
      title={`${title} ${request.numberLabel}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={okText}
      cancelText="Back"
      okButtonProps={{ danger }}
      confirmLoading={take.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && take.clearError()}
    >
      <Typography.Paragraph type="secondary">{children}</Typography.Paragraph>
      {take.error && (
        <Alert type="error" title={take.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form
        form={form}
        layout="vertical"
        preserve={false}
        onFinish={(values) => take.mutate(values)}
      >
        <Form.Item
          name="text"
          label={required ? label : `${label} (optional)`}
          rules={[
            ...(required ? [{ required: true, whitespace: true, message: required }] : []),
            { max: 500 },
          ]}
        >
          <Input.TextArea autoSize={{ minRows: 2, maxRows: 4 }} />
        </Form.Item>
      </Form>
    </Modal>
  )
}

export function ApproveDialog(props: DialogProps) {
  const { request } = props
  const currency = useSettings().data?.settings.currency
  return (
    <NoteDialog
      {...props}
      title="Approve"
      okText="Approve"
      label="Note"
      done="approved"
      step={(note) => purchaseRequestsApi.approve(request.id, request.version, note)}
    >
      The store may then order it. Estimated cost: {estimatedTotal(request, currency)}.
    </NoteDialog>
  )
}

export function RejectDialog(props: DialogProps) {
  const { request } = props
  return (
    <NoteDialog
      {...props}
      title="Reject"
      okText="Reject request"
      danger
      label="Reason"
      required="Say why it is rejected."
      done="rejected"
      step={(reason) => purchaseRequestsApi.reject(request.id, request.version, reason!)}
    >
      Nothing is ordered. The requester sees your reason and can make a new request.
    </NoteDialog>
  )
}

export function CancelDialog(props: DialogProps) {
  const { request } = props
  return (
    <NoteDialog
      {...props}
      title="Cancel"
      okText="Cancel request"
      danger
      label="Reason"
      done="cancelled"
      step={(reason) => purchaseRequestsApi.cancel(request.id, request.version, reason)}
    >
      Nothing is ordered. This cannot be undone.
    </NoteDialog>
  )
}

export function CloseDialog(props: DialogProps) {
  const { request } = props
  const complete = request.status === 'RECEIVED'
  return (
    <NoteDialog
      {...props}
      title="Close"
      okText="Close request"
      danger={!complete}
      label={complete ? 'Note' : 'Reason'}
      required={complete ? undefined : 'Say why the rest is not expected any more.'}
      done="closed"
      step={(reason) => purchaseRequestsApi.close(request.id, request.version, reason)}
    >
      {complete
        ? 'Everything has arrived. Closing files the request away.'
        : 'Not everything has arrived. What is missing no longer counts as on order, and nothing more can be received for this request.'}
    </NoteDialog>
  )
}

interface OrderValues {
  supplierId: string
  reference?: string
  expectedOn?: Dayjs | null
}

/** Records that the order went out: to whom, under which number, and when the goods should arrive. */
export function OrderDialog({ request, open, onClose }: DialogProps) {
  const [form] = Form.useForm<OrderValues>()
  const order = useInventoryChange(
    (values: OrderValues) =>
      purchaseRequestsApi.order(request.id, {
        version: request.version,
        supplierId: values.supplierId,
        reference: values.reference?.trim() || null,
        expectedOn: values.expectedOn ? values.expectedOn.format(DATE) : null,
      }),
    {
      success: (saved) => `${saved.numberLabel} is on order.`,
      onDone: onClose,
      staleMessage: STALE_REQUEST,
      formatError: (error) => {
        const apiError = toApiError(error)
        if (apiError.code === 'SUPPLIER_INACTIVE' || apiError.code === 'UNKNOWN_SUPPLIER') {
          form.setFields([{ name: 'supplierId', errors: [apiError.message] }])
          return null
        }
        return applyFieldErrors(form, error)
      },
    },
  )

  return (
    <Modal
      title={`Order ${request.numberLabel}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Mark as ordered"
      confirmLoading={order.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && order.clearError()}
    >
      <Typography.Paragraph type="secondary">
        Send the order to the supplier yourself, then record it here.
      </Typography.Paragraph>
      {order.error && (
        <Alert type="error" title={order.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form<OrderValues>
        form={form}
        layout="vertical"
        requiredMark="optional"
        preserve={false}
        initialValues={{
          supplierId: request.supplier?.active ? request.supplier.id : undefined,
        }}
        onFinish={(values) => order.mutate(values)}
      >
        <Form.Item
          name="supplierId"
          label="Supplier"
          rules={[{ required: true, message: 'Choose the supplier.' }]}
          extra={
            request.supplier && !request.supplier.active
              ? `${request.supplier.name} is deactivated; choose another one.`
              : undefined
          }
        >
          <SupplierSelect current={request.supplier} />
        </Form.Item>
        <Form.Item name="reference" label="Order number" rules={[{ max: 100 }]}>
          <Input />
        </Form.Item>
        <Form.Item name="expectedOn" label="Expected delivery">
          <DatePicker style={{ width: '100%' }} format={DATE} minDate={dayjs().startOf('day')} />
        </Form.Item>
      </Form>
    </Modal>
  )
}
