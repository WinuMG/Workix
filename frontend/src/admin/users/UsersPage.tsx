import {
  CheckCircleOutlined,
  PlusOutlined,
  StopOutlined,
  TeamOutlined,
  UserOutlined,
} from '@ant-design/icons'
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
  Tag,
  Tooltip,
  Typography,
  type TableColumnsType,
} from 'antd'
import { useState } from 'react'
import { useAuth } from '../../auth/useAuth'
import { formatDateTime, sortParam, ignoreShownError } from '../format'
import { rolesApi } from '../roles/rolesApi'
import { clickableRow } from '../ui/clickableRow'
import { EntityAvatar } from '../ui/EntityAvatar'
import { ListCard } from '../ui/ListCard'
import { PageHeader } from '../ui/PageHeader'
import { StatRow, StatTile } from '../ui/StatTile'
import { StatusPill } from '../ui/StatusPill'
import { UserFormModal } from './UserFormModal'
import { usersApi, type User, type UserFilter } from './usersApi'

/** User management (US-03.1): list, search, create, edit, assign roles, deactivate and activate. */
export function UsersPage() {
  const { user: me } = useAuth()
  const { message } = App.useApp()
  const queryClient = useQueryClient()
  const [filter, setFilter] = useState<UserFilter>({ page: 0, size: 20, active: true })
  const [editing, setEditing] = useState<User | null>(null)
  const [formOpen, setFormOpen] = useState(false)

  const users = useQuery({
    queryKey: ['users', filter],
    queryFn: () => usersApi.list(filter),
    placeholderData: keepPreviousData,
  })
  const roles = useQuery({ queryKey: ['roles'], queryFn: rolesApi.list })

  /** The tile counts for the current search: one page of a single row each, read for its total. */
  const counts = useQuery({
    queryKey: ['users', 'counts', filter.q, filter.roleId],
    queryFn: async () => {
      const base = { q: filter.q, roleId: filter.roleId, page: 0, size: 1 }
      const [all, active] = await Promise.all([
        usersApi.list(base),
        usersApi.list({ ...base, active: true }),
      ])
      return { all: all.totalElements, active: active.totalElements }
    },
  })

  const changeStatus = useMutation({
    mutationFn: ({ user, active }: { user: User; active: boolean }) =>
      active ? usersApi.activate(user.id) : usersApi.deactivate(user.id),
    onSuccess: async (saved) => {
      await queryClient.invalidateQueries({ queryKey: ['users'] })
      void message.success(
        saved.active
          ? `${saved.fullName} can log in again.`
          : `${saved.fullName} was deactivated and logged out everywhere.`,
      )
    },
  })

  const openForm = (user: User | null) => {
    setEditing(user)
    setFormOpen(true)
  }

  const showOnly = (active: boolean | undefined) => setFilter((f) => ({ ...f, active, page: 0 }))

  const columns: TableColumnsType<User> = [
    {
      title: 'User',
      dataIndex: 'fullName',
      key: 'fullName',
      sorter: true,
      defaultSortOrder: 'ascend',
      render: (name: string, user) => (
        <Flex gap={12} align="center">
          <EntityAvatar name={name} />
          <Flex vertical style={{ minWidth: 0 }}>
            <Flex gap={8} align="center" wrap>
              <Typography.Text strong>{name}</Typography.Text>
              {user.id === me?.id && <Tag color="blue">You</Tag>}
            </Flex>
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              {user.email}
            </Typography.Text>
          </Flex>
        </Flex>
      ),
    },
    {
      title: 'Roles',
      key: 'roles',
      render: (_, user) =>
        user.roles.length === 0 ? (
          <Typography.Text type="secondary">No roles</Typography.Text>
        ) : (
          <Flex gap={4} wrap>
            {user.roles.map((role) => (
              <Tag key={role.id} color="blue">
                {role.name}
              </Tag>
            ))}
          </Flex>
        ),
    },
    {
      title: 'Status',
      key: 'status',
      render: (_, user) => (
        <Flex gap={6} wrap align="center">
          {user.active ? (
            <StatusPill tone="good" label="Active" />
          ) : (
            <StatusPill tone="neutral" label="Deactivated" />
          )}
          {user.locked && (
            <Tooltip title="Locked for a while after too many failed logins.">
              <span>
                <StatusPill tone="warning" label="Locked" />
              </span>
            </Tooltip>
          )}
        </Flex>
      ),
    },
    {
      title: 'Last login',
      dataIndex: 'lastLoginAt',
      key: 'lastLoginAt',
      sorter: true,
      render: (value: string | null) =>
        value ? formatDateTime(value) : <Typography.Text type="secondary">Never</Typography.Text>,
    },
    {
      title: 'Actions',
      key: 'actions',
      align: 'right',
      render: (_, user) => (
        <Flex gap={8} wrap justify="flex-end">
          <Button size="small" onClick={() => openForm(user)}>
            Edit
          </Button>
          {user.active ? (
            <Popconfirm
              title={`Deactivate ${user.fullName}?`}
              description="They are logged out everywhere and cannot log in until activated again."
              okText="Deactivate"
              okButtonProps={{ danger: true }}
              onConfirm={() =>
                changeStatus.mutateAsync({ user, active: false }).catch(ignoreShownError)
              }
              disabled={user.id === me?.id}
            >
              <Tooltip title={user.id === me?.id ? 'You cannot deactivate yourself.' : undefined}>
                <Button size="small" danger disabled={user.id === me?.id}>
                  Deactivate
                </Button>
              </Tooltip>
            </Popconfirm>
          ) : (
            <Button size="small" onClick={() => changeStatus.mutate({ user, active: true })}>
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
        icon={<TeamOutlined />}
        title="Users"
        description="Everyone who can log in to Workix. The roles a user holds decide what they may do."
        actions={
          <Button type="primary" icon={<PlusOutlined />} onClick={() => openForm(null)}>
            New user
          </Button>
        }
      />

      <StatRow>
        <StatTile
          label="All users"
          value={counts.data?.all}
          icon={<TeamOutlined />}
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
          hint="Can log in now"
          active={filter.active === true}
          onClick={() => showOnly(true)}
        />
        <StatTile
          label="Deactivated"
          value={counts.data === undefined ? undefined : counts.data.all - counts.data.active}
          icon={<StopOutlined />}
          tone="neutral"
          hint="Kept, but locked out"
          active={filter.active === false}
          onClick={() => showOnly(false)}
        />
      </StatRow>

      <ListCard
        toolbar={
          <Flex gap={8} wrap>
            <Input.Search
              placeholder="Search name or email"
              allowClear
              style={{ maxWidth: 320 }}
              onSearch={(q) => setFilter((f) => ({ ...f, q: q || undefined, page: 0 }))}
              aria-label="Search users"
            />
            <Select
              aria-label="Role"
              style={{ width: 220 }}
              allowClear
              placeholder="Any role"
              value={filter.roleId}
              options={roles.data?.map((role) => ({ value: role.id, label: role.name }))}
              onChange={(roleId?: string) => setFilter((f) => ({ ...f, roleId, page: 0 }))}
            />
          </Flex>
        }
      >
        <Table<User>
          rowKey="id"
          onRow={clickableRow<User>((user) => openForm(user))}
          columns={columns}
          dataSource={users.data?.content}
          loading={users.isFetching}
          scroll={{ x: 'max-content' }}
          locale={{
            emptyText: (
              <Empty
                image={<UserOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
                description="No users match this search."
                style={{ padding: 24 }}
              />
            ),
          }}
          pagination={{
            current: (filter.page ?? 0) + 1,
            pageSize: filter.size,
            total: users.data?.totalElements,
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

      <UserFormModal user={editing} open={formOpen} onClose={() => setFormOpen(false)} />
    </Flex>
  )
}
