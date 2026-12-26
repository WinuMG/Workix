import { EditOutlined, PlusOutlined } from '@ant-design/icons'
import { useQuery } from '@tanstack/react-query'
import {
  Alert,
  Button,
  Flex,
  Form,
  Grid,
  Input,
  Modal,
  Radio,
  Select,
  Skeleton,
  Tooltip,
  Typography,
  theme,
} from 'antd'
import { useState, type CSSProperties } from 'react'
import { toApiError } from '../api/errors'
import { formatDateTime } from '../admin/format'
import { StatusPill } from '../admin/ui/StatusPill'
import { CATEGORY_LABEL } from '../failures/failuresApi'
import { personName } from '../workorders/workOrdersApi'
import { CAUSE_STATUS, causesApi, type Cause, type CauseStatus } from './causesApi'
import {
  ROOT_CAUSE_LABEL,
  ROOT_CAUSES,
  type Investigation,
  type RootCauseCategory,
} from './investigationsApi'
import { useInvestigationChange } from './useInvestigationChange'

/** The three bones above the spine and the three below it. */
const UPPER: RootCauseCategory[] = ['MACHINE', 'METHOD', 'MAN']
const LOWER: RootCauseCategory[] = ['MATERIAL', 'MEASUREMENT', 'ENVIRONMENT']

const HINT = Object.fromEntries(ROOT_CAUSES.map((cause) => [cause.value, cause.hint])) as Record<
  RootCauseCategory,
  string
>

type Dialog =
  | { kind: 'add'; heading: RootCauseCategory }
  | { kind: 'edit'; cause: Cause }
  | { kind: 'review'; cause: Cause }

/**
 * The fishbone diagram (US-10.5, sub-task 10.5.2): possible causes under six headings, all pointing at the failure.
 * The investigator or a manager adds causes and confirms or rules out each one while the investigation is open. It
 * shows where to look; the 5 Whys then follow a confirmed cause down to its root. On a narrow screen the headings are
 * listed under each other.
 */
export function FishboneCard({
  investigation,
  editable,
}: {
  investigation: Investigation
  editable: boolean
}) {
  const { token } = theme.useToken()
  const wide = Grid.useBreakpoint().lg ?? false
  const [dialog, setDialog] = useState<Dialog | null>(null)
  const causes = useQuery({
    queryKey: ['investigations', investigation.id, 'causes'],
    queryFn: () => causesApi.list(investigation.id),
    meta: { silent: true },
  })

  if (causes.isError) {
    return (
      <Alert
        type="error"
        showIcon
        title="The fishbone could not be loaded"
        description={toApiError(causes.error).message}
        action={<Button onClick={() => void causes.refetch()}>Try again</Button>}
      />
    )
  }
  if (!causes.data) {
    return <Skeleton active />
  }

  const count = (status: CauseStatus) =>
    causes.data.filter((cause) => cause.status === status).length
  const problem = `${CATEGORY_LABEL[investigation.category]} failure${
    investigation.equipment ? ` on ${investigation.equipment.assetCode}` : ''
  }`
  const bones = (headings: RootCauseCategory[], side: 'upper' | 'lower') =>
    headings.map((heading, index) => (
      <Bone
        key={heading}
        heading={heading}
        causes={causes.data.filter((cause) => cause.heading === heading)}
        editable={editable}
        style={wide ? { gridColumn: index + 1, gridRow: side === 'upper' ? 1 : 3 } : undefined}
        stem={wide ? side : undefined}
        onAdd={() => setDialog({ kind: 'add', heading })}
        onEdit={(cause) => setDialog({ kind: 'edit', cause })}
        onReview={(cause) => setDialog({ kind: 'review', cause })}
      />
    ))

  return (
    <Flex vertical gap={16}>
      <Typography.Text type="secondary">
        {causes.data.length === 0
          ? editable
            ? 'No possible causes yet. Go through the six headings and note what could have caused the failure.'
            : 'No possible causes recorded.'
          : `${count('POSSIBLE')} to check · ${count('CONFIRMED')} confirmed · ${count('RULED_OUT')} ruled out`}
      </Typography.Text>
      <div
        style={
          wide
            ? {
                display: 'grid',
                gridTemplateColumns: 'repeat(3, minmax(0, 1fr)) minmax(130px, 170px)',
                columnGap: 16,
              }
            : { display: 'flex', flexDirection: 'column', gap: 12 }
        }
      >
        {bones(UPPER, 'upper')}
        {wide && (
          <div
            aria-hidden
            style={{
              gridColumn: '1 / 4',
              gridRow: 2,
              alignSelf: 'center',
              height: 4,
              marginRight: -16,
              background: token.colorPrimary,
            }}
          />
        )}
        <div
          style={{
            ...(wide ? { gridColumn: 4, gridRow: 2, alignSelf: 'center' } : { order: -1 }),
            padding: '14px 12px',
            borderRadius: token.borderRadiusLG,
            background: token.colorPrimary,
            color: token.colorTextLightSolid,
            fontWeight: 600,
            textAlign: 'center',
            overflowWrap: 'anywhere',
          }}
        >
          {problem}
        </div>
        {bones(LOWER, 'lower')}
      </div>

      {(dialog?.kind === 'add' || dialog?.kind === 'edit') && (
        <CauseDialog
          investigation={investigation}
          cause={dialog.kind === 'edit' ? dialog.cause : undefined}
          heading={dialog.kind === 'edit' ? dialog.cause.heading : dialog.heading}
          onClose={() => setDialog(null)}
        />
      )}
      {dialog?.kind === 'review' && (
        <ReviewDialog
          investigation={investigation}
          cause={dialog.cause}
          onClose={() => setDialog(null)}
        />
      )}
    </Flex>
  )
}

