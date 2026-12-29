import {
  Alert,
  Button,
  Col,
  Flex,
  Form,
  Input,
  InputNumber,
  Modal,
  Row,
  Typography,
  theme,
} from 'antd'
import { formatMoney } from '../admin/format'
import { useSettings } from '../admin/organization/useSettings'
import { AssetCode } from '../equipment/badges'
import { formatQuantity } from '../inventory/inventoryApi'
import { useInventoryChange } from '../inventory/useInventoryChange'
import { purchaseRequestsApi } from './purchasingApi'
import { STALE_REQUEST, type DialogProps } from './PurchaseRequestDialogs'

interface DeliveryValues {
  reference?: string
  notes?: string
  /** By line id. */
  lines: Record<string, { quantity?: number | null; unitCost?: number | null }>
}

/**
 * Books a delivery into stock (US-09.4). It starts with everything that is still missing at the estimated cost; what
 * did not arrive is set to 0 and can be received later.
 */
export function ReceiveGoodsDialog({ request, open, onClose }: DialogProps) {
  const [form] = Form.useForm<DeliveryValues>()
  const { token } = theme.useToken()
  const currency = useSettings().data?.settings.currency
  const values = Form.useWatch('lines', form)
  const missing = request.lines.filter((line) => line.quantityOutstanding > 0)
  const receive = useInventoryChange(
    (delivery: DeliveryValues) =>
      purchaseRequestsApi.receive(request.id, {
        version: request.version,
        reference: delivery.reference?.trim() || null,
        notes: delivery.notes?.trim() || null,
        lines: arrived(delivery.lines).map(([lineId, line]) => ({
          lineId,
          quantity: line.quantity!,
          unitCost: line.unitCost!,
        })),
      }),
    {
      success: (saved) =>
        saved.status === 'RECEIVED'
          ? `Received; everything of ${saved.numberLabel} is in stock.`
          : `Received; the rest of ${saved.numberLabel} is still on order.`,
      onDone: onClose,
      staleMessage: STALE_REQUEST,
    },
  )
  const total = arrived(values).reduce(
    (sum, [, line]) => sum + (line.quantity ?? 0) * (line.unitCost ?? 0),
    0,
  )

  return (
    <Modal
      title={`Receive goods for ${request.numberLabel}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Receive into stock"
      confirmLoading={receive.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && receive.clearError()}
      width={720}
    >
      <Flex justify="space-between" align="center" gap={8} wrap style={{ marginBottom: 12 }}>
        <Typography.Text type="secondary">
          Enter what arrived. Set a part to 0 when it did not come.
        </Typography.Text>
        {missing.length > 1 && (
          <Button
            size="small"
            onClick={() =>
              missing.forEach((line) => form.setFieldValue(['lines', line.id, 'quantity'], 0))
            }
          >
            Set all to 0
          </Button>
        )}
      </Flex>
      {receive.error && (
        <Alert type="error" title={receive.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form<DeliveryValues>
        form={form}
        layout="vertical"
        preserve={false}
        initialValues={{
          lines: Object.fromEntries(
            missing.map((line) => [
              line.id,
              { quantity: line.quantityOutstanding, unitCost: line.estimatedUnitCost || undefined },
            ]),
          ),
        }}
        onFinish={(delivery) => receive.mutate(delivery)}
      >
        {missing.map((line) => {
          const name = line.part?.name ?? 'Unknown part'
          return (
            <div
              key={line.id}
              role="group"
              aria-label={name}
              style={{
                borderTop: `1px solid ${token.colorBorderSecondary}`,
                paddingTop: 12,
              }}
            >
              <Row gutter={12}>
                <Col xs={24} sm={12}>
                  <Flex vertical gap={4} align="flex-start" style={{ marginBottom: 12 }}>
                    {line.part && <AssetCode code={line.part.partNumber} />}
                    <Typography.Text strong>{name}</Typography.Text>
                    <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                      {formatQuantity(line.quantityOutstanding, line.part?.unit)} of{' '}
                      {formatQuantity(line.quantity)} still to come
                    </Typography.Text>
                  </Flex>
                </Col>
                <Col xs={12} sm={6}>
                  <Form.Item
                    name={['lines', line.id, 'quantity']}
                    label="Arrived"
                    rules={[
                      {
                        validator: async (_, quantity?: number | null) => {
                          if ((quantity ?? 0) > line.quantityOutstanding) {
                            throw new Error(
                              `Only ${formatQuantity(line.quantityOutstanding)} is still on order.`,
                            )
                          }
                        },
                      },
                    ]}
                  >
                    <InputNumber
                      min={0}
                      precision={3}
                      suffix={line.part?.unit}
                      style={{ width: '100%' }}
                    />
                  </Form.Item>
                </Col>
                <Col xs={12} sm={6}>
                  <Form.Item
                    name={['lines', line.id, 'unitCost']}
                    label="Unit cost paid"
                    dependencies={[['lines', line.id, 'quantity']]}
                    rules={[
                      ({ getFieldValue }) => ({
                        required: (getFieldValue(['lines', line.id, 'quantity']) ?? 0) > 0,
                        message: 'Enter what one cost.',
                      }),
                    ]}
                  >
                    <InputNumber min={0} precision={4} style={{ width: '100%' }} />
                  </Form.Item>
                </Col>
              </Row>
            </div>
          )
        })}
        <Form.Item
          name="anything"
          rules={[
            {
              validator: async () => {
                if (arrived(form.getFieldValue('lines')).length === 0) {
                  throw new Error('Enter what arrived.')
                }
              },
            },
          ]}
          style={{ marginBottom: 8 }}
        >
          <Typography.Text>
            This delivery is worth <strong>{formatMoney(total, currency)}</strong>. It updates the
            stock and the average cost.
          </Typography.Text>
        </Form.Item>
        <Row gutter={12}>
          <Col xs={24} sm={10}>
            <Form.Item name="reference" label="Delivery note (optional)" rules={[{ max: 100 }]}>
              <Input />
            </Form.Item>
          </Col>
          <Col xs={24} sm={14}>
            <Form.Item name="notes" label="Notes (optional)" rules={[{ max: 500 }]}>
              <Input.TextArea autoSize={{ minRows: 1, maxRows: 4 }} />
            </Form.Item>
          </Col>
        </Row>
      </Form>
    </Modal>
  )
}

/** The lines something arrived for. */
function arrived(lines: DeliveryValues['lines'] | undefined) {
  return Object.entries(lines ?? {}).filter(([, line]) => (line?.quantity ?? 0) > 0)
}
