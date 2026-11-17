import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { Alert, App, Form, Input, Modal, Select } from 'antd'
import { useState } from 'react'
import { applyFieldErrors } from '../../api/formErrors'
import { toApiError } from '../../api/errors'
import { rolesApi } from '../roles/rolesApi'
import { usersApi, type User } from './usersApi'

interface UserForm {
  fullName: string
  email: string
  password?: string
  roleIds: string[]
}

interface UserFormModalProps {
  /** The user to edit, or `null` to create one. */
  user: User | null
  open: boolean
  onClose: () => void
}

/** Create or edit a user and choose their roles. New roles take effect at the user's next token refresh. */
export function UserFormModal({ user, open, onClose }: UserFormModalProps) {
  const [form] = Form.useForm<UserForm>()
  const [error, setError] = useState<string | null>(null)
  const queryClient = useQueryClient()
  const { message } = App.useApp()
  const roles = useQuery({ queryKey: ['roles'], queryFn: rolesApi.list, enabled: open })

  const save = useMutation({
    mutationFn: (values: UserForm) =>
      user
        ? usersApi.update(user.id, {
            email: values.email,
            fullName: values.fullName,
            roleIds: values.roleIds ?? [],
            version: user.version,
          })
        : usersApi.create({
            email: values.email,
            fullName: values.fullName,
            password: values.password ?? '',
            roleIds: values.roleIds ?? [],
          }),
    meta: { silent: true },
    onSuccess: async (saved) => {
      await queryClient.invalidateQueries({ queryKey: ['users'] })
      void message.success(
        user ? `${saved.fullName} was updated.` : `${saved.fullName} was created.`,
      )
      onClose()
    },
    onError: (e) => {
      if (toApiError(e).code === 'EMAIL_ALREADY_IN_USE') {
        form.setFields([{ name: 'email', errors: [toApiError(e).message] }])
        setError(null)
      } else {
        setError(applyFieldErrors(form, e))
      }
    },
  })

  return (
    <Modal
      title={user ? `Edit ${user.fullName}` : 'New user'}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={user ? 'Save' : 'Create user'}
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
      <Form<UserForm>
        form={form}
        layout="vertical"
        requiredMark="optional"
        initialValues={
          user
            ? { fullName: user.fullName, email: user.email, roleIds: user.roles.map((r) => r.id) }
            : { roleIds: [] }
        }
        onFinish={(values) => save.mutate(values)}
      >
        <Form.Item
          label="Full name"
          name="fullName"
          rules={[
            { required: true, whitespace: true, message: 'Enter the full name.' },
            { max: 200 },
          ]}
        >
          <Input autoComplete="off" />
        </Form.Item>
        <Form.Item
          label="Email"
          name="email"
          extra="The user logs in with this address."
          rules={[
            { required: true, message: 'Enter the email address.' },
            { type: 'email', message: 'Enter a valid email address.' },
            { max: 254 },
          ]}
        >
          <Input type="email" autoComplete="off" />
        </Form.Item>
        {!user && (
          <Form.Item
            label="Initial password"
            name="password"
            extra="At least 12 characters. Give it to the user in person."
            rules={[
              { required: true, message: 'Enter an initial password.' },
              { min: 12, message: 'Use at least 12 characters.' },
              { max: 128 },
            ]}
          >
            <Input.Password autoComplete="new-password" />
          </Form.Item>
        )}
        <Form.Item label="Roles" name="roleIds">
          <Select
            mode="multiple"
            loading={roles.isLoading}
            placeholder="No roles: the user can log in but do nothing"
            options={roles.data?.map((role) => ({ value: role.id, label: role.name }))}
            showSearch={{ optionFilterProp: 'label' }}
          />
        </Form.Item>
      </Form>
    </Modal>
  )
}
