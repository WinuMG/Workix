import {
  AppstoreOutlined,
  ArrowLeftOutlined,
  CalendarOutlined,
  DollarOutlined,
  EnvironmentOutlined,
  IdcardOutlined,
  PlusOutlined,
  ShopOutlined,
} from '@ant-design/icons'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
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
  Modal,
  Radio,
  Row,
  Select,
  Skeleton,
  TreeSelect,
  Typography,
} from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { toApiError } from '../api/errors'
import { applyFieldErrors } from '../api/formErrors'
import { formatMoney } from '../admin/format'
import { useSettings } from '../admin/organization/useSettings'
import { FormSection } from '../admin/ui/FormSection'
import { PageHeader } from '../admin/ui/PageHeader'
import { SaveBar } from '../admin/ui/SaveBar'
import {
  CRITICALITIES,
  CRITICALITY,
  equipmentApi,
  type Criticality,
  type Equipment,
  type EquipmentRequest,
} from './equipmentApi'
import { locationOptions, useEquipmentOptions } from './options'

interface EquipmentForm {
  assetCode: string
  name: string
  description?: string
  categoryId?: string
  manufacturer?: string
  modelNumber?: string
  serialNumber?: string
  departmentId?: string
  locationId?: string
  purchaseDate?: Dayjs | null
  installationDate?: Dayjs | null
  warrantyExpiry?: Dayjs | null
  criticality: Criticality
  downtimeCostPerHour?: number | null
  initialMeterReading?: number | null
}

/** Errors about one field are shown next to that field; this says which field each code belongs to. */
const FIELD_OF_ERROR: Record<string, keyof EquipmentForm> = {
  ASSET_CODE_TAKEN: 'assetCode',
  UNKNOWN_CATEGORY: 'categoryId',
  CATEGORY_INACTIVE: 'categoryId',
  UNKNOWN_DEPARTMENT: 'departmentId',
  DEPARTMENT_INACTIVE: 'departmentId',
  UNKNOWN_LOCATION: 'locationId',
  LOCATION_INACTIVE: 'locationId',
  INSTALLED_BEFORE_PURCHASE: 'installationDate',
}

const DATE = 'YYYY-MM-DD'

function toForm(item: Equipment): EquipmentForm {
  const date = (value?: string) => (value ? dayjs(value, DATE) : null)
  return {
    assetCode: item.assetCode,
    name: item.name,
    description: item.description,
    categoryId: item.category?.id,
    manufacturer: item.manufacturer,
    modelNumber: item.modelNumber,
    serialNumber: item.serialNumber,
    departmentId: item.department?.id,
    locationId: item.location?.id,
    purchaseDate: date(item.purchaseDate),
    installationDate: date(item.installationDate),
    warrantyExpiry: date(item.warrantyExpiry),
    criticality: item.criticality,
    downtimeCostPerHour: item.downtimeCostPerHour ?? null,
  }
}

function toRequest(values: EquipmentForm): EquipmentRequest {
  const text = (value?: string) => value?.trim() || null
  const date = (value?: Dayjs | null) => (value ? value.format(DATE) : null)
  return {
    assetCode: values.assetCode.trim(),
    name: values.name.trim(),
    description: text(values.description),
    categoryId: values.categoryId ?? null,
    manufacturer: text(values.manufacturer),
    modelNumber: text(values.modelNumber),
    serialNumber: text(values.serialNumber),
    departmentId: values.departmentId ?? null,
    locationId: values.locationId ?? null,
    purchaseDate: date(values.purchaseDate),
    installationDate: date(values.installationDate),
    warrantyExpiry: date(values.warrantyExpiry),
    criticality: values.criticality,
    downtimeCostPerHour: values.downtimeCostPerHour ?? null,
  }
}

/** Register new equipment or edit existing equipment (US-04.1), as a full page: it has many fields. */
export function EquipmentFormPage() {
  const { id } = useParams()
  const existing = useQuery({
    queryKey: ['equipment', id],
    queryFn: () => equipmentApi.get(id!),
    enabled: id !== undefined,
  })

  if (id !== undefined && !existing.data) {
    return <Skeleton active />
  }
  return <EquipmentFormContent key={existing.data?.version ?? 'new'} existing={existing.data} />
}

