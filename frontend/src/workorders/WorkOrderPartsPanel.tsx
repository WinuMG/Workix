import {
  DeleteOutlined,
  ExportOutlined,
  ImportOutlined,
  LockOutlined,
  PlusOutlined,
  UnlockOutlined,
} from '../admin/ui/icons'
import {
  Alert,
  Button,
  Checkbox,
  Empty,
  Flex,
  Form,
  InputNumber,
  Modal,
  Popconfirm,
  Table,
  Tooltip,
  Typography,
  type TableColumnsType,
} from 'antd'
import { useState } from 'react'
import { Link } from 'react-router'
import { formatMoney, ignoreShownError } from '../admin/format'
import { useSettings } from '../admin/organization/useSettings'
import { Permission } from '../auth/permissions'
import { usePermission } from '../auth/useAuth'
import { AssetCode } from '../equipment/badges'
import {
  formatQuantity,
  inventoryApi,
  type LineAction,
  type SparePart,
  type WorkOrderPart,
} from '../inventory/inventoryApi'
import { SparePartSelect } from '../inventory/SparePartSelect'
import { useInventoryChange } from '../inventory/useInventoryChange'
import { useWorkOrderAbilities } from './useWorkOrderAbilities'
import { useWorkOrderParts } from './useWorkOrderParts'
import { UNFINISHED, type WorkOrder, type WorkOrderStatus } from './workOrdersApi'

/** Parts are planned and reserved while the work is still to be done. */
const RESERVABLE: WorkOrderStatus[] = UNFINISHED
/** Parts are issued once someone is assigned to do the work. */
const ISSUABLE: WorkOrderStatus[] = ['ASSIGNED', 'IN_PROGRESS', 'ON_HOLD']
/** Leftovers go back and reservations are released until the order is closed or cancelled. */
const SETTLEABLE: WorkOrderStatus[] = [...UNFINISHED, 'COMPLETED']

interface Pending {
  line: WorkOrderPart
  action: LineAction
}

const ACTIONS: Record<LineAction, { title: string; button: string; done: string }> = {
  reserve: { title: 'Reserve', button: 'Reserve', done: 'Reserved' },
  issue: { title: 'Issue', button: 'Issue', done: 'Issued' },
  return: { title: 'Return to stock', button: 'Return', done: 'Returned' },
  release: { title: 'Release reservation', button: 'Release', done: 'Released' },
}

/**
 * The Parts tab of a work order (US-09.2, sub-task 09.2.2): what the job needs, what is reserved for it, issued and
 * given back, next to how much of each part is available right now (09.2.3). The lead technician or a manager adds,
 * reserves, issues and returns parts; what is still reserved is released when the order is closed or cancelled.
 */
