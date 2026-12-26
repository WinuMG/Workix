import {
  ApartmentOutlined,
  CheckCircleOutlined,
  PlusOutlined,
  StopOutlined,
} from '@ant-design/icons'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  App,
  Button,
  Empty,
  Flex,
  Form,
  Input,
  InputNumber,
  Modal,
  Popconfirm,
  Table,
  Typography,
  type TableColumnsType,
} from 'antd'
import { useState } from 'react'
import { applyFieldErrors } from '../../api/formErrors'
import { toApiError } from '../../api/errors'
import { formatMoney, sortParam, ignoreShownError } from '../format'
import { useSettings } from '../organization/useSettings'
import { clickableRow } from '../ui/clickableRow'
import { IconChip } from '../ui/IconChip'
import { ListCard } from '../ui/ListCard'
import { PageHeader } from '../ui/PageHeader'
import { StatRow, StatTile } from '../ui/StatTile'
import { StatusPill } from '../ui/StatusPill'
import {
  departmentsApi,
  type Department,
  type DepartmentFilter,
  type DepartmentRequest,
} from './departmentsApi'

interface DepartmentForm {
  name: string
  code?: string
  description?: string
  downtimeCostPerHour?: number | null
}

function DepartmentFormModal({
  department,
  open,
  currency,
  onClose,
}: {
  department: Department | null
  open: boolean
  currency: string | undefined
  onClose: () => void
}) {
  const [form] = Form.useForm<DepartmentForm>()
  const [error, setError] = useState<string | null>(null)
  const queryClient = useQueryClient()
  const { message } = App.useApp()

  const save = useMutation({
    mutationFn: (values: DepartmentForm) => {
      const request: DepartmentRequest = {
        name: values.name,
        code: values.code?.trim() || null,
        description: values.description?.trim() || null,
        downtimeCostPerHour: values.downtimeCostPerHour ?? null,
      }
      return department
        ? departmentsApi.update(department.id, { ...request, version: department.version })
        : departmentsApi.create(request)
    },
    meta: { silent: true },
    onSuccess: async (saved) => {
      await queryClient.invalidateQueries({ queryKey: ['departments'] })
      void message.success(`${saved.name} was saved.`)
      onClose()
    },
    onError: (e) => {
      const code = toApiError(e).code
      if (code === 'DEPARTMENT_NAME_TAKEN' || code === 'DEPARTMENT_CODE_TAKEN') {
        const field = code === 'DEPARTMENT_NAME_TAKEN' ? 'name' : 'code'
        form.setFields([{ name: field, errors: [toApiError(e).message] }])
        setError(null)
      } else {
        setError(applyFieldErrors(form, e))
      }
    },
  })

  return (
    <Modal
      title={department ? `Edit ${department.name}` : 'New department'}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={department ? 'Save' : 'Create department'}
      confirmLoading={save.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => {
        if (visible) {
          setError(null)
          form.resetFields()
        }
      }}
    >
      {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}
      <Form<DepartmentForm>
        form={form}
        layout="vertical"
        requiredMark="optional"
        initialValues={
          department
            ? {
                name: department.name,
                code: department.code ?? undefined,
                description: department.description ?? undefined,
                downtimeCostPerHour: department.downtimeCostPerHour,
              }
            : {}
        }
        onFinish={(values) => save.mutate(values)}
      >
        <Form.Item
          label="Name"
          name="name"
          rules={[{ required: true, whitespace: true, message: 'Enter a name.' }, { max: 100 }]}
        >
          <Input />
        </Form.Item>
        <Form.Item
          label="Code"
          name="code"
          rules={[
            { max: 20 },
            {
              pattern: /^[A-Za-z0-9][A-Za-z0-9_-]*$/,
              message: "Use letters, digits, '-' and '_' only.",
            },
          ]}
        >
          <Input style={{ textTransform: 'uppercase' }} />
        </Form.Item>
        <Form.Item label="Description" name="description" rules={[{ max: 500 }]}>
          <Input.TextArea autoSize={{ minRows: 2, maxRows: 4 }} />
        </Form.Item>
        <Form.Item
          label="Downtime cost per hour"
          name="downtimeCostPerHour"
          extra="Used for this department's equipment that has no rate of its own. Leave empty to use the organization default."
        >
          <InputNumber min={0} precision={2} style={{ width: '100%' }} suffix={currency} />
        </Form.Item>
      </Form>
    </Modal>
  )
}