/** One heading with its causes; `stem` draws the line that joins it to the spine. */
function Bone({
  heading,
  causes,
  editable,
  style,
  stem,
  onAdd,
  onEdit,
  onReview,
}: {
  heading: RootCauseCategory
  causes: Cause[]
  editable: boolean
  style?: CSSProperties
  stem?: 'upper' | 'lower'
  onAdd: () => void
  onEdit: (cause: Cause) => void
  onReview: (cause: Cause) => void
}) {
  const { token } = theme.useToken()
  const label = ROOT_CAUSE_LABEL[heading]
  const line = stem && (
    <div
      aria-hidden
      style={{
        width: 3,
        height: 20,
        marginLeft: '70%',
        background: token.colorPrimary,
        flex: 'none',
      }}
    />
  )

  return (
    <section aria-label={label} style={{ ...style, display: 'flex', flexDirection: 'column' }}>
      {stem === 'lower' && line}
      <div
        style={{
          flex: 1,
          border: `1px solid ${token.colorBorderSecondary}`,
          borderRadius: token.borderRadiusLG,
          padding: 12,
        }}
      >
        <Flex align="center" justify="space-between" gap={8}>
          <div>
            <Typography.Text strong>{label}</Typography.Text>
            <Typography.Paragraph type="secondary" style={{ fontSize: 12, margin: 0 }}>
              {HINT[heading]}
            </Typography.Paragraph>
          </div>
          {editable && (
            <Tooltip title="Add a possible cause">
              <Button
                size="small"
                aria-label={`Add a cause under ${label}`}
                icon={<PlusOutlined />}
                onClick={onAdd}
              />
            </Tooltip>
          )}
        </Flex>
        {causes.length > 0 && (
          <ul style={{ listStyle: 'none', margin: '8px 0 0', padding: 0 }}>
            {causes.map((cause) => (
              <CauseItem
                key={cause.id}
                cause={cause}
                editable={editable}
                onEdit={() => onEdit(cause)}
                onReview={() => onReview(cause)}
              />
            ))}
          </ul>
        )}
      </div>
      {stem === 'upper' && line}
    </section>
  )
}

function CauseItem({
  cause,
  editable,
  onEdit,
  onReview,
}: {
  cause: Cause
  editable: boolean
  onEdit: () => void
  onReview: () => void
}) {
  const { token } = theme.useToken()
  const checked = cause.status !== 'POSSIBLE'

  return (
    <li
      style={{
        borderTop: `1px solid ${token.colorBorderSecondary}`,
        paddingBlock: 8,
        overflowWrap: 'anywhere',
      }}
    >
      <Typography.Text
        delete={cause.status === 'RULED_OUT'}
        type={cause.status === 'RULED_OUT' ? 'secondary' : undefined}
        strong={cause.status === 'CONFIRMED'}
      >
        {cause.description}
      </Typography.Text>
      {cause.reviewNote && (
        <Typography.Paragraph type="secondary" style={{ fontSize: 12, margin: 0 }}>
          {cause.reviewNote}
        </Typography.Paragraph>
      )}
      <Flex align="center" justify="space-between" gap={4} wrap style={{ marginTop: 4 }}>
        <Tooltip
          title={
            checked
              ? `Checked by ${personName(cause.reviewedBy)} on ${formatDateTime(cause.reviewedAt)}`
              : `Added by ${personName(cause.createdBy)} on ${formatDateTime(cause.createdAt)}`
          }
        >
          <span>
            <StatusPill {...CAUSE_STATUS[cause.status]} />
          </span>
        </Tooltip>
        {editable && (
          <Flex gap={4}>
            {!checked && (
              <Tooltip title="Change the wording">
                <Button
                  size="small"
                  type="text"
                  aria-label={`Change ${cause.description}`}
                  icon={<EditOutlined />}
                  onClick={onEdit}
                />
              </Tooltip>
            )}
            <Button
              size="small"
              type={checked ? 'text' : 'default'}
              aria-label={`Review ${cause.description}`}
              onClick={onReview}
            >
              Review
            </Button>
          </Flex>
        )}
      </Flex>
    </li>
  )
}

