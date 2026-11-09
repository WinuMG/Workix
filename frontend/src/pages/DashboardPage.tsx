import { AlertOutlined, PlusOutlined } from '@ant-design/icons'
import { Card, Flex, Space, Tag, Typography } from 'antd'
import { Permission } from '../auth/permissions'
import { PermissionButton } from '../auth/PermissionButton'
import { useAuth } from '../auth/useAuth'

export function DashboardPage() {
  const { user } = useAuth()

  return (
    <Flex vertical gap={16}>
      <Typography.Title level={2} style={{ margin: 0 }}>
        Welcome, {user?.fullName}
      </Typography.Title>

      <Card title="Quick actions">
        <Space wrap>
          <PermissionButton
            permission={Permission.BREAKDOWN_REPORT}
            danger
            icon={<AlertOutlined />}
          >
            Report breakdown
          </PermissionButton>
          <PermissionButton
            permission={Permission.WORK_ORDER_MANAGE}
            type="primary"
            icon={<PlusOutlined />}
          >
            New work order
          </PermissionButton>
          <PermissionButton permission={Permission.EQUIPMENT_MANAGE} icon={<PlusOutlined />}>
            Add equipment
          </PermissionButton>
          <PermissionButton
            permission={Permission.USER_MANAGE}
            whenDenied="hide"
            icon={<PlusOutlined />}
          >
            Invite user
          </PermissionButton>
        </Space>
      </Card>

      <Card title="Your access">
        <Space wrap>
          {user?.roles.map((role) => (
            <Tag key={role} color="blue">
              {role.replaceAll('_', ' ').toLowerCase()}
            </Tag>
          ))}
        </Space>
      </Card>
    </Flex>
  )
}
