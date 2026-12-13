import {
  ArrowLeftOutlined,
  CheckCircleOutlined,
  PlusOutlined,
  StopOutlined,
  TagsOutlined,
} from '@ant-design/icons'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  App,
  Empty,
  Flex,
  Form,
  Input,
  Modal,
  Popconfirm,
  Table,
  Typography,
  type TableColumnsType,
} from 'antd'
import { useState } from 'react'
import { Link } from 'react-router'
import { applyFieldErrors } from '../api/formErrors'
import { toApiError } from '../api/errors'
import { ignoreShownError, sortParam } from '../admin/format'
import { IconChip } from '../admin/ui/IconChip'
import { ListCard } from '../admin/ui/ListCard'
import { PageHeader } from '../admin/ui/PageHeader'
import { StatRow, StatTile } from '../admin/ui/StatTile'
import { StatusPill } from '../admin/ui/StatusPill'
import { Permission } from '../auth/permissions'
import { PermissionButton } from '../auth/PermissionButton'
import { usePermission } from '../auth/useAuth'
import { equipmentApi, type CategoryFilter, type EquipmentCategory } from './equipmentApi'

interface CategoryForm {
  name: string
  description?: string
}

const STALE_MESSAGE = 'Someone else changed this category in the meantime. Reload and try again.'

