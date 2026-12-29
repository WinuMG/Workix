import {
  ArrowLeftOutlined,
  DeleteOutlined,
  FileTextOutlined,
  PlusOutlined,
  ShoppingCartOutlined,
  ThunderboltOutlined,
  UnorderedListOutlined,
} from '../admin/ui/icons'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  App,
  Button,
  Card,
  Col,
  DatePicker,
  Flex,
  Form,
  Input,
  InputNumber,
  Result,
  Row,
  Skeleton,
  Typography,
  theme,
} from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import { useState } from 'react'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router'
import { formatMoney } from '../admin/format'
import { useSettings } from '../admin/organization/useSettings'
import { FormSection } from '../admin/ui/FormSection'
import { PageHeader } from '../admin/ui/PageHeader'
import { SaveBar } from '../admin/ui/SaveBar'
import { toApiError } from '../api/errors'
import { applyFieldErrors } from '../api/formErrors'
import { formatQuantity, inventoryApi, type SparePart } from '../inventory/inventoryApi'
import { SparePartSelect, type PartOption } from '../inventory/SparePartSelect'
import { useInventoryChange } from '../inventory/useInventoryChange'
import {
  DATE,
  purchaseRequestsApi,
  type PurchaseDraft,
  type PurchaseRequest,
  type PurchaseSuggestion,
} from './purchasingApi'
import { SupplierSelect } from './SupplierSelect'

interface LineValues {
  partId?: string
  quantity?: number | null
  estimatedUnitCost?: number | null
}

interface RequestForm {
  supplierId?: string
  reason?: string
  neededBy?: Dayjs | null
  lines: LineValues[]
}

const MAX_LINES = 100
const SUPPLIER_ERRORS = ['SUPPLIER_INACTIVE', 'UNKNOWN_SUPPLIER']

function toForm(request: PurchaseRequest): RequestForm {
  return {
    supplierId: request.supplier?.id,
    reason: request.reason ?? undefined,
    neededBy: request.neededBy ? dayjs(request.neededBy, DATE) : null,
    lines: request.lines.map((line) => ({
      partId: line.part?.id,
      quantity: line.quantity,
      estimatedUnitCost: line.estimatedUnitCost,
    })),
  }
}

/** What a line starts with: what fills the store up again, at the average cost. */
function lineFor(part: SparePart): LineValues {
  return {
    partId: part.id,
    quantity: part.suggestedOrder > 0 ? part.suggestedOrder : undefined,
    estimatedUnitCost: part.averageUnitCost || undefined,
  }
}

function toDraft(values: RequestForm): PurchaseDraft {
  return {
    supplierId: values.supplierId ?? null,
    reason: values.reason?.trim() || null,
    neededBy: values.neededBy ? values.neededBy.format(DATE) : null,
    lines: values.lines.map((line) => ({
      partId: line.partId!,
      quantity: line.quantity!,
      estimatedUnitCost: line.estimatedUnitCost ?? null,
    })),
  }
}

/**
 * Drafts a purchase request or edits a draft (US-09.4, sub-task 09.4.3). `?partId=` starts with that part; "Add
 * low-stock parts" fills in everything that needs reordering and is not requested yet.
 */
export function PurchaseRequestFormPage() {
  const { id } = useParams()
  const [params] = useSearchParams()
  const partId = id === undefined ? params.get('partId') : null
  const existing = useQuery({
    queryKey: ['purchase-requests', id],
    queryFn: () => purchaseRequestsApi.get(id!),
    enabled: id !== undefined,
    meta: { silent: true },
    retry: false,
  })
  const first = useQuery({
    queryKey: ['parts', partId],
    queryFn: () => inventoryApi.get(partId!),
    enabled: partId !== null,
    meta: { silent: true },
    retry: false,
  })

  if (existing.isError) {
    return (
      <Result
        status="404"
        title="Purchase request not found"
        subTitle="It does not exist, or it belongs to another organization."
        extra={<Link to="/purchase-requests">Back to the purchase requests</Link>}
      />
    )
  }
  if ((id !== undefined && !existing.data) || (partId !== null && first.isPending)) {
    return <Skeleton active />
  }
  if (existing.data && !existing.data.allowedActions.includes('EDIT')) {
    return (
      <Result
        status="info"
        title={`${existing.data.numberLabel} can no longer be edited`}
        subTitle="Only drafts can be edited, by their requester or an inventory manager."
        extra={<Link to={`/purchase-requests/${id}`}>Open {existing.data.numberLabel}</Link>}
      />
    )
  }
  return <RequestFormContent key={id ?? 'new'} existing={existing.data} first={first.data} />
}

