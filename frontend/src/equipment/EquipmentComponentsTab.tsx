import { ApiOutlined, PlusOutlined } from '@ant-design/icons'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  App,
  Card,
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
import { applyFieldErrors } from '../api/formErrors'
import { toApiError } from '../api/errors'
import { ignoreShownError } from '../admin/format'
import { IconChip } from '../admin/ui/IconChip'
import { StatusPill } from '../admin/ui/StatusPill'
import { Permission } from '../auth/permissions'
import { PermissionButton } from '../auth/PermissionButton'
import { usePermission } from '../auth/useAuth'
import { equipmentApi, type Equipment, type EquipmentComponent } from './equipmentApi'

interface ComponentForm {
  name: string
  manufacturer?: string
  partNumber?: string
  serialNumber?: string
  description?: string
}

const blankToNull = (value?: string) => value?.trim() || null

function componentsKey(equipmentId: string) {
  return ['equipment-components', equipmentId]
}

function ComponentFormModal({
  equipment,
  component,
  open,
  onClose,
}: {
  equipment: Equipment
  component: EquipmentComponent | null
  open: boolean
  onClose: () => void
}) {
  const [form] = Form.useForm<ComponentForm>()
  const [error, setError] = useState<string | null>(null)
  const queryClient = useQueryClient()
  const { message } = App.useApp()

  const save = useMutation({
    mutationFn: (values: ComponentForm) => {
      const request = {
        name: values.name,
        manufacturer: blankToNull(values.manufacturer),
        partNumber: blankToNull(values.partNumber),
        serialNumber: blankToNull(values.serialNumber),
        description: blankToNull(values.description),
      }
      return component
        ? equipmentApi.updateComponent(component.id, { ...request, version: component.version })
        : equipmentApi.createComponent({ ...request, equipmentId: equipment.id })
    },
    meta: { silent: true },
    onSuccess: async (saved) => {
      await queryClient.invalidateQueries({ queryKey: componentsKey(equipment.id) })
      void message.success(`${saved.name} was saved.`)
      onClose()
    },
    onError: (e) => {
      const problem = toApiError(e)
      if (problem.code === 'COMPONENT_NAME_TAKEN') {
        form.setFields([{ name: 'name', errors: [problem.message] }])
        setError(null)
      } else if (problem.code === 'STALE_VERSION') {
        setError('Someone else changed this component in the meantime. Reload and try again.')
      } else {
        setError(applyFieldErrors(form, e))
      }
    },
  })

  return (
    <Modal
      title={component ? `Edit ${component.name}` : `New component of ${equipment.assetCode}`}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={component ? 'Save' : 'Add component'}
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
      <Form<ComponentForm>
        form={form}
        layout="vertical"
        requiredMark="optional"
        initialValues={
          component
            ? {
                name: component.name,
                manufacturer: component.manufacturer,
                partNumber: component.partNumber,
                serialNumber: component.serialNumber,
                description: component.description,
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
          <Input placeholder="Main hydraulic pump" />
        </Form.Item>
        <Flex gap={12} wrap>
          <Form.Item
            label="Manufacturer"
            name="manufacturer"
            rules={[{ max: 100 }]}
            style={{ flex: 1 }}
          >
            <Input />
          </Form.Item>
          <Form.Item
            label="Part number"
            name="partNumber"
            rules={[{ max: 100 }]}
            style={{ flex: 1 }}
          >
            <Input />
          </Form.Item>
        </Flex>
        <Form.Item label="Serial number" name="serialNumber" rules={[{ max: 100 }]}>
          <Input />
        </Form.Item>
        <Form.Item label="Description" name="description" rules={[{ max: 500 }]}>
          <Input.TextArea autoSize={{ minRows: 2, maxRows: 4 }} />
        </Form.Item>
      </Form>
    </Modal>
  )
}

/**
 * The Components tab of the equipment page (US-04.4): the parts that can fail on their own and can be named in a
 * breakdown report. Deactivated components stay listed for history.
 */
export function EquipmentComponentsTab({ equipment }: { equipment: Equipment }) {
  const { message } = App.useApp()
  const queryClient = useQueryClient()
  const retired = equipment.status === 'RETIRED'
  const canManage = usePermission(Permission.EQUIPMENT_MANAGE) && !retired
  const [editing, setEditing] = useState<EquipmentComponent | null>(null)
  const [formOpen, setFormOpen] = useState(false)

  const components = useQuery({
    queryKey: componentsKey(equipment.id),
    queryFn: () => equipmentApi.components(equipment.id),
  })

  const changeActive = useMutation({
    mutationFn: ({ component, active }: { component: EquipmentComponent; active: boolean }) =>
      active
        ? equipmentApi.activateComponent(component.id, component.version)
        : equipmentApi.deactivateComponent(component.id, component.version),
    onSuccess: async (saved) => {
      await queryClient.invalidateQueries({ queryKey: componentsKey(equipment.id) })
      void message.success(`${saved.name} is now ${saved.active ? 'active' : 'deactivated'}.`)
    },
  })

  const openForm = (component: EquipmentComponent | null) => {
    setEditing(component)
    setFormOpen(true)
  }

  const columns: TableColumnsType<EquipmentComponent> = [
    {
      title: 'Component',
      dataIndex: 'name',
      key: 'name',
      render: (name: string, component) => (
        <Flex vertical style={{ minWidth: 0 }}>
          <Typography.Text strong type={component.active ? undefined : 'secondary'}>
            {name}
          </Typography.Text>
          {component.description && (
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              {component.description}
            </Typography.Text>
          )}
        </Flex>
      ),
    },
    {
      title: 'Manufacturer',
      dataIndex: 'manufacturer',
      key: 'manufacturer',
      render: (value?: string) => value ?? '–',
    },
    {
      title: 'Part number',
      dataIndex: 'partNumber',
      key: 'partNumber',
      render: (value?: string) => value ?? '–',
    },
    {
      title: 'Serial number',
      dataIndex: 'serialNumber',
      key: 'serialNumber',
      render: (value?: string) => value ?? '–',
    },
    {
      title: 'Status',
      key: 'active',
      render: (_, component) =>
        component.active ? (
          <StatusPill tone="good" label="Active" />
        ) : (
          <StatusPill tone="neutral" label="Deactivated" />
        ),
    },
  ]
  if (canManage) {
    columns.push({
      title: 'Actions',
      key: 'actions',
      align: 'right',
      render: (_, component) => (
        <Flex gap={8} wrap justify="flex-end">
          <PermissionButton
            permission={Permission.EQUIPMENT_MANAGE}
            size="small"
            onClick={() => openForm(component)}
          >
            Edit
          </PermissionButton>
          {component.active ? (
            <Popconfirm
              title={`Deactivate ${component.name}?`}
              description="It stays in history, but new breakdown reports can no longer name it."
              okText="Deactivate"
              okButtonProps={{ danger: true }}
              onConfirm={() =>
                changeActive.mutateAsync({ component, active: false }).catch(ignoreShownError)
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
              onClick={() => changeActive.mutate({ component, active: true })}
            >
              Activate
            </PermissionButton>
          )}
        </Flex>
      ),
    })
  }

  return (
    <Card
      title={
        <Flex gap={10} align="center">
          <IconChip icon={<ApiOutlined />} size={28} />
          Components
        </Flex>
      }
      extra={
        canManage && (
          <PermissionButton
            permission={Permission.EQUIPMENT_MANAGE}
            whenDenied="hide"
            icon={<PlusOutlined />}
            onClick={() => openForm(null)}
          >
            Add component
          </PermissionButton>
        )
      }
      styles={{ body: { padding: 0 } }}
    >
      <Table<EquipmentComponent>
        rowKey="id"
        columns={columns}
        dataSource={components.data}
        loading={components.isFetching}
        pagination={false}
        scroll={{ x: 'max-content' }}
        locale={{
          emptyText: (
            <Empty
              image={<ApiOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
              description={
                retired
                  ? 'This equipment had no components.'
                  : 'No components yet. Add the parts that can fail on their own, so breakdown reports can name them.'
              }
              style={{ padding: 24 }}
            />
          ),
        }}
      />
      <ComponentFormModal
        equipment={equipment}
        component={editing}
        open={formOpen}
        onClose={() => setFormOpen(false)}
      />
    </Card>
  )
}