export function WorkOrderPartsPanel({ order }: { order: WorkOrder }) {
  const can = useWorkOrderAbilities(order)
  const canSeeStock = usePermission(Permission.INVENTORY_READ)
  const currency = useSettings().data?.settings.currency
  const lines = useWorkOrderParts(order.id)
  const [adding, setAdding] = useState(false)
  const [pending, setPending] = useState<Pending | null>(null)
  const remove = useInventoryChange((lineId: string) => inventoryApi.removeFromWorkOrder(lineId), {
    success: () => 'Part removed from the work order.',
  })

  if (!canSeeStock) {
    return (
      <Typography.Text type="secondary">
        Seeing the parts of a work order needs access to the parts store.
      </Typography.Text>
    )
  }

  const status = order.status
  const allowed = (action: LineAction, line: WorkOrderPart) => {
    if (!can.execute) {
      return false
    }
    switch (action) {
      case 'reserve':
        return RESERVABLE.includes(status) && (line.part?.quantityAvailable ?? 0) > 0
      case 'issue':
        return (
          ISSUABLE.includes(status) &&
          line.quantityReserved + (line.part?.quantityAvailable ?? 0) > 0
        )
      case 'return':
        return SETTLEABLE.includes(status) && line.quantityInUse > 0
      case 'release':
        return SETTLEABLE.includes(status) && line.quantityReserved > 0
    }
  }
  const rows = lines.data?.content ?? []
  const totalCost = rows.reduce((sum, line) => sum + line.issuedCost, 0)

  const columns: TableColumnsType<WorkOrderPart> = [
    {
      title: 'Part',
      key: 'part',
      render: (_, line) =>
        line.part ? (
          <Flex vertical gap={2} style={{ minWidth: 180 }}>
            <span>
              <AssetCode code={line.part.partNumber} />
            </span>
            <Link to={`/inventory/parts/${line.part.id}`}>{line.part.name}</Link>
          </Flex>
        ) : (
          '–'
        ),
    },
    {
      title: 'Needed',
      dataIndex: 'quantityRequired',
      key: 'quantityRequired',
      align: 'right',
      render: (quantity: number, line) => (
        <Flex vertical gap={0} align="flex-end">
          <span>{formatQuantity(quantity, line.part?.unit)}</span>
          {line.shortfall > 0 && (
            <Typography.Text type="warning" style={{ fontSize: 12 }}>
              {formatQuantity(line.shortfall)} still to reserve
            </Typography.Text>
          )}
        </Flex>
      ),
    },
    {
      title: 'Reserved',
      dataIndex: 'quantityReserved',
      key: 'quantityReserved',
      align: 'right',
      render: (quantity: number) => formatQuantity(quantity),
    },
    {
      title: 'Issued',
      dataIndex: 'quantityIssued',
      key: 'quantityIssued',
      align: 'right',
      render: (quantity: number, line) => (
        <Flex vertical gap={0} align="flex-end">
          <span>{formatQuantity(quantity)}</span>
          {line.quantityReturned > 0 && (
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              {formatQuantity(line.quantityReturned)} returned
            </Typography.Text>
          )}
        </Flex>
      ),
    },
    {
      title: 'Available now',
      key: 'available',
      align: 'right',
      render: (_, line) =>
        line.part ? (
          <Typography.Text
            type={line.part.quantityAvailable < line.shortfall ? 'danger' : undefined}
          >
            {formatQuantity(line.part.quantityAvailable, line.part.unit)}
          </Typography.Text>
        ) : (
          '–'
        ),
    },
    {
      title: 'Cost',
      dataIndex: 'issuedCost',
      key: 'issuedCost',
      align: 'right',
      render: (cost: number) => formatMoney(cost, currency),
    },
  ]
  if (can.execute) {
    columns.push({
      title: 'Actions',
      key: 'actions',
      align: 'right',
      render: (_, line) => (
        <Flex gap={4} justify="flex-end" wrap>
          {allowed('reserve', line) && (
            <Tooltip title="Reserve">
              <Button
                size="small"
                aria-label="Reserve"
                icon={<LockOutlined />}
                onClick={() => setPending({ line, action: 'reserve' })}
              />
            </Tooltip>
          )}
          {allowed('issue', line) && (
            <Button
              size="small"
              type="primary"
              icon={<ExportOutlined />}
              onClick={() => setPending({ line, action: 'issue' })}
            >
              Issue
            </Button>
          )}
          {allowed('return', line) && (
            <Tooltip title="Return to stock">
              <Button
                size="small"
                aria-label="Return"
                icon={<ImportOutlined />}
                onClick={() => setPending({ line, action: 'return' })}
              />
            </Tooltip>
          )}
          {allowed('release', line) && (
            <Tooltip title="Release reservation">
              <Button
                size="small"
                aria-label="Release"
                icon={<UnlockOutlined />}
                onClick={() => setPending({ line, action: 'release' })}
              />
            </Tooltip>
          )}
          {RESERVABLE.includes(status) && line.quantityIssued === 0 && (
            <Popconfirm
              title="Remove this part from the work order?"
              description={line.quantityReserved > 0 ? 'Its reservation is released.' : undefined}
              onConfirm={() => remove.mutateAsync(line.id).catch(ignoreShownError)}
            >
              <Button size="small" type="text" aria-label="Remove" icon={<DeleteOutlined />} />
            </Popconfirm>
          )}
        </Flex>
      ),
    })
  }

  return (
    <Flex vertical gap={12}>
      {remove.error && <Alert type="error" showIcon title={remove.error} />}
      <Table<WorkOrderPart>
        rowKey="id"
        size="small"
        pagination={false}
        loading={lines.isFetching}
        columns={columns}
        dataSource={rows}
        scroll={{ x: 'max-content' }}
        locale={{
          emptyText: (
            <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="No parts on this work order" />
          ),
        }}
      />
      <Flex justify="space-between" align="center" wrap gap={8}>
        {rows.length > 0 ? (
          <Typography.Text strong>Parts cost: {formatMoney(totalCost, currency)}</Typography.Text>
        ) : (
          <span />
        )}
        {can.execute && RESERVABLE.includes(status) && (
          <Button icon={<PlusOutlined />} onClick={() => setAdding(true)}>
            Add part
          </Button>
        )}
      </Flex>

      <AddPartModal order={order} open={adding} onClose={() => setAdding(false)} />
      {pending && <QuantityModal pending={pending} onClose={() => setPending(null)} />}
    </Flex>
  )
}

interface AddValues {
  partId: string
  quantity: number
  reserve: boolean
}