function RequestFormContent({
  existing,
  first,
}: {
  existing?: PurchaseRequest
  first?: SparePart
}) {
  const [form] = Form.useForm<RequestForm>()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  const { token } = theme.useToken()
  const currency = useSettings().data?.settings.currency
  const lines = Form.useWatch('lines', form)
  const [adding, setAdding] = useState(false)
  /** The parts on the lines by id, for their unit and stock. */
  const [parts, setParts] = useState<Record<string, PartOption>>(() =>
    Object.fromEntries(
      [first, ...(existing?.lines.map((line) => line.part) ?? [])]
        .filter((part) => part != null)
        .map((part) => [part.id, part]),
    ),
  )
  const firstSupplier = first?.preferredSupplier?.active ? first.preferredSupplier : null

  const save = useInventoryChange(
    async ({ values, submit }: { values: RequestForm; submit: boolean }) => {
      const saved = existing
        ? await purchaseRequestsApi.update(existing.id, {
            ...toDraft(values),
            version: existing.version,
          })
        : await purchaseRequestsApi.create(toDraft(values))
      if (!submit) {
        return saved
      }
      try {
        return await purchaseRequestsApi.submit(saved.id, saved.version)
      } catch (error) {
        // The draft is safe; its page shows how things stand and offers to submit again.
        void message.warning(
          `${saved.numberLabel} was saved as a draft but not submitted: ${toApiError(error).message}`,
          8,
        )
        return saved
      }
    },
    {
      onDone: (saved) => {
        queryClient.setQueryData(['purchase-requests', saved.id], saved)
        if (saved.status === 'SUBMITTED') {
          void message.success(`${saved.numberLabel} was submitted for approval.`)
        }
        void navigate(`/purchase-requests/${saved.id}`)
      },
      staleMessage:
        'Someone else changed this purchase request in the meantime. Reload the page and make your change again.',
      formatError: (error) => {
        const apiError = toApiError(error)
        if (SUPPLIER_ERRORS.includes(apiError.code)) {
          form.setFields([{ name: 'supplierId', errors: [apiError.message] }])
          form.scrollToField('supplierId')
          return null
        }
        return applyFieldErrors(form, error)
      },
    },
  )

  const submitForm = async (submit: boolean) => {
    try {
      save.mutate({ values: await form.validateFields(), submit })
    } catch {
      const [invalid] = form.getFieldsError().filter(({ errors }) => errors.length > 0)
      if (invalid) {
        form.scrollToField(invalid.name, { focus: true })
      }
    }
  }

  const pick = (index: number, part: SparePart | undefined) => {
    if (!part) {
      return
    }
    setParts((known) => ({ ...known, [part.id]: part }))
    form.setFieldValue(['lines', index], lineFor(part))
    if (!form.getFieldValue('supplierId') && part.preferredSupplier?.active) {
      form.setFieldValue('supplierId', part.preferredSupplier.id)
    }
  }

  const addLowStock = async () => {
    setAdding(true)
    let suggestions: PurchaseSuggestion[]
    try {
      suggestions = await purchaseRequestsApi.suggestions()
    } catch (error) {
      void message.error(toApiError(error).message)
      return
    } finally {
      setAdding(false)
    }
    const filled = (form.getFieldValue('lines') as (LineValues | undefined)[]).filter(
      (line) => line?.partId,
    )
    const missing = suggestions
      .filter(
        ({ part, openRequests }) =>
          openRequests.length === 0 && !filled.some((line) => line?.partId === part.id),
      )
      .slice(0, MAX_LINES - filled.length)
    if (missing.length === 0) {
      void message.info('Everything that is low on stock is on this or another open request.')
      return
    }
    setParts((known) => ({
      ...known,
      ...Object.fromEntries(missing.map(({ part }) => [part.id, part])),
    }))
    form.setFieldValue('lines', [
      ...filled,
      ...missing.map(({ part, suggestedQuantity }) => ({
        partId: part.id,
        quantity: suggestedQuantity > 0 ? suggestedQuantity : undefined,
        estimatedUnitCost: part.averageUnitCost || undefined,
      })),
    ])
    // One supplier for all of them is most likely where the order goes; several are for the user to split.
    const [supplier, ...others] = new Set(missing.map((line) => line.preferredSupplier?.id))
    const active = missing[0].preferredSupplier?.active
    if (supplier && active && others.length === 0 && !form.getFieldValue('supplierId')) {
      form.setFieldValue('supplierId', supplier)
    }
    void message.success(
      `${missing.length} ${missing.length === 1 ? 'part' : 'parts'} low on stock added.`,
    )
  }

  const total = (lines ?? []).reduce(
    (sum, line) => sum + (line?.quantity ?? 0) * (line?.estimatedUnitCost ?? 0),
    0,
  )
  const backTo = existing ? `/purchase-requests/${existing.id}` : '/purchase-requests'

  return (
    <Flex vertical gap={16}>
      <div>
        <Link to={backTo}>
          <ArrowLeftOutlined /> {existing ? existing.numberLabel : 'Purchase requests'}
        </Link>
      </div>
      <PageHeader
        icon={<ShoppingCartOutlined />}
        title={existing ? `Edit ${existing.numberLabel}` : 'New purchase request'}
        description="Say what is needed and why. Someone else approves it before it is ordered."
      />
      <Card>
        <Form<RequestForm>
          form={form}
          layout="vertical"
          requiredMark="optional"
          initialValues={
            existing
              ? toForm(existing)
              : { supplierId: firstSupplier?.id, lines: [first?.active ? lineFor(first) : {}] }
          }
          style={{ maxWidth: 1040 }}
        >
          {save.error && (
            <Alert type="error" title={save.error} showIcon style={{ marginBottom: 16 }} />
          )}

          <FormSection
            icon={<UnorderedListOutlined />}
            title="Parts"
            extra="The quantity starts with what fills the store up again, counting what is on order."
          >
            <Form.List
              name="lines"
              rules={[
                {
                  validator: async (_, items?: unknown[]) => {
                    if (!items || items.length === 0) {
                      throw new Error('Add at least one part.')
                    }
                    if (items.length > MAX_LINES) {
                      throw new Error(`A purchase request has at most ${MAX_LINES} parts.`)
                    }
                  },
                },
              ]}
            >
              {(fields, { add, remove }, { errors }) => (
                <>
                  {fields.map((field, index) => {
                    const line = lines?.[index]
                    const part = line?.partId ? parts[line.partId] : undefined
                    return (
                      <div
                        key={field.key}
                        role="group"
                        aria-label={`Part ${index + 1}`}
                        style={{
                          borderBottom: `1px solid ${token.colorBorderSecondary}`,
                          marginBottom: 12,
                        }}
                      >
                        <Row gutter={12}>
                          <Col xs={24} lg={11}>
                            <Form.Item
                              name={[field.name, 'partId']}
                              label="Spare part"
                              rules={[
                                { required: true, message: 'Choose a part.' },
                                ({ getFieldValue }) => ({
                                  validator: async (_, value?: string) => {
                                    const all = getFieldValue('lines') as (LineValues | undefined)[]
                                    if (
                                      value &&
                                      all.filter((l) => l?.partId === value).length > 1
                                    ) {
                                      throw new Error('This part is on the request twice.')
                                    }
                                  },
                                }),
                              ]}
                              extra={
                                part &&
                                `${formatQuantity(part.quantityAvailable, part.unit)} available now`
                              }
                            >
                              <SparePartSelect
                                current={part}
                                onPick={(picked) => pick(index, picked)}
                              />
                            </Form.Item>
                          </Col>
                          <Col xs={12} sm={8} lg={4}>
                            <Form.Item
                              name={[field.name, 'quantity']}
                              label="Quantity"
                              rules={[{ required: true, message: 'Enter a quantity.' }]}
                            >
                              <InputNumber
                                min={0.001}
                                max={999_999_999}
                                precision={3}
                                suffix={part?.unit}
                                formatter={trimmed}
                                style={{ width: '100%' }}
                              />
                            </Form.Item>
                          </Col>
                          <Col xs={12} sm={8} lg={4}>
                            <Form.Item
                              name={[field.name, 'estimatedUnitCost']}
                              label="Unit cost"
                              tooltip="Leave empty for the part's average cost."
                            >
                              <InputNumber
                                min={0}
                                precision={4}
                                formatter={trimmed}
                                style={{ width: '100%' }}
                              />
                            </Form.Item>
                          </Col>
                          <Col xs={24} sm={8} lg={5}>
                            <Flex
                              align="center"
                              justify="space-between"
                              gap={8}
                              style={{ minHeight: 62, paddingBottom: 12 }}
                            >
                              <Flex vertical>
                                <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                                  Estimated
                                </Typography.Text>
                                <Typography.Text strong>
                                  {line?.quantity && line.estimatedUnitCost
                                    ? formatMoney(line.quantity * line.estimatedUnitCost, currency)
                                    : '–'}
                                </Typography.Text>
                              </Flex>
                              <Button
                                type="text"
                                danger
                                icon={<DeleteOutlined />}
                                aria-label={`Remove part ${index + 1}`}
                                disabled={fields.length === 1}
                                onClick={() => remove(field.name)}
                              />
                            </Flex>
                          </Col>
                        </Row>
                      </div>
                    )
                  })}
                  <Form.ErrorList errors={errors} />
                  <Flex gap={8} wrap justify="space-between" align="center">
                    <Flex gap={8} wrap>
                      <Button
                        icon={<PlusOutlined />}
                        disabled={fields.length >= MAX_LINES}
                        onClick={() => add({})}
                      >
                        Add part
                      </Button>
                      <Button
                        icon={<ThunderboltOutlined />}
                        loading={adding}
                        disabled={fields.length >= MAX_LINES}
                        onClick={() => void addLowStock()}
                      >
                        Add low-stock parts
                      </Button>
                    </Flex>
                    <Typography.Text style={{ fontSize: 16 }} aria-live="polite">
                      Estimated total <strong>{formatMoney(total, currency)}</strong>
                    </Typography.Text>
                  </Flex>
                </>
              )}
            </Form.List>
            <div style={{ height: 14 }} />
          </FormSection>

          <FormSection
            icon={<FileTextOutlined />}
            title="Details"
            extra="What the approver and the buyer need to know."
          >
            <Row gutter={16}>
              <Col xs={24} md={14}>
                <Form.Item
                  name="supplierId"
                  label="Supplier"
                  extra="Can also be chosen when the order is placed."
                >
                  <SupplierSelect current={existing?.supplier ?? firstSupplier} />
                </Form.Item>
              </Col>
              <Col xs={24} md={10}>
                <Form.Item name="neededBy" label="Needed by">
                  <DatePicker
                    style={{ width: '100%' }}
                    format={DATE}
                    minDate={existing?.neededBy ? undefined : dayjs().startOf('day')}
                  />
                </Form.Item>
              </Col>
              <Col xs={24}>
                <Form.Item name="reason" label="Reason" rules={[{ max: 1000 }]}>
                  <Input.TextArea
                    autoSize={{ minRows: 2, maxRows: 6 }}
                    placeholder="For example: below the minimum, needed for the press overhaul in March."
                  />
                </Form.Item>
              </Col>
            </Row>
          </FormSection>

          <SaveBar>
            <Button
              type="primary"
              loading={save.isPending && save.variables.submit}
              disabled={save.isPending}
              onClick={() => void submitForm(true)}
            >
              Submit for approval
            </Button>
            <Button
              loading={save.isPending && !save.variables.submit}
              disabled={save.isPending}
              onClick={() => void submitForm(false)}
            >
              Save draft
            </Button>
            <Button type="text" onClick={() => navigate(backTo)}>
              Cancel
            </Button>
          </SaveBar>
        </Form>
      </Card>
    </Flex>
  )
}

/** "16.000" as "16": the decimals are only shown when there are some. */
function trimmed(value: string | number | undefined, info: { userTyping: boolean; input: string }) {
  if (info.userTyping) {
    return info.input
  }
  return value === undefined || value === '' ? '' : String(Number(value))
}