function EquipmentFormContent({ existing }: { existing?: Equipment }) {
  const [form] = Form.useForm<EquipmentForm>()
  const [error, setError] = useState<string | null>(null)
  const [categoryOpen, setCategoryOpen] = useState(false)
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  const options = useEquipmentOptions()
  const settings = useSettings()
  const currency = settings.data?.settings.currency
  const departmentId = Form.useWatch('departmentId', form)
  const criticality = Form.useWatch('criticality', form)

  const save = useMutation({
    mutationFn: (values: EquipmentForm) =>
      existing
        ? equipmentApi.update(existing.id, { ...toRequest(values), version: existing.version })
        : equipmentApi.create({
            ...toRequest(values),
            initialMeterReading: values.initialMeterReading ?? null,
          }),
    meta: { silent: true },
    onSuccess: async (saved) => {
      await queryClient.invalidateQueries({ queryKey: ['equipment'] })
      void message.success(`${saved.assetCode} ${saved.name} was saved.`)
      navigate(`/equipment/${saved.id}`)
    },
    onError: (e) => {
      const apiError = toApiError(e)
      const field = FIELD_OF_ERROR[apiError.code]
      if (field) {
        form.setFields([{ name: field, errors: [apiError.message] }])
        form.scrollToField(field)
        setError(null)
      } else if (apiError.code === 'STALE_VERSION') {
        setError(
          'Someone else changed this equipment in the meantime. Reload the page and make your change again.',
        )
      } else {
        setError(applyFieldErrors(form, e))
      }
    },
  })

  const department = options.departments.find((item) => item.id === departmentId)
  const fallbackRate =
    department?.downtimeCostPerHour ?? settings.data?.settings.defaultDowntimeCostPerHour
  const fallbackText =
    department?.downtimeCostPerHour !== undefined && department.downtimeCostPerHour !== null
      ? `the ${department.name} department's rate`
      : 'the organization default'

  const title = existing ? `Edit ${existing.assetCode}` : 'New equipment'
  const backTo = existing ? `/equipment/${existing.id}` : '/equipment'

  return (
    <Flex vertical gap={16}>
      <div>
        <Link to={backTo}>
          <ArrowLeftOutlined /> {existing ? existing.name : 'Equipment'}
        </Link>
      </div>
      <PageHeader
        icon={<AppstoreOutlined />}
        title={title}
        description={
          existing
            ? 'Changes are saved as one edit. If someone else saved first, you are asked to reload.'
            : 'Only the asset code, name and criticality are required; the rest can be added later.'
        }
      />
      {existing?.status === 'RETIRED' && (
        <Alert
          type="info"
          showIcon
          title="This equipment is retired and can no longer be changed."
        />
      )}
      <Card>
        <Form<EquipmentForm>
          form={form}
          layout="vertical"
          requiredMark="optional"
          initialValues={existing ? toForm(existing) : { criticality: 'MEDIUM' }}
          onFinish={(values) => save.mutate(values)}
          disabled={existing?.status === 'RETIRED'}
          style={{ maxWidth: 960 }}
        >
          {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}

          <FormSection
            icon={<IdcardOutlined />}
            title="Identification"
            extra="How people find this machine. The asset code is your own label; it is unique in the organization."
          >
            <Row gutter={16}>
              <Col xs={24} md={8}>
                <Form.Item
                  label="Asset code"
                  name="assetCode"
                  normalize={(value?: string) => value?.toUpperCase()}
                  rules={[
                    { required: true, whitespace: true, message: 'Enter the asset code.' },
                    { max: 40 },
                    {
                      pattern: /^\s*[A-Za-z0-9][A-Za-z0-9._/-]*\s*$/,
                      message:
                        "Start with a letter or digit; then letters, digits, '.', '_', '/' or '-'.",
                    },
                  ]}
                >
                  <Input placeholder="PRS-01" />
                </Form.Item>
              </Col>
              <Col xs={24} md={16}>
                <Form.Item
                  label="Name"
                  name="name"
                  rules={[
                    { required: true, whitespace: true, message: 'Enter a name.' },
                    { max: 150 },
                  ]}
                >
                  <Input placeholder="200 t hydraulic press" />
                </Form.Item>
              </Col>
              <Col xs={24} md={12}>
                <Form.Item
                  label="Category"
                  name="categoryId"
                  extra={
                    <Button
                      type="link"
                      size="small"
                      icon={<PlusOutlined />}
                      style={{ paddingInline: 0 }}
                      onClick={() => setCategoryOpen(true)}
                    >
                      New category
                    </Button>
                  }
                >
                  <Select
                    allowClear
                    showSearch={{ optionFilterProp: 'label' }}
                    placeholder="Choose a category"
                    options={options.categories
                      .filter(
                        (category) => category.active || category.id === existing?.category?.id,
                      )
                      .map((category) => ({ value: category.id, label: category.name }))}
                  />
                </Form.Item>
              </Col>
              <Col xs={24} md={12}>
                <Form.Item
                  label="Criticality"
                  name="criticality"
                  rules={[{ required: true, message: 'Choose how critical it is.' }]}
                  extra={criticality ? CRITICALITY[criticality].hint : undefined}
                >
                  <Radio.Group
                    optionType="button"
                    buttonStyle="solid"
                    options={CRITICALITIES.map((value) => ({
                      value,
                      label: CRITICALITY[value].label,
                    }))}
                  />
                </Form.Item>
              </Col>
              <Col xs={24}>
                <Form.Item label="Description" name="description" rules={[{ max: 1000 }]}>
                  <Input.TextArea autoSize={{ minRows: 2, maxRows: 5 }} />
                </Form.Item>
              </Col>
            </Row>
          </FormSection>

          <FormSection icon={<ShopOutlined />} title="Manufacturer">
            <Row gutter={16}>
              <Col xs={24} md={8}>
                <Form.Item label="Manufacturer" name="manufacturer" rules={[{ max: 100 }]}>
                  <Input />
                </Form.Item>
              </Col>
              <Col xs={24} md={8}>
                <Form.Item label="Model number" name="modelNumber" rules={[{ max: 100 }]}>
                  <Input />
                </Form.Item>
              </Col>
              <Col xs={24} md={8}>
                <Form.Item label="Serial number" name="serialNumber" rules={[{ max: 100 }]}>
                  <Input />
                </Form.Item>
              </Col>
            </Row>
          </FormSection>

          <FormSection
            icon={<EnvironmentOutlined />}
            title="Placement"
            extra="The department that owns it and where it stands: a site, an area or a production line."
          >
            <Row gutter={16}>
              <Col xs={24} md={12}>
                <Form.Item label="Department" name="departmentId">
                  <Select
                    allowClear
                    showSearch={{ optionFilterProp: 'label' }}
                    placeholder="Choose a department"
                    options={options.departments
                      .filter((item) => item.active || item.id === existing?.department?.id)
                      .map((item) => ({ value: item.id, label: item.name }))}
                  />
                </Form.Item>
              </Col>
              <Col xs={24} md={12}>
                <Form.Item label="Location" name="locationId">
                  <TreeSelect
                    allowClear
                    showSearch
                    treeNodeFilterProp="title"
                    treeDefaultExpandAll
                    placeholder="Choose a location"
                    treeData={locationOptions(options.locations, existing?.location?.id)}
                  />
                </Form.Item>
              </Col>
            </Row>
          </FormSection>

          <FormSection icon={<CalendarOutlined />} title="Purchase and warranty">
            <Row gutter={16}>
              <Col xs={24} md={8}>
                <Form.Item label="Purchase date" name="purchaseDate">
                  <DatePicker style={{ width: '100%' }} format={DATE} />
                </Form.Item>
              </Col>
              <Col xs={24} md={8}>
                <Form.Item
                  label="Installation date"
                  name="installationDate"
                  dependencies={['purchaseDate']}
                  rules={[
                    ({ getFieldValue }) => ({
                      validator(_, value?: Dayjs | null) {
                        const purchased: Dayjs | null | undefined = getFieldValue('purchaseDate')
                        return value && purchased && value.isBefore(purchased, 'day')
                          ? Promise.reject(new Error('Cannot be before the purchase date.'))
                          : Promise.resolve()
                      },
                    }),
                  ]}
                >
                  <DatePicker style={{ width: '100%' }} format={DATE} />
                </Form.Item>
              </Col>
              <Col xs={24} md={8}>
                <Form.Item label="Warranty expiry" name="warrantyExpiry">
                  <DatePicker style={{ width: '100%' }} format={DATE} />
                </Form.Item>
              </Col>
            </Row>
          </FormSection>

          <FormSection
            icon={<DollarOutlined />}
            title="Cost and hour meter"
            extra="What an hour of unplanned downtime costs, used in every downtime report."
          >
            <Row gutter={16}>
              <Col xs={24} md={12}>
                <Form.Item
                  label="Downtime cost per hour"
                  name="downtimeCostPerHour"
                  extra={
                    fallbackRate !== undefined
                      ? `Leave empty to use ${fallbackText}: ${formatMoney(fallbackRate, currency)}.`
                      : 'Leave empty to use the department rate or the organization default.'
                  }
                >
                  <InputNumber min={0} precision={2} suffix={currency} style={{ width: '100%' }} />
                </Form.Item>
              </Col>
              <Col xs={24} md={12}>
                {existing ? (
                  <Form.Item label="Hour meter">
                    <Typography.Text>
                      {typeof existing.currentMeterReading === 'number'
                        ? `${existing.currentMeterReading.toLocaleString()} h`
                        : 'No hour meter'}
                    </Typography.Text>
                  </Form.Item>
                ) : (
                  <Form.Item
                    label="Hour meter reading today"
                    name="initialMeterReading"
                    extra="Only if the machine has an hour meter. Later readings are recorded separately."
                  >
                    <InputNumber min={0} precision={1} suffix="h" style={{ width: '100%' }} />
                  </Form.Item>
                )}
              </Col>
            </Row>
          </FormSection>

          <SaveBar>
            <Button type="primary" htmlType="submit" loading={save.isPending}>
              {existing ? 'Save changes' : 'Register equipment'}
            </Button>
            <Button disabled={false} onClick={() => navigate(backTo)}>
              Cancel
            </Button>
          </SaveBar>
        </Form>
      </Card>

      <NewCategoryModal
        open={categoryOpen}
        onClose={() => setCategoryOpen(false)}
        onCreated={(categoryId) => form.setFieldValue('categoryId', categoryId)}
      />
    </Flex>
  )
}

function NewCategoryModal({
  open,
  onClose,
  onCreated,
}: {
  open: boolean
  onClose: () => void
  onCreated: (id: string) => void
}) {
  const [form] = Form.useForm<{ name: string }>()
  const queryClient = useQueryClient()
  const create = useMutation({
    mutationFn: ({ name }: { name: string }) => equipmentApi.createCategory(name.trim()),
    meta: { silent: true },
    onSuccess: async (category) => {
      await queryClient.invalidateQueries({ queryKey: ['equipment-categories'] })
      onCreated(category.id)
      onClose()
    },
    onError: (e) => form.setFields([{ name: 'name', errors: [toApiError(e).message] }]),
  })

  return (
    <Modal
      title="New equipment category"
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Add category"
      confirmLoading={create.isPending}
      destroyOnHidden
    >
      <Form form={form} layout="vertical" onFinish={(values) => create.mutate(values)}>
        <Form.Item
          label="Category name"
          name="name"
          rules={[{ required: true, whitespace: true, message: 'Enter a name.' }, { max: 100 }]}
        >
          <Input placeholder="Hydraulic press" />
        </Form.Item>
      </Form>
    </Modal>
  )
}