/** Departments of the organization (US-03.2). Deactivated instead of deleted. */
export function DepartmentsPage() {
  const { message } = App.useApp()
  const queryClient = useQueryClient()
  const [filter, setFilter] = useState<DepartmentFilter>({ page: 0, size: 20 })
  const [editing, setEditing] = useState<Department | null>(null)
  const [formOpen, setFormOpen] = useState(false)
  const settings = useSettings()
  const currency = settings.data?.settings.currency

  const departments = useQuery({
    queryKey: ['departments', filter],
    queryFn: () => departmentsApi.list(filter),
    placeholderData: keepPreviousData,
  })

  /** The tile counts for the current search: one page of a single row each, read for its total. */
  const counts = useQuery({
    queryKey: ['departments', 'counts', filter.q],
    queryFn: async () => {
      const base = { q: filter.q, page: 0, size: 1 }
      const [all, active] = await Promise.all([
        departmentsApi.list(base),
        departmentsApi.list({ ...base, active: true }),
      ])
      return { all: all.totalElements, active: active.totalElements }
    },
  })

  const changeStatus = useMutation({
    mutationFn: ({ department, active }: { department: Department; active: boolean }) =>
      active ? departmentsApi.activate(department.id) : departmentsApi.deactivate(department.id),
    onSuccess: async (saved) => {
      await queryClient.invalidateQueries({ queryKey: ['departments'] })
      void message.success(`${saved.name} is now ${saved.active ? 'active' : 'deactivated'}.`)
    },
  })

  const openForm = (department: Department | null) => {
    setEditing(department)
    setFormOpen(true)
  }

  const showOnly = (active: boolean | undefined) => setFilter((f) => ({ ...f, active, page: 0 }))

  const columns: TableColumnsType<Department> = [
    {
      title: 'Department',
      dataIndex: 'name',
      key: 'name',
      sorter: true,
      defaultSortOrder: 'ascend',
      render: (name: string, department) => (
        <Flex gap={12} align="center">
          <IconChip icon={<ApartmentOutlined />} tone={department.active ? 'accent' : 'neutral'} />
          <Flex vertical style={{ minWidth: 0 }}>
            <Typography.Text strong>{name}</Typography.Text>
            {department.description && (
              <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                {department.description}
              </Typography.Text>
            )}
          </Flex>
        </Flex>
      ),
    },
    {
      title: 'Code',
      dataIndex: 'code',
      key: 'code',
      sorter: true,
      render: (code: string | null) =>
        code ? (
          <span
            style={{
              fontFamily: "ui-monospace, SFMono-Regular, Menlo, Consolas, 'Courier New', monospace",
              fontSize: 12.5,
              letterSpacing: 0.4,
              padding: '3px 8px',
              borderRadius: 6,
              background: 'rgba(0, 0, 0, 0.05)',
            }}
          >
            {code}
          </span>
        ) : (
          <Typography.Text type="secondary">No code</Typography.Text>
        ),
    },
    {
      title: 'Downtime cost / hour',
      dataIndex: 'downtimeCostPerHour',
      key: 'downtimeCostPerHour',
      render: (value: number | null) =>
        value === null ? (
          <Typography.Text type="secondary">Organization default</Typography.Text>
        ) : (
          <Typography.Text strong>{formatMoney(value, currency)}</Typography.Text>
        ),
    },
    {
      title: 'Status',
      key: 'active',
      render: (_, department) =>
        department.active ? (
          <StatusPill tone="good" label="Active" />
        ) : (
          <StatusPill tone="neutral" label="Deactivated" />
        ),
    },
    {
      title: 'Actions',
      key: 'actions',
      align: 'right',
      render: (_, department) => (
        <Flex gap={8} wrap justify="flex-end">
          <Button size="small" onClick={() => openForm(department)}>
            Edit
          </Button>
          {department.active ? (
            <Popconfirm
              title={`Deactivate ${department.name}?`}
              okText="Deactivate"
              okButtonProps={{ danger: true }}
              onConfirm={() =>
                changeStatus.mutateAsync({ department, active: false }).catch(ignoreShownError)
              }
            >
              <Button size="small" danger>
                Deactivate
              </Button>
            </Popconfirm>
          ) : (
            <Button size="small" onClick={() => changeStatus.mutate({ department, active: true })}>
              Activate
            </Button>
          )}
        </Flex>
      ),
    },
  ]

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<ApartmentOutlined />}
        title="Departments"
        description="The parts of the factory that own equipment. A department can carry its own downtime cost per hour."
        actions={
          <Button type="primary" icon={<PlusOutlined />} onClick={() => openForm(null)}>
            New department
          </Button>
        }
      />

      <StatRow>
        <StatTile
          label="All departments"
          value={counts.data?.all}
          icon={<ApartmentOutlined />}
          tone="accent"
          hint="Active and deactivated"
          active={filter.active === undefined}
          onClick={() => showOnly(undefined)}
        />
        <StatTile
          label="Active"
          value={counts.data?.active}
          icon={<CheckCircleOutlined />}
          tone="good"
          hint="In use today"
          active={filter.active === true}
          onClick={() => showOnly(true)}
        />
        <StatTile
          label="Deactivated"
          value={counts.data === undefined ? undefined : counts.data.all - counts.data.active}
          icon={<StopOutlined />}
          tone="neutral"
          hint="Kept for old records"
          active={filter.active === false}
          onClick={() => showOnly(false)}
        />
      </StatRow>

      <ListCard
        toolbar={
          <Input.Search
            placeholder="Search name or code"
            allowClear
            style={{ maxWidth: 320 }}
            aria-label="Search departments"
            onSearch={(q) => setFilter((f) => ({ ...f, q: q || undefined, page: 0 }))}
          />
        }
      >
        <Table<Department>
          rowKey="id"
          onRow={clickableRow<Department>((department) => openForm(department))}
          columns={columns}
          dataSource={departments.data?.content}
          loading={departments.isFetching}
          scroll={{ x: 'max-content' }}
          locale={{
            emptyText: (
              <Empty
                image={<ApartmentOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
                description="No departments yet. Add the first one."
                style={{ padding: 24 }}
              />
            ),
          }}
          pagination={{
            current: (filter.page ?? 0) + 1,
            pageSize: filter.size,
            total: departments.data?.totalElements,
            showSizeChanger: true,
            style: { marginInline: 16 },
          }}
          onChange={(pagination, _filters, sorter) => {
            const single = Array.isArray(sorter) ? sorter[0] : sorter
            setFilter((f) => ({
              ...f,
              page: (pagination.current ?? 1) - 1,
              size: pagination.pageSize ?? 20,
              sort: sortParam(single?.field, single?.order),
            }))
          }}
        />
      </ListCard>

      <DepartmentFormModal
        department={editing}
        open={formOpen}
        currency={currency}
        onClose={() => setFormOpen(false)}
      />
    </Flex>
  )
}
