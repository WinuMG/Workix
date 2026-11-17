import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Alert, App, Checkbox, Flex, Form, Input, Modal, Typography } from 'antd'
import { useMemo, useState } from 'react'
import { applyFieldErrors } from '../../api/formErrors'
import type { Permission } from '../../auth/permissions'
import { PERMISSION_GROUPS } from './permissionGroups'
import { rolesApi, type PermissionInfo, type Role } from './rolesApi'

interface RoleForm {
  name: string
  description?: string
  permissions: Permission[]
}

interface RoleFormModalProps {
  /** The role to edit, or `null` to create one. */
  role: Role | null
  open: boolean
  onClose: () => void
}

/** The permission checklist, grouped by area, with each permission's description. */
function groupedPermissions(catalogue: PermissionInfo[]) {
  const byCode = new Map(catalogue.map((entry) => [entry.code, entry]))
  const grouped = new Set<Permission>()
  const groups = PERMISSION_GROUPS.map((group) => ({
    label: group.label,
    entries: group.permissions.flatMap((code) => {
      grouped.add(code)
      const entry = byCode.get(code)
      return entry ? [entry] : []
    }),
  }))
  const other = catalogue.filter((entry) => !grouped.has(entry.code))
  return other.length > 0 ? [...groups, { label: 'Other', entries: other }] : groups
}

/** Create or edit a role by choosing its permissions. */
export function RoleFormModal({ role, open, onClose }: RoleFormModalProps) {
  const [form] = Form.useForm<RoleForm>()
  const [error, setError] = useState<string | null>(null)
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  const catalogue = useQuery({
    queryKey: ['permissions'],
    queryFn: rolesApi.permissions,
    enabled: open,
    staleTime: Infinity,
  })
  const groups = useMemo(() => groupedPermissions(catalogue.data ?? []), [catalogue.data])

  const save = useMutation({
    mutationFn: (values: RoleForm) => {
      const request = {
        name: values.name,
        description: values.description ?? '',
        permissions: values.permissions ?? [],
      }
      return role
        ? rolesApi.update(role.id, { ...request, version: role.version })
        : rolesApi.create(request)
    },
    meta: { silent: true },
    onSuccess: async (saved) => {
      await queryClient.invalidateQueries({ queryKey: ['roles'] })
      void message.success(
        role
          ? `${saved.name} was updated. Its users get the change when their session renews.`
          : `${saved.name} was created.`,
      )
      onClose()
    },
    onError: (e) => setError(applyFieldErrors(form, e)),
  })

  return (
    <Modal
      title={role ? `Edit ${role.name}` : 'New role'}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={role ? 'Save' : 'Create role'}
      confirmLoading={save.isPending}
      width={720}
      destroyOnHidden
      afterOpenChange={(visible) => {
        if (visible) {
          setError(null)
          form.resetFields()
        }
      }}
    >
      {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}
      {role?.standard && (
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 16 }}
          title="This is a standard role. You can change its name and permissions, but not delete it."
        />
      )}
      <Form<RoleForm>
        form={form}
        layout="vertical"
        requiredMark="optional"
        initialValues={
          role
            ? { name: role.name, description: role.description, permissions: role.permissions }
            : { permissions: [] }
        }
        onFinish={(values) => save.mutate(values)}
      >
        <Form.Item
          label="Name"
          name="name"
          rules={[{ required: true, whitespace: true, message: 'Enter a name.' }, { max: 100 }]}
          extra={role ? `Code: ${role.code}` : undefined}
        >
          <Input />
        </Form.Item>
        <Form.Item label="Description" name="description" rules={[{ max: 255 }]}>
          <Input.TextArea autoSize={{ minRows: 1, maxRows: 3 }} />
        </Form.Item>
        <Form.Item label="Permissions" name="permissions">
          <Checkbox.Group style={{ width: '100%' }}>
            <Flex vertical gap={16} style={{ width: '100%' }}>
              {groups.map((group) => (
                <fieldset key={group.label} style={{ border: 0, margin: 0, padding: 0 }}>
                  <legend style={{ fontWeight: 600, marginBottom: 4 }}>{group.label}</legend>
                  <Flex vertical gap={4}>
                    {group.entries.map((entry) => (
                      <Checkbox key={entry.code} value={entry.code}>
                        {entry.description}{' '}
                        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                          {entry.code}
                        </Typography.Text>
                      </Checkbox>
                    ))}
                  </Flex>
                </fieldset>
              ))}
            </Flex>
          </Checkbox.Group>
        </Form.Item>
      </Form>
    </Modal>
  )
}
