import {
  ArrowLeftOutlined,
  CheckCircleOutlined,
  EditOutlined,
  KeyOutlined,
  SafetyOutlined,
  TeamOutlined,
} from '@ant-design/icons'
import { useQuery } from '@tanstack/react-query'
import { Card, Col, Empty, Flex, Result, Row, Skeleton, Tag, Typography, theme } from 'antd'
import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { Permission } from '../../auth/permissions'
import { PermissionButton } from '../../auth/PermissionButton'
import { usePermission } from '../../auth/useAuth'
import { EntityAvatar } from '../ui/EntityAvatar'
import { IconChip } from '../ui/IconChip'
import { PageHeader } from '../ui/PageHeader'
import { StatRow, StatTile } from '../ui/StatTile'
import { StatusPill } from '../ui/StatusPill'
import { TONES } from '../ui/tones'
import { usersApi } from '../users/usersApi'
import { PERMISSION_GROUPS } from './permissionGroups'
import { RoleFormModal } from './RoleFormModal'
import { rolesApi, type Role } from './rolesApi'

const PANEL_STYLES = { header: { borderBottom: 'none' }, body: { paddingTop: 0 } }

/** One role's profile: what it may do and who holds it (US-03.4). */
export function RoleDetailPage() {
  const { id } = useParams()
  // Organizations have few roles, so the list holds them all.
  const roles = useQuery({ queryKey: ['roles'], queryFn: rolesApi.list })

  if (!roles.data) {
    return <Skeleton active />
  }
  const role = roles.data.find((candidate) => candidate.id === id)
  if (!role) {
    return (
      <Result
        status="404"
        title="Role not found"
        subTitle="It does not exist, or it belongs to another organization."
        extra={<Link to="/admin/roles">Back to the roles</Link>}
      />
    )
  }
  return <RoleProfile role={role} />
}

function RoleProfile({ role }: { role: Role }) {
  const [editing, setEditing] = useState(false)

  return (
    <Flex vertical gap={16}>
      <div>
        <Link to="/admin/roles">
          <ArrowLeftOutlined /> Roles
        </Link>
      </div>
      <PageHeader
        icon={<SafetyOutlined />}
        title={role.name}
        description={role.description || role.code}
        actions={
          <Flex gap={8} align="center" wrap>
            {role.standard && <Tag>Standard</Tag>}
            <PermissionButton
              permission={Permission.ROLE_MANAGE}
              type="primary"
              icon={<EditOutlined />}
              onClick={() => setEditing(true)}
            >
              Edit role
            </PermissionButton>
          </Flex>
        }
      />
      <StatRow>
        <StatTile
          label="Permissions"
          value={role.permissions.length}
          icon={<KeyOutlined />}
          tone="accent"
          hint={`Of ${Object.keys(Permission).length} available`}
        />
        <StatTile
          label="Users"
          value={role.userCount}
          icon={<TeamOutlined />}
          tone="good"
          hint="Hold this role"
        />
      </StatRow>
      <Row gutter={[16, 16]}>
        <Col xs={24} xl={14}>
          <GrantedPermissions role={role} />
        </Col>
        <Col xs={24} xl={10}>
          <RoleUsers role={role} />
        </Col>
      </Row>
      <RoleFormModal role={role} open={editing} onClose={() => setEditing(false)} />
    </Flex>
  )
}

function GrantedPermissions({ role }: { role: Role }) {
  const { token } = theme.useToken()
  const catalogue = useQuery({
    queryKey: ['permissions'],
    queryFn: rolesApi.permissions,
    staleTime: Infinity,
  })
  const description = new Map(catalogue.data?.map((entry) => [entry.code, entry.description]))
  const granted = new Set(role.permissions)
  const groups = PERMISSION_GROUPS.map((group) => ({
    label: group.label,
    codes: group.permissions.filter((code) => granted.has(code)),
  })).filter((group) => group.codes.length > 0)

  return (
    <Card
      className="workix-detail-card"
      styles={PANEL_STYLES}
      title={
        <Flex gap={12} align="center">
          <IconChip icon={<KeyOutlined />} size={32} />
          What this role can do
        </Flex>
      }
    >
      {catalogue.isPending ? (
        <Skeleton active />
      ) : groups.length === 0 ? (
        <Empty description="This role grants no permissions." />
      ) : (
        <Flex vertical gap={18}>
          {groups.map((group) => (
            <Flex key={group.label} vertical gap={8}>
              <Typography.Text type="secondary" strong style={{ fontSize: 13 }}>
                {group.label}
              </Typography.Text>
              {group.codes.map((code) => (
                <Flex
                  key={code}
                  gap={10}
                  align="center"
                  style={{
                    padding: '8px 12px',
                    borderRadius: token.borderRadius,
                    background: token.colorFillQuaternary,
                  }}
                >
                  <CheckCircleOutlined style={{ color: TONES.good.mark }} />
                  <span>{description.get(code) ?? code}</span>
                </Flex>
              ))}
            </Flex>
          ))}
        </Flex>
      )}
    </Card>
  )
}

function RoleUsers({ role }: { role: Role }) {
  const canSeeUsers = usePermission(Permission.USER_MANAGE)
  const filter = { roleId: role.id, page: 0, size: 100, sort: 'fullName,asc' }
  const users = useQuery({
    queryKey: ['users', 'by-role', filter],
    queryFn: () => usersApi.list(filter),
    enabled: canSeeUsers,
  })

  return (
    <Card
      className="workix-detail-card"
      styles={PANEL_STYLES}
      title={
        <Flex gap={12} align="center">
          <IconChip icon={<TeamOutlined />} size={32} />
          Who holds it
        </Flex>
      }
    >
      {!canSeeUsers ? (
        <Typography.Text type="secondary">
          {role.userCount} {role.userCount === 1 ? 'user holds' : 'users hold'} this role.
        </Typography.Text>
      ) : users.isPending ? (
        <Skeleton active />
      ) : !users.data || users.data.content.length === 0 ? (
        <Empty description="Nobody holds this role yet." />
      ) : (
        <Flex vertical gap={12}>
          {users.data.content.map((user) => (
            <Flex key={user.id} gap={12} align="center">
              <EntityAvatar name={user.fullName} />
              <Flex vertical style={{ flex: 1, minWidth: 0 }}>
                <Typography.Text strong ellipsis>
                  {user.fullName}
                </Typography.Text>
                <Typography.Text type="secondary" ellipsis style={{ fontSize: 13 }}>
                  {user.email}
                </Typography.Text>
              </Flex>
              {user.active ? (
                <StatusPill tone="good" label="Active" />
              ) : (
                <StatusPill tone="neutral" label="Deactivated" />
              )}
            </Flex>
          ))}
        </Flex>
      )}
    </Card>
  )
}
