import { DeleteOutlined, PlusOutlined } from '../admin/ui/icons'
import { Alert, Button, Empty, Flex, Form, Input, Radio, Tag, Typography } from 'antd'
import { investigationsApi, MAX_WHYS, type Investigation } from './investigationsApi'
import { useInvestigationChange } from './useInvestigationChange'

interface WhysForm {
  steps: { question: string; answer: string }[]
  rootCauseIndex?: number
}

const NEW_STEP = { question: '', answer: '' }

/**
 * The 5 Whys (US-10.3, sub-task 10.3.2): ask why the failure happened, then why that happened, step by step, and mark
 * the step that is the root cause. The investigator or a manager edits it while the investigation is open; saving
 * replaces the whole chain.
 */
export function FiveWhysCard({
  investigation,
  editable,
}: {
  investigation: Investigation
  editable: boolean
}) {
  const [form] = Form.useForm<WhysForm>()
  const save = useInvestigationChange(
    investigation.id,
    (values: WhysForm) =>
      investigationsApi.saveWhys(investigation.id, {
        steps: values.steps.map((step) => ({
          question: step.question.trim(),
          answer: step.answer.trim(),
        })),
        rootCauseIndex: values.rootCauseIndex ?? null,
        version: investigation.version,
      }),
    { success: () => '5 Whys saved.' },
  )

  if (!editable) {
    return investigation.whys.length === 0 ? (
      <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="No 5 Whys recorded" />
    ) : (
      <ol aria-label="5 Whys" style={{ margin: 0, paddingInlineStart: 20 }}>
        {investigation.whys.map((why) => (
          <li key={why.position} style={{ paddingBlock: 4 }}>
            <Typography.Text type="secondary">{why.question}</Typography.Text>
            <div>
              {why.answer} {why.rootCause && <Tag color="red">Root cause</Tag>}
            </div>
          </li>
        ))}
      </ol>
    )
  }

  const initial: WhysForm =
    investigation.whys.length > 0
      ? {
          steps: investigation.whys.map(({ question, answer }) => ({ question, answer })),
          rootCauseIndex: investigation.whys.findIndex((why) => why.rootCause),
        }
      : { steps: [{ question: 'Why did the equipment fail?', answer: '' }] }
  if (initial.rootCauseIndex === -1) {
    initial.rootCauseIndex = undefined
  }

  return (
    <Form<WhysForm>
      form={form}
      layout="vertical"
      initialValues={initial}
      onFinish={(values) => save.mutate(values)}
    >
      {save.error && (
        <Alert type="error" title={save.error} showIcon style={{ marginBottom: 12 }} />
      )}
      <Form.Item name="rootCauseIndex" noStyle>
        <Radio.Group style={{ width: '100%' }}>
          <Form.List name="steps">
            {(fields, { add, remove }) => (
              <Flex vertical gap={12}>
                {fields.map((field, index) => (
                  <Flex key={field.key} gap={8} align="flex-start">
                    <Typography.Text strong style={{ minWidth: 24, paddingTop: 5 }}>
                      {index + 1}.
                    </Typography.Text>
                    <Flex vertical gap={4} style={{ flex: 1 }}>
                      <Form.Item
                        name={[field.name, 'question']}
                        rules={[
                          { required: true, whitespace: true, message: 'Ask why.' },
                          { max: 500 },
                        ]}
                        style={{ marginBottom: 0 }}
                      >
                        <Input aria-label={`Why ${index + 1}`} placeholder="Why …?" />
                      </Form.Item>
                      <Form.Item
                        name={[field.name, 'answer']}
                        rules={[
                          { required: true, whitespace: true, message: 'Answer it.' },
                          { max: 1000 },
                        ]}
                        style={{ marginBottom: 0 }}
                      >
                        <Input.TextArea
                          aria-label={`Answer ${index + 1}`}
                          placeholder="Because …"
                          autoSize={{ minRows: 1, maxRows: 4 }}
                        />
                      </Form.Item>
                      <Radio value={index}>This is the root cause</Radio>
                    </Flex>
                    <Button
                      type="text"
                      aria-label={`Remove why ${index + 1}`}
                      icon={<DeleteOutlined />}
                      disabled={fields.length === 1}
                      onClick={() => {
                        const root = form.getFieldValue('rootCauseIndex') as number | undefined
                        remove(field.name)
                        if (root === index) {
                          form.setFieldValue('rootCauseIndex', undefined)
                        } else if (root !== undefined && root > index) {
                          form.setFieldValue('rootCauseIndex', root - 1)
                        }
                      }}
                    />
                  </Flex>
                ))}
                <Flex gap={8} justify="space-between" wrap>
                  <Button
                    icon={<PlusOutlined />}
                    disabled={fields.length >= MAX_WHYS}
                    onClick={() => add(NEW_STEP)}
                  >
                    Ask why again
                  </Button>
                  <Button type="primary" htmlType="submit" loading={save.isPending}>
                    Save 5 Whys
                  </Button>
                </Flex>
              </Flex>
            )}
          </Form.List>
        </Radio.Group>
      </Form.Item>
    </Form>
  )
}