/** Adds a possible cause, or corrects one that was not checked yet. */
function CauseDialog({
  investigation,
  cause,
  heading,
  onClose,
}: {
  investigation: Investigation
  cause?: Cause
  heading: RootCauseCategory
  onClose: () => void
}) {
  const [form] = Form.useForm<{ heading: RootCauseCategory; description: string }>()
  const save = useInvestigationChange(
    investigation.id,
    (values: { heading: RootCauseCategory; description: string }) => {
      const request = { heading: values.heading, description: values.description.trim() }
      return cause
        ? causesApi.update(cause.id, { ...request, version: cause.version })
        : causesApi.add({ ...request, investigationId: investigation.id })
    },
    { success: () => (cause ? 'Cause changed.' : 'Cause added.'), onDone: onClose },
  )

  return (
    <Modal
      title={cause ? 'Change the cause' : 'Add a possible cause'}
      open
      onCancel={onClose}
      onOk={() => form.submit()}
      okText={cause ? 'Save' : 'Add cause'}
      confirmLoading={save.isPending}
      destroyOnHidden
    >
      {save.error && (
        <Alert type="error" title={save.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form
        form={form}
        layout="vertical"
        initialValues={{ heading, description: cause?.description }}
        onFinish={(values) => save.mutate(values)}
      >
        <Form.Item name="heading" label="Heading">
          <Select
            options={[...UPPER, ...LOWER].map((value) => ({
              value,
              label: `${ROOT_CAUSE_LABEL[value]}: ${HINT[value].toLowerCase()}`,
            }))}
          />
        </Form.Item>
        <Form.Item
          name="description"
          label="What could have caused the failure"
          rules={[
            { required: true, whitespace: true, message: 'Describe the possible cause.' },
            { max: 500 },
          ]}
        >
          <Input.TextArea autoFocus autoSize={{ minRows: 2, maxRows: 5 }} />
        </Form.Item>
      </Form>
    </Modal>
  )
}

/** Records whether a cause was confirmed or ruled out, or opens a checked cause again. */
function ReviewDialog({
  investigation,
  cause,
  onClose,
}: {
  investigation: Investigation
  cause: Cause
  onClose: () => void
}) {
  const [form] = Form.useForm<{ status?: CauseStatus; note?: string }>()
  const status = Form.useWatch('status', form)
  const checked = cause.status !== 'POSSIBLE'
  const save = useInvestigationChange(
    investigation.id,
    (values: { status?: CauseStatus; note?: string }) =>
      causesApi.review(cause.id, {
        status: values.status!,
        note: values.status === 'POSSIBLE' ? null : values.note?.trim() || null,
        version: cause.version,
      }),
    {
      success: (saved) =>
        saved.status === 'POSSIBLE'
          ? 'The cause is open again.'
          : `Cause ${CAUSE_STATUS[saved.status].label.toLowerCase()}.`,
      onDone: onClose,
    },
  )

  return (
    <Modal
      title="Did this cause the failure?"
      open
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Record"
      confirmLoading={save.isPending}
      destroyOnHidden
    >
      <Typography.Paragraph>
        {ROOT_CAUSE_LABEL[cause.heading]}: {cause.description}
      </Typography.Paragraph>
      {save.error && (
        <Alert type="error" title={save.error} showIcon style={{ marginBottom: 16 }} />
      )}
      <Form
        form={form}
        layout="vertical"
        initialValues={{
          status: checked ? cause.status : undefined,
          note: cause.reviewNote ?? undefined,
        }}
        onFinish={(values) => save.mutate(values)}
      >
        <Form.Item
          name="status"
          label="Result"
          rules={[{ required: true, message: 'Say what the check showed.' }]}
        >
          <Radio.Group
            options={[
              { value: 'CONFIRMED', label: 'Confirmed' },
              { value: 'RULED_OUT', label: 'Ruled out' },
              ...(checked ? [{ value: 'POSSIBLE', label: 'Not sure yet: open it again' }] : []),
            ]}
          />
        </Form.Item>
        {status !== 'POSSIBLE' && (
          <Form.Item name="note" label="What the check showed" rules={[{ max: 1000 }]}>
            <Input.TextArea
              autoSize={{ minRows: 2, maxRows: 5 }}
              placeholder="Measurements, records or what people saw"
            />
          </Form.Item>
        )}
      </Form>
    </Modal>
  )
}
