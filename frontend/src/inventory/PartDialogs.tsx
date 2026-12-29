import {
  Alert,
  Col,
  Form,
  Input,
  InputNumber,
  Modal,
  Radio,
  Row,
  Select,
  Switch,
  Typography,
} from 'antd'
import { useNavigate } from 'react-router'
import { formatMoney } from '../admin/format'
import { applyFieldErrors } from '../api/formErrors'
import { toApiError } from '../api/errors'
import { useSettings } from '../admin/organization/useSettings'
import {
  ADJUSTMENT_REASON,
  formatQuantity,
  inventoryApi,
  type AdjustmentReason,
  type SparePart,
} from './inventoryApi'
import { SupplierSelect } from '../purchasing/SupplierSelect'
import { useInventoryChange } from './useInventoryChange'

interface PartValues {
  partNumber: string
  name: string
  description?: string
  category?: string
  unit: string
  storageLocation?: string
  minimumStock?: number | null
  maximumStock?: number | null
  reorderQuantity?: number | null
  active: boolean
  critical: boolean
  preferredSupplierId?: string
  openingQuantity?: number | null
  openingUnitCost?: number | null
}

const UNITS = ['EA', 'SET', 'PAIR', 'BOX', 'L', 'KG', 'M']

/** Errors about one field are shown next to that field; this says which field each code belongs to. */
const FIELD_OF_ERROR: Record<string, keyof PartValues> = {
  PART_NUMBER_TAKEN: 'partNumber',
  SUPPLIER_INACTIVE: 'preferredSupplierId',
  UNKNOWN_SUPPLIER: 'preferredSupplierId',
}

function text(value: string | undefined) {
  return value?.trim() || null
}

