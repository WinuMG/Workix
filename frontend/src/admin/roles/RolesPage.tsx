import { KeyOutlined, PlusOutlined, SafetyOutlined, TeamOutlined } from '@ant-design/icons'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  App,
  Button,
  Flex,
  Popconfirm,
  Table,
  Tag,
  Tooltip,
  Typography,
  type TableColumnsType,
} from 'antd'
import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { ignoreShownError } from '../format'
import { Permission } from '../../auth/permissions'
import { PermissionButton } from '../../auth/PermissionButton'
import { usePermission } from '../../auth/useAuth'
import { clickableRow } from '../ui/clickableRow'
import { IconChip } from '../ui/IconChip'
import { ListCard } from '../ui/ListCard'
import { Meter } from '../ui/Meter'
import { PageHeader } from '../ui/PageHeader'
import { StatRow, StatTile } from '../ui/StatTile'
import { RoleFormModal } from './RoleFormModal'
import { rolesApi, type Role } from './rolesApi'

/** How many permissions a role could hold at most, for the "12 of 26" meter. */
const ALL_PERMISSIONS = Object.keys(Permission).length

/** What the tiles above the list narrow it to. */
type RoleView = 'all' | 'standard' | 'added' | 'assigned'

const IN_VIEW: Record<RoleView, (role: Role) => boolean> = {
  all: () => true,
  standard: (role) => role.standard,
  added: (role) => !role.standard,
  assigned: (role) => role.userCount > 0,
}

/** Role management (US-03.4): the organization's roles and the permissions they grant. */
export function RolesPage() {
  const { message } = App.useApp()
  const queryClient = useQueryClient()
  const canManage = usePermission(Permission.ROLE_MANAGE)
  const [editing, setEditing] = useState<Role | null>(null)
  const [formOpen, setFormOpen] = useState(false)
  const [view, setView] = useState<RoleView>('all')
  const navigate = useNavigate()
  const roles = useQuery({ queryKey: ['roles'], queryFn: rolesApi.list })

  const remove = useMutation({
    mutationFn: (role: Role) => rolesApi.remove(role.id),
    onSuccess: async (_, role) => {
      await queryClient.invalidateQueries({ queryKey: ['roles'] })
      void message.success(`${role.name} was deleted.`)
    },
  })

  const openForm = (role: Role | null) => {
    setEditing(role)
    setFormOpen(true)
  }

  const deleteBlockedReason = (role: Role) => {
    if (role.standard) {
      return 'Standard roles cannot be deleted.'
    }
    if (role.userCount > 0) {
      return `Assigned to ${role.userCount} ${role.userCount === 1 ? 'user' : 'users'}. Remove it from them first.`
    }
    return null
  }

  const all = roles.data
  const standardCount = all?.filter((role) => role.standard).length
  const assignments = all?.reduce((sum, role) => sum + role.userCount, 0)

  const columns: TableColumnsType<Role> = [
    {
      title: 'Role',
      key: 'name',
      render: (_, role) => (
        <Flex gap={12} align="center">
          <IconChip icon={<SafetyOutlined />} tone={role.standard ? 'accent' : 'neutral'} />
          <Flex vertical style={{ minWidth: 0 }}>
            <Flex gap={8} align="center" wrap>
              <Link to={`/admin/roles/${role.id}`}>
                <Typography.Text strong>{role.name}</Typography.Text>
              </Link>
              {role.standard && <Tag>Standard</Tag>}
            </Flex>
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              {role.description || role.code}
            </Typography.Text>
          </Flex>
        </Flex>
      ),
    },
    {
      title: 'Permissions',
      key: 'permissions',
      width: 180,
      render: (_, role) => (
        <Flex vertical gap={6} style={{ minWidth: 120 }}>
          <Typography.Text style={{ fontSize: 13 }}>
            {role.permissions.length} of {ALL_PERMISSIONS}
          </Typography.Text>
          <Meter value={role.permissions.length} max={ALL_PERMISSIONS} width="100%" />
        </Flex>
      ),
    },
    {
      title: 'Users',
      dataIndex: 'userCount',
      key: 'userCount',
      width: 120,
      render: (count: number) => (
        <Typography.Text type={count === 0 ? 'secondary' : undefined}>
          {count === 0 ? 'Nobody yet' : `${count} ${count === 1 ? 'user' : 'users'}`}
        </Typography.Text>
      ),
    },
    {
      title: 'Actions',
      key: 'actions',
      align: 'right',
      render: (_, role) => {
        const blocked = deleteBlockedReason(role)
        return (
          <Flex gap={8} wrap justify="flex-end">
            <PermissionButton
              permission={Permission.ROLE_MANAGE}
              size="small"
              onClick={() => openForm(role)}
            >
              Edit
            </PermissionButton>
            {canManage && (
              <Popconfirm
                title={`Delete ${role.name}?`}
                okText="Delete"
                okButtonProps={{ danger: true }}
                disabled={blocked !== null}
                onConfirm={() => remove.mutateAsync(role).catch(ignoreShownError)}
              >
                <Tooltip title={blocked}>
                  <Button size="small" danger disabled={blocked !== null}>
                    Delete
                  </Button>
                </Tooltip>
              </Popconfirm>
            )}
          </Flex>
        )
      },
    },
  ]

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<SafetyOutlined />}
        title="Roles"
        description="A role is a bundle of permissions. Changing one reaches its users when their session renews, within 15 minutes."
        actions={
          <PermissionButton
            permission={Permission.ROLE_MANAGE}
            type="primary"
            icon={<PlusOutlined />}
            onClick={() => openForm(null)}
          >
            New role
          </PermissionButton>
        }
      />

      <StatRow>
        <StatTile
          label="Roles"
          active={view === 'all'}
          onClick={() => setView('all')}
          value={all?.length}
          icon={<SafetyOutlined />}
          tone="accent"
          hint="In this organization"
        />
        <StatTile
          label="Standard roles"
          active={view === 'standard'}
          onClick={() => setView('standard')}
          value={standardCount}
          icon={<KeyOutlined />}
          tone="neutral"
          hint="Editable, not deletable"
        />
        <StatTile
          label="Roles you added"
          active={view === 'added'}
          onClick={() => setView('added')}
          value={
            all === undefined || standardCount === undefined
              ? undefined
              : all.length - standardCount
          }
          icon={<PlusOutlined />}
          tone="good"
          hint="Made for this factory"
        />
        <StatTile
          label="Role assignments"
          active={view === 'assigned'}
          onClick={() => setView('assigned')}
          value={assignments}
          icon={<TeamOutlined />}
          tone="accent"
          hint="Roles held by users"
        />
      </StatRow>

      <ListCard>
        <Table<Role>
          rowKey="id"
          onRow={clickableRow<Role>((role) => navigate(`/admin/roles/${role.id}`))}
          columns={columns}
          dataSource={all?.filter(IN_VIEW[view])}
          loading={roles.isFetching}
          pagination={false}
          scroll={{ x: 'max-content' }}
        />
      </ListCard>

      <RoleFormModal role={editing} open={formOpen} onClose={() => setFormOpen(false)} />
    </Flex>
  )
}