function CategoryFormModal({
  category,
  open,
  onClose,
}: {
  category: EquipmentCategory | null
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<CategoryForm>()
  const [error, setError] = useState<string | null>(null)
  const queryClient = useQueryClient()
  const { message } = App.useApp()

  const save = useMutation({
    mutationFn: (values: CategoryForm) => {
      const request = { name: values.name, description: values.description?.trim() || null }
      return category
        ? equipmentApi.updateCategory(category.id, { ...request, version: category.version })
        : equipmentApi.createCategory(request.name, request.description)
    },
    meta: { silent: true },
    onSuccess: async (saved) => {
      await queryClient.invalidateQueries({ queryKey: ['equipment-categories'] })
      void message.success(`${saved.name} was saved.`)
      onClose()
    },
    onError: (e) => {
      const problem = toApiError(e)
      if (problem.code === 'CATEGORY_NAME_TAKEN') {
        form.setFields([{ name: 'name', errors: [problem.message] }])
        setError(null)
      } else if (problem.code === 'STALE_VERSION') {
        setError(STALE_MESSAGE)
      } else {
        setError(applyFieldErrors(form, e))
      }
    },
  })

  return (
    <Modal
      title={category ? `Edit ${category.name}` : 'New equipment category'}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={category ? 'Save' : 'Add category'}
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
      <Form<CategoryForm>
        form={form}
        layout="vertical"
        requiredMark="optional"
        initialValues={
          category ? { name: category.name, description: category.description ?? undefined } : {}
        }
        onFinish={(values) => save.mutate(values)}
      >
        <Form.Item
          label="Name"
          name="name"
          rules={[{ required: true, whitespace: true, message: 'Enter a name.' }, { max: 100 }]}
        >
          <Input placeholder="Hydraulic press" />
        </Form.Item>
        <Form.Item label="Description" name="description" rules={[{ max: 500 }]}>
          <Input.TextArea autoSize={{ minRows: 2, maxRows: 4 }} />
        </Form.Item>
      </Form>
    </Modal>
  )
}

/**
 * The organization's equipment categories (US-04.4): add, rename, deactivate and reactivate them. A deactivated
 * category stays on the equipment that has it, but new equipment can no longer be put in it.
 */
export function EquipmentCategoriesPage() {
  const { message } = App.useApp()
  const queryClient = useQueryClient()
  const canManage = usePermission(Permission.EQUIPMENT_MANAGE)
  const [filter, setFilter] = useState<CategoryFilter>({ page: 0, size: 20, sort: 'name,asc' })
  const [editing, setEditing] = useState<EquipmentCategory | null>(null)
  const [formOpen, setFormOpen] = useState(false)

  const categories = useQuery({
    queryKey: ['equipment-categories', 'page', filter],
    queryFn: () => equipmentApi.listCategories(filter),
    placeholderData: keepPreviousData,
  })

  const counts = useQuery({
    queryKey: ['equipment-categories', 'counts'],
    queryFn: async () => {
      const [all, active] = await Promise.all([
        equipmentApi.listCategories({ page: 0, size: 1 }),
        equipmentApi.listCategories({ page: 0, size: 1, active: true }),
      ])
      return { all: all.totalElements, active: active.totalElements }
    },
  })

  const changeActive = useMutation({
    mutationFn: ({ category, active }: { category: EquipmentCategory; active: boolean }) =>
      active
        ? equipmentApi.activateCategory(category.id, category.version)
        : equipmentApi.deactivateCategory(category.id, category.version),
    onSuccess: async (saved) => {
      await queryClient.invalidateQueries({ queryKey: ['equipment-categories'] })
      void message.success(`${saved.name} is now ${saved.active ? 'active' : 'deactivated'}.`)
    },
  })

  const openForm = (category: EquipmentCategory | null) => {
    setEditing(category)
    setFormOpen(true)
  }

  const showOnly = (active: boolean | undefined) => setFilter((f) => ({ ...f, active, page: 0 }))

  const columns: TableColumnsType<EquipmentCategory> = [
    {
      title: 'Category',
      dataIndex: 'name',
      key: 'name',
      sorter: true,
      defaultSortOrder: 'ascend',
      render: (name: string, category) => (
        <Flex gap={12} align="center">
          <IconChip icon={<TagsOutlined />} tone={category.active ? 'accent' : 'neutral'} />
          <Flex vertical style={{ minWidth: 0 }}>
            <Typography.Text strong>{name}</Typography.Text>
            {category.description && (
              <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                {category.description}
              </Typography.Text>
            )}
          </Flex>
        </Flex>
      ),
    },
    {
      title: 'Status',
      key: 'active',
      render: (_, category) =>
        category.active ? (
          <StatusPill tone="good" label="Active" />
        ) : (
          <StatusPill tone="neutral" label="Deactivated" />
        ),
    },
    {
      title: 'Equipment',
      key: 'equipment',
      render: (_, category) => (
        <Link to={`/equipment?categoryId=${category.id}`}>Show equipment</Link>
      ),
    },
  ]
  if (canManage) {
    columns.push({
      title: 'Actions',
      key: 'actions',
      align: 'right',
      render: (_, category) => (
        <Flex gap={8} wrap justify="flex-end">
          <PermissionButton
            permission={Permission.EQUIPMENT_MANAGE}
            size="small"
            onClick={() => openForm(category)}
          >
            Edit
          </PermissionButton>
          {category.active ? (
            <Popconfirm
              title={`Deactivate ${category.name}?`}
              description="Equipment already in it keeps it. New equipment can no longer be put in it."
              okText="Deactivate"
              okButtonProps={{ danger: true }}
              onConfirm={() =>
                changeActive.mutateAsync({ category, active: false }).catch(ignoreShownError)
              }
            >
              <PermissionButton permission={Permission.EQUIPMENT_MANAGE} size="small" danger>
                Deactivate
              </PermissionButton>
            </Popconfirm>
          ) : (
            <PermissionButton
              permission={Permission.EQUIPMENT_MANAGE}
              size="small"
              onClick={() => changeActive.mutate({ category, active: true })}
            >
              Activate
            </PermissionButton>
          )}
        </Flex>
      ),
    })
  }

  return (
    <Flex vertical gap={16}>
      <div>
        <Link to="/equipment">
          <ArrowLeftOutlined /> Equipment
        </Link>
      </div>
      <PageHeader
        icon={<TagsOutlined />}
        title="Equipment categories"
        description="The kinds of equipment the factory has. Deactivated categories stay on their equipment and in its history."
        actions={
          <PermissionButton
            permission={Permission.EQUIPMENT_MANAGE}
            whenDenied="hide"
            type="primary"
            icon={<PlusOutlined />}
            onClick={() => openForm(null)}
          >
            New category
          </PermissionButton>
        }
      />

      <StatRow>
        <StatTile
          label="All categories"
          value={counts.data?.all}
          icon={<TagsOutlined />}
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
          hint="Can be chosen for equipment"
          active={filter.active === true}
          onClick={() => showOnly(true)}
        />
        <StatTile
          label="Deactivated"
          value={counts.data === undefined ? undefined : counts.data.all - counts.data.active}
          icon={<StopOutlined />}
          tone="neutral"
          hint="Kept for existing equipment"
          active={filter.active === false}
          onClick={() => showOnly(false)}
        />
      </StatRow>

      <ListCard>
        <Table<EquipmentCategory>
          rowKey="id"
          columns={columns}
          dataSource={categories.data?.content}
          loading={categories.isFetching}
          scroll={{ x: 'max-content' }}
          locale={{
            emptyText: (
              <Empty
                image={<TagsOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
                description="No categories yet."
                style={{ padding: 24 }}
              />
            ),
          }}
          pagination={{
            current: (filter.page ?? 0) + 1,
            pageSize: filter.size,
            total: categories.data?.totalElements,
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

      <CategoryFormModal category={editing} open={formOpen} onClose={() => setFormOpen(false)} />
    </Flex>
  )
}