/** Registers a spare part (with the stock already in the store), or edits a part's details (`part`). */
export function PartFormModal({
  part,
  open,
  onClose,
}: {
  part?: SparePart
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<PartValues>()
  const navigate = useNavigate()
  const editing = part !== undefined
  const save = useInventoryChange(
    (values: PartValues) => {
      const request = {
        partNumber: values.partNumber.trim(),
        name: values.name.trim(),
        description: text(values.description),
        category: text(values.category),
        unit: values.unit.trim(),
        storageLocation: text(values.storageLocation),
        minimumStock: values.minimumStock ?? null,
        maximumStock: values.maximumStock ?? null,
        reorderQuantity: values.reorderQuantity ?? null,
        active: values.active,
        critical: values.critical,
        preferredSupplierId: values.preferredSupplierId ?? null,
      }
      return editing
        ? inventoryApi.update(part.id, { ...request, version: part.version })
        : inventoryApi.create({
            ...request,
            openingQuantity: values.openingQuantity ?? null,
            openingUnitCost: values.openingUnitCost ?? null,
          })
    },
    {
      success: (saved) =>
        editing ? `${saved.partNumber} saved.` : `${saved.partNumber} registered.`,
      onDone: (saved) => {
        onClose()
        if (!editing) {
          void navigate(`/inventory/parts/${saved.id}`)
        }
      },
      formatError: (error) => {
        const apiError = toApiError(error)
        const field = FIELD_OF_ERROR[apiError.code]
        if (!field) {
          return applyFieldErrors(form, error)
        }
        form.setFields([{ name: field, errors: [apiError.message] }])
        return null
      },
    },
  )

  return (
    <Modal
      title={editing ? `Edit ${part.partNumber}` : 'New spare part'}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={editing ? 'Save' : 'Register part'}
      confirmLoading={save.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && save.clearError()}
      width={640}
    >
      {save.error && (
        <Alert type="error" title={save.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form<PartValues>
        form={form}
        layout="vertical"
        preserve={false}
        initialValues={
          part
            ? {
                ...part,
                description: part.description ?? undefined,
                category: part.category ?? undefined,
                storageLocation: part.storageLocation ?? undefined,
                preferredSupplierId: part.preferredSupplier?.id,
              }
            : { unit: 'EA', minimumStock: 0, active: true, critical: false }
        }
        onFinish={(values) => save.mutate(values)}
      >
        <Row gutter={16}>
          <Col xs={24} sm={10}>
            <Form.Item
              name="partNumber"
              label="Part number"
              rules={[
                { required: true, whitespace: true, message: 'Enter the part number.' },
                { max: 50 },
              ]}
            >
              <Input placeholder="BRG-6204-2RS" />
            </Form.Item>
          </Col>
          <Col xs={24} sm={14}>
            <Form.Item
              name="name"
              label="Name"
              rules={[{ required: true, whitespace: true, message: 'Enter a name.' }, { max: 200 }]}
            >
              <Input placeholder="Deep groove ball bearing 6204-2RS" />
            </Form.Item>
          </Col>
          <Col xs={24} sm={10}>
            <Form.Item name="category" label="Category" rules={[{ max: 100 }]}>
              <Input placeholder="Bearings" />
            </Form.Item>
          </Col>
          <Col xs={12} sm={6}>
            <Form.Item
              name="unit"
              label="Unit"
              rules={[{ required: true, whitespace: true, message: 'Choose a unit.' }, { max: 20 }]}
            >
              <Select showSearch options={UNITS.map((unit) => ({ value: unit, label: unit }))} />
            </Form.Item>
          </Col>
          <Col xs={12} sm={8}>
            <Form.Item name="storageLocation" label="Storage location" rules={[{ max: 100 }]}>
              <Input placeholder="A-01-03" />
            </Form.Item>
          </Col>
          <Col xs={12} sm={8}>
            <Form.Item
              name="minimumStock"
              label="Minimum stock"
              extra="Low on stock at or below this."
            >
              <InputNumber min={0} precision={3} style={{ width: '100%' }} />
            </Form.Item>
          </Col>
          <Col xs={12} sm={8}>
            <Form.Item
              name="maximumStock"
              label="Maximum stock"
              extra="Orders fill up to this."
              dependencies={['minimumStock']}
              rules={[
                ({ getFieldValue }) => ({
                  validator: async (_, maximum?: number | null) => {
                    if (maximum != null && maximum < (getFieldValue('minimumStock') ?? 0)) {
                      throw new Error('Must not be below the minimum stock.')
                    }
                  },
                }),
              ]}
            >
              <InputNumber min={0.001} precision={3} style={{ width: '100%' }} />
            </Form.Item>
          </Col>
          <Col xs={12} sm={8}>
            <Form.Item
              name="reorderQuantity"
              label="Reorder quantity"
              extra="Used without a maximum."
            >
              <InputNumber min={0.001} precision={3} style={{ width: '100%' }} />
            </Form.Item>
          </Col>
          <Col xs={24}>
            <Form.Item name="preferredSupplierId" label="Preferred supplier">
              <SupplierSelect current={part?.preferredSupplier} />
            </Form.Item>
          </Col>
          {!editing && (
            <>
              <Col xs={12}>
                <Form.Item
                  name="openingQuantity"
                  label="Already in stock"
                  extra="Recorded as the first receipt."
                >
                  <InputNumber min={0} precision={3} style={{ width: '100%' }} />
                </Form.Item>
              </Col>
              <Col xs={12}>
                <Form.Item name="openingUnitCost" label="Unit cost of that stock">
                  <InputNumber min={0} precision={4} style={{ width: '100%' }} />
                </Form.Item>
              </Col>
            </>
          )}
          <Col xs={24}>
            <Form.Item name="description" label="Description" rules={[{ max: 1000 }]}>
              <Input.TextArea autoSize={{ minRows: 2, maxRows: 4 }} />
            </Form.Item>
          </Col>
          <Col xs={24} sm={12}>
            <Form.Item
              name="critical"
              label="Critical spare"
              valuePropName="checked"
              extra="Falling below the minimum stock leads to a recommendation."
            >
              <Switch />
            </Form.Item>
          </Col>
          <Col xs={24} sm={12}>
            <Form.Item
              name="active"
              label="Active"
              valuePropName="checked"
              extra="Deactivated parts get no new stock and cannot be added to work orders."
            >
              <Switch />
            </Form.Item>
          </Col>
        </Row>
      </Form>
    </Modal>
  )
}

interface ReceiptValues {
  quantity: number
  unitCost: number
  reference?: string
  notes?: string
}

/** Stock delivered into the store; shows the average cost it will lead to. */
export function ReceiveStockModal({
  part,
  open,
  onClose,
}: {
  part: SparePart
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<ReceiptValues>()
  const currency = useSettings().data?.settings.currency
  const quantity = Form.useWatch('quantity', form)
  const unitCost = Form.useWatch('unitCost', form)
  const receive = useInventoryChange(
    (values: ReceiptValues) =>
      inventoryApi.receive(part.id, {
        quantity: values.quantity,
        unitCost: values.unitCost,
        reference: text(values.reference),
        notes: text(values.notes),
      }),
    {
      success: (saved) =>
        `Received; ${formatQuantity(saved.quantityOnHand, saved.unit)} of ${saved.partNumber} on hand.`,
      onDone: onClose,
    },
  )
  const preview =
    quantity && quantity > 0 && unitCost !== undefined && unitCost !== null
      ? (part.quantityOnHand * part.averageUnitCost + quantity * unitCost) /
        (part.quantityOnHand + quantity)
      : null

  return (
    <Modal
      title={`Receive ${part.partNumber}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Receive"
      confirmLoading={receive.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && receive.clearError()}
    >
      {receive.error && (
        <Alert type="error" title={receive.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form<ReceiptValues>
        form={form}
        layout="vertical"
        preserve={false}
        initialValues={{ unitCost: part.averageUnitCost || undefined }}
        onFinish={(values) => receive.mutate(values)}
      >
        <Row gutter={16}>
          <Col span={12}>
            <Form.Item
              name="quantity"
              label="Quantity"
              rules={[{ required: true, message: 'Enter how many arrived.' }]}
            >
              <InputNumber min={0.001} precision={3} suffix={part.unit} style={{ width: '100%' }} />
            </Form.Item>
          </Col>
          <Col span={12}>
            <Form.Item
              name="unitCost"
              label="Unit cost"
              rules={[{ required: true, message: 'Enter what one cost.' }]}
            >
              <InputNumber min={0} precision={4} style={{ width: '100%' }} />
            </Form.Item>
          </Col>
        </Row>
        <Form.Item name="reference" label="Delivery note or order number" rules={[{ max: 100 }]}>
          <Input />
        </Form.Item>
        <Form.Item name="notes" label="Notes" rules={[{ max: 500 }]}>
          <Input.TextArea autoSize={{ minRows: 1, maxRows: 4 }} />
        </Form.Item>
      </Form>
      <Typography.Text type="secondary">
        Average cost now {formatMoney(part.averageUnitCost, currency)}
        {preview !== null && <>, after this receipt {formatMoney(preview, currency)}</>}.
      </Typography.Text>
    </Modal>
  )
}

interface AdjustmentValues {
  direction: 'add' | 'remove' | 'count'
  amount: number
  reason: AdjustmentReason
  reference?: string
  notes?: string
}

/**
 * Corrects the stock after a count, damage or loss: add, remove, or enter the counted quantity and let the
 * difference be worked out. Stock reserved for work orders cannot be removed.
 */
export function AdjustStockModal({
  part,
  open,
  onClose,
}: {
  part: SparePart
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<AdjustmentValues>()
  const direction = Form.useWatch('direction', form) ?? 'count'
  const amount = Form.useWatch('amount', form)
  const reason = Form.useWatch('reason', form)
  const change = (values: Pick<AdjustmentValues, 'direction' | 'amount'>) =>
    values.direction === 'add'
      ? values.amount
      : values.direction === 'remove'
        ? -values.amount
        : values.amount - part.quantityOnHand
  const delta = amount === undefined || amount === null ? null : change({ direction, amount })
  const adjust = useInventoryChange(
    (values: AdjustmentValues) =>
      inventoryApi.adjust(part.id, {
        change: Number(change(values).toFixed(3)),
        reason: values.reason,
        reference: text(values.reference),
        notes: text(values.notes),
      }),
    {
      success: (saved) =>
        `Adjusted; ${formatQuantity(saved.quantityOnHand, saved.unit)} of ${saved.partNumber} on hand.`,
      onDone: onClose,
    },
  )

  return (
    <Modal
      title={`Adjust ${part.partNumber}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Adjust"
      okButtonProps={{ disabled: delta === 0 }}
      confirmLoading={adjust.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && adjust.clearError()}
    >
      <Typography.Paragraph type="secondary">
        {formatQuantity(part.quantityOnHand, part.unit)} on hand,{' '}
        {formatQuantity(part.quantityReserved, part.unit)} of it reserved for work orders.
      </Typography.Paragraph>
      {adjust.error && (
        <Alert type="error" title={adjust.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form<AdjustmentValues>
        form={form}
        layout="vertical"
        preserve={false}
        initialValues={{ direction: 'count', reason: 'COUNT_CORRECTION' }}
        onFinish={(values) => adjust.mutate(values)}
      >
        <Form.Item name="direction" label="Adjustment">
          <Radio.Group
            optionType="button"
            options={[
              { value: 'count', label: 'Counted quantity' },
              { value: 'add', label: 'Add' },
              { value: 'remove', label: 'Remove' },
            ]}
          />
        </Form.Item>
        <Form.Item
          name="amount"
          label={direction === 'count' ? 'Counted on the shelf' : 'Quantity'}
          rules={[
            { required: true, message: 'Enter a quantity.' },
            {
              validator: (_, value?: number) =>
                value === undefined ||
                value === null ||
                part.quantityOnHand + change({ direction, amount: value }) >= part.quantityReserved
                  ? Promise.resolve()
                  : Promise.reject(
                      new Error(
                        `${formatQuantity(part.quantityReserved, part.unit)} is reserved for work orders and must stay.`,
                      ),
                    ),
            },
          ]}
          extra={
            delta !== null && delta !== 0
              ? `${delta > 0 ? '+' : ''}${formatQuantity(delta)}: ${formatQuantity(
                  part.quantityOnHand + delta,
                  part.unit,
                )} on hand afterwards.`
              : delta === 0
                ? 'That is what is on record already.'
                : undefined
          }
        >
          <InputNumber
            min={direction === 'count' ? 0 : 0.001}
            precision={3}
            suffix={part.unit}
            style={{ width: 200 }}
          />
        </Form.Item>
        <Form.Item name="reason" label="Reason" rules={[{ required: true }]}>
          <Select
            options={Object.entries(ADJUSTMENT_REASON).map(([value, label]) => ({ value, label }))}
          />
        </Form.Item>
        <Form.Item name="reference" label="Count sheet or reference" rules={[{ max: 100 }]}>
          <Input />
        </Form.Item>
        <Form.Item
          name="notes"
          label="Notes"
          rules={[
            {
              required: reason === 'OTHER',
              whitespace: true,
              message: 'Say what happened when the reason is Other.',
            },
            { max: 500 },
          ]}
        >
          <Input.TextArea autoSize={{ minRows: 1, maxRows: 4 }} />
        </Form.Item>
      </Form>
    </Modal>
  )
}