/** Adds a part the job needs, showing how much of it is available while it is chosen (09.2.3). */
function AddPartModal({
  order,
  open,
  onClose,
}: {
  order: WorkOrder
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<AddValues>()
  const [picked, setPicked] = useState<SparePart>()
  const quantity = Form.useWatch('quantity', form)
  const reserve = Form.useWatch('reserve', form)
  const add = useInventoryChange(
    (values: AddValues) =>
      inventoryApi.addToWorkOrder({
        workOrderId: order.id,
        partId: values.partId,
        quantity: values.quantity,
        reserve: values.reserve,
      }),
    {
      success: (line) =>
        line.quantityReserved > 0
          ? `${line.part?.partNumber} added and ${formatQuantity(line.quantityReserved, line.part?.unit)} reserved.`
          : `${line.part?.partNumber} added.`,
      onDone: () => {
        setPicked(undefined)
        onClose()
      },
    },
  )
  const short =
    picked !== undefined && quantity !== undefined && quantity > picked.quantityAvailable

  return (
    <Modal
      title={`Add a part to ${order.numberLabel}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={reserve ? 'Add and reserve' : 'Add'}
      okButtonProps={{ disabled: short && reserve }}
      confirmLoading={add.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => visible && add.clearError()}
    >
      {add.error && <Alert type="error" title={add.error} showIcon style={{ marginBottom: 16 }} />}
      <Form<AddValues>
        form={form}
        layout="vertical"
        preserve={false}
        initialValues={{ quantity: 1, reserve: true }}
        onFinish={(values) => add.mutate(values)}
      >
        <Form.Item
          name="partId"
          label="Part"
          rules={[{ required: true, message: 'Choose a part.' }]}
        >
          <SparePartSelect onPick={setPicked} />
        </Form.Item>
        {picked && (
          <Alert
            type={picked.quantityAvailable > 0 ? 'info' : 'warning'}
            showIcon
            style={{ marginBottom: 16 }}
            title={`${formatQuantity(picked.quantityAvailable, picked.unit)} available`}
            description={`${formatQuantity(picked.quantityOnHand, picked.unit)} on hand, ${formatQuantity(
              picked.quantityReserved,
              picked.unit,
            )} reserved for other work orders.`}
          />
        )}
        <Form.Item
          name="quantity"
          label="Quantity needed"
          rules={[{ required: true, message: 'Enter how many the job needs.' }]}
          help={
            short && reserve
              ? 'More than is available: add it without reserving, or reserve what there is later.'
              : undefined
          }
          validateStatus={short && reserve ? 'warning' : undefined}
        >
          <InputNumber min={0.001} precision={3} suffix={picked?.unit} style={{ width: 200 }} />
        </Form.Item>
        <Form.Item name="reserve" valuePropName="checked">
          <Checkbox>Reserve it now, so nobody else takes it</Checkbox>
        </Form.Item>
      </Form>
    </Modal>
  )
}

/** Asks how many to reserve, issue, return or release, within what the line and the stock allow. */
function QuantityModal({ pending, onClose }: { pending: Pending; onClose: () => void }) {
  const { line, action } = pending
  const [form] = Form.useForm<{ quantity: number }>()
  const unit = line.part?.unit
  const available = line.part?.quantityAvailable ?? 0
  const limits: Record<LineAction, { max: number; initial: number; hint: string }> = {
    reserve: {
      max: available,
      initial: Math.min(line.shortfall > 0 ? line.shortfall : 1, available),
      hint: `${formatQuantity(available, unit)} available.`,
    },
    issue: {
      max: line.quantityReserved + available,
      initial: line.quantityReserved > 0 ? line.quantityReserved : Math.min(1, available),
      hint:
        line.quantityReserved > 0
          ? `${formatQuantity(line.quantityReserved, unit)} reserved for this order comes first, then the ${formatQuantity(available, unit)} available.`
          : `${formatQuantity(available, unit)} available.`,
    },
    return: {
      max: line.quantityInUse,
      initial: line.quantityInUse,
      hint: `${formatQuantity(line.quantityInUse, unit)} issued and not returned.`,
    },
    release: {
      max: line.quantityReserved,
      initial: line.quantityReserved,
      hint: `${formatQuantity(line.quantityReserved, unit)} reserved for this order.`,
    },
  }
  const limit = limits[action]
  const change = useInventoryChange(
    ({ quantity }: { quantity: number }) => inventoryApi.act(line.id, action, quantity),
    {
      success: (saved) =>
        `${ACTIONS[action].done} ${formatQuantity(form.getFieldValue('quantity'), unit)} of ${saved.part?.partNumber}.`,
      onDone: onClose,
    },
  )

  return (
    <Modal
      title={`${ACTIONS[action].title}: ${line.part?.partNumber ?? ''}`}
      open
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={ACTIONS[action].button}
      confirmLoading={change.isPending}
      destroyOnHidden
    >
      {change.error && (
        <Alert type="error" title={change.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form<{ quantity: number }>
        form={form}
        layout="vertical"
        initialValues={{ quantity: limit.initial }}
        onFinish={(values) => change.mutate(values)}
      >
        <Form.Item
          name="quantity"
          label="Quantity"
          extra={limit.hint}
          rules={[
            { required: true, message: 'Enter a quantity.' },
            {
              validator: (_, value?: number) =>
                value === undefined || value === null || value <= limit.max
                  ? Promise.resolve()
                  : Promise.reject(new Error(`At most ${formatQuantity(limit.max, unit)}.`)),
            },
          ]}
        >
          <InputNumber min={0.001} precision={3} suffix={unit} style={{ width: 200 }} autoFocus />
        </Form.Item>
      </Form>
    </Modal>
  )
}
