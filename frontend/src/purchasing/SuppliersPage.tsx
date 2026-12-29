import { MailOutlined, PhoneOutlined, PlusOutlined, ShopOutlined } from '@ant-design/icons'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  App,
  Button,
  Empty,
  Flex,
  Input,
  Popconfirm,
  Select,
  Table,
  Typography,
  type TableColumnsType,
} from 'antd'
import { useState } from 'react'
import { ignoreShownError, sortParam } from '../admin/format'
import { IconChip } from '../admin/ui/IconChip'
import { ListCard } from '../admin/ui/ListCard'
import { PageHeader } from '../admin/ui/PageHeader'
import { StatusPill } from '../admin/ui/StatusPill'
import { Permission } from '../auth/permissions'
import { PermissionButton } from '../auth/PermissionButton'
import { usePermission } from '../auth/useAuth'
import { suppliersApi, type Supplier, type SupplierFilter } from './purchasingApi'
import { SupplierFormModal } from './SupplierFormModal'

/** The suppliers spare parts are bought from (US-09.3, sub-task 09.3.2). */
export function SuppliersPage() {
  const { message } = App.useApp()
  const queryClient = useQueryClient()
  const manages = usePermission(Permission.INVENTORY_MANAGE)
  const [filter, setFilter] = useState<SupplierFilter>({ active: true, page: 0, size: 20 })
  const [editing, setEditing] = useState<Supplier | null>(null)
  const [formOpen, setFormOpen] = useState(false)

  const suppliers = useQuery({
    queryKey: ['suppliers', filter],
    queryFn: () => suppliersApi.list(filter),
    placeholderData: keepPreviousData,
  })
  const changeStatus = useMutation({
    mutationFn: ({ supplier, active }: { supplier: Supplier; active: boolean }) =>
      suppliersApi.setActive(supplier.id, active),
    onSuccess: async (saved) => {
      await Promise.all(
        ['suppliers', 'parts', 'purchase-requests'].map((key) =>
          queryClient.invalidateQueries({ queryKey: [key] }),
        ),
      )
      void message.success(`${saved.name} is now ${saved.active ? 'active' : 'deactivated'}.`)
    },
  })

  const openForm = (supplier: Supplier | null) => {
    setEditing(supplier)
    setFormOpen(true)
  }
  const searched = Boolean(filter.q)

  const columns: TableColumnsType<Supplier> = [
    {
      title: 'Supplier',
      dataIndex: 'name',
      key: 'name',
      sorter: true,
      defaultSortOrder: 'ascend',
      render: (name: string, supplier) => (
        <Flex gap={12} align="center" style={{ minWidth: 220 }}>
          <IconChip icon={<ShopOutlined />} tone={supplier.active ? 'accent' : 'neutral'} />
          <Flex vertical style={{ minWidth: 0 }}>
            <Typography.Text strong>{name}</Typography.Text>
            {supplier.address && (
              <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                {supplier.address}
              </Typography.Text>
            )}
          </Flex>
        </Flex>
      ),
    },
    {
      title: 'Contact',
      key: 'contact',
      render: (_, supplier) => (
        <Flex vertical gap={2}>
          {supplier.contactName && <span>{supplier.contactName}</span>}
          {supplier.email && (
            <a href={`mailto:${supplier.email}`}>
              <MailOutlined aria-hidden /> {supplier.email}
            </a>
          )}
          {supplier.phone && (
            <a href={`tel:${supplier.phone.replace(/[^\d+]/g, '')}`}>
              <PhoneOutlined aria-hidden /> {supplier.phone}
            </a>
          )}
          {!supplier.contactName && !supplier.email && !supplier.phone && (
            <Typography.Text type="secondary">–</Typography.Text>
          )}
        </Flex>
      ),
    },
    {
      title: 'Notes',
      dataIndex: 'notes',
      key: 'notes',
      render: (notes: string | null) => (
        <Typography.Text type="secondary" style={{ whiteSpace: 'pre-line' }}>
          {notes ?? '–'}
        </Typography.Text>
      ),
    },
    {
      title: 'Status',
      key: 'active',
      render: (_, supplier) =>
        supplier.active ? (
          <StatusPill tone="good" label="Active" />
        ) : (
          <StatusPill tone="neutral" label="Deactivated" />
        ),
    },
    ...(manages
      ? [
          {
            title: 'Actions',
            key: 'actions',
            align: 'right' as const,
            render: (_: unknown, supplier: Supplier) => (
              <Flex gap={8} justify="flex-end">
                <Button aria-label={`Edit ${supplier.name}`} onClick={() => openForm(supplier)}>
                  Edit
                </Button>
                {supplier.active ? (
                  <Popconfirm
                    title={`Deactivate ${supplier.name}?`}
                    description="Nothing new can be ordered there. Past purchase requests keep it."
                    okText="Deactivate"
                    okButtonProps={{ danger: true }}
                    onConfirm={() =>
                      changeStatus.mutateAsync({ supplier, active: false }).catch(ignoreShownError)
                    }
                  >
                    <Button danger aria-label={`Deactivate ${supplier.name}`}>
                      Deactivate
                    </Button>
                  </Popconfirm>
                ) : (
                  <Button
                    aria-label={`Activate ${supplier.name}`}
                    loading={
                      changeStatus.isPending && changeStatus.variables.supplier.id === supplier.id
                    }
                    onClick={() => changeStatus.mutate({ supplier, active: true })}
                  >
                    Activate
                  </Button>
                )}
              </Flex>
            ),
          },
        ]
      : []),
  ]

  const newSupplier = (
    <PermissionButton
      permission={Permission.INVENTORY_MANAGE}
      whenDenied="hide"
      type="primary"
      icon={<PlusOutlined />}
      onClick={() => openForm(null)}
    >
      New supplier
    </PermissionButton>
  )

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<ShopOutlined />}
        title="Suppliers"
        description="Where spare parts are bought, and whom to call about an order."
        actions={newSupplier}
      />
      <ListCard
        toolbar={
          <Flex gap={8} wrap align="center">
            <Input.Search
              placeholder="Search name, contact, email or phone"
              allowClear
              aria-label="Search suppliers"
              style={{ width: 320, maxWidth: '100%' }}
              onSearch={(q) => setFilter((f) => ({ ...f, q: q.trim() || undefined, page: 0 }))}
            />
            <Select
              aria-label="Active"
              style={{ width: 200 }}
              value={filter.active === undefined ? 'all' : String(filter.active)}
              options={[
                { value: 'true', label: 'Active suppliers' },
                { value: 'false', label: 'Deactivated suppliers' },
                { value: 'all', label: 'All suppliers' },
              ]}
              onChange={(value: string) =>
                setFilter((f) => ({
                  ...f,
                  active: value === 'all' ? undefined : value === 'true',
                  page: 0,
                }))
              }
            />
          </Flex>
        }
      >
        <Table<Supplier>
          rowKey="id"
          columns={columns}
          dataSource={suppliers.data?.content}
          loading={suppliers.isFetching}
          scroll={{ x: 'max-content' }}
          locale={{
            emptyText: (
              <Empty
                image={<ShopOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
                description={
                  searched
                    ? 'No supplier matches.'
                    : filter.active === false
                      ? 'No supplier is deactivated.'
                      : 'No suppliers yet.'
                }
                style={{ padding: 24 }}
              >
                {!searched && filter.active !== false && newSupplier}
              </Empty>
            ),
          }}
          pagination={{
            current: (filter.page ?? 0) + 1,
            pageSize: filter.size,
            total: suppliers.data?.totalElements,
            showSizeChanger: true,
            showTotal: (total) => `${total} ${total === 1 ? 'supplier' : 'suppliers'}`,
            style: { marginInline: 16 },
          }}
          onChange={(pagination, _filters, sorter) => {
            const single = Array.isArray(sorter) ? sorter[0] : sorter
            setFilter((f) => ({
              ...f,
              page: (pagination.current ?? 1) - 1,
              size: pagination.pageSize,
              sort: sortParam(single?.field, single?.order),
            }))
          }}
        />
      </ListCard>
      <SupplierFormModal supplier={editing} open={formOpen} onClose={() => setFormOpen(false)} />
    </Flex>
  )
}
