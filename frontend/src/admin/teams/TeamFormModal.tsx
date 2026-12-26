import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Alert, App, Form, Input, Modal } from 'antd'
import { useState } from 'react'
import { applyFieldErrors } from '../../api/formErrors'
import { toApiError } from '../../api/errors'
import { teamsApi, type Team, type TeamRequest } from './teamsApi'

interface TeamForm {
  name: string
  description?: string
}

/** Creates a maintenance team, or edits `team`. */
export function TeamFormModal({
  team,
  open,
  onClose,
  onSaved,
}: {
  team: Team | null
  open: boolean
  onClose: () => void
  onSaved?: (team: Team) => void
}) {
  const [form] = Form.useForm<TeamForm>()
  const [error, setError] = useState<string | null>(null)
  const queryClient = useQueryClient()
  const { message } = App.useApp()

  const save = useMutation({
    mutationFn: (values: TeamForm) => {
      const request: TeamRequest = {
        name: values.name,
        description: values.description?.trim() || null,
      }
      return team
        ? teamsApi.update(team.id, { ...request, version: team.version })
        : teamsApi.create(request)
    },
    meta: { silent: true },
    onSuccess: async (saved) => {
      await queryClient.invalidateQueries({ queryKey: ['teams'] })
      void message.success(`${saved.name} was saved.`)
      onClose()
      onSaved?.(saved)
    },
    onError: (e) => {
      if (toApiError(e).code === 'TEAM_NAME_TAKEN') {
        form.setFields([{ name: 'name', errors: [toApiError(e).message] }])
        setError(null)
      } else {
        setError(applyFieldErrors(form, e))
      }
    },
  })

  return (
    <Modal
      title={team ? `Edit ${team.name}` : 'New team'}
      open={open}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={team ? 'Save' : 'Create team'}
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
      <Form<TeamForm>
        form={form}
        layout="vertical"
        requiredMark="optional"
        initialValues={team ? { name: team.name, description: team.description ?? undefined } : {}}
        onFinish={(values) => save.mutate(values)}
      >
        <Form.Item
          label="Name"
          name="name"
          rules={[{ required: true, whitespace: true, message: 'Enter a name.' }, { max: 100 }]}
        >
          <Input />
        </Form.Item>
        <Form.Item label="Description" name="description" rules={[{ max: 500 }]}>
          <Input.TextArea autoSize={{ minRows: 2, maxRows: 4 }} />
        </Form.Item>
      </Form>
    </Modal>
  )
}
