import {
  ArrowLeftOutlined,
  CheckCircleOutlined,
  CheckSquareOutlined,
  FieldTimeOutlined,
  FileDoneOutlined,
} from '../admin/ui/icons'
import { useQuery } from '@tanstack/react-query'
import { Alert, Button, Card, Flex, Form, Input, Radio, Result, Skeleton, Typography } from 'antd'
import { useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { FormSection } from '../admin/ui/FormSection'
import { PageHeader } from '../admin/ui/PageHeader'
import { LaborPanel } from './LaborAndNotes'
import { useWorkOrderAbilities } from './useWorkOrderAbilities'
import { useWorkOrderChange } from './useWorkOrderChange'
import { partsInUseText, useWorkOrderParts } from './useWorkOrderParts'
import {
  TASK_RESULT,
  workOrdersApi,
  type TaskResult,
  type WorkOrder,
  type WorkOrderTask,
} from './workOrdersApi'

/**
 * Completing a work order on a tablet (US-05.2): tick off each checklist task, record the hours, then say what was
 * done and which parts were used (FR-04 requires all four). Each checklist answer is saved straight away.
 */
export function WorkOrderCompletePage() {
  const { id } = useParams()
  const workOrder = useQuery({
    queryKey: ['work-orders', id],
    queryFn: () => workOrdersApi.get(id!),
    meta: { silent: true },
    retry: false,
  })

  if (workOrder.isError) {
    return (
      <Result
        status="404"
        title="Work order not found"
        subTitle="It does not exist, or it belongs to another organization."
        extra={<Link to="/work-orders">Back to the work orders</Link>}
      />
    )
  }
  if (!workOrder.data) {
    return <Skeleton active />
  }
  return <CompleteWorkOrder order={workOrder.data} />
}

function CompleteWorkOrder({ order }: { order: WorkOrder }) {
  const navigate = useNavigate()
  const can = useWorkOrderAbilities(order)
  const [form] = Form.useForm<{ workNotes: string; partsUsed: string }>()
  // Parts issued from the store (US-09.2) fill in "Parts used"; the technician can still change it.
  const parts = useWorkOrderParts(order.id)
  const completable = order.status === 'IN_PROGRESS' && can.execute
  useEffect(() => {
    const issued = parts.data ? partsInUseText(parts.data.content) : ''
    if (
      completable &&
      issued &&
      !form.isFieldTouched('partsUsed') &&
      !form.getFieldValue('partsUsed')
    ) {
      form.setFieldValue('partsUsed', issued)
    }
  }, [parts.data, form, completable])
  const complete = useWorkOrderChange(
    (values: { workNotes: string; partsUsed: string }) =>
      workOrdersApi.act(order.id, 'complete', {
        workNotes: values.workNotes.trim(),
        partsUsed: values.partsUsed.trim(),
        version: order.version,
      }),
    {
      success: (saved) => `${saved.numberLabel} is completed and waiting for verification.`,
      onDone: (saved) => navigate(`/work-orders/${saved.id}`),
    },
  )

  const back = (
    <Link to={`/work-orders/${order.id}`}>
      <ArrowLeftOutlined /> {order.numberLabel}
    </Link>
  )
  if (!completable) {
    return (
      <Flex vertical gap={16}>
        <div>{back}</div>
        <Alert
          type="info"
          showIcon
          title={
            order.status !== 'IN_PROGRESS'
              ? 'Only work in progress can be completed.'
              : 'Only the lead technician or a manager completes this work order.'
          }
        />
      </Flex>
    )
  }

  const open = order.tasks.filter((task) => task.result === null).length

  return (
    <Flex vertical gap={16} style={{ maxWidth: 960 }}>
      <div>{back}</div>
      <PageHeader
        icon={<FileDoneOutlined />}
        title={`Complete ${order.numberLabel}`}
        description={order.title}
      />

      <Card>
        <FormSection
          icon={<CheckSquareOutlined />}
          title="Checklist"
          extra={
            order.tasks.length === 0
              ? 'This work order has no checklist.'
              : open === 0
                ? 'Every task has a result.'
                : `${open} of ${order.tasks.length} tasks still need a result.`
          }
        >
          <Flex vertical gap={12} style={{ marginBottom: 14 }}>
            {order.tasks.map((task) => (
              <TaskRow key={task.id} order={order} task={task} />
            ))}
          </Flex>
        </FormSection>

        <FormSection
          icon={<FieldTimeOutlined />}
          title="Labor hours"
          extra="Every technician's hours on this job, one line per person and day."
        >
          <div style={{ marginBottom: 14 }}>
            <LaborPanel order={order} />
          </div>
        </FormSection>

        <FormSection icon={<FileDoneOutlined />} title="Work done">
          {complete.error && (
            <Alert type="error" showIcon title={complete.error} style={{ marginBottom: 16 }} />
          )}
          <Form form={form} layout="vertical" onFinish={(values) => complete.mutate(values)}>
            <Form.Item
              label="Work notes"
              name="workNotes"
              rules={[
                { required: true, whitespace: true, message: 'Say what was done and found.' },
                { max: 4000 },
              ]}
            >
              <Input.TextArea
                autoSize={{ minRows: 3, maxRows: 10 }}
                placeholder="What was done, what was found, anything the next person should know"
              />
            </Form.Item>
            <Form.Item
              label="Parts used"
              name="partsUsed"
              rules={[
                {
                  required: true,
                  whitespace: true,
                  message: 'List the parts used, or write "None".',
                },
                { max: 2000 },
              ]}
              extra='Write "None" if no parts were used.'
            >
              <Input.TextArea
                autoSize={{ minRows: 2, maxRows: 6 }}
                placeholder="2 × bearing 6204"
              />
            </Form.Item>
            <Button
              type="primary"
              size="large"
              htmlType="submit"
              icon={<CheckCircleOutlined />}
              loading={complete.isPending}
            >
              Complete work order
            </Button>
          </Form>
        </FormSection>
      </Card>
    </Flex>
  )
}

/** One checklist task with large result buttons; "Not done" asks why before it is saved. */
function TaskRow({ order, task }: { order: WorkOrder; task: WorkOrderTask }) {
  const [pending, setPending] = useState<TaskResult | null>(null)
  const [note, setNote] = useState(task.resultNote ?? '')
  const save = useWorkOrderChange(
    (variables: { result: TaskResult; note: string | null }) =>
      workOrdersApi.recordTaskResult(order.id, task.id, { ...variables, version: order.version }),
    { onDone: () => setPending(null) },
  )
  const choose = (result: TaskResult) => {
    if (result === 'NOT_DONE') {
      setPending('NOT_DONE')
    } else {
      save.mutate({ result, note: null })
    }
  }
  const shown = pending ?? task.result

  return (
    <Flex vertical gap={6}>
      <Flex gap={12} align="center" justify="space-between" wrap>
        <Typography.Text strong>
          {task.position + 1}. {task.description}
        </Typography.Text>
        <Radio.Group
          aria-label={`Result of ${task.description}`}
          optionType="button"
          buttonStyle="solid"
          size="large"
          value={shown}
          disabled={save.isPending}
          onChange={(event) => choose(event.target.value as TaskResult)}
          options={(Object.keys(TASK_RESULT) as TaskResult[]).map((value) => ({
            value,
            label: TASK_RESULT[value].label,
          }))}
        />
      </Flex>
      {shown === 'NOT_DONE' && (
        <Flex gap={8} wrap>
          <Input
            aria-label={`Why ${task.description} was not done`}
            value={note}
            maxLength={500}
            placeholder="Why was it not done?"
            onChange={(event) => setNote(event.target.value)}
            style={{ flex: 1, minWidth: 220 }}
          />
          <Button
            disabled={note.trim() === ''}
            loading={save.isPending}
            onClick={() => save.mutate({ result: 'NOT_DONE', note: note.trim() })}
          >
            Save
          </Button>
        </Flex>
      )}
      {save.error && <Alert type="error" showIcon title={save.error} />}
    </Flex>
  )
}
